package engine.state;

import engine.catalog.Faction;
import engine.catalog.ResourceType;
import java.io.Serializable;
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
        PMap<ResourceType, Integer> resourceTokens
) implements Serializable {
}
