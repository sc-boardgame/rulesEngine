package engine.view;

import engine.event.Event;
import engine.state.PlayerId;

/**
 * Redacts an {@link Event} for {@code viewer} (architecture.md §6) — the same "who can see what"
 * mechanism {@link PlayerView} uses for bootstrap/reconnect, so the two channels can never drift
 * apart. {@code viewer} is threaded through for future event types whose redaction genuinely
 * depends on who's asking (e.g. a hand-size reveal); {@code OrderPlaced} doesn't need it today —
 * {@code PLAN-BG-060} hides a face-down order's type from every viewer uniformly, including its
 * own owner (architecture.md §6). {@code OrderRevealed}/{@code OrderReturned} don't need it
 * either — {@code EXEC-BG-030} reveals the order fully for every viewer. Nor does {@code
 * ExecutionPhaseBegan}/{@code ExecutionTurnAdvanced} — whose turn it is is always public. {@code
 * EventCardDrawn} doesn't need it either — {@code EXEC-BG-060} hides the drawn card from every
 * viewer uniformly, including the drawer himself, the same "hidden from its own owner too"
 * treatment {@code OrderPlaced} gets. Nor do {@code BuildingStarted}/{@code BuildStepAdvanced} —
 * {@code BLD-BG-020}/{@code BLD-BG-030} make committing to a Build order and its sub-step cursor
 * fully public for every viewer, same as the order's own reveal.
 */
public final class EventRedactor {

    private EventRedactor() {
    }

    public static RedactedEvent redact(Event event, PlayerId viewer) {
        return switch (event) {
            case Event.OrderPlaced placed -> new RedactedEvent.OrderPlaced(
                    placed.id().owner(), placed.planet());
            case Event.ExecutionPhaseBegan began -> new RedactedEvent.ExecutionPhaseBegan(
                    began.firstPlayer());
            case Event.OrderRevealed revealed -> new RedactedEvent.OrderRevealed(
                    revealed.order().owner(), revealed.order().type(), revealed.planet());
            case Event.OrderReturned returned -> new RedactedEvent.OrderReturned(
                    returned.order().owner(), returned.planet());
            case Event.ExecutionTurnAdvanced advanced -> new RedactedEvent.ExecutionTurnAdvanced(
                    advanced.next());
            case Event.EventCardDrawn drawn -> new RedactedEvent.EventCardDrawn(drawn.player());
            case Event.BuildingStarted started -> new RedactedEvent.BuildingStarted(
                    started.order().owner(), started.planet(), started.step());
            case Event.BuildStepAdvanced advanced -> new RedactedEvent.BuildStepAdvanced(
                    advanced.order().owner(), advanced.step());
        };
    }
}
