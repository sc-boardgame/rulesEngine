package engine.catalog;

/**
 * A planet's four connector sides (docs/architecture.md §4 "Planet & the galaxy"). Lives in
 * {@code engine.catalog}, not {@code engine.state}, the same way {@link Faction} does: it is
 * fundamentally printed/component vocabulary (which sides a planet tile has connectors on,
 * {@link PlanetDef#connectorSides()}) that {@code engine.state} then references (e.g. {@code
 * engine.state.Planet#orientation}, {@code engine.state.RouteEndpoint}) — never the other way
 * around, keeping the catalog/entity dependency edge one-directional.
 */
public enum Side {
    NORTH, EAST, SOUTH, WEST
}
