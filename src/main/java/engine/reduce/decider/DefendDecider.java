package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ConstructionQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitQuery;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GuardTokenId;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitLocation;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePSet;

/**
 * The Defend order's own Move Units sub-step ({@code DEF-BW-010}…{@code 040}, Decision D7, BW6):
 * a narrower sibling of {@link MobilizeDecider}'s own Move Units, reachable from a {@code
 * Frame.DefendFrame} sitting directly above the open {@code Frame.PlanningFrame} rather than a
 * {@code Frame.MobilizeFrame} above an {@code ExecutionFrame} (F6's own "make the movement
 * machinery reachable outside an ExecutionFrame" surgery) — every move/transport is confined to
 * landing in exactly the frame's own {@code areaIndex}, the area the Defend order was placed in,
 * reusing {@link MobilizeDecider#decideDestination} verbatim for the legality it shares with an
 * ordinary Mobilize order's own Move Units step. Both calls below pass {@code
 * assistModuleUsedThisOrder = false}: {@code MOD-BW-130}'s attacking clause lives entirely in
 * {@code decideDestination}'s {@code MOB-BG-090} branch, structurally unreachable here since
 * {@code DEF-BW-020} confines the destination to a friendly area. Both also pass an empty {@code
 * maelstromBlockers} (BW9.14, Decisions D8/D12): that reaction window is Execution-Phase-only, and
 * {@code Frame.DefendFrame} never sits above an {@code Frame.ExecutionFrame}.
 */
final class DefendDecider {

    private DefendDecider() {
    }

    /** Rule evaluation's result for locating the open Defend frame: the frame itself, or why there isn't one. */
    private sealed interface DefendFrameCheck {
        record Ok(Frame.DefendFrame frame) implements DefendFrameCheck {
        }

        record Refused(Rejection rejection) implements DefendFrameCheck {
        }
    }

    /**
     * The shared frame-lookup every Defend Move Units command needs: a {@code Frame.DefendFrame} is
     * open on top of the stack (else {@code Rejection.NoDefendOrderInProgress}, {@code
     * RuleId.DEF_BW_030}), directly above a {@code Frame.PlanningFrame} still awaiting {@code
     * player} at the head of its own placement cycle (else the same rejection) — mirrors {@code
     * MobilizeDecider#currentMobilizeFrame} exactly, reading "whose turn" off the frame below
     * instead of a stored field on {@code Frame.DefendFrame} itself, since {@code PLAN-BW-055}'s own
     * adopted interpretation keeps {@code player} at {@code pending.get(0)} for the whole sequence.
     */
    private static DefendFrameCheck currentDefendFrame(GameState state, PlayerId player) {
        var stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.DefendFrame defendFrame)) {
            return new DefendFrameCheck.Refused(new Rejection.NoDefendOrderInProgress(RuleId.DEF_BW_030));
        }
        if (stack.size() < 2 || !(stack.get(1) instanceof Frame.PlanningFrame planningFrame)
                || planningFrame.pending().isEmpty() || !planningFrame.pending().get(0).equals(player)) {
            return new DefendFrameCheck.Refused(new Rejection.NoDefendOrderInProgress(RuleId.DEF_BW_030));
        }
        return new DefendFrameCheck.Ok(defendFrame);
    }

    /**
     * {@code RuleId.DEF_BW_030}: {@code move.unit()} must be {@code move.player()}'s own and
     * currently on the open {@code Frame.DefendFrame}'s planet ({@code Rejection.
     * UnitNotOnActivePlanet}) — mirrors {@code MobilizeDecider.decideMoveUnit} exactly, minus a
     * destination parameter, since the destination is always the frame's own {@code areaIndex}.
     */
    static Decider.DecideOutcome decideMoveUnitForDefend(
            GameState state, Catalog catalog, Command.MoveUnitForDefend move) {
        DefendFrameCheck check = currentDefendFrame(state, move.player());
        if (check instanceof DefendFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.DefendFrame frame = ((DefendFrameCheck.Ok) check).frame();

        Unit unit = state.units().get(move.unit());
        if (unit == null || !UnitQuery.controllerOf(unit).equals(move.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotOwnedByPlayer(move.unit(), RuleId.DEF_BW_030));
        }
        if (!UnitLocationQuery.isOnPlanet(unit, frame.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotOnActivePlanet(move.unit(), frame.planet(), RuleId.DEF_BW_030));
        }
        return MobilizeDecider.decideDestination(
                state, catalog, move.player(), frame.planet(), frame.movedThisOrder(), move.unit(), frame.areaIndex(),
                RuleId.DEF_BW_030, false, Optional.empty(), HashTreePSet.empty());
    }

    /**
     * {@code RuleId.DEF_BW_030}: {@code transport.unit()} must be {@code transport.player()}'s own
     * and currently on some planet other than the open {@code Frame.DefendFrame}'s own planet;
     * {@code transport.route()} must connect both planets and carry one of {@code
     * transport.player()}'s own transports — mirrors {@code MobilizeDecider.decideTransportUnit}
     * exactly, minus a destination parameter. The Limited Orbital Defense check is left in place for
     * the same code-reuse reason {@code MOB-BG-060}'s own enemy-area clause is harmlessly
     * unreachable from a Defend order — it structurally never fires, since the destination is
     * friendly by construction ({@code DEF-BW-020}).
     */
    static Decider.DecideOutcome decideTransportUnitForDefend(
            GameState state, Catalog catalog, Command.TransportUnitForDefend transport) {
        DefendFrameCheck check = currentDefendFrame(state, transport.player());
        if (check instanceof DefendFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.DefendFrame frame = ((DefendFrameCheck.Ok) check).frame();

        Unit unit = state.units().get(transport.unit());
        if (unit == null || !UnitQuery.controllerOf(unit).equals(transport.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotOwnedByPlayer(transport.unit(), RuleId.DEF_BW_030));
        }
        if (UnitLocationQuery.isOnPlanet(unit, frame.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitAlreadyOnActivePlanet(transport.unit(), frame.planet(), RuleId.DEF_BW_030));
        }
        Optional<UnitLocation.InArea> unitLocation = unit.inArea();
        if (unitLocation.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitHeldOnLeadershipCard(transport.unit(), RuleId.DEF_BW_030));
        }
        if (!ConstructionQuery.routeConnectsToPlanet(state, transport.route(), frame.planet())
                || !ConstructionQuery.routeConnectsToPlanet(state, transport.route(), unitLocation.get().planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.RouteNotConnected(transport.route(), RuleId.DEF_BW_030));
        }
        if (!ConstructionQuery.hasOwnTransportOnRoute(state, transport.player(), transport.route())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyTransportOnRoute(transport.route(), RuleId.MOB_BG_070));
        }
        if (ConstructionQuery.blockedByLimitedOrbitalDefense(
                state, transport.player(), frame.planet(), frame.areaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.BlockedByLimitedOrbitalDefense(
                    frame.planet(), frame.areaIndex(), RuleId.MOD_BG_060));
        }

        return MobilizeDecider.decideDestination(
                state, catalog, transport.player(), frame.planet(), frame.movedThisOrder(), transport.unit(),
                frame.areaIndex(), RuleId.DEF_BW_030, false, Optional.empty(), HashTreePSet.empty());
    }

    /**
     * {@code RuleId.DEF_BW_040}/{@code RuleId.PLAN_BW_055}: {@code pass.player()} closes out the open
     * {@code Frame.DefendFrame}'s Move Units sub-step — mints a new {@code GuardToken} in the
     * frame's own area ({@link Event.GuardTokenPlaced}, which also pops the frame and marks {@code
     * DEF-BW-050}'s own once-per-phase flag), then falls into {@code
     * PlanningDecider.planningTurnTail}'s own shared turn-advance-or-phase-end tail — the same one
     * {@code Command.PlaceOrder}'s last-placement-this-round case uses, since {@code planningFrame
     * .pending()} was never touched by {@code Command.UseDefendOrder} in the first place.
     */
    static Decider.DecideOutcome decidePassDefendMoveUnits(
            GameState state, Catalog catalog, Command.PassDefendMoveUnits pass) {
        DefendFrameCheck check = currentDefendFrame(state, pass.player());
        if (check instanceof DefendFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.DefendFrame frame = ((DefendFrameCheck.Ok) check).frame();
        Frame.PlanningFrame planningFrame = (Frame.PlanningFrame) state.flow().stack().get(1);

        GuardTokenId token = new GuardTokenId(pass.player(), nextGuardTokenIndex(state, pass.player()));
        List<Event> events = new ArrayList<>();
        events.add(new Event.GuardTokenPlaced(pass.player(), token, frame.planet(), frame.areaIndex()));
        events.addAll(PlanningDecider.planningTurnTail(state, catalog, planningFrame));
        return new Decider.DecideOutcome.Decided(events);
    }

    /** The next unused per-owner index for a newly placed guard token — mirrors {@code BuildDecider#nextBaseIndex}. */
    private static int nextGuardTokenIndex(GameState state, PlayerId owner) {
        return state.guardTokens().keySet().stream()
                .filter(id -> id.owner().equals(owner))
                .mapToInt(GuardTokenId::index)
                .max().orElse(-1) + 1;
    }
}
