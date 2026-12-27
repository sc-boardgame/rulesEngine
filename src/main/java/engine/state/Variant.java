package engine.state;

/**
 * Optional/variant flags layered on top of a complete ruleset (docs/architecture.md §4 "Ruleset";
 * {@code VAR-*}, {@code SCEN-BW-*}). {@code VAR-BW-210}'s mutual-exclusivity constraints (e.g.
 * {@code SURVIVAL}/{@code SCENARIO} can't combine with each other or with the optional-rule
 * flags, and no {@code VAR-BW-*} flag is legal unless {@code Ruleset.broodWar} is {@code true})
 * are deliberately not encoded here — they're cross-field legality checked by {@link
 * Ruleset#violation}, the same way an {@code Order}'s legality is a query over state rather than a
 * type-level guarantee. What each flag changes is answered by {@code engine.query.VariantQuery}.
 */
public enum Variant {
    GALACTIC_CONQUEST, TEAM_PLAY,
    RANDOMIZED_FACTIONS, DISPOSABLE_SPECIAL_ORDERS,
    MORE_STARTING_PLANET_TOKENS, LARGER_GALAXY, NO_LEADERSHIP_CARDS,
    SURVIVAL, SCENARIO
}
