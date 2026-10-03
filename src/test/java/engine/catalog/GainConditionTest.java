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
 * M9.2: every {@link GainCondition} variant is plain, serializable data — the same convention
 * every other catalog type follows (see {@code AbilityTest}).
 */
class GainConditionTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static UnitDef unit(UnitDefId id) {
        return CATALOG.units().get(id);
    }

    @Test
    void ownFrontLineIsCarriesItsUnits() {
        GainCondition.OwnFrontLineIs condition =
                new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_ULTRALISK));

        assertEquals(UnitIconSet.of(CatalogFixtures.ZERG_ULTRALISK), condition.units());
    }

    @Test
    void ownFrontLineIsMatchesAnyUnitInItsSet() {
        GainCondition.OwnFrontLineIs condition = new GainCondition.OwnFrontLineIs(
                UnitIconSet.of(CatalogFixtures.TERRAN_MARINE, CatalogFixtures.TERRAN_FIREBAT, CatalogFixtures.TERRAN_GHOST));

        assertTrue(condition.units().matches(unit(CatalogFixtures.TERRAN_MARINE), null));
        assertTrue(condition.units().matches(unit(CatalogFixtures.TERRAN_FIREBAT), null));
        assertTrue(condition.units().matches(unit(CatalogFixtures.TERRAN_GHOST), null));
        assertFalse(condition.units().matches(unit(CatalogFixtures.TERRAN_MEDIC), null));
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
        assertRoundTrips(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.TERRAN_BATTLECRUISER)));
        assertRoundTrips(new GainCondition.OpposingFrontLineType(UnitType.GROUND));
        assertRoundTrips(new GainCondition.OwnSupportingUnitPresent());
        assertRoundTrips(new GainCondition.OwnBaseInBattleArea());
        assertRoundTrips(new GainCondition.OwnSupportingUnitIs(CatalogFixtures.TERRAN_SCIENCE_VESSEL));
        assertRoundTrips(new GainCondition.IsAttacker());
        assertRoundTrips(new GainCondition.HasSufficientStrength());
        assertRoundTrips(new GainCondition.OwnFrontLineIsAnyHero());
        assertRoundTrips(new GainCondition.ExceedsOpposingHealthBy(3));
        assertRoundTrips(new GainCondition.AnyOf(org.pcollections.TreePVector.from(java.util.List.of(
                new GainCondition.ExceedsOpposingHealthBy(3), new GainCondition.OwnFrontLineIsAnyHero()))));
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
