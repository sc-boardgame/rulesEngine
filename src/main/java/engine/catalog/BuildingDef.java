package engine.catalog;

import engine.state.BuildingType;
import java.io.Serializable;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Printed, owner-neutral facts about one race's building at one level ({@code RuleId.BLG_BG_010}/
 * {@code RuleId.BLG_BG_020}: three building types per race, levels one-to-three — see the
 * "Race | Building | Enables" reference table in {@code docs/rules.md}). {@code unlocksUnits} is
 * the unit type(s) that level enables ({@code BLG-BG-*}'s building→unit reference table) — a list
 * rather than a single value, per {@code RuleId.BLG_BW_095} (docs/brood-war-plan.md §3 Finding F3): a
 * Brood War building level can show more than one unit image (e.g. Terran Barracks III shows
 * Marine/Firebat/Medic/Ghost), so every base-game building's own single-unit entry becomes a
 * one-element list rather than a bare value; first-level-before-higher progression enforcement
 * ({@code RuleId.BLG_BG_030}/{@code RuleId.BLG_BG_040}) is {@code
 * BuildDecider.decidePurchaseBuildingOrModule}'s job — this is only the printed cost/unlock pair.
 *
 * <p>{@code track} names which of {@code engine.state.Player#buildingLevels}' three
 * {@link BuildingType} slots this building's family occupies (e.g. every "Spawning Pool"
 * {@code BuildingDefId} — level 2 and level 3 alike — shares one track) so {@code
 * Event.BuildingPurchased} knows which slot to write the purchased level into. {@code
 * printedName} is the real per-faction Faction Sheet name (Spawning Pool, Barracks, Gateway, …);
 * {@link BuildingType}'s own {@code FIRST}/{@code SECOND}/{@code THIRD} labels remain this
 * engine's internal, arbitrary-but-consistent names for the three tracks — the physical Faction
 * Sheet prints no generic name for "the track a race's third building family occupies", so there
 * is no more-real name to give the slot itself.
 *
 * <p>{@code availability} is {@code RuleId.SET_BW_007}'s per-component availability marker ({@link
 * ComponentAvailability}) — {@code BOTH} for a building level Brood War doesn't touch (e.g. every
 * Zerg building, per {@code docs/rules.md}'s revision-list note), {@code BASE_ONLY} for a core
 * level Brood War's own revision list removes (Terran Barracks II–III/Starport I–III; Protoss
 * Gateway II–III/Robotics Facility I), {@code BROOD_WAR_ONLY} for a Brood War replacement/addition
 * (including the Protoss Robotics Bay, {@code RuleId.BLG_BW_097}, which has no core counterpart at
 * all).
 */
public record BuildingDef(
        BuildingDefId id,
        Race race,
        String printedName,
        int level,
        Cost cost,
        PVector<UnitDefId> unlocksUnits,
        BuildingType track,
        ComponentAvailability availability
) implements Serializable, HasAvailability {

    /** Convenience overload for the common base-game case: one unlocked unit, available in both rulesets. */
    public BuildingDef(
            BuildingDefId id, Race race, String printedName, int level, Cost cost, UnitDefId unlocksUnit,
            BuildingType track) {
        this(id, race, printedName, level, cost, TreePVector.<UnitDefId>empty().plus(unlocksUnit), track,
                ComponentAvailability.BOTH);
    }

    /** Convenience overload: one unlocked unit, explicit availability (a superseded base-game level). */
    public BuildingDef(
            BuildingDefId id, Race race, String printedName, int level, Cost cost, UnitDefId unlocksUnit,
            BuildingType track, ComponentAvailability availability) {
        this(id, race, printedName, level, cost, TreePVector.<UnitDefId>empty().plus(unlocksUnit), track,
                availability);
    }
}
