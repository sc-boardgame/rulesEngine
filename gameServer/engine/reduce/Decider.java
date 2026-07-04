package engine.reduce;

import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.event.Event.OrderPlaced;
import engine.event.Event.PhaseAdvanced;
import engine.query.OrderPlacement;
import engine.reduce.DecideOutcome.Decided;
import engine.reduce.DecideOutcome.Refused;
import engine.rules.RoundStructure;
import engine.rules.RuleId;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.Frame.PhaseFrame;
import engine.state.Frame.TurnFrame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.OrderStack;
import engine.state.OrderType;
import engine.state.Phase;
import engine.state.PlayerId;
import java.util.ArrayList;
import java.util.List;
import org.pcollections.PStack;
import org.pcollections.PVector;

/**
 * Rule evaluation (architecture.md §3.1): given a state and a command, decides whether it is
 * legal and, if so, exactly which domain-level facts it produces — as a list of {@link Event}s,
 * never as a new {@link GameState}. {@code decide} reads the {@link Flow} stack to know which
 * facts currently hold (e.g. "the PhaseFrame's pending list is now empty, so also assert
 * PhaseAdvanced") but never computes the resulting stack shape itself — that is entirely
 * {@link Applier}'s job.
 *
 * <p>Every branch is an exhaustive pattern-match over the sealed {@link Frame} and {@link Command}
 * types, so a new frame or command type will not compile until it is handled here
 * (architecture.md §2). At M3 the machine drives the Planning Phase: a {@link TurnFrame} sits on
 * top of the stack while a player's order placement is awaited; {@link Command.PlaceOrder} yields
 * an {@link OrderPlaced}, plus a {@link PhaseAdvanced} when that empties the {@link PhaseFrame}'s
 * pending list (four clockwise cycles complete, PLAN-BG-020).
 *
 * <p>This is a single, direct pure computation, not a loop: at M3 no fact depends on another
 * fact's just-settled outcome, so there is nothing yet for the cascade-loop described in
 * architecture.md §3.1 to do. That loop is an internal-only addition to this class, introduced
 * only when a real rule needs it (M6's setup shuffles at the earliest).
 */
public final class Decider {

    private Decider() {
    }

    /** Evaluates one command, returning either the resulting facts or a typed rejection. */
    public static DecideOutcome decide(GameState state, Command command) {
        Flow flow = state.flow();
        PStack<Frame> stack = flow.stack();
        if (stack.isEmpty()) {
            // Nothing is awaiting input, so no command can be satisfied.
            return refused(new Rejection.NothingToResolve(RoundStructure.PHASE_ORDER));
        }
        Frame top = stack.get(0);
        return switch (top) {
            case TurnFrame turn -> decideTurn(state, turn, command);
            // A PhaseFrame on top means the machine is not awaiting a player's command directly;
            // decide always finds a TurnFrame on top when something is awaited, so this only
            // happens for a command that arrives when no turn is open.
            case PhaseFrame ignored -> refused(new Rejection.UnexpectedCommand(command, RuleId.RND_BG_020));
        };
    }

    /** Evaluates a command while {@code turn}'s player is being awaited. */
    private static DecideOutcome decideTurn(GameState state, TurnFrame turn, Command command) {
        return switch (command) {
            case Command.PlaceOrder place -> {
                if (!place.player().equals(turn.player())) {
                    // RND-BG-030: players act in turn; a command from anyone else is refused.
                    yield refused(new Rejection.NotActivePlayer(place.player(), RuleId.RND_BG_030));
                }
                // Special orders (SPECIAL_*) are gated on R&D modules (PLAN-BG-070) and are out of
                // scope until M4; only the three base order types are placeable now (PLAN-BG-010).
                if (place.type() != OrderType.BUILD && place.type() != OrderType.MOBILIZE
                        && place.type() != OrderType.RESEARCH) {
                    yield refused(new Rejection.UnexpectedCommand(command, RuleId.PLAN_BG_010));
                }
                if (!OrderPlacement.canPlaceOrder(state, place.player(), place.planet())) {
                    yield refused(new Rejection.NoFriendlyPresence(RuleId.PLAN_BG_040));
                }
                yield decidePlacement(state, turn, place);
            }
        };
    }

    /**
     * The facts a legal {@code PlaceOrder} produces: always an {@code OrderPlaced} recording the
     * new order's deterministic id and its position on the target planet's stack (PLAN-BG-050,
     * PLAN-BG-080 — bottom-first), plus {@code PhaseAdvanced} when it empties the current phase's
     * pending list (RND-BG-020's fixed phase order, completing PLAN-BG-020's four clockwise
     * cycles).
     */
    private static DecideOutcome decidePlacement(GameState state, TurnFrame turn, Command.PlaceOrder place) {
        Flow flow = state.flow();
        PStack<Frame> afterTurn = flow.stack().minus(0);
        if (afterTurn.isEmpty() || !(afterTurn.get(0) instanceof PhaseFrame phase)) {
            throw new IllegalStateException(
                    "malformed flow: a TurnFrame must sit atop a PhaseFrame, found " + afterTurn);
        }

        List<Event> events = new ArrayList<>();

        OrderStack existing = state.entities().orderStacks().get(place.planet());
        int stackPosition = existing == null ? 0 : existing.orders().size();
        // PLAN-BG-010 (RuleId.PLAN_BG_010): the order's id is minted deterministically from the
        // per-state counter, so a replay re-mints the same ids.
        OrderId id = new OrderId("o" + state.nextOrderSeq());
        events.add(new OrderPlaced(id, place.player(), place.planet(), place.type(), stackPosition));

        PVector<PlayerId> remaining = phase.pending().minus(place.player());
        if (remaining.isEmpty()) {
            // PLAN-BG-020 (RuleId.PLAN_BG_020): every player has completed their four
            // clockwise-cycle placements this phase — advance to the next phase in the fixed
            // RND-BG-020 order.
            Phase from = flow.phase();
            events.add(new PhaseAdvanced(from, RoundStructure.nextPhase(from)));
        }
        return new Decided(events);
    }

    private static Refused refused(Rejection rejection) {
        return new Refused(rejection);
    }
}
