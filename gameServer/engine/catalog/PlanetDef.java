package engine.catalog;

import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one planet (architecture.md §4 principle 1). A stub at M1:
 * {@code areaCount} is enough for the fixture builder to place units/bases at a valid
 * {@code areaIndex}; connector layout, resource types, and starting-position data arrive with M6
 * (real Setup/Galaxy).
 */
public record PlanetDef(PlanetDefId id, String printedName, int areaCount) implements Serializable {
}
