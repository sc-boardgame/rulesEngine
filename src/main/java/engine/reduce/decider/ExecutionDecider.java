package engine.reduce.decider;

import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.BuildOrderQuery;
import engine.query.ExecutionTurnQuery;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * The Execution-Phase order-resolution cycle ({@code EXEC-BG-*}): reveal, execute (or defer to
 * the Event-card option), and the shared turn-advance tail every one of those three commands
 * hands off to when an order is done. {@link BuildDecider} reuses {@link #returnOrderAndAdvance}
 * for the same tail once a Build order's last reachable sub-step closes out — the turn cycle is
 * an Execution-Phase concept regardless of which command triggers its next step.
 */
final class ExecutionDecider {

    private ExecutionDecider() {
    }

    /**
     * The shared precondition every Execution-Phase command needs when it requires the {@code
     * Frame.ExecutionFrame} to sit directly on top of the stack (unlike {@code
     * Decider.destroyPrecondition}, which deliberately scans past an open {@code
     * Frame.BuildFrame}): the phase must be underway at all ({@code RuleId.RND_BG_040}), and the
     * acting player must be {@code Frame.ExecutionFrame.current} ({@code RuleId.EXEC_BG_010}).
     */
    private sealed interface TurnCheck {
        record Ok(Frame.ExecutionFrame frame) implements TurnCheck {
        }

        record Refused(Rejection rejection) implements TurnCheck {
        }
    }

    private static TurnCheck currentPlayerExecutionFrame(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame executionFrame)) {
            return new TurnCheck.Refused(new Rejection.WrongPhase(RuleId.RND_BG_040));
        }
        if (!executionFrame.current().equals(player)) {
            return new TurnCheck.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), player, RuleId.EXEC_BG_010));
        }
        return new TurnCheck.Ok(executionFrame);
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
    static Decider.DecideOutcome decideRevealOrder(GameState state, Command.RevealOrder reveal) {
        TurnCheck check = currentPlayerExecutionFrame(state, reveal.player());
        if (check instanceof TurnCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ExecutionFrame executionFrame = ((TurnCheck.Ok) check).frame();
        if (executionFrame.revealed().isPresent()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.OrderAlreadyRevealed(executionFrame.revealed().get(), RuleId.EXEC_BG_030));
        }
        OrderId id = reveal.order();
        if (!id.owner().equals(reveal.player()) || !ExecutionTurnQuery.isTopOfStack(state, id)) {
            return new Decider.DecideOutcome.Refused(new Rejection.OrderNotRevealable(id, RuleId.EXEC_BG_020));
        }
        Order order = state.orders().get(id);
        return new Decider.DecideOutcome.Decided(List.of(new Event.OrderRevealed(id, order.planet())));
    }

    /**
     * {@code RuleId.EXEC_BG_010} phase/turn guard, then {@code Rejection.OrderNotRevealed} unless
     * {@code execute.order()} is exactly the order already revealed for {@code execute.player()}
     * ({@code RuleId.EXEC_BG_030}: an order must be revealed before it can be resolved). A Build
     * order ({@code RuleId.BLD_BG_020}) with at least one reachable sub-step instead commits to
     * building: emits only {@code Event.BuildingStarted}, leaving the order revealed and in
     * progress rather than returning it immediately. A Mobilize order ({@code RuleId.MOB_BG_010}/
     * {@code MOB_BG_020}, M7.1) is the same shape but unconditional — Move Units is always
     * reachable — so it always commits, emitting only {@code Event.MobilizationStarted}. Every
     * other case — Research, or a Build order with neither a friendly base nor unit at all
     * ({@code RuleId.BLD_BG_070}) — computes the round's next actor via {@code
     * ExecutionTurnQuery.nextTurn} (treating {@code id} as already gone) and stamps it on the
     * turn-advance event, the ordinary no-op shape — {@code decide}, not {@code Applier}, judges
     * "who's next" (docs/architecture.md §3.1).
     */
    static Decider.DecideOutcome decideExecuteOrder(GameState state, Command.ExecuteOrder execute) {
        TurnCheck check = currentPlayerExecutionFrame(state, execute.player());
        if (check instanceof TurnCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ExecutionFrame executionFrame = ((TurnCheck.Ok) check).frame();
        OrderId id = execute.order();
        if (!executionFrame.revealed().equals(Optional.of(id))) {
            return new Decider.DecideOutcome.Refused(new Rejection.OrderNotRevealed(id, RuleId.EXEC_BG_030));
        }
        Order order = state.orders().get(id);
        if (id.type() == OrderType.BUILD) {
            Optional<BuildStep> firstStep = BuildOrderQuery.firstReachableStep(state, id.owner(), order.planet());
            if (firstStep.isPresent()) {
                return new Decider.DecideOutcome.Decided(
                        List.of(new Event.BuildingStarted(id, order.planet(), firstStep.get())));
            }
        } else if (id.type() == OrderType.MOBILIZE) {
            return new Decider.DecideOutcome.Decided(
                    List.of(new Event.MobilizationStarted(id, order.planet())));
        }
        return new Decider.DecideOutcome.Decided(
                returnOrderAndAdvance(state, executionFrame.current(), id, order.planet(), List.of()));
    }

    /**
     * Same {@code RuleId.EXEC_BG_010} phase/turn guard and {@code Rejection.OrderNotRevealed}
     * gate as {@code decideExecuteOrder}: {@code take.order()} must be exactly the order already
     * revealed for {@code take.player()} ({@code EXEC-BG-050}, the voluntary form — obstruction,
     * {@code EXEC-BG-070}, is deferred, see {@code docs/plans/m4-build-order-plan.md}'s M4.7). Drawing itself
     * is always legal once that check passes: the deck running out (Galactic Conquest's
     * {@code VAR-BG-030} reshuffle) is variant/M12 scope, out of reach within M4. Computes the
     * round's next actor the same way {@code decideExecuteOrder} does and stamps it on
     * {@code Event.ExecutionTurnAdvanced}. The order was already revealed by a prior
     * {@code Command.RevealOrder}, so this command only emits the draw, the return, and the
     * advance — {@code EXEC-BG-050}'s "instead of executing a <em>revealed</em> order's ability"
     * is exactly this: the type is already public, the ability is simply never used.
     */
    static Decider.DecideOutcome decideTakeEventCardOption(GameState state, Command.TakeEventCardOption take) {
        TurnCheck check = currentPlayerExecutionFrame(state, take.player());
        if (check instanceof TurnCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ExecutionFrame executionFrame = ((TurnCheck.Ok) check).frame();
        OrderId id = take.order();
        if (!executionFrame.revealed().equals(Optional.of(id))) {
            return new Decider.DecideOutcome.Refused(new Rejection.OrderNotRevealed(id, RuleId.EXEC_BG_030));
        }
        PlanetId planet = state.orders().get(id).planet();
        EventCardId card = state.eventDeck().get(0);
        return new Decider.DecideOutcome.Decided(returnOrderAndAdvance(
                state, executionFrame.current(), id, planet, List.of(new Event.EventCardDrawn(take.player(), card))));
    }

    /**
     * The shared tail every order-resolving Execution-Phase command needs: return {@code id} (with
     * any {@code leading} events, e.g. {@code EventCardDrawn}, ahead of it), then either end the
     * phase ({@code Event.RegroupingPhaseBegan}, {@code RuleId.RND_BG_020}) if {@code id} was the
     * last order anywhere, or hand the turn to whoever's next ({@code
     * Event.ExecutionTurnAdvanced}) via {@code ExecutionTurnQuery.nextTurn} — {@code decide}, not
     * {@code Applier}, judges "who's next" (docs/architecture.md §3.1). Shared with {@link
     * BuildDecider}, which reaches this same tail once a Build order's last reachable sub-step
     * closes out.
     */
    static List<Event> returnOrderAndAdvance(
            GameState state, PlayerId currentPlayer, OrderId id, PlanetId planet, List<Event> leading) {
        List<Event> events = new ArrayList<>(leading);
        events.add(new Event.OrderReturned(id, planet));
        if (isLastOrderOfExecutionPhase(state, id)) {
            events.add(new Event.RegroupingPhaseBegan());
        } else {
            events.add(new Event.ExecutionTurnAdvanced(
                    ExecutionTurnQuery.nextTurn(state, currentPlayer, Optional.of(id))));
        }
        return events;
    }

    /**
     * {@code RuleId.RND_BG_020}: whether {@code returning} is the very last order left anywhere in {@code
     * state.orders()} — i.e. this order's return ends the Execution Phase outright, rather than
     * merely handing the turn to another player. {@code decide} checks this on the pre-fold state,
     * the same "judge on what's about to change" timing {@code ExecutionTurnQuery.nextTurn} already
     * uses for {@code removing}. Package-private: {@code Decider}'s own elimination-driven forced
     * discard ({@code RuleId.WIN_BG_100}, M5.7) needs this exact same check when it force-returns an
     * eliminated player's reachable order.
     */
    static boolean isLastOrderOfExecutionPhase(GameState state, OrderId returning) {
        return state.orders().size() == 1 && state.orders().containsKey(returning);
    }
}
