package engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.Skirmish;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code MOD-BW-120}/{@code BTL-BW-065} (BW7.1): {@code LegalCommandGenerator} proves {@code
 * Command.UseDefensiveModule} is genuinely enumerable through {@code Engine.legalCommands} —
 * {@code DefensiveModuleBattleDeciderTest} already covers each rejection branch directly against
 * {@code Decider.decide}; this class proves the enumerator surfaces exactly the legal pairs.
 */
class DefensiveModuleLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private final Engine engine = new EngineImpl(CATALOG);

    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);
    private static final UnitId ZERGLING = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId HYDRALISK = new UnitId(ATTACKER, CatalogFixtures.ZERG_HYDRALISK, 0);
    private static final UnitId MARINE_0 = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId MARINE_1 = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 1);
    private static final UnitId WRAITH = new UnitId(DEFENDER, CatalogFixtures.TERRAN_WRAITH, 0);

    private static GameState twoSkirmishState(boolean defenderOwnsModule) {
        var defender = PlaytestFixtures.minimalPlayer(DEFENDER, Faction.RAYNOR);
        if (defenderOwnsModule) {
            defender = PlaytestFixtures.withModule(defender, ModuleType.DEFENSIVE);
        }
        // WRAITH (flying) supports skirmish 0, whose attacker (ZERGLING) can't target flying — so
        // WRAITH may only re-enter a front-line guarded by HYDRALISK, which can (BTL-BW-065).
        Skirmish skirmish0 = new Skirmish(ZERGLING, MARINE_0, HashTreePSet.singleton(WRAITH));
        Skirmish skirmish1 = new Skirmish(HYDRALISK, MARINE_1);
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(PlaytestFixtures.minimalPlayer(ATTACKER, Faction.OVERMIND))
                .player(defender)
                .planet(PLANET, 2)
                .unit(ZERGLING, PLANET, 0)
                .unit(HYDRALISK, PLANET, 0)
                .unit(MARINE_0, PLANET, 0)
                .unit(MARINE_1, PLANET, 0)
                .unit(WRAITH, PLANET, 0)
                .stack(
                        new Frame.BattleFrame(BattleStep.ASSIGN_SUPPORT, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.DEFENDER))
                                .withSkirmishes(TreePVector.<Skirmish>empty().plus(skirmish0).plus(skirmish1)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();
    }

    @Test
    void legalCommandsOffersUseDefensiveModuleForEligibleCrossSkirmishPairs() {
        GameState state = twoSkirmishState(true);

        List<Command> offered = engine.legalCommands(state, DEFENDER);

        // MARINE_1 (front-line, skirmish 1) <-> WRAITH (support, skirmish 0): WRAITH re-enters a
        // front-line guarded by HYDRALISK, which can target flying — legal.
        assertTrue(offered.contains(new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_1, WRAITH)));
        // MARINE_0 and WRAITH sit in the same skirmish (0) — never offered together.
        assertFalse(offered.contains(new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_0, WRAITH)));
    }

    @Test
    void legalCommandsNeverOffersUseDefensiveModuleWithoutTheModuleBuilt() {
        GameState state = twoSkirmishState(false);

        List<Command> offered = engine.legalCommands(state, DEFENDER);

        assertFalse(offered.stream().anyMatch(c -> c instanceof Command.UseDefensiveModule));
    }

    @Test
    void legalCommandsNeverOffersUseDefensiveModuleToTheAttacker() {
        GameState state = twoSkirmishState(true);

        List<Command> offered = engine.legalCommands(state, ATTACKER);

        assertFalse(offered.stream().anyMatch(c -> c instanceof Command.UseDefensiveModule));
    }
}
