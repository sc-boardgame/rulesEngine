package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * M8.1's deferred data-fidelity pass (docs/plans/m8-combat-core-plan.md's "As implemented" note):
 * every base-game {@link UnitDef}'s combat stats — {@code RuleId.GVF_BG_010}'s ground/flying
 * {@link UnitType}, {@code RuleId.GVF_BG_020}'s target capabilities, and {@code RuleId.CBT_BG_080}'s
 * support value — transcribed verbatim from {@code docs/data/units.csv}, plus the serialization
 * round-trip {@code UnitDef}'s {@code Optional<Integer> supportValue} proxy needs (present and
 * absent), per CLAUDE.md "Serialization is proven continuously".
 */
class UnitDefCombatStatsTest {

    private record Expected(
            UnitDefId id, UnitType type, boolean canTargetGround, boolean canTargetFlying,
            Optional<Integer> supportValue) {
    }

    private static Expected e(UnitDefId id, UnitType type, boolean ground, boolean flying, Integer support) {
        return new Expected(id, type, ground, flying, Optional.ofNullable(support));
    }

    /** Transcribed 1:1 from {@code docs/data/units.csv} — every base-game unit, all 25 including the Archon. */
    private static final Expected[] EXPECTED = {
            e(CatalogFixtures.ZERG_ZERGLING, UnitType.GROUND, true, false, 1),
            e(CatalogFixtures.ZERG_HYDRALISK, UnitType.GROUND, true, true, 1),
            e(CatalogFixtures.ZERG_ULTRALISK, UnitType.GROUND, true, false, 2),
            e(CatalogFixtures.ZERG_QUEEN, UnitType.FLYING, false, false, null),
            e(CatalogFixtures.ZERG_DEFILER, UnitType.GROUND, false, false, null),
            e(CatalogFixtures.ZERG_SCOURGE, UnitType.FLYING, false, true, 0),
            e(CatalogFixtures.ZERG_MUTALISK, UnitType.FLYING, true, true, 1),
            e(CatalogFixtures.ZERG_GUARDIAN, UnitType.FLYING, true, false, 2),
            e(CatalogFixtures.TERRAN_MARINE, UnitType.GROUND, true, true, 1),
            e(CatalogFixtures.TERRAN_FIREBAT, UnitType.GROUND, true, false, 1),
            e(CatalogFixtures.TERRAN_GHOST, UnitType.GROUND, true, true, 1),
            e(CatalogFixtures.TERRAN_VULTURE, UnitType.GROUND, true, true, 1),
            e(CatalogFixtures.TERRAN_GOLIATH, UnitType.GROUND, true, true, 1),
            e(CatalogFixtures.TERRAN_SIEGE_TANK, UnitType.GROUND, true, false, 2),
            e(CatalogFixtures.TERRAN_WRAITH, UnitType.FLYING, true, true, 1),
            e(CatalogFixtures.TERRAN_SCIENCE_VESSEL, UnitType.FLYING, false, false, null),
            e(CatalogFixtures.TERRAN_BATTLECRUISER, UnitType.FLYING, true, true, 2),
            e(CatalogFixtures.PROTOSS_ZEALOT, UnitType.GROUND, true, false, 1),
            e(CatalogFixtures.PROTOSS_DRAGOON, UnitType.GROUND, true, true, 1),
            e(CatalogFixtures.PROTOSS_HIGH_TEMPLAR, UnitType.GROUND, false, false, null),
            e(CatalogFixtures.PROTOSS_REAVER, UnitType.GROUND, true, false, 2),
            e(CatalogFixtures.PROTOSS_SCOUT, UnitType.FLYING, true, true, 1),
            e(CatalogFixtures.PROTOSS_ARBITER, UnitType.FLYING, false, false, null),
            e(CatalogFixtures.PROTOSS_CARRIER, UnitType.FLYING, true, true, 2),
            e(CatalogFixtures.PROTOSS_ARCHON, UnitType.GROUND, true, true, 2),
    };

    @Test
    void everyBaseGameUnitMatchesItsPrintedCombatStats() {
        Map<UnitDefId, UnitDef> units = CatalogFixtures.m1Stub().units();
        assertEquals(25, units.size());

        for (Expected expected : EXPECTED) {
            UnitDef def = units.get(expected.id());
            assertEquals(expected.type(), def.type(), () -> expected.id() + " type");
            assertEquals(expected.canTargetGround(), def.canTargetGround(), () -> expected.id() + " canTargetGround");
            assertEquals(expected.canTargetFlying(), def.canTargetFlying(), () -> expected.id() + " canTargetFlying");
            assertEquals(expected.supportValue(), def.supportValue(), () -> expected.id() + " supportValue");
        }
    }

    /**
     * {@code RuleId.CBT_BG_080}: exactly the five units with nothing printed on the Faction Sheet
     * have an absent {@code supportValue} — genuinely distinct from the Scourge's printed
     * {@code 0} (docs/plans/m8-combat-core-plan.md's Decision 1). Every one of the five is also a
     * unit that can target neither ground nor flying, so {@code RuleId.GVF_BG_060}'s "contributes
     * nothing" already covers them regardless of how the field is modeled.
     */
    @Test
    void exactlyFiveUnitsHaveNoPrintedSupportValue() {
        Map<UnitDefId, UnitDef> units = CatalogFixtures.m1Stub().units();

        long absentCount = units.values().stream().filter(u -> u.supportValue().isEmpty()).count();
        assertEquals(5, absentCount);

        assertTrue(units.get(CatalogFixtures.ZERG_QUEEN).supportValue().isEmpty());
        assertTrue(units.get(CatalogFixtures.ZERG_DEFILER).supportValue().isEmpty());
        assertTrue(units.get(CatalogFixtures.TERRAN_SCIENCE_VESSEL).supportValue().isEmpty());
        assertTrue(units.get(CatalogFixtures.PROTOSS_HIGH_TEMPLAR).supportValue().isEmpty());
        assertTrue(units.get(CatalogFixtures.PROTOSS_ARBITER).supportValue().isEmpty());

        assertEquals(Optional.of(0), units.get(CatalogFixtures.ZERG_SCOURGE).supportValue());
    }

    @Test
    void unitDefWithAnAbsentSupportValueRoundTripsThroughSerialization() {
        UnitDef original = CatalogFixtures.m1Stub().units().get(CatalogFixtures.ZERG_QUEEN);

        UnitDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.supportValue().isEmpty());
    }

    @Test
    void unitDefWithAPresentSupportValueRoundTripsThroughSerialization() {
        UnitDef original = CatalogFixtures.m1Stub().units().get(CatalogFixtures.ZERG_ZERGLING);

        UnitDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(Optional.of(1), restored.supportValue());
    }

    /** A printed {@code 0} must survive the proxy distinctly from an absent value. */
    @Test
    void unitDefWithAPrintedZeroSupportValueRoundTripsThroughSerialization() {
        UnitDef original = CatalogFixtures.m1Stub().units().get(CatalogFixtures.ZERG_SCOURGE);

        UnitDef restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(Optional.of(0), restored.supportValue());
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
