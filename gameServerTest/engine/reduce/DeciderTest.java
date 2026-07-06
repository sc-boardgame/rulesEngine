package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BuildStep;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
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

    /** {@code RuleId.EXEC_BG_010}/{@code RuleId.EXEC_BG_020}: the current player's top-of-stack order may be revealed. */
    @Test
    void theExecutionFramesCurrentPlayerMayRevealTheirTopOfStackOrder() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN, top of CHAR: index 3

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        assertEquals(List.of(new Event.OrderRevealed(id, GameStateFixtures.CHAR)), decided.events());
    }

    /**
     * {@code RuleId.EXEC_BG_030}/{@code RuleId.BLD_BG_020}: committing to execute a revealed Build
     * order pushes {@code Frame.BuildFrame} rather than immediately returning the token — Kerrigan
     * has both a base and a unit on CHAR, so {@code BuildStep.UNITS} (the first step) is reachable.
     */
    @Test
    void theExecutionFramesCurrentPlayerMayExecuteTheirRevealedOrder() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed(); // current: KERRIGAN

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        assertEquals(
                List.of(new Event.BuildFrameOpened(id, GameStateFixtures.CHAR, BuildStep.UNITS)),
                decided.events());
    }

    /**
     * {@code RuleId.EXEC_BG_030}: executing a revealed Mobilize/Research order is still the
     * ordinary no-op — only Build orders with a reachable sub-step push a frame.
     */
    @Test
    void executingARevealedNonBuildOrderStillReturnsItImmediately() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.CHAR, 3)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(id, GameStateFixtures.CHAR)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderReturned(id, GameStateFixtures.CHAR),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.KERRIGAN)),
                decided.events());
    }

    /**
     * {@code RuleId.BLD_BG_070}: a Build order resolves to nothing, immediately, when the acting
     * player has neither a friendly base nor a friendly unit on the active planet at all — no
     * {@code Frame.BuildFrame} is ever pushed. Raynor has no orders left at all here, so ({@code
     * RuleId.EXEC_BG_080}) the turn cursor skips straight back to Kerrigan.
     */
    @Test
    void executingABuildOrderWithNeitherBaseNorUnitReturnsItImmediately() {
        PlanetId empty = new PlanetId("mar_sara");
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(empty, 2)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(id, empty)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderReturned(id, empty),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.KERRIGAN)),
                decided.events());
    }

    /**
     * {@code RuleId.BLD_BG_070}: with only a friendly unit and no base, sub-step 1 is skipped
     * ({@code RuleId.BLD_BG_040}), so the frame opens directly at {@code BuildStep.UPGRADES} (still
     * reachable via the unit, {@code RuleId.BLD_BG_050}), not {@code BuildStep.BASE} — a reachable
     * step is never skipped just because the player might not want to use it.
     */
    @Test
    void executingABuildOrderWithOnlyAUnitOpensTheFrameAtUpgradesNotUnits() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.CHAR, 3)
                .unit(new UnitId(CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR, 0)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(id, GameStateFixtures.CHAR)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.BuildFrameOpened(id, GameStateFixtures.CHAR, BuildStep.UPGRADES)),
                decided.events());
    }

    /**
     * {@code RuleId.BLD_BG_030}: from an open {@code BuildFrame} at {@code UNITS}, {@code
     * PassBuildStep} advances to the next reachable step, {@code UPGRADES} — Kerrigan has a base
     * on CHAR, so {@code BASE} (which needs a unit but no base) will never be reachable for her.
     */
    @Test
    void passBuildStepAdvancesToTheNextReachableStep() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PassBuildStep(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BuildStepAdvanced(id, BuildStep.UPGRADES)), decided.events());
    }

    /**
     * {@code RuleId.BLD_BG_030}: from {@code UPGRADES}, with {@code BASE} unreachable ({@code
     * RuleId.BLD_BG_060} requires a friendly unit and no base already present — Kerrigan already
     * has a base on CHAR), {@code PassBuildStep} closes the order out exactly like a non-Build
     * {@code ExecuteOrder} would — {@code OrderReturned}/{@code ExecutionTurnAdvanced}.
     */
    @Test
    void passBuildStepClosesTheOrderWhenNoFurtherStepIsReachable() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UPGRADES);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PassBuildStep(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderReturned(id, GameStateFixtures.CHAR),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR)),
                decided.events());
    }

    /** {@code RuleId.BLD_BG_020}: naming an order with no open {@code BuildFrame} at all is refused. */
    @Test
    void passBuildStepWithNoBuildFrameOpenIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PassBuildStep(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoBuildInProgress(id, RuleId.BLD_BG_020), refused.rejection());
    }

    /** {@code RuleId.BLD_BG_020}: naming a different order than the one the open {@code BuildFrame} belongs to is refused. */
    @Test
    void passBuildStepNamingTheWrongOrderIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId wrong = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 2);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PassBuildStep(GameStateFixtures.KERRIGAN, wrong));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoBuildInProgress(wrong, RuleId.BLD_BG_020), refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_010}: acting on someone else's open {@code BuildFrame} is refused. */
    @Test
    void passBuildStepOutOfTurnIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PassBuildStep(GameStateFixtures.RAYNOR, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, RuleId.EXEC_BG_010),
                refused.rejection());
    }

    /**
     * {@code RuleId.EXEC_BG_030}: {@code ExecuteOrder} is refused before any order has been
     * revealed for the acting player this turn, even if it names their genuine top-of-stack order.
     */
    @Test
    void executingAnOrderThatHasNotBeenRevealedYetIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // nothing revealed yet
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OrderNotRevealed(id, RuleId.EXEC_BG_030), refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_030}: {@code ExecuteOrder} is refused when it names a different order than the revealed one. */
    @Test
    void executingAnOrderOtherThanTheOneRevealedIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed(); // revealed: index 3
        OrderId wrong = new OrderId(GameStateFixtures.KERRIGAN, OrderType.RESEARCH, false, 0);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, wrong));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OrderNotRevealed(wrong, RuleId.EXEC_BG_030), refused.rejection());
    }

    /**
     * {@code RuleId.EXEC_BG_080}: once Raynor has no orders left at all, he's never obstructed —
     * {@code decide} computes "who's next" (architecture.md §3.1) skipping straight back to
     * Kerrigan, with no obstruction logic ({@code EXEC-BG-070}) involved.
     */
    @Test
    void executingAPlayersLastOrderSkipsAnOpponentWithNoOrdersLeftAtAll() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.CHAR, 3)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR)
                .order(id, GameStateFixtures.CHAR)
                .build(); // Raynor already has zero orders left; only Kerrigan has any remaining

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderReturned(id, GameStateFixtures.CHAR),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.KERRIGAN)),
                decided.events(),
                "Raynor has no orders left at all, so EXEC-BG-080 skips straight back to Kerrigan");
    }

    /** {@code RuleId.EXEC_BG_010}: acting out of turn is refused even with a genuinely resolvable order. */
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

    /** {@code RuleId.EXEC_BG_010}: revealing out of turn is refused even with a genuinely revealable order. */
    @Test
    void revealingAnOrderOutOfTurnIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.RAYNOR,
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 3)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, RuleId.EXEC_BG_010),
                refused.rejection());
    }

    /** {@code RuleId.RND_BG_040}: revealing an order requires the Execution Phase to have started. */
    @Test
    void revealingAnOrderBeforeTheExecutionPhaseHasStartedIsRefused() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // still Planning

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.RND_BG_040), refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_030}: only one order may be revealed-and-awaiting-resolution at a time. */
    @Test
    void revealingAnOrderWhenOneIsAlreadyRevealedIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed(); // revealed: index 3
        OrderId revealed = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN, revealed));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OrderAlreadyRevealed(revealed, RuleId.EXEC_BG_030), refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_020}: a buried order cannot be revealed until the ones above it are gone. */
    @Test
    void aBuriedOrderCannotBeRevealedUntilTheOnesAboveItAreGone() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // top of CHAR: index 3; index 2 buried beneath it

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 2)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.OrderNotRevealable(
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 2), RuleId.EXEC_BG_020),
                refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_020}: a player may only reveal his own orders, even on his own turn. */
    @Test
    void aPlayerMayNotRevealAnotherPlayersOrderEvenWhileCurrent() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN; top of TARSONIS: Raynor's index 3

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 3)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.OrderNotRevealable(
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 3), RuleId.EXEC_BG_020),
                refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_050}: the Event-card option resolves the already-revealed order by drawing instead. */
    @Test
    void takingTheEventCardOptionOnTheRevealedOrderDrawsAndReturnsIt() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed(); // revealed: index 3

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.TakeEventCardOption(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        assertEquals(
                List.of(
                        new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(0)),
                        new Event.OrderReturned(id, GameStateFixtures.CHAR),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR)),
                decided.events());
    }

    /** {@code RuleId.EXEC_BG_030}: the Event-card option is refused before any order has been revealed. */
    @Test
    void takingTheEventCardOptionOnAnOrderThatHasNotBeenRevealedYetIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // nothing revealed yet
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.TakeEventCardOption(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OrderNotRevealed(id, RuleId.EXEC_BG_030), refused.rejection());
    }

    /** Same {@code RuleId.EXEC_BG_010} turn guard {@code ExecuteOrder} uses applies to the Event-card option too. */
    @Test
    void takingTheEventCardOptionOutOfTurnIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.TakeEventCardOption(GameStateFixtures.RAYNOR,
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 3)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, RuleId.EXEC_BG_010),
                refused.rejection());
    }

    /** Same {@code RuleId.RND_BG_040} guard {@code ExecuteOrder} uses applies to the Event-card option too. */
    @Test
    void takingTheEventCardOptionBeforeTheExecutionPhaseHasStartedIsRefused() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // still Planning

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.TakeEventCardOption(GameStateFixtures.KERRIGAN,
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.RND_BG_040), refused.rejection());
    }
}
