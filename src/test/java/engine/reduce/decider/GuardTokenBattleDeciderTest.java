package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GuardTokenId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * {@code RuleId.BTL_BW_035}/{@code RuleId.DEF_BW_060} (BW6): the guard token's own Step-2 start-of-battle
 * discard-for-+2-health option — mirrors {@code BattleDeciderTest}'s own {@code
 * UseEventCardStartOfBattleAbility} coverage, kept in its own file since guard tokens carry no
 * catalog card lookup at all.
 */
class GuardTokenBattleDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);
    private static final GuardTokenId TOKEN = new GuardTokenId(DEFENDER, 0);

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
    void useGuardTokenGrantsPlusTwoHealthDiscardsTheTokenAndClosesIntoStepThree() {
        GameState state = startOfBattleState(BattleSide.DEFENDER)
                .guardToken(TOKEN, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseGuardToken(DEFENDER, ORDER, TOKEN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        List<Event> events = decided.events();
        assertEquals(
                new Event.GuardTokenDiscardedForHealthBonus(
                        DEFENDER, BattleSide.DEFENDER, TOKEN, new Ability.GrantsBattleWideBonus(0, 2)),
                events.get(0));
        assertEquals(BattleStep.DRAW_COMBAT_CARDS, ((Event.BattleStepAdvanced) events.get(1)).step());
        assertInstanceOf(Event.CombatCardsDrawn.class, events.get(2));
        assertInstanceOf(Event.CombatCardsDrawn.class, events.get(3));
        assertEquals(BattleStep.ESTABLISH_SKIRMISHES, ((Event.BattleStepAdvanced) events.get(4)).step());

        GameState folded = Applier.applyAll(state, events);
        assertFalse(folded.guardTokens().containsKey(TOKEN));
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, folded.flow().stack().get(0));
        assertEquals(new Ability.GrantsBattleWideBonus(0, 2), frame.battleWideBonus().get(BattleSide.DEFENDER));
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
