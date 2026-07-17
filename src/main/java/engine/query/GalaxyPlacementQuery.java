package engine.query;

import engine.catalog.Catalog;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.state.GameState;
import engine.state.NavigationRoute;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.RouteEndpoint;
import engine.state.Side;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure reads over {@link GameState} for {@code GAL-BG-030}…{@code 080}'s galaxy-graph placement
 * legality (M6.5, {@code docs/plans/m6-setup-galaxy-plan.md}'s Finding 3) — mirroring {@code
 * ConstructionQuery}/{@code RegroupingQuery}'s house style. No planet position is ever stored on
 * {@link GameState} (docs/architecture.md §4 principle 4): every already-placed planet's grid
 * position is fully recoverable by walking {@code GameState.routes()}'s {@code
 * NavigationRoute.NormalRoute} edges alone, using a fixed direction vector per {@link Side}
 * (galaxy-wide, not per-planet — {@code NORTH = +y}, {@code EAST = +x}, {@code SOUTH = -y},
 * {@code WEST = -x}). {@code ZAxisRoute} edges are excluded from position derivation entirely —
 * a z-axis connection is not a 2D-adjacency fact ({@code GAL-BG-090}'s own wording never mentions
 * "position", unlike {@code GAL-BG-050}/{@code 060}) — but {@code ZAxisRoute} endpoints still
 * count against {@link #usedSides}' shared connector-slot budget ({@code GAL-BG-100}/{@code 120}).
 */
public final class GalaxyPlacementQuery {

    private GalaxyPlacementQuery() {
    }

    /** {@code side}'s fixed galaxy-wide unit direction vector. */
    private static GridCoordinate direction(Side side) {
        return switch (side) {
            case NORTH -> new GridCoordinate(0, 1);
            case SOUTH -> new GridCoordinate(0, -1);
            case EAST -> new GridCoordinate(1, 0);
            case WEST -> new GridCoordinate(-1, 0);
        };
    }

    /** {@code side}'s geometric opposite — the side a newly-connected neighbor always uses to point back. */
    public static Side opposite(Side side) {
        return switch (side) {
            case NORTH -> Side.SOUTH;
            case SOUTH -> Side.NORTH;
            case EAST -> Side.WEST;
            case WEST -> Side.EAST;
        };
    }

    /** {@code origin} shifted one step in {@code side}'s direction. */
    public static GridCoordinate translate(GridCoordinate origin, Side side) {
        GridCoordinate vector = direction(side);
        return new GridCoordinate(origin.x() + vector.x(), origin.y() + vector.y());
    }

    /**
     * Every currently-placed planet's id ({@code GAL-BG-030}…{@code 080}: drawn <em>and</em>
     * already on the table) — a planet still sitting in a player's hand ({@code
     * Planet.inPlayerHand} present) is excluded, matching {@code Event.PlanetPlaced}'s own "clears
     * {@code inPlayerHand}" fold.
     */
    public static Set<PlanetId> placedPlanets(GameState state) {
        Set<PlanetId> placed = new LinkedHashSet<>();
        for (Planet planet : state.planets().values()) {
            if (planet.inPlayerHand().isEmpty()) {
                placed.add(planet.id());
            }
        }
        return placed;
    }

    /**
     * Every currently-placed planet's derived grid position, via BFS over {@code
     * NavigationRoute.NormalRoute} edges from an arbitrary already-placed anchor (the lowest
     * {@link PlanetId} by name, pinned at the origin — the choice of anchor is otherwise
     * immaterial, since only <em>relative</em> adjacency between placed planets is ever consulted).
     * Empty before any planet has been placed at all.
     */
    public static Map<PlanetId, GridCoordinate> derivePositions(GameState state) {
        Set<PlanetId> placed = placedPlanets(state);
        Map<PlanetId, GridCoordinate> positions = new LinkedHashMap<>();
        if (placed.isEmpty()) {
            return positions;
        }
        PlanetId anchor = placed.stream().min(Comparator.comparing(PlanetId::name)).orElseThrow();
        positions.put(anchor, new GridCoordinate(0, 0));
        Deque<PlanetId> queue = new ArrayDeque<>();
        queue.add(anchor);
        while (!queue.isEmpty()) {
            PlanetId current = queue.poll();
            GridCoordinate currentPos = positions.get(current);
            for (NavigationRoute route : state.routes().values()) {
                if (!(route instanceof NavigationRoute.NormalRoute normal)) {
                    continue;
                }
                RouteEndpoint a = normal.a();
                RouteEndpoint b = normal.b();
                if (a.planet().equals(current) && !positions.containsKey(b.planet())) {
                    positions.put(b.planet(), translate(currentPos, a.side()));
                    queue.add(b.planet());
                } else if (b.planet().equals(current) && !positions.containsKey(a.planet())) {
                    positions.put(a.planet(), translate(currentPos, b.side()));
                    queue.add(a.planet());
                }
            }
        }
        return positions;
    }

    /**
     * Every {@link Side} of {@code planet} currently occupied by a route endpoint, normal or
     * z-axis alike ({@code GAL-BG-100}/{@code 120}'s shared connector-slot budget,
     * {@code engine.catalog.PlanetDef#connectorSlotCount}).
     */
    public static Set<Side> usedSides(GameState state, PlanetId planet) {
        Set<Side> used = new HashSet<>();
        for (NavigationRoute route : state.routes().values()) {
            switch (route) {
                case NavigationRoute.NormalRoute normal -> {
                    if (normal.a().planet().equals(planet)) {
                        used.add(normal.a().side());
                    }
                    if (normal.b().planet().equals(planet)) {
                        used.add(normal.b().side());
                    }
                }
                case NavigationRoute.ZAxisRoute zAxis -> {
                    if (zAxis.majorEnd().planet().equals(planet)) {
                        used.add(zAxis.majorEnd().side());
                    }
                    if (zAxis.minorEnd().planet().equals(planet)) {
                        used.add(zAxis.minorEnd().side());
                    }
                }
            }
        }
        return used;
    }

    /** {@code planet}'s printed {@code connectorSlotCount} minus however many sides are already in use. */
    public static int openConnectorSlots(GameState state, Catalog catalog, PlanetId planet) {
        PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
        return def.connectorSlotCount() - usedSides(state, planet).size();
    }

    /** One {@code GAL-BG-060} forced connection: {@code neighbor}'s own {@code neighborSide}, paired with the new planet's {@code newPlanetSide}. */
    public record ForcedConnection(PlanetId neighbor, Side neighborSide, Side newPlanetSide) {
    }

    /**
     * {@code RuleId.GAL_BG_060}: every already-placed planet, other than {@code excluding} (the
     * intentional anchor, handled separately), that sits grid-adjacent to {@code targetPosition}
     * with an open connector on both ends — "if a newly placed planet's position allows it to
     * connect to more than one already-placed planet... all such possible routes must be placed".
     * A grid-adjacent neighbor whose own reciprocal side is already occupied is not "possible" and
     * is silently excluded, not a legality failure of the new placement itself.
     */
    public static List<ForcedConnection> forcedConnections(GameState state, GridCoordinate targetPosition, PlanetId excluding) {
        Map<PlanetId, GridCoordinate> positions = derivePositions(state);
        List<ForcedConnection> forced = new ArrayList<>();
        for (Side side : Side.values()) {
            GridCoordinate neighborPos = translate(targetPosition, side);
            for (Map.Entry<PlanetId, GridCoordinate> entry : positions.entrySet()) {
                if (entry.getKey().equals(excluding) || !entry.getValue().equals(neighborPos)) {
                    continue;
                }
                Side neighborSide = opposite(side);
                if (!usedSides(state, entry.getKey()).contains(neighborSide)) {
                    forced.add(new ForcedConnection(entry.getKey(), neighborSide, side));
                }
            }
        }
        return forced;
    }
}
