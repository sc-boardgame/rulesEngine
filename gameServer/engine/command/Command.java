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
     * once this succeeds, and neither performs the reveal itself. Kept a separate command (rather
     * than bundled into the follow-up, as it was through M4.3) so the player retains a genuine
     * choice, once the type is public, between actually executing it and taking the Event-card
     * option instead ({@code EXEC-BG-050}) — bundling reveal with resolution would collapse that
     * choice into the same command.
     */
    record RevealOrder(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code player} commits to executing the order already revealed for him this turn ({@code
     * EXEC-BG-030}). Legal only when {@code order} is exactly the one currently revealed for
     * {@code player}. For a Build order with at least one reachable sub-step ({@code
     * BLD-BG-020}), this is what pushes {@code Frame.BuildFrame} — the token does *not* return
     * yet, since the order's sub-steps (driven by {@code PassBuildStep}, real construction
     * commands from M4.5) still need to resolve first. Every other case (Mobilize/Research, or a
     * Build order with neither a friendly base nor unit at all, {@code BLD-BG-070}) is still a
     * no-op beyond the immediate token return until content arrives (M4.5/M7/M10). There is
     * deliberately no Pass/skip variant during the Execution Phase: {@code RuleId.EXEC_BG_040}
     * ("passing is not allowed") holds by construction, since {@code legalCommands} can never
     * offer a command shape this sealed interface doesn't have.
     */
    record ExecuteOrder(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code player} declines to execute the order already revealed for him this turn and instead
     * draws an Event card ({@code EXEC-BG-050}, the Event-card option). {@code order} must name
     * that exact revealed order — its token returns to the play area exactly like
     * {@code ExecuteOrder} does, but its ability is never used. Only available before {@code
     * ExecuteOrder} has committed to the order (a Build order whose {@code Frame.BuildFrame} is
     * already open can no longer take this option — {@code PassBuildStep} is the only way
     * forward). Obstruction ({@code EXEC-BG-070}) is not modeled by this command at all; it is
     * deferred (see {@code m4-build-order-plan.md}'s M4.7).
     */
    record TakeEventCardOption(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code player} advances the open {@code Frame.BuildFrame} for his revealed Build {@code
     * order} past its current sub-step ({@code BLD-BG-030}: fixed order, no revisiting) — the
     * explicit act of moving on, whether or not anything was actually built at the current step
     * (M4.4 has no real construction content yet; that arrives at M4.5). Legal only when a {@code
     * Frame.BuildFrame} for exactly this {@code order} is open for {@code player}. If another
     * sub-step is still reachable ({@code engine.query.BuildOrderQuery}), the frame's {@code step}
     * moves to it; otherwise this is the order's last sub-step, and the token returns to {@code
     * player}'s play area exactly like {@code ExecuteOrder}'s non-Build no-op path, popping the
     * frame and advancing the Execution Phase's turn cursor.
     */
    record PassBuildStep(PlayerId player, OrderId order) implements Command {
    }
}
