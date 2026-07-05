package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.event.Event;
import engine.state.Frame;
import engine.state.GameState;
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

    @Test
    void theLastPendingPlacementPopsThePlanningFrame() {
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

        assertTrue(next.flow().stack().isEmpty());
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
}
