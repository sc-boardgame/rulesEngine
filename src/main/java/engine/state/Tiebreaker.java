package engine.state;

/**
 * {@code RuleId.WIN_BG_030}'s tiebreaker chain, one constant per rung, in the order the chain
 * applies them — carried on {@link Tiebreak#decidedBy} to name which rung actually narrowed a
 * victory to its winner(s).
 *
 * <p>{@code CONQUEST_POINTS} is the chain's first rung rather than a separate "primary" concept:
 * {@code WIN-BG-020}/{@code WIN-BG-050} both open on "the player with the most conquest points
 * wins" and {@code WIN-BG-030}'s four printed tiebreakers only start after it, so
 * {@code engine.query.WinQuery}'s single chain covers both halves and this enum names all five
 * rungs uniformly.
 */
public enum Tiebreaker {
    CONQUEST_POINTS,
    TOTAL_RESOURCES,
    AREAS_CONTROLLED,
    BASES_IN_PLAY,
    WORKERS
}
