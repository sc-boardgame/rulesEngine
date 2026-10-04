package engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.ModuleType;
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
 * {@code RuleId.MOD_BW_130} (BW7.2): {@code LegalCommandGenerator} proves the Assist module's
 * discount is genuinely enumerable through {@code Engine.legalCommands} — {@code
 * MobilizeDeciderTest}/{@code DeciderTest} already cover the discount directly against {@code
 * Decider.decide}; this class proves {@code legalMoveUnits}' brute-force enumerator surfaces
 * exactly the moves the discount makes legal, and none that it doesn't (no independent legality
 * logic lives in the generator — it tries every candidate through {@code decide} itself).
 */
class AssistModuleLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private final Engine engine = new EngineImpl(CATALOG);

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlanetId TORUS = new PlanetId(CatalogFixtures.TORUS.name());
    private static final OrderId ORDER = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
    private static final UnitId QUEEN_0 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_QUEEN, 0);

    /**
     * Torus area 0's printed limit is 2, so the attacker's own {@code MOB-BG-090} bonus limit is
     * 4; four Kerrigan zerglings plus Raynor's defending Marine already sit there (the same fixture
     * {@code MobilizeDeciderTest#moveUnitPastTheAttackerUnitLimitIsRefused} uses) — a fifth own
     * unit is refused unless it's an Assist unit and the module is owned.
     */
    private static GameState fiveUnitState(boolean kerriganOwnsModule) {
        var kerrigan = PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.OVERMIND);
        if (kerriganOwnsModule) {
            kerrigan = PlaytestFixtures.withModule(kerrigan, ModuleType.ASSIST);
        }
        UnitId zergling0 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId zergling1 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);
        UnitId zergling2 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2);
        UnitId zergling3 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 3);
        UnitId marine = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(kerrigan)
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(TORUS, 4)
                .stack(new Frame.MobilizeFrame(ORDER, TORUS), new Frame.ExecutionFrame(KERRIGAN, Optional.of(ORDER)))
                .order(ORDER, TORUS)
                .unit(zergling0, TORUS, 0)
                .unit(zergling1, TORUS, 0)
                .unit(zergling2, TORUS, 0)
                .unit(zergling3, TORUS, 0)
                .unit(marine, TORUS, 0)
                .unit(QUEEN_0, TORUS, 1)
                .build();
    }

    @Test
    void legalCommandsOffersMovingTheArrivingAssistUnitIntoTheEnemyAreaWhenTheModuleIsOwned() {
        GameState state = fiveUnitState(true);

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        assertTrue(offered.contains(new Command.MoveUnit(KERRIGAN, ORDER, QUEEN_0, 0)));
    }

    @Test
    void legalCommandsNeverOffersTheSameMoveWithoutTheModuleBuilt() {
        GameState state = fiveUnitState(false);

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        assertFalse(offered.contains(new Command.MoveUnit(KERRIGAN, ORDER, QUEEN_0, 0)));
    }

    /** {@code RuleId.MOB_BG_030}: a unit is never offered a move into the area it already stands in (ui-browser#99). */
    @Test
    void legalCommandsNeverOffersMovingAUnitIntoItsOwnArea() {
        GameState state = fiveUnitState(true);

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        assertFalse(offered.contains(new Command.MoveUnit(KERRIGAN, ORDER, QUEEN_0, 1)));
    }
}
