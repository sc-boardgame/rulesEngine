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
import org.junit.jupiter.api.Test;

/**
 * M8.1's deferred data-fidelity pass: {@code RuleId.GVF_BG_020}/{@code RuleId.CBT_BG_120}'s
 * printed {@code matching_units} column, modeled as {@link UnitIconSet}'s explicit
 * {@link UnitIconSet.Specific}/{@link UnitIconSet.Any} split (docs/plans/m8-combat-core-plan.md's
 * Finding 2) rather than a magic wildcard id.
 */
class UnitIconSetTest {

    @Test
    void specificMatchesOnlyItsListedUnits() {
        UnitIconSet icons = UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING, CatalogFixtures.ZERG_HYDRALISK);

        assertTrue(icons.matches(CatalogFixtures.ZERG_ZERGLING));
        assertTrue(icons.matches(CatalogFixtures.ZERG_HYDRALISK));
        assertFalse(icons.matches(CatalogFixtures.ZERG_ULTRALISK));
    }

    @Test
    void anyMatchesEveryUnit() {
        UnitIconSet icons = UnitIconSet.any();

        assertTrue(icons.matches(CatalogFixtures.ZERG_ZERGLING));
        assertTrue(icons.matches(CatalogFixtures.TERRAN_BATTLECRUISER));
        assertTrue(icons.matches(CatalogFixtures.PROTOSS_ARCHON));
    }

    @Test
    void specificRoundTripsThroughSerializationPreservingMatchOrderIndependence() {
        UnitIconSet original = UnitIconSet.of(CatalogFixtures.PROTOSS_ZEALOT, CatalogFixtures.PROTOSS_DRAGOON);

        UnitIconSet restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.matches(CatalogFixtures.PROTOSS_ZEALOT));
        assertTrue(restored.matches(CatalogFixtures.PROTOSS_DRAGOON));
        assertFalse(restored.matches(CatalogFixtures.PROTOSS_SCOUT));
    }

    @Test
    void anyRoundTripsThroughSerialization() {
        UnitIconSet original = UnitIconSet.any();

        UnitIconSet restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.matches(CatalogFixtures.TERRAN_MARINE));
    }

    private static UnitIconSet roundTrip(UnitIconSet icons) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(icons);
            }
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (UnitIconSet) in.readObject();
            }
        } catch (IOException | ClassNotFoundException ex) {
            throw new AssertionError("UnitIconSet failed to round-trip through serialization", ex);
        }
    }
}
