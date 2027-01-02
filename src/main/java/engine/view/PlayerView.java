package engine.view;

import engine.catalog.Catalog;
import engine.catalog.EventCardDef;
import engine.catalog.Stage;
import engine.query.OrderSupplyQuery;
import engine.query.OrderUseQuery;
import engine.query.UndoQuery;
import engine.state.CardId;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingLeadershipChoice;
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
 * (docs/architecture.md §6). Not the steady-state event stream (see {@link EventRedactor}).
 *
 * <p>Visibility rules: {@code rng()} and {@code eventDeck()} order are blanked (never shipped to
 * client); drawn Event cards ({@code EXEC-BG-060}) hidden as opaque counts; other players' hands
 * ({@code REGR-BG-140}) hidden as counts; face-down Combat cards ({@code BTL-BG-070}) hidden from
 * non-players; draw-pile order hidden for all players via blanked {@code combatCardDrawPile}; all
 * public board state ({@code technologyDeck}, discard piles, units, bases, routes) shown verbatim.
 * See docs/architecture.md §6 for full visibility design rationale.
 *
 * <p>{@code eventDeckTopStage} is the one fact about the deck's order that is public: the printed
 * stage on the top card's back ({@code SET-BG-050} stacks the deck Stage I over II over III). It is
 * what tells a player the game has reached a new stage, so a Brood War player can see that the
 * Leadership choice for it is due at the next Regrouping Phase ({@code REGR-BW-107}), and whether
 * {@code WIN-BG-060}'s Stage III restriction is lifted. {@code null} once the deck is empty.
 *
 * <p>{@code unusedOrders}/{@code unusedSpecialOrders} are the order tokens left in {@code player}'s
 * own pile, per type ({@code PLAN-BG-015}). They are his alone: another player's would tell which
 * types lie face-down on the board ({@code PLAN-BG-060}).
 *
 * <p>{@code undoableMoves} is how many of {@code player}'s last moves {@code Command.Undo} still takes
 * back ({@code VAR-BG-150}). {@code state.undoPoints()} itself is always empty here: it is full state.
 *
 * <p>{@code endingOrderDrawsEventCard}: {@code player} has a Build or Mobilize order open that has done
 * nothing yet, so ending it now draws an Event card ({@code EXEC-BG-055}).
 */
public record PlayerView(
        PlayerId player,
        GameState state,
        PMap<PlanetId, PVector<RedactedOrder>> orderStacks,
        PMap<PlayerId, Integer> drawnEventCardCounts,
        PMap<PlayerId, Integer> handSizes,
        PMap<PlayerId, Integer> combatCardDrawPileSizes,
        PMap<PlayerId, Integer> technologyDeckSizes,
        int eventDeckSize,
        Stage eventDeckTopStage,
        PMap<OrderType, Integer> unusedOrders,
        PMap<OrderType, Integer> unusedSpecialOrders,
        int undoableMoves,
        boolean endingOrderDrawsEventCard
) {

    private static final Rng BLANKED_RNG = Rng.seeded(0);

    public static PlayerView of(GameState state, PlayerId player, Catalog catalog) {
        GameState working = withoutOrders(state);
        working = withoutHiddenEventCards(working, player);
        working = withoutHiddenCards(working, player);
        working = withoutHiddenBattleCards(working, player);
        working = withoutHiddenLeadershipChoices(working, player);
        working = withoutRngAndDeckOrder(working);
        return new PlayerView(
                player,
                working,
                redactedOrderStacks(state),
                drawnEventCardCounts(state, player),
                handSizes(state, player),
                pileSizes(state, Player::combatCardDrawPile),
                pileSizes(state, Player::technologyDeck),
                state.eventDeck().size(),
                eventDeckTopStage(state, catalog),
                OrderSupplyQuery.unusedByType(state, catalog, player, false),
                OrderSupplyQuery.unusedByType(state, catalog, player, true),
                UndoQuery.undoableMoves(state, player),
                OrderUseQuery.endingDrawsEventCard(state, player));
    }

    /**
     * {@code RuleId.REGR_BW_107}/{@code RuleId.WIN_BG_060}: the printed stage of the Event deck's top
     * card — public because it is printed on the card's back — or {@code null} for an empty deck.
     */
    static Stage eventDeckTopStage(GameState state, Catalog catalog) {
        if (state.eventDeck().isEmpty()) {
            return null;
        }
        EventCardDef top = catalog.eventCards().get(state.eventDeck().get(0));
        return top == null ? null : top.stage();
    }

    /**
     * Blanks {@code state.rng()} to a fixed placeholder, {@code state.eventDeck()} and {@code
     * state.undoPoints()} to empty — they must never reach a client verbatim (see class Javadoc).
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
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                TreePVector.empty(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), TreePVector.empty());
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
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    /**
     * {@code RuleId.EXEC_BG_060}/{@code RuleId.REGR_BG_140}: removes {@code DrawnUnread} entries
     * (hidden from all) and {@code Revealed}/{@code DrawnForImmediateExecution} entries not
     * belonging to {@code viewer}. Keeps public cards and {@code viewer}'s own {@code Revealed}/
     * {@code DrawnForImmediateExecution} cards — the latter gets the exact same asymmetric
     * visibility as the former (known to its owner, secret from everyone else) until the follow-up
     * {@code Command.ResolveDrawnEventCard} publicly executes it.
     */
    private static GameState withoutHiddenEventCards(GameState state, PlayerId viewer) {
        PMap<EventCardId, EventCard> visible = HashTreePMap.empty();
        for (Map.Entry<EventCardId, EventCard> entry : state.eventCards().entrySet()) {
            EventCardLocation location = entry.getValue().location();
            boolean hidden = location instanceof EventCardLocation.DrawnUnread
                    || (location instanceof EventCardLocation.Revealed revealed && !revealed.player().equals(viewer))
                    || (location instanceof EventCardLocation.SetAside aside && !aside.player().equals(viewer))
                    || (location instanceof EventCardLocation.DrawnForImmediateExecution pending
                            && !pending.player().equals(viewer));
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
                state.installations(),
                state.transports(),
                state.resourceCards(),
                visible,
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    /**
     * Hides hands from non-owners (opaque counts via {@link #handSizes}). Blanks all players'
     * {@code combatCardDrawPile} (draw-order secrecy via {@link #combatCardDrawPileSizes}) —
     * except {@code viewer}'s own pile while his own Combat-deck search is pending ({@code
     * HERO-BW-030}, BW10.8, The Norad II, Decision D11: "you fan your own deck" to pick a card,
     * unredacted for him alone, re-redacted the instant the search resolves).
     * Passes {@code technologyDeck} verbatim for all (enables correct client-side pricing);
     * {@code discardPile} and {@code playAreaTechnologies} shown for all (both public).
     */
    private static GameState withoutHiddenCards(GameState state, PlayerId viewer) {
        boolean viewerSearchPending = hasOpenCombatDeckSearch(state, viewer);
        PMap<PlayerId, Player> redacted = HashTreePMap.empty();
        for (Player player : state.players().values()) {
            boolean isViewer = player.id().equals(viewer);
            Player visible = new Player(
                    player.id(),
                    player.faction(),
                    player.conquestPoints(),
                    player.workerPool(),
                    player.buildingLevels(),
                    player.moduleCounts(),
                    isViewer && viewerSearchPending ? player.combatCardDrawPile() : TreePVector.empty(),
                    isViewer ? player.hand() : HashTreePSet.empty(),
                    player.discardPile(),
                    player.technologyDeck(),
                    player.playAreaTechnologies(),
                    player.eliminated(),
                    player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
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
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    /**
     * {@code HERO-BW-030} (BW10.8, The Norad II, Decision D11) {@code true} iff the flow stack's
     * top is a {@code Frame.RegroupingFrame} with {@code viewer} on its own {@code
     * pendingCombatDeckSearch} roster.
     */
    private static boolean hasOpenCombatDeckSearch(GameState state, PlayerId viewer) {
        PVector<Frame> stack = state.flow().stack();
        return !stack.isEmpty() && stack.get(0) instanceof Frame.RegroupingFrame frame
                && frame.pendingCombatDeckSearch().contains(viewer);
    }

    /**
     * {@code CBT-BG-120}/{@code BTL-BG-070}: if the flow stack's top is an open {@code
     * Frame.BattleFrame}, blanks standard/reinforcement card identities for the opponent
     * (owner sees own cards, opponent sees only face-down placeholders). {@code standardFromDeck}
     * is kept (deck source is observable). No-op outside battle.
     *
     * <p>Viewer's own side: uses {@link #hideOwnDeckDrawnStandard} to hide deck-drawn standards
     * until reveal ({@code BTL-BG-080} is a blind draw).
     *
     * <p>{@code RuleId.BTL_BG_150} (D5): a skirmish with {@code cardsRevealed} set is already
     * public to every viewer and is skipped (cards stay visible). Reads the stored flag directly
     * rather than inferring publicity from {@code awaitingTargetChoice} being non-empty — that
     * proxy under-revealed a skirmish that flipped face-up and then parked on some other Step-7
     * barrier (a cloak withdrawal, an ability pause), since "some barrier is open" and "cards are
     * already public" are independent facts once more than one barrier exists.
     */
    private static GameState withoutHiddenBattleCards(GameState state, PlayerId viewer) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BattleFrame battleFrame)) {
            return state;
        }
        PVector<Skirmish> redacted = TreePVector.empty();
        for (Skirmish skirmish : battleFrame.skirmishes()) {
            if (skirmish.cardsRevealed()) {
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
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    /**
     * {@code RuleId.LEAD_BW_020}: if the stack's top frame carries an open {@code
     * PendingLeadershipChoice}, blanks every {@code committed} entry but {@code viewer}'s own —
     * mirrors {@link #withoutHiddenBattleCards}'s "stored-but-redacted" treatment for a different
     * sealed-frame pair (docs/brood-war-plan.md §3 Decision D3).
     */
    private static GameState withoutHiddenLeadershipChoices(GameState state, PlayerId viewer) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty()) {
            return state;
        }
        Frame top = stack.get(0);
        Optional<PendingLeadershipChoice> pending = switch (top) {
            case Frame.SetupFrame f -> f.pendingLeadershipChoice();
            case Frame.RegroupingFrame f -> f.pendingLeadershipChoice();
            default -> Optional.empty();
        };
        if (pending.isEmpty()) {
            return state;
        }
        PendingLeadershipChoice choice = pending.get();
        PMap<PlayerId, LeadershipCardId> redactedCommitted = HashTreePMap.empty();
        for (Map.Entry<PlayerId, LeadershipCardId> entry : choice.committed().entrySet()) {
            if (entry.getKey().equals(viewer)) {
                redactedCommitted = redactedCommitted.plus(entry.getKey(), entry.getValue());
            }
        }
        PMap<PlayerId, LeadershipCardResolution> redactedResolutions = HashTreePMap.empty();
        for (Map.Entry<PlayerId, LeadershipCardResolution> entry : choice.resolutions().entrySet()) {
            if (entry.getKey().equals(viewer)) {
                redactedResolutions = redactedResolutions.plus(entry.getKey(), entry.getValue());
            }
        }
        PendingLeadershipChoice redactedChoice = new PendingLeadershipChoice(
                choice.stage(), redactedCommitted, choice.awaiting(), choice.deferred(), redactedResolutions);
        Frame redactedFrame = switch (top) {
            case Frame.SetupFrame f -> f.withPendingLeadershipChoice(Optional.of(redactedChoice));
            case Frame.RegroupingFrame f -> f.withPendingLeadershipChoice(Optional.of(redactedChoice));
            default -> top;
        };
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
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    /**
     * Card placement with identities blanked unless {@code faceUp} (already public via event
     * stream). {@code standardFromDeck} kept regardless.
     */
    private static Skirmish.CardPlacement blanked(Skirmish.CardPlacement placement) {
        if (placement.faceUp()) {
            return placement;
        }
        return new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), placement.standardFromDeck(), false);
    }

    /**
     * Own-side view: full visibility, except deck-drawn standards hidden until reveal
     * ({@code BTL-BG-080} is blind draw). {@code faceUp} overrides that blind draw.
     */
    private static Skirmish.CardPlacement hideOwnDeckDrawnStandard(Skirmish.CardPlacement placement) {
        if (!placement.standardFromDeck() || placement.faceUp()) {
            return placement;
        }
        return new Skirmish.CardPlacement(Optional.empty(), placement.reinforcement(), true, placement.faceUp());
    }

    /**
     * Hand sizes for all players except {@code viewer} (whose hand is already visible in full).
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
     * Pile sizes for all players (including {@code viewer}), since face-down pile counts are not
     * otherwise visible to the owner.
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
     * {@code RuleId.EXEC_BG_060} and {@code RuleId.REGR_BG_140}: counts of hidden Event cards
     * (unread or owned by others). {@code viewer}'s own revealed cards omitted (already visible).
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
                case EventCardLocation.SetAside aside -> {
                    if (!aside.player().equals(viewer)) {
                        counts.merge(aside.player(), 1, Integer::sum);
                    }
                }
                case EventCardLocation.DrawnForImmediateExecution pending -> {
                    if (!pending.player().equals(viewer)) {
                        counts.merge(pending.player(), 1, Integer::sum);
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
     * {@code PLAN-BG-080}: bottom-to-top order within each planet's stack.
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
