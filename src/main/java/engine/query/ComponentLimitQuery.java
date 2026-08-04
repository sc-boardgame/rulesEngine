package engine.query;

import engine.catalog.Catalog;
import engine.catalog.InstallationDefId;
import engine.catalog.ModuleDefId;
import engine.catalog.UnitDefId;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.Player;
import engine.state.PlayerId;

/**
 * Pure reads over {@link GameState}/{@link Catalog} for {@code RuleId.UNIT_BG_050}'s physical
 * component-count limits — mirroring {@link ConstructionQuery}'s house style, but a sibling
 * concern: physical supply (how many tokens the box has) rather than board occupancy. Every
 * {@code *InPlay} count is computed live off {@code GameState} with no tracked/decremented pool
 * field anywhere, so a destroyed component frees its slot back up automatically the moment its
 * destruction event is folded, the same way {@link ConstructionQuery#unitCountInArea} already
 * does for area occupancy.
 */
public final class ComponentLimitQuery {

    private ComponentLimitQuery() {
    }

    /** {@code player}'s total worker count: available + unavailable + every working assignment. */
    public static int workersInPlay(Player player) {
        int working = player.workerPool().working().values().stream().mapToInt(Integer::intValue).sum();
        return player.workerPool().available() + player.workerPool().unavailable() + working;
    }

    /** The printed physical worker-token count for {@code player}'s race. */
    public static int workerComponentLimit(Catalog catalog, Player player) {
        return catalog.workers().get(player.faction().race()).componentCount();
    }

    /** {@code owner}'s total base count. */
    public static int basesInPlay(GameState state, PlayerId owner) {
        return (int) state.bases().keySet().stream().filter(id -> id.owner().equals(owner)).count();
    }

    /** The printed physical base-token count for {@code player}'s race. */
    public static int baseComponentLimit(Catalog catalog, Player player) {
        return catalog.bases().get(player.faction().race()).componentCount();
    }

    /** {@code owner}'s live count of one specific installation type ({@code INST-BW-040}) — a pure
     * id-keySet filter, mirroring {@link #unitsInPlay} since {@code InstallationId} carries a
     * permanent owner and type the same way {@code UnitId} does. */
    public static int installationsInPlay(GameState state, PlayerId owner, InstallationDefId type) {
        return (int) state.installations().keySet().stream()
                .filter(id -> id.owner().equals(owner) && id.type().equals(type))
                .count();
    }

    /** The printed physical installation-token count for {@code type}. */
    public static int installationComponentLimit(Catalog catalog, InstallationDefId type) {
        return catalog.installations().get(type).componentCount();
    }

    /** {@code owner}'s total transport count. */
    public static int transportsInPlay(GameState state, PlayerId owner) {
        return (int) state.transports().keySet().stream().filter(id -> id.owner().equals(owner)).count();
    }

    /** The printed physical transport-token count for {@code player}'s race. */
    public static int transportComponentLimit(Catalog catalog, Player player) {
        return catalog.transports().get(player.faction().race()).componentCount();
    }

    /** {@code player}'s built count of one specific module type. */
    public static int modulesInPlay(Player player, ModuleType type) {
        return player.moduleCounts().getOrDefault(type, 0);
    }

    /** The printed physical module-token count for {@code id} (one race's version of one module type). */
    public static int moduleComponentLimit(Catalog catalog, ModuleDefId id) {
        return catalog.modules().get(id).componentCount();
    }

    /** {@code owner}'s live count of one specific unit type — a pure id-keySet filter, exactly like
     * {@link #basesInPlay}/{@link #transportsInPlay}, since {@code UnitId} carries a permanent owner. */
    public static int unitsInPlay(GameState state, PlayerId owner, UnitDefId type) {
        return (int) state.units().keySet().stream()
                .filter(id -> id.owner().equals(owner) && id.type().equals(type))
                .count();
    }

    /** The printed physical figure count for {@code type} (per-faction, not race-wide). */
    public static int unitComponentLimit(Catalog catalog, UnitDefId type) {
        return catalog.units().get(type).componentCount();
    }

    /**
     * {@code DEF-BW-040}: the total guard-token count currently in play, across every owner — the
     * shared 12-token box supply is counted as one pool rather than per-owner, unlike every other
     * {@code *InPlay} query above.
     */
    public static int guardTokensInPlay(GameState state) {
        return state.guardTokens().size();
    }
}
