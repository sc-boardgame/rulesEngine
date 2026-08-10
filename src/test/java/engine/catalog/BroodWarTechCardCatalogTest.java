package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.state.CardId;
import engine.state.CombatCardSlot;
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
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.3: the eleven Brood War Technology designs
 * expressible on today's {@code Ability}/{@code GainCondition} vocabulary — no new mechanic —
 * transcribed row-for-row against {@code docs/data/bw_tech_cards.ods}: printed cost, values, card
 * text, and typed {@link Ability} content, each built independently of {@link AbilityFixtures}'s
 * own DSL (raw {@code new Ability...(...)} construction) so this test cannot pass merely by
 * mirroring the production call it's checking.
 *
 * <p>BW9.4 adds this class's one exception to "no new mechanic": both copies of <em>Improved
 * Flyer attack</em>, whose Guardian clause needs {@code Ability.GrantsCollateralDamage}'s new
 * conditional form (F6).
 *
 * <p>BW9.5 adds both copies of <em>Heal</em>, authored onto {@code GainCondition.OwnFrontLineIs}
 * generalized from a single unit to a {@link UnitIconSet} (F7).
 *
 * <p>BW9.7 adds the single copy of <em>Optic Flare</em>, authored onto the new dedicated {@code
 * Ability.SetsOpposingAttackToZeroIfUnsupported} (F10) rather than a {@code GainCondition}, since
 * its printed condition reads the opponent's own facts.
 *
 * <p>BW9.14 adds the single copy of <em>Maelstrom</em>, authored onto the new dedicated {@code
 * Ability.BlocksOpposingMobilizeIntoOwnUnitAreas} (docs/brood-war-plan.md §3 Decisions D8/D12) —
 * unlike every other design in this class, its runtime effect fires outside battle entirely, at
 * Mobilize-order-reveal time; that mechanism is proved by {@code
 * engine.reduce.decider.DeciderTest}/{@code MobilizeDeciderTest}'s own real-card tests, this test
 * proves only the catalog card itself.
 *
 * <p>BW9.16 adds the two copies of <em>Psionic Storm and Cloaking</em> (Decision D6), the one
 * Technology design keyed to a {@link Faction} (Kerrigan) rather than a {@link Race} — reached
 * through {@link TechCardFixtures#perFactionTechCards} instead of every other card's {@link
 * TechCardFixtures#broodWarTechCards}.
 *
 * <p>Cards are built directly off {@link TechCardFixtures#broodWarTechCards} with a synthetic id,
 * the same way {@link BroodWarCombatCardCatalogTest} builds off {@code broodWarCombatCardSpecs}
 * before {@code CatalogFixtures#factionDecks} assigns the real one.
 */
class BroodWarTechCardCatalogTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static UnitDef unit(UnitDefId id) {
        return CATALOG.units().get(id);
    }

    private static PVector<Ability> abilitiesOf(Ability... a) {
        return TreePVector.from(List.of(a));
    }

    /** The {@code occurrence}-th (0-based) spec named {@code name} in {@code race}'s Brood War Technology list. */
    private static CardDef.TechnologyCard cardFor(Race race, String name, int occurrence) {
        int seen = 0;
        for (TechCardFixtures.TechCardSpec spec : TechCardFixtures.broodWarTechCards(race)) {
            if (!spec.name().equals(name)) {
                continue;
            }
            if (seen == occurrence) {
                return new CardDef.TechnologyCard(
                        new CardId(9200 + occurrence), spec.name(), spec.name(),
                        new Cost(spec.mineralCost(), spec.gasCost()), spec.outcome(), spec.cardText(),
                        ComponentAvailability.BROOD_WAR_ONLY);
            }
            seen++;
        }
        throw new IllegalArgumentException("no Brood War " + race + " Technology card named " + name + " #" + occurrence);
    }

    /** The {@code occurrence}-th (0-based) spec named {@code name} in {@code faction}'s own per-faction Brood War Technology list (Decision D6). */
    private static CardDef.TechnologyCard cardForFaction(Faction faction, String name, int occurrence) {
        int seen = 0;
        for (TechCardFixtures.TechCardSpec spec : TechCardFixtures.perFactionTechCards(faction)) {
            if (!spec.name().equals(name)) {
                continue;
            }
            if (seen == occurrence) {
                return new CardDef.TechnologyCard(
                        new CardId(9300 + occurrence), spec.name(), spec.name(),
                        new Cost(spec.mineralCost(), spec.gasCost()), spec.outcome(), spec.cardText(),
                        ComponentAvailability.BROOD_WAR_ONLY);
            }
            seen++;
        }
        throw new IllegalArgumentException("no " + faction + " Technology card named " + name + " #" + occurrence);
    }

    // ---------------------------------------------------------------------------------------
    // Completeness
    // ---------------------------------------------------------------------------------------

    @Test
    void thirteenDesignsTwentyCopiesAcrossAllThreeRacesPlusBw94AndBw95AndBw96AndBw97AndBw98Additions() {
        assertEquals(10, TechCardFixtures.broodWarTechCards(Race.ZERG).size(),
                "5 BW9.3 copies + 2 Improved Flyer attack (BW9.4) + 1 Metabolic Boost (BW9.6) "
                        + "+ 1 Pneumatic Carapace (BW9.13) + 1 Infest Command Center (BW9.15)");
        assertEquals(10, TechCardFixtures.broodWarTechCards(Race.TERRAN).size(),
                "5 BW9.3 copies + 2 Heal (BW9.5) + 1 Optic Flare (BW9.7) + 1 Charon Boosters (BW9.11) "
                        + "+ 1 Restoration (BW9.12)");
        assertEquals(12, TechCardFixtures.broodWarTechCards(Race.PROTOSS).size(),
                "6 BW9.3 copies + 2 Disruptive Web (BW9.8) + 2 Feedback + 1 Leg Enhancements (BW9.11) "
                        + "+ 1 Maelstrom (BW9.14)");
    }

    // ---------------------------------------------------------------------------------------
    // Kerrigan (per-faction hook, Decision D6)
    // ---------------------------------------------------------------------------------------

    /**
     * BW9.16 (D6): <em>Psionic Storm and Cloaking</em> is keyed to the Kerrigan faction, not the
     * Zerg race — reached through {@link TechCardFixtures#perFactionTechCards} rather than {@link
     * TechCardFixtures#broodWarTechCards}. Both copies reuse the base game's own <em>Psionic
     * Storm</em> triple verbatim; the printed matching unit is the Sarah Kerrigan hero, which does
     * not exist until BW10, so {@code matchingUnits} matches no real unit today (`docs/plans/
     * bw9-combat-technology-cards-plan.md §1.3`'s D6 correction).
     */
    @Test
    void psionicStormAndCloakingIsKeyedToKerriganAndMatchesOnlyTheSarahKerriganHero() {
        LeadershipCardId sarahKerrigan = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);
        UnitId infestedTerran = new UnitId(new PlayerId("player"), CatalogFixtures.ZERG_INFESTED_TERRAN, 0);
        Unit ordinaryInfestedTerran = new Unit(infestedTerran, new UnitLocation.InArea(new PlanetId("p"), 0));
        Unit heroInfestedTerran = new Unit(
                infestedTerran, new UnitLocation.InArea(new PlanetId("p"), 0), Optional.empty(), Optional.of(sarahKerrigan));

        for (int copy = 0; copy < 2; copy++) {
            CardDef.TechnologyCard card = cardForFaction(Faction.KERRIGAN, "Psionic Storm and Cloaking", copy);
            TechnologyOutcome.JoinsCombatDeckAsReinforcement outcome =
                    assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsReinforcement.class, card.outcome());
            assertEquals(new Cost(0, 0), card.cost());
            assertTrue(outcome.matchesSupportUnits());
            assertFalse(outcome.matchingUnits().matches(unit(CatalogFixtures.ZERG_HYDRALISK), ordinaryInfestedTerran),
                    "an ordinary unit is never the Sarah Kerrigan hero (BW10.3, D4)");
            assertTrue(outcome.matchingUnits().matches(unit(CatalogFixtures.ZERG_INFESTED_TERRAN), heroInfestedTerran),
                    "HERO-BW-020: the Sarah Kerrigan hero itself matches (BW10.3, D4)");
            assertEquals("Gain +2 attack Detector, and Ground/Flying Splash Damage. Your Sarah Kerrigan hero "
                            + "gains Cloaking.",
                    card.cardText());
            assertEquals(abilitiesOf(new Ability.Gain(2, 0), new Ability.GrantsDetector(),
                    new Ability.Splash(SplashRestriction.GROUND_OR_FLYING),
                    new Ability.GrantsCloaking(UnitIconSet.hero(sarahKerrigan))), outcome.abilities());
        }
    }

    @Test
    void everyOtherFactionsPerFactionHookStaysEmpty() {
        for (Faction faction : Faction.values()) {
            if (faction == Faction.KERRIGAN) {
                continue;
            }
            assertTrue(TechCardFixtures.perFactionTechCards(faction).isEmpty(), faction.toString());
        }
    }

    // ---------------------------------------------------------------------------------------
    // Zerg
    // ---------------------------------------------------------------------------------------

    @Test
    void darkSwarmExemptsDarkTemplarsInAdditionToTheBaseGameList() {
        for (int copy = 0; copy < 2; copy++) {
            CardDef.TechnologyCard card = cardFor(Race.ZERG, "Dark Swarm", copy);
            TechnologyOutcome.JoinsCombatDeckAsReinforcement outcome =
                    assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsReinforcement.class, card.outcome());
            assertEquals(new Cost(0, 2), card.cost());
            assertTrue(outcome.matchesSupportUnits());
            assertTrue(outcome.matchingUnits().matches(unit(CatalogFixtures.ZERG_DEFILER), null));
            assertEquals("All units in this skirmish except Firebats, Zerglings, Ultralisks, Zealots, and Dark "
                    + "Templars lose ground attack capabilities.", card.cardText());
            assertEquals(abilitiesOf(new Ability.StripsGroundCapabilityExcept(UnitIconSet.of(
                    CatalogFixtures.TERRAN_FIREBAT, CatalogFixtures.ZERG_ZERGLING, CatalogFixtures.ZERG_ULTRALISK,
                    CatalogFixtures.PROTOSS_ZEALOT, CatalogFixtures.PROTOSS_DARK_TEMPLAR))), outcome.abilities());
        }
    }

    @Test
    void gameteMeiosisRaisesHandLimitAndGrantsReinforcementRecharge() {
        CardDef.TechnologyCard card = cardFor(Race.ZERG, "Gamete Meiosis", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(0, 2), card.cost());
        assertTrue(outcome.unlock().isEmpty());
        assertEquals(abilitiesOf(
                new Ability.IncreasesCombatCardHandLimit(1), new Ability.GrantsRecharge(CombatCardSlot.REINFORCEMENT)),
                outcome.abilities());
    }

    @Test
    void guardianAndDevourerAspectUnlocksBothUnitsOffOnePurchase() {
        CardDef.TechnologyCard card = cardFor(Race.ZERG, "Guardian And Devourer Aspect", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(0, 1), card.cost());
        assertTrue(outcome.abilities().isEmpty());
        assertEquals(List.of(
                new TechRequiredUnitUnlock(CatalogFixtures.ZERG_GUARDIAN, new Cost(0, 1), CatalogFixtures.ZERG_MUTALISK, 1),
                new TechRequiredUnitUnlock(CatalogFixtures.ZERG_DEVOURER, new Cost(1, 0), CatalogFixtures.ZERG_MUTALISK, 1)),
                outcome.unlock());
    }

    /**
     * BW9.4 (F6): the two copies' printed texts genuinely differ — copy 1 grants Guardian both
     * +1 attack and Collateral Damage (and Devourer both +1 health and Flying Splash Damage), copy
     * 2 grants only the keyword each side. Both are gated by {@code
     * Ability.Gain}/{@code Ability.GrantsCollateralDamage}/{@code Ability.Splash}'s own {@code
     * GainCondition}s rather than firing unconditionally, proving the transcription actually wired
     * {@code GrantsCollateralDamage}'s new conditional form rather than silently falling back to
     * its old unconditional one.
     */
    @Test
    void improvedFlyerAttackGatesEachCopysAbilitiesToTheNamedFrontLine() {
        CardDef.TechnologyCard first = cardFor(Race.ZERG, "Improved Flyer attack", 0);
        TechnologyOutcome.JoinsCombatDeckAsStandard firstOutcome =
                assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsStandard.class, first.outcome());
        assertEquals(new Cost(1, 1), first.cost());
        assertEquals(9, firstOutcome.majorAttack());
        assertEquals(8, firstOutcome.majorHealth());
        assertEquals(5, firstOutcome.minorAttack());
        assertEquals(4, firstOutcome.minorHealth());
        assertTrue(firstOutcome.matchingUnits().matches(unit(CatalogFixtures.ZERG_GUARDIAN), null));
        assertTrue(firstOutcome.matchingUnits().matches(unit(CatalogFixtures.ZERG_DEVOURER), null));
        assertEquals(abilitiesOf(
                new Ability.Gain(1, 0, TreePVector.<GainCondition>empty()
                        .plus(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_GUARDIAN)))),
                new Ability.GrantsCollateralDamage(TreePVector.<GainCondition>empty()
                        .plus(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_GUARDIAN)))),
                new Ability.Gain(0, 1, TreePVector.<GainCondition>empty()
                        .plus(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_DEVOURER)))),
                new Ability.Splash(SplashRestriction.FLYING, UnitIconSet.any(), false,
                        TreePVector.<GainCondition>empty().plus(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_DEVOURER))),
                        false)),
                firstOutcome.abilities());

        CardDef.TechnologyCard second = cardFor(Race.ZERG, "Improved Flyer attack", 1);
        TechnologyOutcome.JoinsCombatDeckAsStandard secondOutcome =
                assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsStandard.class, second.outcome());
        assertEquals(abilitiesOf(
                new Ability.GrantsCollateralDamage(TreePVector.<GainCondition>empty()
                        .plus(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_GUARDIAN)))),
                new Ability.Splash(SplashRestriction.FLYING, UnitIconSet.any(), false,
                        TreePVector.<GainCondition>empty().plus(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_DEVOURER))),
                        false)),
                secondOutcome.abilities());
    }

    @Test
    void lurkerAspectUnlocksTheLurker() {
        CardDef.TechnologyCard card = cardFor(Race.ZERG, "Lurker Aspect", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(0, 1), card.cost());
        assertTrue(outcome.abilities().isEmpty());
        assertEquals(
                new TechRequiredUnitUnlock(CatalogFixtures.ZERG_LURKER, new Cost(1, 1), CatalogFixtures.ZERG_HYDRALISK, 1),
                outcome.unlock().get(0));
    }

    /**
     * BW9.6 (D3): the Brood War printing of Metabolic Boost — one copy, not two (unlike every other
     * design in this class) — carries the same {@code GainCondition.HasSufficientStrength}
     * correction as the base-game card of the same name ({@code
     * engine.effect.ValuePipelineTest}'s own mechanism proof covers the condition itself; this test
     * proves the real catalog card carries it).
     */
    @Test
    void metabolicBoostCarriesTheRealSufficiencyCondition() {
        CardDef.TechnologyCard card = cardFor(Race.ZERG, "Metabolic Boost", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(0, 2), card.cost());
        assertEquals("After purchasing, place in your play area. When you are the attacker, gain +2 health if your "
                        + "front-line Zergling unit has sufficient strength to destroy an opposing ground unit.",
                card.cardText());

        Ability.Gain expected = new Ability.Gain(0, 2, TreePVector.<GainCondition>empty()
                .plus(new GainCondition.IsAttacker())
                .plus(new GainCondition.OwnFrontLineIs(UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING)))
                .plus(new GainCondition.OpposingFrontLineType(UnitType.GROUND))
                .plus(new GainCondition.HasSufficientStrength()));
        assertEquals(abilitiesOf(expected), outcome.abilities());
    }

    /**
     * BW9.13: Pneumatic Carapace ("exceed the area's unit limit by 3 instead of 2") — a Mobilize-time
     * grant read directly by {@code engine.query.ConstructionQuery#attackerUnitLimitBonus}, not a
     * battle-time ability, unlike every other card in this class.
     */
    @Test
    void pneumaticCarapaceRaisesTheAttackerUnitLimitAllowanceToThree() {
        CardDef.TechnologyCard card = cardFor(Race.ZERG, "Pneumatic Carapace", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(0, 1), card.cost());
        assertEquals("After purchasing, place in your play area. When attacking, you may exceed the area's unit "
                        + "limit by 3 (instead of 2).",
                card.cardText());
        assertEquals(abilitiesOf(new Ability.IncreasesAttackerUnitLimitBonus(3)), outcome.abilities());
    }

    /**
     * BW9.15 ({@code RuleId.INST_BW_050}): Infest Command Center — a Step-9-close-out grant read
     * directly by {@code engine.reduce.decider.BattleOutcomeDecider}, not dispatched through the
     * ordinary battle-value pipeline, unlike most other cards in this class.
     */
    @Test
    void infestCommandCenterOffersTheEndOfBattleInstallationSwap() {
        CardDef.TechnologyCard card = cardFor(Race.ZERG, "Infest Command Center", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(0, 2), card.cost());
        assertEquals("After purchasing, place in your play area. At the end of a battle, if you have a Queen "
                        + "present, you may destroy 1 Terran base in the area and replace it with 1 of your "
                        + "Infested Command Centers.",
                card.cardText());
        assertEquals(
                abilitiesOf(new Ability.OffersEndOfBattleInstallationSwap(
                        CatalogFixtures.ZERG_QUEEN, Race.TERRAN, CatalogFixtures.INFESTED_COMMAND_CENTER)),
                outcome.abilities());
    }

    // ---------------------------------------------------------------------------------------
    // Terran
    // ---------------------------------------------------------------------------------------

    @Test
    void lockdownAddsValkyrieAndCorsairToTheBaseGameTargetList() {
        for (int copy = 0; copy < 2; copy++) {
            CardDef.TechnologyCard card = cardFor(Race.TERRAN, "Lockdown", copy);
            TechnologyOutcome.JoinsCombatDeckAsReinforcement outcome =
                    assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsReinforcement.class, card.outcome());
            assertEquals(new Cost(0, 1), card.cost());
            assertTrue(outcome.matchesSupportUnits());
            assertTrue(outcome.matchingUnits().matches(unit(CatalogFixtures.TERRAN_GHOST), null));
            Ability.StripsOpposingCapability expected = new Ability.StripsOpposingCapability(
                    UnitIconSet.of(
                            CatalogFixtures.TERRAN_VULTURE, CatalogFixtures.TERRAN_GOLIATH, CatalogFixtures.TERRAN_SIEGE_TANK,
                            CatalogFixtures.TERRAN_BATTLECRUISER, CatalogFixtures.TERRAN_WRAITH, CatalogFixtures.TERRAN_SCIENCE_VESSEL,
                            CatalogFixtures.TERRAN_VALKYRIE, CatalogFixtures.PROTOSS_DRAGOON, CatalogFixtures.PROTOSS_CORSAIR,
                            CatalogFixtures.PROTOSS_SCOUT, CatalogFixtures.PROTOSS_CARRIER, CatalogFixtures.PROTOSS_REAVER),
                    true, true);
            assertEquals(abilitiesOf(expected), outcome.abilities());
            assertTrue(expected.targets().matches(unit(CatalogFixtures.TERRAN_VALKYRIE), null));
            assertTrue(expected.targets().matches(unit(CatalogFixtures.PROTOSS_CORSAIR), null));
        }
    }

    @Test
    void siegeModeGrantsGroundSplashAndCollateralDamageWithTwoDistinctValueSets() {
        CardDef.TechnologyCard first = cardFor(Race.TERRAN, "Siege Mode", 0);
        TechnologyOutcome.JoinsCombatDeckAsStandard firstOutcome =
                assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsStandard.class, first.outcome());
        assertEquals(new Cost(1, 1), first.cost());
        assertEquals(8, firstOutcome.majorAttack());
        assertEquals(9, firstOutcome.majorHealth());
        assertEquals(6, firstOutcome.minorAttack());
        assertEquals(5, firstOutcome.minorHealth());
        assertTrue(firstOutcome.matchingUnits().matches(unit(CatalogFixtures.TERRAN_SIEGE_TANK), null));
        assertEquals(abilitiesOf(new Ability.Splash(SplashRestriction.GROUND), new Ability.GrantsCollateralDamage()),
                firstOutcome.abilities());

        CardDef.TechnologyCard second = cardFor(Race.TERRAN, "Siege Mode", 1);
        TechnologyOutcome.JoinsCombatDeckAsStandard secondOutcome =
                assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsStandard.class, second.outcome());
        assertEquals(9, secondOutcome.majorAttack());
        assertEquals(8, secondOutcome.majorHealth());
        assertEquals(abilitiesOf(new Ability.Splash(SplashRestriction.GROUND), new Ability.GrantsCollateralDamage()),
                secondOutcome.abilities());
    }

    /**
     * BW9.5 (F7): {@code GainCondition.OwnFrontLineIs} generalized from a single {@link UnitDefId}
     * to a {@link UnitIconSet}, since Heal's printed condition names three eligible front lines at
     * once ("a front-line Marine, Firebat, or Ghost") rather than one.
     */
    @Test
    void healGrantsBonusForEachOfTheThreeNamedFrontLinesAndNothingForAFourth() {
        for (int copy = 0; copy < 2; copy++) {
            CardDef.TechnologyCard card = cardFor(Race.TERRAN, "Heal", copy);
            TechnologyOutcome.JoinsCombatDeckAsReinforcement outcome =
                    assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsReinforcement.class, card.outcome());
            assertEquals(new Cost(0, 1), card.cost());
            assertTrue(outcome.matchesSupportUnits());
            assertTrue(outcome.matchingUnits().matches(unit(CatalogFixtures.TERRAN_MEDIC), null));
            assertEquals("If your Medic is supporting a front-line Marine, Firebat, or Ghost, gain +2 health.",
                    card.cardText());

            Ability.Gain expected = new Ability.Gain(0, 2, TreePVector.<GainCondition>empty()
                    .plus(new GainCondition.OwnSupportingUnitIs(CatalogFixtures.TERRAN_MEDIC))
                    .plus(new GainCondition.OwnFrontLineIs(UnitIconSet.of(
                            CatalogFixtures.TERRAN_MARINE, CatalogFixtures.TERRAN_FIREBAT, CatalogFixtures.TERRAN_GHOST))));
            assertEquals(abilitiesOf(expected), outcome.abilities());

            GainCondition.OwnFrontLineIs frontLineCondition = (GainCondition.OwnFrontLineIs) expected.conditions().get(1);
            assertTrue(frontLineCondition.units().matches(unit(CatalogFixtures.TERRAN_MARINE), null));
            assertTrue(frontLineCondition.units().matches(unit(CatalogFixtures.TERRAN_FIREBAT), null));
            assertTrue(frontLineCondition.units().matches(unit(CatalogFixtures.TERRAN_GHOST), null));
            assertFalse(frontLineCondition.units().matches(unit(CatalogFixtures.TERRAN_VULTURE), null));
        }
    }

    /**
     * BW9.7 (F10): unlike every other design in this class, the printed condition reads the
     * opponent's own facts ("if your opponent does not have a supporting unit"), so it's authored
     * onto the new dedicated {@code Ability.SetsOpposingAttackToZeroIfUnsupported} rather than a
     * {@code Gain}/{@code GainCondition} pair — {@code engine.effect.ValuePipelineTest}'s own
     * mechanism proof covers the override itself; this test proves the real catalog card carries
     * it, with only one printed copy (unlike Heal/Lockdown's two).
     */
    @Test
    void opticFlareCarriesTheOpponentOnlyAttackOverride() {
        CardDef.TechnologyCard card = cardFor(Race.TERRAN, "Optic Flare", 0);
        TechnologyOutcome.JoinsCombatDeckAsReinforcement outcome =
                assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsReinforcement.class, card.outcome());
        assertEquals(new Cost(1, 1), card.cost());
        assertTrue(outcome.matchesSupportUnits());
        assertTrue(outcome.matchingUnits().matches(unit(CatalogFixtures.TERRAN_MEDIC), null));
        assertEquals("If your opponent does not have a supporting unit in this skirmish, reduce his final attack "
                        + "value to 0.", card.cardText());
        assertEquals(abilitiesOf(new Ability.SetsOpposingAttackToZeroIfUnsupported()), outcome.abilities());
    }

    @Test
    void improvedReactorsRaisesHandLimitAndGrantsReinforcementRecharge() {
        CardDef.TechnologyCard card = cardFor(Race.TERRAN, "Improved Reactors", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(0, 2), card.cost());
        assertEquals(abilitiesOf(
                new Ability.IncreasesCombatCardHandLimit(1), new Ability.GrantsRecharge(CombatCardSlot.REINFORCEMENT)),
                outcome.abilities());
    }

    /**
     * BW9.11 (D1/D2/D4): the printed "if you are the defender and have a Goliath in the battle"
     * clause is the ability's own usability gate ({@code requiredSide}/{@code
     * requiredOwnUnitPresent}), distinct from {@code predicate}'s "his participating flying units"
     * target gate — both proved present on the real catalog card here; their runtime effect is
     * proved by {@code engine.reduce.decider.BattleDeciderTest}'s own real-card mechanism tests.
     */
    @Test
    void charonBoostersGatesOnDefenderWithAGoliathAndTargetsFlyingUnits() {
        CardDef.TechnologyCard card = cardFor(Race.TERRAN, "Charon Boosters", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(1, 2), card.cost());
        assertEquals("After purchasing, place in your play area. At the start of a battle: If you are the "
                        + "defender and have a Goliath in the battle, your opponent must destroy 1 of his "
                        + "participating flying units.",
                card.cardText());

        Ability.ForcesOpponentToDestroyMatchingUnit expected = new Ability.ForcesOpponentToDestroyMatchingUnit(
                new UnitPredicate.OfType(UnitType.FLYING), AbilityTiming.START_OF_BATTLE, CandidateScope.BATTLE,
                java.util.Optional.of(engine.state.BattleSide.DEFENDER), UnitIconSet.of(CatalogFixtures.TERRAN_GOLIATH));
        assertEquals(abilitiesOf(expected), outcome.abilities());
    }

    /**
     * BW9.12 (D1): a new {@code Ability} — the printed "you may draw" optionality is ordinary
     * {@code Command.UseStartOfBattleAbility}/{@code PassStartOfBattleAbilities} choice, not a
     * second field; its runtime effect (the Medic-present gate, the actual draw) is proved by
     * {@code engine.reduce.decider.BattleDeciderTest}'s own real-card mechanism tests.
     */
    @Test
    void restorationDrawsAnExtraCombatCardIfAMedicIsPresent() {
        CardDef.TechnologyCard card = cardFor(Race.TERRAN, "Restoration", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(0, 1), card.cost());
        assertEquals("After purchasing, place in your play area. At the start of a battle: If you have a "
                        + "Medic in the battle, you may draw 1 additional Combat card.",
                card.cardText());
        assertEquals(
                abilitiesOf(new Ability.DrawsCombatCardsIfUnitPresent(UnitIconSet.of(CatalogFixtures.TERRAN_MEDIC), 1)),
                outcome.abilities());
    }

    // ---------------------------------------------------------------------------------------
    // Protoss
    // ---------------------------------------------------------------------------------------

    /**
     * BW9.8 (F5): "all opposing ground units" needs {@code UnitIconSet.OfType(GROUND)}, not an
     * enumerated unit list — the ground-strip half of the ability stays correct as new ground units
     * are added, unlike Lockdown's own hand-enumerated target list. The Anti-aircraft Defenses
     * suppression is the dedicated {@code Ability.SuppressesOpposingAntiAircraftDefenses} rather
     * than a capability override, proved to actually suppress the module's own bonus by {@code
     * engine.reduce.decider.BattleDeciderTest}'s own real-card mechanism test.
     */
    @Test
    void disruptiveWebStripsAirCapabilityFromEveryOpposingGroundUnitAndSuppressesAntiAircraftDefenses() {
        for (int copy = 0; copy < 2; copy++) {
            CardDef.TechnologyCard card = cardFor(Race.PROTOSS, "Disruptive Web", copy);
            TechnologyOutcome.JoinsCombatDeckAsReinforcement outcome =
                    assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsReinforcement.class, card.outcome());
            assertEquals(new Cost(0, 2), card.cost());
            assertTrue(outcome.matchesSupportUnits());
            assertTrue(outcome.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_CORSAIR), null));
            assertEquals("All opposing ground units in this skirmish lose air attack capability. In "
                            + "addition, your opponent's Air Support modules lose the \"Anti-Aircraft "
                            + "Defense\" ability in this skirmish.",
                    card.cardText());

            Ability.StripsOpposingCapability expectedStrip =
                    new Ability.StripsOpposingCapability(UnitIconSet.ofType(UnitType.GROUND), false, true);
            assertEquals(
                    abilitiesOf(expectedStrip, new Ability.SuppressesOpposingAntiAircraftDefenses()),
                    outcome.abilities());
            assertTrue(expectedStrip.targets().matches(unit(CatalogFixtures.ZERG_ZERGLING), null), "Zergling is a ground unit");
            assertFalse(expectedStrip.targets().matches(unit(CatalogFixtures.TERRAN_WRAITH), null), "Wraith is a flying unit");
        }
    }

    /**
     * BW9.11 (D2/D4/D5): the forced-destroy half is the only {@code Ability} authored — the "then
     * canceled if he does not have any matching units" clause is implied by live
     * reinforcement-eligibility recomputation (D5), not a second {@code Ability}; see this card's
     * own entry in {@code AbilityAuthoringAuditTest.DELIBERATELY_DEFERRED}. Both printed copies are
     * identical, unlike e.g. Increased Reaver Capacity's own distinct-per-copy values.
     */
    @Test
    void feedbackTargetsAssistUnitsAtOnCardsRevealedSkirmishScope() {
        for (int copy = 0; copy < 2; copy++) {
            CardDef.TechnologyCard card = cardFor(Race.PROTOSS, "Feedback", copy);
            TechnologyOutcome.JoinsCombatDeckAsReinforcement outcome =
                    assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsReinforcement.class, card.outcome());
            assertEquals(new Cost(0, 1), card.cost());
            assertTrue(outcome.matchesSupportUnits());
            assertTrue(outcome.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_DARK_ARCHON), null));
            assertEquals("Your opponent must destroy 1 of his assist units in the skirmish. His Reinforcement "
                            + "card is then canceled if he does not have any matching units.",
                    card.cardText());
            assertEquals(abilitiesOf(new Ability.ForcesOpponentToDestroyMatchingUnit(
                    new UnitPredicate.AssistUnit(), AbilityTiming.ON_CARDS_REVEALED, CandidateScope.SKIRMISH)),
                    outcome.abilities());
        }
    }

    @Test
    void increasedReaverCapacityHasThreeCopiesWithDistinctPrintedValues() {
        int[][] values = {{9, 7}, {9, 8}, {10, 9}};
        for (int copy = 0; copy < 3; copy++) {
            CardDef.TechnologyCard card = cardFor(Race.PROTOSS, "Increased Reaver Capacity", copy);
            TechnologyOutcome.JoinsCombatDeckAsStandard outcome =
                    assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsStandard.class, card.outcome());
            assertEquals(new Cost(1, 0), card.cost());
            assertEquals(values[copy][0], outcome.majorAttack(), "copy " + copy);
            assertEquals(values[copy][1], outcome.majorHealth(), "copy " + copy);
            assertEquals(6, outcome.minorAttack());
            assertEquals(5, outcome.minorHealth());
            assertTrue(outcome.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_REAVER), null));
            assertEquals(abilitiesOf(new Ability.GrantsCollateralDamage(), new Ability.Splash(SplashRestriction.GROUND),
                    new Ability.ReturnsToTechnologyDeck()), outcome.abilities());
        }
    }

    @Test
    void mindControlMatchesTheDarkArchonAndStealsTheOpposingFrontLine() {
        CardDef.TechnologyCard card = cardFor(Race.PROTOSS, "Mind Control", 0);
        TechnologyOutcome.JoinsCombatDeckAsReinforcement outcome =
                assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsReinforcement.class, card.outcome());
        assertEquals(new Cost(2, 2), card.cost());
        assertTrue(outcome.matchesSupportUnits());
        assertTrue(outcome.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_DARK_ARCHON), null));
        assertFalse(outcome.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_ARCHON), null));
        assertEquals(abilitiesOf(new Ability.MindControlsOpponentFrontLine()), outcome.abilities());
    }

    @Test
    void khaydarinCoreRaisesHandLimitAndGrantsReinforcementRecharge() {
        CardDef.TechnologyCard card = cardFor(Race.PROTOSS, "Khaydarin Core", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(0, 2), card.cost());
        assertEquals(abilitiesOf(
                new Ability.IncreasesCombatCardHandLimit(1), new Ability.GrantsRecharge(CombatCardSlot.REINFORCEMENT)),
                outcome.abilities());
    }

    /**
     * BW9.11 (D1/D2/D4): the printed "if you are the attacker" clause is the usability gate
     * ({@code requiredSide}); no separate own-unit-presence field is needed alongside it since a
     * zero live-Zealot count already makes {@code UnitPredicate.CostBelowUnitCount}'s own
     * comparison false for every candidate.
     */
    @Test
    void legEnhancementsGatesOnAttackerAndTargetsGroundUnitsCheaperThanTheZealotCount() {
        CardDef.TechnologyCard card = cardFor(Race.PROTOSS, "Leg Enhancements", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(1, 2), card.cost());
        assertEquals("After purchasing, place in your play area. At the start of a battle: If you are the "
                        + "attacker, your opponent must destroy 1 of his ground units participating in the "
                        + "battle with cost (gas + mineral) less than the number of your Zealots in the "
                        + "battle.",
                card.cardText());

        Ability.ForcesOpponentToDestroyMatchingUnit expected = new Ability.ForcesOpponentToDestroyMatchingUnit(
                new UnitPredicate.CostBelowUnitCount(UnitType.GROUND, CatalogFixtures.PROTOSS_ZEALOT),
                AbilityTiming.START_OF_BATTLE, CandidateScope.BATTLE,
                java.util.Optional.of(engine.state.BattleSide.ATTACKER), UnitIconSet.any());
        assertEquals(abilitiesOf(expected), outcome.abilities());
    }

    /**
     * BW9.14 (Decisions D8/D12): the printed "return this card to your Technology deck ... to
     * prevent him from moving units into area(s) containing your Dark Archon unit(s)" is authored
     * onto the new dedicated {@code Ability.BlocksOpposingMobilizeIntoOwnUnitAreas} carrying the
     * required unit as data (Dark Archon), rather than hardcoding a unit reference in any decider —
     * its runtime effect (roster enrollment, the live per-move destination block) is proved by
     * {@code engine.reduce.decider.DeciderTest}/{@code MobilizeDeciderTest}'s own real-card tests.
     */
    @Test
    void maelstromBlocksMobilizeIntoAreasHoldingTheOwnersDarkArchon() {
        CardDef.TechnologyCard card = cardFor(Race.PROTOSS, "Maelstrom", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(1, 0), card.cost());
        assertEquals("After purchasing, place in your play area. You may return this card to your "
                        + "Technology deck when an opponent reveals a Mobilize order to prevent him from "
                        + "moving units into area(s) containing your Dark Archon unit(s).",
                card.cardText());
        assertEquals(
                abilitiesOf(new Ability.BlocksOpposingMobilizeIntoOwnUnitAreas(CatalogFixtures.PROTOSS_DARK_ARCHON)),
                outcome.abilities());
    }

    @Test
    void summonArchonAndDarkArchonUnlocksBothUnitsOffOnePurchase() {
        CardDef.TechnologyCard card = cardFor(Race.PROTOSS, "Summon Archon and Dark Archon", 0);
        TechnologyOutcome.PermanentPlayAreaEffect outcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
        assertEquals(new Cost(0, 1), card.cost());
        assertTrue(outcome.abilities().isEmpty());
        assertEquals(List.of(
                new TechRequiredUnitUnlock(CatalogFixtures.PROTOSS_ARCHON, new Cost(0, 2), CatalogFixtures.PROTOSS_HIGH_TEMPLAR, 2),
                new TechRequiredUnitUnlock(CatalogFixtures.PROTOSS_DARK_ARCHON, new Cost(0, 0), CatalogFixtures.PROTOSS_DARK_TEMPLAR, 1)),
                outcome.unlock());
    }

    // ---------------------------------------------------------------------------------------
    // Serialization
    // ---------------------------------------------------------------------------------------

    @Test
    void broodWarTechCardRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        CardDef.TechnologyCard original = cardFor(Race.TERRAN, "Siege Mode", 0);

        CardDef.TechnologyCard restored = roundTrip(original);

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
