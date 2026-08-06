package engine.query;

import engine.state.GameState;
import engine.state.NavigationRoute;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RouteEndpoint;
import java.util.HashSet;
import java.util.Set;

/**
 * Order-placement legality: {@code RuleId.PLAN_BG_040} — a player may place an order on a planet
 * where he has friendly presence ({@code RuleId.CORE_BG_030}), or on a planet adjacent
 * ({@code RuleId.CORE_BG_050}) to one where he does. Pure reads over {@link GameState}; refusal
 * (the typed {@code Rejection}) is {@code Decider}'s job, not this class's.
 */
public final class OrderPlacementQuery {

    private OrderPlacementQuery() {
    }

    /** {@code RuleId.PLAN_BG_040}. */
    public static boolean mayPlaceOrder(GameState state, PlayerId player, PlanetId planet) {
        if (hasFriendlyPresence(state, player, planet)) {
            return true;
        }
        return adjacentPlanets(state, planet).stream()
                .anyMatch(adjacent -> hasFriendlyPresence(state, player, adjacent));
    }

    /** {@code RuleId.CORE_BG_030}: friendly presence via a controlled unit or an owned base. */
    public static boolean hasFriendlyPresence(GameState state, PlayerId player, PlanetId planet) {
        return hasFriendlyUnit(state, player, planet) || hasFriendlyBase(state, player, planet);
    }

    /** Whether {@code player} controls at least one unit on {@code planet}, ignoring area. */
    public static boolean hasFriendlyUnit(GameState state, PlayerId player, PlanetId planet) {
        return state.units().values().stream()
                .anyMatch(unit -> UnitQuery.controllerOf(unit).equals(player) && UnitLocationQuery.isOnPlanet(unit, planet));
    }

    /** Whether {@code player} owns at least one base on {@code planet}, ignoring area. */
    public static boolean hasFriendlyBase(GameState state, PlayerId player, PlanetId planet) {
        return state.bases().values().stream()
                .anyMatch(base -> base.id().owner().equals(player) && base.planet().equals(planet));
    }

    /** {@code RuleId.CORE_BG_050}: two planets are adjacent iff a navigation route connects them. */
    public static Set<PlanetId> adjacentPlanets(GameState state, PlanetId planet) {
        Set<PlanetId> adjacent = new HashSet<>();
        for (NavigationRoute route : state.routes().values()) {
            RouteEndpoint a;
            RouteEndpoint b;
            switch (route) {
                case NavigationRoute.NormalRoute normal -> {
                    a = normal.a();
                    b = normal.b();
                }
                case NavigationRoute.ZAxisRoute zAxis -> {
                    a = zAxis.majorEnd();
                    b = zAxis.minorEnd();
                }
            }
            if (a.planet().equals(planet)) {
                adjacent.add(b.planet());
            } else if (b.planet().equals(planet)) {
                adjacent.add(a.planet());
            }
        }
        return adjacent;
    }
}
