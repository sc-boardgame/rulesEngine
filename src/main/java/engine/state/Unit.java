package engine.state;

import java.io.Serializable;

/**
 * A thin id + location record; type and owner resolve via {@code id} (docs/architecture.md §4
 * "Unit, Order, Base, Transport"). Unlike {@code controller} on the old shape, {@code id.owner()}
 * is a permanent, mint-time fact — no base-game mechanic ever changes who controls a unit token.
 */
public record Unit(UnitId id, PlanetId planet, int areaIndex) implements Serializable {
}
