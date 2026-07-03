package engine.state;

import java.io.Serializable;
import java.util.Objects;

/** Identity of a planet (a collection of areas; CORE-BG-040, CORE-BG-050). */
public record PlanetId(String value) implements Serializable {
    public PlanetId {
        Objects.requireNonNull(value, "value");
    }
}
