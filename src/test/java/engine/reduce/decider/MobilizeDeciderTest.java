package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BuildingType;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import engine.catalog.Side;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code MOB-BG-010}…{@code 040}, {@code 070}, {@code 080}, {@code 100}, {@code 110}, {@code 120},
 * {@code CORE-BG-040}/{@code 050}/{@code 070}/{@code 080}, {@code UNIT-BG-010}/{@code 020} (M7.1/
 * M7.2, docs/plans/m7-mobilize-plan.md): {@code Command.MoveUnit}/{@code Command.TransportUnit}/
 * {@code Command.PassMobilizeStep}'s legality within the Move Units step's peaceful slice — both
 * intra-planet (M7.1) and cross-planet via transport (M7.2). Fixtures are built directly with
 * {@link GameStateBuilder}, the same "hand-placed geometry" convention {@code
 * StartingForcesDeciderTest} already uses.
 */
class MobilizeDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;

    // Abaddon: areaCount 2, connectorSides {EAST, WEST}, unitLimitPerArea [3, 4].
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId TARSONIS = GameStateFixtures.TARSONIS;

    // Connects ABADDON<->TARSONIS; a z-axis route is used interchangeably to prove MOB-BG-100 parity.
    private static final RouteId ROUTE = new RouteId(0);
    private static final TransportId KERRIGAN_TRANSPORT = new TransportId(KERRIGAN, 0);
    private static final TransportId RAYNOR_TRANSPORT = new TransportId(RAYNOR, 0);

    private static final UnitId ZERGLING_0 = new UnitId(CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId ZERGLING_1 = new UnitId(CatalogFixtures.ZERG_ZERGLING, 1);
    private static final UnitId ZERGLING_2 = new UnitId(CatalogFixtures.ZERG_ZERGLING, 2);
    private static final UnitId ZERGLING_3 = new UnitId(CatalogFixtures.ZERG_ZERGLING, 3);
    private static final UnitId MARINE_0 = new UnitId(CatalogFixtures.TERRAN_MARINE, 0);

    private static Player player(PlayerId id, Faction faction) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false);
    }

    /** A minimal Execution-Phase state with Kerrigan's {@code order}'s {@code Frame.MobilizeFrame} open on ABADDON. */
    private static GameStateBuilder mobilizeFrameState(OrderId order) {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TARSONIS, 3)
                .stack(
                        new Frame.MobilizeFrame(order, ABADDON),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON);
    }

    // -- MOB-BG-030/CORE-BG-040/UNIT-BG-010: Command.MoveUnit legality --

    @Test
    void aLegalMoveWithinThePlanetFoldsAUnitMovedEvent() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, KERRIGAN, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1)), decided.events());
    }

    @Test
    void moveUnitWithNoMobilizeFrameOpenIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .unit(ZERGLING_0, KERRIGAN, ABADDON, 0)
                .order(order, ABADDON)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoMobilizeInProgress(order, RuleId.MOB_BG_010), refused.rejection());
    }

    @Test
    void moveUnitNamingTheWrongOrderIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId wrong = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 1);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, KERRIGAN, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, wrong, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoMobilizeInProgress(wrong, RuleId.MOB_BG_010), refused.rejection());
    }

    @Test
    void moveUnitOutOfTurnIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, KERRIGAN, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(RAYNOR, order, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(KERRIGAN, RAYNOR, RuleId.EXEC_BG_010), refused.rejection());
    }

    @Test
    void moveUnitNotControlledByThePlayerIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(MARINE_0, RAYNOR, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, MARINE_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotOwnedByPlayer(MARINE_0, RuleId.MOB_BG_030), refused.rejection());
    }

    @Test
    void moveUnitThatDoesNotExistIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotOwnedByPlayer(ZERGLING_0, RuleId.MOB_BG_030), refused.rejection());
    }

    @Test
    void moveUnitNotOnTheActivePlanetIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, KERRIGAN, TARSONIS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitNotOnActivePlanet(ZERGLING_0, ABADDON, RuleId.CORE_BG_040), refused.rejection());
    }

    @Test
    void moveUnitToAnOutOfRangeAreaIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, KERRIGAN, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaIndexOutOfRange(ABADDON, 2, RuleId.MOB_BG_030), refused.rejection());
    }

    @Test
    void moveUnitIntoAnEnemyAreaIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, KERRIGAN, ABADDON, 0)
                .unit(MARINE_0, RAYNOR, ABADDON, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaOccupiedByEnemy(ABADDON, 1, RuleId.MOB_BG_030), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_010}: area 0's printed limit is 3; three other zerglings already sit there. */
    @Test
    void moveUnitPastTheAreaUnitLimitIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, KERRIGAN, ABADDON, 1)
                .unit(ZERGLING_1, KERRIGAN, ABADDON, 0)
                .unit(ZERGLING_2, KERRIGAN, ABADDON, 0)
                .unit(ZERGLING_3, KERRIGAN, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(ABADDON, 0, 3, RuleId.UNIT_BG_010), refused.rejection());
    }

    /**
     * {@code RuleId.CORE_BG_040}: moving a unit to the exact area it already occupies is a legal,
     * if pointless, no-op — even when that area already sits at its printed limit — since {@code
     * ConstructionQuery.unitCountInAreaExcluding} doesn't double-count the mover's own prior
     * presence.
     */
    @Test
    void moveUnitToTheSameAreaItAlreadyOccupiesIsLegalEvenAtTheLimit() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, KERRIGAN, ABADDON, 0)
                .unit(ZERGLING_1, KERRIGAN, ABADDON, 0)
                .unit(ZERGLING_2, KERRIGAN, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 0)), decided.events());
    }

    // -- MOB-BG-040/070/080, CORE-BG-050/070/080: Command.TransportUnit legality --

    /**
     * {@code RuleId.MOB_BG_080}: the unit moves directly from its area on TARSONIS onto an area of
     * ABADDON — the active planet — in one step, with no intermediate area ever named. {@code
     * RuleId.CORE_BG_070}/{@code RuleId.CORE_BG_080}: {@code KERRIGAN_TRANSPORT} is what makes the
     * route usable as a bridge, but is itself never a mover — {@code Transport} has no
     * counterpart in {@code Command.TransportUnit}'s own {@code unit} field, so it could never be
     * named as the thing being relocated.
     */
    @Test
    void aLegalTransportAcrossANormalRouteFoldsAUnitMovedEvent() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, KERRIGAN, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1)), decided.events());
    }

    /**
     * {@code RuleId.MOB_BG_100}/{@code RuleId.MOB_BG_110}/{@code RuleId.MOB_BG_120}: a z-axis
     * route connecting the same two planets is accepted identically to a normal one — {@code
     * engine.query.ConstructionQuery.routeConnectsToPlanet}/{@code hasOwnTransportOnRoute} already
     * treat both route kinds the same way, so no major/minor-end or arrow-color distinction is
     * ever checked here.
     */
    @Test
    void aLegalTransportAcrossAZAxisRouteWorksIdenticallyToANormalRoute() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .zAxisRoute(ROUTE, new RouteEndpoint(TARSONIS, Side.NORTH), new RouteEndpoint(ABADDON, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, KERRIGAN, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1)), decided.events());
    }

    @Test
    void transportUnitWithNoMobilizeFrameOpenIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TARSONIS, 3)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, KERRIGAN, TARSONIS, 0)
                .order(order, ABADDON)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoMobilizeInProgress(order, RuleId.MOB_BG_010), refused.rejection());
    }

    @Test
    void transportUnitOutOfTurnIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, KERRIGAN, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(RAYNOR, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(KERRIGAN, RAYNOR, RuleId.EXEC_BG_010), refused.rejection());
    }

    @Test
    void transportUnitNotControlledByThePlayerIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(MARINE_0, RAYNOR, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, MARINE_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotOwnedByPlayer(MARINE_0, RuleId.MOB_BG_040), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_040}/{@code RuleId.MOB_BG_050}: a unit already on the active planet has
     * no route to "transport" across — proving {@code MOB-BG-050} ("units may never leave the
     * active planet") holds by construction: {@code Command.TransportUnit} has no field naming a
     * destination other than the active planet, so the only way this command could ever apply to
     * a unit already there is refused outright, before any route is even consulted.
     */
    @Test
    void transportUnitAlreadyOnTheActivePlanetIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, KERRIGAN, ABADDON, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitAlreadyOnActivePlanet(ZERGLING_0, ABADDON, RuleId.MOB_BG_040), refused.rejection());
    }

    @Test
    void transportUnitOnARouteThatDoesNotConnectTheTwoPlanetsIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, KERRIGAN, TARSONIS, 0)
                .build(); // no route named ROUTE exists at all

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RouteNotConnected(ROUTE, RuleId.MOB_BG_040), refused.rejection());
    }

    @Test
    void transportUnitWithNoFriendlyTransportOnTheRouteIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(RAYNOR_TRANSPORT, ROUTE) // an enemy transport does not help Kerrigan
                .unit(ZERGLING_0, KERRIGAN, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoFriendlyTransportOnRoute(ROUTE, RuleId.MOB_BG_070), refused.rejection());
    }

    @Test
    void transportUnitToAnOutOfRangeAreaIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, KERRIGAN, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaIndexOutOfRange(ABADDON, 2, RuleId.MOB_BG_040), refused.rejection());
    }

    @Test
    void transportUnitIntoAnEnemyAreaIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, KERRIGAN, TARSONIS, 0)
                .unit(MARINE_0, RAYNOR, ABADDON, 1)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaOccupiedByEnemy(ABADDON, 1, RuleId.MOB_BG_040), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_010}: area 0's printed limit is 3; three zerglings already sit there. */
    @Test
    void transportUnitPastTheAreaUnitLimitIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, KERRIGAN, TARSONIS, 0)
                .unit(ZERGLING_1, KERRIGAN, ABADDON, 0)
                .unit(ZERGLING_2, KERRIGAN, ABADDON, 0)
                .unit(ZERGLING_3, KERRIGAN, ABADDON, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(ABADDON, 0, 3, RuleId.UNIT_BG_010), refused.rejection());
    }

    // -- MOB-BG-020: Command.PassMobilizeStep --

    @Test
    void passMobilizeStepWithNoUnitsMovedClosesTheOrderOutImmediately() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.PassMobilizeStep(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderReturned(id, GameStateFixtures.PRIDEWATER),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR)),
                decided.events());
    }

    @Test
    void passMobilizeStepWithNoMobilizeFrameOpenIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.PassMobilizeStep(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoMobilizeInProgress(id, RuleId.MOB_BG_010), refused.rejection());
    }

    @Test
    void passMobilizeStepOutOfTurnIsRefused() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.PassMobilizeStep(GameStateFixtures.RAYNOR, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, RuleId.EXEC_BG_010),
                refused.rejection());
    }
}
