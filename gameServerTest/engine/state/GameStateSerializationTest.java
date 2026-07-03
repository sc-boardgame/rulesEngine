package engine.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

/**
 * The M1 exit criterion: a realistic two-player mid-game state can be built and round-trips
 * through serialization unchanged (implementation-plan.md M1). Proves the non-negotiable
 * "serializable snapshot" property (architecture.md §1) on the whole {@link GameState}, not just
 * on individual shapes.
 */
class GameStateSerializationTest {

    @Test
    void twoPlayerMidGameRoundTripsWholeState() {
        GameState state = GameStateBuilder.twoPlayerMidGame();
        GameState copy = Serialization.roundTrip(state);
        assertEquals(state, copy, "full GameState must survive serialize -> deserialize by value");
        assertNotSame(state, copy);
    }

    @Test
    void fixtureIsInternallyCoherent() {
        GameState state = GameStateBuilder.twoPlayerMidGame();
        Entities e = state.entities();

        assertEquals(2, e.players().size());
        assertEquals(2, e.planets().size());
        assertEquals(4, e.areas().size());
        // Order stack on a planet, bottom-first (PLAN-BG-080): o1 at index 0, o2 (top) last.
        assertEquals(new OrderId("o1"), e.orderStacks().get(new PlanetId("char")).orders().get(0));
        assertEquals(Phase.PLANNING, state.flow().phase());
        assertEquals(new PlayerId("p1"), state.flow().activePlayer());
    }

    @Test
    void nullableResourceCardFieldsAreCarriedThroughSerialization() {
        GameState copy = Serialization.roundTrip(GameStateBuilder.twoPlayerMidGame());
        // Permanent resource: not tied to an area (CORE-BG-150 / RES-BG-060) -> area is null.
        ResourceCard permanent = copy.entities().resourceCards().get(new ResourceCardId("rc-perm-p1"));
        assertNull(permanent.area());
        assertSame(Boolean.TRUE, Boolean.valueOf(permanent.permanent()));
        // Unclaimed card: no owner.
        ResourceCard unclaimed = copy.entities().resourceCards().get(new ResourceCardId("rc-aiur2"));
        assertNull(unclaimed.owner());
    }
}
