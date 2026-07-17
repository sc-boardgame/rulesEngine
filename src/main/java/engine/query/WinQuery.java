package engine.query;

import engine.catalog.Catalog;
import engine.catalog.EventCardDef;
import engine.catalog.ResourceCardDef;
import engine.catalog.Stage;
import engine.state.Base;
import engine.state.EventCardId;
import engine.state.GameState;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.WorkerPool;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/**
 * Pure reads over {@link GameState} for {@code WIN-BG-*}'s Normal Victory threshold/tiebreaker
 * chain (M5.4) — mirrors {@link RegroupingQuery}'s house style. Refusal stays {@code Decider}'s
 * job; this class only ever answers "what is the fact" or "who wins," never produces events.
 */
public final class WinQuery {

    private static final PlayerId ALDARIS = new PlayerId("aldaris");

    private WinQuery() {
    }

    /**
     * {@code RuleId.WIN_BG_090}: {@code player} has no bases and no units left anywhere on the
     * board — checked continuously ({@code Decider.resolveElimination}), not just during
     * Regrouping Step 1, since M4.6's voluntary destruction commands (and Regrouping's own Step 1
     * cascade) can each zero a player out on their own.
     */
    public static boolean isEliminated(GameState state, PlayerId player) {
        boolean hasBase = state.bases().keySet().stream().anyMatch(id -> id.owner().equals(player));
        if (hasBase) {
            return false;
        }
        return state.units().values().stream().noneMatch(unit -> unit.controller().equals(player));
    }

    /**
     * {@code RuleId.WIN_BG_080}: whenever a roster of at least two players has had all but one
     * eliminated, that lone survivor wins — checked by {@code Decider.resolveElimination}
     * immediately after folding every {@code Event.PlayerEliminated} a command's own events
     * produced, reading {@code Player.eliminated} directly rather than re-evaluating {@link
     * #isEliminated} a second time. The roster-size guard is load-bearing, not redundant: "all
     * players but one eliminated" presupposes at least two players to begin with — a single-player
     * fixture (common in tests exercising some other rule entirely) has exactly one non-eliminated
     * player trivially, with nobody ever actually eliminated, and must never read as an Elimination
     * Victory.
     */
    public static Optional<PlayerId> eliminationVictoryWinner(GameState state) {
        if (state.players().size() < 2) {
            return Optional.empty();
        }
        List<PlayerId> remaining = state.players().values().stream()
                .filter(player -> !player.eliminated())
                .map(Player::id)
                .toList();
        return remaining.size() == 1 ? Optional.of(remaining.get(0)) : Optional.empty();
    }

    /**
     * {@code RuleId.WIN_BG_110}: whether Aldaris is in this game — a bare {@link PlayerId} lookup,
     * since a leader's name already is the seat identity (docs/plans/m5-regrouping-plan.md
     * Finding 5), not a catalog/faction fact requiring a lookup elsewhere. Also the fact
     * WIN-BG-120's End-game Victory override will need once that lands (M5.5) — not cited as that
     * rule yet, since nothing in this milestone actually reads it for that purpose.
     */
    public static boolean isAldarisInPlay(GameState state) {
        return state.players().containsKey(ALDARIS);
    }

    /**
     * {@code RuleId.WIN_BG_020}/{@code RuleId.WIN_BG_110}: the accumulated {@code
     * Player.conquestPoints} total {@code player} needs to trigger Normal Victory — 15, or 20 for
     * every player other than Aldaris while Aldaris is in play (Aldaris himself always needs 15).
     */
    public static int normalVictoryThreshold(GameState state, PlayerId player) {
        return isAldarisInPlay(state) && !player.equals(ALDARIS) ? 20 : 15;
    }

    /**
     * {@code RuleId.WIN_BG_030}'s first tiebreaker: the total individual gas/mineral resources
     * {@code player} currently controls — {@code ResourceCardDef.capacity()} summed over every
     * area Resource card he owns, plus both of his always-available permanent resources ({@code
     * RuleId.CORE_BG_150} treats them as Resource cards too). Not a count of workers currently
     * mining: by the time {@code RuleId.WIN_BG_020} checks this (Step 6), Step 4 has already
     * retrieved every working worker back to the pool ({@code RuleId.REGR_BG_100}), so a card's
     * printed capacity — not any transient worker placement — is the only meaningful "how many
     * resources does this player have" quantity left to compare.
     */
    public static int totalResources(GameState state, Catalog catalog, PlayerId player) {
        int total = 0;
        for (ResourceCard card : state.resourceCards().values()) {
            if (card.owner().equals(Optional.of(player))) {
                ResourceCardDef def = catalog.resourceCards().get(card.id());
                total += def.capacity();
            }
        }
        for (ResourceCardDef permanent : catalog.permanentResources()) {
            total += permanent.capacity();
        }
        return total;
    }

    /** {@code RuleId.WIN_BG_030}'s third tiebreaker: the count of bases {@code player} has in play. */
    public static int basesInPlay(GameState state, PlayerId player) {
        int count = 0;
        for (Base base : state.bases().values()) {
            if (base.id().owner().equals(player)) {
                count++;
            }
        }
        return count;
    }

    /**
     * {@code RuleId.WIN_BG_030}'s fourth tiebreaker: every worker {@code player} currently has,
     * regardless of {@code WorkerPool} status (available, unavailable, or working a Resource
     * card) — "workers in the Worker Pool" counts the player's whole worker supply, not just the
     * idle ones.
     */
    public static int workersInPool(GameState state, PlayerId player) {
        WorkerPool pool = state.players().get(player).workerPool();
        int total = pool.available() + pool.unavailable();
        for (int working : pool.working().values()) {
            total += working;
        }
        return total;
    }

    /**
     * {@code RuleId.WIN_BG_030}: Normal Victory's full tiebreaker chain, applied over every
     * non-eliminated player in the game ({@code RuleId.WIN_BG_100}: an eliminated player may not
     * qualify for any victory condition) — most conquest points, then most total resources, then
     * most areas controlled, then most bases in play, then most workers in the Worker Pool,
     * sharing the victory if still tied after all four.
     */
    public static PSet<PlayerId> resolveNormalVictoryWinners(GameState state, Catalog catalog) {
        List<PlayerId> candidates = state.players().values().stream()
                .filter(player -> !player.eliminated())
                .map(Player::id)
                .collect(Collectors.toCollection(ArrayList::new));
        candidates = narrowToMax(candidates, player -> state.players().get(player).conquestPoints());
        if (candidates.size() > 1) {
            candidates = narrowToMax(candidates, player -> totalResources(state, catalog, player));
        }
        if (candidates.size() > 1) {
            candidates = narrowToMax(candidates, player -> RegroupingQuery.controlledAreaCount(state, catalog, player));
        }
        if (candidates.size() > 1) {
            candidates = narrowToMax(candidates, player -> basesInPlay(state, player));
        }
        if (candidates.size() > 1) {
            candidates = narrowToMax(candidates, player -> workersInPool(state, player));
        }
        return HashTreePSet.from(candidates);
    }

    private static List<PlayerId> narrowToMax(List<PlayerId> candidates, ToIntFunction<PlayerId> metric) {
        int max = candidates.stream().mapToInt(metric).max().orElse(0);
        List<PlayerId> narrowed = new ArrayList<>();
        for (PlayerId candidate : candidates) {
            if (metric.applyAsInt(candidate) == max) {
                narrowed.add(candidate);
            }
        }
        return narrowed;
    }

    /**
     * {@code RuleId.WIN_BG_060}: whether the Event deck's top card is a Stage III card — the real,
     * tested gate for Special Victory's Stage III restriction, even though {@code
     * RuleId.WIN_BG_040} itself has no catalog-modeled objective to gate yet
     * (docs/plans/m5-regrouping-plan.md's confirmed scope boundary). Ready for whenever Special
     * Victory lands; not called from {@code RegroupingDecider}'s Step 7 today, since there is
     * nothing yet for it to gate.
     */
    public static boolean isTopEventCardStageIII(GameState state, Catalog catalog) {
        if (state.eventDeck().isEmpty()) {
            return false;
        }
        EventCardId top = state.eventDeck().get(0);
        EventCardDef def = catalog.eventCards().get(top);
        return def != null && def.stage() == Stage.III;
    }

    /**
     * {@code RuleId.WIN_BG_070}/{@code RuleId.WIN_BG_120}: End-game Victory's winner(s) — Aldaris
     * alone, if Aldaris is in play, regardless of conquest points ({@code RuleId.WIN_BG_120}'s
     * override); otherwise {@link #resolveNormalVictoryWinners}'s same {@code RuleId.WIN_BG_030}
     * tiebreaker chain, per {@code RuleId.WIN_BG_070}'s "Normal Victory tiebreakers apply".
     */
    public static PSet<PlayerId> resolveEndGameVictoryWinners(GameState state, Catalog catalog) {
        if (isAldarisInPlay(state)) {
            return HashTreePSet.singleton(ALDARIS);
        }
        return resolveNormalVictoryWinners(state, catalog);
    }
}
