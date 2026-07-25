package engine.state;

/**
 * {@code RCH-BG-060}: where a purchased technology's gained cards go, decided by the {@code
 * engine.catalog.TechnologyOutcome} they share — {@code decide} classifies this once (via {@code
 * engine.reduce.decider.ResearchDecider}) and carries it on {@code Event.TechnologyPurchased} so
 * {@code Applier} only ever installs the split, never re-deriving it.
 */
public enum TechnologyDestination {
    /** {@code TechnologyOutcome.JoinsCombatDeckAsStandard}/{@code AsReinforcement}: {@code RCH-BG-070} reshuffles the whole Combat deck. */
    COMBAT_DECK,
    /** {@code TechnologyOutcome.PermanentPlayAreaEffect}: no reshuffle. */
    PLAY_AREA
}
