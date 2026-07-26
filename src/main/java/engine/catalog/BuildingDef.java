package engine.catalog;

import engine.state.BuildingType;
import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one race's building at one level ({@code RuleId.BLG_BG_010}/
 * {@code RuleId.BLG_BG_020}: three building types per race, levels one-to-three — see the
 * "Race | Building | Enables" reference table in {@code docs/rules.md}). {@code unlocksUnit} is
 * the one unit type that level enables ({@code BLG-BG-*}'s building→unit reference table);
 * first-level-before-higher progression enforcement ({@code RuleId.BLG_BG_030}/{@code
 * RuleId.BLG_BG_040}) is {@code BuildDecider.decidePurchaseBuildingOrModule}'s job (M10.1) — this
 * is only the printed cost/unlock pair M4.1 needs.
 *
 * <p>{@code track} names which of {@code engine.state.Player#buildingLevels}' three
 * {@link BuildingType} slots this building's family occupies (e.g. every "Spawning Pool"
 * {@code BuildingDefId} — level 2 and level 3 alike — shares one track) so {@code
 * Event.BuildingPurchased} (M4.5) knows which slot to write the purchased level into.
 * {@code printedName} (M6.10) is the real per-faction Faction Sheet name (Spawning Pool,
 * Barracks, Gateway, …); {@link BuildingType}'s own {@code FIRST}/{@code SECOND}/{@code THIRD}
 * labels remain this engine's internal, arbitrary-but-consistent names for the three tracks —
 * the physical Faction Sheet prints no generic name for "the track a race's third building
 * family occupies", so there is no more-real name to give the slot itself.
 */
public record BuildingDef(
        BuildingDefId id,
        Race race,
        String printedName,
        int level,
        Cost cost,
        UnitDefId unlocksUnit,
        BuildingType track
) implements Serializable {
}
