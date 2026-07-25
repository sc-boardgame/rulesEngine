package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.OrderPlacementQuery;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlayerId;
import java.util.List;
import org.pcollections.PVector;

/**
 * Planning Phase rule evaluation ({@code PLAN-BG-*}): the only source of {@code
 * Command.PlaceOrder} decisions. See {@link Decider} for the shared dispatch/cascade seam these
 * decisions are wrapped by.
 */
final class PlanningDecider {

    private PlanningDecider() {
    }

    /**
     * {@code PLAN-BG-020} turn order, then {@code PLAN-BG-040} placement legality, then (M10.2,
     * for a Research order only) {@code RCH-BG-010}'s own stricter placement precondition — a
     * friendly base, not just presence, on the target planet itself ({@code
     * OrderPlacementQuery.hasFriendlyBase}, {@code Rejection.NoFriendlyBase}) — then {@code
     * PLAN-BG-015}'s fixed per-type token supply. Refused outright, before any of that, if
     * a {@code Frame.PlanningFrame} isn't the flow stack's root frame ({@code RuleId.RND_BG_030}) —
     * either the Execution Phase has already started, or (until M6's real Setup lands) no round has
     * been opened at all; either way there's no {@code pending} schedule to place against. A
     * {@code Frame.PlanningFrame} is never inferred from an empty stack ({@code
     * Event.PlanningPhaseBegan}/{@code engine.state.GameStateBuilder} always push a real one first,
     * per M5.6's fix), so this treats an empty stack exactly like any other wrong frame shape. If
     * this placement is the round's last (the current {@code PlanningFrame}'s {@code pending}
     * schedule has exactly one slot left), also emits {@code Event.ExecutionPhaseBegan} alongside
     * {@code Event.OrderPlaced} — {@code decide}, not {@code Applier}, is the one that reads state
     * to make the "Execution begins" judgment call (docs/architecture.md §3.1).
     */
    static Decider.DecideOutcome decidePlaceOrder(GameState state, Catalog catalog, Command.PlaceOrder place) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame planningFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.RND_BG_030));
        }
        PlayerId expected = planningFrame.pending().get(0);
        if (!expected.equals(place.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, place.player(), RuleId.PLAN_BG_020));
        }
        if (!OrderPlacementQuery.mayPlaceOrder(state, place.player(), place.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyPresence(place.planet(), RuleId.PLAN_BG_040));
        }
        if (place.type() == OrderType.RESEARCH
                && !OrderPlacementQuery.hasFriendlyBase(state, place.player(), place.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyBase(place.planet(), RuleId.RCH_BG_010));
        }
        // Command has no way to request a special order yet — SPO-BG-*/SPO-BW-* placement and
        // the R&D-module gate land at M10/M12.
        boolean special = false;
        int placed = placedCount(state, place.player(), place.type(), special);
        int max = catalog.normalOrderTokenCounts().get(place.type());
        if (placed >= max) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.OrderTypeExhausted(place.type(), RuleId.PLAN_BG_015));
        }
        OrderId id = new OrderId(place.player(), place.type(), special, placed);
        Event.OrderPlaced orderPlaced = new Event.OrderPlaced(id, place.planet());
        if (planningFrame.pending().size() == 1) {
            return new Decider.DecideOutcome.Decided(
                    List.of(orderPlaced, new Event.ExecutionPhaseBegan(state.flow().firstPlayer())));
        }
        return new Decider.DecideOutcome.Decided(List.of(orderPlaced));
    }

    /**
     * How many of {@code player}'s tokens of {@code (type, special)} are currently placed (and
     * thus both the next {@code OrderId}'s index and, against {@code Catalog}'s per-pool token
     * counts, whether any are left to place — {@code RuleId.PLAN_BG_015}) — a pure count over
     * {@code state.orders()}, not a minted counter: order tokens return to a player's unused pile
     * once executed (leaving the map), so a freed index/slot is naturally reused by whichever
     * token is placed next. The normal and special pools of the same {@code type} are tracked
     * independently, since they're physically distinct tokens ({@link OrderId#special}).
     */
    private static int placedCount(GameState state, PlayerId player, OrderType type, boolean special) {
        return (int) state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player) && id.type() == type && id.special() == special)
                .count();
    }
}
