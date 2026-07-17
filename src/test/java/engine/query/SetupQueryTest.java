package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Faction;
import engine.state.BuildingType;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.WorkerPool;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.SET_BG_020} (M6.3): {@link SetupQuery}'s derived Choose-Factions turn facts —
 * tested directly, since these are pure query calculations, not command dispatch. {@code
 * SetupDeciderTest} proves {@code SetupDecider} actually calls into these.
 */
class SetupQueryTest {

    private static final PlayerId PLAYER_1 = new PlayerId("player1");
    private static final PlayerId PLAYER_2 = new PlayerId("player2");
    private static final PlayerId PLAYER_3 = new PlayerId("player3");

    private static Player player(PlayerId id, Faction faction) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false);
    }

    @Test
    void currentFactionChooserIsFirstPlayerWhenNobodyHasChosenYet() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2, PLAYER_3)
                .build();

        assertEquals(Optional.of(PLAYER_1), SetupQuery.currentFactionChooser(state));
    }

    @Test
    void currentFactionChooserSkipsSeatsThatHaveAlreadyChosen() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2, PLAYER_3)
                .player(player(PLAYER_1, Faction.OVERMIND))
                .build();

        assertEquals(Optional.of(PLAYER_2), SetupQuery.currentFactionChooser(state));
    }

    @Test
    void currentFactionChooserRespectsSeatingOrderRotatedToFirstPlayer() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_2)
                .turnOrder(PLAYER_1, PLAYER_2, PLAYER_3)
                .build();

        assertEquals(Optional.of(PLAYER_2), SetupQuery.currentFactionChooser(state));
    }

    @Test
    void currentFactionChooserIsEmptyOnceEverySeatHasChosen() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .build();

        assertEquals(Optional.empty(), SetupQuery.currentFactionChooser(state));
    }

    @Test
    void isFactionClaimedIsFalseUntilSomeoneChoosesIt() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .build();

        assertFalse(SetupQuery.isFactionClaimed(state, Faction.OVERMIND));
    }

    @Test
    void isFactionClaimedIsTrueOnceAPlayerHasChosenIt() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .player(player(PLAYER_1, Faction.OVERMIND))
                .build();

        assertTrue(SetupQuery.isFactionClaimed(state, Faction.OVERMIND));
        assertFalse(SetupQuery.isFactionClaimed(state, Faction.KERRIGAN));
    }
}
