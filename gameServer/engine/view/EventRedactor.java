package engine.view;

import engine.event.Event;
import engine.state.PlayerId;

/**
 * Redacts an {@link Event} for {@code viewer} (architecture.md §6) — the same "who can see what"
 * mechanism {@link PlayerView} uses for bootstrap/reconnect, so the two channels can never drift
 * apart. {@code viewer} is threaded through for future event types whose redaction genuinely
 * depends on who's asking (e.g. a hand-size reveal); {@code OrderPlaced} doesn't need it today —
 * {@code PLAN-BG-060} hides a face-down order's type from every viewer uniformly, including its
 * own owner (architecture.md §6). {@code OrderExecuted} doesn't need it either — {@code
 * EXEC-BG-030} reveals it fully for every viewer. Nor does {@code ExecutionPhaseBegan} — whose
 * turn it is to execute first is always public. {@code EventCardDrawn} doesn't need it either —
 * {@code EXEC-BG-060} hides the drawn card from every viewer uniformly, including the drawer
 * himself, the same "hidden from its own owner too" treatment {@code OrderPlaced} gets.
 */
public final class EventRedactor {

    private EventRedactor() {
    }

    public static RedactedEvent redact(Event event, PlayerId viewer) {
        return switch (event) {
            case Event.OrderPlaced placed -> new RedactedEvent.OrderPlaced(
                    placed.id().owner(), placed.planet());
            case Event.OrderExecuted executed -> new RedactedEvent.OrderExecuted(
                    executed.order().owner(), executed.order().type(), executed.planet(), executed.next());
            case Event.ExecutionPhaseBegan began -> new RedactedEvent.ExecutionPhaseBegan(
                    began.firstPlayer());
            case Event.EventCardDrawn drawn -> new RedactedEvent.EventCardDrawn(drawn.player(), drawn.next());
        };
    }
}
