package engine.reduce.applier;

import engine.event.Event;
import engine.query.RoundQuery;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.Optional;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Planning Phase state transitions ({@code PLAN-BG-*}): the {@code Frame.PlanningFrame} push/
 * rewrite {@code Event.OrderPlaced} folds, and the Planning-to-Execution handoff ({@code
 * Event.ExecutionPhaseBegan}) that follows the round's last placement. See {@code
 * engine.reduce.decider.PlanningDecider} for the rule evaluation these events already passed —
 * this class only ever installs what the event already carries (docs/architecture.md §3.1).
 */
final class PlanningApplier {

    /** {@code RuleId.PLAN_BG_010}: each player places exactly four orders per round. */
    private static final int ORDERS_PER_PLAYER = 4;

    private PlanningApplier() {
    }

    /**
     * Records the placed {@link Order} and appends it to the top of {@code planet}'s stack in
     * {@code orderStacks} ({@code RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}: new orders
     * always go on top, LIFO placement — a pure append, no height computation), and advances the
     * {@code PlanningFrame}'s pending schedule ({@code RuleId.PLAN_BG_020}'s clockwise cycling).
     * If the stack is empty, this is the round's first placement: pushes a fresh
     * {@code PlanningFrame} whose {@code pending} is the full {@code seatingOrder × 4} schedule
     * ({@code RuleId.PLAN_BG_010}), {@code seatingOrder} being {@code turnOrder} rotated to begin
     * at {@code Flow.firstPlayer} ({@link engine.query.RoundQuery#seatingOrder}), minus the slot
     * this placement just filled. If a
     * {@code PlanningFrame} is already on top, the placer (already validated by {@code decide} as
     * its {@code pending} head) is removed from it. This never pushes {@code Frame.ExecutionFrame}
     * itself, even when {@code pending} ends up empty — {@code decide} is the one that judges "the
     * round's last placement" and emits a separate {@code Event.ExecutionPhaseBegan} for
     * {@link #applyExecutionPhaseBegan} to fold (docs/architecture.md §3.1); in real command processing
     * that event is always folded immediately after this one, in the same command's event list.
     */
    static GameState applyOrderPlaced(GameState state, Event.OrderPlaced event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();

        PVector<PlayerId> pending;
        if (stack.isEmpty()) {
            pending = fullPlacementSchedule(RoundQuery.seatingOrder(state)).minus(0);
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

        return Applier.withOrderStacks(
                Applier.withOrders(
                        Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack)),
                        newOrders),
                newOrderStacks);
    }

    /**
     * Replaces the top of the flow stack with a fresh {@code Frame.ExecutionFrame} naming {@code
     * event.firstPlayer()} as current ({@code RuleId.EXEC_BG_010}) — {@code GameState}'s root
     * frame is always present, never an empty stack, so this transitions in place rather than
     * popping to nothing. Purely mechanical: the judgment that Execution begins was already made
     * by {@code decide} when it emitted this event (docs/architecture.md §3.1).
     */
    static GameState applyExecutionPhaseBegan(GameState state, Event.ExecutionPhaseBegan event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame executionFrame = new Frame.ExecutionFrame(event.firstPlayer(), Optional.empty());
        PVector<Frame> newStack = stack.isEmpty() ? stack.plus(0, executionFrame) : stack.with(0, executionFrame);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /** The flattened, repeating clockwise cycle of every placement in the round ({@code RuleId.PLAN_BG_020}). */
    private static PVector<PlayerId> fullPlacementSchedule(PVector<PlayerId> seatingOrder) {
        PVector<PlayerId> schedule = TreePVector.empty();
        for (int cycle = 0; cycle < ORDERS_PER_PLAYER; cycle++) {
            for (PlayerId player : seatingOrder) {
                schedule = schedule.plus(player);
            }
        }
        return schedule;
    }
}
