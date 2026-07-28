package engine.view;

import engine.state.OrderId;
import engine.state.PlayerId;

/**
 * What {@code RuleId.PLAN_BG_060} makes public about a face-down ({@code RuleId.PLAN_BG_030})
 * order: the owner faction. Position is implicit in stack list order. Order type (and OrderId)
 * is never exposed.
 */
public record RedactedOrder(PlayerId owner) {

    public static RedactedOrder of(OrderId id) {
        return new RedactedOrder(id.owner());
    }
}
