package engine;

import engine.command.Command;
import engine.event.Event;
import engine.reduce.ReduceOutcome;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.view.EventView;
import engine.view.PlayerView;
import java.util.List;

/**
 * The engine facade — the single entry point to the rules engine (architecture.md §3). Everything
 * the engine can do is reachable through these pure operations:
 *
 * <ul>
 *   <li>{@link #reduce} — apply one command, yielding the next state plus events and open requests,
 *       or a typed rejection. No I/O, no mutation of the input.</li>
 *   <li>{@link #viewFor} — the redacted, per-player projection of a state (hidden info removed).</li>
 *   <li>{@link #legalCommands} — what a player may legally do right now (drives UI, bots, tests).</li>
 *   <li>{@link #redact} — the redacted, per-player projection of one or more events, for shipping
 *       per-player deltas (hidden info removed) separately from the canonical log.</li>
 * </ul>
 *
 * <p>Persistence (the command log, the snapshot-stack cache — architecture.md §7) lives behind this
 * facade and is a later milestone; nothing here depends on it.
 */
public interface Engine {

    /** Applies one command, returning either the accepted result or a typed rejection. */
    ReduceOutcome reduce(GameState state, Command command);

    /** The redacted view of {@code state} for one player (hidden information removed). */
    PlayerView viewFor(GameState state, PlayerId player);

    /** The commands {@code player} may legally issue against {@code state} right now. */
    List<Command> legalCommands(GameState state, PlayerId player);

    /**
     * The redacted view of one {@code event} for {@code viewer}. {@code reduce} still returns full
     * canonical events (the log/applier truth); this is a separate, on-the-way-out step for
     * shipping per-player deltas (architecture.md §6).
     */
    EventView redact(Event event, PlayerId viewer);

    /** The redacted view of each event in {@code events}, for {@code viewer}, in order. */
    List<EventView> redact(List<Event> events, PlayerId viewer);

    /** A ready-to-use engine implementation. */
    static Engine create() {
        return new DefaultEngine();
    }
}
