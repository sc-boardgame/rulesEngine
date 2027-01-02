package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.ReduceResult;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/** {@link RuleId#EXEC_BG_055}: an order that did nothing ends with an Event card. */
class UnusedOrderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final Engine ENGINE = new EngineImpl(CATALOG);
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlanetId HOME = GameStateFixtures.PRIDEWATER;
    private static final OrderId BUILD = new OrderId(RAYNOR, OrderType.BUILD, false, 0);
    private static final OrderId MOBILIZE = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
    private static final UnitId MARINE = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
    private static final BaseId BASE = new BaseId(RAYNOR, 0);
    private static final EventCardId TOP_CARD = new EventCardId(7);
    private static final Event DRAWN = new Event.EventCardDrawn(RAYNOR, TOP_CARD);

    @Test
    void aBuildOrderWithEveryStepSkippedDrawsAnEventCard() {
        GameState building = reduced(state(BUILD), new Command.ExecuteOrder(RAYNOR, BUILD)).state();
        assertTrue(ENGINE.viewFor(building, RAYNOR).endingOrderDrawsEventCard());
        assertFalse(ENGINE.viewFor(building, KERRIGAN).endingOrderDrawsEventCard(), "not their order");

        ReduceResult.Reduced upgrades = reduced(building, new Command.PassBuildStep(RAYNOR, BUILD));
        assertFalse(upgrades.events().contains(DRAWN), "the order is still open");
        ReduceResult.Reduced ended = reduced(upgrades.state(), new Command.PassBuildStep(RAYNOR, BUILD));

        assertEquals(List.of(DRAWN, new Event.OrderReturned(BUILD, HOME), new Event.ExecutionTurnAdvanced(KERRIGAN)),
                ended.events());
    }

    @Test
    void aSingleWorkerIsEnoughForABuildOrder() {
        GameState building = reduced(state(BUILD), new Command.ExecuteOrder(RAYNOR, BUILD)).state();
        Command worker = ENGINE.legalCommands(building, RAYNOR).stream()
                .filter(command -> command instanceof Command.BuildWorkers build && build.count() == 1)
                .findFirst().orElseThrow();
        GameState built = reduced(building, worker).state();
        assertFalse(ENGINE.viewFor(built, RAYNOR).endingOrderDrawsEventCard());

        GameState upgrades = reduced(built, new Command.PassBuildStep(RAYNOR, BUILD)).state();
        ReduceResult.Reduced ended = reduced(upgrades, new Command.PassBuildStep(RAYNOR, BUILD));

        assertEquals(List.of(new Event.OrderReturned(BUILD, HOME), new Event.ExecutionTurnAdvanced(KERRIGAN)),
                ended.events());
    }

    /** Building no workers at all is a legal command, and builds nothing. */
    @Test
    void buildingZeroWorkersIsNotBuilding() {
        GameState building = reduced(state(BUILD), new Command.ExecuteOrder(RAYNOR, BUILD)).state();
        GameState zero = reduced(building, new Command.BuildWorkers(
                RAYNOR, BUILD, 0, new Payment(Map.of()), false)).state();

        assertTrue(ENGINE.viewFor(zero, RAYNOR).endingOrderDrawsEventCard());
    }

    @Test
    void everythingElseABuildOrderCanBuildCountsToo() {
        for (Frame.BuildFrame frame : List.of(
                buildFrame(1, false, false, false), buildFrame(0, true, false, false),
                buildFrame(0, false, true, false), buildFrame(0, false, false, true))) {
            GameState state = state(BUILD, frame);
            assertFalse(reduced(state, new Command.PassBuildStep(RAYNOR, BUILD)).events().contains(DRAWN));
        }
        assertTrue(reduced(state(BUILD, buildFrame(0, false, false, false)), new Command.PassBuildStep(RAYNOR, BUILD))
                .events().contains(DRAWN));
    }

    @Test
    void aMobilizeOrderNeedsAMovedUnit() {
        GameState moving = reduced(state(MOBILIZE), new Command.ExecuteOrder(RAYNOR, MOBILIZE)).state();
        assertEquals(List.of(DRAWN, new Event.OrderReturned(MOBILIZE, HOME), new Event.ExecutionTurnAdvanced(KERRIGAN)),
                reduced(moving, new Command.PassMobilizeStep(RAYNOR, MOBILIZE)).events());

        GameState moved = reduced(moving, new Command.MoveUnit(RAYNOR, MOBILIZE, MARINE, 2)).state();
        assertFalse(ENGINE.viewFor(moved, RAYNOR).endingOrderDrawsEventCard());
        assertEquals(List.of(new Event.OrderReturned(MOBILIZE, HOME), new Event.ExecutionTurnAdvanced(KERRIGAN)),
                reduced(moved, new Command.PassMobilizeStep(RAYNOR, MOBILIZE)).events());
    }

    /** {@link RuleId#MOB_BG_130}: an order that has moved no unit is not executed, so its base stays. */
    @Test
    void aBaseIsLiftedOnlyOnceAUnitHasMoved() {
        GameState moving = reduced(state(MOBILIZE), new Command.ExecuteOrder(RAYNOR, MOBILIZE)).state();
        Command lift = new Command.LiftBase(RAYNOR, MOBILIZE, BASE, 1);
        assertEquals(
                new ReduceResult.Refused(new Rejection.NoUnitMovedYet(MOBILIZE, RuleId.MOB_BG_130)),
                ENGINE.reduce(moving, lift));
        assertFalse(ENGINE.legalCommands(moving, RAYNOR).contains(lift));

        GameState moved = reduced(moving, new Command.MoveUnit(RAYNOR, MOBILIZE, MARINE, 2)).state();
        Command liftAfterUnit = new Command.LiftBase(RAYNOR, MOBILIZE, BASE, 2);
        assertTrue(ENGINE.legalCommands(moved, RAYNOR).contains(liftAfterUnit));
        GameState lifted = reduced(moved, liftAfterUnit).state();
        assertFalse(reduced(lifted, new Command.PassMobilizeStep(RAYNOR, MOBILIZE)).events().contains(DRAWN));
    }

    /** {@link RuleId#SET_BG_070}: nothing is drawn from an empty Event deck, and the order still ends. */
    @Test
    void anEmptyEventDeckDoesNotBlockTheOrder() {
        GameState moving = Applier.applyAll(
                reduced(state(MOBILIZE), new Command.ExecuteOrder(RAYNOR, MOBILIZE)).state(),
                List.of(DRAWN, new Event.EventCardDrawn(RAYNOR, new EventCardId(8))));

        assertEquals(List.of(new Event.OrderReturned(MOBILIZE, HOME), new Event.ExecutionTurnAdvanced(KERRIGAN)),
                reduced(moving, new Command.PassMobilizeStep(RAYNOR, MOBILIZE)).events());
    }

    private static Frame.BuildFrame buildFrame(int units, boolean base, boolean building, boolean module) {
        return new Frame.BuildFrame(
                BuildStep.BASE, BUILD, HOME, units, base, building, module, false, HashTreePSet.empty());
    }

    private static ReduceResult.Reduced reduced(GameState state, Command command) {
        return assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, command));
    }

    /** Raynor has a base in area 0 of his planet and a Marine in area 1; Kerrigan waits for her turn. */
    private static GameState state(OrderId order, Frame... open) {
        List<Frame> stack = new ArrayList<>(List.of(open));
        stack.add(new Frame.ExecutionFrame(RAYNOR, Optional.of(order)));
        return new GameStateBuilder()
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, KERRIGAN)
                .player(player(RAYNOR))
                .player(player(KERRIGAN))
                .planet(HOME, 3)
                .planet(GameStateFixtures.TARSONIS, 2)
                .base(BASE, HOME, 0)
                .unit(MARINE, HOME, 1)
                .stack(stack.toArray(new Frame[0]))
                .order(order, HOME)
                .order(new OrderId(KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.TARSONIS)
                .eventDeck(TOP_CARD, new EventCardId(8))
                .build();
    }

    private static Player player(PlayerId id) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(4, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }
}
