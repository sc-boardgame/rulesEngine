package engine.command;

import engine.rules.RuleId;
import engine.state.PlayerId;
import java.util.Objects;

/**
 * The typed reason a command was refused (architecture.md §3). Rejections are never bare booleans:
 * each carries the {@link RuleId} that governs the refusal, so a client (and the logs) can point at
 * the exact rule in {@code reference/rules.md} that a move violated.
 *
 * <p>Sealed so callers can exhaustively handle every refusal kind. The set grows as rules are
 * implemented.
 */
public sealed interface Rejection
        permits Rejection.NotActivePlayer, Rejection.NothingToResolve, Rejection.UnexpectedCommand,
                Rejection.NoFriendlyPresence {

    /** The rule that governs this refusal. */
    RuleId rule();

    /**
     * The command came from a player other than the one whose turn it is (RND-BG-030: players act
     * in turn).
     */
    record NotActivePlayer(PlayerId player, RuleId rule) implements Rejection {
        public NotActivePlayer {
            Objects.requireNonNull(player, "player");
            Objects.requireNonNull(rule, "rule");
        }
    }

    /**
     * The flow machine is not awaiting any input — the resolution stack is empty, so there is
     * nothing for a command to satisfy.
     */
    record NothingToResolve(RuleId rule) implements Rejection {
        public NothingToResolve {
            Objects.requireNonNull(rule, "rule");
        }
    }

    /**
     * A command arrived that the current open request cannot accept (the wrong kind of decision for
     * the frame on top of the stack).
     */
    record UnexpectedCommand(Command command, RuleId rule) implements Rejection {
        public UnexpectedCommand {
            Objects.requireNonNull(command, "command");
            Objects.requireNonNull(rule, "rule");
        }
    }

    /**
     * The player has no friendly unit or base on the target planet, nor on any planet adjacent to
     * it (PLAN-BG-040) — an order may only be placed where the player has presence or reach.
     */
    record NoFriendlyPresence(RuleId rule) implements Rejection {
        public NoFriendlyPresence {
            Objects.requireNonNull(rule, "rule");
        }
    }
}
