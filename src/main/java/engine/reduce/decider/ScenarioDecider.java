package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.DesperateAlliance;
import engine.catalog.EventCardDef;
import engine.catalog.Faction;
import engine.catalog.PlanetDefId;
import engine.catalog.ScenarioDef;
import engine.catalog.ScenarioForce;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ConstructionQuery;
import engine.query.RegroupingQuery;
import engine.query.ScenarioQuery;
import engine.query.SetupQuery;
import engine.query.SpecialOrderQuery;
import engine.query.UnitQuery;
import engine.query.VariantQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.ModuleType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.Rng;
import engine.state.RouteId;
import engine.state.ScenarioGoal;
import engine.state.ScenarioItem;
import engine.state.ScenarioItemPlace;
import engine.state.SetupStep;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import engine.state.Variant;
import engine.state.VictoryResolution;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.TreePVector;

/** Scenario mode ({@code SCEN-BW-*}): its own setup, its items, and who wins. */
final class ScenarioDecider {

    private ScenarioDecider() {
    }

    /** {@code RuleId.SCEN_BW_020}/{@code RuleId.SCEN_BW_040}: every faction is taken, so everybody sits down in play order. */
    static Event.PlayersSeated seatPlayers(GameState chosen, ScenarioDef def) {
        List<PlayerId> order = def.factions(chosen.players().size()).stream()
                .map(faction -> ScenarioQuery.playerOf(chosen, faction).orElseThrow())
                .toList();
        return new Event.PlayersSeated(TreePVector.from(order), order.get(0));
    }

    /**
     * {@code RuleId.SCEN_BW_020}: the Event deck without the cards the scenario names ({@code
     * SetupQuery.eventCardsInGame}), and without as many random ones as it says.
     */
    static List<Event> assembleEventDeck(GameState state, Catalog catalog, ScenarioDef def) {
        // RuleId.SCEN_BW_410: "the Event deck is not used".
        Map<EventCardId, EventCardDef> cards = ScenarioQuery.isDesperateAlliance(state)
                ? Map.of() : SetupQuery.eventCardsInGame(state, catalog);
        List<EventCardId> deck = new ArrayList<>();
        Rng rng = state.rng();
        for (Stage stage : Stage.values()) {
            List<EventCardId> ofStage = cards.keySet().stream()
                    .filter(id -> cards.get(id).stage() == stage)
                    .sorted(Comparator.comparingInt(EventCardId::index))
                    .toList();
            BattleDecider.Shuffled<EventCardId> shuffled = BattleDecider.shuffle(rng, ofStage);
            rng = shuffled.next();
            int removed = def.randomlyRemovedEventCards().getOrDefault(stage, 0);
            deck.addAll(shuffled.items().subList(0, ofStage.size() - removed));
        }
        return List.of(
                new Event.EventDeckAssembled(TreePVector.from(deck), rng),
                new Event.SetupStepAdvanced(SetupStep.DRAW_PLANETS));
    }

    /**
     * {@code RuleId.SCEN_BW_020} step 7: lays out the printed galaxy, hands out the cards of the
     * scenario's heroes ({@code RuleId.SCEN_BW_070}) and lists what everybody has to place ({@code
     * RuleId.SCEN_BW_100}).
     */
    static List<Event> layOutGalaxy(GameState state, Catalog catalog, ScenarioDef def) {
        PlayerId first = state.flow().firstPlayer();
        List<Event> events = new ArrayList<>();
        Map<PlanetDefId, Integer> areaCounts = new LinkedHashMap<>();
        for (PlanetId planet : def.planets()) {
            PlanetDefId id = new PlanetDefId(planet.name());
            areaCounts.put(id, catalog.planets().get(id).areaCount());
        }
        events.add(new Event.PlanetsDrawn(
                Map.of(first, TreePVector.from(areaCounts.keySet())), areaCounts, state.rng()));
        def.planets().forEach(planet -> events.add(new Event.PlanetPlaced(first, planet)));
        int route = 0;
        for (ScenarioDef.Link link : def.links()) {
            events.add(new Event.NavigationRouteCreated(new RouteId(route++), link.a(), link.b()));
        }
        events.add(new Event.ZAxisRoutePlacementBegan(
                TreePVector.from(def.zAxisRoutes().stream().map(ignored -> first).toList())));
        for (ScenarioDef.Link link : def.zAxisRoutes()) {
            events.add(new Event.ZAxisRouteCreated(new RouteId(route++), link.a(), link.b(), first));
        }
        List<Frame.PendingStartingForce> forces = ScenarioQuery.startingForces(state, def);
        PMap<PlayerId, LeadershipCardId> heroCards = HashTreePMap.empty();
        for (Frame.PendingStartingForce pending : forces) {
            if (pending.force().hero().isPresent()) {
                heroCards = heroCards.plus(pending.player(), pending.force().hero().get());
            }
        }
        if (!heroCards.isEmpty()) {
            events.add(new Event.LeadershipCardsRevealed(
                    Stage.II, heroCards, HashTreePSet.from(heroCards.keySet())));
        }
        if (ScenarioQuery.isDesperateAlliance(state)) {
            // RuleId.SCEN_BW_400: "Air Support module".
            Player raynor = state.players().get(ScenarioQuery.playerOf(state, Faction.RAYNOR).orElseThrow());
            events.add(new Event.StartingUpgradesGranted(raynor.id(), raynor.buildingLevels(),
                    raynor.moduleCounts().plus(ModuleType.AIR_SUPPORT, 1)));
        }
        events.add(new Event.StartingForcesListed(TreePVector.from(forces)));
        events.add(new Event.SetupStepAdvanced(SetupStep.PLACE_STARTING_FORCES));
        return events;
    }

    /** {@code RuleId.SCEN_BW_100}: asks for the next force's base, or ends the step once every force is placed. */
    static List<Event> resolveStartingForcesStep(GameState state, Frame.SetupFrame frame) {
        if (frame.pendingStartingForces().isEmpty()) {
            return List.of(new Event.SetupStepAdvanced(SetupStep.SPLIT_DECKS));
        }
        Frame.PendingStartingForce pending = frame.pendingStartingForces().get(0);
        return ScenarioQuery.owesBase(state, pending)
                ? List.of(new Event.BaseDecisionPending(pending.player(), pending.force().planet())) : null;
    }

    /** The item that comes with the base just founded in {@code areaIndex}, if the current force has one. */
    static List<Event> itemWithBase(GameState state, int areaIndex) {
        return ScenarioQuery.currentStartingForce(state)
                .map(Frame.PendingStartingForce::force)
                .flatMap(force -> force.item().map(item -> List.<Event>of(new Event.ScenarioItemPlaced(
                        item, new ScenarioItemPlace.InArea(force.planet(), areaIndex)))))
                .orElse(List.of());
    }

    /** The hero among the units a force put on the board, its last unit, with the card it comes from. */
    static Map<UnitId, LeadershipCardId> heroAmong(ScenarioForce force, List<UnitId> placedInOrder) {
        if (force.hero().isEmpty() || placedInOrder.size() < force.units().size()) {
            return Map.of();
        }
        return Map.of(placedInOrder.get(placedInOrder.size() - 1), force.hero().get());
    }

    /** {@code RuleId.SCEN_BW_080}: {@code command.unit()} picks up an item lying in its own area. */
    static Decider.DecideOutcome decidePickUpScenarioItem(GameState state, Command.PickUpScenarioItem command) {
        Optional<Rejection> noOrder = MobilizeDecider.noMobilizeInProgress(state, command.player(), command.order());
        if (noOrder.isPresent()) {
            return new Decider.DecideOutcome.Refused(noOrder.get());
        }
        Unit unit = state.units().get(command.unit());
        if (unit == null || !UnitQuery.controllerOf(unit).equals(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotOwnedByPlayer(command.unit(), RuleId.SCEN_BW_080));
        }
        boolean inReach = state.scenarioItems().get(command.item()) instanceof ScenarioItemPlace.InArea place
                && unit.inArea().equals(Optional.of(new UnitLocation.InArea(place.planet(), place.areaIndex())))
                && RegroupingQuery.controlsArea(state, command.player(), place.planet(), place.areaIndex())
                && !ConstructionQuery.hasEnemyBaseInArea(state, command.player(), place.planet(), place.areaIndex())
                && !ScenarioQuery.carriesItem(state, command.unit());
        if (!inReach) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.ScenarioItemOutOfReach(command.item(), command.unit(), RuleId.SCEN_BW_080));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.ScenarioItemPlaced(
                command.item(), new ScenarioItemPlace.CarriedBy(command.unit()))));
    }

    /** {@code RuleId.SCEN_BW_410}: {@code command.player()} secretly takes his Event cards; with the last choice made the game begins. */
    static Decider.DecideOutcome decideChooseScenarioEventCards(
            GameState state, Catalog catalog, Command.ChooseScenarioEventCards command) {
        PlayerId player = command.player();
        if (!ScenarioQuery.owesEventCardChoice(state, player)
                || command.cards().size() != DesperateAlliance.EVENT_CARDS_TAKEN
                || !ScenarioQuery.eventCardChoices(state, catalog, player).containsAll(command.cards())) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardSelection(RuleId.SCEN_BW_410));
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.EventCardsSetAside(player, HashTreePSet.from(command.cards())));
        GameState chosen = Applier.applyAll(state, events);
        if (chosen.flow().turnOrder().stream().noneMatch(other -> ScenarioQuery.owesEventCardChoice(chosen, other))) {
            events.add(SetupDecider.firstPlanningPhase(chosen, catalog));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /** {@code RuleId.SCEN_BW_440}. */
    static Decider.DecideOutcome decideRepairBunker(GameState state, Catalog catalog, Command.RepairBunker command) {
        ResearchDecider.ResearchFrameCheck check =
                ResearchDecider.currentResearchFrame(state, command.player(), command.order());
        if (check instanceof ResearchDecider.ResearchFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ResearchFrame frame = ((ResearchDecider.ResearchFrameCheck.Ok) check).frame();
        if (frame.bunkerRepaired()
                || !SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet())
                || !ScenarioQuery.repairableBunkers(state, catalog, command.player()).contains(command.card())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.BunkerNotRepairable(command.card(), RuleId.SCEN_BW_440));
        }
        return switch (BuildDecider.classifyPayment(
                state, catalog, command.player(), command.payment(), DesperateAlliance.BUNKER_REPAIR_COST)) {
            case BuildDecider.PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
            case BuildDecider.PaymentResult.Ok ok -> {
                Player player = state.players().get(command.player());
                boolean fromDeck = player.combatCardDrawPile().contains(command.card());
                BattleDecider.Shuffled<CardId> deck = fromDeck
                        ? BattleDecider.shuffle(state.rng(), player.combatCardDrawPile().minus(command.card()))
                        : new BattleDecider.Shuffled<>(player.combatCardDrawPile(), state.rng());
                yield new Decider.DecideOutcome.Decided(List.of(new Event.BunkerRepaired(
                        command.order(), command.player(), command.card(), ok.payments(), ok.tokensSpent(),
                        TreePVector.from(deck.items()), player.discardPile().minus(command.card()), deck.next())));
            }
        };
    }

    /**
     * What {@code player} gets where a rule has him draw an Event card: the top card of the Event deck,
     * nothing if there is none left ({@code RuleId.SET_BG_070}), or in Desperate Alliance two Combat
     * cards ({@code RuleId.SCEN_BW_420}).
     */
    static List<Event> drawEventCard(GameState state, PlayerId player) {
        if (ScenarioQuery.isDesperateAlliance(state)) {
            BattleDecider.DrawResult draw =
                    BattleDecider.drawCombatCards(state.rng(), state.players().get(player), 2);
            return List.of(new Event.CombatCardsDrawn(
                    player, draw.hand(), draw.drawPile(), draw.discardPile(), draw.rng()));
        }
        return state.eventDeck().isEmpty()
                ? List.of() : List.of(new Event.EventCardDrawn(player, state.eventDeck().get(0)));
    }

    /**
     * {@code RuleId.SCEN_BW_080}: an item whose carrier is gone lies "in the area where the unit was
     * destroyed" — where it stood in {@code before}, the state the current command found.
     */
    static List<Event> dropItemsOfDestroyedUnits(GameState before, GameState state) {
        for (Map.Entry<ScenarioItem, ScenarioItemPlace> entry : state.scenarioItems().entrySet()) {
            if (entry.getValue() instanceof ScenarioItemPlace.CarriedBy carried
                    && !state.units().containsKey(carried.unit())) {
                UnitLocation.InArea area = before.units().get(carried.unit()).inArea().orElseThrow();
                return List.of(new Event.ScenarioItemPlaced(
                        entry.getKey(), new ScenarioItemPlace.InArea(area.planet(), area.areaIndex())));
            }
        }
        return List.of();
    }

    /**
     * {@code RuleId.SCEN_BW_030}: ends the game the moment somebody has reached what his scenario
     * asks of him. While units are still moving into or fighting a battle nothing is settled, so a
     * goal reached then waits for the order to finish.
     */
    static List<Event> victory(GameState state) {
        Optional<ScenarioDef> def = ScenarioQuery.scenario(state);
        if (def.isEmpty() || state.flow().stack().isEmpty()
                || state.flow().stack().get(0) instanceof Frame.SetupFrame
                || state.flow().stack().stream().anyMatch(Frame.BattleFrame.class::isInstance)) {
            return List.of();
        }
        return switch (def.get().variant()) {
            case QUEST_FOR_URAJ_AND_KHALIS -> questVictory(state);
            case EYE_OF_THE_STORM -> eyeVictory(state, def.get());
            case DESPERATE_ALLIANCE -> desperateVictory(state, def.get());
            default -> List.of();
        };
    }

    /** {@code RuleId.SCEN_BW_220}/{@code RuleId.SCEN_BW_230}. */
    private static List<Event> questVictory(GameState state) {
        PlayerId kerrigan = ScenarioQuery.playerOf(state, Faction.KERRIGAN).orElseThrow();
        PlayerId overmind = ScenarioQuery.playerOf(state, Faction.OVERMIND).orElseThrow();
        if (ScenarioQuery.isHome(state, kerrigan, ScenarioItem.URAJ_CRYSTAL)
                && ScenarioQuery.isHome(state, kerrigan, ScenarioItem.KHALIS_CRYSTAL)) {
            return won(state, kerrigan, ScenarioGoal.BOTH_CRYSTALS_HOME);
        }
        boolean heroLeft = state.units().values().stream().anyMatch(unit -> unit.heroFrom().isPresent());
        if (!heroLeft) {
            return won(state, overmind, ScenarioGoal.BOTH_HEROES_DESTROYED);
        }
        return pointsReached(state, overmind, 20);
    }

    /**
     * {@code RuleId.SCEN_BW_320}: whoever stands at the Overmind when a Regrouping Phase opens, or the
     * Zerg once the seventh round is over.
     */
    private static List<Event> eyeVictory(GameState state, ScenarioDef def) {
        PlayerId overmind = ScenarioQuery.playerOf(state, Faction.OVERMIND).orElseThrow();
        if (state.flow().stack().get(0) instanceof Frame.RegroupingFrame frame
                && frame.step() == RegroupingStep.DESTROY_BASES_AND_TRANSPORTS) {
            Optional<PlayerId> reached = ScenarioQuery.overmindArea(state).flatMap(area ->
                    state.units().values().stream()
                            .filter(unit -> unit.inArea().equals(Optional.of(area)))
                            .map(UnitQuery::controllerOf)
                            .filter(player -> !VariantQuery.teamOf(state, overmind).contains(player))
                            .findFirst());
            if (reached.isPresent()) {
                return won(state, reached.get(), ScenarioGoal.OVERMIND_REACHED);
            }
        }
        return roundsOver(state, def, overmind);
    }

    /** {@code RuleId.SCEN_BW_470}. */
    private static List<Event> desperateVictory(GameState state, ScenarioDef def) {
        PlayerId raynor = ScenarioQuery.playerOf(state, Faction.RAYNOR).orElseThrow();
        boolean baseLeft = state.bases().values().stream().anyMatch(base ->
                base.id().owner().equals(raynor) && base.planet().equals(new PlanetId("dylar_iv")));
        boolean heroLeft = state.units().values().stream().anyMatch(unit -> unit.heroFrom().isPresent());
        return baseLeft && heroLeft
                ? roundsOver(state, def, raynor)
                : won(state, ScenarioQuery.playerOf(state, Faction.OVERMIND).orElseThrow(), ScenarioGoal.RAYNOR_DEFEATED);
    }

    /** {@code RuleId.SCEN_BW_050}: {@code player}'s side wins once the scenario's last round is over. */
    private static List<Event> roundsOver(GameState state, ScenarioDef def, PlayerId player) {
        return state.flow().round() > def.rounds() ? won(state, player, ScenarioGoal.ROUNDS_SURVIVED) : List.of();
    }

    /** {@code player}'s side has {@code points} conquest points between them. */
    private static List<Event> pointsReached(GameState state, PlayerId player, int points) {
        int total = VariantQuery.teamOf(state, player).stream()
                .mapToInt(member -> state.players().get(member).conquestPoints()).sum();
        return total >= points ? won(state, player, ScenarioGoal.CONQUEST_POINTS) : List.of();
    }

    private static List<Event> won(GameState state, PlayerId player, ScenarioGoal goal) {
        return List.of(new Event.GameEnded(
                new VictoryResolution.Scenario(goal), VariantQuery.withTeammates(state, List.of(player))));
    }
}
