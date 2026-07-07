package engine.catalog;

/**
 * The printed kind of an Event card ({@code REGR-BG-160}/{@code 170}, M5.5), distinguishing the
 * two named exceptions to the plain "resolve or discard" flow ({@code REGR-BG-140}) from an
 * ordinary card.
 */
public enum EventCardKind {
    /** An ordinary Event card: optional to execute, discarded after resolution unless kept. */
    NORMAL,
    /** "The End is Near" — a drawn copy must be played this step ({@code REGR-BG-160}). */
    END_IS_NEAR,
    /** "The End Draws Near" — resolving it moves it to the common play area, not the discard pile
     * ({@code REGR-BG-170}); two in the common play area end the game ({@code WIN-BG-070}). */
    END_DRAWS_NEAR
}
