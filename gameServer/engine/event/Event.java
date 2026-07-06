package engine.event;

import engine.state.BuildStep;
import engine.state.EventCardId;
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
     * {@code order}'s owner revealed it on {@code planet} — the first of {@code EXEC-BG-030}'s
     * three distinct facts (reveal, execute, return-and-advance), split apart from what was
     * originally one atomic {@code OrderExecuted} event because a Build order's sub-steps
     * (M4.4's {@code Frame.BuildFrame}) span multiple commands, so the order cannot both stay
     * revealed-and-in-progress and already have handed the turn to the next player. Emitted only
     * by {@code Command.RevealOrder}, the player's mandatory first act each turn — {@code
     * Command.ExecuteOrder}/{@code TakeEventCardOption} no longer emit this themselves, they only
     * ever resolve an order this event already revealed. {@code Applier} installs {@code order}
     * as {@code Frame.ExecutionFrame.revealed} (the gate that makes those two follow-ups legal
     * for exactly this order); it does not remove {@code order} from {@code GameState.orders}/
     * {@code orderStacks}, and does not touch {@code current} — the token stays face-up, still
     * top-of-stack, blocking anything beneath it ({@code EXEC-BG-020}), until a later
     * {@link OrderReturned}. Never itself pushes {@code Frame.BuildFrame} — that only happens once
     * {@code Command.ExecuteOrder} actually commits to executing (see {@link BuildFrameOpened}),
     * since {@code EXEC-BG-050}'s Event-card option must still be a real, reachable alternative
     * after the type is public. Emitted whenever an order is named, whether it goes on to be
     * genuinely executed ({@link OrderReturned} follows, possibly via a {@link BuildFrameOpened}
     * detour) or discarded via the voluntary Event-card option ({@link EventCardDrawn} follows
     * first) — {@code EXEC-BG-050}'s "instead of executing a <em>revealed</em> order's ability"
     * wording means the type becomes public either way. The view projector redacts this to
     * {@code RedactedEvent.OrderRevealed(owner, type, planet)} for every viewer, publicly visible
     * in full, unlike the face-down {@code OrderPlaced}.
     */
    record OrderRevealed(OrderId order, PlanetId planet) implements Event {
    }

    /**
     * {@code order}'s owner committed to executing it via {@code Command.ExecuteOrder}, and it has
     * at least one reachable {@link BuildStep} ({@code BLD-BG-020}/{@code BLD-BG-040}/{@code
     * BLD-BG-050}/{@code BLD-BG-060}) — {@code decide} computes {@code step} (the first reachable
     * one, per {@code engine.query.BuildOrderQuery}) since "which step is reachable" is a rule
     * evaluation, never {@code Applier}'s job (architecture.md §3.1). {@code Applier} pushes
     * {@code Frame.BuildFrame(step, order, planet)} above the enclosing {@code
     * Frame.ExecutionFrame}, leaving {@code orders}/{@code orderStacks} and {@code
     * ExecutionFrame.current} untouched — the order stays revealed and in progress until a much
     * later {@link OrderReturned}, once every reachable sub-step has been passed ({@code
     * Command.PassBuildStep}). Not emitted at all when neither a friendly base nor a friendly unit
     * is present on the active planet at all ({@code BLD-BG-070}: the order has no effect, so
     * {@code decideExecuteOrder} falls through to the ordinary no-op {@link OrderReturned}/
     * {@link ExecutionTurnAdvanced} pair instead). The view projector redacts this to {@code
     * RedactedEvent.BuildFrameOpened(owner, planet, step)} for every viewer — the order's type was
     * already made public by the preceding {@code OrderRevealed}, and committing to build is
     * itself a public act.
     */
    record BuildFrameOpened(OrderId order, PlanetId planet, BuildStep step) implements Event {
    }

    /**
     * The open {@code Frame.BuildFrame} for {@code order} advances to {@code step}, the next
     * reachable sub-step after the frame's current one ({@code BLD-BG-030}: fixed order, no
     * revisiting) — {@code decide} (via {@code engine.query.BuildOrderQuery.nextReachableStep})
     * computes which step that is; {@code Applier} only ever installs it. Emitted by {@code
     * Command.PassBuildStep} exactly when a next reachable step still exists; when none does,
     * {@code PassBuildStep} instead emits {@link OrderReturned}/{@link ExecutionTurnAdvanced} to
     * close the order out, popping the frame. The view projector redacts this to {@code
     * RedactedEvent.BuildStepAdvanced(owner, step)} for every viewer — always public, the same
     * treatment {@link BuildFrameOpened} gets.
     */
    record BuildStepAdvanced(OrderId order, BuildStep step) implements Event {
    }

    /**
     * {@code order}'s token returns to its owner's play area from {@code planet}'s stack
     * ({@code EXEC-BG-030}/{@code EXEC-BG-050}: the second half of "returns to the play area,
     * revealing the next order below, if any") — {@code Applier} removes it from
     * {@code GameState.orders} and pops it off {@code orderStacks}. Always preceded by an
     * {@link OrderRevealed} for the same {@code order} (possibly with an {@link EventCardDrawn} in
     * between, for the voluntary-forfeiture case); never carries {@code next} itself — that's a
     * separate fact, {@link ExecutionTurnAdvanced}, since the two don't always coincide once a
     * type-specific frame (M4.4+) can defer the return well past the reveal. The view projector
     * redacts this to {@code RedactedEvent.OrderReturned(owner, planet)} for every viewer — the
     * type was already made public by the preceding {@code OrderRevealed}, so this event doesn't
     * need to restate it.
     */
    record OrderReturned(OrderId order, PlanetId planet) implements Event {
    }

    /**
     * The Execution Phase's turn cursor moves to {@code next} ({@code EXEC-BG-010}/{@code
     * EXEC-BG-080}) — {@code Applier} installs it on {@code Frame.ExecutionFrame.current},
     * clearing {@code revealed} back to empty. {@code decide}, not {@code Applier}, computes
     * {@code next} via {@code ExecutionTurnQuery.nextTurn} against the pre-fold state, per
     * architecture.md §3.1: "who's next" is a rule evaluation, not a mechanical fold. Shared by
     * every way an order's turn concludes — real execution and voluntary Event-card forfeiture
     * alike, rather than each carrying its own redundant copy of {@code next} (the conflation the
     * original {@code OrderExecuted}/{@code EventCardDrawn} shapes had). Involuntary obstruction
     * (`EXEC-BG-070`) is deferred (see {@code m4-build-order-plan.md}'s M4.7) and does not fold
     * this event today. The view projector redacts this to {@code
     * RedactedEvent.ExecutionTurnAdvanced(next)} for every viewer — whose turn is next is always
     * public.
     */
    record ExecutionTurnAdvanced(PlayerId next) implements Event {
    }

    /**
     * {@code player} drew {@code card} from the top of {@code GameState.eventDeck} — a
     * deterministic pop, not an {@code Rng} draw, since the deck isn't shuffled until M6's Setup
     * (this revises M4's original "first RNG draw" framing). {@code Applier} files {@code card}
     * into {@code GameState.eventCards} at {@code EventCardLocation.DrawnUnread(player)} ({@code
     * EXEC-BG-060}: secret from everyone, including {@code player} himself). The bare draw fact,
     * with no order or turn-advance baggage — today emitted only by {@code EXEC-BG-050}'s
     * voluntary Event-card option, always preceded (in an earlier command) by an
     * {@link OrderRevealed} and followed in the same command by an {@link OrderReturned} for the
     * forfeited order. {@code EXEC-BG-070}'s involuntary obstructed draw is deferred (see
     * {@code m4-build-order-plan.md}'s M4.7) and does not fold this event today, but is expected
     * to reuse it unaccompanied by either surrounding event when it lands. This shape is also
     * what a future Research order's {@code RCH-BG-030} step will need — the same bare card-draw
     * fact, with neither an order nor a turn-advance attached. The view projector redacts this to
     * {@code RedactedEvent.EventCardDrawn(player)} for every viewer — {@code player} is public,
     * but which card was drawn is opaque even to {@code player} himself, the second structurally
     * distinct kind of hidden information after the face-down {@code OrderPlaced}.
     */
    record EventCardDrawn(PlayerId player, EventCardId card) implements Event {
    }
}
