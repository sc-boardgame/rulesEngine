package engine.event;

import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.Rng;
import java.util.Optional;

/**
 * Typed deltas describing what happened (architecture.md §3.1) — emitted by {@code Decider},
 * folded through {@code Applier}, and redacted per-player by the view projector (§6) before
 * reaching a client.
 *
 * <p>Every event exposes {@link #rngAfter()}, overridden only by events whose {@code decide}
 * actually consumed randomness (architecture.md §3.1) — none do yet at M3.
 */
public sealed interface Event {

    default Optional<Rng> rngAfter() {
        return Optional.empty();
    }

    /**
     * {@code id}'s owner placed a face-down order on {@code planet} ({@code
     * PLAN-BG-010/020/030/050/080}). {@code Applier} appends {@code id} to {@code planet}'s stack
     * in {@code GameState.orderStacks} (and records the {@code Order} itself in {@code
     * GameState.orders}) and advances/pops the {@code PlanningFrame}'s pending schedule. The view
     * projector redacts this to {@code RedactedOrder(owner)} for every viewer, including {@code
     * id}'s own owner ({@code PLAN-BG-060} — architecture.md §6); position is implicit in the
     * stack's list order, not carried as a field.
     */
    record OrderPlaced(OrderId id, PlanetId planet) implements Event {
    }
}
