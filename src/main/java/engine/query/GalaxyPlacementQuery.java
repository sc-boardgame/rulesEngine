package engine.query;

import engine.catalog.Catalog;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Side;
import engine.state.GameState;
import engine.state.NavigationRoute;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.RouteEndpoint;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure reads over {@link GameState} for {@code GAL-BG-030}…{@code 080}'s galaxy-graph placement
 * legality (M6.5, {@code docs/plans/m6-setup-galaxy-plan.md}'s Finding 3, corrected post-M6.5 for
 * printed per-side connector data) — mirroring {@code ConstructionQuery}/{@code
 * RegroupingQuery}'s house style. No planet *position* is ever stored on {@link GameState}
 * (docs/architecture.md §4 principle 4): every already-placed planet's grid position is fully
 * recoverable by walking {@code GameState.routes()}'s {@code NavigationRoute.NormalRoute} edges
 * alone, using a fixed direction vector per {@link Side} (galaxy-wide, not per-planet —
 * {@code NORTH = +y}, {@code EAST = +x}, {@code SOUTH = -y}, {@code WEST = -x}). {@code
 * ZAxisRoute} edges are excluded from position derivation entirely — a z-axis connection is not a
 * 2D-adjacency fact ({@code GAL-BG-090}'s own wording never mentions "position", unlike {@code
 * GAL-BG-050}/{@code 060}) — but {@code ZAxisRoute} endpoints still count against {@link
 * #usedSides}' shared connector-slot budget ({@code GAL-BG-100}/{@code 120}).
 *
 * <p>A planet's printed connector layout ({@code PlanetDef#connectorSides}) is a fixed pattern on
 * the tile, not a fungible count, and {@code GAL-BG-050}'s "any position/orientation" makes how
 * that pattern is rotated onto the galaxy's compass frame a real per-placement choice. This class
 * distinguishes two {@link Side} reference frames throughout: a <em>printed</em> side (as named
 * directly on {@code PlanetDef#connectorSides}, before rotation) and a <em>compass</em> side (the
 * galaxy-wide frame {@code direction}/{@code opposite}/{@code translate} already operate in, and
 * the only frame {@link RouteEndpoint#side()} ever stores). {@link #compassSide}/{@link
 * #orientationFor} convert between them via {@code engine.state.Planet#orientation} — the one
 * placement fact that cannot be derived from {@code routes()} alone (an open-but-unused printed
 * connector leaves no route to read the rotation back from), so unlike position it genuinely is
 * stored on {@code Planet}.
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

    /**
     * Rotates {@code printedSide} (a raw {@code PlanetDef#connectorSides} member, in the tile's
     * own printed reference frame) into the galaxy's compass frame, given the tile's chosen
     * {@code orientation}. A fixed internal bookkeeping convention over {@code Side}'s declared
     * order ({@code NORTH, EAST, SOUTH, WEST}) — not a claim about real-world spin direction,
     * since nothing renders this today; only self-consistency with {@link #orientationFor} (its
     * exact inverse) matters.
     */
    public static Side compassSide(Side printedSide, Side orientation) {
        Side[] values = Side.values();
        int index = (printedSide.ordinal() + orientation.ordinal()) % values.length;
        return values[index];
    }

    /**
     * The inverse of {@link #compassSide}: the {@code orientation} that rotates
     * {@code printedAnchorSide} onto {@code compassAnchorSide}. Used once, at placement time, to
     * derive {@code engine.state.Planet#orientation} from the player's chosen {@code
     * Command.PlacePlanet.Attachment#newPlanetPrintedSide}.
     */
    public static Side orientationFor(Side printedAnchorSide, Side compassAnchorSide) {
        Side[] values = Side.values();
        int index = ((compassAnchorSide.ordinal() - printedAnchorSide.ordinal()) % values.length + values.length)
                % values.length;
        return values[index];
    }

    /** {@code def}'s full printed connector layout, rotated into compass terms by {@code orientation}. */
    public static Set<Side> effectiveConnectorSides(PlanetDef def, Side orientation) {
        Set<Side> effective = EnumSet.noneOf(Side.class);
        for (Side printedSide : def.connectorSides()) {
            effective.add(compassSide(printedSide, orientation));
        }
        return effective;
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
     * {@code engine.catalog.PlanetDef#connectorSides}).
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

    /**
     * {@code planet}'s effective (rotated) printed connector sides minus however many are already
     * in use — replaces the pre-M6.5-correction bare-count {@code openConnectorSlots}, since a
     * count alone can no longer answer "is *this specific* side open." Only meaningful for an
     * already-placed planet (one with a real {@code Planet#orientation}).
     */
    public static Set<Side> openSides(GameState state, Catalog catalog, PlanetId planet) {
        PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
        Side orientation = state.planets().get(planet).orientation().orElseThrow();
        Set<Side> effective = effectiveConnectorSides(def, orientation);
        effective.removeAll(usedSides(state, planet));
        return effective;
    }

    /**
     * One {@code GAL-BG-060} forced connection: {@code neighbor}'s own {@code neighborSide},
     * paired with the new planet's {@code newPlanetCompassSide} — both compass sides, unlike
     * {@code Command.PlacePlanet.Attachment#newPlanetPrintedSide}.
     */
    public record ForcedConnection(PlanetId neighbor, Side neighborSide, Side newPlanetCompassSide) {
    }

    /**
     * {@code RuleId.GAL_BG_060}: every already-placed planet, other than {@code excluding} (the
     * intentional anchor, handled separately), that sits grid-adjacent to {@code targetPosition}
     * with an open connector on both ends — "if a newly placed planet's position allows it to
     * connect to more than one already-placed planet... all such possible routes must be placed".
     * Only compass sides in {@code newPlanetCompassSides} (the new planet's own effective, rotated
     * connector layout — {@link #effectiveConnectorSides}) are ever considered candidates; a
     * grid-adjacent neighbor whose own reciprocal side isn't printed at all, or is already
     * occupied, is not "possible" and is silently excluded, not a legality failure of the new
     * placement itself.
     */
    public static List<ForcedConnection> forcedConnections(
            GameState state, Catalog catalog, GridCoordinate targetPosition, PlanetId excluding,
            Set<Side> newPlanetCompassSides) {
        Map<PlanetId, GridCoordinate> positions = derivePositions(state);
        List<ForcedConnection> forced = new ArrayList<>();
        for (Side side : newPlanetCompassSides) {
            GridCoordinate neighborPos = translate(targetPosition, side);
            for (Map.Entry<PlanetId, GridCoordinate> entry : positions.entrySet()) {
                PlanetId neighbor = entry.getKey();
                if (neighbor.equals(excluding) || !entry.getValue().equals(neighborPos)) {
                    continue;
                }
                Side neighborSide = opposite(side);
                PlanetDef neighborDef = catalog.planets().get(new PlanetDefId(neighbor.name()));
                Side neighborOrientation = state.planets().get(neighbor).orientation().orElseThrow();
                Set<Side> neighborEffectiveSides = effectiveConnectorSides(neighborDef, neighborOrientation);
                if (neighborEffectiveSides.contains(neighborSide) && !usedSides(state, neighbor).contains(neighborSide)) {
                    forced.add(new ForcedConnection(neighbor, neighborSide, side));
                }
            }
        }
        return forced;
    }
}
