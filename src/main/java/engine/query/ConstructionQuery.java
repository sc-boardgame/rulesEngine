package engine.query;

import engine.catalog.BuildingDef;
import engine.catalog.Catalog;
import engine.catalog.Race;
import engine.catalog.UnitDefId;
import engine.state.Base;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.NavigationRoute;
import engine.state.Player;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Unit;
import engine.state.UnitId;

/**
 * Pure reads over {@link GameState} for {@code BLD-BG-080}…{@code 150}'s construction legality —
 * mirroring {@link OrderPlacementQuery}/{@link BuildOrderQuery}'s house style. Refusal (the typed
 * {@code Rejection}) stays {@code Decider}'s job, not this class's.
 *
 * <p>Area-level "friendly or enemy" ({@code RuleId.CORE_BG_030}) is fully derivable from
 * {@code GameState.units()}/{@code bases()} alone — no catalog data needed. {@link
 * #unitCountInArea} (M6.7) is the first real consumer of {@code PlanetDef.unitLimitPerArea} (real
 * per-area data since M6.1) anywhere in the engine — {@code SetupDecider}'s {@code
 * Command.PlaceStartingForces} compares it against the limit for {@code GAL-BG-160}. Ordinary
 * Build-order unit construction ({@code BLD-BG-110}) does not yet call it, though — that
 * area-unit-limit numeric check remains deferred there (a separate, still-open gap, unrelated to
 * {@link #unitTypeUnlocked}/{@link #unitBuildLimit} below).
 */
public final class ConstructionQuery {

    /** {@code RuleId.UNIT_BG_030}'s Terran/Protoss formula ({@code RuleId.UNIT_BG_080}'s
     * Zerg alternative is {@link #unitBuildLimit}'s other branch). */
    private static final int BASE_UNIT_BUILD_LIMIT = 2;

    private ConstructionQuery() {
    }

    /**
     * Whether {@code planet}'s area {@code areaIndex} contains any unit or base belonging to a
     * player other than {@code player} ({@code RuleId.CORE_BG_030}: an enemy area).
     */
    public static boolean isEnemyArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        for (Unit unit : state.units().values()) {
            if (unit.planet().equals(planet) && unit.areaIndex() == areaIndex && !unit.controller().equals(player)) {
                return true;
            }
        }
        for (Base base : state.bases().values()) {
            if (base.planet().equals(planet) && base.areaIndex() == areaIndex && !base.id().owner().equals(player)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.UNIT_BG_010}/{@code RuleId.UNIT_BG_020} (M6.7): the number of units — never
     * bases, {@code UNIT-BG-020} — any player currently controls in this exact area, the raw count
     * {@code GAL-BG-160} compares against {@code PlanetDef.unitLimitPerArea.get(areaIndex)}.
     */
    public static int unitCountInArea(GameState state, PlanetId planet, int areaIndex) {
        int count = 0;
        for (Unit unit : state.units().values()) {
            if (unit.planet().equals(planet) && unit.areaIndex() == areaIndex) {
                count++;
            }
        }
        return count;
    }

    /**
     * {@code RuleId.CORE_BG_040}/{@code RuleId.UNIT_BG_010} (M7.1): the same raw count {@link
     * #unitCountInArea} returns, minus one if {@code excluding} already sits in this exact area —
     * what {@code MobilizeDecider.decideMoveUnit} checks a move's destination against, so a unit
     * moving to the area it already occupies (a legal, if pointless, {@code CORE-BG-040} move)
     * isn't double-counted against its own prior presence.
     */
    public static int unitCountInAreaExcluding(GameState state, PlanetId planet, int areaIndex, UnitId excluding) {
        int count = 0;
        for (Unit unit : state.units().values()) {
            if (unit.planet().equals(planet) && unit.areaIndex() == areaIndex && !unit.id().equals(excluding)) {
                count++;
            }
        }
        return count;
    }

    /**
     * {@code RuleId.BLD_BG_110}: a unit may only be placed in an area that is friendly-or-empty,
     * i.e. not {@link #isEnemyArea} — {@code RuleId.CORE_BG_030}'s area-control definition (units
     * <em>or</em> bases) applies in full here.
     */
    public static boolean isFriendlyOrEmptyArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return !isEnemyArea(state, player, planet, areaIndex);
    }

    /** {@code RuleId.BLD_BG_120}: whether {@code player} controls at least one unit in this exact area. */
    public static boolean hasFriendlyUnitInArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return state.units().values().stream().anyMatch(unit ->
                unit.controller().equals(player) && unit.planet().equals(planet) && unit.areaIndex() == areaIndex);
    }

    /**
     * {@code RuleId.BLD_BG_140}: whether any other player's base sits in this exact area —
     * deliberately narrower than {@link #isEnemyArea}, since {@code BLD-BG-140}'s own wording
     * only prohibits an <em>enemy base</em> in the target area, not an enemy unit there.
     */
    public static boolean hasEnemyBaseInArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return state.bases().values().stream().anyMatch(base ->
                base.planet().equals(planet) && base.areaIndex() == areaIndex && !base.id().owner().equals(player));
    }

    /**
     * {@code RuleId.UNIT_BG_030}/{@code RuleId.UNIT_BG_080}: {@code player}'s unit build limit for
     * the currently-open Build order. Zerg factions have no Supply modules ({@code
     * CatalogFixtures.modules()} mints no {@code ModuleDefId(ZERG, SUPPLY)} at all); instead their
     * limit is twice the number of distinct building <em>types</em> built — {@code
     * player.buildingLevels().size()} already counts distinct {@code BuildingType} track keys, not
     * summed levels, since multiple levels of the same type share one track's map entry. Terran
     * and Protoss keep the base-{@value #BASE_UNIT_BUILD_LIMIT}-plus-Supply-modules formula.
     */
    public static int unitBuildLimit(Player player) {
        if (player.faction().race() == Race.ZERG) {
            return 2 * player.buildingLevels().size();
        }
        Integer supplyModules = player.moduleCounts().get(ModuleType.SUPPLY);
        return BASE_UNIT_BUILD_LIMIT + (supplyModules == null ? 0 : supplyModules);
    }

    /**
     * {@code RuleId.UNIT_BG_040}: whether {@code player} has constructed a building whose {@link
     * BuildingDef#unlocksUnit} names {@code unit} — i.e. some catalog {@code BuildingDef} of
     * {@code player}'s race unlocks it, and {@code player.buildingLevels()} holds that building's
     * {@code track} at a level at or above its own (a higher-level building leaves the lower
     * level's token in place underneath, {@code RuleId.BLG_BG_050}, so its unit stays buildable
     * too). Every race's pre-printed {@code BuildingType.FIRST} level-one building ({@code
     * RuleId.BLG_BG_060}) is itself an ordinary catalog {@code BuildingDef}, so no separate
     * bootstrap fact is needed here.
     */
    public static boolean unitTypeUnlocked(GameState state, Catalog catalog, PlayerId player, UnitDefId unit) {
        Player p = state.players().get(player);
        Race race = p.faction().race();
        for (BuildingDef def : catalog.buildings().values()) {
            if (def.race() != race || !def.unlocksUnit().equals(unit)) {
                continue;
            }
            Integer level = p.buildingLevels().get(def.track());
            if (level != null && level >= def.level()) {
                return true;
            }
        }
        return false;
    }

    /** {@code RuleId.BLD_BG_090}: whether {@code route} has an endpoint on {@code planet}. */
    public static boolean routeConnectsToPlanet(GameState state, RouteId route, PlanetId planet) {
        NavigationRoute navigationRoute = state.routes().get(route);
        if (navigationRoute == null) {
            return false;
        }
        RouteEndpoint a;
        RouteEndpoint b;
        switch (navigationRoute) {
            case NavigationRoute.NormalRoute normal -> {
                a = normal.a();
                b = normal.b();
            }
            case NavigationRoute.ZAxisRoute zAxis -> {
                a = zAxis.majorEnd();
                b = zAxis.minorEnd();
            }
        }
        return a.planet().equals(planet) || b.planet().equals(planet);
    }

    /**
     * {@code RuleId.BLD_BG_100}: whether {@code player} already has one of his own transports on
     * {@code route} (an enemy transport there does not prevent building another).
     */
    public static boolean hasOwnTransportOnRoute(GameState state, PlayerId player, RouteId route) {
        return state.transports().values().stream().anyMatch(transport ->
                transport.id().owner().equals(player) && transport.route().equals(route));
    }
}
