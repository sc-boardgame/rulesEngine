package engine.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import engine.event.Event;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import org.junit.jupiter.api.Test;

/**
 * {@code RuleId.PLAN_BG_060}: a face-down ({@code RuleId.PLAN_BG_030}) order's type is redacted
 * uniformly for every viewer, including its own owner (architecture.md §6) — {@code
 * EventRedactor} never branches on {@code viewer} for {@code OrderPlaced}.
 */
class EventRedactorTest {

    private static final Event.OrderPlaced ORDER_PLACED = new Event.OrderPlaced(
            new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR, 0);

    @Test
    void aNonOwnerSeesOnlyTheOwnerAndStackPosition() {
        RedactedEvent redacted = EventRedactor.redact(ORDER_PLACED, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.OrderPlaced(GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR, 0),
                redacted);
    }

    @Test
    void theOwnerAlsoSeesOnlyTheOwnerAndStackPositionNeverTheType() {
        RedactedEvent redacted = EventRedactor.redact(ORDER_PLACED, GameStateFixtures.KERRIGAN);

        assertEquals(
                new RedactedEvent.OrderPlaced(GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR, 0),
                redacted);
    }
}
