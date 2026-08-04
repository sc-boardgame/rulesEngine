package engine.query;

import engine.catalog.AreaDef;
import engine.catalog.AreaRestriction;
import engine.catalog.UnitType;

/**
 * Pure reads over a printed {@link AreaDef}'s {@code RuleId.UNIT_BW_015} ground-only/flying-only
 * icon — mirroring {@link ComponentLimitQuery}'s "one query, many call sites" house style. A
 * base-game board has no {@code GROUND_ONLY}/{@code FLYING_ONLY} area at all ({@link
 * AreaRestriction#ANY} on every base-game {@code AreaDef}), so every check here is a no-op under
 * {@code Ruleset.BASE_GAME} by construction — no {@code Ruleset} branch is ever needed at a call
 * site.
 */
public final class AreaRestrictionQuery {

    private AreaRestrictionQuery() {
    }

    /**
     * {@code RuleId.UNIT_BW_015}: whether a unit of printed type {@code type} may enter, be built
     * in, or occupy {@code area} — {@code false} only when {@code area}'s own restriction names the
     * other ground/flying type. An area with no restriction ({@link AreaRestriction#ANY}) always
     * permits both.
     */
    public static boolean permitsUnit(AreaDef area, UnitType type) {
        return switch (area.restriction()) {
            case ANY -> true;
            case GROUND_ONLY -> type == UnitType.GROUND;
            case FLYING_ONLY -> type == UnitType.FLYING;
        };
    }

    /**
     * {@code RuleId.UNIT_BW_017}: whether a base or installation may be constructed in, move into,
     * or be present in {@code area} — {@code false} only for a flying unit-limit area. Unlike
     * {@link #permitsUnit}, a ground-only area is unrestricted for a base/installation; only
     * {@link AreaRestriction#FLYING_ONLY} excludes them.
     */
    public static boolean permitsBaseOrInstallation(AreaDef area) {
        return area.restriction() != AreaRestriction.FLYING_ONLY;
    }
}
