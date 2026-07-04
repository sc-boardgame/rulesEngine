package engine.reduce;

import engine.command.Command;
import engine.command.Command.Pass;
import engine.command.Rejection;
import engine.event.Event;
import engine.event.Event.PhaseAdvanced;
import engine.event.Event.TurnPassed;
import engine.reduce.DecideOutcome.Decided;
import engine.reduce.DecideOutcome.Refused;
import engine.rules.RoundStructure;
import engine.rules.RuleId;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.Frame.PhaseFrame;
import engine.state.Frame.TurnFrame;
import engine.state.GameState;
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
 * (architecture.md §2). At M2 the machine drives exactly one interaction — a player passing their
 * turn: a {@link TurnFrame} sits on top of the stack while a player's input is awaited;
 * {@link Pass} always yields {@link TurnPassed}, plus a {@link PhaseAdvanced} when that empties
 * the {@link PhaseFrame}'s pending list.
 *
 * <p>This is a single, direct pure computation, not a loop: at M2 no fact depends on another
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
            case Pass pass -> {
                if (!pass.player().equals(turn.player())) {
                    // RND-BG-030: players act in turn; a command from anyone else is refused.
                    yield refused(new Rejection.NotActivePlayer(pass.player(), RuleId.RND_BG_030));
                }
                yield decidePass(state, turn);
            }
        };
    }

    /**
     * The facts a legal {@code Pass} produces: always {@code TurnPassed}, plus
     * {@code PhaseAdvanced} when it empties the current phase's pending list (RND-BG-020's fixed
     * phase order).
     */
    private static DecideOutcome decidePass(GameState state, TurnFrame turn) {
        Flow flow = state.flow();
        PStack<Frame> afterTurn = flow.stack().minus(0);
        if (afterTurn.isEmpty() || !(afterTurn.get(0) instanceof PhaseFrame phase)) {
            throw new IllegalStateException(
                    "malformed flow: a TurnFrame must sit atop a PhaseFrame, found " + afterTurn);
        }

        List<Event> events = new ArrayList<>();
        events.add(new TurnPassed(turn.player()));

        PVector<PlayerId> remaining = phase.pending().minus(turn.player());
        if (remaining.isEmpty()) {
            // Every player has acted: advance to the next phase in the fixed RND-BG-020 order.
            Phase from = flow.phase();
            events.add(new PhaseAdvanced(from, RoundStructure.nextPhase(from)));
        }
        return new Decided(events);
    }

    private static Refused refused(Rejection rejection) {
        return new Refused(rejection);
    }
}
