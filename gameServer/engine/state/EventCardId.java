package engine.state;

import java.io.Serializable;
import java.util.Objects;

/** Identity of an Event card from the assembled Event deck (SET-BG-070, EXEC-BG-060). */
public record EventCardId(String value) implements Serializable {
    public EventCardId {
        Objects.requireNonNull(value, "value");
    }
}
