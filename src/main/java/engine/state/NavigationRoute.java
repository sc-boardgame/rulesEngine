package engine.state;

import java.io.Serializable;

/**
 * A route connecting two planets (docs/architecture.md §4 "Planet & the galaxy"; {@code CORE-BG-050}).
 * Its own entity, since a route is exactly the kind of neutral, multi-owner-spanning fact that
 * earns a top-level {@code GameState} map.
 */
public sealed interface NavigationRoute extends Serializable {

    RouteId id();

    /** A same-plane route between two planets. */
    record NormalRoute(RouteId id, RouteEndpoint a, RouteEndpoint b) implements NavigationRoute {
    }

    /** A z-axis route ({@code GAL-BG-090}…{@code 120}); major/minor ends are asymmetric. */
    record ZAxisRoute(RouteId id, RouteEndpoint majorEnd, RouteEndpoint minorEnd) implements NavigationRoute {
    }
}
