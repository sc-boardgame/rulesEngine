package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * An outstanding request the next command must satisfy (architecture.md §3, §5): it names the
 * player who must act and what kind of decision is expected. After a command, the engine may still
 * be mid-resolution and need more input; the open requests in {@link Flow#open()} are how it says
 * so.
 *
 * <p>An {@code InputRequest} names <em>who</em> must act and <em>what kind</em> of decision it is —
 * it deliberately does not enumerate the concrete legal moves. That is the job of
 * {@code legalCommands} (architecture.md §3), which keeps this type free of any dependency on the
 * {@code engine.command} package and so keeps {@code engine.state} dependency-free (architecture.md
 * §10).
 *
 * <p>Sealed for the same exhaustiveness reason as {@link Frame}. At M2 the only request the walking
 * skeleton raises is {@link AwaitTurnAction}.
 */
public sealed interface InputRequest extends Serializable permits InputRequest.AwaitTurnAction {

    /** The player who must act to satisfy this request. */
    PlayerId player();

    /** The engine is awaiting {@code player}'s action for their turn (RND-BG-030 turn-taking). */
    record AwaitTurnAction(PlayerId player) implements InputRequest {
        public AwaitTurnAction {
            Objects.requireNonNull(player, "player");
        }
    }
}
