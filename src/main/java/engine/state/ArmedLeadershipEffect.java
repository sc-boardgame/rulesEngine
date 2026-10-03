package engine.state;

import java.io.Serializable;
import org.pcollections.PSet;

/**
 * ({@code LEAD-BW-050}, BW11) one entry of {@code Player.armedLeadershipCards}: a one-time Stage III
 * Leadership card that has already resolved but whose printed effect only applies during a later
 * phase. {@code window} names that phase; {@code planets} carries whatever planet(s) the card chose
 * when it resolved (Subtle Influence's one capped planet), empty for a card that chose none
 * (Deathblow). A set rather than an {@code Optional} so the record stays plainly serializable.
 */
public record ArmedLeadershipEffect(Window window, PSet<PlanetId> planets) implements Serializable {

    /** The phase an armed card waits for — the first such phase to begin after the card resolved. */
    public enum Window {
        /** "During the next Planning Phase" — expires the instant the Execution Phase begins. */
        NEXT_PLANNING_PHASE,
        /** "During the next Action Phase" — expires the instant the following Regrouping Phase begins. */
        NEXT_ACTION_PHASE
    }
}
