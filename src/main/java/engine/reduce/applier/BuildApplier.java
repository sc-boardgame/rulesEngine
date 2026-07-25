package engine.reduce.applier;

import engine.event.Event;
import engine.state.Base;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.WorkerPool;
import org.pcollections.PMap;
import org.pcollections.PVector;

/**
 * Build-order construction/purchase state transitions ({@code BLD-BG-*}): the {@code
 * Frame.BuildFrame} push/rewrite/close-out cycle, plus the five construction/purchase folds that
 * pay a {@link ResourcePaymentApplier} cost and install what they built. See {@code
 * engine.reduce.decider.BuildDecider} (and {@code ExecutionDecider}, which decides {@code
 * Event.BuildingStarted} itself) for the rule evaluation these events already passed — this class
 * only ever installs what the event already carries (docs/architecture.md §3.1).
 */
final class BuildApplier {

    private BuildApplier() {
    }

    /**
     * Pushes {@code Frame.BuildFrame(event.step(), event.order(), event.planet())} above whatever
     * frame is currently on top ({@code RuleId.BLD_BG_020}) — {@code decide} already computed
     * {@code step} as the order's first reachable sub-step (docs/architecture.md §3.1); this is a
     * mechanical push, never a re-derivation.
     */
    static GameState applyBuildingStarted(GameState state, Event.BuildingStarted event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.plus(0,
                new Frame.BuildFrame(event.step(), event.order(), event.planet(), 0, false, false, false, false));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Replaces the open {@code Frame.BuildFrame}'s {@code step} with {@code event.step()} ({@code
     * RuleId.BLD_BG_030}) — {@code decide} already computed it as the next reachable sub-step
     * (docs/architecture.md §3.1); this is a mechanical install, never a re-derivation. The frame's
     * per-order tallies carry over unchanged.
     */
    static GameState applyBuildStepAdvanced(GameState state, Event.BuildStepAdvanced event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                event.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), frame.baseBuilt(), frame.buildingPurchased(), frame.modulePurchased(),
                frame.specialDiscountUsed()));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.BLD_BG_080}: folds {@code event.payments()} via {@link
     * ResourcePaymentApplier}, then places {@code event.count()} brand-new workers directly into
     * {@code WorkerPool.unavailable} (already spent this round) — a separate mutation from the
     * payment fold, since the payment moves <em>existing</em> workers between pool buckets while
     * these are freshly built ones with no prior bucket at all.
     */
    static GameState applyWorkersBuilt(GameState state, Event.WorkersBuilt event) {
        PlayerId owner = event.order().owner();
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments());
        Player player = afterPayment.players().get(owner);
        WorkerPool pool = player.workerPool();
        WorkerPool updatedPool = new WorkerPool(pool.available(), pool.unavailable() + event.count(), pool.working());
        GameState afterWorkers = Applier.withPlayers(
                afterPayment, afterPayment.players().plus(owner, Applier.withWorkerPool(player, updatedPool)));
        return markDiscountUsed(afterWorkers, event.discountUsed());
    }

    /**
     * {@code RuleId.BLD_BG_090}: folds {@code event.payments()}, then installs the new {@link
     * Transport} on {@code event.route()} — {@code decide} already minted {@code
     * event.transport()}'s id (docs/architecture.md §4 principle 2).
     */
    static GameState applyTransportBuilt(GameState state, Event.TransportBuilt event) {
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, event.order().owner(), event.payments());
        PMap<TransportId, Transport> transports =
                afterPayment.transports().plus(event.transport(), new Transport(event.transport(), event.route()));
        GameState afterTransport = Applier.withTransports(afterPayment, transports);
        return markDiscountUsed(afterTransport, event.discountUsed());
    }

    /**
     * {@code RuleId.BLD_BG_110}: folds {@code event.payments()}, installs the new {@link Unit} in
     * {@code event.areaIndex()} of {@code event.planet()}, and installs {@code
     * event.unitsBuiltThisOrder()} onto the open {@code Frame.BuildFrame.unitsBuilt} — {@code
     * decide} already computed both the unit's id and the running tally (docs/architecture.md §3.1).
     */
    static GameState applyUnitBuilt(GameState state, Event.UnitBuilt event) {
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, event.order().owner(), event.payments());
        Unit unit = new Unit(event.unit(), event.order().owner(), event.planet(), event.areaIndex());
        GameState afterUnit = Applier.withUnits(afterPayment, afterPayment.units().plus(event.unit(), unit));

        PVector<Frame> stack = afterUnit.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                event.unitsBuiltThisOrder(), frame.baseBuilt(), frame.buildingPurchased(), frame.modulePurchased(),
                frame.specialDiscountUsed() || event.discountUsed()));
        Flow flow = afterUnit.flow();
        return Applier.withFlow(afterUnit, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.BLD_BG_120}: folds {@code event.payments()}, installs the new {@link Base} in
     * {@code event.areaIndex()} of {@code event.planet()}, and marks the open {@code
     * Frame.BuildFrame.baseBuilt = true} ({@code RuleId.BLD_BG_120}'s at-most-one-per-order cap).
     */
    static GameState applyBaseBuilt(GameState state, Event.BaseBuilt event) {
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, event.order().owner(), event.payments());
        Base base = new Base(event.base(), event.planet(), event.areaIndex());
        GameState afterBase = Applier.withBases(afterPayment, afterPayment.bases().plus(event.base(), base));

        PVector<Frame> stack = afterBase.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), true, frame.buildingPurchased(), frame.modulePurchased(),
                frame.specialDiscountUsed() || event.discountUsed()));
        Flow flow = afterBase.flow();
        return Applier.withFlow(afterBase, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.BLD_BG_150}/{@code BLD_BG_160}: folds {@code event.payments()}, installs
     * {@code event.level()} into {@code Player.buildingLevels.get(event.track())} (applying to all
     * of the owner's bases, present and future, per {@code RuleId.BLD_BG_160} — a {@code Player}
     * fact, never per-{@code Base}), and marks the open {@code Frame.BuildFrame.buildingPurchased
     * = true}. {@code decide} already looked up {@code track}/{@code level} from the catalog
     * (docs/architecture.md §3.1); this never re-derives them.
     */
    static GameState applyBuildingPurchased(GameState state, Event.BuildingPurchased event) {
        PlayerId owner = event.order().owner();
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments());
        Player player = afterPayment.players().get(owner);
        Player updatedPlayer = Applier.withBuildingLevels(player, player.buildingLevels().plus(event.track(), event.level()));
        GameState afterPurchase =
                Applier.withPlayers(afterPayment, afterPayment.players().plus(owner, updatedPlayer));

        PVector<Frame> stack = afterPurchase.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), frame.baseBuilt(), true, frame.modulePurchased(),
                frame.specialDiscountUsed() || event.discountUsed()));
        Flow flow = afterPurchase.flow();
        return Applier.withFlow(afterPurchase, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.BLD_BG_150}: folds {@code event.payments()}, increments {@code
     * Player.moduleCounts.get(event.module().type())} by one, and marks the open {@code
     * Frame.BuildFrame.modulePurchased = true}. {@code RuleId.MOD_BG_020}'s Supply build-limit
     * bump is a derived read over this count ({@code engine.query.ConstructionQuery}), not
     * separately stored.
     */
    static GameState applyModulePurchased(GameState state, Event.ModulePurchased event) {
        PlayerId owner = event.order().owner();
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments());
        Player player = afterPayment.players().get(owner);
        ModuleType type = event.module().type();
        Integer existing = player.moduleCounts().get(type);
        int updatedCount = (existing == null ? 0 : existing) + 1;
        Player updatedPlayer = Applier.withModuleCounts(player, player.moduleCounts().plus(type, updatedCount));
        GameState afterPurchase =
                Applier.withPlayers(afterPayment, afterPayment.players().plus(owner, updatedPlayer));

        PVector<Frame> stack = afterPurchase.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), frame.baseBuilt(), frame.buildingPurchased(), true,
                frame.specialDiscountUsed() || event.discountUsed()));
        Flow flow = afterPurchase.flow();
        return Applier.withFlow(afterPurchase, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.SPO_BG_060} (M10.4): once any construction/purchase command claims the special
     * discount, marks the open {@code Frame.BuildFrame.specialDiscountUsed = true} — a no-op when
     * {@code discountUsed} is {@code false}, the common case. Shared by every one of this class's
     * five construction/purchase folds; {@link #applyWorkersBuilt}/{@link #applyTransportBuilt}
     * (which otherwise never touch {@code Frame.BuildFrame} at all) call this directly, while the
     * other three already reconstruct the frame themselves for their own per-order tally.
     */
    private static GameState markDiscountUsed(GameState state, boolean discountUsed) {
        if (!discountUsed) {
            return state;
        }
        PVector<Frame> stack = state.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        Frame.BuildFrame updated = new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(), frame.unitsBuilt(), frame.baseBuilt(),
                frame.buildingPurchased(), frame.modulePurchased(), true);
        PVector<Frame> newStack = stack.with(0, updated);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }
}
