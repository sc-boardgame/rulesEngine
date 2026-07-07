package engine.state;

/**
 * Which of a faction's three building tracks a built {@code Building} occupies (docs/architecture.md
 * §4 "Player"; {@code BLG-BG-010}: "each faction can build buildings of three different building
 * types"). Named by ordinal track position, mirroring {@code BLG-BG-020}'s own "first, second, or
 * third" level naming, since the real per-faction building names ("Command Center" and friends)
 * are Faction Sheet data not yet transcribed anywhere this engine reads from — a placeholder
 * until M10 (`BLG-BG-*`) models real per-faction building data.
 */
public enum BuildingType {
    FIRST, SECOND, THIRD
}
