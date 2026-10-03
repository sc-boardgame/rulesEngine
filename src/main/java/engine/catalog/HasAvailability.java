package engine.catalog;

/**
 * Implemented by every catalog component family that carries a per-component {@link
 * ComponentAvailability} marker (docs/brood-war-plan.md §3 Decision D2a) — {@link PlanetDef},
 * {@link BuildingDef}, {@link UnitDef}, {@link CardDef}, and {@link EventCardDef} — so {@code
 * engine.query.CatalogAvailabilityQuery} can filter/check any of them generically through one
 * shared method instead of one near-duplicate per family. Purely a structural marker: it adds no
 * behavior of its own, only a shared shape for a query to generalize over.
 */
public interface HasAvailability {

    ComponentAvailability availability();
}
