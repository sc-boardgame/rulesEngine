package engine;

import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.state.BattleStep;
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
 * {@code RuleId.KEY_BW_260} (Mind Control, BW8.4): {@code LegalCommandGenerator} proves the
 * candidate-enumeration side of {@code UnitQuery.controllerOf}'s audit is genuinely enumerable
 * through {@code Engine.legalCommands}, mirroring {@code AssistModuleLegalCommandsTest}'s own
 * "generator surfaces exactly what decide now accepts" style. {@code SkirmishArrangementDeciderTest}/
 * {@code DeciderTest} already cover the underlying {@code Decider.decide} acceptance directly;
 * this class proves the brute-force enumerators (front-line pairing, voluntary destruction) surface
 * a mind-controlled unit as a real candidate too, since no independent legality logic lives in the
 * generator — it tries every candidate through {@code decide} itself.
 */
class MindControlLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private final Engine engine = new EngineImpl(CATALOG);

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlanetId PRIDEWATER = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final OrderId ORDER = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
    private static final UnitId STOLEN_MARINE = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId DEFENDER_UNIT = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 1);

    @Test
    void legalCommandsOffersPairingAMindControlledUnitAsItsControllersOwnFrontLine() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 1)
                .stack(
                        new Frame.BattleFrame(BattleStep.ESTABLISH_SKIRMISHES, ORDER, PRIDEWATER, 0, KERRIGAN, RAYNOR),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(ORDER)))
                .mindControlledUnit(STOLEN_MARINE, PRIDEWATER, 0, KERRIGAN)
                .unit(DEFENDER_UNIT, PRIDEWATER, 0)
                .build();

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        assertTrue(offered.contains(new Command.PairSkirmish(KERRIGAN, ORDER, STOLEN_MARINE, DEFENDER_UNIT)));
    }

    @Test
    void legalCommandsOffersVoluntarilyDestroyingAMindControlledUnit() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(PRIDEWATER, 1)
                .order(order, PRIDEWATER)
                .stack(new Frame.MobilizeFrame(order, PRIDEWATER), new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .mindControlledUnit(STOLEN_MARINE, PRIDEWATER, 0, KERRIGAN)
                .build();

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        assertTrue(offered.contains(new Command.DestroyUnit(KERRIGAN, STOLEN_MARINE)));
    }
}
