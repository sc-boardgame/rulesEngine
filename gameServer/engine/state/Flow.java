package engine.state;

import java.io.Serializable;
import java.util.Objects;
import org.pcollections.PStack;
import org.pcollections.PVector;

/**
 * The control state machine: which phase the round is in, whose turn it is, the turn order, and the
 * nested resolution stack (architecture.md §5). The round proceeds Planning → Execution →
 * Regrouping (RND-BG-020); the first player rotates each round (REGR-BG-190) and {@code turnOrder}
 * is clockwise from that first player.
 *
 * <p>{@code stack} is the flow machine's continuation: a {@link PStack} of {@link Frame}s whose
 * <em>head is the top</em> (the frame currently being resolved). {@code open} holds the
 * {@link InputRequest}s the next accepted command must satisfy. Both live in serializable state so
 * a game can be saved and resumed mid-resolution (architecture.md §5). These two fields arrive with
 * the interaction machine in M2; at M1 the record carried only the phase/turn cursor.
 */
public record Flow(
        Phase phase,
        int round,
        PlayerId firstPlayer,
        PVector<PlayerId> turnOrder,
        PlayerId activePlayer,
        PStack<Frame> stack,
        PVector<InputRequest> open) implements Serializable {

    public Flow {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(firstPlayer, "firstPlayer");
        Objects.requireNonNull(turnOrder, "turnOrder");
        Objects.requireNonNull(activePlayer, "activePlayer");
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(open, "open");
    }
}
