package engine.query;

import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The one place every ordinary (on-planet-only) rule reads a {@link Unit}'s {@link
 * UnitLocation} — docs/brood-war-plan.md §3 Decision D11's standing table: area control, area
 * unit limits, {@code REGR-BG-020} unguarded-base destruction, and battle participation all read
 * "is this unit here" as false for a unit held on a Leadership card, never true. {@link
 * engine.query.ComponentLimitQuery} and {@code WinQuery.isEliminated}/{@code
 * eliminationVictoryWinner} are the two deliberate exceptions D11 calls out (an off-board unit is
 * still a physical figure out of the box, and its owner hasn't physically lost it) — those read
 * {@link Unit#location} directly rather than through here, since "present at all" is exactly what
 * they need, unlike every other caller in this class.
 */
public final class UnitLocationQuery {

    private UnitLocationQuery() {
    }

    /** Whether {@code unit} is on the board at all, anywhere on {@code planet}. */
    public static boolean isOnPlanet(Unit unit, PlanetId planet) {
        return unit.inArea().filter(loc -> loc.planet().equals(planet)).isPresent();
    }

    /** Whether {@code unit} is on the board, in exactly this area of this planet. */
    public static boolean isInArea(Unit unit, PlanetId planet, int areaIndex) {
        return unit.inArea()
                .filter(loc -> loc.planet().equals(planet) && loc.areaIndex() == areaIndex)
                .isPresent();
    }

    /**
     * (BW3.11, D11) every one of {@code owner}'s own units currently held on {@code card} —
     * Covert Operations' initial grant or replenishment, or Conclave Fleet's own build-redirect.
     */
    public static Set<UnitId> unitsHeldOnCard(GameState state, PlayerId owner, LeadershipCardId card) {
        Set<UnitId> held = new LinkedHashSet<>();
        for (Unit unit : state.units().values()) {
            if (unit.id().owner().equals(owner)
                    && unit.location() instanceof UnitLocation.HeldOnLeadershipCard onCard
                    && onCard.card().equals(card)) {
                held.add(unit.id());
            }
        }
        return held;
    }
}
