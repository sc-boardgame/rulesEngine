package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * The single immutable game state: normalized entity collections, the control/flow machine, the
 * seeded RNG, the ruleset config, and per-entity visibility metadata (architecture.md §4). The
 * whole thing is a serializable snapshot — every relationship inside is an ID, so there is no
 * object graph to untangle on save/load.
 */
public record GameState(
        Entities entities,
        Flow flow,
        Rng rng,
        Ruleset ruleset,
        Visibility visibility) implements Serializable {

    public GameState {
        Objects.requireNonNull(entities, "entities");
        Objects.requireNonNull(flow, "flow");
        Objects.requireNonNull(rng, "rng");
        Objects.requireNonNull(ruleset, "ruleset");
        Objects.requireNonNull(visibility, "visibility");
    }
}
