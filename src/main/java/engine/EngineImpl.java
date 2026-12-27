package engine;

import engine.catalog.Catalog;
import engine.command.Command;
import engine.event.Event;
import engine.query.ScenarioQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.view.PlayerView;
import java.util.List;

/**
 * The {@link Engine} facade implementation: composes {@code Decider.decide} and
 * {@code Applier.apply} into {@code reduce} (docs/architecture.md §3.1). Holds the shared
 * {@link Catalog} instance that both use. {@code legalCommands} delegated to
 * {@link LegalCommandGenerator}.
 */
public final class EngineImpl implements Engine {

    private final Catalog catalog;
    private final LegalCommandGenerator legalCommandGenerator;

    public EngineImpl(Catalog catalog) {
        this.catalog = catalog;
        this.legalCommandGenerator = new LegalCommandGenerator(catalog);
    }

    @Override
    public ReduceResult reduce(GameState state, Command command) {
        return switch (Decider.decide(state, catalog, command)) {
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
        return PlayerView.of(Decider.opened(state, catalog), player, catalog);
    }

    @Override
    public PlayerId actingAs(GameState state, PlayerId seat) {
        return ScenarioQuery.actingAs(state, seat);
    }

    @Override
    public List<Command> legalCommands(GameState state, PlayerId player) {
        return legalCommandGenerator.generate(Decider.opened(state, catalog), player);
    }
}
