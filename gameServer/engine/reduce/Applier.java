package engine.reduce;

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
import engine.state.Rng;
import java.util.Optional;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The deterministic fold: {@code state + event -> state'}, no rule evaluation, no I/O
 * (architecture.md §3.1). Owns every push/pop/rewrite of the {@link Flow#stack()}, keyed purely
 * on the event being folded and the prior {@link Flow} — {@code decide} only ever reads the
 * stack, never computes its next shape.
 */
public final class Applier {

    /** {@code RuleId.PLAN_BG_010}: each player places exactly four orders per round. */
    private static final int ORDERS_PER_PLAYER = 4;

    private Applier() {
    }

    public static GameState apply(GameState state, Event event) {
        GameState next = applyEvent(state, event);
        return event.rngAfter().map(rng -> withRng(next, rng)).orElse(next);
    }

    private static GameState applyEvent(GameState state, Event event) {
        return switch (event) {
            case Event.OrderPlaced placed -> applyOrderPlaced(state, placed);
            case Event.ExecutionPhaseBegan began -> applyExecutionPhaseBegan(state, began);
            case Event.OrderRevealed revealed -> applyOrderRevealed(state, revealed);
            case Event.OrderReturned returned -> applyOrderReturned(state, returned);
            case Event.ExecutionTurnAdvanced advanced -> applyExecutionTurnAdvanced(state, advanced);
            case Event.EventCardDrawn drawn -> applyEventCardDrawn(state, drawn);
            case Event.BuildFrameOpened opened -> applyBuildFrameOpened(state, opened);
            case Event.BuildStepAdvanced advanced -> applyBuildStepAdvanced(state, advanced);
        };
    }

    /**
     * Records the placed {@link Order} and appends it to the top of {@code planet}'s stack in
     * {@code orderStacks} ({@code RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}: new orders
     * always go on top, LIFO placement — a pure append, no height computation), and advances the
     * {@code PlanningFrame}'s pending schedule ({@code RuleId.PLAN_BG_020}'s clockwise cycling).
     * If the stack is empty, this is the round's first placement: pushes a fresh
     * {@code PlanningFrame} whose {@code pending} is the full {@code turnOrder × 4} schedule
     * ({@code RuleId.PLAN_BG_010}) minus the slot this placement just filled. If a
     * {@code PlanningFrame} is already on top, the placer (already validated by {@code decide} as
     * its {@code pending} head) is removed from it. This never pushes {@code Frame.ExecutionFrame}
     * itself, even when {@code pending} ends up empty — {@code decide} is the one that judges "the
     * round's last placement" and emits a separate {@code Event.ExecutionPhaseBegan} for
     * {@link #applyExecutionPhaseBegan} to fold (architecture.md §3.1); in real command processing
     * that event is always folded immediately after this one, in the same command's event list.
     */
    private static GameState applyOrderPlaced(GameState state, Event.OrderPlaced event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();

        PVector<PlayerId> pending;
        if (stack.isEmpty()) {
            pending = fullPlacementSchedule(flow.turnOrder()).minus(0);
        } else {
            Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
            pending = frame.pending().minus(0);
        }

        Frame.PlanningFrame newFrame = new Frame.PlanningFrame(pending);
        PVector<Frame> newStack = stack.isEmpty() ? stack.plus(0, newFrame) : stack.with(0, newFrame);

        OrderId id = event.id();
        PlanetId planet = event.planet();
        PMap<OrderId, Order> newOrders = state.orders().plus(id, new Order(id, planet));
        PVector<OrderId> existingStack = state.orderStacks().get(planet);
        PVector<OrderId> updatedStack =
                (existingStack == null ? TreePVector.<OrderId>empty() : existingStack).plus(id);
        PMap<PlanetId, PVector<OrderId>> newOrderStacks = state.orderStacks().plus(planet, updatedStack);

        return withOrderStacks(
                withOrders(
                        withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack)),
                        newOrders),
                newOrderStacks);
    }

    /**
     * Replaces the top of the flow stack with a fresh {@code Frame.ExecutionFrame} naming {@code
     * event.firstPlayer()} as current ({@code RuleId.EXEC_BG_010}) — {@code GameState}'s root
     * frame is always present, never an empty stack, so this transitions in place rather than
     * popping to nothing. Purely mechanical: the judgment that Execution begins was already made
     * by {@code decide} when it emitted this event (architecture.md §3.1).
     */
    private static GameState applyExecutionPhaseBegan(GameState state, Event.ExecutionPhaseBegan event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame executionFrame = new Frame.ExecutionFrame(event.firstPlayer(), Optional.empty());
        PVector<Frame> newStack = stack.isEmpty() ? stack.plus(0, executionFrame) : stack.with(0, executionFrame);
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Installs {@code event.order()} as {@code Frame.ExecutionFrame.revealed} for the current
     * player — the gate that makes {@code Command.ExecuteOrder}/{@code TakeEventCardOption} legal
     * for exactly this order and nothing else ({@code RuleId.EXEC_BG_030}). Does not otherwise
     * touch {@code GameState.orders}/{@code orderStacks}: the order stays top-of-stack and in
     * progress until a later {@link #applyOrderReturned}. Never itself pushes {@code
     * Frame.BuildFrame} — that only happens once {@code Command.ExecuteOrder} actually commits to
     * executing (see {@link #applyBuildFrameOpened}), since the Event-card option must still be
     * reachable after the type is public.
     */
    private static GameState applyOrderRevealed(GameState state, Event.OrderRevealed event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.ExecutionFrame(frame.current(), Optional.of(event.order())));
        Flow flow = state.flow();
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Removes the returned order from {@code GameState.orders} and pops it off {@code planet}'s
     * stack in {@code orderStacks} ({@code RuleId.EXEC_BG_030}/{@code RuleId.EXEC_BG_050}: the
     * token "returns to the play area", revealing the next order below) — always folded after the
     * matching {@link #applyOrderRevealed}, possibly with an {@link #applyEventCardDrawn} in
     * between for the voluntary-forfeiture case. Also pops a {@code Frame.BuildFrame} for this
     * same order if one is open on top of the stack ({@code RuleId.BLD_BG_030}) — mechanically, by
     * id match alone, regardless of which sub-step the frame had reached; a Build order can only
     * ever return once its frame (if any was ever opened) has nothing reachable left.
     */
    private static GameState applyOrderReturned(GameState state, Event.OrderReturned event) {
        return removeOrderToken(popMatchingBuildFrame(state, event.order()), event.order());
    }

    /**
     * Pushes {@code Frame.BuildFrame(event.step(), event.order(), event.planet())} above whatever
     * frame is currently on top ({@code RuleId.BLD_BG_020}) — {@code decide} already computed
     * {@code step} as the order's first reachable sub-step (architecture.md §3.1); this is a
     * mechanical push, never a re-derivation.
     */
    private static GameState applyBuildFrameOpened(GameState state, Event.BuildFrameOpened event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.plus(0, new Frame.BuildFrame(event.step(), event.order(), event.planet()));
        Flow flow = state.flow();
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Replaces the open {@code Frame.BuildFrame}'s {@code step} with {@code event.step()} ({@code
     * RuleId.BLD_BG_030}) — {@code decide} already computed it as the next reachable sub-step
     * (architecture.md §3.1); this is a mechanical install, never a re-derivation.
     */
    private static GameState applyBuildStepAdvanced(GameState state, Event.BuildStepAdvanced event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(event.step(), frame.order(), frame.planet()));
        Flow flow = state.flow();
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /** Pops the top-of-stack {@code Frame.BuildFrame} if (and only if) it belongs to {@code order}. */
    private static GameState popMatchingBuildFrame(GameState state, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BuildFrame buildFrame)
                || !buildFrame.order().equals(order)) {
            return state;
        }
        Flow flow = state.flow();
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.minus(0)));
    }

    /**
     * Installs {@code event.next()} as {@code Frame.ExecutionFrame.current}, clearing {@code
     * revealed} back to empty — {@code decide} already computed "who's next" ({@code
     * RuleId.EXEC_BG_010}/{@code RuleId.EXEC_BG_080}), so this is a mechanical install, never a
     * query call (architecture.md §3.1). Shared by every way an order's turn concludes — real
     * execution and voluntary Event-card forfeiture alike.
     */
    private static GameState applyExecutionTurnAdvanced(GameState state, Event.ExecutionTurnAdvanced event) {
        return withExecutionFrameCurrent(state, event.next());
    }

    /**
     * Files {@code event.card()} into {@code GameState.eventCards} at {@code
     * EventCardLocation.DrawnUnread(event.player())} ({@code RuleId.EXEC_BG_060}), popping it off
     * the top of {@code eventDeck}. Never touches {@code orders}/{@code orderStacks} or {@code
     * Frame.ExecutionFrame} itself — those are the separate {@link #applyOrderReturned}/
     * {@link #applyExecutionTurnAdvanced} folds, whether or not this draw is accompanied by an
     * order forfeiture.
     */
    private static GameState applyEventCardDrawn(GameState state, Event.EventCardDrawn event) {
        PVector<EventCardId> newDeck = state.eventDeck().minus(0);
        PMap<EventCardId, EventCard> newEventCards = state.eventCards().plus(
                event.card(), new EventCard(event.card(), new EventCardLocation.DrawnUnread(event.player())));
        return withEventDeck(withEventCards(state, newEventCards), newDeck);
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
        return withOrderStacks(withOrders(state, newOrders), newOrderStacks);
    }

    /**
     * Installs {@code next} as {@code Frame.ExecutionFrame.current} with {@code revealed} cleared
     * to empty, replacing whatever frame is currently on top. {@code decide} is always the one
     * that computed {@code next} (architecture.md §3.1); this is purely mechanical, never
     * re-deriving it via a query.
     */
    private static GameState withExecutionFrameCurrent(GameState state, PlayerId next) {
        PVector<Frame> newStack = state.flow().stack().with(0, new Frame.ExecutionFrame(next, Optional.empty()));
        Flow flow = state.flow();
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /** The flattened, repeating clockwise cycle of every placement in the round ({@code RuleId.PLAN_BG_020}). */
    private static PVector<PlayerId> fullPlacementSchedule(PVector<PlayerId> turnOrder) {
        PVector<PlayerId> schedule = TreePVector.empty();
        for (int cycle = 0; cycle < ORDERS_PER_PLAYER; cycle++) {
            for (PlayerId player : turnOrder) {
                schedule = schedule.plus(player);
            }
        }
        return schedule;
    }

    private static GameState withFlow(GameState state, Flow flow) {
        return new GameState(
                flow,
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    private static GameState withOrders(GameState state, PMap<OrderId, Order> orders) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                orders,
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    private static GameState withOrderStacks(GameState state, PMap<PlanetId, PVector<OrderId>> orderStacks) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                orderStacks,
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    private static GameState withEventCards(GameState state, PMap<EventCardId, EventCard> eventCards) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                eventCards,
                state.eventDeck());
    }

    private static GameState withEventDeck(GameState state, PVector<EventCardId> eventDeck) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                eventDeck);
    }

    private static GameState withRng(GameState state, Rng rng) {
        return new GameState(
                state.flow(),
                rng,
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }
}
