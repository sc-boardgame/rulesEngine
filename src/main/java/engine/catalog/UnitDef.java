package engine.catalog;

import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one unit type (docs/architecture.md §4 principle 1): its race,
 * build cost ({@code RES-BG-010}), and the total number of physical unit tokens a faction of that
 * race has ({@code UNIT-BG-050}) — that component-count limit is not enforced before M4.6, this
 * only carries the printed number. Combat stats (attack/defense, ground-vs-flying) arrive with
 * M7/M8 when rules first consume them.
 */
public record UnitDef(
        UnitDefId id,
        Race race,
        String printedName,
        Cost cost,
        int componentCount
) implements Serializable {
}
