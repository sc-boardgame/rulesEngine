package engine.catalog;

/**
 * Which ruleset(s) a physical component is legal in ({@code RuleId.SET_BW_005}, Brood War plan §3
 * Decision D2a). {@code Catalog} never shrinks or forks per {@code Ruleset} — it holds the full
 * physical component library always ({@code docs/architecture.md §11}) — so a removed-under-
 * Brood-War base-game card ({@code RuleId.SET_BW_006}/{@code RuleId.SET_BW_007}'s revision lists,
 * and {@code RuleId.SET_BW_009}'s Brood War Event/Resource-card shuffle-in) stays a real, exported
 * {@code CardDef}/{@code BuildingDef} entry forever, just marked {@link #BASE_ONLY}; a new Brood War
 * component is marked {@link #BROOD_WAR_ONLY}. Setup/deck-assembly logic (a later milestone) filters
 * by this field against {@code engine.state.Ruleset#broodWar()}; nothing filters by it yet in the
 * milestone that introduces it (BW1), so marking existing base-game components is a purely additive,
 * inert change.
 */
public enum ComponentAvailability {
    BASE_ONLY,
    BOTH,
    BROOD_WAR_ONLY
}
