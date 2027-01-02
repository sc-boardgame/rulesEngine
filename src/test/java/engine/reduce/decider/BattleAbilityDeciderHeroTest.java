package engine.reduce.decider;

import static engine.UnitLossFixtures.unitEffect;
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
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GuardTokenId;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlanetId;
import engine.state.PendingBattleDecision;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * BW10.4 ({@code RuleId.HERO_BW_030}, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5's
 * "five hero combat profiles"): {@code Command.UseHeroStartOfBattleAbility}'s own Step-2 shape —
 * Jim Raynor's {@code Ability.GrantsBattleWideBonus} and Zeratul's {@code
 * Ability.ForcesOpponentToDestroyMatchingUnit} — proved against real hero data, mirroring {@code
 * BattleDeciderTest}'s own Charon Boosters/Leg Enhancements tests for the structurally identical
 * Technology-card path. Decision D4's own hero/Technology-card disambiguation (a Tassadar player
 * can legally own both Zeratul and Leg Enhancements at once) gets its own dedicated test.
 */
class BattleAbilityDeciderHeroTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

    private static final LeadershipCardId JIM_RAYNOR = new LeadershipCardId(Faction.RAYNOR, Stage.II, 0);
    private static final LeadershipCardId ZERATUL = new LeadershipCardId(Faction.TASSADAR, Stage.II, 0);

    private static Player player(PlayerId id, Faction faction, PSet<CardId> playAreaTechnologies) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                playAreaTechnologies, false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePMap.empty());
    }

    private static GameStateBuilder startOfBattleState(BattleSide awaiting) {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.TASSADAR, HashTreePSet.empty()))
                .player(player(DEFENDER, Faction.TASSADAR, HashTreePSet.empty()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(awaiting)));
    }

    private static CardId techCardNamed(Faction faction, String techName) {
        for (CardId id : CATALOG.factionCardPool().get(faction)) {
            if (CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech && tech.techName().equals(techName)) {
                return id;
            }
        }
        throw new IllegalStateException("no such tech card in " + faction + "'s pool: " + techName);
    }

    // -- Jim Raynor: Ability.GrantsBattleWideBonus is automatic, not a Command.UseHeroStartOfBattleAbility target --

    /**
     * Gap-fix (see {@code docs/plans/gap-fix-raynor-automatic-bonus-plan.md}): Raynor's own printed
     * clause ("when it is present at the start of a battle, receive +1 attack in each skirmish")
     * carries no optionality, unlike Zeratul's "At the start of a battle:" — so it is not one of
     * {@code BTL-BG-030}'s Step-2 abilities at all, and this command refuses him exactly the way it
     * already refuses Fenix/The Norad II/Gantrithor (no Step-2 clause). The automatic grant itself
     * is proved at {@code BattleDecider#battleInitEvents}'s own level — see {@code
     * BattleDeciderTest}'s Raynor-presence coverage.
     */
    @Test
    void useHeroStartOfBattleAbilityRefusesRaynorSinceHisClauseIsAutomaticNotACommand() {
        UnitId raynor = new UnitId(ATTACKER, CatalogFixtures.TERRAN_VULTURE, 0);
        GameState state = startOfBattleState(BattleSide.ATTACKER)
                .heroUnit(raynor, PLANET, 0, JIM_RAYNOR)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseHeroStartOfBattleAbility(ATTACKER, ORDER, raynor));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotAHeroStartOfBattleAbility(raynor, RuleId.HERO_BW_030), refused.rejection());
    }

    // -- Zeratul: Ability.ForcesOpponentToDestroyMatchingUnit --

    @Test
    void useHeroStartOfBattleAbilityZeratulPausesWhenTheOpponentHasAGroundUnit() {
        UnitId zeratul = new UnitId(DEFENDER, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0);
        UnitId attackerMarine = new UnitId(ATTACKER, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = startOfBattleState(BattleSide.DEFENDER)
                .heroUnit(zeratul, PLANET, 0, ZERATUL)
                .unit(attackerMarine, PLANET, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseHeroStartOfBattleAbility(DEFENDER, ORDER, zeratul));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.StartOfBattleForcedDestroyChoiceAwaited(ORDER, BattleSide.DEFENDER, Optional.of(zeratul))),
                decided.events());
    }

    @Test
    void useHeroStartOfBattleAbilityZeratulFizzlesWithNoGroundOpponentUnits() {
        UnitId zeratul = new UnitId(DEFENDER, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0);
        UnitId attackerWraith = new UnitId(ATTACKER, CatalogFixtures.TERRAN_WRAITH, 0);
        GameState state = startOfBattleState(BattleSide.DEFENDER)
                .heroUnit(zeratul, PLANET, 0, ZERATUL)
                .unit(attackerWraith, PLANET, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseHeroStartOfBattleAbility(DEFENDER, ORDER, zeratul));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BattleStepAdvanced(BattleStep.DRAW_COMBAT_CARDS)), List.of(decided.events().get(0)));
    }

    @Test
    void chooseStartOfBattleForcedDestroyTargetResolvesZeratulsOwnPendingPause() {
        UnitId zeratul = new UnitId(DEFENDER, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0);
        UnitId attackerMarine = new UnitId(ATTACKER, CatalogFixtures.TERRAN_MARINE, 0);
        GameState opened = startOfBattleState(BattleSide.DEFENDER)
                .heroUnit(zeratul, PLANET, 0, ZERATUL)
                .unit(attackerMarine, PLANET, 0)
                .build();
        GameState state = Applier.apply(opened,
                new Event.StartOfBattleForcedDestroyChoiceAwaited(ORDER, BattleSide.DEFENDER, Optional.of(zeratul)));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseStartOfBattleForcedDestroyTarget(ATTACKER, ORDER, attackerMarine));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.UnitDestroyed(ATTACKER, attackerMarine, unitEffect(DEFENDER, new UnitId(DEFENDER, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0)))));
        assertTrue(decided.events().contains(new Event.StartOfBattleForcedDestroyResolved(ORDER)));
    }

    /**
     * D4: a Tassadar player can legally own both Zeratul (hero) and Leg Enhancements (a Protoss
     * Technology card printing the same {@code Ability.ForcesOpponentToDestroyMatchingUnit} shape,
     * gated on {@code UnitPredicate.CostBelowUnitCount(GROUND, PROTOSS_ZEALOT)}) at once. With zero
     * live Zealots, Leg Enhancements' own predicate is false for every candidate regardless of cost
     * ("cost &lt; 0" never holds) — so if {@code BattleAbilityDecider#startOfBattleForcedDestroyAbility}
     * ignored the pending pause's own {@code heroSource} and fell back to scanning {@code
     * Player.playAreaTechnologies} (finding Leg Enhancements first), this command would wrongly
     * refuse a perfectly legal target. It doesn't, because {@code heroSource} routes the recompute to
     * Zeratul's own unconditional {@code UnitPredicate.OfType(GROUND)} instead.
     */
    @Test
    void chooseStartOfBattleForcedDestroyTargetUsesTheHeroAbilityNotAnOwnedTechnologyCardWithTheSameShape() {
        CardId legEnhancements = techCardNamed(Faction.TASSADAR, "Leg Enhancements");
        UnitId zeratul = new UnitId(ATTACKER, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0);
        UnitId defenderMarine = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 0);
        GameState opened = startOfBattleState(BattleSide.ATTACKER)
                .player(player(ATTACKER, Faction.TASSADAR, HashTreePSet.singleton(legEnhancements)))
                .player(player(DEFENDER, Faction.RAYNOR, HashTreePSet.empty()))
                .heroUnit(zeratul, PLANET, 0, ZERATUL)
                .unit(defenderMarine, PLANET, 0)
                .build();
        GameState state = Applier.apply(opened,
                new Event.StartOfBattleForcedDestroyChoiceAwaited(ORDER, BattleSide.ATTACKER, Optional.of(zeratul)));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseStartOfBattleForcedDestroyTarget(DEFENDER, ORDER, defenderMarine));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.UnitDestroyed(DEFENDER, defenderMarine, unitEffect(ATTACKER, new UnitId(ATTACKER, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0)))));
    }

    // -- Applier fold tests (docs/architecture.md §3.1: independent of whether decide would ever
    // legally produce these exact events) --

    /**
     * Gap-fix (see {@code docs/plans/gap-fix-raynor-automatic-bonus-plan.md}): installs onto {@code
     * Frame.BattleFrame.heroBattleWideBonus}, not {@code battleWideBonus} — kept disjoint so
     * Raynor's own automatic grant combines additively with whatever {@code BTL-BG-030}'s shared
     * Step-2 slot separately grants the same side, rather than being overwritten by it.
     */
    @Test
    void applyHeroBattleWideBonusGrantedInstallsTheBonusOntoItsOwnDedicatedField() {
        UnitId raynor = new UnitId(ATTACKER, CatalogFixtures.TERRAN_VULTURE, 0);
        GameState state = startOfBattleState(BattleSide.ATTACKER).heroUnit(raynor, PLANET, 0, JIM_RAYNOR).build();

        GameState folded = Applier.apply(state, new Event.HeroBattleWideBonusGranted(
                ORDER, BattleSide.ATTACKER, raynor, new Ability.GrantsBattleWideBonus(1, 0)));

        Frame.BattleFrame frame = (Frame.BattleFrame) folded.flow().stack().get(0);
        assertEquals(new Ability.GrantsBattleWideBonus(1, 0), frame.heroBattleWideBonus().get(BattleSide.ATTACKER));
        assertFalse(frame.battleWideBonus().containsKey(BattleSide.ATTACKER));
    }

    @Test
    void applyStartOfBattleForcedDestroyChoiceAwaitedInstallsTheHeroSource() {
        UnitId zeratul = new UnitId(DEFENDER, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0);
        GameState state = startOfBattleState(BattleSide.DEFENDER).heroUnit(zeratul, PLANET, 0, ZERATUL).build();

        GameState folded = Applier.apply(state,
                new Event.StartOfBattleForcedDestroyChoiceAwaited(ORDER, BattleSide.DEFENDER, Optional.of(zeratul)));

        Frame.BattleFrame frame = (Frame.BattleFrame) folded.flow().stack().get(0);
        assertEquals(
                Optional.of(new PendingBattleDecision.StartOfBattleForcedDestroy(BattleSide.DEFENDER, Optional.of(zeratul))),
                frame.pendingStartOfBattleForcedDestroy());
    }

    // -- Rejections --

    @Test
    void useHeroStartOfBattleAbilityRefusesAUnitNotOwnedByTheActingPlayer() {
        UnitId raynor = new UnitId(DEFENDER, CatalogFixtures.TERRAN_VULTURE, 0);
        GameState state = startOfBattleState(BattleSide.ATTACKER)
                .heroUnit(raynor, PLANET, 0, JIM_RAYNOR)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseHeroStartOfBattleAbility(ATTACKER, ORDER, raynor));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitNotInContestedArea(raynor, PLANET, 0, RuleId.HERO_BW_030), refused.rejection());
    }

    @Test
    void useHeroStartOfBattleAbilityRefusesAHeroNotInTheContestedArea() {
        UnitId raynor = new UnitId(ATTACKER, CatalogFixtures.TERRAN_VULTURE, 0);
        GameState state = startOfBattleState(BattleSide.ATTACKER)
                .heroUnit(raynor, PLANET, 1, JIM_RAYNOR)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseHeroStartOfBattleAbility(ATTACKER, ORDER, raynor));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitNotInContestedArea(raynor, PLANET, 0, RuleId.HERO_BW_030), refused.rejection());
    }

    /** Fenix's own front-line combat gains aren't a Step-2 clause at all — see {@code HeroFrontLineGainTest}. */
    @Test
    void useHeroStartOfBattleAbilityRefusesAHeroWithNoStartOfBattleClause() {
        LeadershipCardId fenix = new LeadershipCardId(Faction.ALDARIS, Stage.II, 1);
        UnitId fenixUnit = new UnitId(ATTACKER, CatalogFixtures.PROTOSS_DRAGOON, 0);
        GameState state = startOfBattleState(BattleSide.ATTACKER)
                .heroUnit(fenixUnit, PLANET, 0, fenix)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseHeroStartOfBattleAbility(ATTACKER, ORDER, fenixUnit));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotAHeroStartOfBattleAbility(fenixUnit, RuleId.HERO_BW_030), refused.rejection());
    }

    @Test
    void useHeroStartOfBattleAbilityRefusesOutOfTurn() {
        UnitId raynor = new UnitId(ATTACKER, CatalogFixtures.TERRAN_VULTURE, 0);
        GameState state = startOfBattleState(BattleSide.DEFENDER)
                .heroUnit(raynor, PLANET, 0, JIM_RAYNOR)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseHeroStartOfBattleAbility(ATTACKER, ORDER, raynor));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(DEFENDER, ATTACKER, RuleId.HERO_BW_030), refused.rejection());
    }

    // A guard token combining with Raynor's own bonus is covered at the battle-init level now that
    // Raynor's clause is automatic, not a Command.UseHeroStartOfBattleAbility target — see
    // BattleDeciderTest's Raynor-presence coverage and GuardTokenBattleDeciderTest's own
    // guard-token-plus-automatic-Raynor-bonus test.
}
