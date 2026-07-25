package engine.reduce.applier;

import engine.event.Event;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.Optional;
import org.pcollections.PMap;
import org.pcollections.PVector;

/**
 * The Execution-Phase order-resolution cycle's state transitions ({@code EXEC-BG-*}): reveal,
 * return, turn-advance, and the Event-card draw. See {@code engine.reduce.decider.ExecutionDecider}
 * for the rule evaluation these events already passed — this class only ever installs what the
 * event already carries (docs/architecture.md §3.1). The Execution-to-Regrouping handoff itself
 * ({@code Event.RegroupingPhaseBegan}) folds in {@link RegroupingApplier} alongside the rest of
 * the Regrouping Phase's own transitions (M5.3).
 */
final class ExecutionApplier {

    private ExecutionApplier() {
    }

    /**
     * Installs {@code event.order()} as {@code Frame.ExecutionFrame.revealed} for the current
     * player — the gate that makes {@code Command.ExecuteOrder}/{@code TakeEventCardOption} legal
     * for exactly this order and nothing else ({@code RuleId.EXEC_BG_030}). Does not otherwise
     * touch {@code GameState.orders}/{@code orderStacks}: the order stays top-of-stack and in
     * progress until a later {@link #applyOrderReturned}. Never itself pushes {@code
     * Frame.BuildFrame} — that only happens once {@code Command.ExecuteOrder} actually commits to
     * executing (see {@link BuildApplier#applyBuildingStarted}), since the Event-card option must
     * still be reachable after the type is public.
     */
    static GameState applyOrderRevealed(GameState state, Event.OrderRevealed event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.ExecutionFrame(frame.current(), Optional.of(event.order())));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Removes the returned order from {@code GameState.orders} and pops it off {@code planet}'s
     * stack in {@code orderStacks} ({@code RuleId.EXEC_BG_030}/{@code RuleId.EXEC_BG_050}: the
     * token "returns to the play area", revealing the next order below) — always folded after the
     * matching {@link #applyOrderRevealed}, possibly with an {@link #applyEventCardDrawn} in
     * between for the voluntary-forfeiture case. Also pops a {@code Frame.BuildFrame}, {@code
     * Frame.MobilizeFrame} (M7.1), or {@code Frame.ResearchFrame} (M10.2) for this same order if
     * one is open on top of the stack ({@code RuleId.BLD_BG_030}/{@code RuleId.MOB_BG_020}/{@code
     * RCH_BG_020}) — mechanically, by id match alone, regardless of which sub-step the frame had
     * reached; a Build, Mobilize, or Research order can only ever return once its frame (if any was
     * ever opened) has nothing reachable left.
     */
    static GameState applyOrderReturned(GameState state, Event.OrderReturned event) {
        GameState afterBuildFrame = popMatchingBuildFrame(state, event.order());
        GameState afterMobilizeFrame = popMatchingMobilizeFrame(afterBuildFrame, event.order());
        GameState afterResearchFrame = popMatchingResearchFrame(afterMobilizeFrame, event.order());
        return removeOrderToken(afterResearchFrame, event.order());
    }

    /** Pops the top-of-stack {@code Frame.BuildFrame} if (and only if) it belongs to {@code order}. */
    private static GameState popMatchingBuildFrame(GameState state, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BuildFrame buildFrame)
                || !buildFrame.order().equals(order)) {
            return state;
        }
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.minus(0)));
    }

    /**
     * Pops the top-of-stack {@code Frame.MobilizeFrame} if (and only if) it belongs to {@code
     * order} ({@code RuleId.MOB_BG_020}, M7.1) — the Mobilize-order counterpart of {@link
     * #popMatchingBuildFrame}; the two are mutually exclusive (an order has exactly one type), so
     * chaining both checks in {@link #applyOrderReturned} is safe regardless of order.
     */
    private static GameState popMatchingMobilizeFrame(GameState state, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.MobilizeFrame mobilizeFrame)
                || !mobilizeFrame.order().equals(order)) {
            return state;
        }
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.minus(0)));
    }

    /**
     * Pops the top-of-stack {@code Frame.ResearchFrame} if (and only if) it belongs to {@code
     * order} ({@code RuleId.RCH_BG_020}, M10.2) — the Research-order counterpart of {@link
     * #popMatchingBuildFrame}/{@link #popMatchingMobilizeFrame}; mutually exclusive with both (an
     * order has exactly one type), so chaining all three in {@link #applyOrderReturned} is safe
     * regardless of order.
     */
    private static GameState popMatchingResearchFrame(GameState state, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ResearchFrame researchFrame)
                || !researchFrame.order().equals(order)) {
            return state;
        }
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.minus(0)));
    }

    /**
     * Removes {@code id} from {@code GameState.orders} and pops it off its planet's
     * {@code orderStacks} entry — the token "returns to the play area", revealing the next order
     * below (if any). Shared by {@code OrderReturned} ({@code RuleId.EXEC_BG_030}) and the
     * Event-card option's voluntary form ({@code RuleId.EXEC_BG_050}).
     */
    private static GameState removeOrderToken(GameState state, OrderId id) {
        PlanetId planet = state.orders().get(id).planet();
        PMap<OrderId, Order> newOrders = state.orders().minus(id);
        PVector<OrderId> existingStack = state.orderStacks().get(planet);
        PVector<OrderId> updatedStack = existingStack.minus(existingStack.size() - 1);
        PMap<PlanetId, PVector<OrderId>> newOrderStacks = state.orderStacks().plus(planet, updatedStack);
        return Applier.withOrderStacks(Applier.withOrders(state, newOrders), newOrderStacks);
    }

    /**
     * Installs {@code event.next()} as {@code Frame.ExecutionFrame.current}, clearing {@code
     * revealed} back to empty — {@code decide} already computed "who's next" ({@code
     * RuleId.EXEC_BG_010}/{@code RuleId.EXEC_BG_080}), so this is a mechanical install, never a
     * query call (docs/architecture.md §3.1). Shared by every way an order's turn concludes — real
     * execution and voluntary Event-card forfeiture alike.
     */
    static GameState applyExecutionTurnAdvanced(GameState state, Event.ExecutionTurnAdvanced event) {
        return withExecutionFrameCurrent(state, event.next());
    }

    /**
     * Installs {@code next} as {@code Frame.ExecutionFrame.current} with {@code revealed} cleared
     * to empty, replacing whatever frame is currently on top. {@code decide} is always the one
     * that computed {@code next} (docs/architecture.md §3.1); this is purely mechanical, never
     * re-deriving it via a query.
     */
    private static GameState withExecutionFrameCurrent(GameState state, PlayerId next) {
        PVector<Frame> newStack = state.flow().stack().with(0, new Frame.ExecutionFrame(next, Optional.empty()));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Files {@code event.card()} into {@code GameState.eventCards} at {@code
     * EventCardLocation.DrawnUnread(event.player())} ({@code RuleId.EXEC_BG_060}), popping it off
     * the top of {@code eventDeck}. Never touches {@code orders}/{@code orderStacks} or {@code
     * Frame.ExecutionFrame} itself — those are the separate {@link #applyOrderReturned}/
     * {@link #applyExecutionTurnAdvanced} folds, whether or not this draw is accompanied by an
     * order forfeiture.
     */
    static GameState applyEventCardDrawn(GameState state, Event.EventCardDrawn event) {
        PVector<EventCardId> newDeck = state.eventDeck().minus(0);
        PMap<EventCardId, EventCard> newEventCards = state.eventCards().plus(
                event.card(), new EventCard(event.card(), new EventCardLocation.DrawnUnread(event.player())));
        return Applier.withEventDeck(Applier.withEventCards(state, newEventCards), newDeck);
    }
}
