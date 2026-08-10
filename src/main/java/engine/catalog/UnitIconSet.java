package engine.catalog;

import engine.state.LeadershipCardId;
import engine.state.Unit;
import java.io.Serializable;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * The unit icons printed on a Combat/Technology card ({@code RuleId.GVF_BG_020},
 * {@code RuleId.CBT_BG_120}'s {@code matching_units} column): either a specific, enumerated set of
 * {@link UnitDefId}s, the printed {@code "Any"} wildcard, (BW9.8, F5) every unit of a printed
 * {@link UnitType} class ("all opposing ground units"), or (BW10.3, D4) the specific hero granted by
 * one printed {@link LeadershipCardId} ("your Sarah Kerrigan hero") — kept as explicit variants
 * rather than a magic sentinel id or an enumerated-by-hand unit list, so "matches every unit",
 * "matches this one specific unit", "matches every unit of this type", and "matches this one hero"
 * can never be confused with one another, and a type-class match stays correct automatically as new
 * units are added.
 *
 * <p>{@code matches} takes the full {@link UnitDef} rather than a bare {@link UnitDefId} (BW9.8):
 * {@link OfType} can only answer against a unit's own printed {@link UnitType}, which a
 * {@link UnitDefId} — an opaque catalog key — does not carry. Every caller resolves the unit's own
 * {@link UnitDef} first (typically {@code catalog.units().get(id)} — plain, not routed through
 * {@code engine.query.UnitDefQuery#of}, since {@code id}/{@code type} are the only fields {@code
 * matches} reads and neither ever differs on {@code Catalog#broodWarUnitOverlays}'s two entries,
 * {@code SET-BW-008}, BW9.17).
 *
 * <p>{@code matches} additionally takes the live {@link Unit} instance alongside its {@link UnitDef}
 * (BW10.3, D4): a {@link UnitDef}/{@link UnitDefId} names only a unit's printed *type* ("Dragoon"),
 * which cannot distinguish a hero Dragoon from an ordinary one — only the instance's own {@code
 * Unit#heroFrom} can. Every existing variant ({@link Specific}, {@link Any}, {@link OfType}) ignores
 * {@code instance} entirely and reads {@code unit} exactly as before; only {@link Hero} reads it.
 * Callers with no live unit in scope (a candidate set built from catalog data alone, never a hero)
 * pass {@code null} — safe because no non-{@link Hero} variant ever dereferences it.
 */
public sealed interface UnitIconSet extends Serializable {

    boolean matches(UnitDef unit, Unit instance);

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

    /** (BW10.3, D4): "your &lt;hero&gt; hero" (Psionic Storm and Cloaking, Zeratul, every hero's own front-line gain). */
    static UnitIconSet hero(LeadershipCardId card) {
        return new Hero(card);
    }

    record Specific(Set<UnitDefId> units) implements UnitIconSet {
        @Override
        public boolean matches(UnitDef unit, Unit instance) {
            return units.contains(unit.id());
        }
    }

    record Any() implements UnitIconSet {
        @Override
        public boolean matches(UnitDef unit, Unit instance) {
            return true;
        }
    }

    record OfType(UnitType type) implements UnitIconSet {
        @Override
        public boolean matches(UnitDef unit, Unit instance) {
            return unit.type() == type;
        }
    }

    /** {@code HERO-BW-020}: matches only the one unit instance carrying a hero token from this printed card. */
    record Hero(LeadershipCardId card) implements UnitIconSet {
        @Override
        public boolean matches(UnitDef unit, Unit instance) {
            return instance != null && instance.heroFrom().equals(Optional.of(card));
        }
    }
}
