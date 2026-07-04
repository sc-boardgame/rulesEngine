package engine.query;

import engine.state.Area;
import engine.state.AreaId;
import engine.state.Base;
import engine.state.GameState;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.rules.RuleId;
import engine.state.Route;
import engine.state.Unit;

/**
 * Pure reads answering where a player may legally place an order (PLAN-BG-040): a planet the
 * player already has friendly presence on, or one adjacent to such a planet. This is the first
 * real content in {@code engine.query} — pure predicates that depend only on {@link GameState}
 * (architecture.md §10); {@code Decider} and {@code LegalCommands} both call through here rather
 * than re-deriving presence/adjacency themselves.
 */
public final class OrderPlacement {

    /** The rule {@link #canPlaceOrder} enforces: presence or reach (PLAN-BG-040). */
    public static final RuleId PRESENCE_OR_REACH_RULE = RuleId.PLAN_BG_040;

    private OrderPlacement() {
    }

    /**
     * True iff {@code player} owns at least one {@link Unit} or {@link Base} located in an area
     * on {@code planet}.
     */
    public static boolean hasPresence(GameState state, PlayerId player, PlanetId planet) {
        for (Unit unit : state.entities().units().values()) {
            if (unit.owner().equals(player) && areaOnPlanet(state, unit.location(), planet)) {
                return true;
            }
        }
        for (Base base : state.entities().bases().values()) {
            if (base.owner().equals(player) && areaOnPlanet(state, base.location(), planet)) {
                return true;
            }
        }
        return false;
    }

    private static boolean areaOnPlanet(GameState state, AreaId areaId, PlanetId planet) {
        Area area = state.entities().areas().get(areaId);
        return area != null && area.planet().equals(planet);
    }

    /** True iff some {@link Route} in {@code state} connects {@code a} and {@code b}. */
    public static boolean isAdjacent(GameState state, PlanetId a, PlanetId b) {
        for (Route route : state.entities().routes().values()) {
            boolean forward = route.planetA().equals(a) && route.planetB().equals(b);
            boolean backward = route.planetA().equals(b) && route.planetB().equals(a);
            if (forward || backward) {
                return true;
            }
        }
        return false;
    }

    /**
     * PLAN-BG-040: true iff {@code player} has presence on {@code planet} itself, or on any planet
     * adjacent to it.
     */
    public static boolean canPlaceOrder(GameState state, PlayerId player, PlanetId planet) {
        if (hasPresence(state, player, planet)) {
            return true;
        }
        for (Route route : state.entities().routes().values()) {
            PlanetId other;
            if (route.planetA().equals(planet)) {
                other = route.planetB();
            } else if (route.planetB().equals(planet)) {
                other = route.planetA();
            } else {
                continue;
            }
            if (hasPresence(state, player, other)) {
                return true;
            }
        }
        return false;
    }
}
