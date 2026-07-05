package engine;

import engine.catalog.Catalog;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.Applier;
import engine.reduce.Decider;
import engine.reduce.Decider.DecideOutcome;
import engine.state.GameState;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.view.PlayerView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The facade's only implementation (architecture.md §3): composes {@code Decider.decide} and
 * {@code Applier.apply} into {@code reduce} exactly as §3.1 describes — decide the command; if
 * refused, return the rejection; otherwise fold the returned events through {@code apply} in
 * order. Constructed with the one {@link Catalog} instance {@code decide} resolves catalog-bound
 * facts (e.g. {@code PLAN-BG-015}'s per-type order-token supply) against — the same instance
 * {@code CatalogExporter} exports, per architecture.md §11.
 */
public final class EngineImpl implements Engine {

    private final Catalog catalog;

    public EngineImpl(Catalog catalog) {
        this.catalog = catalog;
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

    /**
     * Tries every candidate command shape and offers only those {@code decide} itself would
     * accept — the same predicates, so the two can never drift apart (architecture.md §3). At M3
     * that's every {@code (OrderType, PlanetId)} combination; planets are iterated in a
     * deterministic (name) order rather than the backing map's own order.
     */
    @Override
    public List<Command> legalCommands(GameState state, PlayerId player) {
        List<PlanetId> planets = state.planets().keySet().stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (OrderType type : OrderType.values()) {
            for (PlanetId planet : planets) {
                Command candidate = new Command.PlaceOrder(player, type, planet);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }
}
