package engine.reduce.applier;

import engine.event.Event;
import engine.state.Base;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Unit;
import engine.state.UnitLocation;
import org.pcollections.PVector;

/**
 * Mobilize-order Move Units state transitions ({@code MOB-BG-010}…{@code 030}, {@code CORE-BG-040}).
 * Pushes {@code MobilizeFrame} and installs unit/base relocations.
 */
final class MobilizeApplier {

    private MobilizeApplier() {
    }

    /**
     * {@code RuleId.MOB_BG_010}/{@code MOB_BG_020}: pushes a new {@code MobilizeFrame} above the current frame stack.
     */
    static GameState applyMobilizationStarted(GameState state, Event.MobilizationStarted event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.plus(0, new Frame.MobilizeFrame(event.order(), event.planet()));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Installs a unit's new location. Also folds the unit into {@code MobilizeFrame.movedThisOrder}
     * / {@code DefendFrame.movedThisOrder} (BW6) if either sits on top; other frame types ignore
     * this tracking. {@code event.usedAssistModuleForAttack()} (BW7.2) additionally sets {@code
     * MobilizeFrame.assistModuleUsedThisOrder}; {@code event.offensiveModuleTransportUsed()}
     * (BW7.3) folds the named transport into {@code
     * MobilizeFrame.offensiveModuleTransportsUsedThisOrder} — the event {@code is} the used-fact
     * either way, mirroring {@code Event.RecallUsed}'s own applier.
     */
    static GameState applyUnitMoved(GameState state, Event.UnitMoved event) {
        Unit unit = state.units().get(event.unit());
        Unit moved = unit.withLocation(new UnitLocation.InArea(event.planet(), event.areaIndex()));
        GameState next = Applier.withUnits(state, state.units().plus(event.unit(), moved));

        PVector<Frame> stack = next.flow().stack();
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.MobilizeFrame frame) {
            Frame.MobilizeFrame updated = frame.withMovedThisOrder(frame.movedThisOrder().plus(event.unit()));
            if (event.usedAssistModuleForAttack()) {
                updated = updated.withAssistModuleUsedThisOrder(true);
            }
            if (event.offensiveModuleTransportUsed().isPresent()) {
                updated = updated.withOffensiveModuleTransportsUsedThisOrder(
                        updated.offensiveModuleTransportsUsedThisOrder().plus(event.offensiveModuleTransportUsed().get()));
            }
            Flow flow = next.flow();
            next = Applier.withFlow(next, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.with(0, updated)));
        } else if (!stack.isEmpty() && stack.get(0) instanceof Frame.DefendFrame frame) {
            Frame.DefendFrame updated = frame.withMovedThisOrder(frame.movedThisOrder().plus(event.unit()));
            Flow flow = next.flow();
            next = Applier.withFlow(next, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.with(0, updated)));
        }
        return next;
    }

    /**
     * {@code RuleId.MOB_BG_130}: installs a base's new location (Liftoff).
     */
    static GameState applyBaseMoved(GameState state, Event.BaseMoved event) {
        Base base = state.bases().get(event.base());
        Base moved = new Base(base.id(), event.planet(), event.areaIndex());
        return Applier.withBases(state, state.bases().plus(event.base(), moved));
    }

    /**
     * {@code RuleId.KEY_BG_130}: marks Recall as used on the open {@code MobilizeFrame}.
     */
    static GameState applyRecallUsed(GameState state, Event.RecallUsed event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.MobilizeFrame frame = (Frame.MobilizeFrame) stack.get(0);
        Frame.MobilizeFrame updated = new Frame.MobilizeFrame(
                frame.order(), frame.planet(), true, frame.movedThisOrder(), frame.assistModuleUsedThisOrder(),
                frame.offensiveModuleTransportsUsedThisOrder());
        PVector<Frame> newStack = stack.with(0, updated);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }
}
