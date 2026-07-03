package engine.state;

import java.io.Serializable;
import java.util.Objects;

/** Identity of a unit — a single plastic figure of a faction (CORE-BG-010). */
public record UnitId(String value) implements Serializable {
    public UnitId {
        Objects.requireNonNull(value, "value");
    }
}
