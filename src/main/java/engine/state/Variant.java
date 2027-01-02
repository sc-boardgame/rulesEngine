package engine.state;

/**
 * Optional/variant flags layered on top of a complete ruleset (docs/architecture.md §4 "Ruleset";
 * {@code VAR-*}, {@code SCEN-BW-*}). {@code VAR-BW-210}'s mutual-exclusivity constraints (e.g.
 * {@code SURVIVAL} and a scenario can't combine with each other or with the optional-rule
 * flags, and no {@code VAR-BW-*} flag is legal unless {@code Ruleset.broodWar} is {@code true})
 * are deliberately not encoded here — they're cross-field legality checked by {@link
 * Ruleset#violation}, the same way an {@code Order}'s legality is a query over state rather than a
 * type-level guarantee. What each flag changes is answered by {@code engine.query.VariantQuery}.
 */
public enum Variant {
    GALACTIC_CONQUEST, TEAM_PLAY,
    RANDOMIZED_FACTIONS, DISPOSABLE_SPECIAL_ORDERS,
    MORE_STARTING_PLANET_TOKENS, LARGER_GALAXY, NO_LEADERSHIP_CARDS,
    SURVIVAL,
    // The scenarios (SCEN-BW-*), one of which makes a game a scenario.
    QUEST_FOR_URAJ_AND_KHALIS, EYE_OF_THE_STORM, DESPERATE_ALLIANCE, TRUMP_CARD,
    // The house rules (VAR-BG-150, VAR-BG-160), which go with every other flag.
    UNDO, AI_FACTIONS_LAST,
    // The house rule VAR-BG-170, which changes TEAM_PLAY and needs it.
    TEAMS_CHOOSE_FACTIONS,
    // The FAQ's VAR-BW-205, which changes SURVIVAL and needs it.
    FASTER_SURVIVAL
}
