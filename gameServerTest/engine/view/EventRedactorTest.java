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
            new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR);

    @Test
    void aNonOwnerSeesOnlyTheOwnerAndStackPosition() {
        RedactedEvent redacted = EventRedactor.redact(ORDER_PLACED, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.OrderPlaced(GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR),
                redacted);
    }

    @Test
    void theOwnerAlsoSeesOnlyTheOwnerAndStackPositionNeverTheType() {
        RedactedEvent redacted = EventRedactor.redact(ORDER_PLACED, GameStateFixtures.KERRIGAN);

        assertEquals(
                new RedactedEvent.OrderPlaced(GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR),
                redacted);
    }

    /**
     * {@code RuleId.EXEC_BG_030}: unlike a face-down {@code OrderPlaced}, executing an order
     * reveals it — every viewer, owner included, sees the real type.
     */
    @Test
    void executingAnOrderRevealsItsTypeToEveryViewer() {
        Event.OrderExecuted executed = new Event.OrderExecuted(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR);

        RedactedEvent forNonOwner = EventRedactor.redact(executed, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(executed, GameStateFixtures.KERRIGAN);

        RedactedEvent.OrderExecuted expected = new RedactedEvent.OrderExecuted(
                GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.CHAR);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.EXEC_BG_010}: whose turn it is to execute first is always public. */
    @Test
    void executionPhaseBeganIsFullyVisibleToEveryViewer() {
        Event.ExecutionPhaseBegan began = new Event.ExecutionPhaseBegan(GameStateFixtures.KERRIGAN);

        RedactedEvent forNonFirstPlayer = EventRedactor.redact(began, GameStateFixtures.RAYNOR);
        RedactedEvent forFirstPlayer = EventRedactor.redact(began, GameStateFixtures.KERRIGAN);

        RedactedEvent.ExecutionPhaseBegan expected =
                new RedactedEvent.ExecutionPhaseBegan(GameStateFixtures.KERRIGAN);
        assertEquals(expected, forNonFirstPlayer);
        assertEquals(expected, forFirstPlayer);
    }
}
