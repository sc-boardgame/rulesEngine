package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.UnitId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * Unit tests for {@link Decider#decide} against {@code PlaceOrder} (implementation-plan.md M3):
 * {@code PLAN-BG-020}'s turn schedule, {@code PLAN-BG-040}'s friendly-presence-or-adjacency
 * legality, and {@code PLAN-BG-050}/{@code PLAN-BG-080}'s top-of-stack placement.
 */
class DeciderTest {

    @Test
    void firstPlayerInTurnOrderMayPlaceWhenTheStackIsEmpty() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.CHAR));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR)),
                decided.events());
    }

    @Test
    void anyoneButTheFirstPlayerIsRefusedWhenTheStackIsEmpty() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.RAYNOR, OrderType.BUILD, GameStateFixtures.TARSONIS));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, RuleId.PLAN_BG_020),
                refused.rejection());
    }

    @Test
    void thePendingHeadOfAnActivePlanningFrameMayPlace() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // pending head: RAYNOR

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, GameStateFixtures.TARSONIS));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, false, 0), GameStateFixtures.TARSONIS)),
                decided.events());
    }

    @Test
    void aPlayerNotAtThePendingHeadIsRefused() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // pending head: RAYNOR

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.CHAR));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, RuleId.PLAN_BG_020),
                refused.rejection());
    }

    /** {@code RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}: a new order stacks on top. */
    @Test
    void placingOnTopOfAnExistingStackAppendsToIt() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // CHAR already holds Kerrigan's order

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, GameStateFixtures.CHAR));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, false, 0), GameStateFixtures.CHAR)),
                decided.events());
    }

    @Test
    void aPlanetWithNoFriendlyPresenceOrAdjacencyIsRefused() {
        PlanetId marSara = new PlanetId("mar_sara");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.CHAR, 3)
                .planet(marSara, 2) // no route connects it to anything
                .unit(new UnitId(CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, marSara));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoFriendlyPresence(marSara, RuleId.PLAN_BG_040), refused.rejection());
    }

    @Test
    void aPlanetAdjacentToFriendlyPresenceIsLegal() {
        GameState state = GameStateFixtures.twoPlayerRoundStart(); // Kerrigan has presence on CHAR only

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.RESEARCH, GameStateFixtures.TARSONIS));

        assertInstanceOf(DecideOutcome.Decided.class, outcome);
    }

    /** {@code RuleId.PLAN_BG_015}: only two normal Build tokens exist, so a third is refused. */
    @Test
    void placingAThirdOrderOfTheSameTypeIsRefusedOnceBothTokensAreAlreadyPlaced() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.CHAR, 3)
                .unit(new UnitId(CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR, 0)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1), GameStateFixtures.CHAR)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.CHAR));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.OrderTypeExhausted(OrderType.BUILD, RuleId.PLAN_BG_015),
                refused.rejection());
    }

    /**
     * {@code OrderId.special} tracks a physically distinct pile: a pre-existing special Build
     * order must not count against the two normal Build tokens' cap.
     */
    @Test
    void aSpecialOrderDoesNotCountAgainstTheNormalCap() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.CHAR, 3)
                .unit(new UnitId(CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR, 0)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0), GameStateFixtures.CHAR)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.CHAR));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR)),
                decided.events());
    }

    /**
     * {@code decide}, not {@code Applier}, makes the "Execution begins" judgment call
     * (architecture.md §3.1): placing the round's last order emits {@code
     * Event.ExecutionPhaseBegan} alongside {@code Event.OrderPlaced}, naming {@code turnOrder}'s
     * first player as who executes first ({@code RuleId.EXEC_BG_010}).
     */
    @Test
    void placingTheRoundsLastOrderAlsoEmitsExecutionPhaseBegan() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.CHAR, 3)
                .unit(new UnitId(CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR, 0)
                .stack(new Frame.PlanningFrame(TreePVector.singleton(GameStateFixtures.KERRIGAN)))
                .build(); // one placement left in the round: Kerrigan's

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.CHAR));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderPlaced(
                                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR),
                        new Event.ExecutionPhaseBegan(GameStateFixtures.KERRIGAN)),
                decided.events());
    }

    /** {@code RuleId.RND_BG_030}: placement is a Planning-Phase-only act. */
    @Test
    void placingAnOrderOnceTheExecutionPhaseHasStartedIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.RESEARCH, GameStateFixtures.CHAR));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.RND_BG_030), refused.rejection());
    }

    /** {@code RuleId.RND_BG_040}: executing an order requires the Execution Phase to have started. */
    @Test
    void executingAnOrderBeforeTheExecutionPhaseHasStartedIsRefused() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // still Planning

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.RND_BG_040), refused.rejection());
    }

    /** Same {@code RuleId.RND_BG_040} guard, exercised against an empty stack (before any order is placed at all). */
    @Test
    void executingAnOrderBeforeAnyOrderHasBeenPlacedIsRefused() {
        GameState state = GameStateFixtures.twoPlayerRoundStart(); // stack: empty

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.RND_BG_040), refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_010}/{@code RuleId.EXEC_BG_020}: the current player's top-of-stack order may execute. */
    @Test
    void theExecutionFramesCurrentPlayerMayExecuteTheirTopOfStackOrder() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN, top of CHAR: index 3

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderExecuted(
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3), GameStateFixtures.CHAR)),
                decided.events());
    }

    /** {@code RuleId.EXEC_BG_010}: acting out of turn is refused even with a genuinely executable order. */
    @Test
    void aPlayerActingOutOfTurnIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.RAYNOR,
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 3)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, RuleId.EXEC_BG_010),
                refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_020}: a buried order cannot execute until the ones above it are gone. */
    @Test
    void aBuriedOrderCannotBeExecutedUntilTheOnesAboveItAreGone() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // top of CHAR: index 3; index 2 buried beneath it

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 2)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.OrderNotExecutable(
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 2), RuleId.EXEC_BG_020),
                refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_020}: a player may only execute his own orders, even on his own turn. */
    @Test
    void aPlayerMayNotExecuteAnotherPlayersOrderEvenWhileCurrent() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN; top of TARSONIS: Raynor's index 3

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 3)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.OrderNotExecutable(
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 3), RuleId.EXEC_BG_020),
                refused.rejection());
    }
}
