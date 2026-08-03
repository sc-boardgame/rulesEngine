package engine.state;

import java.io.Serializable;
import java.util.Optional;

/**
 * A thin id + location record; type and owner resolve via {@code id} (docs/architecture.md §4
 * "Unit, Order, Base, Transport"). Unlike {@code controller} on the old shape, {@code id.owner()}
 * is a permanent, mint-time fact — no base-game mechanic ever changes who controls a unit token.
 *
 * <p>{@code location} (docs/brood-war-plan.md §3 Decision D11): sealed, not an {@code
 * Optional<PlanetId>} — see {@link UnitLocation}'s own Javadoc for why.
 */
public record Unit(UnitId id, UnitLocation location) implements Serializable {

    public Unit(UnitId id, PlanetId planet, int areaIndex) {
        this(id, new UnitLocation.InArea(planet, areaIndex));
    }

    /**
     * {@code location} narrowed to {@link UnitLocation.InArea} — empty iff this unit is held on a
     * Leadership card instead. The one reusable "try to read as on-board" accessor every ordinary
     * (on-planet-only) rule reads through, mirroring {@code Frame.BattleFrame#resolvingSkirmish}'s
     * own narrowing-accessor shape for a sealed field.
     */
    public Optional<UnitLocation.InArea> inArea() {
        return location instanceof UnitLocation.InArea area ? Optional.of(area) : Optional.empty();
    }
}
