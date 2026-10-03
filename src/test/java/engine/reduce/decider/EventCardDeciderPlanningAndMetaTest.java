package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CatalogFixtures;
import engine.catalog.Catalog;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.EventCardTurnQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BuildingType;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * M11.6 (Planning-phase, meta/cross-player/recursive cards): {@code Decider.decide} tests for
 * Preemptive Action/Unexpected Action (the new {@code Frame.PlanningFrame} phase-open/phase-close
 * rosters), Double Time (the new pre-order-execution trigger), Saboteur/Informant (cross-player
 * commands), Accelerated Progress/The End Draws Near (recursion through {@code
 * EventCardDecider#resolveCard}, Finding 6), and Stalling Tactic (the Event-deck reshuffle-back) —
 * mirrors {@code EventCardDeciderPurchaseTest}'s house style: real catalog Event-card data, found
 * by printed name.
 */
class EventCardDeciderPlanningAndMetaTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final PlanetId PRIDEWATER = GameStateFixtures.PRIDEWATER;

    private static EventCardId eventCardNamed(String printedName) {
        return eventCardsNamed(printedName).get(0);
    }

    /** Every physical copy of {@code printedName}, in deterministic id order — Accelerated Progress/The End Draws Near need more than one. */
    private static List<EventCardId> eventCardsNamed(String printedName) {
        List<EventCardId> ids = new ArrayList<>();
        for (var entry : CATALOG.eventCards().entrySet()) {
            if (entry.getValue().printedName().equals(printedName)) {
                ids.add(entry.getKey());
            }
        }
        ids.sort(Comparator.comparingInt(EventCardId::index));
        if (ids.isEmpty()) {
            throw new IllegalStateException("no such Event card in the catalog: " + printedName);
        }
        return ids;
    }

    private static Player player(PlayerId id) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static Player playerWithWorking(PlayerId id, int available, Map<engine.state.ResourceCardId.AreaResourceCardId, Integer> working) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(available, 0, HashTreePMap.from(working)),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    // -- Preemptive Action (Planning-phase-open) --

    @Test
    void preemptiveActionPlacesABonusOrderOutsideTheOrdinarySchedule() {
        EventCardId card = eventCardNamed("Preemptive Action");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(card, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(KERRIGAN, RAYNOR)), HashTreePSet.singleton(KERRIGAN)))
                .build();

        DecideOutcome outcome = EventCardDecider.decideUsePreemptiveAction(state, CATALOG,
                new Command.UsePreemptiveAction(KERRIGAN, card, OrderType.BUILD, false, PRIDEWATER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.PreemptiveActionUsed(
                        KERRIGAN, card, new OrderId(KERRIGAN, OrderType.BUILD, false, 0), PRIDEWATER)),
                decided.events());
    }

    @Test
    void preemptiveActionRefusedWhenNotOnTheRoster() {
        EventCardId card = eventCardNamed("Preemptive Action");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(card, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = EventCardDecider.decideUsePreemptiveAction(state, CATALOG,
                new Command.UsePreemptiveAction(KERRIGAN, card, OrderType.BUILD, false, PRIDEWATER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoPlanningPhaseChoiceOwed(RuleId.PLAN_BG_010), refused.rejection());
    }

    @Test
    void preemptiveActionRefusedForTheWrongCard() {
        EventCardId wrongCard = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(wrongCard, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(KERRIGAN, RAYNOR)), HashTreePSet.singleton(KERRIGAN)))
                .build();

        DecideOutcome outcome = EventCardDecider.decideUsePreemptiveAction(state, CATALOG,
                new Command.UsePreemptiveAction(KERRIGAN, wrongCard, OrderType.BUILD, false, PRIDEWATER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongEventCardEffectCommand(wrongCard, RuleId.PLAN_BG_010), refused.rejection());
    }

    @Test
    void ordinaryPlaceOrderIsBlockedWhilePreemptiveActionChoiceIsPending() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(KERRIGAN, RAYNOR)), HashTreePSet.singleton(KERRIGAN)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.PlaceOrder(KERRIGAN, OrderType.BUILD, PRIDEWATER, false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.PreemptiveActionChoicePending(RuleId.PLAN_BG_010), refused.rejection());
    }

    @Test
    void decliningPreemptiveActionOnlyResolvesTheRoster() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(KERRIGAN, RAYNOR)), HashTreePSet.singleton(KERRIGAN)))
                .build();

        DecideOutcome outcome =
                EventCardDecider.decideDeclinePreemptiveAction(state, new Command.DeclinePreemptiveAction(KERRIGAN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.PreemptiveActionDeclined(KERRIGAN)), decided.events());
    }

    // -- Unexpected Action (Planning-phase-close) --

    @Test
    void unexpectedActionPlacesABonusOrderAndOpensExecutionOnceTheRosterEmpties() {
        EventCardId card = eventCardNamed("Unexpected Action");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(card, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.PlanningFrame(TreePVector.empty())
                        .withPendingUnexpectedActionChoices(HashTreePSet.singleton(KERRIGAN)))
                .build();

        DecideOutcome outcome = EventCardDecider.decideUseUnexpectedAction(state, CATALOG,
                new Command.UseUnexpectedAction(KERRIGAN, card, OrderType.BUILD, false, PRIDEWATER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.UnexpectedActionUsed(
                                KERRIGAN, card, new OrderId(KERRIGAN, OrderType.BUILD, false, 0), PRIDEWATER),
                        new Event.ExecutionPhaseBegan(KERRIGAN)),
                decided.events());
    }

    @Test
    void unexpectedActionDoesNotOpenExecutionWhileAnotherPlayerStillOwesAChoice() {
        EventCardId card = eventCardNamed("Unexpected Action");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(card, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.PlanningFrame(TreePVector.empty())
                        .withPendingUnexpectedActionChoices(HashTreePSet.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = EventCardDecider.decideUseUnexpectedAction(state, CATALOG,
                new Command.UseUnexpectedAction(KERRIGAN, card, OrderType.BUILD, false, PRIDEWATER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnexpectedActionUsed(
                        KERRIGAN, card, new OrderId(KERRIGAN, OrderType.BUILD, false, 0), PRIDEWATER)),
                decided.events());
    }

    @Test
    void decliningUnexpectedActionOnlyResolvesTheRoster() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.PlanningFrame(TreePVector.empty())
                        .withPendingUnexpectedActionChoices(HashTreePSet.singleton(KERRIGAN)))
                .build();

        DecideOutcome outcome =
                EventCardDecider.decideDeclineUnexpectedAction(state, CATALOG, new Command.DeclineUnexpectedAction(KERRIGAN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnexpectedActionDeclined(KERRIGAN), new Event.ExecutionPhaseBegan(KERRIGAN)),
                decided.events());
    }

    // -- Double Time (pre-order-execution) --

    @Test
    void doubleTimeRecallsWorkersAndDiscardsTheCard() {
        EventCardId card = eventCardNamed("Double Time");
        OrderId order = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .order(order, PRIDEWATER)
                .eventCard(card, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();

        DecideOutcome outcome =
                EventCardDecider.decideUseDoubleTime(state, CATALOG, new Command.UseDoubleTime(KERRIGAN, order, card));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.DoubleTimeUsed(KERRIGAN, card, order)), decided.events());
    }

    @Test
    void doubleTimeRefusedWhenTheOrderIsNotCurrentlyRevealed() {
        EventCardId card = eventCardNamed("Double Time");
        OrderId order = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .order(order, PRIDEWATER)
                .eventCard(card, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.empty()))
                .build();

        DecideOutcome outcome =
                EventCardDecider.decideUseDoubleTime(state, CATALOG, new Command.UseDoubleTime(KERRIGAN, order, card));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OrderNotRevealed(order, RuleId.EXEC_BG_030), refused.rejection());
    }

    @Test
    void applyingDoubleTimeUsedMovesWorkingWorkersToAvailableAndDiscardsTheCard() {
        EventCardId card = eventCardNamed("Double Time");
        OrderId order = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        var area = new engine.state.ResourceCardId.AreaResourceCardId(PRIDEWATER, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(playerWithWorking(KERRIGAN, 1, Map.of(area, 2)))
                .player(player(RAYNOR))
                .eventCard(card, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();

        GameState next = Applier.apply(state, new Event.DoubleTimeUsed(KERRIGAN, card, order));

        WorkerPool pool = next.players().get(KERRIGAN).workerPool();
        assertEquals(3, pool.available());
        assertTrue(pool.working().isEmpty());
        assertInstanceOf(EventCardLocation.Discarded.class, next.eventCards().get(card).location());
    }

    // -- Saboteur --

    @Test
    void saboteurDiscardsAnOpponentsPlayAreaCard() {
        EventCardId saboteur = eventCardNamed("Saboteur");
        EventCardId target = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(saboteur, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(target, new EventCardLocation.InPlayArea(RAYNOR))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(
                KERRIGAN, saboteur, new EventCardResolution.ChooseOpponentsEventCardChoice(target)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, saboteur, new EventCardLocation.Discarded()),
                        new Event.EventCardDiscardedBySaboteur(KERRIGAN, RAYNOR, target)),
                decided.events());
    }

    @Test
    void saboteurRefusedAgainstOwnPlayAreaCard() {
        EventCardId saboteur = eventCardNamed("Saboteur");
        EventCardId ownCard = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(saboteur, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(ownCard, new EventCardLocation.InPlayArea(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(
                KERRIGAN, saboteur, new EventCardResolution.ChooseOpponentsEventCardChoice(ownCard)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(saboteur, RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void applyingEventCardDiscardedBySaboteurDiscardsTheTarget() {
        EventCardId target = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(target, new EventCardLocation.InPlayArea(RAYNOR))
                .build();

        GameState next = Applier.apply(state, new Event.EventCardDiscardedBySaboteur(KERRIGAN, RAYNOR, target));

        assertInstanceOf(EventCardLocation.Discarded.class, next.eventCards().get(target).location());
    }

    // -- Informant --

    @Test
    void informantStealsAndExecutesAnOpponentsCard() {
        EventCardId informant = eventCardNamed("Informant");
        EventCardId target = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(informant, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(target, new EventCardLocation.InPlayArea(RAYNOR))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(
                KERRIGAN, informant, new EventCardResolution.ChooseOpponentsEventCardChoice(target)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, informant, new EventCardLocation.Discarded()),
                        new Event.EventCardExecuted(KERRIGAN, target, new EventCardLocation.InPlayArea(KERRIGAN))),
                decided.events());
    }

    @Test
    void informantRefusedAgainstOwnPlayAreaCard() {
        EventCardId informant = eventCardNamed("Informant");
        EventCardId ownCard = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(informant, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(ownCard, new EventCardLocation.InPlayArea(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(
                KERRIGAN, informant, new EventCardResolution.ChooseOpponentsEventCardChoice(ownCard)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(informant, RuleId.REGR_BG_140), refused.rejection());
    }

    // -- Accelerated Progress (Finding 6: the reentrant resolveCard helper) --

    @Test
    void acceleratedProgressDrawsAndPausesForAFollowUpResolveCommand() {
        EventCardId acceleratedProgress = eventCardNamed("Accelerated Progress");
        EventCardId drawn = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(acceleratedProgress, new EventCardLocation.Revealed(KERRIGAN))
                .eventDeck(drawn)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(
                state, CATALOG, new Command.PlayEventCard(KERRIGAN, acceleratedProgress));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, acceleratedProgress, new EventCardLocation.Discarded()),
                        new Event.EventCardDrawnForImmediateExecution(KERRIGAN, drawn)),
                decided.events());

        GameState afterDraw = Applier.applyAll(state, decided.events());
        assertEquals(Optional.of(drawn), EventCardTurnQuery.pendingRecursiveResolution(afterDraw, KERRIGAN));
        assertTrue(EventCardTurnQuery.heldRevealedCards(afterDraw, KERRIGAN).isEmpty(),
                "the drawn card sits at DrawnForImmediateExecution, not Revealed — never an ordinary optional card");

        DecideOutcome resolveOutcome = EventCardDecider.decideResolveDrawnEventCard(
                afterDraw, CATALOG, new Command.ResolveDrawnEventCard(KERRIGAN, drawn));
        DecideOutcome.Decided resolveDecided = assertInstanceOf(DecideOutcome.Decided.class, resolveOutcome);
        assertEquals(
                List.of(new Event.EventCardExecuted(KERRIGAN, drawn, new EventCardLocation.InPlayArea(KERRIGAN))),
                resolveDecided.events());
    }

    /**
     * Finding 6's own required nesting proof: the drawn card is itself another Accelerated
     * Progress, which draws a third, ordinary card — proving the recursion both terminates and
     * folds every level's events in order. Each recursive draw pauses in its own right (the fix
     * for GitHub issue #23: a caller can never be asked to supply a resolution for a card it
     * hasn't actually seen drawn yet), so the whole chain plays out over three separate commands.
     */
    @Test
    void acceleratedProgressChainTerminatesWhenTheDrawnCardIsAnotherAcceleratedProgress() {
        List<EventCardId> copies = eventCardsNamed("Accelerated Progress");
        EventCardId firstCopy = copies.get(0);
        EventCardId secondCopy = copies.get(1);
        EventCardId finalCard = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(firstCopy, new EventCardLocation.Revealed(KERRIGAN))
                .eventDeck(secondCopy, finalCard)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(
                state, CATALOG, new Command.PlayEventCard(KERRIGAN, firstCopy));
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, firstCopy, new EventCardLocation.Discarded()),
                        new Event.EventCardDrawnForImmediateExecution(KERRIGAN, secondCopy)),
                decided.events());
        GameState afterFirstDraw = Applier.applyAll(state, decided.events());

        DecideOutcome secondOutcome = EventCardDecider.decideResolveDrawnEventCard(
                afterFirstDraw, CATALOG, new Command.ResolveDrawnEventCard(KERRIGAN, secondCopy));
        DecideOutcome.Decided secondDecided = assertInstanceOf(DecideOutcome.Decided.class, secondOutcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, secondCopy, new EventCardLocation.Discarded()),
                        new Event.EventCardDrawnForImmediateExecution(KERRIGAN, finalCard)),
                secondDecided.events());
        GameState afterSecondDraw = Applier.applyAll(afterFirstDraw, secondDecided.events());

        DecideOutcome thirdOutcome = EventCardDecider.decideResolveDrawnEventCard(
                afterSecondDraw, CATALOG, new Command.ResolveDrawnEventCard(KERRIGAN, finalCard));
        DecideOutcome.Decided thirdDecided = assertInstanceOf(DecideOutcome.Decided.class, thirdOutcome);
        assertEquals(
                List.of(new Event.EventCardExecuted(KERRIGAN, finalCard, new EventCardLocation.InPlayArea(KERRIGAN))),
                thirdDecided.events());
    }

    // -- Stalling Tactic --

    @Test
    void stallingTacticGainsAConquestPointAndShufflesItselfBackIntoTheDeck() {
        EventCardId card = eventCardNamed("Stalling Tactic");
        EventCardId other = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(card, new EventCardLocation.Revealed(KERRIGAN))
                .eventDeck(other)
                .build();

        DecideOutcome outcome =
                EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(KERRIGAN, card));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(3, decided.events().size());
        assertEquals(
                new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                decided.events().get(0));
        assertEquals(new Event.ConquestPointsGained(KERRIGAN, 1), decided.events().get(1));
        Event.EventCardShuffledBackIntoDeck shuffled =
                assertInstanceOf(Event.EventCardShuffledBackIntoDeck.class, decided.events().get(2));
        assertEquals(card, shuffled.card());
        assertEquals(2, shuffled.eventDeck().size());
        assertTrue(shuffled.eventDeck().contains(card));
        assertTrue(shuffled.eventDeck().contains(other));
    }

    @Test
    void applyingEventCardShuffledBackIntoDeckRemovesTheCardsEntryAndInstallsTheDeck() {
        EventCardId card = eventCardNamed("Stalling Tactic");
        EventCardId other = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(card, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        GameState next = Applier.apply(state, new Event.EventCardShuffledBackIntoDeck(
                KERRIGAN, card, TreePVector.from(List.of(other, card)), state.rng()));

        assertEquals(null, next.eventCards().get(card));
        assertEquals(List.of(other, card), next.eventDeck());
    }

    // -- The End Draws Near --

    @Test
    void theEndDrawsNearGainsAConquestPointWhenChosen() {
        EventCardId card = eventCardNamed("The End Draws Near");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(card, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(
                KERRIGAN, card, new EventCardResolution.GainConquestPointChoice()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.InCommonPlayArea()),
                        new Event.ConquestPointsGained(KERRIGAN, 1)),
                decided.events());
    }

    @Test
    void theEndDrawsNearMayExecuteAnotherHeldCardInstead() {
        EventCardId card = eventCardNamed("The End Draws Near");
        EventCardId other = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(card, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(other, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(
                KERRIGAN, card, new EventCardResolution.ExecuteAnotherEventCardChoice(other)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.InCommonPlayArea()),
                        new Event.EventCardExecuted(KERRIGAN, other, new EventCardLocation.InPlayArea(KERRIGAN))),
                decided.events());
    }

    @Test
    void theEndDrawsNearRejectsNamingItselfAsTheOtherCard() {
        EventCardId card = eventCardNamed("The End Draws Near");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(card, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(
                KERRIGAN, card, new EventCardResolution.ExecuteAnotherEventCardChoice(card)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    /**
     * The double-execution guard {@code decidePlayEventCard}'s own loop adds: two mandatory The
     * End Draws Near cards must both be named in {@code toExecute}, but the first's own resolution
     * already resolves the second via {@code ExecuteAnotherEventCardChoice} — the loop must refuse
     * rather than silently re-executing it a second time.
     */
    @Test
    void aCardAlreadyResolvedViaExecuteAnotherCannotBeDoubleExecuted() {
        List<EventCardId> copies = eventCardsNamed("The End Draws Near");
        EventCardId first = copies.get(0);
        EventCardId second = copies.get(1);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(first, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(second, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(
                KERRIGAN, TreePVector.from(List.of(first, second)),
                Map.of(
                        first, new EventCardResolution.ExecuteAnotherEventCardChoice(second),
                        second, new EventCardResolution.GainConquestPointChoice())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.EventCardNotHeld(second, RuleId.REGR_BG_140), refused.rejection());
    }
}
