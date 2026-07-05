package engine.state;

import java.io.Serializable;

/**
 * A thin id + location record; owner and type resolve via {@code id} (architecture.md §4 "Unit,
 * Order, Base, Transport"). Notice what's absent: no {@code type} field — an order's type is
 * redacted structurally by the view projector, not stored as a hideable field (§6).
 */
public record Order(OrderId id, PlanetId planet, int stackIndex) implements Serializable {
}
