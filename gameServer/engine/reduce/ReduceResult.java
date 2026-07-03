package engine.reduce;

import engine.event.Event;
import engine.state.GameState;
import engine.state.InputRequest;
import java.util.List;
import java.util.Objects;

/**
 * The result of successfully applying one command (architecture.md §3). Beyond the next
 * {@code state}, it carries:
 *
 * <ul>
 *   <li>{@code events} — typed deltas describing what happened, for clients to animate;</li>
 *   <li>{@code requests} — the interaction backbone: who must act next, and what kind of decision
 *       is expected, because the engine may still be mid-resolution.</li>
 * </ul>
 *
 * <p>This is the accepted-path payload of {@link ReduceOutcome}; a refused command yields a
 * {@link ReduceOutcome.Rejected} instead. The lists are defensively copied and unmodifiable.
 */
public record ReduceResult(GameState state, List<Event> events, List<InputRequest> requests) {

    public ReduceResult(GameState state, List<Event> events, List<InputRequest> requests) {
        this.state = Objects.requireNonNull(state, "state");
        this.events = List.copyOf(events);
        this.requests = List.copyOf(requests);
    }
}
