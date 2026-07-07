package engine.state;

/** An area's depletion status (docs/architecture.md §4 "Planet & the galaxy"; {@code CORE-BG-120}). */
public enum Depletion {
    NONE, PARTIALLY_DEPLETED, FULLY_DEPLETED
}
