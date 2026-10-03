package engine.query;

import engine.catalog.Catalog;
import engine.catalog.PlanetDef;
import engine.state.Base;
import engine.state.ConquestPointToken;
import engine.state.GameState;
import engine.state.Installation;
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
     * sharing its area, not for another base sharing it. F8 audit (BW4.3): this exact trigger is
     * reused verbatim for {@code RuleId.REGR_BW_025}'s parallel installation destruction — an
     * installation shares a base's own destruction condition, so no installation-aware variant is
     * needed here.
     */
    public static boolean hasEnemyUnitInArea(GameState state, PlayerId owner, PlanetId planet, int areaIndex) {
        for (Unit unit : state.units().values()) {
            if (UnitLocationQuery.isInArea(unit, planet, areaIndex) && !UnitQuery.controllerOf(unit).equals(owner)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.REGR_BG_030}/{@code RuleId.REGR_BG_040}/{@code RuleId.REGR_BG_070}: whether
     * {@code owner} has at least one base anywhere on {@code planet} (any area). F8 audit (BW4.3):
     * deliberately <em>not</em> widened to installations — transport support ({@code REGR-BG-030})
     * and Resource-card gain/loss ({@code REGR-BG-040}/{@code 070}/{@code 080}) are printed as
     * base-specific, and {@code RuleId.INST_BW_020} says installations "do not function as bases,"
     * explicitly including no resource yield — this is the one query in this class that must stay
     * base-only rather than base-or-installation.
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

    /**
     * Whether {@code owner} has a unit, base, or installation of his own in this exact area.
     * {@code RuleId.INST_BW_030} (F8, BW4.3): an installation-only area is controlled by its
     * owner exactly like a base-only one, so {@link #controlsArea} — built directly on this
     * method — needs no separate installation-aware branch of its own.
     */
    public static boolean hasFriendlyPresenceInArea(GameState state, PlayerId owner, PlanetId planet, int areaIndex) {
        for (Unit unit : state.units().values()) {
            if (UnitLocationQuery.isInArea(unit, planet, areaIndex) && UnitQuery.controllerOf(unit).equals(owner)) {
                return true;
            }
        }
        for (Base base : state.bases().values()) {
            if (base.planet().equals(planet) && base.areaIndex() == areaIndex && base.id().owner().equals(owner)) {
                return true;
            }
        }
        for (Installation installation : state.installations().values()) {
            if (installation.planet().equals(planet) && installation.areaIndex() == areaIndex
                    && installation.id().owner().equals(owner)) {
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

    /**
     * {@code RuleId.REGR_BG_080}: whether {@code planet}'s area {@code areaIndex} has no unit,
     * base, or installation at all. F8 audit (BW4.3): an installation-occupied area is controlled
     * by its owner ({@code RuleId.INST_BW_030}), so it is never "empty" either — mirrors the
     * existing base exclusion exactly.
     */
    public static boolean isEmptyArea(GameState state, PlanetId planet, int areaIndex) {
        for (Unit unit : state.units().values()) {
            if (UnitLocationQuery.isInArea(unit, planet, areaIndex)) {
                return false;
            }
        }
        for (Base base : state.bases().values()) {
            if (base.planet().equals(planet) && base.areaIndex() == areaIndex) {
                return false;
            }
        }
        for (Installation installation : state.installations().values()) {
            if (installation.planet().equals(planet) && installation.areaIndex() == areaIndex) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code RuleId.REGR_BG_110}: the conquest points {@code player} gains this Step 5 — the sum of
     * {@link #conquestPointValue} over every area of every catalog-defined planet he controls
     * ({@link #controlsArea}). Iterates every catalog planet/area pair, not just areas already
     * touched by state (a fully empty, uncontested area contributes zero either way).
     */
    public static int conquestPointsControlled(GameState state, Catalog catalog, PlayerId player) {
        int total = 0;
        for (PlanetDef def : catalog.planets().values()) {
            PlanetId planet = new PlanetId(def.id().name());
            for (int areaIndex = 0; areaIndex < def.areaCount(); areaIndex++) {
                if (controlsArea(state, player, planet, areaIndex)) {
                    total += conquestPointValue(state, def, planet, areaIndex);
                }
            }
        }
        return total;
    }

    /**
     * {@code RuleId.REGR_BG_110}: the conquest points {@code planet}'s area {@code areaIndex}
     * provides right now — its printed {@code PlanetDef.conquestPointValues} entry plus one per
     * Tactical Mastery token sitting there (docs/plans/bw10-heroes-stage-two-leadership-plan.md §5
     * BW10.12, Decision D8: "considered to provide 1 conquest point in addition to any other
     * resources or benefits"). The one overlay every "provides conquest points" reader goes
     * through: Step 6's own tally above and {@code WinQuery}'s {@code CONQUEST_POINT} Special
     * Victory filter.
     */
    public static int conquestPointValue(GameState state, PlanetDef def, PlanetId planet, int areaIndex) {
        return def.conquestPointValues().get(areaIndex) + conquestPointTokenCount(state, planet, areaIndex);
    }

    /** How many Tactical Mastery tokens ({@code GameState.conquestPointTokens}) sit in this exact area. */
    public static int conquestPointTokenCount(GameState state, PlanetId planet, int areaIndex) {
        int count = 0;
        for (ConquestPointToken token : state.conquestPointTokens().values()) {
            if (token.planet().equals(planet) && token.areaIndex() == areaIndex) {
                count++;
            }
        }
        return count;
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
