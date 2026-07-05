package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.state.GameState;
import engine.state.GameStateFixtures;
import engine.state.PlayerId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * M2 exit criterion (implementation-plan.md): a command flows through {@code reduce} ({@code
 * decide} then {@code apply}), mutates state functionally, emits a typed event, and the flow
 * stack advances/pops correctly; a replay test folds a 2-command log to a known final state.
 * Also the {@code legalCommands} accept/offer round-trip property and the "state stays
 * serializable-and-reloadable after every command" property (CLAUDE.md layered tests).
 */
class EngineTest {

    private final Engine engine = new EngineImpl();

    @Test
    void passFlowsThroughReduceAdvancesTheStackAndEmitsAnEvent() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // stack: PlanningFrame(pending=[RAYNOR])

        ReduceResult result = engine.reduce(state, new Command.Pass(GameStateFixtures.RAYNOR));

        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class, result);
        assertEquals(List.of(new Event.PlayerPassed(GameStateFixtures.RAYNOR)), reduced.events());
        assertTrue(reduced.state().flow().stack().isEmpty());
        assertNotSame(state, reduced.state());
    }

    @Test
    void anIllegalPassIsRefusedWithTheTypedRejection() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // stack: PlanningFrame(pending=[RAYNOR])

        ReduceResult result = engine.reduce(state, new Command.Pass(GameStateFixtures.KERRIGAN));

        ReduceResult.Refused refused = assertInstanceOf(ReduceResult.Refused.class, result);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN),
                refused.rejection());
    }

    @Test
    void legalCommandsOffersExactlyWhatDecideWouldAccept() {
        for (GameState state : List.of(GameStateFixtures.twoPlayerRoundStart(), GameStateFixtures.twoPlayerMidGame())) {
            for (PlayerId player : List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)) {
                List<Command> offered = engine.legalCommands(state, player);

                for (Command command : offered) {
                    assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, command),
                            "every command legalCommands offers must be accepted by reduce");
                }
                if (offered.isEmpty()) {
                    assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, new Command.Pass(player)),
                            "a command legalCommands did not offer must not be accepted by reduce");
                } else {
                    assertEquals(List.of(new Command.Pass(player)), offered);
                }
            }
        }
    }

    @Test
    void stateStaysSerializableAndReloadableAfterReduce() {
        GameState state = GameStateFixtures.twoPlayerMidGame();

        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.Pass(GameStateFixtures.RAYNOR)));

        GameState restored = roundTrip(reduced.state());
        assertEquals(reduced.state(), restored);
    }

    @Test
    void aTwoCommandLogFoldsToAKnownFinalState() {
        GameState state = GameStateFixtures.twoPlayerRoundStart(); // stack: empty

        ReduceResult.Reduced afterKerrigan = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.Pass(GameStateFixtures.KERRIGAN)));
        assertEquals(1, afterKerrigan.state().flow().stack().size());

        ReduceResult.Reduced afterRaynor = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(afterKerrigan.state(), new Command.Pass(GameStateFixtures.RAYNOR)));

        GameState expected = GameStateFixtures.twoPlayerRoundStart(); // flow stack empty, same as round start
        assertEquals(expected.flow(), afterRaynor.state().flow());
        assertEquals(
                List.of(new Event.PlayerPassed(GameStateFixtures.KERRIGAN)),
                afterKerrigan.events());
        assertEquals(
                List.of(new Event.PlayerPassed(GameStateFixtures.RAYNOR)),
                afterRaynor.events());
    }

    private static GameState roundTrip(GameState state) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(state);
            }
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (GameState) in.readObject();
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError("GameState failed to round-trip through serialization", e);
        }
    }
}
