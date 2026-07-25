package engine.state;

/**
 * The remaining sub-steps of {@code RuleId.RCH_BG_020}'s fixed sequence a {@code
 * Frame.ResearchFrame} can genuinely sit at — Step 1 (the mandatory Event-card draw, {@code
 * RCH-BG-030}) never gets a cursor value of its own, having already happened, folded alongside
 * {@code Event.ResearchStarted}, by the time the frame exists at all; Step 4's reshuffle ({@code
 * RCH-BG-070}) is never an interactive moment either, folded into {@code Event.TechnologyPurchased}
 * itself. Mirrors {@link BuildStep}'s role for a Build order.
 */
public enum ResearchStep {
    /** Draw three Combat cards ({@code RCH-BG-040}) — a single, all-or-nothing action. */
    COMBAT_CARDS,
    /** Purchase one technology ({@code RCH-BG-050}) — the order's last sub-step for an ordinary order. */
    TECHNOLOGY,
    /**
     * {@code SPO-BG-090} (M10.4): a special order's own either/or micro-step, reached only once
     * {@code TECHNOLOGY} has resolved (by purchase or decline) and only for {@code
     * Frame.ResearchFrame.order().special()} — an ordinary order closes directly from {@code
     * TECHNOLOGY} instead. The order's own true last sub-step whenever it's reachable at all.
     */
    SPECIAL_CAPABILITY
}
