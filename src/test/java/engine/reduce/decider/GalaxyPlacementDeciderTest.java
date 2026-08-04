package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Side;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.GalaxyPlacementQuery;
import engine.query.GridCoordinate;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.SetupStep;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code GAL-BG-030}…{@code 080}/{@code 130} (M6.5, docs/plans/m6-setup-galaxy-plan.md; connector-
 * side modeling corrected post-M6.5, then corrected again to derive orientation via {@code
 * GalaxyPlacementQuery.derivePlacements} rather than store it): two-round planet + base placement,
 * forced routes, and the automatic Resource-card claim. Fixtures are built directly with {@link
 * GameStateBuilder} (unlike {@code SetupDeciderTest}'s M6.3/M6.4 own fully-bootstrapped
 * convention) since exercising deep galaxy-graph shapes — multi-neighbor forced routes, unprinted
 * connector sides — needs precise, hand-placed geometry that would be impractical to reach by
 * replaying a real command log every time; {@code SetupDeciderTest} itself gets a genuinely
 * end-to-end 2-player run through both rounds. {@link GameStateBuilder#planet} places a planet
 * with no orientation of its own to set — it's derived from the BFS anchor (the lowest {@code
 * PlanetId} by name among already-placed planets) and the routes connecting it back, per {@code
 * GalaxyPlacementQuery#derivePlacements}. Most background chains in these fixtures happen to
 * derive every planet to identity ({@code Side.NORTH}) orientation given their route data — worked
 * out by hand per fixture, not assumed — so their *effective* (rotated) connector sides equal
 * their raw catalog {@code PlanetDef#connectorSides} directly in those cases (e.g. {@code ABADDON}
 * only ever has {@code EAST}/{@code WEST} open, never {@code NORTH}/{@code SOUTH}); {@code
 * theNewPlanetsChosenPrintedAnchorSideDeterminesWhichForcedConnectionsOccur}'s second placement is
 * the deliberate exception, where the newly-placed planet's own derived orientation is non-identity
 * ({@code Side.EAST}) and every route endpoint installed on it must be converted back to its own
 * printed frame accordingly. {@code
 * anExistingPlanetsPrintedSideIsRotatedByItsOwnDerivedOrientation} is the mirror-image deliberate
 * exception on the *existing* side of an attachment instead: the planet being attached *to* has a
 * non-identity derived orientation ({@code Side.WEST}), proving {@code Attachment
 * .existingPlanetPrintedSide} is read in that planet's own printed frame and rotated by {@code
 * decide}, never treated as an already-compass value.
 */
class GalaxyPlacementDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final PlayerId PLAYER_1 = new PlayerId("player1");
    private static final PlayerId PLAYER_2 = new PlayerId("player2");

    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");
    private static final PlanetId BHEKAR_RO = new PlanetId("bhekar_ro");
    private static final PlanetId CHAU_SARA = new PlanetId("chau_sara");
    private static final PlanetId HELIOS = new PlanetId("helios");
    private static final PlanetId PRIDEWATER = new PlanetId("pridewater");
    private static final PlanetId TORUS = new PlanetId("torus");

    // -- GAL-BG-030: the very first placement --

    @Test
    void theVeryFirstPlacementNeedsNoAttachmentAndFoldsAPendingBaseDecision() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planetInHand(ABADDON, 2, PLAYER_1)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlacePlanet(PLAYER_1, ABADDON, Optional.empty()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.PlanetPlaced(PLAYER_1, ABADDON),
                        new Event.BaseDecisionPending(PLAYER_1, ABADDON)),
                decided.events());
    }

    @Test
    void onlyTheCurrentPlacerMayPlaceAPlanet() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planetInHand(ABADDON, 2, PLAYER_1)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlacePlanet(PLAYER_2, HELIOS, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(PLAYER_1, PLAYER_2, RuleId.GAL_BG_040), refused.rejection());
    }

    @Test
    void anAttachmentOnTheVeryFirstPlacementIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planetInHand(ABADDON, 2, PLAYER_1)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(
                PLAYER_1, ABADDON, Optional.of(new Command.PlacePlanet.Attachment(HELIOS, Side.NORTH, Side.EAST))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AttachmentRequired(RuleId.GAL_BG_050), refused.rejection());
    }

    @Test
    void aMissingAttachmentAfterTheFirstPlacementIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2) // player1's own already-placed planet, base already resolved
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlacePlanet(PLAYER_2, HELIOS, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AttachmentRequired(RuleId.GAL_BG_050), refused.rejection());
    }

    @Test
    void placingAPlanetNotInHandIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planetInHand(ABADDON, 2, PLAYER_1)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlacePlanet(PLAYER_1, HELIOS, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.PlanetNotInHand(HELIOS, RuleId.GAL_BG_030), refused.rejection());
    }

    @Test
    void wrongSetupStepIsRefused() {
        // A nonempty pendingZAxisRoutePlacement, with at least one legal z-axis placement still
        // available, keeps decide's resolveAutoSteps prelude from fast-forwarding straight past
        // this step (an empty queue reads as "everyone's already gone," and zero legal placements
        // reads as GAL-BG-120's forced bounce — see Frame.SetupFrame.pendingZAxisRoutePlacement's
        // own Javadoc).
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(), TreePVector.from(List.of(PLAYER_1, PLAYER_2))))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlacePlanet(PLAYER_1, ABADDON, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongSetupStep(SetupStep.PLACE_Z_AXIS_ROUTES, RuleId.GAL_BG_030), refused.rejection());
    }

    @Test
    void wrongPhaseIsRefusedOutsideSetup() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.PlanningFrame(org.pcollections.TreePVector.empty()))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlacePlanet(PLAYER_1, ABADDON, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.GAL_BG_030), refused.rejection());
    }

    // -- GAL-BG-040/050: anchored placement --

    @Test
    void anAnchoredPlacementFoldsOneNavigationRouteAndAPendingBaseDecision() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2) // printed {EAST, WEST} only
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_2, HELIOS,
                Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.EAST, Side.WEST))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.PlanetPlaced(PLAYER_2, HELIOS),
                        new Event.NavigationRouteCreated(
                                new RouteId(0),
                                new RouteEndpoint(ABADDON, Side.EAST),
                                new RouteEndpoint(HELIOS, Side.WEST)),
                        new Event.BaseDecisionPending(PLAYER_2, HELIOS)),
                decided.events());
    }

    @Test
    void anExistingPlanetNotYetPlacedIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_2, HELIOS,
                Optional.of(new Command.PlacePlanet.Attachment(TORUS, Side.NORTH, Side.WEST))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.PlanetNotYetPlaced(TORUS, RuleId.GAL_BG_050), refused.rejection());
    }

    @Test
    void anExistingPlanetsUnprintedSideIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2) // printed {EAST, WEST} — no NORTH at all
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_2, HELIOS,
                Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.NORTH, Side.WEST))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ConnectorSideNotPrinted(ABADDON, Side.NORTH, RuleId.GAL_BG_050), refused.rejection());
    }

    @Test
    void aNewPlanetsUnprintedSideIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2) // printed {EAST, WEST}
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(BHEKAR_RO, 3, PLAYER_2) // printed {NORTH, SOUTH} — no EAST at all
                .planetInHand(PRIDEWATER, 3, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_2, BHEKAR_RO,
                Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.EAST, Side.EAST))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ConnectorSideNotPrinted(BHEKAR_RO, Side.EAST, RuleId.GAL_BG_050), refused.rejection());
    }

    @Test
    void anAlreadyOccupiedConnectorSideIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2) // printed {EAST, WEST}
                .planet(ANTIGA_PRIME, 3) // printed {NORTH, SOUTH, WEST}
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(ANTIGA_PRIME, Side.WEST))
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_2, HELIOS,
                Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.EAST, Side.WEST))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ConnectorSideOccupied(ABADDON, Side.EAST, RuleId.GAL_BG_050), refused.rejection());
    }

    @Test
    void aTargetPositionAlreadyOccupiedByAnotherPlanetIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2) // (0,0) — anchor
                .planet(ANTIGA_PRIME, 3) // (0,1) via ABADDON.NORTH... not printed, but background
                .planet(HELIOS, 4) // (1,1) via ANTIGA_PRIME.EAST
                .planet(TORUS, 4) // (1,0) via ABADDON.EAST
                // Background routes only feed derivePlacements/usedSides — decide never re-validates
                // an already-placed route's own printed sides, only the attachment under test.
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .route(new RouteId(1), new RouteEndpoint(ANTIGA_PRIME, Side.EAST), new RouteEndpoint(HELIOS, Side.WEST))
                .route(new RouteId(2), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(BHEKAR_RO, 3, PLAYER_2)
                .planetInHand(CHAU_SARA, 3, PLAYER_2)
                .build();

        // HELIOS's own SOUTH side is open; HELIOS + SOUTH targets (1,0), already TORUS's spot.
        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_2, BHEKAR_RO,
                Optional.of(new Command.PlacePlanet.Attachment(HELIOS, Side.SOUTH, Side.NORTH))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TargetPositionOccupied(RuleId.GAL_BG_050), refused.rejection());
    }

    /**
     * The mirror image of {@code theNewPlanetsChosenPrintedAnchorSideDeterminesWhichForcedConnectionsOccur}:
     * here it's the planet being attached *to* that has a non-identity derived orientation, proving
     * {@code Attachment.existingPlanetPrintedSide} is read in {@code ANTIGA_PRIME}'s own printed
     * frame and rotated by {@code decide} using its derived orientation — never treated as an
     * already-compass value the caller must have pre-rotated themselves.
     */
    @Test
    void anExistingPlanetsPrintedSideIsRotatedByItsOwnDerivedOrientation() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2) // (0,0) — BFS anchor (lowest name), identity orientation
                // ANTIGA_PRIME's printed NORTH (not its "natural" WEST) is the connector used to
                // reach ABADDON — a genuine rotation: derived orientation Side.WEST, leaving
                // printed SOUTH/WEST open, mapping to compass EAST/SOUTH respectively.
                .planet(ANTIGA_PRIME, 3) // (1,0) via ABADDON.EAST -- ANTIGA_PRIME.NORTH
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(ANTIGA_PRIME, Side.NORTH))
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(BHEKAR_RO, 3, PLAYER_2) // printed {NORTH, SOUTH}
                .planetInHand(CHAU_SARA, 3, PLAYER_2)
                .build();

        // existingPlanetPrintedSide = SOUTH names ANTIGA_PRIME's own open printed connector; given
        // its derived Side.WEST orientation that connector faces compass EAST, not compass SOUTH.
        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_2, BHEKAR_RO,
                Optional.of(new Command.PlacePlanet.Attachment(ANTIGA_PRIME, Side.SOUTH, Side.NORTH))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.PlanetPlaced(PLAYER_2, BHEKAR_RO),
                        // The stored ANTIGA_PRIME endpoint is Side.SOUTH verbatim — the printed
                        // side actually named, with no conversion. A pre-fix implementation
                        // reading the same SOUTH value as already-compass would instead have
                        // stored Side.WEST here (the printed side that happens to produce compass
                        // SOUTH under this planet's own orientation).
                        new Event.NavigationRouteCreated(
                                new RouteId(1),
                                new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH),
                                new RouteEndpoint(BHEKAR_RO, Side.NORTH)),
                        new Event.BaseDecisionPending(PLAYER_2, BHEKAR_RO)),
                decided.events());

        // And the derived position it actually lands at is (2,0) — east of ANTIGA_PRIME — not
        // (1,-1), the position a pre-fix implementation (reading SOUTH as already-compass) would
        // have used instead.
        GameState next = Applier.applyAll(state, decided.events());
        GalaxyPlacementQuery.Placement bhekarRoPlacement =
                GalaxyPlacementQuery.derivePlacements(next).get(BHEKAR_RO);
        assertEquals(new GridCoordinate(2, 0), bhekarRoPlacement.position());
    }

    // -- GAL-BG-060: forced navigation route placement --

    @Test
    void aPlacementGridAdjacentToASecondAlreadyPlacedPlanetForcesTheExtraRoute() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ANTIGA_PRIME, 3) // (0,0) — BFS anchor (lowest name)
                .planet(CHAU_SARA, 3) // (0,-1) via ANTIGA_PRIME.SOUTH
                .planet(HELIOS, 4) // (-1,-1) — south of the new target (-1,0)
                .route(new RouteId(0), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH), new RouteEndpoint(CHAU_SARA, Side.NORTH))
                .route(new RouteId(1), new RouteEndpoint(CHAU_SARA, Side.WEST), new RouteEndpoint(HELIOS, Side.EAST))
                .base(new BaseId(PLAYER_1, 0), ANTIGA_PRIME, 0)
                .planetInHand(TORUS, 4, PLAYER_2)
                .planetInHand(BHEKAR_RO, 3, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_2, TORUS,
                Optional.of(new Command.PlacePlanet.Attachment(ANTIGA_PRIME, Side.WEST, Side.EAST))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.PlanetPlaced(PLAYER_2, TORUS),
                        new Event.NavigationRouteCreated(
                                new RouteId(2),
                                new RouteEndpoint(ANTIGA_PRIME, Side.WEST),
                                new RouteEndpoint(TORUS, Side.EAST)),
                        new Event.NavigationRouteCreated(
                                new RouteId(3),
                                new RouteEndpoint(HELIOS, Side.NORTH),
                                new RouteEndpoint(TORUS, Side.SOUTH)),
                        new Event.BaseDecisionPending(PLAYER_2, TORUS)),
                decided.events());
    }

    /**
     * The rotation-matters scenario ({@code GAL-BG-050}'s "any position/orientation"): the same
     * target position, reached via the same intentional anchor, produces two different sets of
     * forced connections depending only on which of the new planet's own printed connectors the
     * player names as the anchor — proving orientation is a real choice, and that a forced
     * connection never fires unless the new planet's own rotated layout actually has a connector
     * facing that neighbor (the M6.5 bug this correction fixes: the old code tried all four
     * compass sides unconditionally).
     */
    @Test
    void theNewPlanetsChosenPrintedAnchorSideDeterminesWhichForcedConnectionsOccur() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ANTIGA_PRIME, 3) // (0,0) — BFS anchor (lowest name)
                .planet(HELIOS, 4) // (-1,0) via ANTIGA_PRIME.WEST
                .planet(TORUS, 4) // (0,-1) via ANTIGA_PRIME.SOUTH — ends up east of the new target
                .route(new RouteId(0), new RouteEndpoint(HELIOS, Side.EAST), new RouteEndpoint(ANTIGA_PRIME, Side.WEST))
                .route(new RouteId(1), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH), new RouteEndpoint(TORUS, Side.NORTH))
                .base(new BaseId(PLAYER_1, 0), ANTIGA_PRIME, 0)
                .planetInHand(CHAU_SARA, 3, PLAYER_2) // printed {NORTH, WEST}
                .planetInHand(PRIDEWATER, 3, PLAYER_2)
                .build();

        // Choice 1: CHAU_SARA's printed NORTH anchors to HELIOS.SOUTH -> identity rotation -> its
        // other printed connector (WEST) stays WEST, which doesn't face TORUS (east of the
        // target) -> no forced connection, even though TORUS sits right there.
        DecideOutcome noForce = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_2, CHAU_SARA,
                Optional.of(new Command.PlacePlanet.Attachment(HELIOS, Side.SOUTH, Side.NORTH))));
        DecideOutcome.Decided noForceDecided = assertInstanceOf(DecideOutcome.Decided.class, noForce);
        assertEquals(
                List.of(
                        new Event.PlanetPlaced(PLAYER_2, CHAU_SARA),
                        new Event.NavigationRouteCreated(
                                new RouteId(2),
                                new RouteEndpoint(HELIOS, Side.SOUTH),
                                new RouteEndpoint(CHAU_SARA, Side.NORTH)),
                        new Event.BaseDecisionPending(PLAYER_2, CHAU_SARA)),
                noForceDecided.events());

        // Choice 2: CHAU_SARA's printed WEST anchors to HELIOS.SOUTH instead -> a real rotation ->
        // its other printed connector (NORTH) now faces EAST -> TORUS sits there with an open
        // reciprocal (WEST) -> the extra route is forced.
        DecideOutcome forced = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_2, CHAU_SARA,
                Optional.of(new Command.PlacePlanet.Attachment(HELIOS, Side.SOUTH, Side.WEST))));
        DecideOutcome.Decided forcedDecided = assertInstanceOf(DecideOutcome.Decided.class, forced);
        // Every route endpoint installed is a *printed* side (RouteEndpoint's post-v2 meaning):
        // the anchor route's CHAU_SARA end is the player's own chosen newPlanetPrintedSide (WEST)
        // verbatim, and the forced route's CHAU_SARA end is CHAU_SARA's *other* printed connector
        // (NORTH) — its rotated-to-compass-EAST facing converted back to CHAU_SARA's own printed
        // frame (orientation EAST), not the raw compass value a pre-correction reader might expect.
        assertEquals(
                List.of(
                        new Event.PlanetPlaced(PLAYER_2, CHAU_SARA),
                        new Event.NavigationRouteCreated(
                                new RouteId(2),
                                new RouteEndpoint(HELIOS, Side.SOUTH),
                                new RouteEndpoint(CHAU_SARA, Side.WEST)),
                        new Event.NavigationRouteCreated(
                                new RouteId(3),
                                new RouteEndpoint(TORUS, Side.WEST),
                                new RouteEndpoint(CHAU_SARA, Side.NORTH)),
                        new Event.BaseDecisionPending(PLAYER_2, CHAU_SARA)),
                forcedDecided.events());
    }

    // -- GAL-BG-070: round 2 reversed turn order --

    @Test
    void round2UsesReverseSeatingOrder() {
        PlayerId player3 = new PlayerId("player3");
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2, player3)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_2))
                .planet(TORUS, 4) // stands in for round 1's already-placed planets
                .planetInHand(ABADDON, 2, PLAYER_1)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_2)
                .planetInHand(HELIOS, 4, player3)
                .base(new BaseId(PLAYER_1, 0), TORUS, 0)
                .base(new BaseId(PLAYER_2, 0), TORUS, 1)
                .base(new BaseId(player3, 0), TORUS, 2)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlacePlanet(player3, HELIOS, Optional.empty()));

        // player3 is last in seating order, so first in round 2's reverse order — but this is not
        // the very first placement of the game (nothing is on the table yet either way), so an
        // attachment is still required regardless of turn order; refused for that reason, not
        // NotYourTurn, proving player3 really is the current placer.
        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AttachmentRequired(RuleId.GAL_BG_050), refused.rejection());
    }

    // -- GAL-BG-030/040/080/130: PlaceBase / DeclineBasePlacement --

    /** {@code RuleId.GAL_BG_130}: founding a base automatically claims every Resource card printed on its planet. */
    @Test
    void placingABaseClaimsEveryResourceCardOnThePlanet() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        Optional.of(new Frame.PendingBaseDecision(PLAYER_1, PRIDEWATER))))
                .planet(PRIDEWATER, 3)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceBase(PLAYER_1, PRIDEWATER, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.BasePlaced placed = assertInstanceOf(Event.BasePlaced.class, decided.events().get(0));
        assertEquals(PLAYER_1, placed.player());
        assertEquals(new BaseId(PLAYER_1, 0), placed.base());
        assertEquals(PRIDEWATER, placed.planet());
        assertEquals(1, placed.areaIndex());
        assertEquals(
                Set.of(
                        new ResourceCardId.AreaResourceCardId(PRIDEWATER, 0),
                        new ResourceCardId.AreaResourceCardId(PRIDEWATER, 1),
                        new ResourceCardId.AreaResourceCardId(PRIDEWATER, 2)),
                HashTreePSet.from(placed.claimedResourceCards()));
        assertEquals(1, decided.events().size());
    }

    @Test
    void placingABaseOutsideThePlanetsAreaCountIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        Optional.of(new Frame.PendingBaseDecision(PLAYER_1, PRIDEWATER))))
                .planet(PRIDEWATER, 3)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceBase(PLAYER_1, PRIDEWATER, 5));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaIndexOutOfRange(PRIDEWATER, 5, RuleId.GAL_BG_030), refused.rejection());
    }

    /**
     * {@code RuleId.UNIT_BW_017} (BW4.3 follow-up): a starting base may not be founded in Avernus
     * Station's area 1, its one {@code FLYING_ONLY} area — the one base-minting entry point the
     * milestone's own F8 audit initially missed.
     */
    @Test
    void placingABaseInAFlyingOnlyAreaIsRefused() {
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        Optional.of(new Frame.PendingBaseDecision(PLAYER_1, avernus))))
                .planet(avernus, 3)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceBase(PLAYER_1, avernus, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsBaseOrInstallation(avernus, 1, RuleId.UNIT_BW_017), refused.rejection());
    }

    @Test
    void placingABaseWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(PRIDEWATER, 3)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceBase(PLAYER_1, PRIDEWATER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoBaseDecisionPending(RuleId.GAL_BG_030), refused.rejection());
    }

    @Test
    void placingABaseForSomeoneElsesPendingDecisionIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        Optional.of(new Frame.PendingBaseDecision(PLAYER_1, PRIDEWATER))))
                .planet(PRIDEWATER, 3)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceBase(PLAYER_2, PRIDEWATER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoBaseDecisionPending(RuleId.GAL_BG_030), refused.rejection());
    }

    @Test
    void decliningABaseInRoundOneClearsThePendingDecision() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        Optional.of(new Frame.PendingBaseDecision(PLAYER_1, ABADDON))))
                .planet(ABADDON, 2)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DeclineBasePlacement(PLAYER_1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BasePlacementDeclined(PLAYER_1, ABADDON)), decided.events());

        GameState next = Applier.applyAll(state, decided.events());
        Frame.SetupFrame frame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertTrue(frame.pendingBaseDecision().isEmpty());
    }

    @Test
    void decliningABaseInRoundTwoIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_2,
                        Optional.of(new Frame.PendingBaseDecision(PLAYER_1, ABADDON))))
                .planet(ABADDON, 2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DeclineBasePlacement(PLAYER_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongSetupStep(SetupStep.PLACE_PLANETS_ROUND_2, RuleId.GAL_BG_080),
                refused.rejection());
    }

    // -- GAL-BG-030/040: a player who already has a base is never offered a base decision --

    @Test
    void aPlayerWhoAlreadyHasABaseGetsNoPendingDecisionOnHisSecondPlacement() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_2))
                .planet(ABADDON, 2) // printed {EAST, WEST}
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1) // printed {NORTH, SOUTH, WEST}
                // PLAYER_2 already finished round 2 entirely (nothing left in hand), so PLAYER_1
                // — still holding his own round-2 planet — is next in reverseSeatingOrder.
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_1, ANTIGA_PRIME,
                Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.EAST, Side.WEST))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(
                decided.events().stream().noneMatch(event -> event instanceof Event.BaseDecisionPending),
                "a player who already has a base is never re-offered the decision");
    }

    // -- resolveAutoSteps: round completion --

    @Test
    void resolveAutoStepsAdvancesToRoundTwoOnceEveryoneHasPlacedAndResolved() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planet(HELIOS, 4)
                .base(new BaseId(PLAYER_2, 0), HELIOS, 0)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(List.of(new Event.SetupStepAdvanced(SetupStep.PLACE_PLANETS_ROUND_2)), events);
    }

    @Test
    void resolveAutoStepsDoesNothingWhileABaseDecisionIsStillPending() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        Optional.of(new Frame.PendingBaseDecision(PLAYER_1, ABADDON))))
                .planet(ABADDON, 2)
                .planet(HELIOS, 4)
                .base(new BaseId(PLAYER_2, 0), HELIOS, 0)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(List.of(), events);
    }

    @Test
    void resolveAutoStepsAdvancesToPlaceZAxisRoutesOnceRoundTwoConcludes() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_2))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planet(HELIOS, 4)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_2, 0), HELIOS, 0)
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        // M6.6: bundled with Event.ZAxisRoutePlacementBegan's own fresh seating-order schedule,
        // content event leading, generic step-advance trailing (maybeAdvancePastRound's convention).
        assertEquals(
                List.of(
                        new Event.ZAxisRoutePlacementBegan(TreePVector.from(List.of(PLAYER_1, PLAYER_2))),
                        new Event.SetupStepAdvanced(SetupStep.PLACE_Z_AXIS_ROUTES)),
                events);
    }
}
