package engine.catalog;

import java.io.Serializable;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The unit icons printed on a Combat/Technology card ({@code RuleId.GVF_BG_020},
 * {@code RuleId.CBT_BG_120}'s {@code matching_units} column): either a specific, enumerated set of
 * {@link UnitDefId}s, the printed {@code "Any"} wildcard, or (BW9.8, F5) every unit of a printed
 * {@link UnitType} class ("all opposing ground units") — kept as explicit variants rather than a
 * magic sentinel id or an enumerated-by-hand unit list, so "matches every unit", "matches this one
 * specific unit", and "matches every unit of this type" can never be confused with one another, and
 * a type-class match stays correct automatically as new units are added.
 *
 * <p>{@code matches} takes the full {@link UnitDef} rather than a bare {@link UnitDefId} (BW9.8):
 * {@link OfType} can only answer against a unit's own printed {@link UnitType}, which a
 * {@link UnitDefId} — an opaque catalog key — does not carry. Every caller resolves the unit's own
 * {@link UnitDef} first (typically {@code catalog.units().get(id)} — plain, not routed through
 * {@code engine.query.UnitDefQuery#of}, since {@code id}/{@code type} are the only fields {@code
 * matches} reads and neither ever differs on {@code Catalog#broodWarUnitOverlays}'s two entries,
 * {@code SET-BW-008}, BW9.17).
 */
public sealed interface UnitIconSet extends Serializable {

    boolean matches(UnitDef unit);

    /**
     * {@code java.util.Set.of(...)} intentionally randomizes iteration order per JVM run
     * (deliberately, to catch order-dependent code) — which would make {@link CatalogExporter}'s
     * output nondeterministic across runs for every {@link Specific} value. A {@link LinkedHashSet}
     * over the printed call-site order keeps this reproducible instead.
     */
    static UnitIconSet of(UnitDefId... units) {
        return new Specific(new LinkedHashSet<>(Arrays.asList(units)));
    }

    static UnitIconSet any() {
        return new Any();
    }

    /** (BW9.8, F5): "all opposing ground/flying units" (Disruptive Web, Charon Boosters, BW10's Zeratul). */
    static UnitIconSet ofType(UnitType type) {
        return new OfType(type);
    }

    record Specific(Set<UnitDefId> units) implements UnitIconSet {
        @Override
        public boolean matches(UnitDef unit) {
            return units.contains(unit.id());
        }
    }

    record Any() implements UnitIconSet {
        @Override
        public boolean matches(UnitDef unit) {
            return true;
        }
    }

    record OfType(UnitType type) implements UnitIconSet {
        @Override
        public boolean matches(UnitDef unit) {
            return unit.type() == type;
        }
    }
}
