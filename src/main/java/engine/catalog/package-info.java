/**
 * Static, non-serialized per-faction/unit/card/planet/technology definitions ({@code CardDef},
 * {@code UnitDef}, {@code PlanetDef}, ...), aggregated in the {@link engine.catalog.Catalog}
 * root record and referenced by id from {@code engine.state} (docs/architecture.md §4 principle 1).
 * Owner-neutral printed facts only — no game state lives here. Depended on by everything that
 * needs a printed fact; itself depends only on a handful of {@code engine.state} id types reused
 * directly as catalog keys where the id already names fixed, printed-per-copy-of-the-game
 * identity rather than instance-specific data: {@link engine.state.CardId} (cards), {@link
 * engine.state.OrderType} (order-token counts), and {@link engine.state.ResourceCardId.AreaResourceCardId}
 * (Resource card definitions, M4.1) — none of these are id-bound to a specific game instance
 * (docs/architecture.md §11).
 *
 * <p>M1 adds a minimal stub ({@code CardDef}, {@code UnitDef}, {@code PlanetDef}) — just enough
 * printed-fact data for the state-model fixture builder to hand out pre-existing, catalog-bound
 * ids rather than mint new ones — plus {@link engine.catalog.CatalogExporter}, the generic
 * reflection-based {@code Catalog} → JSON exporter (docs/architecture.md §11). It grows further at
 * M6/M9/M10/M12 as new definitions are added.
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.catalog;
