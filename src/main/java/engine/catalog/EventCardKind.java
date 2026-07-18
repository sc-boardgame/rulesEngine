package engine.catalog;

/**
 * The printed kind of an Event card ({@code REGR-BG-160}/{@code 170}, M5.5), distinguishing the
 * one named exception to the plain "resolve or discard" flow ({@code REGR-BG-140}) from an
 * ordinary card.
 *
 * <p>M6.10's real data (only one such printed card, "The End Draws Near") confirmed both
 * {@code REGR-BG-160}'s "must be played" and {@code REGR-BG-170}'s "goes to the common play area"
 * behaviors belong to the same card — a distinct {@code END_IS_NEAR} kind (M5.1's illustrative
 * stub, backed by its own placeholder card) never corresponded to any real component and is
 * retired.
 */
public enum EventCardKind {
    /** An ordinary Event card: optional to execute, discarded after resolution unless kept. */
    NORMAL,
    /** "The End Draws Near": a drawn copy must be played this step ({@code REGR-BG-160}), and
     * resolving it moves it to the common play area, not the discard pile ({@code REGR-BG-170});
     * two in the common play area end the game ({@code WIN-BG-070}). */
    END_DRAWS_NEAR
}
