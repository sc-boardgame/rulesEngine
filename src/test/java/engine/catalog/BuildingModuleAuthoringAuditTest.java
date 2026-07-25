package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.state.ModuleType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * M10.5's own "authoring audit" (docs/plans/m10-research-modules-buildings-plan.md's M10.5
 * bullet), mirroring M9.8's {@link AbilityAuthoringAuditTest}: a mechanical guard against
 * {@link BuildingDef}/{@link ModuleDef}/{@link TechnologyOutcome.PermanentPlayAreaEffect} catalog
 * data that's typed in but structurally wrong or silently unread by any test, rather than a
 * manually-tracked list. Each check here asserts a structural invariant that only holds if the
 * transcribed data is genuinely real (matches {@code docs/rules.md}'s own building/module
 * reference tables), not merely present.
 */
class BuildingModuleAuthoringAuditTest {

    /**
     * {@code RuleId.BLG_BG_020}: "some building types are available in all three levels; others
     * only in first and second" — every (race, track) family's levels must form a contiguous
     * 1..N ladder with no gaps or duplicates, whatever N happens to be for that family (Protoss
     * Robotics Bay is N=1; most others are N=2 or N=3).
     */
    @Test
    void everyRaceTrackBuildingFamilyFormsAContiguousLevelLadder() {
        Map<String, List<Integer>> levelsByFamily = new HashMap<>();
        for (BuildingDef def : CatalogFixtures.m1Stub().buildings().values()) {
            String family = def.race() + "/" + def.track() + "/" + def.printedName();
            levelsByFamily.computeIfAbsent(family, k -> new ArrayList<>()).add(def.level());
        }

        assertFalse(levelsByFamily.isEmpty());
        for (Map.Entry<String, List<Integer>> entry : levelsByFamily.entrySet()) {
            List<Integer> levels = entry.getValue();
            levels.sort(null);
            List<Integer> expected = new ArrayList<>();
            for (int i = 1; i <= levels.size(); i++) {
                expected.add(i);
            }
            assertEquals(expected, levels, entry.getKey() + " must form a contiguous 1..N level ladder");
        }
    }

    /** Every building's {@code unlocksUnit} must actually belong to that building's own race. */
    @Test
    void everyBuildingUnlocksAUnitOfItsOwnRace() {
        for (BuildingDef def : CatalogFixtures.m1Stub().buildings().values()) {
            UnitDef unlocked = CatalogFixtures.m1Stub().units().get(def.unlocksUnit());
            assertEquals(def.race(), unlocked.race(),
                    def.printedName() + " level " + def.level() + " unlocks a unit of the wrong race");
        }
    }

    /** {@code RuleId.MOD_BG_010}: the Faction-Sheet module-space cap is defined for every race. */
    @Test
    void moduleSpaceLimitCoversEveryRace() {
        assertEquals(Map.of(Race.PROTOSS, 5, Race.TERRAN, 5, Race.ZERG, 3),
                CatalogFixtures.m1Stub().moduleSpaceLimit());
    }

    /**
     * {@code RuleId.MOD_BG_020}: Zerg has no Supply module at all — the standalone fix
     * (post-M10.4) that refused a Zerg player buying one relies on this being genuinely absent
     * from the catalog, not merely empty of abilities.
     */
    @Test
    void zergHasNoSupplyModule() {
        assertTrue(CatalogFixtures.m1Stub().modules().keySet().stream()
                .noneMatch(id -> id.race() == Race.ZERG && id.type() == ModuleType.SUPPLY));
    }

    /**
     * {@code RuleId.MOD_BG_040}/{@code 050}: Air Support is the only base-game module type that
     * carries any {@link Ability} data ({@code ModuleDef}'s own javadoc) — every race's Air
     * Support module carries exactly the printed Anti-aircraft Defenses/Cloaking Detector pair,
     * and every Supply/R&D module carries none.
     */
    @Test
    void onlyAirSupportModulesCarryAbilitiesAndTheyMatchThePrintedText() {
        Ability antiAircraftDefenses = new Ability.Gain(1, 0, TreePVector.<GainCondition>empty()
                .plus(new GainCondition.OwnBaseInBattleArea())
                .plus(new GainCondition.OpposingFrontLineType(UnitType.FLYING)));
        Ability cloakingDetector = new Ability.GrantsDetectorIfOwnBaseInArea();

        for (ModuleDef def : CatalogFixtures.m1Stub().modules().values()) {
            if (def.id().type() == ModuleType.AIR_SUPPORT) {
                assertEquals(List.of(antiAircraftDefenses, cloakingDetector), def.abilities(),
                        def.id() + " must carry exactly Anti-aircraft Defenses then Cloaking Detector");
            } else {
                assertTrue(def.abilities().isEmpty(), def.id() + " should carry no abilities");
            }
        }
    }

    /**
     * {@code RuleId.BLG_BG_070}/{@code 090} (M10.1): exactly two named technologies carry a
     * {@code TechRequiredUnitUnlock} — Summon Archon and Guardian Aspect, already pinned by name
     * in {@code TechnologyOutcomeCatalogTest} — each printed once per faction of its own race (two
     * Protoss factions each get their own "Summon Archon" copy; two Zerg factions each get their
     * own "Guardian Aspect" copy), so four physical cards total. This is the regression guard that
     * a future data change can't silently add or drop a named unlock without a corresponding test.
     */
    @Test
    void exactlyTwoNamedTechnologiesCarryABuildOrderUnitUnlockOncePerFactionOfTheirRace() {
        Map<String, Integer> countsByName = new HashMap<>();
        for (CardDef card : CatalogFixtures.m1Stub().cards().values()) {
            if (card instanceof CardDef.TechnologyCard tech
                    && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect
                    && effect.unlock().isPresent()) {
                countsByName.merge(tech.techName(), 1, Integer::sum);
            }
        }
        assertEquals(Map.of("Guardian Aspect", 2, "Summon Archon", 2), countsByName,
                "one physical copy per faction of the unlocking race (two Protoss, two Zerg factions)");
    }
}
