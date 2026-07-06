package engine.catalog;

import java.io.Serializable;

/**
 * Printed facts about one Resource card: its resource type and capacity ({@code RuleId.CORE_BG_100},
 * {@code RuleId.CORE_BG_110}). {@code capacity} is used as the one printed number for both the
 * normal and partially-depleted sides ({@code RuleId.CORE_BG_120}) — a deliberate simplification;
 * the real board may print two different numbers per side, not modeled here.
 */
public record ResourceCardDef(ResourceType type, int capacity) implements Serializable {
}
