package engine.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.catalog.UnitIconSet;
import engine.catalog.UnitType;
import engine.state.CardId;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PVector;

/**
 * {@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code RuleId.BTL_BG_180}, {@code
 * RuleId.BTL_BG_090}/{@code RuleId.BTL_BG_100}/{@code RuleId.BTL_BG_110}, and {@code
 * RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050}/{@code
 * RuleId.GVF_BG_060} (M8.5): {@link CombatValueRules} exercised directly against real catalog
 * unit stats — the completeness backbone for Step 7's arithmetic and targeting, ahead of {@code
 * BattleDeciderTest}'s own decide-level integration coverage (docs/plans/m8-combat-core-plan.md's
 * M8.5).
 */
class CombatValueRulesTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PMap<UnitId, Unit> NO_UNITS = HashTreePMap.empty();
    private static final PlayerId PLAYER = new PlayerId("player");
    private static final UnitId ZERGLING = new UnitId(PLAYER, CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId MARINE = new UnitId(PLAYER, CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId ULTRALISK = new UnitId(PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0);
    private static final UnitId HYDRALISK = new UnitId(PLAYER, CatalogFixtures.ZERG_HYDRALISK, 0);
    private static final UnitId WRAITH = new UnitId(PLAYER, CatalogFixtures.TERRAN_WRAITH, 0);
    private static final UnitId QUEEN = new UnitId(PLAYER, CatalogFixtures.ZERG_QUEEN, 0);
    private static final UnitId GUARDIAN = new UnitId(PLAYER, CatalogFixtures.ZERG_GUARDIAN, 0);

    // Faction card pool index 0: standard(4, 5, 4, 3, ZERG_ZERGLING) — major (4,5), minor (4,3).
    private static final CardDef.CombatCard.Standard ZERG_STANDARD_1 = (CardDef.CombatCard.Standard)
            CATALOG.cards().get(CATALOG.factionCardPool().get(Faction.OVERMIND).get(0));

    // -- BTL-BG-170/180: major vs minor selection --

    @Test
    void majorValuesApplyWhenTheStandardCardsIconMatchesTheFrontLineUnit() {
        CombatValueRules.SideValues values =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);

        assertTrue(values.majorUsed(), "RuleId.BTL_BG_170: the card's icon matches the Zergling front-line unit");
        assertEquals(4, values.finalAttack());
        assertEquals(5, values.finalHealth());
    }

    @Test
    void minorValuesApplyWhenTheStandardCardsIconDoesNotMatchTheFrontLineUnit() {
        CombatValueRules.SideValues values =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND);

        assertFalse(
                values.majorUsed(), "RuleId.BTL_BG_170: the card only bears the Zergling icon, not the Hydralisk's");
        assertEquals(4, values.finalAttack());
        assertEquals(3, values.finalHealth());
    }

    // -- GVF-BG-060: support gating --

    @Test
    void supportValueCountsOnlyWhenTheSupportingUnitCanTargetTheOpposingFrontLineType() {
        CombatValueRules.SideValues values = CombatValueRules.finalValues(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(ULTRALISK, HYDRALISK), UnitType.FLYING);

        // Ultralisk can't target flying units (excluded); Hydralisk can (support 1 counted).
        assertEquals(4 + 1, values.finalAttack());
        assertEquals(5, values.finalHealth(), "RuleId.GVF_BG_060 only ever adjusts attack, never health");
    }

    @Test
    void anIncapableSupportingUnitWithNoPrintedSupportValueContributesNothing() {
        // docs/plans/gap-fix-assist-printed-unit-property-plan.md: every printed-Assist unit
        // (UnitDef.assist) also prints a support value of 0 and can target neither ground nor
        // flying, so this can't isolate "zero support value" from "incapable" using real catalog
        // data — both already guarantee a zero contribution.
        UnitId scienceVessel = new UnitId(PLAYER, CatalogFixtures.TERRAN_SCIENCE_VESSEL, 0);
        CombatValueRules.SideValues values = CombatValueRules.finalValues(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(scienceVessel), UnitType.GROUND);

        assertEquals(4, values.finalAttack());
    }

    /**
     * {@code SET-BW-008} (BW9.17, the {@code broodWarUnitOverlays()} full sweep): a supporting
     * Protoss Archon contributes its own printed support value of 2 under the base game, but its
     * Brood War overlay entry lowers that to 1 — {@code broodWar} governs which one {@code
     * finalValues} sums, not just which one {@code BuildDecider} charges for it.
     */
    @Test
    void archonsSupportValueFollowsItsOwnBroodWarOverlayEntry() {
        UnitId archon = new UnitId(PLAYER, CatalogFixtures.PROTOSS_ARCHON, 0);

        CombatValueRules.SideValues baseGame = CombatValueRules.finalValues(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(archon), UnitType.GROUND);
        CombatValueRules.SideValues broodWar = CombatValueRules.finalValues(
                CATALOG, NO_UNITS, true, ZERG_STANDARD_1, ZERGLING, Set.of(archon), UnitType.GROUND);

        assertEquals(4 + 2, baseGame.finalAttack(), "the Archon's own printed base-game support value is 2");
        assertEquals(4 + 1, broodWar.finalAttack(), "the Archon's own broodWarUnitOverlays() support value is 1");
    }

    // -- BTL-BG-090/100: reinforcement eligibility --

    @Test
    void reinforcementEligibleWhenItsOwnIconMatchesTheFrontLineUnit() {
        CardDef.CombatCard.Reinforcement reinforcement = new CardDef.CombatCard.Reinforcement(
                new CardId(900), "Test", UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), false, "");

        assertTrue(CombatValueRules.reinforcementEligible(CATALOG, NO_UNITS, reinforcement, ZERGLING, Set.of()));
    }

    /** {@code RuleId.BTL_BG_100}/{@code RuleId.KEY_BG_230} (M9.4, the specialty support icon's own ability meaning): the same widening. */
    @Test
    void reinforcementEligibleViaASpecialtySupportIconMatchingAnOwnSupportingUnit() {
        CardDef.CombatCard.Reinforcement reinforcement = new CardDef.CombatCard.Reinforcement(
                new CardId(901), "Test", UnitIconSet.of(CatalogFixtures.ZERG_HYDRALISK), true, "");

        assertTrue(CombatValueRules.reinforcementEligible(CATALOG, NO_UNITS, reinforcement, ZERGLING, Set.of(HYDRALISK)),
                "RuleId.BTL_BG_100/RuleId.KEY_BG_230: matchesSupportUnits widens eligibility to a matching supporting unit");
    }

    @Test
    void reinforcementIneligibleWhenNeitherFrontLineNorSupportMatchesAndWideningIsOff() {
        CardDef.CombatCard.Reinforcement reinforcement = new CardDef.CombatCard.Reinforcement(
                new CardId(902), "Test", UnitIconSet.of(CatalogFixtures.ZERG_HYDRALISK), false, "");

        assertFalse(
                CombatValueRules.reinforcementEligible(CATALOG, NO_UNITS, reinforcement, ZERGLING, Set.of(HYDRALISK)),
                "RuleId.BTL_BG_090: no widening without matchesSupportUnits, so a supporting-only match doesn't"
                        + " save it");
    }

    /**
     * {@code RuleId.BTL_BG_110}: once eligible, {@link CombatValueRules#reinforcementEligible}
     * would answer {@code true} again for the exact same inputs — nothing about the check itself
     * ever revokes an already-confirmed eligibility later, since it's a pure function of the same
     * frozen {@code frontLine}/{@code ownSupportingUnits} facts the reveal computed once.
     */
    @Test
    void reinforcementEligibilityIsStableOnceConfirmed() {
        CardDef.CombatCard.Reinforcement reinforcement = new CardDef.CombatCard.Reinforcement(
                new CardId(903), "Test", UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), false, "");

        assertTrue(CombatValueRules.reinforcementEligible(CATALOG, NO_UNITS, reinforcement, ZERGLING, Set.of()));
        assertTrue(
                CombatValueRules.reinforcementEligible(CATALOG, NO_UNITS, reinforcement, ZERGLING, Set.of()),
                "RuleId.BTL_BG_110: re-checking the same frozen facts yields the same eligibility");
    }

    // -- HERO-BW-030 (BW10.4, D4): a hero's own matching extension and ability list --

    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final LeadershipCardId FENIX = new LeadershipCardId(Faction.ALDARIS, Stage.II, 1);
    private static final LeadershipCardId ZERATUL = new LeadershipCardId(Faction.TASSADAR, Stage.II, 0);

    private static Unit heroUnit(UnitId id, LeadershipCardId card) {
        return new Unit(id, new UnitLocation.InArea(PLANET, 0), Optional.empty(), Optional.of(card));
    }

    /**
     * D4: Fenix, a printed Dragoon, is additionally eligible for a Reinforcement card printed
     * exclusively for High Templar (Hallucination/Psionic Storm's own real shape) via his own
     * {@code Ability.ExtendsCombatCardMatching} grant — proved with a synthetic card carrying that
     * exact icon set rather than one of the two real carriers, so this test is independent of
     * BW9.16's own Sarah Kerrigan backfill.
     */
    @Test
    void reinforcementEligibleViaFenixsOwnExtendedMatchingForHighTemplarCards() {
        UnitId fenix = new UnitId(PLAYER, CatalogFixtures.PROTOSS_DRAGOON, 0);
        PMap<UnitId, Unit> units = HashTreePMap.<UnitId, Unit>empty().plus(fenix, heroUnit(fenix, FENIX));
        CardDef.CombatCard.Reinforcement highTemplarOnly = new CardDef.CombatCard.Reinforcement(
                new CardId(904), "Test", UnitIconSet.of(CatalogFixtures.PROTOSS_HIGH_TEMPLAR), false, "");

        assertTrue(CombatValueRules.reinforcementEligible(CATALOG, units, highTemplarOnly, fenix, Set.of()),
                "HERO-BW-030 (D4): Fenix's own ExtendsCombatCardMatching grant reaches a High Templar-only card");
    }

    @Test
    void reinforcementIneligibleForAnOrdinaryDragoonEvenForAHighTemplarOnlyCard() {
        UnitId ordinaryDragoon = new UnitId(PLAYER, CatalogFixtures.PROTOSS_DRAGOON, 1);
        CardDef.CombatCard.Reinforcement highTemplarOnly = new CardDef.CombatCard.Reinforcement(
                new CardId(905), "Test", UnitIconSet.of(CatalogFixtures.PROTOSS_HIGH_TEMPLAR), false, "");

        assertFalse(CombatValueRules.reinforcementEligible(CATALOG, NO_UNITS, highTemplarOnly, ordinaryDragoon, Set.of()),
                "an ordinary Dragoon (no heroFrom) has no ExtendsCombatCardMatching grant to extend from");
    }

    @Test
    void heroAbilitiesReturnsTheGrantingCardsOwnAbilitiesForALiveHeroInstance() {
        UnitId zeratul = new UnitId(PLAYER, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0);

        PVector<Ability> abilities = CombatValueRules.heroAbilities(CATALOG, heroUnit(zeratul, ZERATUL));

        assertEquals(2, abilities.size());
        assertTrue(abilities.stream().anyMatch(a -> a instanceof Ability.Gain));
        assertTrue(abilities.stream().anyMatch(a -> a instanceof Ability.ForcesOpponentToDestroyMatchingUnit));
    }

    @Test
    void heroAbilitiesIsEmptyForANonHeroInstance() {
        Unit ordinary = new Unit(
                new UnitId(PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), new UnitLocation.InArea(PLANET, 0),
                Optional.empty(), Optional.empty());

        assertTrue(CombatValueRules.heroAbilities(CATALOG, ordinary).isEmpty());
    }

    @Test
    void heroAbilitiesIsEmptyForANullInstance() {
        assertTrue(CombatValueRules.heroAbilities(CATALOG, null).isEmpty());
    }

    // -- HERO-BW-030 (BW10.6, D4): Sarah Kerrigan's own always-major clause --

    private static final LeadershipCardId SARAH_KERRIGAN = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);

    /**
     * D4: Kerrigan's own Infested Terran figure doesn't match {@code ZERG_STANDARD_1}'s printed
     * Zergling-only icon, so an ordinary Infested Terran would use minor values here — her own
     * {@code Ability.UsesMajorCombatCardValues} grant overrides that unconditionally.
     */
    @Test
    void majorValuesApplyForKerriganRegardlessOfTheStandardCardsIconMatch() {
        UnitId kerrigan = new UnitId(PLAYER, CatalogFixtures.ZERG_INFESTED_TERRAN, 0);
        PMap<UnitId, Unit> units = HashTreePMap.<UnitId, Unit>empty().plus(kerrigan, heroUnit(kerrigan, SARAH_KERRIGAN));

        CombatValueRules.SideValues values =
                CombatValueRules.finalValues(CATALOG, units, true, ZERG_STANDARD_1, kerrigan, Set.of(), UnitType.GROUND);

        assertTrue(values.majorUsed(),
                "HERO-BW-030 (D4): Kerrigan's own UsesMajorCombatCardValues applies regardless of icon match");
        assertEquals(4, values.finalAttack());
        assertEquals(5, values.finalHealth());
    }

    @Test
    void minorValuesStillApplyForAnOrdinaryInfestedTerranWithNoMatchingIcon() {
        UnitId ordinary = new UnitId(PLAYER, CatalogFixtures.ZERG_INFESTED_TERRAN, 1);

        CombatValueRules.SideValues values =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, true, ZERG_STANDARD_1, ordinary, Set.of(), UnitType.GROUND);

        assertFalse(values.majorUsed(), "an ordinary Infested Terran has no UsesMajorCombatCardValues grant");
    }

    // -- GVF-BG-030/040/050: targeting --

    @Test
    void destroysTheFrontLineWhenCapabilityMatches() {
        CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(CATALOG, false, ZERGLING, MARINE, Set.of());

        assertInstanceOf(CombatValueRules.TargetOutcome.DestroyFrontLine.class, outcome);
    }

    @Test
    void choosesAmongSupportingUnitsWhenTheFrontLineCannotBeTargetedButASupportingUnitCan() {
        CombatValueRules.TargetOutcome outcome =
                CombatValueRules.targetOutcome(CATALOG, false, GUARDIAN, WRAITH, Set.of(MARINE));

        CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits choice =
                assertInstanceOf(CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits.class, outcome);
        assertEquals(HashTreePSet.singleton(MARINE), choice.candidates());
    }

    @Test
    void noDestructionWhenTheFrontLineCannotTargetAnything() {
        CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(CATALOG, false, QUEEN, MARINE, Set.of());

        assertInstanceOf(CombatValueRules.TargetOutcome.NoDestruction.class, outcome);
    }

    /** {@code SET-BW-008}: only the Brood War Faction Sheets print an attack for the Scourge. */
    @Test
    void aScourgeAttacksFlyersOnlyInBroodWar() {
        UnitId scourge = new UnitId(PLAYER, CatalogFixtures.ZERG_SCOURGE, 0);

        assertInstanceOf(CombatValueRules.TargetOutcome.NoDestruction.class,
                CombatValueRules.targetOutcome(CATALOG, false, scourge, WRAITH, Set.of()));
        assertInstanceOf(CombatValueRules.TargetOutcome.DestroyFrontLine.class,
                CombatValueRules.targetOutcome(CATALOG, true, scourge, WRAITH, Set.of()));
    }

    @Test
    void noDestructionWhenSupportingUnitsArePresentButNoneAreTargetable() {
        UnitId scienceVessel = new UnitId(PLAYER, CatalogFixtures.TERRAN_SCIENCE_VESSEL, 0);

        CombatValueRules.TargetOutcome outcome =
                CombatValueRules.targetOutcome(CATALOG, false, GUARDIAN, WRAITH, Set.of(scienceVessel));

        assertInstanceOf(CombatValueRules.TargetOutcome.NoDestruction.class, outcome,
                "the Guardian can target ground, but the only supporting unit present is flying");
    }
}
