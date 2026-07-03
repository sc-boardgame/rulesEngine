package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * A single area on a planet. {@code unitLimit} is the area's unit limit (UNIT-BG-010). Whether
 * an area is a resource area is derivable from a {@link ResourceCard} that references this
 * area's id — no card reference is stored here.
 */
public record Area(AreaId id, PlanetId planet, int unitLimit) implements Serializable {

    public Area {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(planet, "planet");
    }
}
