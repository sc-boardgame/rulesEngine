package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * M8.1's deferred data-fidelity pass: {@code RuleId.GVF_BG_020}/{@code RuleId.CBT_BG_120}'s
 * printed {@code matching_units} column, modeled as {@link UnitIconSet}'s explicit
 * {@link UnitIconSet.Specific}/{@link UnitIconSet.Any} split (docs/plans/m8-combat-core-plan.md's
 * Finding 2) rather than a magic wildcard id.
 */
class UnitIconSetTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static UnitDef unit(UnitDefId id) {
        return CATALOG.units().get(id);
    }

    @Test
    void specificMatchesOnlyItsListedUnits() {
        UnitIconSet icons = UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING, CatalogFixtures.ZERG_HYDRALISK);

        assertTrue(icons.matches(unit(CatalogFixtures.ZERG_ZERGLING), null));
        assertTrue(icons.matches(unit(CatalogFixtures.ZERG_HYDRALISK), null));
        assertFalse(icons.matches(unit(CatalogFixtures.ZERG_ULTRALISK), null));
    }

    @Test
    void anyMatchesEveryUnit() {
        UnitIconSet icons = UnitIconSet.any();

        assertTrue(icons.matches(unit(CatalogFixtures.ZERG_ZERGLING), null));
        assertTrue(icons.matches(unit(CatalogFixtures.TERRAN_BATTLECRUISER), null));
        assertTrue(icons.matches(unit(CatalogFixtures.PROTOSS_ARCHON), null));
    }

    /** (BW9.8, F5): "all opposing ground/flying units" (Disruptive Web, Charon Boosters, BW10's Zeratul). */
    @Test
    void ofTypeMatchesEveryUnitOfThatTypeAndNoOther() {
        UnitIconSet ground = UnitIconSet.ofType(UnitType.GROUND);

        assertTrue(ground.matches(unit(CatalogFixtures.ZERG_ZERGLING), null), "Zergling is a ground unit");
        assertTrue(ground.matches(unit(CatalogFixtures.PROTOSS_ZEALOT), null), "Zealot is a ground unit");
        assertFalse(ground.matches(unit(CatalogFixtures.TERRAN_WRAITH), null), "Wraith is a flying unit");
    }

    /** (BW10.3, D4, HERO-BW-020): matches only the one unit instance carrying that card's own hero token. */
    @Test
    void heroMatchesOnlyTheUnitInstanceItGrantedAndNeverAnOrdinaryUnitOfTheSameType() {
        LeadershipCardId granter = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);
        LeadershipCardId otherCard = new LeadershipCardId(Faction.OVERMIND, Stage.II, 1);
        UnitIconSet icons = UnitIconSet.hero(granter);
        UnitId id = new UnitId(new PlayerId("player"), CatalogFixtures.ZERG_INFESTED_TERRAN, 0);
        UnitLocation.InArea location = new UnitLocation.InArea(new PlanetId("p"), 0);
        Unit ordinary = new Unit(id, location);
        Unit thisHero = new Unit(id, location, Optional.empty(), Optional.of(granter));
        Unit otherHero = new Unit(id, location, Optional.empty(), Optional.of(otherCard));

        assertFalse(icons.matches(unit(CatalogFixtures.ZERG_INFESTED_TERRAN), null),
                "no live instance at all — never matches");
        assertFalse(icons.matches(unit(CatalogFixtures.ZERG_INFESTED_TERRAN), ordinary),
                "an ordinary unit of the same printed type is not a hero");
        assertFalse(icons.matches(unit(CatalogFixtures.ZERG_INFESTED_TERRAN), otherHero),
                "a hero granted by a different card does not match");
        assertTrue(icons.matches(unit(CatalogFixtures.ZERG_INFESTED_TERRAN), thisHero));
    }

    @Test
    void heroRoundTripsThroughSerialization() {
        LeadershipCardId granter = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);
        UnitIconSet original = UnitIconSet.hero(granter);

        UnitIconSet restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        UnitId id = new UnitId(new PlayerId("player"), CatalogFixtures.ZERG_INFESTED_TERRAN, 0);
        Unit thisHero = new Unit(
                id, new UnitLocation.InArea(new PlanetId("p"), 0), Optional.empty(), Optional.of(granter));
        assertTrue(restored.matches(unit(CatalogFixtures.ZERG_INFESTED_TERRAN), thisHero));
    }

    @Test
    void specificRoundTripsThroughSerializationPreservingMatchOrderIndependence() {
        UnitIconSet original = UnitIconSet.of(CatalogFixtures.PROTOSS_ZEALOT, CatalogFixtures.PROTOSS_DRAGOON);

        UnitIconSet restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.matches(unit(CatalogFixtures.PROTOSS_ZEALOT), null));
        assertTrue(restored.matches(unit(CatalogFixtures.PROTOSS_DRAGOON), null));
        assertFalse(restored.matches(unit(CatalogFixtures.PROTOSS_SCOUT), null));
    }

    @Test
    void anyRoundTripsThroughSerialization() {
        UnitIconSet original = UnitIconSet.any();

        UnitIconSet restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.matches(unit(CatalogFixtures.TERRAN_MARINE), null));
    }

    @Test
    void ofTypeRoundTripsThroughSerialization() {
        UnitIconSet original = UnitIconSet.ofType(UnitType.FLYING);

        UnitIconSet restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.matches(unit(CatalogFixtures.TERRAN_WRAITH), null));
        assertFalse(restored.matches(unit(CatalogFixtures.ZERG_ZERGLING), null));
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
