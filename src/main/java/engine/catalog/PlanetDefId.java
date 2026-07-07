package engine.catalog;

import java.io.Serializable;

/**
 * Opaque catalog key for a planet, sharing the same printed-name namespace as
 * {@link engine.state.PlanetId} but kept a distinct type across the catalog/state package
 * boundary (docs/architecture.md §11), since every planet is physically unique — unlike units, there
 * is no separate "how many identical tokens of this type" concern to disambiguate.
 */
public record PlanetDefId(String name) implements Serializable {
}
