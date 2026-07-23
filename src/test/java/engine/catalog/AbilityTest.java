package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.state.CombatCardSlot;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * M9.1's first {@link Ability} variant (docs/plans/m9-combat-cards-keywords-plan.md, {@code
 * RuleId.KEY_BG_110} Gain): plain data, serializable like every other catalog type. M9.2 gives it
 * its full {@link GainCondition}-gated shape ({@code RuleId.KEY_BG_070} **vs.** among the possible
 * conditions) and wires {@code CardDef} to actually carry it.
 */
class AbilityTest {

    @Test
    void gainCarriesItsPrintedBonuses() {
        Ability.Gain gain = new Ability.Gain(2, 1);

        assertEquals(2, gain.attackBonus());
        assertEquals(1, gain.healthBonus());
    }

    /** The 2-arg constructor is unconditional — the shape every M9.1 call site used before {@link GainCondition} existed. */
    @Test
    void theTwoArgConstructorIsUnconditional() {
        Ability.Gain gain = new Ability.Gain(2, 1);

        assertTrue(gain.conditions().isEmpty());
    }

    @Test
    void gainCarriesItsConditions() {
        GainCondition condition = new GainCondition.OpposingFrontLineType(UnitType.FLYING);
        Ability.Gain gain = new Ability.Gain(1, 0, TreePVector.<GainCondition>empty().plus(condition));

        assertEquals(TreePVector.<GainCondition>empty().plus(condition), gain.conditions());
    }

    @Test
    void gainRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.Gain(3, 0);

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void gainWithConditionsRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.Gain(1, 0, TreePVector.<GainCondition>empty()
                .plus(new GainCondition.OwnFrontLineIs(CatalogFixtures.ZERG_ULTRALISK))
                .plus(new GainCondition.OpposingFrontLineType(UnitType.FLYING)));

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void cancelCarriesItsTarget() {
        Ability.Cancel cancel = new Ability.Cancel(CombatCardSlot.STANDARD);

        assertEquals(CombatCardSlot.STANDARD, cancel.target());
    }

    @Test
    void cancelRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.Cancel(CombatCardSlot.REINFORCEMENT);

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void scourgeRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.Scourge();

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void spawnBroodlingCarriesItsEligibleTargets() {
        Ability.SpawnBroodling spawnBroodling =
                new Ability.SpawnBroodling(UnitIconSet.of(CatalogFixtures.TERRAN_MARINE));

        assertEquals(UnitIconSet.of(CatalogFixtures.TERRAN_MARINE), spawnBroodling.eligibleTargets());
    }

    @Test
    void spawnBroodlingRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.SpawnBroodling(UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING));

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void grantsCloakingCarriesItsTargets() {
        Ability.GrantsCloaking grantsCloaking = new Ability.GrantsCloaking(UnitIconSet.of(CatalogFixtures.TERRAN_WRAITH));

        assertEquals(UnitIconSet.of(CatalogFixtures.TERRAN_WRAITH), grantsCloaking.targets());
    }

    @Test
    void grantsCloakingRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.GrantsCloaking(UnitIconSet.of(CatalogFixtures.ZERG_HYDRALISK));

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void grantsDetectorRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.GrantsDetector();

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void stripsOpposingCapabilityCarriesItsTargetsAndFlags() {
        Ability.StripsOpposingCapability strips =
                new Ability.StripsOpposingCapability(UnitIconSet.of(CatalogFixtures.PROTOSS_DRAGOON), true, false);

        assertEquals(UnitIconSet.of(CatalogFixtures.PROTOSS_DRAGOON), strips.targets());
        assertTrue(strips.ground());
        assertEquals(false, strips.air());
    }

    @Test
    void stripsOpposingCapabilityRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.StripsOpposingCapability(UnitIconSet.of(CatalogFixtures.TERRAN_WRAITH), true, true);

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void stripsGroundCapabilityExceptCarriesItsExemptSet() {
        Ability.StripsGroundCapabilityExcept strips =
                new Ability.StripsGroundCapabilityExcept(UnitIconSet.of(CatalogFixtures.PROTOSS_ZEALOT));

        assertEquals(UnitIconSet.of(CatalogFixtures.PROTOSS_ZEALOT), strips.exempt());
    }

    @Test
    void stripsGroundCapabilityExceptRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.StripsGroundCapabilityExcept(UnitIconSet.of(CatalogFixtures.TERRAN_FIREBAT));

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void nullifiesOpposingSupportRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.NullifiesOpposingSupport();

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void setsBothAttackToZeroRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.SetsBothAttackToZero();

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    private static Ability roundTrip(Ability original) throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (Ability) in.readObject();
        }
    }
}
