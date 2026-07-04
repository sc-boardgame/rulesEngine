package engine.view;

import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.Objects;
import java.util.Optional;

/**
 * The redacted projection of an order token (architecture.md §6). {@code owner}, {@code planet},
 * and {@code stackPosition} are the always-public "back" of the token — visible to every player.
 * {@code face} is the private type: present only when the viewer owns the token, empty for every
 * other viewer, because an order's face is secret to non-owners (PLAN-BG-030, PLAN-BG-060).
 *
 * <p>Not {@code Serializable}: this is a transient, per-viewer projection built on the way out by
 * {@link ViewProjector}, never persisted state.
 */
public record OrderView(OrderId id, PlayerId owner, PlanetId planet, int stackPosition, Optional<OrderType> face) {

    public OrderView {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(planet, "planet");
        Objects.requireNonNull(face, "face");
    }
}
