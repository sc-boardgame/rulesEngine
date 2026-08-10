package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.Catalog;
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
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GuardTokenId;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * {@code RuleId.BTL_BW_035}/{@code RuleId.DEF_BW_060} (BW6, corrected by the gap-fix in {@code
 * docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md}): the guard token's own Step-2
 * start-of-battle discard-for-+2-health option — mirrors {@code BattleDeciderTest}'s own {@code
 * UseEventCardStartOfBattleAbility} coverage, kept in its own file since guard tokens carry no
 * catalog card lookup at all. A guard token is <em>not</em> one of {@code BTL-BG-030}'s shared-slot
 * abilities: it neither requires {@code frame.awaiting()} to name the defender's side nor consumes
 * it, so it must remain usable alongside the defender's own ordinary Step-2 action — while
 * {@code DEF-BW-060}'s own "no combining health-bonus abilities" is enforced by an explicit check
 * instead of the shared slot's incidental protection.
 */
class GuardTokenBattleDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);
    private static final GuardTokenId TOKEN = new GuardTokenId(DEFENDER, 0);
    private static final LeadershipCardId JIM_RAYNOR = new LeadershipCardId(Faction.RAYNOR, Stage.II, 0);

    private static EventCardId eventCardNamed(String printedName) {
        for (var entry : CATALOG.eventCards().entrySet()) {
            if (entry.getValue().printedName().equals(printedName)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("no such Event card in the catalog: " + printedName);
    }

    private static final EventCardId FLAWLESS_DEFENSE_PLAN_CARD = eventCardNamed("Flawless Defense Plan");
    private static final EventCardId FLAWLESS_ATTACK_PLAN_CARD = eventCardNamed("Flawless Attack Plan");

    private static GameStateBuilder startOfBattleState(BattleSide awaiting) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(PlaytestFixtures.minimalPlayer(ATTACKER, Faction.OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(DEFENDER, Faction.RAYNOR))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(awaiting)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    @Test
    void useGuardTokenGrantsPlusTwoHealthAndDiscardsTheTokenWithoutClosingStepTwo() {
        GameState state = startOfBattleState(BattleSide.DEFENDER)
                .guardToken(TOKEN, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, TOKEN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.GuardTokenDiscardedForHealthBonus(
                        DEFENDER, BattleSide.DEFENDER, TOKEN, new Ability.GrantsBattleWideBonus(0, 2))),
                decided.events());

        GameState folded = Applier.applyAll(state, decided.events());
        assertFalse(folded.guardTokens().containsKey(TOKEN));
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, folded.flow().stack().get(0));
        assertEquals(BattleStep.START_OF_BATTLE_ABILITIES, frame.step());
        assertEquals(Optional.of(BattleSide.DEFENDER), frame.awaiting());
        assertTrue(frame.guardTokenHealthBonus().contains(BattleSide.DEFENDER));
        assertFalse(frame.battleWideBonus().containsKey(BattleSide.DEFENDER));
    }

    /**
     * The decoupling itself: a guard token is legal for the defender even while {@code awaiting}
     * still names the attacker — proof it no longer rides {@code BTL-BG-030}'s shared turn cursor.
     */
    @Test
    void useGuardTokenIsLegalWhileTheAttackersTurnIsStillAwaited() {
        GameState state = startOfBattleState(BattleSide.ATTACKER)
                .guardToken(TOKEN, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, TOKEN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState folded = Applier.applyAll(state, decided.events());
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, folded.flow().stack().get(0));
        assertEquals(Optional.of(BattleSide.ATTACKER), frame.awaiting());
        assertTrue(frame.guardTokenHealthBonus().contains(BattleSide.DEFENDER));
    }

    /**
     * Gap-fix (see {@code docs/plans/gap-fix-raynor-automatic-bonus-plan.md}): Raynor's own bonus
     * is granted automatically ({@code BattleDecider#battleInitEvents}, not a {@code
     * Command.UseHeroStartOfBattleAbility}), so this test installs it directly via {@code
     * Event.HeroBattleWideBonusGranted} (simulating battle-init having already run) to prove it
     * coexists with an independently-discarded guard token: the two live in disjoint frame fields
     * ({@code heroBattleWideBonus} vs. {@code guardTokenHealthBonus}) and are read additively by
     * {@code SkirmishResolutionDecider#playAreaAbilitiesFor}.
     */
    @Test
    void useGuardTokenCombinesAdditivelyWithRaynorsAutomaticBonus() {
        UnitId raynor = new UnitId(DEFENDER, CatalogFixtures.TERRAN_VULTURE, 0);
        GameState opened = startOfBattleState(BattleSide.DEFENDER)
                .guardToken(TOKEN, PLANET, 0)
                .heroUnit(raynor, PLANET, 0, JIM_RAYNOR)
                .build();
        GameState withRaynorBonus = Applier.apply(opened, new Event.HeroBattleWideBonusGranted(
                ORDER, BattleSide.DEFENDER, raynor, new Ability.GrantsBattleWideBonus(1, 0)));

        DecideOutcome outcome =
                Decider.decide(withRaynorBonus, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, TOKEN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState folded = Applier.applyAll(withRaynorBonus, decided.events());
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, folded.flow().stack().get(0));
        assertTrue(frame.guardTokenHealthBonus().contains(BattleSide.DEFENDER));
        assertEquals(new Ability.GrantsBattleWideBonus(1, 0), frame.heroBattleWideBonus().get(BattleSide.DEFENDER));
    }

    /**
     * {@code DEF-BW-060}: a second guard token for the same defender in the same contested area is
     * refused once the first has already banked the health bonus.
     */
    @Test
    void useGuardTokenRefusesASecondGuardTokenForTheSameSide() {
        GuardTokenId secondToken = new GuardTokenId(DEFENDER, 1);
        GameState opened = startOfBattleState(BattleSide.DEFENDER)
                .guardToken(TOKEN, PLANET, 0)
                .guardToken(secondToken, PLANET, 0)
                .build();
        DecideOutcome first = Decider.decide(opened, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, TOKEN));
        GameState afterFirst =
                Applier.applyAll(opened, assertInstanceOf(DecideOutcome.Decided.class, first).events());

        DecideOutcome outcome =
                Decider.decide(afterFirst, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, secondToken));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.HealthBonusAlreadyGranted(RuleId.DEF_BW_060), refused.rejection());
    }

    /**
     * The ordering consequence documented on {@code Command.UseGuardToken}: the defender's own
     * ordinary Step-2 action always closes Step 2 once they act ({@code closeStartOfBattleTurn}
     * closes unconditionally for the defender, regardless of which ability was used) — so a guard
     * token attempted afterward is refused as {@code WrongBattleStep} before the health-bonus check
     * is ever reached, whether or not the defender's own action happened to grant health. Unlike
     * {@link #useEventCardStartOfBattleAbilityRefusesFlawlessDefensePlanAfterAGuardToken}'s
     * direction (guard token first, still reachable since a guard token never closes Step 2), this
     * direction can never actually surface {@code HealthBonusAlreadyGranted} — the step-closed
     * refusal always wins first for the only side ({@code DEFENDER}) that can ever use a guard
     * token.
     */
    @Test
    void useGuardTokenAfterTheDefendersOwnNormalSlotClosedStepTwoIsRefusedAsWrongStepNotHealthCollision() {
        GameState opened = startOfBattleState(BattleSide.DEFENDER)
                .guardToken(TOKEN, PLANET, 0)
                .eventCard(FLAWLESS_DEFENSE_PLAN_CARD, new EventCardLocation.InPlayArea(DEFENDER))
                .build();
        DecideOutcome first = Decider.decide(opened, CATALOG,
                new Command.UseEventCardStartOfBattleAbility(DEFENDER, ORDER, FLAWLESS_DEFENSE_PLAN_CARD));
        GameState afterFlawlessDefensePlan =
                Applier.applyAll(opened, assertInstanceOf(DecideOutcome.Decided.class, first).events());

        DecideOutcome outcome =
                Decider.decide(afterFlawlessDefensePlan, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, TOKEN));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongBattleStep(BattleStep.ESTABLISH_SKIRMISHES, RuleId.BTL_BW_035),
                refused.rejection());
    }

    /** The reverse order of {@link #useGuardTokenRefusesAfterFlawlessDefensePlanAlreadyGrantedHealth}. */
    @Test
    void useEventCardStartOfBattleAbilityRefusesFlawlessDefensePlanAfterAGuardToken() {
        GameState opened = startOfBattleState(BattleSide.DEFENDER)
                .guardToken(TOKEN, PLANET, 0)
                .eventCard(FLAWLESS_DEFENSE_PLAN_CARD, new EventCardLocation.InPlayArea(DEFENDER))
                .build();
        DecideOutcome guardOutcome =
                Decider.decide(opened, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, TOKEN));
        GameState afterGuardToken =
                Applier.applyAll(opened, assertInstanceOf(DecideOutcome.Decided.class, guardOutcome).events());

        DecideOutcome outcome = Decider.decide(afterGuardToken, CATALOG,
                new Command.UseEventCardStartOfBattleAbility(DEFENDER, ORDER, FLAWLESS_DEFENSE_PLAN_CARD));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.HealthBonusAlreadyGranted(RuleId.DEF_BW_060), refused.rejection());
    }

    /**
     * Flawless Attack Plan carries no health component, so it never trips {@code DEF-BW-060}'s
     * no-combine check — the defender can use a guard token and Flawless Attack Plan together, with
     * both bonuses landing on the frame.
     */
    @Test
    void useGuardTokenThenFlawlessAttackPlanBothSucceedAndCombine() {
        GameState opened = startOfBattleState(BattleSide.DEFENDER)
                .guardToken(TOKEN, PLANET, 0)
                .eventCard(FLAWLESS_ATTACK_PLAN_CARD, new EventCardLocation.InPlayArea(DEFENDER))
                .build();
        DecideOutcome guardOutcome =
                Decider.decide(opened, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, TOKEN));
        GameState afterGuardToken =
                Applier.applyAll(opened, assertInstanceOf(DecideOutcome.Decided.class, guardOutcome).events());

        DecideOutcome outcome = Decider.decide(afterGuardToken, CATALOG,
                new Command.UseEventCardStartOfBattleAbility(DEFENDER, ORDER, FLAWLESS_ATTACK_PLAN_CARD));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState folded = Applier.applyAll(afterGuardToken, decided.events());
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, folded.flow().stack().get(0));
        assertTrue(frame.guardTokenHealthBonus().contains(BattleSide.DEFENDER));
        assertEquals(new Ability.GrantsBattleWideBonus(2, 0), frame.battleWideBonus().get(BattleSide.DEFENDER));
    }

    @Test
    void useGuardTokenRefusesWhenUsedByTheAttacker() {
        GameState state = startOfBattleState(BattleSide.ATTACKER)
                .guardToken(TOKEN, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseGuardToken(ATTACKER, ORDER, TOKEN));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.GuardTokenNotInContestedArea(TOKEN, RuleId.BTL_BW_035), refused.rejection());
    }

    @Test
    void useGuardTokenRefusesATokenNotInTheContestedArea() {
        GameState state = startOfBattleState(BattleSide.DEFENDER)
                .guardToken(TOKEN, PLANET, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, TOKEN));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.GuardTokenNotInContestedArea(TOKEN, RuleId.BTL_BW_035), refused.rejection());
    }

    @Test
    void useGuardTokenRefusesATokenOwnedBySomeoneElse() {
        GuardTokenId attackerToken = new GuardTokenId(ATTACKER, 0);
        GameState state = startOfBattleState(BattleSide.DEFENDER)
                .guardToken(attackerToken, PLANET, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, attackerToken));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.GuardTokenNotInContestedArea(attackerToken, RuleId.BTL_BW_035), refused.rejection());
    }
}
