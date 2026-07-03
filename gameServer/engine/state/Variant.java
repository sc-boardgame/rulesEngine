package engine.state;

/**
 * Optional game variants and modes, toggled per game via {@link Ruleset} (architecture.md §8).
 * These are carried as configuration from day one so the variant milestone (M13) is a flag
 * merge rather than a rewrite; none are implemented yet.
 */
public enum Variant {
    TEAM_PLAY,
    GALACTIC_CONQUEST,
    SURVIVAL,
    SCENARIO,
    RANDOMIZED_FACTIONS,
    NO_LEADERSHIP_CARDS,
    LARGER_GALAXY
}
