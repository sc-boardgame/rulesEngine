package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.Engine;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.ReduceOutcome.Accepted;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.InputRequest;
import engine.state.Phase;
import engine.state.PlayerId;
import engine.state.Rng;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * The M2 golden replay test (implementation-plan.md M2 exit criterion): a recorded command log
 * folds through {@link Engine#reduce} to a known final state, proving the "replayable" property
 * (CLAUDE.md "Non-negotiable properties") end to end via the public facade.
 */
class GoldenReplayTest {

    private static final PlayerId P1 = new PlayerId("p1");
    private static final PlayerId P2 = new PlayerId("p2");

    private static final List<Command> LOG =
            List.of(new Command.Pass(P1), new Command.Pass(P2));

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

        Flow flow = state.flow();
        assertEquals(Phase.EXECUTION, flow.phase());
        assertEquals(1, flow.round());
        assertEquals(P1, flow.activePlayer());
        assertEquals(
                List.of(new Frame.TurnFrame(P1),
                        new Frame.PhaseFrame(Phase.EXECUTION, TreePVector.from(List.of(P1, P2)))),
                List.copyOf(flow.stack()));
        assertEquals(List.of(new InputRequest.AwaitTurnAction(P1)), flow.open());

        // M2 has no rule that consumes the RNG yet (the first rngAfter-carrying event arrives at
        // M6's setup shuffles), so it is carried untouched through this two-command log.
        assertEquals(Rng.seeded(0xCAFEBABEL), state.rng());

        assertEquals(
                List.of(new Event.TurnPassed(P1), new Event.TurnPassed(P2),
                        new Event.PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION)),
                allEvents);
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
