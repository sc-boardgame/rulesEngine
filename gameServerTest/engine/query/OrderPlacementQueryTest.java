package engine.query;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CatalogFixtures;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.PlanetId;
import engine.state.UnitId;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@code RuleId.PLAN_BG_040} via {@link OrderPlacementQuery}: friendly presence
 * ({@code RuleId.CORE_BG_030}) and adjacency ({@code RuleId.CORE_BG_050}).
 */
class OrderPlacementQueryTest {

    @Test
    void aPlayerHasFriendlyPresenceOnAPlanetWithHisOwnBase() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        assertTrue(OrderPlacementQuery.hasFriendlyPresence(state, GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR));
        assertFalse(OrderPlacementQuery.hasFriendlyPresence(state, GameStateFixtures.RAYNOR, GameStateFixtures.CHAR));
    }

    @Test
    void mayPlaceOrderOnAPlanetWithFriendlyPresence() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        assertTrue(OrderPlacementQuery.mayPlaceOrder(state, GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR));
    }

    @Test
    void mayPlaceOrderOnAPlanetAdjacentToFriendlyPresence() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        // Kerrigan has no unit/base on Tarsonis, but it's route-connected to her home planet Char.
        assertTrue(OrderPlacementQuery.mayPlaceOrder(state, GameStateFixtures.KERRIGAN, GameStateFixtures.TARSONIS));
    }

    @Test
    void mayNotPlaceOrderOnAnUnreachablePlanet() {
        PlanetId marSara = new PlanetId("mar_sara");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.CHAR, 3)
                .planet(marSara, 2)
                .unit(new UnitId(CatalogFixtures.ZERG_ZERGLING, 0),
                        GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR, 0)
                .build();

        assertFalse(OrderPlacementQuery.mayPlaceOrder(state, GameStateFixtures.KERRIGAN, marSara));
    }
}
