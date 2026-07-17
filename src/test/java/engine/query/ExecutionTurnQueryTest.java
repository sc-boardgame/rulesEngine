package engine.query;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import org.junit.jupiter.api.Test;

/**
 * {@code RuleId.EXEC_BG_070}/{@code EXEC_BG_080}: {@link ExecutionTurnQuery#isObstructed}, a pure
 * predicate restored (M4.7) after being dropped as dead code by M4.3's {@code RevealOrder} split.
 */
class ExecutionTurnQueryTest {

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlanetId PRIDEWATER = new PlanetId("char");

    @Test
    void aPlayerWithNoOrdersLeftIsNotObstructed() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .build();

        assertFalse(ExecutionTurnQuery.isObstructed(state, KERRIGAN),
                "EXEC-BG-080: a finished player is never obstructed, not even vacuously");
    }

    @Test
    void aPlayerWhoseOnlyOrderIsTopOfStackIsNotObstructed() {
        OrderId order = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .order(order, PRIDEWATER)
                .build();

        assertFalse(ExecutionTurnQuery.isObstructed(state, KERRIGAN));
    }

    @Test
    void aPlayerWhoseOnlyOrderIsBuriedIsObstructed() {
        OrderId buried = new OrderId(RAYNOR, OrderType.BUILD, false, 0);
        OrderId onTop = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .order(buried, PRIDEWATER)
                .order(onTop, PRIDEWATER)
                .build();

        assertTrue(ExecutionTurnQuery.isObstructed(state, RAYNOR));
        assertFalse(ExecutionTurnQuery.isObstructed(state, KERRIGAN));
    }

    @Test
    void aPlayerWithOneBuriedOrderAndOneTopOfStackOrderIsNotObstructed() {
        OrderId buried = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        OrderId blocking = new OrderId(RAYNOR, OrderType.BUILD, false, 0);
        OrderId elsewhereOnTop = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .order(buried, PRIDEWATER)
                .order(blocking, PRIDEWATER)
                .order(elsewhereOnTop, PRIDEWATER)
                .build();

        assertFalse(ExecutionTurnQuery.isObstructed(state, KERRIGAN),
                "at least one reachable order is enough, even if another of his is buried");
    }
}
