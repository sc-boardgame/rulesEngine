package engine.state;

import java.io.Serializable;
import java.util.Objects;
import org.pcollections.PVector;

/**
 * A planet: a named collection of areas (CORE-BG-040, CORE-BG-050).
 */
public record Planet(PlanetId id, String name, PVector<AreaId> areas) implements Serializable {

    public Planet {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(areas, "areas");
    }
}
