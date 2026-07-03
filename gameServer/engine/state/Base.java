package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * A base. Bases contribute to area control (CORE-BG-030) but are not units (UNIT-BG-020).
 */
public record Base(BaseId id, PlayerId owner, AreaId location) implements Serializable {

    public Base {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(location, "location");
    }
}
