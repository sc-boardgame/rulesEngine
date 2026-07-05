package engine.query;

import engine.state.GameState;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.PlayerId;
import org.pcollections.PVector;

/**
 * Execution-phase turn facts, all pure reads over {@link GameState} (architecture.md §5: {@code
 * Frame.ExecutionFrame} is a cursor only — "who still has orders" is a query over {@code
 * GameState.orders}, never a stored roster). Refusal (the typed {@code Rejection}) and stack
 * transitions are {@code Decider}'s and {@code Applier}'s jobs, not this class's.
 */
public final class ExecutionTurnQuery {

    private ExecutionTurnQuery() {
    }

    /** {@code RuleId.EXEC_BG_020}: whether {@code id} is currently the visible, top-of-stack token on its planet. */
    public static boolean isTopOfStack(GameState state, OrderId id) {
        Order order = state.orders().get(id);
        if (order == null) {
            return false;
        }
        PVector<OrderId> stack = state.orderStacks().get(order.planet());
        return stack != null && !stack.isEmpty() && stack.get(stack.size() - 1).equals(id);
    }

    /** Whether {@code player} has any order left un-executed at all, top-of-stack or buried ({@code RuleId.EXEC_BG_080}). */
    public static boolean hasRemainingOrders(GameState state, PlayerId player) {
        return state.orders().keySet().stream().anyMatch(id -> id.owner().equals(player));
    }

    /**
     * {@code RuleId.EXEC_BG_010}'s clockwise cycle, skipping any player with zero orders left at
     * all ({@code RuleId.EXEC_BG_080}: "never obstructed... his turn is simply skipped"). This
     * does *not* skip a player who has orders remaining but none reachable (obstruction, {@code
     * EXEC-BG-070}, is M4.3 scope — M4.2 has no command such a player could use instead of
     * executing). If nobody has any orders left, returns {@code current} unchanged; the Execution
     * Phase's actual end (a {@code Frame.RegroupingFrame} push) is M5 scope.
     */
    public static PlayerId nextTurn(GameState state, PlayerId current) {
        PVector<PlayerId> turnOrder = state.flow().turnOrder();
        int start = turnOrder.indexOf(current);
        int n = turnOrder.size();
        for (int step = 1; step <= n; step++) {
            PlayerId candidate = turnOrder.get((start + step) % n);
            if (hasRemainingOrders(state, candidate)) {
                return candidate;
            }
        }
        return current;
    }
}
