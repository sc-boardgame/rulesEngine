package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Side;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * {@code GAL-BG-050}/{@code 060} (M6.5; connector-side modeling corrected post-M6.5, then
 * corrected again to derive orientation alongside position rather than store it): {@link
 * GalaxyPlacementQuery}'s BFS position+orientation derivation, printed/compass rotation math, and
 * forced-connection detection — tested directly, per {@code docs/plans/m6-setup-galaxy-plan.md}'s
 * own call for a suite beyond whatever {@code Command.PlacePlanet} exercises incidentally (a wrong
 * forced-route detection would otherwise look like "fewer routes than expected", easy to miss in
 * an end-to-end fixture that doesn't specifically probe multi-neighbor placements).
 */
class GalaxyPlacementQueryTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId PLAYER_1 = new PlayerId("player1");

    // Real base-game planets (CatalogFixtures): ABADDON printed {EAST, WEST}, HELIOS/TORUS all four.
    // PlanetId shares CatalogFixtures' PlanetDefId's lowercase key string, not the printed name.
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");
    private static final PlanetId HELIOS = new PlanetId("helios");
    private static final PlanetId TORUS = new PlanetId("torus");

    @Test
    void derivePlacementsIsEmptyBeforeAnyPlanetIsPlaced() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .build();

        assertEquals(Map.of(), GalaxyPlacementQuery.derivePlacements(state));
    }

    @Test
    void derivePlacementsPinsTheSolePlacedPlanetAtTheOriginWithIdentityOrientation() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .build();

        assertEquals(
                Map.of(ABADDON, new GalaxyPlacementQuery.Placement(new GridCoordinate(0, 0), Side.NORTH)),
                GalaxyPlacementQuery.derivePlacements(state));
    }

    @Test
    void derivePlacementsWalksALinearChainOfNormalRoutes() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .planet(HELIOS, 4)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .route(new RouteId(1), new RouteEndpoint(ANTIGA_PRIME, Side.EAST), new RouteEndpoint(HELIOS, Side.WEST))
                .build();

        Map<PlanetId, GalaxyPlacementQuery.Placement> placements = GalaxyPlacementQuery.derivePlacements(state);

        assertEquals(new GridCoordinate(0, 0), placements.get(ABADDON).position());
        assertEquals(new GridCoordinate(0, 1), placements.get(ANTIGA_PRIME).position());
        assertEquals(new GridCoordinate(1, 1), placements.get(HELIOS).position());
    }

    @Test
    void derivePlacementsIgnoresZAxisRoutesForPositionPurposes() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .planet(HELIOS, 4)
                .zAxisRoute(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(HELIOS, Side.SOUTH))
                .build();

        Map<PlanetId, GalaxyPlacementQuery.Placement> placements = GalaxyPlacementQuery.derivePlacements(state);

        assertEquals(1, placements.size(), "a z-axis-only route never links two planets positionally");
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
    void openSidesSubtractsUsedSidesFromTheEffectivePrintedLayout() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2) // printed {EAST, WEST}, default orientation NORTH (identity)
                .planet(ANTIGA_PRIME, 3)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(ANTIGA_PRIME, Side.WEST))
                .build();

        assertEquals(Set.of(Side.WEST), GalaxyPlacementQuery.openSides(state, CATALOG, ABADDON));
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

    @Test
    void compassSideAndOrientationForAreExactInverses() {
        for (Side printedSide : Side.values()) {
            for (Side orientation : Side.values()) {
                Side compass = GalaxyPlacementQuery.compassSide(printedSide, orientation);
                assertEquals(orientation, GalaxyPlacementQuery.orientationFor(printedSide, compass));
            }
        }
    }

    @Test
    void printedSideForIsTheExactInverseOfCompassSide() {
        for (Side printedSide : Side.values()) {
            for (Side orientation : Side.values()) {
                Side compass = GalaxyPlacementQuery.compassSide(printedSide, orientation);
                assertEquals(printedSide, GalaxyPlacementQuery.printedSideFor(compass, orientation));
            }
        }
    }

    /** ABADDON is printed {EAST, WEST} — an opposite pair, so every rotation keeps it an opposite pair, just relabeled. */
    @Test
    void effectiveConnectorSidesRotatesTheFullPrintedLayout() {
        PlanetDef abaddon = CATALOG.planets().get(new PlanetDefId("abaddon"));

        assertEquals(Set.of(Side.EAST, Side.WEST), GalaxyPlacementQuery.effectiveConnectorSides(abaddon, Side.NORTH));
        assertEquals(Set.of(Side.SOUTH, Side.NORTH), GalaxyPlacementQuery.effectiveConnectorSides(abaddon, Side.EAST));
        assertEquals(Set.of(Side.WEST, Side.EAST), GalaxyPlacementQuery.effectiveConnectorSides(abaddon, Side.SOUTH));
        assertEquals(Set.of(Side.NORTH, Side.SOUTH), GalaxyPlacementQuery.effectiveConnectorSides(abaddon, Side.WEST));
    }

    /**
     * {@code RuleId.GAL_BG_060}: a new planet placed where it is grid-adjacent to a
     * <em>second</em> already-placed planet (not just its intentional anchor) must report that
     * second planet as forced. ABADDON is the anchor (excluded); HELIOS ends up positioned
     * directly north of the target, via an unrelated chain through ANTIGA_PRIME. A hypothetical
     * new planet with every compass side open isolates this test from new-planet-side filtering
     * (covered separately, below).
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

        List<GalaxyPlacementQuery.ForcedConnection> forced = GalaxyPlacementQuery.forcedConnections(
                state, CATALOG, target, ABADDON, Set.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST));

        assertEquals(1, forced.size());
        GalaxyPlacementQuery.ForcedConnection connection = forced.get(0);
        assertEquals(HELIOS, connection.neighbor());
        assertEquals(Side.SOUTH, connection.neighborSide());
        assertEquals(Side.NORTH, connection.newPlanetCompassSide());
    }

    /**
     * The M6.5 bug this correction fixes: a forced connection may never fire on a compass side
     * the new planet has no printed connector facing, even if an open, grid-adjacent neighbor
     * sits right there.
     */
    @Test
    void forcedConnectionsOnlyConsidersCompassSidesTheNewPlanetActuallyHasOpen() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .planet(HELIOS, 4)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.NORTH), new RouteEndpoint(ANTIGA_PRIME, Side.SOUTH))
                .route(new RouteId(1), new RouteEndpoint(ANTIGA_PRIME, Side.EAST), new RouteEndpoint(HELIOS, Side.WEST))
                .build();
        GridCoordinate target = new GridCoordinate(1, 0); // south of HELIOS, east of ABADDON

        List<GalaxyPlacementQuery.ForcedConnection> withNorthOpen =
                GalaxyPlacementQuery.forcedConnections(state, CATALOG, target, ABADDON, Set.of(Side.NORTH));
        assertEquals(1, withNorthOpen.size());

        List<GalaxyPlacementQuery.ForcedConnection> withoutNorthOpen =
                GalaxyPlacementQuery.forcedConnections(state, CATALOG, target, ABADDON, Set.of(Side.WEST));
        assertTrue(withoutNorthOpen.isEmpty(),
                "a candidate side the new planet has no printed connector on is never a forced connection");
    }

    @Test
    void forcedConnectionsExcludesTheAnchorItself() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1)
                .planet(ABADDON, 2)
                .build();
        GridCoordinate target = new GridCoordinate(0, 1); // north of ABADDON, the anchor position

        List<GalaxyPlacementQuery.ForcedConnection> forced = GalaxyPlacementQuery.forcedConnections(
                state, CATALOG, target, ABADDON, Set.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST));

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

        List<GalaxyPlacementQuery.ForcedConnection> forced = GalaxyPlacementQuery.forcedConnections(
                state, CATALOG, target, ABADDON, Set.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST));

        assertTrue(forced.isEmpty(), "ANTIGA_PRIME's NORTH side is already used, so it can't be forced again");
    }
}
