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

    /**
     * {@code player} has read {@code card} the instant Step 8 opened ({@code
     * Event.EventCardsRevealedToOwner}, {@code RuleId.REGR_BG_140}'s "simultaneously and secretly
     * read") but has not yet resolved or discarded it — known to {@code player}, still secret from
     * every other viewer, the same asymmetric-visibility shape a face-down order never gets
     * ({@code PLAN-BG-060}) but a drawn Event card, uniquely, does. Every card still in this
     * location the moment {@code player}'s Step 8 turn concludes moves to {@link Discarded} via
     * {@code Event.EventCardsDiscardedUnexecuted}, so by the time Step 8 as a whole finishes, no
     * {@code Revealed} entries remain.
     */
    record Revealed(PlayerId player) implements EventCardLocation {
    }

    /**
     * Drawn mid-resolution of a recursive effect (Accelerated Progress: "draw the top card of the
     * Event deck and immediately execute it," {@code Event.EventCardDrawnForImmediateExecution}) —
     * known to {@code player} the instant it's drawn (he's the one drawing it), still secret from
     * every other viewer, the same asymmetric visibility {@link Revealed} gets. Deliberately a
     * distinct location rather than reusing {@link Revealed}: unlike an ordinary held card, this one
     * is never independently playable as an ordinary {@code Command.PlayEventCard} candidate — the
     * holder executes it ({@code Command.ResolveDrawnEventCard}) or passes it up ({@code
     * Command.DeclineEventCards}).
     */
    record DrawnForImmediateExecution(PlayerId player) implements EventCardLocation {
    }

    /** Chosen at the start of Desperate Alliance and not played yet; its player alone knows it ({@code SCEN-BW-410}). */
    record SetAside(PlayerId player) implements EventCardLocation {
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
