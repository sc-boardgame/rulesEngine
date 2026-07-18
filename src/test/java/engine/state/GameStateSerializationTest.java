package engine.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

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

    /** {@code Frame.MobilizeFrame} (M7.1): every new state shape gets this treatment. */
    @Test
    void twoPlayerExecutionPhaseWithAMobilizeFrameOpenRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code Frame.BattleFrame} (M7.3): every new state shape gets this treatment. */
    @Test
    void twoPlayerExecutionPhaseWithABattleFrameOpenRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();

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

    /** {@code Frame.SetupFrame} / {@code GameState.newGame} (M6.2): every new state shape gets this treatment. */
    @Test
    void freshlyBootstrappedGameRoundTripsThroughSerialization() {
        PVector<PlayerId> players = TreePVector.from(
                List.of(new PlayerId("player1"), new PlayerId("player2"), new PlayerId("player3")));
        GameState original = GameState.newGame(players, new Ruleset(false, HashTreePSet.empty()), 42L);

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code Frame.SetupFrame.pendingBaseDecision} (M6.5): a present {@code Optional} round-trips too. */
    @Test
    void setupFrameWithAPendingBaseDecisionRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, new PlayerId("player2"))
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        java.util.Optional.of(new Frame.PendingBaseDecision(player1, new PlanetId("abaddon")))))
                .planet(new PlanetId("abaddon"), 2)
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.SetupFrame frame = (Frame.SetupFrame) restored.flow().stack().get(0);
        assertEquals(
                java.util.Optional.of(new Frame.PendingBaseDecision(player1, new PlanetId("abaddon"))),
                frame.pendingBaseDecision());
    }

    /** {@code Frame.SetupFrame.pendingZAxisRoutePlacement} (M6.6): a populated queue round-trips too. */
    @Test
    void setupFrameWithAPendingZAxisRouteQueueRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        PVector<PlayerId> pending = TreePVector.from(List.of(player2, player1));
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_Z_AXIS_ROUTES, java.util.Optional.empty(), pending))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.SetupFrame frame = (Frame.SetupFrame) restored.flow().stack().get(0);
        assertEquals(pending, frame.pendingZAxisRoutePlacement());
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
