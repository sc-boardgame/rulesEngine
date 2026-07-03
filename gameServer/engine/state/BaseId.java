package engine.state;

import java.io.Serializable;
import java.util.Objects;

/** Identity of a base. Bases are not units and do not count toward unit limits (UNIT-BG-020). */
public record BaseId(String value) implements Serializable {
    public BaseId {
        Objects.requireNonNull(value, "value");
    }
}
