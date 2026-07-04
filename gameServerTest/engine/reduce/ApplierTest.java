package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.event.Event.OrderPlaced;
import engine.event.Event.PhaseAdvanced;
import engine.rules.RuleId;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.InputRequest;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.OrderStack;
import engine.state.OrderType;
import engine.state.Phase;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Race;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * {@link Applier}'s fold, tested directly against synthetic events (architecture.md §3.1's
 * apply-fold test layer, implementation-plan.md §2) — independent of whether {@link Decider}
 * would ever legally produce these events. At M3 this covers {@code OrderPlaced} (recording the
 * {@code Order}, appending it to its planet's {@code OrderStack} on top of any existing orders —
 * RuleId.PLAN_BG_050, RuleId.PLAN_BG_080 — and bumping {@code nextOrderSeq}) and
 * the {@code Frame}-stack transition table {@code apply} owns for both {@code OrderPlaced} and
 * {@code PhaseAdvanced}.
 */
class ApplierTest {

    private static final PlayerId P1 = new PlayerId("p1");
    private static final PlayerId P2 = new PlayerId("p2");
    private static final PlanetId CHAR = new PlanetId("char");

    @Test
    void orderPlacedRecordsTheOrderAppendsTheStackAndBumpsTheCounter() {
        GameState start = twoPlayerState()
                .stack(new Frame.TurnFrame(P1),
                        new Frame.PhaseFrame(Phase.PLANNING, TreePVector.from(List.of(P1, P2))))
                .open(new InputRequest.AwaitOrderPlacement(P1))
                .nextOrderSeq(1L)
                .build();

        GameState next = Applier.apply(start, new OrderPlaced(new OrderId("o1"), P1, CHAR, OrderType.BUILD, 0));

        assertEquals(new Order(new OrderId("o1"), P1, OrderType.BUILD),
                next.entities().orders().get(new OrderId("o1")));
        assertEquals(List.of(new OrderId("o1")), next.entities().orderStacks().get(CHAR).orders());
        assertEquals(2, next.nextOrderSeq());

        Flow flow = next.flow();
        assertEquals(
                List.of(new Frame.TurnFrame(P2), new Frame.PhaseFrame(Phase.PLANNING, TreePVector.singleton(P2))),
                List.copyOf(flow.stack()));
        assertEquals(List.of(new InputRequest.AwaitOrderPlacement(P2)), flow.open());
        assertEquals(P2, flow.activePlayer());
        assertEquals(start.rng(), next.rng());
    }

    @Test
    void orderPlacedOntoAnExistingStackAppendsOnTop() {
        GameState start = twoPlayerState()
                .stack(new Frame.TurnFrame(P2), new Frame.PhaseFrame(Phase.PLANNING, TreePVector.singleton(P2)))
                .open(new InputRequest.AwaitOrderPlacement(P2))
                .order(new Order(new OrderId("o1"), P1, OrderType.BUILD))
                .orderStack(new OrderStack(CHAR, TreePVector.from(List.of(new OrderId("o1")))))
                .nextOrderSeq(2L)
                .build();

        GameState next = Applier.apply(start, new OrderPlaced(new OrderId("o2"), P2, CHAR, OrderType.MOBILIZE, 1));

        assertEquals(
                List.of(new OrderId("o1"), new OrderId("o2")),
                next.entities().orderStacks().get(CHAR).orders());
        assertEquals(3, next.nextOrderSeq());
    }

    @Test
    void orderPlacedWithNoRemainingPendingClearsTheStackForPhaseAdvanced() {
        GameState start = twoPlayerState()
                .stack(new Frame.TurnFrame(P2), new Frame.PhaseFrame(Phase.PLANNING, TreePVector.singleton(P2)))
                .open(new InputRequest.AwaitOrderPlacement(P2))
                .nextOrderSeq(8L)
                .build();

        GameState next = Applier.apply(start, new OrderPlaced(new OrderId("o8"), P2, CHAR, OrderType.BUILD, 0));

        assertTrue(next.flow().stack().isEmpty());
        assertTrue(next.flow().open().isEmpty());
        assertEquals(new Order(new OrderId("o8"), P2, OrderType.BUILD),
                next.entities().orders().get(new OrderId("o8")));
        assertEquals(9, next.nextOrderSeq());
    }

    @Test
    void phaseAdvancedParksAtTheNewPhaseBoundary() {
        GameState start = twoPlayerState().build(); // empty stack, as the previous case leaves it

        GameState next = Applier.apply(start, new PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION));

        Flow flow = next.flow();
        assertEquals(Phase.EXECUTION, flow.phase());
        assertEquals(1, flow.round());
        assertEquals(P1, flow.activePlayer());
        assertEquals(
                List.of(new Frame.PhaseFrame(Phase.EXECUTION, TreePVector.from(List.of(P1, P2)))),
                List.copyOf(flow.stack()));
        assertTrue(flow.open().isEmpty());
    }

    @Test
    void phaseAdvancedFromRegroupingBeginsANewRound() {
        GameState start = twoPlayerState().phase(Phase.REGROUPING).round(3).build();

        GameState next = Applier.apply(start, new PhaseAdvanced(Phase.REGROUPING, Phase.PLANNING));

        assertEquals(4, next.flow().round());
        assertEquals(Phase.PLANNING, next.flow().phase());
        assertEquals(
                List.of(new Frame.PhaseFrame(Phase.PLANNING, TreePVector.from(List.of(P1, P2)))),
                List.copyOf(next.flow().stack()));
        assertTrue(next.flow().open().isEmpty());
    }

    @Test
    void applyAllFoldsEventsInOrder() {
        GameState start = twoPlayerState()
                .stack(new Frame.TurnFrame(P2), new Frame.PhaseFrame(Phase.PLANNING, TreePVector.singleton(P2)))
                .open(new InputRequest.AwaitOrderPlacement(P2))
                .nextOrderSeq(8L)
                .build();

        GameState next = Applier.applyAll(start,
                List.of(new OrderPlaced(new OrderId("o8"), P2, CHAR, OrderType.BUILD, 0),
                        new PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION)));

        assertEquals(Phase.EXECUTION, next.flow().phase());
        assertEquals(P1, next.flow().activePlayer());
        assertTrue(next.flow().open().isEmpty());
        assertEquals(new Order(new OrderId("o8"), P2, OrderType.BUILD),
                next.entities().orders().get(new OrderId("o8")));
    }

    @Test
    void applyIsPure() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        Applier.apply(start, new OrderPlaced(new OrderId("o1"), P1, CHAR, OrderType.BUILD, 0));

        assertEquals(GameStateBuilder.twoPlayerPlanningStart(), start);
    }

    private static GameStateBuilder twoPlayerState() {
        return new GameStateBuilder()
                .phase(Phase.PLANNING).round(1)
                .firstPlayer(P1).turnOrder(P1, P2).activePlayer(P2)
                .player(new Player(P1, Race.TERRAN, "raynor", 2))
                .player(new Player(P2, Race.PROTOSS, "tassadar", 2));
    }
}
