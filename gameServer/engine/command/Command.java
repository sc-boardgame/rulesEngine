package engine.command;

import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.Optional;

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

    /**
     * {@code player} declines to execute and instead draws an Event card ({@code EXEC-BG-050},
     * the Event-card option). {@code order}, when present, names the specific top-of-stack order
     * being forfeited instead of executed — its token returns to the play area exactly like
     * {@code ExecuteOrder} does, but its ability is never used and (unlike {@code EXEC-BG-030}'s
     * execution) its type is never revealed to any viewer. {@code order} is empty exactly when
     * {@code player} is obstructed ({@code EXEC-BG-070}: none of their orders are currently
     * top-of-stack) — the involuntary case, where nothing returns, only the draw happens.
     */
    record TakeEventCardOption(PlayerId player, Optional<OrderId> order) implements Command {
    }
}
