package engine.state;

/**
 * The three races. The six playable factions (two per race, CORE-BG-020) are component-level
 * identity and out of scope for the rules text; race, however, is rule-relevant — e.g. Terran
 * factions draw a larger starting hand and have a hand limit of eight (SET-BG-100, REGR-BG-150),
 * and Zerg factions have no Supply modules and instead vary their unit build limit (UNIT-BG-080).
 */
public enum Race {
    TERRAN,
    ZERG,
    PROTOSS
}
