package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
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
import engine.state.Side;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;

/**
 * {@code GAL-BG-030}…{@code 080}/{@code 130} (M6.5, docs/plans/m6-setup-galaxy-plan.md): two-round
 * planet + base placement, forced routes, and the automatic Resource-card claim. Fixtures are
 * built directly with {@link GameStateBuilder} (unlike {@code SetupDeciderTest}'s M6.3/M6.4 own
 * fully-bootstrapped convention) since exercising deep galaxy-graph shapes — multi-neighbor forced
 * routes, insufficient connector slots — needs precise, hand-placed geometry that would be
 * impractical to reach by replaying a real command log every time; {@code SetupDeciderTest} itself
 * gets a genuinely end-to-end 2-player run through both rounds.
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
                PLAYER_1, ABADDON, Optional.of(new Command.PlacePlanet.Attachment(HELIOS, Side.NORTH))));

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
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_Z_AXIS_ROUTES))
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
                .planet(ABADDON, 2)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(
                PLAYER_2, HELIOS, Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.NORTH))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.PlanetPlaced(PLAYER_2, HELIOS),
                        new Event.NavigationRouteCreated(
                                new RouteId(0),
                                new RouteEndpoint(ABADDON, Side.NORTH),
                                new RouteEndpoint(HELIOS, Side.SOUTH)),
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

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(
                PLAYER_2, HELIOS, Optional.of(new Command.PlacePlanet.Attachment(TORUS, Side.NORTH))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.PlanetNotYetPlaced(TORUS, RuleId.GAL_BG_050), refused.rejection());
    }

    @Test
    void anAlreadyOccupiedConnectorSideIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(
                PLAYER_2, HELIOS, Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.NORTH))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ConnectorSideOccupied(ABADDON, Side.NORTH, RuleId.GAL_BG_050), refused.rejection());
    }

    @Test
    void aTargetPositionAlreadyOccupiedByAnotherPlanetIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2) // (0,0)
                .planet(ANTIGA_PRIME, 3) // (0,1) via ABADDON.NORTH
                .planet(HELIOS, 4) // (1,1) via ANTIGA_PRIME.EAST
                .planet(TORUS, 4) // (1,0) via ABADDON.EAST
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .route(new RouteId(1), new RouteEndpoint(ANTIGA_PRIME, Side.EAST), new RouteEndpoint(HELIOS, Side.WEST))
                .route(new RouteId(2), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(BHEKAR_RO, 3, PLAYER_2)
                .planetInHand(CHAU_SARA, 3, PLAYER_2)
                .build();

        // HELIOS's own SOUTH side is open; HELIOS + SOUTH targets (1,0), already TORUS's spot.
        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(
                PLAYER_2, BHEKAR_RO, Optional.of(new Command.PlacePlanet.Attachment(HELIOS, Side.SOUTH))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TargetPositionOccupied(RuleId.GAL_BG_050), refused.rejection());
    }

    // -- GAL-BG-060: forced navigation route placement --

    @Test
    void aPlacementGridAdjacentToASecondAlreadyPlacedPlanetForcesTheExtraRoute() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2) // (0,0)
                .planet(ANTIGA_PRIME, 3) // (0,1)
                .planet(HELIOS, 4) // (1,1) — north of the new target (1,0)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .route(new RouteId(1), new RouteEndpoint(ANTIGA_PRIME, Side.EAST), new RouteEndpoint(HELIOS, Side.WEST))
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(TORUS, 4, PLAYER_2)
                .planetInHand(BHEKAR_RO, 3, PLAYER_2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(
                PLAYER_2, TORUS, Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.EAST))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.PlanetPlaced(PLAYER_2, TORUS),
                        new Event.NavigationRouteCreated(
                                new RouteId(2),
                                new RouteEndpoint(ABADDON, Side.EAST),
                                new RouteEndpoint(TORUS, Side.WEST)),
                        new Event.NavigationRouteCreated(
                                new RouteId(3),
                                new RouteEndpoint(HELIOS, Side.SOUTH),
                                new RouteEndpoint(TORUS, Side.NORTH)),
                        new Event.BaseDecisionPending(PLAYER_2, TORUS)),
                decided.events());
    }

    @Test
    void insufficientConnectorSlotsForTheAnchorPlusForcedRoutesIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planet(ABADDON, 2) // (0,0)
                .planet(ANTIGA_PRIME, 3) // (0,1)
                .planet(HELIOS, 4) // (1,1) — north of target
                .planet(BHEKAR_RO, 3) // (0,-1)
                .planet(TORUS, 4) // (1,-1) — south of target
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .route(new RouteId(1), new RouteEndpoint(ANTIGA_PRIME, Side.EAST), new RouteEndpoint(HELIOS, Side.WEST))
                .route(new RouteId(2), new RouteEndpoint(ABADDON, Side.SOUTH), new RouteEndpoint(BHEKAR_RO, Side.NORTH))
                .route(new RouteId(3), new RouteEndpoint(BHEKAR_RO, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(CHAU_SARA, 3, PLAYER_2) // connectorSlotCount 2 (CatalogFixtures)
                .planetInHand(PRIDEWATER, 3, PLAYER_2)
                .build();

        // Target east of ABADDON, (1,0): forced to HELIOS (north) and TORUS (south) both — needs
        // 1 (anchor) + 2 (forced) = 3 slots, exceeding CHAU_SARA's printed connectorSlotCount (2).
        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(
                PLAYER_2, CHAU_SARA, Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.EAST))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.InsufficientConnectorSlots(CHAU_SARA, 3, 2, RuleId.GAL_BG_050), refused.rejection());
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
                .planet(ABADDON, 2)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                // PLAYER_2 already finished round 2 entirely (nothing left in hand), so PLAYER_1
                // — still holding his own round-2 planet — is next in reverseSeatingOrder.
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(
                PLAYER_1, ANTIGA_PRIME, Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.NORTH))));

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

        assertEquals(List.of(new Event.SetupStepAdvanced(SetupStep.PLACE_Z_AXIS_ROUTES)), events);
    }
}
