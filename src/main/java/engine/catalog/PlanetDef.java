package engine.catalog;

import java.io.Serializable;
import java.util.List;
import java.util.Set;

/**
 * Printed, owner-neutral facts about one planet (docs/architecture.md §4 principle 1).
 *
 * <p>{@code areas} is index-aligned with {@code areaIndex} — one {@link AreaDef} per area,
 * consolidating what used to be three of this record's own parallel lists ({@code areaCount},
 * {@code conquestPointValues}, {@code unitLimitPerArea}) into one (docs/brood-war-plan.md §3
 * Decision D9), plus the two new Brood War per-area facts a fourth parallel list would otherwise
 * have needed ({@code UNIT-BW-015}'s ground/flying restriction, {@code SPO-BW-037}'s strategic-
 * area flag). {@link #areaCount()}, {@link #conquestPointValues()}, and {@link
 * #unitLimitPerArea()} remain as thin derived views for the ~40 existing call sites that only ever
 * needed one of the three facts — every base-game area is {@code AreaRestriction.ANY}/
 * non-strategic, so this is a storage refactor with no base-game behavior change.
 *
 * <p>{@code connectorSides} is the fixed, printed set of sides — in an arbitrary but consistent
 * *reference* orientation — that have a navigation-route connector at all, a shared budget
 * between normal routes ({@code GAL-BG-050}/{@code 060}) and z-axis routes ({@code
 * GAL-BG-100}/{@code 120}'s "available slot"). This is a genuine per-side layout, not a bare
 * count: {@code GAL-BG-050}'s "any position/**orientation**" means a placing player chooses how
 * this fixed pattern is rotated onto the galaxy's compass frame — a rotation derived on demand
 * from placed routes ({@code engine.query.GalaxyPlacementQuery#derivePlacements}), never stored —
 * which in turn determines which of {@code GAL-BG-060}'s forced connections actually occur — a
 * fact a bare total could never capture. Sourced faithfully from {@code docs/data/planets.csv}'s
 * four boolean columns per planet.
 *
 * <p>{@code availability} is {@code SET-BW-005}'s per-component availability marker ({@link
 * ComponentAvailability}) — {@code BOTH} for every base-game planet, {@code BROOD_WAR_ONLY} for
 * one of the six Brood War planets.
 */
public record PlanetDef(
        PlanetDefId id,
        String printedName,
        List<AreaDef> areas,
        Set<Side> connectorSides,
        ComponentAvailability availability
) implements Serializable, HasAvailability {

    /** Convenience overload for a base-game planet: available in both rulesets. */
    public PlanetDef(PlanetDefId id, String printedName, List<AreaDef> areas, Set<Side> connectorSides) {
        this(id, printedName, areas, connectorSides, ComponentAvailability.BOTH);
    }

    /** {@code RuleId.UNIT_BG_010}: the number of areas — derived from {@link #areas()}. */
    public int areaCount() {
        return areas.size();
    }

    /**
     * Index-aligned per-area conquest-point value, {@code 0} where an area has no conquest-point
     * icon at all — derived from {@link #areas()}. Summed over the areas a player controls by
     * {@code RegroupingQuery.conquestPointsControlled} ({@code REGR-BG-110}/{@code WIN-BG-020})
     * per {@code RuleId.CORE_BG_030}'s "controls."
     */
    public List<Integer> conquestPointValues() {
        return areas.stream().map(AreaDef::conquestPoints).toList();
    }

    /**
     * Index-aligned per-area unit limit ({@code UNIT-BG-010}/{@code 020}) — derived from {@link
     * #areas()}.
     */
    public List<Integer> unitLimitPerArea() {
        return areas.stream().map(AreaDef::unitLimit).toList();
    }
}
