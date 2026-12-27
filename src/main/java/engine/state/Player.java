package engine.state;

import engine.catalog.Faction;
import engine.catalog.ResourceType;
import java.io.Serializable;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * Per-player state (docs/architecture.md §4 "Player"). {@code buildingLevels}/{@code moduleCounts}
 * are counts, not id-keyed maps (principle 3): a base-game Building or Module is never
 * individually targeted apart from its type, so there's nothing an id would buy beyond
 * bookkeeping the count already gives for free.
 *
 * <p>{@code faction}: a leader's faction is a fixed printed fact (Kerrigan is always Zerg), but
 * which leader each seat is playing is chosen at Setup time ({@code Command.ChooseFaction}), not
 * fixed catalog data — so it lives here, not on {@code engine.catalog.Catalog}. Every per-race
 * cost/limit lookup resolves a race via {@code player.faction().race()} directly off the acting
 * player instead of a separate catalog lookup keyed by {@code PlayerId}.
 *
 * <p>{@code eliminated} ({@code RuleId.WIN_BG_090}): set once and never cleared, the instant
 * {@code player} has no bases and no units left anywhere on the board — {@code
 * engine.query.WinQuery#isEliminated} judges the fact, {@code Decider.resolveElimination} folds
 * {@code Event.PlayerEliminated} the moment it becomes true, {@code Applier} only ever installs it
 * here.
 *
 * <p>{@code resourceTokens} ({@code RuleId.RES_BW_105}, Brood War): how many mineral/gas resource
 * tokens {@code id} currently holds, discardable at payment time to shave one resource of the
 * matching type off any cost ({@code engine.command.Payment#tokens}). Trailing rather than
 * grouped next to {@code workerPool} purely to keep this record's very large existing call-site
 * count a mechanical append rather than a positional insert; empty for every base-game player,
 * since nothing in the base game ever grants one.
 *
 * <p>{@code chosenLeadershipCards}/{@code leadershipCardsInPlayArea} ({@code LEAD-BW-010},
 * BW3): every Leadership card {@code id} has ever chosen, across every stage reached so far
 * (backs {@code LEAD-BW-030}'s "already chosen for this stage" skip and {@code WIN-BW-045}'s
 * Special Victory gate), and the subset of those that stay in play for the rest of the game
 * ({@code LEAD-BW-050}: an explicit "place in your play area" card, or one carrying the Special
 * Victory or Hero trait — {@code engine.catalog.LeadershipCardDef#keepInPlayArea}). Both empty
 * for every base-game player and for a Brood War player who hasn't reached a Choose Leadership
 * Cards step yet.
 *
 * <p>{@code specialOrderPool} ({@code RuleId.SPO_BW_035}, Brood War, the Special Order Pool): a
 * per-{@code OrderType} count of {@code id}'s own gold order tokens currently sitting in his pool
 * rather than his unused supply — a token there is exactly as unavailable for re-placement as one
 * still on the stack ({@code PlanningDecider.placementLegality}'s per-type supply check adds this
 * count in under Brood War), and its total size gates {@code EXEC-BW-055}'s own "execute or
 * Event-card" choice ({@code engine.query.SpecialOrderQuery#poolSize}/{@code #poolCapacity}). A
 * count, not an id-keyed set, mirroring {@code moduleCounts}' own "physical pieces of the same
 * type are fungible" convention — {@code SPO-BW-035}'s own text never distinguishes *which*
 * special order sits in the pool, only how many. Cleared to empty every Regrouping Step 4
 * ({@code RuleId.REGR_BW_105}); empty for every base-game player and for a Brood War player who
 * hasn't yet executed a special order off a non-strategic-area planet.
 *
 * <p>{@code armedLeadershipCards} ({@code LEAD-BW-050}, BW11): the one-time Stage III Leadership
 * cards {@code id} has resolved whose printed effect lands in a <em>later</em> phase rather than
 * immediately — "during the next Planning Phase" (Subtle Influence) or "during the next Action
 * Phase" (Deathblow) — keyed by card, each carrying the window it waits for and any target the card
 * chose ({@link ArmedLeadershipEffect}). {@code Flow.round} never advances, so the window cannot be
 * a round number: an entry is armed by {@code Event.LeadershipCardArmed} the instant its card
 * resolves, read live while its window's phase is open, and removed by {@code
 * Event.ArmedLeadershipCardsExpired} the instant that phase ends. Empty for every base-game player
 * and for every Brood War player holding no such card.
 *
 * <p>{@code lostComponents}: physical pieces {@code id} no longer has available for the rest of the
 * game under an optional rule — see {@link LostComponents}.
 */
public record Player(
        PlayerId id,
        Faction faction,
        int conquestPoints,
        WorkerPool workerPool,
        PMap<BuildingType, Integer> buildingLevels,
        PMap<ModuleType, Integer> moduleCounts,
        PVector<CardId> combatCardDrawPile,
        PSet<CardId> hand,
        PSet<CardId> discardPile,
        PSet<CardId> technologyDeck,
        PSet<CardId> playAreaTechnologies,
        boolean eliminated,
        PMap<ResourceType, Integer> resourceTokens,
        PSet<LeadershipCardId> chosenLeadershipCards,
        PSet<LeadershipCardId> leadershipCardsInPlayArea,
        PMap<OrderType, Integer> specialOrderPool,
        PMap<LeadershipCardId, ArmedLeadershipEffect> armedLeadershipCards,
        LostComponents lostComponents
) implements Serializable {

    /** {@code lostComponents} starts empty — the pre-BW12 17-arg shape. */
    public Player(
            PlayerId id, Faction faction, int conquestPoints, WorkerPool workerPool,
            PMap<BuildingType, Integer> buildingLevels, PMap<ModuleType, Integer> moduleCounts,
            PVector<CardId> combatCardDrawPile, PSet<CardId> hand, PSet<CardId> discardPile,
            PSet<CardId> technologyDeck, PSet<CardId> playAreaTechnologies, boolean eliminated,
            PMap<ResourceType, Integer> resourceTokens, PSet<LeadershipCardId> chosenLeadershipCards,
            PSet<LeadershipCardId> leadershipCardsInPlayArea, PMap<OrderType, Integer> specialOrderPool,
            PMap<LeadershipCardId, ArmedLeadershipEffect> armedLeadershipCards) {
        this(id, faction, conquestPoints, workerPool, buildingLevels, moduleCounts, combatCardDrawPile, hand,
                discardPile, technologyDeck, playAreaTechnologies, eliminated, resourceTokens, chosenLeadershipCards,
                leadershipCardsInPlayArea, specialOrderPool, armedLeadershipCards, LostComponents.NONE);
    }

    /** {@code armedLeadershipCards} starts empty — the pre-BW11 16-arg shape. */
    public Player(
            PlayerId id, Faction faction, int conquestPoints, WorkerPool workerPool,
            PMap<BuildingType, Integer> buildingLevels, PMap<ModuleType, Integer> moduleCounts,
            PVector<CardId> combatCardDrawPile, PSet<CardId> hand, PSet<CardId> discardPile,
            PSet<CardId> technologyDeck, PSet<CardId> playAreaTechnologies, boolean eliminated,
            PMap<ResourceType, Integer> resourceTokens, PSet<LeadershipCardId> chosenLeadershipCards,
            PSet<LeadershipCardId> leadershipCardsInPlayArea, PMap<OrderType, Integer> specialOrderPool) {
        this(id, faction, conquestPoints, workerPool, buildingLevels, moduleCounts, combatCardDrawPile, hand,
                discardPile, technologyDeck, playAreaTechnologies, eliminated, resourceTokens, chosenLeadershipCards,
                leadershipCardsInPlayArea, specialOrderPool, HashTreePMap.empty());
    }

    /** {@code this} with {@code armedLeadershipCards} replaced — every other field carried over verbatim. */
    public Player withArmedLeadershipCards(PMap<LeadershipCardId, ArmedLeadershipEffect> armed) {
        return new Player(id, faction, conquestPoints, workerPool, buildingLevels, moduleCounts, combatCardDrawPile,
                hand, discardPile, technologyDeck, playAreaTechnologies, eliminated, resourceTokens,
                chosenLeadershipCards, leadershipCardsInPlayArea, specialOrderPool, armed, lostComponents);
    }

    /** {@code this} with {@code lostComponents} replaced — every other field carried over verbatim. */
    public Player withLostComponents(LostComponents lost) {
        return new Player(id, faction, conquestPoints, workerPool, buildingLevels, moduleCounts, combatCardDrawPile,
                hand, discardPile, technologyDeck, playAreaTechnologies, eliminated, resourceTokens,
                chosenLeadershipCards, leadershipCardsInPlayArea, specialOrderPool, armedLeadershipCards, lost);
    }
}
