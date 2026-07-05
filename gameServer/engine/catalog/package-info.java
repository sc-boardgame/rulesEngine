/**
 * Static, non-serialized per-faction/unit/card/planet/technology definitions ({@code CardDef},
 * {@code UnitDef}, {@code PlanetDef}, ...), aggregated in the {@link engine.catalog.Catalog}
 * root record and referenced by id from {@code engine.state} (architecture.md §4 principle 1).
 * Owner-neutral printed facts only — no game state lives here. Depended on by everything that
 * needs a printed fact; itself depends only on {@link engine.state.CardId}, reused directly as
 * the catalog key for cards since card ownership is never id-bound (architecture.md §11).
 *
 * <p>M1 adds a minimal stub ({@code CardDef}, {@code UnitDef}, {@code PlanetDef}) — just enough
 * printed-fact data for the state-model fixture builder to hand out pre-existing, catalog-bound
 * ids rather than mint new ones — plus {@link engine.catalog.CatalogExporter}, the generic
 * reflection-based {@code Catalog} → JSON exporter (architecture.md §11). It grows further at
 * M6/M9/M10/M12 as new definitions are added.
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.catalog;
