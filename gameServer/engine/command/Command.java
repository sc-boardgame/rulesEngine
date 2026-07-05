package engine.command;

import engine.state.OrderId;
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

    /**
     * {@code player} reveals and executes his top-of-stack {@code order} ({@code
     * EXEC-BG-010/020/030}, M4.2): the token returns to his play area, revealing the next order
     * below (if any) on that planet's stack. Whatever {@code OrderType} the revealed order turns
     * out to be, M4.2 treats execution as a no-op beyond the token return — Build-specific
     * effects arrive at M4.4/M4.5. There is deliberately no Pass/skip variant during the
     * Execution Phase: {@code RuleId.EXEC_BG_040} ("passing is not allowed") holds by
     * construction, since {@code legalCommands} can never offer a command shape this sealed
     * interface doesn't have.
     */
    record ExecuteOrder(PlayerId player, OrderId order) implements Command {
    }
}
