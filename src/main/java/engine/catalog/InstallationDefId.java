package engine.catalog;

import java.io.Serializable;

/**
 * Opaque catalog key for one installation type ({@code INST-BW-040}: Infested Command Center,
 * Cerebrate, Overmind, Warp Gate), mirroring {@link BuildingDefId}/{@link UnitDefId}'s "one key per
 * distinct printed thing" convention (docs/architecture.md §4 principle 2).
 */
public record InstallationDefId(String key) implements Serializable {
}
