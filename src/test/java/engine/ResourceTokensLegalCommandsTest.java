package engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.ResourceType;
import engine.command.Command;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.RES_BW_105} exit criterion (docs/brood-war-plan.md BW2): {@code legalCommands}
 * offers a token-assisted payment alongside the worker-only one whenever the acting player holds
 * resource tokens a cost can actually use.
 */
class ResourceTokensLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private final Engine engine = new EngineImpl(CATALOG);

    @Test
    void legalCommandsOffersATokenAssistedBuildWorkersAlongsideTheWorkerOnlyOne() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(order, kerrigan(3, HashTreePMap.singleton(ResourceType.MINERAL, 1)));

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        List<Command.BuildWorkers> buildWorkers = offered.stream()
                .filter(c -> c instanceof Command.BuildWorkers)
                .map(c -> (Command.BuildWorkers) c)
                .toList();

        assertTrue(buildWorkers.stream().anyMatch(c -> c.payment().tokens().isEmpty()),
                "the worker-only candidate must still be offered: " + buildWorkers);
        assertTrue(buildWorkers.stream().anyMatch(c -> !c.payment().tokens().isEmpty()),
                "a token-assisted candidate must be offered alongside it: " + buildWorkers);
        for (Command.BuildWorkers candidate : buildWorkers) {
            assertTrue(engine.reduce(state, candidate) instanceof ReduceResult.Reduced,
                    "every offered candidate must be accepted by reduce: " + candidate);
        }
    }

    /** With no tokens held, only the worker-only candidate is offered — the base game's own shape. */
    @Test
    void legalCommandsOffersOnlyTheWorkerOnlyPaymentWithNoTokensHeld() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(order, kerrigan(3, HashTreePMap.empty()));

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        List<Command.BuildWorkers> buildWorkers = offered.stream()
                .filter(c -> c instanceof Command.BuildWorkers)
                .map(c -> (Command.BuildWorkers) c)
                .toList();

        assertFalse(buildWorkers.isEmpty());
        assertTrue(buildWorkers.stream().allMatch(c -> c.payment().tokens().isEmpty()));
    }

    private static Player kerrigan(int available, org.pcollections.PMap<ResourceType, Integer> resourceTokens) {
        return new Player(
                GameStateFixtures.KERRIGAN,
                GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN),
                0,
                new WorkerPool(available, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false,
                resourceTokens, HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static Player minimalPlayer(engine.state.PlayerId id) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static GameState buildFrameState(OrderId order, Player player) {
        return new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(player)
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();
    }
}
