package engine.view;

import engine.state.BuildStep;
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
     * {@code EXEC-BG-030}: revealing an order makes {@code owner}, {@code type}, and
     * {@code planet} all public for every viewer, unlike a face-down {@code OrderPlaced} — even
     * when the order goes on to be discarded via the voluntary Event-card option rather than
     * genuinely executed ({@code EXEC-BG-050}'s "instead of executing a <em>revealed</em> order's
     * ability").
     */
    record OrderRevealed(PlayerId owner, OrderType type, PlanetId planet) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-030}/{@code EXEC-BG-050}: an order's token returns to its owner's play area —
     * {@code owner} and {@code planet} are public; the type was already made public by the
     * preceding {@code RedactedEvent.OrderRevealed}, so this doesn't restate it.
     */
    record OrderReturned(PlayerId owner, PlanetId planet) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-010}: whose turn it is to execute first is always public for every viewer.
     */
    record ExecutionPhaseBegan(PlayerId firstPlayer) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-010}/{@code EXEC-BG-080}: the Execution Phase's turn cursor moving to
     * {@code next} is always public for every viewer — shared by every way an order's turn
     * concludes.
     */
    record ExecutionTurnAdvanced(PlayerId next) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-060}: a drawn Event card is opaque to every viewer, including {@code player}
     * himself — the second structurally distinct kind of hidden information after the face-down
     * {@code OrderPlaced}. Only which card was drawn is hidden here; whether an order was
     * forfeited to draw it is a separate, already-public fact carried by
     * {@code RedactedEvent.OrderRevealed}/{@code OrderReturned} when present.
     */
    record EventCardDrawn(PlayerId player) implements RedactedEvent {
    }

    /**
     * {@code BLD-BG-020}: committing to execute a Build order and opening its {@code
     * Frame.BuildFrame} is a public act, always at {@code step}'s first reachable sub-step —
     * {@code owner} and {@code planet} were already made public by the preceding
     * {@code RedactedEvent.OrderRevealed}.
     */
    record BuildFrameOpened(PlayerId owner, PlanetId planet, BuildStep step) implements RedactedEvent {
    }

    /** {@code BLD-BG-030}: the open Build order's sub-step cursor advancing is always public. */
    record BuildStepAdvanced(PlayerId owner, BuildStep step) implements RedactedEvent {
    }
}
