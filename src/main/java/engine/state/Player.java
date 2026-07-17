package engine.state;

import engine.catalog.Faction;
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
 * <p>{@code faction} (M6.1): a leader's faction is a fixed printed fact (Kerrigan is always
 * Zerg), but which leader each seat is playing is chosen at Setup time (M6.3's
 * {@code Command.ChooseFaction}), not fixed catalog data — so it lives here, not on
 * {@code engine.catalog.Catalog}. Retires {@code Catalog.leaders()}'s M4.5–M6 stand-in role;
 * every per-race cost/limit lookup now resolves a race via {@code player.faction().race()}
 * directly off the acting player instead of a separate catalog lookup keyed by {@code PlayerId}.
 *
 * <p>{@code eliminated} ({@code RuleId.WIN_BG_090}, M5.7): set once and never cleared, the instant
 * {@code player} has no bases and no units left anywhere on the board — {@code
 * engine.query.WinQuery#isEliminated} judges the fact, {@code Decider.resolveElimination} folds
 * {@code Event.PlayerEliminated} the moment it becomes true, {@code Applier} only ever installs it
 * here.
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
        boolean eliminated
) implements Serializable {
}
