package engine.query;

import engine.catalog.HasAvailability;
import engine.state.GameState;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The one place that filters/checks a catalog family by {@code
 * ComponentAvailability.reachableUnder} (docs/brood-war-plan.md §3 Decision D2a) — every catalog
 * map keyed by a {@link HasAvailability} value ({@code Catalog.planets()}/{@code buildings()}/
 * {@code units()}/{@code cards()}) reads through here rather than re-deriving the filter predicate
 * at each call site. Mirrors {@link FactionSheetQuery}'s own "one place that branches on {@code
 * Ruleset.broodWar()}" shape, which does the equivalent job for D2b's per-ruleset *revision*
 * (whole-sheet replacement) rather than D2a's per-component *availability* (inclusion/exclusion).
 *
 * <p>This is the standing pattern for a new call site that needs to know which catalog entries a
 * game can actually reach: enumerating "all of X" to find legal options reads through {@link
 * #reachable}; checking one already-resolved entry (e.g. from an id a command names) reads through
 * {@link #isReachable}. Neither should be reimplemented inline — see {@code CLAUDE.md}'s "Current
 * status" BW1 entry for the three call sites (planet-pool draw, building-based unit unlock,
 * building purchase) this generalizes.
 */
public final class CatalogAvailabilityQuery {

    private CatalogAvailabilityQuery() {
    }

    /** Every entry of {@code all} reachable under {@code broodWar}, in {@code all}'s own iteration order. */
    public static <K, V extends HasAvailability> Map<K, V> reachable(Map<K, V> all, boolean broodWar) {
        Map<K, V> result = new LinkedHashMap<>();
        for (Map.Entry<K, V> entry : all.entrySet()) {
            if (entry.getValue().availability().reachableUnder(broodWar)) {
                result.put(entry.getKey(), entry.getValue());
            }
        }
        return result;
    }

    /** Convenience overload: resolves the game's own {@code Ruleset.broodWar()}. */
    public static <K, V extends HasAvailability> Map<K, V> reachable(GameState state, Map<K, V> all) {
        return reachable(all, state.ruleset().broodWar());
    }

    /** Whether one already-resolved catalog entry is reachable under {@code broodWar}. */
    public static boolean isReachable(HasAvailability def, boolean broodWar) {
        return def.availability().reachableUnder(broodWar);
    }

    /** Convenience overload: resolves the game's own {@code Ruleset.broodWar()}. */
    public static boolean isReachable(GameState state, HasAvailability def) {
        return isReachable(def, state.ruleset().broodWar());
    }
}
