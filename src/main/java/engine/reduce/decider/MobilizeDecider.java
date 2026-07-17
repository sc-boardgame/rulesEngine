package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ConstructionQuery;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.PlayerId;
import engine.state.Unit;
import java.util.List;
import org.pcollections.PVector;

/**
 * Mobilize-order movement ({@code MOB-BG-010}…{@code 030}, {@code CORE-BG-040}, {@code
 * UNIT-BG-010}/{@code 020}): the Move Units step's peaceful, intra-planet slice (M7.1,
 * docs/plans/m7-mobilize-plan.md) — {@code Command.MoveUnit} and the step-close-out {@code
 * Command.PassMobilizeStep}. M7.2 adds {@code Command.TransportUnit} as a sibling command in this
 * same class; M7.3 adds enemy-area entry and the battle-frame stub to {@code
 * decidePassMobilizeStep}'s own close-out branch.
 */
final class MobilizeDecider {

    private MobilizeDecider() {
    }

    /**
     * {@code RuleId.CORE_BG_040}/{@code RuleId.MOB_BG_030}: {@code move.unit()} must be {@code
     * move.player()}'s own and currently on the open {@code Frame.MobilizeFrame}'s active planet
     * ({@code Rejection.UnitNotOnActivePlanet} — no adjacency constraint applies within one
     * planet); {@code move.destAreaIndex()} must be a valid, friendly-or-empty area of that planet
     * ({@code Rejection.AreaOccupiedByEnemy} — entering an enemy area is not yet reachable this
     * sub-milestone); and the move must stay within {@code RuleId.UNIT_BG_010}'s per-area unit
     * limit ({@code Rejection.AreaUnitLimitExceeded}, checked via {@code
     * ConstructionQuery.unitCountInAreaExcluding} so moving to the area the unit already occupies
     * isn't double-counted).
     */
    static Decider.DecideOutcome decideMoveUnit(GameState state, Catalog catalog, Command.MoveUnit move) {
        MobilizeFrameCheck check = currentMobilizeFrame(state, move.player(), move.order());
        if (check instanceof MobilizeFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.MobilizeFrame frame = ((MobilizeFrameCheck.Ok) check).frame();

        Unit unit = state.units().get(move.unit());
        if (unit == null || !unit.controller().equals(move.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotOwnedByPlayer(move.unit(), RuleId.MOB_BG_030));
        }
        if (!unit.planet().equals(frame.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotOnActivePlanet(move.unit(), frame.planet(), RuleId.CORE_BG_040));
        }

        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        int destAreaIndex = move.destAreaIndex();
        if (destAreaIndex < 0 || destAreaIndex >= planetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(frame.planet(), destAreaIndex, RuleId.MOB_BG_030));
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, move.player(), frame.planet(), destAreaIndex)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(frame.planet(), destAreaIndex, RuleId.MOB_BG_030));
        }
        int limit = planetDef.unitLimitPerArea().get(destAreaIndex);
        int projected =
                ConstructionQuery.unitCountInAreaExcluding(state, frame.planet(), destAreaIndex, move.unit()) + 1;
        if (projected > limit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaUnitLimitExceeded(frame.planet(), destAreaIndex, limit, RuleId.UNIT_BG_010));
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.UnitMoved(move.unit(), frame.planet(), destAreaIndex)));
    }

    /**
     * {@code RuleId.MOB_BG_020}: Move Units is a Mobilize order's only interactive sub-step, so
     * closing it out always closes the order — at M7.1, before any enemy-area entry is reachable,
     * this falls straight into the ordinary turn-advance tail every order-resolving command shares
     * ({@link ExecutionDecider#returnOrderAndAdvance}). M7.3 inserts the battle-frame branch ahead
     * of this tail.
     */
    static Decider.DecideOutcome decidePassMobilizeStep(GameState state, Command.PassMobilizeStep pass) {
        MobilizeFrameCheck check = currentMobilizeFrame(state, pass.player(), pass.order());
        if (check instanceof MobilizeFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.MobilizeFrame frame = ((MobilizeFrameCheck.Ok) check).frame();
        return new Decider.DecideOutcome.Decided(
                ExecutionDecider.returnOrderAndAdvance(state, pass.player(), pass.order(), frame.planet(), List.of()));
    }

    /** Rule evaluation's result for locating the open mobilize frame: the frame itself, or why there isn't one. */
    private sealed interface MobilizeFrameCheck {
        record Ok(Frame.MobilizeFrame frame) implements MobilizeFrameCheck {
        }

        record Refused(Rejection rejection) implements MobilizeFrameCheck {
        }
    }

    /**
     * The shared frame-lookup every Mobilize command needs: a {@code Frame.MobilizeFrame} for
     * exactly {@code order} is open on top of the stack (else {@code
     * Rejection.NoMobilizeInProgress}, {@code RuleId.MOB_BG_010}), belonging to {@code player}
     * (else {@code Rejection.NotYourTurn}, {@code RuleId.EXEC_BG_010}, reading "current" off the
     * {@code ExecutionFrame} the mobilize frame always sits directly above) — mirrors {@code
     * BuildDecider#currentBuildFrame} exactly.
     */
    private static MobilizeFrameCheck currentMobilizeFrame(GameState state, PlayerId player, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.MobilizeFrame mobilizeFrame)
                || !mobilizeFrame.order().equals(order)) {
            return new MobilizeFrameCheck.Refused(new Rejection.NoMobilizeInProgress(order, RuleId.MOB_BG_010));
        }
        Frame.ExecutionFrame executionFrame = (Frame.ExecutionFrame) stack.get(1);
        if (!executionFrame.current().equals(player)) {
            return new MobilizeFrameCheck.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), player, RuleId.EXEC_BG_010));
        }
        return new MobilizeFrameCheck.Ok(mobilizeFrame);
    }
}
