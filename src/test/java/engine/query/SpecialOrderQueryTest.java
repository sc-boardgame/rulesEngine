package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.UnitId;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;

/**
 * {@code SPO-BW-025}/{@code SPO-BW-035}/{@code SPO-BW-037} (Brood War, the Special Order Pool)
 * and D6's "executes as special" fact — direct query-level tests, mirroring {@link
 * RegroupingQueryTest}'s house style. Gehenna Station's own printed data (BW1,
 * {@code GalaxyFixtures}) supplies the fixture strategic area: area 0 is strategic and
 * flying-only, area 1 is neither.
 */
class SpecialOrderQueryTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlanetId GEHENNA_STATION = new PlanetId(CatalogFixtures.GEHENNA_STATION.name());

    @Test
    void controlsStrategicAreaOnIsTrueWhenTheOwnerAloneHoldsTheStrategicArea() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GEHENNA_STATION, 0)
                .build();

        assertTrue(SpecialOrderQuery.controlsStrategicAreaOn(
                state, CATALOG, GameStateFixtures.KERRIGAN, GEHENNA_STATION));
    }

    @Test
    void controlsStrategicAreaOnIsFalseForANonStrategicArea() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GEHENNA_STATION, 1)
                .build();

        assertFalse(SpecialOrderQuery.controlsStrategicAreaOn(
                state, CATALOG, GameStateFixtures.KERRIGAN, GEHENNA_STATION));
    }

    /** {@code RuleId.CORE_BG_030}'s "controls": an enemy unit sharing the strategic area denies control. */
    @Test
    void controlsStrategicAreaOnIsFalseWhenAnEnemyUnitSharesTheArea() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GEHENNA_STATION, 0)
                .unit(new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_WRAITH, 0), GEHENNA_STATION, 0)
                .build();

        assertFalse(SpecialOrderQuery.controlsStrategicAreaOn(
                state, CATALOG, GameStateFixtures.KERRIGAN, GEHENNA_STATION));
    }

    /** {@code RuleId.SPO_BW_035}: only R&D modules count — a controlled strategic area doesn't (official FAQ). */
    @Test
    void poolCapacityCountsBuiltRAndDModulesButNotControlledStrategicAreas() {
        GameState noneState = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(withModules(GameStateFixtures.KERRIGAN, 0))
                .build();
        assertEquals(0, SpecialOrderQuery.poolCapacity(noneState, CATALOG, GameStateFixtures.KERRIGAN));

        GameState modulesOnly = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(withModules(GameStateFixtures.KERRIGAN, 2))
                .build();
        assertEquals(2, SpecialOrderQuery.poolCapacity(modulesOnly, CATALOG, GameStateFixtures.KERRIGAN));

        GameState modulesAndArea = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(withModules(GameStateFixtures.KERRIGAN, 2))
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GEHENNA_STATION, 0)
                .build();
        assertEquals(2, SpecialOrderQuery.poolCapacity(modulesAndArea, CATALOG, GameStateFixtures.KERRIGAN));
    }

    @Test
    void poolSizeSumsEveryOrderTypesPooledCount() {
        Player kerrigan = withPool(GameStateFixtures.KERRIGAN,
                HashTreePMap.<OrderType, Integer>empty().plus(OrderType.BUILD, 1).plus(OrderType.RESEARCH, 2));
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerrigan)
                .build();

        assertEquals(3, SpecialOrderQuery.poolSize(state, GameStateFixtures.KERRIGAN));
    }

    @Test
    void executesAsSpecialIsTrueForAGenuinelyGoldOrderRegardlessOfArea() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .build();
        OrderId gold = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);

        assertTrue(SpecialOrderQuery.executesAsSpecial(state, CATALOG, gold, GameStateFixtures.PRIDEWATER));
    }

    @Test
    void executesAsSpecialIsTrueForAnOrdinaryOrderOnAControlledStrategicAreaPlanet() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GEHENNA_STATION, 0)
                .build();
        OrderId ordinary = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);

        assertTrue(SpecialOrderQuery.executesAsSpecial(state, CATALOG, ordinary, GEHENNA_STATION));
    }

    @Test
    void executesAsSpecialIsFalseForAnOrdinaryOrderOffAStrategicAreaPlanet() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .build();
        OrderId ordinary = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);

        assertFalse(SpecialOrderQuery.executesAsSpecial(state, CATALOG, ordinary, GameStateFixtures.PRIDEWATER));
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D13, BW5.3) the third disjunct: a Star order currently
     * mid-execution, with the open {@code Frame.ExecutionFrame.starTreatedAsSpecial} set, counts as
     * special even off any strategic area and even though {@code order.special()} is {@code false}
     * (no physical gold Star token exists).
     */
    @Test
    void executesAsSpecialIsTrueForAStarOrderCurrentlyTreatedAsSpecial() {
        OrderId star = new OrderId(GameStateFixtures.KERRIGAN, OrderType.STAR, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.ExecutionFrame(
                        GameStateFixtures.KERRIGAN, Optional.of(star), HashTreePSet.empty(), true))
                .build();

        assertTrue(SpecialOrderQuery.executesAsSpecial(state, CATALOG, star, GameStateFixtures.PRIDEWATER));
    }

    /** The same Star order, without {@code starTreatAsSpecial} having been chosen — not special. */
    @Test
    void executesAsSpecialIsFalseForAStarOrderNotTreatedAsSpecial() {
        OrderId star = new OrderId(GameStateFixtures.KERRIGAN, OrderType.STAR, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(star)))
                .build();

        assertFalse(SpecialOrderQuery.executesAsSpecial(state, CATALOG, star, GameStateFixtures.PRIDEWATER));
    }

    /**
     * The stack-scan reads the {@code ExecutionFrame} found at whatever depth it sits — proven by
     * scanning past an open {@code Frame.MobilizeFrame}, the same way a Star-as-Mobilize order's
     * own execution would leave the stack shaped.
     */
    @Test
    void executesAsSpecialFindsTheExecutionFrameBeneathAPushedMobilizeFrame() {
        OrderId star = new OrderId(GameStateFixtures.KERRIGAN, OrderType.STAR, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.MobilizeFrame(star, GameStateFixtures.PRIDEWATER),
                        new Frame.ExecutionFrame(
                                GameStateFixtures.KERRIGAN, Optional.of(star), HashTreePSet.empty(), true))
                .build();

        assertTrue(SpecialOrderQuery.executesAsSpecial(state, CATALOG, star, GameStateFixtures.PRIDEWATER));
    }

    @Test
    void returnsToSpecialOrderPoolIsTrueOnlyForAGoldOrderOffAStrategicAreaPlanetUnderBroodWar() {
        GameState broodWar = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .build();
        OrderId gold = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        OrderId ordinary = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);

        assertTrue(SpecialOrderQuery.returnsToSpecialOrderPool(broodWar, CATALOG, gold, GameStateFixtures.PRIDEWATER));
        assertFalse(SpecialOrderQuery.returnsToSpecialOrderPool(broodWar, CATALOG, ordinary, GameStateFixtures.PRIDEWATER));
    }

    @Test
    void returnsToSpecialOrderPoolIsFalseForAGoldOrderOnAControlledStrategicAreaPlanet() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GEHENNA_STATION, 0)
                .build();
        OrderId gold = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);

        assertFalse(SpecialOrderQuery.returnsToSpecialOrderPool(state, CATALOG, gold, GEHENNA_STATION));
    }

    @Test
    void returnsToSpecialOrderPoolIsFalseUnderTheBaseGameRegardlessOfSpecialness() {
        GameState baseGame = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .build();
        OrderId gold = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);

        assertFalse(SpecialOrderQuery.returnsToSpecialOrderPool(baseGame, CATALOG, gold, GameStateFixtures.PRIDEWATER));
    }

    private static Player withModules(PlayerId id, int rAndDModules) {
        Player base = PlaytestFixtures.minimalPlayer(id, GameStateFixtures.factionOf(id));
        PMap<ModuleType, Integer> moduleCounts = rAndDModules == 0
                ? HashTreePMap.empty()
                : HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.RESEARCH_AND_DEVELOPMENT, rAndDModules);
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                moduleCounts, base.combatCardDrawPile(), base.hand(), base.discardPile(), base.technologyDeck(),
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(), base.chosenLeadershipCards(),
                base.leadershipCardsInPlayArea(), base.specialOrderPool());
    }

    private static Player withPool(PlayerId id, PMap<OrderType, Integer> specialOrderPool) {
        Player base = PlaytestFixtures.minimalPlayer(id, GameStateFixtures.factionOf(id));
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), base.combatCardDrawPile(), base.hand(), base.discardPile(), base.technologyDeck(),
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(), base.chosenLeadershipCards(),
                base.leadershipCardsInPlayArea(), specialOrderPool);
    }
}
