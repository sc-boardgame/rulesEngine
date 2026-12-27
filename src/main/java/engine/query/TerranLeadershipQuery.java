package engine.query;

import engine.catalog.BuildingDef;
import engine.catalog.Catalog;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Race;
import engine.catalog.UnitDefId;
import engine.catalog.UnitType;
import engine.state.BuildingType;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RouteId;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Read-only facts for BW11's Terran Stage III Leadership cards
 * (docs/plans/bw11-terran-stage-three-leadership-plan.md). Terran Civilization's order clause
 * rides the shared armed-card lookup, {@link LeadershipChoiceQuery#revealedOrderOverride}.
 */
public final class TerranLeadershipQuery {

    private TerranLeadershipQuery() {
    }

    /** One legal Psi-Disruptor retreat destination: {@code areaIndex} of {@code planet}, reached over {@code route}. */
    public record RetreatDestination(RouteId route, PlanetId planet, int areaIndex) {
    }

    /** (Scorched Earth Policy) {@code card}'s free-unit effect. */
    public static LeadershipCardEffect.PlacesFreeUnitsAndGrantsPlayAreaAbilities freeUnitEffect(
            Catalog catalog, LeadershipCardId card) {
        return catalog.leadershipCards().get(card).effects().stream()
                .filter(LeadershipCardEffect.PlacesFreeUnitsAndGrantsPlayAreaAbilities.class::isInstance)
                .map(LeadershipCardEffect.PlacesFreeUnitsAndGrantsPlayAreaAbilities.class::cast)
                .findFirst()
                .orElseThrow();
    }

    /**
     * (Terran Civilization) {@code current} with each of {@code race}'s three building tracks raised
     * to the highest printed level reachable under the ruleset (never lowered).
     */
    public static PMap<BuildingType, Integer> topBuildingLevels(
            GameState state, Catalog catalog, Race race, PMap<BuildingType, Integer> current) {
        PMap<BuildingType, Integer> levels = current == null ? HashTreePMap.empty() : current;
        for (BuildingDef def : CatalogAvailabilityQuery.reachable(state, catalog.buildings()).values()) {
            if (def.race() != race) {
                continue;
            }
            Integer existing = levels.get(def.track());
            if (existing == null || existing < def.level()) {
                levels = levels.plus(def.track(), def.level());
            }
        }
        return levels;
    }

    /**
     * (Scorched Earth Policy) whether {@code player} may place a free {@code unit} in {@code
     * areaIndex} of {@code planet} right now: a friendly area, {@code UNIT-BW-015}'s ground/flying
     * restriction, the area unit limit, and an unbuilt figure left ({@code UNIT-BG-050}).
     */
    public static boolean isLegalFreeUnitPlacement(
            GameState state, Catalog catalog, PlayerId player, UnitDefId unit, PlanetId planet, int areaIndex) {
        if (ComponentLimitQuery.unitsInPlay(state, player, unit) >= ComponentLimitQuery.unitComponentLimit(state, catalog, player, unit)) {
            return false;
        }
        PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
        if (def == null || areaIndex < 0 || areaIndex >= def.areaCount()) {
            return false;
        }
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType type = catalog.units().get(unit).type();
        if (!ConstructionQuery.isFriendlyArea(state, player, planet, areaIndex)
                || !AreaRestrictionQuery.permitsUnit(def.areas().get(areaIndex), type)) {
            return false;
        }
        int limit = def.unitLimitPerArea().get(areaIndex);
        return ConstructionQuery.effectiveUnitCountInArea(state, catalog, player, planet, areaIndex) + 1 <= limit;
    }

    /** (Scorched Earth Policy) whether any of {@code eligible} has at least one legal placement anywhere. */
    public static boolean hasLegalFreeUnitPlacement(
            GameState state, Catalog catalog, PlayerId player, List<UnitDefId> eligible) {
        for (PlanetId planet : sortedPlacedPlanets(state)) {
            PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
            for (int area = 0; area < def.areaCount(); area++) {
                for (UnitDefId unit : eligible) {
                    if (isLegalFreeUnitPlacement(state, catalog, player, unit, planet, area)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** (Psi-Disruptor) every unit {@code player} controls on {@code planet}, ordered by id for determinism. */
    public static List<UnitId> unitsControlledOnPlanet(GameState state, PlayerId player, PlanetId planet) {
        return state.units().values().stream()
                .filter(unit -> UnitQuery.controllerOf(unit).equals(player) && UnitLocationQuery.isOnPlanet(unit, planet))
                .map(Unit::id)
                .sorted(Comparator.comparing((UnitId id) -> id.owner().toString())
                        .thenComparing(id -> id.type().toString())
                        .thenComparingInt(UnitId::index))
                .toList();
    }

    /** (Psi-Disruptor) every planet on which {@code player} controls at least one unit. */
    public static List<PlanetId> planetsWithControlledUnits(GameState state, PlayerId player) {
        return sortedPlacedPlanets(state).stream()
                .filter(planet -> !unitsControlledOnPlanet(state, player, planet).isEmpty())
                .toList();
    }

    /**
     * (Psi-Disruptor, {@code BTL-BG-300}) every opponent of {@code holder} controlling a unit on
     * {@code planet}, in seating order from the first player.
     */
    public static PVector<PlayerId> psiDisruptorRetreatQueue(GameState state, PlayerId holder, PlanetId planet) {
        PVector<PlayerId> queue = TreePVector.empty();
        for (PlayerId seat : RoundQuery.seatingOrder(state)) {
            if (!seat.equals(holder) && !unitsControlledOnPlanet(state, seat, planet).isEmpty()) {
                queue = queue.plus(seat);
            }
        }
        return queue;
    }

    /**
     * (Psi-Disruptor, {@code BTL-BG-300}) every friendly-or-empty area on a planet adjacent to
     * {@code planet} over a navigation route carrying one of {@code player}'s transports — the
     * battle retreat's off-planet option, the only one a planet-wide retreat leaves.
     */
    public static List<RetreatDestination> psiDisruptorRetreatDestinations(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet) {
        List<RetreatDestination> destinations = new ArrayList<>();
        List<RouteId> routes = state.routes().keySet().stream().sorted(Comparator.comparingInt(RouteId::index)).toList();
        for (RouteId route : routes) {
            if (!ConstructionQuery.routeConnectsToPlanet(state, route, planet)
                    || !ConstructionQuery.hasOwnTransportOnRoute(state, player, route)) {
                continue;
            }
            Optional<PlanetId> other = ConstructionQuery.otherEndOfRoute(state, route, planet);
            if (other.isEmpty() || other.get().equals(planet)) {
                continue;
            }
            PlanetDef def = catalog.planets().get(new PlanetDefId(other.get().name()));
            for (int area = 0; area < def.areaCount(); area++) {
                if (ConstructionQuery.isFriendlyOrEmptyArea(state, player, other.get(), area)) {
                    destinations.add(new RetreatDestination(route, other.get(), area));
                }
            }
        }
        return destinations;
    }

    private static List<PlanetId> sortedPlacedPlanets(GameState state) {
        return GalaxyPlacementQuery.placedPlanets(state).stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();
    }
}
