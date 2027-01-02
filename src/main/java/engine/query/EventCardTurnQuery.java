package engine.query;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.EventCardDef;
import engine.catalog.EventCardEffect;
import engine.catalog.EventCardKind;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.pcollections.TreePVector;

/**
 * Pure reads over {@link GameState} for Regrouping Step 8's turn cycle ({@code RuleId.REGR_BG_140}
 * …{@code RuleId.REGR_BG_170}). Whose turn it is in Step 8 is always recomputable from {@code
 * state.eventCards()} alone (whoever, in {@code RoundQuery.seatingOrder} order, still holds at
 * least one {@code EventCardLocation.Revealed} card), so {@code Frame.RegroupingFrame} needs no
 * extra field to track it — the same "derive, don't materialize" shape as {@code
 * ExecutionTurnQuery}.
 */
public final class EventCardTurnQuery {

    private EventCardTurnQuery() {
    }

    /**
     * Whoever, in seating order from {@code Flow.firstPlayer}, currently holds at least one
     * {@code EventCardLocation.Revealed} card or owes a {@link #pendingRecursiveResolution} —
     * empty once every player's Step 8 turn has concluded (nobody holds a {@code Revealed} card,
     * or a pending draw, anywhere). A pending resolution keeps its owner on the clock even though
     * the drawn card itself sits at {@code DrawnForImmediateExecution}, not {@code Revealed} —
     * turns are strictly sequential, so a pending draw can only ever belong to whoever was already
     * the current player.
     */
    public static Optional<PlayerId> currentPlayer(GameState state) {
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            if (!heldRevealedCards(state, player).isEmpty() || pendingRecursiveResolution(state, player).isPresent()) {
                return Optional.of(player);
            }
        }
        return Optional.empty();
    }

    /**
     * (Accelerated Progress) The one card currently sitting at {@code EventCardLocation
     * .DrawnForImmediateExecution(player)}, if any — drawn mid-resolution of a recursive effect and
     * awaiting exactly {@code Command.ResolveDrawnEventCard}. At most one at a time: the only
     * producer, {@code EventCardDecider.resolveDrawsAndExecutesTopEventCard}, is itself gated on
     * {@code Command.PlayEventCard}/{@code ResolveDrawnEventCard}'s own precondition refusing a new
     * card while one is already pending.
     */
    public static Optional<EventCardId> pendingRecursiveResolution(GameState state, PlayerId player) {
        return state.eventCards().values().stream()
                .filter(card -> card.location() instanceof EventCardLocation.DrawnForImmediateExecution pending
                        && pending.player().equals(player))
                .map(EventCard::id)
                .findFirst();
    }

    /** Every {@code EventCardId} currently {@code Revealed(player)}, in deterministic id order. */
    public static List<EventCardId> heldRevealedCards(GameState state, PlayerId player) {
        return state.eventCards().values().stream()
                .filter(card -> card.location() instanceof EventCardLocation.Revealed revealed
                        && revealed.player().equals(player))
                .map(EventCard::id)
                .sorted(Comparator.comparingInt(EventCardId::index))
                .toList();
    }

    /**
     * Every {@code EventCardId} currently {@code InPlayArea(player)}, in deterministic id
     * order — the pool {@code Command.UseEventCardStartOfBattleAbility}/{@code
     * UseRetreatEventCard} draw from.
     */
    public static List<EventCardId> heldInPlayAreaCards(GameState state, PlayerId player) {
        return state.eventCards().values().stream()
                .filter(card -> card.location() instanceof EventCardLocation.InPlayArea inPlayArea
                        && inPlayArea.player().equals(player))
                .map(EventCard::id)
                .sorted(Comparator.comparingInt(EventCardId::index))
                .toList();
    }

    /**
     * {@code RuleId.REGR_BG_160}: the subset of {@link #heldRevealedCards} that are "The End
     * Draws Near" cards — {@code player} must resolve every one of these this Step 8 turn, in the
     * same command, before any other card of his may be discarded.
     */
    public static List<EventCardId> mandatoryCards(GameState state, Catalog catalog, PlayerId player) {
        return heldRevealedCards(state, player).stream()
                .filter(id -> catalog.eventCards().get(id).kind() == EventCardKind.END_DRAWS_NEAR)
                .toList();
    }

    /**
     * {@code RuleId.WIN_BG_070}: how many resolved "The End Draws Near" cards currently sit in the
     * common play area, across every player.
     */
    public static int commonPlayAreaCount(GameState state) {
        int count = 0;
        for (EventCard card : state.eventCards().values()) {
            if (card.location() instanceof EventCardLocation.InCommonPlayArea) {
                count++;
            }
        }
        return count;
    }

    /**
     * {@code RuleId.REGR_BG_140}: the location {@code card} moves to once executed — {@code
     * InCommonPlayArea} for a resolved "The End Draws Near" card ({@code RuleId.REGR_BG_170},
     * overriding its own {@code keepInPlayArea} either way), otherwise {@code InPlayArea(player)}
     * or {@code Discarded} per {@link EventCardDef#keepInPlayArea} ({@code RuleId.REGR_BG_150}).
     */
    public static EventCardLocation resultLocationForExecution(EventCardDef def, PlayerId player) {
        if (def.kind() == EventCardKind.END_DRAWS_NEAR) {
            return new EventCardLocation.InCommonPlayArea();
        }
        return def.keepInPlayArea() ? new EventCardLocation.InPlayArea(player) : new EventCardLocation.Discarded();
    }

    /**
     * {@code player}'s currently active Strategy card, if any — the one {@code
     * EventCardDef.strategy()} card sitting {@code InPlayArea(player)}. {@code RuleId.REGR_BG_145}
     * guarantees at most one such card is ever active at once (a second execution discards the
     * first the instant it's executed, see {@code EventCardDecider.decidePlayEventCard}), so this
     * never needs to choose among several.
     */
    public static Optional<EventCardId> activeStrategyCard(GameState state, Catalog catalog, PlayerId player) {
        return heldInPlayAreaCards(state, player).stream()
                .filter(id -> catalog.eventCards().get(id).strategy())
                .findFirst();
    }

    /**
     * The first of {@code player}'s own {@link #heldInPlayAreaCards}, in deterministic id
     * order, whose {@link EventCardDef#effects} contains an instance of {@code effectType} — the
     * broader, non-Strategy-scoped sibling of {@link #activeStrategyCard} that Preemptive Action/
     * Unexpected Action/Double Time's own single-card grants read: unlike a Strategy card, more than
     * one in-play-area card could in principle carry the same effect type (two Double Time copies
     * both discarded across different rounds are each legal on their own), but every printed design
     * this backs is a single physical copy, so "the first" is never actually a real choice among
     * several live at once.
     */
    public static Optional<EventCardId> heldInPlayAreaCardWithEffect(
            GameState state, Catalog catalog, PlayerId player, Class<? extends EventCardEffect> effectType) {
        return heldInPlayAreaCards(state, player).stream()
                .filter(id -> catalog.eventCards().get(id).effects().stream().anyMatch(effectType::isInstance))
                .findFirst();
    }

    /** {@link #activeStrategyCard}'s own {@link EventCardEffect} list, or empty if none is active. */
    public static List<EventCardEffect> activeStrategyEffects(GameState state, Catalog catalog, PlayerId player) {
        return activeStrategyCard(state, catalog, player)
                .map(id -> catalog.eventCards().get(id).effects())
                .orElse(TreePVector.empty());
    }

    /**
     * (Aggressive Strategy) {@code RuleId.REGR_BG_180}'s printed hand limit ({@code
     * Catalog.combatCardHandLimit}, keyed by {@code Player.faction().race()}) plus every active
     * {@code EventCardEffect.IncreasesCombatCardHandLimit} bonus {@code player} currently holds,
     * plus every active {@code Ability.IncreasesCombatCardHandLimit} grant among his own {@code
     * Player.playAreaTechnologies} (F12 — Gamete Meiosis/Improved Reactors/Khaydarin Core), summed
     * the same way the Strategy-card bonus already is.
     */
    public static int combatCardHandLimit(GameState state, Catalog catalog, PlayerId player) {
        Player p = state.players().get(player);
        int base = FactionSheetQuery.of(catalog, p.faction(), state.ruleset().broodWar()).combatCardHandLimit();
        int strategyBonus = activeStrategyEffects(state, catalog, player).stream()
                .filter(effect -> effect instanceof EventCardEffect.IncreasesCombatCardHandLimit)
                .mapToInt(effect -> ((EventCardEffect.IncreasesCombatCardHandLimit) effect).amount())
                .sum();
        int technologyBonus = BattleQuery.playAreaAbilitiesFor(state, catalog, player).stream()
                .filter(ability -> ability instanceof Ability.IncreasesCombatCardHandLimit)
                .mapToInt(ability -> ((Ability.IncreasesCombatCardHandLimit) ability).amount())
                .sum();
        return base + strategyBonus + technologyBonus;
    }

    /**
     * (Versatile Strategy) {@code RuleId.REGR_BG_140}'s printed "may execute one" cap (1)
     * plus every active {@code EventCardEffect.IncreasesEventCardsExecutedPerRegroupingPhase}
     * bonus {@code player} currently holds. Just the one left while {@link #mayExecuteOneMore}.
     */
    public static int eventCardExecutionLimit(GameState state, Catalog catalog, PlayerId player) {
        if (mayExecuteOneMore(state, player)) {
            return 1;
        }
        int bonus = activeStrategyEffects(state, catalog, player).stream()
                .filter(effect -> effect instanceof EventCardEffect.IncreasesEventCardsExecutedPerRegroupingPhase)
                .mapToInt(effect -> ((EventCardEffect.IncreasesEventCardsExecutedPerRegroupingPhase) effect).amount())
                .sum();
        return 1 + bonus;
    }

    /**
     * {@code RuleId.REGR_BG_140}: whether {@code player} stole a Versatile Strategy with Informant
     * this Step 8 and hasn't used the second execution it gives him yet.
     */
    public static boolean mayExecuteOneMore(GameState state, PlayerId player) {
        return state.flow().stack().stream().anyMatch(frame -> frame instanceof Frame.RegroupingFrame regrouping
                && regrouping.extraEventCardExecution().equals(Optional.of(player)));
    }

    /**
     * (Aggressive/Defensive Strategy) The bonus Combat cards {@code player} draws at Step 3
     * ({@code RuleId.BTL_BG_040}) from his own active Strategy card when he is {@code
     * startingBattle} (the attacker, Aggressive Strategy's own "each time you start a battle") or
     * not (the defender, Defensive Strategy's own "whenever an opponent starts a battle against
     * you").
     */
    public static int bonusCombatCardDraw(GameState state, Catalog catalog, PlayerId player, boolean startingBattle) {
        return activeStrategyEffects(state, catalog, player).stream()
                .mapToInt(effect -> {
                    if (startingBattle && effect instanceof EventCardEffect.GrantsBonusCombatCardDrawWhenStartingBattle bonus) {
                        return bonus.amount();
                    }
                    if (!startingBattle && effect instanceof EventCardEffect.GrantsBonusCombatCardDrawWhenBattledAgainst bonus) {
                        return bonus.amount();
                    }
                    return 0;
                })
                .sum();
    }
}
