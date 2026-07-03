package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * A navigation route connecting two planets, making them adjacent (CORE-BG-050). A
 * {@link Transport} may occupy the route (CORE-BG-070).
 */
public record Route(RouteId id, PlanetId planetA, PlanetId planetB, RouteKind kind) implements Serializable {

    public Route {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(planetA, "planetA");
        Objects.requireNonNull(planetB, "planetB");
        Objects.requireNonNull(kind, "kind");
    }
}
