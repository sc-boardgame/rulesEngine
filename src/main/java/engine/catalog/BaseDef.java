package engine.catalog;

import java.io.Serializable;

/**
 * Printed, per-race base facts: build cost ({@code RES-BG-010}, {@code BLD-BG-120}) and the total
 * number of physical base tokens a faction of that race has ({@code UNIT-BG-050}, enforced by
 * {@code engine.query.ComponentLimitQuery}).
 */
public record BaseDef(Race race, Cost cost, int componentCount) implements Serializable {
}
