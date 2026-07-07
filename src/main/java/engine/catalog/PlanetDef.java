package engine.catalog;

import java.io.Serializable;
import java.util.List;

/**
 * Printed, owner-neutral facts about one planet (docs/architecture.md §4 principle 1). A stub at M1:
 * {@code areaCount} is enough for the fixture builder to place units/bases at a valid
 * {@code areaIndex}; connector layout and starting-position data arrive with M6 (real
 * Setup/Galaxy).
 *
 * <p>{@code conquestPointValues} is index-aligned with {@code areaIndex} (size {@code
 * areaCount}), 0 where an area has no conquest point icon at all — {@code REGR-BG-110}/
 * {@code WIN-BG-020} (M5.4) will sum this over the areas a player controls ({@code
 * RuleId.CORE_BG_030}). Illustrative but real-shaped, same M6-pending status this record's own
 * Javadoc already gives {@code areaCount}.
 */
public record PlanetDef(PlanetDefId id, String printedName, int areaCount, List<Integer> conquestPointValues)
        implements Serializable {
}
