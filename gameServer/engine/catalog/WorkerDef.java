package engine.catalog;

import java.io.Serializable;

/**
 * Printed, per-faction worker facts: build cost ({@code RES-BG-010}) and the total number of
 * physical worker tokens the faction has ({@code UNIT-BG-050}). The component-count limit itself
 * is not enforced before M4.6 — this only carries the printed number.
 */
public record WorkerDef(Faction faction, Cost cost, int componentCount) implements Serializable {
}
