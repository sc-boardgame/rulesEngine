package engine.reduce;

import engine.event.Event;
import engine.event.Event.PhaseAdvanced;
import engine.event.Event.TurnPassed;
import engine.rules.RoundStructure;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.Frame.PhaseFrame;
import engine.state.Frame.TurnFrame;
import engine.state.GameState;
import engine.state.InputRequest;
import engine.state.InputRequest.AwaitTurnAction;
import engine.state.PlayerId;
import java.util.List;
import org.pcollections.PStack;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The deterministic fold (architecture.md §3.1): given a state and one {@link Event}, produces
 * the next {@link GameState}. No rule evaluation, no I/O, and no randomness of its own — the only
 * thing it ever does with the seeded {@code Rng} is install the snapshot an event already carries
 * via {@link Event#rngAfter()}; it never calls {@code Prng} itself. {@code apply} owns every
 * push/pop/rewrite of the {@link Flow}'s {@link Frame} stack, keyed purely on the event type and
 * the prior {@code Flow}; {@link Decider} only ever reads that stack.
 */
public final class Applier {

    private Applier() {
    }

    /** Folds a whole event list (the result of one {@code decide} call) into the next state. */
    public static GameState applyAll(GameState state, List<Event> events) {
        GameState result = state;
        for (Event event : events) {
            result = apply(result, event);
        }
        return result;
    }

    /** Folds one event into the next state. */
    public static GameState apply(GameState state, Event event) {
        GameState next = switch (event) {
            case TurnPassed turnPassed -> applyTurnPassed(state, turnPassed);
            case PhaseAdvanced phaseAdvanced -> applyPhaseAdvanced(state, phaseAdvanced);
        };
        return event.rngAfter()
                .map(rng -> new GameState(next.entities(), next.flow(), rng, next.ruleset(), next.visibility(),
                        next.nextOrderSeq()))
                .orElse(next);
    }

    /**
     * Pops the {@link TurnFrame}; hands the turn to the next pending player, or — when that
     * empties the phase's pending list — leaves the stack for the paired {@link PhaseAdvanced}
     * event (always decided alongside {@code TurnPassed} in that case) to rebuild.
     */
    private static GameState applyTurnPassed(GameState state, TurnPassed event) {
        Flow flow = state.flow();
        PStack<Frame> afterTurn = flow.stack().minus(0);
        if (afterTurn.isEmpty() || !(afterTurn.get(0) instanceof PhaseFrame phase)) {
            throw new IllegalStateException(
                    "malformed flow: a TurnFrame must sit atop a PhaseFrame, found " + afterTurn);
        }
        PStack<Frame> below = afterTurn.minus(0);

        PVector<PlayerId> remaining = phase.pending().minus(event.player());
        if (remaining.isEmpty()) {
            Flow nextFlow = new Flow(flow.phase(), flow.round(), flow.firstPlayer(), flow.turnOrder(),
                    flow.activePlayer(), below, TreePVector.empty());
            return new GameState(state.entities(), nextFlow, state.rng(), state.ruleset(), state.visibility(),
                    state.nextOrderSeq());
        }

        PlayerId next = remaining.get(0);
        PStack<Frame> nextStack = below
                .plus(new PhaseFrame(phase.phase(), remaining))
                .plus(new TurnFrame(next));
        Flow nextFlow = new Flow(flow.phase(), flow.round(), flow.firstPlayer(), flow.turnOrder(),
                next, nextStack, TreePVector.<InputRequest>singleton(new AwaitTurnAction(next)));
        return new GameState(state.entities(), nextFlow, state.rng(), state.ruleset(), state.visibility(),
                state.nextOrderSeq());
    }

    /**
     * Rebuilds the stack for the new phase on top of whatever {@code TurnPassed} left beneath it:
     * seeds every player pending again, first player first (REGR-BG-190 rotation arrives at M5).
     */
    private static GameState applyPhaseAdvanced(GameState state, PhaseAdvanced event) {
        Flow flow = state.flow();
        int nextRound = RoundStructure.beginsNewRound(event.from()) ? flow.round() + 1 : flow.round();
        PlayerId first = flow.turnOrder().get(0);
        PStack<Frame> nextStack = flow.stack()
                .plus(new PhaseFrame(event.to(), flow.turnOrder()))
                .plus(new TurnFrame(first));
        Flow nextFlow = new Flow(event.to(), nextRound, flow.firstPlayer(), flow.turnOrder(),
                first, nextStack, TreePVector.<InputRequest>singleton(new AwaitTurnAction(first)));
        return new GameState(state.entities(), nextFlow, state.rng(), state.ruleset(), state.visibility(),
                state.nextOrderSeq());
    }
}
