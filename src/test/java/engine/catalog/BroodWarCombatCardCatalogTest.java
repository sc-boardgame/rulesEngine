package engine.catalog;

import static engine.catalog.AbilityFixtures.NO_ABILITIES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.effect.ValuePipeline;
import engine.rules.CombatValueRules;
import engine.state.CardId;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.1: every one of the 19 Brood War Combat
 * card designs (`SET-BW-006`), transcribed row-for-row against {@code
 * docs/data/bw_combat_cards.ods} — printed values, matching-unit icons, and typed {@link Ability}
 * content, each built independently of {@link AbilityFixtures}'s own DSL (raw {@code new
 * Ability.Gain(...)}/{@code new Ability.Splash(...)} construction) so this test cannot pass merely
 * by mirroring the production call it's checking. Every design carrying a {@link Ability.Gain}
 * also gets a {@link ValuePipeline}-level proof that its printed condition really gates the bonus
 * through a real card, not just inert catalog data.
 *
 * <p>Not yet wired into any faction's deck — {@link CombatCardFixtures#broodWarCombatCardSpecs} is
 * BW9.2's own input — so cards are built directly off that accessor via {@link
 * CombatCardFixtures#toCombatCard}, the same way {@code engine.effect.ValuePipelineTest} builds
 * off the base game's real catalog.
 */
class BroodWarCombatCardCatalogTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId PLAYER = new PlayerId("player");
    private static final CombatValueRules.CapabilityOverrides NONE = CombatValueRules.CapabilityOverrides.NONE;

    private static UnitId unit(UnitDefId type) {
        return new UnitId(PLAYER, type, 0);
    }

    private static UnitDef def(UnitDefId id) {
        return CATALOG.units().get(id);
    }

    private static PVector<GainCondition> conditions(GainCondition... c) {
        return TreePVector.from(List.of(c));
    }

    private static PVector<Ability> abilitiesOf(Ability... a) {
        return TreePVector.from(List.of(a));
    }

    private static CardDef.CombatCard cardFor(Race race, int printedNumber) {
        for (CombatCardFixtures.BroodWarCombatCardEntry entry : CombatCardFixtures.broodWarCombatCardSpecs(race)) {
            if (entry.printedNumber() == printedNumber) {
                String name = CombatCardFixtures.raceDisplayName(race) + " Combat " + printedNumber;
                return CombatCardFixtures.toCombatCard(
                        new CardId(9000 + printedNumber), name, entry.spec(), ComponentAvailability.BROOD_WAR_ONLY);
            }
        }
        throw new IllegalArgumentException("no Brood War " + race + " Combat " + printedNumber);
    }

    private static CardDef.CombatCard.Standard standard(Race race, int printedNumber) {
        return (CardDef.CombatCard.Standard) cardFor(race, printedNumber);
    }

    private static CardDef.CombatCard.Reinforcement reinforcementCard(Race race, int printedNumber) {
        return (CardDef.CombatCard.Reinforcement) cardFor(race, printedNumber);
    }

    private static void assertStandardValues(
            CardDef.CombatCard.Standard card, int majorAttack, int majorHealth, int minorAttack, int minorHealth,
            String cardText) {
        assertEquals(majorAttack, card.majorAttack());
        assertEquals(majorHealth, card.majorHealth());
        assertEquals(minorAttack, card.minorAttack());
        assertEquals(minorHealth, card.minorHealth());
        assertEquals(cardText, card.cardText());
        assertEquals(ComponentAvailability.BROOD_WAR_ONLY, card.availability());
    }

    private static final PMap<UnitId, Unit> NO_UNITS = HashTreePMap.empty();

    private static CombatValueRules.SideValues compute(
            CardDef.CombatCard.Standard card, UnitDefId frontLineUnit, UnitType opposingType) {
        UnitDefId opposingUnit =
                opposingType == UnitType.GROUND ? CatalogFixtures.ZERG_ZERGLING : CatalogFixtures.ZERG_GUARDIAN;
        return ValuePipeline.compute(
                CATALOG, NO_UNITS, false, card, unit(frontLineUnit), Set.of(), opposingType, opposingUnit,
                card.abilities(), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false, false, Integer.MAX_VALUE);
    }

    // ---------------------------------------------------------------------------------------
    // Completeness
    // ---------------------------------------------------------------------------------------

    @Test
    void nineteenDesignsTotalAcrossAllThreeRacesMatchingSetBw006() {
        assertEquals(7, CombatCardFixtures.broodWarCombatCardSpecs(Race.ZERG).size());
        assertEquals(7, CombatCardFixtures.broodWarCombatCardSpecs(Race.TERRAN).size());
        assertEquals(5, CombatCardFixtures.broodWarCombatCardSpecs(Race.PROTOSS).size());
    }

    @Test
    void everyEntrysPrintedNumberMatchesTheOdsData() {
        assertEquals(List.of(6, 10, 11, 12, 14, 19, 20), printedNumbers(Race.ZERG));
        assertEquals(List.of(4, 5, 15, 17, 18, 19, 20), printedNumbers(Race.TERRAN));
        assertEquals(List.of(1, 2, 9, 19, 20), printedNumbers(Race.PROTOSS));
    }

    private static List<Integer> printedNumbers(Race race) {
        return CombatCardFixtures.broodWarCombatCardSpecs(race).stream()
                .map(CombatCardFixtures.BroodWarCombatCardEntry::printedNumber).toList();
    }

    // ---------------------------------------------------------------------------------------
    // Zerg
    // ---------------------------------------------------------------------------------------

    @Test
    void zergCombatCardSixGainsAttackVsFlyingAndSplashesOffALurkerFrontLine() {
        CardDef.CombatCard.Standard card = standard(Race.ZERG, 6);
        assertStandardValues(card, 6, 6, 2, 5,
                "Gain +1 attack vs. a flying unit. If your front-line unit is a Lurker, gain Ground Splash Damage.");
        assertTrue(card.matchingUnits().matches(def(CatalogFixtures.ZERG_HYDRALISK), null));
        assertTrue(card.matchingUnits().matches(def(CatalogFixtures.ZERG_LURKER), null));
        assertFalse(card.matchingUnits().matches(def(CatalogFixtures.ZERG_ZERGLING), null));
        assertEquals(abilitiesOf(
                new Ability.Gain(1, 0, conditions(new GainCondition.OpposingFrontLineType(UnitType.FLYING))),
                new Ability.Splash(SplashRestriction.GROUND, UnitIconSet.any(), false,
                        conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_LURKER))), false)),
                card.abilities());

        assertEquals(7, compute(card, CatalogFixtures.ZERG_HYDRALISK, UnitType.FLYING).finalAttack());
        assertEquals(6, compute(card, CatalogFixtures.ZERG_HYDRALISK, UnitType.GROUND).finalAttack());
    }

    @Test
    void zergCombatCardsTenElevenTwelveCarryTheScourgeSacrificeTraitOnTheUnitNotTheCard() {
        // Base-game Zerg Combat 10/11/12 were the three Ability.Scourge carriers; Brood War moves
        // that trait onto the Scourge unit itself (KEY-BW-280, CatalogFixtures.broodWarUnitOverlays)
        // so these replacements print ordinary values and no text at all.
        assertCardHasNoAbilities(standard(Race.ZERG, 10), 7, 5, 5, 2);
        assertCardHasNoAbilities(standard(Race.ZERG, 11), 8, 6, 5, 2);
        assertCardHasNoAbilities(standard(Race.ZERG, 12), 9, 6, 5, 2);
        for (int printed : List.of(10, 11, 12)) {
            CardDef.CombatCard.Standard card = standard(Race.ZERG, printed);
            assertTrue(card.matchingUnits().matches(def(CatalogFixtures.ZERG_SCOURGE), null));
            assertTrue(card.matchingUnits().matches(def(CatalogFixtures.ZERG_INFESTED_TERRAN), null));
            assertFalse(card.matchingUnits().matches(def(CatalogFixtures.ZERG_MUTALISK), null));
        }
    }

    private static void assertCardHasNoAbilities(
            CardDef.CombatCard.Standard card, int majorAttack, int majorHealth, int minorAttack, int minorHealth) {
        assertStandardValues(card, majorAttack, majorHealth, minorAttack, minorHealth, "");
        assertTrue(card.abilities().isEmpty());
    }

    @Test
    void zergCombatCardFourteenRestrictsSplashToTheFirebatFamilyAndGatesADevourerAttackBonus() {
        CardDef.CombatCard.Standard card = standard(Race.ZERG, 14);
        assertStandardValues(card, 7, 8, 3, 4,
                "If your front-line unit is a Mutalisk, gain Ground Splash Damage. This splash damage can only "
                        + "destroy a Marine, Zealot, or Zergling unit. If your front-line unit is a Devourer, gain "
                        + "+1 attack.");
        assertTrue(card.matchingUnits().matches(def(CatalogFixtures.ZERG_MUTALISK), null));
        assertTrue(card.matchingUnits().matches(def(CatalogFixtures.ZERG_DEVOURER), null));
        assertEquals(abilitiesOf(
                new Ability.Splash(SplashRestriction.GROUND,
                        UnitIconSet.of(CatalogFixtures.TERRAN_MARINE, CatalogFixtures.PROTOSS_ZEALOT, CatalogFixtures.ZERG_ZERGLING),
                        false, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_MUTALISK))), false),
                new Ability.Gain(1, 0, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_DEVOURER))))),
                card.abilities());

        assertEquals(8, compute(card, CatalogFixtures.ZERG_DEVOURER, UnitType.GROUND).finalAttack());
        assertEquals(7, compute(card, CatalogFixtures.ZERG_MUTALISK, UnitType.GROUND).finalAttack());
    }

    @Test
    void zergCombatCardNineteenGatesADevourerHealthBonusAndSplashesOffALurker() {
        CardDef.CombatCard.Standard card = standard(Race.ZERG, 19);
        assertStandardValues(card, 8, 7, 3, 4,
                "If your front-line unit is a Lurker, gain Ground Splash Damage. If your front-line unit is a "
                        + "Devourer, gain +1 health.");
        assertEquals(abilitiesOf(
                new Ability.Splash(SplashRestriction.GROUND, UnitIconSet.any(), false,
                        conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_LURKER))), false),
                new Ability.Gain(0, 1, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_DEVOURER))))),
                card.abilities());

        assertEquals(8, compute(card, CatalogFixtures.ZERG_DEVOURER, UnitType.GROUND).finalHealth());
        assertEquals(7, compute(card, CatalogFixtures.ZERG_LURKER, UnitType.GROUND).finalHealth());
    }

    @Test
    void zergCombatCardTwentyGatesATwoHealthDevourerBonusAndSplashesOffALurker() {
        CardDef.CombatCard.Standard card = standard(Race.ZERG, 20);
        assertStandardValues(card, 7, 7, 3, 4,
                "If your front-line unit is a Lurker, gain Ground Splash Damage. If your front-line unit is a "
                        + "Devourer, gain +2 health.");
        assertEquals(abilitiesOf(
                new Ability.Splash(SplashRestriction.GROUND, UnitIconSet.any(), false,
                        conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_LURKER))), false),
                new Ability.Gain(0, 2, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_DEVOURER))))),
                card.abilities());

        assertEquals(9, compute(card, CatalogFixtures.ZERG_DEVOURER, UnitType.GROUND).finalHealth());
        assertEquals(7, compute(card, CatalogFixtures.ZERG_LURKER, UnitType.GROUND).finalHealth());
    }

    // ---------------------------------------------------------------------------------------
    // Terran
    // ---------------------------------------------------------------------------------------

    @Test
    void terranCombatCardFourRestrictsSplashToTheFirebatFamilyOffAFirebatFrontLine() {
        CardDef.CombatCard.Standard card = standard(Race.TERRAN, 4);
        assertStandardValues(card, 6, 6, 3, 4,
                "If your front-line unit is a Firebat, gain Ground Splash Damage. This splash damage can only "
                        + "destroy a Marine, Zealot, or Zergling unit.");
        assertEquals(abilitiesOf(new Ability.Splash(SplashRestriction.GROUND,
                        UnitIconSet.of(CatalogFixtures.TERRAN_MARINE, CatalogFixtures.PROTOSS_ZEALOT, CatalogFixtures.ZERG_ZERGLING),
                        false, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.TERRAN_FIREBAT))), false)),
                card.abilities());
    }

    @Test
    void terranCombatCardFiveGainsAttackAndRestrictsSplashOffAFirebatFrontLine() {
        CardDef.CombatCard.Standard card = standard(Race.TERRAN, 5);
        assertStandardValues(card, 5, 5, 3, 4,
                "If your front-line unit is a Firebat, gain +1 attack and Ground Splash Damage. This splash "
                        + "damage can only destroy a Marine, Zealot, or Zergling unit.");
        assertEquals(abilitiesOf(
                new Ability.Gain(1, 0, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.TERRAN_FIREBAT)))),
                new Ability.Splash(SplashRestriction.GROUND,
                        UnitIconSet.of(CatalogFixtures.TERRAN_MARINE, CatalogFixtures.PROTOSS_ZEALOT, CatalogFixtures.ZERG_ZERGLING),
                        false, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.TERRAN_FIREBAT))), false)),
                card.abilities());

        assertEquals(6, compute(card, CatalogFixtures.TERRAN_FIREBAT, UnitType.GROUND).finalAttack());
        assertEquals(5, compute(card, CatalogFixtures.TERRAN_MARINE, UnitType.GROUND).finalAttack());
    }

    @Test
    void terranCombatCardFifteenGatesASiegeTankHealthBonus() {
        CardDef.CombatCard.Standard card = standard(Race.TERRAN, 15);
        assertStandardValues(card, 7, 7, 2, 5, "If your front-line unit is a Siege Tank, gain +1 health.");
        assertTrue(card.matchingUnits().matches(def(CatalogFixtures.TERRAN_VULTURE), null));
        assertTrue(card.matchingUnits().matches(def(CatalogFixtures.TERRAN_VALKYRIE), null));
        assertTrue(card.matchingUnits().matches(def(CatalogFixtures.TERRAN_SIEGE_TANK), null));
        assertEquals(
                abilitiesOf(new Ability.Gain(0, 1, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.TERRAN_SIEGE_TANK))))),
                card.abilities());

        assertEquals(8, compute(card, CatalogFixtures.TERRAN_SIEGE_TANK, UnitType.GROUND).finalHealth());
        assertEquals(7, compute(card, CatalogFixtures.TERRAN_VULTURE, UnitType.GROUND).finalHealth());
    }

    @Test
    void terranCombatCardsSeventeenAndEighteenGrantHealthAndMoveAWorker() {
        for (int printed : List.of(17, 18)) {
            CardDef.CombatCard.Reinforcement card = reinforcementCard(Race.TERRAN, printed);
            assertFalse(card.matchesSupportUnits());
            assertEquals("Gain +1 health and, if able, move one worker from your Worker Pool to your Unavailable Pool.",
                    card.cardText());
            assertTrue(card.matchingUnits().matches(def(CatalogFixtures.TERRAN_BATTLECRUISER), null));
            assertTrue(card.matchingUnits().matches(def(CatalogFixtures.TERRAN_GOLIATH), null));
            assertFalse(card.matchingUnits().matches(def(CatalogFixtures.TERRAN_MARINE), null));
            assertEquals(abilitiesOf(new Ability.Gain(0, 1), new Ability.MovesWorkerToUnavailablePool()), card.abilities());
        }
    }

    @Test
    void terranCombatCardNineteenGainsAttackVsFlyingAndSplashesOffAValkyrieFrontLine() {
        CardDef.CombatCard.Standard card = standard(Race.TERRAN, 19);
        assertStandardValues(card, 6, 7, 1, 6,
                "Gain +2 attack vs. a flying unit. If your front-line unit is a Valkyrie, gain Flying Splash Damage.");
        assertEquals(abilitiesOf(
                new Ability.Gain(2, 0, conditions(new GainCondition.OpposingFrontLineType(UnitType.FLYING))),
                new Ability.Splash(SplashRestriction.FLYING, UnitIconSet.any(), false,
                        conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.TERRAN_VALKYRIE))), false)),
                card.abilities());

        assertEquals(8, compute(card, CatalogFixtures.TERRAN_GOLIATH, UnitType.FLYING).finalAttack());
        assertEquals(6, compute(card, CatalogFixtures.TERRAN_GOLIATH, UnitType.GROUND).finalAttack());
    }

    @Test
    void terranCombatCardTwentyIsAnUnconditionalFlyingSplashCard() {
        CardDef.CombatCard.Standard card = standard(Race.TERRAN, 20);
        assertStandardValues(card, 9, 6, 6, 1, "Flying Splash Damage");
        assertTrue(card.matchingUnits().matches(def(CatalogFixtures.TERRAN_VALKYRIE), null));
        assertFalse(card.matchingUnits().matches(def(CatalogFixtures.TERRAN_WRAITH), null));
        assertEquals(abilitiesOf(new Ability.Splash(SplashRestriction.FLYING)), card.abilities());
    }

    // ---------------------------------------------------------------------------------------
    // Protoss
    // ---------------------------------------------------------------------------------------

    @Test
    void protossCombatCardOneGatesADarkTemplarAttackBonus() {
        CardDef.CombatCard.Standard card = standard(Race.PROTOSS, 1);
        assertStandardValues(card, 6, 7, 2, 5, "If your front-line unit is a Dark Templar, gain +1 attack.");
        assertEquals(
                abilitiesOf(new Ability.Gain(1, 0, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.PROTOSS_DARK_TEMPLAR))))),
                card.abilities());

        assertEquals(7, compute(card, CatalogFixtures.PROTOSS_DARK_TEMPLAR, UnitType.GROUND).finalAttack());
        assertEquals(6, compute(card, CatalogFixtures.PROTOSS_ZEALOT, UnitType.GROUND).finalAttack());
    }

    @Test
    void protossCombatCardTwoGatesTwoIndependentBonusesOffCorsairOrDarkTemplar() {
        CardDef.CombatCard.Standard card = standard(Race.PROTOSS, 2);
        assertStandardValues(card, 7, 5, 2, 5,
                "If your front-line unit is a Corsair, gain +2 health. If your front-line unit is a Dark "
                        + "Templar, gain +1 attack and +2 health.");
        assertEquals(abilitiesOf(
                new Ability.Gain(0, 2, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.PROTOSS_CORSAIR)))),
                new Ability.Gain(1, 2, conditions(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.PROTOSS_DARK_TEMPLAR))))),
                card.abilities());

        assertEquals(7, compute(card, CatalogFixtures.PROTOSS_CORSAIR, UnitType.GROUND).finalHealth());
        assertEquals(8, compute(card, CatalogFixtures.PROTOSS_DARK_TEMPLAR, UnitType.GROUND).finalAttack());
        assertEquals(7, compute(card, CatalogFixtures.PROTOSS_DARK_TEMPLAR, UnitType.GROUND).finalHealth());
        assertEquals(5, compute(card, CatalogFixtures.PROTOSS_ZEALOT, UnitType.GROUND).finalHealth());
    }

    @Test
    void protossCombatCardNineGainsAttackVsFlying() {
        CardDef.CombatCard.Standard card = standard(Race.PROTOSS, 9);
        assertStandardValues(card, 7, 8, 4, 3, "Gain +1 attack vs. a flying unit.");
        assertEquals(abilitiesOf(new Ability.Gain(1, 0, conditions(new GainCondition.OpposingFrontLineType(UnitType.FLYING)))),
                card.abilities());

        assertEquals(8, compute(card, CatalogFixtures.PROTOSS_SCOUT, UnitType.FLYING).finalAttack());
        assertEquals(7, compute(card, CatalogFixtures.PROTOSS_SCOUT, UnitType.GROUND).finalAttack());
    }

    @Test
    void protossCombatCardNineteenIsAWildcardReinforcementGrantingHealth() {
        CardDef.CombatCard.Reinforcement card = reinforcementCard(Race.PROTOSS, 19);
        assertFalse(card.matchesSupportUnits());
        assertEquals("Gain +1 health.", card.cardText());
        assertTrue(card.matchingUnits().matches(def(CatalogFixtures.PROTOSS_ZEALOT), null));
        assertTrue(card.matchingUnits().matches(def(CatalogFixtures.ZERG_ZERGLING), null));
        assertEquals(abilitiesOf(new Ability.Gain(0, 1)), card.abilities());
    }

    @Test
    void protossCombatCardTwentyRequiresBothACorsairFrontLineAndAFlyingOpponent() {
        CardDef.CombatCard.Standard card = standard(Race.PROTOSS, 20);
        assertStandardValues(card, 7, 6, 3, 4, "If your front-line unit is a Corsair, gain +1 attack vs. a flying unit.");
        assertEquals(abilitiesOf(new Ability.Gain(1, 0, conditions(
                        new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.PROTOSS_CORSAIR)),
                        new GainCondition.OpposingFrontLineType(UnitType.FLYING)))),
                card.abilities());

        assertEquals(8, compute(card, CatalogFixtures.PROTOSS_CORSAIR, UnitType.FLYING).finalAttack());
        assertEquals(7, compute(card, CatalogFixtures.PROTOSS_CORSAIR, UnitType.GROUND).finalAttack());
        assertEquals(7, compute(card, CatalogFixtures.PROTOSS_DARK_TEMPLAR, UnitType.FLYING).finalAttack());
    }

    // ---------------------------------------------------------------------------------------
    // Serialization
    // ---------------------------------------------------------------------------------------

    @Test
    void broodWarStandardCombatCardRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        CardDef.CombatCard.Standard original = standard(Race.ZERG, 6);

        CardDef.CombatCard.Standard restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void broodWarReinforcementCombatCardRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        CardDef.CombatCard.Reinforcement original = reinforcementCard(Race.TERRAN, 17);

        CardDef.CombatCard.Reinforcement restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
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
