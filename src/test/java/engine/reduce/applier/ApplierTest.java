package engine.reduce.applier;

import static engine.UnitLossFixtures.givenUp;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.PlanetDefId;
import engine.catalog.Race;
import engine.catalog.ModuleDefId;
import engine.event.Event;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.ResourcePaymentQuery.LegalPaymentOutcome;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.Depletion;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.GuardToken;
import engine.state.GuardTokenId;
import engine.state.ModuleType;
import engine.state.NavigationRoute;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.Rng;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.SetupStep;
import engine.catalog.Side;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.VictoryKind;
import engine.state.VictoryResolution;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Apply-fold tests (CLAUDE.md layered tests, docs/architecture.md §3.1): given a state and an event,
 * {@link Applier#apply} produces exactly the expected next state, independent of whether {@link
 * engine.reduce.decider.Decider#decide} would ever legally produce that event. Covers {@code Applier}'s ownership of
 * every push/pop/rewrite of the {@code Flow} stack for {@code OrderPlaced} ({@code PLAN-BG-010}/
 * {@code PLAN-BG-020}).
 */
class ApplierTest {

    @Test
    void placingInsertsTheOrderIntoState() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);

        GameState next = Applier.apply(state, new Event.OrderPlaced(id, GameStateFixtures.PRIDEWATER));

        assertEquals(new Order(id, GameStateFixtures.PRIDEWATER), next.orders().get(id));
        assertEquals(TreePVector.singleton(id), next.orderStacks().get(GameStateFixtures.PRIDEWATER));
    }

    /**
     * {@code decide}, not {@code Applier}, judges "the round's last placement" (docs/architecture.md
     * §3.1) — folding {@code Event.OrderPlaced} alone, even for the round's last pending slot,
     * only ever advances the {@code PlanningFrame}'s pending schedule; it never pushes {@code
     * Frame.ExecutionFrame} itself. That only happens once {@code Event.ExecutionPhaseBegan} is
     * folded too, in a separate step (see {@link #executionPhaseBeganReplacesTheTopFrameWithAnExecutionFrame()}).
     */
    @Test
    void theLastPendingPlacementLeavesAnEmptyPendingPlanningFrameNotAnExecutionFrame() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // pending: 7 remaining, head RAYNOR
        for (var player : java.util.List.of(
                GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR,
                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN)) {
            state = Applier.apply(state, new Event.OrderPlaced(
                    new OrderId(player, OrderType.BUILD, false, 99), GameStateFixtures.PRIDEWATER));
        }
        assertEquals(1, state.flow().stack().size()); // one placement left: RAYNOR

        GameState next = Applier.apply(state, new Event.OrderPlaced(
                new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 100), GameStateFixtures.PRIDEWATER));

        assertEquals(1, next.flow().stack().size());
        Frame.PlanningFrame frame = assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(0));
        assertTrue(frame.pending().isEmpty());
    }

    /**
     * {@code RuleId.EXEC_BG_010}: fixes Gap 1 (docs/plans/m4-build-order-plan.md) properly this time —
     * folding {@code Event.ExecutionPhaseBegan} is what pushes the first {@code
     * Frame.ExecutionFrame}, naming {@code firstPlayer} as current, replacing whatever frame
     * (an empty-pending {@code PlanningFrame} in real command processing) previously sat on top.
     */
    @Test
    void executionPhaseBeganReplacesTheTopFrameWithAnExecutionFrame() {
        GameState state = GameStateFixtures.twoPlayerMidGame();

        GameState next = Applier.apply(state, new Event.ExecutionPhaseBegan(GameStateFixtures.KERRIGAN));

        assertEquals(1, next.flow().stack().size());
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertEquals(GameStateFixtures.KERRIGAN, executionFrame.current());
    }

    /**
     * {@code DEF-BW-010}/{@code 020} (BW6): pushes {@code Frame.DefendFrame} above the current
     * top of stack, leaving the {@code Frame.PlanningFrame} beneath it (and its own {@code
     * pending}) untouched — mirrors {@code MobilizeApplierTest
     * #mobilizationStartedPushesAFrameAboveTheExecutionFrame}.
     */
    @Test
    void defendOrderBeganPushesADefendFrameAboveThePlanningFrame() {
        GameState state = GameStateFixtures.twoPlayerMidGame();
        Frame.PlanningFrame planningBefore = assertInstanceOf(Frame.PlanningFrame.class, state.flow().stack().get(0));

        GameState next = Applier.apply(
                state, new Event.DefendOrderBegan(GameStateFixtures.RAYNOR, GameStateFixtures.PRIDEWATER, 1));

        assertEquals(2, next.flow().stack().size());
        Frame.DefendFrame defendFrame = assertInstanceOf(Frame.DefendFrame.class, next.flow().stack().get(0));
        assertEquals(GameStateFixtures.RAYNOR, defendFrame.player());
        assertEquals(GameStateFixtures.PRIDEWATER, defendFrame.planet());
        assertEquals(1, defendFrame.areaIndex());
        Frame.PlanningFrame planningAfter = assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(1));
        assertEquals(planningBefore.pending(), planningAfter.pending());
    }

    /**
     * {@code DEF-BW-040}/{@code 050} (BW6): mints the guard token, pops the {@code
     * Frame.DefendFrame} back to the enclosing {@code Frame.PlanningFrame}, marks the player on
     * that frame's {@code usedDefendOrderThisPhase} roster and consumes his {@code pending} turn
     * ({@code PLAN-BW-055}) — the facts {@code Event.GuardTokenPlaced} bundles.
     */
    @Test
    void guardTokenPlacedMintsTheTokenPopsTheFrameAndMarksTheRoster() {
        GameState base = GameStateFixtures.twoPlayerMidGame();
        GameState state = Applier.apply(
                base, new Event.DefendOrderBegan(GameStateFixtures.RAYNOR, GameStateFixtures.PRIDEWATER, 1));
        GuardTokenId token = new GuardTokenId(GameStateFixtures.RAYNOR, 0);

        GameState next = Applier.apply(
                state,
                new Event.GuardTokenPlaced(GameStateFixtures.RAYNOR, token, GameStateFixtures.PRIDEWATER, 1));

        GuardToken installed = next.guardTokens().get(token);
        assertEquals(GameStateFixtures.PRIDEWATER, installed.planet());
        assertEquals(1, installed.areaIndex());
        assertEquals(1, next.flow().stack().size());
        Frame.PlanningFrame planningFrame = assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(0));
        assertTrue(planningFrame.usedDefendOrderThisPhase().contains(GameStateFixtures.RAYNOR));
        // PLAN-BW-055: the Defend order consumed Raynor's placement turn, as an OrderPlaced would.
        Frame.PlanningFrame before = (Frame.PlanningFrame) base.flow().stack().get(0);
        assertEquals(before.withPending(before.pending().minus(0)), planningFrame.withUsedDefendOrderThisPhase(HashTreePSet.empty()));
    }

    /**
     * {@code DEF-BW-040} (BW11, Fortified Position): a Defend order resolved from Regrouping Step 8
     * pops back to the {@code Frame.RegroupingFrame} unchanged — {@code DEF-BW-050}'s roster lives
     * on the Planning frame only, so there is nothing to mark.
     */
    @Test
    void guardTokenPlacedAboveARegroupingFramePopsItWithoutTouchingTheFrameBeneath() {
        Frame.RegroupingFrame regrouping = new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.DefendFrame(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER, 0), regrouping)
                .build();
        GuardTokenId token = new GuardTokenId(GameStateFixtures.KERRIGAN, 0);

        GameState next = Applier.apply(
                state, new Event.GuardTokenPlaced(GameStateFixtures.KERRIGAN, token, GameStateFixtures.PRIDEWATER, 0));

        assertEquals(GameStateFixtures.PRIDEWATER, next.guardTokens().get(token).planet());
        assertEquals(List.of(regrouping), next.flow().stack());
    }

    /** {@code RuleId.DEF_BW_070} (BW6): removes the named guard token, no other effect. */
    @Test
    void guardTokenDiscardedRemovesTheToken() {
        GameState base = GameStateFixtures.twoPlayerMidGame();
        GuardTokenId token = new GuardTokenId(GameStateFixtures.RAYNOR, 0);
        GameState state = Applier.withGuardTokens(
                base, base.guardTokens().plus(token, new GuardToken(token, GameStateFixtures.PRIDEWATER, 1)));

        GameState next = Applier.apply(state, new Event.GuardTokenDiscarded(GameStateFixtures.RAYNOR, token));

        assertFalse(next.guardTokens().containsKey(token));
    }

    @Test
    void applyNeverMutatesTheInputState() {
        GameState state = GameStateFixtures.twoPlayerMidGame();
        Frame originalStack = state.flow().stack().get(0);
        var originalOrders = state.orders();
        var originalOrderStacks = state.orderStacks();

        Applier.apply(state, new Event.OrderPlaced(
                new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0), GameStateFixtures.TARSONIS));

        assertEquals(originalStack, state.flow().stack().get(0));
        assertEquals(originalOrders, state.orders());
        assertEquals(originalOrderStacks, state.orderStacks());
    }

    @Test
    void applyLeavesEveryOtherFieldOfStateUntouched() {
        GameState state = GameStateFixtures.twoPlayerMidGame();

        GameState next = Applier.apply(state, new Event.OrderPlaced(
                new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0), GameStateFixtures.TARSONIS));

        assertEquals(state.rng(), next.rng());
        assertEquals(state.ruleset(), next.ruleset());
        assertEquals(state.players(), next.players());
        assertEquals(state.units(), next.units());
    }

    /**
     * {@code RuleId.EXEC_BG_030}: revealing an order installs it as {@code
     * Frame.ExecutionFrame.revealed} — the gate that makes {@code ExecuteOrder}/{@code
     * TakeEventCardOption} legal for exactly this order. {@code GameState.orders}/{@code
     * orderStacks} stay untouched: the token is still top-of-stack and in progress until a later
     * {@code OrderReturned}.
     */
    @Test
    void revealingAnOrderSetsTheFramesRevealedField() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(state, new Event.OrderRevealed(id, GameStateFixtures.PRIDEWATER));

        assertEquals(state.orders(), next.orders());
        assertEquals(state.orderStacks(), next.orderStacks());
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertEquals(GameStateFixtures.KERRIGAN, executionFrame.current());
        assertEquals(Optional.of(id), executionFrame.revealed());
    }

    /**
     * {@code RuleId.KEY_BW_270}: a fresh order reveal resets {@code pendingOrderRevealReactions}/
     * {@code starTreatedAsSpecial} (both genuinely order-scoped), but must carry {@code
     * rechargeDepletedThisPhase} forward unchanged — it spans the whole Action Phase, not one
     * order's own execution. See {@link #executionTurnAdvancedPreservesRechargeDepletedThisPhaseAcrossTheAdvance}
     * for the sibling reconstruction site this same fact needs preserved at.
     */
    @Test
    void orderRevealedPreservesRechargeDepletedThisPhase() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) state.flow().stack().get(0);
        PSet<CardId> depleted = HashTreePSet.singleton(new CardId(9998));
        Flow flow = state.flow();
        GameState withDepletion = Applier.withFlow(state, new Flow(
                flow.round(), flow.firstPlayer(), flow.turnOrder(),
                flow.stack().with(0, frame.withRechargeDepletedThisPhase(depleted))));
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(withDepletion, new Event.OrderRevealed(id, GameStateFixtures.PRIDEWATER));

        Frame.ExecutionFrame nextFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertEquals(depleted, nextFrame.rechargeDepletedThisPhase());
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D12) opening the reaction roster installs it on the
     * current {@code Frame.ExecutionFrame}, leaving everything else on the frame untouched.
     */
    @Test
    void orderRevealReactionsOpenedInstallsThePendingRoster() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();

        GameState next = Applier.apply(state, new Event.OrderRevealReactionsOpened(
                HashTreePSet.singleton(GameStateFixtures.RAYNOR)));

        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertEquals(GameStateFixtures.KERRIGAN, executionFrame.current());
        assertEquals(HashTreePSet.singleton(GameStateFixtures.RAYNOR), executionFrame.pendingOrderRevealReactions());
    }

    /**
     * (Decision D12) declining removes just that player from the pending roster, leaving the rest
     * of the frame (and any other still-pending reactor) untouched.
     */
    @Test
    void orderRevealReactionDeclinedRemovesJustThatPlayerFromThePendingRoster() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();
        GameState opened = Applier.apply(state, new Event.OrderRevealReactionsOpened(
                HashTreePSet.singleton(GameStateFixtures.RAYNOR)));

        GameState next = Applier.apply(opened, new Event.OrderRevealReactionDeclined(GameStateFixtures.RAYNOR));

        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertTrue(executionFrame.pendingOrderRevealReactions().isEmpty());
    }

    /**
     * (Decisions D8/D12, BW9.14 Maelstrom) using the reaction removes that player from the pending
     * roster exactly like {@link #orderRevealReactionDeclinedRemovesJustThatPlayerFromThePendingRoster},
     * and additionally records him on {@code Frame.ExecutionFrame.maelstromBlockers}.
     */
    @Test
    void maelstromUsedDrainsTheRosterAndRecordsTheBlocker() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();
        GameState opened = Applier.apply(state, new Event.OrderRevealReactionsOpened(
                HashTreePSet.singleton(GameStateFixtures.RAYNOR)));

        GameState next = Applier.apply(opened, new Event.MaelstromUsed(GameStateFixtures.RAYNOR));

        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertTrue(executionFrame.pendingOrderRevealReactions().isEmpty());
        assertEquals(HashTreePSet.singleton(GameStateFixtures.RAYNOR), executionFrame.maelstromBlockers());
    }

    /**
     * {@code RuleId.EXEC_BG_030}: returning an order removes it from {@code GameState.orders} and
     * pops it off its planet's stack, revealing the next order below.
     */
    @Test
    void returningAnOrderRemovesItAndRevealsTheNextBelow() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // PRIDEWATER bottom-to-top: index 0,1,2,3

        GameState next = Applier.apply(state, new Event.OrderReturned(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3), GameStateFixtures.PRIDEWATER));

        assertFalse(next.orders().containsKey(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3)));
        assertEquals(
                TreePVector.from(java.util.List.of(
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0),
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1),
                        new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 2))),
                next.orderStacks().get(GameStateFixtures.PRIDEWATER));
    }

    @Test
    void returningTheLastOrderOnAPlanetLeavesAnEmptyStackThere() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        for (int i = 3; i >= 1; i--) {
            state = Applier.apply(state, new Event.OrderReturned(
                    new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, i), GameStateFixtures.PRIDEWATER));
        }

        GameState next = Applier.apply(state, new Event.OrderReturned(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER));

        assertTrue(next.orderStacks().get(GameStateFixtures.PRIDEWATER).isEmpty());
    }

    @Test
    void applyingOrderReturnedNeverMutatesTheInputState() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        var originalOrders = state.orders();
        var originalOrderStacks = state.orderStacks();

        Applier.apply(state, new Event.OrderReturned(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3), GameStateFixtures.PRIDEWATER));

        assertEquals(originalOrders, state.orders());
        assertEquals(originalOrderStacks, state.orderStacks());
    }

    /**
     * {@code RuleId.SPO_BW_035} (Brood War): {@code toSpecialOrderPool = true} folds the returned
     * token into {@code Player.specialOrderPool} instead of letting it simply vanish back to
     * unused supply — independent of whether {@code Decider.decide} would ever legally judge this
     * particular order poolable (docs/architecture.md §3.1's apply-fold contract).
     */
    @Test
    void orderReturnedToSpecialOrderPoolIncrementsThePlayersPool() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(state, new Event.OrderReturned(id, GameStateFixtures.PRIDEWATER, true));

        assertEquals(
                HashTreePMap.<OrderType, Integer>empty().plus(OrderType.BUILD, 1),
                next.players().get(GameStateFixtures.KERRIGAN).specialOrderPool());
    }

    /** The pool fold adds onto, rather than replaces, an already non-empty per-type count. */
    @Test
    void orderReturnedToSpecialOrderPoolAddsOntoAnAlreadyNonEmptyPool() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        Player kerrigan = state.players().get(GameStateFixtures.KERRIGAN);
        Player withExistingPool = new Player(
                kerrigan.id(), kerrigan.faction(), kerrigan.conquestPoints(), kerrigan.workerPool(),
                kerrigan.buildingLevels(), kerrigan.moduleCounts(), kerrigan.combatCardDrawPile(), kerrigan.hand(),
                kerrigan.discardPile(), kerrigan.technologyDeck(), kerrigan.playAreaTechnologies(),
                kerrigan.eliminated(), kerrigan.resourceTokens(), kerrigan.chosenLeadershipCards(),
                kerrigan.leadershipCardsInPlayArea(), HashTreePMap.<OrderType, Integer>empty().plus(OrderType.BUILD, 1));
        state = Applier.withPlayers(state, state.players().plus(GameStateFixtures.KERRIGAN, withExistingPool));
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(state, new Event.OrderReturned(id, GameStateFixtures.PRIDEWATER, true));

        assertEquals(
                HashTreePMap.<OrderType, Integer>empty().plus(OrderType.BUILD, 2),
                next.players().get(GameStateFixtures.KERRIGAN).specialOrderPool());
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D13, BW5.3) {@code Event.StarOrderTreatedAsSpecial}
     * folds {@code true} onto the open {@code Frame.ExecutionFrame.starTreatedAsSpecial} — still on
     * top of the stack at this instant, since {@code decide} always emits it ahead of whichever
     * type-specific frame the Star order's own effective-type choice pushes next.
     */
    @Test
    void starOrderTreatedAsSpecialFoldsOntoTheOpenExecutionFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(state, new Event.StarOrderTreatedAsSpecial(order));

        Frame.ExecutionFrame frame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertTrue(frame.starTreatedAsSpecial());
        assertEquals(GameStateFixtures.KERRIGAN, frame.current());
        assertEquals(Optional.of(order), frame.revealed());
    }

    /**
     * {@code RuleId.BLD_BG_020}: pushes {@code Frame.BuildFrame} above the {@code
     * Frame.ExecutionFrame}, leaving {@code orders}/{@code orderStacks} untouched — the order
     * stays revealed and in progress.
     */
    @Test
    void buildingStartedPushesAFrameAboveTheExecutionFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(state,
                new Event.BuildingStarted(id, GameStateFixtures.PRIDEWATER, BuildStep.UNITS));

        assertEquals(2, next.flow().stack().size());
        Frame.BuildFrame buildFrame = assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        assertEquals(BuildStep.UNITS, buildFrame.step());
        assertEquals(id, buildFrame.order());
        assertEquals(GameStateFixtures.PRIDEWATER, buildFrame.planet());
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(1));
        assertEquals(GameStateFixtures.KERRIGAN, executionFrame.current());
        assertEquals(state.orders(), next.orders());
        assertEquals(state.orderStacks(), next.orderStacks());
    }

    /** {@code RuleId.BLD_BG_030}: replaces the open frame's {@code step}, keeping {@code order}/{@code planet}. */
    @Test
    void buildStepAdvancedReplacesTheFramesStep() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(state, new Event.BuildStepAdvanced(id, BuildStep.UPGRADES));

        assertEquals(2, next.flow().stack().size());
        Frame.BuildFrame buildFrame = assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        assertEquals(BuildStep.UPGRADES, buildFrame.step());
        assertEquals(id, buildFrame.order());
        assertEquals(GameStateFixtures.PRIDEWATER, buildFrame.planet());
    }

    /**
     * {@code RuleId.BLD_BG_030}: returning a Build order whose frame is open also pops that frame,
     * regardless of which sub-step it had reached — the caveat noted in docs/plans/m4-build-order-plan.md's
     * M4.4 section.
     */
    @Test
    void orderReturnedAlsoPopsAMatchingOpenBuildFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UPGRADES);
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(state, new Event.OrderReturned(id, GameStateFixtures.PRIDEWATER));

        assertEquals(1, next.flow().stack().size());
        assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertFalse(next.orders().containsKey(id));
    }

    /**
     * {@code RuleId.EXEC_BG_010}: installs whatever {@code next} the event carries verbatim —
     * {@code decide}, not {@code Applier}, computes "who's next" (docs/architecture.md §3.1). Using
     * Kerrigan herself here (a value {@code decide} would never actually produce for this
     * scenario) proves {@code Applier} performs no independent computation of its own. Also
     * clears {@code revealed} back to empty, starting from a state where an order is revealed.
     */
    @Test
    void executionTurnAdvancedInstallsWhateverNextTheEventCarriesVerbatimAndClearsRevealed() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed(); // current: KERRIGAN

        GameState next = Applier.apply(state, new Event.ExecutionTurnAdvanced(GameStateFixtures.KERRIGAN));

        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertEquals(GameStateFixtures.KERRIGAN, executionFrame.current());
        assertEquals(Optional.empty(), executionFrame.revealed());
    }

    @Test
    void applyingExecutionTurnAdvancedNeverMutatesTheInputState() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        Frame originalFrame = state.flow().stack().get(0);

        Applier.apply(state, new Event.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR));

        assertEquals(originalFrame, state.flow().stack().get(0));
    }

    /**
     * {@code RuleId.KEY_BW_270}: {@code Frame.ExecutionFrame.rechargeDepletedThisPhase} spans the
     * whole Action Phase, not just the order currently mid-execution — unlike {@code revealed}
     * (deliberately cleared here), a turn advance must carry it forward unchanged. The same "must
     * preserve across a frame reconstructed for an unrelated reason" trap {@code
     * Unit.mindControlledBy} needed at its own relocation call sites (BW8.4); this is {@code
     * Frame.ExecutionFrame}'s own instance of it.
     */
    @Test
    void executionTurnAdvancedPreservesRechargeDepletedThisPhaseAcrossTheAdvance() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) state.flow().stack().get(0);
        PSet<CardId> depleted = HashTreePSet.singleton(new CardId(9999));
        Flow flow = state.flow();
        GameState withDepletion = Applier.withFlow(state, new Flow(
                flow.round(), flow.firstPlayer(), flow.turnOrder(),
                flow.stack().with(0, frame.withRechargeDepletedThisPhase(depleted))));

        GameState next = Applier.apply(withDepletion, new Event.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR));

        Frame.ExecutionFrame nextFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertEquals(depleted, nextFrame.rechargeDepletedThisPhase());
        assertEquals(Optional.empty(), nextFrame.revealed(), "revealed still clears, unlike the depletion set");
    }

    /**
     * {@code RuleId.EXEC_BG_060}: files the drawn card away, unread, and never touches
     * {@code orders}/{@code orderStacks} itself — order removal is the separate
     * {@code OrderReturned} fold, whether or not this draw is accompanied by one.
     */
    @Test
    void takingTheEventCardOptionFilesTheDrawnCardAsUnreadAndLeavesOrdersUntouched() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // deck top: EventCardId(0)

        GameState next = Applier.apply(state, new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(0)));

        assertEquals(state.orders(), next.orders());
        assertEquals(state.orderStacks(), next.orderStacks());
        assertEquals(
                new EventCard(new EventCardId(0), new EventCardLocation.DrawnUnread(GameStateFixtures.KERRIGAN)),
                next.eventCards().get(new EventCardId(0)));
        assertEquals(TreePVector.singleton(new EventCardId(1)), next.eventDeck());
    }

    @Test
    void applyingEventCardDrawnNeverMutatesTheInputState() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        var originalOrders = state.orders();
        var originalOrderStacks = state.orderStacks();
        var originalEventCards = state.eventCards();
        var originalEventDeck = state.eventDeck();

        Applier.apply(state, new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(0)));

        assertEquals(originalOrders, state.orders());
        assertEquals(originalOrderStacks, state.orderStacks());
        assertEquals(originalEventCards, state.eventCards());
        assertEquals(originalEventDeck, state.eventDeck());
    }

    // -- M4.5: BLD-BG-080..160 --

    private static final ResourceCardId KERRIGAN_MINERAL =
            new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 0);

    /**
     * {@code RuleId.BLD_BG_080}: folds the resource payment (moving 2 workers out of {@code
     * available} and onto {@code KERRIGAN_MINERAL}), then separately places the 2 brand-new
     * workers directly into {@code unavailable} — the fixture's Kerrigan starts at {@code
     * WorkerPool(3, 1, {charResource: 2})}.
     */
    @Test
    void workersBuiltPaysAndAddsThemToUnavailable() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(state, new Event.WorkersBuilt(order, 2,
                Map.of(KERRIGAN_MINERAL, new CardPayment(2, LegalPaymentOutcome.NORMAL)), false, Map.of()));

        WorkerPool pool = next.players().get(GameStateFixtures.KERRIGAN).workerPool();
        assertEquals(1, pool.available());
        assertEquals(3, pool.unavailable());
        assertEquals(2, pool.working().get(KERRIGAN_MINERAL));
    }

    /**
     * {@code RuleId.SPO_BG_060}: {@code event.discountUsed()} marks the open {@code
     * Frame.BuildFrame.specialDiscountUsed} — {@code applyWorkersBuilt}/{@code applyTransportBuilt}
     * are the two construction folds that otherwise never touch {@code Frame.BuildFrame} at all, so
     * this proves the shared {@code markDiscountUsed} helper they both call.
     */
    @Test
    void workersBuiltWithDiscountUsedMarksTheFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(state, new Event.WorkersBuilt(order, 2,
                Map.of(KERRIGAN_MINERAL, new CardPayment(2, LegalPaymentOutcome.NORMAL)), true, Map.of()));

        Frame.BuildFrame frame = assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        assertTrue(frame.specialDiscountUsed());
    }

    /**
     * Make Do With Little (BW10.11, {@code RuleId.LEAD_BW_050}): {@code Event.FreeBuildClaimed} marks
     * the open {@code Frame.BuildFrame.freeBuildUsed}, which then survives a step advance.
     */
    @Test
    void freeBuildClaimedMarksTheFrameAndSurvivesAStepAdvance() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        Frame.BuildFrame before = (Frame.BuildFrame) state.flow().stack().get(0);

        GameState next = Applier.apply(state, new Event.FreeBuildClaimed(order));

        Frame.BuildFrame frame = assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        assertEquals(new Frame.BuildFrame(before.step(), before.order(), before.planet(), before.unitsBuilt(),
                before.baseBuilt(), before.buildingPurchased(), before.modulePurchased(),
                before.specialDiscountUsed(), before.builtThisOrder(), true), frame);
        GameState advanced = Applier.apply(next, new Event.BuildStepAdvanced(order, BuildStep.UPGRADES));
        assertTrue(((Frame.BuildFrame) advanced.flow().stack().get(0)).freeBuildUsed());
    }

    /** {@code RuleId.BLD_BG_090}: folds the payment and installs the new {@code Transport} on {@code route}. */
    @Test
    void transportBuiltPaysAndAddsTheTransport() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        TransportId transportId = new TransportId(GameStateFixtures.KERRIGAN, 0);
        RouteId route = new RouteId(0); // char <-> tarsonis, from baseTwoPlayerSetup

        GameState next = Applier.apply(state, new Event.TransportBuilt(order, transportId, route,
                Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of()));

        assertEquals(new Transport(transportId, route), next.transports().get(transportId));
        WorkerPool pool = next.players().get(GameStateFixtures.KERRIGAN).workerPool();
        assertEquals(2, pool.available());
        assertEquals(1, pool.working().get(KERRIGAN_MINERAL));
    }

    /**
     * {@code RuleId.BLD_BG_110}: folds the payment, installs the new {@code Unit}, and installs
     * {@code event.unitsBuiltThisOrder()} onto the open {@code Frame.BuildFrame.unitsBuilt}.
     * {@code RuleId.BLG_BG_090} (gap-fix): also folds the new unit's id into {@code
     * Frame.BuildFrame.builtThisOrder}, the record {@code BuildDecider} later checks so a
     * tech-required unit's destroy-cost can't name a unit built earlier in this same order.
     */
    @Test
    void unitBuiltAddsTheUnitAndUpdatesTheFramesTally() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        UnitId unitId = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);

        GameState next = Applier.apply(state, new Event.UnitBuilt(order, unitId, GameStateFixtures.PRIDEWATER, 0, 1,
                Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of()));

        assertEquals(new Unit(unitId, GameStateFixtures.PRIDEWATER, 0), next.units().get(unitId));
        Frame.BuildFrame frame = assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        assertEquals(1, frame.unitsBuilt());
        assertEquals(BuildStep.UNITS, frame.step());
        assertTrue(frame.builtThisOrder().contains(unitId));
    }

    /**
     * {@code RuleId.BLG_BG_090} (gap-fix): a second {@code Event.UnitBuilt} within the same order
     * accumulates into {@code builtThisOrder} rather than replacing the first unit's membership.
     */
    @Test
    void unitBuiltAccumulatesIntoBuiltThisOrderAcrossMultipleUnits() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        UnitId first = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);
        UnitId second = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2);

        GameState afterFirst = Applier.apply(state, new Event.UnitBuilt(order, first, GameStateFixtures.PRIDEWATER, 0, 1,
                Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of()));
        GameState afterSecond = Applier.apply(afterFirst, new Event.UnitBuilt(order, second, GameStateFixtures.PRIDEWATER, 0, 2,
                Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of()));

        Frame.BuildFrame frame = assertInstanceOf(Frame.BuildFrame.class, afterSecond.flow().stack().get(0));
        assertTrue(frame.builtThisOrder().contains(first));
        assertTrue(frame.builtThisOrder().contains(second));
    }

    /**
     * {@code RuleId.SPO_BG_060}: {@code applyUnitBuilt} already reconstructs {@code
     * Frame.BuildFrame} for its own {@code unitsBuilt} tally — proves {@code event.discountUsed()}
     * folds into that same reconstruction rather than the shared {@code markDiscountUsed} helper.
     */
    @Test
    void unitBuiltWithDiscountUsedMarksTheFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        UnitId unitId = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);

        GameState next = Applier.apply(state, new Event.UnitBuilt(order, unitId, GameStateFixtures.PRIDEWATER, 0, 1,
                Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), true, Map.of()));

        Frame.BuildFrame frame = assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        assertTrue(frame.specialDiscountUsed());
    }

    /**
     * {@code RuleId.BLD_BG_120}: folds the payment, installs the new {@code Base}, and marks
     * {@code Frame.BuildFrame.baseBuilt = true}.
     */
    @Test
    void baseBuiltAddsTheBaseAndMarksTheFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.BASE);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        BaseId baseId = new BaseId(GameStateFixtures.KERRIGAN, 1);

        GameState next = Applier.apply(state, new Event.BaseBuilt(order, baseId, GameStateFixtures.PRIDEWATER, 1,
                Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of()));

        assertEquals(new Base(baseId, GameStateFixtures.PRIDEWATER, 1), next.bases().get(baseId));
        Frame.BuildFrame frame = assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        assertTrue(frame.baseBuilt());
    }

    /**
     * {@code RuleId.BLD_BG_150}/{@code RuleId.BLD_BG_160}: folds the payment, installs {@code
     * level} into {@code Player.buildingLevels.get(track)} (a {@code Player} fact, applying to
     * every base), and marks {@code Frame.BuildFrame.buildingPurchased = true}.
     */
    @Test
    void buildingPurchasedUpdatesPlayerBuildingLevelsAndMarksTheFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UPGRADES);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        GameState next = Applier.apply(state, new Event.BuildingPurchased(
                order, CatalogFixtures.ZERG_SPAWNING_POOL_2, BuildingType.FIRST, 2,
                Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false, Map.of()));

        Player player = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(2, player.buildingLevels().get(BuildingType.FIRST));
        Frame.BuildFrame frame = assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        assertTrue(frame.buildingPurchased());
    }

    /**
     * {@code RuleId.BLD_BG_150}: folds the payment, increments {@code
     * Player.moduleCounts.get(module.type())} (starting from absent, i.e. zero), and marks {@code
     * Frame.BuildFrame.modulePurchased = true}.
     */
    @Test
    void modulePurchasedIncrementsPlayerModuleCountsAndMarksTheFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UPGRADES);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);
        ModuleDefId module = new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT);

        GameState next = Applier.apply(state, new Event.ModulePurchased(order, module,
                Map.of(KERRIGAN_MINERAL, new CardPayment(2, LegalPaymentOutcome.NORMAL)), false, Map.of()));

        Player player = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(1, player.moduleCounts().get(ModuleType.RESEARCH_AND_DEVELOPMENT));
        Frame.BuildFrame frame = assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        assertTrue(frame.modulePurchased());
    }

    /** {@code RuleId.CORE_BG_060}/{@code RuleId.UNIT_BG_070}: removes the unit from {@code GameState.units()}; nothing else changes. */
    @Test
    void unitDestroyedRemovesTheUnit() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);

        GameState next = Applier.apply(state, new Event.UnitDestroyed(GameStateFixtures.KERRIGAN, zergling, givenUp(false)));

        assertFalse(next.units().containsKey(zergling));
        assertEquals(state.flow(), next.flow(), "destruction is not tied to any order or frame");
    }

    /** {@code RuleId.CORE_BG_060}/{@code RuleId.UNIT_BG_070}: removes the base from {@code GameState.bases()}. */
    @Test
    void baseDestroyedRemovesTheBase() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        BaseId kerriganBase = new BaseId(GameStateFixtures.KERRIGAN, 0);

        GameState next = Applier.apply(state, new Event.BaseDestroyed(GameStateFixtures.KERRIGAN, kerriganBase));

        assertFalse(next.bases().containsKey(kerriganBase));
    }

    /**
     * {@code RuleId.WIN_BG_090}: sets {@code Player.eliminated} true — a mechanical install, proven
     * independently of whether {@code decide} would ever legally produce this event (it does; see
     * {@code engine.reduce.decider.DeciderEliminationTest}). Nothing else about the player changes.
     */
    @Test
    void playerEliminatedSetsTheEliminatedFlag() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();

        GameState next = Applier.apply(state, new Event.PlayerEliminated(GameStateFixtures.KERRIGAN));

        assertTrue(next.players().get(GameStateFixtures.KERRIGAN).eliminated());
        assertFalse(next.players().get(GameStateFixtures.RAYNOR).eliminated(), "only the named player is flagged");
        Player before = state.players().get(GameStateFixtures.KERRIGAN);
        Player after = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(before.conquestPoints(), after.conquestPoints());
        assertEquals(before.workerPool(), after.workerPool());
        assertEquals(before.hand(), after.hand());
    }

    /** {@code RuleId.CORE_BG_060}/{@code RuleId.UNIT_BG_070}: removes the transport from {@code GameState.transports()}. */
    @Test
    void transportDestroyedRemovesTheTransport() {
        RouteId route = new RouteId(0);
        TransportId transportId = new TransportId(GameStateFixtures.KERRIGAN, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.empty()))
                .transport(transportId, route)
                .build();

        GameState next = Applier.apply(state, new Event.TransportDestroyed(GameStateFixtures.KERRIGAN, transportId));

        assertFalse(next.transports().containsKey(transportId));
    }

    /**
     * {@code RuleId.REGR_BG_010}: replaces the top of the flow stack with a fresh {@code
     * Frame.RegroupingFrame} at its first step — mirrors {@code executionPhaseBeganReplacesTheTopFrameWithAnExecutionFrame}.
     */
    @Test
    void regroupingPhaseBeganReplacesTheTopFrameWithARegroupingFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();

        GameState next = Applier.apply(state, new Event.RegroupingPhaseBegan());

        assertEquals(1, next.flow().stack().size());
        Frame.RegroupingFrame regroupingFrame =
                assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(0));
        assertEquals(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, regroupingFrame.step());
    }

    /** {@code RuleId.REGR_BG_010}: replaces the open frame's {@code step}, mirrors {@code buildStepAdvancedReplacesTheFramesStep}. */
    @Test
    void regroupingStepAdvancedReplacesTheFramesStep() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();

        GameState next = Applier.apply(state, new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS));

        assertEquals(1, next.flow().stack().size());
        Frame.RegroupingFrame regroupingFrame =
                assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(0));
        assertEquals(RegroupingStep.LOSE_RESOURCE_CARDS, regroupingFrame.step());
    }

    /**
     * {@code RuleId.REGR_BG_040}/{@code RuleId.REGR_BG_060}: sets the card's owner back to empty
     * and discards the owner's workers that were working it — {@code available} stays exactly
     * where it was despite the two working workers vanishing, proving they're destroyed
     * ({@code REGR-BG-060}), not returned to the pool (contrast {@link
     * #workersRetrievedMovesUnavailableAndWorkingIntoAvailable}, which does return them).
     */
    @Test
    void resourceCardLostClearsOwnershipAndDestroysWorkersWorkingIt() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();
        ResourceCardId.AreaResourceCardId charResource = new ResourceCardId.AreaResourceCardId(GameStateFixtures.PRIDEWATER, 0);

        GameState next = Applier.apply(state, new Event.ResourceCardLost(GameStateFixtures.KERRIGAN, charResource));

        assertEquals(Optional.empty(), next.resourceCards().get(charResource).owner());
        WorkerPool pool = next.players().get(GameStateFixtures.KERRIGAN).workerPool();
        assertFalse(pool.working().containsKey(charResource));
        assertEquals(3, pool.available(), "the two lost working workers are destroyed, not returned");
        assertEquals(1, pool.unavailable());
    }

    /** {@code RuleId.REGR_BG_070}/{@code RuleId.REGR_BG_080}: creates or reassigns the card's owner to the gaining player. */
    @Test
    void resourceCardGainedSetsTheCardsOwner() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();
        ResourceCardId.AreaResourceCardId newCard = new ResourceCardId.AreaResourceCardId(GameStateFixtures.PRIDEWATER, 1);

        GameState next = Applier.apply(state, new Event.ResourceCardGained(GameStateFixtures.RAYNOR, newCard));

        assertEquals(Optional.of(GameStateFixtures.RAYNOR), next.resourceCards().get(newCard).owner());
    }

    /**
     * {@code RuleId.REGR_BG_090}: a gained card's partially-depleted-side fact is never carried by
     * this event or written by its fold — it's already {@code Planet.depletion}, read directly
     * wherever a card's yield matters. Proven here by gaining a card for an already-partially-
     * depleted area and observing {@code Planet.depletion} is untouched by the fold.
     */
    @Test
    void resourceCardGainedNeverTouchesPlanetDepletion() {
        ResourceCardId.AreaResourceCardId depletedCard = new ResourceCardId.AreaResourceCardId(GameStateFixtures.PRIDEWATER, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.RegroupingFrame(RegroupingStep.GAIN_RESOURCE_CARDS))
                .planet(GameStateFixtures.PRIDEWATER, 1)
                .depleteArea(GameStateFixtures.PRIDEWATER, 0, Depletion.PARTIALLY_DEPLETED)
                .build();

        GameState next = Applier.apply(state, new Event.ResourceCardGained(GameStateFixtures.KERRIGAN, depletedCard));

        assertEquals(Depletion.PARTIALLY_DEPLETED, next.planets().get(GameStateFixtures.PRIDEWATER).depletion().get(0));
    }

    /**
     * {@code RuleId.REGR_BG_100}: moves both {@code unavailable} and every {@code working} count
     * into {@code available}, clearing both — contrast {@link
     * #resourceCardLostClearsOwnershipAndDestroysWorkersWorkingIt}, where working workers vanish
     * instead of returning.
     */
    @Test
    void workersRetrievedMovesUnavailableAndWorkingIntoAvailable() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();

        GameState next = Applier.apply(state, new Event.WorkersRetrieved(GameStateFixtures.KERRIGAN));

        WorkerPool pool = next.players().get(GameStateFixtures.KERRIGAN).workerPool();
        assertEquals(6, pool.available(), "3 already available + 1 unavailable + 2 working");
        assertEquals(0, pool.unavailable());
        assertTrue(pool.working().isEmpty());
    }

    /** {@code RuleId.REGR_BW_105} (Brood War): clears {@code Player.specialOrderPool} to empty. */
    @Test
    void specialOrdersRetrievedFromPoolClearsThePlayersPool() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();
        Player kerrigan = state.players().get(GameStateFixtures.KERRIGAN);
        Player withPool = new Player(
                kerrigan.id(), kerrigan.faction(), kerrigan.conquestPoints(), kerrigan.workerPool(),
                kerrigan.buildingLevels(), kerrigan.moduleCounts(), kerrigan.combatCardDrawPile(), kerrigan.hand(),
                kerrigan.discardPile(), kerrigan.technologyDeck(), kerrigan.playAreaTechnologies(),
                kerrigan.eliminated(), kerrigan.resourceTokens(), kerrigan.chosenLeadershipCards(),
                kerrigan.leadershipCardsInPlayArea(), HashTreePMap.<OrderType, Integer>empty().plus(OrderType.BUILD, 2));
        state = Applier.withPlayers(state, state.players().plus(GameStateFixtures.KERRIGAN, withPool));

        GameState next = Applier.apply(state, new Event.SpecialOrdersRetrievedFromPool(GameStateFixtures.KERRIGAN));

        assertTrue(next.players().get(GameStateFixtures.KERRIGAN).specialOrderPool().isEmpty());
    }

    /** {@code RuleId.REGR_BG_110}: adds onto, rather than replaces, the player's running conquest-point total. */
    @Test
    void conquestPointsGainedAccumulatesOntoThePlayersRunningTotal() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();

        GameState once = Applier.apply(state, new Event.ConquestPointsGained(GameStateFixtures.KERRIGAN, 3));
        GameState twice = Applier.apply(once, new Event.ConquestPointsGained(GameStateFixtures.KERRIGAN, 2));

        assertEquals(3, once.players().get(GameStateFixtures.KERRIGAN).conquestPoints());
        assertEquals(5, twice.players().get(GameStateFixtures.KERRIGAN).conquestPoints());
    }

    /**
     * {@code RuleId.WIN_BG_010}: installs {@code Frame.GameOverFrame} as the flow stack's sole
     * remaining frame, replacing whatever was open (here, {@code Frame.RegroupingFrame}).
     */
    @Test
    void gameEndedInstallsGameOverFrameAsTheStacksSoleFrame() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();

        VictoryResolution resolution = GameStateFixtures.victoryResolution(VictoryKind.NORMAL);

        GameState next = Applier.apply(state, new Event.GameEnded(
                resolution, HashTreePSet.singleton(GameStateFixtures.KERRIGAN)));

        assertEquals(1, next.flow().stack().size());
        Frame.GameOverFrame gameOverFrame = assertInstanceOf(Frame.GameOverFrame.class, next.flow().stack().get(0));
        // The whole resolution is copied across untouched — apply installs, it never re-derives.
        assertEquals(resolution, gameOverFrame.resolution());
        assertEquals(HashTreePSet.singleton(GameStateFixtures.KERRIGAN), gameOverFrame.winners());
    }

    /**
     * {@code RuleId.REGR_BG_140}: moves every named card from {@code DrawnUnread(player)} to
     * {@code Revealed(player)} — {@code twoPlayerRegroupingPhase} seeds Kerrigan with exactly one
     * {@code DrawnUnread} card (index 2).
     */
    @Test
    void eventCardsRevealedToOwnerMovesTheNamedCardsFromDrawnUnreadToRevealed() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();

        GameState next = Applier.apply(state, new Event.EventCardsRevealedToOwner(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new EventCardId(2))));

        assertEquals(
                new EventCard(new EventCardId(2), new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN)),
                next.eventCards().get(new EventCardId(2)));
    }

    @Test
    void applyingEventCardsRevealedToOwnerNeverMutatesTheInputState() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();
        var originalEventCards = state.eventCards();

        Applier.apply(state, new Event.EventCardsRevealedToOwner(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new EventCardId(2))));

        assertEquals(originalEventCards, state.eventCards());
    }

    /**
     * {@code RuleId.REGR_BG_150}/{@code RuleId.REGR_BG_170}: installs {@code event.resultLocation()}
     * verbatim, whichever of the three shapes {@code decide} already classified.
     */
    @Test
    void eventCardExecutedInstallsWhicheverResultLocationTheEventCarries() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();
        EventCardId card = new EventCardId(2);

        GameState discarded = Applier.apply(state, new Event.EventCardExecuted(
                GameStateFixtures.KERRIGAN, card, new EventCardLocation.Discarded()));
        GameState keptInPlayArea = Applier.apply(state, new Event.EventCardExecuted(
                GameStateFixtures.KERRIGAN, card, new EventCardLocation.InPlayArea(GameStateFixtures.KERRIGAN)));
        GameState commonPlayArea = Applier.apply(state, new Event.EventCardExecuted(
                GameStateFixtures.KERRIGAN, card, new EventCardLocation.InCommonPlayArea()));

        assertEquals(new EventCardLocation.Discarded(), discarded.eventCards().get(card).location());
        assertEquals(
                new EventCardLocation.InPlayArea(GameStateFixtures.KERRIGAN),
                keptInPlayArea.eventCards().get(card).location());
        assertEquals(new EventCardLocation.InCommonPlayArea(), commonPlayArea.eventCards().get(card).location());
    }

    @Test
    void applyingEventCardExecutedNeverMutatesTheInputState() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();
        var originalEventCards = state.eventCards();

        Applier.apply(state, new Event.EventCardExecuted(
                GameStateFixtures.KERRIGAN, new EventCardId(2), new EventCardLocation.Discarded()));

        assertEquals(originalEventCards, state.eventCards());
    }

    /** {@code RuleId.REGR_BG_145} (M11.2): moves {@code event.superseded()} to {@code Discarded}. */
    @Test
    void strategyCardSupersededMovesTheOlderCardToDiscarded() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();
        EventCardId superseded = new EventCardId(2);

        GameState next = Applier.apply(state, new Event.StrategyCardSuperseded(GameStateFixtures.KERRIGAN, superseded));

        assertEquals(new EventCardLocation.Discarded(), next.eventCards().get(superseded).location());
    }

    /**
     * (M11.2, Industrial Strategy) Folds the payment through {@code ResourcePaymentApplier}
     * verbatim: both permanent resources move from {@code available} into {@code working}.
     */
    @Test
    void industrialStrategyUsedFoldsThePaymentThroughTheSharedResourcePaymentPrimitive() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();
        Map<ResourceCardId, CardPayment> payment = Map.of(
                new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 0),
                new CardPayment(1, LegalPaymentOutcome.NORMAL),
                new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 1),
                new CardPayment(1, LegalPaymentOutcome.NORMAL));
        WorkerPool before = state.players().get(GameStateFixtures.KERRIGAN).workerPool();

        GameState next = Applier.apply(
                state, new Event.IndustrialStrategyUsed(GameStateFixtures.KERRIGAN, new EventCardId(2), payment, Map.of()));

        WorkerPool after = next.players().get(GameStateFixtures.KERRIGAN).workerPool();
        assertEquals(before.available() - 2, after.available());
        assertEquals(1, (int) after.working().get(new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 0)));
        assertEquals(1, (int) after.working().get(new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 1)));
    }

    /** (M11.2, Specialized Strategy) Moves each named card from wherever it sits (discard or draw pile) into hand. */
    @Test
    void combatCardsRecoveredByStrategyMovesCardsFromDiscardAndDeckIntoHand() {
        CardId fromDiscard = new CardId(501);
        CardId fromDeck = new CardId(502);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(new Player(
                        GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                        new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                        TreePVector.singleton(fromDeck), HashTreePSet.empty(), HashTreePSet.singleton(fromDiscard),
                        HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS))
                .build();

        GameState next = Applier.apply(state, new Event.CombatCardsRecoveredByStrategy(
                GameStateFixtures.KERRIGAN, new EventCardId(2), HashTreePSet.from(List.of(fromDiscard, fromDeck))));

        Player updated = next.players().get(GameStateFixtures.KERRIGAN);
        assertTrue(updated.hand().contains(fromDiscard));
        assertTrue(updated.hand().contains(fromDeck));
        assertTrue(updated.discardPile().isEmpty());
        assertTrue(updated.combatCardDrawPile().isEmpty());
    }

    /** (M11.2) Removes the named player from the open {@code pendingStrategyChoices} roster only. */
    @Test
    void strategyChoiceResolvedRemovesThePlayerFromThePendingRoster() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(),
                        HashTreePSet.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR))))
                .build();

        GameState next = Applier.apply(state, new Event.StrategyChoiceResolved(GameStateFixtures.KERRIGAN));

        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) next.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(GameStateFixtures.RAYNOR), frame.pendingStrategyChoices());
    }

    /** {@code RuleId.REGR_BG_140}'s second half: moves every named card to {@code Discarded}. */
    @Test
    void eventCardsDiscardedUnexecutedMovesEveryNamedCardToDiscarded() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();

        GameState next = Applier.apply(state, new Event.EventCardsDiscardedUnexecuted(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new EventCardId(2))));

        assertEquals(new EventCardLocation.Discarded(), next.eventCards().get(new EventCardId(2)).location());
    }

    @Test
    void applyingEventCardsDiscardedUnexecutedNeverMutatesTheInputState() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();
        var originalEventCards = state.eventCards();

        Applier.apply(state, new Event.EventCardsDiscardedUnexecuted(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new EventCardId(2))));

        assertEquals(originalEventCards, state.eventCards());
    }

    private static GameState twoPlayerAtDiscardCombatCardsStep() {
        return new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(new Player(
                        GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                        new WorkerPool(0, 0, HashTreePMap.empty()),
                        HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                        HashTreePSet.from(java.util.List.of(new CardId(1), new CardId(2))),
                        HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.singleton(GameStateFixtures.KERRIGAN)))
                .build();
    }

    /** {@code RuleId.REGR_BG_180}: adds the named player to the open frame's {@code owesDiscard} roster. */
    @Test
    void handLimitExceededAddsThePlayerToTheOwesDiscardRoster() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();

        GameState next = Applier.apply(state, new Event.HandLimitExceeded(GameStateFixtures.RAYNOR));

        Frame.RegroupingFrame frame = assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(0));
        assertTrue(frame.owesDiscard().contains(GameStateFixtures.RAYNOR));
    }

    /** {@code RuleId.REGR_BG_180}: moves the named cards from hand to the discard pile. */
    @Test
    void combatCardsDiscardedMovesCardsFromHandToDiscardPile() {
        GameState state = twoPlayerAtDiscardCombatCardsStep();

        GameState next = Applier.apply(state, new Event.CombatCardsDiscarded(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new CardId(1))));

        Player kerrigan = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(HashTreePSet.singleton(new CardId(2)), kerrigan.hand());
        assertEquals(HashTreePSet.singleton(new CardId(1)), kerrigan.discardPile());
    }

    @Test
    void applyingCombatCardsDiscardedNeverMutatesTheInputState() {
        GameState state = twoPlayerAtDiscardCombatCardsStep();
        var originalPlayers = state.players();

        Applier.apply(state, new Event.CombatCardsDiscarded(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new CardId(1))));

        assertEquals(originalPlayers, state.players());
    }

    /** {@code RuleId.REGR_BG_180}: removes the named player from the open frame's {@code owesDiscard} roster. */
    @Test
    void handLimitSatisfiedRemovesThePlayerFromTheOwesDiscardRoster() {
        GameState state = twoPlayerAtDiscardCombatCardsStep();

        GameState next = Applier.apply(state, new Event.HandLimitSatisfied(GameStateFixtures.KERRIGAN));

        Frame.RegroupingFrame frame = assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(0));
        assertTrue(frame.owesDiscard().isEmpty());
    }

    /** {@code RuleId.REGR_BG_190}: installs {@code event.next()} onto {@code Flow.firstPlayer}. */
    @Test
    void firstPlayerPassedInstallsNextOntoFlow() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase(); // firstPlayer: Kerrigan

        GameState next = Applier.apply(state, new Event.FirstPlayerPassed(GameStateFixtures.RAYNOR));

        assertEquals(GameStateFixtures.RAYNOR, next.flow().firstPlayer());
    }

    /**
     * {@code RuleId.PLAN_BG_010}/{@code RuleId.RND_BG_020}: replaces the closing {@code
     * Frame.RegroupingFrame} with a fresh {@code Frame.PlanningFrame(event.pending())}, installed
     * verbatim.
     */
    @Test
    void planningPhaseBeganReplacesTheClosingRegroupingFrameWithAFreshPlanningFrame() {
        GameState state = GameStateFixtures.twoPlayerRegroupingPhase();
        var pending = TreePVector.from(java.util.List.of(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN));

        GameState next = Applier.apply(state, new Event.PlanningPhaseBegan(2, GameStateFixtures.RAYNOR, pending));

        assertEquals(1, next.flow().stack().size());
        Frame.PlanningFrame frame = assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(0));
        assertEquals(pending, frame.pending());
    }

    /** {@code SET-BG-*}/{@code GAL-BG-*}: replaces the open frame's {@code step}, mirrors {@code regroupingStepAdvancedReplacesTheFramesStep}. */
    @Test
    void setupStepAdvancedReplacesTheFramesStep() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(SetupStep.DETERMINE_FIRST_PLAYER))
                .build();

        GameState next = Applier.apply(state, new Event.SetupStepAdvanced(SetupStep.CHOOSE_FACTIONS));

        assertEquals(1, next.flow().stack().size());
        Frame.SetupFrame setupFrame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertEquals(SetupStep.CHOOSE_FACTIONS, setupFrame.step());
    }

    /**
     * {@code RuleId.SET_BG_010}: installs {@code event.player()} onto {@code Flow.firstPlayer},
     * leaving {@code round}/{@code turnOrder}/{@code stack} untouched — {@code Applier.apply}'s own
     * generic {@code rngAfter} wrapper (docs/architecture.md §3.1) installs {@code event.rng()}
     * onto {@code GameState.rng} without any {@code SetupApplier} code of its own.
     */
    @Test
    void firstPlayerDeterminedInstallsFlowFirstPlayerAndTheAdvancedRng() {
        GameState state = new GameStateBuilder()
                .round(1)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(SetupStep.DETERMINE_FIRST_PLAYER))
                .seed(7L)
                .build();
        Rng advanced = new Rng(7L, 12345L);

        GameState next = Applier.apply(state, new Event.FirstPlayerDetermined(GameStateFixtures.RAYNOR, advanced));

        assertEquals(GameStateFixtures.RAYNOR, next.flow().firstPlayer());
        assertEquals(1, next.flow().round());
        assertEquals(state.flow().turnOrder(), next.flow().turnOrder());
        assertEquals(state.flow().stack(), next.flow().stack());
        assertEquals(advanced, next.rng());
    }

    /**
     * {@code RuleId.SET_BG_020}/{@code RuleId.BLG_BG_060}: creates {@code event.player()}'s {@code
     * Player} entity for the first time, with {@code event.faction()} and the starting level-1
     * building already installed on {@code BuildingType.FIRST} — every other field starts at its
     * zero/empty value.
     */
    @Test
    void factionChosenCreatesTheNewPlayerEntityWithTheStartingBuilding() {
        PlayerId newPlayer = new PlayerId("player1");
        GameState state = new GameStateBuilder()
                .firstPlayer(newPlayer)
                .turnOrder(newPlayer)
                .stack(new Frame.SetupFrame(SetupStep.CHOOSE_FACTIONS))
                .build();

        GameState next = Applier.apply(state, new Event.FactionChosen(newPlayer, Faction.KERRIGAN));

        Player player = next.players().get(newPlayer);
        assertEquals(Faction.KERRIGAN, player.faction());
        assertEquals(0, player.conquestPoints());
        assertEquals(new WorkerPool(0, 0, HashTreePMap.empty()), player.workerPool());
        assertEquals(1, player.buildingLevels().get(BuildingType.FIRST));
        assertTrue(player.moduleCounts().isEmpty());
        assertTrue(player.combatCardDrawPile().isEmpty());
        assertTrue(player.hand().isEmpty());
        assertFalse(player.eliminated());
    }

    /**
     * {@code RuleId.SET_BG_050}/{@code RuleId.SET_BG_060}/{@code RuleId.SET_BG_070}: installs
     * {@code event.deckOrder()} verbatim onto {@code GameState.eventDeck} — no {@code EventCard}
     * entry is created for any of its cards.
     */
    @Test
    void eventDeckAssembledInstallsTheDeckOrderWithNoEventCardEntries() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(SetupStep.ASSEMBLE_EVENT_DECK))
                .build();
        var deckOrder = TreePVector.from(java.util.List.of(new EventCardId(10), new EventCardId(11)));

        GameState next = Applier.apply(state, new Event.EventDeckAssembled(deckOrder, state.rng()));

        assertEquals(deckOrder, next.eventDeck());
        assertTrue(next.eventCards().isEmpty());
    }

    /**
     * {@code RuleId.GAL_BG_010}: creates one {@code Planet} per drawn planet, {@code inPlayerHand}
     * set to its owner and {@code depletion} sized to {@code event.areaCounts()} — {@code Applier}
     * has no {@code Catalog} of its own, so this fact must ride on the event.
     */
    @Test
    void planetsDrawnCreatesOnePlanetPerDrawnPlanetSizedToItsAreaCount() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(SetupStep.DRAW_PLANETS))
                .build();
        Map<PlayerId, PVector<PlanetDefId>> hands = Map.of(
                GameStateFixtures.KERRIGAN,
                TreePVector.from(java.util.List.of(CatalogFixtures.PRIDEWATER, CatalogFixtures.TARSONIS)),
                GameStateFixtures.RAYNOR,
                TreePVector.from(java.util.List.of(CatalogFixtures.HALCYON, CatalogFixtures.BRAKEN)));
        Map<PlanetDefId, Integer> areaCounts = Map.of(
                CatalogFixtures.PRIDEWATER, 3, CatalogFixtures.TARSONIS, 3,
                CatalogFixtures.HALCYON, 3, CatalogFixtures.BRAKEN, 3);

        GameState next = Applier.apply(state, new Event.PlanetsDrawn(hands, areaCounts, state.rng()));

        assertEquals(4, next.planets().size());
        Planet pridewater = next.planets().get(new PlanetId(CatalogFixtures.PRIDEWATER.name()));
        assertEquals(Optional.of(GameStateFixtures.KERRIGAN), pridewater.inPlayerHand());
        assertEquals(3, pridewater.depletion().size());
        for (Depletion depletion : pridewater.depletion()) {
            assertEquals(Depletion.NONE, depletion);
        }
        Planet halcyon = next.planets().get(new PlanetId(CatalogFixtures.HALCYON.name()));
        assertEquals(Optional.of(GameStateFixtures.RAYNOR), halcyon.inPlayerHand());
    }

    // -- M6.5: PlanetPlaced / NavigationRouteCreated / BaseDecisionPending / BasePlaced / BasePlacementDeclined --

    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");
    private static final PlanetId TORUS = new PlanetId("torus");

    /** {@code RuleId.GAL_BG_030}/{@code 040}/{@code 070}: clears {@code Planet.inPlayerHand} back to empty. */
    @Test
    void planetPlacedClearsInPlayerHand() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planetInHand(ABADDON, 2, GameStateFixtures.KERRIGAN)
                .build();

        GameState next = Applier.apply(state, new Event.PlanetPlaced(GameStateFixtures.KERRIGAN, ABADDON));

        assertEquals(Optional.empty(), next.planets().get(ABADDON).inPlayerHand());
    }

    /** {@code RuleId.GAL_BG_050}/{@code 060}: installs a fresh {@code NavigationRoute.NormalRoute}. */
    @Test
    void navigationRouteCreatedInstallsANormalRoute() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .build();
        RouteEndpoint a = new RouteEndpoint(ABADDON, Side.NORTH);
        RouteEndpoint b = new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH);

        GameState next = Applier.apply(state, new Event.NavigationRouteCreated(new RouteId(0), a, b));

        assertEquals(new NavigationRoute.NormalRoute(new RouteId(0), a, b), next.routes().get(new RouteId(0)));
    }

    /** {@code RuleId.GAL_BG_030}/{@code 040}/{@code 080}: installs {@code Frame.PendingBaseDecision}. */
    @Test
    void baseDecisionPendingInstallsThePendingDecisionOntoTheOpenSetupFrame() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2)
                .build();

        GameState next = Applier.apply(state, new Event.BaseDecisionPending(GameStateFixtures.KERRIGAN, ABADDON));

        Frame.SetupFrame frame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertEquals(
                Optional.of(new Frame.PendingBaseDecision(GameStateFixtures.KERRIGAN, ABADDON)),
                frame.pendingBaseDecision());
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code 040}/{@code 080}/{@code 130}: installs the new {@code Base},
     * claims every listed Resource card (creating the entry non-depleted if none existed yet),
     * and clears {@code Frame.SetupFrame.pendingBaseDecision}.
     */
    @Test
    void basePlacedInstallsTheBaseClaimsResourceCardsAndClearsThePendingDecision() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        Optional.of(new Frame.PendingBaseDecision(GameStateFixtures.KERRIGAN, ABADDON))))
                .planet(ABADDON, 2)
                .build();
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(ABADDON, 0);
        BaseId baseId = new BaseId(GameStateFixtures.KERRIGAN, 0);

        GameState next = Applier.apply(state, new Event.BasePlaced(
                GameStateFixtures.KERRIGAN, baseId, ABADDON, 0, HashTreePSet.singleton(card)));

        assertEquals(new Base(baseId, ABADDON, 0), next.bases().get(baseId));
        assertEquals(
                new ResourceCard(card, Optional.of(GameStateFixtures.KERRIGAN)), next.resourceCards().get(card));
        Frame.SetupFrame frame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertTrue(frame.pendingBaseDecision().isEmpty());
    }

    /** {@code RuleId.GAL_BG_030}/{@code 040}: clears {@code Frame.SetupFrame.pendingBaseDecision}, nothing else changes. */
    @Test
    void basePlacementDeclinedOnlyClearsThePendingDecision() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        Optional.of(new Frame.PendingBaseDecision(GameStateFixtures.KERRIGAN, ABADDON))))
                .planet(ABADDON, 2)
                .build();

        GameState next = Applier.apply(state, new Event.BasePlacementDeclined(GameStateFixtures.KERRIGAN, ABADDON));

        Frame.SetupFrame frame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertTrue(frame.pendingBaseDecision().isEmpty());
        assertTrue(next.bases().isEmpty());
    }

    // -- M6.6: ZAxisRoutePlacementBegan / ZAxisRouteCreated / ZAxisRouteUnplaceable --

    /** {@code RuleId.GAL_BG_090}/{@code 100}: installs {@code event.pending()} onto the open {@code Frame.SetupFrame}. */
    @Test
    void zAxisRoutePlacementBeganInstallsThePendingQueue() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_Z_AXIS_ROUTES))
                .build();
        PVector<PlayerId> pending = TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR));

        GameState next = Applier.apply(state, new Event.ZAxisRoutePlacementBegan(pending));

        Frame.SetupFrame frame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertEquals(pending, frame.pendingZAxisRoutePlacement());
    }

    /**
     * {@code RuleId.GAL_BG_100}/{@code 110}: installs a fresh {@code NavigationRoute.ZAxisRoute}
     * and removes the acting player from the head of the pending queue.
     */
    @Test
    void zAxisRouteCreatedInstallsAZAxisRouteAndPopsThePendingQueue() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR))))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .build();
        RouteEndpoint majorEnd = new RouteEndpoint(ABADDON, Side.EAST);
        RouteEndpoint minorEnd = new RouteEndpoint(ANTIGA_PRIME, Side.NORTH);

        GameState next = Applier.apply(state, new Event.ZAxisRouteCreated(
                new RouteId(0), majorEnd, minorEnd, GameStateFixtures.KERRIGAN));

        assertEquals(
                new NavigationRoute.ZAxisRoute(new RouteId(0), majorEnd, minorEnd), next.routes().get(new RouteId(0)));
        Frame.SetupFrame frame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertEquals(List.of(GameStateFixtures.RAYNOR), frame.pendingZAxisRoutePlacement());
    }

    /** {@code RuleId.GAL_BG_120}: removes the acting player from the pending queue; nothing else changes. */
    @Test
    void zAxisRouteUnplaceableOnlyPopsThePendingQueue() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR))))
                .build();

        GameState next = Applier.apply(state, new Event.ZAxisRouteUnplaceable(GameStateFixtures.KERRIGAN));

        Frame.SetupFrame frame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertEquals(List.of(GameStateFixtures.RAYNOR), frame.pendingZAxisRoutePlacement());
        assertTrue(next.routes().isEmpty());
    }

    /**
     * {@code RuleId.GAL_BG_100}: {@code SetupStepAdvanced} must not silently wipe a {@code
     * pendingZAxisRoutePlacement} already installed by an earlier event in the same command's
     * result (the content-event-leads, step-advance-trails ordering {@code
     * SetupDecider#maybeAdvancePastRound} relies on).
     */
    @Test
    void setupStepAdvancedPreservesAnAlreadyInstalledPendingZAxisQueue() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_2))
                .build();
        PVector<PlayerId> pending = TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR));

        GameState next = Applier.applyAll(state, List.of(
                new Event.ZAxisRoutePlacementBegan(pending),
                new Event.SetupStepAdvanced(SetupStep.PLACE_Z_AXIS_ROUTES)));

        Frame.SetupFrame frame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertEquals(SetupStep.PLACE_Z_AXIS_ROUTES, frame.step());
        assertEquals(pending, frame.pendingZAxisRoutePlacement());
    }

    // -- M6.7: StartingForcesPlaced --

    /**
     * {@code RuleId.GAL_BG_140}/{@code RuleId.GAL_BG_150}/{@code RuleId.GAL_BG_160}: installs every
     * unit named in {@code event.unitAreas()}, the new transport, and adds {@code
     * event.workersGranted()} onto the player's {@code WorkerPool.available} — leaving {@code
     * unavailable}/{@code working} untouched.
     */
    @Test
    void startingForcesPlacedInstallsUnitsTransportAndWorkers() {
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, Faction.KERRIGAN, 0,
                new WorkerPool(0, 2, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(kerrigan)
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), ABADDON, 0)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();
        UnitId zergling0 = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId zergling1 = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);
        TransportId transport = new TransportId(GameStateFixtures.KERRIGAN, 0);

        GameState next = Applier.apply(state, new Event.StartingForcesPlaced(
                GameStateFixtures.KERRIGAN, ABADDON,
                Map.of(zergling0, 0, zergling1, 1),
                Map.of(transport, new RouteId(0)), 5));

        assertEquals(new Unit(zergling0, ABADDON, 0), next.units().get(zergling0));
        assertEquals(new Unit(zergling1, ABADDON, 1), next.units().get(zergling1));
        assertEquals(new Transport(transport, new RouteId(0)), next.transports().get(transport));
        WorkerPool pool = next.players().get(GameStateFixtures.KERRIGAN).workerPool();
        assertEquals(5, pool.available());
        assertEquals(2, pool.unavailable());
        assertTrue(pool.working().isEmpty());
    }

    // -- M6.8: FactionDecksSplit / StartingHandDrawn --

    private static Player playerWithFaction(PlayerId id, Faction faction) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * {@code RuleId.SET_BG_090}: installs {@code event.technologyDeck()}/{@code
     * event.combatCardDrawPile()} verbatim onto the player's matching fields, leaving {@code
     * hand}/{@code discardPile}/{@code playAreaTechnologies} untouched.
     */
    @Test
    void factionDecksSplitInstallsTechnologyDeckAndCombatDrawPile() {
        Player kerrigan = playerWithFaction(GameStateFixtures.KERRIGAN, Faction.KERRIGAN);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN)
                .stack(new Frame.SetupFrame(SetupStep.SPLIT_DECKS))
                .player(kerrigan)
                .build();
        CardId tech = new CardId(100);
        CardId combat1 = new CardId(101);
        CardId combat2 = new CardId(102);

        GameState next = Applier.apply(state, new Event.FactionDecksSplit(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(tech), TreePVector.from(List.of(combat1, combat2))));

        Player updated = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(HashTreePSet.singleton(tech), updated.technologyDeck());
        assertEquals(TreePVector.from(List.of(combat1, combat2)), updated.combatCardDrawPile());
        assertTrue(updated.hand().isEmpty());
        assertTrue(updated.discardPile().isEmpty());
    }

    /**
     * {@code RuleId.SET_BG_100}: installs {@code event.hand()}/{@code event.combatCardDrawPile()}
     * (the shuffled remainder), leaving {@code technologyDeck} untouched, and {@code
     * event.rngAfter()} advances {@code GameState.rng()}.
     */
    @Test
    void startingHandDrawnInstallsHandAndRemainderAndAdvancesRng() {
        CardId tech = new CardId(200);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, Faction.KERRIGAN, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(new CardId(201), new CardId(202), new CardId(203))),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.singleton(tech), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN)
                .stack(new Frame.SetupFrame(SetupStep.DRAW_STARTING_HANDS))
                .player(kerrigan)
                .seed(9L)
                .build();
        CardId hand1 = new CardId(201);
        CardId remainder1 = new CardId(202);
        Rng advancedRng = Rng.seeded(42L);

        GameState next = Applier.apply(state, new Event.StartingHandDrawn(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(hand1), TreePVector.from(List.of(remainder1)),
                advancedRng));

        Player updated = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(HashTreePSet.singleton(hand1), updated.hand());
        assertEquals(TreePVector.from(List.of(remainder1)), updated.combatCardDrawPile());
        assertEquals(HashTreePSet.singleton(tech), updated.technologyDeck());
        assertEquals(advancedRng, next.rng());
    }
}
