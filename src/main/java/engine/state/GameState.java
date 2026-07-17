package engine.state;

import java.io.Serializable;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;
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
 * BuildFrame} may sit above it while one player's Build order is open (M4.4), but the phase frame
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
        PMap<TransportId, Transport> transports,
        PMap<ResourceCardId.AreaResourceCardId, ResourceCard> resourceCards,
        PMap<EventCardId, EventCard> eventCards,
        PVector<EventCardId> eventDeck
) implements Serializable {

    /**
     * The one way a brand-new game's very first {@link GameState} comes into existence for real
     * client use (docs/plans/m6-setup-galaxy-plan.md's Finding 1/Decision 4) — the production
     * analogue of {@code engine.state.GameStateBuilder}'s test-only fixture-building role.
     * Evaluates no rule at all — {@code players}' seating order, {@code ruleset}, and {@code seed}
     * are exactly what the caller hands in — so this lives here as a pure factory outside {@code
     * Decider}/{@code Applier}, not a {@code decide}/{@code apply} concern, the same way {@link
     * Rng#seeded} is a pure factory rather than a reducer step.
     *
     * <p>Nothing has been minted yet: no {@code Player} (not even {@code SET-BG-020}'s faction
     * choice — a seat with no {@code Player} entry at all reads as "hasn't chosen yet," the same
     * "never minted until real" discipline {@code GAL-BG-020}'s undrawn planets already follow, so
     * {@code Player.faction} stays a plain, always-present field rather than an {@code Optional}
     * one), no planet, unit, base, route, Resource card, or Event card. {@code firstPlayer} is
     * seeded to {@code players.get(0)} — a placeholder immediately corrected once {@code
     * SET-BG-010}'s real random determination fires (M6.3) — and {@code round} starts at 1, the
     * same convention every other phase-opening event already uses. The flow stack opens on
     * {@code Frame.SetupFrame} at its very first step, ready for {@code Engine.reduce} to drive
     * the rest of Setup through ordinary commands.
     */
    public static GameState newGame(PVector<PlayerId> players, Ruleset ruleset, long seed) {
        if (players.isEmpty()) {
            throw new IllegalArgumentException("newGame requires at least one player");
        }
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
                TreePVector.empty());
    }
}
