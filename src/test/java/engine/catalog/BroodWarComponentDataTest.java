package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.query.FactionSheetQuery;
import engine.state.BuildingType;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.ResourceCardId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * BW1 ("Component data &amp; catalog schema", docs/brood-war-plan.md §6): the Brood War component
 * library ingested into {@link Catalog} — {@link ComponentAvailability} on every component family
 * (D2a), the {@link AreaDef}/{@link AreaRestriction} consolidation (D9), {@link BuildingDef}'s
 * pluralized {@code unlocksUnits} (Finding F3), and {@link FactionSheetDef} (D2b) — proven against
 * the real transcribed data ({@code docs/data/bw_*}), not just that the schema compiles. Mirrors
 * {@code BuildingModuleAuthoringAuditTest}/{@code AbilityAuthoringAuditTest}'s own "prove the data
 * is genuinely real" bar for a milestone with no behavioral {@code Decider} of its own yet.
 */
class BroodWarComponentDataTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    // -- RuleId.SET_BW_005/006/007: ComponentAvailability, base-game removal lists --

    /**
     * {@code RuleId.SET_BW_006}: "each faction's Combat deck now contains 20 cards instead of 18"
     * — 5 Terran/Zerg and 3 Protoss named Combat cards are removed per deck (docs/rules.md's own
     * revision-list note), each faction of a race carrying its own tagged copy ({@code
     * CORE-BG-020}: two factions per race, each with an independently shufflable deck), so the
     * whole catalog carries twice the per-deck count.
     */
    @Test
    void exactlyTheNamedCoreCombatCardsAreMarkedBaseOnlyUnderSetBw006() {
        Map<Race, Long> removedByRace = new HashMap<>();
        for (CardDef card : CATALOG.cards().values()) {
            if (card instanceof CardDef.CombatCard && card.availability() == ComponentAvailability.BASE_ONLY) {
                removedByRace.merge(raceOf(card), 1L, Long::sum);
            }
        }
        assertEquals(10L, removedByRace.get(Race.TERRAN), "5 removed Combat cards x 2 Terran factions");
        assertEquals(10L, removedByRace.get(Race.ZERG), "5 removed Combat cards x 2 Zerg factions");
        assertEquals(6L, removedByRace.get(Race.PROTOSS), "3 removed Combat cards x 2 Protoss factions");

        Set<String> removedTerranNames = namesOf(ComponentAvailability.BASE_ONLY, Race.TERRAN);
        assertTrue(removedTerranNames.containsAll(Set.of(
                "Terran Combat 4", "Terran Combat 5", "Terran Combat 15", "Terran Combat 17", "Terran Combat 18")));
        Set<String> removedZergNames = namesOf(ComponentAvailability.BASE_ONLY, Race.ZERG);
        assertTrue(removedZergNames.containsAll(Set.of(
                "Zerg Combat 6", "Zerg Combat 10", "Zerg Combat 11", "Zerg Combat 12", "Zerg Combat 14")));
        Set<String> removedProtossNames = namesOf(ComponentAvailability.BASE_ONLY, Race.PROTOSS);
        assertTrue(removedProtossNames.containsAll(Set.of(
                "Protoss Combat 1", "Protoss Combat 2", "Protoss Combat 9")));
    }

    /**
     * docs/rules.md's own {@code SET-BW-006} revision-list note also names four Technology
     * designs removed under Brood War (Terran Siege Mode/Lockdown, Protoss Increased Reaver
     * Capacity/Summon Archon) — a separate fact from the Combat-deck's own 18→20 resize above,
     * with its own, non-uniform per-design copy count ({@code SPO-BG-110}'s "non-fungible
     * copies" — Siege Mode/Lockdown/Increased Reaver Capacity already print more than one physical
     * copy per deck in the base game).
     */
    @Test
    void theNamedCoreTechnologyCardsAreMarkedBaseOnlyUnderSetBw006() {
        Set<String> removedTerranNames = namesOf(ComponentAvailability.BASE_ONLY, Race.TERRAN);
        assertTrue(removedTerranNames.containsAll(Set.of("Siege Mode", "Lockdown")));
        Set<String> removedProtossNames = namesOf(ComponentAvailability.BASE_ONLY, Race.PROTOSS);
        assertTrue(removedProtossNames.containsAll(Set.of("Increased Reaver Capacity", "Summon Archon")));

        long removedTerranTechCopies = CATALOG.cards().values().stream()
                .filter(c -> c instanceof CardDef.TechnologyCard && c.availability() == ComponentAvailability.BASE_ONLY
                        && raceOf(c) == Race.TERRAN)
                .count();
        assertEquals(8L, removedTerranTechCopies, "(Siege Mode x2 + Lockdown x2) x 2 Terran factions");
    }

    /**
     * {@code RuleId.SET_BW_007}'s own revision-list note names the physical <em>tokens</em>
     * removed — Terran Barracks II–III/Starport I–III (5 tokens) and Protoss Gateway II–III/
     * Robotics Facility I (3 tokens) — but Starport I's own token swap is a same-content
     * physically-larger reprint (docs/brood-war-plan.md §5 item 4, owner-confirmed), so only 4 of
     * the 5 Terran tokens carry a real <em>data</em> change and are marked {@code BASE_ONLY}; 0
     * Zerg (confirmed by {@code BLG-BW-095}'s own note that Brood War touches no Zerg building at
     * all).
     */
    @Test
    void exactlyTheNamedCoreBuildingLevelsAreMarkedBaseOnlyUnderSetBw007() {
        Map<Race, Long> removedByRace = new HashMap<>();
        for (BuildingDef def : CATALOG.buildings().values()) {
            if (def.availability() == ComponentAvailability.BASE_ONLY) {
                removedByRace.merge(def.race(), 1L, Long::sum);
            }
        }
        assertEquals(4L, removedByRace.get(Race.TERRAN), "Barracks II-III + Starport II-III (Starport I's own data is unchanged)");
        assertEquals(3L, removedByRace.get(Race.PROTOSS));
        assertFalse(removedByRace.containsKey(Race.ZERG));

        assertEquals(ComponentAvailability.BASE_ONLY, CATALOG.buildings().get(CatalogFixtures.TERRAN_BARRACKS_2).availability());
        assertEquals(ComponentAvailability.BASE_ONLY, CATALOG.buildings().get(CatalogFixtures.TERRAN_BARRACKS_3).availability());
        assertEquals(ComponentAvailability.BASE_ONLY, CATALOG.buildings().get(CatalogFixtures.TERRAN_STARPORT_2).availability());
        assertEquals(ComponentAvailability.BASE_ONLY, CATALOG.buildings().get(CatalogFixtures.TERRAN_STARPORT_3).availability());
        // Starport I's own token is physically larger but its content is unchanged (owner-confirmed).
        assertEquals(ComponentAvailability.BOTH, CATALOG.buildings().get(CatalogFixtures.TERRAN_STARPORT_1).availability());
        assertEquals(ComponentAvailability.BASE_ONLY, CATALOG.buildings().get(CatalogFixtures.PROTOSS_GATEWAY_2).availability());
        assertEquals(ComponentAvailability.BASE_ONLY, CATALOG.buildings().get(CatalogFixtures.PROTOSS_GATEWAY_3).availability());
        assertEquals(ComponentAvailability.BASE_ONLY,
                CATALOG.buildings().get(CatalogFixtures.PROTOSS_ROBOTICS_FACILITY_1).availability());
    }

    /** Every one of the 8 new units (docs/data/bw_units.csv) is real, BROOD_WAR_ONLY, catalog data. */
    @Test
    void theEightNewBroodWarUnitsAreRealComponentData() {
        Map<UnitDefId, UnitDef> units = CATALOG.units();
        long broodWarOnlyCount = units.values().stream()
                .filter(def -> def.availability() == ComponentAvailability.BROOD_WAR_ONLY).count();
        assertEquals(8, broodWarOnlyCount);

        UnitDef lurker = units.get(CatalogFixtures.ZERG_LURKER);
        assertEquals(new Cost(1, 1), lurker.cost());
        assertEquals(3, lurker.componentCount());
        assertEquals(UnitType.GROUND, lurker.type());
        assertTrue(lurker.abilities().contains(new Ability.GrantsCloaking(UnitIconSet.of(CatalogFixtures.ZERG_LURKER))));

        UnitDef darkTemplar = units.get(CatalogFixtures.PROTOSS_DARK_TEMPLAR);
        assertTrue(darkTemplar.abilities()
                .contains(new Ability.GrantsCloaking(UnitIconSet.of(CatalogFixtures.PROTOSS_DARK_TEMPLAR))));

        UnitDef devourer = units.get(CatalogFixtures.ZERG_DEVOURER);
        assertEquals(new Cost(1, 0), devourer.cost());
        assertEquals(UnitType.FLYING, devourer.type());
        assertTrue(devourer.abilities().isEmpty());

        // BW8.2 (KEY-BW-280): Infested Terran carries Sacrifice directly on this base units()
        // entry — no overlay needed, it's a Brood-War-only unit to begin with.
        UnitDef infestedTerran = units.get(CatalogFixtures.ZERG_INFESTED_TERRAN);
        assertEquals(new Ability.Sacrifice(), infestedTerran.abilities().get(0));
        assertEquals(1, infestedTerran.abilities().size());

        UnitDef darkArchon = units.get(CatalogFixtures.PROTOSS_DARK_ARCHON);
        assertTrue(darkArchon.assist());
        assertEquals(new Cost(0, 0), darkArchon.cost());
    }

    /**
     * {@code SET-BW-008}/Decision D2b's own two-unit stat overlay: Protoss Archon is restatted
     * (support 2 → 1, cost 0/1 → 0/2 gas); Zerg Scourge's own overlay (BW8.2, {@code KEY-BW-280})
     * costs 2 gas instead of 1, attacks flying units and has Sacrifice, none of which the base
     * Faction Sheets print. Not cited as a
     * covered {@code RuleId} here — {@code SET-BW-008} isn't fully honored until Leadership (BW3)
     * supplies real Brood War starting units/workers/transports too.
     */
    @Test
    void archonAndScourgeEachCarryABroodWarStatOverlay() {
        UnitDef archonOverlay = CATALOG.broodWarUnitOverlays().get(CatalogFixtures.PROTOSS_ARCHON);
        assertEquals(new Cost(0, 2), archonOverlay.cost());
        assertEquals(1, archonOverlay.supportValue());
        UnitDef archonBase = CATALOG.units().get(CatalogFixtures.PROTOSS_ARCHON);
        assertEquals(new Cost(0, 1), archonBase.cost());
        assertEquals(2, archonBase.supportValue());

        UnitDef scourgeOverlay = CATALOG.broodWarUnitOverlays().get(CatalogFixtures.ZERG_SCOURGE);
        UnitDef scourgeBase = CATALOG.units().get(CatalogFixtures.ZERG_SCOURGE);
        assertEquals(new Ability.Sacrifice(), scourgeOverlay.abilities().get(0));
        assertEquals(1, scourgeOverlay.abilities().size());
        assertTrue(scourgeBase.abilities().isEmpty());
        assertEquals(new Cost(0, 1), scourgeBase.cost());
        assertEquals(new Cost(0, 2), scourgeOverlay.cost());
        assertEquals(scourgeBase.type(), scourgeOverlay.type());
        assertEquals(scourgeBase.canTargetGround(), scourgeOverlay.canTargetGround());
        assertFalse(scourgeBase.canTargetFlying());
        assertTrue(scourgeOverlay.canTargetFlying());
        assertEquals(scourgeBase.supportValue(), scourgeOverlay.supportValue());
    }

    // -- Decision D9: AreaDef/AreaRestriction, the six Brood War planets --

    /**
     * docs/data/bw_planets.csv, confirming Decision D9 exactly: three areas carry the strategic
     * flag (Erebus Station area 1, Gehenna Station area 0, Hydrax area 3), three planets have none
     * at all — so {@code strategic} is a real per-area fact, not a per-planet one.
     */
    @Test
    void exactlyThreeBroodWarAreasAreStrategic() {
        Map<PlanetDefId, PlanetDef> planets = CATALOG.planets();
        long strategicCount = planets.values().stream()
                .filter(def -> def.availability() == ComponentAvailability.BROOD_WAR_ONLY)
                .flatMap(def -> def.areas().stream())
                .filter(AreaDef::strategic)
                .count();
        assertEquals(3, strategicCount);

        assertTrue(planets.get(CatalogFixtures.EREBUS_STATION).areas().get(1).strategic());
        assertTrue(planets.get(CatalogFixtures.GEHENNA_STATION).areas().get(0).strategic());
        assertTrue(planets.get(CatalogFixtures.HYDRAX).areas().get(3).strategic());
        assertTrue(planets.get(CatalogFixtures.AVERNUS_STATION).areas().stream().noneMatch(AreaDef::strategic));
        assertTrue(planets.get(CatalogFixtures.MORIA).areas().stream().noneMatch(AreaDef::strategic));
        assertTrue(planets.get(CatalogFixtures.PALADINO_BELT).areas().stream().noneMatch(AreaDef::strategic));
    }

    /** {@code RuleId.UNIT_BW_015} data half: Avernus Station's printed ground/flying restrictions. */
    @Test
    void avernusStationHasThePrintedGroundAndFlyingRestrictions() {
        PlanetDef avernus = CATALOG.planets().get(CatalogFixtures.AVERNUS_STATION);
        assertEquals(3, avernus.areaCount());
        assertEquals(AreaRestriction.GROUND_ONLY, avernus.areas().get(0).restriction());
        assertEquals(AreaRestriction.FLYING_ONLY, avernus.areas().get(1).restriction());
        assertEquals(AreaRestriction.GROUND_ONLY, avernus.areas().get(2).restriction());
        assertEquals(List.of(4, 2, 3), avernus.unitLimitPerArea());
        assertEquals(List.of(0, 1, 0), avernus.conquestPointValues());
        assertEquals(EnumSet.of(Side.NORTH, Side.EAST, Side.WEST), avernus.connectorSides());
        assertEquals(ComponentAvailability.BROOD_WAR_ONLY, avernus.availability());
    }

    /**
     * {@code RuleId.SET_BW_009}'s own Resource-card half: a Brood War planet's mineral/gas areas
     * are ordinary {@link ResourceCardDef} entries, the exact mechanism {@code RES-BG-*} already
     * reads for every base-game area — "function[ing] exactly like [a] core counterpart" needed no
     * new catalog shape, just real data (docs/data/bw_planets.csv's own {@code mineral}/{@code gas}
     * columns).
     */
    @Test
    void broodWarPlanetsUseTheOrdinaryResourceCardMechanism() {
        PlanetId hydrax = new PlanetId(CatalogFixtures.HYDRAX.name());
        ResourceCardDef area0 = CATALOG.resourceCards().get(new ResourceCardId.AreaResourceCardId(hydrax, 0));
        assertEquals(ResourceType.MINERAL, area0.type());
        assertEquals(2, area0.capacity());
        ResourceCardDef area2 = CATALOG.resourceCards().get(new ResourceCardId.AreaResourceCardId(hydrax, 2));
        assertEquals(ResourceType.GAS, area2.type());
        assertEquals(3, area2.capacity());
        // Area 1/3 have neither mineral nor gas printed — no ResourceCardDef entry at all.
        assertNull(CATALOG.resourceCards().get(new ResourceCardId.AreaResourceCardId(hydrax, 1)));
    }

    /** Every base-game area is unrestricted/non-strategic — D9's own "no base-game behavior change." */
    @Test
    void everyBaseGamePlanetsAreasAreUnrestrictedAndNonStrategic() {
        for (PlanetDef def : CATALOG.planets().values()) {
            if (def.availability() != ComponentAvailability.BOTH) {
                continue;
            }
            for (AreaDef area : def.areas()) {
                assertEquals(AreaRestriction.ANY, area.restriction(), def.printedName());
                assertFalse(area.strategic(), def.printedName());
            }
        }
    }

    @Test
    void planetDefWithAreaDefsRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        PlanetDef original = CATALOG.planets().get(CatalogFixtures.HYDRAX);

        PlanetDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(4, restored.areaCount());
        assertTrue(restored.areas().get(3).strategic());
    }

    // -- Finding F3 (BLG-BW-095) / BLG-BW-097 --

    /** Terran Barracks III (Brood War) shows four unit images — {@code RuleId.BLG_BW_095}. */
    @Test
    void terranBarracksThreeUnlocksFourUnitsUnderBroodWar() {
        BuildingDef def = CATALOG.buildings().get(CatalogFixtures.TERRAN_BARRACKS_3_BW);
        assertEquals(List.of(
                CatalogFixtures.TERRAN_MARINE, CatalogFixtures.TERRAN_FIREBAT,
                CatalogFixtures.TERRAN_MEDIC, CatalogFixtures.TERRAN_GHOST), def.unlocksUnits());
        assertEquals(ComponentAvailability.BROOD_WAR_ONLY, def.availability());
    }

    /**
     * {@code RuleId.BLG_BW_097}: the Protoss Robotics Bay has no core counterpart — a genuinely new,
     * two-level building family on the same track the base game's (now {@code BASE_ONLY}) Robotics
     * Facility occupied.
     */
    @Test
    void protossRoboticsBayIsATwoLevelBroodWarOnlyFamily() {
        BuildingDef level1 = CATALOG.buildings().get(CatalogFixtures.PROTOSS_ROBOTICS_BAY_1);
        BuildingDef level2 = CATALOG.buildings().get(CatalogFixtures.PROTOSS_ROBOTICS_BAY_2);
        assertEquals(List.of(CatalogFixtures.PROTOSS_CORSAIR), level1.unlocksUnits());
        assertEquals(List.of(CatalogFixtures.PROTOSS_CORSAIR, CatalogFixtures.PROTOSS_REAVER), level2.unlocksUnits());
        assertEquals(BuildingType.SECOND, level1.track());
        assertEquals(level1.track(), level2.track());
        assertEquals(CATALOG.buildings().get(CatalogFixtures.PROTOSS_ROBOTICS_FACILITY_1).track(), level1.track());
    }

    @Test
    void buildingDefWithMultipleUnlocksRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        BuildingDef original = CATALOG.buildings().get(CatalogFixtures.TERRAN_BARRACKS_3_BW);

        BuildingDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(4, restored.unlocksUnits().size());
    }

    // -- Decision D2b: FactionSheetDef --

    /** The base-game sheet's data matches what {@code Catalog} used to carry directly. */
    @Test
    void baseGameFactionSheetCarriesTheRealPrintedNumbers() {
        FactionSheetDef kerrigan = FactionSheetQuery.of(CATALOG, Faction.KERRIGAN, false);
        assertEquals(2, kerrigan.normalOrderTokenCounts().get(OrderType.BUILD));
        assertEquals(1, kerrigan.specialOrderTokenCounts().get(OrderType.BUILD));
        assertEquals(6, kerrigan.combatCardHandLimit());
        assertEquals(7, kerrigan.startingWorkers());
        assertEquals(1, kerrigan.startingTransports());
        assertEquals(3, kerrigan.moduleSpaceLimit());
        assertEquals(5, kerrigan.startingUnits().size());

        FactionSheetDef raynor = FactionSheetQuery.of(CATALOG, Faction.RAYNOR, false);
        assertEquals(8, raynor.combatCardHandLimit());
        assertEquals(5, raynor.moduleSpaceLimit());
        assertEquals(0, raynor.normalOrderTokenCounts().get(OrderType.STAR));
    }

    /**
     * {@code SET-BW-008}: the Brood War sheet replaces the core sheet wholesale — larger
     * module-space caps ({@code docs/data/bw_modules_spaces.ods}), the same hand limit ({@code
     * docs/brood-war-plan.md §5} item 3: "no ... hand-limit change under BW"), and an empty starting
     * roster (Decision D2b: it moves onto the player's Stage I Leadership card, not built yet).
     * Only Mengsk's own sheet carries a Star order token (Decision D13, {@code The Sons Of Korhal}
     * — no rule ID of its own; the printed count and {@code SPO-BW-037}'s later "executes as
     * special" clause are both out of this milestone's scope).
     */
    @Test
    void broodWarFactionSheetReplacesTheCoreSheetWholesale() {
        FactionSheetDef kerrigan = FactionSheetQuery.of(CATALOG, Faction.KERRIGAN, true);
        assertEquals(5, kerrigan.moduleSpaceLimit());
        assertEquals(6, kerrigan.combatCardHandLimit());
        assertTrue(kerrigan.startingUnits().isEmpty());
        assertEquals(0, kerrigan.startingWorkers());
        assertEquals(0, kerrigan.startingTransports());
        assertEquals(0, kerrigan.normalOrderTokenCounts().get(OrderType.STAR));

        FactionSheetDef raynor = FactionSheetQuery.of(CATALOG, Faction.RAYNOR, true);
        assertEquals(6, raynor.moduleSpaceLimit());
        assertEquals(8, raynor.combatCardHandLimit());
        assertEquals(0, raynor.normalOrderTokenCounts().get(OrderType.STAR));

        FactionSheetDef tassadar = FactionSheetQuery.of(CATALOG, Faction.TASSADAR, true);
        assertEquals(6, tassadar.moduleSpaceLimit());

        FactionSheetDef mengsk = FactionSheetQuery.of(CATALOG, Faction.MENGSK, true);
        assertEquals(1, mengsk.normalOrderTokenCounts().get(OrderType.STAR));
        assertEquals(0, mengsk.specialOrderTokenCounts().get(OrderType.STAR));
    }

    @Test
    void factionSheetDefRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        FactionSheetDef original = FactionSheetQuery.of(CATALOG, Faction.MENGSK, true);

        FactionSheetDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(1, restored.normalOrderTokenCounts().get(OrderType.STAR));
    }

    // -- InstallationDef --

    /**
     * The Infested Command Center's printed component count (2 per Zerg faction, owner-confirmed)
     * — not a claim on {@code INST-BW-050} itself, which describes how it enters play and its
     * build-order exception, neither implemented until BW4/BW9.
     */
    @Test
    void infestedCommandCenterIsTheOnlyRealInstallationEntry() {
        // BW4.4 adds two more real entries (The Overmind, Warp Gate); BW10.9 adds a fourth
        // (Cerebrate Doggath) — still real catalog data, just each capped at one-per-card rather
        // than a printed physical figure count.
        assertEquals(4, CATALOG.installations().size());
        InstallationDef center = CATALOG.installations().get(CatalogFixtures.INFESTED_COMMAND_CENTER);
        assertEquals(Race.ZERG, center.race());
        assertEquals(2, center.componentCount());
    }

    /** {@code INST-BW-040} (BW4.4): The Overmind and Warp Gate — one-per-card by construction. */
    @Test
    void overmindAndWarpGateInstallationsAreOnePerCard() {
        InstallationDef overmind = CATALOG.installations().get(CatalogFixtures.OVERMIND_TOKEN);
        assertEquals(Race.ZERG, overmind.race());
        assertEquals(1, overmind.componentCount());

        InstallationDef warpGate = CATALOG.installations().get(CatalogFixtures.WARP_GATE_TOKEN);
        assertEquals(Race.PROTOSS, warpGate.race());
        assertEquals(1, warpGate.componentCount());
    }

    /** {@code INST-BW-040} (BW10.9): Cerebrate Doggath's own installation — one-per-card by construction. */
    @Test
    void cerebrateInstallationIsOnePerCard() {
        InstallationDef cerebrate = CATALOG.installations().get(CatalogFixtures.CEREBRATE_TOKEN);
        assertEquals(Race.ZERG, cerebrate.race());
        assertEquals(1, cerebrate.componentCount());
    }

    @Test
    void installationDefRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        InstallationDef original = CATALOG.installations().get(CatalogFixtures.INFESTED_COMMAND_CENTER);

        InstallationDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    // -- helpers --

    private static Race raceOf(CardDef card) {
        for (Map.Entry<Faction, org.pcollections.PVector<engine.state.CardId>> entry : CATALOG.factionCardPool().entrySet()) {
            if (entry.getValue().contains(card.id())) {
                return entry.getKey().race();
            }
        }
        throw new IllegalStateException("card not in any faction pool: " + card.printedName());
    }

    private static Set<String> namesOf(ComponentAvailability availability, Race race) {
        Set<String> names = new java.util.HashSet<>();
        for (CardDef card : CATALOG.cards().values()) {
            if (card.availability() == availability && raceOf(card) == race) {
                names.add(card.printedName());
            }
        }
        return names;
    }

    @SuppressWarnings("unchecked")
    private static <T> T roundTrip(T value) throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (T) in.readObject();
        }
    }
}
