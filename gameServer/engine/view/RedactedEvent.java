package engine.view;

import engine.state.PlanetId;
import engine.state.PlayerId;

/**
 * The redacted, client-facing shape of an {@link engine.event.Event} — what a specific viewer is
 * allowed to see, produced by {@link EventRedactor} (architecture.md §6). Distinct from
 * {@code Event} itself so the domain event stays a genuine, full-fidelity fact (replayable,
 * usable by {@code Applier}) while the wire representation carries only what the current viewer
 * may know.
 */
public sealed interface RedactedEvent {

    /** {@code PLAN-BG-060}: only the owner and stack position are public, for every viewer. */
    record OrderPlaced(PlayerId owner, PlanetId planet, int stackIndex) implements RedactedEvent {
    }
}
