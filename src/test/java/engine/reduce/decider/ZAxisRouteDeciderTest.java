package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Side;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.NavigationRoute;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.SetupStep;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * {@code GAL-BG-090}…{@code 120} (M6.6, docs/plans/m6-setup-galaxy-plan.md): z-axis route
 * placement — {@code Command.PlaceZAxisRoute}'s legality, and {@code SetupDecider
 * #resolveAutoSteps}'s own z-axis turn cycle (the pending queue's population, {@code
 * GAL-BG-120}'s automatic bounce, and the step's own conclusion). Fixtures are built directly
 * with {@link GameStateBuilder}, the same "hand-placed geometry" convention {@code
 * GalaxyPlacementDeciderTest} uses — no position/orientation derivation is involved here at all
 * (unlike {@code Command.PlacePlanet}), so fixtures only ever need {@code PlanetDef
 * #connectorSides} and already-placed routes, never a BFS-consistent route graph.
 */
class ZAxisRouteDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final PlayerId PLAYER_1 = new PlayerId("player1");
    private static final PlayerId PLAYER_2 = new PlayerId("player2");

    private static final PlanetId ABADDON = new PlanetId("abaddon"); // printed {EAST, WEST}
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime"); // printed {NORTH, SOUTH, WEST}
    private static final PlanetId TORUS = new PlanetId("torus"); // printed {NORTH, EAST, SOUTH, WEST}

    // -- GAL-BG-100/110: Command.PlaceZAxisRoute legality --

    @Test
    void aLegalPairFoldsAZAxisRouteCreatedEvent() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(List.of(PLAYER_1, PLAYER_2))))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .build();
        RouteEndpoint majorEnd = new RouteEndpoint(ABADDON, Side.EAST);
        RouteEndpoint minorEnd = new RouteEndpoint(ANTIGA_PRIME, Side.NORTH);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceZAxisRoute(PLAYER_1, majorEnd, minorEnd));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.ZAxisRouteCreated(new RouteId(0), majorEnd, minorEnd, PLAYER_1)),
                decided.events());
    }

    @Test
    void onlyTheCurrentPlacerMayPlaceAZAxisRoute() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(List.of(PLAYER_1, PLAYER_2))))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceZAxisRoute(
                PLAYER_2, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(ANTIGA_PRIME, Side.NORTH)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(PLAYER_1, PLAYER_2, RuleId.GAL_BG_100), refused.rejection());
    }

    @Test
    void wrongSetupStepIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceZAxisRoute(
                PLAYER_1, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(ANTIGA_PRIME, Side.NORTH)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongSetupStep(SetupStep.PLACE_PLANETS_ROUND_1, RuleId.GAL_BG_100),
                refused.rejection());
    }

    @Test
    void wrongPhaseIsRefusedOutsideSetup() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.PlanningFrame(TreePVector.empty()))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceZAxisRoute(
                PLAYER_1, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(ANTIGA_PRIME, Side.NORTH)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.GAL_BG_100), refused.rejection());
    }

    /** {@code RuleId.GAL_BG_110}: "the two ends of the same z-axis navigation route may never connect to the same planet." */
    @Test
    void endpointsSharingAPlanetAreRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(List.of(PLAYER_1, PLAYER_2))))
                .planet(ABADDON, 2)
                // A second open planet keeps decide's resolveAutoSteps prelude from bouncing
                // (GAL-BG-120) before the command under test is even dispatched.
                .planet(ANTIGA_PRIME, 3)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceZAxisRoute(
                PLAYER_1, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(ABADDON, Side.WEST)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ZAxisEndpointsShareSamePlanet(ABADDON, RuleId.GAL_BG_110), refused.rejection());
    }

    @Test
    void anEndpointOnAPlanetNotYetPlacedIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(List.of(PLAYER_1, PLAYER_2))))
                .planet(ABADDON, 2)
                // A second open planet keeps decide's resolveAutoSteps prelude from bouncing
                // (GAL-BG-120) before the command under test is even dispatched.
                .planet(ANTIGA_PRIME, 3)
                .planetInHand(TORUS, 4, PLAYER_2) // drawn but not yet placed
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceZAxisRoute(
                PLAYER_1, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.NORTH)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.PlanetNotYetPlaced(TORUS, RuleId.GAL_BG_100), refused.rejection());
    }

    @Test
    void anUnprintedConnectorSideIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(List.of(PLAYER_1, PLAYER_2))))
                .planet(ABADDON, 2) // printed {EAST, WEST} — no NORTH at all
                .planet(ANTIGA_PRIME, 3)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceZAxisRoute(
                PLAYER_1, new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.NORTH)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ConnectorSideNotPrinted(ABADDON, Side.NORTH, RuleId.GAL_BG_100), refused.rejection());
    }

    @Test
    void anAlreadyOccupiedConnectorSideIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(List.of(PLAYER_1, PLAYER_2))))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(ANTIGA_PRIME, Side.WEST))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceZAxisRoute(
                PLAYER_1, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(ANTIGA_PRIME, Side.NORTH)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ConnectorSideOccupied(ABADDON, Side.EAST, RuleId.GAL_BG_100), refused.rejection());
    }

    // -- GAL-BG-090/100: resolveAutoSteps populates and drains the pending queue --

    @Test
    void resolveAutoStepsDoesNothingWhileALegalPlacementRemains() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(List.of(PLAYER_1, PLAYER_2))))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(List.of(), events);
    }

    @Test
    void resolveAutoStepsAdvancesToPlaceStartingForcesOnceThePendingQueueEmpties() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_Z_AXIS_ROUTES))
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(List.of(new Event.SetupStepAdvanced(SetupStep.PLACE_STARTING_FORCES)), events);
    }

    /**
     * {@code RuleId.GAL_BG_120}: with no two distinct placed planets sharing an open connector
     * slot, every remaining player's turn bounces automatically, in order, then the step
     * concludes — all in the same cascade, since each bounce leaves the board no less exhausted
     * for the next player.
     */
    @Test
    void resolveAutoStepsBouncesEveryRemainingPlayerWhenNoLegalPlacementExistsAtAll() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(List.of(PLAYER_1, PLAYER_2))))
                .planet(ABADDON, 2) // the only placed planet — no second planet to pair it with
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(
                List.of(
                        new Event.ZAxisRouteUnplaceable(PLAYER_1),
                        new Event.ZAxisRouteUnplaceable(PLAYER_2),
                        new Event.SetupStepAdvanced(SetupStep.PLACE_STARTING_FORCES)),
                events);
    }

    /**
     * {@code RuleId.GAL_BG_090}/{@code GAL_BG_100}: transitioning out of {@code
     * PLACE_PLANETS_ROUND_2} bundles the fresh step's own seating-order schedule
     * ({@code Event.ZAxisRoutePlacementBegan}) alongside the generic step-advance — proven here
     * via a state that's just concluded round 2 (mirrors {@code GalaxyPlacementDeciderTest
     * .resolveAutoStepsAdvancesToPlaceZAxisRoutesOnceRoundTwoConcludes}, the M6.5-side half of
     * this same transition).
     */
    @Test
    void resolveAutoStepsBeginsTheZAxisRouteStepWithASeatingOrderSchedule() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_2))
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(
                List.of(
                        new Event.ZAxisRoutePlacementBegan(TreePVector.from(List.of(PLAYER_1, PLAYER_2))),
                        new Event.SetupStepAdvanced(SetupStep.PLACE_Z_AXIS_ROUTES),
                        new Event.ZAxisRouteUnplaceable(PLAYER_1),
                        new Event.ZAxisRouteUnplaceable(PLAYER_2),
                        new Event.SetupStepAdvanced(SetupStep.PLACE_STARTING_FORCES)),
                events);
    }
}
