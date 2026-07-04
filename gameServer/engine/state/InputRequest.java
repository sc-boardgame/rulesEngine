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
 * <p>Sealed for the same exhaustiveness reason as {@link Frame}. At M3 the only request raised is
 * {@link AwaitOrderPlacement}.
 */
public sealed interface InputRequest extends Serializable permits InputRequest.AwaitOrderPlacement {

    /** The player who must act to satisfy this request. */
    PlayerId player();

    /** The engine is awaiting {@code player}'s order placement during Planning (PLAN-BG-020). */
    record AwaitOrderPlacement(PlayerId player) implements InputRequest {
        public AwaitOrderPlacement {
            Objects.requireNonNull(player, "player");
        }
    }
}
