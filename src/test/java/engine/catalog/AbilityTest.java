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
                .plus(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_ULTRALISK)))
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

    @Test
    void returnsToTechnologyDeckRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.ReturnsToTechnologyDeck();

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void grantsBattleWideDetectorForCostCarriesItsCost() {
        Ability.GrantsBattleWideDetectorForCost ability = new Ability.GrantsBattleWideDetectorForCost(new Cost(0, 1));

        assertEquals(new Cost(0, 1), ability.cost());
    }

    @Test
    void grantsBattleWideDetectorForCostRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.GrantsBattleWideDetectorForCost(new Cost(1, 0));

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void grantsBattleWideDetectorForCardReturnRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.GrantsBattleWideDetectorForCardReturn();

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void destroyForCombatCardsCarriesItsRequiredUnitAndCount() {
        Ability.DestroyForCombatCards ability =
                new Ability.DestroyForCombatCards(UnitIconSet.of(CatalogFixtures.ZERG_DEFILER), 3);

        assertEquals(UnitIconSet.of(CatalogFixtures.ZERG_DEFILER), ability.requiredUnitPresent());
        assertEquals(3, ability.cardsDrawn());
    }

    @Test
    void destroyForCombatCardsRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.DestroyForCombatCards(UnitIconSet.of(CatalogFixtures.ZERG_DEFILER), 3);

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void grantsCloakingIfSupportingUnitPresentCarriesItsFields() {
        Ability.GrantsCloakingIfSupportingUnitPresent ability = new Ability.GrantsCloakingIfSupportingUnitPresent(
                CatalogFixtures.PROTOSS_ARBITER, UnitIconSet.of(CatalogFixtures.PROTOSS_ZEALOT));

        assertEquals(CatalogFixtures.PROTOSS_ARBITER, ability.requiredSupportingUnit());
        assertEquals(UnitIconSet.of(CatalogFixtures.PROTOSS_ZEALOT), ability.targets());
    }

    @Test
    void grantsCloakingIfSupportingUnitPresentRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.GrantsCloakingIfSupportingUnitPresent(
                CatalogFixtures.PROTOSS_ARBITER, UnitIconSet.of(CatalogFixtures.PROTOSS_ZEALOT));

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void grantsDetectorIfUnitPresentCarriesItsRequiredUnit() {
        Ability.GrantsDetectorIfUnitPresent ability =
                new Ability.GrantsDetectorIfUnitPresent(UnitIconSet.of(CatalogFixtures.ZERG_QUEEN));

        assertEquals(UnitIconSet.of(CatalogFixtures.ZERG_QUEEN), ability.requiredUnit());
    }

    @Test
    void grantsDetectorIfUnitPresentRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.GrantsDetectorIfUnitPresent(UnitIconSet.of(CatalogFixtures.ZERG_QUEEN));

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code RuleId.MOD_BG_040} (M10.3, Air Support — Cloaking Detector): no fields, every faction's grant is identical. */
    @Test
    void grantsDetectorIfOwnBaseInAreaRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.GrantsDetectorIfOwnBaseInArea();

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void recallsOneUnitCarriesItsDestinationRequirement() {
        Ability.RecallsOneUnit ability = new Ability.RecallsOneUnit(CatalogFixtures.PROTOSS_ARBITER);

        assertEquals(CatalogFixtures.PROTOSS_ARBITER, ability.destinationRequiresUnit());
    }

    @Test
    void recallsOneUnitRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.RecallsOneUnit(CatalogFixtures.PROTOSS_ARBITER);

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code HERO-BW-030} (BW10.3, Fenix): an extension to {@code BTL-BG-180}'s icon match, not a replacement. */
    @Test
    void extendsCombatCardMatchingCarriesItsExtraIconSet() {
        Ability.ExtendsCombatCardMatching ability =
                new Ability.ExtendsCombatCardMatching(UnitIconSet.of(CatalogFixtures.PROTOSS_HIGH_TEMPLAR));

        assertEquals(UnitIconSet.of(CatalogFixtures.PROTOSS_HIGH_TEMPLAR), ability.extra());
    }

    @Test
    void extendsCombatCardMatchingRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.ExtendsCombatCardMatching(UnitIconSet.of(CatalogFixtures.PROTOSS_HIGH_TEMPLAR));

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code HERO-BW-030} (BW10.3, Sarah Kerrigan): no fields, every printed carrier applies it unconditionally. */
    @Test
    void usesMajorCombatCardValuesRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.UsesMajorCombatCardValues();

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code HERO-BW-030} (BW10.5, Gantrithor): no fields — the hero unit and planet ride the destruction event, not this ability. */
    @Test
    void onDestructionDestroyEnemyOnPlanetRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.OnDestructionDestroyEnemyOnPlanet();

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
