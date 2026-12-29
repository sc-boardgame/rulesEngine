package engine.query;

import engine.catalog.Catalog;
import engine.catalog.EventCardDef;
import engine.catalog.EventCardKind;
import engine.catalog.Faction;
import engine.catalog.FactionSheetDef;
import engine.catalog.Stage;
import engine.catalog.UnitDefId;
import engine.state.Base;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.SetupStep;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.pcollections.PVector;

/**
 * Pure reads over {@link GameState} for Setup's per-step "whose turn is it" facts ({@code
 * RuleId.SET_BG_020} for {@code SetupStep.CHOOSE_FACTIONS}) — "derive, don't materialize": each
 * fact below is always recomputable from existing state, so {@code Frame.SetupFrame} needs no
 * extra field to track most of it. E.g. a seat stays absent from {@code state.players()} until it
 * chooses a faction — "never minted until real," the same discipline {@code GAL-BG-020}'s undrawn
 * planets follow.
 */
public final class SetupQuery {

    /** The three Event cards {@code RuleId.VAR_BW_190} removes by name, one per stage. */
    private static final Set<String> ABOUT_LEADERSHIP_CARDS =
            Set.of("Subtle Planning", "Heroic Strategy", "Inspiring Leadership");

    private SetupQuery() {
    }

    /**
     * Whoever, in seating order from {@code Flow.firstPlayer}, has no {@code Player} entry yet —
     * empty once every seat in {@code Flow.turnOrder} has chosen (the step should already have
     * advanced past {@code CHOOSE_FACTIONS} by then). Those who choose last ({@code
     * RuleId.VAR_BG_160}) follow in the same order once all others have chosen.
     */
    public static Optional<PlayerId> currentFactionChooser(GameState state) {
        List<PlayerId> undecided = RoundQuery.seatingOrder(state).stream()
                .filter(player -> !state.players().containsKey(player)).toList();
        return undecided.stream().filter(player -> !choosesFactionLast(state, player)).findFirst()
                .or(() -> undecided.stream().findFirst());
    }

    /** {@code RuleId.VAR_BG_160}: whether {@code player} chooses his faction after everybody else. */
    public static boolean choosesFactionLast(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        return !stack.isEmpty() && stack.get(0) instanceof Frame.SetupFrame setup
                && setup.choosingFactionLast().contains(player);
    }

    /** Whether any seated player has already claimed {@code faction} this game. */
    public static boolean isFactionClaimed(GameState state, Faction faction) {
        for (Player player : state.players().values()) {
            if (player.faction() == faction) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_070}: whoever
     * currently owes a {@code Command.PlacePlanet} — empty while {@code
     * Frame.SetupFrame.pendingBaseDecision} is present (that player must resolve it first,
     * blocking everyone else), or while the stack's root frame isn't a {@code Frame.SetupFrame} at
     * {@code PLACE_PLANETS_ROUND_1}/{@code PLACE_PLANETS_ROUND_2} at all. Round 1 walks {@code
     * RoundQuery.seatingOrder} for whoever still has both planets in hand (hasn't placed yet this
     * round); round 2 walks {@code RoundQuery.reverseSeatingOrder} for whoever still has exactly
     * one (has placed his first but not his second).
     */
    public static Optional<PlayerId> currentPlanetPlacer(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)) {
            return Optional.empty();
        }
        if (setupFrame.pendingBaseDecision().isPresent()) {
            return Optional.empty();
        }
        int round = planetPlacementRound(setupFrame.step());
        if (round == 0) {
            return Optional.empty();
        }
        // Placement turns back on itself every round: GAL-BG-030, then GAL-BG-070's reverse order,
        // then VAR-BW-185's third planets "starting with the first player, clockwise" again.
        int expectedRemaining = VariantQuery.startingPlanetsDealt(state) - (round - 1);
        PVector<PlayerId> order = round == 2 ? RoundQuery.reverseSeatingOrder(state) : RoundQuery.seatingOrder(state);
        for (PlayerId player : order) {
            if (planetsStillInHand(state, player) == expectedRemaining) {
                return Optional.of(player);
            }
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.GAL_BG_100}: whoever currently owes a {@code Command.PlaceZAxisRoute} — the
     * head of {@code Frame.SetupFrame.pendingZAxisRoutePlacement}, empty once every player has
     * attempted his one route (placed or bounced per {@code GAL-BG-120} alike), or while the
     * stack's root frame isn't a {@code Frame.SetupFrame} at {@code SetupStep.PLACE_Z_AXIS_ROUTES}
     * at all. Unlike {@link #currentPlanetPlacer}, this cannot be derived from any other
     * persistent state fact — see {@code Frame.SetupFrame.pendingZAxisRoutePlacement}'s own
     * Javadoc for why the queue itself has to be stored.
     */
    public static Optional<PlayerId> currentZAxisRoutePlacer(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)
                || setupFrame.step() != SetupStep.PLACE_Z_AXIS_ROUTES) {
            return Optional.empty();
        }
        PVector<PlayerId> pending = setupFrame.pendingZAxisRoutePlacement();
        return pending.isEmpty() ? Optional.empty() : Optional.of(pending.get(0));
    }

    /**
     * {@code RuleId.GAL_BG_140}: whoever, in seating order from {@code Flow.firstPlayer}, owns no
     * {@link engine.state.Transport} yet — empty once every seat has placed his starting forces,
     * or while the stack's root frame isn't a {@code Frame.SetupFrame} at {@code
     * SetupStep.PLACE_STARTING_FORCES} at all. Unlike {@link #currentZAxisRoutePlacer}, this needs
     * no stored queue: {@code GAL-BG-140} grants each player exactly one starting transport, and
     * nothing before this step can ever create one, so "owns a transport" is exactly "has already
     * taken his turn here." {@code RuleId.INST_BW_010} (BW4.4): empty while {@code
     * Frame.SetupFrame.pendingInstallationDecision} is present too — that player already has his
     * transport but must still place his installation token before anyone else's turn can begin,
     * mirroring {@link #currentPlanetPlacer}'s own {@code pendingBaseDecision} block.
     */
    public static Optional<PlayerId> currentStartingForcesPlacer(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)
                || setupFrame.step() != SetupStep.PLACE_STARTING_FORCES) {
            return Optional.empty();
        }
        if (setupFrame.pendingInstallationDecision().isPresent()) {
            return Optional.empty();
        }
        if (ScenarioQuery.isScenario(state)) {
            return ScenarioQuery.currentStartingForce(state)
                    .filter(pending -> !ScenarioQuery.owesBase(state, pending))
                    .map(Frame.PendingStartingForce::player);
        }
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            boolean hasTransport = state.transports().keySet().stream()
                    .anyMatch(id -> id.owner().equals(player));
            if (!hasTransport) {
                return Optional.of(player);
            }
        }
        return Optional.empty();
    }

    /** {@code GAL-BG-140}/{@code GAL-BW-145}'s starting unit roster plus worker grant, together. */
    public record StartingRoster(PVector<UnitDefId> units, int workers) {
    }

    /**
     * {@code RuleId.GAL_BW_145}: where {@code player}'s starting roster actually comes from.
     *
     * <p>Base game: his Faction Sheet. <b>Brood War: his own chosen Stage I Leadership card</b>
     * ({@code LEAD-BW-060}) — a Brood War {@code FactionSheetDef} carries a structurally EMPTY
     * {@code startingUnits} and a zero {@code startingWorkers} (see that type's own Javadoc and
     * {@code CatalogFixtures.broodWarFactionSheets}), because Decision D2b moved the roster onto
     * the card.
     *
     * <p><b>This lives here, rather than privately inside {@code SetupDecider}, because it once
     * did and the two readers drifted.</b> {@code LegalCommandGenerator.legalPlaceStartingForces}
     * kept reading {@code FactionSheetQuery...startingUnits()} directly, so under Brood War it
     * enumerated placements for a ZERO-unit roster and offered nothing at all — reported live as
     * "during the PLACE_STARTING_FORCES Setup phase, no player has any legal commands", a dead end
     * that Setup could not be driven past. Both the decider and the generator now read this one
     * method, so the offering and the ruling cannot disagree about what a player is placing.
     *
     * <p>Returns empty — rather than throwing — when Brood War is on and no Stage I card is on
     * record. {@code SET-BW-075} guarantees a choice is already committed by the time {@code
     * PLACE_STARTING_FORCES} is reachable, so the decider treats that as impossible and throws;
     * {@code legalCommands} must never throw for any state a client can ask about (it is also the
     * property tests' instrument), so it needs to be able to answer "nothing" instead.
     */
    public static Optional<StartingRoster> startingRosterFor(GameState state, Catalog catalog, Player player) {
        if (ScenarioQuery.isScenario(state)) {
            return ScenarioQuery.currentStartingForce(state)
                    .filter(pending -> pending.player().equals(player.id()))
                    .map(pending -> new StartingRoster(pending.force().units(), pending.workers()));
        }
        if (!state.ruleset().broodWar()) {
            FactionSheetDef sheet = FactionSheetQuery.of(catalog, player.faction(), false);
            return Optional.of(new StartingRoster(sheet.startingUnits(), sheet.startingWorkers()));
        }
        return player.chosenLeadershipCards().stream()
                .filter(card -> card.stage() == Stage.I)
                .findFirst()
                .map(catalog.leadershipCards()::get)
                .map(def -> new StartingRoster(def.startingUnits(), def.startingWorkers()));
    }

    /** Where {@code player} places his starting forces: on the planet with his base, or where his scenario says. */
    public static Optional<PlanetId> startingForcesPlanet(GameState state, PlayerId player) {
        if (ScenarioQuery.isScenario(state)) {
            return ScenarioQuery.currentStartingForce(state).map(pending -> pending.force().planet());
        }
        return state.bases().values().stream()
                .filter(base -> base.id().owner().equals(player))
                .map(Base::planet)
                .findFirst();
    }

    /** Whether a transport comes with the starting forces to place now: always, but for some of a scenario's. */
    public static boolean startingForcesHaveTransport(GameState state) {
        return ScenarioQuery.currentStartingForce(state).map(pending -> pending.force().transport()).orElse(true);
    }

    /** Which round of planet placement {@code step} is, 1 to 3 ({@code RuleId.VAR_BW_185} has the third), or 0 for none. */
    public static int planetPlacementRound(SetupStep step) {
        return switch (step) {
            case PLACE_PLANETS_ROUND_1 -> 1;
            case PLACE_PLANETS_ROUND_2 -> 2;
            case PLACE_PLANETS_ROUND_3 -> 3;
            default -> 0;
        };
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_080}: how many of his starting bases {@code
     * player} has yet to place — one for everybody, two for Forward Planning's holder.
     */
    public static int startingBasesOwed(GameState state, Catalog catalog, PlayerId player) {
        int granted = LeadershipChoiceQuery.grantsSecondBasePerPlanet(state, catalog, player) ? 2 : 1;
        return Math.max(0, granted - ComponentLimitQuery.basesInPlay(state, player));
    }

    /**
     * {@code RuleId.GAL_BG_080}: whether the base decision {@code player} faces in {@code step} is not
     * his to decline, because he has too few planets left to place for the bases he owes.
     */
    public static boolean mustPlaceBaseNow(GameState state, Catalog catalog, PlayerId player, SetupStep step) {
        int planetsLeft = VariantQuery.startingPlanetsPlaced(state) - planetPlacementRound(step);
        return startingBasesOwed(state, catalog, player) > planetsLeft;
    }

    /** How many of {@code player}'s originally-drawn planets are still in his hand (unplaced). */
    public static int planetsStillInHand(GameState state, PlayerId player) {
        int count = 0;
        for (Planet planet : state.planets().values()) {
            if (planet.inPlayerHand().equals(Optional.of(player))) {
                count++;
            }
        }
        return count;
    }

    /**
     * The Event cards a game under {@code state}'s ruleset can draw from, before the random ones are
     * returned to the box: the seven Brood War designs only under Brood War ({@code
     * RuleId.SET_BW_009}), no "The End Draws Near" under Galactic Conquest ({@code
     * RuleId.VAR_BG_020}), no cards about Leadership cards when there are none ({@code
     * RuleId.VAR_BW_190}).
     */
    public static Map<EventCardId, EventCardDef> eventCardsInGame(GameState state, Catalog catalog) {
        Map<EventCardId, EventCardDef> cards = new HashMap<>(CatalogAvailabilityQuery.reachable(state, catalog.eventCards()));
        state.ruleset().scenario().ifPresent(def -> removeCopies(cards, def.removedEventCards()));
        cards.values().removeIf(def ->
                VariantQuery.galacticConquest(state) && def.kind() == EventCardKind.END_DRAWS_NEAR
                        || VariantQuery.withoutLeadershipCards(state) && ABOUT_LEADERSHIP_CARDS.contains(def.printedName()));
        return cards;
    }

    /** {@code RuleId.SCEN_BW_020}: the Event cards a scenario takes out by name, lowest ids first. */
    private static void removeCopies(Map<EventCardId, EventCardDef> cards, Map<String, Integer> copies) {
        copies.forEach((name, count) -> {
            List<EventCardId> named = cards.entrySet().stream()
                    .filter(card -> card.getValue().printedName().equals(name))
                    .map(Map.Entry::getKey)
                    .sorted(Comparator.comparingInt(EventCardId::index))
                    .toList();
            cards.keySet().removeAll(named.subList(0, count));
        });
    }
}
