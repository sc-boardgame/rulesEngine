package engine.state;

/**
 * The module types (docs/architecture.md §4 "Player"; {@code MOD-BG-010}). {@link #DEFENSIVE},
 * {@link #ASSIST}, and {@link #OFFENSIVE} are Brood War's three new module types ({@code
 * MOD-BW-110}…{@code 140}) — schema only in this milestone (BW1); their {@code ModuleDef} content
 * and effects are authored in BW7.
 */
public enum ModuleType {
    SUPPLY, RESEARCH_AND_DEVELOPMENT, AIR_SUPPORT, DEFENSIVE, ASSIST, OFFENSIVE
}
