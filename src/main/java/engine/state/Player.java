package engine.state;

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
 * <p>No {@code faction} field: a leader's faction is a fixed printed fact (Kerrigan is always
 * Zerg), so it belongs in the catalog once a leader/faction catalog lands (M6), not here
 * (principle 1).
 */
public record Player(
        PlayerId id,
        int conquestPoints,
        WorkerPool workerPool,
        PMap<BuildingType, Integer> buildingLevels,
        PMap<ModuleType, Integer> moduleCounts,
        PVector<CardId> combatCardDrawPile,
        PSet<CardId> hand,
        PSet<CardId> discardPile,
        PSet<CardId> technologyDeck,
        PSet<CardId> playAreaTechnologies
) implements Serializable {
}
