package engine;

import engine.catalog.Catalog;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.view.PlayerView;
import java.util.List;

/**
 * The facade's only implementation (docs/architecture.md §3): composes {@code Decider.decide} and
 * {@code Applier.apply} into {@code reduce} exactly as §3.1 describes — decide the command; if
 * refused, return the rejection; otherwise fold the returned events through {@code apply} in
 * order. Constructed with the one {@link Catalog} instance {@code decide} resolves catalog-bound
 * facts (e.g. {@code PLAN-BG-015}'s per-type order-token supply) against — the same instance
 * {@code CatalogExporter} exports, per docs/architecture.md §11. {@code legalCommands} itself is
 * {@link LegalCommandGenerator}'s job, a sibling class, so this facade stays a plain composition
 * of the three methods {@link Engine} declares.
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
        return PlayerView.of(state, player);
    }

    @Override
    public List<Command> legalCommands(GameState state, PlayerId player) {
        return legalCommandGenerator.generate(state, player);
    }
}
