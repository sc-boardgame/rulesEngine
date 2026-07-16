package engine.catalog;

/**
 * The six base-game playable factions — one per leader, two sharing each {@link Race}
 * ({@code CORE-BG-020}: "There is no alliance between the two factions of the same race"). Brood
 * War's additional/replacement factions are out of scope until M12 lands.
 *
 * <p>{@code engine.state.Player} has no {@code faction} field yet — a leader's faction is a fixed
 * printed fact, not per-game state (deferred to M6 real Setup, per that record's own Javadoc);
 * {@link Catalog#leaders()} resolves a {@code PlayerId} to its {@code Faction} in the meantime.
 */
public enum Faction {
    OVERMIND(Race.ZERG),
    KERRIGAN(Race.ZERG),
    RAYNOR(Race.TERRAN),
    MENGSK(Race.TERRAN),
    TASSADAR(Race.PROTOSS),
    ALDARIS(Race.PROTOSS);

    private final Race race;

    Faction(Race race) {
        this.race = race;
    }

    public Race race() {
        return race;
    }
}
