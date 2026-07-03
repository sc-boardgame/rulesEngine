package engine.reduce;

import engine.command.Command;
import engine.command.Command.Pass;
import engine.command.Rejection;
import engine.event.Event;
import engine.event.Event.PhaseAdvanced;
import engine.event.Event.TurnPassed;
import engine.reduce.ReduceOutcome.Accepted;
import engine.reduce.ReduceOutcome.Rejected;
import engine.rng.Prng;
import engine.rules.RoundStructure;
import engine.rules.RuleId;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.Frame.PhaseFrame;
import engine.state.Frame.TurnFrame;
import engine.state.GameState;
import engine.state.InputRequest;
import engine.state.InputRequest.AwaitTurnAction;
import engine.state.Phase;
import engine.state.PlayerId;
import engine.state.Rng;
import java.util.ArrayList;
import java.util.List;
import org.pcollections.PStack;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The reducer: the pure heart of the flow machine (architecture.md §3, §5). Given a state and a
 * command, it either accepts the command — pushing/popping frames on the resolution stack, threading
 * the seeded RNG, emitting typed events, and producing the next open {@link engine.state.InputRequest}s
 * — or rejects it with a typed reason.
 *
 * <p><b>Purity is non-negotiable</b> (CLAUDE.md): {@code reduce} performs no I/O, never mutates its
 * input, and draws all randomness from the in-state {@link Rng} via {@link Prng}. Every branch is an
 * exhaustive pattern-match over the sealed {@link Frame} and {@link Command} types, so a new frame or
 * command type will not compile until it is handled here (architecture.md §2).
 *
 * <p>At M2 the machine drives exactly one interaction — a player passing their turn — but the shape
 * is the real one: a {@link TurnFrame} sits on top of the stack while a player's input is awaited;
 * accepting {@link Pass} pops it, advances the {@link PhaseFrame} beneath (cycling to the next
 * player, or advancing the phase in the fixed RND-BG-020 order when all have acted), and leaves a
 * fresh {@link TurnFrame} on top with a matching open request.
 */
public final class Reducer {

    private Reducer() {
    }

    /** Applies one command, returning either the accepted result or a typed rejection. */
    public static ReduceOutcome reduce(GameState state, Command command) {
        Flow flow = state.flow();
        PStack<Frame> stack = flow.stack();
        if (stack.isEmpty()) {
            // Nothing is awaiting input, so no command can be satisfied.
            return rejected(new Rejection.NothingToResolve(RoundStructure.PHASE_ORDER));
        }
        Frame top = stack.get(0);
        return switch (top) {
            case TurnFrame turn -> reduceTurn(state, turn, command);
            // A PhaseFrame on top means the machine is not awaiting a player's command directly;
            // the reducer always leaves a TurnFrame on top, so this only happens for a command that
            // arrives when no turn is open.
            case PhaseFrame ignored -> rejected(new Rejection.UnexpectedCommand(command, RuleId.RND_BG_020));
        };
    }

    /** Handles a command while {@code turn}'s player is being awaited. */
    private static ReduceOutcome reduceTurn(GameState state, TurnFrame turn, Command command) {
        return switch (command) {
            case Pass pass -> {
                if (!pass.player().equals(turn.player())) {
                    // RND-BG-030: players act in turn; a command from anyone else is refused.
                    yield rejected(new Rejection.NotActivePlayer(pass.player(), RuleId.RND_BG_030));
                }
                yield acceptPass(state, turn);
            }
        };
    }

    /** The core push/pop/advance: pop the TurnFrame, advance the PhaseFrame, re-open the next turn. */
    private static ReduceOutcome acceptPass(GameState state, TurnFrame turn) {
        Flow flow = state.flow();

        // Thread the seeded RNG through reduce (implementation-plan.md M2: "wire in the seeded Rng
        // threading"). At M2 the drawn value is unused scaffolding that proves the (Rng) ->
        // (value, Rng') plumbing advances state end to end; real consumers (shuffles SET-BG-100,
        // Event draws EXEC-BG-060) arrive in later milestones.
        Rng nextRng = Prng.nextLong(state.rng()).next();

        List<Event> events = new ArrayList<>();
        events.add(new TurnPassed(turn.player()));

        // Pop the TurnFrame; the PhaseFrame beneath it is the one we advance.
        PStack<Frame> afterTurn = flow.stack().minus(0);
        if (afterTurn.isEmpty() || !(afterTurn.get(0) instanceof PhaseFrame phase)) {
            throw new IllegalStateException(
                    "malformed flow: a TurnFrame must sit atop a PhaseFrame, found " + afterTurn);
        }
        PStack<Frame> below = afterTurn.minus(0); // whatever sits under this phase (empty at M2)

        PVector<PlayerId> remaining = phase.pending().minus(turn.player());

        Flow nextFlow;
        if (!remaining.isEmpty()) {
            // Still more players to act this phase: hand the turn to the next of them.
            PlayerId next = remaining.get(0);
            PStack<Frame> nextStack = below
                    .plus(new PhaseFrame(phase.phase(), remaining))
                    .plus(new TurnFrame(next));
            nextFlow = new Flow(flow.phase(), flow.round(), flow.firstPlayer(), flow.turnOrder(),
                    next, nextStack, TreePVector.<InputRequest>singleton(new AwaitTurnAction(next)));
        } else {
            // Every player has acted: advance to the next phase in the RND-BG-020 order and re-seat
            // every player, first player first. (First-player rotation is REGR-BG-190, milestone M5.)
            Phase from = flow.phase();
            Phase to = RoundStructure.nextPhase(from);
            int nextRound = RoundStructure.beginsNewRound(from) ? flow.round() + 1 : flow.round();
            PlayerId first = flow.turnOrder().get(0);
            PStack<Frame> nextStack = below
                    .plus(new PhaseFrame(to, flow.turnOrder()))
                    .plus(new TurnFrame(first));
            nextFlow = new Flow(to, nextRound, flow.firstPlayer(), flow.turnOrder(),
                    first, nextStack, TreePVector.<InputRequest>singleton(new AwaitTurnAction(first)));
            events.add(new PhaseAdvanced(from, to));
        }

        GameState next = new GameState(
                state.entities(), nextFlow, nextRng, state.ruleset(), state.visibility());
        return new Accepted(new ReduceResult(next, events, nextFlow.open()));
    }

    private static Rejected rejected(Rejection rejection) {
        return new Rejected(rejection);
    }
}
