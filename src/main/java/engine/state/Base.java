package engine.state;

import java.io.Serializable;

/** A thin id + location record; owner resolves via {@code id} (docs/architecture.md §4). */
public record Base(BaseId id, PlanetId planet, int areaIndex) implements Serializable {
}
