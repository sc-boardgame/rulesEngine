package engine.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code GameState.newGame} (M6.2, docs/plans/m6-setup-galaxy-plan.md's Finding 1/Decision 4): the
 * bootstrap factory's own direct unit tests, independent of whether any {@code decide}/{@code
 * apply} call ever touches the result — mirrors {@code Rng#seeded}'s "pure factory" testing bar.
 * Spot-checks 2 and 5 players (docs/plans/m6-setup-galaxy-plan.md Decision 5), not the full 2–6
 * range.
 */
class GameStateNewGameTest {

    @Test
    void producesAContentFreePreGameStateForTwoPlayers() {
        PVector<PlayerId> players = TreePVector.from(List.of(new PlayerId("player1"), new PlayerId("player2")));
        Ruleset ruleset = new Ruleset(false, HashTreePSet.empty());

        GameState state = GameState.newGame(players, ruleset, 7L);

        assertEquals(1, state.flow().round());
        assertEquals(new PlayerId("player1"), state.flow().firstPlayer());
        assertEquals(players, state.flow().turnOrder());
        assertEquals(1, state.flow().stack().size());
        Frame.SetupFrame setupFrame = assertInstanceOf(Frame.SetupFrame.class, state.flow().stack().get(0));
        assertEquals(SetupStep.DETERMINE_FIRST_PLAYER, setupFrame.step());
        assertEquals(Rng.seeded(7L), state.rng());
        assertEquals(ruleset, state.ruleset());

        assertTrue(state.players().isEmpty());
        assertTrue(state.planets().isEmpty());
        assertTrue(state.routes().isEmpty());
        assertTrue(state.units().isEmpty());
        assertTrue(state.orders().isEmpty());
        assertTrue(state.orderStacks().isEmpty());
        assertTrue(state.bases().isEmpty());
        assertTrue(state.transports().isEmpty());
        assertTrue(state.resourceCards().isEmpty());
        assertTrue(state.eventCards().isEmpty());
        assertTrue(state.eventDeck().isEmpty());
    }

    @Test
    void producesAContentFreePreGameStateForFivePlayers() {
        PVector<PlayerId> players = TreePVector.from(List.of(
                new PlayerId("player1"), new PlayerId("player2"), new PlayerId("player3"),
                new PlayerId("player4"), new PlayerId("player5")));
        Ruleset ruleset = new Ruleset(false, HashTreePSet.empty());

        GameState state = GameState.newGame(players, ruleset, 99L);

        assertEquals(new PlayerId("player1"), state.flow().firstPlayer());
        assertEquals(players, state.flow().turnOrder());
        Frame.SetupFrame setupFrame = assertInstanceOf(Frame.SetupFrame.class, state.flow().stack().get(0));
        assertEquals(SetupStep.DETERMINE_FIRST_PLAYER, setupFrame.step());
        assertTrue(state.players().isEmpty());
    }

    @Test
    void rejectsAnEmptyPlayerList() {
        assertThrows(IllegalArgumentException.class,
                () -> GameState.newGame(TreePVector.empty(), new Ruleset(false, HashTreePSet.empty()), 0L));
    }
}
