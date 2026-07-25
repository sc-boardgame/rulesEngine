package engine.state;

/**
 * {@code SPO-BG-090}'s either/or choice (M10.4): a special Research order's own additional
 * capability, resolved by {@code Command.ChooseSpecialResearchCapability} while {@code
 * Frame.ResearchFrame} sits at {@link ResearchStep#SPECIAL_CAPABILITY}.
 */
public enum SpecialResearchCapability {
    /** {@code SPO-BG-100}: draw one additional Event card — always legal. */
    DRAW_EVENT_CARD,
    /**
     * {@code SPO-BG-110}: place one Combat-deck-bound Technology card gained this order directly
     * into hand instead of leaving it shuffled into the Combat deck — legal only once a purchase
     * this order actually gained one ({@code Frame.ResearchFrame.purchasedCombatDeckCards}).
     */
    TECH_CARD_TO_HAND
}
