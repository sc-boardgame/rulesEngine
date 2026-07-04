package engine.event;

import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Phase;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Rng;
import java.io.Serializable;
import java.util.Objects;
import java.util.Optional;

/**
 * A typed delta describing <em>what happened</em> in the game (architecture.md §3). {@code reduce}
 * always emits events, regardless of how state is persisted: clients animate events, because intent
 * cannot be reconstructed by diffing two normalized states (a move is indistinguishable from
 * destroy-then-create in a diff).
 *
 * <p>{@code Serializable} so events can be shipped as per-player deltas (redacted by the view
 * projector, M3) and recorded. Sealed for exhaustive handling. At M3 the engine emits an
 * {@link OrderPlaced} for every placement, plus a {@link PhaseAdvanced} when a phase's turn cycle
 * completes; more arrive with each milestone's real mechanics.
 *
 * <p>{@link #rngAfter()} is how randomness crosses the {@code Decider}/{@code Applier} boundary
 * (architecture.md §3.1): {@code Decider} is the only place that ever calls the seeded {@code
 * Prng}, and when a decision needed one, the resulting {@link Rng} snapshot rides along on the
 * event that reports the outcome. {@code Applier} never calls {@code Prng} itself — it only ever
 * installs whatever snapshot is present here. Most events never touch randomness and simply don't
 * override this.
 */
public sealed interface Event extends Serializable permits Event.OrderPlaced, Event.PhaseAdvanced {

    /** The {@link Rng} snapshot resulting from the random draw this event reports, if any. */
    default Optional<Rng> rngAfter() {
        return Optional.empty();
    }

    /**
     * One order token placed face-down on {@code planet} during the Planning Phase (PLAN-BG-010).
     * {@code owner}, {@code planet}, and {@code stackPosition} are the public "back" of the token —
     * visible to every player; {@code type} is the private face, redacted on the way out by the view
     * projector for everyone but {@code owner} (PLAN-BG-030, PLAN-BG-060).
     */
    record OrderPlaced(OrderId id, PlayerId owner, PlanetId planet, OrderType type, int stackPosition)
            implements Event {
        public OrderPlaced {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(planet, "planet");
            Objects.requireNonNull(type, "type");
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
