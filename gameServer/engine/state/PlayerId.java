package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * Identity of a player. All cross-entity relationships are IDs, never object references
 * (architecture.md §4), so the state stays a serializable snapshot.
 */
public record PlayerId(String value) implements Serializable {
    public PlayerId {
        Objects.requireNonNull(value, "value");
    }
}
