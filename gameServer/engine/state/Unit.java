package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * A single plastic figure on the board (CORE-BG-010). {@code unitType} is an opaque
 * component-identity label (e.g. "marine"); {@code unitClass} (ground/flying) is rule-relevant
 * (GVF-BG-*). {@code location} is the area the unit currently occupies.
 */
public record Unit(UnitId id, PlayerId owner, String unitType, UnitClass unitClass, AreaId location)
        implements Serializable {

    public Unit {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(unitType, "unitType");
        Objects.requireNonNull(unitClass, "unitClass");
        Objects.requireNonNull(location, "location");
    }
}
