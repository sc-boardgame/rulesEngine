package engine;

import engine.catalog.Catalog;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.Applier;
import engine.reduce.Decider;
import engine.reduce.Decider.DecideOutcome;
import engine.state.GameState;
import engine.state.OrderId;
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
     * accept — the same predicates, so the two can never drift apart (architecture.md §3). Every
     * {@code (OrderType, PlanetId)} combination is tried for {@code PlaceOrder} (M3; planets in
     * deterministic name order); every one of {@code player}'s own currently-placed orders is
     * tried for {@code RevealOrder}, {@code ExecuteOrder}, {@code TakeEventCardOption}, and
     * {@code PassBuildStep} (deterministic {@code (type, special, index)} order) — {@code decide}
     * itself rejects whichever command shape doesn't match the phase currently on top of the flow
     * stack, the current player, an order's ownership/reachability, whether that order is the one
     * currently revealed, or (for {@code PassBuildStep}) whether its {@code Frame.BuildFrame} is
     * open, so offering all of these unconditionally still yields exactly the legal set.
     */
    @Override
    public List<Command> legalCommands(GameState state, PlayerId player) {
        List<Command> legal = new ArrayList<>();
        legal.addAll(legalPlaceOrders(state, player));
        legal.addAll(legalRevealOrders(state, player));
        legal.addAll(legalExecuteOrders(state, player));
        legal.addAll(legalTakeEventCardOptions(state, player));
        legal.addAll(legalPassBuildSteps(state, player));
        return legal;
    }

    private List<Command> legalPlaceOrders(GameState state, PlayerId player) {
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

    private List<Command> legalRevealOrders(GameState state, PlayerId player) {
        List<OrderId> candidateIds = state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparing(OrderId::type)
                        .thenComparing(OrderId::special)
                        .thenComparingInt(OrderId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (OrderId id : candidateIds) {
            Command candidate = new Command.RevealOrder(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    private List<Command> legalExecuteOrders(GameState state, PlayerId player) {
        List<OrderId> candidateIds = state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparing(OrderId::type)
                        .thenComparing(OrderId::special)
                        .thenComparingInt(OrderId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (OrderId id : candidateIds) {
            Command candidate = new Command.ExecuteOrder(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * Every one of {@code player}'s own orders is tried as the Event-card option's named order
     * (deterministic {@code (type, special, index)} order, matching {@link #legalExecuteOrders});
     * {@code decide} accepts only the one currently revealed for {@code player}, if any.
     */
    private List<Command> legalTakeEventCardOptions(GameState state, PlayerId player) {
        List<OrderId> candidateIds = state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparing(OrderId::type)
                        .thenComparing(OrderId::special)
                        .thenComparingInt(OrderId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (OrderId id : candidateIds) {
            Command candidate = new Command.TakeEventCardOption(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * Every one of {@code player}'s own orders is tried as {@code PassBuildStep}'s named order
     * (same deterministic order as {@link #legalExecuteOrders}); {@code decide} accepts only the
     * one whose {@code Frame.BuildFrame} is currently open for {@code player}.
     */
    private List<Command> legalPassBuildSteps(GameState state, PlayerId player) {
        List<OrderId> candidateIds = state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparing(OrderId::type)
                        .thenComparing(OrderId::special)
                        .thenComparingInt(OrderId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (OrderId id : candidateIds) {
            Command candidate = new Command.PassBuildStep(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }
}
