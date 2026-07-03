package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * Identity of a transport — occupies a navigation route and bridges units between the two
 * planets it connects (CORE-BG-070); not a military unit (CORE-BG-080).
 */
public record TransportId(String value) implements Serializable {
    public TransportId {
        Objects.requireNonNull(value, "value");
    }
}
