/**
 * Static, non-serialized per-faction/unit/card/planet/technology definitions ({@code CardDef},
 * {@code UnitDef}, {@code PlanetDef}, ...), referenced by id from {@code engine.state}
 * (architecture.md §4 principle 1). Owner-neutral printed facts only — no game state lives here.
 * Depends on nothing; depended on by everything that needs a printed fact.
 *
 * <p>Empty until M1, which adds a minimal stub catalog so the state-model fixture builder can
 * hand out pre-existing, catalog-bound ids rather than mint new ones.
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.catalog;
