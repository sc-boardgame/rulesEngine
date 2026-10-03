package engine.effect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.GainCondition;
import engine.catalog.Race;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDefId;
import engine.catalog.UnitIconSet;
import engine.catalog.UnitType;
import engine.catalog.Stage;
import engine.rules.CombatValueRules;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * M9.1 (docs/plans/m9-combat-cards-keywords-plan.md's Decision 6): {@link ValuePipeline} is {@code
 * RuleId.BTL_BG_160} sub-step (b) as an ordered pipeline. Its acceptance criterion is behavior
 * preservation — with no active abilities, it must compute exactly what {@link
 * CombatValueRules#finalValues} alone already computed (mirrored from {@code
 * engine.rules.CombatValueRulesTest}) — plus proof that the one real stage (additive bonuses) and
 * the pipeline's statelessness ({@code RuleId.KEY_BG_010}) actually work.
 *
 * <p>M9.2 extends this with {@code RuleId.KEY_BG_110}/{@code RuleId.KEY_BG_070}'s gated bonuses
 * and {@code RuleId.BTL_BG_180}'s standard-card gate. M9.4 extends it further with capability
 * modification, support modification, and absolute overrides — {@link #NO_ABILITIES}/{@link
 * #NONE} are the identity values every pre-M9.4 call site here still passes.
 */
class ValuePipelineTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId PLAYER = new PlayerId("player");
    private static final UnitId ZERGLING = new UnitId(PLAYER, CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId HYDRALISK = new UnitId(PLAYER, CatalogFixtures.ZERG_HYDRALISK, 0);
    private static final UnitId ULTRALISK = new UnitId(PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0);
    private static final UnitId GUARDIAN = new UnitId(PLAYER, CatalogFixtures.ZERG_GUARDIAN, 0);

    private static final TreePVector<Ability> NO_ABILITIES = TreePVector.empty();
    private static final CombatValueRules.CapabilityOverrides NONE = CombatValueRules.CapabilityOverrides.NONE;
    private static final PMap<UnitId, Unit> NO_UNITS = HashTreePMap.empty();

    // GainCondition.HasSufficientStrength (BW9.6) is exercised by its own dedicated tests below;
    // every other call site here supplies this so the condition, if ever present, would provably
    // never hold — it never actually appears in any Ability these other tests construct.
    private static final int IRRELEVANT_OPPOSING_FINAL_HEALTH = Integer.MAX_VALUE;

    // Faction card pool index 0: standard(4, 5, 4, 3, ZERG_ZERGLING) — major (4,5), minor (4,3).
    private static final CardDef.CombatCard.Standard ZERG_STANDARD_1 = (CardDef.CombatCard.Standard)
            CATALOG.cards().get(CATALOG.factionCardPool().get(Faction.OVERMIND).get(0));

    // Faction card pool index 6: standard(8, 7, 3, 4, ZERG_ULTRALISK, ZERG_GUARDIAN) with
    // Ability.Gain(0, 1, [OwnFrontLineIs(ZERG_ULTRALISK)]) — "if your front-line unit is an
    // Ultralisk, gain +1 health" (M9.2).
    private static final CardDef.CombatCard.Standard ZERG_STANDARD_ULTRALISK_CONDITIONAL =
            (CardDef.CombatCard.Standard) CATALOG.cards().get(CATALOG.factionCardPool().get(Faction.OVERMIND).get(6));

    private static CombatValueRules.SideValues compute(
            CardDef.CombatCard.Standard standard, UnitId frontLine, UnitType opposingFrontLineType) {
        UnitDefId opposingFrontLineUnit =
                opposingFrontLineType == UnitType.GROUND ? ZERGLING.type() : GUARDIAN.type();
        return ValuePipeline.compute(
                CATALOG, NO_UNITS, false, standard, frontLine, Set.of(), opposingFrontLineType, opposingFrontLineUnit,
                standard.abilities(), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false, false,
                        IRRELEVANT_OPPOSING_FINAL_HEALTH);
    }

    @Test
    void withNoActiveAbilitiesComputesExactlyWhatCombatValueRulesAlreadyDid() {
        CombatValueRules.SideValues expected =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);

        CombatValueRules.SideValues actual = compute(ZERG_STANDARD_1, ZERGLING, UnitType.GROUND);

        assertEquals(expected, actual);
    }

    @Test
    void minorValuesCasePassesThroughUnchangedToo() {
        CombatValueRules.SideValues expected =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND);

        CombatValueRules.SideValues actual = compute(ZERG_STANDARD_1, HYDRALISK, UnitType.GROUND);

        assertFalse(actual.majorUsed());
        assertEquals(expected, actual);
    }

    @Test
    void aGainAbilityAddsItsBonusOnTopOfTheBaseValues() {
        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);

        CombatValueRules.SideValues withGain = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(new Ability.Gain(2, 1)), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES,
                NONE, false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        assertEquals(base.finalAttack() + 2, withGain.finalAttack());
        assertEquals(base.finalHealth() + 1, withGain.finalHealth());
    }

    /**
     * {@code RuleId.KEY_BG_010}: an ability supplied for one call must never affect a later call —
     * there is no field or cache in {@link ValuePipeline}/{@link HookRegistry} an ability could
     * use to leak past the skirmish it was computed for.
     */
    @Test
    void anAbilitySuppliedForOneCallHasNoEffectOnANextCallThatOmitsIt() {
        ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(new Ability.Gain(99, 99)), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES,
                NONE, false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        CombatValueRules.SideValues expected =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);
        CombatValueRules.SideValues nextCall = compute(ZERG_STANDARD_1, ZERGLING, UnitType.GROUND);

        assertEquals(expected, nextCall);
        assertTrue(nextCall.finalAttack() < 99, "the previous call's Gain must not have leaked forward");
    }

    /**
     * {@code RuleId.BTL_BG_180}: the standard card's own ability applies only when its printed
     * icon matches the front-line unit ({@code majorUsed}) — a Gain supplied as {@code
     * standardAbilities} must not apply in the minor-values case.
     */
    @Test
    void standardCardsOwnAbilityIsIgnoredWhenMinorValuesApply() {
        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND);

        CombatValueRules.SideValues actual = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(new Ability.Gain(5, 5)), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES,
                NONE, false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        assertFalse(actual.majorUsed());
        assertEquals(base, actual, "a standard card's own ability must not fire when its icon doesn't match (BTL-BG-180)");
    }

    /**
     * {@code RuleId.BTL_BG_160} term (3): a reinforcement's ability applies unconditionally once
     * supplied — the caller already gates it on {@code CombatValueRules.reinforcementEligible}
     * before ever including it here, so {@code ValuePipeline} applies no further gate of its own.
     */
    @Test
    void reinforcementAbilityAppliesEvenWhenTheStandardCardIsMinor() {
        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND);

        CombatValueRules.SideValues actual = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, TreePVector.<Ability>empty().plus(new Ability.Gain(3, 0)), NO_ABILITIES, NO_ABILITIES,
                NONE, false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        assertEquals(base.finalAttack() + 3, actual.finalAttack());
    }

    /** {@code RuleId.KEY_BG_070} **vs.**: the bonus applies only if the opposing front-line unit's type matches. */
    @Test
    void gainVsConditionGatesOnTheOpposingFrontLineType() {
        Ability.Gain vsFlying = new Ability.Gain(1, 0,
                TreePVector.<GainCondition>empty().plus(new GainCondition.OpposingFrontLineType(UnitType.FLYING)));

        CombatValueRules.SideValues vsGround = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(vsFlying), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false,
                false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues vsFlyingOpponent = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.FLYING, GUARDIAN.type(),
                TreePVector.<Ability>empty().plus(vsFlying), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false,
                false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);
        assertEquals(base.finalAttack(), vsGround.finalAttack(), "no bonus vs. a ground opponent");
        assertEquals(base.finalAttack() + 1, vsFlyingOpponent.finalAttack(), "bonus applies vs. a flying opponent");
    }

    /** {@code RuleId.KEY_BG_070} **vs.**: the bonus applies only if the opposing front-line unit is exactly the named one. */
    @Test
    void gainVsConditionGatesOnASpecificOpposingUnit() {
        Ability.Gain vsArchon = new Ability.Gain(3, 0,
                TreePVector.<GainCondition>empty().plus(new GainCondition.OpposingFrontLineIs(CatalogFixtures.PROTOSS_ARCHON)));
        UnitId archon = new UnitId(PLAYER, CatalogFixtures.PROTOSS_ARCHON, 0);

        CombatValueRules.SideValues vsArchonOpponent = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, archon.type(),
                TreePVector.<Ability>empty().plus(vsArchon), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false,
                false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues vsOtherOpponent = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(vsArchon), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false,
                false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);
        assertEquals(base.finalAttack() + 3, vsArchonOpponent.finalAttack(), "bonus applies vs. the named unit");
        assertEquals(base.finalAttack(), vsOtherOpponent.finalAttack(), "no bonus vs. any other unit");
    }

    /**
     * {@code RuleId.KEY_BG_070} **vs.**: the bonus applies only if the opposing front-line unit's race
     * matches, and {@code OpposingFrontLineIsNot} excludes one specific unit from that race match
     * (EMP Shockwave's own "any OTHER Protoss unit").
     */
    @Test
    void gainVsConditionGatesOnOpposingRaceExcludingASpecificUnit() {
        Ability.Gain vsOtherProtoss = new Ability.Gain(1, 0, TreePVector.<GainCondition>empty()
                .plus(new GainCondition.OpposingFrontLineRace(Race.PROTOSS))
                .plus(new GainCondition.OpposingFrontLineIsNot(CatalogFixtures.PROTOSS_ARCHON)));
        UnitId archon = new UnitId(PLAYER, CatalogFixtures.PROTOSS_ARCHON, 0);
        UnitId zealot = new UnitId(PLAYER, CatalogFixtures.PROTOSS_ZEALOT, 0);

        CombatValueRules.SideValues vsArchonOpponent = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, archon.type(),
                TreePVector.<Ability>empty().plus(vsOtherProtoss), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE,
                false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues vsZealotOpponent = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, zealot.type(),
                TreePVector.<Ability>empty().plus(vsOtherProtoss), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE,
                false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues vsZerglingOpponent = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(vsOtherProtoss), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE,
                false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);
        assertEquals(base.finalAttack(), vsArchonOpponent.finalAttack(), "the Archon is excluded from this bonus");
        assertEquals(base.finalAttack() + 1, vsZealotOpponent.finalAttack(), "bonus applies vs. any other Protoss unit");
        assertEquals(base.finalAttack(), vsZerglingOpponent.finalAttack(), "no bonus vs. a non-Protoss unit");
    }

    /**
     * {@code RuleId.KEY_BG_070}/{@code KEY_BG_050}: EMP Shockwave's real catalog data — "+3 attack
     * vs. an Archon unit or +1 attack vs. any other Protoss unit", authored as two {@code Gain}s.
     */
    @Test
    void empShockwaveGrantsTieredBonusAgainstProtossOpponentsFromTheRealCatalogCard() {
        CardDef.TechnologyCard empShockwave = (CardDef.TechnologyCard) CATALOG.cards().values().stream()
                .filter(card -> card instanceof CardDef.TechnologyCard tech && "EMP Shockwave".equals(tech.techName()))
                .findFirst().orElseThrow();
        PVector<Ability> abilities =
                ((TechnologyOutcome.JoinsCombatDeckAsReinforcement) empShockwave.outcome()).abilities();

        UnitId archon = new UnitId(PLAYER, CatalogFixtures.PROTOSS_ARCHON, 0);
        UnitId zealot = new UnitId(PLAYER, CatalogFixtures.PROTOSS_ZEALOT, 0);

        CombatValueRules.SideValues vsArchon = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, archon.type(),
                NO_ABILITIES, abilities, NO_ABILITIES, NO_ABILITIES, NONE, false, false,
                        IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues vsZealot = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, zealot.type(),
                NO_ABILITIES, abilities, NO_ABILITIES, NO_ABILITIES, NONE, false, false,
                        IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues vsZergling = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, abilities, NO_ABILITIES, NO_ABILITIES, NONE, false, false,
                        IRRELEVANT_OPPOSING_FINAL_HEALTH);

        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);
        assertEquals(base.finalAttack() + 3, vsArchon.finalAttack(), "+3 vs. an Archon");
        assertEquals(base.finalAttack() + 1, vsZealot.finalAttack(), "+1 vs. any other Protoss unit");
        assertEquals(base.finalAttack(), vsZergling.finalAttack(), "no bonus vs. a non-Protoss unit");
    }

    /** {@code RuleId.KEY_BG_110}: "if your front-line unit is an Ultralisk" — real catalog data. */
    @Test
    void gainOwnFrontLineConditionUsesTheRealCatalogCard() {
        CombatValueRules.SideValues withUltralisk =
                compute(ZERG_STANDARD_ULTRALISK_CONDITIONAL, ULTRALISK, UnitType.GROUND);
        CombatValueRules.SideValues withGuardian =
                compute(ZERG_STANDARD_ULTRALISK_CONDITIONAL, GUARDIAN, UnitType.GROUND);

        CombatValueRules.SideValues baseWithGuardian =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_ULTRALISK_CONDITIONAL, GUARDIAN, Set.of(), UnitType.GROUND);
        assertTrue(withUltralisk.majorUsed());
        assertTrue(withGuardian.majorUsed(), "both Ultralisk and Guardian match the card's printed icons");
        assertEquals(8, withUltralisk.finalHealth(), "the +1 health bonus applies only for the Ultralisk specifically");
        assertEquals(baseWithGuardian.finalHealth(), withGuardian.finalHealth(), "no bonus when the front-line unit is the Guardian instead");
    }

    /**
     * {@code HERO-BW-030} (BW10.4, D4): {@code GainCondition.OwnFrontLineIs(UnitIconSet.Hero(...))}
     * — every hero's own front-line Gain (Gantrithor's here) — needs the live front-line {@link
     * Unit} instance, not just its printed type, since a hero Carrier and an ordinary Carrier share
     * the same {@code UnitDefId}. BW10.3 flagged {@link #conditionsHold}'s own {@code null}
     * placeholder as unconsumed until this milestone threaded the real instance through.
     */
    @Test
    void conditionsHoldOwnFrontLineIsHeroReadsTheLiveInstanceNotJustThePrintedType() {
        LeadershipCardId gantrithor = new LeadershipCardId(Faction.TASSADAR, Stage.II, 1);
        PlanetId planet = new PlanetId(CatalogFixtures.PRIDEWATER.name());
        UnitId heroCarrier = new UnitId(PLAYER, CatalogFixtures.PROTOSS_CARRIER, 0);
        UnitId ordinaryCarrier = new UnitId(PLAYER, CatalogFixtures.PROTOSS_CARRIER, 1);
        Unit heroInstance = new Unit(heroCarrier, new UnitLocation.InArea(planet, 0), Optional.empty(), Optional.of(gantrithor));
        Unit ordinaryInstance = new Unit(ordinaryCarrier, new UnitLocation.InArea(planet, 0), Optional.empty(), Optional.empty());
        PVector<GainCondition> condition =
                TreePVector.<GainCondition>empty().plus(new GainCondition.OwnFrontLineIs(UnitIconSet.hero(gantrithor)));

        assertTrue(ValuePipeline.conditionsHold(
                CATALOG, condition, heroInstance, heroCarrier, Set.of(), UnitType.GROUND, ZERGLING.type(), false, false,
                0, IRRELEVANT_OPPOSING_FINAL_HEALTH, Integer.MIN_VALUE));
        assertFalse(ValuePipeline.conditionsHold(
                CATALOG, condition, ordinaryInstance, ordinaryCarrier, Set.of(), UnitType.GROUND, ZERGLING.type(), false,
                false, 0, IRRELEVANT_OPPOSING_FINAL_HEALTH, Integer.MIN_VALUE), "an ordinary Carrier of the same printed type isn't Gantrithor");
        assertFalse(ValuePipeline.conditionsHold(
                CATALOG, condition, null, heroCarrier, Set.of(), UnitType.GROUND, ZERGLING.type(), false, false, 0,
                IRRELEVANT_OPPOSING_FINAL_HEALTH, Integer.MIN_VALUE), "no live unit in scope must never spuriously match a Hero condition");
    }

    /**
     * (BW11, Heroic Strategy) {@code GainCondition.ExceedsOpposingHealthBy(3)}: "exceed your
     * opponent's health by 3 or more" holds at a lead of exactly 3 and fails at 2; the
     * {@code Integer.MIN_VALUE} "no real value" sentinel never holds, even against a very low
     * opposing health.
     */
    @Test
    void conditionsHoldExceedsOpposingHealthByComparesBothRevealedHealthValues() {
        PVector<GainCondition> condition =
                TreePVector.<GainCondition>singleton(new GainCondition.ExceedsOpposingHealthBy(3));

        assertTrue(ValuePipeline.conditionsHold(
                CATALOG, condition, null, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(), false, false,
                0, 5, 8), "8 vs 5 is a lead of exactly 3");
        assertFalse(ValuePipeline.conditionsHold(
                CATALOG, condition, null, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(), false, false,
                0, 6, 8), "8 vs 6 is a lead of only 2");
        assertFalse(ValuePipeline.conditionsHold(
                CATALOG, condition, null, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(), false, false,
                0, Integer.MIN_VALUE, Integer.MIN_VALUE), "the sentinel never holds, and never overflows");
    }

    /**
     * (BW11, Heroic Strategy) {@code GainCondition.AnyOf}: holds when either alternative holds —
     * a hero front line with no health lead, or a health lead with an ordinary front line — and
     * fails only when neither does. {@code OwnFrontLineIsAnyHero} reads the live instance.
     */
    @Test
    void conditionsHoldAnyOfHoldsWhenEitherAlternativeHolds() {
        PlanetId planet = new PlanetId(CatalogFixtures.PRIDEWATER.name());
        UnitId ultralisk = new UnitId(PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0);
        Unit hero = new Unit(ultralisk, new UnitLocation.InArea(planet, 0), Optional.empty(),
                Optional.of(new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0)));
        Unit ordinary = new Unit(ultralisk, new UnitLocation.InArea(planet, 0), Optional.empty(), Optional.empty());
        PVector<GainCondition> condition = TreePVector.<GainCondition>singleton(new GainCondition.AnyOf(
                TreePVector.from(List.of(
                        new GainCondition.ExceedsOpposingHealthBy(3), new GainCondition.OwnFrontLineIsAnyHero()))));

        assertTrue(ValuePipeline.conditionsHold(
                CATALOG, condition, hero, ultralisk, Set.of(), UnitType.GROUND, ZERGLING.type(), false, false,
                0, 6, 8), "a hero front line, lead of only 2");
        assertTrue(ValuePipeline.conditionsHold(
                CATALOG, condition, ordinary, ultralisk, Set.of(), UnitType.GROUND, ZERGLING.type(), false, false,
                0, 5, 8), "an ordinary front line, lead of 3");
        assertFalse(ValuePipeline.conditionsHold(
                CATALOG, condition, ordinary, ultralisk, Set.of(), UnitType.GROUND, ZERGLING.type(), false, false,
                0, 6, 8), "neither alternative holds");
    }

    /** The Bunker/Shield Battery/Sunken Colony condition: gated on a flag the caller supplies, not derived here. */
    @Test
    void gainOwnBaseInBattleAreaConditionGatesOnTheSuppliedFlag() {
        Ability.Gain ifBase = new Ability.Gain(0, 2,
                TreePVector.<GainCondition>empty().plus(new GainCondition.OwnBaseInBattleArea()));

        CombatValueRules.SideValues withoutBase = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, TreePVector.<Ability>empty().plus(ifBase), NO_ABILITIES, NO_ABILITIES, NONE, false,
                false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues withBase = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, TreePVector.<Ability>empty().plus(ifBase), NO_ABILITIES, NO_ABILITIES, NONE, true,
                false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);
        assertEquals(base.finalHealth(), withoutBase.finalHealth());
        assertEquals(base.finalHealth() + 2, withBase.finalHealth());
    }

    /** "if you have at least one supporting unit in this skirmish" (Zerg Combat 17/18). */
    @Test
    void gainOwnSupportingUnitPresentConditionGatesOnAnyAssignedSupport() {
        Ability.Gain ifSupport = new Ability.Gain(1, 0,
                TreePVector.<GainCondition>empty().plus(new GainCondition.OwnSupportingUnitPresent()));

        CombatValueRules.SideValues withoutSupport = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(ifSupport), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false,
                false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues withSupport = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(HYDRALISK), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(ifSupport), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false,
                false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues baseWithSameSupportButNoAbility =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(HYDRALISK), UnitType.GROUND);

        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);
        assertEquals(base.finalAttack(), withoutSupport.finalAttack(), "no bonus with no supporting unit assigned");
        assertEquals(baseWithSameSupportButNoAbility.finalAttack() + 1, withSupport.finalAttack(),
                "the +1 bonus applies on top of the Hydralisk's own support value once a supporting unit is present");
    }

    /** {@code KEY-BG-130} (M9.5, Defense Matrix): "if you have a [unit] supporting" — narrower than any supporting unit at all. */
    @Test
    void gainOwnSupportingUnitIsConditionGatesOnASpecificSupportingUnitType() {
        Ability.Gain ifScienceVesselSupporting = new Ability.Gain(0, 1,
                TreePVector.<GainCondition>empty().plus(new GainCondition.OwnSupportingUnitIs(CatalogFixtures.TERRAN_SCIENCE_VESSEL)));

        CombatValueRules.SideValues withWrongSupport = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(HYDRALISK), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, NO_ABILITIES, TreePVector.<Ability>empty().plus(ifScienceVesselSupporting), NO_ABILITIES,
                NONE, false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        UnitId scienceVessel = new UnitId(PLAYER, CatalogFixtures.TERRAN_SCIENCE_VESSEL, 0);
        CombatValueRules.SideValues withRightSupport = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(scienceVessel), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, NO_ABILITIES, TreePVector.<Ability>empty().plus(ifScienceVesselSupporting), NO_ABILITIES,
                NONE, false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        CombatValueRules.SideValues baseWithWrongSupport =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(HYDRALISK), UnitType.GROUND);
        CombatValueRules.SideValues baseWithRightSupport =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(scienceVessel), UnitType.GROUND);
        assertEquals(baseWithWrongSupport.finalHealth(), withWrongSupport.finalHealth(),
                "no bonus when the supporting unit isn't a Science Vessel");
        assertEquals(baseWithRightSupport.finalHealth() + 1, withRightSupport.finalHealth(),
                "the +1 bonus applies once a Science Vessel is supporting");
    }

    /**
     * {@code KEY-BG-110} (BW9.5, F7, Heal): {@code GainCondition.OwnFrontLineIs} generalized from a
     * single unit to a {@link engine.catalog.UnitIconSet} — "if your front-line unit is a Marine,
     * Firebat, or Ghost" needs an OR across several eligible front lines, not just one.
     */
    @Test
    void gainOwnFrontLineIsConditionGatesOnAnyUnitInItsSet() {
        Ability.Gain ifOneOfThreeFrontLines = new Ability.Gain(0, 2, TreePVector.<GainCondition>empty()
                .plus(new GainCondition.OwnFrontLineIs(
                        UnitIconSet.of(HYDRALISK.type(), ULTRALISK.type(), GUARDIAN.type()))));

        CombatValueRules.SideValues withFirstNamedFrontLine = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, TreePVector.<Ability>empty().plus(ifOneOfThreeFrontLines), NO_ABILITIES, NO_ABILITIES,
                NONE, false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues withThirdNamedFrontLine = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, GUARDIAN, Set.of(), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, TreePVector.<Ability>empty().plus(ifOneOfThreeFrontLines), NO_ABILITIES, NO_ABILITIES,
                NONE, false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues withUnnamedFrontLine = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, TreePVector.<Ability>empty().plus(ifOneOfThreeFrontLines), NO_ABILITIES, NO_ABILITIES,
                NONE, false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        CombatValueRules.SideValues baseHydralisk =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND);
        CombatValueRules.SideValues baseGuardian =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, GUARDIAN, Set.of(), UnitType.GROUND);
        CombatValueRules.SideValues baseZergling =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);
        assertEquals(baseHydralisk.finalHealth() + 2, withFirstNamedFrontLine.finalHealth(),
                "the bonus applies for the first named front line");
        assertEquals(baseGuardian.finalHealth() + 2, withThirdNamedFrontLine.finalHealth(),
                "the bonus applies for the third named front line too");
        assertEquals(baseZergling.finalHealth(), withUnnamedFrontLine.finalHealth(),
                "no bonus for a front line outside the named set");
    }

    /** {@code KEY-BG-130} (M9.5, Metabolic Boost): "when you are the attacker" — gated on the {@code isAttacker} flag, not derived. */
    @Test
    void gainIsAttackerConditionGatesOnTheSuppliedFlag() {
        Ability.Gain ifAttacker = new Ability.Gain(0, 2,
                TreePVector.<GainCondition>empty().plus(new GainCondition.IsAttacker()));

        CombatValueRules.SideValues asDefender = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(ifAttacker), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false,
                false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues asAttacker = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(ifAttacker), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false,
                true, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);
        assertEquals(base.finalHealth(), asDefender.finalHealth(), "no bonus while defending");
        assertEquals(base.finalHealth() + 2, asAttacker.finalHealth(), "the bonus applies while attacking");
    }

    /**
     * {@code BTL-BG-200} (BW9.6, Metabolic Boost): {@code GainCondition.HasSufficientStrength}
     * compares the running attack accumulator ({@code ownFinalAttack}) against the caller-supplied
     * {@code opposingFinalHealth} — equals-or-exceeds holds ({@code BTL-BG-200}'s own wording),
     * strictly-less does not.
     */
    @Test
    void gainHasSufficientStrengthConditionComparesOwnAttackToOpposingHealth() {
        Ability.Gain ifSufficient = new Ability.Gain(0, 2,
                TreePVector.<GainCondition>empty().plus(new GainCondition.HasSufficientStrength()));
        // ZERG_STANDARD_1's own major values for a Zergling front line: attack 4, health 5.

        CombatValueRules.SideValues exactlySufficient = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(ifSufficient), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false,
                false, 4);
        CombatValueRules.SideValues insufficient = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(ifSufficient), NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false,
                false, 5);

        assertEquals(7, exactlySufficient.finalHealth(), "own attack (4) equals opposing health (4) — sufficient");
        assertEquals(5, insufficient.finalHealth(), "own attack (4) is less than opposing health (5) — not sufficient");
    }

    /**
     * {@code BTL-BG-200} (BW9.6): {@code ownFinalAttack} is the running accumulator at the point
     * this {@code Gain} is reached, not the pre-bonus base value — an earlier attack-adding ability
     * in the same {@code activeAbilities} list must already be reflected.
     */
    @Test
    void gainHasSufficientStrengthConditionReadsTheRunningAttackAccumulator() {
        Ability.Gain addsTwoAttack = new Ability.Gain(2, 0);
        Ability.Gain ifSufficient = new Ability.Gain(0, 2,
                TreePVector.<GainCondition>empty().plus(new GainCondition.HasSufficientStrength()));
        PVector<Ability> both = TreePVector.<Ability>empty().plus(addsTwoAttack).plus(ifSufficient);
        // Base attack 4 + 2 (addsTwoAttack, earlier in the list) = 6, which must be what
        // HasSufficientStrength compares against — 6 is enough vs. opposing health 6, but the
        // pre-bonus base attack (4) alone would not have been.

        CombatValueRules.SideValues actual = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(), both, NO_ABILITIES,
                NO_ABILITIES, NO_ABILITIES, NONE, false, false, 6);

        assertEquals(6, actual.finalAttack());
        assertEquals(7, actual.finalHealth(), "the +2 bonus applies because the running attack (6) already includes +2");
    }

    /** {@code KEY-BG-130} (M9.5): a play-area technology's own ability applies ungated by {@code BTL-BG-180}'s icon match. */
    @Test
    void playAreaAbilitiesApplyRegardlessOfTheStandardCardsOwnIconMatch() {
        Ability.Gain playArea = new Ability.Gain(0, 3);

        CombatValueRules.SideValues withPlayArea = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, NO_ABILITIES, TreePVector.<Ability>empty().plus(playArea), NO_ABILITIES, NONE, false,
                false, IRRELEVANT_OPPOSING_FINAL_HEALTH);

        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND);
        assertFalse(withPlayArea.majorUsed(), "minor-values case: the standard card's own icon doesn't match Hydralisk");
        assertEquals(base.finalHealth() + 3, withPlayArea.finalHealth(),
                "a play-area ability applies even when the standard card's own BTL-BG-180 gate would fail");
    }

    /** {@code RuleId.GVF_BG_020} (M9.4, Lockdown/Dark Swarm): a stripped supporting unit contributes no support. */
    @Test
    void aCapabilityOverrideRemovesAStrippedSupportingUnitsContribution() {
        CombatValueRules.SideValues baseWithSupport =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(HYDRALISK), UnitType.GROUND);
        CombatValueRules.CapabilityOverrides strippingHydralisk = new CombatValueRules.CapabilityOverrides(
                HashTreePSet.singleton(HYDRALISK), HashTreePSet.empty());

        CombatValueRules.SideValues actual = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(HYDRALISK), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, strippingHydralisk, false, false,
                        IRRELEVANT_OPPOSING_FINAL_HEALTH);

        assertTrue(actual.finalAttack() < baseWithSupport.finalAttack(),
                "a ground-capability-stripped Hydralisk must not contribute its support value vs. a ground front line");
    }

    /** {@code RuleId.GVF_BG_060} (M9.4, Ensnare): the opposing side's own active ability zeroes this side's support. */
    @Test
    void nullifiesOpposingSupportClearsThisSidesSupportEntirely() {
        CombatValueRules.SideValues baseWithSupport =
                CombatValueRules.finalValues(CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(HYDRALISK), UnitType.GROUND);
        PVector<Ability> opposing = TreePVector.<Ability>empty().plus(new Ability.NullifiesOpposingSupport());

        CombatValueRules.SideValues actual = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(HYDRALISK), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, opposing, NONE, false, false,
                        IRRELEVANT_OPPOSING_FINAL_HEALTH);

        assertTrue(actual.finalAttack() < baseWithSupport.finalAttack());
    }

    /** {@code RuleId.BTL_BG_160} (M9.4, Stasis Field): either side's own ability zeroes this side's final attack. */
    @Test
    void setsBothAttackToZeroZeroesFinalAttackFromEitherSide() {
        CombatValueRules.SideValues fromOwnCard = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                TreePVector.<Ability>empty().plus(new Ability.SetsBothAttackToZero()), NO_ABILITIES, NO_ABILITIES,
                NO_ABILITIES, NONE, false, false, IRRELEVANT_OPPOSING_FINAL_HEALTH);
        CombatValueRules.SideValues fromOpposingCard = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, NO_ABILITIES, NO_ABILITIES,
                TreePVector.<Ability>empty().plus(new Ability.SetsBothAttackToZero()), NONE, false, false,
                        IRRELEVANT_OPPOSING_FINAL_HEALTH);

        assertEquals(0, fromOwnCard.finalAttack());
        assertEquals(0, fromOpposingCard.finalAttack());
    }

    /**
     * {@code RuleId.BTL_BG_160} (BW9.7, Optic Flare): unlike {@link Ability.SetsBothAttackToZero},
     * this override is one-sided — only the opposing side's own active ability can zero this side's
     * attack, and only when this side itself has no supporting unit in the skirmish.
     */
    @Test
    void setsOpposingAttackToZeroIfUnsupportedOnlyZeroesAnUnsupportedOpponent() {
        PVector<Ability> opticFlareCarrier =
                TreePVector.<Ability>empty().plus(new Ability.SetsOpposingAttackToZeroIfUnsupported());

        CombatValueRules.SideValues unsupportedAgainstOpticFlare = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, opticFlareCarrier, NONE, false, false,
                        IRRELEVANT_OPPOSING_FINAL_HEALTH);
        assertEquals(0, unsupportedAgainstOpticFlare.finalAttack());

        CombatValueRules.SideValues supportedAgainstOpticFlare = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(HYDRALISK), UnitType.GROUND, ZERGLING.type(),
                NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, opticFlareCarrier, NONE, false, false,
                        IRRELEVANT_OPPOSING_FINAL_HEALTH);
        assertTrue(supportedAgainstOpticFlare.finalAttack() > 0,
                "a supported side's attack is untouched by the opponent's Optic Flare");

        CombatValueRules.SideValues opticFlareOwnerItself = ValuePipeline.compute(
                CATALOG, NO_UNITS, false, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, ZERGLING.type(),
                opticFlareCarrier, NO_ABILITIES, NO_ABILITIES, NO_ABILITIES, NONE, false, false,
                        IRRELEVANT_OPPOSING_FINAL_HEALTH);
        assertTrue(opticFlareOwnerItself.finalAttack() > 0,
                "Optic Flare's own owner is untouched even while itself unsupported");
    }
}
