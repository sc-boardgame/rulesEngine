package engine.command;

import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;

/**
 * Player intent submitted to {@link engine.Engine#reduce} (architecture.md §3). {@code
 * PlaceOrder} is the Planning Phase's one real command (M3, {@code PLAN-BG-*}): {@code player}
 * places a face-down order of {@code type} on {@code planet}. The engine — not the player —
 * assigns the resulting {@code OrderId}'s index and the order's stack position; those are
 * derived facts, never player-chosen.
 */
public sealed interface Command {

    record PlaceOrder(PlayerId player, OrderType type, PlanetId planet) implements Command {
    }
}
