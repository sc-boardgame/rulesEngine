package engine.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.util.List;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * Per-shape serialization round-trip coverage: one representative instance of <em>every</em>
 * state record shape is serialized and deserialized and must come back equal by value
 * (architecture.md §1 "serializable snapshot"; the standing convention in implementation-plan.md
 * §2 that every new state shape gets a round-trip test). The whole-state test in
 * {@link GameStateSerializationTest} covers these transitively; this makes the per-shape
 * guarantee explicit so a future regression on any single record is caught precisely.
 */
class StateShapeSerializationTest {

    private static final PlayerId P = new PlayerId("p");
    private static final PlanetId PLANET = new PlanetId("planet");
    private static final AreaId AREA = new AreaId("area");
    private static final RouteId ROUTE = new RouteId("route");

    /** One representative, non-degenerate instance of each serializable state shape. */
    private static List<Object> allShapes() {
        return List.of(
                // typed IDs
                P, PLANET, AREA, ROUTE, new UnitId("u"), new BaseId("b"),
                new TransportId("t"), new OrderId("o"), new ResourceCardId("rc"),
                new EventCardId("e"), new CombatCardId("c"),
                // scalar/config shapes
                Rng.seeded(42L),
                new Ruleset(true, HashTreePSet.<Variant>empty().plus(Variant.TEAM_PLAY)),
                Visibility.empty(),
                // entity records
                new Player(P, Race.TERRAN, "raynor", 2),
                new Planet(PLANET, "Char", TreePVector.from(List.of(AREA))),
                new Area(AREA, PLANET, 3),
                new Route(ROUTE, PLANET, new PlanetId("aiur"), RouteKind.Z_AXIS),
                new Unit(new UnitId("u"), P, "marine", UnitClass.FLYING, AREA),
                new Base(new BaseId("b"), P, AREA),
                new Transport(new TransportId("t"), P, ROUTE),
                new Order(new OrderId("o"), P, OrderType.SPECIAL_MOBILIZE),
                new OrderStack(PLANET, TreePVector.from(List.of(new OrderId("o1"), new OrderId("o2")))),
                // nullable-field cases: permanent (null area) and unclaimed (null owner)
                new ResourceCard(new ResourceCardId("rc"), ResourceKind.MINERAL, 3,
                        DepletionState.PARTIALLY_DEPLETED, null, null, true, 2),
                new WorkerPool(P, 4, 1),
                new CombatDeck(P, TreePVector.from(List.of(new CombatCardId("c1"))),
                        TreePVector.empty(), TreePVector.from(List.of(new CombatCardId("c2")))),
                new EventDeck(TreePVector.from(List.of(new EventCardId("e1")))),
                new ConquestTrack(HashTreePMap.<PlayerId, Integer>empty().plus(P, 5)),
                // flow-machine shapes (M2): frames, an input request, and a populated Flow
                new Frame.TurnFrame(P),
                new Frame.PhaseFrame(Phase.PLANNING, TreePVector.from(List.of(P))),
                new InputRequest.AwaitOrderPlacement(P),
                GameStateBuilder.twoPlayerPlanningStart().flow(),
                // aggregates
                GameStateBuilder.twoPlayerMidGame().entities(),
                GameStateBuilder.twoPlayerMidGame().flow(),
                GameStateBuilder.twoPlayerMidGame());
    }

    @TestFactory
    List<DynamicTest> everyStateShapeRoundTrips() {
        return allShapes().stream()
                .map(shape -> DynamicTest.dynamicTest(
                        shape.getClass().getSimpleName(),
                        () -> {
                            Object copy = Serialization.roundTrip(shape);
                            assertEquals(shape, copy);
                            assertNotSame(shape, copy);
                        }))
                .toList();
    }
}
