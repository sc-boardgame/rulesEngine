package engine.catalog;

import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one unit type (architecture.md §4 principle 1). A stub at
 * M1 — just enough for the fixture builder to hand out real {@link UnitDefId}s; combat stats
 * (attack/defense, ground-vs-flying) arrive with M7/M8 when rules first consume them.
 */
public record UnitDef(UnitDefId id, String printedName) implements Serializable {
}
