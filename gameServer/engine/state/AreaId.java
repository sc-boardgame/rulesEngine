package engine.state;

import java.io.Serializable;
import java.util.Objects;

/** Identity of an area (a region within a planet; CORE-BG-030, CORE-BG-040). */
public record AreaId(String value) implements Serializable {
    public AreaId {
        Objects.requireNonNull(value, "value");
    }
}
