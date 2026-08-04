package engine.state;

import java.io.Serializable;

/**
 * A thin id + location record; owner and type resolve via {@code id} (docs/architecture.md §4) —
 * mirrors {@link Base}'s own shape field-for-field. {@code INST-BW-020}'s "destroyed the same way
 * as a base, but doesn't function as one" is expressed entirely in which queries read this entity
 * (resource yield: no; area-control/destruction-trigger/component-limit: yes), not in its stored
 * shape.
 */
public record Installation(InstallationId id, PlanetId planet, int areaIndex) implements Serializable {
}
