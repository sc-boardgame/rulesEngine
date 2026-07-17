package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;

import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.PlanetId;
import engine.state.PlayerId;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * {@link RoundQuery#seatingOrder}: {@code turnOrder} rotated to begin at {@code Flow.firstPlayer}
 * (docs/plans/m5-regrouping-plan.md Finding 1 — the fix for {@code Flow.firstPlayer} having been a fully
 * inert field through M1–M4).
 */
class RoundQueryTest {

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlayerId TASSADAR = new PlayerId("tassadar");
    private static final PlanetId PRIDEWATER = new PlanetId("char");

    @Test
    void seatingOrderIsUnchangedWhenFirstPlayerAlreadyLeadsTurnOrder() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .planet(PRIDEWATER, 3)
                .build();

        assertEquals(
                TreePVector.from(java.util.List.of(KERRIGAN, RAYNOR, TASSADAR)),
                RoundQuery.seatingOrder(state));
    }

    @Test
    void seatingOrderRotatesTurnOrderToStartAtFirstPlayer() {
        GameState state = new GameStateBuilder()
                .firstPlayer(TASSADAR)
                .turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .planet(PRIDEWATER, 3)
                .build();

        assertEquals(
                TreePVector.from(java.util.List.of(TASSADAR, KERRIGAN, RAYNOR)),
                RoundQuery.seatingOrder(state));
    }

    /** {@code RuleId.GAL_BG_070}: "the last player to place now places first, then continues counter-clockwise." */
    @Test
    void reverseSeatingOrderReversesSeatingOrder() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .planet(PRIDEWATER, 3)
                .build();

        assertEquals(
                TreePVector.from(java.util.List.of(TASSADAR, RAYNOR, KERRIGAN)),
                RoundQuery.reverseSeatingOrder(state));
    }

    @Test
    void reverseSeatingOrderRespectsFirstPlayerRotationFirst() {
        GameState state = new GameStateBuilder()
                .firstPlayer(TASSADAR)
                .turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .planet(PRIDEWATER, 3)
                .build();

        // seatingOrder is [TASSADAR, KERRIGAN, RAYNOR]; reversed is [RAYNOR, KERRIGAN, TASSADAR].
        assertEquals(
                TreePVector.from(java.util.List.of(RAYNOR, KERRIGAN, TASSADAR)),
                RoundQuery.reverseSeatingOrder(state));
    }
}
