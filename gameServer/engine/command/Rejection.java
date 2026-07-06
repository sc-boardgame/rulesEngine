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
     * RuleId.RND_BG_030}), or {@code ExecuteOrder} before it has ({@code RuleId.RND_BG_040}).
     */
    record WrongPhase(RuleId rule) implements Rejection {
    }

    /**
     * {@code order} is not currently the visible, top-of-stack token on its planet, or does not
     * belong to the acting player ({@code RuleId.EXEC_BG_020}).
     */
    record OrderNotExecutable(OrderId order, RuleId rule) implements Rejection {
    }

    /**
     * {@code player} submitted the involuntary, no-order form of the Event-card option
     * ({@code Command.TakeEventCardOption} with no order named) while not actually obstructed —
     * they still have at least one top-of-stack order of their own ({@code RuleId.EXEC_BG_070}).
     */
    record NotObstructed(PlayerId player, RuleId rule) implements Rejection {
    }
}
