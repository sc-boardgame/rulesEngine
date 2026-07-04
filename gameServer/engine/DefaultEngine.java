package engine;

import engine.command.Command;
import engine.event.Event;
import engine.reduce.LegalCommands;
import engine.reduce.ReduceOutcome;
import engine.reduce.Reducer;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.view.EventView;
import engine.view.PlayerView;
import engine.view.ViewProjector;
import java.util.List;

/**
 * The default {@link Engine} implementation: a thin, stateless facade that delegates each operation
 * to the pure functions that implement it — {@link Reducer}, {@link ViewProjector},
 * {@link LegalCommands}. It holds no state of its own; all game state lives in the {@link GameState}
 * values passed through it.
 */
final class DefaultEngine implements Engine {

    @Override
    public ReduceOutcome reduce(GameState state, Command command) {
        return Reducer.reduce(state, command);
    }

    @Override
    public PlayerView viewFor(GameState state, PlayerId player) {
        return ViewProjector.viewFor(state, player);
    }

    @Override
    public List<Command> legalCommands(GameState state, PlayerId player) {
        return LegalCommands.legalCommands(state, player);
    }

    @Override
    public EventView redact(Event event, PlayerId viewer) {
        return ViewProjector.redact(event, viewer);
    }

    @Override
    public List<EventView> redact(List<Event> events, PlayerId viewer) {
        return ViewProjector.redact(events, viewer);
    }
}
