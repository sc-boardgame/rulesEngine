package engine.state;

import java.io.Serializable;

/**
 * Opaque, catalog-bound id for one planet — its printed name (e.g. {@code "char"}). Every planet
 * is physically unique, unlike units, so this doubles as the planet's stable identity across the
 * game (docs/architecture.md §4 "Planet & the galaxy").
 */
public record PlanetId(String name) implements Serializable {
}
