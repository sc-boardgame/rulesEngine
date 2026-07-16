package engine.view;

import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.LinkedHashMap;
import java.util.Map;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * A redacted projection of {@link GameState} for one player, scoped to bootstrap/reconnection
 * (docs/architecture.md §6) — not the steady-state client channel, which is redacted events (see
 * {@link EventRedactor}).
 *
 * <p>M3 redacts face-down order tokens ({@code PLAN-BG-060}) — {@code state}'s {@code orders} and
 * {@code orderStacks} maps are always empty here, and this record's own {@code orderStacks}
 * carries the redacted replacement (every planet's stack, bottom-to-top, as {@link RedactedOrder}
 * s), uniformly for every viewer, including the order's own owner. M4.3 adds drawn-but-unread
 * Event cards ({@code EXEC-BG-060}): {@code state.eventCards()} here never contains a
 * {@code DrawnUnread} entry (other locations — resolved/discarded cards — are public and stay),
 * and {@code drawnEventCardCounts} carries the opaque replacement, one count per holder, uniformly
 * for every viewer including the holder himself (identical treatment to hidden orders). M5.5 adds
 * {@code EventCardLocation.Revealed} — asymmetric, unlike every location before it: a
 * {@code Revealed(holder)} entry stays in {@code state.eventCards()} verbatim when {@code player}
 * (this view's own viewer) is that holder, but is folded into {@code drawnEventCardCounts} exactly
 * like a still-unread card for every other viewer, since nobody but the holder himself may know
 * which cards he's read ({@code RuleId.REGR_BG_140}). Every other field of {@code state} (hands,
 * the remaining {@code eventDeck}'s order/composition, the seeded {@code Rng}) is exposed verbatim
 * for now; redacting those is out of scope until the milestone that actually needs to hide them
 * (M6's shuffles, ...) — no {@code EXEC-BG-*} rule cites deck-order secrecy specifically, only the
 * drawn card itself ({@code EXEC-BG-060}).
 */
public record PlayerView(
        PlayerId player,
        GameState state,
        PMap<PlanetId, PVector<RedactedOrder>> orderStacks,
        PMap<PlayerId, Integer> drawnEventCardCounts
) {

    public static PlayerView of(GameState state, PlayerId player) {
        return new PlayerView(
                player,
                withoutHiddenEventCards(withoutOrders(state), player),
                redactedOrderStacks(state),
                drawnEventCardCounts(state, player));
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
                HashTreePMap.empty(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    /**
     * {@code RuleId.EXEC_BG_060}/{@code RuleId.REGR_BG_140}: strips every {@code DrawnUnread} entry
     * (hidden from every viewer, including its own holder) and every {@code Revealed} entry whose
     * holder is not {@code viewer} (hidden from everyone except the player who read it); every
     * other location — resolved/discarded/kept cards, and {@code viewer}'s own {@code Revealed}
     * cards — stays, since it's public or already known to {@code viewer} himself.
     */
    private static GameState withoutHiddenEventCards(GameState state, PlayerId viewer) {
        PMap<EventCardId, EventCard> visible = HashTreePMap.empty();
        for (Map.Entry<EventCardId, EventCard> entry : state.eventCards().entrySet()) {
            EventCardLocation location = entry.getValue().location();
            boolean hidden = location instanceof EventCardLocation.DrawnUnread
                    || (location instanceof EventCardLocation.Revealed revealed && !revealed.player().equals(viewer));
            if (!hidden) {
                visible = visible.plus(entry.getKey(), entry.getValue());
            }
        }
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                visible,
                state.eventDeck());
    }

    /**
     * {@code RuleId.EXEC_BG_060}'s opaque replacement for {@code DrawnUnread} cards: how many
     * face-down cards each player currently holds, uniformly for every viewer including the
     * holder — never which cards, since they're indistinguishable until read. {@code
     * RuleId.REGR_BG_140} extends this the same way to every other player's {@code Revealed}
     * cards once Step 8 opens: {@code viewer} sees an opaque count for a holder who isn't himself,
     * same as before he read them, but his own {@code Revealed} cards are omitted here — they're
     * already visible in full via {@code state.eventCards()} (see {@link #withoutHiddenEventCards}).
     */
    private static PMap<PlayerId, Integer> drawnEventCardCounts(GameState state, PlayerId viewer) {
        Map<PlayerId, Integer> counts = new LinkedHashMap<>();
        for (EventCard card : state.eventCards().values()) {
            switch (card.location()) {
                case EventCardLocation.DrawnUnread drawn -> counts.merge(drawn.player(), 1, Integer::sum);
                case EventCardLocation.Revealed revealed -> {
                    if (!revealed.player().equals(viewer)) {
                        counts.merge(revealed.player(), 1, Integer::sum);
                    }
                }
                case EventCardLocation.InPlayArea ignored -> {
                }
                case EventCardLocation.InCommonPlayArea ignored -> {
                }
                case EventCardLocation.Discarded ignored -> {
                }
            }
        }
        return HashTreePMap.from(counts);
    }

    /**
     * {@code PLAN-BG-080}: bottom-to-top order within each planet's stack — already the order
     * {@code GameState.orderStacks} stores its {@code OrderId}s in, so this is a simple per-planet
     * map, no grouping or sorting needed.
     */
    private static PMap<PlanetId, PVector<RedactedOrder>> redactedOrderStacks(GameState state) {
        PMap<PlanetId, PVector<RedactedOrder>> result = HashTreePMap.empty();
        for (Map.Entry<PlanetId, PVector<OrderId>> entry : state.orderStacks().entrySet()) {
            PVector<RedactedOrder> redacted =
                    TreePVector.from(entry.getValue().stream().map(RedactedOrder::of).toList());
            result = result.plus(entry.getKey(), redacted);
        }
        return result;
    }
}
