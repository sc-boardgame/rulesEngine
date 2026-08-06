package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.state.BaseId;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.InstallationId;
import engine.state.ModuleType;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RouteId;
import engine.state.TransportId;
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
    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    // A printed Assist unit (UnitDef.assist == true) — Protoss Arbiter, a base-game one so the
    // Assist-module tests below don't need broodWar(true) at all.
    private static final UnitId ARBITER = new UnitId(KERRIGAN, CatalogFixtures.PROTOSS_ARBITER, 0);
    private static final UnitId ZEALOT = new UnitId(KERRIGAN, CatalogFixtures.PROTOSS_ZEALOT, 0);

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

    /**
     * {@code RuleId.KEY_BW_260} (Mind Control, docs/brood-war-plan.md §3 Decision D5): a unit
     * mind-controlled by {@code KERRIGAN} counts as {@code KERRIGAN}'s own for area control — its
     * original owner, {@code RAYNOR}, sees the same area as enemy-occupied, exactly the mirror
     * image {@link ConstructionQuery#controllerOf} (via {@code engine.query.UnitQuery}) exists for.
     */
    @Test
    void aMindControlledUnitCountsForItsControllerNotItsOriginalOwnerInAreaControl() {
        UnitId stolenMarine = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .mindControlledUnit(stolenMarine, GameStateFixtures.PRIDEWATER, 0, KERRIGAN)
                .build();

        assertTrue(ConstructionQuery.hasFriendlyUnitInArea(state, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
        assertFalse(ConstructionQuery.hasFriendlyUnitInArea(state, RAYNOR, GameStateFixtures.PRIDEWATER, 0));
        assertFalse(ConstructionQuery.isEnemyArea(state, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
        assertTrue(ConstructionQuery.isEnemyArea(state, RAYNOR, GameStateFixtures.PRIDEWATER, 0));
    }

    /**
     * {@code RuleId.MOD_BW_130} (BW7.2, Assist module): direct unit tests of {@link
     * ConstructionQuery#assistModuleOwned}/{@link ConstructionQuery#assistModuleDiscount}/{@link
     * ConstructionQuery#effectiveUnitCountInArea}/{@link
     * ConstructionQuery#effectiveOwnUnitCountInAreaExcluding} — the shared query every fan-out
     * {@code Decider} site consults, mirroring {@code ComponentLimitQueryTest}'s standalone style.
     */
    @Test
    void assistModuleOwnedIsFalseWithoutTheModuleBuilt() {
        assertFalse(ConstructionQuery.assistModuleOwned(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.TASSADAR)));
    }

    @Test
    void assistModuleOwnedIsTrueWithTheModuleBuilt() {
        assertTrue(ConstructionQuery.assistModuleOwned(
                PlaytestFixtures.withModule(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.TASSADAR), ModuleType.ASSIST)));
    }

    @Test
    void assistModuleDiscountIsZeroWithoutTheModuleEvenWithAResidentAssistUnit() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.TASSADAR))
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(ARBITER, GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertEquals(0, ConstructionQuery.assistModuleDiscount(state, CATALOG, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void assistModuleDiscountIsZeroWithTheModuleButNoResidentAssistUnit() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.withModule(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.TASSADAR), ModuleType.ASSIST))
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(ZEALOT, GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertEquals(0, ConstructionQuery.assistModuleDiscount(state, CATALOG, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void assistModuleDiscountIsOneWithTheModuleAndAResidentAssistUnit() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.withModule(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.TASSADAR), ModuleType.ASSIST))
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(ARBITER, GameStateFixtures.PRIDEWATER, 0)
                .unit(ZEALOT, GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertEquals(1, ConstructionQuery.assistModuleDiscount(state, CATALOG, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
    }

    /** An opponent's own Assist unit never discounts {@code player}'s own occupancy check. */
    @Test
    void assistModuleDiscountIgnoresAnotherPlayersAssistUnit() {
        UnitId enemyArbiter = new UnitId(RAYNOR, CatalogFixtures.PROTOSS_ARBITER, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.withModule(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.TASSADAR), ModuleType.ASSIST))
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(enemyArbiter, GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertEquals(0, ConstructionQuery.assistModuleDiscount(state, CATALOG, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void effectiveUnitCountInAreaSubtractsTheDiscount() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.withModule(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.TASSADAR), ModuleType.ASSIST))
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(ARBITER, GameStateFixtures.PRIDEWATER, 0)
                .unit(ZEALOT, GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertEquals(1, ConstructionQuery.effectiveUnitCountInArea(state, CATALOG, KERRIGAN, GameStateFixtures.PRIDEWATER, 0));
    }

    @Test
    void effectiveOwnUnitCountInAreaExcludingSubtractsTheDiscount() {
        UnitId secondZealot = new UnitId(KERRIGAN, CatalogFixtures.PROTOSS_ZEALOT, 1);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.withModule(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.TASSADAR), ModuleType.ASSIST))
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(ARBITER, GameStateFixtures.PRIDEWATER, 0)
                .unit(ZEALOT, GameStateFixtures.PRIDEWATER, 0)
                .build();

        // Excluding ZEALOT itself (as if it's the unit being moved into its own area): 2 raw
        // (ARBITER, ZEALOT) - 1 excluded - 1 discount = 0.
        assertEquals(0, ConstructionQuery.effectiveOwnUnitCountInAreaExcluding(
                state, CATALOG, KERRIGAN, GameStateFixtures.PRIDEWATER, 0, ZEALOT));
        // Excluding an unrelated unit not in the area at all: 2 raw - 0 excluded - 1 discount = 1.
        assertEquals(1, ConstructionQuery.effectiveOwnUnitCountInAreaExcluding(
                state, CATALOG, KERRIGAN, GameStateFixtures.PRIDEWATER, 0, secondZealot));
    }

    /**
     * {@code RuleId.MOD_BW_140} (BW7.3, Offensive module): direct unit tests of {@link
     * ConstructionQuery#offensiveModuleOwned}/{@link ConstructionQuery#ownTransportOnRoute} —
     * mirrors the Assist module's own standalone style above.
     */
    @Test
    void offensiveModuleOwnedIsFalseWithoutTheModuleBuilt() {
        assertFalse(ConstructionQuery.offensiveModuleOwned(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.TASSADAR)));
    }

    @Test
    void offensiveModuleOwnedIsTrueWithTheModuleBuilt() {
        assertTrue(ConstructionQuery.offensiveModuleOwned(PlaytestFixtures.withModule(
                PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.TASSADAR), ModuleType.OFFENSIVE)));
    }

    @Test
    void ownTransportOnRouteIsEmptyWithNoTransportThere() {
        RouteId route = new RouteId(0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .build();

        assertEquals(Optional.empty(), ConstructionQuery.ownTransportOnRoute(state, KERRIGAN, route));
    }

    @Test
    void ownTransportOnRouteFindsTheSingleOwnedTransport() {
        RouteId route = new RouteId(0);
        TransportId transport = new TransportId(KERRIGAN, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .transport(transport, route)
                .build();

        assertEquals(Optional.of(transport), ConstructionQuery.ownTransportOnRoute(state, KERRIGAN, route));
    }

    /**
     * Two of {@code KERRIGAN}'s own transports share {@code route} — fungible tokens with nothing
     * distinguishing them, so the pick is deterministic (lowest index) rather than a player choice.
     */
    @Test
    void ownTransportOnRoutePicksTheLowestIndexAmongSeveralOwnedTransports() {
        RouteId route = new RouteId(0);
        TransportId first = new TransportId(KERRIGAN, 0);
        TransportId second = new TransportId(KERRIGAN, 1);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .transport(second, route)
                .transport(first, route)
                .build();

        assertEquals(Optional.of(first), ConstructionQuery.ownTransportOnRoute(state, KERRIGAN, route));
    }

    @Test
    void ownTransportOnRouteIgnoresAnotherPlayersTransportOnTheSameRoute() {
        RouteId route = new RouteId(0);
        TransportId raynorTransport = new TransportId(RAYNOR, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .transport(raynorTransport, route)
                .build();

        assertEquals(Optional.empty(), ConstructionQuery.ownTransportOnRoute(state, KERRIGAN, route));
    }
}
