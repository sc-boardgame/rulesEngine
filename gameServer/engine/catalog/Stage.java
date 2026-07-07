package engine.catalog;

/**
 * The printed Event-card stage (I/II/III). {@code WIN-BG-060}'s Special Victory restriction
 * (M5.4) gates on whether the Event deck's top card is Stage III; {@code GameState.eventDeck}
 * names cards by id, so the stage itself is a catalog lookup via {@link EventCardDef}.
 */
public enum Stage {
    I, II, III
}
