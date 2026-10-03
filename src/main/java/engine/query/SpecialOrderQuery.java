package engine.query;

import engine.catalog.AreaDef;
import engine.catalog.Catalog;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.Optional;

/**
 * Brood War's Special Order Pool ({@code SPO-BW-025}/{@code SPO-BW-035}/{@code SPO-BW-037}) and
 * D6's "executes as special" fact — mirrors {@link RegroupingQuery}'s house style. Every
 * {@code SPO-BG-050}…{@code 110} capability call site ({@code BuildDecider}, {@code
 * BattleDecider}, {@code ResearchDecider}, {@code LeadershipDecider}, {@code
 * LegalCommandGenerator}) reads {@link #executesAsSpecial} instead of the raw {@code
 * OrderId#special} flag, so a strategic-area-promoted ordinary order gets every special
 * capability an actually-gold order would.
 */
public final class SpecialOrderQuery {

    private SpecialOrderQuery() {
    }

    /**
     * {@code RuleId.SPO_BW_037}: whether {@code player} controls ({@code RegroupingQuery
     * #controlsArea}) any {@link AreaDef#strategic()} area of {@code planet}.
     */
    public static boolean controlsStrategicAreaOn(GameState state, Catalog catalog, PlayerId player, PlanetId planet) {
        PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
        for (int areaIndex = 0; areaIndex < def.areaCount(); areaIndex++) {
            if (def.areas().get(areaIndex).strategic() && RegroupingQuery.controlsArea(state, player, planet, areaIndex)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.SPO_BW_035}/{@code SPO_BW_037}: {@code player}'s current Special Order Pool
     * capacity — his built R&D modules plus the count of strategic areas he controls, galaxy-wide
     * (an area count, not a planet count — {@code bw_planets.csv} confirms at most one strategic
     * area per planet today, but {@code SPO-BW-037}'s own printed text says "areas"). R&D modules
     * are read through {@link ModuleQuery#effectiveModuleCount} (BW10.11: Make Do With Little
     * counts each as two).
     */
    public static int poolCapacity(GameState state, Catalog catalog, PlayerId player) {
        int rdModules = ModuleQuery.effectiveModuleCount(state, catalog, player, ModuleType.RESEARCH_AND_DEVELOPMENT);
        int strategicAreas = 0;
        for (PlanetDef def : catalog.planets().values()) {
            PlanetId planet = new PlanetId(def.id().name());
            for (int areaIndex = 0; areaIndex < def.areaCount(); areaIndex++) {
                if (def.areas().get(areaIndex).strategic() && RegroupingQuery.controlsArea(state, player, planet, areaIndex)) {
                    strategicAreas++;
                }
            }
        }
        return rdModules + strategicAreas;
    }

    /** {@code RuleId.SPO_BW_035}: the total count of {@code player}'s {@code Player#specialOrderPool}, any type. */
    public static int poolSize(GameState state, PlayerId player) {
        int total = 0;
        for (int count : state.players().get(player).specialOrderPool().values()) {
            total += count;
        }
        return total;
    }

    /**
     * D6: whether {@code order}'s own capability resolution counts as a special order —
     * {@code order.special()} (a genuinely gold token), {@link #controlsStrategicAreaOn} for
     * {@code planet}, the planet {@code order} is currently open on ({@code SPO-BW-037}: every
     * order executed on a strategic-area planet, gold or not, is treated as special), or — D13's
     * third disjunct, BW5.3 — a Star order currently executing with {@code
     * Frame.ExecutionFrame#starTreatedAsSpecial} set, or (BW11, Deathblow) any order its owner chose
     * to execute "as if it were a special (gold) order" under an armed Leadership card, which sets
     * the same flag ({@code Event.OrderExecutedAsSpecialByLeadershipCard}). Takes {@code planet} directly rather than
     * resolving it via {@code state.orders()} — every type-specific frame ({@code
     * Frame.BuildFrame}/{@code MobilizeFrame}/{@code ResearchFrame}/{@code BattleFrame}) already
     * carries its own {@code planet()}, and requiring the order's token to still be present in
     * {@code state.orders()} would needlessly couple this query to bookkeeping every call site
     * already has a more direct answer for.
     */
    public static boolean executesAsSpecial(GameState state, Catalog catalog, OrderId order, PlanetId planet) {
        if (order.special() || controlsStrategicAreaOn(state, catalog, order.owner(), planet)) {
            return true;
        }
        return starOrderTreatedAsSpecial(state, order);
    }

    /**
     * D13/BW5.3: whether {@code order} — a Star order — is currently the one open on the {@code
     * Frame.ExecutionFrame} found by scanning {@code state.flow().stack()}, with {@code
     * starTreatedAsSpecial} set. At most one order is ever mid-execution at a time
     * ({@code Frame.ExecutionFrame.current}/{@code revealed} are singular), and that frame persists
     * beneath whichever {@code Frame.BuildFrame}/{@code MobilizeFrame}/{@code ResearchFrame}/{@code
     * BattleFrame} is pushed above it for the order's whole execution, so a plain stack scan is
     * both correct and independent of how deep the current call site sits.
     */
    private static boolean starOrderTreatedAsSpecial(GameState state, OrderId order) {
        for (Frame frame : state.flow().stack()) {
            if (frame instanceof Frame.ExecutionFrame executionFrame) {
                return executionFrame.starTreatedAsSpecial() && executionFrame.revealed().equals(Optional.of(order));
            }
        }
        return false;
    }

    /**
     * {@code RuleId.SPO_BW_035}/{@code SPO_BW_037}: whether {@code order}'s token, once returned
     * via {@code Event.OrderReturned}, belongs in {@code player}'s Special Order Pool rather than
     * back in his unused supply — true only for a genuinely gold order ({@code order.special()})
     * executed off a planet where its owner does <em>not</em> control a strategic area (a
     * strategic-area-promoted ordinary order, or a gold order executed <em>on</em> a strategic-area
     * planet, both return directly to unused per {@code SPO-BW-037}'s own exemption). Always
     * {@code false} under the base game ({@code order.special()} is never Brood-War-poolable
     * without {@code state.ruleset().broodWar()}). Also {@code false} (BW11, Deathblow) for a gold
     * token its owner executed "as if it were a special order" under an armed Leadership card —
     * "then place it back in your pile of unused order tokens" — which the execution-time flag
     * {@link #executesAsSpecial} already reads identifies; a Star order never reaches this case,
     * since its own {@code special()} is always {@code false}.
     */
    public static boolean returnsToSpecialOrderPool(GameState state, Catalog catalog, OrderId order, PlanetId planet) {
        return state.ruleset().broodWar()
                && order.special()
                && !controlsStrategicAreaOn(state, catalog, order.owner(), planet)
                && !starOrderTreatedAsSpecial(state, order);
    }
}
