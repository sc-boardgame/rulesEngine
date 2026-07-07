package engine;

import engine.command.Rejection;
import engine.event.Event;
import engine.state.GameState;
import java.util.List;

/**
 * The outcome of {@link Engine#reduce} (docs/architecture.md §3/§3.1): either the command was
 * accepted — the next {@code state} plus the typed {@code events} describing what happened — or
 * it was refused, carrying the {@code Rejection} a client needs to know *why*. Deliberately
 * carries no {@code requests}/{@code InputRequest} field: "what's legal next" is never
 * accumulated here, it's always a separate, on-demand {@code legalCommands} call.
 */
public sealed interface ReduceResult {

    record Reduced(GameState state, List<Event> events) implements ReduceResult {
    }

    record Refused(Rejection rejection) implements ReduceResult {
    }
}
