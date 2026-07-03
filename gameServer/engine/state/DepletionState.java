package engine.state;

/**
 * A Resource card / area's depletion status, tracked by the depletion token (CORE-BG-140):
 * normal, partially depleted (yellow, after the first force mine, CORE-BG-120), and fully
 * depleted (red, after the second — the card is then removed from the game, CORE-BG-130).
 */
public enum DepletionState {
    NORMAL,
    PARTIALLY_DEPLETED,
    DEPLETED
}
