package engine.state;

import java.io.Serializable;

/**
 * A thin id + location record; type resolves via {@code id}'s {@code UnitDefId} (docs/architecture.md
 * §4 "Unit, Order, Base, Transport"). {@code controller} is genuinely mutable per-game state
 * (Mind Control, {@code KEY-BW-260}) — unlike Order/Base/Transport, which have no such override.
 */
public record Unit(UnitId id, PlayerId controller, PlanetId planet, int areaIndex) implements Serializable {
}
