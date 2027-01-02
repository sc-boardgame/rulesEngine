package engine.reduce.decider;

import static engine.UnitLossFixtures.cardEffect;
import static engine.UnitLossFixtures.couldNotLeave;
import static engine.UnitLossFixtures.hit;
import static engine.UnitLossFixtures.hitInsteadOf;
import static engine.UnitLossFixtures.overUnitLimit;
import static engine.UnitLossFixtures.splash;
import static engine.UnitLossFixtures.unitEffect;
import static engine.UnitLossFixtures.withRevealedValues;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Ability;
import engine.catalog.AbilityTiming;
import engine.catalog.CandidateScope;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.ComponentAvailability;
import engine.catalog.Cost;
import engine.catalog.EventCardDef;
import engine.catalog.Faction;
import engine.catalog.SplashRestriction;
import engine.catalog.Stage;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitIconSet;
import engine.catalog.UnitPredicate;
import engine.catalog.UnitType;
import engine.command.CollateralDamageChoice;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.BattleOutcome;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.Installation;
import engine.state.InstallationId;
import engine.state.LeadershipCardId;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingBattleDecision;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Skirmish;
import engine.state.TransportId;
import engine.state.TriggeredCollateralDamage;
import engine.state.TriggeredSplash;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.WorkerPool;
import engine.catalog.Side;
import engine.catalog.PlanetDefId;
import engine.state.UnitLocation;
import engine.state.UnitLossCause;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.BTL_BG_040}/{@code RCH_BG_080} (M8.2, docs/plans/m8-combat-core-plan.md):
 * {@code BattleDecider.battleInitEvents} exercised directly — the pieces
 * {@code MobilizeDeciderTest}'s own {@code Command.PassMobilizeStep}-level exact-event-list tests
 * can't cover cleanly, chiefly {@code RCH-BG-080}'s reshuffle-on-exhaustion, whose shuffled output
 * isn't practical to hand-compute for an exact-equality assertion. Also covers M8.3's Steps 4–5
 * commands (docs/plans/m8-combat-core-plan.md's own sub-milestone) directly against {@code
 * Decider.decide}, per rule ID.
 */
class BattleDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlayerId THIRD_PARTY = new PlayerId("third-party");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final PlanetId OTHER_PLANET = new PlanetId(CatalogFixtures.TARSONIS.name());
    private static final RouteId ROUTE = new RouteId(0);
    private static final TransportId ATTACKER_TRANSPORT = new TransportId(ATTACKER, 0);
    private static final UnitId ATTACKER_UNIT = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId ATTACKER_UNIT_2 = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 1);
    private static final UnitId DEFENDER_UNIT = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId DEFENDER_UNIT_2 = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 1);
    private static final UnitId DEFENDER_QUEEN = new UnitId(DEFENDER, CatalogFixtures.ZERG_QUEEN, 0);
    private static final UnitId ATTACKER_QUEEN = new UnitId(ATTACKER, CatalogFixtures.ZERG_QUEEN, 0);
    private static final UnitId DEFENDER_ZERGLING = new UnitId(DEFENDER, CatalogFixtures.ZERG_ZERGLING, 2);
    // M9.6 (KEY-BG-080/090/100, BTL-BG-290's exception, docs/plans/gap-fix-assist-printed-unit-
    // property-plan.md): Assist is now UnitDef.assist, a printed catalog fact, so these Assist
    // tests just need two real printed assist units (Queen, Defiler, Science Vessel, High
    // Templar, Arbiter) rather than a synthetic play-area-technology grant.
    private static final UnitId ATTACKER_DEFILER = new UnitId(ATTACKER, CatalogFixtures.ZERG_DEFILER, 0);
    private static final UnitId DEFENDER_SCIENCE_VESSEL = new UnitId(DEFENDER, CatalogFixtures.TERRAN_SCIENCE_VESSEL, 0);
    // Gap-fix (Science Vessel's own printed KEY-BG-040 Detector trait, UnitDef.abilities): this
    // test's own detecting unit is deliberately Terran under a Zerg-flagged attacker
    // (Faction.OVERMIND) — UnitDef.abilities is a pure catalog-type lookup with no owner-race
    // check, so the mechanism under test is exercised identically regardless of who owns it.
    private static final UnitId ATTACKER_SCIENCE_VESSEL = new UnitId(ATTACKER, CatalogFixtures.TERRAN_SCIENCE_VESSEL, 0);
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

    // M8.4, Step 6: real catalog combat cards, one per race, indices 0-15 standard/16-17
    // reinforcement (CatalogFixtures.COMBAT_CARDS_PER_RACE's own layout).
    private static final CardId ZERG_STANDARD_1 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(0);
    private static final CardId ZERG_STANDARD_2 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(1);
    private static final CardId ZERG_REINFORCEMENT_1 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(16);
    private static final CardId ZERG_REINFORCEMENT_2 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(17);
    private static final CardId TERRAN_STANDARD_1 = CATALOG.factionCardPool().get(Faction.RAYNOR).get(0);
    // M8.6, Step 9: standard(5, 5, 2, 5, TERRAN_MARINE, TERRAN_GHOST) — major (5, 5), matches the
    // Marine, one point of health higher than TERRAN_STANDARD_1's own major (5, 4).
    private static final CardId TERRAN_STANDARD_3 = CATALOG.factionCardPool().get(Faction.RAYNOR).get(2);
    private static final CardId TERRAN_REINFORCEMENT_1 = CATALOG.factionCardPool().get(Faction.RAYNOR).get(16);
    // M8.5, Step 7: standard(8, 7, 3, 4, ZERG_ULTRALISK, ZERG_GUARDIAN) — major (8,7), matches the Guardian.
    private static final CardId ZERG_STANDARD_GUARDIAN = CATALOG.factionCardPool().get(Faction.OVERMIND).get(6);
    private static final UnitId GUARDIAN_UNIT = new UnitId(ATTACKER, CatalogFixtures.ZERG_GUARDIAN, 0);
    private static final UnitId WRAITH_UNIT = new UnitId(DEFENDER, CatalogFixtures.TERRAN_WRAITH, 0);
    // BW9.4 (F6, Improved Flyer attack): Devourer is air-to-air only (canTargetGround false),
    // unlike Guardian's air-to-ground only — see CatalogFixtures's own UnitDef entries.
    private static final UnitId DEVOURER_UNIT = new UnitId(ATTACKER, CatalogFixtures.ZERG_DEVOURER, 0);
    // M9.2: ZERG_STANDARD_GUARDIAN also carries Ability.Gain(0, 1, [OwnFrontLineIs(ZERG_ULTRALISK)])
    // — "if your front-line unit is an Ultralisk, gain +1 health" — silent for the Guardian front
    // line above, real for this one.
    private static final UnitId ULTRALISK_UNIT = new UnitId(ATTACKER, CatalogFixtures.ZERG_ULTRALISK, 0);
    // M9.4: a Hydralisk can target both ground and flying (unlike ATTACKER_UNIT's own Zergling,
    // which can't target flying at all) — needed so a flying cloaked unit like WRAITH_UNIT is
    // actually a legal destroy-front-line target absent cloaking.
    private static final UnitId HYDRALISK_UNIT = new UnitId(ATTACKER, CatalogFixtures.ZERG_HYDRALISK, 0);

    // M9.4: standard(5, 5, 1, 6, ZERG_ZERGLING, ZERG_HYDRALISK) — major (5,5), matches HYDRALISK_UNIT.
    private static final CardId ZERG_STANDARD_HYDRALISK = CATALOG.factionCardPool().get(Faction.OVERMIND).get(3);

    // M9.3: the three real Scourge standard cards (KEY-BG-050 doesn't need a fixture — Scourge is
    // an ordinary printed Combat card, already real catalog data).
    private static final CardId ZERG_SCOURGE_STANDARD = CATALOG.factionCardPool().get(Faction.OVERMIND).get(9);
    private static final UnitId SCOURGE_UNIT = new UnitId(ATTACKER, CatalogFixtures.ZERG_SCOURGE, 0);

    // M9.3: Hallucination/EMP Shockwave/Spawn Broodling are all Technology cards — catalog.cards()
    // resolves their real ids to CardDef.TechnologyCard, not CombatCard, since RCH-BG-060 purchase
    // (M10) is what would ever put one in a player's actual Combat deck. Per
    // docs/plans/m9-combat-cards-keywords-plan.md's own "fully testable here from a fixture that
    // seeds one into a Combat deck" — these are that fixture: plain CombatCard.Reinforcement test
    // doubles carrying the same Ability data the real cards do, injected into a copy of CATALOG via
    // withExtraCards, addressed by a fresh CardId disjoint from every real one.
    private static final CardId CANCEL_STANDARD_CARD = new CardId(9001);
    private static final CardId CANCEL_REINFORCEMENT_CARD = new CardId(9002);
    private static final CardId SPAWN_BROODLING_TEST_CARD = new CardId(9003);

    private static final CardDef.CombatCard.Reinforcement CANCEL_STANDARD_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    CANCEL_STANDARD_CARD, "Test Hallucination", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.Cancel(CombatCardSlot.STANDARD)));
    private static final CardDef.CombatCard.Reinforcement CANCEL_REINFORCEMENT_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    CANCEL_REINFORCEMENT_CARD, "Test EMP Shockwave", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.Cancel(CombatCardSlot.REINFORCEMENT)));
    private static final CardDef.CombatCard.Reinforcement SPAWN_BROODLING_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    SPAWN_BROODLING_TEST_CARD, "Test Spawn Broodling", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty()
                            .plus(new Ability.SpawnBroodling(UnitIconSet.of(CatalogFixtures.TERRAN_MARINE))));

    // M9.4: capability/keyword ability test doubles, mirroring the M9.3 fixtures above — real
    // Combat/Technology cards carry the same Ability data (CatalogFixtures' own Burrow/Cloaking
    // Field/Lockdown/Dark Swarm/Ensnare/Stasis Field), but a fresh reinforcement addressed by its
    // own CardId keeps each test's icon/target set independent of any one real card's printed
    // matching-unit list.
    private static final CardId GRANTS_CLOAKING_CARD = new CardId(9004);
    private static final CardId GRANTS_DETECTOR_CARD = new CardId(9005);
    private static final CardId STRIPS_OPPOSING_CAPABILITY_CARD = new CardId(9006);
    private static final CardId STRIPS_GROUND_EXCEPT_CARD = new CardId(9007);
    private static final CardId NULLIFIES_SUPPORT_CARD = new CardId(9008);
    private static final CardId SETS_BOTH_ATTACK_ZERO_CARD = new CardId(9009);

    private static final CardDef.CombatCard.Reinforcement GRANTS_CLOAKING_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    GRANTS_CLOAKING_CARD, "Test Cloaking Field", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.GrantsCloaking(UnitIconSet.of(CatalogFixtures.TERRAN_WRAITH))));
    private static final CardDef.CombatCard.Reinforcement GRANTS_DETECTOR_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    GRANTS_DETECTOR_CARD, "Test Detector", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.GrantsDetector()));
    private static final CardDef.CombatCard.Reinforcement STRIPS_OPPOSING_CAPABILITY_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    STRIPS_OPPOSING_CAPABILITY_CARD, "Test Lockdown", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.StripsOpposingCapability(
                            UnitIconSet.of(CatalogFixtures.ZERG_HYDRALISK), true, true)));
    // Exempts a unit type unrelated to either combatant in its own test, so the ability strips
    // ground capability from both sides alike (see stripsGroundCapabilityExceptAppliesToBothSidesAlike).
    private static final CardDef.CombatCard.Reinforcement STRIPS_GROUND_EXCEPT_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    STRIPS_GROUND_EXCEPT_CARD, "Test Dark Swarm", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty()
                            .plus(new Ability.StripsGroundCapabilityExcept(UnitIconSet.of(CatalogFixtures.PROTOSS_ZEALOT))));
    private static final CardDef.CombatCard.Reinforcement NULLIFIES_SUPPORT_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    NULLIFIES_SUPPORT_CARD, "Test Ensnare", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.NullifiesOpposingSupport()));
    private static final CardDef.CombatCard.Reinforcement SETS_BOTH_ATTACK_ZERO_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    SETS_BOTH_ATTACK_ZERO_CARD, "Test Stasis Field", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.SetsBothAttackToZero()));

    // RuleId.KEY_BG_290 (Terran Combat 17/18): move a worker to the Unavailable Pool, if able.
    private static final CardId MOVES_WORKER_CARD = new CardId(9030);
    private static final CardDef.CombatCard.Reinforcement MOVES_WORKER_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    MOVES_WORKER_CARD, "Test Reinforcement", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.MovesWorkerToUnavailablePool()));

    // BW8.3 (RuleId.KEY_BW_240): Collateral Damage — no real card wires this yet (BW9's job), so a
    // synthetic reinforcement grants it, mirroring MOVES_WORKER_REINFORCEMENT's own precedent.
    private static final CardId GRANTS_COLLATERAL_DAMAGE_CARD = new CardId(9040);
    private static final CardDef.CombatCard.Reinforcement GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    GRANTS_COLLATERAL_DAMAGE_CARD, "Test Collateral Damage", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.GrantsCollateralDamage()));

    // BW8.4 (RuleId.KEY_BW_260): Mind Control — no real card wires this yet (BW9's job), so a
    // synthetic reinforcement grants it, mirroring GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT's own precedent.
    private static final CardId GRANTS_MIND_CONTROL_CARD = new CardId(9041);
    private static final CardDef.CombatCard.Reinforcement GRANTS_MIND_CONTROL_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    GRANTS_MIND_CONTROL_CARD, "Test Mind Control", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.MindControlsOpponentFrontLine()));

    // BW8.5 (RuleId.KEY_BW_270): Recharge — no real card wires this yet (BW9's job). Unlike
    // Collateral Damage/Mind Control above, its ability lives on a play-area Technology card, never
    // placed into a Skirmish.CardPlacement, so the test double is a CardDef.TechnologyCard whose
    // outcome is a PermanentPlayAreaEffect — the same real-card shape KEY-BG-130's own
    // Observers/Cloaking Field/Parasite/Defense Matrix fixtures use, just synthetic since no
    // printed card carries GrantsRecharge yet.
    private static final CardId GRANTS_RECHARGE_STANDARD_CARD = new CardId(9042);
    private static final CardDef.TechnologyCard GRANTS_RECHARGE_STANDARD_TECH = new CardDef.TechnologyCard(
            GRANTS_RECHARGE_STANDARD_CARD, "Test Recharge (Standard)", "Test Recharge (Standard)", new Cost(0, 0),
            new TechnologyOutcome.PermanentPlayAreaEffect(
                    TreePVector.<Ability>empty().plus(new Ability.GrantsRecharge(CombatCardSlot.STANDARD))),
            "");
    private static final CardId GRANTS_RECHARGE_REINFORCEMENT_CARD = new CardId(9043);
    private static final CardDef.TechnologyCard GRANTS_RECHARGE_REINFORCEMENT_TECH = new CardDef.TechnologyCard(
            GRANTS_RECHARGE_REINFORCEMENT_CARD, "Test Recharge (Reinforcement)", "Test Recharge (Reinforcement)",
            new Cost(0, 0),
            new TechnologyOutcome.PermanentPlayAreaEffect(
                    TreePVector.<Ability>empty().plus(new Ability.GrantsRecharge(CombatCardSlot.REINFORCEMENT))),
            "");
    // BW8.5's own two skirmishes need their own zero-attack pairs (M9.6's own precedent), distinct
    // from ZERO_ATTACK_ATTACKER_STANDARD/ZERO_ATTACK_DEFENDER_STANDARD (used elsewhere) so the two
    // skirmishes never share a CardId: with ZERG_STANDARD_1/TERRAN_STANDARD_1 the real front-line
    // units mutually destroy each other, triggering Splash noise these tests don't want.
    private static final CardId RECHARGE_ATTACKER_CARD = new CardId(9044);
    private static final CardDef.CombatCard.Standard RECHARGE_ATTACKER_STANDARD = new CardDef.CombatCard.Standard(
            RECHARGE_ATTACKER_CARD, "Test Zero Attack", 0, 5, 0, 5, UnitIconSet.any(), "", TreePVector.empty());
    private static final CardId RECHARGE_DEFENDER_CARD = new CardId(9045);
    private static final CardDef.CombatCard.Standard RECHARGE_DEFENDER_STANDARD = new CardDef.CombatCard.Standard(
            RECHARGE_DEFENDER_CARD, "Test Zero Attack", 0, 5, 0, 5, UnitIconSet.any(), "", TreePVector.empty());
    private static final CardId RECHARGE_ATTACKER_CARD_2 = new CardId(9046);
    private static final CardDef.CombatCard.Standard RECHARGE_ATTACKER_STANDARD_2 = new CardDef.CombatCard.Standard(
            RECHARGE_ATTACKER_CARD_2, "Test Zero Attack", 0, 5, 0, 5, UnitIconSet.any(), "", TreePVector.empty());
    private static final CardId RECHARGE_DEFENDER_CARD_2 = new CardId(9047);
    private static final CardDef.CombatCard.Standard RECHARGE_DEFENDER_STANDARD_2 = new CardDef.CombatCard.Standard(
            RECHARGE_DEFENDER_CARD_2, "Test Zero Attack", 0, 5, 0, 5, UnitIconSet.any(), "", TreePVector.empty());

    // F13/BW8.6 (docs/plans/bw8-new-combat-keywords-plan.md): no real card carries
    // Ability.ForcesOpponentToDestroyMatchingUnit yet (BW9.11's job), so a synthetic reinforcement
    // grants it, mirroring GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT/GRANTS_MIND_CONTROL_REINFORCEMENT's
    // own precedent — UnitPredicate.OfType(GROUND) (BW9.10) matches every candidate unit these
    // mechanism tests use (ATTACKER_UNIT/DEFENDER_UNIT/DEFENDER_UNIT_2/etc. are all ground units),
    // so it stands in for BW8.6's own retired "matches everything" placeholder without changing
    // what any of these tests actually prove.
    private static final CardId FORCES_DESTROY_CARD = new CardId(9048);
    private static final CardDef.CombatCard.Reinforcement FORCES_DESTROY_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    FORCES_DESTROY_CARD, "Test Forces Opponent Destroy", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty()
                            .plus(new Ability.ForcesOpponentToDestroyMatchingUnit(
                                    new UnitPredicate.OfType(UnitType.GROUND), AbilityTiming.END_OF_DESTROY_UNITS,
                                    CandidateScope.BATTLE)));

    // D4/BW9.9 (docs/plans/bw9-combat-technology-cards-plan.md): a second synthetic reinforcement,
    // this one AbilityTiming.ON_CARDS_REVEALED/CandidateScope.SKIRMISH — Feedback's own shape,
    // proving the pre-reveal pause point and the skirmish-scoped (not battle-wide) candidate pool.
    private static final CardId FORCES_DESTROY_ON_REVEAL_CARD = new CardId(9050);
    private static final CardDef.CombatCard.Reinforcement FORCES_DESTROY_ON_REVEAL_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    FORCES_DESTROY_ON_REVEAL_CARD, "Test Forces Opponent Destroy On Reveal", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty()
                            .plus(new Ability.ForcesOpponentToDestroyMatchingUnit(
                                    new UnitPredicate.OfType(UnitType.GROUND), AbilityTiming.ON_CARDS_REVEALED,
                                    CandidateScope.SKIRMISH)));

    // D4 (Step 7 refactor, Part 2): the same ON_CARDS_REVEALED shape on a STANDARD card, and
    // predicated on FLYING so it never finds a candidate among these tests' all-ground units. Paired
    // with FORCES_DESTROY_CARD in the reinforcement slot it puts two forced destroys of different
    // timings on one side, with the non-pausing one first in
    // SkirmishResolutionDecider#activeAbilitiesFor's standard-then-reinforcement order — see
    // forcedDestroyResumesAtTheTimingThatActuallyPaused.
    private static final CardId FORCES_DESTROY_ON_REVEAL_STANDARD_CARD = new CardId(9052);
    private static final CardDef.CombatCard.Standard FORCES_DESTROY_ON_REVEAL_STANDARD =
            new CardDef.CombatCard.Standard(
                    FORCES_DESTROY_ON_REVEAL_STANDARD_CARD, "Test Forces Opponent Destroy On Reveal (Standard)",
                    0, 5, 0, 5, UnitIconSet.any(), "",
                    TreePVector.<Ability>empty()
                            .plus(new Ability.ForcesOpponentToDestroyMatchingUnit(
                                    new UnitPredicate.OfType(UnitType.FLYING), AbilityTiming.ON_CARDS_REVEALED,
                                    CandidateScope.SKIRMISH)));

    // D4/BW9.9: a synthetic play-area Technology card, AbilityTiming.START_OF_BATTLE/
    // CandidateScope.BATTLE — Charon Boosters/Leg Enhancements' own shape, proving Step 2's own
    // routing through Command.UseStartOfBattleAbility/ChooseStartOfBattleForcedDestroyTarget.
    private static final CardId FORCES_DESTROY_START_OF_BATTLE_CARD = new CardId(9051);
    private static final CardDef.TechnologyCard FORCES_DESTROY_START_OF_BATTLE_TECH = new CardDef.TechnologyCard(
            FORCES_DESTROY_START_OF_BATTLE_CARD, "Test Forces Opponent Destroy At Start Of Battle",
            "Test Forces Opponent Destroy At Start Of Battle", new Cost(0, 0),
            new TechnologyOutcome.PermanentPlayAreaEffect(
                    TreePVector.<Ability>empty()
                            .plus(new Ability.ForcesOpponentToDestroyMatchingUnit(
                                    new UnitPredicate.OfType(UnitType.GROUND), AbilityTiming.START_OF_BATTLE,
                                    CandidateScope.BATTLE))),
            "");

    // BW9.8 (F5): a synthetic reinforcement carrying only Disruptive Web's Anti-aircraft Defenses
    // suppression half, so resolveSkirmishSuppressesAirSupportsAntiAircraftDefensesWhenDisruptiveWebIsPlayed
    // can isolate that half from the ground-capability-strip half (already proven at the catalog
    // level by BroodWarTechCardCatalogTest).
    private static final CardId SUPPRESSES_ANTI_AIRCRAFT_DEFENSES_CARD = new CardId(9049);
    private static final CardDef.CombatCard.Reinforcement SUPPRESSES_ANTI_AIRCRAFT_DEFENSES_REINFORCEMENT =
            new CardDef.CombatCard.Reinforcement(
                    SUPPRESSES_ANTI_AIRCRAFT_DEFENSES_CARD, "Test Disruptive Web", UnitIconSet.any(), true, "",
                    TreePVector.<Ability>empty().plus(new Ability.SuppressesOpposingAntiAircraftDefenses()));

    // M9.7: Splash damage test doubles — a standard and a reinforcement both carrying the keyword
    // (KEY-BG-160's own "both trigger"), plus a type-restricted/unrestricted pair for Step 8's own
    // ordering (KEY-BG-200), and an always-triggers one (Plague's own KEY-BG-150 override).
    private static final CardId SPLASH_STANDARD_CARD = new CardId(9020);
    private static final CardId SPLASH_REINFORCEMENT_CARD = new CardId(9021);
    private static final CardId SPLASH_GROUND_ONLY_CARD = new CardId(9022);
    private static final CardId SPLASH_UNRESTRICTED_CARD = new CardId(9023);
    private static final CardId SPLASH_ALWAYS_TRIGGERS_CARD = new CardId(9024);
    // M9.8: Spider Mines' own dedicated gate — Ability.Splash.requiresOpposingLacksDetector.
    private static final CardId SPLASH_IF_OPPOSING_UNDETECTED_CARD = new CardId(9026);

    private static final CardDef.CombatCard.Standard SPLASH_IF_OPPOSING_UNDETECTED_STANDARD = new CardDef.CombatCard.Standard(
            SPLASH_IF_OPPOSING_UNDETECTED_CARD, "Test Spider Mines", 6, 8, 1, 1,
            UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), "",
            TreePVector.<Ability>empty().plus(
                    new Ability.Splash(SplashRestriction.GROUND, UnitIconSet.any(), false, TreePVector.empty(), true)));

    private static final CardDef.CombatCard.Standard SPLASH_STANDARD = new CardDef.CombatCard.Standard(
            SPLASH_STANDARD_CARD, "Test Splash Standard", 6, 8, 1, 1, UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), "",
            TreePVector.<Ability>empty().plus(new Ability.Splash(SplashRestriction.GROUND_OR_FLYING)));
    private static final CardDef.CombatCard.Reinforcement SPLASH_REINFORCEMENT = new CardDef.CombatCard.Reinforcement(
            SPLASH_REINFORCEMENT_CARD, "Test Splash Reinforcement", UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), false, "",
            TreePVector.<Ability>empty().plus(new Ability.Splash(SplashRestriction.GROUND_OR_FLYING)));
    private static final CardDef.CombatCard.Standard SPLASH_GROUND_ONLY_STANDARD = new CardDef.CombatCard.Standard(
            SPLASH_GROUND_ONLY_CARD, "Test Ground Splash", 6, 8, 1, 1, UnitIconSet.any(), "",
            TreePVector.<Ability>empty().plus(new Ability.Splash(SplashRestriction.GROUND)));
    private static final CardDef.CombatCard.Standard SPLASH_UNRESTRICTED_STANDARD = new CardDef.CombatCard.Standard(
            SPLASH_UNRESTRICTED_CARD, "Test Unrestricted Splash", 6, 8, 1, 1, UnitIconSet.any(), "",
            TreePVector.<Ability>empty().plus(new Ability.Splash(SplashRestriction.GROUND_OR_FLYING)));
    private static final CardDef.CombatCard.Standard SPLASH_ALWAYS_TRIGGERS_STANDARD = new CardDef.CombatCard.Standard(
            SPLASH_ALWAYS_TRIGGERS_CARD, "Test Plague", 1, 8, 1, 1, UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), "",
            TreePVector.<Ability>empty().plus(new Ability.Splash(SplashRestriction.GROUND_OR_FLYING, UnitIconSet.any(), true,
                    TreePVector.empty(), false)));

    // M9.5: BTL-BG-030 Step 2 (Observers/Scanner Sweep/Consume) and KEY-BG-130 play-area
    // conditional keyword grants (Cloaking Field/Parasite)/Gain (Defense Matrix) are all real,
    // already-authored TechnologyOutcome.PermanentPlayAreaEffect cards — unlike M9.3's Hallucination
    // etc., a play-area technology is never placed into a Skirmish.CardPlacement at all (only
    // referenced via Player.playAreaTechnologies), so there's no CombatCard/TechnologyCard type
    // mismatch to work around: the real CardId, looked up by printed techName, is used directly.
    private static CardId techCardNamed(Faction faction, String techName) {
        for (CardId id : CATALOG.factionCardPool().get(faction)) {
            if (CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech && tech.techName().equals(techName)) {
                return id;
            }
        }
        throw new IllegalStateException("no such tech card in " + faction + "'s pool: " + techName);
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.3: same as {@link #techCardNamed}, but
     * for the {@code ComponentAvailability.BROOD_WAR_ONLY} copy specifically — several Brood War
     * Technology designs (Siege Mode, Lockdown, Increased Reaver Capacity) keep the base game's own
     * printed name for a revised card, so {@link #techCardNamed}'s first-match-by-name would
     * silently return the wrong (base-game) copy.
     */
    private static CardId broodWarTechCardNamed(Faction faction, String techName) {
        for (CardId id : CATALOG.factionCardPool().get(faction)) {
            if (CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                    && tech.techName().equals(techName)
                    && tech.availability() == ComponentAvailability.BROOD_WAR_ONLY) {
                return id;
            }
        }
        throw new IllegalStateException("no such Brood War tech card in " + faction + "'s pool: " + techName);
    }

    /**
     * (M11.1): the first real Event card in the catalog's own 70-card deck ({@code
     * CatalogFixtures.m1Stub()}) whose printed name matches {@code printedName} — mirrors {@link
     * #techCardNamed}'s own "look it up by printed name" reasoning, since these battle-modifier
     * designs are real catalog data (M11.1's own {@code EventCardDef.abilities}), not a synthetic
     * fixture.
     */
    private static EventCardId eventCardNamed(String printedName) {
        for (var entry : CATALOG.eventCards().entrySet()) {
            if (entry.getValue().printedName().equals(printedName)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("no such Event card in the catalog: " + printedName);
    }

    private static final EventCardId ADVANCED_RECONNAISSANCE_CARD = eventCardNamed("Advanced Reconnaissance");
    private static final EventCardId FLAWLESS_DEFENSE_PLAN_CARD = eventCardNamed("Flawless Defense Plan");
    private static final EventCardId FLAWLESS_ATTACK_PLAN_CARD = eventCardNamed("Flawless Attack Plan");
    private static final EventCardId RETREAT_EVENT_CARD = eventCardNamed("Retreat");

    private static final CardId OBSERVERS_CARD = techCardNamed(Faction.TASSADAR, "Observers");
    private static final CardId SCANNER_SWEEP_CARD = techCardNamed(Faction.RAYNOR, "Scanner Sweep");
    private static final CardId CONSUME_CARD = techCardNamed(Faction.OVERMIND, "Consume");
    private static final CardId CLOAKING_FIELD_PLAY_AREA_CARD = techCardNamed(Faction.TASSADAR, "Cloaking Field");
    private static final CardId PARASITE_CARD = techCardNamed(Faction.OVERMIND, "Parasite");
    private static final CardId DEFENSE_MATRIX_CARD = techCardNamed(Faction.RAYNOR, "Defense Matrix");
    private static final CardId RESTORATION_CARD = techCardNamed(Faction.RAYNOR, "Restoration");
    private static final CardId INFEST_COMMAND_CENTER_CARD = techCardNamed(Faction.OVERMIND, "Infest Command Center");

    // GitHub issue #15: a Technology card whose outcome is JoinsCombatDeckAsReinforcement (e.g.
    // Singularity Charge) never became a real CardDef.CombatCard.Reinforcement once purchased —
    // catalog.cards().get(id) keeps returning its CardDef.TechnologyCard entry forever, so it was
    // permanently unplayable in battle. "Improved Carapace" (Zerg, 1 mineral/1 gas) is the same
    // kind of card, matching Faction.OVERMIND (this file's ATTACKER).
    private static final CardId IMPROVED_CARAPACE_REINFORCEMENT_CARD =
            techCardNamed(Faction.OVERMIND, "Improved Carapace");
    // Same reasoning, JoinsCombatDeckAsStandard side: "Chitinous Plating" (Zerg, 1 mineral/1 gas).
    private static final CardId CHITINOUS_PLATING_STANDARD_CARD =
            techCardNamed(Faction.OVERMIND, "Chitinous Plating");

    // KEY-BG-120 (Increased Carrier Capacity/Increased Reaver Capacity/Nuke): real catalog data,
    // but — same reasoning as the M9.3 fixtures above — these are Technology cards
    // (JoinsCombatDeckAsStandard), never a real CardDef.CombatCard.Standard in catalog.cards()
    // until RCH-BG-070 purchase (M10) actually shuffles one into the Combat deck. A plain
    // CombatCard.Standard test double carrying the same Ability.ReturnsToTechnologyDeck works
    // around that one genuine type mismatch, addressed by its own fresh CardId.
    private static final CardId RETURNS_TO_TECH_DECK_STANDARD_CARD = new CardId(9017);
    private static final CardDef.CombatCard.Standard RETURNS_TO_TECH_DECK_STANDARD =
            new CardDef.CombatCard.Standard(
                    RETURNS_TO_TECH_DECK_STANDARD_CARD, "Test Increased Carrier Capacity", 9, 8, 5, 6,
                    UnitIconSet.any(), "", TreePVector.<Ability>empty().plus(new Ability.ReturnsToTechnologyDeck()));

    // M9.6, BTL-BG-290's Assist exception: two zero-attack standard cards so a skirmish resolves
    // with both front-line units surviving deterministically, without depending on any real card's
    // printed values.
    private static final CardId ZERO_ATTACK_ATTACKER_CARD = new CardId(9021);
    private static final CardDef.CombatCard.Standard ZERO_ATTACK_ATTACKER_STANDARD = new CardDef.CombatCard.Standard(
            ZERO_ATTACK_ATTACKER_CARD, "Test Zero Attack", 0, 5, 0, 5, UnitIconSet.any(), "", TreePVector.empty());
    private static final CardId ZERO_ATTACK_DEFENDER_CARD = new CardId(9022);
    private static final CardDef.CombatCard.Standard ZERO_ATTACK_DEFENDER_STANDARD = new CardDef.CombatCard.Standard(
            ZERO_ATTACK_DEFENDER_CARD, "Test Zero Attack", 0, 5, 0, 5, UnitIconSet.any(), "", TreePVector.empty());

    /** {@code CATALOG} plus {@code extra}'s own cards, addressed by their own ids — see the M9.3 fixtures above. */
    private static Catalog withExtraCards(CardDef... extra) {
        Map<CardId, CardDef> cards = new HashMap<>(CATALOG.cards());
        for (CardDef card : extra) {
            cards.put(card.id(), card);
        }
        return new Catalog(
                cards, CATALOG.units(), CATALOG.planets(), CATALOG.buildings(), CATALOG.workers(),
                CATALOG.transports(), CATALOG.bases(), CATALOG.modules(), CATALOG.resourceCards(),
                CATALOG.permanentResources(), CATALOG.eventCards(), CATALOG.ordersPerRound(),
                CATALOG.factionCardPool(), CATALOG.eventDeckRemovalCounts(), CATALOG.specialVictoryObjectives(),
                CATALOG.factionSheets(), CATALOG.broodWarFactionSheets(), CATALOG.broodWarUnitOverlays(),
                CATALOG.installations(), CATALOG.leadershipCards(), CATALOG.guardTokenComponentLimit());
    }

    private static Player player(PlayerId id, Faction faction, List<CardId> combatCardDrawPile, List<CardId> discardPile) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.from(combatCardDrawPile), HashTreePSet.empty(), HashTreePSet.from(discardPile),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Same shape as {@link #player(PlayerId, Faction, List, List)}, but owning {@code
     * moduleCounts} — {@code RuleId.MOD_BG_040}/{@code RuleId.MOD_BG_050}'s Air Support tests need
     * a player who has built one.
     */
    private static Player playerWithModuleCounts(PlayerId id, Faction faction, PMap<ModuleType, Integer> moduleCounts) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), moduleCounts,
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Same shape as {@link #player(PlayerId, Faction, List, List)}, but owning {@code
     * playAreaTechnologies} with one worker available — the fixture every M9.5 Step 2 command test
     * needs (Observers' own resource payment, Consume's own worker destruction).
     */
    private static Player playerWithPlayAreaTech(
            PlayerId id, Faction faction, List<CardId> combatCardDrawPile, PSet<CardId> playAreaTechnologies) {
        return new Player(
                id, faction, 0, new WorkerPool(1, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.from(combatCardDrawPile), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), playAreaTechnologies, false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Same shape as {@link #player}, but with a non-empty {@code hand} and {@code
     * combatCardDrawPile} — Step 6's card-placement commands (M8.4) need real hand/deck cards to
     * place.
     */
    private static Player player(
            PlayerId id, Faction faction, PSet<CardId> hand, List<CardId> combatCardDrawPile) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.from(combatCardDrawPile), hand, HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** Same shape as {@link #player(PlayerId, Faction, List, List)}, but with a caller-chosen {@code workerPool}. */
    private static Player playerWithWorkerPool(PlayerId id, Faction faction, WorkerPool workerPool) {
        return new Player(
                id, faction, 0, workerPool,
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static GameStateBuilder engagedState(
            Faction defenderFaction, List<CardId> attackerDrawPile, List<CardId> defenderDrawPile,
            List<CardId> defenderDiscardPile) {
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, attackerDrawPile, List.of()))
                .player(player(DEFENDER, defenderFaction, defenderDrawPile, defenderDiscardPile))
                .planet(PLANET, 2)
                .stack(
                        new Frame.MobilizeFrame(order, PLANET),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(order)))
                .order(order, PLANET)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0);
    }

    /**
     * A generic two-player state with an already-open {@code Frame.BattleFrame} at {@code step}
     * (Step 4 or Step 5, per {@code awaiting}, per {@code skirmishes}) — M8.3's own tests exercise
     * Steps 4–5's commands directly against an already-formed battle rather than driving through
     * {@link #battleInitEvents} first, since none of Steps 4–5's own legality depends on how the
     * battle began. Callers add whichever {@code .unit(...)} placements the test needs.
     */
    private static GameStateBuilder battleState(
            BattleStep step, Optional<BattleSide> awaiting, PVector<Skirmish> skirmishes) {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(step, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(awaiting).withSkirmishes(skirmishes),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    /**
     * Same shape as {@link #battleState}, but each side owns {@code
     * attackerPlayAreaTechnologies}/{@code defenderPlayAreaTechnologies} (M9.6: {@code
     * BattleQuery.hasAssist} reads Assist off exactly these).
     */
    private static GameStateBuilder battleStateWithPlayAreaTech(
            BattleStep step, Optional<BattleSide> awaiting, PVector<Skirmish> skirmishes,
            PSet<CardId> attackerPlayAreaTechnologies, PSet<CardId> defenderPlayAreaTechnologies) {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(playerWithPlayAreaTech(ATTACKER, Faction.OVERMIND, List.of(), attackerPlayAreaTechnologies))
                .player(playerWithPlayAreaTech(DEFENDER, Faction.RAYNOR, List.of(), defenderPlayAreaTechnologies))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(step, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(awaiting).withSkirmishes(skirmishes),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    /**
     * A two-player state with an already-open {@code Frame.BattleFrame} at {@code
     * BattleStep.START_OF_BATTLE_ABILITIES} (M9.5, Step 2) awaiting {@code awaiting} — the fixture
     * every Step 2 command test needs. {@code attackerPlayAreaTechnologies}/{@code
     * defenderPlayAreaTechnologies} let each test seed exactly the play-area technologies it needs
     * owned. Both sides' own draw piles carry four real cards each (ample for Step 3's own draw)
     * so a test closing Step 2 all the way into Step 3 never runs the pile dry.
     */
    private static GameStateBuilder startOfBattleState(
            BattleSide awaiting, PSet<CardId> attackerPlayAreaTechnologies, PSet<CardId> defenderPlayAreaTechnologies) {
        List<CardId> attackerDraw =
                List.of(new CardId(9101), new CardId(9102), new CardId(9103), new CardId(9104));
        List<CardId> defenderDraw =
                List.of(new CardId(9111), new CardId(9112), new CardId(9113), new CardId(9114));
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(playerWithPlayAreaTech(ATTACKER, Faction.OVERMIND, attackerDraw, attackerPlayAreaTechnologies))
                .player(playerWithPlayAreaTech(DEFENDER, Faction.RAYNOR, defenderDraw, defenderPlayAreaTechnologies))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(awaiting)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0);
    }

    /**
     * Same shape as {@link #battleState}, fixed at {@code BattleStep.PLACE_COMBAT_CARDS} (M8.4,
     * Step 6), with each side's own hand set to real catalog combat cards — the fixture every
     * Step 6 command test needs.
     */
    private static GameStateBuilder cardPlacementState(
            Optional<BattleSide> awaiting, PVector<Skirmish> skirmishes,
            PSet<CardId> attackerHand, PSet<CardId> defenderHand) {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, attackerHand, List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, defenderHand, List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.PLACE_COMBAT_CARDS, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(awaiting).withSkirmishes(skirmishes),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    /**
     * Same shape as {@link #battleState}, fixed at {@code BattleStep.RESOLVE_SKIRMISHES} (M8.5,
     * Step 7), with an optional {@code pending} {@code SkirmishResolution} — the fixture every
     * Step 7 command test needs. Callers add whichever {@code .unit(...)}/{@code .order(...)}/
     * {@code .base(...)} placements the test needs.
     */
    private static GameStateBuilder resolveSkirmishesState(
            PVector<Skirmish> skirmishes, Optional<PendingBattleDecision.SkirmishResolution> pending) {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(skirmishes)
                                .withPending(pending.map(PendingBattleDecision.class::cast)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    /**
     * Same shape as {@link #resolveSkirmishesState}, but with a caller-chosen {@code attacker}
     * {@link Player} — {@code RuleId.MOD_BG_040}/{@code RuleId.MOD_BG_050}'s Air Support tests need
     * the attacker to own a built module, unlike every fixture above.
     */
    private static GameStateBuilder resolveSkirmishesStateWithAttacker(
            Player attacker, PVector<Skirmish> skirmishes, Optional<PendingBattleDecision.SkirmishResolution> pending) {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(attacker)
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(skirmishes)
                                .withPending(pending.map(PendingBattleDecision.class::cast)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    /**
     * {@code RuleId.MOD_BG_050} (M10.3, Air Support — Anti-aircraft Defenses): the attacker owns a
     * base in the battle's own area (index 0) and has built Air Support, so his {@code
     * Ability.Gain(1, 0, [OwnBaseInBattleArea, OpposingFrontLineType(FLYING)])} applies against the
     * defender's flying Wraith front line — {@code ZERG_STANDARD_1}'s own baseline major attack (4)
     * becomes 5. Only the reveal event is asserted, same reasoning as the Gain tests above.
     */
    @Test
    void resolveSkirmishAppliesAirSupportsAntiAircraftDefensesGain() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Player attacker = playerWithModuleCounts(ATTACKER, Faction.OVERMIND,
                HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.AIR_SUPPORT, 1));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = resolveSkirmishesStateWithAttacker(attacker, TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed = new Event.SkirmishCardsRevealed.SideResult(
                ZERG_STANDARD_1, Optional.empty(), false, true, 5, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.empty(), false, false, 2, 5);
        assertEquals(
                new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                decided.events().get(0));
    }

    /**
     * {@code RuleId.MOD_BG_050}/{@code RuleId.GVF_BG_020} (BW9.8, Disruptive Web): same setup as
     * {@link #resolveSkirmishAppliesAirSupportsAntiAircraftDefensesGain}, but the defender also
     * plays {@code Ability.SuppressesOpposingAntiAircraftDefenses} as his reinforcement — the
     * attacker's Air Support module still owns a base in the area and still faces the flying
     * Wraith front line, but his final attack stays the baseline 4 rather than gaining the
     * module's +1, proving the suppression is read at the module-bonus site rather than merely
     * authored onto the card with no effect.
     */
    @Test
    void resolveSkirmishSuppressesAirSupportsAntiAircraftDefensesWhenDisruptiveWebIsPlayed() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(
                        Optional.of(TERRAN_STANDARD_1), Optional.of(SUPPRESSES_ANTI_AIRCRAFT_DEFENSES_CARD), false));
        Catalog testCatalog = withExtraCards(SUPPRESSES_ANTI_AIRCRAFT_DEFENSES_REINFORCEMENT);
        Player attacker = playerWithModuleCounts(ATTACKER, Faction.OVERMIND,
                HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.AIR_SUPPORT, 1));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = resolveSkirmishesStateWithAttacker(attacker, TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed = new Event.SkirmishCardsRevealed.SideResult(
                ZERG_STANDARD_1, Optional.empty(), false, true, 4, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.of(SUPPRESSES_ANTI_AIRCRAFT_DEFENSES_CARD), true, false, 2, 5);
        assertEquals(
                new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                decided.events().get(0));
    }

    /**
     * {@code RuleId.MOD_BG_040} (M10.3, Air Support — Cloaking Detector): the attacker's built Air
     * Support module grants Detector to his own side outright (no card of his own carries it), which
     * cancels the defender's cloaked Wraith exactly like a card-granted Detector would — mirroring
     * {@link #detectorCancelsTheOpposingSidesCloakingSoDestructionProceedsNormally} but with the
     * attacker holding no reinforcement of his own at all. The attacker's final attack is also 6, not
     * 5, since Air Support's Anti-aircraft Defenses (M10.3's other ability) applies simultaneously
     * against the same flying front line.
     */
    @Test
    void airSupportsCloakingDetectorCancelsTheOpposingSidesCloaking() {
        Skirmish resolvingThis = new Skirmish(
                HYDRALISK_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_HYDRALISK), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(GRANTS_CLOAKING_CARD), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_CLOAKING_REINFORCEMENT);
        Player attacker = playerWithModuleCounts(ATTACKER, Faction.OVERMIND,
                HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.AIR_SUPPORT, 1));
        GameState state = resolveSkirmishesStateWithAttacker(
                        attacker, TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed = new Event.SkirmishCardsRevealed.SideResult(
                ZERG_STANDARD_HYDRALISK, Optional.empty(), false, true, 6, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.of(GRANTS_CLOAKING_CARD), true, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(DEFENDER, WRAITH_UNIT, hit(HYDRALISK_UNIT, 6, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    /** {@code RuleId.MOB_BG_010}/{@code MOB_BG_060}: no coexisting enemy units means no battle at all. */
    @Test
    void noEnemyEngagementProducesNoEvents() {
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 1)
                .build();
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

        List<Event> events = BattleDecider.battleInitEvents(state, CATALOG, order, ATTACKER, PLANET);

        assertEquals(List.of(), events);
    }

    /**
     * Gap-fix (see {@code docs/plans/gap-fix-raynor-automatic-bonus-plan.md}): Jim Raynor's own
     * printed clause carries no optionality ("when it is present at the start of a battle, receive
     * +1 attack in each skirmish"), unlike Zeratul's "At the start of a battle:" — so it's granted
     * automatically as part of the battle-init sequence rather than through a player command,
     * proved directly against {@code battleInitEvents} here since Raynor is no longer reachable
     * through {@code Command.UseHeroStartOfBattleAbility} at all ({@code
     * BattleAbilityDeciderHeroTest} covers that refusal).
     */
    @Test
    void battleInitEventsGrantsRaynorsAutomaticBonusForThePresentAttacker() {
        UnitId raynor = new UnitId(ATTACKER, CatalogFixtures.TERRAN_VULTURE, 0);
        LeadershipCardId jimRaynor = new LeadershipCardId(Faction.RAYNOR, Stage.II, 0);
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);
        GameState state = engagedState(Faction.RAYNOR, List.of(), List.of(), List.of())
                .heroUnit(raynor, PLANET, 0, jimRaynor)
                .build();

        List<Event> events = BattleDecider.battleInitEvents(state, CATALOG, order, ATTACKER, PLANET);

        assertInstanceOf(Event.OrderTokenPlacedInBattle.class, events.get(0));
        assertEquals(
                new Event.HeroBattleWideBonusGranted(order, BattleSide.ATTACKER, raynor, new Ability.GrantsBattleWideBonus(1, 0)),
                events.get(1));
        assertEquals(new Event.BattleStepAdvanced(BattleStep.START_OF_BATTLE_ABILITIES), events.get(2));
        assertEquals(new Event.BattleSideAwaited(order, BattleSide.ATTACKER), events.get(3));
    }

    /** Symmetric to {@link #battleInitEventsGrantsRaynorsAutomaticBonusForThePresentAttacker} for the defender's own side. */
    @Test
    void battleInitEventsGrantsRaynorsAutomaticBonusForThePresentDefender() {
        UnitId raynor = new UnitId(DEFENDER, CatalogFixtures.TERRAN_VULTURE, 0);
        LeadershipCardId jimRaynor = new LeadershipCardId(Faction.RAYNOR, Stage.II, 0);
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);
        GameState state = engagedState(Faction.RAYNOR, List.of(), List.of(), List.of())
                .heroUnit(raynor, PLANET, 0, jimRaynor)
                .build();

        List<Event> events = BattleDecider.battleInitEvents(state, CATALOG, order, ATTACKER, PLANET);

        assertEquals(
                new Event.HeroBattleWideBonusGranted(order, BattleSide.DEFENDER, raynor, new Ability.GrantsBattleWideBonus(1, 0)),
                events.get(1));
    }

    /**
     * Zeratul's own clause ({@code Ability.ForcesOpponentToDestroyMatchingUnit}) is not {@code
     * Ability.GrantsBattleWideBonus} — his presence at battle-init grants nothing automatically; he
     * still requires {@code Command.UseHeroStartOfBattleAbility} through the ordinary {@code
     * BTL-BG-030} slot, unchanged by this gap-fix.
     */
    @Test
    void battleInitEventsGrantsNoAutomaticBonusForAHeroWithNoGrantsBattleWideBonusClause() {
        UnitId zeratul = new UnitId(DEFENDER, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0);
        LeadershipCardId zeratulCard = new LeadershipCardId(Faction.TASSADAR, Stage.II, 0);
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);
        GameState state = engagedState(Faction.TASSADAR, List.of(), List.of(), List.of())
                .heroUnit(zeratul, PLANET, 0, zeratulCard)
                .build();

        List<Event> events = BattleDecider.battleInitEvents(state, CATALOG, order, ATTACKER, PLANET);

        assertEquals(3, events.size());
        assertInstanceOf(Event.OrderTokenPlacedInBattle.class, events.get(0));
        assertEquals(new Event.BattleStepAdvanced(BattleStep.START_OF_BATTLE_ABILITIES), events.get(1));
        assertEquals(new Event.BattleSideAwaited(order, BattleSide.ATTACKER), events.get(2));
    }

    /**
     * {@code RuleId.BTL_BG_040}: with ample cards in both draw piles, the attacker draws three and
     * the (non-Protoss) defender draws one, and {@code rng} never changes since no reshuffle is
     * needed.
     */
    @Test
    void stepThreeDrawsThreeForTheAttackerAndOneForANonProtossDefender() {
        List<CardId> attackerPile = List.of(new CardId(1), new CardId(2), new CardId(3), new CardId(4));
        List<CardId> defenderPile = List.of(new CardId(11), new CardId(12));
        GameState state = engagedState(Faction.RAYNOR, attackerPile, defenderPile, List.of()).build();

        // Step 2 (M9.5) no longer auto-skips into Step 3's draw — drawCombatCardsForBattle is the
        // shared helper both battleInitEvents' pre-M9.5 auto-skip and Step 2's own interactive
        // close now call, exercised directly here per this test's own RCH-BG-080 focus.
        List<Event> events = BattleDecider.drawCombatCardsForBattle(state, CATALOG, state.rng(), ATTACKER, DEFENDER, false);

        Event.CombatCardsDrawn attackerDraw = assertInstanceOf(Event.CombatCardsDrawn.class, events.get(0));
        Event.CombatCardsDrawn defenderDraw = assertInstanceOf(Event.CombatCardsDrawn.class, events.get(1));
        assertEquals(ATTACKER, attackerDraw.player());
        assertEquals(3, attackerDraw.hand().size());
        assertEquals(1, attackerDraw.combatCardDrawPile().size());
        assertEquals(DEFENDER, defenderDraw.player());
        assertEquals(1, defenderDraw.hand().size());
        assertEquals(1, defenderDraw.combatCardDrawPile().size());
        assertEquals(state.rng(), attackerDraw.rng(), "no reshuffle needed, so rng is unchanged");
        assertEquals(state.rng(), defenderDraw.rng(), "no reshuffle needed, so rng is unchanged");
    }

    /**
     * {@code RuleId.SPO_BG_070}: a special Mobilize order's own battle draws the attacker five
     * Combat cards instead of three — the defender's own draw is unaffected.
     */
    @Test
    void stepThreeDrawsFiveForTheAttackerOfASpecialMobilizeOrder() {
        List<CardId> attackerPile = List.of(
                new CardId(1), new CardId(2), new CardId(3), new CardId(4), new CardId(5), new CardId(6));
        List<CardId> defenderPile = List.of(new CardId(11), new CardId(12));
        GameState state = engagedState(Faction.RAYNOR, attackerPile, defenderPile, List.of()).build();

        List<Event> events = BattleDecider.drawCombatCardsForBattle(state, CATALOG, state.rng(), ATTACKER, DEFENDER, true);

        Event.CombatCardsDrawn attackerDraw = assertInstanceOf(Event.CombatCardsDrawn.class, events.get(0));
        Event.CombatCardsDrawn defenderDraw = assertInstanceOf(Event.CombatCardsDrawn.class, events.get(1));
        assertEquals(5, attackerDraw.hand().size());
        assertEquals(1, defenderDraw.hand().size(), "the defender's own draw is unaffected by the attacker's special order");
    }

    /**
     * {@code RuleId.RCH_BG_080}: the defender's draw pile has only one card left for a three-card
     * (Protoss) draw — the pile runs out mid-draw, so his discard pile is reshuffled into a fresh
     * draw pile and the remaining cards are drawn from it. Every card originally in either pile is
     * accounted for afterward (none lost, none duplicated), and {@code rng} advances.
     */
    @Test
    void aDrawThatExhaustsThePileReshufflesTheDiscardPileAndContinuesDrawing() {
        CardId inDrawPile = new CardId(1);
        CardId discard1 = new CardId(101);
        CardId discard2 = new CardId(102);
        CardId discard3 = new CardId(103);
        List<CardId> attackerPile = List.of(new CardId(21), new CardId(22), new CardId(23));
        List<CardId> defenderPile = List.of(inDrawPile);
        List<CardId> defenderDiscard = List.of(discard1, discard2, discard3);
        GameState state = engagedState(Faction.TASSADAR, attackerPile, defenderPile, defenderDiscard).build();

        List<Event> events = BattleDecider.drawCombatCardsForBattle(state, CATALOG, state.rng(), ATTACKER, DEFENDER, false);

        Event.CombatCardsDrawn defenderDraw = assertInstanceOf(Event.CombatCardsDrawn.class, events.get(1));
        assertEquals(DEFENDER, defenderDraw.player());
        assertEquals(3, defenderDraw.hand().size(), "Protoss Shields: three cards despite the pile running out");
        assertNotEquals(state.rng(), defenderDraw.rng(), "the reshuffle consumed randomness");

        Set<CardId> accounted = new HashSet<>(defenderDraw.hand());
        accounted.addAll(defenderDraw.combatCardDrawPile());
        accounted.addAll(defenderDraw.discardPile());
        assertEquals(Set.of(inDrawPile, discard1, discard2, discard3), accounted);
        assertTrue(defenderDraw.discardPile().isEmpty(), "every reshuffled card was needed for this draw");
    }

    /**
     * {@code RuleId.RCH_BG_080} gap-fix: the defender's draw pile and discard pile are both empty
     * when a draw is still owed (every Combat card he owns is already in hand or on the table) —
     * the draw is capped at zero cards instead of throwing, and since no reshuffle was even
     * attempted, {@code rng} is unchanged.
     */
    @Test
    void aDrawWithBothPilesEmptyIsCappedAtZeroInsteadOfThrowing() {
        List<CardId> attackerPile = List.of(new CardId(21), new CardId(22), new CardId(23));
        GameState state = engagedState(Faction.RAYNOR, attackerPile, List.of(), List.of()).build();

        List<Event> events = BattleDecider.drawCombatCardsForBattle(state, CATALOG, state.rng(), ATTACKER, DEFENDER, false);

        Event.CombatCardsDrawn defenderDraw = assertInstanceOf(Event.CombatCardsDrawn.class, events.get(1));
        assertTrue(defenderDraw.hand().isEmpty(), "nothing was left anywhere to draw");
        assertTrue(defenderDraw.combatCardDrawPile().isEmpty());
        assertTrue(defenderDraw.discardPile().isEmpty());
        assertEquals(state.rng(), defenderDraw.rng(), "no reshuffle was attempted, so rng is unchanged");
    }

    /**
     * {@code RuleId.RCH_BG_080} gap-fix: the defender is entitled to a three-card (Protoss) draw
     * but only two cards exist anywhere between his draw pile and discard pile — the draw is
     * capped at those two instead of throwing once both piles run dry.
     */
    @Test
    void aDrawRequestingMoreCardsThanExistAnywhereIsCappedAtWhatsAvailable() {
        CardId inDrawPile = new CardId(1);
        CardId inDiscardPile = new CardId(101);
        List<CardId> attackerPile = List.of(new CardId(21), new CardId(22), new CardId(23));
        List<CardId> defenderPile = List.of(inDrawPile);
        List<CardId> defenderDiscard = List.of(inDiscardPile);
        GameState state = engagedState(Faction.TASSADAR, attackerPile, defenderPile, defenderDiscard).build();

        List<Event> events = BattleDecider.drawCombatCardsForBattle(state, CATALOG, state.rng(), ATTACKER, DEFENDER, false);

        Event.CombatCardsDrawn defenderDraw = assertInstanceOf(Event.CombatCardsDrawn.class, events.get(1));
        assertEquals(2, defenderDraw.hand().size(), "capped at the two cards that exist total, short of the entitled three");
        assertEquals(Set.of(inDrawPile, inDiscardPile), new HashSet<>(defenderDraw.hand()));
        assertTrue(defenderDraw.combatCardDrawPile().isEmpty());
        assertTrue(defenderDraw.discardPile().isEmpty());
    }

    // -- CBT-BG-040: Command.PairSkirmish --

    @Test
    void pairSkirmishAcceptsAValidAttackerVersusDefenderPairing() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SkirmishPaired(ORDER, ATTACKER_UNIT, DEFENDER_UNIT)), decided.events());
    }

    /**
     * {@code RuleId.KEY_BW_260} (Mind Control): a unit owned by {@code DEFENDER} but currently
     * mind-controlled by {@code ATTACKER} may be paired as {@code ATTACKER}'s own front-line unit —
     * {@code checkUnpaired}'s ownership gate reads {@code UnitQuery.controllerOf}, not {@code
     * id().owner()}, exactly like every other "your own unit" check `KEY-BW-260` widens.
     */
    @Test
    void pairSkirmishAcceptsAMindControlledUnitAsItsControllersOwnFrontLine() {
        UnitId stolenUnit = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 5);
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .mindControlledUnit(stolenUnit, PLANET, 0, ATTACKER)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, stolenUnit, DEFENDER_UNIT));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SkirmishPaired(ORDER, stolenUnit, DEFENDER_UNIT)), decided.events());
    }

    @Test
    void pairSkirmishRefusesWhenSubmittedByTheDefender() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(DEFENDER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.CBT_BG_040), refused.rejection());
    }

    @Test
    void pairSkirmishRefusesOutsideStepFour() {
        GameState state = battleState(BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongBattleStep(BattleStep.ASSIGN_SUPPORT, RuleId.BTL_BG_050), refused.rejection());
    }

    @Test
    void pairSkirmishRefusesAUnitNotInTheContestedArea() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 1)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitNotInContestedArea(ATTACKER_UNIT, PLANET, 0, RuleId.CBT_BG_040),
                refused.rejection());
    }

    @Test
    void pairSkirmishRefusesAUnitAlreadyFrontLine() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyFrontLine(ATTACKER_UNIT, RuleId.CBT_BG_040), refused.rejection());
    }

    @Test
    void pairSkirmishRefusesWhenNoBattleFrameIsOpen() {
        GameState state = engagedState(Faction.RAYNOR, List.of(), List.of(), List.of()).build();
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, order, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoBattleInProgress(order, RuleId.BTL_BG_010), refused.rejection());
    }

    // -- CBT-BG-040: Command.UnpairSkirmish --

    @Test
    void unpairSkirmishAcceptsAValidIndex() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UnpairSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SkirmishUnpaired(ORDER, 0)), decided.events());
    }

    @Test
    void unpairSkirmishRefusesWhenSubmittedByTheDefender() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UnpairSkirmish(DEFENDER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.CBT_BG_040), refused.rejection());
    }

    @Test
    void unpairSkirmishRefusesAnOutOfRangeIndex() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UnpairSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishIndexOutOfRange(0, RuleId.CBT_BG_040), refused.rejection());
    }

    // -- CBT-BG-050: Command.ConfirmArrangement --

    @Test
    void confirmArrangementAcceptsAMaximalPairing() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmArrangement(ATTACKER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BattleStepAdvanced(BattleStep.ASSIGN_SUPPORT),
                        new Event.BattleSideAwaited(ORDER, BattleSide.ATTACKER)),
                decided.events());
    }

    @Test
    void confirmArrangementRefusesAnIncompletePairing() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmArrangement(ATTACKER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ArrangementIncomplete(RuleId.CBT_BG_050), refused.rejection());
    }

    @Test
    void confirmArrangementRefusesWhenSubmittedByTheDefender() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmArrangement(DEFENDER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.CBT_BG_050), refused.rejection());
    }

    // -- CBT-BG-080/090: Command.AssignSupport --

    @Test
    void assignSupportAcceptsTheAttackersOwnLeftoverUnit() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SupportAssigned(ORDER, ATTACKER_UNIT_2, 0)), decided.events());
    }

    /**
     * {@code RuleId.KEY_BW_260} (Mind Control): a unit owned by {@code DEFENDER} but currently
     * mind-controlled by {@code ATTACKER} may be assigned as {@code ATTACKER}'s own support unit —
     * mirrors {@link #pairSkirmishAcceptsAMindControlledUnitAsItsControllersOwnFrontLine} for Step 5.
     */
    @Test
    void assignSupportAcceptsAMindControlledUnitAsItsControllersOwnLeftoverUnit() {
        UnitId stolenUnit = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 5);
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .mindControlledUnit(stolenUnit, PLANET, 0, ATTACKER)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, stolenUnit, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SupportAssigned(ORDER, stolenUnit, 0)), decided.events());
    }

    @Test
    void assignSupportRefusesTheSideNotCurrentlyAwaited() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(DEFENDER, ORDER, DEFENDER_UNIT_2, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.CBT_BG_090), refused.rejection());
    }

    @Test
    void assignSupportRefusesAPlayerWithNoRoleInThisBattle() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(THIRD_PARTY, ORDER, ATTACKER_UNIT_2, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotABattleParticipant(THIRD_PARTY, RuleId.CBT_BG_090), refused.rejection());
    }

    /** {@code RuleId.CBT_BG_060}: front-line and supporting are mutually exclusive roles, so a front-line unit may never also be assigned as support. */
    @Test
    void assignSupportRefusesAFrontLineUnit() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, ATTACKER_UNIT, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyFrontLine(ATTACKER_UNIT, RuleId.CBT_BG_090), refused.rejection());
    }

    @Test
    void assignSupportRefusesAUnitAlreadyAssignedElsewhere() {
        Skirmish alreadySupported =
                new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(ATTACKER_UNIT_2));
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(alreadySupported))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyAssignedAsSupport(ATTACKER_UNIT_2, RuleId.CBT_BG_090), refused.rejection());
    }

    @Test
    void assignSupportRefusesAnOutOfRangeSkirmishIndex() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2, 5));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishIndexOutOfRange(5, RuleId.CBT_BG_090), refused.rejection());
    }

    @Test
    void assignSupportRefusesOutsideStepFive() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongBattleStep(BattleStep.ESTABLISH_SKIRMISHES, RuleId.CBT_BG_090), refused.rejection());
    }

    // -- CBT-BG-090: Command.UnassignSupport --

    @Test
    void unassignSupportAcceptsACurrentlyAssignedUnitAndLocatesItsSkirmish() {
        Skirmish supported = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(ATTACKER_UNIT_2));
        GameState state = battleState(BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER), TreePVector.singleton(supported))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UnassignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SupportUnassigned(ORDER, ATTACKER_UNIT_2, 0)), decided.events());
    }

    @Test
    void unassignSupportRefusesAUnitNotCurrentlyAssigned() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UnassignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SupportNotAssigned(ATTACKER_UNIT_2, RuleId.CBT_BG_090), refused.rejection());
    }

    // -- BTL-BG-060/CBT-BG-070: Command.ConfirmSupport --

    @Test
    void confirmSupportByTheAttackerWithACompleteAssignmentHandsAwaitingToTheDefender() {
        Skirmish supported = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(ATTACKER_UNIT_2));
        GameState state = battleState(BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER), TreePVector.singleton(supported))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmSupport(ATTACKER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)), decided.events());
    }

    @Test
    void confirmSupportRefusesAnIncompleteAssignment() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmSupport(ATTACKER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SupportAssignmentIncomplete(RuleId.CBT_BG_070), refused.rejection());
    }

    @Test
    void confirmSupportRefusesTheSideNotCurrentlyAwaited() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmSupport(DEFENDER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.BTL_BG_060), refused.rejection());
    }

    /**
     * {@code RuleId.CBT_BG_100}: the attacker has a supporting unit of his own ({@code
     * ATTACKER_UNIT_2}, already assigned); the defender confirms right after, with none of his own
     * to assign at all — the ordinary shape {@code CBT-BG-050} always leaves at most one side with
     * leftover units without Assist (equal front-line counts leave neither side any); {@code
     * KEY-BG-090} (M9.6, see the tests below) is what makes the <em>other</em> shape — both sides
     * having their own leftover units at once — genuinely reachable too. Nothing here ever needed to
     * special-case or reject this — the defender's own {@code BattleQuery.supportAssignmentComplete}
     * is trivially true — which is exactly what "M8 enforces nothing, vacuously satisfied" means in
     * practice. Since M8.4, this no longer closes the battle itself — it only advances to {@code
     * BattleStep.PLACE_COMBAT_CARDS} and awaits the attacker; the short-circuit moved forward once
     * more, to {@code decideConfirmCardPlacement}'s own defender-confirm branch (see {@link
     * #confirmCardPlacementByTheDefenderClosesStepSixWithTheTemporaryShortCircuit}).
     */
    @Test
    void confirmSupportByTheDefenderHandsAwaitingToTheAttackerAndOpensStepSixWithNoTrailingTail() {
        Skirmish supported = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(ATTACKER_UNIT_2));
        GameState state = battleState(BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.DEFENDER), TreePVector.singleton(supported))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmSupport(DEFENDER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BattleStepAdvanced(BattleStep.PLACE_COMBAT_CARDS),
                        new Event.BattleSideAwaited(ORDER, BattleSide.ATTACKER)),
                decided.events());
    }

    // -- KEY-BG-080/090/100 (M9.6, rewired to a printed catalog fact by
    // docs/plans/gap-fix-assist-printed-unit-property-plan.md): Assist --

    /**
     * {@code RuleId.KEY_BG_080}: {@code ATTACKER_QUEEN} is a printed Assist unit; {@code
     * ATTACKER_UNIT} (a Zergling) is not. Pairing the Assist unit is refused while the non-Assist
     * one remains available — an Assist unit is left out of the attacker's initial skirmish
     * match-ups entirely.
     */
    @Test
    void pairSkirmishRefusesAnAssistUnitWhileANonAssistUnitRemainsAvailable() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_QUEEN, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitHasAssist(ATTACKER_QUEEN, RuleId.KEY_BG_080), refused.rejection());
    }

    /** {@code RuleId.KEY_BG_080}: the non-Assist unit remains pairable, leaving the Assist one excluded. */
    @Test
    void pairSkirmishAcceptsTheNonAssistUnitLeavingTheAssistUnitExcluded() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SkirmishPaired(ORDER, ATTACKER_UNIT, DEFENDER_UNIT)), decided.events());
    }

    /**
     * {@code RuleId.KEY_BG_100}: both of the attacker's own units ({@code ATTACKER_QUEEN}/{@code
     * ATTACKER_DEFILER}) are printed Assist units — one of them may still become the battle's own
     * sole front-line unit.
     */
    @Test
    void pairSkirmishAllowsOneAssistUnitAsFrontLineWhenTheWholeSideHasAssist() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .unit(ATTACKER_DEFILER, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_QUEEN, DEFENDER_UNIT));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SkirmishPaired(ORDER, ATTACKER_QUEEN, DEFENDER_UNIT)), decided.events());
    }

    /**
     * {@code RuleId.KEY_BG_100}: once the wholly-Assist attacker has already fielded {@code
     * ATTACKER_QUEEN} as his own one exception front-liner, his other Assist unit ({@code
     * ATTACKER_DEFILER}) stays ineligible — even though a second defender unit ({@code
     * DEFENDER_UNIT_2}) is available to pair it against. "That battle then has only one skirmish."
     */
    @Test
    void pairSkirmishRefusesASecondAssistUnitOnceTheAllAssistSideHasFieldedItsOne() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_QUEEN, DEFENDER_UNIT)))
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .unit(ATTACKER_DEFILER, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_DEFILER, DEFENDER_UNIT_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitHasAssist(ATTACKER_DEFILER, RuleId.KEY_BG_080), refused.rejection());
    }

    /**
     * {@code RuleId.CBT_BG_050}/{@code RuleId.KEY_BG_100}: the attacker's whole side has Assist
     * (front-line-eligible count 1); the defender has two ordinary units (eligible count 2) —
     * {@code arrangementComplete} is satisfied the moment exactly one skirmish exists ({@code
     * min(1, 2)}), matching {@code KEY-BG-100}'s own "that battle then has only one skirmish."
     * {@code RuleId.KEY_BG_090}: once confirmed, BOTH sides have a unit left over needing support —
     * the attacker's own remaining Assist unit, and the defender's own second, ordinary one —
     * finally making {@code CBT-BG-100}'s "normally only one side has any" genuinely not the case.
     */
    @Test
    void confirmArrangementAcceptsOneSkirmishWhenTheAttackerIsWhollyAssistLeavingBothSidesWithSupportCandidates() {
        Skirmish onlySkirmish = new Skirmish(ATTACKER_QUEEN, DEFENDER_UNIT);
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.singleton(onlySkirmish))
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .unit(ATTACKER_DEFILER, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmArrangement(ATTACKER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BattleStepAdvanced(BattleStep.ASSIGN_SUPPORT),
                        new Event.BattleSideAwaited(ORDER, BattleSide.ATTACKER)),
                decided.events());

        Frame.BattleFrame confirmedFrame = new Frame.BattleFrame(BattleStep.ASSIGN_SUPPORT, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                .withAwaiting(Optional.of(BattleSide.ATTACKER))
                .withSkirmishes(TreePVector.singleton(onlySkirmish));
        assertEquals(List.of(ATTACKER_DEFILER), BattleQuery.unassignedSupportCandidates(state, confirmedFrame, ATTACKER));
        assertEquals(
                List.of(DEFENDER_UNIT_2), BattleQuery.unassignedSupportCandidates(state, confirmedFrame, DEFENDER));
    }

    /**
     * {@code RuleId.CBT_BG_050}/{@code RuleId.KEY_BG_100}: the same all-Assist attacker as above, but
     * with no skirmish formed yet — refused, since a wholly-Assist side still owes its own one
     * exception front-liner before the arrangement can be maximal.
     */
    @Test
    void confirmArrangementRefusesBeforeTheAllAssistSideHasFieldedItsOneExceptionFrontLiner() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .unit(ATTACKER_DEFILER, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmArrangement(ATTACKER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ArrangementIncomplete(RuleId.CBT_BG_050), refused.rejection());
    }

    /**
     * {@code RuleId.BTL_BG_290}'s own Assist exception ({@code RuleId.KEY_BG_100}, M9.6): both
     * front-line units survive a zero-attack skirmish, but the defender's own sole survivor ({@code
     * DEFENDER_QUEEN}) is a printed Assist unit, legally fielded as front-line under {@code
     * KEY-BG-100} since it's the defender's only unit — the attacker is victorious after all, and
     * the DEFENDER, not the attacker, owes the mandatory full retreat.
     */
    @Test
    void resolvingTheLastSkirmishClassifiesAttackerWinsByDefenderAssistAndAwaitsTheDefendersRetreat() {
        Catalog testCatalog = withExtraCards(ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_QUEEN, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .player(player(DEFENDER, Faction.OVERMIND, List.of(), List.of()))
                .planet(PLANET, 2)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.singleton(skirmish)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_QUEEN, PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0,
                                new Event.SkirmishCardsRevealed.SideResult(
                                        ZERO_ATTACK_ATTACKER_CARD, Optional.empty(), false, true, 0, 5),
                                new Event.SkirmishCardsRevealed.SideResult(
                                        ZERO_ATTACK_DEFENDER_CARD, Optional.empty(), false, true, 0, 5)),
                        new Event.SkirmishResolved(ORDER, 0),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS),
                        new Event.BattleOutcomeDetermined(ORDER, BattleOutcome.ATTACKER_WINS_BY_DEFENDER_ASSIST),
                        new Event.RetreatPending(ORDER, BattleSide.DEFENDER, 1)),
                decided.events());
    }

    // -- Real-data Assist coverage the old play-area-technology model could never reach
    // (docs/plans/gap-fix-assist-printed-unit-property-plan.md's Step 4 "New" section) --

    /**
     * The real-play scenario {@code KEY-BG-100}'s exception exists for: the defender's contested
     * area holds nothing but a printed Assist unit ({@code DEFENDER_QUEEN}) — no synthetic grant
     * needed to reach it, unlike under the old play-area-technology model. The attacker's ordinary
     * unit may still pair against it, since a defender with no non-Assist unit at all still owes
     * exactly one front-liner.
     */
    @Test
    void pairSkirmishAcceptsTheDefendersOnlyQueenAsHisSoleFrontLiner() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_QUEEN, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_UNIT, DEFENDER_QUEEN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SkirmishPaired(ORDER, ATTACKER_UNIT, DEFENDER_QUEEN)), decided.events());
    }

    /**
     * {@code RuleId.BTL_BG_290}'s Assist exception again, but against a different race's printed
     * Assist unit ({@code DEFENDER_SCIENCE_VESSEL}, Terran) than {@link
     * #resolvingTheLastSkirmishClassifiesAttackerWinsByDefenderAssistAndAwaitsTheDefendersRetreat}'s
     * Queen — proving the outcome is keyed off {@code UnitDef.assist} generically, not one
     * hand-picked unit type.
     */
    @Test
    void attackerWinsByDefenderAssistAgainstANonQueenAssistUnitToo() {
        Catalog testCatalog = withExtraCards(ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_SCIENCE_VESSEL, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.singleton(skirmish)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_SCIENCE_VESSEL, PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                BattleOutcome.ATTACKER_WINS_BY_DEFENDER_ASSIST,
                decided.events().stream()
                        .filter(Event.BattleOutcomeDetermined.class::isInstance)
                        .map(Event.BattleOutcomeDetermined.class::cast)
                        .findFirst().orElseThrow().outcome());
    }

    // -- CBT-BG-120/BTL-BG-070: Command.PlaceStandardCard --

    @Test
    void placeStandardCardAcceptsAValidHandCard() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.singleton(ZERG_STANDARD_1), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_STANDARD_1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.StandardCardPlaced(ORDER, ATTACKER, BattleSide.ATTACKER, 0, ZERG_STANDARD_1, false)),
                decided.events());
    }

    @Test
    void placeStandardCardAcceptsATechnologyCardWhoseOutcomeJoinsTheCombatDeckAsStandard() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.singleton(CHITINOUS_PLATING_STANDARD_CARD), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, CHITINOUS_PLATING_STANDARD_CARD));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.StandardCardPlaced(
                        ORDER, ATTACKER, BattleSide.ATTACKER, 0, CHITINOUS_PLATING_STANDARD_CARD, false)),
                decided.events());
    }

    @Test
    void placeStandardCardRefusesWhenSubmittedByTheNonAwaitedSide() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.singleton(TERRAN_STANDARD_1))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(DEFENDER, ORDER, 0, TERRAN_STANDARD_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.BTL_BG_070), refused.rejection());
    }

    @Test
    void placeStandardCardRefusesOutsideStepSix() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_STANDARD_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongBattleStep(BattleStep.ASSIGN_SUPPORT, RuleId.BTL_BG_070), refused.rejection());
    }

    @Test
    void placeStandardCardRefusesACardNotInHand() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_STANDARD_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.CardNotInHand(ZERG_STANDARD_1, RuleId.BTL_BG_070), refused.rejection());
    }

    @Test
    void placeStandardCardRefusesANonStandardCard() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.singleton(ZERG_REINFORCEMENT_1), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_REINFORCEMENT_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.CardNotStandardCard(ZERG_REINFORCEMENT_1, RuleId.CBT_BG_120), refused.rejection());
    }

    @Test
    void placeStandardCardRefusesASkirmishThatAlreadyHasAStandardCard() {
        Skirmish alreadyPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(alreadyPlaced),
                        HashTreePSet.singleton(ZERG_STANDARD_2), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_STANDARD_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishAlreadyHasStandardCard(0, RuleId.CBT_BG_120), refused.rejection());
    }

    @Test
    void placeStandardCardRefusesAnOutOfRangeSkirmishIndex() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.empty(),
                        HashTreePSet.singleton(ZERG_STANDARD_1), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_STANDARD_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishIndexOutOfRange(0, RuleId.CBT_BG_120), refused.rejection());
    }

    // -- CBT-BG-130/BTL-BG-080: Command.PlaceReinforcementCard --

    @Test
    void placeReinforcementCardAcceptsAValidHandCardAlongsideAHandPlacedStandard() {
        Skirmish standardPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(standardPlaced),
                        HashTreePSet.singleton(ZERG_REINFORCEMENT_1), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceReinforcementCard(ATTACKER, ORDER, 0, ZERG_REINFORCEMENT_1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.ReinforcementCardPlaced(ORDER, ATTACKER, BattleSide.ATTACKER, 0, ZERG_REINFORCEMENT_1, false)),
                decided.events());
    }

    @Test
    void placeReinforcementCardAcceptsATechnologyCardWhoseOutcomeJoinsTheCombatDeckAsReinforcement() {
        Skirmish standardPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(standardPlaced),
                        HashTreePSet.singleton(IMPROVED_CARAPACE_REINFORCEMENT_CARD), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceReinforcementCard(
                ATTACKER, ORDER, 0, IMPROVED_CARAPACE_REINFORCEMENT_CARD));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.ReinforcementCardPlaced(
                        ORDER, ATTACKER, BattleSide.ATTACKER, 0, IMPROVED_CARAPACE_REINFORCEMENT_CARD, false)),
                decided.events());
    }

    @Test
    void placeReinforcementCardRefusesACardNotInHand() {
        Skirmish standardPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(standardPlaced),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceReinforcementCard(ATTACKER, ORDER, 0, ZERG_REINFORCEMENT_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.CardNotInHand(ZERG_REINFORCEMENT_1, RuleId.BTL_BG_070), refused.rejection());
    }

    @Test
    void placeReinforcementCardRefusesANonReinforcementCard() {
        Skirmish standardPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(standardPlaced),
                        HashTreePSet.singleton(ZERG_STANDARD_2), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceReinforcementCard(ATTACKER, ORDER, 0, ZERG_STANDARD_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.CardNotReinforcementCard(ZERG_STANDARD_2, RuleId.CBT_BG_130), refused.rejection());
    }

    @Test
    void placeReinforcementCardRefusesWhenTheSkirmishHasNoStandardCardYet() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.singleton(ZERG_REINFORCEMENT_1), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceReinforcementCard(ATTACKER, ORDER, 0, ZERG_REINFORCEMENT_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishStandardCardMissing(0, RuleId.CBT_BG_130), refused.rejection());
    }

    @Test
    void placeReinforcementCardRefusesWhenTheStandardCardWasPlayedFromTheDeck() {
        Skirmish deckPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), true),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(deckPlaced),
                        HashTreePSet.singleton(ZERG_REINFORCEMENT_1), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceReinforcementCard(ATTACKER, ORDER, 0, ZERG_REINFORCEMENT_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishStandardCardFromDeck(0, RuleId.BTL_BG_080), refused.rejection());
    }

    @Test
    void placeReinforcementCardRefusesWhenTheSkirmishAlreadyHasAReinforcement() {
        Skirmish bothPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(ZERG_REINFORCEMENT_1), false),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(bothPlaced),
                        HashTreePSet.singleton(ZERG_REINFORCEMENT_2), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceReinforcementCard(ATTACKER, ORDER, 0, ZERG_REINFORCEMENT_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishAlreadyHasReinforcementCard(0, RuleId.CBT_BG_130), refused.rejection());
    }

    // -- BTL-BG-080/BTL-BG-120: Command.PlaceCombatCardFromDeck --

    @Test
    void placeCombatCardFromDeckPlaysTheTopStandardCard() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .player(player(ATTACKER, Faction.OVERMIND, HashTreePSet.empty(), List.of(ZERG_STANDARD_1, ZERG_STANDARD_2)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceCombatCardFromDeck(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardPlacedFromDeck placed =
                assertInstanceOf(Event.CombatCardPlacedFromDeck.class, decided.events().get(0));
        assertEquals(ATTACKER, placed.player());
        assertEquals(BattleSide.ATTACKER, placed.side());
        assertEquals(0, placed.skirmishIndex());
        assertEquals(ZERG_STANDARD_1, placed.standardCard());
        assertEquals(List.of(ZERG_STANDARD_2), placed.combatCardDrawPile());
        assertEquals(HashTreePSet.empty(), placed.discardPile());
        assertEquals(state.rng(), placed.rng(), "no reshuffle needed, so rng is unchanged");
    }

    @Test
    void placeCombatCardFromDeckRefusesASkirmishThatAlreadyHasAStandardCard() {
        Skirmish alreadyPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), true),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(alreadyPlaced),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .player(player(ATTACKER, Faction.OVERMIND, HashTreePSet.empty(), List.of(ZERG_STANDARD_2)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceCombatCardFromDeck(ATTACKER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishAlreadyHasStandardCard(0, RuleId.BTL_BG_080), refused.rejection());
    }

    @Test
    void placeCombatCardFromDeckRefusesAnOutOfRangeSkirmishIndex() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty())
                .player(player(ATTACKER, Faction.OVERMIND, HashTreePSet.empty(), List.of(ZERG_STANDARD_1)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceCombatCardFromDeck(ATTACKER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishIndexOutOfRange(0, RuleId.BTL_BG_080), refused.rejection());
    }

    /**
     * {@code RuleId.BTL_BG_120}: the deck's top two cards are both reinforcements, discarded in a
     * row until the third, a standard card, is drawn — the singleton cascade, folded into one
     * event with no per-iteration event of its own.
     */
    @Test
    void placeCombatCardFromDeckCascadesPastReinforcementsUntilAStandardCardIsDrawn() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .player(player(
                        ATTACKER, Faction.OVERMIND, HashTreePSet.empty(),
                        List.of(ZERG_REINFORCEMENT_1, ZERG_REINFORCEMENT_2, ZERG_STANDARD_1)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceCombatCardFromDeck(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardPlacedFromDeck placed =
                assertInstanceOf(Event.CombatCardPlacedFromDeck.class, decided.events().get(0));
        assertEquals(ZERG_STANDARD_1, placed.standardCard());
        assertEquals(List.of(), placed.combatCardDrawPile());
        assertEquals(HashTreePSet.from(List.of(ZERG_REINFORCEMENT_1, ZERG_REINFORCEMENT_2)), placed.discardPile());
    }

    /**
     * {@code RuleId.RCH_BG_080} combined with {@code RuleId.BTL_BG_120}: the cascade's own draw
     * pile runs out mid-cascade (after discarding one reinforcement), so the discard pile — which
     * by then already holds that reinforcement — is reshuffled into a fresh draw pile and the
     * cascade continues from there.
     */
    @Test
    void placeCombatCardFromDeckReshufflesWhenThePileRunsOutMidCascade() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .player(new Player(
                        ATTACKER, Faction.OVERMIND, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                        HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                        TreePVector.singleton(ZERG_REINFORCEMENT_1), HashTreePSet.empty(),
                        HashTreePSet.singleton(ZERG_STANDARD_1), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceCombatCardFromDeck(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardPlacedFromDeck placed =
                assertInstanceOf(Event.CombatCardPlacedFromDeck.class, decided.events().get(0));
        assertEquals(ZERG_STANDARD_1, placed.standardCard(), "the only standard card available is eventually drawn");
        Set<CardId> accounted = new HashSet<>(placed.combatCardDrawPile());
        accounted.addAll(placed.discardPile());
        assertEquals(
                Set.of(ZERG_REINFORCEMENT_1), accounted,
                "the reinforcement discarded along the way is accounted for, wherever the reshuffle left it");
        assertNotEquals(state.rng(), placed.rng(), "the reshuffle consumed randomness");
    }

    /**
     * {@code RuleId.RCH_BG_080} gap-fix: the attacker's whole reachable pool (draw pile + discard
     * pile combined) contains only reinforcement cards, so no standard card can ever be found —
     * refused up front instead of reshuffling the same cards forever.
     */
    @Test
    void placeCombatCardFromDeckRefusesWhenNoStandardCardIsReachableAtAll() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_REINFORCEMENT_1), List.of(ZERG_REINFORCEMENT_2)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceCombatCardFromDeck(ATTACKER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoStandardCombatCardRemaining(RuleId.RCH_BG_080), refused.rejection());
    }

    // -- BTL-BG-070: Command.UnplaceCombatCard --

    @Test
    void unplaceCombatCardReturnsAHandPlacedStandardCard() {
        Skirmish standardPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(standardPlaced),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UnplaceCombatCard(ATTACKER, ORDER, 0, CombatCardSlot.STANDARD));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.CombatCardUnplaced(
                        ORDER, ATTACKER, BattleSide.ATTACKER, 0, CombatCardSlot.STANDARD, ZERG_STANDARD_1)),
                decided.events());
    }

    @Test
    void unplaceCombatCardReturnsAHandPlacedReinforcementCard() {
        Skirmish bothPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(ZERG_REINFORCEMENT_1), false),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(bothPlaced),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UnplaceCombatCard(ATTACKER, ORDER, 0, CombatCardSlot.REINFORCEMENT));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.CombatCardUnplaced(
                        ORDER, ATTACKER, BattleSide.ATTACKER, 0, CombatCardSlot.REINFORCEMENT,
                        ZERG_REINFORCEMENT_1)),
                decided.events());
    }

    @Test
    void unplaceCombatCardRefusesAnEmptySlot() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UnplaceCombatCard(ATTACKER, ORDER, 0, CombatCardSlot.STANDARD));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.CombatCardSlotEmpty(0, CombatCardSlot.STANDARD, RuleId.BTL_BG_070),
                refused.rejection());
    }

    private static Skirmish withDeckPlayedAttackerCard(boolean faceUp) {
        return new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), true, faceUp),
                Skirmish.CardPlacement.empty());
    }

    /** {@code RuleId.BTL_BG_080}: nobody has seen the card, so it goes back to the deck, not to the hand. */
    @Test
    void unplaceCombatCardReturnsAnUnseenDeckPlayedCardToTheDeck() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(withDeckPlayedAttackerCard(false)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UnplaceCombatCard(ATTACKER, ORDER, 0, CombatCardSlot.STANDARD));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.CombatCardReturnedToDeck(ORDER, ATTACKER, BattleSide.ATTACKER, 0, ZERG_STANDARD_1)),
                decided.events());
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120}: taking the card back and playing from
     * the deck again gives the same card, so a player can't dig through his deck this way.
     */
    @Test
    void playingFromTheDeckAgainAfterTakingTheCardBackGivesTheSameCard() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .player(player(ATTACKER, Faction.OVERMIND, HashTreePSet.empty(),
                        List.of(ZERG_REINFORCEMENT_1, ZERG_STANDARD_1, ZERG_STANDARD_2)))
                .build();
        Command fromDeck = new Command.PlaceCombatCardFromDeck(ATTACKER, ORDER, 0);
        Command takeBack = new Command.UnplaceCombatCard(ATTACKER, ORDER, 0, CombatCardSlot.STANDARD);

        GameState placed = decideAndApply(state, fromDeck);
        GameState takenBack = decideAndApply(placed, takeBack);

        Player player = takenBack.players().get(ATTACKER);
        assertEquals(List.of(ZERG_STANDARD_1, ZERG_STANDARD_2), player.combatCardDrawPile());
        assertEquals(HashTreePSet.singleton(ZERG_REINFORCEMENT_1), player.discardPile());
        assertTrue(player.hand().isEmpty());
        assertEquals(placed, decideAndApply(takenBack, fromDeck));
    }

    /**
     * {@code RuleId.BTL_BG_080}: a reinforcement card whose standard card was taken back can't join
     * a card from the deck. Before, it stayed in the skirmish and counted in the battle.
     */
    @Test
    void playingFromTheDeckReturnsAReinforcementLeftBehindToTheHand() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .player(player(ATTACKER, Faction.OVERMIND,
                        HashTreePSet.<CardId>empty().plus(ZERG_STANDARD_1).plus(ZERG_REINFORCEMENT_1),
                        List.of(ZERG_STANDARD_2)))
                .build();
        for (Command command : List.of(
                new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_STANDARD_1),
                new Command.PlaceReinforcementCard(ATTACKER, ORDER, 0, ZERG_REINFORCEMENT_1),
                new Command.UnplaceCombatCard(ATTACKER, ORDER, 0, CombatCardSlot.STANDARD),
                new Command.PlaceCombatCardFromDeck(ATTACKER, ORDER, 0))) {
            state = decideAndApply(state, command);
        }

        Skirmish skirmish = ((Frame.BattleFrame) state.flow().stack().get(0)).skirmishes().get(0);
        assertEquals(Optional.of(ZERG_STANDARD_2), skirmish.attackerCards().standard());
        assertEquals(Optional.empty(), skirmish.attackerCards().reinforcement());
        assertEquals(HashTreePSet.<CardId>empty().plus(ZERG_STANDARD_1).plus(ZERG_REINFORCEMENT_1),
                state.players().get(ATTACKER).hand());
    }

    private static GameState decideAndApply(GameState state, Command command) {
        DecideOutcome.Decided decided =
                assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command));
        return Applier.applyAll(state, decided.events());
    }

    /** {@code RuleId.BTL_BG_080}: a card played face-up is known to both players, so it stays. */
    @Test
    void unplaceCombatCardRefusesADeckPlayedCardThatLiesFaceUp() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(withDeckPlayedAttackerCard(true)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UnplaceCombatCard(ATTACKER, ORDER, 0, CombatCardSlot.STANDARD));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.CannotUnplaceCardPlayedFromDeck(0, RuleId.BTL_BG_080), refused.rejection());
    }

    /** {@code RuleId.KEY_BW_260}: the card goes back to the deck it was drawn from. */
    @Test
    void unplaceCombatCardReturnsAMindControlledUnitsCardToTheOriginalOwnersDeck() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.DEFENDER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, SCOURGE_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .player(player(ATTACKER, Faction.OVERMIND, HashTreePSet.empty(), List.of(ZERG_STANDARD_1)))
                .player(player(DEFENDER, Faction.RAYNOR, HashTreePSet.empty(), List.of(TERRAN_STANDARD_1)))
                .mindControlledUnit(SCOURGE_UNIT, PLANET, 0, DEFENDER)
                .build();

        GameState placed = decideAndApply(state, new Command.PlaceCombatCardFromDeck(DEFENDER, ORDER, 0));
        GameState takenBack = decideAndApply(
                placed, new Command.UnplaceCombatCard(DEFENDER, ORDER, 0, CombatCardSlot.STANDARD));

        assertEquals(state, takenBack);
    }

    // -- BTL-BG-070/CBT-BG-120: Command.ConfirmCardPlacement --

    @Test
    void confirmCardPlacementByTheAttackerWithACompletePlacementHandsAwaitingToTheDefender() {
        Skirmish standardPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(standardPlaced),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmCardPlacement(ATTACKER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)), decided.events());
    }

    @Test
    void confirmCardPlacementRefusesAnIncompletePlacement() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmCardPlacement(ATTACKER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.CardPlacementIncomplete(RuleId.CBT_BG_120), refused.rejection());
    }

    @Test
    void confirmCardPlacementRefusesTheSideNotCurrentlyAwaited() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.ATTACKER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmCardPlacement(DEFENDER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.BTL_BG_070), refused.rejection());
    }

    /**
     * {@code RuleId.BTL_BG_070}/{@code RuleId.CBT_BG_120}: the defender's own confirmation, right
     * after the attacker's, closes Step 6 and opens {@code BattleStep.RESOLVE_SKIRMISHES} — real as
     * of M8.5, so this no longer short-circuits the battle itself (mirrors {@code
     * decideConfirmSupport}'s own M8.4 change exactly). See {@code
     * resolveSkirmishRevealsCardsDestroysBothMatchedFrontLinesAndClosesTheOnlyRemainingSkirmish}
     * below for where the short-circuit fires now.
     */
    @Test
    void confirmCardPlacementByTheDefenderClosesStepSixAndOpensStepSevenWithNoTrailingTail() {
        Skirmish bothPlaced = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.DEFENDER), TreePVector.singleton(bothPlaced),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmCardPlacement(DEFENDER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BattleStepAdvanced(BattleStep.RESOLVE_SKIRMISHES)), decided.events());
    }

    /**
     * {@code RuleId.MOB_BG_060}/{@code RuleId.BTL_BG_070}/{@code RuleId.CBT_BG_120}: the defender
     * had zero units in the contested area to begin with (an undefended area entered under
     * {@code MOB-BG-060}), so {@code frame.skirmishes()} is genuinely empty — this no longer needs
     * its own special case in {@code decideConfirmCardPlacement} (M8.6-era code special-cased it to
     * call {@code closeBattle} directly); {@code Decider}'s own auto-transition loop's {@code
     * BattleDecider.autoTransition} arm concludes the battle uniformly, the same as it would after
     * any genuinely last skirmish resolves ({@code BattleQuery.unresolvedSkirmishIndices} is
     * vacuously empty over an empty {@code skirmishes()} list). Step 9 classifies {@code
     * BattleOutcome.ATTACKER_WINS} (the attacker's one surviving unit, the defender none), owing no
     * retreat (one unit is well within Pridewater's own area-0 limit of four), so the battle
     * concludes immediately in this same {@code decide} call — including the Zerg attacker's own
     * unconditional {@code BTL-BG-340} Healing draw. A second, untouched Defender order keeps this
     * from being the very last order of the Execution Phase, the same test-scoping precedent {@code
     * resolveSkirmishRevealsCardsDestroysBothMatchedFrontLinesAndClosesTheOnlyRemainingSkirmish}
     * establishes.
     */
    @Test
    void confirmCardPlacementByTheDefenderOverAGenuinelyEmptySkirmishListClosesTheBattleWithNoRetreat() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.DEFENDER), TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_1), List.of()))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmCardPlacement(DEFENDER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_SKIRMISHES),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS),
                        new Event.BattleOutcomeDetermined(ORDER, BattleOutcome.ATTACKER_WINS),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_1), TreePVector.empty(),
                                HashTreePSet.empty(), state.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * {@code RuleId.MOD_BW_130}'s static clause, exercised through {@link #requiredRetreatCount}'s
     * own {@code ATTACKER_WINS} branch: Pridewater area 0's printed limit is 4; five of the
     * attacker's own units already occupy it (one a printed Assist unit, {@code ZERG_QUEEN}) —
     * ordinarily one unit over the limit would owe a retreat, but the attacker owns an Assist
     * module, so the Queen doesn't count and the battle concludes with no retreat owed at all,
     * mirroring {@link #confirmCardPlacementByTheDefenderOverAGenuinelyEmptySkirmishListClosesTheBattleWithNoRetreat}'s
     * own shape exactly.
     */
    @Test
    void requiredRetreatCountDiscountsAResidentAssistUnitWhenTheModuleIsOwned() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        Player attackerWithAssistModule = new Player(
                ATTACKER, Faction.OVERMIND, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1),
                HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.ASSIST, 1),
                TreePVector.from(List.of(ZERG_STANDARD_1)), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.DEFENDER), TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty())
                .broodWar(true)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 2), PLANET, 0)
                .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 3), PLANET, 0)
                .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_QUEEN, 0), PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .player(attackerWithAssistModule)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmCardPlacement(DEFENDER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.BattleOutcomeDetermined(ORDER, BattleOutcome.ATTACKER_WINS), decided.events().get(3));
        assertTrue(decided.events().stream().noneMatch(
                        event -> event instanceof Event.RetreatPending || event instanceof Event.UnitDestroyed),
                "no retreat/destruction is owed once the resident Queen is discounted: " + decided.events());
    }

    // -- BTL-BG-130: Command.ResolveSkirmish --

    @Test
    void resolveSkirmishRefusesOutsideStepSeven() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongBattleStep(BattleStep.ESTABLISH_SKIRMISHES, RuleId.BTL_BG_130),
                refused.rejection());
    }

    @Test
    void resolveSkirmishRefusesWhenSubmittedByTheDefender() {
        GameState state = resolveSkirmishesState(
                        TreePVector.singleton(new Skirmish(
                                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false))),
                        Optional.empty())
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(DEFENDER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.BTL_BG_130), refused.rejection());
    }

    @Test
    void resolveSkirmishRefusesWhileAnotherSkirmishIsMidResolution() {
        Skirmish s0 = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish s1 = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(s0, s1)),
                        Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                .withAwaitingTargetChoice(HashTreePSet.singleton(BattleSide.DEFENDER))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishResolutionPending(0, RuleId.BTL_BG_130), refused.rejection());
    }

    @Test
    void resolveSkirmishRefusesAnOutOfRangeIndex() {
        GameState state = resolveSkirmishesState(TreePVector.empty(), Optional.empty()).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishIndexOutOfRange(0, RuleId.BTL_BG_130), refused.rejection());
    }

    @Test
    void resolveSkirmishRefusesAnAlreadyResolvedIndex() {
        Skirmish resolved = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(), Skirmish.CardPlacement.empty(),
                Skirmish.CardPlacement.empty());
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolved), Optional.empty()).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishAlreadyResolved(0, RuleId.BTL_BG_130), refused.rejection());
    }

    /**
     * {@code RuleId.BTL_BG_130}/{@code RuleId.BTL_BG_150}/{@code RuleId.BTL_BG_160}/{@code
     * RuleId.BTL_BG_170}/{@code RuleId.BTL_BG_190}/{@code RuleId.BTL_BG_200}/{@code
     * RuleId.BTL_BG_230}, {@code RuleId.GVF_BG_030}: the matched pairing (Zergling vs. Marine, both ground, each side's own card matching its own
     * front-line unit) reveals both sides' major values and destroys both front-line units for
     * real; being the only skirmish, resolving it also closes the battle out (M8.6): Step 8
     * auto-skips, Step 9 classifies {@code BattleOutcome.MUTUAL_DESTRUCTION} (both sides' own
     * survivor count in the contested area is now zero), owing no retreat, and the Zerg attacker's
     * {@code BTL-BG-340} Healing draw fires before the frame pops (the Terran defender gets none).
     * The draw's own reshuffle-eligible pool already includes {@code ZERG_STANDARD_1} — this
     * skirmish's own just-finalized standard card, discarded by the very same {@code
     * Event.SkirmishResolved} this decide call already appended, not yet folded into {@code
     * state.players()} — so the healing draw's {@code discardPile} field reflects it too.
     * Both sides keep a base in the planet's other area — real combat destroys both front-line
     * units here, and either side losing its only unit with no base left would trigger {@code
     * RuleId.WIN_BG_080}'s separate Elimination Victory cascade, which this test isn't about. A
     * second, untouched Defender order keeps this from being the very last order of the Execution
     * Phase — {@code Decider.decide}'s own top-level dispatcher would otherwise cascade a trivial
     * Regrouping Phase straight through to the next Planning Phase, which this test also isn't
     * about — so the tail is a plain {@code Event.ExecutionTurnAdvanced} hand-off instead.
     */
    @Test
    void resolveSkirmishRevealsCardsDestroysBothMatchedFrontLinesAndClosesTheOnlyRemainingSkirmish() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 1)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_1, Optional.empty(), false, true, 4, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_1, Optional.empty(), false, true, 6, 4);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(ATTACKER_UNIT, 4, 4)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, hit(DEFENDER_UNIT, 6, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.DEFENDER),
                        new Event.SkirmishResolved(ORDER, 0),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS),
                        new Event.BattleOutcomeDetermined(ORDER, BattleOutcome.MUTUAL_DESTRUCTION),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_2), TreePVector.empty(),
                                HashTreePSet.singleton(ZERG_STANDARD_1), state.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * (M11.1, Flawless Defense Plan): same pairing as {@link
     * #resolveSkirmishRevealsCardsDestroysBothMatchedFrontLinesAndClosesTheOnlyRemainingSkirmish}
     * (ZERG_STANDARD_1's printed 4/5 vs. TERRAN_STANDARD_1's printed 6/4, an unmodified mutual
     * destruction) — but here the attacker's own {@code Frame.BattleFrame.battleWideBonus} carries
     * {@code Ability.GrantsBattleWideBonus(0, 2)}, so his final health becomes 7: the defender's
     * attack (6) no longer meets it, and the attacker's front line survives while the defender's
     * own (4 health, met by the attacker's unmodified 4 attack) is still destroyed —
     * {@code BattleOutcome.ATTACKER_WINS} instead of {@code MUTUAL_DESTRUCTION}, proving the
     * whole-battle grant actually reaches {@code ValuePipeline.compute} via {@code
     * BattleDecider.playAreaAbilitiesFor}.
     */
    @Test
    void resolveSkirmishAppliesFlawlessDefensePlansWholeBattleHealthBonusToTheGrantedSideOnly() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 1)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.singleton(skirmish))
                                .withBattleWideBonus(HashTreePMap.singleton(
                                        BattleSide.ATTACKER, new Ability.GrantsBattleWideBonus(0, 2))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_1, Optional.empty(), false, true, 4, 7);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_1, Optional.empty(), false, true, 6, 4);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(ATTACKER_UNIT, 4, 4)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.SkirmishResolved(ORDER, 0),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS),
                        new Event.BattleOutcomeDetermined(ORDER, BattleOutcome.ATTACKER_WINS),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_2), TreePVector.empty(),
                                HashTreePSet.singleton(ZERG_STANDARD_1), state.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * {@code RuleId.BTL_BG_270}: the defender's Marine (major 5/5, {@code TERRAN_STANDARD_3})
     * out-toughs the attacker's Zergling (major 4/5, {@code ZERG_STANDARD_1}) — the defender's
     * attack (5) still meets the attacker's health (5) and destroys the Zergling, but the
     * attacker's attack (4) falls one short of the Marine's health (5), so the Marine survives.
     * Step 9 therefore classifies {@code BattleOutcome.DEFENDER_WINS_BY_SURVIVAL}: the attacker
     * has zero survivors in the contested area, so {@link #requiredRetreatCount} owes no retreat
     * either way, and the battle closes out in this same {@code decide} call exactly like the
     * {@code MUTUAL_DESTRUCTION} case above — including the Zerg attacker's own unconditional
     * {@code BTL-BG-340} Healing draw (a loser still heals).
     */
    @Test
    void resolveSkirmishDestroysOnlyTheAttackersFrontLineAndClosesOutADefenderSurvivalWin() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_3), Optional.empty(), false));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 1)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_1, Optional.empty(), false, true, 4, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_3, Optional.empty(), false, true, 5, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, hit(DEFENDER_UNIT, 5, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.DEFENDER),
                        new Event.SkirmishResolved(ORDER, 0),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS),
                        new Event.BattleOutcomeDetermined(ORDER, BattleOutcome.DEFENDER_WINS_BY_SURVIVAL),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_2), TreePVector.empty(),
                                HashTreePSet.singleton(ZERG_STANDARD_1), state.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * {@code RuleId.SPO_BG_040}/{@code RuleId.SPO_BG_080}: the same pairing {@link
     * #resolveSkirmishDestroysOnlyTheAttackersFrontLineAndClosesOutADefenderSurvivalWin} uses
     * (ZERG_STANDARD_1's printed 4 attack, one short of TERRAN_STANDARD_3's 5 health) — but here
     * the attacker's own triggering Mobilize order is special, so its +1 final-attack bonus
     * applies to the attacker's own side only: his final attack becomes 5, now sufficient to
     * destroy the Marine too, while the defender's own final attack (5) stays exactly as printed.
     */
    @Test
    void resolveSkirmishAppliesTheSpecialMobilizeOrdersPlusOneAttackToTheAttackerOnly() {
        OrderId specialOrder = new OrderId(ATTACKER, OrderType.MOBILIZE, true, 0);
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_3), Optional.empty(), false));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, specialOrder, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.singleton(skirmish)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(specialOrder)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 1)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(specialOrder, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, specialOrder, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_1, Optional.empty(), false, true, 5, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_3, Optional.empty(), false, true, 5, 5);
        assertEquals(
                new Event.SkirmishCardsRevealed(specialOrder, 0, attackerRevealed, defenderRevealed),
                decided.events().get(0));
    }

    /**
     * {@code RuleId.BTL_BG_130}: resolving one of two still-unresolved skirmishes leaves the
     * battle open — no Step 8/9 close-out, no order return — since {@code
     * engine.query.BattleQuery.unresolvedSkirmishIndices} still names the other one.
     */
    @Test
    void resolveSkirmishLeavesTheBattleOpenWhenAnotherSkirmishIsStillUnresolved() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                6, decided.events().size(),
                "reveal + two destroys + two SplashTriggerCredited + SkirmishResolved, no close-out tail");
        assertInstanceOf(Event.SkirmishResolved.class, decided.events().get(decided.events().size() - 1));
        assertTrue(
                decided.events().stream().noneMatch(e -> e instanceof Event.BattleOutcomeDetermined),
                "a second skirmish is still unresolved");
    }

    /**
     * {@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_060}: the Guardian (flying, can target ground
     * but not flying) can't reach the Wraith front-line (also flying), but can reach the Marine
     * supporting it — the Marine's own {@code CBT-BG-080} support value counts toward the
     * defender's own final attack too, since the Marine can target flying (the Guardian's own
     * type). Sufficient strength plus a reachable supporting unit, but no reachable front line,
     * leaves the defender awaiting {@code Command.ChooseSkirmishTarget} rather than destroying
     * anything outright.
     */
    @Test
    void resolveSkirmishAwaitsATargetChoiceWhenTheFrontLineCanOnlyReachASupportingUnit() {
        Skirmish skirmish = new Skirmish(
                GUARDIAN_UNIT, WRAITH_UNIT, HashTreePSet.singleton(DEFENDER_UNIT),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_GUARDIAN), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(GUARDIAN_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                // A base each, so losing the battle doesn't eliminate anyone.
                .planet(OTHER_PLANET, 2)
                .base(new BaseId(ATTACKER, 0), OTHER_PLANET, 0)
                .base(new BaseId(DEFENDER, 0), OTHER_PLANET, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed = new Event.SkirmishCardsRevealed.SideResult(
                ZERG_STANDARD_GUARDIAN, Optional.empty(), false, true, 8, 7);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_1, Optional.empty(), false, false, 3, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.SkirmishTargetChoiceAwaited(ORDER, 0, HashTreePSet.singleton(BattleSide.DEFENDER))),
                decided.events());
    }

    // -- M9.2: BTL-BG-160 terms (2)/(3), KEY-BG-110/070, BTL-BG-180 --

    /**
     * {@code RuleId.KEY_BG_110} (M9.2): {@code ZERG_STANDARD_GUARDIAN}'s own front-line-conditional
     * Gain ("if your front-line unit is an Ultralisk, gain +1 health") fires here — an Ultralisk
     * front line, unlike {@link #resolveSkirmishAwaitsATargetChoiceWhenTheFrontLineCanOnlyReachASupportingUnit}'s
     * Guardian front line, where the same card's ability stays silent even though both match its
     * printed icons ({@code RuleId.BTL_BG_180}'s icon-match gate is satisfied either way — the
     * ability's own narrower condition is what actually decides it). Only the reveal event is
     * asserted; the destruction/outcome cascade this skirmish's lopsided values would trigger isn't
     * what this test is about.
     */
    @Test
    void resolveSkirmishAppliesTheStandardCardsOwnFrontLineConditionalGainWhenItMatches() {
        Skirmish skirmish = new Skirmish(
                ULTRALISK_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_GUARDIAN), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ULTRALISK_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 1)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed = new Event.SkirmishCardsRevealed.SideResult(
                ZERG_STANDARD_GUARDIAN, Optional.empty(), false, true, 8, 8);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.empty(), false, false, 2, 5);
        assertEquals(
                new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                decided.events().get(0));
    }

    /**
     * {@code RuleId.BTL_BG_160} term (3) (M9.2): once {@code TERRAN_REINFORCEMENT_1} is eligible
     * ({@code RuleId.BTL_BG_090} — its own printed icons name the Wraith directly), its {@code
     * Ability.Gain(0, 1)} adds to the defender's final health on top of {@code TERRAN_STANDARD_1}'s
     * own minor values (the Wraith doesn't match that card's icons). Only the reveal event is
     * asserted, same reasoning as above.
     */
    @Test
    void resolveSkirmishAppliesAnEligibleReinforcementsGain() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(TERRAN_REINFORCEMENT_1), false));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 1)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed = new Event.SkirmishCardsRevealed.SideResult(
                ZERG_STANDARD_1, Optional.empty(), false, true, 4, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.of(TERRAN_REINFORCEMENT_1), true, false, 2, 6);
        assertEquals(
                new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                decided.events().get(0));
    }

    /**
     * GitHub issue #15: {@code ResolveSkirmish} must value a Technology-card-origin standard/
     * reinforcement pair (real {@code catalog.cards()} entries typed {@code CardDef.TechnologyCard},
     * never {@code CardDef.CombatCard}) exactly like printed Combat cards — proving {@code
     * engine.query.CombatCardQuery} is wired into skirmish resolution, not just placement legality.
     */
    @Test
    void resolveSkirmishValuesATechnologyOriginStandardAndReinforcementPairLikePrintedCombatCards() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(
                        Optional.of(CHITINOUS_PLATING_STANDARD_CARD), Optional.of(IMPROVED_CARAPACE_REINFORCEMENT_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed = new Event.SkirmishCardsRevealed.SideResult(
                CHITINOUS_PLATING_STANDARD_CARD, Optional.of(IMPROVED_CARAPACE_REINFORCEMENT_CARD), true, false, 4, 6);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.empty(), false, true, 6, 4);
        assertEquals(
                new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                decided.events().get(0));
    }

    /**
     * {@code RuleId.KEY_BG_070} **vs.** (M9.2): a real Zerg Combat 5 card's "if your front-line
     * unit is a Hydralisk, gain +1 attack vs. a flying unit" — both halves of the condition must
     * hold, so a ground opponent leaves the bonus silent even with a matching front line.
     */
    @Test
    void resolveSkirmishAppliesTheVsConditionOnlyAgainstAMatchingOpposingType() {
        CardId zergHydraliskVsFlying = CATALOG.factionCardPool().get(Faction.OVERMIND).get(4);
        UnitId hydraliskUnit = new UnitId(ATTACKER, CatalogFixtures.ZERG_HYDRALISK, 0);
        Skirmish skirmish = new Skirmish(
                hydraliskUnit, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(zergHydraliskVsFlying), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(hydraliskUnit, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 1)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed revealed = (Event.SkirmishCardsRevealed) decided.events().get(0);
        assertEquals(5, revealed.attacker().finalAttack(),
                "TERRAN_MARINE is GROUND — the Hydralisk-vs-flying condition must not fire (major attack 5, no bonus)");
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.6/D3: the real Metabolic Boost card's
     * corrected condition ({@code GainCondition.HasSufficientStrength}, {@code RuleId.BTL_BG_200}) —
     * the baseline {@code ATTACKER_UNIT}/{@code DEFENDER_UNIT} pairing already has the attacker's
     * final attack (4) equal to the defender's unboosted final health (4), so "sufficient strength"
     * holds and the +2 health bonus applies on top of the Zergling's own major health (5 → 7).
     * {@code finalAttack} stays 4 — Metabolic Boost only ever adds health, never attack.
     */
    @Test
    void metabolicBoostGrantsHealthWhenTheZerglingHasSufficientStrengthToDestroyTheOpposingGroundUnit() {
        CardId metabolicBoost = techCardNamed(Faction.OVERMIND, "Metabolic Boost");
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Player attacker =
                playerWithPlayAreaTech(ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(metabolicBoost));
        GameState state = resolveSkirmishesStateWithAttacker(attacker, TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed revealed = (Event.SkirmishCardsRevealed) decided.events().get(0);
        assertEquals(4, revealed.attacker().finalAttack(), "Metabolic Boost never adds attack, only health");
        assertEquals(7, revealed.attacker().finalHealth(),
                "attack 4 >= the Marine's own final health 4 — sufficient strength, so +2 applies on top of 5");
        assertEquals(4, revealed.defender().finalHealth());
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.6/D3: the defender's own Bunker
     * reinforcement (a real card, {@code KEY-BG-070}-unrelated) pushes his final health from 4 to 7
     * — now higher than the attacker's own final attack (4), so "sufficient strength" no longer
     * holds and Metabolic Boost's own +2 health bonus must NOT apply. This is the case that would
     * silently pass if {@code GainCondition.HasSufficientStrength} were evaluated against the
     * defender's <em>pre</em>-bonus base health (4, same as {@link
     * #metabolicBoostGrantsHealthWhenTheZerglingHasSufficientStrengthToDestroyTheOpposingGroundUnit}'s)
     * instead of his real, fully-resolved one — proving {@link
     * engine.reduce.decider.SkirmishResolutionDecider#revealEvent} really does compute the defender
     * first and thread his true final health into the attacker's own {@code ValuePipeline#compute}.
     */
    @Test
    void metabolicBoostWithholdsHealthWhenTheDefendersOwnReinforcementRaisesHisRealFinalHealthAboveTheAttack() {
        CardId metabolicBoost = techCardNamed(Faction.OVERMIND, "Metabolic Boost");
        CardId bunker = techCardNamed(Faction.RAYNOR, "Bunker");
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(bunker), false));
        Player attacker =
                playerWithPlayAreaTech(ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(metabolicBoost));
        GameState state = resolveSkirmishesStateWithAttacker(attacker, TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed revealed = (Event.SkirmishCardsRevealed) decided.events().get(0);
        assertEquals(4, revealed.attacker().finalAttack());
        assertEquals(7, revealed.defender().finalHealth(), "Bunker's own +3 gated on ownBaseInArea, real catalog data");
        assertEquals(5, revealed.attacker().finalHealth(),
                "attack 4 < the defender's real final health 7 — no longer sufficient, so no +2 bonus");
    }

    // -- M9.3: KEY-BG-050/060 Cancel, BTL-BG-210/220 timing and ordering, Scourge, Spawn Broodling --

    /**
     * {@code RuleId.KEY_BG_050} (Hallucination's own shape): the attacker's reinforcement carries
     * {@code Ability.Cancel(STANDARD)}, always eligible ({@code UnitIconSet.any()}). Canceling a
     * {@code CombatCardSlot.STANDARD} slot forces a replacement — {@code decideResolveSkirmish}
     * pauses right there, before any reveal or value computation.
     */
    @Test
    void resolveSkirmishCancelsTheOpponentsStandardCardAndAwaitsAReplacement() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(CANCEL_STANDARD_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(CANCEL_STANDARD_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.CombatCardCanceled(
                                ORDER, 0, BattleSide.DEFENDER, CombatCardSlot.STANDARD, TERRAN_STANDARD_1),
                        new Event.CancelReplacementAwaited(ORDER, 0, HashTreePSet.singleton(BattleSide.DEFENDER))),
                decided.events());
    }

    /**
     * {@code RuleId.KEY_BG_050} (EMP Shockwave's own shape): canceling a {@code
     * CombatCardSlot.REINFORCEMENT} slot never forces a replacement (a reinforcement is always
     * optional) — resolution continues straight through in the same {@code decide} call, and the
     * canceled reinforcement's own bonus never applies.
     */
    @Test
    void resolveSkirmishCancelsTheOpponentsReinforcementCardWithoutPausing() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(CANCEL_REINFORCEMENT_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(TERRAN_REINFORCEMENT_1), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(CANCEL_REINFORCEMENT_REINFORCEMENT);
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                new Event.CombatCardCanceled(
                        ORDER, 0, BattleSide.DEFENDER, CombatCardSlot.REINFORCEMENT, TERRAN_REINFORCEMENT_1),
                decided.events().get(0));
        Event.SkirmishCardsRevealed revealed = assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(1));
        assertEquals(Optional.empty(), revealed.defender().reinforcement(), "the canceled card is gone from the reveal");
        assertEquals(5, revealed.defender().finalHealth(), "the canceled reinforcement's own +1 health never applied");
    }

    /**
     * {@code RuleId.KEY_BG_060}/{@code RuleId.BTL_BG_220}: the attacker's own Cancel resolves before
     * the defender's — here, the attacker's reinforcement cancels the defender's own reinforcement
     * slot, which is exactly where the defender's own (would-be) Cancel-bearing card sits. That card
     * never gets the chance to fire: only one card is ever canceled, and the attacker's standard
     * card survives untouched.
     */
    @Test
    void attackersCancelResolvesBeforeDefendersOwnAndCanPreemptIt() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(CANCEL_REINFORCEMENT_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(CANCEL_STANDARD_CARD), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(CANCEL_REINFORCEMENT_REINFORCEMENT, CANCEL_STANDARD_REINFORCEMENT);
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                new Event.CombatCardCanceled(
                        ORDER, 0, BattleSide.DEFENDER, CombatCardSlot.REINFORCEMENT, CANCEL_STANDARD_CARD),
                decided.events().get(0));
        assertEquals(
                1, decided.events().stream().filter(e -> e instanceof Event.CombatCardCanceled).count(),
                "the defender's own Cancel-bearing card was itself canceled before it could fire");
        assertTrue(
                decided.events().stream().noneMatch(e -> e instanceof Event.CancelReplacementAwaited),
                "only a reinforcement was canceled — no replacement is ever owed");
    }

    /**
     * {@code RuleId.KEY_BG_050}: once every side owing a Cancel replacement has replaced (here, just
     * the defender), Step 7 resolution of the paused skirmish continues in this same {@code decide}
     * call — {@code Command.PlaceStandardCard} reused outside its ordinary Step 6 context.
     */
    @Test
    void placeStandardCardFulfillsAPendingCancelReplacementAndContinuesResolution() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, HashTreePSet.singleton(TERRAN_STANDARD_3), List.of()))
                .planet(PLANET, 2)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.from(List.of(resolvingThis, stillOpen)))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingCancelReplacement(HashTreePSet.singleton(BattleSide.DEFENDER)))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.PlaceStandardCard(DEFENDER, ORDER, 0, TERRAN_STANDARD_3));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_1, Optional.empty(), false, true, 4, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_3, Optional.empty(), false, true, 5, 5);
        assertEquals(
                List.of(
                        new Event.StandardCardPlaced(ORDER, DEFENDER, BattleSide.DEFENDER, 0, TERRAN_STANDARD_3, false),
                        new Event.CancelReplacementFulfilled(ORDER, 0, BattleSide.DEFENDER),
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, hit(DEFENDER_UNIT, 5, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.DEFENDER),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    /**
     * Same fixture and outcome as {@link #placeStandardCardFulfillsAPendingCancelReplacementAndContinuesResolution},
     * replaced from the deck instead of hand ({@code Command.PlaceCombatCardFromDeck}).
     */
    @Test
    void placeCombatCardFromDeckFulfillsAPendingCancelReplacementAndContinuesResolution() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(TERRAN_STANDARD_3), List.of()))
                .planet(PLANET, 2)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.from(List.of(resolvingThis, stillOpen)))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingCancelReplacement(HashTreePSet.singleton(BattleSide.DEFENDER)))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.PlaceCombatCardFromDeck(DEFENDER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                new Event.CombatCardPlacedFromDeck(
                        ORDER, DEFENDER, BattleSide.DEFENDER, 0, TERRAN_STANDARD_3, TreePVector.empty(),
                        HashTreePSet.empty(), state.rng(), false),
                decided.events().get(0));
        assertEquals(new Event.CancelReplacementFulfilled(ORDER, 0, BattleSide.DEFENDER), decided.events().get(1));
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(2));
    }

    @Test
    void placeStandardCardRefusesWhenNoCancelReplacementIsPending() {
        GameState state = resolveSkirmishesState(
                        TreePVector.singleton(new Skirmish(
                                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false))),
                        Optional.empty())
                .player(player(DEFENDER, Faction.RAYNOR, HashTreePSet.singleton(TERRAN_STANDARD_3), List.of()))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.PlaceStandardCard(DEFENDER, ORDER, 0, TERRAN_STANDARD_3));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoCancelReplacementPending(RuleId.BTL_BG_070), refused.rejection());
    }

    @Test
    void placeStandardCardRefusesTheSideNotAwaitingReplacement() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(), Skirmish.CardPlacement.empty(),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, HashTreePSet.singleton(ZERG_STANDARD_2), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.singleton(skirmish))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingCancelReplacement(HashTreePSet.singleton(BattleSide.DEFENDER)))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_STANDARD_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotAwaitingCancelReplacement(ATTACKER, RuleId.BTL_BG_070), refused.rejection());
    }

    @Test
    void resolveSkirmishRefusesWhileAnotherSkirmishOwesACancelReplacement() {
        Skirmish pending = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        Skirmish other = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.from(List.of(pending, other)))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingCancelReplacement(HashTreePSet.singleton(BattleSide.DEFENDER)))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishResolutionPending(0, RuleId.BTL_BG_130), refused.rejection());
    }

    @Test
    void resolveSkirmishRefusesWhileAnotherSkirmishOwesAnEndOfDestroyUnitsChoice() {
        Skirmish pending = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish other = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.from(List.of(pending, other)))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingAbilityChoice(Optional.of(new PendingBattleDecision.AbilityPause(
                                                PendingBattleDecision.AbilityPause.Kind.SPAWN_BROODLING, BattleSide.ATTACKER, 0))))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishResolutionPending(0, RuleId.BTL_BG_130), refused.rejection());
    }

    /**
     * {@code RuleId.BTL_BG_210} (Scourge): a front-line Scourge that survives ordinary combat
     * destroys itself at the end of the Destroy Units step — and, since the opposing front line (a
     * Wraith) is flying, destroys it too. That never triggers splash damage ({@code RuleId.KEY_BG_150}).
     */
    @Test
    void scourgeSelfDestructsAndDestroysAFlyingOpposingFrontLineWhenItSurvivesCombat() {
        Skirmish resolvingThis = new Skirmish(
                SCOURGE_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_SCOURGE_STANDARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(SCOURGE_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_SCOURGE_STANDARD, Optional.empty(), false, true, 0, 8);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_1, Optional.empty(), false, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(ATTACKER, SCOURGE_UNIT, cardEffect(ATTACKER, 12)),
                        new Event.UnitDestroyed(DEFENDER, WRAITH_UNIT, cardEffect(ATTACKER, 12)),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    /**
     * {@code RuleId.KEY_BG_290} (Terran Combat 17/18): the attacker's reinforcement moves one
     * worker from his Worker Pool to his Unavailable Pool, once at the end of the Destroy Units
     * step, independent of whether either front-line unit was destroyed.
     */
    @Test
    void movesWorkerToUnavailablePoolWhenAWorkerIsAvailable() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(MOVES_WORKER_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(MOVES_WORKER_REINFORCEMENT);
        Player attacker = playerWithWorkerPool(ATTACKER, Faction.OVERMIND, new WorkerPool(1, 0, HashTreePMap.empty()));
        GameState state = resolveSkirmishesStateWithAttacker(attacker, TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.WorkerMovedToUnavailablePool(ATTACKER, ORDER, 0)));
    }

    /**
     * {@code RuleId.KEY_BG_290}: the card's own "if able" clause — no worker currently available
     * means the ability is a no-op, and no {@link Event.WorkerMovedToUnavailablePool} is emitted.
     */
    @Test
    void movesWorkerToUnavailablePoolIsANoOpWhenNoWorkerIsAvailable() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(MOVES_WORKER_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(MOVES_WORKER_REINFORCEMENT);
        Player attacker = playerWithWorkerPool(ATTACKER, Faction.OVERMIND, new WorkerPool(0, 1, HashTreePMap.empty()));
        GameState state = resolveSkirmishesStateWithAttacker(attacker, TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().noneMatch(Event.WorkerMovedToUnavailablePool.class::isInstance));
    }

    /**
     * {@code RuleId.BTL_BG_210} (Spawn Broodling): both front lines die to ordinary combat, but the
     * defender's own supporting Marine survives — Spawn Broodling's own trigger doesn't depend on
     * whether the attacker's front line survived (unlike Scourge), so it still fires and finds that
     * Marine as its one eligible candidate, pausing for {@code Command.ChooseEndOfDestroyUnitsCasualty}.
     */
    @Test
    void spawnBroodlingAwaitsAForcedCasualtyChoiceWhenAnEligibleTargetSurvives() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(DEFENDER_UNIT_2),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(SPAWN_BROODLING_TEST_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(SPAWN_BROODLING_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(new BaseId(ATTACKER, 0), PLANET, 1)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed revealed = assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(ATTACKER_UNIT, 4, 4)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, hit(DEFENDER_UNIT, 7, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.DEFENDER),
                        new Event.EndOfDestroyUnitsCasualtyAwaited(ORDER, 0, BattleSide.ATTACKER, 0)),
                decided.events().subList(1, decided.events().size()));
        assertEquals(4, revealed.attacker().finalAttack(), "the reveal itself is untouched by the later pause");
    }

    /**
     * {@code RuleId.HERO_BW_070}: heroes are immune to Spawn Broodling's forced-casualty trigger.
     * Same fixture as {@link #spawnBroodlingAwaitsAForcedCasualtyChoiceWhenAnEligibleTargetSurvives}
     * except the one surviving, otherwise-eligible defender unit is a hero (minted via {@code
     * .heroUnit(...)}) rather than an ordinary unit — with no other eligible candidate left, the
     * trigger fizzles silently: no {@code Event.EndOfDestroyUnitsCasualtyAwaited} pause anywhere in
     * the cascade (which, with no pause to stop it and no other open skirmish, runs on to the
     * battle's own conclusion — beside the point of what this test checks, so asserted by absence
     * rather than an exact list, mirroring {@code forcedDestroyDoesNotTriggerWhenTheOpponentHasNoUnitsInTheContestedArea}'s
     * own "no eligible candidates" assertion shape).
     */
    @Test
    void spawnBroodlingDoesNotTriggerWhenTheOnlyEligibleTargetIsAHero() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(DEFENDER_UNIT_2),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(SPAWN_BROODLING_TEST_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(SPAWN_BROODLING_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .heroUnit(DEFENDER_UNIT_2, PLANET, 0, new LeadershipCardId(Faction.RAYNOR, Stage.I, 0))
                .base(new BaseId(ATTACKER, 0), PLANET, 1)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertTrue(decided.events().stream().noneMatch(Event.EndOfDestroyUnitsCasualtyAwaited.class::isInstance));
    }

    /**
     * The paused skirmish's own card placement is still exactly what {@code Command.ResolveSkirmish}
     * revealed it to — {@code Event.SkirmishResolved} only ever clears it once every end-of-Destroy-
     * Units ability has finished, which hasn't happened yet — so {@code endOfDestroyUnitsAbilities}
     * can re-derive {@code Ability.SpawnBroodling} the same way it did the first time. {@code
     * ATTACKER_UNIT}/{@code DEFENDER_UNIT} (the skirmish's own front line) are deliberately absent
     * from {@code state.units()}: ordinary combat already destroyed both before this pause began.
     */
    private static GameState pendingSpawnBroodlingChoiceState() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(DEFENDER_UNIT_2),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(SPAWN_BROODLING_TEST_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 2), HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 2), PLANET, 0)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.from(List.of(resolvingThis, stillOpen)))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingAbilityChoice(Optional.of(new PendingBattleDecision.AbilityPause(
                                                PendingBattleDecision.AbilityPause.Kind.SPAWN_BROODLING, BattleSide.ATTACKER, 0))))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();
    }

    @Test
    void chooseEndOfDestroyUnitsCasualtyDestroysTheChosenUnitAndFinalizes() {
        GameState state = pendingSpawnBroodlingChoiceState();
        Catalog testCatalog = withExtraCards(SPAWN_BROODLING_REINFORCEMENT);

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.ChooseEndOfDestroyUnitsCasualty(DEFENDER, ORDER, 0, DEFENDER_UNIT_2));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT_2, cardEffect(ATTACKER, 9003)),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    @Test
    void chooseEndOfDestroyUnitsCasualtyRefusesWhenNoChoiceIsPending() {
        GameState state = resolveSkirmishesState(
                        TreePVector.singleton(new Skirmish(
                                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false))),
                        Optional.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseEndOfDestroyUnitsCasualty(DEFENDER, ORDER, 0, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoEndOfDestroyUnitsChoicePending(RuleId.BTL_BG_210), refused.rejection());
    }

    @Test
    void chooseEndOfDestroyUnitsCasualtyRefusesATargetOutsideTheCandidateSet() {
        GameState state = pendingSpawnBroodlingChoiceState();
        Catalog testCatalog = withExtraCards(SPAWN_BROODLING_REINFORCEMENT);

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.ChooseEndOfDestroyUnitsCasualty(DEFENDER, ORDER, 0, ATTACKER_UNIT_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotAnEligibleCasualty(ATTACKER_UNIT_2, RuleId.BTL_BG_210), refused.rejection());
    }

    // -- GVF-BG-040: Command.ChooseSkirmishTarget --

    /**
     * The fixture {@code chooseSkirmishTarget*} tests share: the same Guardian-vs-Wraith-plus-
     * Marine skirmish {@link #resolveSkirmishAwaitsATargetChoiceWhenTheFrontLineCanOnlyReachASupportingUnit}
     * builds, but already mid-resolution — {@code Frame.BattleFrame.pending}'s own {@code
     * awaitingTargetChoice} pre-set as
     * if {@code Command.ResolveSkirmish} had already run. The defender keeps a base in the
     * planet's other area so losing every unit he has in the contested one doesn't also trigger
     * {@code RuleId.WIN_BG_080}'s separate Elimination Victory cascade. A second, untouched
     * Defender order keeps this from being the very last order of the Execution Phase — {@code
     * Decider.decide}'s own top-level dispatcher would otherwise cascade a trivial Regrouping Phase
     * straight through to the next Planning Phase, which the accept-path test below isn't about.
     */
    private static GameState pendingTargetChoiceState() {
        Skirmish skirmish = withRevealedValues(new Skirmish(
                GUARDIAN_UNIT, WRAITH_UNIT, HashTreePSet.singleton(DEFENDER_UNIT),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_GUARDIAN), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false)), 10, 6, 3, 5);
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        return resolveSkirmishesState(
                        TreePVector.singleton(skirmish),
                        Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                .withAwaitingTargetChoice(HashTreePSet.singleton(BattleSide.DEFENDER))))
                .unit(GUARDIAN_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .build();
    }

    /**
     * The defender's only candidate (the Marine) is destroyed, closing the skirmish and — being
     * the only one — the battle itself (M8.6). Real combat leaves the Guardian (attacker) and the
     * Wraith (defender) both standing, so Step 9 classifies {@code BattleOutcome.BOTH_SURVIVE} —
     * the attack failed and the attacker's lone surviving Guardian owes a full mandatory retreat
     * ({@code BTL-BG-290}). This fixture's planet has a real catalog area 2 that neither player
     * ever touches, so it stays friendly-or-empty for the attacker — a legal retreat destination
     * exists, and the battle stays open awaiting {@code Command.Retreat} rather than falling into
     * {@code BTL-BG-310}'s "no eligible area" forced-destruction cascade. Once the attacker
     * retreats the Guardian there, the battle closes: the Zerg attacker's {@code BTL-BG-340}
     * Healing draw fires (its own reshuffle-eligible pool already including {@code
     * ZERG_STANDARD_GUARDIAN} — this skirmish's own just-finalized standard card, already folded
     * into the discard pile by {@code Applier.applyAll} between the two {@code decide} calls
     * below), and the frame pops.
     */
    @Test
    void chooseSkirmishTargetDestroysTheChosenCandidateAndAwaitsTheAttackersMandatoryRetreat() {
        GameState state = pendingTargetChoiceState();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseSkirmishTarget(DEFENDER, ORDER, 0, DEFENDER_UNIT));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hitInsteadOf(WRAITH_UNIT, GUARDIAN_UNIT, 10, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.SkirmishResolved(ORDER, 0),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS),
                        new Event.BattleOutcomeDetermined(ORDER, BattleOutcome.BOTH_SURVIVE),
                        new Event.RetreatPending(ORDER, BattleSide.ATTACKER, 1)),
                decided.events());

        GameState afterChoice = Applier.applyAll(state, decided.events());
        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, afterChoice.flow().stack().get(0));
        assertEquals(
                Optional.of(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1)), battleFrame.pendingRetreat());

        DecideOutcome retreatOutcome = Decider.decide(
                afterChoice, CATALOG,
                new Command.Retreat(ATTACKER, ORDER, List.of(GUARDIAN_UNIT), Optional.empty(), 2));

        DecideOutcome.Decided retreatDecided = assertInstanceOf(DecideOutcome.Decided.class, retreatOutcome);
        assertEquals(
                List.of(
                        new Event.UnitMoved(GUARDIAN_UNIT, PLANET, 2),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_2), TreePVector.empty(),
                                HashTreePSet.singleton(ZERG_STANDARD_GUARDIAN), afterChoice.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                retreatDecided.events());
    }

    @Test
    void chooseSkirmishTargetRefusesWhenNoChoiceIsPending() {
        GameState state = resolveSkirmishesState(
                        TreePVector.singleton(new Skirmish(
                                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false))),
                        Optional.empty())
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseSkirmishTarget(DEFENDER, ORDER, 0, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoSkirmishTargetChoicePending(RuleId.GVF_BG_040), refused.rejection());
    }

    @Test
    void chooseSkirmishTargetRefusesAPlayerWithNoRoleInThisBattle() {
        GameState state = pendingTargetChoiceState();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseSkirmishTarget(THIRD_PARTY, ORDER, 0, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotABattleParticipant(THIRD_PARTY, RuleId.GVF_BG_040), refused.rejection());
    }

    @Test
    void chooseSkirmishTargetRefusesTheSideNotAwaited() {
        GameState state = pendingTargetChoiceState();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseSkirmishTarget(ATTACKER, ORDER, 0, GUARDIAN_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotAwaitingTargetChoice(ATTACKER, RuleId.GVF_BG_040), refused.rejection());
    }

    @Test
    void chooseSkirmishTargetRefusesATargetOutsideTheCandidateSet() {
        GameState state = pendingTargetChoiceState();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseSkirmishTarget(DEFENDER, ORDER, 0, WRAITH_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotAValidTarget(WRAITH_UNIT, RuleId.GVF_BG_040), refused.rejection());
    }

    // -- BTL-BG-300/BTL-BG-310: Command.Retreat (M8.6, Step 9) --

    /**
     * A generic two-player state with an already-open {@code Frame.BattleFrame} at {@code
     * BattleStep.RESOLVE_RETREATS}, {@code pendingRetreat} pre-set as if {@code
     * Event.RetreatPending} had already fired. The attacker's own Combat deck carries one real
     * catalog card so a Zerg-attacker fixture can always fold {@code BTL-BG-340}'s Healing draw
     * without crashing on an empty pile. Callers add whichever {@code .unit(...)}/{@code
     * .order(...)}/{@code .route(...)}/{@code .transport(...)} placements the test needs — {@code
     * ORDER} itself is not pre-added: a caller that wants the battle to actually close (reaching
     * {@code ExecutionDecider.returnOrderAndAdvance}'s own order-return tail) must add it last,
     * after any other order sharing {@code PLANET}'s stack ({@code RuleId.EXEC_BG_010}'s "always
     * resolve/return the top of stack" invariant — {@code ExecutionApplier.removeOrderToken} pops
     * blindly by position, not by id).
     */
    private static GameStateBuilder retreatState(PendingBattleDecision.Retreat pendingRetreat) {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 3)
                .planet(OTHER_PLANET, 3)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_RETREATS, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withPending(Optional.of(pendingRetreat)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    /**
     * {@code RuleId.BTL_BG_250}/{@code RuleId.BTL_BG_290}/{@code RuleId.BTL_BG_300}/{@code
     * RuleId.BTL_BG_320}: the sole retreating unit moves to a friendly-or-empty area of the same
     * planet, the Zerg attacker's {@code BTL-BG-340} Healing draw fires, and the battle closes —
     * a second, untouched Defender order (and a base of his own elsewhere on the planet, so his
     * own order stays reachable rather than obstructed, {@code RuleId.EXEC_BG_070}) keeps this
     * from being the very last order of the Execution Phase.
     */
    @Test
    void retreatAcceptsAFullRetreatIntoAFriendlyEmptyAreaOnTheSamePlanet() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = retreatState(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 2));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitMoved(ATTACKER_UNIT, PLANET, 2),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_2), TreePVector.empty(),
                                HashTreePSet.empty(), state.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * {@code RuleId.BTL_BG_300}/{@code RuleId.BTL_BG_310}: a route connecting the active planet to
     * {@code OTHER_PLANET}, with the attacker's own transport on it, lets the retreat land there
     * instead — reusing {@code ConstructionQuery.routeConnectsToPlanet}/{@code
     * hasOwnTransportOnRoute}/{@code otherEndOfRoute} exactly as {@code Command.TransportUnit}'s
     * own cross-planet move already does.
     */
    @Test
    void retreatAcceptsACrossPlanetDestinationViaAFriendlyTransport() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = retreatState(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .route(ROUTE, new RouteEndpoint(PLANET, Side.NORTH), new RouteEndpoint(OTHER_PLANET, Side.WEST))
                .transport(ATTACKER_TRANSPORT, ROUTE)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.of(ROUTE), 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitMoved(ATTACKER_UNIT, OTHER_PLANET, 1), decided.events().get(0));
    }

    /**
     * {@code retreatState}'s Brood War sibling: the contested area is Avernus Station's area 2, so
     * the only other areas on the planet carry {@code UNIT-BW-015} icons — GROUND_ONLY (area 0) and
     * FLYING_ONLY (area 1), and BOTH stay empty so each is a legal destination on its own terms.
     * The Defender's second, untouched order and his base sit on a SECOND planet rather than
     * beside them: an enemy base makes its area enemy-held ({@code ConstructionQuery.isEnemyArea}),
     * which would take one of the two destinations under test off the board for the wrong reason.
     * They keep the battle from being the Execution Phase's very last order, exactly as {@code
     * retreatState}'s own callers arrange.
     */
    private static GameStateBuilder avernusRetreatState(PendingBattleDecision.Retreat pendingRetreat) {
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(avernus, 3)
                .planet(OTHER_PLANET, 3)
                .base(new BaseId(DEFENDER, 0), OTHER_PLANET, 1)
                .order(new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0), OTHER_PLANET)
                .order(ORDER, avernus)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_RETREATS, ORDER, avernus, 2, ATTACKER, DEFENDER)
                                .withPending(Optional.of(pendingRetreat)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    /**
     * {@code RuleId.BTL_BG_310} x {@code RuleId.UNIT_BW_015} (BW4.2): a retreating ground unit
     * cannot occupy Avernus Station's area 1, its one {@code FLYING_ONLY} area — so retreating it
     * there destroys it, exactly as {@code BTL-BG-310}'s other clause already destroys a unit that
     * would exceed the destination's unit limit. The command is NOT refused.
     *
     * <p>This reverses an earlier reading of the same sentence, which refused the command instead.
     * Both halves of {@code BTL-BG-310} — "no eligible retreat area" and "would exceed the
     * destination area's unit limit" — are one rule about which units survive the move, not about
     * which destinations may be named, and the engine already implemented the limit half as a
     * destroy. Keeping the restriction half as a refusal deadlocked real games: see
     * {@link #retreatOfAMixedGroundAndFlyingStackIsAlwaysPossible}.
     */
    @Test
    void retreatingAGroundUnitIntoAFlyingOnlyAreaDestroysIt() {
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        GameState state = avernusRetreatState(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(ATTACKER_UNIT, avernus, 2)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, couldNotLeave(UnitLossCause.Obstacle.AREA_RESTRICTED)), decided.events().get(0));
    }

    /**
     * {@code RuleId.BTL_BG_300}/{@code RuleId.BTL_BG_310} x {@code RuleId.UNIT_BW_015}
     * (rulesEngine#27 deadlock 3): the regression this reading exists to prevent.
     *
     * <p>{@code BTL-BG-300} sends every retreating unit to ONE area. On a Brood War board whose
     * areas carry ground-only/flying-only icons, a mixed stack frequently has no area that admits
     * all of it — here a Zerg Queen (flying) and a Zergling (ground) retreating together from
     * Avernus Station's area 2, whose only other areas are GROUND(4), FLYING(2) and the contested
     * one. Refusing every such destination left the attacker owing a retreat he could not perform,
     * with nothing else legal at {@code RESOLVE_RETREATS} for either seat: the game stopped dead.
     *
     * <p>Both destinations are legal now, and each destroys whichever unit cannot occupy it — the
     * player chooses which half of his stack survives, which is a choice, not a dead end.
     */
    @Test
    void retreatOfAMixedGroundAndFlyingStackIsAlwaysPossible() {
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        UnitId queen = new UnitId(ATTACKER, CatalogFixtures.ZERG_QUEEN, 0);
        UnitId zergling = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = avernusRetreatState(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 2))
                .unit(queen, avernus, 2)
                .unit(zergling, avernus, 2)
                .build();

        // Area 0 is GROUND_ONLY: the Zergling lands, the Queen is destroyed.
        DecideOutcome toGround = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(queen, zergling), Optional.empty(), 0));
        DecideOutcome.Decided ground = assertInstanceOf(DecideOutcome.Decided.class, toGround);
        assertEquals(
                List.of(new Event.UnitDestroyed(ATTACKER, queen, couldNotLeave(UnitLossCause.Obstacle.AREA_RESTRICTED)), new Event.UnitMoved(zergling, avernus, 0)),
                ground.events().subList(0, 2));

        // Area 1 is FLYING_ONLY: the Queen lands, the Zergling is destroyed.
        DecideOutcome toFlying = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(queen, zergling), Optional.empty(), 1));
        DecideOutcome.Decided flying = assertInstanceOf(DecideOutcome.Decided.class, toFlying);
        assertEquals(
                List.of(new Event.UnitMoved(queen, avernus, 1), new Event.UnitDestroyed(ATTACKER, zergling, couldNotLeave(UnitLossCause.Obstacle.AREA_RESTRICTED))),
                flying.events().subList(0, 2));
    }

    /**
     * {@code RuleId.BTL_BG_260} after {@code RuleId.BTL_BG_290}'s Assist exception (ui-browser#98):
     * the attacker made his attack at {@code MOB-BG-090}'s limit-plus-two, five Zerglings in
     * Pridewater's area 0 (printed unit limit 4). Once the defender's Queen retreats, the attacker
     * solely occupies the area and owes the excess-only retreat for his one unit over the limit,
     * instead of the battle closing with the area over its limit for the rest of the game.
     */
    @Test
    void theDefendersAssistRetreatLeavesTheAttackerOwingHisExcessRetreat() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameStateBuilder builder = retreatState(new PendingBattleDecision.Retreat(BattleSide.DEFENDER, 1))
                .unit(DEFENDER_QUEEN, PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET);
        for (int i = 0; i < 5; i++) {
            builder.unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, i), PLANET, 0);
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(DEFENDER, ORDER, List.of(DEFENDER_QUEEN), Optional.empty(), 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitMoved(DEFENDER_QUEEN, PLANET, 1),
                        new Event.RetreatPending(ORDER, BattleSide.ATTACKER, 1)),
                decided.events());
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310}: the fixture above, but every other area
     * the attacker could retreat into is the defender's — his excess Zergling cannot retreat
     * anywhere and is destroyed, and the battle closes within the area's limit.
     */
    @Test
    void theAttackersExcessIsDestroyedWhenHeHasNowhereToRetreatAfterTheDefendersAssistRetreat() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameStateBuilder builder = retreatState(new PendingBattleDecision.Retreat(BattleSide.DEFENDER, 1))
                .unit(DEFENDER_QUEEN, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 2)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET);
        for (int i = 0; i < 5; i++) {
            builder.unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, i), PLANET, 0);
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(DEFENDER, ORDER, List.of(DEFENDER_QUEEN), Optional.empty(), 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitMoved(DEFENDER_QUEEN, PLANET, 1), decided.events().get(0));
        assertEquals(new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, overUnitLimit()), decided.events().get(1));
        assertTrue(decided.events().stream().noneMatch(Event.RetreatPending.class::isInstance));
        assertTrue(decided.events().contains(new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER)));
    }

    /**
     * {@code RuleId.BTL_BG_260}: the attacker's own excess retreat, once the defender's has
     * resolved, closes the battle — it never asks for a further retreat.
     */
    @Test
    void theAttackersExcessRetreatAfterTheDefendersAssistRetreatClosesTheBattle() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameStateBuilder builder = retreatState(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(DEFENDER_QUEEN, PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET);
        for (int i = 0; i < 5; i++) {
            builder.unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, i), PLANET, 0);
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 2));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitMoved(ATTACKER_UNIT, PLANET, 2), decided.events().get(0));
        assertTrue(decided.events().stream().noneMatch(Event.RetreatPending.class::isInstance));
        assertTrue(decided.events().contains(new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER)));
    }

    @Test
    void retreatRefusesOutsideStepNine() {
        GameState state = battleState(BattleStep.RESOLVE_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongBattleStep(BattleStep.RESOLVE_SKIRMISHES, RuleId.BTL_BG_300), refused.rejection());
    }

    @Test
    void retreatRefusesWhenNoRetreatIsPending() {
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 3)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_RETREATS, ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoRetreatPending(RuleId.BTL_BG_300), refused.rejection());
    }

    @Test
    void retreatRefusesThePlayerNotOwedTheRetreat() {
        GameState state = retreatState(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(DEFENDER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.BTL_BG_300), refused.rejection());
    }

    @Test
    void retreatRefusesAUnitCountMismatch() {
        GameState state = retreatState(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT, ATTACKER_UNIT_2), Optional.empty(), 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RetreatUnitCountMismatch(1, 2, RuleId.BTL_BG_300), refused.rejection());
    }

    @Test
    void retreatRefusesADestinationInTheSameArea() {
        GameState state = retreatState(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RetreatDestinationSameArea(RuleId.BTL_BG_300), refused.rejection());
    }

    @Test
    void retreatRefusesAnEnemyDestination() {
        GameState state = retreatState(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 1)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaOccupiedByEnemy(PLANET, 1, RuleId.BTL_BG_300), refused.rejection());
    }

    /**
     * {@code RuleId.BTL_BG_310}: the destination area (limit 3, per {@code CatalogFixtures}'
     * real Pridewater data) already holds two of the attacker's own units, leaving room for only
     * one of the two retreating units named — the first in the list retreats, the second is
     * destroyed instead, in the order the attacker himself named them.
     */
    @Test
    void retreatDestroysUnitsThatExceedTheDestinationsRemainingCapacity() {
        GameState state = retreatState(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 2))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 2), PLANET, 2)
                .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 3), PLANET, 2)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT, ATTACKER_UNIT_2), Optional.empty(), 2));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitMoved(ATTACKER_UNIT, PLANET, 2), decided.events().get(0));
        assertEquals(new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT_2, couldNotLeave(UnitLossCause.Obstacle.AREA_FULL)), decided.events().get(1));
    }

    /**
     * {@code RuleId.MOD_BW_130}'s static clause: the exact fixture above, but one of the two
     * preexisting residents is a printed Assist unit ({@code ZERG_QUEEN}) and the attacker owns an
     * Assist module — {@code ConstructionQuery.effectiveUnitCountInArea} discounts it, so both
     * retreating units fit without either being destroyed.
     */
    @Test
    void retreatDiscountsAResidentAssistUnitWhenTheModuleIsOwned() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(playerWithModuleCounts(ATTACKER, Faction.OVERMIND,
                        HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.ASSIST, 1)))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 3)
                .planet(OTHER_PLANET, 3)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_RETREATS, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withPending(Optional.of(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 2))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 2), PLANET, 2)
                .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_QUEEN, 0), PLANET, 2)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT, ATTACKER_UNIT_2), Optional.empty(), 2));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitMoved(ATTACKER_UNIT, PLANET, 2), decided.events().get(0));
        assertEquals(new Event.UnitMoved(ATTACKER_UNIT_2, PLANET, 2), decided.events().get(1));
    }

    // -- RuleId.INST_BW_050 (BW9.15, Step 9 close-out): Infest Command Center's own
    // Command.UseInfestCommandCenterSwap/DeclineInfestCommandCenterSwap --

    /**
     * Same shape as {@link #retreatState}, but the attacker also owns BW9.15's Infest Command
     * Center ({@code Ability.OffersEndOfBattleInstallationSwap}) — the fixture every test below
     * needing the offer to actually become eligible builds on.
     */
    private static GameStateBuilder retreatStateWithInfestCommandCenter(PendingBattleDecision.Retreat pendingRetreat) {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(playerWithPlayAreaTech(
                        ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2),
                        HashTreePSet.singleton(INFEST_COMMAND_CENTER_CARD)))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 3)
                .planet(OTHER_PLANET, 3)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_RETREATS, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withPending(Optional.of(pendingRetreat)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    /**
     * A generic two-player state with an already-open {@code Frame.BattleFrame} at {@code
     * BattleStep.RESOLVE_RETREATS}, {@code pending} pre-set to an open {@code
     * PendingBattleDecision.InstallationSwapOffer(ATTACKER)} as if {@code
     * Event.InstallationSwapOfferAwaited} had already fired — the fixture every {@code
     * Command.UseInfestCommandCenterSwap}/{@code DeclineInfestCommandCenterSwap} legality test
     * needs, mirroring {@link #retreatState}'s own shape.
     */
    private static GameStateBuilder installationSwapOfferState() {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(playerWithPlayAreaTech(
                        ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2),
                        HashTreePSet.singleton(INFEST_COMMAND_CENTER_CARD)))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 3)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_RETREATS, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withPending(Optional.of(new PendingBattleDecision.InstallationSwapOffer(BattleSide.ATTACKER))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    /**
     * {@code RuleId.INST_BW_050}: once a genuinely owed retreat resolves and leaves the attacker's
     * own Queen behind alongside an opposing Terran base in the contested area, {@code
     * BattleOutcomeDecider#concludeBattle} pauses on the offer instead of finalizing — no healing
     * draw, no {@code Event.BattleConcluded} yet.
     */
    @Test
    void aRetreatThatLeavesTheOwnersQueenAndAnOpposingTerranBaseOffersTheInstallationSwap() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = retreatStateWithInfestCommandCenter(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitMoved(ATTACKER_UNIT, PLANET, 1),
                        new Event.InstallationSwapOfferAwaited(ORDER, BattleSide.ATTACKER)),
                decided.events());
    }

    /**
     * {@code RuleId.INST_BW_050}: a Protoss opposing base never satisfies the printed
     * Terran-race gate — the offer never opens, and the battle closes exactly as it would have
     * without Infest Command Center in play at all.
     */
    @Test
    void aProtossOpposingBaseNeverOffersTheInstallationSwap() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(playerWithPlayAreaTech(
                        ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2),
                        HashTreePSet.singleton(INFEST_COMMAND_CENTER_CARD)))
                .player(player(DEFENDER, Faction.TASSADAR, List.of(), List.of()))
                .planet(PLANET, 3)
                .planet(OTHER_PLANET, 3)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_RETREATS, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withPending(Optional.of(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitMoved(ATTACKER_UNIT, PLANET, 1),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_2), TreePVector.empty(),
                                HashTreePSet.empty(), state.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * {@code RuleId.INST_BW_050}: with no Queen left in the contested area (only the retreating
     * Zergling was ever there), the offer never opens even though a Terran base sits right there.
     */
    @Test
    void noSurvivingQueenNeverOffersTheInstallationSwap() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = retreatStateWithInfestCommandCenter(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitMoved(ATTACKER_UNIT, PLANET, 1),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_2), TreePVector.empty(),
                                HashTreePSet.empty(), state.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * {@code RuleId.UNIT_BG_050}: the attacker already has both physical Infested Command Center
     * tokens on the board elsewhere ({@code InstallationDef.componentCount} 2) — the offer never
     * opens, even with a live Queen and an opposing Terran base right there.
     */
    @Test
    void aThirdInfestedCommandCenterIsRefusedOnComponentLimit() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = retreatStateWithInfestCommandCenter(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .installation(new InstallationId(ATTACKER, CatalogFixtures.INFESTED_COMMAND_CENTER, 0), OTHER_PLANET, 0)
                .installation(new InstallationId(ATTACKER, CatalogFixtures.INFESTED_COMMAND_CENTER, 1), OTHER_PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.Retreat(ATTACKER, ORDER, List.of(ATTACKER_UNIT), Optional.empty(), 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitMoved(ATTACKER_UNIT, PLANET, 1),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_2), TreePVector.empty(),
                                HashTreePSet.empty(), state.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * {@code RuleId.INST_BW_050}: accepting the offer destroys the named opposing base and places
     * a fresh Infested Command Center of the attacker's own — {@code index} 0, his first — before
     * the battle finalizes exactly as it would have without the offer.
     */
    @Test
    void useInfestCommandCenterSwapDestroysTheOpposingBaseAndPlacesAnInstallation() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        BaseId defenderBase = new BaseId(DEFENDER, 0);
        GameState state = installationSwapOfferState()
                .base(defenderBase, PLANET, 0)
                // A second, untouched base elsewhere keeps the defender from being eliminated by
                // this destruction (WinQuery.eliminationVictoryWinner) — irrelevant to the
                // mechanism under test.
                .base(new BaseId(DEFENDER, 1), PLANET, 2)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseInfestCommandCenterSwap(ATTACKER, ORDER, defenderBase));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        InstallationId newInstallation = new InstallationId(ATTACKER, CatalogFixtures.INFESTED_COMMAND_CENTER, 0);
        assertEquals(
                List.of(
                        new Event.BaseDestroyed(DEFENDER, defenderBase),
                        new Event.InstallationSwapUsed(ATTACKER, newInstallation, PLANET, 0),
                        new Event.InstallationSwapOfferResolved(ORDER, BattleSide.ATTACKER),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_2), TreePVector.empty(),
                                HashTreePSet.empty(), state.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * {@code RuleId.INST_BW_050}: declining leaves the opposing base and the attacker's own
     * installation count untouched; the battle still finalizes normally.
     */
    @Test
    void declineInfestCommandCenterSwapLeavesTheBaseUntouchedAndClosesTheBattle() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        BaseId defenderBase = new BaseId(DEFENDER, 0);
        GameState state = installationSwapOfferState()
                .base(defenderBase, PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.DeclineInfestCommandCenterSwap(ATTACKER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.InstallationSwapOfferResolved(ORDER, BattleSide.ATTACKER),
                        new Event.CombatCardsDrawn(
                                ATTACKER, HashTreePSet.singleton(ZERG_STANDARD_2), TreePVector.empty(),
                                HashTreePSet.empty(), state.rng()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
        assertTrue(state.bases().containsKey(defenderBase), "declining never destroys the opposing base");
    }

    @Test
    void useInfestCommandCenterSwapRefusesATargetOutsideTheRecomputedCandidate() {
        BaseId wrongBase = new BaseId(DEFENDER, 1);
        GameState state = installationSwapOfferState()
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseInfestCommandCenterSwap(ATTACKER, ORDER, wrongBase));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.BaseNotAnEligibleInstallationSwapTarget(wrongBase, RuleId.INST_BW_050),
                refused.rejection());
    }

    @Test
    void useInfestCommandCenterSwapRefusesOutsideThePendingOffer() {
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 3)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_RETREATS, ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UseInfestCommandCenterSwap(ATTACKER, ORDER, new BaseId(DEFENDER, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoInstallationSwapOfferPending(RuleId.INST_BW_050), refused.rejection());
    }

    @Test
    void declineInfestCommandCenterSwapRefusesThePlayerNotOwedTheDecision() {
        GameState state = installationSwapOfferState()
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.DeclineInfestCommandCenterSwap(DEFENDER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.INST_BW_050), refused.rejection());
    }

    // -- M9.4: KEY-BG-020/030/040, GVF-BG-020, GVF-BG-060, BTL-BG-160 (Stasis Field) --

    /**
     * {@code RuleId.KEY_BG_020}/{@code RuleId.KEY_BG_030}: the defender's Wraith would ordinarily
     * be destroyed (a Hydralisk can target flying, unlike {@code ATTACKER_UNIT}'s own Zergling) but
     * is cloaked and undetected — {@code Command.ResolveSkirmish} diverts the destruction into a
     * withdrawal pause instead of an ordinary {@code Event.UnitDestroyed}, since a legal
     * friendly-or-empty destination (area 1) exists. {@code RuleId.KEY_BG_220}: the attacker is
     * still credited with a splash trigger ({@code Event.SplashTriggerCredited}) despite the victim
     * never actually being destroyed — cloaking only ever saves the physical unit, not the trigger.
     */
    @Test
    void resolveSkirmishDivertsACloakedUndetectedFrontLineDestructionIntoAWithdrawalPause() {
        Skirmish skirmish = new Skirmish(
                HYDRALISK_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_HYDRALISK), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(GRANTS_CLOAKING_CARD), false));
        Catalog testCatalog = withExtraCards(GRANTS_CLOAKING_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_HYDRALISK, Optional.empty(), false, true, 5, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.of(GRANTS_CLOAKING_CARD), true, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.CloakWithdrawalAwaited(ORDER, 0, BattleSide.DEFENDER, WRAITH_UNIT),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER)),
                decided.events());
    }

    /**
     * {@code RuleId.KEY_BW_250} (BW8.1, {@code docs/plans/bw8-new-combat-keywords-plan.md}): the
     * defender's Lurker withdraws instead of being destroyed with <em>no card in play at all</em> —
     * cloaking here comes purely from {@code UnitDef.abilities}' own printed {@code
     * Ability.GrantsCloaking} entry (Decision D4 reused {@code KEY_BG_020}/{@code KEY_BG_030}'s
     * existing {@code Ability.Innate} vehicle rather than inventing a new one), the same pooling
     * {@link #innateDetectorFromAPrintedUnitTraitCancelsOpposingCloakingWithNoCardInvolved} already
     * proved for Detector. Otherwise identical to {@link
     * #resolveSkirmishDivertsACloakedUndetectedFrontLineDestructionIntoAWithdrawalPause}, minus the
     * {@code GRANTS_CLOAKING_CARD} reinforcement.
     */
    @Test
    void printedCloakingTraitDivertsDestructionIntoAWithdrawalPauseWithNoCardInPlay() {
        UnitId lurker = new UnitId(DEFENDER, CatalogFixtures.ZERG_LURKER, 0);
        Skirmish skirmish = new Skirmish(
                HYDRALISK_UNIT, lurker, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_HYDRALISK), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(lurker, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_HYDRALISK, Optional.empty(), false, true, 5, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.empty(), false, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.CloakWithdrawalAwaited(ORDER, 0, BattleSide.DEFENDER, lurker),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER)),
                decided.events());
    }

    /**
     * {@code RuleId.KEY_BW_280} (BW8.2, {@code docs/plans/bw8-new-combat-keywords-plan.md}), at
     * {@code RuleId.BTL_BW_205}'s own Resolve-Skirmishes timing: the
     * attacker's Infested Terran carries {@code Ability.Sacrifice} directly on its printed catalog
     * entry (no overlay needed — it's a Brood-War-only unit). The defender's final attack (2) is
     * insufficient to destroy the Infested Terran's final health (3) through ordinary combat, and
     * the Infested Terran's own final attack (4) is insufficient against the Vulture's final health
     * (5) either — proving the self-destruct comes from Sacrifice, not {@code GVF-BG-030}. A second,
     * untouched skirmish keeps the attacker from losing his last unit (avoiding {@code
     * RuleId.WIN_BG_090} elimination) and the battle from cascading past Step 7 within this same
     * call, the same "stillOpen" shape {@code
     * scourgeSelfDestructsAndDestroysAFlyingOpposingFrontLineWhenItSurvivesCombat} already uses.
     */
    @Test
    void sacrificeSelfDestructsAPrintedInfestedTerranFrontLineRegardlessOfOpponentsFinalAttack() {
        UnitId infestedTerran = new UnitId(ATTACKER, CatalogFixtures.ZERG_INFESTED_TERRAN, 0);
        UnitId vulture = new UnitId(DEFENDER, CatalogFixtures.TERRAN_VULTURE, 0);
        Skirmish resolvingThis = new Skirmish(
                infestedTerran, vulture, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(infestedTerran, PLANET, 0)
                .unit(vulture, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_1, Optional.empty(), false, false, 4, 3);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_1, Optional.empty(), false, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(ATTACKER, infestedTerran, unitEffect(ATTACKER, new UnitId(ATTACKER, CatalogFixtures.ZERG_INFESTED_TERRAN, 0))),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    /**
     * {@code RuleId.KEY_BW_280}'s own "unless it is unable to attack the opposing front-line unit"
     * carve-out: the Infested Terran (ground-only, {@code canTargetFlying == false}) cannot target
     * the defender's flying Wraith front line, so Sacrifice never triggers — and, since ordinary
     * combat is insufficient on both sides too (defender's final attack 2 &lt; attacker's final
     * health 3; attacker's final attack 4 &lt; defender's final health 5), nothing is destroyed at
     * all.
     */
    @Test
    void sacrificeDoesNotTriggerWhenTheCarrierCannotTargetTheOpposingFrontLine() {
        UnitId infestedTerran = new UnitId(ATTACKER, CatalogFixtures.ZERG_INFESTED_TERRAN, 0);
        Skirmish resolvingThis = new Skirmish(
                infestedTerran, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(infestedTerran, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_1, Optional.empty(), false, false, 4, 3);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_1, Optional.empty(), false, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events(),
                "unable to target the opposing front line: Sacrifice destroys nothing");
    }

    /**
     * {@code RuleId.KEY_BW_280} (Zerg Scourge's own {@code broodWarUnitOverlays()} entry, resolved
     * by {@code engine.query.UnitDefQuery#of}): under a Brood War ruleset the Scourge's own Combat
     * card ({@code ZERG_STANDARD_1}, not the Scourge card itself — {@code Ability.Scourge} is
     * deliberately absent from this skirmish's own cards) still self-destructs at the end of the
     * Destroy Units step, purely off the printed overlay trait, with ordinary combat insufficient
     * on both sides (identical values to {@link
     * #sacrificeSelfDestructsAPrintedInfestedTerranFrontLineRegardlessOfOpponentsFinalAttack}).
     */
    @Test
    void sacrificeFromTheScourgeOverlayTriggersUnderABroodWarRuleset() {
        Skirmish resolvingThis = new Skirmish(
                SCOURGE_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .broodWar(true)
                .unit(SCOURGE_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_1, Optional.empty(), false, false, 4, 3);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_1, Optional.empty(), false, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(ATTACKER, SCOURGE_UNIT, unitEffect(ATTACKER, SCOURGE_UNIT)),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    /**
     * {@code RuleId.KEY_BW_280}'s own Brood-War-only scope: the identical fixture to {@link
     * #sacrificeFromTheScourgeOverlayTriggersUnderABroodWarRuleset} but under the base-game ruleset
     * (no {@code .broodWar(true)}) — {@code UnitDefQuery#of} then resolves the Scourge to its
     * unmodified {@code Catalog#units()} entry (empty {@code abilities}), so no Sacrifice ability is
     * ever seen and nothing is destroyed.
     */
    @Test
    void scourgesOverlayDoesNotApplyUnderABaseGameRuleset() {
        Skirmish resolvingThis = new Skirmish(
                SCOURGE_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(SCOURGE_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_1, Optional.empty(), false, false, 4, 3);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_1, Optional.empty(), false, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events(),
                "base-game ruleset: the Scourge overlay (and its Sacrifice trait) is never consulted");
    }

    // -- BW8.3 (RuleId.KEY_BW_240): Collateral Damage --
    //
    // Timing per docs/reference/Ambiguous_rules_HQ_revised.pdf ("Collateral Damage Timing"):
    // checked for and triggered after ALL skirmishes are resolved, not after each one. A skirmish
    // only records the trigger (Event.CollateralDamageTriggered); the owner's choice waits for the
    // end of the Resolve Skirmishes step.

    private static final Event.CollateralDamageTriggered ATTACKER_TRIGGERED_IN_0 =
            new Event.CollateralDamageTriggered(ORDER, new TriggeredCollateralDamage(0, BattleSide.ATTACKER));

    /** Asserts {@code expected} occur in {@code events} in this relative order (not necessarily adjacent). */
    private static void assertInOrder(List<Event> events, Event... expected) {
        int from = 0;
        for (Event event : expected) {
            int index = events.subList(from, events.size()).indexOf(event);
            assertTrue(index >= 0, "expected " + event + " after position " + from + " in " + events);
            from += index + 1;
        }
    }

    /**
     * {@code RuleId.KEY_BW_240}, at {@code RuleId.BTL_BW_205}'s own Resolve-Skirmishes timing: the
     * attacker's own reinforcement grants Collateral Damage, his front-line Scourge survives
     * ordinary combat, and the defender owns a base in the contested area. With this the battle's
     * only skirmish, resolving it ends the step: the trigger is recorded, the skirmish resolves, and
     * the battle then waits on {@code Command.ChooseCollateralDamageTarget} rather than advancing to
     * Step 8.
     */
    @Test
    void collateralDamageAwaitsAChoiceOnceTheLastSkirmishResolves() {
        Skirmish resolvingThis = new Skirmish(
                SCOURGE_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(GRANTS_COLLATERAL_DAMAGE_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .unit(SCOURGE_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(
                List.of(ATTACKER_TRIGGERED_IN_0, new Event.SkirmishResolved(ORDER, 0)),
                decided.events().subList(1, decided.events().size()),
                "the step does not advance to splash damage while the choice is owed");
        GameState after = Applier.applyAll(state, decided.events());
        Frame.BattleFrame frame = (Frame.BattleFrame) after.flow().stack().get(0);
        assertEquals(BattleStep.RESOLVE_SKIRMISHES, frame.step());
        assertEquals(
                Optional.of(new TriggeredCollateralDamage(0, BattleSide.ATTACKER)),
                BattleQuery.nextCollateralDamageEntry(frame));
    }

    /**
     * The regression this timing fix exists for: Collateral Damage triggered in the first of two
     * skirmishes no longer pauses that skirmish for a choice. The skirmish resolves, the trigger
     * waits in {@code Frame.BattleFrame.triggeredCollateralDamage}, and a {@code
     * Command.ChooseCollateralDamageTarget} is refused until the second skirmish has resolved too —
     * only then is the base destroyed and the battle allowed on to Step 8.
     */
    @Test
    void collateralDamageIsNotChosenUntilEverySkirmishHasResolved() {
        BaseId defenderBase = new BaseId(DEFENDER, 0);
        Skirmish first = new Skirmish(
                SCOURGE_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(GRANTS_COLLATERAL_DAMAGE_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish second = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_ATTACKER_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(
                GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT, RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD);
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(first, second)), Optional.empty())
                .unit(SCOURGE_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(defenderBase, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome.Decided firstResolved = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
        assertEquals(
                List.of(ATTACKER_TRIGGERED_IN_0, new Event.SkirmishResolved(ORDER, 0)),
                firstResolved.events().subList(1, firstResolved.events().size()),
                "no pause in the first skirmish: " + RuleId.KEY_BW_240);
        GameState midBattle = Applier.applyAll(state, firstResolved.events());
        assertEquals(Optional.empty(), ((Frame.BattleFrame) midBattle.flow().stack().get(0)).pending());

        DecideOutcome early = Decider.decide(midBattle, testCatalog, new Command.ChooseCollateralDamageTarget(
                ATTACKER, ORDER, 0, new CollateralDamageChoice.DestroyBase()));
        assertEquals(
                new Rejection.NoCollateralDamageChoicePending(RuleId.KEY_BW_240),
                assertInstanceOf(DecideOutcome.Refused.class, early).rejection(),
                "a skirmish is still unresolved, so nothing may be chosen yet");

        DecideOutcome.Decided secondResolved = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(midBattle, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 1)));
        assertEquals(new Event.SkirmishResolved(ORDER, 1), secondResolved.events().get(secondResolved.events().size() - 1),
                "the battle now waits on the Collateral Damage choice: " + secondResolved.events());
        GameState awaiting = Applier.applyAll(midBattle, secondResolved.events());

        DecideOutcome.Decided chosen = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(awaiting, testCatalog, new Command.ChooseCollateralDamageTarget(
                        ATTACKER, ORDER, 0, new CollateralDamageChoice.DestroyBase())));
        assertInOrder(chosen.events(),
                new Event.BaseDestroyed(DEFENDER, defenderBase),
                new Event.CollateralDamageResolved(ORDER, new TriggeredCollateralDamage(0, BattleSide.ATTACKER)),
                new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE));
    }

    /**
     * {@code RuleId.KEY_BW_240}: a front line that survived its own skirmish but is destroyed in a
     * later one of the same battle was "destroyed during the Resolve Skirmishes step", so its
     * Collateral Damage fizzles when the step ends — checked after all skirmishes, not after its
     * own. The defender's battle-wide forced destroy in the second skirmish makes the attacker give
     * up the very Zergling whose Collateral Damage triggered in the first.
     */
    @Test
    void collateralDamageFizzlesWhenItsFrontLineIsDestroyedInALaterSkirmish() {
        Skirmish first = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(
                        Optional.of(RECHARGE_ATTACKER_CARD), Optional.of(GRANTS_COLLATERAL_DAMAGE_CARD), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD), Optional.empty(), false));
        Skirmish second = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_ATTACKER_CARD_2), Optional.empty(), false),
                new Skirmish.CardPlacement(
                        Optional.of(RECHARGE_DEFENDER_CARD_2), Optional.of(FORCES_DESTROY_CARD), false));
        Catalog testCatalog = withExtraCards(
                GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT, FORCES_DESTROY_REINFORCEMENT, RECHARGE_ATTACKER_STANDARD,
                RECHARGE_DEFENDER_STANDARD, RECHARGE_ATTACKER_STANDARD_2, RECHARGE_DEFENDER_STANDARD_2);
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(first, second)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome.Decided firstResolved = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
        assertTrue(firstResolved.events().contains(ATTACKER_TRIGGERED_IN_0), firstResolved.events().toString());
        GameState midBattle = Applier.applyAll(state, firstResolved.events());
        DecideOutcome.Decided secondPaused = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(midBattle, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 1)));
        GameState forcedDestroyOwed = Applier.applyAll(midBattle, secondPaused.events());

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(forcedDestroyOwed, testCatalog,
                        new Command.ChooseForcedDestroyTarget(ATTACKER, ORDER, 1, ATTACKER_UNIT)));

        assertInOrder(decided.events(),
                new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, cardEffect(DEFENDER, 9048)),
                new Event.SkirmishResolved(ORDER, 1),
                new Event.CollateralDamageResolved(ORDER, new TriggeredCollateralDamage(0, BattleSide.ATTACKER)),
                new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE));
        assertTrue(decided.events().stream().noneMatch(Event.BaseDestroyed.class::isInstance),
                "the fizzled trigger destroys nothing: " + decided.events());
    }

    /**
     * {@code RuleId.BTL_BG_220}: every Collateral Damage choice falls due at the same moment, the
     * end of the Resolve Skirmishes step, so the attacker's resolve before the defender's — even
     * when the defender's triggered in an earlier skirmish.
     */
    @Test
    void theAttackersCollateralDamageResolvesBeforeTheDefenders() {
        BaseId attackerBase = new BaseId(ATTACKER, 0);
        BaseId defenderBase = new BaseId(DEFENDER, 0);
        Skirmish defenderTriggers = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_ATTACKER_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(
                        Optional.of(RECHARGE_DEFENDER_CARD), Optional.of(GRANTS_COLLATERAL_DAMAGE_CARD), false));
        Skirmish attackerTriggers = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(
                        Optional.of(RECHARGE_ATTACKER_CARD_2), Optional.of(GRANTS_COLLATERAL_DAMAGE_CARD), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD_2), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(
                GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT, RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD,
                RECHARGE_ATTACKER_STANDARD_2, RECHARGE_DEFENDER_STANDARD_2);
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(defenderTriggers, attackerTriggers)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(attackerBase, PLANET, 0)
                .base(defenderBase, PLANET, 0)
                .order(ORDER, PLANET)
                .build();
        GameState afterFirst = Applier.applyAll(state, assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0))).events());
        GameState awaiting = Applier.applyAll(afterFirst, assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(afterFirst, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 1))).events());

        assertEquals(
                new Rejection.NoCollateralDamageChoicePending(RuleId.KEY_BW_240),
                assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(awaiting, testCatalog,
                        new Command.ChooseCollateralDamageTarget(
                                DEFENDER, ORDER, 0, new CollateralDamageChoice.DestroyBase()))).rejection(),
                "the defender's trigger came first but is not due first: " + RuleId.BTL_BG_220);
        DecideOutcome.Decided attackerChose = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                awaiting, testCatalog,
                new Command.ChooseCollateralDamageTarget(ATTACKER, ORDER, 1, new CollateralDamageChoice.DestroyBase())));
        assertEquals(
                List.of(
                        new Event.BaseDestroyed(DEFENDER, defenderBase),
                        new Event.CollateralDamageResolved(ORDER, new TriggeredCollateralDamage(1, BattleSide.ATTACKER))),
                attackerChose.events(),
                "the defender's own choice is still owed, so nothing else happens yet");
        GameState defenderTurn = Applier.applyAll(awaiting, attackerChose.events());

        DecideOutcome.Decided defenderChose = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                defenderTurn, testCatalog,
                new Command.ChooseCollateralDamageTarget(DEFENDER, ORDER, 0, new CollateralDamageChoice.DestroyBase())));
        assertInOrder(defenderChose.events(),
                new Event.BaseDestroyed(ATTACKER, attackerBase),
                new Event.CollateralDamageResolved(ORDER, new TriggeredCollateralDamage(0, BattleSide.DEFENDER)),
                new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE));
    }

    /**
     * {@code RuleId.KEY_BW_240}: the candidates are checked when each choice falls due, not when it
     * triggered. Two of the attacker's grants triggered against a defender with one base; once the
     * first destroys it, the second has nothing left and fizzles on its own.
     */
    @Test
    void aLaterCollateralDamageFizzlesWhenAnEarlierOneTookTheLastTarget() {
        BaseId defenderBase = new BaseId(DEFENDER, 0);
        Skirmish first = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(
                        Optional.of(RECHARGE_ATTACKER_CARD), Optional.of(GRANTS_COLLATERAL_DAMAGE_CARD), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD), Optional.empty(), false));
        Skirmish second = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(
                        Optional.of(RECHARGE_ATTACKER_CARD_2), Optional.of(GRANTS_COLLATERAL_DAMAGE_CARD), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD_2), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(
                GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT, RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD,
                RECHARGE_ATTACKER_STANDARD_2, RECHARGE_DEFENDER_STANDARD_2);
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(first, second)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(defenderBase, PLANET, 0)
                .order(ORDER, PLANET)
                .build();
        GameState afterFirst = Applier.applyAll(state, assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0))).events());
        GameState awaiting = Applier.applyAll(afterFirst, assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(afterFirst, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 1))).events());

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                awaiting, testCatalog,
                new Command.ChooseCollateralDamageTarget(ATTACKER, ORDER, 0, new CollateralDamageChoice.DestroyBase())));

        assertInOrder(decided.events(),
                new Event.BaseDestroyed(DEFENDER, defenderBase),
                new Event.CollateralDamageResolved(ORDER, new TriggeredCollateralDamage(0, BattleSide.ATTACKER)),
                new Event.CollateralDamageResolved(ORDER, new TriggeredCollateralDamage(1, BattleSide.ATTACKER)),
                new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE));
    }

    /**
     * {@code RuleId.KEY_BW_240}: the surviving front-line unit's Collateral Damage grant still
     * records its trigger when no candidate exists yet — candidates are only checked once every
     * skirmish has resolved — and, with none there either, it fizzles before Step 8 opens.
     */
    @Test
    void collateralDamageWithNoCandidateFizzlesAtTheEndOfTheStep() {
        Skirmish resolvingThis = new Skirmish(
                SCOURGE_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(GRANTS_COLLATERAL_DAMAGE_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .unit(SCOURGE_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInOrder(decided.events(),
                ATTACKER_TRIGGERED_IN_0,
                new Event.SkirmishResolved(ORDER, 0),
                new Event.CollateralDamageResolved(ORDER, new TriggeredCollateralDamage(0, BattleSide.ATTACKER)),
                new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE));
    }

    /**
     * {@code RuleId.KEY_BW_240}'s own printed condition — "if a front-line unit with this ability
     * is not destroyed" — the exit criterion's own second clause: even with a legal candidate (the
     * defender's own base) available, the attacker's front line dying to ordinary combat means the
     * ability never triggers at all. A second, untouched skirmish keeps the mutual destruction here
     * from also cascading the battle to its own conclusion within this call.
     */
    @Test
    void collateralDamageDoesNotTriggerWhenTheGrantingFrontLineWasDestroyed() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(GRANTS_COLLATERAL_DAMAGE_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT);
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(ATTACKER_UNIT, 4, 4)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, hit(DEFENDER_UNIT, 6, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.DEFENDER),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events().subList(1, decided.events().size()),
                "no Event.CollateralDamageTriggered: the granting front line didn't survive");
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.3: the real printed carrier — Siege
     * Mode (Terran), placed as the attacker's own standard card and resolved through {@code
     * engine.query.CombatCardQuery.asStandard} — proves the real per-race deck wiring reaches the
     * same trigger {@link #collateralDamageAwaitsAChoiceOnceTheLastSkirmishResolves}'s synthetic
     * fixture already proves the mechanism itself for.
     */
    @Test
    void collateralDamageFiresThroughTheRealSiegeModeCard() {
        CardId siegeMode = broodWarTechCardNamed(Faction.RAYNOR, "Siege Mode");
        UnitId attackerSiegeTank = new UnitId(ATTACKER, CatalogFixtures.TERRAN_SIEGE_TANK, 0);
        Skirmish resolvingThis = new Skirmish(
                attackerSiegeTank, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(siegeMode), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(attackerSiegeTank, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertInOrder(decided.events(),
                new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(new UnitId(ATTACKER, CatalogFixtures.TERRAN_SIEGE_TANK, 0), 8, 4)),
                new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                ATTACKER_TRIGGERED_IN_0);
        assertInstanceOf(Event.SkirmishResolved.class, decided.events().get(decided.events().size() - 1),
                "the trigger no longer parks the skirmish: " + decided.events());
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.4 (F6): the real printed carrier —
     * Improved Flyer attack (Zerg) — proves {@code Ability.GrantsCollateralDamage}'s {@code
     * conditions} field actually gates the ability. A Guardian front line destroys the ground-type
     * Marine and its own "if your front-line unit is a Guardian" condition holds, so Collateral
     * Damage triggers.
     */
    @Test
    void improvedFlyerAttackGrantsCollateralDamageOnAGuardianFrontLine() {
        CardId improvedFlyerAttack = broodWarTechCardNamed(Faction.OVERMIND, "Improved Flyer attack");
        Skirmish resolvingThis = new Skirmish(
                GUARDIAN_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(improvedFlyerAttack), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(GUARDIAN_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertInOrder(decided.events(),
                new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(GUARDIAN_UNIT, 10, 4)),
                new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                ATTACKER_TRIGGERED_IN_0);
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.4 (F6): the same real card, this time
     * with a Devourer front line — the ability's own "if your front-line unit is a Guardian"
     * condition does not hold, so Collateral Damage never triggers, even though a legal candidate
     * (the defender's own base) exists and the Devourer itself survives. The Devourer's own half of
     * the card (Flying Splash Damage) resolves instead, proving this test's silence isn't just
     * "nothing happened this skirmish."
     */
    @Test
    void improvedFlyerAttackDoesNotGrantCollateralDamageOnADevourerFrontLine() {
        CardId improvedFlyerAttack = broodWarTechCardNamed(Faction.OVERMIND, "Improved Flyer attack");
        Skirmish resolvingThis = new Skirmish(
                DEVOURER_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(improvedFlyerAttack), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(DEVOURER_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, WRAITH_UNIT, hit(DEVOURER_UNIT, 9, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.SkirmishResolved(ORDER, 0, HashTreePSet.empty(),
                                TreePVector.<TriggeredSplash>empty().plus(
                                        new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, improvedFlyerAttack, ATTACKER, 0)))),
                decided.events().subList(1, decided.events().size()),
                "no Event.CollateralDamageTriggered despite a legal candidate (the defender's own base) "
                        + "and the Devourer's own survival: the ability's Guardian-only condition doesn't hold, "
                        + "while the Devourer-gated Splash half genuinely resolves");
    }

    // -- D3 (Step 7 refactor, Part 2): a side holding TWO pausing end-of-Destroy-Units abilities --

    // D3: a synthetic standard carrying an end-of-Destroy-Units, battle-scoped forced destroy, so
    // one side can hold two pausing abilities (this, then Spawn Broodling on its reinforcement).
    // Collateral Damage used to be the first of the pair, but it no longer pauses a skirmish.
    private static final CardId FORCES_DESTROY_STANDARD_CARD = new CardId(9060);
    private static final CardDef.CombatCard.Standard FORCES_DESTROY_STANDARD = new CardDef.CombatCard.Standard(
            FORCES_DESTROY_STANDARD_CARD, "Test Forces Opponent Destroy (Standard)", 9, 9, 9, 9, UnitIconSet.any(), "",
            TreePVector.<Ability>empty().plus(new Ability.ForcesOpponentToDestroyMatchingUnit(
                    new UnitPredicate.OfType(UnitType.GROUND), AbilityTiming.END_OF_DESTROY_UNITS,
                    CandidateScope.BATTLE)));

    /**
     * The D3 fixture: one side owes <em>two</em> end-of-Destroy-Units pauses. The attacker's
     * standard is a synthetic battle-wide forced destroy over a Guardian front line; his
     * reinforcement is Spawn Broodling (base game, Zerg), eligible because a Queen supports the
     * Guardian, with the defender's own supporting Marine as its candidate once the Guardian
     * destroys the front-line one.
     *
     * <p>{@code SkirmishResolutionDecider#endOfDestroyUnitsAbilities} lists the standard card's
     * abilities before the reinforcement's ({@code ValuePipeline#activeAbilities}), so the forced
     * destroy is ability index 0 for this side and Spawn Broodling index 1 — the ordering the
     * resume cursor has to respect.
     */
    private static GameState twoPausingEndOfDestroyAbilitiesOnOneSideState() {
        CardId spawnBroodling = techCardNamed(Faction.OVERMIND, "Spawn Broodling");
        Skirmish resolvingThis = new Skirmish(
                GUARDIAN_UNIT, DEFENDER_UNIT, HashTreePSet.<UnitId>empty().plus(ATTACKER_QUEEN).plus(DEFENDER_UNIT_2),
                new Skirmish.CardPlacement(Optional.of(FORCES_DESTROY_STANDARD_CARD), Optional.of(spawnBroodling), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_ZERGLING, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        return resolveSkirmishesState(TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(GUARDIAN_UNIT, PLANET, 0)
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_ZERGLING, PLANET, 0)
                .order(ORDER, PLANET)
                .build();
    }

    private static final Catalog TWO_PAUSES_CATALOG = withExtraCards(FORCES_DESTROY_STANDARD);

    /** Sanity anchor for {@link #bothOfOneSidesPausingEndOfDestroyAbilitiesResolve}: the first of the two pauses opens. */
    @Test
    void aSideCanOweTwoPausingEndOfDestroyUnitsAbilitiesAtOnce() {
        GameState state = twoPausingEndOfDestroyAbilitiesOnOneSideState();

        DecideOutcome outcome = Decider.decide(state, TWO_PAUSES_CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(
                decided.events().contains(new Event.ForcedDestroyChoiceAwaited(ORDER, 0, BattleSide.ATTACKER, 0)),
                "the standard's forced destroy pauses first: " + decided.events());
        assertTrue(
                decided.events().contains(new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(GUARDIAN_UNIT, 9, 4))),
                "the Guardian destroys the front-line Marine, leaving the supporting one as Spawn "
                        + "Broodling's own candidate: " + decided.events());
        assertTrue(
                decided.events().stream().noneMatch(Event.SkirmishResolved.class::isInstance),
                "the skirmish is parked on the first ability, not finished: " + decided.events());
    }

    /**
     * D3 ({@code RuleId.BTL_BG_210}): a side's <em>second</em> pausing end-of-Destroy-Units
     * ability must still resolve. Resumption used to be at side granularity — settling the
     * attacker's first pause handed straight to the defender — so every ability after the one that
     * paused was silently skipped and the defender's supporting Marine survived a Spawn Broodling
     * that should have killed it. {@code PendingBattleDecision.AbilityPause} carries the ability's
     * own index, and {@code SkirmishPipeline.Cursor#afterAbility} resumes at the next one on the
     * same side.
     */
    @Test
    void bothOfOneSidesPausingEndOfDestroyAbilitiesResolve() {
        GameState opened = twoPausingEndOfDestroyAbilitiesOnOneSideState();
        DecideOutcome.Decided resolve = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(opened, TWO_PAUSES_CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
        GameState awaitingForcedDestroy = Applier.applyAll(opened, resolve.events());

        DecideOutcome outcome = Decider.decide(awaitingForcedDestroy, TWO_PAUSES_CATALOG,
                new Command.ChooseForcedDestroyTarget(DEFENDER, ORDER, 0, DEFENDER_ZERGLING));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(
                decided.events().stream().anyMatch(event ->
                        event instanceof Event.EndOfDestroyUnitsCasualtyAwaited awaited
                                && awaited.abilityOwner() == BattleSide.ATTACKER),
                "the same side's next end-of-Destroy-Units ability — Spawn Broodling — must still run: "
                        + decided.events());
        assertTrue(
                decided.events().stream().noneMatch(Event.SkirmishResolved.class::isInstance),
                "a second obligation is outstanding — nothing may resolve yet: " + decided.events());

        // ...and the pipeline is parked, not deadlocked: the forced casualty still lands.
        GameState awaitingCasualty = Applier.applyAll(awaitingForcedDestroy, decided.events());
        DecideOutcome.Decided chosen = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(awaitingCasualty, TWO_PAUSES_CATALOG,
                        new Command.ChooseEndOfDestroyUnitsCasualty(DEFENDER, ORDER, 0, DEFENDER_UNIT_2)));
        assertTrue(
                chosen.events().contains(new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT_2, cardEffect(ATTACKER, 39))),
                "the supporting Marine the side-granular resume used to spare: " + chosen.events());
        assertTrue(
                chosen.events().stream().anyMatch(Event.SkirmishResolved.class::isInstance),
                "with both abilities discharged the skirmish finally resolves: " + chosen.events());
    }

    /**
     * The end-of-step state {@code Command.ChooseCollateralDamageTarget}'s own tests share: both of
     * the battle's skirmishes already resolved (their card slots emptied), with one attacker
     * Collateral Damage trigger from skirmish 0 queued in {@code
     * Frame.BattleFrame.triggeredCollateralDamage} and its Scourge front line still in play. {@code
     * enemyBase}/{@code enemyInstallation} are added only when present; {@code defenderWorkerPool}
     * lets each test control the "enemy worker assigned" candidate independently.
     */
    private static GameState pendingCollateralDamageChoiceState(
            Optional<BaseId> enemyBase, Optional<InstallationId> enemyInstallation, WorkerPool defenderWorkerPool) {
        Skirmish resolvedWithTrigger = new Skirmish(SCOURGE_UNIT, WRAITH_UNIT);
        Skirmish resolvedOther = new Skirmish(ATTACKER_UNIT_2, DEFENDER_UNIT_2);
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(playerWithWorkerPool(DEFENDER, Faction.RAYNOR, defenderWorkerPool))
                .planet(PLANET, 2)
                .unit(SCOURGE_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.from(List.of(resolvedWithTrigger, resolvedOther)))
                                .withTriggeredCollateralDamage(TreePVector.singleton(
                                        new TriggeredCollateralDamage(0, BattleSide.ATTACKER))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
        enemyBase.ifPresent(id -> builder.base(id, PLANET, 0));
        enemyInstallation.ifPresent(id -> builder.installation(id, PLANET, 0));
        return builder.build();
    }

    private static final Event.CollateralDamageResolved ATTACKER_RESOLVED_IN_0 =
            new Event.CollateralDamageResolved(ORDER, new TriggeredCollateralDamage(0, BattleSide.ATTACKER));

    @Test
    void chooseCollateralDamageTargetDestroysTheNamedEnemyBase() {
        BaseId defenderBase = new BaseId(DEFENDER, 0);
        GameState state = pendingCollateralDamageChoiceState(
                Optional.of(defenderBase), Optional.empty(), new WorkerPool(0, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseCollateralDamageTarget(
                ATTACKER, ORDER, 0, new CollateralDamageChoice.DestroyBase()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.BaseDestroyed(DEFENDER, defenderBase), ATTACKER_RESOLVED_IN_0,
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE)),
                decided.events().subList(0, 3));
    }

    @Test
    void chooseCollateralDamageTargetDestroysTheNamedEnemyInstallation() {
        InstallationId defenderInstallation = new InstallationId(DEFENDER, CatalogFixtures.INFESTED_COMMAND_CENTER, 0);
        GameState state = pendingCollateralDamageChoiceState(
                Optional.empty(), Optional.of(defenderInstallation), new WorkerPool(0, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseCollateralDamageTarget(
                ATTACKER, ORDER, 0, new CollateralDamageChoice.DestroyInstallation()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.InstallationDestroyed(DEFENDER, defenderInstallation), ATTACKER_RESOLVED_IN_0),
                decided.events().subList(0, 2));
    }

    @Test
    void chooseCollateralDamageTargetDestroysEveryEnemyWorkerOnTheAreasResourceCard() {
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(PLANET, 0);
        WorkerPool defenderWorkerPool =
                new WorkerPool(0, 0, HashTreePMap.<ResourceCardId, Integer>empty().plus(card, 2));
        GameState state = pendingCollateralDamageChoiceState(Optional.empty(), Optional.empty(), defenderWorkerPool);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseCollateralDamageTarget(
                ATTACKER, ORDER, 0, new CollateralDamageChoice.DestroyAllWorkers()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.WorkersDestroyedOnResourceCard(DEFENDER, card), ATTACKER_RESOLVED_IN_0),
                decided.events().subList(0, 2));
    }

    @Test
    void chooseCollateralDamageTargetRefusesWhenNoChoiceIsPending() {
        GameState state = resolveSkirmishesState(
                        TreePVector.singleton(new Skirmish(
                                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false))),
                        Optional.empty())
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseCollateralDamageTarget(
                ATTACKER, ORDER, 0, new CollateralDamageChoice.DestroyAllWorkers()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoCollateralDamageChoicePending(RuleId.KEY_BW_240), refused.rejection());
    }

    @Test
    void chooseCollateralDamageTargetRefusesAChoiceOutsideTheCandidateSet() {
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(PLANET, 0);
        GameState state = pendingCollateralDamageChoiceState(Optional.empty(), Optional.empty(),
                new WorkerPool(0, 0, HashTreePMap.<ResourceCardId, Integer>empty().plus(card, 1)));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseCollateralDamageTarget(
                ATTACKER, ORDER, 0, new CollateralDamageChoice.DestroyBase()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.CollateralDamageChoiceNotEligible(new CollateralDamageChoice.DestroyBase(), RuleId.KEY_BW_240),
                refused.rejection());
    }

    @Test
    void chooseCollateralDamageTargetRefusesTheOpposingSide() {
        BaseId defenderBase = new BaseId(DEFENDER, 0);
        GameState state = pendingCollateralDamageChoiceState(
                Optional.of(defenderBase), Optional.empty(), new WorkerPool(0, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseCollateralDamageTarget(
                DEFENDER, ORDER, 0, new CollateralDamageChoice.DestroyBase()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.KEY_BW_240), refused.rejection());
    }

    // -- BW8.4 (RuleId.KEY_BW_260): Mind Control --

    /**
     * {@code RuleId.KEY_BW_260}, at {@code RuleId.BTL_BW_205}'s own "end of the destroy units and
     * discard cards step" timing: the attacker's Mind Control grant steals the defender's surviving
     * front-line unit at end-of-Destroy-Units — no player choice, so it resolves inline (like
     * {@code Ability.Scourge}/{@code Sacrifice}) straight into {@code Event.SkirmishResolved}, no
     * pause. A second, untouched skirmish keeps the battle from also cascading to its own
     * conclusion within this call, the same "stillOpen" shape the Sacrifice/Collateral Damage tests
     * already use.
     */
    @Test
    void mindControlStealsTheOpposingFrontLineUnitAtEndOfDestroyUnits() {
        Skirmish resolvingThis = new Skirmish(
                SCOURGE_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(GRANTS_MIND_CONTROL_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_MIND_CONTROL_REINFORCEMENT);
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(SCOURGE_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(
                List.of(new Event.UnitMindControlled(WRAITH_UNIT, ATTACKER), new Event.SkirmishResolved(ORDER, 0)),
                decided.events().subList(1, decided.events().size()));
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.3: the real printed carrier — Mind
     * Control (Protoss), placed as the attacker's own reinforcement card and resolved through
     * {@code engine.query.CombatCardQuery.asReinforcement} (a {@code CardDef.TechnologyCard} whose
     * outcome is {@code JoinsCombatDeckAsReinforcement}) — proves the real per-race deck wiring
     * reaches the same end-of-Destroy-Units path {@link
     * #mindControlStealsTheOpposingFrontLineUnitAtEndOfDestroyUnits}'s synthetic fixture already
     * proves the mechanism itself for. The front line is a Dark Archon — Mind Control's own printed
     * matching unit — rather than {@code SCOURGE_UNIT}, since {@code CombatValueRules
     * .reinforcementEligible} requires a genuine match (F3: an ineligible reinforcement contributes
     * nothing at all, unlike the synthetic {@code UnitIconSet.any()} fixture above).
     */
    @Test
    void mindControlFiresThroughTheRealMindControlCard() {
        CardId mindControl = techCardNamed(Faction.TASSADAR, "Mind Control");
        UnitId attackerDarkArchon = new UnitId(ATTACKER, CatalogFixtures.PROTOSS_DARK_ARCHON, 0);
        Skirmish resolvingThis = new Skirmish(
                attackerDarkArchon, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(mindControl), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(attackerDarkArchon, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(
                List.of(new Event.UnitMindControlled(WRAITH_UNIT, ATTACKER), new Event.SkirmishResolved(ORDER, 0)),
                decided.events().subList(1, decided.events().size()));
    }

    /**
     * {@code A9}/{@code A15}: once the attacker already controls {@code
     * ComponentLimitQuery#MIND_CONTROL_TOKEN_LIMIT} mind-controlled units, a further trigger is a
     * silent no-op — no event, no error — mirroring Collateral Damage's own "no legal candidate"
     * fizzle. The two pre-existing mind-controlled units sit off the battle entirely, on an
     * unrelated area, purely to fill the cap.
     */
    @Test
    void mindControlDoesNotTriggerWhenTheControllerAlreadyHoldsTwoMindControlledUnits() {
        Skirmish resolvingThis = new Skirmish(
                SCOURGE_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(GRANTS_MIND_CONTROL_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_MIND_CONTROL_REINFORCEMENT);
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(SCOURGE_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .mindControlledUnit(new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 90), PLANET, 1, ATTACKER)
                .mindControlledUnit(new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 91), PLANET, 1, ATTACKER)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(
                List.of(new Event.SkirmishResolved(ORDER, 0)),
                decided.events().subList(1, decided.events().size()));
    }

    /**
     * {@code RuleId.KEY_BW_260}: an opposing front-line unit already destroyed this same call (by
     * ordinary combat/splash) can't also be mind-controlled — there's nothing left to steal. Reuses
     * {@link #collateralDamageDoesNotTriggerWhenTheGrantingFrontLineWasDestroyed}'s own mutual-
     * destruction fixture, since the splash-driven double destruction there is independent of
     * either reinforcement's own ability.
     */
    @Test
    void mindControlDoesNotTriggerWhenTheOpposingFrontLineWasAlreadyDestroyed() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(GRANTS_MIND_CONTROL_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_MIND_CONTROL_REINFORCEMENT);
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(ATTACKER_UNIT, 4, 4)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, hit(DEFENDER_UNIT, 6, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.DEFENDER),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events().subList(1, decided.events().size()),
                "no Event.UnitMindControlled: the opposing front line didn't survive to be stolen");
    }

    /**
     * {@code RuleId.HERO_BW_070}: heroes are immune to Mind Control. Same fixture as {@link
     * #mindControlStealsTheOpposingFrontLineUnitAtEndOfDestroyUnits} except the opposing front-line
     * unit ({@code WRAITH_UNIT}) is a hero (minted via {@code .heroUnit(...)}) rather than an
     * ordinary unit — {@code Ability.MindControlsOpponentFrontLine}'s own eligibility gate refuses a
     * hero target, so the trigger fizzles silently and resolution proceeds straight to {@code
     * Event.SkirmishResolved} with no {@code Event.UnitMindControlled} theft.
     */
    @Test
    void mindControlDoesNotTriggerWhenTheOpposingFrontLineIsAHero() {
        Skirmish resolvingThis = new Skirmish(
                SCOURGE_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(GRANTS_MIND_CONTROL_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_MIND_CONTROL_REINFORCEMENT);
        GameState state = resolveSkirmishesState(
                        TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(SCOURGE_UNIT, PLANET, 0)
                .heroUnit(WRAITH_UNIT, PLANET, 0, new LeadershipCardId(Faction.RAYNOR, Stage.I, 0))
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(
                List.of(new Event.SkirmishResolved(ORDER, 0)),
                decided.events().subList(1, decided.events().size()),
                "no Event.UnitMindControlled: the opposing front line is a hero");
    }

    /**
     * {@code RuleId.KEY_BW_260}'s own printed exception: "in battle a mind-controlled unit uses the
     * top card of its original owner's Combat deck." {@code SCOURGE_UNIT} — owned by {@code
     * ATTACKER} — is mind-controlled by {@code DEFENDER} and sits as {@code DEFENDER}'s own
     * front-line unit in this skirmish; {@code Command.PlaceCombatCardFromDeck} issued by {@code
     * DEFENDER} (the controller, still the one whose turn it is to place) must draw from {@code
     * ATTACKER}'s own deck, not {@code DEFENDER}'s.
     */
    @Test
    void placeCombatCardFromDeckDrawsFromTheOriginalOwnersDeckForAMindControlledFrontLineUnit() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.DEFENDER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, SCOURGE_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .player(player(ATTACKER, Faction.OVERMIND, HashTreePSet.empty(), List.of(ZERG_STANDARD_1)))
                .player(player(DEFENDER, Faction.RAYNOR, HashTreePSet.empty(), List.of(TERRAN_STANDARD_1)))
                .mindControlledUnit(SCOURGE_UNIT, PLANET, 0, DEFENDER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceCombatCardFromDeck(DEFENDER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardPlacedFromDeck placed =
                assertInstanceOf(Event.CombatCardPlacedFromDeck.class, decided.events().get(0));
        assertEquals(ATTACKER, placed.player(), "drawn from the original owner's deck, not the controller's");
        assertEquals(BattleSide.DEFENDER, placed.side());
        assertEquals(ZERG_STANDARD_1, placed.standardCard());
    }

    /** The attacker's Scourge, mind-controlled by the defender, whose hand is {@code defenderHand}. */
    private static GameState mindControlledFrontLine(Player attacker, PSet<CardId> defenderHand) {
        return cardPlacementState(
                        Optional.of(BattleSide.DEFENDER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, SCOURGE_UNIT)),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .player(attacker)
                .player(player(DEFENDER, Faction.RAYNOR, defenderHand, List.of(TERRAN_STANDARD_1)))
                .mindControlledUnit(SCOURGE_UNIT, PLANET, 0, DEFENDER)
                .build();
    }

    private static List<Event> decided(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command)).events();
    }

    /**
     * {@code RuleId.KEY_BW_260}, the official FAQ: no standard card from the controller's hand, but a
     * reinforcement card from it joins the card from the original owner's deck.
     */
    @Test
    void aMindControlledUnitUsesItsOwnersStandardCardAndTheControllersReinforcement() {
        GameState state = mindControlledFrontLine(
                player(ATTACKER, Faction.OVERMIND, HashTreePSet.empty(), List.of(ZERG_STANDARD_1)),
                HashTreePSet.from(List.of(TERRAN_STANDARD_1, TERRAN_REINFORCEMENT_1)));

        assertEquals(new Rejection.MindControlledUnitUsesOwnersDeck(0, RuleId.KEY_BW_260),
                refusal(state, new Command.PlaceStandardCard(DEFENDER, ORDER, 0, TERRAN_STANDARD_1)));
        GameState placed = Applier.applyAll(state, decided(state, new Command.PlaceCombatCardFromDeck(DEFENDER, ORDER, 0)));
        assertEquals(
                List.of(new Event.ReinforcementCardPlaced(
                        ORDER, DEFENDER, BattleSide.DEFENDER, 0, TERRAN_REINFORCEMENT_1, false)),
                decided(placed, new Command.PlaceReinforcementCard(DEFENDER, ORDER, 0, TERRAN_REINFORCEMENT_1)));

        GameState both = decideAndApply(
                placed, new Command.PlaceReinforcementCard(DEFENDER, ORDER, 0, TERRAN_REINFORCEMENT_1));
        GameState standardTakenBack = decideAndApply(
                both, new Command.UnplaceCombatCard(DEFENDER, ORDER, 0, CombatCardSlot.STANDARD));
        assertEquals(both, decideAndApply(standardTakenBack, new Command.PlaceCombatCardFromDeck(DEFENDER, ORDER, 0)));
    }

    /** {@code Ambiguous_rules_HQ_revised.pdf}: with no standard card in the owner's piles, a random one of his hand. */
    @Test
    void aMindControlledUnitUsesACardOfItsOwnersHandWhenHisPilesHaveNone() {
        GameState state = mindControlledFrontLine(
                player(ATTACKER, Faction.OVERMIND,
                        HashTreePSet.from(List.of(ZERG_STANDARD_1, ZERG_REINFORCEMENT_2)), List.of(ZERG_REINFORCEMENT_1)),
                HashTreePSet.singleton(TERRAN_STANDARD_1));

        Event.CombatCardPlacedFromDeck placed = assertInstanceOf(Event.CombatCardPlacedFromDeck.class,
                decided(state, new Command.PlaceCombatCardFromDeck(DEFENDER, ORDER, 0)).get(0));
        assertEquals(ZERG_STANDARD_1, placed.standardCard());
        assertTrue(placed.fromHand());
        Player owner = Applier.apply(state, placed).players().get(ATTACKER);
        assertEquals(HashTreePSet.singleton(ZERG_REINFORCEMENT_2), owner.hand());
        assertEquals(List.of(ZERG_REINFORCEMENT_1), owner.combatCardDrawPile());
    }

    /** With no standard card of the owner's anywhere, the controller's own hand keeps the battle going. */
    @Test
    void aMindControlledUnitUsesTheControllersHandWhenItsOwnerHasNoStandardCard() {
        GameState state = mindControlledFrontLine(
                player(ATTACKER, Faction.OVERMIND, HashTreePSet.empty(), List.of(ZERG_REINFORCEMENT_1)),
                HashTreePSet.singleton(TERRAN_STANDARD_1));

        assertEquals(new Rejection.NoStandardCombatCardRemaining(RuleId.RCH_BG_080),
                refusal(state, new Command.PlaceCombatCardFromDeck(DEFENDER, ORDER, 0)));
        assertInstanceOf(Event.StandardCardPlaced.class,
                decided(state, new Command.PlaceStandardCard(DEFENDER, ORDER, 0, TERRAN_STANDARD_1)).get(0));
    }

    /** {@code RuleId.KEY_BW_260}/{@code RuleId.KEY_BW_270}: the card goes back to its owner, and can't be recharged. */
    @Test
    void theCardOfAMindControlledUnitGoesToItsOwnersDiscardPile() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, SCOURGE_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_ATTACKER_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD), Optional.of(TERRAN_REINFORCEMENT_1), true));
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .player(playerWithPlayAreaTech(
                        DEFENDER, Faction.RAYNOR, List.of(), HashTreePSet.singleton(GRANTS_RECHARGE_STANDARD_CARD)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .mindControlledUnit(SCOURGE_UNIT, PLANET, 0, DEFENDER)
                .order(ORDER, PLANET)
                .build();
        Catalog testCatalog = withExtraCards(
                GRANTS_RECHARGE_STANDARD_TECH, RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD);

        List<Event> events = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0))).events();

        assertTrue(events.stream().noneMatch(Event.RechargeChoiceAwaited.class::isInstance), events::toString);
        GameState resolved = Applier.applyAll(state, events);
        assertEquals(HashTreePSet.from(List.of(RECHARGE_ATTACKER_CARD, RECHARGE_DEFENDER_CARD)),
                resolved.players().get(ATTACKER).discardPile());
        assertEquals(HashTreePSet.singleton(TERRAN_REINFORCEMENT_1), resolved.players().get(DEFENDER).discardPile());
    }

    /**
     * {@code RuleId.KEY_BW_260}: {@code Applier} installs {@code event.newController()} onto {@code
     * Unit.mindControlledBy}, leaving {@code location} and every other fact about the unit
     * untouched.
     */
    @Test
    void unitMindControlledSetsMindControlledByAndPreservesLocation() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);

        GameState next = Applier.apply(state, new Event.UnitMindControlled(marine, GameStateFixtures.KERRIGAN));

        Unit updated = next.units().get(marine);
        assertEquals(Optional.of(GameStateFixtures.KERRIGAN), updated.mindControlledBy());
        assertEquals(state.units().get(marine).location(), updated.location());
    }

    // -- BW8.5 (RuleId.KEY_BW_270): Recharge --

    /**
     * Two-skirmish fixture shared by the Recharge tests below: {@code resolvingThis} is the one
     * under test, {@code stillOpen} keeps the battle from cascading to its own conclusion within a
     * single {@code decide} call once the first resolves — the same "stillOpen" shape the
     * Sacrifice/Scourge/Collateral Damage tests already use.
     */
    private static GameState rechargeState(Player attacker) {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_ATTACKER_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_ATTACKER_CARD_2), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD_2), Optional.empty(), false));
        return resolveSkirmishesStateWithAttacker(
                        attacker, TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();
    }

    /**
     * {@code RuleId.KEY_BW_270}: the printed "may" is a genuine choice, not automatic — the
     * attacker's own active {@code Ability.GrantsRecharge(STANDARD)} matching his about-to-be-
     * discarded standard card pauses for {@code Command.UseRecharge}/{@code DeclineRecharge}
     * instead of resolving the card's fate on its own. No {@code Event.SkirmishResolved} yet: the
     * skirmish stays open until the choice settles.
     */
    @Test
    void rechargeAwaitsAChoiceWhenAnActiveGrantMatchesTheDiscardedCard() {
        Player attacker = playerWithPlayAreaTech(
                ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(GRANTS_RECHARGE_STANDARD_CARD));
        Catalog testCatalog = withExtraCards(
                GRANTS_RECHARGE_STANDARD_TECH, RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD,
                RECHARGE_ATTACKER_STANDARD_2, RECHARGE_DEFENDER_STANDARD_2);
        GameState state = rechargeState(attacker);

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.RechargeChoiceAwaited(
                        ORDER, 0, BattleSide.ATTACKER, CombatCardSlot.STANDARD, RECHARGE_ATTACKER_CARD,
                        GRANTS_RECHARGE_STANDARD_CARD)),
                decided.events().subList(1, decided.events().size()));
        assertTrue(decided.events().stream().noneMatch(Event.SkirmishResolved.class::isInstance),
                "the skirmish stays open until the Recharge choice settles");
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.3: the real printed carrier — Gamete
     * Meiosis (Zerg) — replaces {@link #rechargeAwaitsAChoiceWhenAnActiveGrantMatchesTheDiscardedCard}'s
     * synthetic play-area Technology for one focused proof that a genuine purchasable card reaches
     * the same {@code BattleQuery}/{@code SkirmishResolutionDecider} Recharge path. Front lines are
     * {@link #rechargeState}'s own zero-attack pair, so neither is destroyed and the mechanism under
     * test isn't obscured by mutual destruction/splash noise; {@code ZERG_REINFORCEMENT_1} (real
     * catalog data, "gain +1 attack if you have at least one supporting unit", printed condition
     * false here) is the discarded Reinforcement-slot card, matching Gamete Meiosis's own printed
     * "Recharge a Reinforcement Technology card" slot.
     */
    @Test
    void rechargeFiresThroughTheRealGameteMeiosisGrant() {
        CardId gameteMeiosis = techCardNamed(Faction.OVERMIND, "Gamete Meiosis");
        Player attacker = playerWithPlayAreaTech(
                ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(gameteMeiosis));
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_ATTACKER_CARD), Optional.of(ZERG_REINFORCEMENT_1), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_ATTACKER_CARD_2), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD_2), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(
                RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD,
                RECHARGE_ATTACKER_STANDARD_2, RECHARGE_DEFENDER_STANDARD_2);
        GameState state = resolveSkirmishesStateWithAttacker(
                        attacker, TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.RechargeChoiceAwaited(
                        ORDER, 0, BattleSide.ATTACKER, CombatCardSlot.REINFORCEMENT, ZERG_REINFORCEMENT_1, gameteMeiosis)),
                decided.events().subList(1, decided.events().size()));
    }

    /**
     * {@code RuleId.KEY_BW_270}: accepting the pause ({@code Command.UseRecharge}) emits {@code
     * Event.CardRecharged} alongside the bare {@code Event.RechargeChoiceResolved}, then — since
     * only the attacker had an opportunity — proceeds straight through to {@code
     * Event.SkirmishResolved}. Folding moves the card to hand (not the discard pile) and spends the
     * granting Technology's own depletion token.
     */
    @Test
    void useRechargeReturnsTheCardToHandAndDepletesTheGrant() {
        Player attacker = playerWithPlayAreaTech(
                ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(GRANTS_RECHARGE_STANDARD_CARD));
        Catalog testCatalog = withExtraCards(
                GRANTS_RECHARGE_STANDARD_TECH, RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD,
                RECHARGE_ATTACKER_STANDARD_2, RECHARGE_DEFENDER_STANDARD_2);
        GameState state = rechargeState(attacker);
        DecideOutcome.Decided awaited = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
        GameState awaitingChoice = Applier.applyAll(state, awaited.events());

        DecideOutcome outcome =
                Decider.decide(awaitingChoice, testCatalog, new Command.UseRecharge(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                new Event.RechargeChoiceResolved(ORDER, 0, BattleSide.ATTACKER), decided.events().get(0));
        assertEquals(
                new Event.CardRecharged(
                        ORDER, 0, BattleSide.ATTACKER, CombatCardSlot.STANDARD, RECHARGE_ATTACKER_CARD,
                        GRANTS_RECHARGE_STANDARD_CARD),
                decided.events().get(1));
        assertInstanceOf(Event.SkirmishResolved.class, decided.events().get(decided.events().size() - 1));

        GameState folded = Applier.applyAll(awaitingChoice, decided.events());
        assertTrue(folded.players().get(ATTACKER).hand().contains(RECHARGE_ATTACKER_CARD));
        assertFalse(folded.players().get(ATTACKER).discardPile().contains(RECHARGE_ATTACKER_CARD));
        assertTrue(folded.players().get(DEFENDER).discardPile().contains(RECHARGE_DEFENDER_CARD),
                "an ordinary card with no active Recharge grant still discards normally");
    }

    /**
     * {@code RuleId.KEY_BW_270}: declining the pause ({@code Command.DeclineRecharge}) emits only
     * the bare {@code Event.RechargeChoiceResolved} — the card discards normally once {@code
     * Event.SkirmishResolved} folds, and, critically, the granting Technology's own depletion token
     * is <em>not</em> spent: a later matching discard the very same Action Phase is offered the
     * choice again. This is the property that makes Recharge a genuine choice rather than an
     * always-take freebie — declining preserves the grant for a card the owner might value more.
     */
    @Test
    void declineRechargeDiscardsNormallyAndLeavesTheGrantAvailableForALaterDiscard() {
        Player attacker = playerWithPlayAreaTech(
                ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(GRANTS_RECHARGE_STANDARD_CARD));
        Catalog testCatalog = withExtraCards(
                GRANTS_RECHARGE_STANDARD_TECH, RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD,
                RECHARGE_ATTACKER_STANDARD_2, RECHARGE_DEFENDER_STANDARD_2);
        GameState state = rechargeState(attacker);
        DecideOutcome.Decided awaited = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
        GameState awaitingChoice = Applier.applyAll(state, awaited.events());

        DecideOutcome outcome =
                Decider.decide(awaitingChoice, testCatalog, new Command.DeclineRecharge(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.RechargeChoiceResolved(ORDER, 0, BattleSide.ATTACKER)),
                decided.events().subList(0, 1));
        assertTrue(decided.events().stream().noneMatch(Event.CardRecharged.class::isInstance));

        GameState folded = Applier.applyAll(awaitingChoice, decided.events());
        assertTrue(folded.players().get(ATTACKER).discardPile().contains(RECHARGE_ATTACKER_CARD),
                "declined: the card discards normally");
        assertFalse(folded.players().get(ATTACKER).hand().contains(RECHARGE_ATTACKER_CARD));

        DecideOutcome secondOutcome =
                Decider.decide(folded, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 1));
        DecideOutcome.Decided secondDecided = assertInstanceOf(DecideOutcome.Decided.class, secondOutcome);
        assertTrue(secondDecided.events().stream().anyMatch(Event.RechargeChoiceAwaited.class::isInstance),
                "declining spent no depletion token, so the grant offers the choice again");
    }

    /**
     * {@code RuleId.KEY_BW_270}'s own slot match: the attacker's active grant only covers {@code
     * CombatCardSlot.REINFORCEMENT}, so his discarded standard card is never offered a choice at
     * all and discards normally, even though the same player owns an active Recharge grant of the
     * other slot.
     */
    @Test
    void rechargeIsNeverOfferedWhenTheActiveGrantsSlotDoesNotMatchTheDiscardedCard() {
        Player attacker = playerWithPlayAreaTech(
                ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(GRANTS_RECHARGE_REINFORCEMENT_CARD));
        Catalog testCatalog = withExtraCards(
                GRANTS_RECHARGE_REINFORCEMENT_TECH, RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD,
                RECHARGE_ATTACKER_STANDARD_2, RECHARGE_DEFENDER_STANDARD_2);
        GameState state = rechargeState(attacker);

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().noneMatch(Event.RechargeChoiceAwaited.class::isInstance));
        assertInstanceOf(Event.SkirmishResolved.class, decided.events().get(decided.events().size() - 1));

        GameState folded = Applier.applyAll(state, decided.events());
        assertTrue(folded.players().get(ATTACKER).discardPile().contains(RECHARGE_ATTACKER_CARD));
        assertFalse(folded.players().get(ATTACKER).hand().contains(RECHARGE_ATTACKER_CARD));
    }

    /**
     * {@code RuleId.KEY_BW_270}'s own once-per-Action-Phase limit: once the grant has actually
     * recharged a card (accepted, not merely offered), a second matching discard in a later
     * skirmish of the very same battle is never offered the choice at all — it just discards.
     */
    @Test
    void rechargeIsNotOfferedASecondTimeInTheSameActionPhaseOnceItHasActuallyRecharged() {
        Player attacker = playerWithPlayAreaTech(
                ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(GRANTS_RECHARGE_STANDARD_CARD));
        Catalog testCatalog = withExtraCards(
                GRANTS_RECHARGE_STANDARD_TECH, RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD,
                RECHARGE_ATTACKER_STANDARD_2, RECHARGE_DEFENDER_STANDARD_2);
        GameState state = rechargeState(attacker);
        DecideOutcome.Decided awaited = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
        GameState awaitingChoice = Applier.applyAll(state, awaited.events());
        DecideOutcome.Decided accepted = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(awaitingChoice, testCatalog, new Command.UseRecharge(ATTACKER, ORDER, 0)));
        GameState afterFirst = Applier.applyAll(awaitingChoice, accepted.events());

        DecideOutcome secondOutcome =
                Decider.decide(afterFirst, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 1));

        DecideOutcome.Decided secondDecided = assertInstanceOf(DecideOutcome.Decided.class, secondOutcome);
        assertTrue(secondDecided.events().stream().noneMatch(Event.RechargeChoiceAwaited.class::isInstance),
                "the grant's own depletion token is already spent this Action Phase");
        GameState afterSecond = Applier.applyAll(afterFirst, secondDecided.events());
        assertTrue(afterSecond.players().get(ATTACKER).discardPile().contains(RECHARGE_ATTACKER_CARD_2),
                "a second matching discard, same phase, discards normally instead of pausing again");
    }

    /**
     * {@code RuleId.KEY_BW_270}: {@code Command.UseRecharge}/{@code DeclineRecharge} refuse outside
     * a pending Recharge choice, and refuse the opposing player even when one is pending.
     */
    @Test
    void useRechargeRejectionsCoverNoPendingChoiceAndTheWrongPlayer() {
        Player attacker = playerWithPlayAreaTech(
                ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(GRANTS_RECHARGE_STANDARD_CARD));
        Catalog testCatalog = withExtraCards(
                GRANTS_RECHARGE_STANDARD_TECH, RECHARGE_ATTACKER_STANDARD, RECHARGE_DEFENDER_STANDARD,
                RECHARGE_ATTACKER_STANDARD_2, RECHARGE_DEFENDER_STANDARD_2);
        GameState state = rechargeState(attacker);

        DecideOutcome noPending =
                Decider.decide(state, testCatalog, new Command.UseRecharge(ATTACKER, ORDER, 0));
        assertEquals(
                new Rejection.NoRechargeChoicePending(RuleId.KEY_BW_270),
                assertInstanceOf(DecideOutcome.Refused.class, noPending).rejection());

        DecideOutcome.Decided awaited = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
        GameState awaitingChoice = Applier.applyAll(state, awaited.events());

        DecideOutcome wrongPlayer =
                Decider.decide(awaitingChoice, testCatalog, new Command.UseRecharge(DEFENDER, ORDER, 0));
        assertEquals(
                new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.KEY_BW_270),
                assertInstanceOf(DecideOutcome.Refused.class, wrongPlayer).rejection());
    }

    /**
     * {@code RuleId.KEY_BG_040}: the attacker's own active Detector cancels the defender's Wraith
     * cloaking for this skirmish entirely — the destruction proceeds as an ordinary {@code
     * Event.UnitDestroyed}, no pause. A second, untouched skirmish keeps the battle from closing
     * out within this same call, the same "stillOpen" shape {@code
     * scourgeSelfDestructsAndDestroysAFlyingOpposingFrontLineWhenItSurvivesCombat} already uses.
     */
    @Test
    void detectorCancelsTheOpposingSidesCloakingSoDestructionProceedsNormally() {
        Skirmish resolvingThis = new Skirmish(
                HYDRALISK_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_HYDRALISK), Optional.of(GRANTS_DETECTOR_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(GRANTS_CLOAKING_CARD), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_CLOAKING_REINFORCEMENT, GRANTS_DETECTOR_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed = new Event.SkirmishCardsRevealed.SideResult(
                ZERG_STANDARD_HYDRALISK, Optional.of(GRANTS_DETECTOR_CARD), true, true, 5, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.of(GRANTS_CLOAKING_CARD), true, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(DEFENDER, WRAITH_UNIT, hit(HYDRALISK_UNIT, 5, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    /**
     * {@code RuleId.KEY_BG_040} (Science Vessel's own printed Detector trait, the gap-fix that
     * introduced {@code UnitDef.abilities}/{@code Ability.Innate}): the attacker's own supporting
     * Science Vessel cancels the defender's Wraith cloaking for this skirmish even though no card
     * anywhere in the skirmish grants Detector — proving {@code BattleDecider.activeAbilitiesFor}
     * folds a present unit's own catalog-printed abilities into the same pool a card-granted
     * {@code Ability.GrantsDetector} already flows through. Otherwise identical to {@link
     * #detectorCancelsTheOpposingSidesCloakingSoDestructionProceedsNormally}, minus the
     * {@code GRANTS_DETECTOR_CARD} reinforcement.
     */
    @Test
    void innateDetectorFromAPrintedUnitTraitCancelsOpposingCloakingWithNoCardInvolved() {
        Skirmish resolvingThis = new Skirmish(
                HYDRALISK_UNIT, WRAITH_UNIT, HashTreePSet.singleton(ATTACKER_SCIENCE_VESSEL),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_HYDRALISK), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(GRANTS_CLOAKING_CARD), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_CLOAKING_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_SCIENCE_VESSEL, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_HYDRALISK, Optional.empty(), false, true, 5, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.of(GRANTS_CLOAKING_CARD), true, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(DEFENDER, WRAITH_UNIT, hit(HYDRALISK_UNIT, 5, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    /**
     * {@code RuleId.GVF_BG_020}/{@code RuleId.GVF_BG_050} (Lockdown): the defender's own {@code
     * Ability.StripsOpposingCapability} strips the attacker's Hydralisk of both its ground and air
     * capability mid-skirmish — despite otherwise-sufficient strength, the Hydralisk can no longer
     * target anything, so no destruction occurs at all (not even a pause: {@code
     * isCloakedAndUndetected} is never reached because {@code targetOutcome} itself now returns
     * {@code NoDestruction}).
     */
    @Test
    void stripsOpposingCapabilityPreventsDestructionDespiteSufficientStrength() {
        Skirmish resolvingThis = new Skirmish(
                HYDRALISK_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_HYDRALISK), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(STRIPS_OPPOSING_CAPABILITY_CARD), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(STRIPS_OPPOSING_CAPABILITY_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_HYDRALISK, Optional.empty(), false, true, 5, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.of(STRIPS_OPPOSING_CAPABILITY_CARD), true, false, 2, 5);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events(),
                "sufficient strength (5 >= 5) but no eligible target: GVF-BG-050 destroys nothing");
    }

    /**
     * {@code RuleId.GVF_BG_020} (Dark Swarm): the defender's own {@code
     * Ability.StripsGroundCapabilityExcept}, exempting a third, unrelated unit type, strips ground
     * capability from <em>both</em> combatants — neither the attacker's Zergling nor the defender's
     * own Marine can target the other's (ground) front line anymore, so both sides survive despite
     * each having otherwise-sufficient strength against the other.
     */
    @Test
    void stripsGroundCapabilityExceptAppliesToBothSidesAlike() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(STRIPS_GROUND_EXCEPT_CARD), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(STRIPS_GROUND_EXCEPT_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(resolvingThis, stillOpen)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed =
                new Event.SkirmishCardsRevealed.SideResult(ZERG_STANDARD_1, Optional.empty(), false, true, 4, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed = new Event.SkirmishCardsRevealed.SideResult(
                TERRAN_STANDARD_1, Optional.of(STRIPS_GROUND_EXCEPT_CARD), true, true, 6, 4);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    /**
     * {@code RuleId.GVF_BG_060} (Ensnare): the defender's own {@code
     * Ability.NullifiesOpposingSupport} zeroes the attacker's Hydralisk support contribution
     * entirely — the revealed {@code finalAttack} is the Zergling's own major attack (4) alone, not
     * 4 + the Hydralisk's printed support value (1); still sufficient here (4 >= the Marine's own
     * major health 4), and the defender's own Marine still destroys the Zergling back.
     */
    @Test
    void nullifiesOpposingSupportZeroesTheOtherSidesSupportContribution() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(HYDRALISK_UNIT),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(NULLIFIES_SUPPORT_CARD), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(NULLIFIES_SUPPORT_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(skirmish, stillOpen)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed revealed = assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(4, revealed.attacker().finalAttack(),
                "the Hydralisk's own support value must not count once the defender's Ensnare nullifies it");
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(ATTACKER_UNIT, 4, 4)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, hit(DEFENDER_UNIT, 6, 5)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.DEFENDER),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events().subList(1, decided.events().size()));
    }

    /**
     * {@code RuleId.BTL_BG_160} (Stasis Field): the attacker's own {@code
     * Ability.SetsBothAttackToZero} zeroes <em>both</em> sides' final attack for this skirmish —
     * neither side has sufficient strength against the other's health regardless of their cards'
     * own printed major values, so nothing is destroyed.
     */
    @Test
    void setsBothAttackToZeroPreventsDestructionOnBothSides() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(SETS_BOTH_ATTACK_ZERO_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(SETS_BOTH_ATTACK_ZERO_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.from(List.of(skirmish, stillOpen)), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed = new Event.SkirmishCardsRevealed.SideResult(
                ZERG_STANDARD_1, Optional.of(SETS_BOTH_ATTACK_ZERO_CARD), true, true, 0, 5);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_1, Optional.empty(), false, true, 0, 4);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    /**
     * {@code RuleId.KEY_BG_030}: with every other area of the active planet enemy-occupied, the
     * cloaked Wraith has no eligible withdrawal destination at all — it is destroyed outright, the
     * same ordinary {@code Event.UnitDestroyed} an undetected-but-uncloaked unit would get.
     */
    @Test
    void cloakedUnitWithNoLegalWithdrawalDestinationIsDestroyedOutright() {
        Skirmish resolvingThis = new Skirmish(
                HYDRALISK_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_HYDRALISK), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(GRANTS_CLOAKING_CARD), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(GRANTS_CLOAKING_REINFORCEMENT);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 3)
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 5), PLANET, 1)
                .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 6), PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.from(List.of(resolvingThis, stillOpen))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.UnitDestroyed(DEFENDER, WRAITH_UNIT, hit(HYDRALISK_UNIT, 5, 5))),
                "no legal withdrawal destination anywhere: KEY-BG-030 destroys the cloaked unit outright: " + decided.events());
        assertTrue(decided.events().contains(
                new Event.CloakWithdrawalImpossible(ORDER, 0, BattleSide.DEFENDER, WRAITH_UNIT)));
        assertTrue(decided.events().stream().noneMatch(event -> event instanceof Event.CloakWithdrawalAwaited));
    }

    /** {@code cloakPendingSkirmish}'s own card placement — see {@link #cloakWithdrawalPendingState}. */
    private static Skirmish cloakPendingSkirmish() {
        return new Skirmish(
                HYDRALISK_UNIT, WRAITH_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_HYDRALISK), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(GRANTS_CLOAKING_CARD), false));
    }

    /**
     * A battle already mid-{@code KEY-BG-020} withdrawal decision: the skirmish's own cards are
     * still present (unresolved — {@code Event.SkirmishResolved} hasn't fired yet), and {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} already names the defender's own Wraith. A base for
     * the defender at area 1 (the intended withdrawal destination) proves a friendly-owned
     * destination is legal too, not just an empty one; the attacker's own {@code ZERG_STANDARD_2}
     * draw-pile card and the untouched second defender order keep the eventual battle-close cascade
     * (Zerg Healing, {@code Event.ExecutionTurnAdvanced}) from crashing on missing fixture state,
     * mirroring {@code resolveSkirmishRevealsCardsDestroysBothMatchedFrontLinesAndClosesTheOnlyRemainingSkirmish}'s
     * own established shape.
     */
    private static GameStateBuilder cloakWithdrawalPendingState() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.singleton(withRevealedValues(cloakPendingSkirmish(), 5, 5, 6, 5)))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingCloakWithdrawal(
                                                HashTreePMap.singleton(BattleSide.DEFENDER, WRAITH_UNIT)))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET);
    }

    @Test
    void withdrawCloakedUnitMovesTheUnitAndContinuesSkirmishResolution() {
        GameState state = cloakWithdrawalPendingState().build();

        DecideOutcome outcome = Decider.decide(
                state, withExtraCards(GRANTS_CLOAKING_REINFORCEMENT),
                new Command.WithdrawCloakedUnit(DEFENDER, ORDER, 0, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitMoved(WRAITH_UNIT, PLANET, 1), decided.events().get(0));
        assertEquals(new Event.CloakWithdrawalResolved(ORDER, 0, BattleSide.DEFENDER), decided.events().get(1));
        assertEquals(new Event.SkirmishResolved(ORDER, 0), decided.events().get(2));
    }

    @Test
    void declineCloakWithdrawalDestroysTheUnitAndContinuesSkirmishResolution() {
        GameState state = cloakWithdrawalPendingState().build();

        DecideOutcome outcome = Decider.decide(
                state, withExtraCards(GRANTS_CLOAKING_REINFORCEMENT),
                new Command.DeclineCloakWithdrawal(DEFENDER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitDestroyed(DEFENDER, WRAITH_UNIT, hit(HYDRALISK_UNIT, 5, 5)), decided.events().get(0));
        assertEquals(new Event.CloakWithdrawalResolved(ORDER, 0, BattleSide.DEFENDER), decided.events().get(1));
        assertEquals(new Event.SkirmishResolved(ORDER, 0), decided.events().get(2));
        assertTrue(decided.events().stream().noneMatch(event -> event instanceof Event.UnitMoved),
                "declining must never move the unit: " + decided.events());
    }

    /**
     * bug-reports#6: the defender gave up his cloaked Wraith, his last unit in the battle, but it
     * survived, so the attacker who had won every skirmish was told to retreat. {@code
     * RuleId.KEY_BG_020}/{@code RuleId.BTL_BG_290}: the Wraith dies and nobody retreats.
     */
    @Test
    void decliningToWithdrawTheLastDefenderLeavesTheAttackerInTheArea() {
        GameState state = cloakWithdrawalPendingState().build();

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                state, withExtraCards(GRANTS_CLOAKING_REINFORCEMENT),
                new Command.DeclineCloakWithdrawal(DEFENDER, ORDER, 0)));

        assertTrue(decided.events().contains(
                new Event.BattleOutcomeDetermined(ORDER, BattleOutcome.ATTACKER_WINS)), decided.events()::toString);
        assertTrue(decided.events().stream().noneMatch(Event.RetreatPending.class::isInstance),
                decided.events()::toString);
        GameState after = Applier.applyAll(state, decided.events());
        assertFalse(after.units().containsKey(WRAITH_UNIT));
        assertEquals(new UnitLocation.InArea(PLANET, 0), after.units().get(HYDRALISK_UNIT).location());
    }

    /**
     * bug-reports#6: every other area is full ({@code RuleId.KEY_BG_030}), so there is
     * nothing to choose. The defender used to be asked anyway, with no area to pick.
     */
    @Test
    void cloakedUnitWithEveryOtherAreaFullIsDestroyedWithoutAChoice() {
        GameStateBuilder builder = resolveSkirmishesState(
                        TreePVector.singleton(cloakPendingSkirmish()), Optional.empty())
                .planet(PLANET, 2)
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .order(ORDER, PLANET);
        List<Integer> limits = CATALOG.planets().get(new PlanetDefId(PLANET.name())).unitLimitPerArea();
        int marine = 5;
        for (int area = 1; area < limits.size(); area++) {
            for (int unit = 0; unit < limits.get(area); unit++) {
                builder.unit(new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, marine++), PLANET, area);
            }
        }

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                builder.build(), withExtraCards(GRANTS_CLOAKING_REINFORCEMENT),
                new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));

        int reason = decided.events().indexOf(
                new Event.CloakWithdrawalImpossible(ORDER, 0, BattleSide.DEFENDER, WRAITH_UNIT));
        assertTrue(reason >= 0, decided.events()::toString);
        assertEquals(new Event.UnitDestroyed(DEFENDER, WRAITH_UNIT, hit(HYDRALISK_UNIT, 5, 5)), decided.events().get(reason + 1));
        assertTrue(decided.events().stream().noneMatch(Event.CloakWithdrawalAwaited.class::isInstance));
    }

    @Test
    void withdrawCloakedUnitRefusesAnEnemyOccupiedDestination() {
        GameState state = cloakWithdrawalPendingState()
                .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 5), PLANET, 1)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, withExtraCards(GRANTS_CLOAKING_REINFORCEMENT),
                new Command.WithdrawCloakedUnit(DEFENDER, ORDER, 0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaOccupiedByEnemy(PLANET, 1, RuleId.KEY_BG_020), refused.rejection());
    }

    /**
     * {@code RuleId.MOD_BW_130}'s static clause: withdrawal destination area 1's printed limit is
     * 4; three Marines plus a printed Assist unit ({@code TERRAN_SCIENCE_VESSEL}, the defender's
     * own race's Assist unit) already occupy it, so the withdrawing Wraith would ordinarily overflow
     * it by one — but the defender owns an Assist module, and {@code ConstructionQuery
     * .effectiveUnitCountInArea} discounts the resident Science Vessel, so the withdrawal fits.
     */
    @Test
    void withdrawCloakedUnitDiscountsAResidentAssistUnitWhenTheModuleIsOwned() {
        engine.catalog.UnitDefId scienceVessel = new engine.catalog.UnitDefId("terran_science_vessel");
        GameState state = cloakWithdrawalPendingState()
                .player(playerWithModuleCounts(DEFENDER, Faction.RAYNOR,
                        HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.ASSIST, 1)))
                .unit(new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 5), PLANET, 1)
                .unit(new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 6), PLANET, 1)
                .unit(new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 7), PLANET, 1)
                .unit(new UnitId(DEFENDER, scienceVessel, 0), PLANET, 1)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, withExtraCards(GRANTS_CLOAKING_REINFORCEMENT),
                new Command.WithdrawCloakedUnit(DEFENDER, ORDER, 0, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitMoved(WRAITH_UNIT, PLANET, 1), decided.events().get(0));
    }

    /**
     * {@code RuleId.UNIT_BW_015} (BW4.2): a ground unit's own withdrawal destination may not be a
     * flying unit-limit area — Avernus Station's area 1 is the fixture's own {@code FLYING_ONLY}
     * area. The withdrawn unit here (a Marine) needn't match {@code cloakPendingSkirmish}'s own
     * printed front lines, since the restriction check fires before this skirmish's own contents
     * are ever read.
     */
    @Test
    void withdrawCloakedUnitIntoAFlyingOnlyAreaWithAGroundUnitIsRefused() {
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        UnitId groundWithdrawn = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(avernus, 3)
                .unit(groundWithdrawn, avernus, 0)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, avernus, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.singleton(withRevealedValues(cloakPendingSkirmish(), 5, 5, 6, 5)))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingCloakWithdrawal(
                                                HashTreePMap.singleton(BattleSide.DEFENDER, groundWithdrawn)))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.WithdrawCloakedUnit(DEFENDER, ORDER, 0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsUnitType(avernus, 1, RuleId.UNIT_BW_015), refused.rejection());
    }

    @Test
    void withdrawCloakedUnitRefusesWhenNoDecisionIsPending() {
        GameState state = resolveSkirmishesState(TreePVector.empty(), Optional.empty()).build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.WithdrawCloakedUnit(DEFENDER, ORDER, 0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoCloakWithdrawalPending(RuleId.KEY_BG_020), refused.rejection());
    }

    @Test
    void withdrawCloakedUnitRefusesTheSideNotOwedTheDecision() {
        GameState state = cloakWithdrawalPendingState().build();

        DecideOutcome outcome = Decider.decide(
                state, withExtraCards(GRANTS_CLOAKING_REINFORCEMENT),
                new Command.WithdrawCloakedUnit(ATTACKER, ORDER, 0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoCloakWithdrawalPending(RuleId.KEY_BG_020), refused.rejection());
    }

    // -- BTL-BG-030 (M9.5, Step 2): Command.UseStartOfBattleAbility/UseConsume/PassStartOfBattleAbilities --

    @Test
    void useStartOfBattleAbilityWithACostGrantsWholeBattleDetectorAndPaysTheCost() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(OBSERVERS_CARD), HashTreePSet.empty())
                .build();
        Map<ResourceCardId, Integer> payment = Map.of(new ResourceCardId.PermanentResourceId(ATTACKER, 1), 1);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, OBSERVERS_CARD, new Payment(payment)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(2, decided.events().size());
        Event.BattleWideDetectorGranted granted =
                assertInstanceOf(Event.BattleWideDetectorGranted.class, decided.events().get(0));
        assertEquals(BattleSide.ATTACKER, granted.side());
        assertFalse(granted.payment().isEmpty(), "the 1-gas cost is paid");
        assertEquals(new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER), decided.events().get(1));
    }

    @Test
    void useStartOfBattleAbilityRefusesAnIncorrectPayment() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(OBSERVERS_CARD), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, OBSERVERS_CARD, new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IncorrectResourcePayment(new Cost(0, 1), RuleId.RES_BG_020), refused.rejection());
    }

    @Test
    void useStartOfBattleAbilityRefusesACardNotOwned() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty()).build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, OBSERVERS_CARD, new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.PlayAreaTechnologyNotOwned(OBSERVERS_CARD, RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void useStartOfBattleAbilityWithACardReturnGrantsDetectorAndReturnsTheCardToTheDeck() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(SCANNER_SWEEP_CARD), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, SCANNER_SWEEP_CARD, new Payment(Map.of())));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.PlayAreaTechnologyReturnedToDeck(ATTACKER, SCANNER_SWEEP_CARD),
                        new Event.BattleWideDetectorGranted(ORDER, BattleSide.ATTACKER, Map.of(), Map.of()),
                        new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)),
                decided.events());

        GameState folded = Applier.applyAll(state, decided.events());
        assertFalse(folded.players().get(ATTACKER).playAreaTechnologies().contains(SCANNER_SWEEP_CARD),
                "the card leaves the play area");
        assertTrue(folded.players().get(ATTACKER).technologyDeck().contains(SCANNER_SWEEP_CARD),
                "and returns to the Technology deck");
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, folded.flow().stack().get(0));
        assertEquals(HashTreePSet.singleton(BattleSide.ATTACKER), frame.battleWideDetector());
    }

    @Test
    void useStartOfBattleAbilityRefusesACardWhoseOwnAbilityIsNotAStartOfBattleDetectorGrant() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(CONSUME_CARD), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, CONSUME_CARD, new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotAStartOfBattleAbility(CONSUME_CARD, RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void useStartOfBattleAbilityRefusesOutOfTurn() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.singleton(OBSERVERS_CARD))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(DEFENDER, ORDER, OBSERVERS_CARD, new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.BTL_BG_030), refused.rejection());
    }

    // -- D4 (BW9.9), Step 2: Command.UseStartOfBattleAbility/ChooseStartOfBattleForcedDestroyTarget
    // for AbilityTiming.START_OF_BATTLE (Charon Boosters/Leg Enhancements' own shape) --

    /**
     * D4 (BW9.9): using a {@code START_OF_BATTLE}-timed {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} pauses on {@link
     * Event.StartOfBattleForcedDestroyChoiceAwaited} rather than closing Step 2's turn cycle, when
     * the opponent has a live candidate in the contested area.
     */
    @Test
    void useStartOfBattleAbilityForcesDestroyPausesWhenTheOpponentHasACandidate() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(FORCES_DESTROY_START_OF_BATTLE_CARD), HashTreePSet.empty())
                .build();
        Catalog testCatalog = withExtraCards(FORCES_DESTROY_START_OF_BATTLE_TECH);

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.UseStartOfBattleAbility(
                        ATTACKER, ORDER, FORCES_DESTROY_START_OF_BATTLE_CARD, new Payment(Map.of())));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.StartOfBattleForcedDestroyChoiceAwaited(ORDER, BattleSide.ATTACKER, Optional.empty())),
                decided.events());
    }

    /**
     * Bugfix regression (found during BW9.11's own review): once a {@code START_OF_BATTLE}-timed
     * forced-destroy trigger pauses, {@code Frame.BattleFrame.awaiting} is deliberately left
     * pointing at the ability's own owner — the turn only really closes once the opponent resolves
     * {@code Command.ChooseStartOfBattleForcedDestroyTarget}. Before this fix, nothing checked
     * {@code frame.pending()}, so the ability owner could submit a second Step-2 action (here,
     * simply passing) while his own trigger's casualty choice was still unresolved, wrongly
     * advancing {@code awaiting} to the defender out from under the still-open pause — silently
     * granting a second start-of-battle action in violation of {@code BTL-BG-030}'s one-per-battle
     * cap.
     */
    @Test
    void useStartOfBattleAbilityRefusesASecondActionWhileAForcedDestroyChoiceIsStillPending() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(FORCES_DESTROY_START_OF_BATTLE_CARD), HashTreePSet.empty())
                .build();
        Catalog testCatalog = withExtraCards(FORCES_DESTROY_START_OF_BATTLE_TECH);

        DecideOutcome pauseOutcome = Decider.decide(
                state, testCatalog, new Command.UseStartOfBattleAbility(
                        ATTACKER, ORDER, FORCES_DESTROY_START_OF_BATTLE_CARD, new Payment(Map.of())));
        DecideOutcome.Decided paused = assertInstanceOf(DecideOutcome.Decided.class, pauseOutcome);
        GameState afterPause = Applier.applyAll(state, paused.events());

        DecideOutcome passOutcome = Decider.decide(
                afterPause, testCatalog, new Command.PassStartOfBattleAbilities(ATTACKER, ORDER));
        DecideOutcome.Refused passRefused = assertInstanceOf(DecideOutcome.Refused.class, passOutcome);
        assertEquals(
                new Rejection.StartOfBattleForcedDestroyChoicePending(RuleId.BTL_BG_030), passRefused.rejection());

        DecideOutcome secondUseOutcome = Decider.decide(
                afterPause, testCatalog, new Command.UseStartOfBattleAbility(
                        ATTACKER, ORDER, FORCES_DESTROY_START_OF_BATTLE_CARD, new Payment(Map.of())));
        DecideOutcome.Refused secondUseRefused = assertInstanceOf(DecideOutcome.Refused.class, secondUseOutcome);
        assertEquals(
                new Rejection.StartOfBattleForcedDestroyChoicePending(RuleId.BTL_BG_030), secondUseRefused.rejection());
    }

    /**
     * D4 (BW9.9): the same ability fizzles silently, with no pause and no destroy, straight into
     * {@code closeStartOfBattleTurn} — the opponent's own contested-area pool is empty (his only
     * unit sits on a different planet) — the slot is still consumed (D1) exactly as if a Detector
     * grant had been used.
     */
    @Test
    void useStartOfBattleAbilityForcesDestroyFizzlesWhenTheOpponentHasNoUnitsInTheContestedArea() {
        List<CardId> attackerDraw = List.of(new CardId(9101), new CardId(9102), new CardId(9103), new CardId(9104));
        List<CardId> defenderDraw = List.of(new CardId(9111), new CardId(9112), new CardId(9113), new CardId(9114));
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(playerWithPlayAreaTech(
                        ATTACKER, Faction.OVERMIND, attackerDraw, HashTreePSet.singleton(FORCES_DESTROY_START_OF_BATTLE_CARD)))
                .player(playerWithPlayAreaTech(DEFENDER, Faction.RAYNOR, defenderDraw, HashTreePSet.empty()))
                .planet(PLANET, 2)
                .planet(OTHER_PLANET, 1)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, OTHER_PLANET, 0)
                .build();
        Catalog testCatalog = withExtraCards(FORCES_DESTROY_START_OF_BATTLE_TECH);

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.UseStartOfBattleAbility(
                        ATTACKER, ORDER, FORCES_DESTROY_START_OF_BATTLE_CARD, new Payment(Map.of())));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)), decided.events());
    }

    /**
     * {@code Frame.BattleFrame} at {@code START_OF_BATTLE_ABILITIES} with a {@code
     * PendingBattleDecision.StartOfBattleForcedDestroy(ATTACKER)} already open — the fixture every
     * {@code Command.ChooseStartOfBattleForcedDestroyTarget} resolution/rejection test below needs.
     */
    private static GameState pendingStartOfBattleForcedDestroyState() {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(playerWithPlayAreaTech(
                        ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(FORCES_DESTROY_START_OF_BATTLE_CARD)))
                .player(playerWithPlayAreaTech(DEFENDER, Faction.RAYNOR, List.of(), HashTreePSet.empty()))
                .planet(PLANET, 2)
                .planet(OTHER_PLANET, 1)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withPending(Optional.of(new PendingBattleDecision.StartOfBattleForcedDestroy(BattleSide.ATTACKER, Optional.empty()))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, OTHER_PLANET, 0)
                .build();
    }

    /**
     * D4 (BW9.9): the opponent destroys his own chosen candidate, {@link
     * Event.StartOfBattleForcedDestroyResolved} closes the pause, then Step 2's own turn cycle
     * continues exactly as {@code Command.UseStartOfBattleAbility}'s own tail does (the ability
     * owner, {@code ATTACKER}, just acted, so {@code awaiting} hands to {@code DEFENDER}).
     */
    @Test
    void chooseStartOfBattleForcedDestroyTargetDestroysTheChosenUnitAndContinuesStepTwo() {
        GameState state = pendingStartOfBattleForcedDestroyState();
        Catalog testCatalog = withExtraCards(FORCES_DESTROY_START_OF_BATTLE_TECH);

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.ChooseStartOfBattleForcedDestroyTarget(DEFENDER, ORDER, DEFENDER_UNIT));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, cardEffect(ATTACKER, 9051)),
                        new Event.StartOfBattleForcedDestroyResolved(ORDER),
                        new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)),
                decided.events());
    }

    @Test
    void chooseStartOfBattleForcedDestroyTargetRejectsWhenNoChoiceIsPending() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty()).build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseStartOfBattleForcedDestroyTarget(DEFENDER, ORDER, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoStartOfBattleForcedDestroyChoicePending(RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void chooseStartOfBattleForcedDestroyTargetRejectsTheAbilityOwnersOwnAttempt() {
        GameState state = pendingStartOfBattleForcedDestroyState();
        Catalog testCatalog = withExtraCards(FORCES_DESTROY_START_OF_BATTLE_TECH);

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.ChooseStartOfBattleForcedDestroyTarget(ATTACKER, ORDER, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(DEFENDER, ATTACKER, RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void chooseStartOfBattleForcedDestroyTargetRejectsATargetOutsideTheCandidateSet() {
        GameState state = pendingStartOfBattleForcedDestroyState();
        Catalog testCatalog = withExtraCards(FORCES_DESTROY_START_OF_BATTLE_TECH);

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.ChooseStartOfBattleForcedDestroyTarget(DEFENDER, ORDER, ATTACKER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotAnEligibleCasualty(ATTACKER_UNIT, RuleId.BTL_BG_030), refused.rejection());
    }

    /**
     * D4 (BW9.9): {@code Event.StartOfBattleForcedDestroyChoiceAwaited}'s own fold installs the new
     * top-level pending variant — mirrors {@code applyForcedDestroyChoiceAwaitedInstallsThePendingFacet}'s
     * own Step-7 shape.
     */
    @Test
    void applyStartOfBattleForcedDestroyChoiceAwaitedInstallsThePendingFacet() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty()).build();

        GameState folded =
                Applier.apply(state, new Event.StartOfBattleForcedDestroyChoiceAwaited(ORDER, BattleSide.ATTACKER, Optional.empty()));

        Frame.BattleFrame frame = (Frame.BattleFrame) folded.flow().stack().get(0);
        assertEquals(
                Optional.of(new PendingBattleDecision.StartOfBattleForcedDestroy(BattleSide.ATTACKER, Optional.empty())),
                frame.pendingStartOfBattleForcedDestroy());
    }

    /**
     * D4 (BW9.9): unlike {@code Event.RechargeChoiceResolved}'s own no-op sibling, {@code
     * Event.StartOfBattleForcedDestroyResolved} must clear {@code pending} itself — Step 2 has no
     * later terminal event that would otherwise do it.
     */
    @Test
    void applyStartOfBattleForcedDestroyResolvedClearsThePendingFacet() {
        GameState state = pendingStartOfBattleForcedDestroyState();

        GameState folded = Applier.apply(state, new Event.StartOfBattleForcedDestroyResolved(ORDER));

        Frame.BattleFrame frame = (Frame.BattleFrame) folded.flow().stack().get(0);
        assertEquals(Optional.empty(), frame.pending());
    }

    // -- BW9.11: real-card gating for Ability.ForcesOpponentToDestroyMatchingUnit's own
    // requiredSide/requiredOwnUnitPresent (Charon Boosters/Leg Enhancements), distinct from D2's
    // predicate gate on which of the opponent's own units are legal targets --

    private static final UnitId GOLIATH_UNIT = new UnitId(DEFENDER, CatalogFixtures.TERRAN_GOLIATH, 0);
    private static final UnitId ATTACKER_MUTALISK_UNIT = new UnitId(ATTACKER, CatalogFixtures.ZERG_MUTALISK, 0);
    private static final UnitId ATTACKER_ZEALOT_UNIT = new UnitId(ATTACKER, CatalogFixtures.PROTOSS_ZEALOT, 0);
    private static final UnitId ATTACKER_ZEALOT_UNIT_2 = new UnitId(ATTACKER, CatalogFixtures.PROTOSS_ZEALOT, 1);

    /**
     * BW9.11 (D1): Charon Boosters' own printed "if you are the defender" clause refuses outright,
     * consuming no slot, when its owner is instead the attacker — even though he also controls a
     * Goliath, proving the two gates are checked independently.
     */
    @Test
    void useStartOfBattleAbilityRefusesCharonBoostersWhenTheOwnerIsNotTheDefender() {
        CardId charonBoosters = techCardNamed(Faction.RAYNOR, "Charon Boosters");
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(charonBoosters), HashTreePSet.empty())
                .broodWar(true)
                .unit(new UnitId(ATTACKER, CatalogFixtures.TERRAN_GOLIATH, 0), PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, charonBoosters, new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ForcedDestroyAbilityWrongBattleSide(RuleId.BTL_BG_030), refused.rejection());
    }

    /**
     * BW9.11 (D1): the defender may not use Charon Boosters without a Goliath present, even though
     * the battle-side gate is satisfied.
     */
    @Test
    void useStartOfBattleAbilityRefusesCharonBoostersWithoutAGoliathPresent() {
        CardId charonBoosters = techCardNamed(Faction.RAYNOR, "Charon Boosters");
        GameState state = startOfBattleState(
                        BattleSide.DEFENDER, HashTreePSet.empty(), HashTreePSet.singleton(charonBoosters))
                .broodWar(true)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(DEFENDER, ORDER, charonBoosters, new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ForcedDestroyAbilityRequiredUnitAbsent(RuleId.BTL_BG_030), refused.rejection());
    }

    /**
     * BW9.11 (D1/D2): both gates satisfied — the defender controls a Goliath — and the attacker has
     * a flying unit in the contested area, so the real card pauses exactly like BW9.9's synthetic
     * fixture did.
     */
    @Test
    void useStartOfBattleAbilityCharonBoostersPausesWhenBothGatesAreSatisfied() {
        CardId charonBoosters = techCardNamed(Faction.RAYNOR, "Charon Boosters");
        GameState state = startOfBattleState(
                        BattleSide.DEFENDER, HashTreePSet.empty(), HashTreePSet.singleton(charonBoosters))
                .broodWar(true)
                .unit(GOLIATH_UNIT, PLANET, 0)
                .unit(ATTACKER_MUTALISK_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(DEFENDER, ORDER, charonBoosters, new Payment(Map.of())));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.StartOfBattleForcedDestroyChoiceAwaited(ORDER, BattleSide.DEFENDER, Optional.empty())),
                decided.events());
    }

    /**
     * BW9.11 (D1): Leg Enhancements' own printed "if you are the attacker" clause refuses outright
     * when its owner is instead the defender.
     */
    @Test
    void useStartOfBattleAbilityRefusesLegEnhancementsWhenTheOwnerIsNotTheAttacker() {
        CardId legEnhancements = techCardNamed(Faction.TASSADAR, "Leg Enhancements");
        GameState state = startOfBattleState(
                        BattleSide.DEFENDER, HashTreePSet.empty(), HashTreePSet.singleton(legEnhancements))
                .broodWar(true)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(DEFENDER, ORDER, legEnhancements, new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ForcedDestroyAbilityWrongBattleSide(RuleId.BTL_BG_030), refused.rejection());
    }

    /**
     * BW9.11 (D1/D2): the printed "if you are the attacker" gate is satisfied, but zero live
     * Zealots make every candidate's cost-vs-count comparison false — the ability fizzles straight
     * into {@code closeStartOfBattleTurn} exactly as a Detector grant would, needing no dedicated
     * own-unit-presence field (unlike Charon Boosters).
     */
    @Test
    void useStartOfBattleAbilityLegEnhancementsFizzlesWithNoLiveZealots() {
        CardId legEnhancements = techCardNamed(Faction.TASSADAR, "Leg Enhancements");
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(legEnhancements), HashTreePSet.empty())
                .broodWar(true)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, legEnhancements, new Payment(Map.of())));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)), decided.events());
    }

    /**
     * BW9.11 (D1/D2): with two live Zealots, the defender's Marine (printed cost 1) is a legal
     * candidate (1 < 2) — the real card pauses exactly like Charon Boosters' own instance.
     */
    @Test
    void useStartOfBattleAbilityLegEnhancementsPausesWhenACandidateCostsLessThanTheZealotCount() {
        CardId legEnhancements = techCardNamed(Faction.TASSADAR, "Leg Enhancements");
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(legEnhancements), HashTreePSet.empty())
                .broodWar(true)
                .unit(ATTACKER_ZEALOT_UNIT, PLANET, 0)
                .unit(ATTACKER_ZEALOT_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, legEnhancements, new Payment(Map.of())));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.StartOfBattleForcedDestroyChoiceAwaited(ORDER, BattleSide.ATTACKER, Optional.empty())),
                decided.events());
    }

    /**
     * BW9.11: {@code BTL-BG-030}'s one-ability-per-side cap, proved with a real card — once the
     * attacker has already used (or declined) his own start-of-battle turn ({@code
     * Frame.BattleFrame.awaiting} moved to the defender), a second attempt with a different card he
     * also owns (here Leg Enhancements) is refused out of turn exactly like {@link
     * #useStartOfBattleAbilityRefusesOutOfTurn}'s own base-game instance — the slot, not the card,
     * is what's capped.
     */
    @Test
    void useStartOfBattleAbilityRefusesASecondBroodWarAbilityAfterTheSlotIsAlreadyConsumed() {
        CardId legEnhancements = techCardNamed(Faction.TASSADAR, "Leg Enhancements");
        GameState state = startOfBattleState(
                        BattleSide.DEFENDER, HashTreePSet.singleton(legEnhancements), HashTreePSet.empty())
                .broodWar(true)
                .unit(ATTACKER_ZEALOT_UNIT, PLANET, 0)
                .unit(ATTACKER_ZEALOT_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, legEnhancements, new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(DEFENDER, ATTACKER, RuleId.BTL_BG_030), refused.rejection());
    }

    // -- BW9.12: Command.UseStartOfBattleAbility for Ability.DrawsCombatCardsIfUnitPresent (Restoration) --

    private static final UnitId ATTACKER_MEDIC_UNIT = new UnitId(ATTACKER, CatalogFixtures.TERRAN_MEDIC, 0);
    private static final UnitId DEFENDER_MEDIC_UNIT = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MEDIC, 0);

    @Test
    void useStartOfBattleAbilityRestorationDrawsOneExtraCombatCardWithAMedicPresent() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(RESTORATION_CARD), HashTreePSet.empty())
                .unit(ATTACKER_MEDIC_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, RESTORATION_CARD, new Payment(Map.of())));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardsDrawn drawn = assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(0));
        assertEquals(ATTACKER, drawn.player());
        assertEquals(1, drawn.hand().size());
        assertEquals(new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER), decided.events().get(1));
    }

    @Test
    void useStartOfBattleAbilityRestorationRefusesWithoutAMedicPresent() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(RESTORATION_CARD), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(ATTACKER, ORDER, RESTORATION_CARD, new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RestorationRequiresUnitPresent(RuleId.BTL_BG_030), refused.rejection());
    }

    /**
     * The same regression shape {@code useConsumeAsTheDefenderClosingStepTwoDoesNotLoseItsOwnDrawToStepThrees}
     * proves for Consume: when Restoration is the side that closes Step 2 (always the defender, per
     * {@code BTL-BG-030}'s attacker-then-defender order), the immediately-following Step 3 draw must
     * read the defender's own post-Restoration-draw pile, not {@code state}'s stale pre-draw one.
     */
    @Test
    void useStartOfBattleAbilityRestorationAsTheDefenderClosingStepTwoDoesNotLoseItsOwnDrawToStepThrees() {
        GameState state = startOfBattleState(
                        BattleSide.DEFENDER, HashTreePSet.empty(), HashTreePSet.singleton(RESTORATION_CARD))
                .unit(DEFENDER_MEDIC_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseStartOfBattleAbility(DEFENDER, ORDER, RESTORATION_CARD, new Payment(Map.of())));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardsDrawn restorationDraw = assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(0));
        assertEquals(DEFENDER, restorationDraw.player());
        assertEquals(1, restorationDraw.hand().size());
        assertEquals(3, restorationDraw.combatCardDrawPile().size(), "one card left after Restoration's own 1-card draw");

        Event.CombatCardsDrawn stepThreeDefenderDraw = assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(3));
        assertEquals(DEFENDER, stepThreeDefenderDraw.player());
        assertEquals(2, stepThreeDefenderDraw.hand().size(), "cumulative: Restoration's own 1 plus Step 3's own 1");
        assertTrue(stepThreeDefenderDraw.hand().containsAll(restorationDraw.hand()),
                "Restoration's own drawn card must still be in hand, not overwritten by a re-derived draw");
        assertEquals(2, stepThreeDefenderDraw.combatCardDrawPile().size());
    }

    private static final UnitId DEFILER_UNIT = new UnitId(ATTACKER, CatalogFixtures.ZERG_DEFILER, 0);
    private static final UnitId DEFENDER_DEFILER_UNIT = new UnitId(DEFENDER, CatalogFixtures.ZERG_DEFILER, 0);

    @Test
    void useConsumeDestroysAChosenUnitToDrawCombatCards() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(CONSUME_CARD), HashTreePSet.empty())
                .unit(DEFILER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseConsume(ATTACKER, ORDER, CONSUME_CARD, Optional.of(DEFILER_UNIT)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitDestroyed(ATTACKER, DEFILER_UNIT, cardEffect(ATTACKER, 25)), decided.events().get(0));
        Event.CombatCardsDrawn drawn = assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(1));
        assertEquals(ATTACKER, drawn.player());
        assertEquals(3, drawn.hand().size());
        assertEquals(new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER), decided.events().get(2));
    }

    @Test
    void useConsumeDestroysAWorkerWhenNoUnitIsChosen() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(CONSUME_CARD), HashTreePSet.empty())
                .unit(DEFILER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseConsume(ATTACKER, ORDER, CONSUME_CARD, Optional.empty()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.WorkerDestroyed(ATTACKER), decided.events().get(0));
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor, Decision D12): a player may choose to Consume his
     * own hero — the same "destroys one of the player's own units there" Consume already offers for
     * anything else — and the retaliation still fires. Proves {@code
     * Decider#appendHeroRetaliationTriggers}'s own ordering choice for real: {@code
     * Event.HeroRetaliationPending} must land <em>after</em> the {@code Event.CombatCardsDrawn}/
     * {@code Event.BattleSideAwaited} tail this same {@code decide} call also produces, not
     * immediately after the {@code Event.UnitDestroyed} that triggered it — inserting it any earlier
     * would push {@code Frame.HeroRetaliationFrame} out from under {@code
     * BattleAbilityDecider#closeStartOfBattleTurn}'s own {@code replaceBattleFrame}-style folds.
     */
    @Test
    void useConsumeDestroyingGantrithorTriggersHisOwnRetaliation() {
        UnitId gantrithor = new UnitId(ATTACKER, CatalogFixtures.PROTOSS_CARRIER, 0);
        UnitId defenderElsewhere = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 1);
        List<CardId> attackerDraw = List.of(new CardId(9101), new CardId(9102), new CardId(9103), new CardId(9104));
        List<CardId> defenderDraw = List.of(new CardId(9111), new CardId(9112), new CardId(9113), new CardId(9114));
        Player attacker = new Player(
                ATTACKER, Faction.TASSADAR, 0, new WorkerPool(1, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.from(attackerDraw), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.singleton(CONSUME_CARD), false, HashTreePMap.empty(),
                HashTreePSet.singleton(GANTRITHOR), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(attacker)
                .player(playerWithPlayAreaTech(DEFENDER, Faction.RAYNOR, defenderDraw, HashTreePSet.empty()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .heroUnit(gantrithor, PLANET, 0, GANTRITHOR)
                .unit(DEFILER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(defenderElsewhere, PLANET, 1)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseConsume(ATTACKER, ORDER, CONSUME_CARD, Optional.of(gantrithor)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitDestroyed(ATTACKER, gantrithor, cardEffect(ATTACKER, 25)), decided.events().get(0));
        assertTrue(decided.events().contains(new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)));
        assertEquals(
                new Event.HeroRetaliationPending(ATTACKER, gantrithor, PLANET),
                decided.events().get(decided.events().size() - 1),
                "appended last, after every other event this same decide() call produces");

        GameState next = Applier.applyAll(state, decided.events());
        assertInstanceOf(Frame.HeroRetaliationFrame.class, next.flow().stack().get(0));
    }

    /**
     * Mirrors {@link #useConsumeDestroyingGantrithorTriggersHisOwnRetaliation}, but with no enemy
     * unit/base/installation anywhere on {@code PLANET}: {@code Event.HeroRetaliationImpossible}
     * instead, no frame pushed, {@code Frame.BattleFrame} still directly on top afterward.
     */
    @Test
    void useConsumeDestroyingGantrithorWithNoEnemyOnThePlanetEmitsImpossibleInstead() {
        UnitId gantrithor = new UnitId(ATTACKER, CatalogFixtures.PROTOSS_CARRIER, 0);
        List<CardId> attackerDraw = List.of(new CardId(9101), new CardId(9102), new CardId(9103), new CardId(9104));
        Player attacker = new Player(
                ATTACKER, Faction.TASSADAR, 0, new WorkerPool(1, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.from(attackerDraw), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.singleton(CONSUME_CARD), false, HashTreePMap.empty(),
                HashTreePSet.singleton(GANTRITHOR), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(attacker)
                .player(playerWithPlayAreaTech(DEFENDER, Faction.RAYNOR, List.of(), HashTreePSet.empty()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .heroUnit(gantrithor, PLANET, 0, GANTRITHOR)
                .unit(DEFILER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseConsume(ATTACKER, ORDER, CONSUME_CARD, Optional.of(gantrithor)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                new Event.HeroRetaliationImpossible(ATTACKER, gantrithor, PLANET),
                decided.events().get(decided.events().size() - 1));

        GameState next = Applier.applyAll(state, decided.events());
        assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
    }

    private static final LeadershipCardId GANTRITHOR = new LeadershipCardId(Faction.TASSADAR, Stage.II, 1);

    /**
     * A regression for a real bug this milestone's own implementation caught: when Consume is the
     * side that closes Step 2 (always the defender, per {@code BTL-BG-030}'s attacker-then-defender
     * order), the immediately-following Step 3 draw must read the defender's own post-Consume-draw
     * pile, not {@code state}'s stale pre-draw one — otherwise Step 3 would re-derive from the same
     * un-drawn pile and hand back cards Consume's own draw already took, silently losing them once
     * {@code Applier} folds the later {@code Event.CombatCardsDrawn} over the earlier one.
     */
    @Test
    void useConsumeAsTheDefenderClosingStepTwoDoesNotLoseItsOwnDrawToStepThrees() {
        GameState state = startOfBattleState(
                        BattleSide.DEFENDER, HashTreePSet.empty(), HashTreePSet.singleton(CONSUME_CARD))
                .unit(DEFENDER_DEFILER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseConsume(DEFENDER, ORDER, CONSUME_CARD, Optional.of(DEFENDER_DEFILER_UNIT)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardsDrawn consumeDraw = assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(1));
        assertEquals(DEFENDER, consumeDraw.player());
        assertEquals(3, consumeDraw.hand().size());
        assertEquals(1, consumeDraw.combatCardDrawPile().size(), "one card (9114) left after Consume's own 3-card draw");

        // Step 3's own draw (a non-Protoss defender draws just one card) must continue from
        // Consume's own post-draw pile (the single remaining 9114) rather than re-deriving from
        // state's stale, pre-Consume 4-card pile: the buggy version would see all 4 cards still
        // undrawn from that stale pile and duplicate three of Consume's own cards into this event's
        // hand instead of the real one, or spuriously reshuffle an empty discard pile.
        Event.CombatCardsDrawn stepThreeDefenderDraw = assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(4));
        assertEquals(DEFENDER, stepThreeDefenderDraw.player());
        assertEquals(4, stepThreeDefenderDraw.hand().size(), "cumulative: Consume's own 3 plus Step 3's own 1");
        assertTrue(stepThreeDefenderDraw.hand().containsAll(consumeDraw.hand()),
                "Consume's own drawn cards must still be in hand, not overwritten by a re-derived draw");
        assertTrue(stepThreeDefenderDraw.combatCardDrawPile().isEmpty(), "every card was drawn, none left");
        assertTrue(stepThreeDefenderDraw.discardPile().isEmpty(),
                "no reshuffle was needed: exactly one real card remained for Step 3's own one-card draw");
    }

    @Test
    void useConsumeRefusesWithoutTheRequiredUnitPresent() {
        GameState state = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(CONSUME_CARD), HashTreePSet.empty())
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseConsume(ATTACKER, ORDER, CONSUME_CARD, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ConsumeRequiresUnitPresent(RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void useConsumeRefusesWhenNoWorkersAreAvailable() {
        GameState withNoDefiler = startOfBattleState(
                        BattleSide.ATTACKER, HashTreePSet.singleton(CONSUME_CARD), HashTreePSet.empty())
                .unit(DEFILER_UNIT, PLANET, 0)
                .build();
        Player attacker = withNoDefiler.players().get(ATTACKER);
        Player noWorkers = new Player(
                attacker.id(), attacker.faction(), attacker.conquestPoints(), new WorkerPool(0, 0, HashTreePMap.empty()),
                attacker.buildingLevels(), attacker.moduleCounts(), attacker.combatCardDrawPile(), attacker.hand(),
                attacker.discardPile(), attacker.technologyDeck(), attacker.playAreaTechnologies(), attacker.eliminated(), HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameState(
                withNoDefiler.flow(), withNoDefiler.rng(), withNoDefiler.ruleset(),
                withNoDefiler.players().plus(ATTACKER, noWorkers), withNoDefiler.planets(), withNoDefiler.routes(),
                withNoDefiler.units(), withNoDefiler.orders(), withNoDefiler.orderStacks(), withNoDefiler.bases(),
                withNoDefiler.installations(), withNoDefiler.transports(), withNoDefiler.resourceCards(), withNoDefiler.eventCards(),
                withNoDefiler.eventDeck(), withNoDefiler.guardTokens(), withNoDefiler.conquestPointTokens());

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseConsume(ATTACKER, ORDER, CONSUME_CARD, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoWorkersAvailable(RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void passStartOfBattleAbilitiesHandsOffToTheDefenderThenClosesIntoStepThree() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty()).build();

        DecideOutcome.Decided attackerPass = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.PassStartOfBattleAbilities(ATTACKER, ORDER)));
        assertEquals(List.of(new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)), attackerPass.events());
        GameState afterAttackerPass = Applier.applyAll(state, attackerPass.events());

        DecideOutcome outcome =
                Decider.decide(afterAttackerPass, CATALOG, new Command.PassStartOfBattleAbilities(DEFENDER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(BattleStep.DRAW_COMBAT_CARDS, ((Event.BattleStepAdvanced) decided.events().get(0)).step());
        assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(1));
        assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(2));
        assertEquals(BattleStep.ESTABLISH_SKIRMISHES, ((Event.BattleStepAdvanced) decided.events().get(3)).step());
    }

    // -- M11.1 (Step 2): Command.UseEventCardStartOfBattleAbility/UseRetreatEventCard --

    @Test
    void useEventCardStartOfBattleAbilityGrantsWholeBattleBonusAndDiscardsTheCard() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty())
                .eventCard(FLAWLESS_DEFENSE_PLAN_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UseEventCardStartOfBattleAbility(ATTACKER, ORDER, FLAWLESS_DEFENSE_PLAN_CARD));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDiscardedFromPlayArea(ATTACKER, FLAWLESS_DEFENSE_PLAN_CARD),
                        new Event.BattleWideBonusGranted(
                                ORDER, BattleSide.ATTACKER, FLAWLESS_DEFENSE_PLAN_CARD,
                                new Ability.GrantsBattleWideBonus(0, 2)),
                        new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)),
                decided.events());

        GameState folded = Applier.applyAll(state, decided.events());
        EventCardLocation location = folded.eventCards().get(FLAWLESS_DEFENSE_PLAN_CARD).location();
        assertInstanceOf(EventCardLocation.Discarded.class, location);
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, folded.flow().stack().get(0));
        assertEquals(
                new Ability.GrantsBattleWideBonus(0, 2), frame.battleWideBonus().get(BattleSide.ATTACKER));
    }

    @Test
    void useEventCardStartOfBattleAbilityImposesTheCardPlayConstraintOnTheOpponent() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty())
                .eventCard(ADVANCED_RECONNAISSANCE_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UseEventCardStartOfBattleAbility(ATTACKER, ORDER, ADVANCED_RECONNAISSANCE_CARD));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDiscardedFromPlayArea(ATTACKER, ADVANCED_RECONNAISSANCE_CARD),
                        new Event.CardPlayConstraintImposed(ORDER, BattleSide.DEFENDER, ADVANCED_RECONNAISSANCE_CARD),
                        new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)),
                decided.events());

        GameState folded = Applier.applyAll(state, decided.events());
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, folded.flow().stack().get(0));
        assertEquals(Optional.of(BattleSide.DEFENDER), frame.mustPlayCardsFirstFaceUp());
    }

    @Test
    void useEventCardStartOfBattleAbilityRefusesACardNotInPlayArea() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty()).build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UseEventCardStartOfBattleAbility(ATTACKER, ORDER, FLAWLESS_DEFENSE_PLAN_CARD));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.EventCardNotInPlayArea(FLAWLESS_DEFENSE_PLAN_CARD, RuleId.BTL_BG_030),
                refused.rejection());
    }

    @Test
    void useEventCardStartOfBattleAbilityRefusesACardOwnedBySomeoneElse() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty())
                .eventCard(FLAWLESS_DEFENSE_PLAN_CARD, new EventCardLocation.InPlayArea(DEFENDER))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UseEventCardStartOfBattleAbility(ATTACKER, ORDER, FLAWLESS_DEFENSE_PLAN_CARD));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.EventCardNotInPlayArea(FLAWLESS_DEFENSE_PLAN_CARD, RuleId.BTL_BG_030),
                refused.rejection());
    }

    @Test
    void useEventCardStartOfBattleAbilityRefusesACardWhoseAbilityIsNotThisCommandsShape() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty())
                .eventCard(RETREAT_EVENT_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseEventCardStartOfBattleAbility(ATTACKER, ORDER, RETREAT_EVENT_CARD));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotAStartOfBattleEventCardAbility(RETREAT_EVENT_CARD, RuleId.BTL_BG_030),
                refused.rejection());
    }

    @Test
    void useEventCardStartOfBattleAbilityRefusesOutOfTurn() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty())
                .eventCard(FLAWLESS_DEFENSE_PLAN_CARD, new EventCardLocation.InPlayArea(DEFENDER))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UseEventCardStartOfBattleAbility(DEFENDER, ORDER, FLAWLESS_DEFENSE_PLAN_CARD));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.BTL_BG_030), refused.rejection());
    }

    /**
     * (M11.1, Retreat): {@code ATTACKER} discards his own Retreat card, canceling the battle before
     * Step 3's draw ever happens; both of his own units in the contested area move to area 1 of the
     * same planet (well within its own unit limit — no destruction here, see {@link
     * #useRetreatEventCardDestroysUnitsInExcessOfTheDestinationsUnitLimit} for that case). {@code
     * ATTACKER} is Terran (Raynor) specifically so {@code BTL-BG-340}'s Zerg healing draw doesn't
     * complicate this event list.
     */
    @Test
    void useRetreatEventCardCancelsTheBattleAndMovesAllUnitsToTheChosenArea() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.RAYNOR, List.of(), List.of()))
                .player(player(DEFENDER, Faction.TASSADAR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .eventCard(RETREAT_EVENT_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(ATTACKER, ORDER, RETREAT_EVENT_CARD, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDiscardedFromPlayArea(ATTACKER, RETREAT_EVENT_CARD),
                        new Event.UnitMoved(ATTACKER_UNIT, PLANET, 1),
                        new Event.UnitMoved(ATTACKER_UNIT_2, PLANET, 1),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * (M11.1, Retreat): Pridewater's area 1 (printed unit limit 4) already holds 3 of {@code
     * ATTACKER}'s own units, leaving room for only 1 more — of the 2 retreating from the contested
     * area, the first (in {@code BattleQuery.unitsInContestedArea}'s deterministic order) fits and
     * the second is destroyed instead, the same capacity-vs-destroy shape {@code Command.Retreat}'s
     * own Step 9 mechanic already uses.
     */
    @Test
    void useRetreatEventCardDestroysUnitsInExcessOfTheDestinationsUnitLimit() {
        UnitId preexisting1 = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 2);
        UnitId preexisting2 = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 3);
        UnitId preexisting3 = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 4);
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.RAYNOR, List.of(), List.of()))
                .player(player(DEFENDER, Faction.TASSADAR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(preexisting1, PLANET, 1)
                .unit(preexisting2, PLANET, 1)
                .unit(preexisting3, PLANET, 1)
                .eventCard(RETREAT_EVENT_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(ATTACKER, ORDER, RETREAT_EVENT_CARD, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDiscardedFromPlayArea(ATTACKER, RETREAT_EVENT_CARD),
                        new Event.UnitMoved(ATTACKER_UNIT, PLANET, 1),
                        new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT_2, couldNotLeave(UnitLossCause.Obstacle.AREA_FULL)),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * {@code RuleId.MOD_BW_130}'s static clause: the exact fixture above, but one of the three
     * preexisting residents is a printed Assist unit ({@code ZERG_QUEEN}) and the attacker owns an
     * Assist module — {@code ConstructionQuery.effectiveUnitCountInArea} discounts it, so both
     * retreating units fit without either being destroyed.
     */
    @Test
    void useRetreatEventCardDiscountsAResidentAssistUnitWhenTheModuleIsOwned() {
        UnitId preexisting1 = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 2);
        UnitId preexisting2 = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 3);
        UnitId preexistingQueen = new UnitId(ATTACKER, CatalogFixtures.ZERG_QUEEN, 0);
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(playerWithModuleCounts(ATTACKER, Faction.RAYNOR,
                        HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.ASSIST, 1)))
                .player(player(DEFENDER, Faction.TASSADAR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(preexisting1, PLANET, 1)
                .unit(preexisting2, PLANET, 1)
                .unit(preexistingQueen, PLANET, 1)
                .eventCard(RETREAT_EVENT_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(ATTACKER, ORDER, RETREAT_EVENT_CARD, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDiscardedFromPlayArea(ATTACKER, RETREAT_EVENT_CARD),
                        new Event.UnitMoved(ATTACKER_UNIT, PLANET, 1),
                        new Event.UnitMoved(ATTACKER_UNIT_2, PLANET, 1),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.UNIT_BG_010} (ui-browser#98): the attacker moved five
     * Zerglings into Pridewater's area 0 (printed unit limit 4) at {@code MOB-BG-090}'s
     * limit-plus-two, and the DEFENDER plays Retreat. Per {@code
     * docs/reference/Ambiguous_rules_HQ_revised.pdf} ("Retreat Event Card") the attacker skips
     * Steps 2-9, Step 9's retreat included, so his unit over the limit is destroyed rather than
     * left in the area for the rest of the game.
     */
    @Test
    void useRetreatEventCardByTheDefenderDestroysTheAttackersUnitsOverTheLimit() {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.RAYNOR, List.of(), List.of()))
                .player(player(DEFENDER, Faction.TASSADAR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .eventCard(RETREAT_EVENT_CARD, new EventCardLocation.InPlayArea(DEFENDER))
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.DEFENDER)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
        for (int i = 0; i < 5; i++) {
            builder.unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, i), PLANET, 0);
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(DEFENDER, ORDER, RETREAT_EVENT_CARD, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDiscardedFromPlayArea(DEFENDER, RETREAT_EVENT_CARD),
                        new Event.UnitMoved(DEFENDER_UNIT, PLANET, 1),
                        new Event.UnitDestroyed(ATTACKER, ATTACKER_UNIT, overUnitLimit()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }

    // -- bug-reports#7: the attacker chooses which of his excess units are lost --

    private static final UnitId BATTLECRUISER_HERO = new UnitId(ATTACKER, CatalogFixtures.TERRAN_BATTLECRUISER, 0);
    private static final UnitId MARINE_7 = new UnitId(ATTACKER, CatalogFixtures.TERRAN_MARINE, 7);
    private static final UnitId TANK_1 = new UnitId(ATTACKER, CatalogFixtures.TERRAN_SIEGE_TANK, 1);
    private static final UnitId TANK_2 = new UnitId(ATTACKER, CatalogFixtures.TERRAN_SIEGE_TANK, 2);
    private static final UnitId VULTURE_2 = new UnitId(ATTACKER, CatalogFixtures.TERRAN_VULTURE, 2);

    /** The reported battle: five attackers, a hero Battlecruiser among them, in Pridewater's area 0 (unit limit 4). */
    private static GameStateBuilder excessBehindARetreatCard(Player attacker) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(attacker)
                .player(player(DEFENDER, Faction.ALDARIS, List.of(), List.of()))
                .planet(PLANET, 3)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .eventCard(RETREAT_EVENT_CARD, new EventCardLocation.InPlayArea(DEFENDER))
                .order(new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0), PLANET)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.DEFENDER)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    private static GameState reportedRetreat() {
        return excessBehindARetreatCard(player(ATTACKER, Faction.MENGSK, List.of(), List.of()))
                .heroUnit(BATTLECRUISER_HERO, PLANET, 0, new LeadershipCardId(Faction.MENGSK, Stage.II, 0))
                .unit(MARINE_7, PLANET, 0)
                .unit(TANK_1, PLANET, 0)
                .unit(TANK_2, PLANET, 0)
                .unit(VULTURE_2, PLANET, 0)
                .build();
    }

    private static GameState afterDefenderPlaysRetreat(GameState state) {
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(DEFENDER, ORDER, RETREAT_EVENT_CARD, 1)));
        return Applier.applyAll(state, decided.events());
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310}: {@code
     * docs/reference/Ambiguous_rules_HQ_revised.pdf} ("Retreat Event Card") has the attacker decide
     * which excess units are destroyed. The engine took the first by type name, his hero.
     */
    @Test
    void useRetreatEventCardByTheDefenderAsksTheAttackerWhichExcessUnitIsLost() {
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                reportedRetreat(), CATALOG, new Command.UseRetreatEventCard(DEFENDER, ORDER, RETREAT_EVENT_CARD, 1)));

        assertEquals(
                List.of(
                        new Event.EventCardDiscardedFromPlayArea(DEFENDER, RETREAT_EVENT_CARD),
                        new Event.UnitMoved(DEFENDER_UNIT, PLANET, 1),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS),
                        new Event.ExcessUnitLossPending(ORDER, BattleSide.ATTACKER, 1)),
                decided.events());
    }

    /** {@code RuleId.BTL_BG_260}: only the chosen unit is destroyed, then the battle is over. */
    @Test
    void destroyExcessUnitsDestroysOnlyTheChosenUnitAndClosesTheBattle() {
        GameState state = afterDefenderPlaysRetreat(reportedRetreat());

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                state, CATALOG, new Command.DestroyExcessUnits(ATTACKER, ORDER, List.of(MARINE_7))));

        assertEquals(
                List.of(
                        new Event.UnitDestroyed(ATTACKER, MARINE_7, overUnitLimit()),
                        new Event.BattleConcluded(ORDER, PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
        assertTrue(Applier.applyAll(state, decided.events()).units().get(BATTLECRUISER_HERO).heroFrom().isPresent());
    }

    /** {@code RuleId.BTL_BG_260}: each of the attacker's five units is offered, and nothing else to either player. */
    @Test
    void legalCommandsOffersEveryExcessUnitToTheAttackerOnly() {
        GameState state = afterDefenderPlaysRetreat(reportedRetreat());
        engine.EngineImpl engine = new engine.EngineImpl(CATALOG);

        assertEquals(
                Stream.of(BATTLECRUISER_HERO, MARINE_7, TANK_1, TANK_2, VULTURE_2)
                        .map(unit -> (Command) new Command.DestroyExcessUnits(ATTACKER, ORDER, List.of(unit)))
                        .toList(),
                engine.legalCommands(state, ATTACKER).stream()
                        .filter(command -> !(command instanceof Command.Forfeit)).toList());
        assertTrue(engine.legalCommands(state, DEFENDER).stream().allMatch(Command.Forfeit.class::isInstance));
    }

    @Test
    void destroyExcessUnitsRefusesAWrongPlayerOrChoice() {
        GameState state = afterDefenderPlaysRetreat(reportedRetreat());

        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.BTL_BG_260),
                refusal(state, new Command.DestroyExcessUnits(DEFENDER, ORDER, List.of(DEFENDER_UNIT))));
        assertEquals(new Rejection.RetreatUnitCountMismatch(1, 0, RuleId.BTL_BG_260),
                refusal(state, new Command.DestroyExcessUnits(ATTACKER, ORDER, List.of())));
        assertEquals(new Rejection.RetreatUnitCountMismatch(1, 2, RuleId.BTL_BG_260),
                refusal(state, new Command.DestroyExcessUnits(ATTACKER, ORDER, List.of(MARINE_7, TANK_1))));
        assertEquals(new Rejection.UnitNotInContestedArea(DEFENDER_UNIT, PLANET, 0, RuleId.BTL_BG_260),
                refusal(state, new Command.DestroyExcessUnits(ATTACKER, ORDER, List.of(DEFENDER_UNIT))));
        assertEquals(new Rejection.NoExcessUnitLossPending(RuleId.BTL_BG_260),
                refusal(reportedRetreat(), new Command.DestroyExcessUnits(ATTACKER, ORDER, List.of(MARINE_7))));
    }

    private static Rejection refusal(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG, command)).rejection();
    }

    /** {@code RuleId.BTL_BG_260}: a hero among otherwise identical units is still worth a choice. */
    @Test
    void aHeroAmongUnitsOfItsOwnTypeIsStillAChoice() {
        GameStateBuilder builder =
                excessBehindARetreatCard(player(ATTACKER, Faction.MENGSK, List.of(), List.of()));
        UnitId hero = new UnitId(ATTACKER, CatalogFixtures.TERRAN_MARINE, 0);
        builder.heroUnit(hero, PLANET, 0, new LeadershipCardId(Faction.RAYNOR, Stage.I, 0));
        for (int i = 1; i < 5; i++) {
            builder.unit(new UnitId(ATTACKER, CatalogFixtures.TERRAN_MARINE, i), PLANET, 0);
        }

        GameState after = afterDefenderPlaysRetreat(builder.build());

        assertTrue(after.units().containsKey(hero));
        assertEquals(Optional.of(new PendingBattleDecision.ExcessUnitLoss(BattleSide.ATTACKER, 1)),
                assertInstanceOf(Frame.BattleFrame.class, after.flow().stack().get(0)).pendingExcessUnitLoss());
    }

    /**
     * {@code RuleId.MOD_BW_130}: with an Assist module one Assist unit doesn't count toward the
     * limit, so giving up the only one would leave the area over it.
     */
    @Test
    void destroyExcessUnitsRefusesGivingUpTheOnlyUncountedAssistUnit() {
        UnitId queen = new UnitId(ATTACKER, CatalogFixtures.ZERG_QUEEN, 0);
        GameStateBuilder builder = excessBehindARetreatCard(playerWithModuleCounts(
                ATTACKER, Faction.OVERMIND, HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.ASSIST, 1)))
                .unit(queen, PLANET, 0);
        for (int i = 0; i < 5; i++) {
            builder.unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, i), PLANET, 0);
        }
        GameState state = afterDefenderPlaysRetreat(builder.build());

        assertEquals(new Rejection.AreaUnitLimitExceeded(PLANET, 0, 4, RuleId.BTL_BG_260),
                refusal(state, new Command.DestroyExcessUnits(ATTACKER, ORDER, List.of(queen))));
        assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                state, CATALOG, new Command.DestroyExcessUnits(ATTACKER, ORDER, List.of(ATTACKER_UNIT))));
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310}: the same choice when an ordinary win
     * leaves the attacker over the limit with every other area held by the enemy.
     */
    @Test
    void anExcessRetreatWithNowhereToGoAsksWhichUnitIsLost() {
        GameState state = excessBehindARetreatCard(player(ATTACKER, Faction.MENGSK, List.of(), List.of()))
                .unit(DEFENDER_UNIT, PLANET, 1)
                .unit(new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 1), PLANET, 2)
                .unit(BATTLECRUISER_HERO, PLANET, 0)
                .unit(MARINE_7, PLANET, 0)
                .unit(TANK_1, PLANET, 0)
                .unit(TANK_2, PLANET, 0)
                .unit(VULTURE_2, PLANET, 0)
                .build();
        Frame.BattleFrame frame =
                new Frame.BattleFrame(BattleStep.RESOLVE_SPLASH_DAMAGE, ORDER, PLANET, 0, ATTACKER, DEFENDER);

        assertEquals(
                List.of(
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS),
                        new Event.BattleOutcomeDetermined(ORDER, BattleOutcome.ATTACKER_WINS),
                        new Event.ExcessUnitLossPending(ORDER, BattleSide.ATTACKER, 1)),
                BattleOutcomeDecider.concludeBattleOutcome(state, CATALOG, frame));
    }

    // -- ui-browser#97: the Retreat card's area restriction and survivor order --

    private static final PlanetId HYDRAX = new PlanetId(CatalogFixtures.HYDRAX.name());
    private static final UnitId HYDRALISK_0 = new UnitId(ATTACKER, CatalogFixtures.ZERG_HYDRALISK, 0);
    private static final UnitId HYDRALISK_1 = new UnitId(ATTACKER, CatalogFixtures.ZERG_HYDRALISK, 1);
    private static final UnitId MUTALISK_0 = new UnitId(ATTACKER, CatalogFixtures.ZERG_MUTALISK, 0);

    /**
     * Hydrax (Brood War): area 0 any/limit 3, area 1 flying-only/limit 2, area 2 any/limit 2 (the
     * contested area here), area 3 flying-only/limit 3. {@code attackers} start in area 2.
     */
    private static GameState hydraxRetreatCardState(UnitId... attackers) {
        return hydraxRetreatCardBuilder(attackers).build();
    }

    private static GameStateBuilder hydraxRetreatCardBuilder(UnitId... attackers) {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameStateBuilder builder = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(HYDRAX, 4)
                .unit(DEFENDER_UNIT, HYDRAX, 2)
                .eventCard(RETREAT_EVENT_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .order(defenderOrder, HYDRAX)
                .order(ORDER, HYDRAX)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, HYDRAX, 2, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
        for (UnitId unit : attackers) {
            builder.unit(unit, HYDRAX, 2);
        }
        return builder;
    }

    /**
     * {@code RuleId.UNIT_BW_015} (ui-browser#97): an all-ground stack can't retreat into a
     * flying-only area at all, so the card refuses that destination instead of parking a Hydralisk
     * there.
     */
    @Test
    void useRetreatEventCardRefusesAFlyingOnlyAreaForAnAllGroundStack() {
        GameState state = hydraxRetreatCardState(HYDRALISK_0, HYDRALISK_1);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(ATTACKER, ORDER, RETREAT_EVENT_CARD, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsUnitType(HYDRAX, 1, RuleId.UNIT_BW_015), refused.rejection());
    }

    /**
     * {@code RuleId.UNIT_BW_015}/{@code RuleId.BTL_BG_310}: a mixed stack retreating into a
     * flying-only area moves its flying unit and loses the ground unit that cannot go there.
     */
    @Test
    void useRetreatEventCardDestroysGroundUnitsTheFlyingOnlyDestinationExcludes() {
        GameState state = hydraxRetreatCardState(HYDRALISK_0, MUTALISK_0);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(ATTACKER, ORDER, RETREAT_EVENT_CARD, 3));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.UnitMoved(MUTALISK_0, HYDRAX, 3)));
        assertTrue(decided.events().contains(new Event.UnitDestroyed(ATTACKER, HYDRALISK_0, couldNotLeave(UnitLossCause.Obstacle.AREA_RESTRICTED))));
        assertFalse(decided.events().contains(new Event.UnitMoved(HYDRALISK_0, HYDRAX, 3)));
    }

    /**
     * {@code RuleId.BTL_BG_030} (ui-browser#97): the player's own {@code units} order decides which
     * unit survives when the destination has room for only one — here the second Hydralisk, not
     * the engine's default first.
     */
    @Test
    void useRetreatEventCardKeepsUnitsInThePlayersOwnPriorityOrder() {
        UnitId resident0 = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId resident1 = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 1);
        GameState state = hydraxRetreatCardBuilder(HYDRALISK_0, HYDRALISK_1)
                .unit(resident0, HYDRAX, 0)
                .unit(resident1, HYDRAX, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseRetreatEventCard(
                ATTACKER, ORDER, RETREAT_EVENT_CARD, 0, List.of(HYDRALISK_1, HYDRALISK_0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitMoved(HYDRALISK_1, HYDRAX, 0), decided.events().get(1));
        assertEquals(new Event.UnitDestroyed(ATTACKER, HYDRALISK_0, couldNotLeave(UnitLossCause.Obstacle.AREA_FULL)), decided.events().get(2));
    }

    @Test
    void useRetreatEventCardRefusesAPriorityListMissingAUnit() {
        GameState state = hydraxRetreatCardState(HYDRALISK_0, HYDRALISK_1);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseRetreatEventCard(
                ATTACKER, ORDER, RETREAT_EVENT_CARD, 0, List.of(HYDRALISK_1)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RetreatUnitCountMismatch(2, 1, RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void useRetreatEventCardRefusesAPriorityListNamingAUnitOutsideTheContestedArea() {
        GameState state = hydraxRetreatCardState(HYDRALISK_0, HYDRALISK_1);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseRetreatEventCard(
                ATTACKER, ORDER, RETREAT_EVENT_CARD, 0, List.of(HYDRALISK_0, MUTALISK_0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitNotInContestedArea(MUTALISK_0, HYDRAX, 2, RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void useRetreatEventCardRefusesTheContestedAreaItself() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty())
                .eventCard(RETREAT_EVENT_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(ATTACKER, ORDER, RETREAT_EVENT_CARD, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RetreatDestinationSameArea(RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void useRetreatEventCardRefusesAnOutOfRangeArea() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty())
                .eventCard(RETREAT_EVENT_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(ATTACKER, ORDER, RETREAT_EVENT_CARD, 5));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaIndexOutOfRange(PLANET, 5, RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void useRetreatEventCardRefusesAnEnemyOccupiedArea() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty())
                .eventCard(RETREAT_EVENT_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .unit(DEFENDER_UNIT_2, PLANET, 1)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(ATTACKER, ORDER, RETREAT_EVENT_CARD, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaOccupiedByEnemy(PLANET, 1, RuleId.BTL_BG_030), refused.rejection());
    }

    @Test
    void useRetreatEventCardRefusesACardWhoseAbilityIsNotThisCommandsShape() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty())
                .eventCard(FLAWLESS_DEFENSE_PLAN_CARD, new EventCardLocation.InPlayArea(ATTACKER))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(ATTACKER, ORDER, FLAWLESS_DEFENSE_PLAN_CARD, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotAStartOfBattleEventCardAbility(FLAWLESS_DEFENSE_PLAN_CARD, RuleId.BTL_BG_030),
                refused.rejection());
    }

    @Test
    void useRetreatEventCardRefusesACardNotInPlayArea() {
        GameState state = startOfBattleState(BattleSide.ATTACKER, HashTreePSet.empty(), HashTreePSet.empty()).build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UseRetreatEventCard(ATTACKER, ORDER, RETREAT_EVENT_CARD, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.EventCardNotInPlayArea(RETREAT_EVENT_CARD, RuleId.BTL_BG_030), refused.rejection());
    }

    // -- M11.1 (Step 2 → 6, Advanced Reconnaissance): reversed turn order and face-up placement --

    /**
     * Once Advanced Reconnaissance names the defender as the constrained side, Step 5's own
     * defender-confirms tail opens Step 6 awaiting the defender first, instead of the ordinary
     * attacker-first default.
     */
    @Test
    void confirmSupportOpensStepSixAwaitingTheConstrainedSideWhenAdvancedReconnaissanceIsActive() {
        GameState state = battleStateWithPlayAreaTech(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.DEFENDER), TreePVector.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();
        GameState constrained = Applier.apply(
                state, new Event.CardPlayConstraintImposed(ORDER, BattleSide.DEFENDER, ADVANCED_RECONNAISSANCE_CARD));

        DecideOutcome outcome = Decider.decide(constrained, CATALOG, new Command.ConfirmSupport(DEFENDER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BattleStepAdvanced(BattleStep.PLACE_COMBAT_CARDS),
                        new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)),
                decided.events());
    }

    /**
     * With the defender forced to place first (Advanced Reconnaissance active), his own placement
     * is marked {@code faceUp}; the attacker's own later placement is not.
     */
    @Test
    void placeStandardCardMarksFaceUpOnlyForTheConstrainedSide() {
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.DEFENDER), TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)),
                        HashTreePSet.singleton(ZERG_STANDARD_1), HashTreePSet.singleton(TERRAN_STANDARD_1))
                .build();
        GameState constrained = Applier.apply(
                state, new Event.CardPlayConstraintImposed(ORDER, BattleSide.DEFENDER, ADVANCED_RECONNAISSANCE_CARD));

        DecideOutcome defenderOutcome = Decider.decide(
                constrained, CATALOG, new Command.PlaceStandardCard(DEFENDER, ORDER, 0, TERRAN_STANDARD_1));
        DecideOutcome.Decided defenderDecided = assertInstanceOf(DecideOutcome.Decided.class, defenderOutcome);
        assertEquals(
                List.of(new Event.StandardCardPlaced(ORDER, DEFENDER, BattleSide.DEFENDER, 0, TERRAN_STANDARD_1, true)),
                defenderDecided.events());

        GameState afterDefenderPlaced = Applier.applyAll(constrained, defenderDecided.events());
        DecideOutcome.Decided defenderConfirmed = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(afterDefenderPlaced, CATALOG, new Command.ConfirmCardPlacement(DEFENDER, ORDER)));
        GameState afterDefender = Applier.applyAll(afterDefenderPlaced, defenderConfirmed.events());

        DecideOutcome attackerOutcome = Decider.decide(
                afterDefender, CATALOG,
                new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_STANDARD_1));
        DecideOutcome.Decided attackerDecided = assertInstanceOf(DecideOutcome.Decided.class, attackerOutcome);
        assertEquals(
                List.of(new Event.StandardCardPlaced(ORDER, ATTACKER, BattleSide.ATTACKER, 0, ZERG_STANDARD_1, false)),
                attackerDecided.events());
    }

    /**
     * With the defender forced to place first, his own confirmation hands {@code awaiting} to the
     * attacker instead of closing Step 6 — the mirror image of the ordinary attacker-first cycle.
     */
    @Test
    void confirmCardPlacementHandsOffFromTheConstrainedFirstSideThenClosesTheStep() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = cardPlacementState(
                        Optional.of(BattleSide.DEFENDER), TreePVector.singleton(skirmish),
                        HashTreePSet.empty(), HashTreePSet.empty())
                .build();
        GameState constrained = Applier.apply(
                state, new Event.CardPlayConstraintImposed(ORDER, BattleSide.DEFENDER, ADVANCED_RECONNAISSANCE_CARD));

        DecideOutcome defenderConfirm =
                Decider.decide(constrained, CATALOG, new Command.ConfirmCardPlacement(DEFENDER, ORDER));
        DecideOutcome.Decided defenderDecided = assertInstanceOf(DecideOutcome.Decided.class, defenderConfirm);
        assertEquals(
                List.of(new Event.BattleSideAwaited(ORDER, BattleSide.ATTACKER)), defenderDecided.events());

        GameState afterDefenderConfirm = Applier.applyAll(constrained, defenderDecided.events());
        DecideOutcome attackerConfirm =
                Decider.decide(afterDefenderConfirm, CATALOG, new Command.ConfirmCardPlacement(ATTACKER, ORDER));
        DecideOutcome.Decided attackerDecided = assertInstanceOf(DecideOutcome.Decided.class, attackerConfirm);
        assertEquals(
                List.of(new Event.BattleStepAdvanced(BattleStep.RESOLVE_SKIRMISHES)), attackerDecided.events());
    }

    // -- RuleId.KEY_BG_120 (M9.5): a card returns to its owner's Technology deck instead of the discard pile --

    @Test
    void skirmishResolvedReturnsAMarkedCardToTheTechnologyDeckInsteadOfDiscard() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(RETURNS_TO_TECH_DECK_STANDARD_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();
        Catalog testCatalog = withExtraCards(RETURNS_TO_TECH_DECK_STANDARD);

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishResolved resolved = decided.events().stream()
                .filter(Event.SkirmishResolved.class::isInstance).map(Event.SkirmishResolved.class::cast)
                .findFirst().orElseThrow();
        assertEquals(HashTreePSet.singleton(RETURNS_TO_TECH_DECK_STANDARD_CARD), resolved.returnedToTechnologyDeck());

        GameState folded = Applier.applyAll(state, decided.events());
        assertTrue(folded.players().get(ATTACKER).technologyDeck().contains(RETURNS_TO_TECH_DECK_STANDARD_CARD));
        assertFalse(folded.players().get(ATTACKER).discardPile().contains(RETURNS_TO_TECH_DECK_STANDARD_CARD));
        assertTrue(folded.players().get(DEFENDER).discardPile().contains(TERRAN_STANDARD_1),
                "an ordinary card without the keyword still discards normally");
    }

    // -- KEY-BG-130 (M9.5): play-area conditional keyword grants (Cloaking Field/Parasite) --

    /**
     * A {@link #resolveSkirmishesState}-shaped state, but with {@code DEFENDER} playing {@code
     * defenderFaction}/{@code defenderUnit} and owning {@code CLOAKING_FIELD_PLAY_AREA_CARD}
     * (M9.5) — {@code GameStateBuilder} has no fluent setter for {@code
     * Player.playAreaTechnologies}, so this builds the {@code Player} directly instead of going
     * through the shared {@code player(...)} helper. A base for the defender at area 1 keeps an
     * outright destruction of his only unit from also triggering {@code RuleId.WIN_BG_080}'s
     * Elimination cascade; the attacker's own {@code ZERG_STANDARD_2} draw-pile card and both
     * orders registered keep the eventual battle-close cascade (Zerg Healing, {@code
     * Event.ExecutionTurnAdvanced}) from crashing on missing fixture state, mirroring {@code
     * cloakWithdrawalPendingState}'s own established shape.
     */
    private static GameState cloakingFieldPlayAreaState(
            Faction defenderFaction, UnitId defenderUnit, Skirmish skirmish, boolean withArbiterSupporting) {
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_2), List.of()))
                .player(new Player(
                        DEFENDER, defenderFaction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                        HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                        TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(CLOAKING_FIELD_PLAY_AREA_CARD), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .planet(PLANET, 2)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.singleton(skirmish)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(defenderUnit, PLANET, 0)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET);
        if (withArbiterSupporting) {
            builder.unit(new UnitId(DEFENDER, CatalogFixtures.PROTOSS_ARBITER, 0), PLANET, 0);
        }
        return builder.build();
    }

    @Test
    void grantsCloakingIfSupportingUnitPresentCloaksWhenTheRequiredUnitIsSupporting() {
        // Cloaking Field's own printed targets are the controller's own non-Arbiter Protoss units,
        // so the defender must genuinely play Protoss here (unlike the Terran Marine used below,
        // where the ability's own condition is irrelevant to the reject path being tested).
        UnitId zealot = new UnitId(DEFENDER, CatalogFixtures.PROTOSS_ZEALOT, 0);
        UnitId arbiter = new UnitId(DEFENDER, CatalogFixtures.PROTOSS_ARBITER, 0);
        CardId zealotStandard = CATALOG.factionCardPool().get(Faction.TASSADAR).get(1); // major (7, 5)
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, zealot, HashTreePSet.singleton(arbiter),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_2), Optional.empty(), false), // major (5, 4)
                new Skirmish.CardPlacement(Optional.of(zealotStandard), Optional.empty(), false));
        GameState state = cloakingFieldPlayAreaState(Faction.TASSADAR, zealot, skirmish, true);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        // The Zealot (attack 7, health 5) would be destroyed by the Zergling's own attack (5 >=
        // 5); cloaked-and-undetected (Arbiter supporting, no opposing Detector) diverts it into a
        // withdrawal decision instead of an ordinary destruction.
        assertTrue(decided.events().stream().anyMatch(Event.CloakWithdrawalAwaited.class::isInstance),
                "Cloaking Field's own conditional grant (Arbiter supporting) cloaks the Zealot");
    }

    @Test
    void grantsCloakingIfSupportingUnitPresentDoesNotCloakWithoutTheRequiredUnit() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        GameState state = cloakingFieldPlayAreaState(Faction.RAYNOR, DEFENDER_UNIT, skirmish, false);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().anyMatch(Event.UnitDestroyed.class::isInstance),
                "no Arbiter supporting: the Marine is destroyed outright, not cloaked");
        assertTrue(decided.events().stream().noneMatch(Event.CloakWithdrawalAwaited.class::isInstance));
    }

    // -- Gap-fix: the Step 7 cloak barrier ignored an outstanding GVF-BG-040 target choice --

    /**
     * The fixture both halves of this gap-fix share: the attacker's Lurker (ground, printed {@code
     * Ability.GrantsCloaking}, cannot target flying) faces the defender's Wraith (flying, targets
     * both) supported by a Marine (ground). Each direction of {@code GVF-BG-020} lands differently:
     * the Wraith reaches the Lurker outright, so the Lurker's own destruction diverts into a {@code
     * KEY-BG-020} withdrawal pause for the ATTACKER; the Lurker cannot reach the flying Wraith but
     * can reach the Marine supporting it, so the DEFENDER is left owing a {@code GVF-BG-040} target
     * choice. Both obligations are therefore outstanding on the same skirmish at once — the shape
     * {@code BattleApplierTest#cloakWithdrawalAndTargetChoiceCoexistInOnePendingSkirmishResolution}
     * proves the pending record can hold, reached here through real commands.
     */
    private static GameState cloakWithdrawalAndTargetChoiceBothOutstandingState() {
        UnitId lurker = new UnitId(ATTACKER, CatalogFixtures.ZERG_LURKER, 0);
        // Both sides destroy each other, so both directions of GVF-BG-020 are exercised at once:
        // the Lurker card matches its own front line for major (8, 7); the Wraith card matches for
        // major (7, 7), plus the Marine's own CBT-BG-080 support strength of 1 on attack only — 8
        // against 7 each way.
        CardId lurkerStandard = CATALOG.factionCardPool().get(Faction.OVERMIND).get(45); // major (8, 7)
        CardId wraithStandard = CATALOG.factionCardPool().get(Faction.RAYNOR).get(10); // major (7, 7)
        Skirmish skirmish = new Skirmish(
                lurker, WRAITH_UNIT, HashTreePSet.singleton(DEFENDER_UNIT),
                new Skirmish.CardPlacement(Optional.of(lurkerStandard), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(wraithStandard), Optional.empty(), false));
        return resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(lurker, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                // A base each, so losing the battle doesn't eliminate anyone.
                .planet(OTHER_PLANET, 2)
                .base(new BaseId(ATTACKER, 0), OTHER_PLANET, 0)
                .base(new BaseId(DEFENDER, 0), OTHER_PLANET, 1)
                .build();
    }

    /** Sanity anchor for {@link #theAttackersWithdrawalWaitsForTheDefendersTargetChoice}. */
    @Test
    void aCloakWithdrawalAndATargetChoiceCanBothBeOutstandingOnOneSkirmish() {
        GameState state = cloakWithdrawalAndTargetChoiceBothOutstandingState();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(
                decided.events().stream().anyMatch(event ->
                        event instanceof Event.CloakWithdrawalAwaited awaited
                                && awaited.side() == BattleSide.ATTACKER),
                "the Wraith reaches the cloaked Lurker, diverting its destruction into a withdrawal: "
                        + decided.events());
        assertTrue(
                decided.events().stream().anyMatch(event ->
                        event instanceof Event.SkirmishTargetChoiceAwaited awaited
                                && awaited.awaiting().contains(BattleSide.DEFENDER)),
                "the Lurker cannot reach the flying Wraith but can reach the Marine: " + decided.events());
        assertTrue(
                decided.events().stream().noneMatch(Event.SkirmishResolved.class::isInstance),
                "two obligations outstanding — nothing may resolve yet: " + decided.events());
    }

    /**
     * {@code RuleId.KEY_BG_020}: the defender settles his side first, a target choice that may end
     * in a withdrawal included, so the attacker's own withdrawal waits for it. Only once both are
     * settled does the skirmish resolve.
     */
    @Test
    void theAttackersWithdrawalWaitsForTheDefendersTargetChoice() {
        GameState opened = cloakWithdrawalAndTargetChoiceBothOutstandingState();
        DecideOutcome.Decided resolve = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(opened, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
        GameState awaitingBoth = Applier.applyAll(opened, resolve.events());

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class,
                Decider.decide(awaitingBoth, CATALOG, new Command.DeclineCloakWithdrawal(ATTACKER, ORDER, 0)));
        assertEquals(new Rejection.NotYourTurn(DEFENDER, ATTACKER, RuleId.KEY_BG_020), refused.rejection());
        assertTrue(new engine.EngineImpl(CATALOG).legalCommands(awaitingBoth, ATTACKER).stream().noneMatch(
                command -> command instanceof Command.WithdrawCloakedUnit
                        || command instanceof Command.DeclineCloakWithdrawal));

        DecideOutcome.Decided chosen = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                awaitingBoth, CATALOG, new Command.ChooseSkirmishTarget(DEFENDER, ORDER, 0, DEFENDER_UNIT)));
        assertTrue(chosen.events().stream().anyMatch(Event.UnitDestroyed.class::isInstance), chosen.events()::toString);
        assertTrue(chosen.events().stream().noneMatch(Event.SkirmishResolved.class::isInstance), chosen.events()::toString);

        GameState afterChoice = Applier.applyAll(awaitingBoth, chosen.events());
        DecideOutcome.Decided declined = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(afterChoice, CATALOG, new Command.DeclineCloakWithdrawal(ATTACKER, ORDER, 0)));
        assertTrue(declined.events().stream().anyMatch(Event.SkirmishResolved.class::isInstance), declined.events()::toString);
    }

    /**
     * {@code RuleId.GVF_BG_040}/{@code RuleId.KEY_BG_020} (rulesEngine#52): choosing a cloaked
     * supporting unit as the {@code GVF-BG-040} target diverts its destruction into a cloak
     * withdrawal, which parks the pipeline at its cloak barrier. The target choice itself is
     * discharged by that command, so the pending record must say so: it used to keep {@code
     * awaitingTargetChoice} set (only a non-empty remainder was ever published), so {@code
     * legalCommands} re-offered the same {@code ChooseSkirmishTarget} instead of the withdrawal
     * decision, and a bot picking the cloaked unit again looped forever.
     */
    @Test
    void choosingACloakedSupportingUnitAsTargetConsumesTheTargetChoice() {
        UnitId lurker = new UnitId(ATTACKER, CatalogFixtures.ZERG_LURKER, 0);
        UnitId cloakedSupport = new UnitId(DEFENDER, CatalogFixtures.ZERG_LURKER, 1);
        // cloakWithdrawalAndTargetChoiceBothOutstandingState's own shape, but the Wraith's ground
        // supporting unit is itself cloaked (a Lurker): the defender's only target candidate.
        CardId lurkerStandard = CATALOG.factionCardPool().get(Faction.OVERMIND).get(45);
        CardId wraithStandard = CATALOG.factionCardPool().get(Faction.RAYNOR).get(10);
        Skirmish skirmish = new Skirmish(
                lurker, WRAITH_UNIT, HashTreePSet.singleton(cloakedSupport),
                new Skirmish.CardPlacement(Optional.of(lurkerStandard), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(wraithStandard), Optional.empty(), false));
        GameState opened = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(lurker, PLANET, 0)
                .unit(WRAITH_UNIT, PLANET, 0)
                .unit(cloakedSupport, PLANET, 0)
                .order(ORDER, PLANET)
                // A base each, so losing the battle doesn't eliminate anyone.
                .planet(OTHER_PLANET, 2)
                .base(new BaseId(ATTACKER, 0), OTHER_PLANET, 0)
                .base(new BaseId(DEFENDER, 0), OTHER_PLANET, 1)
                .build();
        DecideOutcome.Decided resolve = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(opened, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
        GameState awaitingChoice = Applier.applyAll(opened, resolve.events());
        Frame.BattleFrame before = assertInstanceOf(Frame.BattleFrame.class, awaitingChoice.flow().stack().get(0));
        assertEquals(
                HashTreePSet.singleton(BattleSide.DEFENDER),
                before.resolvingSkirmish().orElseThrow().awaitingTargetChoice(),
                "the defender owes a target choice among his supporting units: " + resolve.events());

        DecideOutcome.Decided chosen = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(awaitingChoice, CATALOG, new Command.ChooseSkirmishTarget(DEFENDER, ORDER, 0, cloakedSupport)));
        assertTrue(
                chosen.events().contains(new Event.CloakWithdrawalAwaited(ORDER, 0, BattleSide.DEFENDER, cloakedSupport)),
                "the cloaked target withdraws rather than dies: " + chosen.events());
        GameState afterChoice = Applier.applyAll(awaitingChoice, chosen.events());
        PendingBattleDecision.SkirmishResolution pending = assertInstanceOf(
                Frame.BattleFrame.class, afterChoice.flow().stack().get(0)).resolvingSkirmish().orElseThrow();
        assertEquals(HashTreePSet.empty(), pending.awaitingTargetChoice(), "the target choice is consumed");
        assertEquals(cloakedSupport, pending.awaitingCloakWithdrawal().get(BattleSide.DEFENDER));

        List<Command> offered = new engine.EngineImpl(CATALOG).legalCommands(afterChoice, DEFENDER);
        assertTrue(offered.stream().noneMatch(Command.ChooseSkirmishTarget.class::isInstance),
                "no target choice is re-offered: " + offered);
        assertTrue(offered.contains(new Command.DeclineCloakWithdrawal(DEFENDER, ORDER, 0)),
                "the withdrawal decision is what the defender owes now: " + offered);
        assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(
                afterChoice, CATALOG, new Command.ChooseSkirmishTarget(DEFENDER, ORDER, 0, cloakedSupport)));

        // Both withdrawal decisions settle the skirmish.
        GameState state = afterChoice;
        for (PlayerId player : List.of(DEFENDER, ATTACKER)) {
            DecideOutcome.Decided declined = assertInstanceOf(
                    DecideOutcome.Decided.class,
                    Decider.decide(state, CATALOG, new Command.DeclineCloakWithdrawal(player, ORDER, 0)));
            state = Applier.applyAll(state, declined.events());
        }
        assertFalse(state.flow().stack().get(0) instanceof Frame.BattleFrame, "both Lurkers gone, the battle is over");
    }

    // -- Parasite's own second clause (post-M11.6 gap-fix): forces the opponent to place faceup
    // in skirmishes containing the defender's own Queen unit --

    /**
     * A {@link #cardPlacementState}-shaped Step 6 fixture, but with DEFENDER (Zerg) owning {@code
     * PARASITE_CARD} in his own play area — built directly, the same {@code
     * cloakingFieldPlayAreaState} "{@code GameStateBuilder} has no fluent setter for {@code
     * Player.playAreaTechnologies}" workaround. {@code mustPlayCardsFirstFaceUp} lets one test
     * stack Parasite's own per-skirmish grant with Advanced Reconnaissance's whole-battle one.
     * {@code defenderUnits} are registered on DEFENDER's side so {@code ownSupportingUnits}'
     * controller lookup resolves for a supporting Queen, not just a front-line one.
     */
    private static GameState parasiteCardPlacementState(
            PVector<Skirmish> skirmishes, List<UnitId> defenderUnits, Optional<BattleSide> mustPlayCardsFirstFaceUp) {
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.RAYNOR, HashTreePSet.singleton(TERRAN_STANDARD_1), List.of()))
                .player(new Player(
                        DEFENDER, Faction.OVERMIND, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                        HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                        TreePVector.empty(), HashTreePSet.singleton(ZERG_STANDARD_1), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.singleton(PARASITE_CARD), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.PLACE_COMBAT_CARDS, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)).withSkirmishes(skirmishes)
                                .withMustPlayCardsFirstFaceUp(mustPlayCardsFirstFaceUp),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0);
        for (UnitId unit : defenderUnits) {
            builder.unit(unit, PLANET, 0);
        }
        return builder.build();
    }

    /**
     * Mirror of {@link #parasiteCardPlacementState}, but ATTACKER (not DEFENDER) owns Parasite and
     * the Queen — proving the ability has no effect while its owner is the battle's attacker,
     * since Parasite's own printed text ("when you are the defender") gates the owner's own
     * battle role, not just the presence of a Queen.
     */
    private static GameState parasiteHeldByAttackerState(Skirmish skirmish) {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(new Player(
                        ATTACKER, Faction.OVERMIND, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                        HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                        TreePVector.empty(), HashTreePSet.singleton(ZERG_STANDARD_1), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.singleton(PARASITE_CARD), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .player(player(DEFENDER, Faction.RAYNOR, HashTreePSet.singleton(TERRAN_STANDARD_1), List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.PLACE_COMBAT_CARDS, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.DEFENDER)).withSkirmishes(TreePVector.singleton(skirmish)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_QUEEN, PLANET, 0)
                .build();
    }

    @Test
    void parasiteForcesOpponentFaceUpWhenDefenderQueenIsFrontLine() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_QUEEN, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false));
        GameState state = parasiteCardPlacementState(
                TreePVector.singleton(skirmish), List.of(DEFENDER_QUEEN), Optional.empty());

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, TERRAN_STANDARD_1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.StandardCardPlaced placed = assertInstanceOf(Event.StandardCardPlaced.class, decided.events().get(0));
        assertTrue(placed.faceUp(), "Parasite forces the attacker to place faceup vs. the defender's own Queen");
    }

    @Test
    void parasiteForcesOpponentFaceUpWhenDefenderQueenIsSupporting() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_ZERGLING, HashTreePSet.singleton(DEFENDER_QUEEN),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false));
        GameState state = parasiteCardPlacementState(
                TreePVector.singleton(skirmish), List.of(DEFENDER_ZERGLING, DEFENDER_QUEEN), Optional.empty());

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, TERRAN_STANDARD_1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.StandardCardPlaced placed = assertInstanceOf(Event.StandardCardPlaced.class, decided.events().get(0));
        assertTrue(placed.faceUp(), "a supporting Queen suffices, same as Parasite's own Detector-grant half");
    }

    @Test
    void parasiteDoesNotForceFaceUpWithoutAQueenInTheSkirmish() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_ZERGLING, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false));
        GameState state = parasiteCardPlacementState(
                TreePVector.singleton(skirmish), List.of(DEFENDER_ZERGLING), Optional.empty());

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, TERRAN_STANDARD_1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.StandardCardPlaced placed = assertInstanceOf(Event.StandardCardPlaced.class, decided.events().get(0));
        assertFalse(placed.faceUp());
    }

    @Test
    void parasiteDoesNotApplyWhenItsOwnerIsTheAttacker() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_QUEEN, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false));
        GameState state = parasiteHeldByAttackerState(skirmish);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(DEFENDER, ORDER, 0, TERRAN_STANDARD_1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.StandardCardPlaced placed = assertInstanceOf(Event.StandardCardPlaced.class, decided.events().get(0));
        assertFalse(placed.faceUp(), "Parasite's owner is this battle's attacker, so its face-up clause never fires");
    }

    /**
     * {@code withQueen} fields {@code DEFENDER_QUEEN} as a <em>supporting</em> unit alongside an
     * ordinary front-liner ({@code DEFENDER_UNIT}), not as a front-line unit itself — a real Assist
     * unit is always excluded from front-line pairings while a non-Assist unit remains available
     * ({@code KEY-BG-080}, docs/plans/gap-fix-assist-printed-unit-property-plan.md's fixture-
     * honesty fix), so a Queen-as-front-liner state alongside an available Zergling elsewhere on the
     * same side is not one the engine could actually produce.
     */
    @Test
    void parasiteOnlyForcesFaceUpInTheSkirmishContainingTheQueen() {
        Skirmish withQueen = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(DEFENDER_QUEEN),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false));
        Skirmish withoutQueen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_ZERGLING, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false));
        GameState state = parasiteCardPlacementState(
                TreePVector.from(List.of(withQueen, withoutQueen)),
                List.of(DEFENDER_UNIT, DEFENDER_QUEEN, DEFENDER_ZERGLING), Optional.empty());

        DecideOutcome inQueenSkirmish = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, TERRAN_STANDARD_1));
        Event.StandardCardPlaced placedInQueenSkirmish = assertInstanceOf(
                Event.StandardCardPlaced.class, ((DecideOutcome.Decided) inQueenSkirmish).events().get(0));
        assertTrue(placedInQueenSkirmish.faceUp());

        DecideOutcome inOtherSkirmish = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 1, TERRAN_STANDARD_1));
        Event.StandardCardPlaced placedInOtherSkirmish = assertInstanceOf(
                Event.StandardCardPlaced.class, ((DecideOutcome.Decided) inOtherSkirmish).events().get(0));
        assertFalse(placedInOtherSkirmish.faceUp(), "the other skirmish has no Queen, so it stays unaffected");
    }

    @Test
    void parasiteStacksWithAdvancedReconnaissancesWholeBattleFaceUpGrant() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_QUEEN, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), false));
        GameState state = parasiteCardPlacementState(
                TreePVector.singleton(skirmish), List.of(DEFENDER_QUEEN), Optional.of(BattleSide.ATTACKER));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, TERRAN_STANDARD_1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.StandardCardPlaced placed = assertInstanceOf(Event.StandardCardPlaced.class, decided.events().get(0));
        assertTrue(placed.faceUp());
    }

    // M9.7: splash damage (KEY-BG-140...220, BTL-BG-230's exception, BTL-BG-240).

    /**
     * {@code RuleId.KEY_BG_140}/{@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_160}/{@code
     * RuleId.KEY_BG_170}/{@code RuleId.BTL_BG_230}: the attacker's own standard card AND
     * reinforcement card both carry Splash and both trigger once the attacker destroys the
     * defender's front line — {@code Event.SkirmishResolved} lists both as {@code triggeredSplash}
     * (not resolved within this skirmish, {@code KEY-BG-140}) rather than an ordinary discard
     * ({@code BTL-BG-230}). A second defender unit survives elsewhere in the contested area so Step
     * 8 genuinely has a candidate and this decide() call stops right after advancing into it,
     * rather than auto-draining into the full battle-conclusion tail.
     */
    @Test
    void resolveSkirmishTriggersSplashOnBothStandardAndReinforcementAndDefersTheirDiscardToStep8() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(SPLASH_STANDARD_CARD), Optional.of(SPLASH_REINFORCEMENT_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(SPLASH_STANDARD, SPLASH_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult attackerRevealed = new Event.SkirmishCardsRevealed.SideResult(
                SPLASH_STANDARD_CARD, Optional.of(SPLASH_REINFORCEMENT_CARD), true, true, 6, 8);
        Event.SkirmishCardsRevealed.SideResult defenderRevealed =
                new Event.SkirmishCardsRevealed.SideResult(TERRAN_STANDARD_1, Optional.empty(), false, true, 6, 4);
        PVector<TriggeredSplash> expectedTriggered = TreePVector.<TriggeredSplash>empty()
                .plus(new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, SPLASH_STANDARD_CARD, ATTACKER, 0))
                .plus(new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, SPLASH_REINFORCEMENT_CARD, ATTACKER, 0));
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(ORDER, 0, attackerRevealed, defenderRevealed),
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(ATTACKER_UNIT, 6, 4)),
                        new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER),
                        new Event.SkirmishResolved(ORDER, 0, HashTreePSet.empty(), expectedTriggered),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE)),
                decided.events());
    }

    /**
     * The attacker's splash reinforcement card has just triggered and he holds a Recharge for
     * reinforcement cards; the defender still has to choose the casualty.
     */
    private static GameState splashTriggeredWithRecharge(Catalog testCatalog) {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(SPLASH_STANDARD_CARD), Optional.of(SPLASH_REINFORCEMENT_CARD), false),
                new Skirmish.CardPlacement(Optional.of(RECHARGE_DEFENDER_CARD), Optional.empty(), false));
        Player attacker = playerWithPlayAreaTech(
                ATTACKER, Faction.OVERMIND, List.of(), HashTreePSet.singleton(GRANTS_RECHARGE_REINFORCEMENT_CARD));
        GameState state = resolveSkirmishesStateWithAttacker(attacker, TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .unit(new UnitId(DEFENDER, DEFENDER_UNIT_2.type(), 7), PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(ORDER, PLANET)
                .build();
        List<Event> events = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0))).events();
        assertTrue(events.stream().noneMatch(Event.RechargeChoiceAwaited.class::isInstance),
                "a triggered splash card isn't discarded yet");
        GameState triggered = Applier.applyAll(state, events);
        assertEquals(2, battleFrame(triggered).triggeredSplash().size());
        // The standard card's splash damage is dealt first, and there is no Recharge for it.
        return Applier.applyAll(triggered, assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                triggered, testCatalog, new Command.ChooseSplashCasualty(DEFENDER, ORDER, DEFENDER_UNIT_2))).events());
    }

    private static Frame.BattleFrame battleFrame(GameState state) {
        return (Frame.BattleFrame) state.flow().stack().get(0);
    }

    private static Catalog splashRechargeCatalog() {
        return withExtraCards(
                SPLASH_STANDARD, SPLASH_REINFORCEMENT, RECHARGE_DEFENDER_STANDARD, GRANTS_RECHARGE_REINFORCEMENT_TECH);
    }

    /**
     * {@code RuleId.KEY_BW_270}/{@code RuleId.BTL_BG_230}/{@code RuleId.KEY_BG_210}: a triggered
     * splash card stays by the battle until its damage is resolved. Only then is it discarded, so
     * only then may Recharge take it back, and the damage is dealt either way.
     */
    @Test
    void aTriggeredSplashCardIsRechargedOnceItsDamageIsResolved() {
        Catalog testCatalog = splashRechargeCatalog();
        GameState state = splashTriggeredWithRecharge(testCatalog);
        UnitId last = new UnitId(DEFENDER, DEFENDER_UNIT_2.type(), 7);

        List<Event> dealt = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                state, testCatalog, new Command.ChooseSplashCasualty(DEFENDER, ORDER, last))).events();
        assertEquals(last, assertInstanceOf(Event.UnitDestroyed.class, dealt.get(0)).unit());
        assertEquals(
                List.of(new Event.RechargeChoiceAwaited(
                        ORDER, 0, BattleSide.ATTACKER, CombatCardSlot.REINFORCEMENT, SPLASH_REINFORCEMENT_CARD,
                        GRANTS_RECHARGE_REINFORCEMENT_CARD)),
                dealt.subList(1, dealt.size()));
        GameState offered = Applier.applyAll(state, dealt);
        assertEquals(
                new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.KEY_BW_270),
                assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(
                        offered, testCatalog, new Command.UseRecharge(DEFENDER, ORDER, 0))).rejection());

        Player recharged = afterSplashCard(offered, testCatalog, new Command.UseRecharge(ATTACKER, ORDER, 0));
        assertEquals(HashTreePSet.singleton(SPLASH_REINFORCEMENT_CARD), recharged.hand());
        assertEquals(HashTreePSet.singleton(SPLASH_STANDARD_CARD), recharged.discardPile());

        Player declined = afterSplashCard(offered, testCatalog, new Command.DeclineRecharge(ATTACKER, ORDER, 0));
        assertEquals(HashTreePSet.empty(), declined.hand());
        assertEquals(
                HashTreePSet.from(List.of(SPLASH_STANDARD_CARD, SPLASH_REINFORCEMENT_CARD)), declined.discardPile());
    }

    /** The attacker once {@code answer} has settled the splash card, before the end of the battle draws cards. */
    private static Player afterSplashCard(GameState state, Catalog testCatalog, Command answer) {
        List<Event> events =
                assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, testCatalog, answer)).events();
        int settled = events.stream().map(Event::getClass).toList().indexOf(Event.SplashCasualtyResolved.class);
        GameState after = Applier.applyAll(state, events.subList(0, settled + 1));
        assertEquals(Optional.empty(), battleFrame(after).pending());
        assertEquals(TreePVector.empty(), battleFrame(after).triggeredSplash());
        return after.players().get(ATTACKER);
    }

    /** {@code RuleId.KEY_BW_270}: while the choice is open, the next splash casualty has to wait. */
    @Test
    void noSplashCasualtyIsChosenWhileARechargeChoiceIsOwed() {
        Catalog testCatalog = splashRechargeCatalog();
        GameState state = splashTriggeredWithRecharge(testCatalog);
        UnitId last = new UnitId(DEFENDER, DEFENDER_UNIT_2.type(), 7);
        GameState offered = Applier.apply(state, new Event.RechargeChoiceAwaited(
                ORDER, 0, BattleSide.ATTACKER, CombatCardSlot.REINFORCEMENT, SPLASH_REINFORCEMENT_CARD,
                GRANTS_RECHARGE_REINFORCEMENT_CARD));

        assertEquals(
                new Rejection.SkirmishResolutionPending(0, RuleId.KEY_BW_270),
                assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(
                        offered, testCatalog, new Command.ChooseSplashCasualty(DEFENDER, ORDER, last))).rejection());
    }

    /** {@code RuleId.KEY_BG_150}: no opposing unit destroyed at all means no trigger, ordinary Splash. */
    @Test
    void resolveSkirmishDoesNotTriggerOrdinarySplashWithoutAnOpposingDestruction() {
        CardId weakSplashCardId = new CardId(9025);
        CardDef.CombatCard.Standard weakSplashCard = new CardDef.CombatCard.Standard(
                weakSplashCardId, "Test Weak Splash", 1, 8, 1, 1, UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), "",
                TreePVector.<Ability>empty().plus(new Ability.Splash(SplashRestriction.GROUND_OR_FLYING)));
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(weakSplashCardId), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_3), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(weakSplashCard);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        // The attacker's own attack (1) falls short of the Marine's health (5), and the Marine's own
        // attack (5) falls short of the attacker's own health (8): nothing is destroyed either way.
        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishResolved resolved = onlySkirmishResolved(decided.events());
        assertEquals(TreePVector.empty(), resolved.triggeredSplash());
    }

    /**
     * {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_160} — regression for sc-boardgame/ui-browser#138:
     * a splash card triggers only from a destruction in <em>its own</em> skirmish. The reported
     * battle had the attacker kill a defender in skirmish 0 with a plain card while its Irradiate
     * (splash) sat in skirmish 1, where nothing died; the player expected Irradiate to destroy the
     * last surviving defender at Step 8. This pins the rules' answer: skirmish 0's destruction
     * credits its side ({@code SplashTriggerCredited}) but triggers nothing, skirmish 1's splash
     * card is discarded untriggered, and Step 8 passes with no casualty owed.
     */
    @Test
    void splashCardDoesNotTriggerFromADestructionInAnotherSkirmish() {
        CardId plainStrongCardId = new CardId(9027);
        CardDef.CombatCard.Standard plainStrongCard = new CardDef.CombatCard.Standard(
                plainStrongCardId, "Test Plain Strong", 6, 8, 1, 1, UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), "",
                TreePVector.empty());
        CardId plainWeakCardId = new CardId(9028);
        CardDef.CombatCard.Standard plainWeakCard = new CardDef.CombatCard.Standard(
                plainWeakCardId, "Test Plain Weak", 1, 8, 1, 1, UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), "",
                TreePVector.empty());
        Skirmish killingSkirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(plainStrongCardId), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish splashSkirmish = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(plainWeakCardId), Optional.of(SPLASH_REINFORCEMENT_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_3), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(plainStrongCard, plainWeakCard, SPLASH_REINFORCEMENT);
        GameState state = resolveSkirmishesState(
                        TreePVector.<Skirmish>empty().plus(killingSkirmish).plus(splashSkirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome first = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));
        DecideOutcome.Decided firstDecided = assertInstanceOf(DecideOutcome.Decided.class, first);
        assertTrue(firstDecided.events().contains(new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT, hit(ATTACKER_UNIT, 6, 4))));
        assertTrue(firstDecided.events().contains(new Event.SplashTriggerCredited(ORDER, 0, BattleSide.ATTACKER)));
        assertEquals(TreePVector.empty(), onlySkirmishResolved(firstDecided.events()).triggeredSplash());

        GameState midBattle = Applier.applyAll(state, firstDecided.events());
        DecideOutcome second = Decider.decide(midBattle, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 1));
        DecideOutcome.Decided secondDecided = assertInstanceOf(DecideOutcome.Decided.class, second);
        assertEquals(TreePVector.empty(), onlySkirmishResolved(secondDecided.events()).triggeredSplash());
        assertFalse(
                secondDecided.events().stream().anyMatch(Event.UnitDestroyed.class::isInstance),
                "the surviving defender is never splashed: the splash card's own skirmish destroyed nothing");
        assertFalse(secondDecided.events().stream().anyMatch(Event.SplashCasualtyResolved.class::isInstance));

        GameState after = Applier.applyAll(midBattle, secondDecided.events());
        assertTrue(after.units().containsKey(DEFENDER_UNIT_2));
        assertTrue(
                after.players().get(ATTACKER).discardPile().contains(SPLASH_REINFORCEMENT_CARD),
                "an untriggered splash card is discarded normally (KEY-BG-170)");
        assertFalse(
                after.flow().stack().get(0) instanceof Frame.BattleFrame frame
                        && frame.step() == BattleStep.RESOLVE_SPLASH_DAMAGE,
                "Step 8 owes no splash casualty, so the battle moves past it on its own");
    }

    /**
     * {@code RuleId.KEY_BG_160} — the positive mirror of {@link
     * #splashCardDoesNotTriggerFromADestructionInAnotherSkirmish}: the same splash card in the
     * skirmish that does destroy the defender triggers, and Step 8 then owes the defender a casualty
     * from the units still standing in the area (sc-boardgame/ui-browser#138).
     */
    @Test
    void splashCardInTheDestroyingSkirmishTriggersAndStep8OwesACasualty() {
        CardId plainStrongCardId = new CardId(9027);
        CardDef.CombatCard.Standard plainStrongCard = new CardDef.CombatCard.Standard(
                plainStrongCardId, "Test Plain Strong", 6, 8, 1, 1, UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), "",
                TreePVector.empty());
        CardId plainWeakCardId = new CardId(9028);
        CardDef.CombatCard.Standard plainWeakCard = new CardDef.CombatCard.Standard(
                plainWeakCardId, "Test Plain Weak", 1, 8, 1, 1, UnitIconSet.of(CatalogFixtures.ZERG_ZERGLING), "",
                TreePVector.empty());
        Skirmish killingSkirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(plainStrongCardId), Optional.of(SPLASH_REINFORCEMENT_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Skirmish quietSkirmish = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_UNIT_2, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(plainWeakCardId), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_3), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(plainStrongCard, plainWeakCard, SPLASH_REINFORCEMENT);
        GameState state = resolveSkirmishesState(
                        TreePVector.<Skirmish>empty().plus(killingSkirmish).plus(quietSkirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome first = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));
        DecideOutcome.Decided firstDecided = assertInstanceOf(DecideOutcome.Decided.class, first);
        assertEquals(
                TreePVector.<TriggeredSplash>empty()
                        .plus(new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, SPLASH_REINFORCEMENT_CARD, ATTACKER, 0)),
                onlySkirmishResolved(firstDecided.events()).triggeredSplash());

        GameState midBattle = Applier.applyAll(state, firstDecided.events());
        DecideOutcome second = Decider.decide(midBattle, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 1));
        DecideOutcome.Decided secondDecided = assertInstanceOf(DecideOutcome.Decided.class, second);
        GameState awaiting = Applier.applyAll(midBattle, secondDecided.events());
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, awaiting.flow().stack().get(0));
        assertEquals(BattleStep.RESOLVE_SPLASH_DAMAGE, frame.step());

        DecideOutcome choice = Decider.decide(
                awaiting, testCatalog, new Command.ChooseSplashCasualty(DEFENDER, ORDER, DEFENDER_UNIT_2));
        DecideOutcome.Decided choiceDecided = assertInstanceOf(DecideOutcome.Decided.class, choice);
        assertTrue(choiceDecided.events().contains(new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT_2, splash(ATTACKER, 9021))));
    }

    /**
     * {@code KEY-BG-140}…{@code 220} (M9.8, Spider Mines): {@code Ability.Splash.
     * requiresOpposingLacksDetector} triggers normally when the opposing side carries no active
     * Detector at all.
     */
    @Test
    void resolveSkirmishTriggersSplashRequiringOpposingLacksDetectorWhenOpponentHasNoDetector() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(SPLASH_IF_OPPOSING_UNDETECTED_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(SPLASH_IF_OPPOSING_UNDETECTED_STANDARD);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishResolved resolved = onlySkirmishResolved(decided.events());
        assertEquals(
                TreePVector.<TriggeredSplash>empty()
                        .plus(new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, SPLASH_IF_OPPOSING_UNDETECTED_CARD, ATTACKER, 0)),
                resolved.triggeredSplash());
    }

    /**
     * {@code KEY-BG-140}…{@code 220} (M9.8, Spider Mines): the identical setup does not trigger once
     * the defender's own {@code Ability.GrantsDetector} reinforcement is active — the opposing side
     * (from the attacker's own splash-bearing card's perspective) now has an active Detector.
     */
    @Test
    void resolveSkirmishDoesNotTriggerSplashRequiringOpposingLacksDetectorWhenOpponentHasDetector() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(SPLASH_IF_OPPOSING_UNDETECTED_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.of(GRANTS_DETECTOR_CARD), false));
        Catalog testCatalog = withExtraCards(SPLASH_IF_OPPOSING_UNDETECTED_STANDARD, GRANTS_DETECTOR_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishResolved resolved = onlySkirmishResolved(decided.events());
        assertEquals(TreePVector.empty(), resolved.triggeredSplash());
    }

    /**
     * {@code RuleId.KEY_BG_150}'s own override (Plague): a card with {@code
     * Ability.Splash#triggersWithoutDestruction} triggers even though neither side destroys
     * anything this skirmish.
     */
    @Test
    void resolveSkirmishTriggersSplashRegardlessOfDestructionWhenTheCardOverridesIt() {
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(SPLASH_ALWAYS_TRIGGERS_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_3), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(SPLASH_ALWAYS_TRIGGERS_STANDARD);
        GameState state = resolveSkirmishesState(TreePVector.singleton(skirmish), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().noneMatch(Event.UnitDestroyed.class::isInstance),
                "neither side has sufficient strength (major attack 1) to destroy the other");
        Event.SkirmishResolved resolved = onlySkirmishResolved(decided.events());
        assertEquals(
                TreePVector.<TriggeredSplash>empty()
                        .plus(new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, SPLASH_ALWAYS_TRIGGERS_CARD, ATTACKER, 0)),
                resolved.triggeredSplash());
    }

    /** The single {@code Event.SkirmishResolved} among {@code events} — see the M9.7 splash tests above, whose own battle-conclusion tail can otherwise vary. */
    private static Event.SkirmishResolved onlySkirmishResolved(List<Event> events) {
        return events.stream()
                .filter(Event.SkirmishResolved.class::isInstance)
                .map(Event.SkirmishResolved.class::cast)
                .findFirst()
                .orElseThrow();
    }

    /**
     * {@code RuleId.KEY_BG_190}/{@code RuleId.KEY_BG_200}/{@code RuleId.KEY_BG_180}/{@code
     * RuleId.BTL_BG_240} (Step 8): two triggered entries, one ground-only and one unrestricted, are
     * queued deliberately out of restriction order — {@code BattleQuery.nextSplashEntry} still
     * offers the ground-only one first ({@code KEY-BG-200}'s own "restricted before unrestricted",
     * so the unrestricted entry never wastes the one ground-eligible candidate on a flying target it
     * could equally have taken). A flying candidate is illegal for the ground-only entry ({@code
     * KEY-BG-180}); once it resolves against the ground candidate, the unrestricted entry can then
     * legally target the flying one.
     */
    @Test
    void chooseSplashCasualtyOrdersRestrictedEntriesFirstAndEnforcesTheTypeRestriction() {
        UnitId groundVictim = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 5);
        UnitId flyingVictim = new UnitId(DEFENDER, CatalogFixtures.TERRAN_WRAITH, 5);
        Catalog testCatalog = withExtraCards(SPLASH_GROUND_ONLY_STANDARD, SPLASH_UNRESTRICTED_STANDARD);
        PVector<TriggeredSplash> triggered = TreePVector.<TriggeredSplash>empty()
                .plus(new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, SPLASH_UNRESTRICTED_CARD, ATTACKER, 0))
                .plus(new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, SPLASH_GROUND_ONLY_CARD, ATTACKER, 0));
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(groundVictim, PLANET, 0)
                .unit(flyingVictim, PLANET, 0)
                // A base elsewhere keeps the defender from being wiped out (WIN-BG-080) once both
                // of these units die — beside the point of this test, which is Step 8's own
                // ordering/restriction, not Elimination Victory.
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SPLASH_DAMAGE, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withTriggeredSplash(triggered),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome flyingAgainstGroundOnly = Decider.decide(
                state, testCatalog, new Command.ChooseSplashCasualty(DEFENDER, ORDER, flyingVictim));
        assertEquals(
                new Rejection.UnitNotAValidTarget(flyingVictim, RuleId.KEY_BG_190),
                assertInstanceOf(DecideOutcome.Refused.class, flyingAgainstGroundOnly).rejection());

        DecideOutcome.Decided first = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                state, testCatalog, new Command.ChooseSplashCasualty(DEFENDER, ORDER, groundVictim)));
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, groundVictim, splash(ATTACKER, 9022)),
                        new Event.SplashCasualtyResolved(
                                ORDER, new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, SPLASH_GROUND_ONLY_CARD, ATTACKER, 0), false)),
                first.events());

        GameState afterFirst = Applier.applyAll(state, first.events());
        DecideOutcome.Decided second = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                afterFirst, testCatalog, new Command.ChooseSplashCasualty(DEFENDER, ORDER, flyingVictim)));
        // Beyond this prefix, the cascade continues into the battle's own conclusion (no skirmishes
        // and no triggered splash left) — beside the point of this test, Step 8's own ordering.
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, flyingVictim, splash(ATTACKER, 9023)),
                        new Event.SplashCasualtyResolved(
                                ORDER, new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, SPLASH_UNRESTRICTED_CARD, ATTACKER, 0), false)),
                second.events().subList(0, 2));
    }

    /**
     * {@code RuleId.KEY_BG_120}/{@code RuleId.KEY_BG_210}: a triggered splash card that also carries
     * {@code Ability.ReturnsToTechnologyDeck} (mirrors real Increased Reaver Capacity's own dual
     * ability list, per {@code CatalogFixtures}) resolves into {@code returnedToTechnologyDeck}, not
     * the ordinary discard pile.
     */
    @Test
    void chooseSplashCasualtyRoutesAReturnsToTechnologyDeckCardToTheTechnologyDeckInsteadOfDiscard() {
        CardId returnsToDeckSplashCardId = new CardId(9026);
        CardDef.CombatCard.Standard returnsToDeckSplashCard = new CardDef.CombatCard.Standard(
                returnsToDeckSplashCardId, "Test Increased Reaver Capacity", 6, 8, 1, 1, UnitIconSet.any(), "",
                TreePVector.<Ability>empty()
                        .plus(new Ability.Splash(SplashRestriction.GROUND))
                        .plus(new Ability.ReturnsToTechnologyDeck()));
        Catalog testCatalog = withExtraCards(returnsToDeckSplashCard);
        UnitId groundVictim = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 5);
        PVector<TriggeredSplash> triggered = TreePVector.<TriggeredSplash>empty()
                .plus(new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, returnsToDeckSplashCardId, ATTACKER, 0));
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(groundVictim, PLANET, 0)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SPLASH_DAMAGE, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withTriggeredSplash(triggered),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                state, testCatalog, new Command.ChooseSplashCasualty(DEFENDER, ORDER, groundVictim)));

        // Beyond this prefix, the cascade continues into the battle's own conclusion (no skirmishes
        // and no triggered splash left) — beside the point of this test, KEY-BG-120's own routing.
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(DEFENDER, groundVictim, splash(ATTACKER, 9026)),
                        new Event.SplashCasualtyResolved(
                                ORDER, new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, returnsToDeckSplashCardId, ATTACKER, 0), true)),
                decided.events().subList(0, 2));
    }

    /**
     * {@code RuleId.KEY_BG_200}'s own "as many as possible": an entry with no eligible candidate at
     * all — Nuke's own unrestricted {@code TriggeredSplash.ExtraCasualty}, but the affected player
     * has zero units left in the contested area — resolves automatically with no destruction,
     * {@code Decider}'s own auto-transition arm rather than a player command.
     */
    @Test
    void autoTransitionResolvesAnExtraCasualtyEntryWithNoEligibleCandidateWithoutDestroyingAnything() {
        PVector<TriggeredSplash> triggered =
                TreePVector.<TriggeredSplash>empty().plus(new TriggeredSplash.ExtraCasualty(BattleSide.ATTACKER));
        Frame.BattleFrame frame = new Frame.BattleFrame(BattleStep.RESOLVE_SPLASH_DAMAGE, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                .withTriggeredSplash(triggered);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .order(ORDER, PLANET)
                .stack(frame, new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        List<Event> events = BattleDecider.autoTransition(state, CATALOG, frame);

        assertEquals(
                List.of(new Event.SplashCasualtyResolved(ORDER, new TriggeredSplash.ExtraCasualty(BattleSide.ATTACKER), false)),
                events);
    }

    // -- F13 / BW8.6: Ability.ForcesOpponentToDestroyMatchingUnit --

    /**
     * F13 (BW8.6): the ability's own candidate set is battle-wide, not skirmish-scoped — {@code
     * DEFENDER_UNIT_2} belongs to no skirmish at all, only the contested area, and its mere presence
     * there is enough to make the trigger pause. Zero-attack cards on both sides keep the front
     * lines themselves alive, so this proves the trigger fires independent of either front line's
     * own fate (unlike {@code GrantsCollateralDamage}'s own "if not destroyed" gate — the printed
     * text names no such condition, see {@code Ability.ForcesOpponentToDestroyMatchingUnit}'s own
     * Javadoc).
     */
    @Test
    void forcedDestroyAwaitsAChoiceScopedToTheWholeBattleNotJustTheSkirmish() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.of(FORCES_DESTROY_CARD), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        Catalog testCatalog =
                withExtraCards(FORCES_DESTROY_REINFORCEMENT, ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(
                List.of(new Event.ForcedDestroyChoiceAwaited(ORDER, 0, BattleSide.ATTACKER, 0)),
                decided.events().subList(1, decided.events().size()));
    }

    /**
     * F13 (BW8.6): the ability fizzles silently, with no pause at all, when the opposing side has
     * no live unit anywhere in the contested area — here, the defender's own front line is the only
     * defending unit in the area, and it is destroyed by the real ZERG_STANDARD_1/TERRAN_STANDARD_1
     * mutual-destruction fixture ({@code mindControlDoesNotTriggerWhenTheOpposingFrontLineWasAlreadyDestroyed}'s
     * own precedent). Reserve units for both sides on {@code OTHER_PLANET} keep neither player
     * eliminated ({@code WIN-BG-090}), the same insurance {@code BW8.2}'s own "stillOpen" fixtures
     * needed for a self-destructing ability, here needed because this fixture destroys both front
     * lines mutually. Asserted by absence rather than an exact list, since the cascade past this
     * single, only skirmish's own resolution is beside the point of what this test checks.
     */
    @Test
    void forcedDestroyDoesNotTriggerWhenTheOpponentHasNoUnitsInTheContestedArea() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(FORCES_DESTROY_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(FORCES_DESTROY_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .planet(OTHER_PLANET, 1)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(ATTACKER_UNIT_2, OTHER_PLANET, 0)
                .unit(DEFENDER_UNIT_2, OTHER_PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().noneMatch(Event.ForcedDestroyChoiceAwaited.class::isInstance));
    }

    /**
     * {@code RuleId.HERO_BW_070}: heroes are excluded from {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit}'s own candidate set, the same shared filter
     * ({@code UnitPredicateQuery.matches}) proven directly in {@code UnitPredicateQueryTest}. Reuses
     * {@link #forcedDestroyDoesNotTriggerWhenTheOpponentHasNoUnitsInTheContestedArea}'s own real
     * ZERG_STANDARD_1/TERRAN_STANDARD_1 mutual-destruction fixture (rather than {@link
     * #forcedDestroyAwaitsAChoiceScopedToTheWholeBattleNotJustTheSkirmish}'s zero-attack cards,
     * which would leave the ordinary front line itself alive as a second, non-hero candidate and
     * mask the exclusion) so the front lines destroy each other, leaving only a hero — minted via
     * {@code .heroUnit(...)} — as the sole remaining unit in the contested area. With that one
     * candidate filtered out, the trigger fizzles silently, mirroring that same test's own "no
     * eligible candidates" assertion shape.
     */
    @Test
    void forcedDestroyDoesNotTriggerWhenTheOnlyCandidateIsAHero() {
        UnitId heroCandidate = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 90);
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERG_STANDARD_1), Optional.of(FORCES_DESTROY_CARD), false),
                new Skirmish.CardPlacement(Optional.of(TERRAN_STANDARD_1), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(FORCES_DESTROY_REINFORCEMENT);
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .planet(OTHER_PLANET, 1)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .heroUnit(heroCandidate, PLANET, 0, new LeadershipCardId(Faction.RAYNOR, Stage.I, 0))
                .unit(ATTACKER_UNIT_2, OTHER_PLANET, 0)
                .unit(DEFENDER_UNIT_2, OTHER_PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().noneMatch(Event.ForcedDestroyChoiceAwaited.class::isInstance));
    }

    /**
     * {@code awaitingForcedDestroyChoice(ATTACKER)}, with a battle-wide reserve unit ({@code
     * DEFENDER_UNIT_2}) among the candidates. A second, untouched skirmish ({@code ATTACKER_UNIT_2}
     * vs. {@code DEFENDER_ZERGLING}) keeps the battle from cascading to its own conclusion once
     * skirmish 0 resolves — the same "stillOpen" shape {@code BW8.2}'s own fixtures use.
     */
    private static GameState pendingForcedDestroyChoiceState() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.of(FORCES_DESTROY_CARD), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        Skirmish stillOpen = new Skirmish(
                ATTACKER_UNIT_2, DEFENDER_ZERGLING, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .unit(ATTACKER_UNIT_2, PLANET, 0)
                .unit(DEFENDER_ZERGLING, PLANET, 0)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.from(List.of(resolvingThis, stillOpen)))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingAbilityChoice(Optional.of(new PendingBattleDecision.AbilityPause(
                                                PendingBattleDecision.AbilityPause.Kind.FORCED_DESTROY, BattleSide.ATTACKER, 0))))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();
    }

    /**
     * F13 (BW8.6): {@code Command.ChooseForcedDestroyTarget} destroys a candidate that belongs to
     * no skirmish at all ({@code DEFENDER_UNIT_2}, a battle-wide reserve unit), proving the
     * candidate set is genuinely battle-wide, then finalizes the skirmish (the defender, the
     * ability's non-owner, has no end-of-Destroy-Units ability of his own here).
     */
    @Test
    void chooseForcedDestroyTargetDestroysABattleWideReserveUnitNotInTheSkirmishItself() {
        GameState state = pendingForcedDestroyChoiceState();
        Catalog testCatalog =
                withExtraCards(FORCES_DESTROY_REINFORCEMENT, ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.ChooseForcedDestroyTarget(DEFENDER, ORDER, 0, DEFENDER_UNIT_2));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT_2, cardEffect(ATTACKER, 9048)), new Event.SkirmishResolved(ORDER, 0)),
                decided.events());
    }

    @Test
    void chooseForcedDestroyTargetRejectsWhenNoChoiceIsPending() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.ChooseForcedDestroyTarget(DEFENDER, ORDER, 0, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoForcedDestroyChoicePending(RuleId.BTL_BG_210), refused.rejection());
    }

    @Test
    void chooseForcedDestroyTargetRejectsTheAbilityOwnersOwnAttempt() {
        GameState state = pendingForcedDestroyChoiceState();
        Catalog testCatalog =
                withExtraCards(FORCES_DESTROY_REINFORCEMENT, ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.ChooseForcedDestroyTarget(ATTACKER, ORDER, 0, DEFENDER_UNIT_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(DEFENDER, ATTACKER, RuleId.BTL_BG_210), refused.rejection());
    }

    @Test
    void chooseForcedDestroyTargetRejectsATargetOutsideTheCandidateSet() {
        GameState state = pendingForcedDestroyChoiceState();
        Catalog testCatalog =
                withExtraCards(FORCES_DESTROY_REINFORCEMENT, ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.ChooseForcedDestroyTarget(DEFENDER, ORDER, 0, ATTACKER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotAnEligibleCasualty(ATTACKER_UNIT, RuleId.BTL_BG_210), refused.rejection());
    }

    /**
     * F13 (BW8.6): {@code Event.ForcedDestroyChoiceAwaited}'s own fold installs the pending
     * {@code PendingBattleDecision.AbilityPause}, tagged with the {@code Kind} that names this
     * timing.
     */
    @Test
    void applyForcedDestroyChoiceAwaitedInstallsThePendingFacet() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        GameState folded =
                Applier.apply(state, new Event.ForcedDestroyChoiceAwaited(ORDER, 0, BattleSide.ATTACKER, 0));

        Frame.BattleFrame frame = (Frame.BattleFrame) folded.flow().stack().get(0);
        assertEquals(
                Optional.of(new PendingBattleDecision.AbilityPause(
                        PendingBattleDecision.AbilityPause.Kind.FORCED_DESTROY, BattleSide.ATTACKER, 0)),
                frame.resolvingSkirmish().orElseThrow().awaitingAbilityChoice());
    }

    // -- D4/F4 (BW9.9): AbilityTiming.ON_CARDS_REVEALED/CandidateScope.SKIRMISH (Feedback's own shape) --

    /**
     * D4/F4 (BW9.9): an {@code ON_CARDS_REVEALED}-timed forced-destroy trigger pauses right after
     * {@code Event.CombatCardsFlipped} (sub-step (a) alone — {@code RuleId.BTL_BG_150}) but before
     * {@code Event.SkirmishCardsRevealed} (sub-step (b), the frozen final values) is ever
     * published: per {@code RuleId.BTL_BG_210}, Feedback's own printed text carries no italicized
     * timing, so it resolves during sub-step (b) — i.e. after cards are shown, not before — contrast
     * {@code forcedDestroyAwaitsAChoiceScopedToTheWholeBattleNotJustTheSkirmish}'s own {@code
     * END_OF_DESTROY_UNITS} instance, where the bundled reveal is always event 0.
     */
    @Test
    void forcedDestroyAtOnCardsRevealedPausesAfterCardsFlipButBeforeValuesAreComputed() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(
                        Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.of(FORCES_DESTROY_ON_REVEAL_CARD), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(
                FORCES_DESTROY_ON_REVEAL_REINFORCEMENT, ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.CombatCardsFlipped(
                                ORDER, 0, ZERO_ATTACK_ATTACKER_CARD, Optional.of(FORCES_DESTROY_ON_REVEAL_CARD),
                                ZERO_ATTACK_DEFENDER_CARD, Optional.empty()),
                        new Event.PreValueForcedDestroyChoiceAwaited(ORDER, 0, BattleSide.ATTACKER, 0)),
                decided.events());
        assertTrue(decided.events().stream().noneMatch(Event.SkirmishCardsRevealed.class::isInstance),
                "final values aren't computed/published until the forced destroy resolves");
    }

    /**
     * D4 (BW9.9): {@code CandidateScope.SKIRMISH} excludes a unit that exists battle-wide but isn't
     * this skirmish's own front line or one of its supporting units — contrast {@code
     * chooseForcedDestroyTargetDestroysABattleWideReserveUnitNotInTheSkirmishItself}'s own {@code
     * CandidateScope.BATTLE} instance, where the identical reserve unit is a legal target. The
     * skirmish's own opposing front line ({@code DEFENDER_UNIT}) is still a legal target either way.
     */
    @Test
    void forcedDestroyAtOnCardsRevealedIsScopedToTheSkirmishNotTheWholeBattle() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(
                        Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.of(FORCES_DESTROY_ON_REVEAL_CARD), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(
                FORCES_DESTROY_ON_REVEAL_REINFORCEMENT, ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);
        GameState state = resolveSkirmishesState(
                        TreePVector.singleton(resolvingThis),
                        Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                .withAwaitingAbilityChoice(Optional.of(new PendingBattleDecision.AbilityPause(
                                        PendingBattleDecision.AbilityPause.Kind.PRE_VALUE_FORCED_DESTROY, BattleSide.ATTACKER, 0)))))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome offSkirmish = Decider.decide(
                state, testCatalog, new Command.ChooseForcedDestroyTarget(DEFENDER, ORDER, 0, DEFENDER_UNIT_2));
        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, offSkirmish);
        assertEquals(new Rejection.UnitNotAnEligibleCasualty(DEFENDER_UNIT_2, RuleId.BTL_BG_210), refused.rejection());

        DecideOutcome frontLine = Decider.decide(
                state, testCatalog, new Command.ChooseForcedDestroyTarget(DEFENDER, ORDER, 0, DEFENDER_UNIT));
        assertInstanceOf(DecideOutcome.Decided.class, frontLine);
    }

    /**
     * D4/F4/D5 (BW9.9): destroying {@code DEFENDER_UNIT_2} — a supporting unit contributing its own
     * {@code UnitDef.supportValue} (1) to the defender's own final attack — before the reveal
     * changes {@code Event.SkirmishCardsRevealed}'s subsequently-published values: the defender's
     * own final attack is {@code 0} (support gone), not the {@code 1} it would be had the unit
     * survived to be counted by {@code ValuePipeline.compute}'s own live read of {@code
     * ownSupportingUnits}. This is the general mechanism D5's own Feedback-specific "reinforcement
     * goes inert" finding rests on (BW9.11's job to prove for the real card).
     */
    @Test
    void forcedDestroyAtOnCardsRevealedDestroyingASupportingUnitChangesTheSubsequentlyPublishedFinalValues() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(DEFENDER_UNIT_2),
                new Skirmish.CardPlacement(
                        Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.of(FORCES_DESTROY_ON_REVEAL_CARD), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(
                FORCES_DESTROY_ON_REVEAL_REINFORCEMENT, ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);
        GameState state = resolveSkirmishesState(
                        TreePVector.singleton(resolvingThis),
                        Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                .withAwaitingAbilityChoice(Optional.of(new PendingBattleDecision.AbilityPause(
                                        PendingBattleDecision.AbilityPause.Kind.PRE_VALUE_FORCED_DESTROY, BattleSide.ATTACKER, 0)))))
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, testCatalog, new Command.ChooseForcedDestroyTarget(DEFENDER, ORDER, 0, DEFENDER_UNIT_2));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT_2, cardEffect(ATTACKER, 9050)), decided.events().get(0));
        Event.SkirmishCardsRevealed revealed =
                assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(1));
        assertEquals(
                new Event.SkirmishCardsRevealed.SideResult(
                        ZERO_ATTACK_ATTACKER_CARD, Optional.of(FORCES_DESTROY_ON_REVEAL_CARD), true, true, 0, 5),
                revealed.attacker());
        assertEquals(
                new Event.SkirmishCardsRevealed.SideResult(ZERO_ATTACK_DEFENDER_CARD, Optional.empty(), false, true, 0, 5),
                revealed.defender());
    }

    // -- BW9.11 (D5): Feedback's own real card, proving the abstract mechanism the two tests above
    // establish actually cancels a real opponent's Reinforcement card --

    /**
     * D5: the attacker plays the real Feedback card, forcing the defender to destroy his own Queen
     * — the skirmish's only assist unit ({@code UnitPredicate.AssistUnit}). The attacker's own
     * front line is a Dark Archon so Feedback's own {@code reinforcementEligible} holds for its
     * owner too (Feedback prints {@code matching_units: dark_archon}, per {@code
     * docs/data/bw_tech_cards.ods} — without a Dark Archon of his own, the attacker's Feedback
     * would itself be inert, and the forced-destroy trigger would never fire at all). The
     * defender's own Reinforcement card, the real Ensnare (matching only a Queen, {@code
     * matchesSupportUnits}), goes inert once that Queen dies: {@code reinforcementEligible} flips
     * to {@code false} (proving the printed "then canceled" clause fires with no explicit {@code
     * Cancel} ability of its own — D5's whole point), Ensnare's own {@code Gain(0, 1)} no longer
     * raises the defender's final health above the printed 5, and its {@code
     * NullifiesOpposingSupport} no longer zeroes the attacker's own Hydralisk support contribution
     * (1) out of the published final attack — "zero bonus and zero abilities", not merely a
     * missing bonus.
     */
    @Test
    void feedbackForcesTheOpponentsOwnEnsnareInertOnceItsLastMatchingQueenDies() {
        CardId feedback = techCardNamed(Faction.TASSADAR, "Feedback");
        CardId ensnare = techCardNamed(Faction.OVERMIND, "Ensnare");
        UnitId attackerDarkArchon = new UnitId(ATTACKER, CatalogFixtures.PROTOSS_DARK_ARCHON, 0);
        Skirmish resolvingThis = new Skirmish(
                attackerDarkArchon, DEFENDER_UNIT, HashTreePSet.from(List.of(HYDRALISK_UNIT, DEFENDER_QUEEN)),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_ATTACKER_CARD), Optional.of(feedback), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.of(ensnare), false));
        Catalog testCatalog = withExtraCards(ZERO_ATTACK_ATTACKER_STANDARD, ZERO_ATTACK_DEFENDER_STANDARD);
        GameState state = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .broodWar(true)
                .unit(attackerDarkArchon, PLANET, 0)
                .unit(HYDRALISK_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_QUEEN, PLANET, 0)
                .build();

        DecideOutcome pauseOutcome = Decider.decide(state, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));
        DecideOutcome.Decided paused = assertInstanceOf(DecideOutcome.Decided.class, pauseOutcome);
        assertEquals(
                List.of(
                        new Event.CombatCardsFlipped(
                                ORDER, 0, ZERO_ATTACK_ATTACKER_CARD, Optional.of(feedback),
                                ZERO_ATTACK_DEFENDER_CARD, Optional.of(ensnare)),
                        new Event.PreValueForcedDestroyChoiceAwaited(ORDER, 0, BattleSide.ATTACKER, 0)),
                paused.events());

        GameState afterFlip = Applier.applyAll(state, paused.events());
        DecideOutcome destroyOutcome = Decider.decide(
                afterFlip, testCatalog, new Command.ChooseForcedDestroyTarget(DEFENDER, ORDER, 0, DEFENDER_QUEEN));
        DecideOutcome.Decided destroyed = assertInstanceOf(DecideOutcome.Decided.class, destroyOutcome);
        assertEquals(new Event.UnitDestroyed(DEFENDER, DEFENDER_QUEEN, cardEffect(ATTACKER, 318)), destroyed.events().get(0));
        Event.SkirmishCardsRevealed revealed =
                assertInstanceOf(Event.SkirmishCardsRevealed.class, destroyed.events().get(1));

        assertFalse(revealed.defender().reinforcementEligible(),
                "Ensnare's last matching unit (the Queen) is dead: the reinforcement is canceled");
        assertEquals(5, revealed.defender().finalHealth(), "no +1 gain: Ensnare's own bonus is inert");
        assertEquals(1, revealed.attacker().finalAttack(),
                "the Hydralisk's own support value now survives into the final attack: Ensnare's "
                        + "NullifiesOpposingSupport is inert too, not just its Gain");
    }

    // -- D4 (Step 7 refactor, Part 2): two forced-destroy timings on one side --

    /**
     * D4 ({@code RuleId.BTL_BG_210}): a side holding a forced destroy at <em>each</em> Step-7 timing
     * must resume at the one that actually paused. Both used to write the same {@code
     * awaitingForcedDestroyChoice} facet, carrying only a {@code BattleSide}, so {@code
     * SkirmishResolutionDecider} told them apart by re-deriving the ability — taking the
     * <em>first</em> {@code Ability.ForcesOpponentToDestroyMatchingUnit} in the side's active list
     * regardless of timing. Here that first one is the standard card's {@code ON_CARDS_REVEALED}
     * copy ({@code SkirmishResolutionDecider#activeAbilitiesFor} lists standard before
     * reinforcement), which is inert this skirmish — it is predicated on flying units and every
     * defending unit is ground — while the reinforcement's end-of-Destroy-Units copy is what
     * genuinely paused. The old code therefore validated the command against the wrong ability's
     * candidate pool and would have resumed at the wrong stage; {@code
     * PendingBattleDecision.AbilityPause#kind} records which stage parked instead of re-deriving it.
     *
     * <p><strong>Not reachable with printed cards</strong>, so this is hardening rather than a
     * live-bug fix: no printed design carries an end-of-Destroy-Units forced destroy at all (Feedback
     * is {@code ON_CARDS_REVEALED}; Charon Boosters, Leg Enhancements and Zeratul are {@code
     * START_OF_BATTLE}), and Feedback — the only skirmish-pausing copy — is a Reinforcement, which
     * {@code activeAbilitiesFor} always orders ahead of the play-area and hero grants. Synthetic
     * cards are the only way to put the two timings in the order that exposes the re-derivation,
     * mirroring {@code FORCES_DESTROY_REINFORCEMENT}'s own precedent.
     */
    @Test
    void forcedDestroyResumesAtTheTimingThatActuallyPaused() {
        Skirmish resolvingThis = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(
                        Optional.of(FORCES_DESTROY_ON_REVEAL_STANDARD_CARD), Optional.of(FORCES_DESTROY_CARD), false),
                new Skirmish.CardPlacement(Optional.of(ZERO_ATTACK_DEFENDER_CARD), Optional.empty(), false));
        Catalog testCatalog = withExtraCards(
                FORCES_DESTROY_ON_REVEAL_STANDARD, FORCES_DESTROY_REINFORCEMENT, ZERO_ATTACK_DEFENDER_STANDARD);
        GameState opened = resolveSkirmishesState(TreePVector.singleton(resolvingThis), Optional.empty())
                .unit(ATTACKER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT, PLANET, 0)
                .unit(DEFENDER_UNIT_2, PLANET, 0)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome.Decided resolve = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(opened, testCatalog, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
        assertTrue(
                resolve.events().stream().noneMatch(Event.PreValueForcedDestroyChoiceAwaited.class::isInstance),
                "the standard card's own flying-only copy has no candidate: no pre-value pause: "
                        + resolve.events());
        assertTrue(
                resolve.events().stream().anyMatch(Event.ForcedDestroyChoiceAwaited.class::isInstance),
                "the reinforcement's own end-of-Destroy-Units copy is what pauses: " + resolve.events());
        GameState awaitingChoice = Applier.applyAll(opened, resolve.events());

        DecideOutcome outcome = Decider.decide(awaitingChoice, testCatalog,
                new Command.ChooseForcedDestroyTarget(DEFENDER, ORDER, 0, DEFENDER_UNIT_2));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(
                decided.events().contains(new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT_2, cardEffect(ATTACKER, 9048))),
                "validated against the ability that actually paused, not the first one of its type: "
                        + decided.events());
        assertTrue(
                decided.events().stream().noneMatch(Event.SkirmishCardsRevealed.class::isInstance),
                "resumed after the end-of-Destroy-Units ability, not back at the pre-value stage — "
                        + "re-entering there would republish the reveal: " + decided.events());
        assertTrue(
                decided.events().stream().anyMatch(Event.SkirmishResolved.class::isInstance),
                "the only outstanding obligation is discharged, so the skirmish resolves: " + decided.events());
    }
}
