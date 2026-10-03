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
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.Optional;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * Execution-Phase order-resolution cycle's state transitions ({@code EXEC-BG-*}):
 * reveal, return, turn-advance, and Event-card draw.
 */
final class ExecutionApplier {

    private ExecutionApplier() {
    }

    /**
     * {@code RuleId.EXEC_BG_030}: installs the revealed order on the frame.
     * Gates legal {@code ExecuteOrder}/{@code TakeEventCardOption} commands.
     */
    static GameState applyOrderRevealed(GameState state, Event.OrderRevealed event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) stack.get(0);
        Frame.ExecutionFrame fresh = new Frame.ExecutionFrame(frame.current(), Optional.of(event.order()))
                .withRechargeDepletedThisPhase(frame.rechargeDepletedThisPhase());
        PVector<Frame> newStack = stack.with(0, fresh);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.EXEC_BG_030}/{@code RuleId.EXEC_BG_050}: removes the order from state
     * and pops it off its planet's stack. Also pops any open Build/Mobilize/Research frame for this
     * order. {@code RuleId.SPO_BW_035} (Brood War): when {@code event.toSpecialOrderPool()} is
     * set, also folds the returned token into {@code Player.specialOrderPool} instead of letting it
     * simply vanish back to unused supply — {@code decide} already judged this destination.
     */
    static GameState applyOrderReturned(GameState state, Event.OrderReturned event) {
        GameState afterBuildFrame = popMatchingBuildFrame(state, event.order());
        GameState afterMobilizeFrame = popMatchingMobilizeFrame(afterBuildFrame, event.order());
        GameState afterResearchFrame = popMatchingResearchFrame(afterMobilizeFrame, event.order());
        GameState afterToken = removeOrderToken(afterResearchFrame, event.order());
        return event.toSpecialOrderPool() ? addToSpecialOrderPool(afterToken, event.order()) : afterToken;
    }

    /** {@code RuleId.SPO_BW_035}: increments {@code order.owner()}'s {@code specialOrderPool} count for {@code order.type()}. */
    private static GameState addToSpecialOrderPool(GameState state, OrderId order) {
        Player player = state.players().get(order.owner());
        PMap<OrderType, Integer> pool = player.specialOrderPool();
        Integer current = pool.get(order.type());
        PMap<OrderType, Integer> updated = pool.plus(order.type(), (current == null ? 0 : current) + 1);
        Player newPlayer = Applier.withSpecialOrderPool(player, updated);
        return Applier.withPlayers(state, state.players().plus(order.owner(), newPlayer));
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
     * {@code RuleId.MOB_BG_020}: pops the top-of-stack {@code MobilizeFrame} if it matches the order.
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
     * {@code RuleId.RCH_BG_020}: pops the top-of-stack {@code ResearchFrame} if it matches the order.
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
     * (Decision D12) installs the reaction roster onto the current {@code Frame.ExecutionFrame},
     * gating {@code ExecuteOrder}/{@code TakeEventCardOption} until it drains.
     */
    static GameState applyOrderRevealReactionsOpened(GameState state, Event.OrderRevealReactionsOpened event) {
        return withPendingOrderRevealReactions(state, event.pending());
    }

    /**
     * (Decision D12) removes {@code event.player()} from the open reaction roster.
     */
    static GameState applyOrderRevealReactionDeclined(GameState state, Event.OrderRevealReactionDeclined event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) stack.get(0);
        PSet<PlayerId> remaining = frame.pendingOrderRevealReactions().minus(event.player());
        return withPendingOrderRevealReactions(state, remaining);
    }

    /**
     * (Decisions D8/D12, BW9.14 Maelstrom) removes {@code event.player()} from the open reaction
     * roster, exactly like {@link #applyOrderRevealReactionDeclined}, and additionally records him
     * on {@code Frame.ExecutionFrame.maelstromBlockers} for the rest of the revealed order's own
     * Move Units step.
     */
    static GameState applyMaelstromUsed(GameState state, Event.MaelstromUsed event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) stack.get(0);
        Frame.ExecutionFrame updated = frame
                .withPendingOrderRevealReactions(frame.pendingOrderRevealReactions().minus(event.player()))
                .withMaelstromBlockers(frame.maelstromBlockers().plus(event.player()));
        PVector<Frame> newStack = stack.with(0, updated);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    private static GameState withPendingOrderRevealReactions(GameState state, PSet<PlayerId> pending) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, frame.withPendingOrderRevealReactions(pending));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D13, BW5.3) folds {@code true} onto the open {@code
     * Frame.ExecutionFrame.starTreatedAsSpecial} — still on top of the stack at this instant, since
     * {@code decide} always emits this event ahead of the {@code BuildingStarted}/{@code
     * MobilizationStarted}/{@code ResearchStarted} that pushes a frame above it.
     */
    static GameState applyStarOrderTreatedAsSpecial(GameState state, Event.StarOrderTreatedAsSpecial event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, frame.withStarTreatedAsSpecial(true));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * ({@code LEAD-BW-050}, BW11: Deathblow) the same fold as {@link #applyStarOrderTreatedAsSpecial}
     * — {@code decide} emits this ahead of the frame push for the overriding type, so the {@code
     * Frame.ExecutionFrame} is still on top here.
     */
    static GameState applyOrderExecutedAsSpecialByLeadershipCard(
            GameState state, Event.OrderExecutedAsSpecialByLeadershipCard event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, frame.withStarTreatedAsSpecial(true));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * (Desperate Measures, BW11) discards the card and sets {@code Frame.ExecutionFrame
     * .starTreatedAsSpecial}, the flag {@code SpecialOrderQuery#returnsToSpecialOrderPool} reads to
     * send the revealed gold token back to unused ({@code RuleId.SPO_BW_035}).
     */
    static GameState applyDesperateMeasuresUsed(GameState state, Event.DesperateMeasuresUsed event) {
        GameState afterDiscard = Applier.withEventCards(state, state.eventCards().plus(
                event.card(), new EventCard(event.card(), new EventCardLocation.Discarded())));
        PVector<Frame> stack = afterDiscard.flow().stack();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, frame.withStarTreatedAsSpecial(true));
        Flow flow = afterDiscard.flow();
        return Applier.withFlow(afterDiscard, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.EXEC_BG_010}/{@code RuleId.EXEC_BG_080}: advances the Execution turn to the next player.
     */
    static GameState applyExecutionTurnAdvanced(GameState state, Event.ExecutionTurnAdvanced event) {
        return withExecutionFrameCurrent(state, event.next());
    }

    /**
     * Installs the next player on the ExecutionFrame, clearing revealed. {@code
     * rechargeDepletedThisPhase} ({@code RuleId.KEY_BW_270}) survives the turn advance verbatim —
     * see {@code Frame.ExecutionFrame}'s own Javadoc: it spans the whole Action Phase, not just one
     * player's turn.
     */
    private static GameState withExecutionFrameCurrent(GameState state, PlayerId next) {
        Frame.ExecutionFrame current = (Frame.ExecutionFrame) state.flow().stack().get(0);
        Frame.ExecutionFrame fresh = new Frame.ExecutionFrame(next, Optional.empty())
                .withRechargeDepletedThisPhase(current.rechargeDepletedThisPhase());
        PVector<Frame> newStack = state.flow().stack().with(0, fresh);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.EXEC_BG_060}: files the drawn card as DrawnUnread and pops it off the deck.
     */
    static GameState applyEventCardDrawn(GameState state, Event.EventCardDrawn event) {
        PVector<EventCardId> newDeck = state.eventDeck().minus(0);
        PMap<EventCardId, EventCard> newEventCards = state.eventCards().plus(
                event.card(), new EventCard(event.card(), new EventCardLocation.DrawnUnread(event.player())));
        return Applier.withEventDeck(Applier.withEventCards(state, newEventCards), newDeck);
    }
}
