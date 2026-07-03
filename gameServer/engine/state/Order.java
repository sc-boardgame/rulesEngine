package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * An order token. Its face ({@code type}) is always known in full state; face-down secrecy
 * (PLAN-BG-030, PLAN-BG-060) is applied on the way out by the view projector, not stored here.
 */
public record Order(OrderId id, PlayerId owner, OrderType type) implements Serializable {

    public Order {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(type, "type");
    }
}
