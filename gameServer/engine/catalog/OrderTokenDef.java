package engine.catalog;

import engine.state.OrderType;
import java.io.Serializable;

/**
 * Printed, per-type order-token counts (architecture.md §4 principle 1; {@code RuleId.PLAN_BG_015}):
 * every faction's Faction Sheet carries the same fixed supply, so this is catalog data, not
 * per-game state. {@code specialCount} is recorded now for completeness but unused until the
 * special-order mechanics (M10/M12, {@code SPO-BG-*}/{@code SPO-BW-*}) give {@link OrderType} a
 * special variant to key it against.
 */
public record OrderTokenDef(OrderType id, int normalCount, int specialCount) implements Serializable {
}
