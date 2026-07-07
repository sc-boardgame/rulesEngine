package engine.state;

import java.io.Serializable;

/**
 * Where an Event card currently is, for every card not sitting in {@code GameState.eventDeck()}
 * (docs/architecture.md §4 "Event Card"). Needs top-level treatment (unlike Combat/Technology cards)
 * because two locations belong to no player.
 */
public sealed interface EventCardLocation extends Serializable {

    /**
     * Drawn ({@code EXEC-BG-060}/{@code RCH-BG-030}) and held face-down in front of
     * {@code player} — secret from everyone, including {@code player} himself, until
     * Regrouping's Play Event Cards step ({@code REGR-BG-140}).
     */
    record DrawnUnread(PlayerId player) implements EventCardLocation {
    }

    /** Resolved and kept per the card's own text instead of being discarded ({@code REGR-BG-150}). */
    record InPlayArea(PlayerId player) implements EventCardLocation {
    }

    /** A resolved "The End Draws Near" card, ownerless by rule ({@code REGR-BG-170}). */
    record InCommonPlayArea() implements EventCardLocation {
    }

    /** Read but not executed, or executed with no keep-in-play-area instruction ({@code REGR-BG-140}). */
    record Discarded() implements EventCardLocation {
    }
}
