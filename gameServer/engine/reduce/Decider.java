package engine.reduce;

import engine.catalog.Catalog;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.BuildOrderQuery;
import engine.query.ExecutionTurnQuery;
import engine.query.OrderPlacementQuery;
import engine.rules.RuleId;
import engine.state.BuildStep;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.List;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * Rule evaluation: reads {@link GameState}, never produces it (architecture.md §3.1). An
 * exhaustive pattern-match over {@link Command} — {@code decide} only ever reads
 * {@code state.flow().stack()} to know which facts currently hold; it never computes the
 * resulting stack shape itself (that's {@link Applier}'s job).
 */
public final class Decider {

    private Decider() {
    }

    /** Rule evaluation's result: the events a command produces, or the rejection that refused it. */
    public sealed interface DecideOutcome {
        record Decided(List<Event> events) implements DecideOutcome {
        }

        record Refused(Rejection rejection) implements DecideOutcome {
        }
    }

    public static DecideOutcome decide(GameState state, Catalog catalog, Command command) {
        return switch (command) {
            case Command.PlaceOrder place -> decidePlaceOrder(state, catalog, place);
            case Command.RevealOrder reveal -> decideRevealOrder(state, reveal);
            case Command.ExecuteOrder execute -> decideExecuteOrder(state, execute);
            case Command.TakeEventCardOption take -> decideTakeEventCardOption(state, take);
            case Command.PassBuildStep pass -> decidePassBuildStep(state, pass);
        };
    }

    /**
     * {@code PLAN-BG-020} turn order, then {@code PLAN-BG-040} placement legality, then
     * {@code PLAN-BG-015}'s fixed per-type token supply. Refused outright, before any of that, if
     * the Execution Phase has already started ({@code RuleId.RND_BG_030}: placement is a
     * Planning-Phase-only act) — the root frame is by then a {@code Frame.ExecutionFrame}, not a
     * {@code Frame.PlanningFrame}. If this placement is the round's last (the current
     * {@code PlanningFrame}'s {@code pending} schedule has exactly one slot left), also emits
     * {@code Event.ExecutionPhaseBegan} alongside {@code Event.OrderPlaced} — {@code decide}, not
     * {@code Applier}, is the one that reads state to make the "Execution begins" judgment call
     * (architecture.md §3.1).
     */
    private static DecideOutcome decidePlaceOrder(GameState state, Catalog catalog, Command.PlaceOrder place) {
        PVector<Frame> stack = state.flow().stack();
        if (!stack.isEmpty() && !(stack.get(0) instanceof Frame.PlanningFrame)) {
            return new DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.RND_BG_030));
        }
        PlayerId expected = expectedPlacer(state);
        if (!expected.equals(place.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, place.player(), RuleId.PLAN_BG_020));
        }
        if (!OrderPlacementQuery.mayPlaceOrder(state, place.player(), place.planet())) {
            return new DecideOutcome.Refused(
                    new Rejection.NoFriendlyPresence(place.planet(), RuleId.PLAN_BG_040));
        }
        // Command has no way to request a special order yet — SPO-BG-*/SPO-BW-* placement and
        // the R&D-module gate land at M10/M12.
        boolean special = false;
        int placed = placedCount(state, place.player(), place.type(), special);
        int max = catalog.normalOrderTokenCounts().get(place.type());
        if (placed >= max) {
            return new DecideOutcome.Refused(
                    new Rejection.OrderTypeExhausted(place.type(), RuleId.PLAN_BG_015));
        }
        OrderId id = new OrderId(place.player(), place.type(), special, placed);
        Event.OrderPlaced orderPlaced = new Event.OrderPlaced(id, place.planet());
        if (isLastPlacementOfRound(state)) {
            PlayerId firstPlayer = state.flow().turnOrder().get(0);
            return new DecideOutcome.Decided(
                    List.of(orderPlaced, new Event.ExecutionPhaseBegan(firstPlayer)));
        }
        return new DecideOutcome.Decided(List.of(orderPlaced));
    }

    /**
     * Whether {@code place} (already validated as the current pending head) is the round's last
     * placement — the sole reason {@code decide}, not {@code Applier}, can tell "Execution begins"
     * is a fact of this command at all: a fresh {@code PlanningFrame} (stack empty) is always at
     * least the round's first placement, never its last.
     */
    private static boolean isLastPlacementOfRound(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty()) {
            return false;
        }
        Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
        return frame.pending().size() == 1;
    }

    /**
     * {@code RuleId.EXEC_BG_010} (must be the Execution Phase, and {@code reveal.player()}'s
     * turn), then {@code Rejection.OrderAlreadyRevealed} if a reveal is already pending for that
     * player, then {@code RuleId.EXEC_BG_020} ({@code reveal.order()} must belong to {@code
     * reveal.player()} and currently be the visible, top-of-stack token on its planet). Emits
     * only {@code Event.OrderRevealed} — no return, no turn advance; those are
     * {@code decideExecuteOrder}/{@code decideTakeEventCardOption}'s job once the player picks
     * one of the two follow-ups.
     */
    private static DecideOutcome decideRevealOrder(GameState state, Command.RevealOrder reveal) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame executionFrame)) {
            return new DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.RND_BG_040));
        }
        if (!executionFrame.current().equals(reveal.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), reveal.player(), RuleId.EXEC_BG_010));
        }
        if (executionFrame.revealed().isPresent()) {
            return new DecideOutcome.Refused(
                    new Rejection.OrderAlreadyRevealed(executionFrame.revealed().get(), RuleId.EXEC_BG_030));
        }
        OrderId id = reveal.order();
        if (!id.owner().equals(reveal.player()) || !ExecutionTurnQuery.isTopOfStack(state, id)) {
            return new DecideOutcome.Refused(new Rejection.OrderNotRevealable(id, RuleId.EXEC_BG_020));
        }
        Order order = state.orders().get(id);
        return new DecideOutcome.Decided(List.of(new Event.OrderRevealed(id, order.planet())));
    }

    /**
     * {@code RuleId.EXEC_BG_010} phase/turn guard, then {@code Rejection.OrderNotRevealed} unless
     * {@code execute.order()} is exactly the order already revealed for {@code execute.player()}
     * ({@code RuleId.EXEC_BG_030}: an order must be revealed before it can be resolved). A Build
     * order ({@code RuleId.BLD_BG_020}) with at least one reachable sub-step instead commits to
     * building: emits only {@code Event.BuildFrameOpened}, leaving the order revealed and in
     * progress rather than returning it immediately. Every other case — Mobilize/Research, or a
     * Build order with neither a friendly base nor unit at all ({@code RuleId.BLD_BG_070}) —
     * computes the round's next actor via {@code ExecutionTurnQuery.nextTurn} (treating
     * {@code id} as already gone) and stamps it on the turn-advance event, the ordinary no-op
     * shape — {@code decide}, not {@code Applier}, judges "who's next" (architecture.md §3.1).
     */
    private static DecideOutcome decideExecuteOrder(GameState state, Command.ExecuteOrder execute) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame executionFrame)) {
            return new DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.RND_BG_040));
        }
        if (!executionFrame.current().equals(execute.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), execute.player(), RuleId.EXEC_BG_010));
        }
        OrderId id = execute.order();
        if (!executionFrame.revealed().equals(Optional.of(id))) {
            return new DecideOutcome.Refused(new Rejection.OrderNotRevealed(id, RuleId.EXEC_BG_030));
        }
        Order order = state.orders().get(id);
        if (id.type() == OrderType.BUILD) {
            Optional<BuildStep> firstStep = BuildOrderQuery.firstReachableStep(state, id.owner(), order.planet());
            if (firstStep.isPresent()) {
                return new DecideOutcome.Decided(
                        List.of(new Event.BuildFrameOpened(id, order.planet(), firstStep.get())));
            }
        }
        PlayerId next = ExecutionTurnQuery.nextTurn(state, executionFrame.current(), Optional.of(id));
        return new DecideOutcome.Decided(List.of(
                new Event.OrderReturned(id, order.planet()),
                new Event.ExecutionTurnAdvanced(next)));
    }

    /**
     * {@code RuleId.BLD_BG_020} phase guard: legal only when a {@code Frame.BuildFrame} is open on
     * top of the stack (else {@code Rejection.NoBuildInProgress}), belonging to the acting player
     * (else {@code Rejection.NotYourTurn}, reading "current" off the {@code ExecutionFrame} the
     * build frame always sits directly above) and naming exactly the order it's open for (else
     * {@code Rejection.NoBuildInProgress}). {@code RuleId.BLD_BG_030}: if another sub-step is
     * still reachable after the frame's current one, emits {@code Event.BuildStepAdvanced}; if
     * none is, this was the order's last reachable sub-step, so it closes out exactly like a
     * non-Build {@code Command.ExecuteOrder} would — {@code Event.OrderReturned}/{@code
     * ExecutionTurnAdvanced}, computed via {@code ExecutionTurnQuery.nextTurn} the same way.
     */
    private static DecideOutcome decidePassBuildStep(GameState state, Command.PassBuildStep pass) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BuildFrame buildFrame)
                || !buildFrame.order().equals(pass.order())) {
            return new DecideOutcome.Refused(new Rejection.NoBuildInProgress(pass.order(), RuleId.BLD_BG_020));
        }
        Frame.ExecutionFrame executionFrame = (Frame.ExecutionFrame) stack.get(1);
        if (!executionFrame.current().equals(pass.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), pass.player(), RuleId.EXEC_BG_010));
        }
        Optional<BuildStep> next = BuildOrderQuery.nextReachableStep(
                state, pass.player(), buildFrame.planet(), buildFrame.step());
        if (next.isPresent()) {
            return new DecideOutcome.Decided(List.of(new Event.BuildStepAdvanced(pass.order(), next.get())));
        }
        PlayerId nextPlayer = ExecutionTurnQuery.nextTurn(state, pass.player(), Optional.of(pass.order()));
        return new DecideOutcome.Decided(List.of(
                new Event.OrderReturned(pass.order(), buildFrame.planet()),
                new Event.ExecutionTurnAdvanced(nextPlayer)));
    }

    /**
     * Same {@code RuleId.EXEC_BG_010} phase/turn guard and {@code Rejection.OrderNotRevealed}
     * gate as {@code decideExecuteOrder}: {@code take.order()} must be exactly the order already
     * revealed for {@code take.player()} ({@code EXEC-BG-050}, the voluntary form — obstruction,
     * {@code EXEC-BG-070}, is deferred, see {@code m4-build-order-plan.md}'s M4.7). Drawing itself
     * is always legal once that check passes: the deck running out (Galactic Conquest's
     * {@code VAR-BG-030} reshuffle) is variant/M12 scope, out of reach within M4. Computes the
     * round's next actor the same way {@code decideExecuteOrder} does and stamps it on
     * {@code Event.ExecutionTurnAdvanced}. The order was already revealed by a prior
     * {@code Command.RevealOrder}, so this command only emits the draw, the return, and the
     * advance — {@code EXEC-BG-050}'s "instead of executing a <em>revealed</em> order's ability"
     * is exactly this: the type is already public, the ability is simply never used.
     */
    private static DecideOutcome decideTakeEventCardOption(GameState state, Command.TakeEventCardOption take) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame executionFrame)) {
            return new DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.RND_BG_040));
        }
        if (!executionFrame.current().equals(take.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), take.player(), RuleId.EXEC_BG_010));
        }
        OrderId id = take.order();
        if (!executionFrame.revealed().equals(Optional.of(id))) {
            return new DecideOutcome.Refused(new Rejection.OrderNotRevealed(id, RuleId.EXEC_BG_030));
        }
        PlanetId planet = state.orders().get(id).planet();
        PlayerId next = ExecutionTurnQuery.nextTurn(state, executionFrame.current(), Optional.of(id));
        EventCardId card = state.eventDeck().get(0);
        return new DecideOutcome.Decided(List.of(
                new Event.EventCardDrawn(take.player(), card),
                new Event.OrderReturned(id, planet),
                new Event.ExecutionTurnAdvanced(next)));
    }

    /**
     * Whoever the flow stack is currently awaiting a placement from: the head of the current
     * {@code PlanningFrame}'s {@code pending} schedule, or — if no frame is on the stack yet —
     * the first player in {@code turnOrder}, whose placement pushes the frame ({@link Applier}).
     */
    private static PlayerId expectedPlacer(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty()) {
            return state.flow().turnOrder().get(0);
        }
        Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
        return frame.pending().get(0);
    }

    /**
     * How many of {@code player}'s tokens of {@code (type, special)} are currently placed (and
     * thus both the next {@code OrderId}'s index and, against {@code Catalog}'s per-pool token
     * counts, whether any are left to place — {@code RuleId.PLAN_BG_015}) — a pure count over
     * {@code state.orders()}, not a minted counter: order tokens return to a player's unused pile
     * once executed (leaving the map), so a freed index/slot is naturally reused by whichever
     * token is placed next. The normal and special pools of the same {@code type} are tracked
     * independently, since they're physically distinct tokens ({@link OrderId#special}).
     */
    private static int placedCount(GameState state, PlayerId player, OrderType type, boolean special) {
        return (int) state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player) && id.type() == type && id.special() == special)
                .count();
    }
}
