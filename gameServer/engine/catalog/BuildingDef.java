package engine.catalog;

import engine.state.BuildingType;
import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one faction's building at one level ({@code BLG-BG-010}/
 * {@code 020}: three building types per faction, levels one-to-three). {@code unlocksUnit} is the
 * one unit type that level enables ({@code BLG-BG-*}'s building→unit reference table); the real
 * per-faction building identity/level-progression enforcement (first-level-before-higher,
 * {@code BLG-BG-030}/{@code 040}) is M10 scope — this is only the printed cost/unlock pair M4.1
 * needs.
 *
 * <p>{@code track} names which of {@code engine.state.Player#buildingLevels}' three
 * {@link BuildingType} slots this building's family occupies (e.g. every "Spawning Pool"
 * {@code BuildingDefId} — level 2 and level 3 alike — shares one track) so {@code
 * Event.BuildingPurchased} (M4.5) knows which slot to write the purchased level into. Like
 * {@link BuildingType} itself, this is an arbitrary-but-consistent placeholder assignment, not
 * printed Faction Sheet identity — real per-faction building names/tracks are {@code BLG-BG-*},
 * M10 scope.
 */
public record BuildingDef(
        BuildingDefId id,
        Faction faction,
        String printedName,
        int level,
        Cost cost,
        UnitDefId unlocksUnit,
        BuildingType track
) implements Serializable {
}
