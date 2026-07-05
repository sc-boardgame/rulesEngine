package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.event.Event;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.OrderType;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * Apply-fold tests (CLAUDE.md layered tests, architecture.md §3.1): given a state and an event,
 * {@link Applier#apply} produces exactly the expected next state, independent of whether {@link
 * Decider#decide} would ever legally produce that event. Covers {@code Applier}'s ownership of
 * every push/pop/rewrite of the {@code Flow} stack for {@code OrderPlaced} ({@code PLAN-BG-010}/
 * {@code PLAN-BG-020}).
 */
class ApplierTest {

    @Test
    void firstPlacementOfTheRoundPushesTheFullFourCycleScheduleMinusTheFirstSlot() {
        GameState state = GameStateFixtures.twoPlayerRoundStart(); // stack: empty

        GameState next = Applier.apply(state, new Event.OrderPlaced(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR));

        assertEquals(1, next.flow().stack().size());
        Frame.PlanningFrame frame = (Frame.PlanningFrame) next.flow().stack().get(0);
        assertEquals(
                TreePVector.from(java.util.List.of(
                        GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR,
                        GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN,
                        GameStateFixtures.RAYNOR)),
                frame.pending());
    }

    @Test
    void placingInsertsTheOrderIntoState() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);

        GameState next = Applier.apply(state, new Event.OrderPlaced(id, GameStateFixtures.CHAR));

        assertEquals(new Order(id, GameStateFixtures.CHAR), next.orders().get(id));
        assertEquals(TreePVector.singleton(id), next.orderStacks().get(GameStateFixtures.CHAR));
    }

    /**
     * {@code decide}, not {@code Applier}, judges "the round's last placement" (architecture.md
     * §3.1) — folding {@code Event.OrderPlaced} alone, even for the round's last pending slot,
     * only ever advances the {@code PlanningFrame}'s pending schedule; it never pushes {@code
     * Frame.ExecutionFrame} itself. That only happens once {@code Event.ExecutionPhaseBegan} is
     * folded too, in a separate step (see {@link #executionPhaseBeganReplacesTheTopFrameWithAnExecutionFrame()}).
     */
    @Test
    void theLastPendingPlacementLeavesAnEmptyPendingPlanningFrameNotAnExecutionFrame() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // pending: 7 remaining, head RAYNOR
        for (var player : java.util.List.of(
                GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR,
                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN)) {
            state = Applier.apply(state, new Event.OrderPlaced(
                    new OrderId(player, OrderType.BUILD, false, 99), GameStateFixtures.CHAR));
        }
        assertEquals(1, state.flow().stack().size()); // one placement left: RAYNOR

        GameState next = Applier.apply(state, new Event.OrderPlaced(
                new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 100), GameStateFixtures.CHAR));

        assertEquals(1, next.flow().stack().size());
        Frame.PlanningFrame frame = assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(0));
        assertTrue(frame.pending().isEmpty());
    }

    /**
     * {@code RuleId.EXEC_BG_010}: fixes Gap 1 (m4-build-order-plan.md) properly this time —
     * folding {@code Event.ExecutionPhaseBegan} is what pushes the first {@code
     * Frame.ExecutionFrame}, naming {@code firstPlayer} as current, replacing whatever frame
     * (an empty-pending {@code PlanningFrame} in real command processing) previously sat on top.
     */
    @Test
    void executionPhaseBeganReplacesTheTopFrameWithAnExecutionFrame() {
        GameState state = GameStateFixtures.twoPlayerMidGame();

        GameState next = Applier.apply(state, new Event.ExecutionPhaseBegan(GameStateFixtures.KERRIGAN));

        assertEquals(1, next.flow().stack().size());
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertEquals(GameStateFixtures.KERRIGAN, executionFrame.current());
    }

    @Test
    void applyNeverMutatesTheInputState() {
        GameState state = GameStateFixtures.twoPlayerMidGame();
        Frame originalStack = state.flow().stack().get(0);
        var originalOrders = state.orders();
        var originalOrderStacks = state.orderStacks();

        Applier.apply(state, new Event.OrderPlaced(
                new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0), GameStateFixtures.TARSONIS));

        assertEquals(originalStack, state.flow().stack().get(0));
        assertEquals(originalOrders, state.orders());
        assertEquals(originalOrderStacks, state.orderStacks());
    }

    @Test
    void applyLeavesEveryOtherFieldOfStateUntouched() {
        GameState state = GameStateFixtures.twoPlayerMidGame();

        GameState next = Applier.apply(state, new Event.OrderPlaced(
                new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0), GameStateFixtures.TARSONIS));

        assertEquals(state.rng(), next.rng());
        assertEquals(state.ruleset(), next.ruleset());
        assertEquals(state.players(), next.players());
        assertEquals(state.units(), next.units());
    }

    /**
     * {@code RuleId.EXEC_BG_030}: executing an order removes it from {@code GameState.orders} and
     * pops it off its planet's stack, revealing the next order below.
     */
    @Test
    void executingAnOrderRemovesItAndRevealsTheNextBelow() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // CHAR bottom-to-top: index 0,1,2,3

        GameState next = Applier.apply(state, new Event.OrderExecuted(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3), GameStateFixtures.CHAR));

        assertFalse(next.orders().containsKey(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3)));
        assertEquals(
                TreePVector.from(java.util.List.of(
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0),
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1),
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 2))),
                next.orderStacks().get(GameStateFixtures.CHAR));
    }

    @Test
    void executingTheLastOrderOnAPlanetLeavesAnEmptyStackThere() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        for (int i = 3; i >= 1; i--) {
            state = Applier.apply(state, new Event.OrderExecuted(
                    new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, i), GameStateFixtures.CHAR));
        }

        GameState next = Applier.apply(state, new Event.OrderExecuted(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR));

        assertTrue(next.orderStacks().get(GameStateFixtures.CHAR).isEmpty());
    }

    /** {@code RuleId.EXEC_BG_010}: execution hands the cursor to the next player in {@code turnOrder}. */
    @Test
    void executionAdvancesTheCursorToTheNextPlayerInTurnOrder() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN

        GameState next = Applier.apply(state, new Event.OrderExecuted(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3), GameStateFixtures.CHAR));

        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertEquals(GameStateFixtures.RAYNOR, executionFrame.current());
    }

    /**
     * {@code RuleId.EXEC_BG_080}: once a player has no orders left at all, he's never obstructed
     * — his turn is simply skipped, with no obstruction logic (that's {@code EXEC-BG-070}, M4.3
     * scope) involved.
     */
    @Test
    void aPlayerWithNoOrdersLeftIsSkippedWithoutObstructionLogic() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.CHAR, 3)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN))
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1), GameStateFixtures.CHAR)
                .build(); // Raynor already has zero orders left; only Kerrigan has any remaining

        GameState next = Applier.apply(state, new Event.OrderExecuted(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1), GameStateFixtures.CHAR));

        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertEquals(GameStateFixtures.KERRIGAN, executionFrame.current(),
                "Raynor has no orders left at all, so EXEC-BG-080 skips straight back to Kerrigan");
    }

    @Test
    void applyingOrderExecutedNeverMutatesTheInputState() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        var originalOrders = state.orders();
        var originalOrderStacks = state.orderStacks();
        Frame originalFrame = state.flow().stack().get(0);

        Applier.apply(state, new Event.OrderExecuted(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3), GameStateFixtures.CHAR));

        assertEquals(originalOrders, state.orders());
        assertEquals(originalOrderStacks, state.orderStacks());
        assertEquals(originalFrame, state.flow().stack().get(0));
    }
}
