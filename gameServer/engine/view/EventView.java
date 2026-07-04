package engine.view;

import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Phase;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.Objects;
import java.util.Optional;

/**
 * The redacted form of an {@link engine.event.Event}, shipped to one client as a per-player delta
 * (architecture.md §6). {@code reduce} still emits full canonical events for the log/applier; this
 * is the separate, on-the-way-out projection a viewer actually receives.
 *
 * <p>Not {@code Serializable}: like {@link PlayerView} and {@link OrderView}, this is a transient
 * projection built fresh per viewer, never persisted state.
 */
public sealed interface EventView permits EventView.OrderPlacedView, EventView.PhaseAdvancedView {

    /**
     * The redacted form of {@link engine.event.Event.OrderPlaced}. {@code owner}, {@code planet},
     * and {@code stackPosition} are the public "back"; {@code face} is present iff the viewer owns
     * the order, empty otherwise — the order's type is secret to non-owners (PLAN-BG-030,
     * PLAN-BG-060).
     */
    record OrderPlacedView(OrderId id, PlayerId owner, PlanetId planet, int stackPosition, Optional<OrderType> face)
            implements EventView {
        public OrderPlacedView {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(planet, "planet");
            Objects.requireNonNull(face, "face");
        }
    }

    /** The redacted form of {@link engine.event.Event.PhaseAdvanced}. Fully public; nothing to hide. */
    record PhaseAdvancedView(Phase from, Phase to) implements EventView {
        public PhaseAdvancedView {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }
    }
}
