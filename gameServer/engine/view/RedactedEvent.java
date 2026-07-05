package engine.view;

import engine.state.OrderType;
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

    /**
     * {@code PLAN-BG-060}: only the owner is public, for every viewer; stack position is public
     * too but implicit in list order (see {@code PlayerView.orderStacks}), not a field here.
     */
    record OrderPlaced(PlayerId owner, PlanetId planet) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-030}: executing an order reveals it — {@code owner}, {@code type}, and
     * {@code planet} are all public for every viewer, unlike a face-down {@code OrderPlaced}.
     */
    record OrderExecuted(PlayerId owner, OrderType type, PlanetId planet) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-010}: whose turn it is to execute first is always public for every viewer.
     */
    record ExecutionPhaseBegan(PlayerId firstPlayer) implements RedactedEvent {
    }
}
