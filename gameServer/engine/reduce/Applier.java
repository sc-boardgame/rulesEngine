package engine.reduce;

import engine.event.Event;
import engine.query.ExecutionTurnQuery;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Rng;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The deterministic fold: {@code state + event -> state'}, no rule evaluation, no I/O
 * (architecture.md §3.1). Owns every push/pop/rewrite of the {@link Flow#stack()}, keyed purely
 * on the event being folded and the prior {@link Flow} — {@code decide} only ever reads the
 * stack, never computes its next shape.
 */
public final class Applier {

    /** {@code RuleId.PLAN_BG_010}: each player places exactly four orders per round. */
    private static final int ORDERS_PER_PLAYER = 4;

    private Applier() {
    }

    public static GameState apply(GameState state, Event event) {
        GameState next = applyEvent(state, event);
        return event.rngAfter().map(rng -> withRng(next, rng)).orElse(next);
    }

    private static GameState applyEvent(GameState state, Event event) {
        return switch (event) {
            case Event.OrderPlaced placed -> applyOrderPlaced(state, placed);
            case Event.OrderExecuted executed -> applyOrderExecuted(state, executed);
            case Event.ExecutionPhaseBegan began -> applyExecutionPhaseBegan(state, began);
        };
    }

    /**
     * Records the placed {@link Order} and appends it to the top of {@code planet}'s stack in
     * {@code orderStacks} ({@code RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}: new orders
     * always go on top, LIFO placement — a pure append, no height computation), and advances the
     * {@code PlanningFrame}'s pending schedule ({@code RuleId.PLAN_BG_020}'s clockwise cycling).
     * If the stack is empty, this is the round's first placement: pushes a fresh
     * {@code PlanningFrame} whose {@code pending} is the full {@code turnOrder × 4} schedule
     * ({@code RuleId.PLAN_BG_010}) minus the slot this placement just filled. If a
     * {@code PlanningFrame} is already on top, the placer (already validated by {@code decide} as
     * its {@code pending} head) is removed from it. This never pushes {@code Frame.ExecutionFrame}
     * itself, even when {@code pending} ends up empty — {@code decide} is the one that judges "the
     * round's last placement" and emits a separate {@code Event.ExecutionPhaseBegan} for
     * {@link #applyExecutionPhaseBegan} to fold (architecture.md §3.1); in real command processing
     * that event is always folded immediately after this one, in the same command's event list.
     */
    private static GameState applyOrderPlaced(GameState state, Event.OrderPlaced event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();

        PVector<PlayerId> pending;
        if (stack.isEmpty()) {
            pending = fullPlacementSchedule(flow.turnOrder()).minus(0);
        } else {
            Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
            pending = frame.pending().minus(0);
        }

        Frame.PlanningFrame newFrame = new Frame.PlanningFrame(pending);
        PVector<Frame> newStack = stack.isEmpty() ? stack.plus(0, newFrame) : stack.with(0, newFrame);

        OrderId id = event.id();
        PlanetId planet = event.planet();
        PMap<OrderId, Order> newOrders = state.orders().plus(id, new Order(id, planet));
        PVector<OrderId> existingStack = state.orderStacks().get(planet);
        PVector<OrderId> updatedStack =
                (existingStack == null ? TreePVector.<OrderId>empty() : existingStack).plus(id);
        PMap<PlanetId, PVector<OrderId>> newOrderStacks = state.orderStacks().plus(planet, updatedStack);

        return withOrderStacks(
                withOrders(
                        withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack)),
                        newOrders),
                newOrderStacks);
    }

    /**
     * Replaces the top of the flow stack with a fresh {@code Frame.ExecutionFrame} naming {@code
     * event.firstPlayer()} as current ({@code RuleId.EXEC_BG_010}) — {@code GameState}'s root
     * frame is always present, never an empty stack, so this transitions in place rather than
     * popping to nothing. Purely mechanical: the judgment that Execution begins was already made
     * by {@code decide} when it emitted this event (architecture.md §3.1).
     */
    private static GameState applyExecutionPhaseBegan(GameState state, Event.ExecutionPhaseBegan event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame executionFrame = new Frame.ExecutionFrame(event.firstPlayer());
        PVector<Frame> newStack = stack.isEmpty() ? stack.plus(0, executionFrame) : stack.with(0, executionFrame);
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Removes the executed order from {@code GameState.orders} and pops it off {@code planet}'s
     * stack in {@code orderStacks} ({@code RuleId.EXEC_BG_030}: the token "returns to the play
     * area", revealing the next order below), then advances the {@code Frame.ExecutionFrame}'s
     * {@code current} to the next player in {@code Flow.turnOrder} who still has orders left
     * ({@code RuleId.EXEC_BG_010}/{@code RuleId.EXEC_BG_080} — via {@code
     * ExecutionTurnQuery.nextTurn}, evaluated against the state with this order already removed).
     */
    private static GameState applyOrderExecuted(GameState state, Event.OrderExecuted event) {
        OrderId id = event.order();
        PlanetId planet = event.planet();

        PMap<OrderId, Order> newOrders = state.orders().minus(id);
        PVector<OrderId> existingStack = state.orderStacks().get(planet);
        PVector<OrderId> updatedStack = existingStack.minus(existingStack.size() - 1);
        PMap<PlanetId, PVector<OrderId>> newOrderStacks = state.orderStacks().plus(planet, updatedStack);

        GameState afterRemoval = withOrderStacks(withOrders(state, newOrders), newOrderStacks);

        Frame.ExecutionFrame executionFrame = (Frame.ExecutionFrame) state.flow().stack().get(0);
        PlayerId next = ExecutionTurnQuery.nextTurn(afterRemoval, executionFrame.current());
        PVector<Frame> newStack = state.flow().stack().with(0, new Frame.ExecutionFrame(next));

        Flow flow = state.flow();
        return withFlow(afterRemoval, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /** The flattened, repeating clockwise cycle of every placement in the round ({@code RuleId.PLAN_BG_020}). */
    private static PVector<PlayerId> fullPlacementSchedule(PVector<PlayerId> turnOrder) {
        PVector<PlayerId> schedule = TreePVector.empty();
        for (int cycle = 0; cycle < ORDERS_PER_PLAYER; cycle++) {
            for (PlayerId player : turnOrder) {
                schedule = schedule.plus(player);
            }
        }
        return schedule;
    }

    private static GameState withFlow(GameState state, Flow flow) {
        return new GameState(
                flow,
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    private static GameState withOrders(GameState state, PMap<OrderId, Order> orders) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                orders,
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    private static GameState withOrderStacks(GameState state, PMap<PlanetId, PVector<OrderId>> orderStacks) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                orderStacks,
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    private static GameState withRng(GameState state, Rng rng) {
        return new GameState(
                state.flow(),
                rng,
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }
}
