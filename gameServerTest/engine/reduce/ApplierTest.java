package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.event.Event;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateFixtures;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * Apply-fold tests (CLAUDE.md layered tests, architecture.md §3.1): given a state and an event,
 * {@link Applier#apply} produces exactly the expected next state, independent of whether {@link
 * Decider#decide} would ever legally produce that event. Covers {@code Applier}'s ownership of
 * every push/pop/rewrite of the {@code Flow} stack for {@code PlayerPassed}.
 */
class ApplierTest {

    @Test
    void firstPassOfTheRoundPushesAPlanningFrameWithEveryOtherPlayerPending() {
        GameState state = GameStateFixtures.twoPlayerRoundStart(); // stack: empty

        GameState next = Applier.apply(state, new Event.PlayerPassed(GameStateFixtures.KERRIGAN));

        assertEquals(1, next.flow().stack().size());
        Frame.PlanningFrame frame = (Frame.PlanningFrame) next.flow().stack().get(0);
        assertEquals(TreePVector.singleton(GameStateFixtures.RAYNOR), frame.pending());
    }

    @Test
    void lastPendingPlayerPassingPopsThePlanningFrame() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // stack: PlanningFrame(pending=[RAYNOR])

        GameState next = Applier.apply(state, new Event.PlayerPassed(GameStateFixtures.RAYNOR));

        assertTrue(next.flow().stack().isEmpty());
    }

    @Test
    void applyNeverMutatesTheInputState() {
        GameState state = GameStateFixtures.twoPlayerMidGame();
        Frame originalStack = state.flow().stack().get(0);

        Applier.apply(state, new Event.PlayerPassed(GameStateFixtures.RAYNOR));

        assertEquals(originalStack, state.flow().stack().get(0));
    }

    @Test
    void applyLeavesEveryOtherFieldOfStateUntouched() {
        GameState state = GameStateFixtures.twoPlayerMidGame();

        GameState next = Applier.apply(state, new Event.PlayerPassed(GameStateFixtures.RAYNOR));

        assertEquals(state.rng(), next.rng());
        assertEquals(state.ruleset(), next.ruleset());
        assertEquals(state.players(), next.players());
        assertEquals(state.units(), next.units());
        assertEquals(state.orders(), next.orders());
    }
}
