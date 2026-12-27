package engine.state;

import java.io.Serializable;
import org.pcollections.PVector;

/**
 * Explicit control state (docs/architecture.md §5) — grouped separately from the entity maps because
 * its fields change together and are read together by every phase/turn transition.
 *
 * <p>{@code rng} stays a sibling of this on {@link GameState}, not nested inside it: randomness
 * steps for reasons entirely orthogonal to the frame stack's shape. {@code firstPlayer} rotates
 * each round ({@code REGR-BG-190}) — genuinely stateful once player elimination
 * ({@code WIN-BG-090}) can skip seats, so it can't be recomputed from {@code round} by formula.
 * {@code round} is the number of the game round being played, from 1; no base-game rule reads it,
 * scenarios with a round limit do ({@code SCEN-BW-050}).
 */
public record Flow(
        int round,
        PlayerId firstPlayer,
        PVector<PlayerId> turnOrder,
        PVector<Frame> stack
) implements Serializable {
}
