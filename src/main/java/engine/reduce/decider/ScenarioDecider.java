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
import engine.query.EventCardTurnQuery;
import engine.query.RegroupingQuery;
import engine.query.ScenarioQuery;
import engine.query.SetupQuery;
import engine.query.SpecialOrderQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitQuery;
import engine.query.VariantQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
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
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import engine.state.UnitLossCause;
import engine.state.Variant;
import engine.state.VictoryResolution;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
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

    /** {@code RuleId.SCEN_BW_500}: the Overmind nobody plays joins the players once they are seated. */
    static List<Event> seatUnplayedOvermind(ScenarioDef def) {
        return def.variant() == Variant.TRUMP_CARD
                ? List.of(new Event.FactionChosen(ScenarioQuery.UNPLAYED_OVERMIND, Faction.OVERMIND)) : List.of();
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
        if (ScenarioQuery.isTrumpCard(state)) {
            events.addAll(trumpCardUpgrades(state));
        }
        events.add(new Event.StartingForcesListed(TreePVector.from(forces)));
        events.add(new Event.SetupStepAdvanced(SetupStep.PLACE_STARTING_FORCES));
        return events;
    }

    /**
     * {@code RuleId.SCEN_BW_500}: the buildings and the Leadership card Trump Card starts with, and the
     * Overmind's transports ({@code RuleId.SCEN_BW_560}), which leave nothing to choose.
     */
    private static List<Event> trumpCardUpgrades(GameState state) {
        PlayerId overmind = ScenarioQuery.UNPLAYED_OVERMIND;
        Player mengsk = state.players().get(ScenarioQuery.playerOf(state, Faction.MENGSK).orElseThrow());
        Player zerg = state.players().get(overmind);
        PMap<PlayerId, LeadershipCardId> endlessHunger =
                HashTreePMap.singleton(overmind, new LeadershipCardId(Faction.OVERMIND, Stage.I, 1));
        Map<TransportId, RouteId> transports = new LinkedHashMap<>();
        List<ScenarioDef.Link> links = state.ruleset().scenario().orElseThrow().links();
        for (PlanetId end : OVERMIND_ROUTES_FROM_TORUS) {
            int route = IntStream.range(0, links.size())
                    .filter(i -> Set.of(links.get(i).a().planet(), links.get(i).b().planet())
                            .equals(Set.of(ScenarioQuery.TORUS, end)))
                    .findFirst().orElseThrow();
            transports.put(new TransportId(overmind, transports.size()), new RouteId(route));
        }
        return List.of(
                new Event.StartingUpgradesGranted(mengsk.id(), mengsk.buildingLevels().plus(BuildingType.FIRST, 2),
                        mengsk.moduleCounts()),
                new Event.StartingUpgradesGranted(overmind, zerg.buildingLevels().plus(BuildingType.THIRD, 1),
                        zerg.moduleCounts()),
                new Event.LeadershipCardsRevealed(
                        Stage.I, endlessHunger, HashTreePSet.from(endlessHunger.keySet())),
                new Event.StartingForcesPlaced(overmind, ScenarioQuery.TORUS, Map.of(), transports, 0,
                        TreePVector.empty(), Map.of()));
    }

    private static final List<PlanetId> OVERMIND_ROUTES_FROM_TORUS =
            List.of(ScenarioQuery.DYLAR_IV, new PlanetId("tarsonis"), new PlanetId("antiga_prime"));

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
                .filter(force -> force.hero().isEmpty())
                .flatMap(force -> force.item().map(item -> List.<Event>of(new Event.ScenarioItemPlaced(
                        item, new ScenarioItemPlace.InArea(force.planet(), areaIndex)))))
                .orElse(List.of());
    }

    /** {@code RuleId.SCEN_BW_540}: the item the hero just placed carries, if his force has one. */
    static List<Event> itemWithHero(ScenarioForce force, Map<UnitId, LeadershipCardId> hero) {
        return force.item().stream()
                .flatMap(item -> hero.keySet().stream().map(unit -> (Event) new Event.ScenarioItemPlaced(
                        item, new ScenarioItemPlace.CarriedBy(unit))))
                .toList();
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
        // RuleId.SCEN_BW_540: nobody but Jim Raynor, who starts with it, can carry the Psi Emitter.
        boolean inReach = command.item() != ScenarioItem.PSI_EMITTER && state.scenarioItems().get(command.item()) instanceof ScenarioItemPlace.InArea place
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

    /** {@code RuleId.SCEN_BW_540}: Jim Raynor puts the Psi Emitter down as soon as he is on Dylar IV. */
    static List<Event> deployPsiEmitter(GameState state) {
        return state.scenarioItems().get(ScenarioItem.PSI_EMITTER) instanceof ScenarioItemPlace.CarriedBy
                ? ScenarioQuery.areaOf(state, ScenarioItem.PSI_EMITTER)
                        .filter(area -> area.planet().equals(ScenarioQuery.DYLAR_IV))
                        .map(area -> List.<Event>of(new Event.ScenarioItemPlaced(ScenarioItem.PSI_EMITTER,
                                new ScenarioItemPlace.InArea(area.planet(), area.areaIndex()))))
                        .orElse(List.of())
                : List.of();
    }

    /**
     * {@code RuleId.SCEN_BW_570}: the Overmind nobody plays goes before the Planning Phase that has
     * just begun, with one Mobilize order if the Psi Emitter stands and then his Build orders.
     */
    static List<Event> openOvermindTurn(GameState state) {
        if (!ScenarioQuery.isTrumpCard(state)) {
            return List.of();
        }
        return ScenarioQuery.isPsiEmitterDeployed(state)
                ? List.of(overmindOrders(OrderType.MOBILIZE, List.of(ScenarioQuery.TORUS, ScenarioQuery.DYLAR_IV)))
                : overmindBuildOrders(state);
    }

    private static List<Event> overmindBuildOrders(GameState state) {
        List<PlanetId> planets = state.bases().values().stream()
                .filter(base -> base.id().owner().equals(ScenarioQuery.UNPLAYED_OVERMIND))
                .map(Base::planet)
                .distinct()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();
        return planets.isEmpty() ? List.of() : List.of(overmindOrders(OrderType.BUILD, planets));
    }

    private static Event overmindOrders(OrderType type, List<PlanetId> planets) {
        PMap<PlanetId, OrderId> orders = HashTreePMap.empty();
        for (PlanetId planet : planets) {
            orders = orders.plus(planet, new OrderId(ScenarioQuery.UNPLAYED_OVERMIND, type, false, orders.size()));
        }
        return new Event.OvermindOrdersPlaced(ScenarioQuery.UNPLAYED_OVERMIND, orders);
    }

    /**
     * {@code RuleId.SCEN_BW_570}: what follows an order of the Overmind nobody plays. His one Mobilize
     * order, on either planet, is followed by his Build orders, and the last of those ends his turn.
     */
    static List<Event> continueOvermindTurn(GameState state, OrderId executed) {
        List<Event> builds = executed.type() == OrderType.MOBILIZE ? overmindBuildOrders(state) : List.of();
        if (!builds.isEmpty()) {
            return builds;
        }
        return executed.type() == OrderType.MOBILIZE || state.orders().isEmpty()
                ? List.of(new Event.OvermindTurnEnded(ScenarioQuery.UNPLAYED_OVERMIND))
                : List.of(new Event.ExecutionTurnAdvanced(ScenarioQuery.UNPLAYED_OVERMIND));
    }

    /** {@code RuleId.SCEN_BW_570}: "all enemy units are immediately eliminated in the area" the Overmind has moved into. */
    static List<Event> overrun(GameState state, PlanetId planet) {
        Optional<Integer> area =
                ConstructionQuery.enemyEngagementArea(state, ScenarioQuery.UNPLAYED_OVERMIND, planet);
        return state.units().values().stream()
                .filter(unit -> area.isPresent() && UnitLocationQuery.isInArea(unit, planet, area.get()))
                .filter(unit -> !UnitQuery.controllerOf(unit).equals(ScenarioQuery.UNPLAYED_OVERMIND))
                .sorted(Comparator.comparing(unit -> unit.id().toString()))
                .map(unit -> (Event) new Event.UnitDestroyed(UnitQuery.controllerOf(unit), unit.id(),
                        new UnitLossCause.CardEffect(
                                ScenarioQuery.UNPLAYED_OVERMIND, Optional.empty(), Optional.empty())))
                .toList();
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
            case TRUMP_CARD -> trumpVictory(state);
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

    /**
     * {@code RuleId.SCEN_BW_520}. Two goals reached at one stroke go in play order. A Confederate base
     * that has flown off leaves Dylar IV as fallen as a destroyed one.
     */
    private static List<Event> trumpVictory(GameState state) {
        PlayerId overmind = ScenarioQuery.UNPLAYED_OVERMIND;
        PlayerId mengsk = ScenarioQuery.playerOf(state, Faction.MENGSK).orElseThrow();
        List<Event> onPoints = pointsReached(state, mengsk, 12);
        if (!onPoints.isEmpty()) {
            return onPoints;
        }
        if (EventCardTurnQuery.commonPlayAreaCount(state) >= 2) {
            return won(state, mengsk, ScenarioGoal.END_DRAWS_NEAR);
        }
        if (hasOvermindUnitOn(state, ScenarioQuery.DYLAR_IV)
                || !RegroupingQuery.hasFriendlyBaseOnPlanet(state, mengsk, ScenarioQuery.DYLAR_IV)) {
            List<Event> fallen = won(state, ScenarioQuery.playerOf(state, Faction.RAYNOR).orElseThrow(),
                    ScenarioGoal.DYLAR_IV_FALLEN);
            if (!fallen.isEmpty()) {
                return fallen;
            }
        }
        return state.bases().keySet().stream().anyMatch(base -> base.owner().equals(overmind))
                ? List.of()
                : won(state, ScenarioQuery.playerOf(state, Faction.ALDARIS).orElseThrow(),
                        ScenarioGoal.ZERG_BASES_DESTROYED);
    }

    static boolean hasOvermindUnitOn(GameState state, PlanetId planet) {
        return state.units().values().stream()
                .anyMatch(unit -> UnitQuery.controllerOf(unit).equals(ScenarioQuery.UNPLAYED_OVERMIND)
                        && UnitLocationQuery.isOnPlanet(unit, planet));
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

    /** Empty if everybody on {@code player}'s side gave up ({@code RuleId.WIN_BG_100}). */
    private static List<Event> won(GameState state, PlayerId player, ScenarioGoal goal) {
        PSet<PlayerId> winners = VariantQuery.withTeammates(state, List.of(player));
        return winners.isEmpty() ? List.of()
                : List.of(new Event.GameEnded(new VictoryResolution.Scenario(goal), winners));
    }
}
