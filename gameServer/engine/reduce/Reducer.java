package engine.reduce;

import engine.command.Command;
import engine.reduce.DecideOutcome.Decided;
import engine.reduce.DecideOutcome.Refused;
import engine.reduce.ReduceOutcome.Accepted;
import engine.reduce.ReduceOutcome.Rejected;
import engine.state.GameState;

/**
 * Composes the two pure functions that make up {@code reduce} (architecture.md §3.1):
 * {@link Decider} evaluates the command into events, or a typed rejection, without ever producing
 * state; {@link Applier} folds those events into the next state without ever evaluating a rule.
 * Neither half depends on the other's internals — this class only wires them together, so the
 * public {@code Engine.reduce} contract is unchanged by the split.
 */
public final class Reducer {

    private Reducer() {
    }

    /** Applies one command, returning either the accepted result or a typed rejection. */
    public static ReduceOutcome reduce(GameState state, Command command) {
        return switch (Decider.decide(state, command)) {
            case Refused refused -> new Rejected(refused.rejection());
            case Decided decided -> {
                GameState next = Applier.applyAll(state, decided.events());
                yield new Accepted(new ReduceResult(next, decided.events(), next.flow().open()));
            }
        };
    }
}
