package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CatalogFixtures;
import engine.state.BaseId;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.InstallationId;
import engine.state.PlayerId;
import engine.state.UnitId;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * {@code RuleId.INST_BW_010} (BW4.1): direct unit tests of {@link
 * ConstructionQuery#hasBaseOrInstallationInArea} — no producer wires this check into any {@code
 * Decider} yet (BW4.4's own job), so it is exercised standalone here, mirroring {@code
 * ComponentLimitQueryTest}'s style. Also {@code RuleId.INST_BW_030} (F8, BW4.3): {@link
 * ConstructionQuery#isEnemyArea}/{@link ConstructionQuery#otherControllerInArea} widened to
 * recognize an installation-only enemy area.
 */
class ConstructionQueryTest {

    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;

    @Test
    void emptyAreaHasNeitherABaseNorAnInstallation() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .build();

        assertFalse(ConstructionQuery.hasBaseOrInstallationInArea(state, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void aBaseInTheAreaCountsRegardlessOfOwner() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .base(new BaseId(RAYNOR, 0), GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertTrue(ConstructionQuery.hasBaseOrInstallationInArea(state, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void anInstallationInTheAreaCountsTheSameAsABase() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .installation(
                        new InstallationId(KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER, 0),
                        GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertTrue(ConstructionQuery.hasBaseOrInstallationInArea(state, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void aUnitAloneInTheAreaDoesNotCount() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertFalse(ConstructionQuery.hasBaseOrInstallationInArea(state, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void aBaseOrInstallationInADifferentAreaOfTheSamePlanetDoesNotCount() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .base(new BaseId(KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 1)
                .build();

        assertFalse(ConstructionQuery.hasBaseOrInstallationInArea(state, GameStateFixtures.PRIDEWATER, 0));
    }

    /** {@code RuleId.INST_BW_030} (F8, BW4.3): an enemy installation alone makes an area an enemy area. */
    @Test
    void anEnemyInstallationAloneMakesAnEnemyArea() {
        InstallationId raynorInstallation = new InstallationId(RAYNOR, CatalogFixtures.INFESTED_COMMAND_CENTER, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .installation(raynorInstallation, GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertTrue(ConstructionQuery.isEnemyArea(state, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
        assertEquals(
                Optional.of(RAYNOR),
                ConstructionQuery.otherControllerInArea(state, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
    }

    /** Mirrors {@link #anEnemyInstallationAloneMakesAnEnemyArea}: the installation's own owner sees no enemy area. */
    @Test
    void aFriendlyInstallationAloneIsNotAnEnemyArea() {
        InstallationId kerriganInstallation = new InstallationId(KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .installation(kerriganInstallation, GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertFalse(ConstructionQuery.isEnemyArea(state, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
        assertEquals(
                Optional.empty(),
                ConstructionQuery.otherControllerInArea(state, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
    }
}
