package engine.state;

import java.io.Serializable;

/** One end of a {@link NavigationRoute}: which planet, on which connector side. */
public record RouteEndpoint(PlanetId planet, Side side) implements Serializable {
}
