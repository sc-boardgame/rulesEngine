package engine.reduce;

import engine.command.Rejection;
import java.util.Objects;

/**
 * The outcome of {@code reduce}: a command is either <b>accepted</b> — yielding the next state,
 * events, and open requests — or <b>rejected</b> with a typed reason (architecture.md §3).
 *
 * <p>Modelling this as a sealed type (rather than throwing, or returning a bare {@link ReduceResult}
 * that silently no-ops on invalid input) forces callers to handle refusal explicitly and keeps the
 * rejection's governing {@link Rejection#rule() rule ID} in the type system.
 */
public sealed interface ReduceOutcome permits ReduceOutcome.Accepted, ReduceOutcome.Rejected {

    /** The command was accepted; {@code result} holds the next state, events, and open requests. */
    record Accepted(ReduceResult result) implements ReduceOutcome {
        public Accepted {
            Objects.requireNonNull(result, "result");
        }
    }

    /** The command was refused; {@code rejection} carries the typed reason and its rule ID. */
    record Rejected(Rejection rejection) implements ReduceOutcome {
        public Rejected {
            Objects.requireNonNull(rejection, "rejection");
        }
    }
}
