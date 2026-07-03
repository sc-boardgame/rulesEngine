package engine.state;

import java.io.Serializable;
import java.util.Objects;
import org.pcollections.PVector;

/**
 * A player's private Combat deck (CBT-BG-110): draw pile + hand + discard. Redacted per-player
 * by the view projector later. In {@code drawPile}, index 0 is the top of the pile (the next
 * card to draw).
 */
public record CombatDeck(
        PlayerId owner,
        PVector<CombatCardId> drawPile,
        PVector<CombatCardId> hand,
        PVector<CombatCardId> discard) implements Serializable {

    public CombatDeck {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(drawPile, "drawPile");
        Objects.requireNonNull(hand, "hand");
        Objects.requireNonNull(discard, "discard");
    }
}
