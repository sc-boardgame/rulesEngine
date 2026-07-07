package engine.reduce;

import engine.event.Event;
import engine.query.RoundQuery;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.BuildingType;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.Rng;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.Optional;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The deterministic fold: {@code state + event -> state'}, no rule evaluation, no I/O
 * (docs/architecture.md §3.1). Owns every push/pop/rewrite of the {@link Flow#stack()}, keyed purely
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
            case Event.BuildingStarted started -> applyBuildingStarted(state, started);
            case Event.BuildStepAdvanced advanced -> applyBuildStepAdvanced(state, advanced);
            case Event.WorkersBuilt built -> applyWorkersBuilt(state, built);
            case Event.TransportBuilt built -> applyTransportBuilt(state, built);
            case Event.UnitBuilt built -> applyUnitBuilt(state, built);
            case Event.BaseBuilt built -> applyBaseBuilt(state, built);
            case Event.BuildingPurchased purchased -> applyBuildingPurchased(state, purchased);
            case Event.ModulePurchased purchased -> applyModulePurchased(state, purchased);
            case Event.UnitDestroyed destroyed -> applyUnitDestroyed(state, destroyed);
            case Event.BaseDestroyed destroyed -> applyBaseDestroyed(state, destroyed);
            case Event.TransportDestroyed destroyed -> applyTransportDestroyed(state, destroyed);
            case Event.RegroupingPhaseBegan began -> applyRegroupingPhaseBegan(state, began);
            case Event.RegroupingStepAdvanced advanced -> applyRegroupingStepAdvanced(state, advanced);
        };
    }

    /**
     * Records the placed {@link Order} and appends it to the top of {@code planet}'s stack in
     * {@code orderStacks} ({@code RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}: new orders
     * always go on top, LIFO placement — a pure append, no height computation), and advances the
     * {@code PlanningFrame}'s pending schedule ({@code RuleId.PLAN_BG_020}'s clockwise cycling).
     * If the stack is empty, this is the round's first placement: pushes a fresh
     * {@code PlanningFrame} whose {@code pending} is the full {@code seatingOrder × 4} schedule
     * ({@code RuleId.PLAN_BG_010}), {@code seatingOrder} being {@code turnOrder} rotated to begin
     * at {@code Flow.firstPlayer} ({@link engine.query.RoundQuery#seatingOrder}), minus the slot
     * this placement just filled. If a
     * {@code PlanningFrame} is already on top, the placer (already validated by {@code decide} as
     * its {@code pending} head) is removed from it. This never pushes {@code Frame.ExecutionFrame}
     * itself, even when {@code pending} ends up empty — {@code decide} is the one that judges "the
     * round's last placement" and emits a separate {@code Event.ExecutionPhaseBegan} for
     * {@link #applyExecutionPhaseBegan} to fold (docs/architecture.md §3.1); in real command processing
     * that event is always folded immediately after this one, in the same command's event list.
     */
    private static GameState applyOrderPlaced(GameState state, Event.OrderPlaced event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();

        PVector<PlayerId> pending;
        if (stack.isEmpty()) {
            pending = fullPlacementSchedule(RoundQuery.seatingOrder(state)).minus(0);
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
     * by {@code decide} when it emitted this event (docs/architecture.md §3.1).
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
     * executing (see {@link #applyBuildingStarted}), since the Event-card option must still be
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
     * {@code step} as the order's first reachable sub-step (docs/architecture.md §3.1); this is a
     * mechanical push, never a re-derivation.
     */
    private static GameState applyBuildingStarted(GameState state, Event.BuildingStarted event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.plus(0,
                new Frame.BuildFrame(event.step(), event.order(), event.planet(), 0, false, false, false));
        Flow flow = state.flow();
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Replaces the open {@code Frame.BuildFrame}'s {@code step} with {@code event.step()} ({@code
     * RuleId.BLD_BG_030}) — {@code decide} already computed it as the next reachable sub-step
     * (docs/architecture.md §3.1); this is a mechanical install, never a re-derivation. The frame's
     * per-order tallies carry over unchanged.
     */
    private static GameState applyBuildStepAdvanced(GameState state, Event.BuildStepAdvanced event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                event.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), frame.baseBuilt(), frame.buildingPurchased(), frame.modulePurchased()));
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
     * {@code RuleId.BLD_BG_080}: folds {@code event.payments()} via {@link
     * ResourcePaymentApplier}, then places {@code event.count()} brand-new workers directly into
     * {@code WorkerPool.unavailable} (already spent this round) — a separate mutation from the
     * payment fold, since the payment moves <em>existing</em> workers between pool buckets while
     * these are freshly built ones with no prior bucket at all.
     */
    private static GameState applyWorkersBuilt(GameState state, Event.WorkersBuilt event) {
        PlayerId owner = event.order().owner();
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments());
        Player player = afterPayment.players().get(owner);
        WorkerPool pool = player.workerPool();
        WorkerPool updatedPool = new WorkerPool(pool.available(), pool.unavailable() + event.count(), pool.working());
        return withPlayers(afterPayment, afterPayment.players().plus(owner, withWorkerPool(player, updatedPool)));
    }

    /**
     * {@code RuleId.BLD_BG_090}: folds {@code event.payments()}, then installs the new {@link
     * Transport} on {@code event.route()} — {@code decide} already minted {@code
     * event.transport()}'s id (docs/architecture.md §4 principle 2).
     */
    private static GameState applyTransportBuilt(GameState state, Event.TransportBuilt event) {
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, event.order().owner(), event.payments());
        PMap<TransportId, Transport> transports =
                afterPayment.transports().plus(event.transport(), new Transport(event.transport(), event.route()));
        return withTransports(afterPayment, transports);
    }

    /**
     * {@code RuleId.BLD_BG_110}: folds {@code event.payments()}, installs the new {@link Unit} in
     * {@code event.areaIndex()} of {@code event.planet()}, and installs {@code
     * event.unitsBuiltThisOrder()} onto the open {@code Frame.BuildFrame.unitsBuilt} — {@code
     * decide} already computed both the unit's id and the running tally (docs/architecture.md §3.1).
     */
    private static GameState applyUnitBuilt(GameState state, Event.UnitBuilt event) {
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, event.order().owner(), event.payments());
        Unit unit = new Unit(event.unit(), event.order().owner(), event.planet(), event.areaIndex());
        GameState afterUnit = withUnits(afterPayment, afterPayment.units().plus(event.unit(), unit));

        PVector<Frame> stack = afterUnit.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                event.unitsBuiltThisOrder(), frame.baseBuilt(), frame.buildingPurchased(), frame.modulePurchased()));
        Flow flow = afterUnit.flow();
        return withFlow(afterUnit, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.BLD_BG_120}: folds {@code event.payments()}, installs the new {@link Base} in
     * {@code event.areaIndex()} of {@code event.planet()}, and marks the open {@code
     * Frame.BuildFrame.baseBuilt = true} ({@code RuleId.BLD_BG_120}'s at-most-one-per-order cap).
     */
    private static GameState applyBaseBuilt(GameState state, Event.BaseBuilt event) {
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, event.order().owner(), event.payments());
        Base base = new Base(event.base(), event.planet(), event.areaIndex());
        GameState afterBase = withBases(afterPayment, afterPayment.bases().plus(event.base(), base));

        PVector<Frame> stack = afterBase.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), true, frame.buildingPurchased(), frame.modulePurchased()));
        Flow flow = afterBase.flow();
        return withFlow(afterBase, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.BLD_BG_150}/{@code BLD_BG_160}: folds {@code event.payments()}, installs
     * {@code event.level()} into {@code Player.buildingLevels.get(event.track())} (applying to all
     * of the owner's bases, present and future, per {@code RuleId.BLD_BG_160} — a {@code Player}
     * fact, never per-{@code Base}), and marks the open {@code Frame.BuildFrame.buildingPurchased
     * = true}. {@code decide} already looked up {@code track}/{@code level} from the catalog
     * (docs/architecture.md §3.1); this never re-derives them.
     */
    private static GameState applyBuildingPurchased(GameState state, Event.BuildingPurchased event) {
        PlayerId owner = event.order().owner();
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments());
        Player player = afterPayment.players().get(owner);
        Player updatedPlayer = withBuildingLevels(player, player.buildingLevels().plus(event.track(), event.level()));
        GameState afterPurchase =
                withPlayers(afterPayment, afterPayment.players().plus(owner, updatedPlayer));

        PVector<Frame> stack = afterPurchase.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), frame.baseBuilt(), true, frame.modulePurchased()));
        Flow flow = afterPurchase.flow();
        return withFlow(afterPurchase, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.BLD_BG_150}: folds {@code event.payments()}, increments {@code
     * Player.moduleCounts.get(event.module().type())} by one, and marks the open {@code
     * Frame.BuildFrame.modulePurchased = true}. {@code RuleId.MOD_BG_020}'s Supply build-limit
     * bump is a derived read over this count ({@code engine.query.ConstructionQuery}), not
     * separately stored.
     */
    private static GameState applyModulePurchased(GameState state, Event.ModulePurchased event) {
        PlayerId owner = event.order().owner();
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments());
        Player player = afterPayment.players().get(owner);
        ModuleType type = event.module().type();
        Integer existing = player.moduleCounts().get(type);
        int updatedCount = (existing == null ? 0 : existing) + 1;
        Player updatedPlayer = withModuleCounts(player, player.moduleCounts().plus(type, updatedCount));
        GameState afterPurchase =
                withPlayers(afterPayment, afterPayment.players().plus(owner, updatedPlayer));

        PVector<Frame> stack = afterPurchase.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), frame.baseBuilt(), frame.buildingPurchased(), true));
        Flow flow = afterPurchase.flow();
        return withFlow(afterPurchase, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.UNIT_BG_070}: removes {@code event.unit()} from {@code GameState.units()} —
     * not tied to any order or {@code Frame}, so nothing else in state changes.
     */
    private static GameState applyUnitDestroyed(GameState state, Event.UnitDestroyed event) {
        return withUnits(state, state.units().minus(event.unit()));
    }

    /** {@code RuleId.UNIT_BG_070}: removes {@code event.base()} from {@code GameState.bases()}. */
    private static GameState applyBaseDestroyed(GameState state, Event.BaseDestroyed event) {
        return withBases(state, state.bases().minus(event.base()));
    }

    /** {@code RuleId.UNIT_BG_070}: removes {@code event.transport()} from {@code GameState.transports()}. */
    private static GameState applyTransportDestroyed(GameState state, Event.TransportDestroyed event) {
        return withTransports(state, state.transports().minus(event.transport()));
    }

    /**
     * Replaces the top of the flow stack with a fresh {@code Frame.RegroupingFrame} at its first
     * step ({@code RuleId.REGR_BG_010}) — mirrors {@link #applyExecutionPhaseBegan}'s shape exactly.
     * Purely mechanical: the judgment that the Execution Phase's last order just returned was
     * already made by {@code decide} when it emitted this event (docs/architecture.md §3.1).
     */
    private static GameState applyRegroupingPhaseBegan(GameState state, Event.RegroupingPhaseBegan event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame regroupingFrame = new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS);
        PVector<Frame> newStack = stack.isEmpty() ? stack.plus(0, regroupingFrame) : stack.with(0, regroupingFrame);
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Replaces the open {@code Frame.RegroupingFrame}'s {@code step} with {@code event.step()}
     * ({@code RuleId.REGR_BG_010}) — mirrors {@link #applyBuildStepAdvanced}'s shape; {@code decide}
     * already computed the next step, so this is a mechanical install, never a re-derivation.
     */
    private static GameState applyRegroupingStepAdvanced(GameState state, Event.RegroupingStepAdvanced event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.with(0, new Frame.RegroupingFrame(event.step()));
        Flow flow = state.flow();
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Installs {@code event.next()} as {@code Frame.ExecutionFrame.current}, clearing {@code
     * revealed} back to empty — {@code decide} already computed "who's next" ({@code
     * RuleId.EXEC_BG_010}/{@code RuleId.EXEC_BG_080}), so this is a mechanical install, never a
     * query call (docs/architecture.md §3.1). Shared by every way an order's turn concludes — real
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
     * that computed {@code next} (docs/architecture.md §3.1); this is purely mechanical, never
     * re-deriving it via a query.
     */
    private static GameState withExecutionFrameCurrent(GameState state, PlayerId next) {
        PVector<Frame> newStack = state.flow().stack().with(0, new Frame.ExecutionFrame(next, Optional.empty()));
        Flow flow = state.flow();
        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /** The flattened, repeating clockwise cycle of every placement in the round ({@code RuleId.PLAN_BG_020}). */
    private static PVector<PlayerId> fullPlacementSchedule(PVector<PlayerId> seatingOrder) {
        PVector<PlayerId> schedule = TreePVector.empty();
        for (int cycle = 0; cycle < ORDERS_PER_PLAYER; cycle++) {
            for (PlayerId player : seatingOrder) {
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

    private static GameState withPlayers(GameState state, PMap<PlayerId, Player> players) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                players,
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

    private static GameState withUnits(GameState state, PMap<UnitId, Unit> units) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                units,
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    private static GameState withBases(GameState state, PMap<BaseId, Base> bases) {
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
                bases,
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    private static GameState withTransports(GameState state, PMap<TransportId, Transport> transports) {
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
                transports,
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    private static Player withWorkerPool(Player player, WorkerPool pool) {
        return new Player(
                player.id(),
                player.conquestPoints(),
                pool,
                player.buildingLevels(),
                player.moduleCounts(),
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies());
    }

    private static Player withBuildingLevels(Player player, PMap<BuildingType, Integer> buildingLevels) {
        return new Player(
                player.id(),
                player.conquestPoints(),
                player.workerPool(),
                buildingLevels,
                player.moduleCounts(),
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies());
    }

    private static Player withModuleCounts(Player player, PMap<ModuleType, Integer> moduleCounts) {
        return new Player(
                player.id(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                moduleCounts,
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies());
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
