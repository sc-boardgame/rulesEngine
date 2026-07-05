package engine.event;

import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.PlayerId;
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
     * GameState.orders}) and advances/pops the {@code PlanningFrame}'s pending schedule. When this
     * is the round's last placement, {@code decide} also emits {@link ExecutionPhaseBegan}
     * alongside this event, rather than {@code Applier} inferring the phase change from an empty
     * pending schedule (architecture.md §3.1). The view projector redacts this to {@code
     * RedactedOrder(owner)} for every viewer, including {@code id}'s own owner ({@code
     * PLAN-BG-060} — architecture.md §6); position is implicit in the stack's list order, not
     * carried as a field.
     */
    record OrderPlaced(OrderId id, PlanetId planet) implements Event {
    }

    /**
     * The Planning Phase has ended and the Execution Phase begins, with {@code firstPlayer}
     * (always {@code Flow.turnOrder()}'s first player, {@code EXEC-BG-010}) as the first to act.
     * Emitted by {@code decide} alongside the round's last {@link OrderPlaced} — the phase
     * transition is a genuine, self-sufficient domain fact in its own right, not something a
     * client should have to infer from the absence of further placements (architecture.md §3.1).
     * {@code Applier} replaces the top of the flow stack with a fresh {@code Frame.ExecutionFrame}.
     * Fully visible to every viewer: whose turn it is is always public.
     */
    record ExecutionPhaseBegan(PlayerId firstPlayer) implements Event {
    }

    /**
     * {@code order}'s owner revealed and executed it on {@code planet} ({@code EXEC-BG-030}).
     * {@code Applier} removes it from {@code GameState.orders} and pops it off {@code planet}'s
     * stack in {@code orderStacks} (the token "returns to the play area"; popping the stack entry
     * is the reveal of the next order below, if any), then advances {@code
     * Frame.ExecutionFrame.current} to the next player in {@code Flow.turnOrder} who still has
     * any orders left ({@code EXEC-BG-010}/{@code EXEC-BG-080} — obstruction, {@code
     * EXEC-BG-070}, is M4.3 scope, not handled here). The view projector redacts this to {@code
     * RedactedEvent.OrderExecuted(owner, type, planet)} for every viewer — publicly visible in
     * full, since executing an order means revealing it face-up (unlike {@code OrderPlaced},
     * hidden from everyone including its own owner).
     */
    record OrderExecuted(OrderId order, PlanetId planet) implements Event {
    }
}
