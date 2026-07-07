package engine.state;

import java.io.Serializable;

/**
 * An Event card not currently in {@code GameState.eventDeck()} (docs/architecture.md §4 "Event
 * Card").
 */
public record EventCard(EventCardId id, EventCardLocation location) implements Serializable {
}
