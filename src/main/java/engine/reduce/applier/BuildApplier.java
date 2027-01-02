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
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PVector;

/**
 * Build-order construction/purchase state transitions ({@code BLD-BG-*}).
 * Pushes/updates {@code Frame.BuildFrame} and installs built/purchased entities and resources.
 */
final class BuildApplier {

    private BuildApplier() {
    }

    /**
     * {@code RuleId.BLD_BG_020}: pushes a new {@code BuildFrame} above the current frame stack.
     */
    static GameState applyBuildingStarted(GameState state, Event.BuildingStarted event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.plus(0,
                new Frame.BuildFrame(
                        event.step(), event.order(), event.planet(), 0, false, false, false, false,
                        HashTreePSet.empty()));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * ({@code LEAD-BW-050}, BW11: Teeming Spawn) pops the top-of-stack {@code BuildFrame} opened for
     * {@code event.order()} — a token-less Build order, so there is no order token to remove.
     */
    static GameState applyLeadershipBuildOrderFinished(GameState state, Event.LeadershipBuildOrderFinished event) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BuildFrame frame) || !frame.order().equals(event.order())) {
            return state;
        }
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.minus(0)));
    }

    /**
     * {@code RuleId.BLD_BG_030}: replaces the open {@code BuildFrame}'s step.
     * Per-order tallies carry over unchanged.
     */
    static GameState applyBuildStepAdvanced(GameState state, Event.BuildStepAdvanced event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                event.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), frame.baseBuilt(), frame.buildingPurchased(), frame.modulePurchased(),
                frame.specialDiscountUsed(), frame.builtThisOrder(), frame.freeBuildUsed(),
                frame.workersAndTransportsBuilt()));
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
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments(), event.tokensSpent());
        Player player = afterPayment.players().get(owner);
        WorkerPool pool = player.workerPool();
        WorkerPool updatedPool = new WorkerPool(pool.available(), pool.unavailable() + event.count(), pool.working());
        GameState afterWorkers = Applier.withPlayers(
                afterPayment, afterPayment.players().plus(owner, Applier.withWorkerPool(player, updatedPool)));
        return countWorkersAndTransports(afterWorkers, event.count(), event.discountUsed());
    }

    /**
     * {@code RuleId.BLD_BG_090}: applies payment and installs the new transport.
     */
    static GameState applyTransportBuilt(GameState state, Event.TransportBuilt event) {
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, event.order().owner(), event.payments(), event.tokensSpent());
        PMap<TransportId, Transport> transports =
                afterPayment.transports().plus(event.transport(), new Transport(event.transport(), event.route()));
        GameState afterTransport = Applier.withTransports(afterPayment, transports);
        return countWorkersAndTransports(afterTransport, 1, event.discountUsed());
    }

    /**
     * (Make Do With Little, BW10.11, {@code RuleId.LEAD_BW_050}) marks the open {@code
     * Frame.BuildFrame.freeBuildUsed}; the free worker/transport itself is installed by the {@code
     * Event.WorkersBuilt}/{@code TransportBuilt} that follows.
     */
    static GameState applyFreeBuildClaimed(GameState state, Event.FreeBuildClaimed event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), frame.baseBuilt(), frame.buildingPurchased(), frame.modulePurchased(),
                frame.specialDiscountUsed(), frame.builtThisOrder(), true,
                frame.workersAndTransportsBuilt()));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.BLD_BG_110}: applies payment, installs the new unit, and updates the per-order unit count.
     */
    static GameState applyUnitBuilt(GameState state, Event.UnitBuilt event) {
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, event.order().owner(), event.payments(), event.tokensSpent());
        Unit unit = new Unit(event.unit(), event.planet(), event.areaIndex());
        GameState afterUnit = Applier.withUnits(afterPayment, afterPayment.units().plus(event.unit(), unit));

        PVector<Frame> stack = afterUnit.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                event.unitsBuiltThisOrder(), frame.baseBuilt(), frame.buildingPurchased(), frame.modulePurchased(),
                frame.specialDiscountUsed() || event.discountUsed(), frame.builtThisOrder().plus(event.unit()),
                frame.freeBuildUsed(),
                frame.workersAndTransportsBuilt()));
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
                ResourcePaymentApplier.applyResourcePayment(state, event.order().owner(), event.payments(), event.tokensSpent());
        Base base = new Base(event.base(), event.planet(), event.areaIndex());
        GameState afterBase = Applier.withBases(afterPayment, afterPayment.bases().plus(event.base(), base));

        PVector<Frame> stack = afterBase.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), true, frame.buildingPurchased(), frame.modulePurchased(),
                frame.specialDiscountUsed() || event.discountUsed(), frame.builtThisOrder(), frame.freeBuildUsed(),
                frame.workersAndTransportsBuilt()));
        Flow flow = afterBase.flow();
        return Applier.withFlow(afterBase, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.BLD_BG_150}/{@code BLD_BG_160}: applies payment and upgrades a building level.
     */
    static GameState applyBuildingPurchased(GameState state, Event.BuildingPurchased event) {
        PlayerId owner = event.order().owner();
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments(), event.tokensSpent());
        Player player = afterPayment.players().get(owner);
        Player updatedPlayer = Applier.withBuildingLevels(player, player.buildingLevels().plus(event.track(), event.level()));
        GameState afterPurchase =
                Applier.withPlayers(afterPayment, afterPayment.players().plus(owner, updatedPlayer));

        PVector<Frame> stack = afterPurchase.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                frame.unitsBuilt(), frame.baseBuilt(), true, frame.modulePurchased(),
                frame.specialDiscountUsed() || event.discountUsed(), frame.builtThisOrder(), frame.freeBuildUsed(),
                frame.workersAndTransportsBuilt()));
        Flow flow = afterPurchase.flow();
        return Applier.withFlow(afterPurchase, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.BLD_BG_150}: applies payment and increments the module count.
     */
    static GameState applyModulePurchased(GameState state, Event.ModulePurchased event) {
        PlayerId owner = event.order().owner();
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments(), event.tokensSpent());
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
                frame.specialDiscountUsed() || event.discountUsed(), frame.builtThisOrder(), frame.freeBuildUsed(),
                frame.workersAndTransportsBuilt()));
        Flow flow = afterPurchase.flow();
        return Applier.withFlow(afterPurchase, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.EXEC_BG_055}: adds {@code count} workers or transports to the open {@code
     * Frame.BuildFrame}, and {@code RuleId.SPO_BG_060} marks the special discount as used if claimed.
     */
    private static GameState countWorkersAndTransports(GameState state, int count, boolean discountUsed) {
        PVector<Frame> stack = state.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        Frame.BuildFrame updated = new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(), frame.unitsBuilt(), frame.baseBuilt(),
                frame.buildingPurchased(), frame.modulePurchased(), frame.specialDiscountUsed() || discountUsed,
                frame.builtThisOrder(), frame.freeBuildUsed(), frame.workersAndTransportsBuilt() + count);
        PVector<Frame> newStack = stack.with(0, updated);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }
}
