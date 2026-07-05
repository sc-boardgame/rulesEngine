package engine.event;

import engine.state.PlayerId;
import engine.state.Rng;
import java.util.Optional;

/**
 * Typed deltas describing what happened (architecture.md §3.1) — emitted by {@code Decider},
 * folded through {@code Applier}, and (later) redacted per-player by the view projector.
 * Skeletal at M2: {@code PlayerPassed} is the only case, the event side of {@link
 * engine.command.Command.Pass}.
 *
 * <p>Every event exposes {@link #rngAfter()}, overridden only by events whose {@code decide}
 * actually consumed randomness (architecture.md §3.1) — none do yet at M2.
 */
public sealed interface Event {

    default Optional<Rng> rngAfter() {
        return Optional.empty();
    }

    /** {@code player} passed; {@code Applier} advances or pops the awaiting {@code PlanningFrame}. */
    record PlayerPassed(PlayerId player) implements Event {
    }
}
