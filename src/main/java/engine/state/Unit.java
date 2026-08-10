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
 *
 * <p>{@code heroFrom} ({@code RuleId.HERO_BW_020}, docs/plans/bw10-heroes-stage-two-leadership-plan.md
 * Decision D1): empty for every ordinary unit; set to the granting {@link LeadershipCardId} once
 * {@code Command.PlaceHero} mints this unit as a hero — "the token stays under the unit and moves
 * with it," so a hero's location changing carries its hero-ness along for free, with no separate
 * entity to keep in sync. {@code engine.query.UnitQuery#isHero} is the one reading every hero-
 * flavored rule uses. Mirrors {@code mindControlledBy}'s own compatibility treatment exactly: both
 * legacy constructors below default it to empty, and only {@link #withLocation}/{@link
 * #withMindControlledBy} (relocation/mind-control sites) need to carry it forward explicitly.
 */
public record Unit(UnitId id, UnitLocation location, Optional<PlayerId> mindControlledBy,
        Optional<LeadershipCardId> heroFrom) implements Serializable {

    public Unit(UnitId id, UnitLocation location) {
        this(id, location, Optional.empty(), Optional.empty());
    }

    public Unit(UnitId id, PlanetId planet, int areaIndex) {
        this(id, new UnitLocation.InArea(planet, areaIndex), Optional.empty(), Optional.empty());
    }

    /** {@code heroFrom} starts empty — legacy constructor from before BW10.1 added it. */
    public Unit(UnitId id, UnitLocation location, Optional<PlayerId> mindControlledBy) {
        this(id, location, mindControlledBy, Optional.empty());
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

    /** {@code this} with {@code location} replaced — every other field carried over verbatim. */
    public Unit withLocation(UnitLocation newLocation) {
        return new Unit(id, newLocation, mindControlledBy, heroFrom);
    }

    /** {@code this} with {@code mindControlledBy} replaced — every other field carried over verbatim. */
    public Unit withMindControlledBy(Optional<PlayerId> newMindControlledBy) {
        return new Unit(id, location, newMindControlledBy, heroFrom);
    }

    /** {@code this} with {@code heroFrom} replaced — every other field carried over verbatim. */
    public Unit withHeroFrom(Optional<LeadershipCardId> newHeroFrom) {
        return new Unit(id, location, mindControlledBy, newHeroFrom);
    }

    private Object writeReplace() {
        return new SerialProxy(id, location, mindControlledBy.orElse(null), heroFrom.orElse(null));
    }

    private record SerialProxy(
            UnitId id, UnitLocation location, PlayerId mindControlledBy, LeadershipCardId heroFrom)
            implements Serializable {
        private Object readResolve() {
            return new Unit(id, location, Optional.ofNullable(mindControlledBy), Optional.ofNullable(heroFrom));
        }
    }
}
