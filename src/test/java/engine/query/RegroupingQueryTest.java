package engine.query;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CatalogFixtures;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.InstallationId;
import engine.state.PlayerId;
import org.junit.jupiter.api.Test;

/**
 * {@code RuleId.INST_BW_030} (F8 audit, BW4.3): direct unit tests proving an installation-only
 * area is controlled by its owner exactly like a base-only one — {@link
 * RegroupingQuery#controlsArea}/{@link RegroupingQuery#isEmptyArea} widened to recognize
 * installations, mirroring {@code ConstructionQueryTest}'s style.
 */
class RegroupingQueryTest {

    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;

    private static GameState stateWithInstallation(PlayerId owner) {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .installation(
                        new InstallationId(owner, CatalogFixtures.INFESTED_COMMAND_CENTER, 0),
                        GameStateFixtures.PRIDEWATER, 0)
                .build();
    }

    @Test
    void anInstallationOnlyAreaIsControlledByItsOwner() {
        GameState state = stateWithInstallation(KERRIGAN);

        assertTrue(RegroupingQuery.hasFriendlyPresenceInArea(state, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
        assertTrue(RegroupingQuery.controlsArea(state, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void anInstallationOnlyAreaIsNotControlledByAnyoneElse() {
        GameState state = stateWithInstallation(RAYNOR);

        assertFalse(RegroupingQuery.hasFriendlyPresenceInArea(state, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
        assertFalse(RegroupingQuery.controlsArea(state, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void anInstallationOnlyAreaIsNeverEmpty() {
        GameState state = stateWithInstallation(KERRIGAN);

        assertFalse(RegroupingQuery.isEmptyArea(state, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void anAreaWithNoUnitBaseOrInstallationIsEmpty() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .build();

        assertTrue(RegroupingQuery.isEmptyArea(state, GameStateFixtures.PRIDEWATER, 0));
    }

    /**
     * {@code RuleId.INST_BW_020} (F8 audit, BW4.3): unlike {@link #hasFriendlyPresenceInArea}/
     * {@link #controlsArea}/{@link #isEmptyArea}, {@link RegroupingQuery#hasFriendlyBaseOnPlanet}
     * deliberately stays base-only — an installation doesn't function as a base (no resource
     * yield, no transport support), so a player holding only an installation on a planet has no
     * friendly base there at all.
     */
    @Test
    void hasFriendlyBaseOnPlanetIsNotSatisfiedByAnInstallationAlone() {
        GameState state = stateWithInstallation(KERRIGAN);

        assertFalse(RegroupingQuery.hasFriendlyBaseOnPlanet(state, KERRIGAN, GameStateFixtures.PRIDEWATER));
    }
}
