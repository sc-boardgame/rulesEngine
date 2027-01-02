package engine.query;

import engine.catalog.Catalog;
import engine.catalog.InstallationDefId;
import engine.catalog.ModuleDefId;
import engine.catalog.UnitDefId;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.Optional;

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

    /** {@code RuleId.VAR_BW_205}: "return all but 3 bases of each faction to the game box". */
    private static final int FASTER_SURVIVAL_BASES = 3;

    private ComponentLimitQuery() {
    }

    /** {@code player}'s total worker count: available + unavailable + every working assignment. */
    public static int workersInPlay(Player player) {
        int working = player.workerPool().working().values().stream().mapToInt(Integer::intValue).sum();
        return player.workerPool().available() + player.workerPool().unavailable() + working;
    }

    /** The printed physical worker-token count for {@code player}'s race. */
    public static int workerComponentLimit(GameState state, Catalog catalog, Player player) {
        return ScenarioQuery.pieceSets(state, player.id()) * catalog.workers().get(player.faction().race()).componentCount();
    }

    /** {@code owner}'s total base count. */
    public static int basesInPlay(GameState state, PlayerId owner) {
        return (int) state.bases().keySet().stream().filter(id -> id.owner().equals(owner)).count();
    }

    /**
     * The printed physical base-token count for {@code player}'s race. In Survival, less the bases he
     * has lost, which are never built again ({@code RuleId.VAR_BW_200}), and in Faster Survival out of
     * three ({@code RuleId.VAR_BW_205}).
     */
    public static int baseComponentLimit(GameState state, Catalog catalog, Player player) {
        int supply = VariantQuery.fasterSurvival(state)
                ? FASTER_SURVIVAL_BASES : catalog.bases().get(player.faction().race()).componentCount();
        return VariantQuery.survival(state) ? supply - player.lostComponents().bases() : supply;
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
    public static int transportComponentLimit(GameState state, Catalog catalog, Player player) {
        return ScenarioQuery.pieceSets(state, player.id()) * catalog.transports().get(player.faction().race()).componentCount();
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

    /**
     * The printed physical figure count for {@code type} (per-faction, not race-wide).
     * {@code componentCount} never differs between a unit's base and {@code
     * broodWarUnitOverlays()} entry ({@code SET-BW-008}) — the base read is correct here.
     */
    public static int unitComponentLimit(GameState state, Catalog catalog, PlayerId player, UnitDefId type) {
        return ScenarioQuery.figureSets(state, player) * catalog.units().get(type).componentCount();
    }

    /**
     * {@code DEF-BW-040}: the total guard-token count currently in play, across every owner — the
     * shared 12-token box supply is counted as one pool rather than per-owner, unlike every other
     * {@code *InPlay} query above.
     */
    public static int guardTokensInPlay(GameState state) {
        return state.guardTokens().size();
    }

    /**
     * {@code RuleId.KEY_BW_260}: {@code controller}'s live count of units he currently
     * mind-controls — a derived scan, mirroring every other {@code *InPlay} count above. Physical
     * component counts ({@link #unitsInPlay}) stay keyed on {@code id.owner()}; this one is keyed
     * on the opposite fact (who currently controls the unit), since the two-token cap below is a
     * cap on how many *other* players' units a controller may hold, not on his own figures.
     */
    public static int mindControlledUnitsInPlay(GameState state, PlayerId controller) {
        return (int) state.units().values().stream()
                .filter(u -> u.mindControlledBy().equals(Optional.of(controller)))
                .count();
    }

    /** {@code A9}/{@code A15}: Mind Control's own printed cap — Protoss-specific, not a race-wide rule. */
    public static final int MIND_CONTROL_TOKEN_LIMIT = 2;
}
