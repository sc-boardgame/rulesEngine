package engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.rules.RuleId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * (BW11, Desperate Measures; {@code RuleId.EXEC_BW_055}/{@code RuleId.SPO_BW_035}) {@code
 * legalCommands} offers {@code Command.UseDesperateMeasures} for a revealed gold order even when the
 * Special Order Pool is full, and never for an ordinary one.
 */
class DesperateMeasuresLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private final Engine engine = new EngineImpl(CATALOG);

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final EventCardId DESPERATE_MEASURES = CATALOG.eventCards().entrySet().stream()
            .filter(entry -> entry.getValue().printedName().equals("Desperate Measures"))
            .map(java.util.Map.Entry::getKey)
            .findFirst()
            .orElseThrow();

    @Test
    void offeredForARevealedGoldOrderWithAFullPool() {
        OrderId gold = new OrderId(KERRIGAN, OrderType.MOBILIZE, true, 0);

        List<Command> offered = engine.legalCommands(state(gold), KERRIGAN);

        assertTrue(offered.contains(new Command.UseDesperateMeasures(KERRIGAN, gold, DESPERATE_MEASURES)),
                offered.toString());
        assertFalse(offered.contains(new Command.ExecuteOrder(KERRIGAN, gold)), "the pool is full (SPO-BW-035)");
    }

    @Test
    void notOfferedForAnOrdinaryOrder() {
        OrderId grey = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);

        List<Command> offered = engine.legalCommands(state(grey), KERRIGAN);

        assertTrue(offered.contains(new Command.ExecuteOrder(KERRIGAN, grey)), offered.toString());
        assertTrue(offered.stream().noneMatch(Command.UseDesperateMeasures.class::isInstance), RuleId.EXEC_BW_055.name());
    }

    private static GameState state(OrderId revealed) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(ABADDON, 2)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .order(revealed, ABADDON)
                .eventCard(DESPERATE_MEASURES, new EventCardLocation.InPlayArea(KERRIGAN))
                .eventDeck(new EventCardId(10))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(revealed)))
                .build();
    }
}
