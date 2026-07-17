package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Side;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * {@code GAL-BG-050}/{@code 060} (M6.5): {@link GalaxyPlacementQuery}'s BFS position derivation
 * and forced-connection detection — tested directly, per {@code docs/plans/m6-setup-galaxy-plan
 * .md}'s own call for a suite beyond whatever {@code Command.PlacePlanet} exercises incidentally
 * (a wrong forced-route detection would otherwise look like "fewer routes than expected", easy to
 * miss in an end-to-end fixture that doesn't specifically probe multi-neighbor placements).
 */
class GalaxyPlacementQueryTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId PLAYER_1 = new PlayerId("player1");

    // Real base-game planets (CatalogFixtures): ABADDON connectorSlotCount=2, HELIOS=4, TORUS=4.
    // PlanetId shares CatalogFixtures' PlanetDefId's lowercase key string, not the printed name.
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");
    private static final PlanetId HELIOS = new PlanetId("helios");
    private static final PlanetId TORUS = new PlanetId("torus");

    @Test
    void derivePositionsIsEmptyBeforeAnyPlanetIsPlaced() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .build();

        assertEquals(Map.of(), GalaxyPlacementQuery.derivePositions(state));
    }

    @Test
    void derivePositionsPinsTheSolePlacedPlanetAtTheOrigin() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .build();

        assertEquals(Map.of(ABADDON, new GridCoordinate(0, 0)), GalaxyPlacementQuery.derivePositions(state));
    }

    @Test
    void derivePositionsWalksALinearChainOfNormalRoutes() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .planet(HELIOS, 4)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .route(new RouteId(1), new RouteEndpoint(ANTIGA_PRIME, Side.EAST), new RouteEndpoint(HELIOS, Side.WEST))
                .build();

        Map<PlanetId, GridCoordinate> positions = GalaxyPlacementQuery.derivePositions(state);

        assertEquals(new GridCoordinate(0, 0), positions.get(ABADDON));
        assertEquals(new GridCoordinate(0, 1), positions.get(ANTIGA_PRIME));
        assertEquals(new GridCoordinate(1, 1), positions.get(HELIOS));
    }

    @Test
    void derivePositionsIgnoresZAxisRoutesForPositionPurposes() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .planet(HELIOS, 4)
                .zAxisRoute(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(HELIOS, Side.SOUTH))
                .build();

        Map<PlanetId, GridCoordinate> positions = GalaxyPlacementQuery.derivePositions(state);

        assertEquals(1, positions.size(), "a z-axis-only route never links two planets positionally");
    }

    @Test
    void usedSidesCountsBothNormalAndZAxisRouteEndpoints() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .planet(HELIOS, 4)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .zAxisRoute(new RouteId(1), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(HELIOS, Side.WEST))
                .build();

        assertEquals(Set.of(Side.NORTH, Side.EAST), GalaxyPlacementQuery.usedSides(state, ABADDON));
    }

    @Test
    void openConnectorSlotsSubtractsUsedSidesFromThePrintedCount() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .build();

        // ABADDON's connectorSlotCount is 2 (CatalogFixtures); one side already used.
        assertEquals(1, GalaxyPlacementQuery.openConnectorSlots(state, CATALOG, ABADDON));
    }

    @Test
    void oppositeIsSelfInverting() {
        for (Side side : Side.values()) {
            assertEquals(side, GalaxyPlacementQuery.opposite(GalaxyPlacementQuery.opposite(side)));
        }
    }

    @Test
    void translateAppliesTheDirectionVectorOfEachSide() {
        GridCoordinate origin = new GridCoordinate(0, 0);
        assertEquals(new GridCoordinate(0, 1), GalaxyPlacementQuery.translate(origin, Side.NORTH));
        assertEquals(new GridCoordinate(0, -1), GalaxyPlacementQuery.translate(origin, Side.SOUTH));
        assertEquals(new GridCoordinate(1, 0), GalaxyPlacementQuery.translate(origin, Side.EAST));
        assertEquals(new GridCoordinate(-1, 0), GalaxyPlacementQuery.translate(origin, Side.WEST));
    }

    /**
     * {@code RuleId.GAL_BG_060}: a new planet placed where it is grid-adjacent to a
     * <em>second</em> already-placed planet (not just its intentional anchor) must report that
     * second planet as forced. ABADDON is the anchor (excluded); HELIOS ends up positioned
     * directly north of the target, via an unrelated chain through ANTIGA_PRIME.
     */
    @Test
    void forcedConnectionsFindsAGridAdjacentAlreadyPlacedNeighborOtherThanTheAnchor() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .planet(HELIOS, 4)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .route(new RouteId(1), new RouteEndpoint(ANTIGA_PRIME, Side.EAST), new RouteEndpoint(HELIOS, Side.WEST))
                .build();
        // ABADDON (0,0), ANTIGA_PRIME (0,1), HELIOS (1,1). Anchoring east of ABADDON targets
        // (1,0) — directly south of HELIOS.
        GridCoordinate target = new GridCoordinate(1, 0);

        List<GalaxyPlacementQuery.ForcedConnection> forced =
                GalaxyPlacementQuery.forcedConnections(state, target, ABADDON);

        assertEquals(1, forced.size());
        GalaxyPlacementQuery.ForcedConnection connection = forced.get(0);
        assertEquals(HELIOS, connection.neighbor());
        assertEquals(Side.SOUTH, connection.neighborSide());
        assertEquals(Side.NORTH, connection.newPlanetSide());
    }

    @Test
    void forcedConnectionsExcludesTheAnchorItself() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .build();
        GridCoordinate target = new GridCoordinate(0, 1); // north of ABADDON, the anchor position

        List<GalaxyPlacementQuery.ForcedConnection> forced =
                GalaxyPlacementQuery.forcedConnections(state, target, ABADDON);

        assertTrue(forced.isEmpty(), "the anchor planet itself is never reported as a forced extra");
    }

    /**
     * A grid-adjacent already-placed planet whose reciprocal side is already occupied — here, by
     * an unrelated z-axis route — is not "possible" and must be silently excluded, per {@code
     * GAL-BG-060}'s own "all such <em>possible</em> routes" wording.
     */
    @Test
    void forcedConnectionsSkipsANeighborWithNoOpenReciprocalSide() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .planet(TORUS, 4)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                // ANTIGA_PRIME's NORTH side is already spoken for by an unrelated z-axis route —
                // TORUS never gets a grid position at all (no NormalRoute reaches it).
                .zAxisRoute(new RouteId(1), new RouteEndpoint(ANTIGA_PRIME, Side.NORTH), new RouteEndpoint(TORUS, Side.SOUTH))
                .build();
        // ANTIGA_PRIME sits at (0,1); its open north neighbor position is (0,2).
        GridCoordinate target = new GridCoordinate(0, 2);

        List<GalaxyPlacementQuery.ForcedConnection> forced =
                GalaxyPlacementQuery.forcedConnections(state, target, ABADDON);

        assertTrue(forced.isEmpty(), "ANTIGA_PRIME's NORTH side is already used, so it can't be forced again");
    }
}
