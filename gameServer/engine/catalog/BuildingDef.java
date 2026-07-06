package engine.catalog;

import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one faction's building at one level ({@code BLG-BG-010}/
 * {@code 020}: three building types per faction, levels one-to-three). {@code unlocksUnit} is the
 * one unit type that level enables ({@code BLG-BG-*}'s building→unit reference table); the real
 * per-faction building identity/level-progression enforcement (first-level-before-higher,
 * {@code BLG-BG-030}/{@code 040}) is M10 scope — this is only the printed cost/unlock pair M4.1
 * needs.
 */
public record BuildingDef(
        BuildingDefId id,
        Faction faction,
        String printedName,
        int level,
        Cost cost,
        UnitDefId unlocksUnit
) implements Serializable {
}
