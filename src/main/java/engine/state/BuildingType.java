package engine.state;

/**
 * Which of a faction's three building tracks a built {@code Building} occupies ({@code
 * BLG-BG-010}: each faction can build buildings of three different types). Named by ordinal track
 * position, mirroring {@code BLG-BG-020}'s own "first, second, or third" level naming — the real
 * per-faction building names ("Command Center" and friends) are Faction Sheet data this engine
 * does not model.
 */
public enum BuildingType {
    FIRST, SECOND, THIRD
}
