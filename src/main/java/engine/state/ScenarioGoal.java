package engine.state;

/** What a scenario says its winners had to do ({@code SCEN-BW-030}). */
public enum ScenarioGoal {
    /** The Quest for Uraj & Khalis, Team 1: both crystals are home ({@code SCEN-BW-220}). */
    BOTH_CRYSTALS_HOME,
    /** The Quest for Uraj & Khalis, Team 2: Kerrigan and Zeratul are both destroyed ({@code SCEN-BW-230}). */
    BOTH_HEROES_DESTROYED,
    /** Enough conquest points for a scenario that counts them ({@code SCEN-BW-230}, {@code SCEN-BW-520}). */
    CONQUEST_POINTS,
    /** Eye of the Storm: a unit stands in the Overmind's area ({@code SCEN-BW-320}). */
    OVERMIND_REACHED,
    /** Desperate Alliance: the Terran base on Dylar IV or Jim Raynor is destroyed ({@code SCEN-BW-470}). */
    RAYNOR_DEFEATED,
    /** Trump Card: the Confederate base on Dylar IV is destroyed or a Zerg unit is there ({@code SCEN-BW-520}). */
    DYLAR_IV_FALLEN,
    /** Trump Card: every Zerg base is destroyed ({@code SCEN-BW-520}). */
    ZERG_BASES_DESTROYED,
    /** Trump Card: two "The End Draws Near" have been played ({@code SCEN-BW-520}). */
    END_DRAWS_NEAR,
    /** Nobody else won within the scenario's number of rounds ({@code SCEN-BW-320}, {@code SCEN-BW-470}). */
    ROUNDS_SURVIVED
}
