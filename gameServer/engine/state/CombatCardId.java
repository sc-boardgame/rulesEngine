package engine.state;

import java.io.Serializable;
import java.util.Objects;

/** Identity of a Combat card in a player's private Combat deck (CBT-BG-110). */
public record CombatCardId(String value) implements Serializable {
    public CombatCardId {
        Objects.requireNonNull(value, "value");
    }
}
