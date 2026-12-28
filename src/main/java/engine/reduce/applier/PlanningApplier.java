package engine.reduce.applier;

import engine.event.Event;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GuardToken;
import engine.state.GameState;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Planning Phase state transitions ({@code PLAN-BG-*}): order placements and
 * Planning-to-Execution handoff. Installs what events already carry.
 */
final class PlanningApplier {

    private PlanningApplier() {
    }

    /**
     * {@code RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}: records the order, appends it to its planet's stack,
     * and advances the Planning schedule.
     */
    static GameState applyOrderPlaced(GameState state, Event.OrderPlaced event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
        PVector<PlayerId> pending = frame.pending().minus(0);

        Frame.PlanningFrame newFrame = frame.withPending(pending);
        PVector<Frame> newStack = stack.with(0, newFrame);

        OrderId id = event.id();
        PlanetId planet = event.planet();
        PMap<OrderId, Order> newOrders = state.orders().plus(id, new Order(id, planet));
        PVector<OrderId> existingStack = state.orderStacks().get(planet);
        PVector<OrderId> updatedStack =
                (existingStack == null ? TreePVector.<OrderId>empty() : existingStack).plus(id);
        PMap<PlanetId, PVector<OrderId>> newOrderStacks = state.orderStacks().plus(planet, updatedStack);

        return Applier.withOrderStacks(
                Applier.withOrders(
                        Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack)),
                        newOrders),
                newOrderStacks);
    }

    /**
     * {@code DEF-BW-010}/{@code 020} (BW6): pushes a new {@code Frame.DefendFrame} for {@code
     * event.player()} above the current frame stack — mirrors {@code
     * MobilizeApplier.applyMobilizationStarted} exactly, pushed directly above the open {@code
     * Frame.PlanningFrame} (an ordinary Defend order) or {@code Frame.RegroupingFrame} (BW11's
     * Fortified Position) rather than an {@code ExecutionFrame}.
     */
    static GameState applyDefendOrderBegan(GameState state, Event.DefendOrderBegan event) {
        Flow flow = state.flow();
        PVector<Frame> newStack = flow.stack().plus(0, new Frame.DefendFrame(event.player(), event.planet(), event.areaIndex()));
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code DEF-BW-040}/{@code 050}: mints {@code event.token()} into {@code
     * GameState.guardTokens()} and pops the open {@code Frame.DefendFrame} back to the frame
     * beneath it. When that frame is the open {@code Frame.PlanningFrame}, also marks {@code
     * event.player()} on its {@code usedDefendOrderThisPhase} roster and consumes his turn at the
     * head of its {@code pending} schedule, exactly as {@link #applyOrderPlaced} does ({@code
     * PLAN-BW-055}'s adopted interpretation: a Defend order counts as one of his four placements) —
     * {@code DEF-BW-050}'s cap is per Planning Phase, so a Defend order resolved over a {@code
     * Frame.RegroupingFrame} (BW11's Fortified Position) has no roster to mark and no turn to consume. A structural fold on the frame type already
     * there, the same shape {@code MobilizeApplier.applyUnitMoved} uses, not a rule judgment.
     */
    static GameState applyGuardTokenPlaced(GameState state, Event.GuardTokenPlaced event) {
        GameState withToken = Applier.withGuardTokens(state, state.guardTokens().plus(
                event.token(), new GuardToken(event.token(), event.planet(), event.areaIndex())));
        Flow flow = withToken.flow();
        PVector<Frame> poppedStack = flow.stack().minus(0);
        PVector<Frame> newStack = poppedStack;
        if (!poppedStack.isEmpty() && poppedStack.get(0) instanceof Frame.PlanningFrame planningFrame) {
            Frame.PlanningFrame updated = planningFrame
                    .withUsedDefendOrderThisPhase(planningFrame.usedDefendOrderThisPhase().plus(event.player()))
                    .withPending(planningFrame.pending().minus(0));
            newStack = poppedStack.with(0, updated);
        }
        return Applier.withFlow(withToken, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.EXEC_BG_010}: replaces the top-of-stack with a fresh {@code ExecutionFrame}.
     */
    static GameState applyExecutionPhaseBegan(GameState state, Event.ExecutionPhaseBegan event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame executionFrame = new Frame.ExecutionFrame(event.firstPlayer(), Optional.empty());
        PVector<Frame> newStack = stack.isEmpty() ? stack.plus(0, executionFrame) : stack.with(0, executionFrame);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Installs unexpected action choices onto the open {@code PlanningFrame}.
     */
    static GameState applyPlanningPhaseCloseChoicesOpened(GameState state, Event.PlanningPhaseCloseChoicesOpened event) {
        return withPlanningFrame(state,
                frame -> frame.withPendingUnexpectedActionChoices(event.pendingUnexpectedActionChoices()));
    }

    /**
     * Installs a bonus order, discards the Event card, and removes the player from choices.
     */
    static GameState applyPreemptiveActionUsed(GameState state, Event.PreemptiveActionUsed event) {
        GameState afterOrder = installBonusOrder(state, event.order(), event.planet());
        GameState afterDiscard = discardEventCard(afterOrder, event.card());
        return withPlanningFrame(afterDiscard, frame -> frame.withPendingPreemptiveActionChoices(
                frame.pendingPreemptiveActionChoices().minus(event.player())));
    }

    /** Removes a player from pending Preemptive Action choices. */
    static GameState applyPreemptiveActionDeclined(GameState state, Event.PreemptiveActionDeclined event) {
        return withPlanningFrame(state, frame -> frame.withPendingPreemptiveActionChoices(
                frame.pendingPreemptiveActionChoices().minus(event.player())));
    }

    /** Installs a bonus order, discards the Event card, and removes the player from close-of-phase choices. */
    static GameState applyUnexpectedActionUsed(GameState state, Event.UnexpectedActionUsed event) {
        GameState afterOrder = installBonusOrder(state, event.order(), event.planet());
        GameState afterDiscard = discardEventCard(afterOrder, event.card());
        return withPlanningFrame(afterDiscard, frame -> frame.withPendingUnexpectedActionChoices(
                frame.pendingUnexpectedActionChoices().minus(event.player())));
    }

    /** Removes a player from pending Unexpected Action choices. */
    static GameState applyUnexpectedActionDeclined(GameState state, Event.UnexpectedActionDeclined event) {
        return withPlanningFrame(state, frame -> frame.withPendingUnexpectedActionChoices(
                frame.pendingUnexpectedActionChoices().minus(event.player())));
    }

    /** {@code RuleId.WIN_BG_100}: the player is taken off every roster of the open {@code PlanningFrame}. */
    static GameState applyPlanningTurnsDropped(GameState state, Event.PlanningTurnsDropped event) {
        PlayerId player = event.player();
        return withPlanningFrame(state, frame -> frame
                .withPending(TreePVector.from(
                        frame.pending().stream().filter(next -> !next.equals(player)).toList()))
                .withPendingPreemptiveActionChoices(frame.pendingPreemptiveActionChoices().minus(player))
                .withPendingUnexpectedActionChoices(frame.pendingUnexpectedActionChoices().minus(player))
                .withPendingOrderStackRotationChoices(frame.pendingOrderStackRotationChoices().minus(player)));
    }

    /** (Khala Devotee, BW10.13) Installs the end-of-Planning rotation roster onto the open {@code PlanningFrame}. */
    static GameState applyOrderStackRotationChoicesOpened(
            GameState state, Event.OrderStackRotationChoicesOpened event) {
        return withPlanningFrame(state,
                frame -> frame.withPendingOrderStackRotationChoices(event.pendingOrderStackRotationChoices()));
    }

    /**
     * {@code RuleId.PLAN_BG_080} (Khala Devotee, BW10.13): moves {@code event.planet()}'s bottom
     * order token (its stack's first entry) to the top (appended last), and removes the player
     * from the rotation roster.
     */
    static GameState applyOrderStackRotated(GameState state, Event.OrderStackRotated event) {
        PVector<OrderId> orderStack = state.orderStacks().get(event.planet());
        PVector<OrderId> rotated = orderStack.minus(0).plus(orderStack.get(0));
        GameState afterRotation =
                Applier.withOrderStacks(state, state.orderStacks().plus(event.planet(), rotated));
        return withPlanningFrame(afterRotation, frame -> frame.withPendingOrderStackRotationChoices(
                frame.pendingOrderStackRotationChoices().minus(event.player())));
    }

    /** Removes a player from the pending Khala Devotee rotation roster. */
    static GameState applyOrderStackRotationDeclined(GameState state, Event.OrderStackRotationDeclined event) {
        return withPlanningFrame(state, frame -> frame.withPendingOrderStackRotationChoices(
                frame.pendingOrderStackRotationChoices().minus(event.player())));
    }

    /**
     * Installs an order on its planet's stack without affecting the Planning schedule.
     */
    private static GameState installBonusOrder(GameState state, OrderId id, PlanetId planet) {
        PMap<OrderId, Order> newOrders = state.orders().plus(id, new Order(id, planet));
        PVector<OrderId> existingStack = state.orderStacks().get(planet);
        PVector<OrderId> updatedStack =
                (existingStack == null ? TreePVector.<OrderId>empty() : existingStack).plus(id);
        PMap<PlanetId, PVector<OrderId>> newOrderStacks = state.orderStacks().plus(planet, updatedStack);
        return Applier.withOrderStacks(Applier.withOrders(state, newOrders), newOrderStacks);
    }

    /** Moves an Event card to Discarded. */
    private static GameState discardEventCard(GameState state, EventCardId card) {
        return Applier.withEventCards(
                state, state.eventCards().plus(card, new EventCard(card, new EventCardLocation.Discarded())));
    }

    /** Rewrites the open {@code Frame.PlanningFrame} via {@code update}. */
    private static GameState withPlanningFrame(GameState state, UnaryOperator<Frame.PlanningFrame> update) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, update.apply(frame));
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }
}
