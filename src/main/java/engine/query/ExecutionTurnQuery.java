package engine.query;

import engine.state.Frame;
import engine.state.GameState;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.PlayerId;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * Execution-phase turn facts, all pure reads over {@link GameState} (docs/architecture.md §5: {@code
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

    /**
     * {@code RuleId.EXEC_BG_070}: {@code player} is obstructed if he has at least one order
     * remaining ({@link #hasRemainingOrders}) and none of them is currently top-of-stack. The
     * "has at least one order remaining" half is load-bearing, not redundant: without it, a
     * player who has simply finished all four orders ({@code RuleId.EXEC_BG_080}) would read as
     * vacuously obstructed (zero orders trivially satisfies "none is top-of-stack"), spuriously
     * firing {@code Decider}'s obstruction cascade for someone who should just be skipped. Called
     * by that cascade against a locally-folded scratch state, so it composes correctly regardless
     * of whether {@code player} arrived at "current" via {@link #nextTurn}'s own zero-orders skip
     * or via the cascade's own turn-advance.
     */
    public static boolean isObstructed(GameState state, PlayerId player) {
        return hasRemainingOrders(state, player)
                && state.orders().keySet().stream()
                        .filter(id -> id.owner().equals(player))
                        .noneMatch(id -> isTopOfStack(state, id));
    }

    /** Whether {@code player} has at least one order left anywhere in {@code state.orders()}. */
    public static boolean hasRemainingOrders(GameState state, PlayerId player) {
        return state.orders().keySet().stream().anyMatch(id -> id.owner().equals(player));
    }

    /**
     * {@code RuleId.EXEC_BG_010}'s clockwise cycle, skipping any player with zero orders left at
     * all ({@code RuleId.EXEC_BG_080}: "never obstructed... his turn is simply skipped"). This
     * does *not* skip a player who has orders remaining but none reachable ({@code EXEC-BG-070},
     * obstruction) — {@code Decider}'s obstruction cascade handles that case separately, after
     * this method's result is folded, by checking {@link #isObstructed} itself. {@code removing},
     * when present, is the order this command is about to remove — {@code Decider} calls this
     * against the *pre-fold* state, treating it as already gone, so "who's next" can be computed
     * and stamped on the event before any state actually changes (docs/architecture.md §3.1);
     * {@code Applier} only ever installs the result, never recomputes it. If nobody has any orders
     * left, returns {@code current} unchanged.
     */
    public static PlayerId nextTurn(GameState state, PlayerId current, Optional<OrderId> removing) {
        PVector<PlayerId> turnOrder = state.flow().turnOrder();
        int start = turnOrder.indexOf(current);
        int n = turnOrder.size();
        for (int step = 1; step <= n; step++) {
            PlayerId candidate = turnOrder.get((start + step) % n);
            boolean hasRemaining = state.orders().keySet().stream()
                    .anyMatch(id -> id.owner().equals(candidate) && !removing.equals(Optional.of(id)));
            if (hasRemaining) {
                return candidate;
            }
        }
        return current;
    }

    /**
     * {@code RuleId.EXEC_BG_010}/{@code RuleId.EXEC_BG_080}: who takes the Execution Phase's first
     * turn — the first player, unless he has no orders at all (eliminated, say, or he placed none),
     * in which case his turn is skipped like any other and it passes clockwise as {@link #nextTurn}
     * would. Without the skip an orderless first player held a turn he could never take, and nobody
     * was offered anything.
     */
    public static PlayerId firstTurn(GameState state) {
        PlayerId first = state.flow().firstPlayer();
        return hasRemainingOrders(state, first) ? first : nextTurn(state, first, Optional.empty());
    }

    /**
     * {@code RuleId.KEY_BW_270}: the {@code Frame.ExecutionFrame} for the order currently
     * mid-execution, found by scanning {@code state.flow().stack()} rather than assuming a fixed
     * depth — a {@code Frame.BuildFrame}/{@code MobilizeFrame}/{@code ResearchFrame}/{@code
     * BattleFrame} (and, for a battle triggered by a Mobilize order's own Move Units step, both a
     * {@code MobilizeFrame} and a {@code BattleFrame} at once) may sit above it, so its depth
     * varies by caller. Mirrors {@code SpecialOrderQuery}'s own {@code starOrderTreatedAsSpecial}
     * scan for exactly the same reason: at most one order is ever mid-execution at a time, so this
     * one frame is always present exactly once, wherever the stack currently sits.
     */
    public static Frame.ExecutionFrame currentExecutionFrame(GameState state) {
        for (Frame frame : state.flow().stack()) {
            if (frame instanceof Frame.ExecutionFrame executionFrame) {
                return executionFrame;
            }
        }
        throw new IllegalStateException("No Frame.ExecutionFrame on the stack");
    }
}
