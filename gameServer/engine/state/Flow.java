package engine.state;

import java.io.Serializable;
import java.util.Objects;
import org.pcollections.PVector;

/**
 * The control state machine: which phase the round is in, whose turn it is, and the turn order
 * (architecture.md §5). The round proceeds Planning → Execution → Regrouping (RND-BG-020); the
 * first player rotates each round (REGR-BG-190) and {@code turnOrder} is clockwise from that
 * first player.
 *
 * <p>The nested resolution stack ({@code Deque<Frame>}) and the outstanding {@code InputRequest}s
 * from architecture.md §5 are intentionally NOT modelled yet: the {@code Frame} / {@code
 * InputRequest} types and the interaction machine that drives them are milestone M2. At M1 this
 * is pure data describing the phase/turn cursor only.
 */
public record Flow(
        Phase phase,
        int round,
        PlayerId firstPlayer,
        PVector<PlayerId> turnOrder,
        PlayerId activePlayer) implements Serializable {

    public Flow {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(firstPlayer, "firstPlayer");
        Objects.requireNonNull(turnOrder, "turnOrder");
        Objects.requireNonNull(activePlayer, "activePlayer");
    }
}
