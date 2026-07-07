package engine.state;

import java.io.Serializable;

/**
 * Opaque id for one physical Event card — neutral, shared deck, owned by no player (docs/architecture.md
 * §4 "Event Card").
 */
public record EventCardId(int index) implements Serializable {
}
