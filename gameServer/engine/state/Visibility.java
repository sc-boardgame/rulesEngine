package engine.state;

import java.io.Serializable;

/**
 * Per-entity ownership/secrecy metadata that the view projector consults when redacting state
 * for a player (architecture.md §4, §6).
 *
 * <p>At M1 this is an intentional placeholder. The design's stance is that visibility is a
 * <em>projection</em> concern, not a reducer concern: most secrecy (face-down order faces
 * PLAN-BG-030, opponents' hands as counts, unread Event cards EXEC-BG-060) is <em>derived</em>
 * by the view projector from the full state, which arrives in M3. This empty record keeps the
 * {@link GameState} shape complete and serializable; explicit secrecy overrides, if any turn out
 * to be needed, get fields here when the projector is built.
 */
public record Visibility() implements Serializable {

    private static final Visibility EMPTY = new Visibility();

    /** The shared empty visibility metadata used until the M3 view projector needs more. */
    public static Visibility empty() {
        return EMPTY;
    }
}
