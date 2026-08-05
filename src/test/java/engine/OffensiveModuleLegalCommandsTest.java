package engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.catalog.Side;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * {@code RuleId.MOD_BW_140}/{@code RuleId.MOB_BW_135} (BW7.3): {@code LegalCommandGenerator} proves the
 * Offensive module's Limited-Orbital-Defense override is genuinely enumerable through {@code
 * Engine.legalCommands} — {@code MobilizeDeciderTest}/{@code DeciderTest} already cover the
 * override directly against {@code Decider.decide}; this class proves {@code legalTransportUnits}'
 * widened boolean cross product surfaces exactly the {@code useOffensiveModule} candidate the
 * override makes legal, and none that it doesn't (no independent legality logic lives in the
 * generator — it tries every candidate through {@code decide} itself), mirroring {@code
 * AssistModuleLegalCommandsTest}'s own style.
 */
class OffensiveModuleLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private final Engine engine = new EngineImpl(CATALOG);

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlanetId ABADDON = new PlanetId(CatalogFixtures.ABADDON.name());
    private static final PlanetId TARSONIS = new PlanetId(CatalogFixtures.TARSONIS.name());
    private static final OrderId ORDER = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
    private static final RouteId ROUTE = new RouteId(0);
    private static final TransportId KERRIGAN_TRANSPORT = new TransportId(KERRIGAN, 0);
    private static final UnitId ZERGLING_0 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);

    /**
     * Raynor owns an Air-Support-defended base on ABADDON area 1 — genuinely blocking an ordinary
     * transport there; Kerrigan owns an Offensive module only when {@code kerriganOwnsModule}.
     */
    private static GameState state(boolean kerriganOwnsModule) {
        var kerrigan = PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.OVERMIND);
        if (kerriganOwnsModule) {
            kerrigan = PlaytestFixtures.withModule(kerrigan, ModuleType.OFFENSIVE);
        }
        var raynor = PlaytestFixtures.withModule(
                PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), ModuleType.AIR_SUPPORT);
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(kerrigan)
                .player(raynor)
                .planet(ABADDON, 2)
                .planet(TARSONIS, 3)
                .base(new BaseId(RAYNOR, 0), ABADDON, 1)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .stack(new Frame.MobilizeFrame(ORDER, ABADDON), new Frame.ExecutionFrame(KERRIGAN, Optional.of(ORDER)))
                .order(ORDER, ABADDON)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();
    }

    @Test
    void legalCommandsOffersTransportingWithTheOffensiveModuleWhenItIsOwned() {
        GameState state = state(true);

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        assertTrue(offered.contains(new Command.TransportUnit(KERRIGAN, ORDER, ZERGLING_0, ROUTE, 1, true)));
    }

    @Test
    void legalCommandsNeverOffersTransportingIntoTheDefendedAreaAtAllWithoutTheModule() {
        GameState state = state(false);

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        assertFalse(offered.contains(new Command.TransportUnit(KERRIGAN, ORDER, ZERGLING_0, ROUTE, 1, true)));
        assertFalse(offered.contains(new Command.TransportUnit(KERRIGAN, ORDER, ZERGLING_0, ROUTE, 1, false)));
    }
}
