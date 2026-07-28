package engine.catalog;

/**
 * The printed kind of an Event card ({@code REGR-BG-160}/{@code 170}), distinguishing the one
 * named exception to the plain "resolve or discard" flow ({@code REGR-BG-140}) from an ordinary
 * card. Only one printed card, "The End Draws Near", is the exception — both {@code
 * REGR-BG-160}'s "must be played" and {@code REGR-BG-170}'s "goes to the common play area"
 * behaviors belong to that same card.
 */
public enum EventCardKind {
    /** An ordinary Event card: optional to execute, discarded after resolution unless kept. */
    NORMAL,
    /** "The End Draws Near": a drawn copy must be played this step ({@code REGR-BG-160}), and
     * resolving it moves it to the common play area, not the discard pile ({@code REGR-BG-170});
     * two in the common play area end the game ({@code WIN-BG-070}). */
    END_DRAWS_NEAR
}
