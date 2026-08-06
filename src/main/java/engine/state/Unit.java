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
 *
 * <p>{@code mindControlledBy} ({@code RuleId.KEY_BW_260}, docs/brood-war-plan.md §3 Decision D5):
 * empty for every ordinary unit; set to a player other than {@code id.owner()} once that player's
 * Mind Control ability steals this unit. {@code engine.query.UnitQuery#controllerOf} is the one
 * reading every control-flavored rule uses instead of {@code id.owner()} directly. Both legacy
 * constructors below default it to empty so every mint-a-new-unit call site keeps compiling
 * unchanged; the only sites that must instead go through {@link #withLocation} are the ones that
 * relocate an *existing* unit, so a mind-controlled unit doesn't silently lose its captor the next
 * time it moves.
 */
public record Unit(UnitId id, UnitLocation location, Optional<PlayerId> mindControlledBy)
        implements Serializable {

    public Unit(UnitId id, UnitLocation location) {
        this(id, location, Optional.empty());
    }

    public Unit(UnitId id, PlanetId planet, int areaIndex) {
        this(id, new UnitLocation.InArea(planet, areaIndex), Optional.empty());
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

    /** {@code this} with {@code location} replaced — {@code mindControlledBy} carried over verbatim. */
    public Unit withLocation(UnitLocation newLocation) {
        return new Unit(id, newLocation, mindControlledBy);
    }

    /** {@code this} with {@code mindControlledBy} replaced — {@code location} carried over verbatim. */
    public Unit withMindControlledBy(Optional<PlayerId> newMindControlledBy) {
        return new Unit(id, location, newMindControlledBy);
    }

    private Object writeReplace() {
        return new SerialProxy(id, location, mindControlledBy.orElse(null));
    }

    private record SerialProxy(UnitId id, UnitLocation location, PlayerId mindControlledBy)
            implements Serializable {
        private Object readResolve() {
            return new Unit(id, location, Optional.ofNullable(mindControlledBy));
        }
    }
}
