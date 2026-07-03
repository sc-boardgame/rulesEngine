package engine.command;

import engine.state.PlayerId;
import java.io.Serializable;
import java.util.Objects;

/**
 * A player's input to the engine — the only way the game state changes (architecture.md §3). Each
 * command must satisfy an open {@link engine.state.InputRequest} and pass the relevant rule
 * predicates; otherwise the reducer returns a typed {@link Rejection}.
 *
 * <p>{@code Command} is {@code Serializable} because the durable source of truth is the command log
 * (architecture.md §7): the sequence of player commands (plus resolved RNG outcomes) is what makes
 * a game re-foldable and replayable.
 *
 * <p>Sealed so the reducer's {@code switch} over commands is exhaustive (architecture.md §2). At M2
 * the only command the walking skeleton needs is {@link Pass} — the "simplest possible order" the
 * plan calls for (implementation-plan.md M2) to drive the interaction machine end to end. Real
 * order-placement / execution / combat commands arrive with their milestones.
 */
public sealed interface Command extends Serializable permits Command.Pass {

    /** The player issuing this command. */
    PlayerId player();

    /**
     * The trivial M2 order: the active player passes their turn, advancing the flow machine without
     * touching any entities. It exists to exercise the spine (push a frame, request input, accept a
     * command, emit an event, pop) and is superseded by real Planning commands in M3.
     */
    record Pass(PlayerId player) implements Command {
        public Pass {
            Objects.requireNonNull(player, "player");
        }
    }
}
