package engine.query;

import engine.catalog.Faction;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Planet;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.SetupStep;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * Pure reads over {@link GameState} for {@code SetupStep.CHOOSE_FACTIONS} ({@code RuleId.SET_BG_020},
 * M6.3) — mirrors {@code EventCardTurnQuery}'s "derive, don't materialize" house style: whose turn
 * it is to choose is always recomputable from {@code state.players()} alone (docs/plans/
 * m6-setup-galaxy-plan.md's M6.2 bootstrap leaves every seat absent from that map until he
 * chooses — "never minted until real," the same discipline {@code GAL-BG-020}'s undrawn planets
 * follow), so {@code Frame.SetupFrame} needs no extra field at all to track it.
 */
public final class SetupQuery {

    private SetupQuery() {
    }

    /**
     * Whoever, in seating order from {@code Flow.firstPlayer}, has no {@code Player} entry yet —
     * empty once every seat in {@code Flow.turnOrder} has chosen (the step should already have
     * advanced past {@code CHOOSE_FACTIONS} by then).
     */
    public static Optional<PlayerId> currentFactionChooser(GameState state) {
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            if (!state.players().containsKey(player)) {
                return Optional.of(player);
            }
        }
        return Optional.empty();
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
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_070} (M6.5): whoever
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
        int expectedRemaining;
        PVector<PlayerId> order;
        if (setupFrame.step() == SetupStep.PLACE_PLANETS_ROUND_1) {
            expectedRemaining = 2;
            order = RoundQuery.seatingOrder(state);
        } else if (setupFrame.step() == SetupStep.PLACE_PLANETS_ROUND_2) {
            expectedRemaining = 1;
            order = RoundQuery.reverseSeatingOrder(state);
        } else {
            return Optional.empty();
        }
        for (PlayerId player : order) {
            if (planetsStillInHand(state, player) == expectedRemaining) {
                return Optional.of(player);
            }
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.GAL_BG_100} (M6.6): whoever currently owes a {@code Command.PlaceZAxisRoute} —
     * the head of {@code Frame.SetupFrame.pendingZAxisRoutePlacement}, empty once every player has
     * attempted his one route (placed or bounced per {@code GAL-BG-120} alike), or while the stack's
     * root frame isn't a {@code Frame.SetupFrame} at {@code SetupStep.PLACE_Z_AXIS_ROUTES} at all.
     * Unlike {@link #currentPlanetPlacer}, this cannot be derived from any other persistent state
     * fact — see {@code Frame.SetupFrame.pendingZAxisRoutePlacement}'s own Javadoc for why the queue
     * itself has to be stored.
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
     * {@code RuleId.GAL_BG_140} (M6.7): whoever, in seating order from {@code Flow.firstPlayer},
     * owns no {@link engine.state.Transport} yet — empty once every seat has placed his starting
     * forces, or while the stack's root frame isn't a {@code Frame.SetupFrame} at {@code
     * SetupStep.PLACE_STARTING_FORCES} at all. Unlike {@link #currentZAxisRoutePlacer}, this needs
     * no stored queue: {@code GAL-BG-140} grants each player exactly one starting transport, and
     * nothing before this step can ever create one, so "owns a transport" is exactly "has already
     * taken his turn here" — the same "derive, don't materialize" reasoning {@link
     * #currentFactionChooser} already established for this same reason (a per-seat fact that
     * either holds or doesn't, with no partial-progress state to track).
     */
    public static Optional<PlayerId> currentStartingForcesPlacer(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)
                || setupFrame.step() != SetupStep.PLACE_STARTING_FORCES) {
            return Optional.empty();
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
}
