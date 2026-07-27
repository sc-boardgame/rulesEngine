package engine.view;

import engine.state.CardId;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.PendingBattleDecision;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.Skirmish;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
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
 * which cards he's read ({@code RuleId.REGR_BG_140}). Every other field of {@code state} (hands)
 * is exposed verbatim.
 *
 * <p>M6.3 closes the one gap this class had deliberately left open since M3 ("the remaining
 * {@code eventDeck}'s order/composition, the seeded {@code Rng}, is exposed verbatim for now;
 * redacting those is out of scope until the milestone that actually needs to hide them (M6's
 * shuffles, ...)"): {@code SET-BG-050}/{@code 060}/{@code 070} give {@code state.rng()} and {@code
 * state.eventDeck()} real, load-bearing content for the first time, and {@code
 * docs/architecture.md §6}'s own contract is unambiguous that "the authoritative {@code GameState}
 * contains everything... the engine never ships that wholesale to a client." Exposing either
 * verbatim would let any viewer replay {@code engine.rng.Prng}'s (public, deterministic) stepping
 * algorithm forward and predict every future shuffle/draw of the game, or simply read the deck's
 * exact card-by-position order directly — strictly worse than the single-card opacity
 * {@code EXEC-BG-060} already demands of {@code EventCardDrawn}. {@code state.rng()} carries no
 * legitimate public content at all, so it is blanked to {@code Rng.seeded(0)} — a fixed, meaningless
 * placeholder, not real data — uniformly for every viewer; {@code eventDeckSize} carries the one
 * fact about {@code state.eventDeck()} that <em>is</em> public (how many cards remain), the same
 * "opaque count, not identity" shape {@code drawnEventCardCounts} already gives a face-down Event
 * card, while {@code state.eventDeck()} itself is blanked to empty.
 *
 * <p>M6.8 closes a second gap this class's own M4.3-era comment above left open ("Every other
 * field of {@code state} (hands) is exposed verbatim") — harmless while {@code Player.hand} was
 * always empty (nothing populated it before {@code SET-BG-100}), but a genuine breach of {@code
 * docs/architecture.md §6}'s "your own hand in full; opponents' hands as counts" the instant a
 * real starting hand exists. {@link #withoutHiddenCards} zeroes out every non-viewer player's
 * {@code hand}/{@code combatCardDrawPile}/{@code technologyDeck} — the three fields {@code
 * SET-BG-090}/{@code SET-BG-100} first give real content — while leaving {@code discardPile}/
 * {@code playAreaTechnologies} verbatim for everyone, since both are face-up and physically public
 * ({@code BTL-BG-230}; {@code TechnologyOutcome.PermanentPlayAreaEffect}'s own docs/architecture.md §4
 * note). {@code handSizes} is the opaque replacement for a redacted hand, the same "count, not
 * identity" shape {@code drawnEventCardCounts} already gives a face-down Event card.
 *
 * <p>A post-M8.7 fix first order-blinded the viewer's own {@code combatCardDrawPile} (re-sorted by
 * {@code CardId.index}, content preserved) rather than hiding it outright, on the theory that a
 * face-down pile's composition is legitimately owner-derivable from the printed faction pool minus
 * everything already seen. A second pass superseded that: identity was made never exposed for
 * either {@code combatCardDrawPile} or {@code technologyDeck}, for any viewer including the pile's
 * own owner — both blanked to empty uniformly, the same treatment {@code state.eventDeck()} gets.
 * {@code combatCardDrawPileSizes}/{@code technologyDeckSizes} are the opaque replacement, one count
 * per player for every player (including the viewer's own), the same "count, not identity" shape
 * {@code handSizes}/{@code eventDeckSize} already establish — unlike {@code handSizes}, a viewer's
 * own pile sizes are included here, since (unlike a hand held face-up before its owner) a face-down
 * pile's remaining count is not otherwise visible to him from {@code state.players()}.
 *
 * <p>A third pass un-redacts {@code technologyDeck} specifically: per maintainer decision, no
 * player's technology deck is ever secret, for any viewer including its own owner.
 * {@code combatCardDrawPile} is left exactly as the second pass made it — blanked for a different
 * reason, draw-order secrecy, which no viewer (including the pile's own owner) is entitled to see
 * through. Unlike a Combat card, a Technology card's printed name does not determine its price: the
 * catalog can print two same-named designs ({@code CardDef.TechnologyCard}) at different costs, and
 * the engine prices a technology from the lowest {@code CardId} of that name in the player's own
 * deck. A client can only reproduce that pricing once it can see {@code CardId}s, not just names —
 * so exposing {@code technologyDeck} verbatim is what makes catalog pricing correct, not merely
 * convenient. {@code technologyDeckSizes} is now redundant with {@code technologyDeck} itself being
 * visible, but is kept on the record for API compatibility.
 */
public record PlayerView(
        PlayerId player,
        GameState state,
        PMap<PlanetId, PVector<RedactedOrder>> orderStacks,
        PMap<PlayerId, Integer> drawnEventCardCounts,
        PMap<PlayerId, Integer> handSizes,
        PMap<PlayerId, Integer> combatCardDrawPileSizes,
        PMap<PlayerId, Integer> technologyDeckSizes,
        int eventDeckSize
) {

    private static final Rng BLANKED_RNG = Rng.seeded(0);

    public static PlayerView of(GameState state, PlayerId player) {
        GameState working = withoutOrders(state);
        working = withoutHiddenEventCards(working, player);
        working = withoutHiddenCards(working, player);
        working = withoutHiddenBattleCards(working, player);
        working = withoutRngAndDeckOrder(working);
        return new PlayerView(
                player,
                working,
                redactedOrderStacks(state),
                drawnEventCardCounts(state, player),
                handSizes(state, player),
                pileSizes(state, Player::combatCardDrawPile),
                pileSizes(state, Player::technologyDeck),
                state.eventDeck().size());
    }

    /**
     * {@code docs/architecture.md §6}: blanks {@code state.rng()} to a fixed, non-informative
     * placeholder and {@code state.eventDeck()} to empty — see this class's own Javadoc for why
     * both must never reach a client verbatim.
     */
    private static GameState withoutRngAndDeckOrder(GameState state) {
        return new GameState(
                state.flow(),
                BLANKED_RNG,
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
                state.eventCards(),
                TreePVector.empty());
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
     * {@code docs/architecture.md §6} ("your own hand in full; opponents' hands as counts"), extended
     * to {@code combatCardDrawPile} ({@code SET-BG-090}): zeroes out {@code hand} for every player
     * other than {@code viewer}, and {@code combatCardDrawPile} for <em>every</em> player including
     * {@code viewer} himself — a face-down pile whose identity is never exposed to anyone, for
     * draw-order secrecy (see this class's own top-level Javadoc); {@link #combatCardDrawPileSizes}
     * carries the opaque count replacement. {@code technologyDeck} ({@code SET-BG-100}) is, by
     * contrast, passed through verbatim for every viewer including non-owners — per maintainer
     * decision, no player's technology deck is ever secret (see this class's own top-level Javadoc);
     * {@link #technologyDeckSizes} is kept only for compatibility, now redundant with the deck
     * itself. {@code discardPile}/{@code playAreaTechnologies} also stay verbatim, both being face-up
     * and physically public.
     */
    private static GameState withoutHiddenCards(GameState state, PlayerId viewer) {
        PMap<PlayerId, Player> redacted = HashTreePMap.empty();
        for (Player player : state.players().values()) {
            Player visible = new Player(
                    player.id(),
                    player.faction(),
                    player.conquestPoints(),
                    player.workerPool(),
                    player.buildingLevels(),
                    player.moduleCounts(),
                    TreePVector.empty(),
                    player.id().equals(viewer) ? player.hand() : HashTreePSet.empty(),
                    player.discardPile(),
                    player.technologyDeck(),
                    player.playAreaTechnologies(),
                    player.eliminated());
            redacted = redacted.plus(player.id(), visible);
        }
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                redacted,
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    /**
     * {@code CBT-BG-120}/{@code BTL-BG-070} (M8.4): if the flow stack's top frame is an open {@code
     * Frame.BattleFrame}, blanks every skirmish's own {@code Skirmish.CardPlacement} standard/
     * reinforcement card identity to empty for the side {@code viewer} does not control — the same
     * "owner sees his own placed card in full, everyone else sees only that a face-down card sits
     * there" redaction {@link EventRedactor} gives {@code Event.StandardCardPlaced} and its
     * siblings, applied here to the bootstrap/reconnect channel instead of the steady-state event
     * stream (the same pairing M6.8's hand-redaction fix established for {@code Player.hand}).
     * {@code standardFromDeck} is not blanked — whether a skirmish's standard came from the deck is
     * a physically observable fact (the deck's own count drops), not a hidden one. A no-op outside
     * an open {@code Frame.BattleFrame}.
     *
     * <p>The viewer's own side is not shown unconditionally: {@link #hideOwnDeckDrawnStandard}
     * still blanks a {@code standardFromDeck} card even from its own drawer — {@code BTL-BG-080}'s
     * deck-play is a blind draw the player never saw, unlike a hand-played card he chose himself.
     *
     * <p>{@code RuleId.BTL_BG_150} (M8.5): a skirmish currently named by {@code
     * battleFrame.resolvingSkirmish()}'s own {@code awaitingTargetChoice} has already had its cards
     * revealed to every viewer — {@code Event.SkirmishCardsRevealed} is never redacted (see {@code
     * EventRedactor}) — so it's skipped here too, the same "bootstrap channel matches the
     * steady-state event stream" pairing every other M8.4/M8.5 redaction fix follows. A skirmish
     * already fully resolved needs no such check: {@code Event.SkirmishResolved} already cleared its
     * own {@code Skirmish.CardPlacement} back to empty, so blanking an empty placement is a no-op
     * regardless. Gated specifically on {@code awaitingTargetChoice} (not {@code
     * resolvingSkirmish()}'s bare presence): {@code awaitingCancelReplacement} names a skirmish
     * whose cards have <em>not</em> been revealed yet (Cancel resolves before the reveal, {@code
     * RuleId.KEY_BG_050}), so a bare presence check would wrongly leak an unrevealed card's identity.
     */
    private static GameState withoutHiddenBattleCards(GameState state, PlayerId viewer) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BattleFrame battleFrame)) {
            return state;
        }
        Optional<Integer> revealedIndex = battleFrame.resolvingSkirmish()
                .filter(pending -> !pending.awaitingTargetChoice().isEmpty())
                .map(PendingBattleDecision.SkirmishResolution::skirmishIndex);
        PVector<Skirmish> redacted = TreePVector.empty();
        for (int i = 0; i < battleFrame.skirmishes().size(); i++) {
            Skirmish skirmish = battleFrame.skirmishes().get(i);
            if (revealedIndex.isPresent() && revealedIndex.get() == i) {
                redacted = redacted.plus(skirmish);
                continue;
            }
            Skirmish.CardPlacement attackerCards = viewer.equals(battleFrame.attacker())
                    ? hideOwnDeckDrawnStandard(skirmish.attackerCards()) : blanked(skirmish.attackerCards());
            Skirmish.CardPlacement defenderCards = viewer.equals(battleFrame.defender())
                    ? hideOwnDeckDrawnStandard(skirmish.defenderCards()) : blanked(skirmish.defenderCards());
            redacted = redacted.plus(new Skirmish(
                    skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(), attackerCards,
                    defenderCards, skirmish.splashTriggeredBy()));
        }
        Frame.BattleFrame redactedFrame = battleFrame.withSkirmishes(redacted);
        PVector<Frame> newStack = stack.with(0, redactedFrame);
        Flow flow = state.flow();
        return new GameState(
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack),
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
                state.eventCards(),
                state.eventDeck());
    }

    /**
     * {@code skirmish.cardsOf(side)} with its card identities blanked — unless {@code faceUp},
     * which already made them public knowledge via the live event stream (mirrors {@code
     * EventRedactor}'s own matching gate, e.g. its {@code Event.StandardCardPlaced} case);
     * {@code standardFromDeck} is kept regardless.
     */
    private static Skirmish.CardPlacement blanked(Skirmish.CardPlacement placement) {
        if (placement.faceUp()) {
            return placement;
        }
        return new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), placement.standardFromDeck(), false);
    }

    /**
     * Own-side view of a placement: full visibility, except a deck-drawn standard stays hidden
     * from its own drawer too ({@code BTL-BG-080} is a blind draw) until {@code BTL-BG-150}'s
     * reveal — the {@code revealedIndex} skip in {@link #withoutHiddenBattleCards} already exempts
     * a fully-revealed skirmish from this entirely. {@code faceUp} overrides that blind draw for
     * every viewer including the drawer (mirrors {@code EventRedactor}'s own {@code
     * Event.CombatCardPlacedFromDeck} case, which carries no owner exception at all). {@code
     * reinforcement} needs no equivalent carve-out: {@code BTL-BG-080} never lets a reinforcement
     * accompany a deck-played standard, so it is always empty here regardless.
     */
    private static Skirmish.CardPlacement hideOwnDeckDrawnStandard(Skirmish.CardPlacement placement) {
        if (!placement.standardFromDeck() || placement.faceUp()) {
            return placement;
        }
        return new Skirmish.CardPlacement(Optional.empty(), placement.reinforcement(), true, placement.faceUp());
    }

    /**
     * The opaque replacement for a redacted hand ({@link #withoutHiddenCards}): every player other
     * than {@code viewer} mapped to his real hand size — {@code viewer}'s own hand is omitted, since
     * it's already visible in full via {@code state.players()}, the same "don't restate what's
     * already visible" precedent {@link #drawnEventCardCounts} sets for a viewer's own read Event
     * cards.
     */
    private static PMap<PlayerId, Integer> handSizes(GameState state, PlayerId viewer) {
        Map<PlayerId, Integer> sizes = new LinkedHashMap<>();
        for (Player player : state.players().values()) {
            if (!player.id().equals(viewer)) {
                sizes.put(player.id(), player.hand().size());
            }
        }
        return HashTreePMap.from(sizes);
    }

    /**
     * The opaque count replacement for a blanked face-down pile ({@link #withoutHiddenCards}): every
     * player, including the viewer's own, mapped to {@code pile}'s real size — unlike {@link
     * #handSizes}, the viewer's own entry is not omitted, since a face-down pile's remaining count
     * (unlike a hand held face-up before its owner) isn't otherwise visible to him via {@code
     * state.players()}.
     */
    private static PMap<PlayerId, Integer> pileSizes(
            GameState state, Function<Player, ? extends Collection<CardId>> pile) {
        Map<PlayerId, Integer> sizes = new LinkedHashMap<>();
        for (Player player : state.players().values()) {
            sizes.put(player.id(), pile.apply(player).size());
        }
        return HashTreePMap.from(sizes);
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
