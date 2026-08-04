package engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;

/**
 * {@code RuleId.EXEC_BW_055} exit criterion (docs/brood-war-plan.md BW5): {@code legalCommands}
 * never offers {@code Command.ExecuteOrder} for a revealed gold order whose Special Order Pool is
 * already at capacity, but always still offers {@code Command.TakeEventCardOption} for it — the
 * player's only legal follow-up per {@code SPO-BW-025}/{@code SPO-BW-035}.
 */
class SpecialOrderPoolLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private final Engine engine = new EngineImpl(CATALOG);

    @Test
    void legalCommandsOmitsExecuteOrderForAPoolExhaustedGoldOrderButKeepsTheEventCardOption() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(minimalPlayer(GameStateFixtures.KERRIGAN))
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .eventDeck(new EventCardId(10))
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertFalse(offered.stream().anyMatch(c -> c instanceof Command.ExecuteOrder),
                "pool-exhausted (0 capacity, 0 R&D modules, no strategic area): " + offered);
        assertTrue(offered.stream().anyMatch(c -> c instanceof Command.TakeEventCardOption));
    }

    /** With one built R&D module (pool capacity 1, empty pool), {@code ExecuteOrder} is legal again. */
    @Test
    void legalCommandsOffersExecuteOrderOnceThePoolHasCapacity() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        PMap<ModuleType, Integer> modules =
                HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.RESEARCH_AND_DEVELOPMENT, 1);
        Player kerrigan = withModules(GameStateFixtures.KERRIGAN, modules);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan)
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(id)))
                .order(id, GameStateFixtures.PRIDEWATER)
                .eventDeck(new EventCardId(10))
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().anyMatch(c -> c instanceof Command.ExecuteOrder), offered.toString());
    }

    private static Player minimalPlayer(PlayerId id) {
        return PlaytestFixtures.minimalPlayer(id, GameStateFixtures.factionOf(id));
    }

    private static Player withModules(PlayerId id, PMap<ModuleType, Integer> moduleCounts) {
        Player base = minimalPlayer(id);
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                moduleCounts, base.combatCardDrawPile(), base.hand(), base.discardPile(), base.technologyDeck(),
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(), base.chosenLeadershipCards(),
                base.leadershipCardsInPlayArea(), base.specialOrderPool());
    }
}
