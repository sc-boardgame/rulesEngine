package engine.state;

import engine.catalog.Side;
import java.io.Serializable;

/**
 * One end of a {@link NavigationRoute}: which planet, on which connector side.
 *
 * <p>{@code side} is the *printed* connector side of {@code planet} that this route uses — a
 * member of {@code engine.catalog.PlanetDef#connectorSides()}, in that planet's own reference
 * frame, not a compass/galaxy-frame direction. Because it's planet-local, a route directly and
 * unambiguously determines the physical rotation between the two planets it connects; see {@code
 * engine.query.GalaxyPlacementQuery#derivePlacements}, which recovers both position and
 * orientation from exactly this fact.
 */
public record RouteEndpoint(PlanetId planet, Side side) implements Serializable {
}
