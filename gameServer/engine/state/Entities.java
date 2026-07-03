package engine.state;

import java.io.Serializable;
import java.util.Objects;
import org.pcollections.PMap;
import org.pcollections.PVector;

/**
 * The normalized, flat, ID-keyed entity collections that make up the game's data (architecture.md
 * §4). All cross-entity relationships are IDs looked up in these maps — never object references —
 * which is what keeps the state a serializable snapshot and replay simple.
 *
 * <p>Order stacks are keyed by {@link PlanetId}: orders are placed on a planet where the player
 * has presence (PLAN-BG-040) and stack there (PLAN-BG-050). (This corrects the {@code AreaId}
 * keying sketched in architecture.md §4, which predates the rules pass.)
 *
 * <p>The Brood War-only collections (installations, leadership hands, guard tokens) named in
 * architecture.md §4 are deliberately omitted until the Brood War milestone (M12); they are a
 * data/flag addition, not a reshape.
 */
public record Entities(
        PMap<PlayerId, Player> players,
        PMap<PlanetId, Planet> planets,
        PMap<AreaId, Area> areas,
        PMap<RouteId, Route> routes,
        PMap<UnitId, Unit> units,
        PMap<BaseId, Base> bases,
        PMap<TransportId, Transport> transports,
        PMap<OrderId, Order> orders,
        PMap<PlanetId, OrderStack> orderStacks,
        PMap<ResourceCardId, ResourceCard> resourceCards,
        PMap<PlayerId, WorkerPool> workerPools,
        PMap<PlayerId, CombatDeck> combatDecks,
        EventDeck eventDeck,
        PMap<PlayerId, PVector<EventCardId>> drawnEventCards,
        ConquestTrack conquest) implements Serializable {

    public Entities {
        Objects.requireNonNull(players, "players");
        Objects.requireNonNull(planets, "planets");
        Objects.requireNonNull(areas, "areas");
        Objects.requireNonNull(routes, "routes");
        Objects.requireNonNull(units, "units");
        Objects.requireNonNull(bases, "bases");
        Objects.requireNonNull(transports, "transports");
        Objects.requireNonNull(orders, "orders");
        Objects.requireNonNull(orderStacks, "orderStacks");
        Objects.requireNonNull(resourceCards, "resourceCards");
        Objects.requireNonNull(workerPools, "workerPools");
        Objects.requireNonNull(combatDecks, "combatDecks");
        Objects.requireNonNull(eventDeck, "eventDeck");
        Objects.requireNonNull(drawnEventCards, "drawnEventCards");
        Objects.requireNonNull(conquest, "conquest");
    }
}
