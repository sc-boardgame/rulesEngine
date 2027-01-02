package engine.reduce.decider;

import static engine.UnitLossFixtures.givenUp;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.CardDef;
import engine.catalog.CatalogFixtures;
import engine.catalog.Cost;
import engine.catalog.Faction;
import engine.catalog.Race;
import engine.catalog.ModuleDefId;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.ResourcePaymentQuery.LegalPaymentOutcome;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.InstallationId;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.LeadershipCardId;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.catalog.Side;
import engine.state.TransportId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * Unit tests for {@link Decider#decide} against {@code PlaceOrder} (docs/implementation-plan.md M3):
 * {@code PLAN-BG-020}'s turn schedule, {@code PLAN-BG-040}'s friendly-presence-or-adjacency
 * legality, and {@code PLAN-BG-050}/{@code PLAN-BG-080}'s top-of-stack placement.
 */
class DeciderTest {

    @Test
    void firstPlayerInTurnOrderMayPlaceAtTheStartOfTheRound() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)),
                decided.events());
    }

    @Test
    void anyoneButTheFirstPlayerIsRefusedAtTheStartOfTheRound() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.RAYNOR, OrderType.BUILD, GameStateFixtures.TARSONIS, false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, RuleId.PLAN_BG_020),
                refused.rejection());
    }

    /**
     * docs/plans/m5-regrouping-plan.md Finding 1: {@code Flow.firstPlayer}, not {@code turnOrder.get(0)},
     * governs who may place the round's first order — a regression test for the fix, using a
     * fixture where the two genuinely differ (impossible to distinguish in any fixture where they
     * happen to coincide, as every M1–M4 fixture did).
     */
    @Test
    void firstPlayerGovernsTheExpectedPlacerEvenWhenTurnOrderDiffers() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.RAYNOR)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 4)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(emptyPlayer(GameStateFixtures.RAYNOR))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0), GameStateFixtures.TARSONIS, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(
                        GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR,
                        GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN,
                        GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN))))
                .build();

        DecideOutcome kerriganAttempt = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, false));
        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, kerriganAttempt);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, RuleId.PLAN_BG_020),
                refused.rejection());

        DecideOutcome raynorAttempt = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.RAYNOR, OrderType.BUILD, GameStateFixtures.TARSONIS, false));
        assertInstanceOf(DecideOutcome.Decided.class, raynorAttempt);
    }

    @Test
    void thePendingHeadOfAnActivePlanningFrameMayPlace() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // pending head: RAYNOR

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, GameStateFixtures.TARSONIS, false));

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
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, RuleId.PLAN_BG_020),
                refused.rejection());
    }

    /** {@code RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}: a new order stacks on top. */
    @Test
    void placingOnTopOfAnExistingStackAppendsToIt() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // PRIDEWATER already holds Kerrigan's order

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, GameStateFixtures.PRIDEWATER, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, false, 0), GameStateFixtures.PRIDEWATER)),
                decided.events());
    }

    @Test
    void aPlanetWithNoFriendlyPresenceOrAdjacencyIsRefused() {
        PlanetId marSara = new PlanetId("mar_sara");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(marSara, 2) // no route connects it to anything
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(
                        GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN,
                        GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR,
                        GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, marSara, false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoFriendlyPresence(marSara, RuleId.PLAN_BG_040), refused.rejection());
    }

    /**
     * {@code RuleId.PLAN_BG_040}: presence on an adjacent planet is enough — a BUILD order, not
     * Research, since M10.2's own {@code RCH-BG-010} additionally requires a friendly base on the
     * target planet itself, which Kerrigan does not have on TARSONIS (Raynor's home planet).
     */
    @Test
    void aPlanetAdjacentToFriendlyPresenceIsLegal() {
        GameState state = GameStateFixtures.twoPlayerRoundStart(); // Kerrigan has presence on PRIDEWATER only

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.TARSONIS, false));

        assertInstanceOf(DecideOutcome.Decided.class, outcome);
    }

    /** {@code RuleId.PLAN_BG_015}: only two normal Build tokens exist, so a third is refused. */
    @Test
    void placingAThirdOrderOfTheSameTypeIsRefusedOnceBothTokensAreAlreadyPlaced() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1), GameStateFixtures.PRIDEWATER)
                .stack(new Frame.PlanningFrame(TreePVector.singleton(GameStateFixtures.KERRIGAN)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, false));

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
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0), GameStateFixtures.PRIDEWATER)
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)),
                decided.events());
    }

    // -- M10.4: SPO-BG-020..030 --

    /**
     * {@code RuleId.SPO_BG_010}/{@code RuleId.MOD_BG_030} ("building R&D modules allows special
     * orders")/{@code RuleId.SPO_BG_020}/{@code RuleId.SPO_BG_030}/{@code RuleId.PLAN_BG_070}
     * (the same restriction, restated, superseded under Brood War by {@code SPO_BW_025}):
     * Kerrigan has built no R&D modules at all (round 1's own forced case), so a special order
     * is refused outright — {@code RuleId.SPO_BG_030}'s "none placeable round 1" falls out of the
     * same {@code 0 >= 0} comparison, not a separate check.
     */
    @Test
    void placingASpecialOrderWithNoRAndDModulesIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, true));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.InsufficientResearchModules(0, RuleId.SPO_BG_020), refused.rejection());
    }

    /** {@code RuleId.SPO_BG_020}: one built R&D module allows exactly one special order to be placed. */
    @Test
    void placingASpecialOrderWithinTheRAndDModuleCountSucceeds() {
        PMap<ModuleType, Integer> moduleCounts = HashTreePMap.singleton(ModuleType.RESEARCH_AND_DEVELOPMENT, 1);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithModuleCounts(3, moduleCounts))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0), GameStateFixtures.PRIDEWATER)),
                decided.events());
    }

    /**
     * {@code RuleId.SPO_BG_020}: with one R&D module built, Kerrigan already has one special
     * order placed this round (any type) — a second is refused, even though its own {@code
     * (type, special)} token pool has room left.
     */
    @Test
    void placingASecondSpecialOrderBeyondTheRAndDModuleCountIsRefused() {
        PMap<ModuleType, Integer> moduleCounts = HashTreePMap.singleton(ModuleType.RESEARCH_AND_DEVELOPMENT, 1);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithModuleCounts(3, moduleCounts))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, true, 0), GameStateFixtures.PRIDEWATER)
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, true));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.InsufficientResearchModules(1, RuleId.SPO_BG_020), refused.rejection());
    }

    /**
     * {@code decide}, not {@code Applier}, makes the "Execution begins" judgment call
     * (docs/architecture.md §3.1): placing the round's last order emits {@code
     * Event.ExecutionPhaseBegan} alongside {@code Event.OrderPlaced}, naming {@code
     * Flow.firstPlayer} as who executes first ({@code RuleId.EXEC_BG_010}).
     */
    @Test
    void placingTheRoundsLastOrderAlsoEmitsExecutionPhaseBegan() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.singleton(GameStateFixtures.KERRIGAN)))
                .build(); // one placement left in the round: Kerrigan's

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderPlaced(
                                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER),
                        new Event.ExecutionPhaseBegan(GameStateFixtures.KERRIGAN)),
                decided.events());
    }

    /**
     * docs/plans/m5-regrouping-plan.md Finding 1's regression test for the same fix, but on the
     * {@code ExecutionPhaseBegan} side: {@code firstPlayer} names who executes first even when
     * {@code turnOrder.get(0)} is a different player.
     */
    @Test
    void executionPhaseBeganNamesFirstPlayerNotTurnOrdersHeadWhenTheyDiffer() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.RAYNOR)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.singleton(GameStateFixtures.KERRIGAN)))
                .build(); // one placement left in the round: Kerrigan's

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderPlaced(
                                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER),
                        new Event.ExecutionPhaseBegan(GameStateFixtures.RAYNOR)),
                decided.events());
    }

    /** {@code RuleId.RND_BG_030}: placement is a Planning-Phase-only act. */
    @Test
    void placingAnOrderOnceTheExecutionPhaseHasStartedIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.RESEARCH, GameStateFixtures.PRIDEWATER, false));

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
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN, top of PRIDEWATER: index 3

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        assertEquals(List.of(new Event.OrderRevealed(id, GameStateFixtures.PRIDEWATER)), decided.events());
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D12) revealing a Mobilize order also opens an
     * order-reveal reaction roster for every opponent holding a live reaction — here, Raynor's
     * Conclave Fleet ({@code LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal}).
     */
    @Test
    void revealingAMobilizeOrderOpensAnOrderRevealReactionRosterForAnOpponentHoldingConclaveFleet() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        LeadershipCardId conclaveFleet = new LeadershipCardId(Faction.ALDARIS, Stage.I, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(playerWithLeadershipCardInPlayArea(GameStateFixtures.RAYNOR, conclaveFleet))
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.empty()))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderRevealed(id, GameStateFixtures.PRIDEWATER),
                        new Event.OrderRevealReactionsOpened(HashTreePSet.singleton(GameStateFixtures.RAYNOR))),
                decided.events());
    }

    /**
     * (Decision D12) Conclave Fleet's reaction is gated to Mobilize reveals only ({@code
     * LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal}'s own printed
     * text) — revealing a Build order never opens a roster even with the same card in play.
     */
    @Test
    void revealingANonMobilizeOrderNeverOpensAnOrderRevealReactionRosterEvenWithConclaveFleetInPlay() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        LeadershipCardId conclaveFleet = new LeadershipCardId(Faction.ALDARIS, Stage.I, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(playerWithLeadershipCardInPlayArea(GameStateFixtures.RAYNOR, conclaveFleet))
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.empty()))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.OrderRevealed(id, GameStateFixtures.PRIDEWATER)), decided.events());
    }

    /**
     * (Decisions D8/D12, BW9.14) revealing a Mobilize order also opens the roster for an opponent
     * holding Protoss Maelstrom's own play-area Technology grant ({@code
     * Ability.BlocksOpposingMobilizeIntoOwnUnitAreas}) — the roster's second consumer alongside
     * Conclave Fleet, read via {@code BattleQuery.playAreaAbilitiesFor} rather than {@code
     * Player.leadershipCardsInPlayArea}.
     */
    @Test
    void revealingAMobilizeOrderOpensAnOrderRevealReactionRosterForAnOpponentHoldingMaelstrom() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        CardId maelstrom = techCardNamed(Faction.TASSADAR, "Maelstrom");
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(playerWithPlayAreaTechnology(GameStateFixtures.RAYNOR, maelstrom))
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.empty()))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderRevealed(id, GameStateFixtures.PRIDEWATER),
                        new Event.OrderRevealReactionsOpened(HashTreePSet.singleton(GameStateFixtures.RAYNOR))),
                decided.events());
    }

    /**
     * {@code RuleId.EXEC_BG_030}/{@code RuleId.BLD_BG_020}: committing to execute a revealed Build
     * order pushes {@code Frame.BuildFrame} rather than immediately returning the token — Kerrigan
     * has both a base and a unit on PRIDEWATER, so {@code BuildStep.UNITS} (the first step) is reachable.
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
                List.of(new Event.BuildingStarted(id, GameStateFixtures.PRIDEWATER, BuildStep.UNITS)),
                decided.events());
    }

    /**
     * {@code RuleId.EXEC_BG_030}/{@code RuleId.MOB_BG_010}/{@code RuleId.MOB_BG_020} (M7.1):
     * committing to execute a revealed Mobilize order pushes {@code Frame.MobilizeFrame}
     * unconditionally — unlike Build, there is no reachable-sub-step guard to fail.
     */
    @Test
    void theExecutionFramesCurrentPlayerMayExecuteTheirRevealedMobilizeOrder() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(emptyPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.MobilizationStarted(id, GameStateFixtures.PRIDEWATER)),
                decided.events());
    }

    /**
     * {@code RuleId.RCH_BG_010}/{@code RCH_BG_020}: executing a revealed Research order with a
     * friendly base present on its planet commits, exactly like Mobilize (see {@code
     * MobilizeDeciderTest}) — pushing {@code Frame.ResearchFrame} and folding in {@code
     * RCH-BG-030}'s mandatory Event-card draw in the same {@code Decided} list. The order stays
     * open (not returned), so the Execution Phase does not end here even though this is the only
     * order left anywhere — closing it out is {@code Command.PassResearchStep}'s own job,
     * exercised by {@code ResearchDeciderTest}. (The no-base refusal path is {@code
     * ResearchDeciderTest.executingAResearchOrderWithNoFriendlyBaseIsRefusedButTheEventCardOptionRemainsLegal}.)
     */
    @Test
    void executingARevealedResearchOrderOpensTheResearchFrameAndDrawsTheMandatoryEventCard() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.RESEARCH, false, 0);
        BaseId kerriganBase = new BaseId(GameStateFixtures.KERRIGAN, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(emptyPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .base(kerriganBase, GameStateFixtures.PRIDEWATER, 0)
                .eventDeck(new EventCardId(10))
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.ResearchStarted(id, GameStateFixtures.PRIDEWATER),
                        new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(10))),
                decided.events());
    }

    /**
     * {@code RuleId.BLD_BG_070}: a Build order resolves to nothing, immediately, when the acting
     * player has neither a friendly base nor a friendly unit on the active planet at all — no
     * {@code Frame.BuildFrame} is ever pushed. Raynor has no orders left at all here, and this is
     * the only order remaining anywhere, so ({@code RuleId.RND_BG_020}, M5.2) its return ends the
     * Execution Phase outright rather than merely handing the turn back to Kerrigan.
     */
    @Test
    void executingABuildOrderWithNeitherBaseNorUnitReturnsItImmediately() {
        PlanetId empty = new PlanetId("mar_sara");
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(empty, 2)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(emptyPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(id, empty)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        List<Event> expected = new ArrayList<>(List.of(
                new Event.OrderReturned(id, empty),
                new Event.RegroupingPhaseBegan()));
        expected.addAll(EMPTY_REGROUPING_CASCADE);
        assertEquals(expected, decided.events());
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
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(0, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.BuildingStarted(id, GameStateFixtures.PRIDEWATER, BuildStep.UPGRADES)),
                decided.events());
    }

    /**
     * {@code RuleId.BLD_BG_030}: from an open {@code BuildFrame} at {@code UNITS}, {@code
     * PassBuildStep} advances to the next reachable step, {@code UPGRADES} — Kerrigan has a base
     * on PRIDEWATER, so {@code BASE} (which needs a unit but no base) will never be reachable for her.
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
     * has a base on PRIDEWATER), {@code PassBuildStep} closes the order out exactly like a non-Build
     * {@code ExecuteOrder} would — {@code OrderReturned}/{@code ExecutionTurnAdvanced}, after the
     * Event card for an order that built nothing ({@code RuleId.EXEC_BG_055}).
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
                        new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(0)),
                        new Event.OrderReturned(id, GameStateFixtures.PRIDEWATER),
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
     * {@code decide} computes "who's next" (docs/architecture.md §3.1) skipping straight back to
     * Kerrigan, with no obstruction logic ({@code EXEC-BG-070}) involved.
     */
    @Test
    void executingAPlayersLastOrderSkipsAnOpponentWithNoOrdersLeftAtAll() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)
                .order(id, GameStateFixtures.PRIDEWATER)
                .build(); // Raynor already has zero orders left; only Kerrigan has any remaining

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderReturned(id, GameStateFixtures.PRIDEWATER),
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
                new Command.RevealOrder(GameStateFixtures.RAYNOR, GameStateFixtures.TARSONIS));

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
                new Command.RevealOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.RND_BG_040), refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_030}: only one order may be revealed-and-awaiting-resolution at a time. */
    @Test
    void revealingAnOrderWhenOneIsAlreadyRevealedIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed(); // revealed: index 3
        OrderId revealed = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OrderAlreadyRevealed(revealed, RuleId.EXEC_BG_030), refused.rejection());
    }

    /**
     * {@code RuleId.EXEC_BG_020}: a player may only reveal his own orders, even on his own turn —
     * {@code Command.RevealOrder} names only the planet, so this also proves there is no way to
     * name a buried order at all: the decider always resolves to whichever token currently sits on
     * top of {@code planet}'s stack.
     */
    @Test
    void aPlayerMayNotRevealAnotherPlayersOrderEvenWhileCurrent() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN; top of TARSONIS: Raynor's index 3

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.RevealOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.TARSONIS));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.OrderNotRevealable(GameStateFixtures.TARSONIS, RuleId.EXEC_BG_020),
                refused.rejection());
    }

    /**
     * (Decision D12) {@code ExecuteOrder} is refused while an order-reveal reaction roster is
     * still open, even for the order's own already-revealed owner.
     */
    @Test
    void executingARevealedOrderIsRefusedWhileAnOrderRevealReactionIsPending() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(emptyPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.ExecutionFrame(
                        GameStateFixtures.KERRIGAN, Optional.of(id), HashTreePSet.singleton(GameStateFixtures.RAYNOR)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OrderRevealReactionPending(RuleId.EXEC_BG_030), refused.rejection());
    }

    /** (Decision D12) same gate as {@code ExecuteOrder} applies to the Event-card option. */
    @Test
    void takingTheEventCardOptionIsRefusedWhileAnOrderRevealReactionIsPending() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(emptyPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.ExecutionFrame(
                        GameStateFixtures.KERRIGAN, Optional.of(id), HashTreePSet.singleton(GameStateFixtures.RAYNOR)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.TakeEventCardOption(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OrderRevealReactionPending(RuleId.EXEC_BG_030), refused.rejection());
    }

    /** (Decision D12) a pending reactor may decline his own live reaction, draining the roster. */
    @Test
    void aPendingReactorMayDeclineHisOwnReaction() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(emptyPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.ExecutionFrame(
                        GameStateFixtures.KERRIGAN, Optional.of(id), HashTreePSet.singleton(GameStateFixtures.RAYNOR)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.DeclineOrderRevealReaction(GameStateFixtures.RAYNOR));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.OrderRevealReactionDeclined(GameStateFixtures.RAYNOR)), decided.events());
    }

    /** (Decision D12) declining is refused for a player with no live reaction currently pending. */
    @Test
    void decliningAnOrderRevealReactionWithNonePendingForThatPlayerIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.DeclineOrderRevealReaction(GameStateFixtures.RAYNOR));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoOrderRevealReactionPending(GameStateFixtures.RAYNOR, RuleId.EXEC_BG_030),
                refused.rejection());
    }

    /** (Decision D12) declining is refused outside the Execution Phase entirely. */
    @Test
    void decliningAnOrderRevealReactionOutsideTheExecutionPhaseIsRefused() {
        GameState state = GameStateFixtures.twoPlayerMidGame();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.DeclineOrderRevealReaction(GameStateFixtures.RAYNOR));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.EXEC_BG_030), refused.rejection());
    }

    /**
     * (Decisions D8/D12, BW9.14) a pending reactor may use his own live Maelstrom reaction instead
     * of declining: the card returns to his Technology deck ({@code KEY-BG-120}) and he's recorded
     * as blocking — {@code MobilizeDeciderTest}'s own real-card fixtures prove the resulting block.
     */
    @Test
    void aPendingReactorMayUseHisOwnMaelstromReaction() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        CardId maelstrom = techCardNamed(Faction.TASSADAR, "Maelstrom");
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(playerWithPlayAreaTechnology(GameStateFixtures.RAYNOR, maelstrom))
                .stack(new Frame.ExecutionFrame(
                        GameStateFixtures.KERRIGAN, Optional.of(id), HashTreePSet.singleton(GameStateFixtures.RAYNOR)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.UseMaelstromReaction(GameStateFixtures.RAYNOR, maelstrom));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.PlayAreaTechnologyReturnedToDeck(GameStateFixtures.RAYNOR, maelstrom),
                        new Event.MaelstromUsed(GameStateFixtures.RAYNOR)),
                decided.events());
    }

    /** (Decisions D8/D12) using Maelstrom is refused for a player with no live reaction currently pending. */
    @Test
    void usingMaelstromReactionWithNonePendingForThatPlayerIsRefused() {
        CardId maelstrom = techCardNamed(Faction.TASSADAR, "Maelstrom");
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.UseMaelstromReaction(GameStateFixtures.RAYNOR, maelstrom));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoOrderRevealReactionPending(GameStateFixtures.RAYNOR, RuleId.EXEC_BG_030),
                refused.rejection());
    }

    /** (Decisions D8/D12) using Maelstrom is refused when the named card isn't in the player's own play area. */
    @Test
    void usingMaelstromReactionForACardNotOwnedIsRefused() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        CardId maelstrom = techCardNamed(Faction.TASSADAR, "Maelstrom");
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(emptyPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.ExecutionFrame(
                        GameStateFixtures.KERRIGAN, Optional.of(id), HashTreePSet.singleton(GameStateFixtures.RAYNOR)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.UseMaelstromReaction(GameStateFixtures.RAYNOR, maelstrom));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.PlayAreaTechnologyNotOwned(maelstrom, RuleId.KEY_BG_120), refused.rejection());
    }

    /**
     * (Decisions D8/D12) using Maelstrom is refused when the named card is owned but isn't
     * Maelstrom-shaped ({@code Ability.BlocksOpposingMobilizeIntoOwnUnitAreas}) — here, Terran's own
     * Scanner Sweep.
     */
    @Test
    void usingMaelstromReactionForACardWithTheWrongAbilityIsRefused() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        CardId scannerSweep = techCardNamed(Faction.RAYNOR, "Scanner Sweep");
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(emptyPlayer(GameStateFixtures.KERRIGAN))
                .player(playerWithPlayAreaTechnology(GameStateFixtures.RAYNOR, scannerSweep))
                .stack(new Frame.ExecutionFrame(
                        GameStateFixtures.KERRIGAN, Optional.of(id), HashTreePSet.singleton(GameStateFixtures.RAYNOR)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.UseMaelstromReaction(GameStateFixtures.RAYNOR, scannerSweep));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotAMaelstromCard(scannerSweep, RuleId.KEY_BG_120), refused.rejection());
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
                        new Event.OrderReturned(id, GameStateFixtures.PRIDEWATER),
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

    // -- M4.5: BLD-BG-080..160, UNIT-BG-030 --

    private static final ResourceCardId KERRIGAN_MINERAL =
            new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 0);
    private static final ResourceCardId KERRIGAN_GAS =
            new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 1);

    // Printed physical component counts, read straight off the catalog rather than restated —
    // named here purely for readability at each call site below.
    private static final int WORKER_COMPONENT_LIMIT =
            CatalogFixtures.m1Stub().workers().get(Race.ZERG).componentCount();
    private static final int BASE_COMPONENT_LIMIT =
            CatalogFixtures.m1Stub().bases().get(Race.ZERG).componentCount();
    private static final int TRANSPORT_COMPONENT_LIMIT =
            CatalogFixtures.m1Stub().transports().get(Race.ZERG).componentCount();
    private static final int ZERG_AIR_SUPPORT_MODULE_LIMIT = CatalogFixtures.m1Stub().modules()
            .get(new ModuleDefId(Race.ZERG, ModuleType.AIR_SUPPORT)).componentCount();
    private static final int ZERGLING_COMPONENT_LIMIT =
            CatalogFixtures.m1Stub().units().get(CatalogFixtures.ZERG_ZERGLING).componentCount();
    private static final int GUARDIAN_COMPONENT_LIMIT =
            CatalogFixtures.m1Stub().units().get(CatalogFixtures.ZERG_GUARDIAN).componentCount();

    @Test
    void buildWorkersPaysAndBuildsThem() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.WorkersBuilt(order, 2, Map.of(
                        KERRIGAN_MINERAL, new CardPayment(2, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.SPO_BG_060}: on a special order, claiming the discount lets a payment one
     * mineral short of the printed cost still succeed.
     */
    @Test
    void buildWorkersWithSpecialDiscountPaysOneLessMineral() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(KERRIGAN_MINERAL, 1)), true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.WorkersBuilt(order, 2, Map.of(
                        KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), true, Map.of())),
                decided.events());
    }

    /** {@code RuleId.SPO_BG_060}: the discount is a special-Build capability — refused on an ordinary order. */
    @Test
    void buildWorkersWithSpecialDiscountOnANonSpecialOrderIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(KERRIGAN_MINERAL, 1)), true));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotASpecialOrder(RuleId.SPO_BG_060), refused.rejection());
    }

    /** {@code RuleId.SPO_BG_060}: at most one discount per special order — a second claim is refused. */
    @Test
    void buildWorkersWithSpecialDiscountAlreadyUsedThisOrderIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, true, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(KERRIGAN_MINERAL, 1)), true));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SpecialDiscountAlreadyUsed(RuleId.SPO_BG_060), refused.rejection());
    }

    /** {@code RuleId.RES_BG_050}: assigning more workers than a card's capacity plus two is illegal outright. */
    @Test
    void buildWorkersWithAnIllegalPaymentIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(5, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 10, new Payment(Map.of(KERRIGAN_MINERAL, 10)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalResourcePayment(KERRIGAN_MINERAL, RuleId.RES_BG_050), refused.rejection());
    }

    /** {@code RuleId.RES_BG_020}: "each worker placed pays one resource" — the total must exactly match the cost. */
    @Test
    void buildWorkersWithAPaymentNotMatchingTheCostIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IncorrectResourcePayment(new Cost(2, 0), RuleId.RES_BG_020),
                refused.rejection());
    }

    /** {@code RuleId.RES_BG_020}: a fully legal, cost-matching payment is still refused if it spends more workers than are available. */
    @Test
    void buildWorkersSpendingMoreWorkersThanAvailableIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(1, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.InsufficientWorkers(RuleId.RES_BG_020), refused.rejection());
    }

    // -- Gap-fix (docs/plans/gap-fix-component-count-limits-plan.md) Step 1: UNIT-BG-050 --

    /** {@code RuleId.UNIT_BG_050}: Kerrigan already has 14 workers; building 2 more (16 total) exceeds Zerg's printed 15-token supply. */
    @Test
    void buildWorkersPastTheComponentLimitIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(14, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WorkerComponentLimitExceeded(WORKER_COMPONENT_LIMIT, RuleId.UNIT_BG_050), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_050}: Kerrigan has 13 workers; building 2 more lands exactly at Zerg's 15-token cap and succeeds. */
    @Test
    void buildWorkersLandingExactlyAtTheComponentLimitSucceeds() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(13, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.WorkersBuilt(order, 2, Map.of(
                        KERRIGAN_MINERAL, new CardPayment(2, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    @Test
    void buildTransportBuildsOnAConnectedRoute() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        RouteId route = new RouteId(0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .route(route, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildTransport(
                GameStateFixtures.KERRIGAN, order, route, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.TransportBuilt(order, new TransportId(GameStateFixtures.KERRIGAN, 0), route,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * A destroyed transport's index is never reused (docs/architecture.md §4 principle 2): with
     * indices {0,2} already live for Kerrigan (index 1 gone, e.g. to an earlier {@code
     * RuleId.UNIT_BG_070} destruction), the next build mints 3 rather than recomputing a live
     * count that would collide with the survivor at index 2.
     */
    @Test
    void buildTransportIndexSkipsPastAGapLeftByAnEarlierDestroy() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        RouteId route = new RouteId(0);
        RouteId otherRouteA = new RouteId(1);
        RouteId otherRouteB = new RouteId(2);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .route(route, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .transport(new TransportId(GameStateFixtures.KERRIGAN, 0), otherRouteA)
                .transport(new TransportId(GameStateFixtures.KERRIGAN, 2), otherRouteB)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildTransport(
                GameStateFixtures.KERRIGAN, order, route, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.TransportBuilt(order, new TransportId(GameStateFixtures.KERRIGAN, 3), route,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /** {@code RuleId.BLD_BG_090}: a route touching neither endpoint of the order's active planet is refused. */
    @Test
    void buildTransportOnADisconnectedRouteIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        RouteId route = new RouteId(0);
        PlanetId elsewhere = new PlanetId("mar_sara");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(elsewhere, 2)
                .route(route, new RouteEndpoint(elsewhere, Side.NORTH), new RouteEndpoint(elsewhere, Side.SOUTH))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildTransport(
                GameStateFixtures.KERRIGAN, order, route, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RouteNotConnected(route, RuleId.BLD_BG_090), refused.rejection());
    }

    /** {@code RuleId.BLD_BG_100}: a second transport of the player's own on the same route is refused. */
    @Test
    void buildTransportOnARouteAlreadyHoldingOnesOwnTransportIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        RouteId route = new RouteId(0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .route(route, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .transport(new TransportId(GameStateFixtures.KERRIGAN, 0), route)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildTransport(
                GameStateFixtures.KERRIGAN, order, route, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TransportAlreadyOnRoute(route, RuleId.BLD_BG_100), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_050}: Kerrigan already has 7 transports (every race's printed component count); an 8th is refused. */
    @Test
    void buildTransportPastTheComponentLimitIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        RouteId route = new RouteId(0);
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .route(route, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER);
        for (int i = 1; i <= 7; i++) {
            builder.transport(new TransportId(GameStateFixtures.KERRIGAN, i), new RouteId(i));
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildTransport(
                GameStateFixtures.KERRIGAN, order, route, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TransportComponentLimitExceeded(TRANSPORT_COMPONENT_LIMIT, RuleId.UNIT_BG_050), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_050}: Kerrigan has 6 transports; a 7th lands exactly at the printed component count and succeeds. */
    @Test
    void buildTransportLandingExactlyAtTheComponentLimitSucceeds() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        RouteId route = new RouteId(0);
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .route(route, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER);
        for (int i = 1; i <= 6; i++) {
            builder.transport(new TransportId(GameStateFixtures.KERRIGAN, i), new RouteId(i));
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildTransport(
                GameStateFixtures.KERRIGAN, order, route, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.TransportBuilt(order, new TransportId(GameStateFixtures.KERRIGAN, 7), route,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    @Test
    void buildUnitPlacesItInAFriendlyArea() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                // index 1: buildFrameState already places one Zergling (index 0) at PRIDEWATER area 0
                // to establish the "friendly area" default.
                List.of(new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1),
                        GameStateFixtures.PRIDEWATER, 0, 1,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.UNIT_BW_015} (BW4.2): a ground unit may not be built in Avernus Station's area
     * 1, its one {@code FLYING_ONLY} area.
     */
    @Test
    void buildUnitInAFlyingOnlyAreaWithAGroundTypeIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(avernus, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), avernus, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, avernus, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, avernus)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 1, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsUnitType(avernus, 1, RuleId.UNIT_BW_015), refused.rejection());
    }

    /**
     * A destroyed unit's index is never reused (docs/architecture.md §4 principle 2): with
     * Zergling indices {0,2} already live (index 1 gone, e.g. to an earlier {@code
     * RuleId.UNIT_BG_070} destruction), the next build mints 3 rather than recomputing a live
     * count that would collide with the survivor at index 2.
     */
    @Test
    void buildUnitIndexSkipsPastAGapLeftByAnEarlierDestroy() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 3),
                        GameStateFixtures.PRIDEWATER, 0, 1,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * Gap-fix Step 0 regression (docs/architecture.md §4): {@code UnitId} index assignment is
     * scoped per-owner-and-type, not shared globally per-type — two same-race Terran factions
     * (Raynor, Mengsk) building the identical {@code terran_marine} type each mint their own
     * independent index-0 token rather than colliding on one shared counter the way a pre-Step-0
     * {@code UnitId(type, index)} would have (Mengsk would have minted index 1, not 0, since
     * Raynor's own marine already occupies index 0 under the old type-only filter).
     */
    @Test
    void buildUnitIndexIsScopedPerOwnerNotSharedAcrossSameRaceFactions() {
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlayerId mengsk = new PlayerId("mengsk");
        ResourceCardId mengskMineral = new ResourceCardId.PermanentResourceId(mengsk, 0);
        OrderId order = new OrderId(mengsk, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(mengsk)
                .turnOrder(mengsk, raynor)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(raynorWithSupplyModule(3, 0))
                .player(new Player(
                        mengsk, Faction.MENGSK, 0, new WorkerPool(3, 0, HashTreePMap.empty()),
                        HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(),
                        TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .unit(new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0), GameStateFixtures.PRIDEWATER, 1)
                .base(new BaseId(mengsk, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(mengsk, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                mengsk, order, CatalogFixtures.TERRAN_MARINE, 0, new Payment(Map.of(mengskMineral, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.UnitBuilt built = assertInstanceOf(Event.UnitBuilt.class, decided.events().get(0));
        assertEquals(
                new UnitId(mengsk, CatalogFixtures.TERRAN_MARINE, 0), built.unit(),
                "Mengsk's own index sequence starts at 0 independently of Raynor's same-type token");
    }

    /** {@code RuleId.BLD_BG_110}/{@code RuleId.CORE_BG_030}: an area holding an enemy unit is not friendly-or-empty. */
    @Test
    void buildUnitInAnEnemyOccupiedAreaIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0), GameStateFixtures.PRIDEWATER, 1)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 1, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.AreaOccupiedByEnemy(GameStateFixtures.PRIDEWATER, 1, RuleId.BLD_BG_110),
                refused.rejection());
    }

    /**
     * {@code RuleId.BLD_BG_110}'s area-unit-limit clause: Pridewater area 0's printed limit is 4;
     * four friendly zerglings already occupy it, so a fifth is refused even though the area stays
     * friendly (not enemy-occupied, the other {@code BLD-BG-110} clause {@link
     * #buildUnitInAnEnemyOccupiedAreaIsRefused} covers).
     */
    @Test
    void buildUnitPastTheAreaUnitLimitIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 3), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.AreaUnitLimitExceeded(GameStateFixtures.PRIDEWATER, 0, 4, RuleId.BLD_BG_110),
                refused.rejection());
    }

    /**
     * {@code RuleId.MOD_BW_130}'s static clause: the exact fixture above, but one of the four
     * residents is a printed Assist unit ({@code ZERG_QUEEN}) and Kerrigan owns an Assist module —
     * {@code ConstructionQuery.effectiveUnitCountInArea} discounts it, so the fifth unit fits within
     * the printed limit of 4 after all.
     */
    @Test
    void buildUnitDiscountsAResidentAssistUnitWhenTheModuleIsOwned() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithAssistModule(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_QUEEN, 0), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertInstanceOf(Event.UnitBuilt.class, decided.events().get(0));
    }

    /**
     * {@code RuleId.BLD_BG_110}'s area-unit-limit clause: with only three of Pridewater area 0's
     * four-unit cap already occupied, a fourth unit is legal and fills the area exactly to its
     * printed limit.
     */
    @Test
    void buildUnitAtTheAreaUnitLimitMinusOneSucceedsAndFillsIt() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 3),
                        GameStateFixtures.PRIDEWATER, 0, 1,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.BLD_BG_110}'s area-unit-limit clause, read net of a same-command destroy-cost
     * (the open question the gap-fixes plan flagged, resolved in the more permissive direction):
     * Pridewater area 0 sits exactly at its 4-unit cap, one of which is the friendly Mutalisk
     * Guardian Aspect's destroy-cost consumes — the resulting Guardian still fits, since the
     * destroy-cost frees the slot it occupies before the new unit is placed.
     */
    @Test
    void buildUnitAtTheAreaLimitStillSucceedsWhenATechRequiredUnitsDestroyCostFreesTheSlot() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        UnitId mutalisk = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithPlayAreaTechnology(1, HashTreePSet.singleton(guardianAspect)))
                .unit(mutalisk, GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_GUARDIAN, 0, new Payment(Map.of(KERRIGAN_GAS, 1)),
                Set.of(mutalisk), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(GameStateFixtures.KERRIGAN, mutalisk, givenUp(true)),
                        new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_GUARDIAN, 0),
                                GameStateFixtures.PRIDEWATER, 0, 1,
                                Map.of(KERRIGAN_GAS, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    // -- Gap-fix (docs/plans/gap-fix-component-count-limits-plan.md) Step 2: UNIT-BG-050 (units) --

    /**
     * {@code RuleId.UNIT_BG_050}: Kerrigan already has 9 Zerglings (Zerg's printed component cap
     * for that unit type) spread across Pridewater's three areas (4+4+1) — well under any single
     * area's own {@code BLD-BG-110} cap — so the attempted 10th is refused on the physical-supply
     * limit specifically, not an area limit.
     */
    @Test
    void buildUnitPastTheComponentLimitIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .order(order, GameStateFixtures.PRIDEWATER);
        int index = 0;
        for (int areaIndex : new int[] {0, 0, 0, 0, 1, 1, 1, 1, 2}) {
            builder.unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, index++),
                    GameStateFixtures.PRIDEWATER, areaIndex);
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 2, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitComponentLimitExceeded(CatalogFixtures.ZERG_ZERGLING, ZERGLING_COMPONENT_LIMIT, RuleId.UNIT_BG_050),
                refused.rejection());
    }

    /**
     * {@code RuleId.UNIT_BG_050}: Kerrigan has 8 Zerglings (4+4+0 across Pridewater's areas); a
     * 9th lands exactly at Zerg's printed 9-figure component cap and succeeds.
     */
    @Test
    void buildUnitLandingExactlyAtTheComponentLimitSucceeds() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .order(order, GameStateFixtures.PRIDEWATER);
        int index = 0;
        for (int areaIndex : new int[] {0, 0, 0, 0, 1, 1, 1, 1}) {
            builder.unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, index++),
                    GameStateFixtures.PRIDEWATER, areaIndex);
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 2, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 8),
                        GameStateFixtures.PRIDEWATER, 2, 1,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.UNIT_BG_050} tech-required-unit regression: Mutalisk already sits at its own
     * printed 3-figure component cap, but that never blocks building a Guardian (a different type)
     * via Guardian Aspect's destroy-cost unlock — the new per-type check reads only the *built*
     * type's own in-play count, confirming the destroy-cost's type never needs a net-of adjustment.
     */
    @Test
    void buildUnitTechRequiredDestroyTypeAtItsOwnComponentLimitStillSucceeds() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        UnitId mutalisk0 = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithPlayAreaTechnology(1, HashTreePSet.singleton(guardianAspect)))
                .unit(mutalisk0, GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 2), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_GUARDIAN, 0, new Payment(Map.of(KERRIGAN_GAS, 1)),
                Set.of(mutalisk0), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(GameStateFixtures.KERRIGAN, mutalisk0, givenUp(true)),
                        new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_GUARDIAN, 0),
                                GameStateFixtures.PRIDEWATER, 0, 1,
                                Map.of(KERRIGAN_GAS, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.UNIT_BG_050} tech-required-unit regression, the other half: with 3 Guardians
     * (Zerg's own printed component cap for that type) already in play elsewhere, a 4th via
     * Guardian Aspect's destroy-cost unlock is refused on the built type's own cap — a free
     * destroy-cost slot in the target area is not the same as room in the physical supply.
     */
    @Test
    void buildUnitTechRequiredBuiltTypeAtItsOwnComponentLimitIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        UnitId mutalisk = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithPlayAreaTechnology(1, HashTreePSet.singleton(guardianAspect)))
                .unit(mutalisk, GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_GUARDIAN, 0), GameStateFixtures.PRIDEWATER, 1)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_GUARDIAN, 1), GameStateFixtures.PRIDEWATER, 1)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_GUARDIAN, 2), GameStateFixtures.PRIDEWATER, 1)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_GUARDIAN, 0, new Payment(Map.of(KERRIGAN_GAS, 1)),
                Set.of(mutalisk), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitComponentLimitExceeded(CatalogFixtures.ZERG_GUARDIAN, GUARDIAN_COMPONENT_LIMIT, RuleId.UNIT_BG_050),
                refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_030}: the stubbed build-limit-of-2 refuses a third unit in the same order. */
    @Test
    void buildUnitPastTheBuildLimitIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 2, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitBuildLimitExceeded(2, RuleId.UNIT_BG_030), refused.rejection());
    }

    /**
     * {@code RuleId.SPO_BG_050}: a special Build order's own +1 bonus lets the third unit {@link
     * #buildUnitPastTheBuildLimitIsRefused} refuses succeed instead.
     */
    @Test
    void buildUnitPastTheBuildLimitSucceedsOnASpecialOrder() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 2, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0),
                        GameStateFixtures.PRIDEWATER, 0, 3,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.MOD_BG_020}: each Supply module raises {@code RuleId.UNIT_BG_030}'s build
     * limit by one — with one Supply module, a third unit (which the base limit of two alone
     * would refuse, per {@link #buildUnitPastTheBuildLimitIsRefused}) is legal. Uses Raynor
     * (Terran) rather than Kerrigan: {@code RuleId.UNIT_BG_080} gives Zerg factions no Supply
     * modules at all, so a Zerg player is never a real Supply-module scenario.
     */
    @Test
    void buildUnitWithASupplyModuleRaisesTheBuildLimit() {
        OrderId order = new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0);
        ResourceCardId raynorMineral = new ResourceCardId.PermanentResourceId(GameStateFixtures.RAYNOR, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.RAYNOR)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(raynorWithSupplyModule(3, 1))
                .base(new BaseId(GameStateFixtures.RAYNOR, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 2, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.RAYNOR, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.RAYNOR, order, CatalogFixtures.TERRAN_MARINE, 0, new Payment(Map.of(raynorMineral, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitBuilt(order, new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0),
                        GameStateFixtures.PRIDEWATER, 0, 3,
                        Map.of(raynorMineral, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.UNIT_BG_040}: with only the pre-printed {@code BuildingType.FIRST}-level-one
     * building (Spawning Pool I, unlocks Zergling), a Hydralisk (Spawning Pool II) is not yet
     * buildable.
     */
    @Test
    void buildUnitOfAnUnbuiltBuildingLevelIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_HYDRALISK, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitTypeNotUnlocked(CatalogFixtures.ZERG_HYDRALISK, RuleId.UNIT_BG_040),
                refused.rejection());
    }

    /**
     * {@code RuleId.UNIT_BG_040}: once a second building type (Queen's Nest I) is built too, the
     * unit it unlocks (Queen) becomes buildable alongside the Zergling the printed Spawning Pool I
     * already allows.
     */
    @Test
    void buildUnitUnlockedByASecondConstructedBuildingSucceeds() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        PMap<BuildingType, Integer> buildingLevels = HashTreePMap.<BuildingType, Integer>empty()
                .plus(BuildingType.FIRST, 1)
                .plus(BuildingType.SECOND, 1);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerriganWithBuildingLevels(3, buildingLevels));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_QUEEN, 0, new Payment(Map.of(KERRIGAN_GAS, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_QUEEN, 0),
                        GameStateFixtures.PRIDEWATER, 0, 1,
                        Map.of(KERRIGAN_GAS, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.BLG_BG_050}: a higher-level building's token sits on top of the lower-level
     * token of the same type, rather than replacing it — so once Spawning Pool II is built (unlocking
     * Hydralisk), the Zergling Spawning Pool I already unlocked stays buildable too.
     */
    @Test
    void buildUnitStillUnlockedAfterALaterBuildingLevelIsBuilt() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(
                BuildStep.UNITS, order, kerriganWithBuildingLevels(3, HashTreePMap.singleton(BuildingType.FIRST, 2)));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1),
                        GameStateFixtures.PRIDEWATER, 0, 1,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * Regression (BW1): Terran Barracks III's Brood War replacement ({@code
     * CatalogFixtures.TERRAN_BARRACKS_3_BW}) unlocks Medic in addition to Marine/Firebat/Ghost —
     * sharing the exact same {@code (track, level)} as the base game's own Barracks III. A base-game
     * (non-Brood-War) Raynor player with Barracks III built must still be refused Medic: {@code
     * ConstructionQuery.unitTypeUnlocked} filters every candidate building by {@code
     * ComponentAvailability.reachableUnder(state.ruleset().broodWar())} before matching {@code
     * (track, level)}, so the Brood-War-only entry never counts under a base-game ruleset even
     * though the base-game entry at the same level is genuinely built.
     */
    @Test
    void medicIsNotUnlockedByBaseGameBarracksThreeEvenThoughTheBroodWarReplacementSharesItsLevel() {
        OrderId order = new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0);
        Player raynorWithBarracksThree = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 3),
                HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.RAYNOR)
                .turnOrder(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(raynorWithBarracksThree)
                .unit(new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(GameStateFixtures.RAYNOR, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.RAYNOR, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();
        assertFalse(state.ruleset().broodWar());

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.RAYNOR, order, CatalogFixtures.TERRAN_MEDIC, 0, new Payment(Map.of()), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitTypeNotUnlocked(CatalogFixtures.TERRAN_MEDIC, RuleId.UNIT_BG_040),
                refused.rejection());
    }

    /**
     * Regression (BW1): a base-game Protoss player must be refused purchasing the Brood-War-only
     * Robotics Bay ({@code CatalogFixtures.PROTOSS_ROBOTICS_BAY_1}), even at the exact {@code
     * (track, level)} his own printed progression would otherwise accept for the base game's own
     * Robotics Facility I — {@code BuildDecider.classifyBuildingPurchase} refuses it outright with
     * {@code Rejection.ComponentNotAvailableUnderRuleset}, so it can never enter {@code
     * legalCommands} either.
     */
    @Test
    void roboticsBayIsNotPurchasableUnderTheBaseGameRuleset() {
        OrderId order = new OrderId(GameStateFixtures.TASSADAR, OrderType.BUILD, false, 0);
        Player tassadar = new Player(
                GameStateFixtures.TASSADAR, GameStateFixtures.factionOf(GameStateFixtures.TASSADAR), 0,
                new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.TASSADAR)
                .turnOrder(GameStateFixtures.TASSADAR, GameStateFixtures.KERRIGAN)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(tassadar)
                .unit(new UnitId(GameStateFixtures.TASSADAR, CatalogFixtures.PROTOSS_ZEALOT, 0), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(GameStateFixtures.TASSADAR, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UPGRADES, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.TASSADAR, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();
        assertFalse(state.ruleset().broodWar());

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.TASSADAR, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.PROTOSS_ROBOTICS_BAY_1), new Payment(Map.of()), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ComponentNotAvailableUnderRuleset(RuleId.SET_BW_007),
                refused.rejection());
    }

    /**
     * BW7.1's own BG/BW no-op proof: a base-game Terran player must be refused purchasing the
     * Brood-War-only Defensive module ({@code MOD-BW-120}), mirroring {@code
     * roboticsBayIsNotPurchasableUnderTheBaseGameRuleset} exactly — {@code
     * BuildDecider.classifyModulePurchase} now checks {@code CatalogAvailabilityQuery.isReachable}
     * the same way {@code classifyBuildingPurchase} already did.
     */
    @Test
    void defensiveModuleIsNotPurchasableUnderTheBaseGameRuleset() {
        OrderId order = new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0);
        Player raynor = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.RAYNOR)
                .turnOrder(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(raynor)
                .base(new BaseId(GameStateFixtures.RAYNOR, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UPGRADES, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.RAYNOR, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();
        assertFalse(state.ruleset().broodWar());

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.RAYNOR, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(new ModuleDefId(Race.TERRAN, ModuleType.DEFENSIVE)),
                new Payment(Map.of()), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ComponentNotAvailableUnderRuleset(RuleId.SET_BW_007),
                refused.rejection());
    }

    /**
     * BW7.2's own BG/BW no-op proof: a base-game Terran player must be refused purchasing the
     * Brood-War-only Assist module ({@code MOD-BW-130}), mirroring {@code
     * defensiveModuleIsNotPurchasableUnderTheBaseGameRuleset} exactly.
     */
    @Test
    void assistModuleIsNotPurchasableUnderTheBaseGameRuleset() {
        OrderId order = new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0);
        Player raynor = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.RAYNOR)
                .turnOrder(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(raynor)
                .base(new BaseId(GameStateFixtures.RAYNOR, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UPGRADES, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.RAYNOR, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();
        assertFalse(state.ruleset().broodWar());

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.RAYNOR, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(new ModuleDefId(Race.TERRAN, ModuleType.ASSIST)),
                new Payment(Map.of()), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ComponentNotAvailableUnderRuleset(RuleId.SET_BW_007),
                refused.rejection());
    }

    /**
     * BW7.3's own BG/BW no-op proof: a base-game Terran player must be refused purchasing the
     * Brood-War-only Offensive module ({@code MOD-BW-140}), mirroring {@code
     * assistModuleIsNotPurchasableUnderTheBaseGameRuleset} exactly.
     */
    @Test
    void offensiveModuleIsNotPurchasableUnderTheBaseGameRuleset() {
        OrderId order = new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0);
        Player raynor = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.RAYNOR)
                .turnOrder(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(raynor)
                .base(new BaseId(GameStateFixtures.RAYNOR, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UPGRADES, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.RAYNOR, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();
        assertFalse(state.ruleset().broodWar());

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.RAYNOR, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(new ModuleDefId(Race.TERRAN, ModuleType.OFFENSIVE)),
                new Payment(Map.of()), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ComponentNotAvailableUnderRuleset(RuleId.SET_BW_007),
                refused.rejection());
    }

    /**
     * {@code RuleId.UNIT_BG_080}: with all three building types built, Kerrigan's Zerg build limit
     * is six (2 per distinct type, per {@code docs/rules.md}'s own worked example) — a sixth unit,
     * which the Terran/Protoss base limit of two would long since have refused, is still legal.
     */
    @Test
    void buildUnitZergBuildLimitScalesWithDistinctBuildingTypes() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        PMap<BuildingType, Integer> buildingLevels = HashTreePMap.<BuildingType, Integer>empty()
                .plus(BuildingType.FIRST, 1)
                .plus(BuildingType.SECOND, 1)
                .plus(BuildingType.THIRD, 1);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithBuildingLevels(3, buildingLevels))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 5, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0),
                        GameStateFixtures.PRIDEWATER, 0, 6,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /** {@code RuleId.UNIT_BG_080}: a seventh unit, past the all-three-types limit of six, is refused. */
    @Test
    void buildUnitPastTheZergBuildLimitOfSixIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        PMap<BuildingType, Integer> buildingLevels = HashTreePMap.<BuildingType, Integer>empty()
                .plus(BuildingType.FIRST, 1)
                .plus(BuildingType.SECOND, 1)
                .plus(BuildingType.THIRD, 1);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithBuildingLevels(3, buildingLevels))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 6, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitBuildLimitExceeded(6, RuleId.UNIT_BG_030), refused.rejection());
    }

    @Test
    void buildBaseFoundsANewBase() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.BASE, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildBase(
                GameStateFixtures.KERRIGAN, order, 0, new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.BaseBuilt(order, new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(2, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.UNIT_BW_017} (BW4.2): a base may not be constructed in Avernus Station's area
     * 1, its one {@code FLYING_ONLY} area — a friendly Mutalisk is present there (a legal occupant
     * under {@code UNIT-BW-015}), but the base itself still doesn't fit.
     */
    @Test
    void buildBaseInAFlyingOnlyAreaIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(avernus, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 0), avernus, 1)
                .stack(new Frame.BuildFrame(BuildStep.BASE, order, avernus, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, avernus)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildBase(
                GameStateFixtures.KERRIGAN, order, 1, new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsBaseOrInstallation(avernus, 1, RuleId.UNIT_BW_017), refused.rejection());
    }

    /**
     * A destroyed base's index is never reused (docs/architecture.md §4 principle 2): with
     * indices {0,2} already live for Kerrigan (index 1 gone, e.g. to an earlier {@code
     * RuleId.UNIT_BG_070} destruction), the next build mints 3 rather than recomputing a live
     * count that would collide with the survivor at index 2. The two surviving bases sit on other
     * planets, not PRIDEWATER, since {@code RuleId.BLD_BG_130} caps a player at one base per planet.
     */
    @Test
    void buildBaseIndexSkipsPastAGapLeftByAnEarlierDestroy() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        PlanetId otherPlanetA = new PlanetId("mar_sara");
        PlanetId otherPlanetB = new PlanetId("aiur");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(otherPlanetA, 1)
                .planet(otherPlanetB, 1)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), otherPlanetA, 0)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 2), otherPlanetB, 0)
                .stack(new Frame.BuildFrame(BuildStep.BASE, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildBase(
                GameStateFixtures.KERRIGAN, order, 0, new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.BaseBuilt(order, new BaseId(GameStateFixtures.KERRIGAN, 3), GameStateFixtures.PRIDEWATER, 0,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(2, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /** {@code RuleId.BLD_BG_120}: the named area must itself hold a friendly unit. */
    @Test
    void buildBaseWithoutAFriendlyUnitInTheAreaIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.BASE, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildBase(
                GameStateFixtures.KERRIGAN, order, 1, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoFriendlyUnitInArea(GameStateFixtures.PRIDEWATER, 1, RuleId.BLD_BG_120), refused.rejection());
    }

    /** {@code RuleId.BLD_BG_130}: a player may have only one base per planet at a time. */
    @Test
    void buildBaseWhenAlreadyHasABaseOnThePlanetIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 1)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.BASE, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildBase(
                GameStateFixtures.KERRIGAN, order, 1, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BaseAlreadyOnPlanet(GameStateFixtures.PRIDEWATER, RuleId.BLD_BG_130), refused.rejection());
    }

    /** {@code RuleId.BLD_BG_120}: at most one base per Build order, even across two different areas. */
    @Test
    void buildBaseTwiceInTheSameOrderIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 1)
                .stack(new Frame.BuildFrame(BuildStep.BASE, order, GameStateFixtures.PRIDEWATER, 0, true, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildBase(
                GameStateFixtures.KERRIGAN, order, 1, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BaseAlreadyBuiltThisOrder(RuleId.BLD_BG_120), refused.rejection());
    }

    /** {@code RuleId.BLD_BG_140}: an enemy base in the target area refuses, even alongside a friendly unit there. */
    @Test
    void buildBaseInAnAreaWithAnEnemyBaseIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 1)
                .base(new BaseId(GameStateFixtures.RAYNOR, 0), GameStateFixtures.PRIDEWATER, 1)
                .stack(new Frame.BuildFrame(BuildStep.BASE, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildBase(
                GameStateFixtures.KERRIGAN, order, 1, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaOccupiedByEnemy(GameStateFixtures.PRIDEWATER, 1, RuleId.BLD_BG_140), refused.rejection());
    }

    /**
     * {@code RuleId.UNIT_BG_050}: Kerrigan already has 6 bases (every race's printed component
     * count), one per planet since {@code RuleId.BLD_BG_130} caps a player at one base per planet;
     * a 7th, on a fresh planet, is refused.
     */
    @Test
    void buildBasePastTheComponentLimitIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.BASE, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER);
        for (int i = 0; i < 6; i++) {
            PlanetId planet = new PlanetId("component_limit_planet_" + i);
            builder.planet(planet, 1).base(new BaseId(GameStateFixtures.KERRIGAN, i), planet, 0);
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildBase(
                GameStateFixtures.KERRIGAN, order, 0, new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BaseComponentLimitExceeded(BASE_COMPONENT_LIMIT, RuleId.UNIT_BG_050), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_050}: Kerrigan has 5 bases; a 6th lands exactly at the printed component count and succeeds. */
    @Test
    void buildBaseLandingExactlyAtTheComponentLimitSucceeds() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.BASE, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER);
        for (int i = 0; i < 5; i++) {
            PlanetId planet = new PlanetId("component_limit_planet_" + i);
            builder.planet(planet, 1).base(new BaseId(GameStateFixtures.KERRIGAN, i), planet, 0);
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildBase(
                GameStateFixtures.KERRIGAN, order, 0, new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.BaseBuilt(order, new BaseId(GameStateFixtures.KERRIGAN, 5), GameStateFixtures.PRIDEWATER, 0,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(2, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    @Test
    void purchaseBuildingBuysABuildingLevel() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.ZERG_SPAWNING_POOL_2), new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.BuildingPurchased(order, CatalogFixtures.ZERG_SPAWNING_POOL_2, BuildingType.FIRST, 2,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /** {@code RuleId.BLD_BG_150}: at most one building purchase per order. */
    @Test
    void purchaseBuildingTwiceInTheSameOrderIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UPGRADES, order, GameStateFixtures.PRIDEWATER, 0, false, true, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.ZERG_SPAWNING_POOL_2), new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BuildingAlreadyPurchasedThisOrder(RuleId.BLD_BG_150), refused.rejection());
    }

    @Test
    void purchaseModuleBuysAModule() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerrigan(3, 0, HashTreePMap.empty()));
        ModuleDefId module = new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(module), new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.ModulePurchased(order, module,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(2, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /** {@code RuleId.BLD_BG_150}: at most one module purchase per order. */
    @Test
    void purchaseModuleTwiceInTheSameOrderIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UPGRADES, order, GameStateFixtures.PRIDEWATER, 0, false, false, true, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();
        ModuleDefId module = new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(module), new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ModuleAlreadyPurchasedThisOrder(RuleId.BLD_BG_150), refused.rejection());
    }

    // -- M10.3: MOD-BG-010 --

    /**
     * {@code RuleId.MOD_BG_010}: Kerrigan (Zerg, {@code Catalog.moduleSpaceLimit} 3) already has 3
     * modules built (combined across every type); purchasing a 4th is refused even though this
     * order hasn't purchased one yet ({@code BLD-BG-150} is a per-order cap, {@code MOD-BG-010} a
     * standing one).
     */
    @Test
    void purchaseModuleAtTheRacesSpaceCapIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        PMap<ModuleType, Integer> moduleCounts = HashTreePMap.<ModuleType, Integer>empty()
                .plus(ModuleType.RESEARCH_AND_DEVELOPMENT, 2)
                .plus(ModuleType.AIR_SUPPORT, 1);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerriganWithModuleCounts(3, moduleCounts));
        ModuleDefId module = new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(module), new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ModuleSpaceExhausted(3, RuleId.MOD_BG_010), refused.rejection());
    }

    /** {@code RuleId.MOD_BG_010}: one space still free (2 of 3 built) — the purchase succeeds. */
    @Test
    void purchaseModuleBelowTheRacesSpaceCapSucceeds() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        PMap<ModuleType, Integer> moduleCounts = HashTreePMap.<ModuleType, Integer>empty()
                .plus(ModuleType.RESEARCH_AND_DEVELOPMENT, 1)
                .plus(ModuleType.AIR_SUPPORT, 1);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerriganWithModuleCounts(3, moduleCounts));
        ModuleDefId module = new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(module), new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.ModulePurchased(order, module,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(2, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.UNIT_BG_050}: Kerrigan already has Zerg's one printed Air Support token built —
     * well under {@code RuleId.MOD_BG_010}'s combined space cap (3), but a second Air Support module
     * is refused by its own, narrower per-type physical component limit.
     */
    @Test
    void purchaseModuleAtItsOwnComponentLimitIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        PMap<ModuleType, Integer> moduleCounts = HashTreePMap.<ModuleType, Integer>empty()
                .plus(ModuleType.AIR_SUPPORT, 1);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerriganWithModuleCounts(3, moduleCounts));
        ModuleDefId module = new ModuleDefId(Race.ZERG, ModuleType.AIR_SUPPORT);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(module), new Payment(Map.of(KERRIGAN_MINERAL, 3)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ModuleComponentLimitExceeded(module, ZERG_AIR_SUPPORT_MODULE_LIMIT, RuleId.UNIT_BG_050), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_050}: Kerrigan has no Air Support module yet; buying one lands exactly at Zerg's printed count of 1 and succeeds. */
    @Test
    void purchaseModuleLandingExactlyAtItsOwnComponentLimitSucceeds() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerriganWithModuleCounts(3, HashTreePMap.empty()));
        ModuleDefId module = new ModuleDefId(Race.ZERG, ModuleType.AIR_SUPPORT);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(module), new Payment(Map.of(KERRIGAN_MINERAL, 3)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.ModulePurchased(order, module,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(3, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    // -- Standalone fix: BLG-BG-010/MOD-BG-010 cross-race purchase gating --

    /**
     * {@code RuleId.BLG_BG_010}: Kerrigan (Zerg) attempts to purchase a Terran Barracks — a
     * building belonging to another race's own Faction Sheet — and is refused regardless of the
     * race-agnostic level/payment math.
     */
    @Test
    void purchaseBuildingOfAnotherRaceIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.TERRAN_BARRACKS_1), new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongRaceUpgrade(Race.TERRAN, Race.ZERG, RuleId.BLG_BG_010), refused.rejection());
    }

    /**
     * {@code RuleId.MOD_BG_010}: Kerrigan (Zerg) attempts to purchase a Terran Research and
     * Development module — a module belonging to another race's own Faction Sheet.
     */
    @Test
    void purchaseModuleOfAnotherRaceIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerrigan(3, 0, HashTreePMap.empty()));
        ModuleDefId module = new ModuleDefId(Race.TERRAN, ModuleType.RESEARCH_AND_DEVELOPMENT);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(module), new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongRaceUpgrade(Race.TERRAN, Race.ZERG, RuleId.MOD_BG_010), refused.rejection());
    }

    /**
     * {@code RuleId.MOD_BG_010}/{@code MOD-BG-020}: Kerrigan (Zerg) attempts {@code
     * ModuleDefId(ZERG, SUPPLY)} — a key with no catalog entry at all, since "Zerg factions have
     * no Supply modules." The race check reads {@code module.id().race()} straight off the
     * command-supplied key rather than off a looked-up {@code ModuleDef}, so it fires — and
     * correctly refuses — before ever dereferencing the null {@code def} a catalog lookup would
     * otherwise return.
     */
    @Test
    void purchaseZergSupplyModuleIsRefusedWithoutNullDereference() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerrigan(3, 0, HashTreePMap.empty()));
        ModuleDefId module = new ModuleDefId(Race.ZERG, ModuleType.SUPPLY);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(module), new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongRaceUpgrade(Race.ZERG, Race.ZERG, RuleId.MOD_BG_010), refused.rejection());
    }

    // -- M10.1: BLG-BG-010..090 --

    /**
     * {@code RuleId.BLG_BG_010}/{@code RuleId.BLG_BG_020}/{@code RuleId.BLG_BG_030}: with no
     * building at all yet on the Queen's Nest track ({@code BuildingType.SECOND}), purchasing its
     * printed level-one version succeeds — the {@code currentLevel == 0} case of the same
     * {@code def.level() == currentLevel + 1} formula {@code BLG-BG-040} also uses.
     */
    @Test
    void purchaseTheFirstBuildingOfANewTypeAtLevelOneSucceeds() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.ZERG_QUEENS_NEST_1), new Payment(Map.of(KERRIGAN_GAS, 1)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.BuildingPurchased(order, CatalogFixtures.ZERG_QUEENS_NEST_1, BuildingType.SECOND, 1,
                        Map.of(KERRIGAN_GAS, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.BLG_BG_030}: the first building of a type must be its first-level version —
     * purchasing the Queen's Nest's level-two version directly, with no level-one Queen's Nest
     * owned at all, is refused.
     */
    @Test
    void purchaseBuildingSkippingTheFirstLevelIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.ZERG_QUEENS_NEST_2), new Payment(Map.of(KERRIGAN_GAS, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.BuildingLevelSkipped(BuildingType.SECOND, 0, 2, RuleId.BLG_BG_040),
                refused.rejection());
    }

    /**
     * {@code RuleId.BLG_BG_040}: building levels may not be skipped — with only the pre-printed
     * level-one Spawning Pool owned ({@code BuildingType.FIRST: 1}), jumping straight to its
     * level-three version is refused even though level three is a real, purchasable catalog entry.
     */
    @Test
    void purchaseBuildingSkippingAMiddleLevelIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.PurchaseBuildingOrModule(
                GameStateFixtures.KERRIGAN, order,
                new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.ZERG_SPAWNING_POOL_3), new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.BuildingLevelSkipped(BuildingType.FIRST, 1, 3, RuleId.BLG_BG_040),
                refused.rejection());
    }

    /**
     * {@code RuleId.BLG_BG_070}/{@code RuleId.UNIT_BG_040}: with no Guardian Aspect technology
     * owned, the Zerg Guardian — a tech-required unit with no unlocking building at all — stays
     * unbuildable exactly like any other locked unit type.
     */
    @Test
    void techRequiredUnitCannotBeBuiltWithoutTheUnlockingTechnology() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_GUARDIAN, 0, new Payment(Map.of(KERRIGAN_GAS, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitTypeNotUnlocked(CatalogFixtures.ZERG_GUARDIAN, RuleId.UNIT_BG_040),
                refused.rejection());
    }

    /**
     * {@code RuleId.BLG_BG_070}/{@code RuleId.BLG_BG_090}: once Kerrigan owns Guardian Aspect, a
     * Guardian is buildable by paying its printed 1-gas cost and destroying the one friendly
     * Mutalisk present in the target area — folding both the destruction and the construction into
     * one {@code Decided} list, atomic with the payment (M4.5's Decision 5).
     */
    @Test
    void techRequiredUnitIsBuildableOncePlayerOwnsTheUnlockPayingTheDestroyCost() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        UnitId mutalisk = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithPlayAreaTechnology(1, HashTreePSet.singleton(guardianAspect)))
                .unit(mutalisk, GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_GUARDIAN, 0, new Payment(Map.of(KERRIGAN_GAS, 1)),
                Set.of(mutalisk), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(GameStateFixtures.KERRIGAN, mutalisk, givenUp(true)),
                        new Event.UnitBuilt(order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_GUARDIAN, 0),
                                GameStateFixtures.PRIDEWATER, 0, 1,
                                Map.of(KERRIGAN_GAS, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.BLG_BG_090}: {@code destroys} must name the unlock's own printed type — a
     * friendly Zergling (present instead of a Mutalisk) does not pay Guardian Aspect's cost.
     */
    @Test
    void techRequiredUnitDestroyCostMustMatchTheUnlocksTypeExactly() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithPlayAreaTechnology(1, HashTreePSet.singleton(guardianAspect)))
                .unit(zergling, GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_GUARDIAN, 0, new Payment(Map.of(KERRIGAN_GAS, 1)),
                Set.of(zergling), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.InvalidTechRequiredUnitDestroyCost(CatalogFixtures.ZERG_MUTALISK, 1, RuleId.BLG_BG_090),
                refused.rejection());
    }

    /**
     * Gap-fix regression: {@code RuleId.BLG_BG_090}'s own text defines "existing" as "on the
     * active planet before the Build order was executed" — a Mutalisk built by an earlier {@code
     * Command.BuildUnit} within this <em>same</em> order does not qualify, even though it's
     * present in {@code state.units()} by the time the second command decides. Chains a real
     * {@code decide}-then-{@code apply} fold (unlike every other test in this class) to put the
     * freshly-built Mutalisk into {@code Frame.BuildFrame.builtThisOrder} before attempting to
     * spend it.
     */
    @Test
    void techRequiredUnitDestroyCostMayNotNameAUnitBuiltEarlierInTheSameOrder() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        BaseId base = new BaseId(GameStateFixtures.KERRIGAN, 0);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN,
                GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN),
                0,
                new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1).plus(BuildingType.THIRD, 2),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.singleton(guardianAspect),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan)
                .base(base, GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        UnitId mutalisk = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 0);
        DecideOutcome buildMutaliskOutcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_MUTALISK, 0,
                new Payment(Map.of(KERRIGAN_MINERAL, 2, KERRIGAN_GAS, 1)), Set.of(), false));
        DecideOutcome.Decided buildMutalisk = assertInstanceOf(DecideOutcome.Decided.class, buildMutaliskOutcome);
        GameState afterMutalisk = state;
        for (Event event : buildMutalisk.events()) {
            afterMutalisk = Applier.apply(afterMutalisk, event);
        }

        DecideOutcome outcome = Decider.decide(afterMutalisk, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_GUARDIAN, 0, new Payment(Map.of(KERRIGAN_GAS, 1)),
                Set.of(mutalisk), false));

        DecideOutcome.Refused refused2 = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.InvalidTechRequiredUnitDestroyCost(CatalogFixtures.ZERG_MUTALISK, 1, RuleId.BLG_BG_090),
                refused2.rejection());
    }

    /**
     * Gap-fix regression (GitHub issue #14): a friendly unit plus an owned {@code
     * TechRequiredUnitUnlock} opens {@link BuildStep#UNITS} without a base ({@code
     * RuleId.BLG_BG_080}), but that base-less exception is narrowly scoped to the unlocked
     * tech-required unit itself — it must not let an *ordinary* unit type (no unlock of its own)
     * bypass {@code RuleId.BLD_BG_040}'s base requirement.
     */
    @Test
    void buildingAnOrdinaryUnitWithoutABaseIsRefusedEvenWithATechRequiredUnlockOpeningTheFrame() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithPlayAreaTechnology(1, HashTreePSet.singleton(guardianAspect)))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoFriendlyBase(GameStateFixtures.PRIDEWATER, RuleId.BLD_BG_040),
                refused.rejection());
    }

    /**
     * Gap-fix regression (GitHub issue #14), the {@code BuildWorkers} sibling of {@link
     * #buildingAnOrdinaryUnitWithoutABaseIsRefusedEvenWithATechRequiredUnlockOpeningTheFrame}:
     * {@code BuildWorkers} has no tech-required-unlock exception at all, so it must be refused the
     * same way once the frame opens at {@code UNITS} without a real base.
     */
    @Test
    void buildingWorkersWithoutABaseIsRefusedEvenWithATechRequiredUnlockOpeningTheFrame() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithPlayAreaTechnology(3, HashTreePSet.singleton(guardianAspect)))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(KERRIGAN_MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoFriendlyBase(GameStateFixtures.PRIDEWATER, RuleId.BLD_BG_040),
                refused.rejection());
    }

    /**
     * Gap-fix regression (GitHub issue #14), the {@code BuildTransport} sibling of {@link
     * #buildingAnOrdinaryUnitWithoutABaseIsRefusedEvenWithATechRequiredUnlockOpeningTheFrame}:
     * {@code BuildTransport} has no tech-required-unlock exception either, so it must be refused
     * the same way once the frame opens at {@code UNITS} without a real base.
     */
    @Test
    void buildingATransportWithoutABaseIsRefusedEvenWithATechRequiredUnlockOpeningTheFrame() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        RouteId route = new RouteId(0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .route(route, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .player(kerriganWithPlayAreaTechnology(3, HashTreePSet.singleton(guardianAspect)))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildTransport(
                GameStateFixtures.KERRIGAN, order, route, new Payment(Map.of(KERRIGAN_MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoFriendlyBase(GameStateFixtures.PRIDEWATER, RuleId.BLD_BG_040),
                refused.rejection());
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15, gap-fix — the plan's own D7 assumed this already worked
     * from BW4): Infested Terran has no {@code BuildingDef}-level or {@code TechRequiredUnitUnlock}
     * unlock at all — an owned Infested Command Center on the planet is its sole unlock condition,
     * and also waives {@code RuleId.BLD_BG_040}'s ordinary friendly-base requirement, exactly as
     * printed. No base anywhere in this fixture.
     */
    @Test
    void buildingInfestedTerranNeedsNoBaseWhenAnOwnedInfestedCommandCenterIsOnThePlanet() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        InstallationId installation =
                new InstallationId(GameStateFixtures.KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .installation(installation, GameStateFixtures.PRIDEWATER, 1)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_INFESTED_TERRAN, 0,
                new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitBuilt(
                        order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_INFESTED_TERRAN, 0),
                        GameStateFixtures.PRIDEWATER, 0, 1,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of())),
                decided.events());
    }

    /**
     * {@code RuleId.INST_BW_050}: without any Infested Command Center on the planet, Infested
     * Terran is refused as unlocked at all (not merely refused for lacking a base) — it carries no
     * other unlock of any kind.
     */
    @Test
    void buildingInfestedTerranWithNoInfestedCommandCenterAnywhereIsRefusedAsUnlocked() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan(3, 0, HashTreePMap.empty()))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_INFESTED_TERRAN, 0,
                new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitTypeNotUnlocked(CatalogFixtures.ZERG_INFESTED_TERRAN, RuleId.UNIT_BG_040),
                refused.rejection());
    }

    /**
     * {@code RuleId.BLG_BG_080}: a friendly unit plus an owned {@code TechRequiredUnitUnlock} opens
     * {@link BuildStep#UNITS} even with no friendly base at all on the active planet — contrast
     * {@link #executingABuildOrderWithOnlyAUnitOpensTheFrameAtUpgradesNotUnits}, which has neither
     * a base nor an owned unlock and opens at {@code UPGRADES} instead.
     */
    @Test
    void executingABuildOrderWithATechRequiredUnlockOpensTheFrameAtUnitsEvenWithoutABase() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerriganWithPlayAreaTechnology(1, HashTreePSet.singleton(guardianAspect)))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.BuildingStarted(id, GameStateFixtures.PRIDEWATER, BuildStep.UNITS)),
                decided.events());
    }

    /**
     * {@code RuleId.BLD_BG_020}: shared by every construction command — naming an order with no
     * open {@code Frame.BuildFrame} at all is refused, tested once via {@code BuildUnit} since the
     * precondition is identical code across all five (see {@code Decider.buildFramePrecondition}).
     */
    @Test
    void constructionCommandWithNoBuildFrameOpenIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoBuildInProgress(order, RuleId.BLD_BG_020), refused.rejection());
    }

    /** {@code RuleId.BLD_BG_030}: a construction command aimed at the wrong currently-open sub-step is refused. */
    @Test
    void constructionCommandAtTheWrongStepIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UPGRADES, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongBuildStep(BuildStep.UPGRADES, RuleId.BLD_BG_030), refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_010}: acting on someone else's open {@code BuildFrame} is refused. */
    @Test
    void constructionCommandOutOfTurnIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(BuildStep.UNITS, order, kerrigan(3, 0, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildUnit(
                GameStateFixtures.RAYNOR, order, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_MINERAL, 1)), Set.of(), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, RuleId.EXEC_BG_010),
                refused.rejection());
    }

    private static final OrderId KERRIGAN_MOBILIZE = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

    /** {@code RuleId.UNIT_BG_070}: the active player may voluntarily destroy his own unit. */
    @Test
    void destroyUnitByItsControllerIsAccepted() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyUnit(GameStateFixtures.KERRIGAN, zergling));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitDestroyed(GameStateFixtures.KERRIGAN, zergling, givenUp(false))), decided.events());
    }

    /**
     * {@code RuleId.KEY_BW_260} (Mind Control): "it may voluntarily destroy units under its
     * control" is the printed rule's own sole stated way to free Mind Control capacity — {@code
     * UNIT-BG-070}'s destroy command must accept a unit the acting player currently controls even
     * though {@code RAYNOR}, not {@code KERRIGAN}, still permanently owns it.
     */
    @Test
    void destroyUnitByItsMindControllerIsAccepted() {
        UnitId stolenMarine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.MobilizeFrame(KERRIGAN_MOBILIZE, GameStateFixtures.PRIDEWATER),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(KERRIGAN_MOBILIZE)))
                .planet(GameStateFixtures.PRIDEWATER, 1)
                .mindControlledUnit(stolenMarine, GameStateFixtures.PRIDEWATER, 0, GameStateFixtures.KERRIGAN)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyUnit(GameStateFixtures.KERRIGAN, stolenMarine));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitDestroyed(GameStateFixtures.KERRIGAN, stolenMarine, givenUp(false))), decided.events());
    }

    /** {@code RuleId.UNIT_BG_070}: the active player may voluntarily destroy his own base. */
    @Test
    void destroyBaseByItsOwnerIsAccepted() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        BaseId kerriganBase = new BaseId(GameStateFixtures.KERRIGAN, 0);

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyBase(GameStateFixtures.KERRIGAN, kerriganBase));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BaseDestroyed(GameStateFixtures.KERRIGAN, kerriganBase)), decided.events());
    }

    /** {@code RuleId.UNIT_BG_070}: the active player may voluntarily destroy his own transport. */
    @Test
    void destroyTransportByItsOwnerIsAccepted() {
        RouteId route = new RouteId(0);
        TransportId transportId = new TransportId(GameStateFixtures.KERRIGAN, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.MobilizeFrame(KERRIGAN_MOBILIZE, GameStateFixtures.PRIDEWATER),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(KERRIGAN_MOBILIZE)))
                .transport(transportId, route)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyTransport(GameStateFixtures.KERRIGAN, transportId));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.TransportDestroyed(GameStateFixtures.KERRIGAN, transportId)), decided.events());
    }

    /** {@code RuleId.UNIT_BG_070}: any order of his under execution will do, here a Build order. */
    @Test
    void destroyUnitIsLegalWhileAnUnrelatedBuildFrameIsOpen() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyUnit(GameStateFixtures.KERRIGAN, zergling));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitDestroyed(GameStateFixtures.KERRIGAN, zergling, givenUp(false))), decided.events());
    }

    /** {@code RuleId.UNIT_BG_070}: it is his turn, but he is not executing an order: none is revealed, or it only is. */
    @Test
    void destroyingOwnPiecesWithoutExecutingAnOrderIsRefused() {
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        BaseId base = new BaseId(GameStateFixtures.KERRIGAN, 0);

        for (GameState state : List.of(GameStateFixtures.twoPlayerExecutionPhase(),
                GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed())) {
            for (Command destroy : List.of(new Command.DestroyUnit(GameStateFixtures.KERRIGAN, zergling),
                    new Command.DestroyBase(GameStateFixtures.KERRIGAN, base))) {
                DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class,
                        Decider.decide(state, CatalogFixtures.m1Stub(), destroy));
                assertEquals(new Rejection.WrongPhase(RuleId.UNIT_BG_070), refused.rejection());
            }
        }
    }

    /**
     * {@code RuleId.UNIT_BG_070}'s "except during a battle" clause (M8.3, docs/plans/
     * m8-combat-core-plan.md): once a {@code Frame.BattleFrame} is left genuinely open across
     * separate commands (M8.3's own Steps 4–5), voluntary destruction is refused outright while
     * one sits anywhere on the stack — newly reachable now that a battle survives past the single
     * {@code decide} call that used to open and short-circuit it (M8.2).
     */
    @Test
    void destroyUnitIsRefusedWhileABattleFrameIsOpen() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyUnit(GameStateFixtures.KERRIGAN, zergling));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.CannotDestroyDuringBattle(RuleId.UNIT_BG_070), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_070}: destroying a unit controlled by someone else is refused. */
    @Test
    void destroyUnitNotControlledByThePlayerIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0); // Raynor's

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyUnit(GameStateFixtures.KERRIGAN, marine));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotOwnedByPlayer(marine, RuleId.UNIT_BG_070), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_070}: naming a unit id that doesn't exist at all is refused the same way. */
    @Test
    void destroyUnitThatDoesNotExistIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        UnitId phantom = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 99);

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyUnit(GameStateFixtures.KERRIGAN, phantom));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotOwnedByPlayer(phantom, RuleId.UNIT_BG_070), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_070}: destroying a base owned by someone else is refused. */
    @Test
    void destroyBaseNotOwnedByThePlayerIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        BaseId raynorBase = new BaseId(GameStateFixtures.RAYNOR, 0);

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyBase(GameStateFixtures.KERRIGAN, raynorBase));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BaseNotOwnedByPlayer(raynorBase, RuleId.UNIT_BG_070), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_070}: destroying a transport owned by someone else is refused. */
    @Test
    void destroyTransportNotOwnedByThePlayerIsRefused() {
        RouteId route = new RouteId(0);
        TransportId raynorTransport = new TransportId(GameStateFixtures.RAYNOR, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.MobilizeFrame(KERRIGAN_MOBILIZE, GameStateFixtures.PRIDEWATER),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(KERRIGAN_MOBILIZE)))
                .transport(raynorTransport, route)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.DestroyTransport(GameStateFixtures.KERRIGAN, raynorTransport));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TransportNotOwnedByPlayer(raynorTransport, RuleId.UNIT_BG_070), refused.rejection());
    }

    /** {@code RuleId.EXEC_BG_010}: destroying while it's not the player's turn is refused. */
    @Test
    void destroyUnitOutOfTurnIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0); // Raynor's own unit

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyUnit(GameStateFixtures.RAYNOR, marine));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, RuleId.EXEC_BG_010),
                refused.rejection());
    }

    /**
     * {@code RuleId.RND_BG_040}: voluntary destruction is an Execution-Phase act — refused outright
     * while still in the Planning Phase, before any {@code Frame.ExecutionFrame} exists.
     */
    @Test
    void destroyUnitBeforeTheExecutionPhaseHasBegunIsRefused() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // still Planning Phase
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.DestroyUnit(GameStateFixtures.KERRIGAN, zergling));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.RND_BG_040), refused.rejection());
    }

    /**
     * A minimal Execution-Phase snapshot with Kerrigan's Build {@code order}'s {@code
     * Frame.BuildFrame} open at {@code step}, a friendly unit at PRIDEWATER's area 0 (so area-level
     * checks default to "friendly"), and no pre-existing base — the shared shape most of M4.5's
     * tests build on; a handful of refusal tests still assemble their own state directly where
     * they need a different area layout.
     */
    private static GameState buildFrameState(BuildStep step, OrderId order, Player player) {
        return new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(player)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(step, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();
    }

    /**
     * A bare-minimum {@link Player} with an empty {@code WorkerPool} — every {@code turnOrder}
     * member needs a real {@code Player} entry once a fixture's last order returns and ends the
     * Execution Phase, since M5.3's Steps 1–4 cascade folds inline and Step 4 reads every
     * seated player's pool ({@code RuleId.REGR_BG_100}). A truly empty pool never earns an
     * {@code Event.WorkersRetrieved}, so this never affects any board-content-free fixture's
     * expected events.
     */
    private static Player emptyPlayer(PlayerId id) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D12) {@link #emptyPlayer} with a single Leadership card
     * already in his play area — the precondition {@code ExecutionDecider.orderRevealReactionRoster}
     * needs to grant a live order-reveal reaction (e.g. Conclave Fleet).
     */
    private static Player playerWithLeadershipCardInPlayArea(PlayerId id, LeadershipCardId card) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.singleton(card), HashTreePMap.empty());
    }

    /**
     * (BW9.14 Maelstrom) {@link #emptyPlayer} with a single Technology card already in his play
     * area — the precondition {@code ExecutionDecider.orderRevealReactionRoster}/{@code
     * decideUseMaelstromReaction} need for a live, owned reaction.
     */
    private static Player playerWithPlayAreaTechnology(PlayerId id, CardId card) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.singleton(card),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * M5.3/M5.4's Steps 1–7 cascade tail for a board with no bases/transports/Resource cards/
     * worker pools/controlled areas to act on — every step still advances (the cursor moves
     * regardless of content), just with no destroy/lose/gain/retrieve/conquest-point events in
     * between, and nowhere near Normal Victory's threshold. Both fixtures using this also seed
     * empty hands and draw no Event cards, so M5.6's cascade continuation falls straight through
     * Steps 8–10 in the same beat: nobody owes an Event-card turn or a Combat-card discard, so the
     * round closes out immediately (Kerrigan/Raynor's {@code turnOrder}, first player Kerrigan,
     * means Raynor is next and the fresh round's schedule starts with him).
     */
    private static final List<Event> EMPTY_REGROUPING_CASCADE = List.of(
            new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
            new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
            new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
            new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
            new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
            new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
            new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS),
            new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS),
            new Event.FirstPlayerPassed(GameStateFixtures.RAYNOR),
            new Event.PlanningPhaseBegan(2, GameStateFixtures.RAYNOR, TreePVector.from(List.of(
                    GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR,
                    GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN,
                    GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN))));

    /**
     * {@code RuleId.BLG_BG_060}: {@code buildingLevels} carries the pre-printed {@code
     * BuildingType.FIRST}-track level-one building every faction begins with (mirroring
     * {@code SetupApplier.applyFactionChosen}'s real bootstrap), so Kerrigan's {@code
     * RuleId.UNIT_BG_040} unlock and {@code RuleId.UNIT_BG_080} build-limit checks see the same
     * one distinct building type most of this suite's fixtures assume.
     */
    private static Player kerrigan(int available, int unavailable, PMap<ResourceCardId, Integer> working) {
        return new Player(
                GameStateFixtures.KERRIGAN,
                GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN),
                0,
                new WorkerPool(available, unavailable, working),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** Same shape as {@link #kerrigan}, but owning an Assist module ({@code RuleId.MOD_BW_130}, BW7.2). */
    private static Player kerriganWithAssistModule(int available, int unavailable, PMap<ResourceCardId, Integer> working) {
        return new Player(
                GameStateFixtures.KERRIGAN,
                GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN),
                0,
                new WorkerPool(available, unavailable, working),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.ASSIST, 1),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** Like {@link #kerrigan} but with a caller-chosen {@code buildingLevels}, for {@code RuleId.UNIT_BG_040}/{@code UNIT_BG_080} tests. */
    private static Player kerriganWithBuildingLevels(int available, PMap<BuildingType, Integer> buildingLevels) {
        return new Player(
                GameStateFixtures.KERRIGAN,
                GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN),
                0,
                new WorkerPool(available, 0, HashTreePMap.empty()),
                buildingLevels,
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Like {@link #kerrigan} but owning {@code playAreaTechnologies} instead of an empty set — the
     * M10.1 fixture a tech-required unit's {@code RuleId.BLG_BG_070} unlock check needs, mirroring
     * {@code BattleDeciderTest#playerWithPlayAreaTech}'s own shape.
     */
    private static Player kerriganWithPlayAreaTechnology(int available, PSet<CardId> playAreaTechnologies) {
        return new Player(
                GameStateFixtures.KERRIGAN,
                GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN),
                0,
                new WorkerPool(available, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                playAreaTechnologies,
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * A real catalog technology card's {@code CardId}, addressed by printed name rather than a
     * hand-picked index — mirrors {@code BattleDeciderTest#techCardNamed}.
     */
    private static CardId techCardNamed(Faction faction, String techName) {
        for (CardId id : CatalogFixtures.m1Stub().factionCardPool().get(faction)) {
            if (CatalogFixtures.m1Stub().cards().get(id) instanceof CardDef.TechnologyCard tech
                    && tech.techName().equals(techName)) {
                return id;
            }
        }
        throw new IllegalStateException("no such tech card in " + faction + "'s pool: " + techName);
    }

    /**
     * A Terran Raynor fixture with {@code buildingLevels} at the same pre-printed {@code
     * BuildingType.FIRST: 1} as {@link #kerrigan}, plus {@code supplyModules} Supply modules
     * ({@code RuleId.MOD_BG_020}) — Terran/Protoss's build-limit lever, since {@code
     * RuleId.UNIT_BG_080} gives Zerg factions no Supply modules at all.
     */
    private static Player raynorWithSupplyModule(int available, int supplyModules) {
        return new Player(
                GameStateFixtures.RAYNOR,
                GameStateFixtures.factionOf(GameStateFixtures.RAYNOR),
                0,
                new WorkerPool(available, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.singleton(ModuleType.SUPPLY, supplyModules),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Like {@link #kerrigan} but with a caller-chosen {@code moduleCounts} — {@code
     * RuleId.MOD_BG_010}'s combined-across-every-type space cap tests need Kerrigan (Zerg,
     * {@code Catalog.moduleSpaceLimit} 3) already owning a specific mix of built module types.
     */
    private static Player kerriganWithModuleCounts(int available, PMap<ModuleType, Integer> moduleCounts) {
        return new Player(
                GameStateFixtures.KERRIGAN,
                GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN),
                0,
                new WorkerPool(available, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                moduleCounts,
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }
}
