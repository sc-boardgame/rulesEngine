package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.ReduceOutcome.Accepted;
import engine.reduce.ReduceOutcome.Rejected;
import engine.rules.RuleId;
import engine.state.Area;
import engine.state.AreaId;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.InputRequest;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Order;
import engine.state.Phase;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Race;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * {@code Reducer.reduce} — the composed {@code decide} then {@code apply} pipeline
 * (architecture.md §3, §3.1, §5) — driving the Planning Phase (M3): a legal
 * {@link Command.PlaceOrder} places a face-down order on a planet the player has friendly
 * presence on or reach to (RuleId.PLAN_BG_040), stacks it on top of any existing orders
 * there (RuleId.PLAN_BG_050, RuleId.PLAN_BG_080), and cycles the turn to the next
 * pending player (RuleId.RND_BG_030); a {@code SPECIAL_*} order type is out of scope until
 * M4 (RuleId.PLAN_BG_010). The seeded RNG is carried untouched through this path — M3 has
 * no rule that consumes it.
 */
class ReducerTest {

    private static final PlayerId P1 = new PlayerId("p1");
    private static final PlayerId P2 = new PlayerId("p2");
    private static final PlanetId CHAR = new PlanetId("char");
    private static final PlanetId AIUR = new PlanetId("aiur");

    @Test
    void placesAnOrderOnAPresencePlanet() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        ReduceOutcome outcome = Reducer.reduce(start, new Command.PlaceOrder(P1, CHAR, OrderType.BUILD));

        Accepted accepted = assertInstanceOf(Accepted.class, outcome);
        ReduceResult result = accepted.result();

        assertEquals(
                List.of(new Event.OrderPlaced(new OrderId("o1"), P1, CHAR, OrderType.BUILD, 0)),
                result.events());

        GameState next = result.state();
        assertEquals(new Order(new OrderId("o1"), P1, OrderType.BUILD),
                next.entities().orders().get(new OrderId("o1")));
        assertEquals(List.of(new OrderId("o1")), next.entities().orderStacks().get(CHAR).orders());
        assertEquals(2, next.nextOrderSeq());

        Flow nextFlow = next.flow();
        assertEquals(new Frame.TurnFrame(P2), nextFlow.stack().get(0));
        assertEquals(
                new Frame.PhaseFrame(Phase.PLANNING, TreePVector.from(List.of(P2, P1, P2, P1, P2, P1, P2))),
                nextFlow.stack().get(1));
        assertEquals(List.of(new InputRequest.AwaitOrderPlacement(P2)), nextFlow.open());
        assertEquals(P2, nextFlow.activePlayer());
        assertEquals(Phase.PLANNING, nextFlow.phase());
        assertEquals(1, nextFlow.round());
    }

    @Test
    void placesAnOrderOnAnAdjacentPlanet() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        ReduceOutcome outcome = Reducer.reduce(start, new Command.PlaceOrder(P1, AIUR, OrderType.MOBILIZE));

        Accepted accepted = assertInstanceOf(Accepted.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(new OrderId("o1"), P1, AIUR, OrderType.MOBILIZE, 0)),
                accepted.result().events());
    }

    @Test
    void rejectsAPlacementOffAllPresence() {
        GameState start = stateWithAnUnreachablePlanet();

        ReduceOutcome outcome = Reducer.reduce(start, new Command.PlaceOrder(P1, new PlanetId("zerg"), OrderType.BUILD));

        Rejected rejected = assertInstanceOf(Rejected.class, outcome);
        Rejection.NoFriendlyPresence rejection =
                assertInstanceOf(Rejection.NoFriendlyPresence.class, rejected.rejection());
        assertEquals(RuleId.PLAN_BG_040, rejection.rule());
    }

    @Test
    void rejectsAPlacementFromTheNonActivePlayer() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        ReduceOutcome outcome = Reducer.reduce(start, new Command.PlaceOrder(P2, AIUR, OrderType.BUILD));

        Rejected rejected = assertInstanceOf(Rejected.class, outcome);
        Rejection.NotActivePlayer rejection =
                assertInstanceOf(Rejection.NotActivePlayer.class, rejected.rejection());
        assertEquals(P2, rejection.player());
        assertEquals(RuleId.RND_BG_030, rejection.rule());
    }

    @Test
    void rejectsASpecialOrderTypeAsOutOfScope() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        ReduceOutcome outcome = Reducer.reduce(start, new Command.PlaceOrder(P1, CHAR, OrderType.SPECIAL_BUILD));

        Rejected rejected = assertInstanceOf(Rejected.class, outcome);
        Rejection.UnexpectedCommand rejection =
                assertInstanceOf(Rejection.UnexpectedCommand.class, rejected.rejection());
        assertEquals(RuleId.PLAN_BG_010, rejection.rule());
    }

    @Test
    void stackingPutsTheNewOrderOnTop() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        Accepted first = assertInstanceOf(Accepted.class,
                Reducer.reduce(start, new Command.PlaceOrder(P1, CHAR, OrderType.BUILD)));
        GameState afterP1 = first.result().state();

        Accepted second = assertInstanceOf(Accepted.class,
                Reducer.reduce(afterP1, new Command.PlaceOrder(P2, CHAR, OrderType.MOBILIZE)));
        ReduceResult result = second.result();

        Event.OrderPlaced secondEvent = (Event.OrderPlaced) result.events().get(0);
        assertEquals(1, secondEvent.stackPosition());
        assertEquals(
                List.of(new OrderId("o1"), new OrderId("o2")),
                result.state().entities().orderStacks().get(CHAR).orders());
    }

    @Test
    void theEighthPlacementAdvancesToExecutionAndParks() {
        GameState state = GameStateBuilder.twoPlayerPlanningStart();
        List<Command> log = List.of(
                new Command.PlaceOrder(P1, CHAR, OrderType.BUILD),
                new Command.PlaceOrder(P2, AIUR, OrderType.BUILD),
                new Command.PlaceOrder(P1, CHAR, OrderType.MOBILIZE),
                new Command.PlaceOrder(P2, AIUR, OrderType.MOBILIZE),
                new Command.PlaceOrder(P1, CHAR, OrderType.RESEARCH),
                new Command.PlaceOrder(P2, AIUR, OrderType.RESEARCH),
                new Command.PlaceOrder(P1, CHAR, OrderType.BUILD),
                new Command.PlaceOrder(P2, AIUR, OrderType.BUILD));

        ReduceResult last = null;
        for (Command command : log) {
            Accepted accepted = assertInstanceOf(Accepted.class, Reducer.reduce(state, command));
            last = accepted.result();
            state = last.state();
        }

        assertEquals(
                List.of(new Event.OrderPlaced(new OrderId("o8"), P2, AIUR, OrderType.BUILD, 3),
                        new Event.PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION)),
                last.events());

        Flow flow = state.flow();
        assertEquals(Phase.EXECUTION, flow.phase());
        assertEquals(1, flow.round());
        assertEquals(P1, flow.activePlayer());
        assertEquals(
                List.of(new Frame.PhaseFrame(Phase.EXECUTION, TreePVector.from(List.of(P1, P2)))),
                List.copyOf(flow.stack()));
        assertTrue(flow.open().isEmpty());
    }

    @Test
    void reduceIsPure() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        Reducer.reduce(start, new Command.PlaceOrder(P1, CHAR, OrderType.BUILD));

        assertEquals(GameStateBuilder.twoPlayerPlanningStart(), start);
    }

    @Test
    void rejectsWhenNothingIsAwaitingInput() {
        GameState empty = new GameStateBuilder()
                .phase(Phase.PLANNING)
                .firstPlayer(P1)
                .turnOrder(P1, P2)
                .activePlayer(P1)
                .player(new Player(P1, Race.TERRAN, "raynor", 2))
                .player(new Player(P2, Race.PROTOSS, "tassadar", 2))
                .build();
        assertTrue(empty.flow().stack().isEmpty());

        ReduceOutcome outcome = Reducer.reduce(empty, new Command.PlaceOrder(P1, CHAR, OrderType.BUILD));

        Rejected rejected = assertInstanceOf(Rejected.class, outcome);
        assertInstanceOf(Rejection.NothingToResolve.class, rejected.rejection());
    }

    /**
     * A minimal state with a planet ({@code zerg}) that has no route to any planet where P1 has
     * friendly presence, so placement there is illegal under RuleId.PLAN_BG_040.
     */
    private static GameState stateWithAnUnreachablePlanet() {
        AreaId char1 = new AreaId("char-1");
        AreaId zergArea = new AreaId("zerg-1");
        PlanetId zerg = new PlanetId("zerg");

        return new GameStateBuilder()
                .phase(Phase.PLANNING).round(1)
                .firstPlayer(P1).turnOrder(P1, P2).activePlayer(P1)
                .player(new Player(P1, Race.TERRAN, "raynor", 2))
                .player(new Player(P2, Race.PROTOSS, "tassadar", 2))
                .planet(new Planet(CHAR, "Char", TreePVector.from(List.of(char1))))
                .planet(new Planet(zerg, "Zerg", TreePVector.from(List.of(zergArea))))
                .area(new Area(char1, CHAR, 3))
                .area(new Area(zergArea, zerg, 3))
                .base(new Base(new BaseId("b-p1"), P1, char1))
                .stack(
                        new Frame.TurnFrame(P1),
                        new Frame.PhaseFrame(Phase.PLANNING,
                                TreePVector.from(List.of(P1, P2, P1, P2, P1, P2, P1, P2))))
                .open(new InputRequest.AwaitOrderPlacement(P1))
                .build();
    }
}
