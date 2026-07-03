package engine.state;

import java.io.Serializable;
import java.util.Objects;

/** Identity of a navigation route connecting two planets (CORE-BG-050, CORE-BG-070). */
public record RouteId(String value) implements Serializable {
    public RouteId {
        Objects.requireNonNull(value, "value");
    }
}
