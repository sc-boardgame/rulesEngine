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
     * {@code player}'s mandatory first act on his Execution-Phase turn ({@code
     * EXEC-BG-010/020/030}): reveals his top-of-stack {@code order}, making its type public to
     * every viewer, without yet resolving it. Legal only when nothing is already revealed for
     * {@code player} — {@code ExecuteOrder}/{@code TakeEventCardOption} are the two follow-ups
     * once this succeeds. Kept a separate command (rather than bundled into the follow-up, as it
     * was through M4.3) so a type-specific frame (M4.4's {@code Frame.BuildFrame}, pushed on this
     * reveal) can stay open across further commands before the order actually returns — bundling
     * reveal with return-and-advance would close that frame in the same instant it opens.
     */
    record RevealOrder(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code player} resolves the order already revealed for him this turn ({@code
     * EXEC-BG-030}): the token returns to his play area, revealing the next order below (if any)
     * on that planet's stack. Legal only when {@code order} is exactly the one currently revealed
     * for {@code player} — it no longer performs the reveal itself. Whatever {@code OrderType}
     * the order turns out to be, execution is a no-op beyond the token return until Build-specific
     * effects arrive at M4.4/M4.5. There is deliberately no Pass/skip variant during the Execution
     * Phase: {@code RuleId.EXEC_BG_040} ("passing is not allowed") holds by construction, since
     * {@code legalCommands} can never offer a command shape this sealed interface doesn't have.
     */
    record ExecuteOrder(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code player} declines to execute the order already revealed for him this turn and instead
     * draws an Event card ({@code EXEC-BG-050}, the Event-card option). {@code order} must name
     * that exact revealed order — its token returns to the play area exactly like
     * {@code ExecuteOrder} does, but its ability is never used. Obstruction ({@code EXEC-BG-070})
     * is not modeled by this command at all; it is deferred (see {@code m4-build-order-plan.md}'s
     * M4.7).
     */
    record TakeEventCardOption(PlayerId player, OrderId order) implements Command {
    }
}
