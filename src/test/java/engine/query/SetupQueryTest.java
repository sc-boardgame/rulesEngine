package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Faction;
import engine.state.BuildingType;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RouteId;
import engine.state.SetupStep;
import engine.state.TransportId;
import engine.state.WorkerPool;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.SET_BG_020} (M6.3): {@link SetupQuery}'s derived Choose-Factions turn facts —
 * tested directly, since these are pure query calculations, not command dispatch. {@code
 * SetupDeciderTest} proves {@code SetupDecider} actually calls into these.
 */
class SetupQueryTest {

    private static final PlayerId PLAYER_1 = new PlayerId("player1");
    private static final PlayerId PLAYER_2 = new PlayerId("player2");
    private static final PlayerId PLAYER_3 = new PlayerId("player3");

    private static Player player(PlayerId id, Faction faction) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    @Test
    void currentFactionChooserIsFirstPlayerWhenNobodyHasChosenYet() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2, PLAYER_3)
                .build();

        assertEquals(Optional.of(PLAYER_1), SetupQuery.currentFactionChooser(state));
    }

    @Test
    void currentFactionChooserSkipsSeatsThatHaveAlreadyChosen() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2, PLAYER_3)
                .player(player(PLAYER_1, Faction.OVERMIND))
                .build();

        assertEquals(Optional.of(PLAYER_2), SetupQuery.currentFactionChooser(state));
    }

    @Test
    void currentFactionChooserRespectsSeatingOrderRotatedToFirstPlayer() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_2)
                .turnOrder(PLAYER_1, PLAYER_2, PLAYER_3)
                .build();

        assertEquals(Optional.of(PLAYER_2), SetupQuery.currentFactionChooser(state));
    }

    @Test
    void currentFactionChooserIsEmptyOnceEverySeatHasChosen() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .build();

        assertEquals(Optional.empty(), SetupQuery.currentFactionChooser(state));
    }

    @Test
    void isFactionClaimedIsFalseUntilSomeoneChoosesIt() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .build();

        assertFalse(SetupQuery.isFactionClaimed(state, Faction.OVERMIND));
    }

    @Test
    void isFactionClaimedIsTrueOnceAPlayerHasChosenIt() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .player(player(PLAYER_1, Faction.OVERMIND))
                .build();

        assertTrue(SetupQuery.isFactionClaimed(state, Faction.OVERMIND));
        assertFalse(SetupQuery.isFactionClaimed(state, Faction.KERRIGAN));
    }

    // -- GAL-BG-030/040/070: currentPlanetPlacer / planetsStillInHand --

    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");
    private static final PlanetId HELIOS = new PlanetId("helios");
    private static final PlanetId TORUS = new PlanetId("torus");

    @Test
    void currentPlanetPlacerIsFirstPlayerAtTheStartOfRound1() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planetInHand(ABADDON, 2, PLAYER_1)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .build();

        assertEquals(Optional.of(PLAYER_1), SetupQuery.currentPlanetPlacer(state));
    }

    @Test
    void currentPlanetPlacerSkipsWhoeverAlreadyPlacedThisRound() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1) // player1 already placed one of his two
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .planet(ABADDON, 2) // player1's already-placed planet
                .build();

        assertEquals(Optional.of(PLAYER_2), SetupQuery.currentPlanetPlacer(state));
    }

    @Test
    void currentPlanetPlacerUsesReverseSeatingOrderInRound2() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2, PLAYER_3)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_2))
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_3)
                .build();

        // reverseSeatingOrder from PLAYER_1 is [PLAYER_3, PLAYER_2, PLAYER_1] (GAL-BG-070).
        assertEquals(Optional.of(PLAYER_3), SetupQuery.currentPlanetPlacer(state));
    }

    @Test
    void currentPlanetPlacerIsEmptyWhileABaseDecisionIsPending() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        Optional.of(new Frame.PendingBaseDecision(PLAYER_1, ABADDON))))
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planetInHand(TORUS, 4, PLAYER_2)
                .planet(ABADDON, 2)
                .build();

        assertEquals(Optional.empty(), SetupQuery.currentPlanetPlacer(state));
    }

    @Test
    void currentPlanetPlacerIsEmptyOutsidePlanetPlacementSteps() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_Z_AXIS_ROUTES))
                .build();

        assertEquals(Optional.empty(), SetupQuery.currentPlanetPlacer(state));
    }

    @Test
    void planetsStillInHandCountsOnlyThatPlayersUnplacedPlanets() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .planetInHand(ABADDON, 2, PLAYER_1)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .planetInHand(HELIOS, 4, PLAYER_2)
                .planet(TORUS, 4)
                .build();

        assertEquals(2, SetupQuery.planetsStillInHand(state, PLAYER_1));
        assertEquals(1, SetupQuery.planetsStillInHand(state, PLAYER_2));
        assertEquals(0, SetupQuery.planetsStillInHand(state, PLAYER_3));
    }

    // -- GAL-BG-100: currentZAxisRoutePlacer --

    @Test
    void currentZAxisRoutePlacerIsTheHeadOfThePendingQueue() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(),
                        TreePVector.from(java.util.List.of(PLAYER_2, PLAYER_1))))
                .build();

        assertEquals(Optional.of(PLAYER_2), SetupQuery.currentZAxisRoutePlacer(state));
    }

    @Test
    void currentZAxisRoutePlacerIsEmptyOnceThePendingQueueIsExhausted() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_Z_AXIS_ROUTES))
                .build();

        assertEquals(Optional.empty(), SetupQuery.currentZAxisRoutePlacer(state));
    }

    @Test
    void currentZAxisRoutePlacerIsEmptyOutsideTheZAxisRouteStep() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .build();

        assertEquals(Optional.empty(), SetupQuery.currentZAxisRoutePlacer(state));
    }

    // -- GAL-BG-140: currentStartingForcesPlacer --

    @Test
    void currentStartingForcesPlacerIsFirstPlayerWhenNobodyHasPlacedYet() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .build();

        assertEquals(Optional.of(PLAYER_1), SetupQuery.currentStartingForcesPlacer(state));
    }

    @Test
    void currentStartingForcesPlacerSkipsWhoeverAlreadyOwnsATransport() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .transport(new TransportId(PLAYER_1, 0), new RouteId(0))
                .build();

        assertEquals(Optional.of(PLAYER_2), SetupQuery.currentStartingForcesPlacer(state));
    }

    @Test
    void currentStartingForcesPlacerIsEmptyOnceEverySeatHasPlaced() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .transport(new TransportId(PLAYER_1, 0), new RouteId(0))
                .transport(new TransportId(PLAYER_2, 0), new RouteId(0))
                .build();

        assertEquals(Optional.empty(), SetupQuery.currentStartingForcesPlacer(state));
    }

    @Test
    void currentStartingForcesPlacerIsEmptyOutsideTheStartingForcesStep() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_Z_AXIS_ROUTES))
                .build();

        assertEquals(Optional.empty(), SetupQuery.currentStartingForcesPlacer(state));
    }
}
