package engine.view;

import engine.state.OrderId;
import engine.state.PlayerId;

/**
 * What {@code RuleId.PLAN_BG_060} makes public about a face-down ({@code RuleId.PLAN_BG_030})
 * order: which faction placed it. Position within the planet's stack is public too, but implicit
 * in list order (bottom-to-top) rather than a field here — both on the raw {@code
 * GameState.orderStacks} and here on {@code PlayerView.orderStacks}. The token's type — and its
 * {@code OrderId} entirely, since {@code type} is baked into it (docs/architecture.md §4) — is never
 * included, for any viewer, not even the order's own owner (docs/architecture.md §6).
 */
public record RedactedOrder(PlayerId owner) {

    public static RedactedOrder of(OrderId id) {
        return new RedactedOrder(id.owner());
    }
}
