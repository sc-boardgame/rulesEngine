package engine.reduce.applier;

import engine.event.Event;
import engine.state.Base;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Unit;
import org.pcollections.PVector;

/**
 * Mobilize-order Move Units state transitions (M7.1, {@code MOB-BG-010}…{@code 030}, {@code
 * CORE-BG-040}): the {@code Frame.MobilizeFrame} push, and the one fold every unit relocation
 * shares regardless of how it got there. M7.3 adds the enemy-area battle-frame stub's own push/
 * pop ({@code Event.BattleStarted}/{@code BattleStubResolved}) — the reused {@code
 * Event.UnitDestroyed}/{@code BaseDestroyed} destruction events fold via {@code Applier}'s own
 * shared methods, not here. See {@code engine.reduce.decider.MobilizeDecider} (and {@code
 * ExecutionDecider}, which decides {@code Event.MobilizationStarted} itself) for the rule
 * evaluation these events already passed — this class only ever installs what the event already
 * carries (docs/architecture.md §3.1).
 */
final class MobilizeApplier {

    private MobilizeApplier() {
    }

    /**
     * Pushes {@code Frame.MobilizeFrame(event.order(), event.planet())} above whatever frame is
     * currently on top ({@code RuleId.MOB_BG_010}/{@code MOB_BG_020}) — mirrors {@code
     * BuildApplier#applyBuildingStarted} exactly, minus a sub-step cursor.
     */
    static GameState applyMobilizationStarted(GameState state, Event.MobilizationStarted event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.plus(0, new Frame.MobilizeFrame(event.order(), event.planet()));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Installs {@code event.unit()}'s new {@code (planet, areaIndex)} location — {@code decide}
     * already checked its legality (docs/architecture.md §3.1); this never re-derives it. Shared
     * by every way a unit joins Move Units, M7.1's intra-planet move and (M7.2's) cross-planet
     * transport alike.
     */
    static GameState applyUnitMoved(GameState state, Event.UnitMoved event) {
        Unit unit = state.units().get(event.unit());
        Unit moved = new Unit(unit.id(), unit.controller(), event.planet(), event.areaIndex());
        return Applier.withUnits(state, state.units().plus(event.unit(), moved));
    }

    /**
     * Installs {@code event.base()}'s new {@code (planet, areaIndex)} location (M7's Liftoff
     * standalone fix, {@code RuleId.MOB_BG_130}) — {@code decide} already checked its legality;
     * this never re-derives it. Mirrors {@link #applyUnitMoved} exactly.
     */
    static GameState applyBaseMoved(GameState state, Event.BaseMoved event) {
        Base base = state.bases().get(event.base());
        Base moved = new Base(base.id(), event.planet(), event.areaIndex());
        return Applier.withBases(state, state.bases().plus(event.base(), moved));
    }

    /**
     * Pushes {@code Frame.BattleFrame(event.attacker(), event.defender(), event.planet(),
     * event.areaIndex())} above whatever frame is currently on top (M7.3, {@code
     * RuleId.MOB_BG_010}/{@code MOB_BG_060}) — mirrors {@link #applyMobilizationStarted} exactly.
     */
    static GameState applyBattleStarted(GameState state, Event.BattleStarted event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.plus(
                0, new Frame.BattleFrame(event.attacker(), event.defender(), event.planet(), event.areaIndex()));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Pops the top-of-stack {@code Frame.BattleFrame} {@link #applyBattleStarted} just pushed
     * (M7.3, {@code RuleId.MOB_BG_010}) — {@code decide} guarantees it's still there, unlike {@code
     * ExecutionApplier}'s order-matching frame pops, since nothing but {@code
     * Event.BattleStubResolved} itself can ever intervene between the two.
     */
    static GameState applyBattleStubResolved(GameState state, Event.BattleStubResolved event) {
        PVector<Frame> stack = state.flow().stack();
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.minus(0)));
    }
}
