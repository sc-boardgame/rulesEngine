package engine.view;

import engine.state.GameState;
import engine.state.Order;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * A redacted projection of {@link GameState} for one player, scoped to bootstrap/reconnection
 * (architecture.md §6) — not the steady-state client channel, which is redacted events (see
 * {@link EventRedactor}).
 *
 * <p>M3 redacts exactly one thing: face-down order tokens ({@code PLAN-BG-060}) — {@code state}'s
 * {@code orders} map is always empty here, and {@code orderStacks} carries the redacted
 * replacement (every planet's stack, bottom-to-top, as {@link RedactedOrder}s), uniformly for
 * every viewer, including the order's own owner. Every other field of {@code state} (hands,
 * decks, event cards, the seeded {@code Rng}) is exposed verbatim for now; redacting those is out
 * of scope until the milestone that actually needs to hide them (M4's Event-card draws, M6's
 * shuffles, ...).
 */
public record PlayerView(
        PlayerId player,
        GameState state,
        PMap<PlanetId, PVector<RedactedOrder>> orderStacks
) {

    public static PlayerView of(GameState state, PlayerId player) {
        return new PlayerView(player, withoutOrders(state), redactedOrderStacks(state));
    }

    private static GameState withoutOrders(GameState state) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                HashTreePMap.empty(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    /** {@code PLAN-BG-080}: bottom-to-top order within each planet's stack. */
    private static PMap<PlanetId, PVector<RedactedOrder>> redactedOrderStacks(GameState state) {
        Map<PlanetId, List<Order>> byPlanet = new TreeMap<>(Comparator.comparing(PlanetId::name));
        for (Order order : state.orders().values()) {
            byPlanet.computeIfAbsent(order.planet(), p -> new ArrayList<>()).add(order);
        }

        PMap<PlanetId, PVector<RedactedOrder>> result = HashTreePMap.empty();
        for (Map.Entry<PlanetId, List<Order>> entry : byPlanet.entrySet()) {
            List<RedactedOrder> sorted = entry.getValue().stream()
                    .sorted(Comparator.comparingInt(Order::stackIndex))
                    .map(RedactedOrder::of)
                    .toList();
            result = result.plus(entry.getKey(), TreePVector.from(sorted));
        }
        return result;
    }
}
