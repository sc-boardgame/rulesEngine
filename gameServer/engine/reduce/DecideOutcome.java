package engine.reduce;

import engine.command.Rejection;
import engine.event.Event;
import java.util.List;
import java.util.Objects;

/**
 * The outcome of {@link Decider#decide}: a command is either <b>decided</b> — yielding the domain
 * facts it produces, as events, and nothing else — or <b>refused</b> with a typed reason
 * (architecture.md §3.1). Unlike {@link ReduceOutcome}, the accepted case here never carries a
 * {@code GameState}: {@code decide} evaluates rules and reads state, but never produces it —
 * that is {@link Applier}'s job alone.
 */
public sealed interface DecideOutcome permits DecideOutcome.Decided, DecideOutcome.Refused {

    /** The command was legal; {@code events} are the domain facts it produced, in order. */
    record Decided(List<Event> events) implements DecideOutcome {
        public Decided {
            events = List.copyOf(events);
        }
    }

    /** The command was refused; {@code rejection} carries the typed reason and its rule ID. */
    record Refused(Rejection rejection) implements DecideOutcome {
        public Refused {
            Objects.requireNonNull(rejection, "rejection");
        }
    }
}
