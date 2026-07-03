package engine.event;

import engine.state.Phase;
import engine.state.PlayerId;
import java.io.Serializable;
import java.util.Objects;

/**
 * A typed delta describing <em>what happened</em> in the game (architecture.md §3). {@code reduce}
 * always emits events, regardless of how state is persisted: clients animate events, because intent
 * cannot be reconstructed by diffing two normalized states (a move is indistinguishable from
 * destroy-then-create in a diff).
 *
 * <p>{@code Serializable} so events can be shipped as per-player deltas (redacted by the view
 * projector, M3) and recorded. Sealed for exhaustive handling. At M2 the walking skeleton emits two
 * events; more arrive with each milestone's real mechanics.
 */
public sealed interface Event extends Serializable permits Event.TurnPassed, Event.PhaseAdvanced {

    /** {@code player} passed their turn (the trivial M2 {@code Pass} order resolved). */
    record TurnPassed(PlayerId player) implements Event {
        public TurnPassed {
            Objects.requireNonNull(player, "player");
        }
    }

    /**
     * The round advanced from one phase to the next in the fixed order Planning → Execution →
     * Regrouping (RND-BG-020), because every player had acted in {@code from}.
     */
    record PhaseAdvanced(Phase from, Phase to) implements Event {
        public PhaseAdvanced {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }
    }
}
