package engine.query;

import engine.catalog.Catalog;
import engine.catalog.PlanetDef;
import engine.state.Base;
import engine.state.GameState;
import engine.state.NavigationRoute;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RouteEndpoint;
import engine.state.Unit;

/**
 * Pure reads over {@link GameState} for the Regrouping Phase's Steps 1–5 cascade ({@code
 * REGR-BG-020}…{@code 110}) — mirrors {@link ConstructionQuery}'s house style. Refusal (there is
 * none here — Steps 1–5 are a command-less cascade) and stack transitions stay {@code Decider}'s
 * and {@code Applier}'s jobs, not this class's. {@link #controlledAreaCount}, added for Step 5,
 * is also reused by {@code engine.query.WinQuery} for {@code RuleId.WIN_BG_030}'s "most areas
 * controlled" tiebreaker — the same galaxy-wide {@link #controlsArea} scan, just counted instead
 * of weighted by conquest-point value.
 */
public final class RegroupingQuery {

    private RegroupingQuery() {
    }

    /**
     * {@code RuleId.REGR_BG_020}: whether {@code planet}'s area {@code areaIndex} contains a unit
     * belonging to a player other than {@code owner} — deliberately narrower than {@link
     * ConstructionQuery#isEnemyArea}, since Step 1 only destroys a base for an enemy <em>unit</em>
     * sharing its area, not an enemy base (which two bases coexisting in one area would need
     * anyway, an M4.5-onward gap this class does not paper over).
     */
    public static boolean hasEnemyUnitInArea(GameState state, PlayerId owner, PlanetId planet, int areaIndex) {
        for (Unit unit : state.units().values()) {
            if (unit.planet().equals(planet) && unit.areaIndex() == areaIndex && !unit.id().owner().equals(owner)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.REGR_BG_030}/{@code RuleId.REGR_BG_040}/{@code RuleId.REGR_BG_070}: whether
     * {@code owner} has at least one base anywhere on {@code planet} (any area).
     */
    public static boolean hasFriendlyBaseOnPlanet(GameState state, PlayerId owner, PlanetId planet) {
        for (Base base : state.bases().values()) {
            if (base.planet().equals(planet) && base.id().owner().equals(owner)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.REGR_BG_080}: whether {@code owner} is the only player with a base anywhere on
     * {@code planet} — false if no one has a base there at all, or if another player does.
     */
    public static boolean isSoleBaseHolderOnPlanet(GameState state, PlayerId owner, PlanetId planet) {
        boolean ownerHasBase = false;
        for (Base base : state.bases().values()) {
            if (!base.planet().equals(planet)) {
                continue;
            }
            if (!base.id().owner().equals(owner)) {
                return false;
            }
            ownerHasBase = true;
        }
        return ownerHasBase;
    }

    /** Whether {@code owner} has a unit or base of his own in this exact area. */
    public static boolean hasFriendlyPresenceInArea(GameState state, PlayerId owner, PlanetId planet, int areaIndex) {
        for (Unit unit : state.units().values()) {
            if (unit.planet().equals(planet) && unit.areaIndex() == areaIndex && unit.id().owner().equals(owner)) {
                return true;
            }
        }
        for (Base base : state.bases().values()) {
            if (base.planet().equals(planet) && base.areaIndex() == areaIndex && base.id().owner().equals(owner)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.CORE_BG_030}'s "controls": {@code owner} has friendly presence in this area and
     * no enemy shares it ({@code RuleId.REGR_BG_070}'s "friendly area") — unlike {@link
     * ConstructionQuery#isFriendlyOrEmptyArea}, an empty area does not count (see {@link
     * #isEmptyArea} for {@code RuleId.REGR_BG_080}'s separate empty-area grant).
     */
    public static boolean controlsArea(GameState state, PlayerId owner, PlanetId planet, int areaIndex) {
        return hasFriendlyPresenceInArea(state, owner, planet, areaIndex)
                && !ConstructionQuery.isEnemyArea(state, owner, planet, areaIndex);
    }

    /** {@code RuleId.REGR_BG_080}: whether {@code planet}'s area {@code areaIndex} has no unit or base at all. */
    public static boolean isEmptyArea(GameState state, PlanetId planet, int areaIndex) {
        for (Unit unit : state.units().values()) {
            if (unit.planet().equals(planet) && unit.areaIndex() == areaIndex) {
                return false;
            }
        }
        for (Base base : state.bases().values()) {
            if (base.planet().equals(planet) && base.areaIndex() == areaIndex) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code RuleId.REGR_BG_110}: the conquest points {@code player} gains this Step 5 — the sum of
     * {@code PlanetDef.conquestPointValues} over every area of every catalog-defined planet he
     * controls ({@link #controlsArea}). Iterates every catalog planet/area pair, not just areas
     * already touched by state (a fully empty, uncontested area contributes zero either way).
     */
    public static int conquestPointsControlled(GameState state, Catalog catalog, PlayerId player) {
        int total = 0;
        for (PlanetDef def : catalog.planets().values()) {
            PlanetId planet = new PlanetId(def.id().name());
            for (int areaIndex = 0; areaIndex < def.areaCount(); areaIndex++) {
                if (controlsArea(state, player, planet, areaIndex)) {
                    total += def.conquestPointValues().get(areaIndex);
                }
            }
        }
        return total;
    }

    /**
     * {@code RuleId.WIN_BG_030}'s "most areas controlled" tiebreaker: the count of areas (over
     * every catalog-defined planet) {@code player} controls ({@link #controlsArea}) — the same
     * galaxy-wide scan {@link #conquestPointsControlled} uses, just counted rather than summed by
     * value.
     */
    public static int controlledAreaCount(GameState state, Catalog catalog, PlayerId player) {
        int count = 0;
        for (PlanetDef def : catalog.planets().values()) {
            PlanetId planet = new PlanetId(def.id().name());
            for (int areaIndex = 0; areaIndex < def.areaCount(); areaIndex++) {
                if (controlsArea(state, player, planet, areaIndex)) {
                    count++;
                }
            }
        }
        return count;
    }

    /** The two planets a {@link NavigationRoute} connects, regardless of normal/z-axis shape. */
    public record RoutePlanets(PlanetId a, PlanetId b) {
    }

    /** {@code RuleId.REGR_BG_030}: {@code route}'s two connected planets. */
    public static RoutePlanets routePlanets(NavigationRoute route) {
        RouteEndpoint a;
        RouteEndpoint b;
        switch (route) {
            case NavigationRoute.NormalRoute normal -> {
                a = normal.a();
                b = normal.b();
            }
            case NavigationRoute.ZAxisRoute zAxis -> {
                a = zAxis.majorEnd();
                b = zAxis.minorEnd();
            }
        }
        return new RoutePlanets(a.planet(), b.planet());
    }
}
