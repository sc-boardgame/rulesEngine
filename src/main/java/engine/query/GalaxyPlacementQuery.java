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
 * printed per-side connector data, then corrected again to derive orientation rather than store
 * it) — mirroring {@code ConstructionQuery}/{@code RegroupingQuery}'s house style. Neither planet
 * *position* nor *orientation* is ever stored on {@link GameState} (docs/architecture.md §4
 * principle 4): both are fully recoverable together by walking {@code GameState.routes()}'s
 * {@code NavigationRoute.NormalRoute} edges from an arbitrary already-placed anchor, using a fixed
 * direction vector per {@link Side} (galaxy-wide, not per-planet — {@code NORTH = +y}, {@code EAST
 * = +x}, {@code SOUTH = -y}, {@code WEST = -x}). {@code ZAxisRoute} edges are excluded from this
 * derivation entirely — a z-axis connection is not a 2D-adjacency fact ({@code GAL-BG-090}'s own
 * wording never mentions "position", unlike {@code GAL-BG-050}/{@code 060}) — but {@code
 * ZAxisRoute} endpoints still count against {@link #usedSides}' shared connector-slot budget
 * ({@code GAL-BG-100}/{@code 120}).
 *
 * <p>A planet's printed connector layout ({@code PlanetDef#connectorSides}) is a fixed pattern on
 * the tile, not a fungible count, and {@code GAL-BG-050}'s "any position/orientation" makes how
 * that pattern is rotated onto the galaxy's compass frame a real per-placement choice. This class
 * distinguishes two {@link Side} reference frames throughout: a <em>printed</em> side (as named
 * directly on {@code PlanetDef#connectorSides}, and now also the frame {@link
 * RouteEndpoint#side()} stores) and a <em>compass</em> side (the galaxy-wide frame {@code
 * direction}/{@code opposite}/{@code translate} operate in). {@link #compassSide}/{@link
 * #orientationFor}/{@link #printedSideFor} convert between them; because a route's two printed
 * sides pin the relative rotation between the planets it connects, orientation is recoverable the
 * same BFS walk that recovers position — see {@link #derivePlacements}.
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
     * {@code printedAnchorSide} onto {@code compassAnchorSide}. Used both at placement time (to
     * derive a newly-placed planet's rotation from the player's chosen {@code
     * Command.PlacePlanet.Attachment#newPlanetPrintedSide}, purely locally — nothing is stored)
     * and inside {@link #derivePlacements} itself, to recover every placed planet's orientation
     * from the routes that connect it.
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

    /** A placed planet's derived grid position and rotation, together (see {@link #derivePlacements}). */
    public record Placement(GridCoordinate position, Side orientation) {
    }

    /**
     * Every currently-placed planet's derived grid position and orientation, via one BFS over
     * {@code NavigationRoute.NormalRoute} edges from an arbitrary already-placed anchor (the
     * lowest {@link PlanetId} by name, pinned at the origin with identity ({@code Side.NORTH})
     * orientation — the choice of anchor and its gauge orientation are both otherwise immaterial,
     * since only <em>relative</em> position/rotation between placed planets is ever consulted).
     * Position and orientation are simultaneously determined by the same route graph, so they are
     * derived together in one walk rather than two. Empty before any planet has been placed at all.
     */
    public static Map<PlanetId, Placement> derivePlacements(GameState state) {
        Set<PlanetId> placed = placedPlanets(state);
        Map<PlanetId, Placement> placements = new LinkedHashMap<>();
        if (placed.isEmpty()) {
            return placements;
        }
        PlanetId anchor = placed.stream().min(Comparator.comparing(PlanetId::name)).orElseThrow();
        placements.put(anchor, new Placement(new GridCoordinate(0, 0), Side.NORTH));
        Deque<PlanetId> queue = new ArrayDeque<>();
        queue.add(anchor);
        while (!queue.isEmpty()) {
            PlanetId current = queue.poll();
            Placement currentPlacement = placements.get(current);
            for (NavigationRoute route : state.routes().values()) {
                if (!(route instanceof NavigationRoute.NormalRoute normal)) {
                    continue;
                }
                RouteEndpoint a = normal.a();
                RouteEndpoint b = normal.b();
                if (a.planet().equals(current) && !placements.containsKey(b.planet())) {
                    placements.put(b.planet(), placeNeighbor(currentPlacement, a.side(), b.side()));
                    queue.add(b.planet());
                } else if (b.planet().equals(current) && !placements.containsKey(a.planet())) {
                    placements.put(a.planet(), placeNeighbor(currentPlacement, b.side(), a.side()));
                    queue.add(a.planet());
                }
            }
        }
        return placements;
    }

    /**
     * Places a neighbor reached from {@code current} via a route whose end at {@code current} uses
     * printed side {@code currentPrintedSide} and whose end at the neighbor uses printed side
     * {@code neighborPrintedSide}.
     */
    private static Placement placeNeighbor(Placement current, Side currentPrintedSide, Side neighborPrintedSide) {
        Side compassSideFromCurrent = compassSide(currentPrintedSide, current.orientation());
        GridCoordinate neighborPosition = translate(current.position(), compassSideFromCurrent);
        Side neighborRequiredCompassSide = opposite(compassSideFromCurrent);
        Side neighborOrientation = orientationFor(neighborPrintedSide, neighborRequiredCompassSide);
        return new Placement(neighborPosition, neighborOrientation);
    }

    /**
     * Every printed {@link Side} of {@code planet} currently occupied by a route endpoint, normal
     * or z-axis alike ({@code GAL-BG-100}/{@code 120}'s shared connector-slot budget,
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
     * {@code planet}'s printed connector sides minus however many are already in use — replaces
     * the pre-M6.5-correction bare-count {@code openConnectorSlots}, since a count alone can no
     * longer answer "is *this specific* side open." Works even for a planet that isn't placed yet
     * (trivially its full printed layout, since an unplaced planet has no routes) — no orientation
     * lookup is needed at all, since {@link #usedSides} is already in the printed frame.
     */
    public static Set<Side> openSides(GameState state, Catalog catalog, PlanetId planet) {
        PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
        Set<Side> open = EnumSet.copyOf(def.connectorSides());
        open.removeAll(usedSides(state, planet));
        return open;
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
        Map<PlanetId, Placement> placements = derivePlacements(state);
        List<ForcedConnection> forced = new ArrayList<>();
        for (Side side : newPlanetCompassSides) {
            GridCoordinate neighborPos = translate(targetPosition, side);
            for (Map.Entry<PlanetId, Placement> entry : placements.entrySet()) {
                PlanetId neighbor = entry.getKey();
                if (neighbor.equals(excluding) || !entry.getValue().position().equals(neighborPos)) {
                    continue;
                }
                Side neighborSide = opposite(side);
                PlanetDef neighborDef = catalog.planets().get(new PlanetDefId(neighbor.name()));
                Side neighborOrientation = entry.getValue().orientation();
                Set<Side> neighborEffectiveSides = effectiveConnectorSides(neighborDef, neighborOrientation);
                Side neighborSidePrinted = printedSideFor(neighborSide, neighborOrientation);
                if (neighborEffectiveSides.contains(neighborSide) && !usedSides(state, neighbor).contains(neighborSidePrinted)) {
                    forced.add(new ForcedConnection(neighbor, neighborSide, side));
                }
            }
        }
        return forced;
    }

    /**
     * The inverse of {@link #compassSide}: given a compass side and a known orientation, which
     * printed side produces it. Solves the same bijection as {@link #orientationFor}, just with the
     * two arguments playing different roles — {@code printedSideFor(compass, orientation)} is
     * mathematically identical to {@code orientationFor(orientation, compass)}, so it delegates
     * rather than duplicating the formula, under a name that reads correctly at each call site.
     */
    public static Side printedSideFor(Side compassSide, Side orientation) {
        return orientationFor(orientation, compassSide);
    }

    /**
     * {@code RuleId.GAL_BG_120}: whether any legal {@code Command.PlaceZAxisRoute} pair exists
     * anywhere on the table — two distinct placed planets each with at least one currently open
     * connector slot ({@code GAL-BG-110}'s same-planet exclusion is the only structural constraint,
     * so any two such planets suffice; which specific sides are chosen is a free player choice). No
     * position/orientation is consulted at all, since a z-axis connection carries no 2D-adjacency
     * meaning.
     */
    public static boolean anyZAxisPlacementPossible(GameState state, Catalog catalog) {
        int planetsWithAnOpenSlot = 0;
        for (PlanetId planet : placedPlanets(state)) {
            if (!openSides(state, catalog, planet).isEmpty()) {
                planetsWithAnOpenSlot++;
                if (planetsWithAnOpenSlot >= 2) {
                    return true;
                }
            }
        }
        return false;
    }
}
