package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.ModuleDefId;
import engine.catalog.Race;
import engine.state.BaseId;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.InstallationId;
import engine.state.ModuleType;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.UNIT_BG_050} (gap-fix, docs/plans/gap-fix-component-count-limits-plan.md Step 1):
 * direct unit tests of {@link ComponentLimitQuery}'s pure counting functions, mirroring {@code
 * WinQueryTest}'s style. Every {@code *InPlay} count is computed live off state — a
 * destroyed-then-recounted case proves capacity really does reopen for free, the same way {@code
 * ConstructionQuery#unitCountInArea} already does for area occupancy.
 */
class ComponentLimitQueryTest {

    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final GameState ANY_GAME = new GameStateBuilder().firstPlayer(KERRIGAN).turnOrder(KERRIGAN).build();
    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    // Printed physical component counts, read straight off the catalog rather than restated —
    // named here purely for readability at each call site below.
    private static final int WORKER_COMPONENT_LIMIT = CATALOG.workers().get(Race.ZERG).componentCount();
    private static final int BASE_COMPONENT_LIMIT = CATALOG.bases().get(Race.ZERG).componentCount();
    private static final int TRANSPORT_COMPONENT_LIMIT = CATALOG.transports().get(Race.ZERG).componentCount();
    private static final int AIR_SUPPORT_MODULE_LIMIT =
            CATALOG.modules().get(new ModuleDefId(Race.ZERG, ModuleType.AIR_SUPPORT)).componentCount();
    private static final int RESEARCH_AND_DEVELOPMENT_MODULE_LIMIT =
            CATALOG.modules().get(new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT)).componentCount();
    private static final int TERRAN_SUPPLY_MODULE_LIMIT =
            CATALOG.modules().get(new ModuleDefId(Race.TERRAN, ModuleType.SUPPLY)).componentCount();
    private static final int PROTOSS_SUPPLY_MODULE_LIMIT =
            CATALOG.modules().get(new ModuleDefId(Race.PROTOSS, ModuleType.SUPPLY)).componentCount();
    private static final int ZERGLING_COMPONENT_LIMIT = CATALOG.units().get(CatalogFixtures.ZERG_ZERGLING).componentCount();
    private static final int HYDRALISK_COMPONENT_LIMIT = CATALOG.units().get(CatalogFixtures.ZERG_HYDRALISK).componentCount();
    private static final int MARINE_COMPONENT_LIMIT = CATALOG.units().get(CatalogFixtures.TERRAN_MARINE).componentCount();

    private static Player kerrigan(WorkerPool pool, PMap<ModuleType, Integer> moduleCounts) {
        return new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, pool,
                HashTreePMap.empty(), moduleCounts, TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    @Test
    void workersInPlaySumsAvailableUnavailableAndWorking() {
        WorkerPool pool = new WorkerPool(3, 2, HashTreePMap.singleton(
                new ResourceCardId.PermanentResourceId(KERRIGAN, 0), 4));
        Player player = kerrigan(pool, HashTreePMap.empty());

        assertEquals(9, ComponentLimitQuery.workersInPlay(player));
    }

    @Test
    void workerComponentLimitReadsThePlayersRaceFromCatalog() {
        Player player = kerrigan(new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty());

        assertEquals(WORKER_COMPONENT_LIMIT, ComponentLimitQuery.workerComponentLimit(ANY_GAME, CATALOG, player));
    }

    @Test
    void basesInPlayCountsOnlyThisOwnersBasesAndDropsDestroyedOnes() {
        PlayerId raynor = GameStateFixtures.RAYNOR;
        GameState beforeDestruction = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, raynor)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .base(new BaseId(KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(KERRIGAN, 1), GameStateFixtures.PRIDEWATER, 1)
                .base(new BaseId(raynor, 0), GameStateFixtures.PRIDEWATER, 2)
                .build();
        assertEquals(2, ComponentLimitQuery.basesInPlay(beforeDestruction, KERRIGAN));

        // Same fixture with Kerrigan's base index 1 destroyed (never added) — live recount drops.
        GameState afterDestruction = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, raynor)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .base(new BaseId(KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(raynor, 0), GameStateFixtures.PRIDEWATER, 2)
                .build();
        assertEquals(1, ComponentLimitQuery.basesInPlay(afterDestruction, KERRIGAN));
    }

    @Test
    void baseComponentLimitReadsThePlayersRaceFromCatalog() {
        Player player = kerrigan(new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty());

        GameState state = new GameStateBuilder().firstPlayer(KERRIGAN).turnOrder(KERRIGAN).player(player).build();

        assertEquals(BASE_COMPONENT_LIMIT, ComponentLimitQuery.baseComponentLimit(state, CATALOG, player));
    }

    @Test
    void transportsInPlayCountsOnlyThisOwnersTransportsAndDropsDestroyedOnes() {
        PlayerId raynor = GameStateFixtures.RAYNOR;
        GameState beforeDestruction = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, raynor)
                .transport(new TransportId(KERRIGAN, 0), new RouteId(0))
                .transport(new TransportId(KERRIGAN, 1), new RouteId(1))
                .transport(new TransportId(raynor, 0), new RouteId(2))
                .build();
        assertEquals(2, ComponentLimitQuery.transportsInPlay(beforeDestruction, KERRIGAN));

        // Same fixture with Kerrigan's transport index 1 destroyed (never added) — live recount drops.
        GameState afterDestruction = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, raynor)
                .transport(new TransportId(KERRIGAN, 0), new RouteId(0))
                .transport(new TransportId(raynor, 0), new RouteId(2))
                .build();
        assertEquals(1, ComponentLimitQuery.transportsInPlay(afterDestruction, KERRIGAN));
    }

    @Test
    void transportComponentLimitReadsThePlayersRaceFromCatalog() {
        Player player = kerrigan(new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty());

        assertEquals(TRANSPORT_COMPONENT_LIMIT, ComponentLimitQuery.transportComponentLimit(ANY_GAME, CATALOG, player));
    }

    @Test
    void modulesInPlayReadsOnlyTheNamedType() {
        PMap<ModuleType, Integer> counts = HashTreePMap.<ModuleType, Integer>empty()
                .plus(ModuleType.RESEARCH_AND_DEVELOPMENT, 2)
                .plus(ModuleType.AIR_SUPPORT, 1);
        Player player = kerrigan(new WorkerPool(0, 0, HashTreePMap.empty()), counts);

        assertEquals(2, ComponentLimitQuery.modulesInPlay(player, ModuleType.RESEARCH_AND_DEVELOPMENT));
        assertEquals(1, ComponentLimitQuery.modulesInPlay(player, ModuleType.AIR_SUPPORT));
        assertEquals(0, ComponentLimitQuery.modulesInPlay(player, ModuleType.SUPPLY));
    }

    @Test
    void moduleComponentLimitReadsThePrintedPerTypePerRaceCount() {
        assertEquals(AIR_SUPPORT_MODULE_LIMIT, ComponentLimitQuery.moduleComponentLimit(
                CATALOG, new ModuleDefId(Race.ZERG, ModuleType.AIR_SUPPORT)));
        assertEquals(RESEARCH_AND_DEVELOPMENT_MODULE_LIMIT, ComponentLimitQuery.moduleComponentLimit(
                CATALOG, new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT)));
        assertEquals(TERRAN_SUPPLY_MODULE_LIMIT, ComponentLimitQuery.moduleComponentLimit(
                CATALOG, new ModuleDefId(Race.TERRAN, ModuleType.SUPPLY)));
        assertEquals(PROTOSS_SUPPLY_MODULE_LIMIT, ComponentLimitQuery.moduleComponentLimit(
                CATALOG, new ModuleDefId(Race.PROTOSS, ModuleType.SUPPLY)));
    }

    @Test
    void unitsInPlayCountsOnlyThisOwnersUnitsOfThisTypeAndDropsDestroyedOnes() {
        PlayerId raynor = GameStateFixtures.RAYNOR;
        GameState beforeDestruction = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, raynor)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), GameStateFixtures.PRIDEWATER, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_HYDRALISK, 0), GameStateFixtures.PRIDEWATER, 2)
                .unit(new UnitId(raynor, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 2)
                .build();
        assertEquals(2, ComponentLimitQuery.unitsInPlay(beforeDestruction, KERRIGAN, CatalogFixtures.ZERG_ZERGLING));
        assertEquals(1, ComponentLimitQuery.unitsInPlay(beforeDestruction, KERRIGAN, CatalogFixtures.ZERG_HYDRALISK));
        assertEquals(1, ComponentLimitQuery.unitsInPlay(beforeDestruction, raynor, CatalogFixtures.ZERG_ZERGLING));

        // Same fixture with Kerrigan's Zergling index 1 destroyed (never added) — live recount drops.
        GameState afterDestruction = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, raynor)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_HYDRALISK, 0), GameStateFixtures.PRIDEWATER, 2)
                .unit(new UnitId(raynor, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 2)
                .build();
        assertEquals(1, ComponentLimitQuery.unitsInPlay(afterDestruction, KERRIGAN, CatalogFixtures.ZERG_ZERGLING));
    }

    @Test
    void unitComponentLimitReadsThePrintedPerFactionFigureCount() {
        assertEquals(ZERGLING_COMPONENT_LIMIT, ComponentLimitQuery.unitComponentLimit(ANY_GAME, CATALOG, KERRIGAN, CatalogFixtures.ZERG_ZERGLING));
        assertEquals(HYDRALISK_COMPONENT_LIMIT, ComponentLimitQuery.unitComponentLimit(ANY_GAME, CATALOG, KERRIGAN, CatalogFixtures.ZERG_HYDRALISK));
        assertEquals(MARINE_COMPONENT_LIMIT, ComponentLimitQuery.unitComponentLimit(ANY_GAME, CATALOG, KERRIGAN, CatalogFixtures.TERRAN_MARINE));
    }

    /** {@code INST-BW-010}…{@code 050} (BW4.1): mirrors {@link #unitsInPlayCountsOnlyThisOwnersUnitsOfThisTypeAndDropsDestroyedOnes}. */
    @Test
    void installationsInPlayCountsOnlyThisOwnersInstallationsOfThisTypeAndDropsDestroyedOnes() {
        PlayerId raynor = GameStateFixtures.RAYNOR;
        GameState beforeDestruction = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, raynor)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .installation(
                        new InstallationId(KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER, 0),
                        GameStateFixtures.PRIDEWATER, 0)
                .installation(
                        new InstallationId(KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER, 1),
                        GameStateFixtures.PRIDEWATER, 1)
                .installation(
                        new InstallationId(raynor, CatalogFixtures.INFESTED_COMMAND_CENTER, 0),
                        GameStateFixtures.PRIDEWATER, 2)
                .build();
        assertEquals(2, ComponentLimitQuery.installationsInPlay(
                beforeDestruction, KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER));
        assertEquals(1, ComponentLimitQuery.installationsInPlay(
                beforeDestruction, raynor, CatalogFixtures.INFESTED_COMMAND_CENTER));

        // Same fixture with Kerrigan's installation index 1 destroyed (never added) — live recount drops.
        GameState afterDestruction = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, raynor)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .installation(
                        new InstallationId(KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER, 0),
                        GameStateFixtures.PRIDEWATER, 0)
                .installation(
                        new InstallationId(raynor, CatalogFixtures.INFESTED_COMMAND_CENTER, 0),
                        GameStateFixtures.PRIDEWATER, 2)
                .build();
        assertEquals(1, ComponentLimitQuery.installationsInPlay(
                afterDestruction, KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER));
    }

    @Test
    void installationComponentLimitReadsThePrintedPerTypeTokenCount() {
        assertEquals(
                CATALOG.installations().get(CatalogFixtures.INFESTED_COMMAND_CENTER).componentCount(),
                ComponentLimitQuery.installationComponentLimit(CATALOG, CatalogFixtures.INFESTED_COMMAND_CENTER));
    }

    /** {@code RuleId.KEY_BW_260}: a derived count, keyed on the current controller, not the original owner. */
    @Test
    void mindControlledUnitsInPlayCountsOnlyThisControllersMindControlledUnits() {
        PlayerId raynor = GameStateFixtures.RAYNOR;
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, raynor)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .mindControlledUnit(
                        new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0), GameStateFixtures.PRIDEWATER, 0, KERRIGAN)
                .mindControlledUnit(
                        new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 1), GameStateFixtures.PRIDEWATER, 1, KERRIGAN)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 2)
                .build();

        assertEquals(2, ComponentLimitQuery.mindControlledUnitsInPlay(state, KERRIGAN));
        assertEquals(0, ComponentLimitQuery.mindControlledUnitsInPlay(state, raynor));
    }

    /**
     * {@code RuleId.KEY_BW_260}/{@code UNIT_BG_050}: {@link ComponentLimitQuery#unitsInPlay} is the
     * one physical-component count that stays keyed on the <em>original</em> owner even once a unit
     * is mind-controlled — the mirror image of {@link
     * #mindControlledUnitsInPlayCountsOnlyThisControllersMindControlledUnits}'s controller-keyed count.
     */
    @Test
    void unitsInPlayStillCountsAMindControlledUnitForItsOriginalOwner() {
        PlayerId raynor = GameStateFixtures.RAYNOR;
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, raynor)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .mindControlledUnit(
                        new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0), GameStateFixtures.PRIDEWATER, 0, KERRIGAN)
                .build();

        assertEquals(1, ComponentLimitQuery.unitsInPlay(state, raynor, CatalogFixtures.TERRAN_MARINE));
        assertEquals(0, ComponentLimitQuery.unitsInPlay(state, KERRIGAN, CatalogFixtures.TERRAN_MARINE));
    }
}
