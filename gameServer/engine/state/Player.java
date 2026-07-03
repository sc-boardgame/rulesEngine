package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * A player in the game. {@code race} (Terran/Zerg/Protoss) is rule-relevant throughout;
 * {@code faction} (e.g. "raynor") is an opaque component-level identity label — per-faction
 * data is out of scope at this milestone. {@code unitBuildLimit} is the player's current unit
 * build limit (UNIT-BG-030).
 */
public record Player(PlayerId id, Race race, String faction, int unitBuildLimit) implements Serializable {

    public Player {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(race, "race");
        Objects.requireNonNull(faction, "faction");
    }
}
