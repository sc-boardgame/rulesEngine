package engine.catalog;

import java.io.Serializable;

/**
 * What happens to a purchased Technology card (docs/architecture.md §4 "Card"; {@code RCH-BG-060}).
 * Printed, catalog-bound fact — a purchase handler branches on it directly, but nothing about
 * the branching itself lives here.
 */
public sealed interface TechnologyOutcome extends Serializable {

    /** Defaults: the card is shuffled into the purchaser's Combat deck ({@code RCH-BG-070}). */
    record JoinsCombatDeck() implements TechnologyOutcome {
    }

    /** The technology instructs otherwise: the card sits face-up in the player's play area instead. */
    record PermanentPlayAreaEffect() implements TechnologyOutcome {
    }
}
