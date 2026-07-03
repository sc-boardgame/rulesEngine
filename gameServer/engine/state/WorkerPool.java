package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * A player's worker pool. {@code available} counts workers in the pool that may be spent
 * (RES-BG-020); {@code assigned} counts workers currently placed on Resource cards, retrieved
 * during Regrouping (RES-BG-040).
 */
public record WorkerPool(PlayerId owner, int available, int assigned) implements Serializable {

    public WorkerPool {
        Objects.requireNonNull(owner, "owner");
    }
}
