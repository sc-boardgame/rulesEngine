package engine.catalog;

import java.io.Serializable;
import java.util.List;

/**
 * Printed, owner-neutral facts about one planet (docs/architecture.md §4 principle 1).
 *
 * <p>{@code conquestPointValues} is index-aligned with {@code areaIndex} (size {@code
 * areaCount}), 0 where an area has no conquest point icon at all — summed over the areas a
 * player controls by {@code RegroupingQuery.conquestPointsControlled} ({@code REGR-BG-110}/
 * {@code WIN-BG-020}, M5.4) per {@code RuleId.CORE_BG_030}'s "controls."
 *
 * <p>{@code connectorSlotCount} (M6.1) is the total number of open navigation-route-connector
 * slots printed on the planet's tile (0–4) — a shared budget between normal routes
 * ({@code GAL-BG-050}/{@code 060}) and z-axis routes ({@code GAL-BG-100}/{@code 120}'s "available
 * slot"), not a per-side breakdown: which specific side each route occupies is derived from
 * {@code GameState.routes()}, never stored (docs/architecture.md §4 principle 4,
 * {@code docs/plans/m6-setup-galaxy-plan.md}'s Finding 3).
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
        int connectorSlotCount,
        List<Integer> unitLimitPerArea
) implements Serializable {
}
