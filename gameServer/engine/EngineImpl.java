package engine;

import engine.command.Command;
import engine.event.Event;
import engine.reduce.Applier;
import engine.reduce.Decider;
import engine.reduce.Decider.DecideOutcome;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.view.PlayerView;
import java.util.List;

/**
 * The facade's only implementation (architecture.md §3): composes {@code Decider.decide} and
 * {@code Applier.apply} into {@code reduce} exactly as §3.1 describes — decide the command; if
 * refused, return the rejection; otherwise fold the returned events through {@code apply} in
 * order.
 */
public final class EngineImpl implements Engine {

    @Override
    public ReduceResult reduce(GameState state, Command command) {
        return switch (Decider.decide(state, command)) {
            case DecideOutcome.Refused refused -> new ReduceResult.Refused(refused.rejection());
            case DecideOutcome.Decided decided -> {
                GameState next = state;
                for (Event event : decided.events()) {
                    next = Applier.apply(next, event);
                }
                yield new ReduceResult.Reduced(next, decided.events());
            }
        };
    }

    @Override
    public PlayerView viewFor(GameState state, PlayerId player) {
        return new PlayerView(player, state);
    }

    /**
     * Tries every candidate command shape and offers only those {@code decide} itself would
     * accept — the same predicates, so the two can never drift apart (architecture.md §3). The
     * only shape at M2 is {@code Pass(player)}.
     */
    @Override
    public List<Command> legalCommands(GameState state, PlayerId player) {
        Command candidate = new Command.Pass(player);
        return switch (Decider.decide(state, candidate)) {
            case DecideOutcome.Decided decided -> List.of(candidate);
            case DecideOutcome.Refused refused -> List.of();
        };
    }
}
