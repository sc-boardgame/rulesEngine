package engine.state;

import java.io.Serializable;
import org.pcollections.PMap;
import org.pcollections.PVector;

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
}
