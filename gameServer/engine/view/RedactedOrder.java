package engine.view;

import engine.state.Order;
import engine.state.PlayerId;

/**
 * What {@code RuleId.PLAN_BG_060} makes public about a face-down ({@code RuleId.PLAN_BG_030})
 * order: which faction placed it, and its position in the planet's stack. The token's type — and
 * its {@code OrderId} entirely, since {@code type} is baked into it (architecture.md §4) — is
 * never included, for any viewer, not even the order's own owner (architecture.md §6).
 */
public record RedactedOrder(PlayerId owner, int stackIndex) {

    public static RedactedOrder of(Order order) {
        return new RedactedOrder(order.id().owner(), order.stackIndex());
    }
}
