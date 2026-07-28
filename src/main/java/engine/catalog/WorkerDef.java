package engine.catalog;

import java.io.Serializable;

/**
 * Printed, per-race worker facts: build cost ({@code RES-BG-010}) and the total number of
 * physical worker tokens a faction of that race has ({@code UNIT-BG-050}, enforced by
 * {@code engine.query.ComponentLimitQuery}).
 */
public record WorkerDef(Race race, Cost cost, int componentCount) implements Serializable {
}
