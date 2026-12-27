package engine;

import engine.command.Command;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.view.PlayerView;
import java.util.List;

/**
 * The engine facade: the single entry point through which a client reaches {@code reduce},
 * {@code viewFor}, and {@code legalCommands} (docs/architecture.md §3).
 */
public interface Engine {

    /** Applies one command. Pure: no I/O, no mutation of {@code state}. */
    ReduceResult reduce(GameState state, Command command);

    /**
     * A redacted snapshot of {@code state} for {@code player} (hidden info removed). Scoped to
     * bootstrap/reconnect (docs/architecture.md §6) — not the steady-state client channel.
     */
    PlayerView viewFor(GameState state, PlayerId player);

    /**
     * Whose decisions the player at {@code seat} makes right now: his own, or in the scenario Trump
     * Card those of the Overmind nobody plays ({@code SCEN-BW-550}). {@link #viewFor} and {@link
     * #legalCommands} are to be asked for that player, and his commands accepted from {@code seat}.
     */
    PlayerId actingAs(GameState state, PlayerId seat);

    /** What {@code player} may legally do right now — drives UI, bots, validation, tests. */
    List<Command> legalCommands(GameState state, PlayerId player);
}
