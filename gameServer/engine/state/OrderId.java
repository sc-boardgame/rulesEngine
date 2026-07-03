package engine.state;

import java.io.Serializable;
import java.util.Objects;

/** Identity of an order token placed during the Planning Phase (PLAN-BG-010). */
public record OrderId(String value) implements Serializable {
    public OrderId {
        Objects.requireNonNull(value, "value");
    }
}
