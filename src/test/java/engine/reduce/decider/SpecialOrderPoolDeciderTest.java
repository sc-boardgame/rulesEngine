package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.EventCardId;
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
import engine.state.RegroupingStep;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.TreePVector;

/**
 * {@code SPO-BW-025}/{@code SPO-BW-035}/{@code SPO-BW-037}/{@code EXEC-BW-055}/{@code
 * REGR-BW-105} (BW5.1/5.2, the Special Order Pool and its execution-time gate): decider-level
 * behavior for {@code PlanningDecider}'s pooled per-type token supply check, {@code
 * ExecutionDecider}'s pool-exhaustion gate and its strategic-area exemption
 * ({@code SpecialOrderQuery}), and {@code RegroupingDecider} Step 4's own retrieval sibling.
 * Gehenna Station's own printed data (BW1) supplies the fixture strategic area — area 0.
 */
class SpecialOrderPoolDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final PlanetId PRIDEWATER = GameStateFixtures.PRIDEWATER;
    private static final PlanetId GEHENNA_STATION = new PlanetId(CatalogFixtures.GEHENNA_STATION.name());

    // -- BW5.1: PlanningDecider.placementLegality's pooled supply check --

    /**
     * {@code RuleId.SPO_BW_025} (supersedes {@code SPO-BG-020}/{@code SPO-BG-030}/{@code
     * PLAN-BG-070}): with zero R&D modules built, a base-game player is refused outright ({@code
     * placingASpecialOrderWithNoRAndDModulesIsRefused} in {@code DeciderTest}) — a Brood War
     * player placing the exact same order, on the exact same board, is not; only the pooled
     * per-type physical supply check that follows can refuse him.
     */
    @Test
    void placingAGoldOrderUnderBroodWarIsNotGatedByRAndDModuleCountAtAll() {
        Player kerrigan = minimalBroodWarPlayer(KERRIGAN);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .player(kerrigan)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.PlaceOrder(KERRIGAN, OrderType.BUILD, PRIDEWATER, true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(new OrderId(KERRIGAN, OrderType.BUILD, true, 0), PRIDEWATER)),
                decided.events());
    }

    /**
     * {@code RuleId.SPO_BW_035}: a gold token already sitting in the pool is exactly as
     * unavailable for re-placement as one still on the stack — Kerrigan's only physical Build
     * special token ({@code specialOrderTokenCounts().get(BUILD) == 1}) is pooled, none placed, so
     * placing another is refused the same {@code OrderTypeExhausted} way a physically-placed one
     * would be.
     */
    @Test
    void placingAGoldOrderWhoseOnlyPhysicalTokenIsAlreadyPooledIsRefused() {
        Player kerrigan = withPool(KERRIGAN, HashTreePMap.<OrderType, Integer>empty().plus(OrderType.BUILD, 1));
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .player(kerrigan)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.PlaceOrder(KERRIGAN, OrderType.BUILD, PRIDEWATER, true));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OrderTypeExhausted(OrderType.BUILD, RuleId.PLAN_BG_015), refused.rejection());
    }

    // -- BW5.2: ExecutionDecider.decideExecuteOrder's EXEC-BW-055 gate --

    /**
     * {@code RuleId.EXEC_BW_055}/{@code SPO_BW_035}: no R&D modules (capacity 0), empty pool (size 0) — {@code 0 >= 0} refuses outright.
     */
    @Test
    void executingAGoldOrderWithNoPoolCapacityAtAllIsRefused() {
        OrderId id = new OrderId(KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = executionState(id, PRIDEWATER, minimalBroodWarPlayer(KERRIGAN));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ExecuteOrder(KERRIGAN, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SpecialOrderPoolExhausted(0, 0, RuleId.SPO_BW_035), refused.rejection());
    }

    /**
     * {@code RuleId.SPO_BW_035}/{@code SPO_BW_037} (ui-browser issue 19): controlling a strategic
     * area on one planet doesn't let a player without R&D modules execute a gold order on another.
     */
    @Test
    void executingAGoldOrderOnAnotherPlanetThanTheControlledStrategicAreaIsRefused() {
        OrderId id = new OrderId(KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .player(minimalBroodWarPlayer(KERRIGAN))
                .player(minimalBroodWarPlayer(RAYNOR))
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .base(new BaseId(KERRIGAN, 1), GEHENNA_STATION, 0)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(id)))
                .order(id, PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ExecuteOrder(KERRIGAN, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SpecialOrderPoolExhausted(0, 0, RuleId.SPO_BW_035), refused.rejection());
    }

    /**
     * The same gate, still refused once the pool is genuinely full rather than merely
     * zero-capacity: one R&D module (capacity 1) with one token already pooled (size 1).
     */
    @Test
    void executingAGoldOrderWhosePoolIsAlreadyFullIsRefused() {
        OrderId id = new OrderId(KERRIGAN, OrderType.BUILD, true, 0);
        Player kerrigan = withModulesAndPool(KERRIGAN, 1, HashTreePMap.<OrderType, Integer>empty().plus(OrderType.BUILD, 1));
        GameState state = executionState(id, PRIDEWATER, kerrigan);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ExecuteOrder(KERRIGAN, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SpecialOrderPoolExhausted(1, 1, RuleId.SPO_BW_035), refused.rejection());
    }

    /**
     * {@code RuleId.SPO_BW_035}: capacity 1, pool empty. A gold Build order that built something goes to
     * the pool; one that built nothing was not executed ({@code RuleId.EXEC_BG_055}), so it draws an
     * Event card and the token goes back to the unused orders.
     */
    @Test
    void onlyAGoldOrderThatDidSomethingGoesToThePool() {
        OrderId id = new OrderId(KERRIGAN, OrderType.BUILD, true, 0);
        assertEquals(List.of(new Event.OrderReturned(id, PRIDEWATER, true), new Event.ExecutionTurnAdvanced(RAYNOR)),
                passedLastBuildStep(id, 1));
        assertEquals(List.of(new Event.EventCardDrawn(KERRIGAN, new EventCardId(7)),
                new Event.OrderReturned(id, PRIDEWATER, false), new Event.ExecutionTurnAdvanced(RAYNOR)),
                passedLastBuildStep(id, 0));
    }

    private static List<Event> passedLastBuildStep(OrderId id, int unitsBuilt) {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .player(withModulesAndPool(KERRIGAN, 1, HashTreePMap.empty()))
                .player(minimalBroodWarPlayer(RAYNOR))
                .stack(new Frame.BuildFrame(BuildStep.BASE, id, PRIDEWATER, unitsBuilt, false, false, false, false,
                                HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(id)))
                .order(new OrderId(RAYNOR, OrderType.BUILD, false, 0), GameStateFixtures.TARSONIS)
                .order(id, PRIDEWATER)
                .eventDeck(new EventCardId(7))
                .build();
        return assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.PassBuildStep(KERRIGAN, id))).events();
    }

    /**
     * {@code RuleId.SPO_BW_037}: while Kerrigan controls Gehenna Station's own strategic area
     * (area 0, a base of hers alone), the pool gate never applies at all — a pool of 999 (far past
     * any real capacity) still executes, proving the exemption skips the check entirely rather
     * than merely widening the capacity.
     */
    @Test
    void executingAGoldOrderOnAControlledStrategicAreaPlanetSkipsThePoolGateEntirely() {
        OrderId id = new OrderId(KERRIGAN, OrderType.MOBILIZE, true, 0);
        Player kerrigan = withPool(KERRIGAN, HashTreePMap.<OrderType, Integer>empty().plus(OrderType.MOBILIZE, 999));
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(kerrigan)
                .base(new BaseId(KERRIGAN, 0), GEHENNA_STATION, 0)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(id)))
                .order(id, GEHENNA_STATION)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ExecuteOrder(KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.MobilizationStarted(id, GEHENNA_STATION)), decided.events());
    }

    /**
     * {@code RuleId.SPO_BW_037}: an ordinary (non-gold) order executed on a planet where its owner
     * controls a strategic area is treated as special for capability purposes ({@code
     * SpecialOrderQuery.executesAsSpecial}), but returns directly to unused — never to the pool,
     * since it was never a genuinely gold token to begin with.
     */
    @Test
    void anOrdinaryOrderPromotedByAStrategicAreaNeverPoolsOnReturn() {
        OrderId id = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId raynorOther = new OrderId(RAYNOR, OrderType.BUILD, false, 0);
        Player kerrigan = minimalBroodWarPlayer(KERRIGAN);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(kerrigan)
                .player(minimalBroodWarPlayer(RAYNOR))
                .base(new BaseId(KERRIGAN, 0), GEHENNA_STATION, 0)
                .stack(new Frame.MobilizeFrame(id, GEHENNA_STATION),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(id)))
                .order(raynorOther, PRIDEWATER)
                .order(id, GEHENNA_STATION)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PassMobilizeStep(KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(
                new Event.OrderReturned(id, GEHENNA_STATION, false),
                new Event.ExecutionTurnAdvanced(RAYNOR)), decided.events());
    }

    // -- BW5.2: RegroupingDecider Step 4's REGR-BW-105 sibling fold --

    /**
     * {@code RuleId.REGR_BW_105}: Step 4's ordinary worker-retrieval fold gains a Brood War
     * sibling — every seated player with a non-empty {@code specialOrderPool} returns those
     * tokens, folded in right alongside {@code Event.WorkersRetrieved} in the same Step 4 pass.
     * Kerrigan's own remaining order closes out via {@code Command.PassBuildStep} at its fixed
     * last sub-step, the same recipe {@code RegroupingDeciderTest} uses to trigger the whole
     * Steps 1–7 cascade; the empty Event deck keeps {@code SET-BW-075}'s own Step 5 out of the way
     * ({@code LeadershipChoiceQuery.needsChoiceThisRegroupingPhase} is vacuously false with no
     * Event deck to read a current stage from).
     */
    @Test
    void step4RetrievesPooledSpecialOrderTokensBackToUnusedSupply() {
        OrderId kerriganBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        Player kerrigan = withPool(KERRIGAN, HashTreePMap.<OrderType, Integer>empty().plus(OrderType.BUILD, 1));
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(kerrigan)
                .player(minimalBroodWarPlayer(RAYNOR))
                .stack(new Frame.BuildFrame(BuildStep.BASE, kerriganBuild, PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(kerriganBuild)))
                .order(kerriganBuild, PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PassBuildStep(KERRIGAN, kerriganBuild));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        List<Event> expected = List.of(
                new Event.OrderReturned(kerriganBuild, PRIDEWATER, false),
                new Event.RegroupingPhaseBegan(),
                new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                new Event.SpecialOrdersRetrievedFromPool(KERRIGAN),
                new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS),
                new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS),
                new Event.FirstPlayerPassed(RAYNOR),
                new Event.PlanningPhaseBegan(2, RAYNOR, TreePVector.from(List.of(
                        RAYNOR, KERRIGAN, RAYNOR, KERRIGAN, RAYNOR, KERRIGAN, RAYNOR, KERRIGAN))));
        assertEquals(expected, decided.events());
    }

    // -- fixtures --

    private static GameState executionState(OrderId id, PlanetId planet, Player kerrigan) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(planet, 3)
                .player(kerrigan)
                .player(minimalBroodWarPlayer(RAYNOR))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(id)))
                .order(id, planet)
                .build();
    }

    private static Player minimalBroodWarPlayer(PlayerId id) {
        return PlaytestFixtures.minimalPlayer(id, GameStateFixtures.factionOf(id));
    }

    private static Player withPool(PlayerId id, PMap<OrderType, Integer> specialOrderPool) {
        Player base = minimalBroodWarPlayer(id);
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), base.combatCardDrawPile(), base.hand(), base.discardPile(), base.technologyDeck(),
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(), base.chosenLeadershipCards(),
                base.leadershipCardsInPlayArea(), specialOrderPool);
    }

    private static Player withModulesAndPool(PlayerId id, int rAndDModules, PMap<OrderType, Integer> specialOrderPool) {
        Player base = minimalBroodWarPlayer(id);
        PMap<ModuleType, Integer> moduleCounts =
                HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.RESEARCH_AND_DEVELOPMENT, rAndDModules);
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                moduleCounts, base.combatCardDrawPile(), base.hand(), base.discardPile(), base.technologyDeck(),
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(), base.chosenLeadershipCards(),
                base.leadershipCardsInPlayArea(), specialOrderPool);
    }
}
