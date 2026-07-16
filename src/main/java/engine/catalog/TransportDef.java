package engine.catalog;

import java.io.Serializable;

/**
 * Printed, per-race transport facts: build cost ({@code RES-BG-010}) and the total number of
 * physical transport tokens a faction of that race has ({@code UNIT-BG-050}). The component-count
 * limit itself is not enforced before M4.6 — this only carries the printed number.
 */
public record TransportDef(Race race, Cost cost, int componentCount) implements Serializable {
}
