package engine.reduce;

import engine.event.Event;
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
     * its {@code pending} head) is removed from it; once {@code pending} empties, all eight (four
     * each, two players) placements are done and the frame pops.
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

        PVector<Frame> newStack;
        if (pending.isEmpty()) {
            newStack = stack.isEmpty() ? stack : stack.minus(0);
        } else {
            Frame.PlanningFrame newFrame = new Frame.PlanningFrame(pending);
            newStack = stack.isEmpty() ? stack.plus(0, newFrame) : stack.with(0, newFrame);
        }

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
