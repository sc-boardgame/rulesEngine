package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.jupiter.api.Test;

/**
 * M9.2: every {@link GainCondition} variant is plain, serializable data — the same convention
 * every other catalog type follows (see {@code AbilityTest}).
 */
class GainConditionTest {

    @Test
    void ownFrontLineIsCarriesItsUnit() {
        GainCondition.OwnFrontLineIs condition = new GainCondition.OwnFrontLineIs(CatalogFixtures.ZERG_ULTRALISK);

        assertEquals(CatalogFixtures.ZERG_ULTRALISK, condition.unit());
    }

    @Test
    void opposingFrontLineTypeCarriesItsType() {
        GainCondition.OpposingFrontLineType condition = new GainCondition.OpposingFrontLineType(UnitType.FLYING);

        assertEquals(UnitType.FLYING, condition.type());
    }

    @Test
    void ownSupportingUnitIsCarriesItsUnit() {
        GainCondition.OwnSupportingUnitIs condition =
                new GainCondition.OwnSupportingUnitIs(CatalogFixtures.TERRAN_SCIENCE_VESSEL);

        assertEquals(CatalogFixtures.TERRAN_SCIENCE_VESSEL, condition.unit());
    }

    @Test
    void everyVariantRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        assertRoundTrips(new GainCondition.OwnFrontLineIs(CatalogFixtures.TERRAN_BATTLECRUISER));
        assertRoundTrips(new GainCondition.OpposingFrontLineType(UnitType.GROUND));
        assertRoundTrips(new GainCondition.OwnSupportingUnitPresent());
        assertRoundTrips(new GainCondition.OwnBaseInBattleArea());
        assertRoundTrips(new GainCondition.OwnSupportingUnitIs(CatalogFixtures.TERRAN_SCIENCE_VESSEL));
        assertRoundTrips(new GainCondition.IsAttacker());
    }

    private static void assertRoundTrips(GainCondition original) throws IOException, ClassNotFoundException {
        GainCondition restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    private static GainCondition roundTrip(GainCondition original) throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (GainCondition) in.readObject();
        }
    }
}
