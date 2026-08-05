package engine.query;

import engine.catalog.Catalog;
import engine.catalog.UnitDef;
import engine.catalog.UnitDefId;

/**
 * Resolves which of {@link Catalog#units()}/{@link Catalog#broodWarUnitOverlays()} a call site
 * should read ({@code SET-BW-008}, docs/brood-war-plan.md §3 Decision D2b) — mirrors {@link
 * FactionSheetQuery#of}'s own "one place that branches on {@code Ruleset.broodWar()}" shape for
 * unit stats.
 *
 * <p>BW8.2 wires this into exactly one call site (the ability pool {@code
 * engine.reduce.decider.SkirmishResolutionDecider#innateAbilitiesFor} reads to fold in a front-line/supporting
 * unit's own printed traits) — the one Sacrifice (Zerg Scourge's overlay entry, {@code
 * KEY-BW-280}) needs. Every other {@code catalog.units().get(...)} call site in the engine still
 * reads the base-game entry unconditionally; auditing them is a named, tracked gap left to BW9,
 * which is the first milestone with a real consumer for Protoss Archon's own stat overlay (see
 * {@code docs/plans/bw8-new-combat-keywords-plan.md}'s "Known gap this milestone deliberately does
 * not close").
 */
public final class UnitDefQuery {

    private UnitDefQuery() {
    }

    /** {@code id}'s own definition under {@code broodWar} — the overlay entry if one exists, else the base entry. */
    public static UnitDef of(Catalog catalog, boolean broodWar, UnitDefId id) {
        return broodWar ? catalog.broodWarUnitOverlays().getOrDefault(id, catalog.units().get(id)) : catalog.units().get(id);
    }
}
