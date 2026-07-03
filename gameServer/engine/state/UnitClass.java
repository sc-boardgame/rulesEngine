package engine.state;

/**
 * Whether a unit is a ground or a flying unit — the distinction that governs targeting and
 * combat capabilities (GVF-BG-*). Per-unit attack/health values are component data and out of
 * scope; the ground/flying class, however, is rule-relevant.
 */
public enum UnitClass {
    GROUND,
    FLYING
}
