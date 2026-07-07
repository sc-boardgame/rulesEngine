package engine.state;

import java.io.Serializable;

/**
 * Key for a Resource card, either tied to an area or a player's permanent resource (docs/architecture.md
 * §4 "Resource Card").
 */
public sealed interface ResourceCardId extends Serializable {

    /** A Resource card for one planet's area — the common case. */
    record AreaResourceCardId(PlanetId planet, int areaIndex) implements ResourceCardId {
    }

    /**
     * One of a player's two permanent resources ({@code CORE-BG-150}). Carries {@code owner}
     * directly, so it needs no catalog lookup for ownership and no {@code GameState} entry at
     * all — it only ever appears as a key in {@link WorkerPool#working()}.
     */
    record PermanentResourceId(PlayerId owner, int index) implements ResourceCardId {
    }
}
