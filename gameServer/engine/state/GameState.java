package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * The single immutable game state: normalized entity collections, the control/flow machine, the
 * seeded RNG, the ruleset config, per-entity visibility metadata (architecture.md §4), and the
 * monotonic counter that mints deterministic entity IDs ({@code decide} reads it, {@code apply}
 * bumps it — the first instance of a convention every future created-entity kind will reuse). The
 * whole thing is a serializable snapshot — every relationship inside is an ID, so there is no
 * object graph to untangle on save/load.
 */
public record GameState(
        Entities entities,
        Flow flow,
        Rng rng,
        Ruleset ruleset,
        Visibility visibility,
        long nextOrderSeq) implements Serializable {

    public GameState {
        Objects.requireNonNull(entities, "entities");
        Objects.requireNonNull(flow, "flow");
        Objects.requireNonNull(rng, "rng");
        Objects.requireNonNull(ruleset, "ruleset");
        Objects.requireNonNull(visibility, "visibility");
        if (nextOrderSeq < 0) {
            throw new IllegalArgumentException("nextOrderSeq must be >= 0: " + nextOrderSeq);
        }
    }
}
