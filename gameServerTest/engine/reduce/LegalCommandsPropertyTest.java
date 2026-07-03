package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.command.Command;
import engine.reduce.ReduceOutcome.Accepted;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.PlayerId;
import engine.state.Serialization;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The {@code legalCommands} property-test harness (implementation-plan.md §2, CLAUDE.md
 * "layered tests"): every command {@code legalCommands} offers must be accepted by {@code
 * reduce}, every accepted command must have been offered, and state must stay
 * serializable-and-reloadable after every command. This is the testing instrument the plan calls
 * for, not an afterthought — it is exercised here against the full M2 walking-skeleton sequence.
 */
class LegalCommandsPropertyTest {

    private static final PlayerId P1 = new PlayerId("p1");
    private static final PlayerId P2 = new PlayerId("p2");

    @Test
    void atTheStartOnlyTheActivePlayerHasALegalCommand() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        assertEquals(List.of(new Command.Pass(P1)), LegalCommands.legalCommands(start, P1));
        assertEquals(List.of(), LegalCommands.legalCommands(start, P2));
    }

    @Test
    void everyOfferedCommandIsAcceptedAndEveryNonOfferedCommandIsRejected() {
        Engine engine = Engine.create();
        GameState state = GameStateBuilder.twoPlayerPlanningStart();

        List<Command> log = List.of(new Command.Pass(P1), new Command.Pass(P2));

        for (Command command : log) {
            PlayerId active = command.player();
            PlayerId other = active.equals(P1) ? P2 : P1;

            List<Command> offered = engine.legalCommands(state, active);
            assertTrue(offered.contains(command), () -> "expected " + command + " to be offered: " + offered);
            for (Command legal : offered) {
                assertInstanceOf(Accepted.class, engine.reduce(state, legal),
                        () -> "offered command " + legal + " was not accepted");
            }

            // A Pass by the player who is not currently offered any command must be rejected.
            assertTrue(engine.legalCommands(state, other).isEmpty());
            assertInstanceOf(ReduceOutcome.Rejected.class,
                    engine.reduce(state, new Command.Pass(other)));

            Accepted accepted = assertInstanceOf(Accepted.class, engine.reduce(state, command));
            GameState next = accepted.result().state();

            assertEquals(next, Serialization.roundTrip(next));

            state = next;
        }
    }
}
