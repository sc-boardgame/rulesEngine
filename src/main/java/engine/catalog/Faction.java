package engine.catalog;

/**
 * The six base-game playable factions — one per leader, two sharing each {@link Race}
 * ({@code CORE-BG-020}: "There is no alliance between the two factions of the same race"). Brood
 * War's additional/replacement factions aren't modeled yet.
 *
 * <p>{@code engine.state.Player.faction()} carries which of these six a seat is playing — chosen
 * at Setup time ({@code Command.ChooseFaction}), not fixed catalog data.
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
