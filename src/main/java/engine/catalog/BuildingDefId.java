package engine.catalog;

import java.io.Serializable;

/**
 * Opaque catalog key for one building's printed level (e.g. {@code "zerg_spawning_pool_2"}) — one
 * entry per faction/building/level, mirroring {@link UnitDefId}'s "one key per distinct printed
 * thing" convention (docs/architecture.md §4 principle 2).
 */
public record BuildingDefId(String key) implements Serializable {
}
