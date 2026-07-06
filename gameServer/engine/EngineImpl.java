package engine;

import engine.catalog.BuildingDefId;
import engine.catalog.Catalog;
import engine.catalog.Cost;
import engine.catalog.Faction;
import engine.catalog.ModuleDefId;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.ResourceType;
import engine.catalog.UnitDefId;
import engine.command.Command;
import engine.event.Event;
import engine.query.ResourcePaymentQuery;
import engine.reduce.Applier;
import engine.reduce.Decider;
import engine.reduce.Decider.DecideOutcome;
import engine.state.BuildStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.RouteId;
import engine.view.PlayerView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pcollections.PVector;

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
     *
     * <p><b>M4.5's five construction commands are a documented exception</b> to "every candidate
     * shape is tried": each carries a {@code payment: Map<ResourceCardId, Integer>} — an
     * unbounded worker-to-Resource-card assignment, unlike every other command's small enumerable
     * parameter space. Rather than search that space, this offers at most one canonical payment
     * per construction candidate ({@link #canonicalPayment}: permanent resources first, then
     * owned area cards, never force-mining) and tries only that. A real client is not limited to
     * this canonical payment — it composes its own choice via the same {@code
     * ResourcePaymentQuery} reads this uses and submits it directly to {@code Engine.reduce},
     * which {@code Decider.decide} validates independently of anything offered here (the same way
     * a human player assigns workers at the table and the rules are checked after the fact).
     * Consequently, the standing "every accepted command was offered" property test is scoped to
     * exclude these five commands' {@code payment} field specifically — a player-chosen payment
     * {@code decide} would accept need not appear here verbatim, only the canonical one does.
     */
    @Override
    public List<Command> legalCommands(GameState state, PlayerId player) {
        List<Command> legal = new ArrayList<>();
        legal.addAll(legalPlaceOrders(state, player));
        legal.addAll(legalRevealOrders(state, player));
        legal.addAll(legalExecuteOrders(state, player));
        legal.addAll(legalTakeEventCardOptions(state, player));
        legal.addAll(legalPassBuildSteps(state, player));
        legal.addAll(legalBuildWorkers(state, player));
        legal.addAll(legalBuildTransport(state, player));
        legal.addAll(legalBuildUnit(state, player));
        legal.addAll(legalBuildBase(state, player));
        legal.addAll(legalPurchaseBuildingOrModule(state, player));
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

    /**
     * {@code count = 1} is the one representative quantity offered ({@code BLD-BG-080} allows any
     * number — see this class's {@code legalCommands} javadoc for why the whole space isn't tried).
     */
    private List<Command> legalBuildWorkers(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frame = openBuildFrame(state, player, BuildStep.UNITS);
        if (frame.isEmpty()) {
            return List.of();
        }
        Faction faction = catalog.leaders().get(player);
        Cost cost = catalog.workers().get(faction).cost();
        Optional<Map<ResourceCardId, Integer>> payment = canonicalPayment(state, player, cost);
        if (payment.isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.BuildWorkers(player, frame.get().order(), 1, payment.get());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided
                ? List.of(candidate) : List.of();
    }

    /** Every navigation route in the galaxy is tried, in index order; {@code decide} keeps only the reachable ones. */
    private List<Command> legalBuildTransport(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frame = openBuildFrame(state, player, BuildStep.UNITS);
        if (frame.isEmpty()) {
            return List.of();
        }
        Faction faction = catalog.leaders().get(player);
        Cost cost = catalog.transports().get(faction).cost();
        Optional<Map<ResourceCardId, Integer>> payment = canonicalPayment(state, player, cost);
        if (payment.isEmpty()) {
            return List.of();
        }
        List<RouteId> routes = state.routes().keySet().stream()
                .sorted(Comparator.comparingInt(RouteId::index))
                .toList();
        List<Command> legal = new ArrayList<>();
        for (RouteId route : routes) {
            Command candidate = new Command.BuildTransport(player, frame.get().order(), route, payment.get());
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** Every catalog unit type (deterministic key order) at every area of the order's active planet is tried. */
    private List<Command> legalBuildUnit(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.UNITS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BuildFrame frame = frameOpt.get();
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        List<UnitDefId> unitTypes = catalog.units().keySet().stream()
                .sorted(Comparator.comparing(UnitDefId::key))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (UnitDefId unitType : unitTypes) {
            Cost cost = catalog.units().get(unitType).cost();
            Optional<Map<ResourceCardId, Integer>> payment = canonicalPayment(state, player, cost);
            if (payment.isEmpty()) {
                continue;
            }
            for (int area = 0; area < planetDef.areaCount(); area++) {
                Command candidate = new Command.BuildUnit(player, frame.order(), unitType, area, payment.get());
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /** Every area of the order's active planet is tried as the new base's location. */
    private List<Command> legalBuildBase(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.BASE);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BuildFrame frame = frameOpt.get();
        Faction faction = catalog.leaders().get(player);
        Cost cost = catalog.bases().get(faction).cost();
        Optional<Map<ResourceCardId, Integer>> payment = canonicalPayment(state, player, cost);
        if (payment.isEmpty()) {
            return List.of();
        }
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));

        List<Command> legal = new ArrayList<>();
        for (int area = 0; area < planetDef.areaCount(); area++) {
            Command candidate = new Command.BuildBase(player, frame.order(), area, payment.get());
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** Every catalog building, then every catalog module (deterministic order), is tried as the named upgrade. */
    private List<Command> legalPurchaseBuildingOrModule(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.UPGRADES);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BuildFrame frame = frameOpt.get();

        List<Command> legal = new ArrayList<>();
        List<BuildingDefId> buildingIds = catalog.buildings().keySet().stream()
                .sorted(Comparator.comparing(BuildingDefId::key))
                .toList();
        for (BuildingDefId id : buildingIds) {
            Optional<Map<ResourceCardId, Integer>> payment =
                    canonicalPayment(state, player, catalog.buildings().get(id).cost());
            if (payment.isEmpty()) {
                continue;
            }
            Command candidate = new Command.PurchaseBuildingOrModule(
                    player, frame.order(), new Command.PurchaseBuildingOrModule.Upgrade.Building(id), payment.get());
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }

        List<ModuleDefId> moduleIds = catalog.modules().keySet().stream()
                .sorted(Comparator.comparing(ModuleDefId::faction).thenComparing(ModuleDefId::type))
                .toList();
        for (ModuleDefId id : moduleIds) {
            Optional<Map<ResourceCardId, Integer>> payment =
                    canonicalPayment(state, player, catalog.modules().get(id).cost());
            if (payment.isEmpty()) {
                continue;
            }
            Command candidate = new Command.PurchaseBuildingOrModule(
                    player, frame.order(), new Command.PurchaseBuildingOrModule.Upgrade.Module(id), payment.get());
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** The open {@code Frame.BuildFrame} belonging to {@code player}, if any, currently at {@code step}. */
    private Optional<Frame.BuildFrame> openBuildFrame(GameState state, PlayerId player, BuildStep step) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BuildFrame buildFrame)) {
            return Optional.empty();
        }
        if (!buildFrame.order().owner().equals(player) || buildFrame.step() != step) {
            return Optional.empty();
        }
        return Optional.of(buildFrame);
    }

    /**
     * See this class's {@code legalCommands} javadoc: one deterministic, non-force-mining
     * assignment covering {@code cost} exactly — permanent resources first (fixed index order),
     * then owned area cards (planet name, then area index) — or empty if no such assignment
     * exists. Never the only valid payment, just one reachable one when any exists.
     */
    private Optional<Map<ResourceCardId, Integer>> canonicalPayment(GameState state, PlayerId player, Cost cost) {
        Player p = state.players().get(player);
        if (cost.mineral() + cost.gas() > p.workerPool().available()) {
            return Optional.empty();
        }
        Map<ResourceCardId, Integer> payment = new LinkedHashMap<>();
        int mineralShortfall = assignFromCards(state, player, ResourceType.MINERAL, cost.mineral(), payment);
        int gasShortfall = assignFromCards(state, player, ResourceType.GAS, cost.gas(), payment);
        if (mineralShortfall > 0 || gasShortfall > 0) {
            return Optional.empty();
        }
        return Optional.of(payment);
    }

    /** Greedily fills {@code needed} units of {@code type} from {@link #candidateCardsOfType}; returns any shortfall. */
    private int assignFromCards(
            GameState state, PlayerId player, ResourceType type, int needed, Map<ResourceCardId, Integer> payment) {
        if (needed <= 0) {
            return 0;
        }
        Player p = state.players().get(player);
        for (ResourceCardId card : candidateCardsOfType(state, player, type)) {
            if (needed <= 0) {
                break;
            }
            Optional<Integer> capacity = ResourcePaymentQuery.capacityOf(catalog, card);
            if (capacity.isEmpty()) {
                continue;
            }
            Integer existing = p.workerPool().working().get(card);
            int room = capacity.get() - (existing == null ? 0 : existing);
            if (room <= 0) {
                continue;
            }
            int assign = Math.min(room, needed);
            payment.merge(card, assign, Integer::sum);
            needed -= assign;
        }
        return needed;
    }

    /** {@code player}'s permanent resources of {@code type} first, then his owned area cards of {@code type}. */
    private List<ResourceCardId> candidateCardsOfType(GameState state, PlayerId player, ResourceType type) {
        List<ResourceCardId> candidates = new ArrayList<>();
        for (int i = 0; i < catalog.permanentResources().size(); i++) {
            if (catalog.permanentResources().get(i).type() == type) {
                candidates.add(new ResourceCardId.PermanentResourceId(player, i));
            }
        }
        state.resourceCards().values().stream()
                .filter(card -> card.owner().equals(Optional.of(player)))
                .filter(card -> ResourcePaymentQuery.typeOf(catalog, card.id()).equals(Optional.of(type)))
                .sorted(Comparator.<ResourceCard, String>comparing(c -> c.id().planet().name())
                        .thenComparingInt(c -> c.id().areaIndex()))
                .forEach(card -> candidates.add(card.id()));
        return candidates;
    }
}
