package engine.state;

import java.io.Serializable;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The whole game state: flat at the top level (no {@code Entities} wrapper — see below),
 * composed of normalized ID-keyed entity collections plus three cross-cutting siblings
 * ({@link Flow}, {@link Rng}, {@link Ruleset}) — docs/architecture.md §4. All cross-entity
 * relationships are ids, looked up in these collections, never object references.
 *
 * <p>No {@code Entities} wrapper: every consumer that reads one entity map reads several, so
 * grouping them didn't reduce coupling, it just added a level of unpacking to every call site.
 *
 * <p>No {@code activePlayer} field: it's always exactly whatever the top of {@code flow.stack()}
 * names as current. No {@code phase} field either: the bottom-most phase frame in {@code stack}
 * is always exactly one of {@code PlanningFrame}/{@code ExecutionFrame}/{@code RegroupingFrame},
 * which already maps 1:1 onto {@code RND-BG-020}'s three phases — a sub-frame like {@code
 * BuildFrame} may sit above it while one player's Build order is open, but the phase frame
 * itself is never more than one level down. Both are read off {@code stack}, never stored (§5).
 */
public record GameState(
        Flow flow,
        Rng rng,
        Ruleset ruleset,

        PMap<PlayerId, Player> players,
        PMap<PlanetId, Planet> planets,
        PMap<RouteId, NavigationRoute> routes,
        PMap<UnitId, Unit> units,
        PMap<OrderId, Order> orders,
        PMap<PlanetId, PVector<OrderId>> orderStacks,
        PMap<BaseId, Base> bases,
        PMap<InstallationId, Installation> installations,
        PMap<TransportId, Transport> transports,
        PMap<ResourceCardId.AreaResourceCardId, ResourceCard> resourceCards,
        PMap<EventCardId, EventCard> eventCards,
        PVector<EventCardId> eventDeck,
        PMap<GuardTokenId, GuardToken> guardTokens,
        PMap<ConquestPointTokenId, ConquestPointToken> conquestPointTokens,

        // (Return To Aiur, BW11) for each player whose transports "cannot be destroyed (except
        // voluntarily) during the next round", how many more Regrouping-Phase ends that protection
        // still outlasts — counted down at each Step 10 ({@code Event.TransportImmunityCountedDown})
        // and removed at zero. Read by {@code
        // engine.query.StageThreeLeadershipQuery#hasTransportImmunity} at every involuntary
        // transport-destruction site. Empty in every base-game state.
        PMap<PlayerId, Integer> transportImmunity,

        // Where each scenario item in this game is ({@code SCEN-BW-080}). Empty outside scenarios.
        PMap<ScenarioItem, ScenarioItemPlace> scenarioItems,

        // Who gave up ({@code Command.Forfeit}). They qualify for no victory at once, and are
        // eliminated as soon as nothing is open that could still name their pieces.
        PSet<PlayerId> forfeited,

        // The game before each move its player may still undo, the oldest first ({@code
        // RuleId.VAR_BG_150}). All of one player, and none of them holds undo points itself. Never
        // shown to anybody: a client only learns how many there are.
        PVector<UndoPoint> undoPoints
) implements Serializable {

    /** {@code transportImmunity} and everything after it start empty. */
    public GameState(
            Flow flow, Rng rng, Ruleset ruleset, PMap<PlayerId, Player> players, PMap<PlanetId, Planet> planets,
            PMap<RouteId, NavigationRoute> routes, PMap<UnitId, Unit> units, PMap<OrderId, Order> orders,
            PMap<PlanetId, PVector<OrderId>> orderStacks, PMap<BaseId, Base> bases,
            PMap<InstallationId, Installation> installations, PMap<TransportId, Transport> transports,
            PMap<ResourceCardId.AreaResourceCardId, ResourceCard> resourceCards,
            PMap<EventCardId, EventCard> eventCards, PVector<EventCardId> eventDeck,
            PMap<GuardTokenId, GuardToken> guardTokens,
            PMap<ConquestPointTokenId, ConquestPointToken> conquestPointTokens) {
        this(flow, rng, ruleset, players, planets, routes, units, orders, orderStacks, bases, installations,
                transports, resourceCards, eventCards, eventDeck, guardTokens, conquestPointTokens,
                HashTreePMap.empty(), HashTreePMap.empty(), HashTreePSet.empty(), TreePVector.empty());
    }

    /**
     * The one way a brand-new game's very first {@link GameState} comes into existence for real
     * client use — the production analogue of {@code engine.state.GameStateBuilder}'s test-only
     * fixture-building role. Evaluates no rule at all — {@code players}' seating order, {@code
     * ruleset}, and {@code seed} are exactly what the caller hands in — so this lives here as a
     * pure factory outside {@code Decider}/{@code Applier}, the same way {@link Rng#seeded} is a
     * pure factory rather than a reducer step. The one thing it refuses is a combination of variants
     * nobody may play ({@link Ruleset#violation}), which is a caller's mistake, not a move.
     *
     * <p>Nothing has been minted yet: no {@code Player} (a seat with no entry reads as "hasn't
     * chosen a faction yet," the same "never minted until real" discipline {@code GAL-BG-020}'s
     * undrawn planets already follow), no planet, unit, base, route, Resource card, or Event card.
     * {@code firstPlayer} is seeded to {@code players.get(0)} — a placeholder until {@code
     * SET-BG-010}'s real random determination fires — and {@code round} starts at 1. The flow
     * stack opens on {@code Frame.SetupFrame} at its first step, ready for {@code Engine.reduce}
     * to drive the rest of Setup through ordinary commands.
     */
    public static GameState newGame(PVector<PlayerId> players, Ruleset ruleset, long seed) {
        if (players.isEmpty()) {
            throw new IllegalArgumentException("newGame requires at least one player");
        }
        ruleset.violation(players.size()).ifPresent(violation -> {
            throw new IllegalArgumentException(violation.reason() + " (" + violation.rule() + ")");
        });
        PVector<Frame> stack = TreePVector.<Frame>empty().plus(new Frame.SetupFrame(SetupStep.DETERMINE_FIRST_PLAYER));
        Flow flow = new Flow(1, players.get(0), players, stack);
        return new GameState(
                flow,
                Rng.seeded(seed),
                ruleset,
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePMap.empty(),
                HashTreePMap.empty());
    }
}
