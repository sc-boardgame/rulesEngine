package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.LeadershipChoiceQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.UnitId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * (Khala Devotee, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.13, Decision D10)
 * {@code LeadershipCardEffect.MayRotateOrderStackAtPlanningPhaseEnd}: the end-of-Planning rotation
 * roster opened on {@code Frame.PlanningFrame.pendingOrderStackRotationChoices}, {@code
 * Command.RotateOrderStack}/{@code DeclineOrderStackRotation}, and their {@code Applier} folds.
 */
class KhalaDevoteeTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ALDARIS = new PlayerId("aldaris");
    private static final PlayerId OTHER = new PlayerId("other");
    private static final LeadershipCardId KHALA_DEVOTEE = new LeadershipCardId(Faction.ALDARIS, Stage.II, 0);

    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId TARSONIS = new PlanetId("tarsonis");

    private static final OrderId ALDARIS_BUILD = new OrderId(ALDARIS, OrderType.BUILD, false, 0);
    private static final OrderId OTHER_MOBILIZE = new OrderId(OTHER, OrderType.MOBILIZE, false, 0);
    private static final OrderId ALDARIS_RESEARCH = new OrderId(ALDARIS, OrderType.RESEARCH, false, 0);
    private static final OrderId OTHER_BUILD = new OrderId(OTHER, OrderType.BUILD, false, 0);

    private final Engine engine = new EngineImpl(CATALOG);

    @Test
    void khalaDevoteeIsAuthoredAndOffered() {
        assertEquals(
                List.of(new LeadershipCardEffect.MayRotateOrderStackAtPlanningPhaseEnd()),
                CATALOG.leadershipCards().get(KHALA_DEVOTEE).effects());
        assertTrue(LeadershipCardOfferingQuery.isOffered(CATALOG.leadershipCards().get(KHALA_DEVOTEE)));
    }

    // -- LeadershipChoiceQuery.orderStackRotationRoster --

    @Test
    void rosterHoldsOnlyPlayersKeepingTheCardInTheirPlayArea() {
        assertEquals(List.of(ALDARIS), LeadershipChoiceQuery.orderStackRotationRoster(
                planningState(new Frame.PlanningFrame(TreePVector.empty()), true), CATALOG));
        assertEquals(List.of(), LeadershipChoiceQuery.orderStackRotationRoster(
                planningState(new Frame.PlanningFrame(TreePVector.empty()), false), CATALOG));
    }

    // -- Opening the roster at the end of the Planning Phase --

    @Test
    void theRoundsLastPlacementOpensTheRotationRosterInsteadOfExecution() {
        GameState state = planningState(new Frame.PlanningFrame(TreePVector.singleton(ALDARIS)), true);

        DecideOutcome outcome = PlanningDecider.decidePlaceOrder(
                state, CATALOG, new Command.PlaceOrder(ALDARIS, OrderType.BUILD, ABADDON, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.OrderStackRotationChoicesOpened(HashTreePSet.singleton(ALDARIS)),
                decided.events().get(decided.events().size() - 1));
        GameState next = Applier.applyAll(state, decided.events());
        Frame.PlanningFrame frame = assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(0));
        assertEquals(HashTreePSet.singleton(ALDARIS), frame.pendingOrderStackRotationChoices());
    }

    @Test
    void withoutTheCardTheRoundsLastPlacementBeginsExecutionDirectly() {
        GameState state = planningState(new Frame.PlanningFrame(TreePVector.singleton(ALDARIS)), false);

        DecideOutcome outcome = PlanningDecider.decidePlaceOrder(
                state, CATALOG, new Command.PlaceOrder(ALDARIS, OrderType.BUILD, ABADDON, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.ExecutionPhaseBegan(ALDARIS), decided.events().get(decided.events().size() - 1));
    }

    /** {@code RND-BG-020}: the rotation follows Unexpected Action, so it sees the round's final stacks. */
    @Test
    void theRotationRosterOpensOnlyOnceUnexpectedActionHasDrained() {
        GameState state = planningState(new Frame.PlanningFrame(TreePVector.empty())
                .withPendingUnexpectedActionChoices(HashTreePSet.singleton(OTHER)), true);

        DecideOutcome outcome = EventCardDecider.decideDeclineUnexpectedAction(
                state, CATALOG, new Command.DeclineUnexpectedAction(OTHER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(
                new Event.UnexpectedActionDeclined(OTHER),
                new Event.OrderStackRotationChoicesOpened(HashTreePSet.singleton(ALDARIS))), decided.events());
    }

    @Test
    void ordinaryPlacementIsRefusedWhileTheRotationIsPending() {
        GameState state = rotationPendingState();

        DecideOutcome outcome = PlanningDecider.decidePlaceOrder(
                state, CATALOG, new Command.PlaceOrder(ALDARIS, OrderType.BUILD, ABADDON, false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.PlanningScheduleExhausted(RuleId.PLAN_BG_020), refused.rejection());
    }

    // -- Command.RotateOrderStack --

    @Test
    void rotatingMovesTheBottomTokenToTheTopAndBeginsExecution() {
        GameState state = rotationPendingState();

        DecideOutcome outcome =
                PlanningDecider.decideRotateOrderStack(state, new Command.RotateOrderStack(ALDARIS, ABADDON));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(
                new Event.OrderStackRotated(ALDARIS, ABADDON),
                new Event.ExecutionPhaseBegan(ALDARIS)), decided.events());
        GameState next = Applier.applyAll(state, decided.events());
        // RuleId.PLAN_BG_080: index 0 is the bottom (executed last), the last entry the top.
        assertEquals(TreePVector.from(List.of(OTHER_MOBILIZE, ALDARIS_RESEARCH, ALDARIS_BUILD)),
                next.orderStacks().get(ABADDON));
        assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
    }

    /** Decision D10: any stack qualifies — here one holding only an opponent's tokens. */
    @Test
    void anyOrderStackMayBeRotatedIncludingAnOpponentsOnly() {
        GameState state = rotationPendingState();

        DecideOutcome outcome =
                PlanningDecider.decideRotateOrderStack(state, new Command.RotateOrderStack(ALDARIS, TARSONIS));

        assertInstanceOf(DecideOutcome.Decided.class, outcome);
    }

    @Test
    void aOneTokenStackIsALegalNoOpRotation() {
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(ALDARIS).turnOrder(ALDARIS, OTHER)
                .player(holder(true)).player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .order(ALDARIS_BUILD, ABADDON)
                .stack(new Frame.PlanningFrame(TreePVector.empty())
                        .withPendingOrderStackRotationChoices(HashTreePSet.singleton(ALDARIS)))
                .build();

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                PlanningDecider.decideRotateOrderStack(state, new Command.RotateOrderStack(ALDARIS, ABADDON)));

        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(TreePVector.singleton(ALDARIS_BUILD), next.orderStacks().get(ABADDON));
    }

    @Test
    void aPlanetWithNoOrderStackIsRefused() {
        PlanetId empty = new PlanetId("pridewater");
        GameState state = rotationPendingState();

        DecideOutcome outcome =
                PlanningDecider.decideRotateOrderStack(state, new Command.RotateOrderStack(ALDARIS, empty));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoOrderStackOnPlanet(empty, RuleId.PLAN_BG_050), refused.rejection());
    }

    @Test
    void aPlayerNotOnTheRosterIsRefused() {
        GameState state = rotationPendingState();

        DecideOutcome outcome =
                PlanningDecider.decideRotateOrderStack(state, new Command.RotateOrderStack(OTHER, ABADDON));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoPlanningPhaseChoiceOwed(RuleId.LEAD_BW_050), refused.rejection());
    }

    @Test
    void rotatingOutsideThePlanningPhaseIsRefused() {
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(ALDARIS).turnOrder(ALDARIS, OTHER)
                .player(holder(true)).player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .order(ALDARIS_BUILD, ABADDON)
                .stack(new Frame.ExecutionFrame(ALDARIS, Optional.empty()))
                .build();

        DecideOutcome outcome =
                PlanningDecider.decideRotateOrderStack(state, new Command.RotateOrderStack(ALDARIS, ABADDON));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.RND_BG_030), refused.rejection());
    }

    // -- Command.DeclineOrderStackRotation --

    @Test
    void decliningLeavesEveryStackAloneAndBeginsExecution() {
        GameState state = rotationPendingState();

        DecideOutcome outcome = PlanningDecider.decideDeclineOrderStackRotation(
                state, new Command.DeclineOrderStackRotation(ALDARIS));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(
                new Event.OrderStackRotationDeclined(ALDARIS),
                new Event.ExecutionPhaseBegan(ALDARIS)), decided.events());
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(state.orderStacks(), next.orderStacks());
    }

    @Test
    void decliningIsRefusedForAPlayerNotOnTheRoster() {
        DecideOutcome outcome = PlanningDecider.decideDeclineOrderStackRotation(
                rotationPendingState(), new Command.DeclineOrderStackRotation(OTHER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoPlanningPhaseChoiceOwed(RuleId.LEAD_BW_050), refused.rejection());
    }

    // -- Applier folds, independent of decide --

    @Test
    void applyingOrderStackRotatedOnlyRotatesThatStackAndDrainsThePlayer() {
        GameState state = rotationPendingState();

        GameState next = Applier.apply(state, new Event.OrderStackRotated(ALDARIS, ABADDON));

        assertEquals(TreePVector.from(List.of(OTHER_MOBILIZE, ALDARIS_RESEARCH, ALDARIS_BUILD)),
                next.orderStacks().get(ABADDON));
        assertEquals(state.orderStacks().get(TARSONIS), next.orderStacks().get(TARSONIS));
        Frame.PlanningFrame frame = (Frame.PlanningFrame) next.flow().stack().get(0);
        assertEquals(HashTreePSet.empty(), frame.pendingOrderStackRotationChoices());
    }

    @Test
    void applyingTheRosterEventsInstallsAndDrainsIt() {
        GameState state = planningState(new Frame.PlanningFrame(TreePVector.empty()), true);

        GameState opened = Applier.apply(
                state, new Event.OrderStackRotationChoicesOpened(HashTreePSet.from(List.of(ALDARIS, OTHER))));
        Frame.PlanningFrame openedFrame = (Frame.PlanningFrame) opened.flow().stack().get(0);
        assertEquals(HashTreePSet.from(List.of(ALDARIS, OTHER)), openedFrame.pendingOrderStackRotationChoices());

        GameState declined = Applier.apply(opened, new Event.OrderStackRotationDeclined(OTHER));
        Frame.PlanningFrame declinedFrame = (Frame.PlanningFrame) declined.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(ALDARIS), declinedFrame.pendingOrderStackRotationChoices());
        assertEquals(state.orderStacks(), declined.orderStacks());
    }

    // -- legalCommands --

    @Test
    void legalCommandsOffersEveryStackAndTheDeclineAndEachIsAccepted() {
        GameState state = rotationPendingState();

        List<Command> offered = engine.legalCommands(state, ALDARIS);

        assertEquals(List.of(
                new Command.RotateOrderStack(ALDARIS, ABADDON),
                new Command.RotateOrderStack(ALDARIS, TARSONIS),
                new Command.DeclineOrderStackRotation(ALDARIS)), offered);
        for (Command command : offered) {
            assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command), command.toString());
        }
        assertEquals(List.of(), engine.legalCommands(state, OTHER));
    }

    // -- Serialization --

    @Test
    void aPlanningFrameWithAPendingRotationRoundTrips() throws IOException, ClassNotFoundException {
        GameState original = rotationPendingState();

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        GameState restored;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            restored = (GameState) in.readObject();
        }

        assertEquals(original.flow(), restored.flow());
        assertEquals(original, restored);
    }

    // -- Fixtures --

    /** Aldaris owes the rotation; Abaddon holds three tokens (bottom first), Tarsonis one of the opponent's. */
    private static GameState rotationPendingState() {
        return new GameStateBuilder()
                .broodWar(true).firstPlayer(ALDARIS).turnOrder(ALDARIS, OTHER)
                .player(holder(true)).player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2).planet(TARSONIS, 3)
                .unit(new UnitId(ALDARIS, CatalogFixtures.PROTOSS_ZEALOT, 0), ABADDON, 0)
                .unit(new UnitId(OTHER, CatalogFixtures.TERRAN_MARINE, 0), TARSONIS, 0)
                .order(ALDARIS_BUILD, ABADDON)
                .order(OTHER_MOBILIZE, ABADDON)
                .order(ALDARIS_RESEARCH, ABADDON)
                .order(OTHER_BUILD, TARSONIS)
                .eventDeck(anyEventCard())
                .stack(new Frame.PlanningFrame(TreePVector.empty())
                        .withPendingOrderStackRotationChoices(HashTreePSet.singleton(ALDARIS)))
                .build();
    }

    private static GameState planningState(Frame.PlanningFrame frame, boolean holdsKhalaDevotee) {
        return new GameStateBuilder()
                .broodWar(true).firstPlayer(ALDARIS).turnOrder(ALDARIS, OTHER)
                .player(holder(holdsKhalaDevotee)).player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .unit(new UnitId(ALDARIS, CatalogFixtures.PROTOSS_ZEALOT, 0), ABADDON, 0)
                .eventDeck(anyEventCard())
                .stack(frame)
                .build();
    }

    private static Player holder(boolean holdsKhalaDevotee) {
        Player base = PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS);
        if (!holdsKhalaDevotee) {
            return base;
        }
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), base.combatCardDrawPile(), base.hand(), base.discardPile(), base.technologyDeck(),
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(),
                HashTreePSet.singleton(KHALA_DEVOTEE), HashTreePSet.singleton(KHALA_DEVOTEE), base.specialOrderPool());
    }

    private static EventCardId anyEventCard() {
        return CATALOG.eventCards().entrySet().stream().map(Map.Entry::getKey).findFirst().orElseThrow();
    }
}
