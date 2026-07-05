package engine.state;

import java.io.Serializable;

/**
 * A player is identified by the leader they are playing (e.g. {@code kerrigan}) — architecture.md
 * §4 "Id & ownership conventions".
 */
public record PlayerId(String leader) implements Serializable {
}
