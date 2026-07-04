package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.Engine;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.ReduceOutcome.Accepted;
import engine.rules.RuleId;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Phase;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Rng;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * The M3 golden replay test (implementation-plan.md M3 exit criterion): a recorded 8-command
 * {@code PlaceOrder} log folds through {@link Engine#reduce} to a known final state, proving the
 * "replayable" property (CLAUDE.md "Non-negotiable properties") end to end via the public facade
 * — four clockwise cycles per player completing the Planning Phase (RuleId.PLAN_BG_020)
 * and the flow machine parking at the Execution boundary.
 */
class GoldenReplayTest {

    private static final PlayerId P1 = new PlayerId("p1");
    private static final PlayerId P2 = new PlayerId("p2");
    private static final PlanetId CHAR = new PlanetId("char");
    private static final PlanetId AIUR = new PlanetId("aiur");

    private static final List<Command> LOG = List.of(
            new Command.PlaceOrder(P1, CHAR, OrderType.BUILD),
            new Command.PlaceOrder(P2, AIUR, OrderType.BUILD),
            new Command.PlaceOrder(P1, CHAR, OrderType.MOBILIZE),
            new Command.PlaceOrder(P2, AIUR, OrderType.MOBILIZE),
            new Command.PlaceOrder(P1, CHAR, OrderType.RESEARCH),
            new Command.PlaceOrder(P2, AIUR, OrderType.RESEARCH),
            new Command.PlaceOrder(P1, CHAR, OrderType.BUILD),
            new Command.PlaceOrder(P2, AIUR, OrderType.BUILD));

    private static final List<Event> EXPECTED_EVENTS = List.of(
            new Event.OrderPlaced(new OrderId("o1"), P1, CHAR, OrderType.BUILD, 0),
            new Event.OrderPlaced(new OrderId("o2"), P2, AIUR, OrderType.BUILD, 0),
            new Event.OrderPlaced(new OrderId("o3"), P1, CHAR, OrderType.MOBILIZE, 1),
            new Event.OrderPlaced(new OrderId("o4"), P2, AIUR, OrderType.MOBILIZE, 1),
            new Event.OrderPlaced(new OrderId("o5"), P1, CHAR, OrderType.RESEARCH, 2),
            new Event.OrderPlaced(new OrderId("o6"), P2, AIUR, OrderType.RESEARCH, 2),
            new Event.OrderPlaced(new OrderId("o7"), P1, CHAR, OrderType.BUILD, 3),
            new Event.OrderPlaced(new OrderId("o8"), P2, AIUR, OrderType.BUILD, 3),
            new Event.PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION));

    @Test
    void foldingTheLogReachesTheKnownFinalState() {
        Engine engine = Engine.create();
        GameState state = GameStateBuilder.twoPlayerPlanningStart();

        List<Event> allEvents = new ArrayList<>();
        for (Command command : LOG) {
            Accepted accepted = assertInstanceOf(Accepted.class, engine.reduce(state, command));
            allEvents.addAll(accepted.result().events());
            state = accepted.result().state();
        }

        assertEquals(EXPECTED_EVENTS, allEvents);

        assertEquals(8, state.entities().orders().size());
        assertEquals(
                List.of(new OrderId("o1"), new OrderId("o3"), new OrderId("o5"), new OrderId("o7")),
                state.entities().orderStacks().get(CHAR).orders());
        assertEquals(
                List.of(new OrderId("o2"), new OrderId("o4"), new OrderId("o6"), new OrderId("o8")),
                state.entities().orderStacks().get(AIUR).orders());
        assertEquals(9, state.nextOrderSeq());

        Flow flow = state.flow();
        assertEquals(Phase.EXECUTION, flow.phase());
        assertEquals(1, flow.round());
        assertEquals(P1, flow.activePlayer());
        assertEquals(
                List.of(new Frame.PhaseFrame(Phase.EXECUTION, TreePVector.from(List.of(P1, P2)))),
                List.copyOf(flow.stack()));
        assertEquals(List.of(), flow.open());

        // M3 has no rule that consumes the RNG yet (the first rngAfter-carrying event arrives at
        // M6's setup shuffles), so it is carried untouched through this eight-command log.
        assertEquals(Rng.seeded(0xCAFEBABEL), state.rng());
    }

    @Test
    void replayIsDeterministic() {
        Engine engine = Engine.create();

        GameState first = foldLog(engine, GameStateBuilder.twoPlayerPlanningStart());
        GameState second = foldLog(engine, GameStateBuilder.twoPlayerPlanningStart());

        assertEquals(first, second);
    }

    private static GameState foldLog(Engine engine, GameState start) {
        GameState state = start;
        for (Command command : LOG) {
            Accepted accepted = assertInstanceOf(Accepted.class, engine.reduce(state, command));
            state = accepted.result().state();
        }
        return state;
    }
}
