package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.query.FactionSheetQuery;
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
     * only in first and second" — every (race, track, printedName) family's levels, <em>as
     * reachable under one ruleset at a time</em>, must form a contiguous 1..N ladder with no gaps
     * or duplicates (Protoss Robotics Facility is N=1; most others are N=2 or N=3). Checked once
     * per ruleset ({@code BOTH} levels plus that ruleset's own {@code BASE_ONLY}/{@code
     * BROOD_WAR_ONLY} levels) rather than by raw {@link ComponentAvailability} grouping: Brood War
     * keeps some building names unchanged (Barracks, Starport, Gateway) while replacing their own
     * <em>higher</em> levels wholesale ({@code BLG-BW-095}) — level 1 stays {@code BOTH} and must
     * still open both rulesets' own ladders, so grouping by raw availability alone would wrongly
     * see the {@code BASE_ONLY}/{@code BROOD_WAR_ONLY} levels as starting from 1, not continuing it.
     */
    @Test
    void everyRaceTrackBuildingFamilyFormsAContiguousLevelLadder() {
        assertContiguousLadders(false);
        assertContiguousLadders(true);
    }

    private static void assertContiguousLadders(boolean broodWar) {
        Map<String, List<Integer>> levelsByFamily = new HashMap<>();
        for (BuildingDef def : CatalogFixtures.m1Stub().buildings().values()) {
            boolean reachable = def.availability() == ComponentAvailability.BOTH
                    || (broodWar && def.availability() == ComponentAvailability.BROOD_WAR_ONLY)
                    || (!broodWar && def.availability() == ComponentAvailability.BASE_ONLY);
            if (!reachable) {
                continue;
            }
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
            assertEquals(expected, levels,
                    "[broodWar=" + broodWar + "] " + entry.getKey() + " must form a contiguous 1..N level ladder");
        }
    }

    /** Every building's {@code unlocksUnits} must actually belong to that building's own race. */
    @Test
    void everyBuildingUnlocksAUnitOfItsOwnRace() {
        for (BuildingDef def : CatalogFixtures.m1Stub().buildings().values()) {
            for (UnitDefId unlockedId : def.unlocksUnits()) {
                UnitDef unlocked = CatalogFixtures.m1Stub().units().get(unlockedId);
                assertEquals(def.race(), unlocked.race(),
                        def.printedName() + " level " + def.level() + " unlocks a unit of the wrong race");
            }
        }
    }

    /** {@code RuleId.MOD_BG_010}: the Faction-Sheet module-space cap is defined for every race. */
    @Test
    void moduleSpaceLimitCoversEveryRace() {
        Catalog catalog = CatalogFixtures.m1Stub();
        assertEquals(5, FactionSheetQuery.of(catalog, Faction.TASSADAR, false).moduleSpaceLimit());
        assertEquals(5, FactionSheetQuery.of(catalog, Faction.RAYNOR, false).moduleSpaceLimit());
        assertEquals(3, FactionSheetQuery.of(catalog, Faction.KERRIGAN, false).moduleSpaceLimit());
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
     * {@code RuleId.BLG_BG_070}/{@code 090} (M10.1): exactly two named base-game technologies carry
     * a {@code TechRequiredUnitUnlock} — Summon Archon and Guardian Aspect, already pinned by name
     * in {@code TechnologyOutcomeCatalogTest} — each printed once per faction of its own race (two
     * Protoss factions each get their own "Summon Archon" copy; two Zerg factions each get their
     * own "Guardian Aspect" copy), so four physical cards total. Brood War Finding F4's three
     * replacement carriers (`docs/plans/bw1-*.md`, wired into real per-race decks at
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.3) go through the exact same per-faction
     * duplication as every other Brood War card — two Protoss factions each get their own "Summon
     * Archon and Dark Archon" copy, two Zerg factions each get their own "Guardian And Devourer
     * Aspect"/"Lurker Aspect" copy — so five named designs, two physical copies apiece. This is the
     * regression guard that a future data change can't silently add or drop a named unlock without
     * a corresponding test.
     */
    @Test
    void exactlyFiveNamedTechnologiesCarryABuildOrderUnitUnlockOncePerFactionOfTheirRace() {
        Map<String, Integer> countsByName = new HashMap<>();
        for (CardDef card : CatalogFixtures.m1Stub().cards().values()) {
            if (card instanceof CardDef.TechnologyCard tech
                    && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect
                    && !effect.unlock().isEmpty()) {
                countsByName.merge(tech.techName(), 1, Integer::sum);
            }
        }
        Map<String, Integer> expected = Map.of(
                "Guardian Aspect", 2, "Summon Archon", 2,
                "Lurker Aspect", 2, "Guardian And Devourer Aspect", 2, "Summon Archon and Dark Archon", 2);
        assertEquals(expected, countsByName,
                "one physical copy per faction of the unlocking race, both base-game and Brood War alike");
    }
}
