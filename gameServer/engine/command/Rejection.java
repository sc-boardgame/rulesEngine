package engine.command;

import engine.rules.RuleId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;

/**
 * Typed reasons a {@link Command} may be refused (architecture.md §3) — never a bare boolean, so
 * a client (and its logs) can always point at *why*, citing the {@link RuleId} that governs it.
 */
public sealed interface Rejection {

    /**
     * {@code actual} tried to place an order while the Planning Phase's turn schedule
     * ({@code RuleId.PLAN_BG_020}) is still awaiting {@code expected}, or tried to execute an
     * order out of turn while the Execution Phase's cursor ({@code RuleId.EXEC_BG_010}) is still
     * awaiting {@code expected}.
     */
    record NotYourTurn(PlayerId expected, PlayerId actual, RuleId rule) implements Rejection {
    }

    /** {@code player} has no friendly presence on {@code planet} or an adjacent one ({@code RuleId.PLAN_BG_040}). */
    record NoFriendlyPresence(PlanetId planet, RuleId rule) implements Rejection {
    }

    /** {@code player} has no unused {@code type} tokens left to place this round ({@code RuleId.PLAN_BG_015}). */
    record OrderTypeExhausted(OrderType type, RuleId rule) implements Rejection {
    }

    /**
     * A command was submitted for a phase other than the one {@code Flow.stack()}'s root frame
     * says is active — e.g. {@code PlaceOrder} once the Execution Phase has started ({@code
     * RuleId.RND_BG_030}), or {@code RevealOrder}/{@code ExecuteOrder}/{@code
     * TakeEventCardOption} before it has ({@code RuleId.RND_BG_040}).
     */
    record WrongPhase(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.RevealOrder}'s {@code order} is not currently the visible, top-of-stack
     * token on its planet, or does not belong to the acting player ({@code RuleId.EXEC_BG_020}).
     */
    record OrderNotRevealable(OrderId order, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ExecuteOrder}/{@code Command.TakeEventCardOption} named {@code order}, but
     * it is not the order currently revealed for the acting player — either nothing has been
     * revealed yet this turn, or a different order was named ({@code RuleId.EXEC_BG_030}: a
     * player may only resolve an order once it has actually been revealed).
     */
    record OrderNotRevealed(OrderId order, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.RevealOrder} was submitted while {@code revealed} is already pending
     * resolution for the acting player ({@code RuleId.EXEC_BG_030}: only one order may be
     * revealed-and-awaiting-resolution at a time).
     */
    record OrderAlreadyRevealed(OrderId revealed, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PassBuildStep} named {@code order}, but no {@code Frame.BuildFrame} for
     * exactly that order is currently open for the acting player ({@code RuleId.BLD_BG_020}) —
     * either nothing is being built at all right now, or a different order's frame is.
     */
    record NoBuildInProgress(OrderId order, RuleId rule) implements Rejection {
    }
}
