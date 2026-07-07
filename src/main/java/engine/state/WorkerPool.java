package engine.state;

import java.io.Serializable;
import org.pcollections.PMap;

/**
 * A player's workers: how many are free, how many are unavailable (spent this round, retrieved in
 * Regrouping's Step 4), and which Resource cards the working ones are currently assigned to
 * (docs/architecture.md §4 "Player"; {@code RES-BG-*}).
 */
public record WorkerPool(
        int available,
        int unavailable,
        PMap<ResourceCardId, Integer> working
) implements Serializable {
}
