package engine.view;

import engine.event.Event;
import engine.rules.RuleId;
import engine.state.GameState;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.OrderStack;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;

/**
 * Produces the per-player redacted {@link PlayerView} of a state, and the redacted
 * {@link EventView} of an {@link Event} (architecture.md §6). Redaction is a projection concern,
 * applied on the way out — the reducer always operates on full state — which centralizes the "who
 * can see what" policy here rather than scattering it through the rules.
 *
 * <p>This is real per-player redaction (M3), replacing the M2 identity passthrough: an order's
 * face is shown only to its owner (PLAN-BG-030, PLAN-BG-060); everything else is currently
 * public.
 */
public final class ViewProjector {

    private ViewProjector() {
    }

    /** The redacted view of {@code state} for {@code viewer}. */
    public static PlayerView viewFor(GameState state, PlayerId viewer) {
        PMap<OrderId, OrderView> orders = HashTreePMap.empty();
        for (Map.Entry<PlanetId, OrderStack> entry : state.entities().orderStacks().entrySet()) {
            PlanetId planet = entry.getKey();
            OrderStack stack = entry.getValue();
            for (int i = 0; i < stack.orders().size(); i++) {
                OrderId id = stack.orders().get(i);
                Order o = state.entities().orders().get(id);
                // RuleId.PLAN_BG_030, RuleId.PLAN_BG_060: an order's face is secret to everyone but
                // its owner.
                Optional<OrderType> face = viewer.equals(o.owner()) ? Optional.of(o.type()) : Optional.empty();
                orders = orders.plus(id, new OrderView(id, o.owner(), planet, i, face));
            }
        }

        return new PlayerView(
                viewer,
                state.entities().players(),
                state.entities().planets(),
                state.entities().areas(),
                state.entities().routes(),
                state.entities().units(),
                state.entities().bases(),
                state.entities().transports(),
                state.entities().orderStacks(),
                orders,
                state.entities().resourceCards(),
                state.entities().workerPools(),
                state.entities().conquest(),
                state.flow(),
                state.ruleset());
    }

    /** The redacted view of one {@code event} for {@code viewer}. */
    public static EventView redact(Event event, PlayerId viewer) {
        return switch (event) {
            case Event.OrderPlaced op ->
                    // RuleId.PLAN_BG_030, RuleId.PLAN_BG_060: the order's face is secret to everyone
                    // but its owner.
                    new EventView.OrderPlacedView(
                            op.id(),
                            op.owner(),
                            op.planet(),
                            op.stackPosition(),
                            viewer.equals(op.owner()) ? Optional.of(op.type()) : Optional.empty());
            case Event.PhaseAdvanced pa -> new EventView.PhaseAdvancedView(pa.from(), pa.to());
        };
    }

    /** The redacted view of each event in {@code events}, for {@code viewer}, in order. */
    public static List<EventView> redact(List<Event> events, PlayerId viewer) {
        List<EventView> views = new ArrayList<>(events.size());
        for (Event event : events) {
            views.add(redact(event, viewer));
        }
        return List.copyOf(views);
    }
}
