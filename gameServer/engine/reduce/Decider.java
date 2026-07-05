package engine.reduce;

import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.OrderPlacementQuery;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.List;
import org.pcollections.PVector;

/**
 * Rule evaluation: reads {@link GameState}, never produces it (architecture.md §3.1). An
 * exhaustive pattern-match over {@link Command} — {@code decide} only ever reads
 * {@code state.flow().stack()} to know which facts currently hold; it never computes the
 * resulting stack shape itself (that's {@link Applier}'s job).
 */
public final class Decider {

    private Decider() {
    }

    /** Rule evaluation's result: the events a command produces, or the rejection that refused it. */
    public sealed interface DecideOutcome {
        record Decided(List<Event> events) implements DecideOutcome {
        }

        record Refused(Rejection rejection) implements DecideOutcome {
        }
    }

    public static DecideOutcome decide(GameState state, Command command) {
        return switch (command) {
            case Command.PlaceOrder place -> decidePlaceOrder(state, place);
        };
    }

    /** {@code PLAN-BG-020} turn order, then {@code PLAN-BG-040} placement legality. */
    private static DecideOutcome decidePlaceOrder(GameState state, Command.PlaceOrder place) {
        PlayerId expected = expectedPlacer(state);
        if (!expected.equals(place.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, place.player(), RuleId.PLAN_BG_020));
        }
        if (!OrderPlacementQuery.mayPlaceOrder(state, place.player(), place.planet())) {
            return new DecideOutcome.Refused(
                    new Rejection.NoFriendlyPresence(place.planet(), RuleId.PLAN_BG_040));
        }
        OrderId id = nextOrderId(state, place.player(), place.type());
        int stackIndex = stackHeight(state, place.planet());
        return new DecideOutcome.Decided(List.of(new Event.OrderPlaced(id, place.planet(), stackIndex)));
    }

    /**
     * Whoever the flow stack is currently awaiting a placement from: the head of the current
     * {@code PlanningFrame}'s {@code pending} schedule, or — if no frame is on the stack yet —
     * the first player in {@code turnOrder}, whose placement pushes the frame ({@link Applier}).
     */
    private static PlayerId expectedPlacer(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty()) {
            return state.flow().turnOrder().get(0);
        }
        Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
        return frame.pending().get(0);
    }

    /**
     * {@code index} disambiguates {@code player}'s currently-placed order tokens of {@code type}
     * — a pure count over {@code state.orders()}, not a minted counter: order tokens return to a
     * player's unused pile once executed (leaving the map), so a freed index is naturally reused
     * by whichever token is placed next.
     */
    private static OrderId nextOrderId(GameState state, PlayerId player, OrderType type) {
        long count = state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player) && id.type() == type)
                .count();
        return new OrderId(player, type, (int) count);
    }

    /** {@code RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}: a new order stacks on top, at the current height. */
    private static int stackHeight(GameState state, PlanetId planet) {
        return (int) state.orders().values().stream()
                .filter(order -> order.planet().equals(planet))
                .count();
    }
}
