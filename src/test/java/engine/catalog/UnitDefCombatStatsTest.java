package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * M8.1's deferred data-fidelity pass (docs/plans/m8-combat-core-plan.md's "As implemented" note):
 * every base-game {@link UnitDef}'s combat stats — {@code RuleId.GVF_BG_010}'s ground/flying
 * {@link UnitType}, {@code RuleId.GVF_BG_020}'s target capabilities, {@code RuleId.KEY_BG_080}'s
 * printed Assist keyword, and {@code RuleId.CBT_BG_080}'s support value — transcribed verbatim
 * from {@code docs/data/units.csv}, plus the serialization round-trip
 * {@code UnitDef}'s plain fields need (both {@code assist} values), per CLAUDE.md "Serialization
 * is proven continuously". Also covers the Science Vessel's printed {@code RuleId.KEY_BG_040}
 * Detector trait ({@code UnitDef.abilities}, the gap-fix that introduced {@link Ability.Innate}).
 */
class UnitDefCombatStatsTest {

    private record Expected(
            UnitDefId id, UnitType type, boolean canTargetGround, boolean canTargetFlying,
            boolean assist, int supportValue, boolean detector) {
    }

    private static Expected e(
            UnitDefId id, UnitType type, boolean ground, boolean flying, boolean assist, int support) {
        return new Expected(id, type, ground, flying, assist, support, false);
    }

    private static Expected detector(
            UnitDefId id, UnitType type, boolean ground, boolean flying, boolean assist, int support) {
        return new Expected(id, type, ground, flying, assist, support, true);
    }

    /** Transcribed 1:1 from {@code docs/data/units.csv} — every base-game unit, all 25 including the Archon. */
    private static final Expected[] EXPECTED = {
            e(CatalogFixtures.ZERG_ZERGLING, UnitType.GROUND, true, false, false, 1),
            e(CatalogFixtures.ZERG_HYDRALISK, UnitType.GROUND, true, true, false, 1),
            e(CatalogFixtures.ZERG_ULTRALISK, UnitType.GROUND, true, false, false, 2),
            e(CatalogFixtures.ZERG_QUEEN, UnitType.FLYING, false, false, true, 0),
            e(CatalogFixtures.ZERG_DEFILER, UnitType.GROUND, false, false, true, 0),
            e(CatalogFixtures.ZERG_SCOURGE, UnitType.FLYING, false, false, false, 0),
            e(CatalogFixtures.ZERG_MUTALISK, UnitType.FLYING, true, true, false, 1),
            e(CatalogFixtures.ZERG_GUARDIAN, UnitType.FLYING, true, false, false, 2),
            e(CatalogFixtures.TERRAN_MARINE, UnitType.GROUND, true, true, false, 1),
            e(CatalogFixtures.TERRAN_FIREBAT, UnitType.GROUND, true, false, false, 1),
            e(CatalogFixtures.TERRAN_GHOST, UnitType.GROUND, true, true, false, 1),
            e(CatalogFixtures.TERRAN_VULTURE, UnitType.GROUND, true, false, false, 1),
            e(CatalogFixtures.TERRAN_GOLIATH, UnitType.GROUND, true, true, false, 1),
            e(CatalogFixtures.TERRAN_SIEGE_TANK, UnitType.GROUND, true, false, false, 2),
            e(CatalogFixtures.TERRAN_WRAITH, UnitType.FLYING, true, true, false, 1),
            detector(CatalogFixtures.TERRAN_SCIENCE_VESSEL, UnitType.FLYING, false, false, true, 0),
            e(CatalogFixtures.TERRAN_BATTLECRUISER, UnitType.FLYING, true, true, false, 2),
            e(CatalogFixtures.PROTOSS_ZEALOT, UnitType.GROUND, true, false, false, 1),
            e(CatalogFixtures.PROTOSS_DRAGOON, UnitType.GROUND, true, true, false, 1),
            e(CatalogFixtures.PROTOSS_HIGH_TEMPLAR, UnitType.GROUND, false, false, true, 0),
            e(CatalogFixtures.PROTOSS_REAVER, UnitType.GROUND, true, false, false, 2),
            e(CatalogFixtures.PROTOSS_SCOUT, UnitType.FLYING, true, true, false, 1),
            e(CatalogFixtures.PROTOSS_ARBITER, UnitType.FLYING, false, false, true, 0),
            e(CatalogFixtures.PROTOSS_CARRIER, UnitType.FLYING, true, true, false, 2),
            e(CatalogFixtures.PROTOSS_ARCHON, UnitType.GROUND, true, true, false, 2),
    };

    @Test
    void everyBaseGameUnitMatchesItsPrintedCombatStats() {
        Map<UnitDefId, UnitDef> units = CatalogFixtures.m1Stub().units();
        long baseGameCount = units.values().stream()
                .filter(def -> def.availability() == ComponentAvailability.BOTH).count();
        assertEquals(25, baseGameCount, "the 25 base-game units — Brood War's 8 additions carry BROOD_WAR_ONLY");

        for (Expected expected : EXPECTED) {
            UnitDef def = units.get(expected.id());
            assertEquals(expected.type(), def.type(), () -> expected.id() + " type");
            assertEquals(expected.canTargetGround(), def.canTargetGround(), () -> expected.id() + " canTargetGround");
            assertEquals(expected.canTargetFlying(), def.canTargetFlying(), () -> expected.id() + " canTargetFlying");
            assertEquals(expected.assist(), def.assist(), () -> expected.id() + " assist");
            assertEquals(expected.supportValue(), def.supportValue(), () -> expected.id() + " supportValue");
            assertEquals(expected.detector(), def.abilities().contains(new Ability.GrantsDetector()),
                    () -> expected.id() + " detector");
        }
    }

    /**
     * {@code RuleId.KEY_BG_040}: exactly one base-game unit — Terran's Science Vessel — carries a
     * printed {@code Ability.GrantsDetector} directly on its {@code UnitDef}; every other unit's
     * own {@code abilities} is empty. Mirrors {@link #exactlyTheFivePrintedAssistUnitsCarryAssist}'s
     * "exactly N, here it is" shape for the analogous {@code assist} trait.
     */
    @Test
    void exactlyOnePrintedDetectorUnitCarriesAnInnateGrantsDetector() {
        Map<UnitDefId, UnitDef> units = CatalogFixtures.m1Stub().units();

        long detectorCount = units.values().stream()
                .filter(def -> def.abilities().contains(new Ability.GrantsDetector())).count();
        assertEquals(1, detectorCount);

        assertTrue(units.get(CatalogFixtures.TERRAN_SCIENCE_VESSEL).abilities()
                .contains(new Ability.GrantsDetector()));
        assertTrue(units.get(CatalogFixtures.TERRAN_GHOST).abilities().isEmpty());
    }

    @Test
    void unitDefWithInnateAbilityRoundTripsThroughSerialization() {
        UnitDef original = CatalogFixtures.m1Stub().units().get(CatalogFixtures.TERRAN_SCIENCE_VESSEL);

        UnitDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(1, restored.abilities().size());
        assertEquals(new Ability.GrantsDetector(), restored.abilities().get(0));
    }

    @Test
    void unitDefWithoutInnateAbilitiesRoundTripsThroughSerialization() {
        UnitDef original = CatalogFixtures.m1Stub().units().get(CatalogFixtures.ZERG_ZERGLING);

        UnitDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.abilities().isEmpty());
    }

    /**
     * {@code RuleId.KEY_BG_080}: exactly the five printed Assist units carry {@code
     * UnitDef.assist} — docs/plans/gap-fix-assist-printed-unit-property-plan.md's fix, replacing
     * the old "absent supportValue" test this discriminator used to stand in for. The Scourge is
     * the interesting negative case: it prints a support value of {@code 0}, same as the five
     * Assist units, but carries no Assist keyword — {@code assist}, not {@code supportValue}, is
     * the real discriminator.
     */
    @Test
    void exactlyTheFivePrintedAssistUnitsCarryAssist() {
        Map<UnitDefId, UnitDef> units = CatalogFixtures.m1Stub().units();

        long assistCount = units.values().stream()
                .filter(def -> def.availability() == ComponentAvailability.BOTH)
                .filter(UnitDef::assist).count();
        assertEquals(5, assistCount, "the base game's 5 assist units — Brood War adds 2 more (Medic, Dark Archon)");

        assertTrue(units.get(CatalogFixtures.ZERG_QUEEN).assist());
        assertTrue(units.get(CatalogFixtures.ZERG_DEFILER).assist());
        assertTrue(units.get(CatalogFixtures.TERRAN_SCIENCE_VESSEL).assist());
        assertTrue(units.get(CatalogFixtures.PROTOSS_HIGH_TEMPLAR).assist());
        assertTrue(units.get(CatalogFixtures.PROTOSS_ARBITER).assist());

        UnitDef scourge = units.get(CatalogFixtures.ZERG_SCOURGE);
        assertEquals(0, scourge.supportValue());
        assertFalse(scourge.assist());
    }

    /**
     * Brood War Finding F5's own confirmation: two more assist units join the base game's five
     * (docs/brood-war-plan.md §5 item 1) — Terran Medic and Protoss Dark Archon.
     */
    @Test
    void broodWarAddsTwoMoreAssistUnits() {
        Map<UnitDefId, UnitDef> units = CatalogFixtures.m1Stub().units();
        assertTrue(units.get(CatalogFixtures.TERRAN_MEDIC).assist());
        assertTrue(units.get(CatalogFixtures.PROTOSS_DARK_ARCHON).assist());
        long totalAssistCount = units.values().stream().filter(UnitDef::assist).count();
        assertEquals(7, totalAssistCount);
    }

    @Test
    void unitDefWithAssistRoundTripsThroughSerialization() {
        UnitDef original = CatalogFixtures.m1Stub().units().get(CatalogFixtures.ZERG_QUEEN);

        UnitDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.assist());
        assertEquals(0, restored.supportValue());
    }

    @Test
    void unitDefWithoutAssistRoundTripsThroughSerialization() {
        UnitDef original = CatalogFixtures.m1Stub().units().get(CatalogFixtures.ZERG_ZERGLING);

        UnitDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertFalse(restored.assist());
        assertEquals(1, restored.supportValue());
    }

    private static UnitDef roundTrip(UnitDef def) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(def);
            }
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (UnitDef) in.readObject();
            }
        } catch (IOException | ClassNotFoundException ex) {
            throw new AssertionError("UnitDef failed to round-trip through serialization", ex);
        }
    }
}
