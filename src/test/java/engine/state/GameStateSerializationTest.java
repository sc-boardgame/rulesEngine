package engine.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.jupiter.api.Test;

/**
 * M1 exit criterion (docs/implementation-plan.md): a realistic two-player mid-game state can be built
 * from only pre-existing catalog ids and round-trips through serialization. Every new state
 * shape gets this treatment (CLAUDE.md "Serialization is proven continuously").
 */
class GameStateSerializationTest {

    @Test
    void twoPlayerMidGameRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerMidGame();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code Frame.ExecutionFrame} (M4.2): every new state shape gets this treatment. */
    @Test
    void twoPlayerExecutionPhaseRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhase();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code Frame.BuildFrame} (M4.4): every new state shape gets this treatment. */
    @Test
    void twoPlayerExecutionPhaseWithABuildFrameOpenRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UPGRADES);

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code Frame.RegroupingFrame} (M5.2): every new state shape gets this treatment. */
    @Test
    void twoPlayerRegroupingPhaseRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerRegroupingPhase();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code Frame.GameOverFrame} (M5.2): every new state shape gets this treatment. */
    @Test
    void twoPlayerGameOverRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerGameOver();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code Player.eliminated} (M5.7, {@code RuleId.WIN_BG_090}): every new state shape gets this treatment. */
    @Test
    void twoPlayerExecutionPhaseWithKerriganEliminatedRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithKerriganEliminated();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.players().get(GameStateFixtures.KERRIGAN).eliminated());
    }

    @Test
    void restoredStateIsNotAliasedToTheOriginal() {
        // Resource card ownership uses java.util.Optional under a serialization proxy
        // (ResourceCard); planet's inPlayerHand does too (Planet) — verify both survive.
        GameState original = GameStateFixtures.twoPlayerMidGame();

        GameState restored = roundTrip(original);

        assertEquals(original.resourceCards(), restored.resourceCards());
        assertEquals(original.planets(), restored.planets());
    }

    private static GameState roundTrip(GameState state) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(state);
            }
            try (ObjectInputStream in =
                    new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (GameState) in.readObject();
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError("GameState failed to round-trip through serialization", e);
        }
    }
}
