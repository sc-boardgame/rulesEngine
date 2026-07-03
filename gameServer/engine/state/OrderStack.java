package engine.state;

import java.io.Serializable;
import java.util.Objects;
import org.pcollections.PVector;

/**
 * The stack of orders placed on a planet (PLAN-BG-050). In {@code orders}, index 0 is the
 * BOTTOM of the stack — the first order placed (PLAN-BG-080); the last element is the top,
 * which is revealed and executed first (EXEC-BG-020).
 */
public record OrderStack(PlanetId planet, PVector<OrderId> orders) implements Serializable {

    public OrderStack {
        Objects.requireNonNull(planet, "planet");
        Objects.requireNonNull(orders, "orders");
    }
}
