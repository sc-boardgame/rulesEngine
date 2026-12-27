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
    /** Nobody else won within the scenario's number of rounds ({@code SCEN-BW-320}, {@code SCEN-BW-470}). */
    ROUNDS_SURVIVED
}
