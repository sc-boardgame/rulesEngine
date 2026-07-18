package engine.catalog;

import java.io.Serializable;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The unit icons printed on a Combat/Technology card ({@code RuleId.GVF_BG_020},
 * {@code RuleId.CBT_BG_120}'s {@code matching_units} column): either a specific, enumerated set of
 * {@link UnitDefId}s, or the printed {@code "Any"} wildcard — kept as an explicit variant
 * (docs/plans/m8-combat-core-plan.md's Finding 2) rather than a magic sentinel id, so "matches
 * every unit" can never be confused with "matches this one specific unit".
 */
public sealed interface UnitIconSet extends Serializable {

    boolean matches(UnitDefId unit);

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

    record Specific(Set<UnitDefId> units) implements UnitIconSet {
        @Override
        public boolean matches(UnitDefId unit) {
            return units.contains(unit);
        }
    }

    record Any() implements UnitIconSet {
        @Override
        public boolean matches(UnitDefId unit) {
            return true;
        }
    }
}
