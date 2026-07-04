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
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.InputRequest;
import engine.state.Phase;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Race;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * {@code Reducer.reduce} — the composed {@code decide} then {@code apply} pipeline
 * (architecture.md §3, §3.1, §5) — at its M2 core: the flow machine drives the trivial
 * {@code Pass} order end to end, push/pop the resolution stack, emit typed events, and produce
 * the next open {@link InputRequest}s, with purity preserved throughout (CLAUDE.md "Non-negotiable
 * properties"). The seeded RNG is carried untouched through this path — M2 has no rule that
 * consumes it; the first event to carry an {@code rngAfter} snapshot arrives at M6.
 *
 * <p>Only {@link RuleId#RND_BG_020} (fixed phase order) and {@link RuleId#RND_BG_030} (turn
 * taking) are in scope at M2; this file cites no other {@code RuleId}.
 */
class ReducerTest {

    private static final PlayerId P1 = new PlayerId("p1");
    private static final PlayerId P2 = new PlayerId("p2");

    @Test
    void acceptsATurnPass() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        ReduceOutcome outcome = Reducer.reduce(start, new Command.Pass(P1));

        Accepted accepted = assertInstanceOf(Accepted.class, outcome);
        ReduceResult result = accepted.result();

        assertEquals(List.of(new Event.TurnPassed(P1)), result.events());

        Flow nextFlow = result.state().flow();
        assertEquals(P2, nextFlow.activePlayer());
        assertEquals(new Frame.TurnFrame(P2), nextFlow.stack().get(0));
        assertEquals(
                new Frame.PhaseFrame(Phase.PLANNING, TreePVector.from(List.of(P2))),
                nextFlow.stack().get(1));

        List<InputRequest> expectedOpen = List.of(new InputRequest.AwaitTurnAction(P2));
        assertEquals(expectedOpen, nextFlow.open());
        assertEquals(expectedOpen, result.requests());

        assertEquals(start.rng(), result.state().rng());

        assertEquals(Phase.PLANNING, nextFlow.phase());
        assertEquals(1, nextFlow.round());
    }

    @Test
    void reduceIsPure() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        Reducer.reduce(start, new Command.Pass(P1));

        assertEquals(GameStateBuilder.twoPlayerPlanningStart(), start);
        assertEquals(GameStateBuilder.twoPlayerPlanningStart().rng(), start.rng());
    }

    @Test
    void advancesThePhaseOnTheLastPassOfTheRound() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();
        ReduceResult afterP1 = ((Accepted) Reducer.reduce(start, new Command.Pass(P1))).result();

        ReduceOutcome outcome = Reducer.reduce(afterP1.state(), new Command.Pass(P2));

        Accepted accepted = assertInstanceOf(Accepted.class, outcome);
        ReduceResult result = accepted.result();

        assertEquals(
                List.of(new Event.TurnPassed(P2), new Event.PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION)),
                result.events());

        Flow nextFlow = result.state().flow();
        assertEquals(Phase.EXECUTION, nextFlow.phase());
        assertEquals(1, nextFlow.round());
        assertEquals(P1, nextFlow.activePlayer());
        assertEquals(
                List.of(new Frame.TurnFrame(P1),
                        new Frame.PhaseFrame(Phase.EXECUTION, TreePVector.from(List.of(P1, P2)))),
                List.copyOf(nextFlow.stack()));
        assertEquals(List.of(new InputRequest.AwaitTurnAction(P1)), nextFlow.open());
    }

    @Test
    void rejectsACommandFromTheNonActivePlayer() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        ReduceOutcome outcome = Reducer.reduce(start, new Command.Pass(P2));

        Rejected rejected = assertInstanceOf(Rejected.class, outcome);
        Rejection.NotActivePlayer rejection =
                assertInstanceOf(Rejection.NotActivePlayer.class, rejected.rejection());
        assertEquals(P2, rejection.player());
        assertEquals(RuleId.RND_BG_030, rejection.rule());
    }

    @Test
    void rejectsACommandWhenNothingIsAwaitingInput() {
        GameState empty = new GameStateBuilder()
                .phase(Phase.PLANNING)
                .firstPlayer(P1)
                .turnOrder(P1, P2)
                .activePlayer(P1)
                .player(new Player(P1, Race.TERRAN, "raynor", 2))
                .player(new Player(P2, Race.PROTOSS, "tassadar", 2))
                .build();
        assertTrue(empty.flow().stack().isEmpty());

        ReduceOutcome outcome = Reducer.reduce(empty, new Command.Pass(P1));

        Rejected rejected = assertInstanceOf(Rejected.class, outcome);
        assertInstanceOf(Rejection.NothingToResolve.class, rejected.rejection());
    }
}
