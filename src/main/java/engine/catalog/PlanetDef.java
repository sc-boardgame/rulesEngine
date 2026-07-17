package engine.catalog;

import java.io.Serializable;
import java.util.List;
import java.util.Set;

/**
 * Printed, owner-neutral facts about one planet (docs/architecture.md §4 principle 1).
 *
 * <p>{@code conquestPointValues} is index-aligned with {@code areaIndex} (size {@code
 * areaCount}), 0 where an area has no conquest point icon at all — summed over the areas a
 * player controls by {@code RegroupingQuery.conquestPointsControlled} ({@code REGR-BG-110}/
 * {@code WIN-BG-020}, M5.4) per {@code RuleId.CORE_BG_030}'s "controls."
 *
 * <p>{@code connectorSides} (M6.1, corrected post-M6.5) is the fixed, printed set of sides — in
 * an arbitrary but consistent *reference* orientation — that have a navigation-route connector at
 * all, a shared budget between normal routes ({@code GAL-BG-050}/{@code 060}) and z-axis routes
 * ({@code GAL-BG-100}/{@code 120}'s "available slot"). This is a genuine per-side layout, not a
 * bare count: {@code GAL-BG-050}'s "any position/**orientation**" means a placing player chooses
 * how this fixed pattern is rotated onto the galaxy's compass frame — a rotation derived on demand
 * from placed routes ({@code engine.query.GalaxyPlacementQuery#derivePlacements}), never stored —
 * which in turn determines which of {@code GAL-BG-060}'s forced connections actually occur — a
 * fact a bare total could never capture. Sourced faithfully from {@code docs/data/planets.csv}'s
 * four boolean columns per planet.
 *
 * <p>{@code unitLimitPerArea} (M6.1) is index-aligned with {@code areaIndex} the same way
 * {@code conquestPointValues} is — the printed per-area unit limit {@code UNIT-BG-010}/{@code 020}
 * reclaim once M6.9 wires it into construction legality; inert catalog data until then.
 */
public record PlanetDef(
        PlanetDefId id,
        String printedName,
        int areaCount,
        List<Integer> conquestPointValues,
        Set<Side> connectorSides,
        List<Integer> unitLimitPerArea
) implements Serializable {
}
