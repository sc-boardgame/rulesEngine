package engine.state;

import java.io.Serializable;
import java.util.Objects;

/** Identity of a Resource card (CORE-BG-100..130), including permanent resources (CORE-BG-150). */
public record ResourceCardId(String value) implements Serializable {
    public ResourceCardId {
        Objects.requireNonNull(value, "value");
    }
}
