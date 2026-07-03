package engine.state;

import java.io.Serializable;
import java.util.Objects;
import org.pcollections.PVector;

/**
 * The single assembled Event deck, never reshuffled (SET-BG-070). Index 0 is the top of the
 * deck (the next card to draw).
 */
public record EventDeck(PVector<EventCardId> cards) implements Serializable {

    public EventDeck {
        Objects.requireNonNull(cards, "cards");
    }
}
