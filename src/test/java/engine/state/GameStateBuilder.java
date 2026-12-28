package engine.state;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * A mutable, fluent test fixture that constructs a legal {@link GameState} directly — the
 * docs/implementation-plan.md M1 stand-in for real interactive Setup (M6). Every id placed through
 * this builder must already exist (drawn from {@code engine.catalog.CatalogFixtures} for
 * catalog-bound ids); it never mints one, per docs/architecture.md §4 principle 2.
 *
 * <p>Unset collections default to empty; {@code round}/{@code ruleset} default to {@code 1}/
 * base-game-no-variants; {@code rng} defaults to {@link Rng#seeded} of {@code 0} unless
 * {@link #seed} is called. {@code firstPlayer} and {@code turnOrder} have no sensible default and
 * must be set before {@link #build()}.
 */
public final class GameStateBuilder {

    private int round = 1;
    private PlayerId firstPlayer;
    private PVector<PlayerId> turnOrder = TreePVector.empty();
    private PVector<Frame> stack = TreePVector.empty();
    private long seed = 0L;
    private boolean broodWar = false;
    private PSet<Variant> variants = HashTreePSet.empty();

    private final Map<PlayerId, Player> players = new LinkedHashMap<>();
    private final Map<PlanetId, Planet> planets = new LinkedHashMap<>();
    private final Map<RouteId, NavigationRoute> routes = new LinkedHashMap<>();
    private final Map<UnitId, Unit> units = new LinkedHashMap<>();
    private final Map<OrderId, Order> orders = new LinkedHashMap<>();
    private final Map<PlanetId, List<OrderId>> orderStacksByPlanet = new LinkedHashMap<>();
    private final Map<BaseId, Base> bases = new LinkedHashMap<>();
    private final Map<InstallationId, Installation> installations = new LinkedHashMap<>();
    private final Map<TransportId, Transport> transports = new LinkedHashMap<>();
    private final Map<ResourceCardId.AreaResourceCardId, ResourceCard> resourceCards = new LinkedHashMap<>();
    private final Map<EventCardId, EventCard> eventCards = new LinkedHashMap<>();
    private PVector<EventCardId> eventDeck = TreePVector.empty();
    private final Map<GuardTokenId, GuardToken> guardTokens = new LinkedHashMap<>();
    private final Map<ConquestPointTokenId, ConquestPointToken> conquestPointTokens = new LinkedHashMap<>();
    private final Map<PlayerId, Integer> transportImmunity = new LinkedHashMap<>();
    private final Map<ScenarioItem, ScenarioItemPlace> scenarioItems = new LinkedHashMap<>();

    public GameStateBuilder round(int round) {
        this.round = round;
        return this;
    }

    public GameStateBuilder firstPlayer(PlayerId firstPlayer) {
        this.firstPlayer = firstPlayer;
        return this;
    }

    public GameStateBuilder turnOrder(PlayerId... order) {
        this.turnOrder = TreePVector.from(java.util.List.of(order));
        return this;
    }

    public GameStateBuilder stack(Frame... frames) {
        this.stack = TreePVector.from(java.util.List.of(frames));
        return this;
    }

    public GameStateBuilder seed(long seed) {
        this.seed = seed;
        return this;
    }

    public GameStateBuilder broodWar(boolean broodWar) {
        this.broodWar = broodWar;
        return this;
    }

    public GameStateBuilder variant(Variant variant) {
        this.variants = this.variants.plus(variant);
        return this;
    }

    public GameStateBuilder player(Player player) {
        players.put(player.id(), player);
        return this;
    }

    /** {@code depletion} defaults every area to {@link Depletion#NONE}. */
    public GameStateBuilder planet(PlanetId id, int areaCount) {
        PVector<Depletion> depletion = TreePVector.empty();
        for (int i = 0; i < areaCount; i++) {
            depletion = depletion.plus(Depletion.NONE);
        }
        planets.put(id, new Planet(id, Optional.empty(), depletion));
        return this;
    }

    /** {@code GAL-BG-010}: a drawn-but-not-yet-placed planet, still held in {@code owner}'s hand. */
    public GameStateBuilder planetInHand(PlanetId id, int areaCount, PlayerId owner) {
        PVector<Depletion> depletion = TreePVector.empty();
        for (int i = 0; i < areaCount; i++) {
            depletion = depletion.plus(Depletion.NONE);
        }
        planets.put(id, new Planet(id, Optional.of(owner), depletion));
        return this;
    }

    /** Overrides one already-added planet's area to a non-default {@link Depletion} status. */
    public GameStateBuilder depleteArea(PlanetId id, int areaIndex, Depletion depletion) {
        Planet planet = planets.get(id);
        planets.put(id, new Planet(
                planet.id(), planet.inPlayerHand(), planet.depletion().with(areaIndex, depletion)));
        return this;
    }

    public GameStateBuilder route(RouteId id, RouteEndpoint a, RouteEndpoint b) {
        routes.put(id, new NavigationRoute.NormalRoute(id, a, b));
        return this;
    }

    public GameStateBuilder zAxisRoute(RouteId id, RouteEndpoint majorEnd, RouteEndpoint minorEnd) {
        routes.put(id, new NavigationRoute.ZAxisRoute(id, majorEnd, minorEnd));
        return this;
    }

    public GameStateBuilder unit(UnitId id, PlanetId planet, int areaIndex) {
        units.put(id, new Unit(id, planet, areaIndex));
        return this;
    }

    /** {@code RuleId.KEY_BW_260}: same as {@link #unit}, but already mind-controlled by {@code controller}. */
    public GameStateBuilder mindControlledUnit(UnitId id, PlanetId planet, int areaIndex, PlayerId controller) {
        units.put(id, new Unit(id, new UnitLocation.InArea(planet, areaIndex), Optional.of(controller)));
        return this;
    }

    /** {@code RuleId.HERO_BW_020}: same as {@link #unit}, but already a hero granted by {@code card}. */
    public GameStateBuilder heroUnit(UnitId id, PlanetId planet, int areaIndex, LeadershipCardId card) {
        units.put(id, new Unit(
                id, new UnitLocation.InArea(planet, areaIndex), Optional.empty(), Optional.of(card)));
        return this;
    }

    public GameStateBuilder base(BaseId id, PlanetId planet, int areaIndex) {
        bases.put(id, new Base(id, planet, areaIndex));
        return this;
    }

    public GameStateBuilder installation(InstallationId id, PlanetId planet, int areaIndex) {
        installations.put(id, new Installation(id, planet, areaIndex));
        return this;
    }

    public GameStateBuilder transport(TransportId id, RouteId route) {
        transports.put(id, new Transport(id, route));
        return this;
    }

    public GameStateBuilder order(OrderId id, PlanetId planet) {
        orders.put(id, new Order(id, planet));
        orderStacksByPlanet.computeIfAbsent(planet, p -> new ArrayList<>()).add(id);
        return this;
    }

    public GameStateBuilder resourceCard(ResourceCardId.AreaResourceCardId id, PlayerId owner) {
        resourceCards.put(id, new ResourceCard(id, Optional.ofNullable(owner)));
        return this;
    }

    public GameStateBuilder eventCard(EventCardId id, EventCardLocation location) {
        eventCards.put(id, new EventCard(id, location));
        return this;
    }

    public GameStateBuilder eventDeck(EventCardId... ids) {
        this.eventDeck = TreePVector.from(java.util.List.of(ids));
        return this;
    }

    public GameStateBuilder guardToken(GuardTokenId id, PlanetId planet, int areaIndex) {
        guardTokens.put(id, new GuardToken(id, planet, areaIndex));
        return this;
    }

    public GameStateBuilder conquestPointToken(ConquestPointTokenId id, PlanetId planet, int areaIndex) {
        conquestPointTokens.put(id, new ConquestPointToken(id, planet, areaIndex));
        return this;
    }

    /** (Return To Aiur, BW11) {@code GameState.transportImmunity}'s entry for {@code player}. */
    public GameStateBuilder transportImmunity(PlayerId player, int regroupingPhasesLeft) {
        transportImmunity.put(player, regroupingPhasesLeft);
        return this;
    }

    public GameStateBuilder scenarioItem(ScenarioItem item, ScenarioItemPlace place) {
        scenarioItems.put(item, place);
        return this;
    }

    public GameState build() {
        if (firstPlayer == null) {
            throw new IllegalStateException("firstPlayer must be set");
        }
        return new GameState(
                new Flow(round, firstPlayer, turnOrder, stack),
                Rng.seeded(seed),
                new Ruleset(broodWar, variants),
                pmapOf(players),
                pmapOf(planets),
                pmapOf(routes),
                pmapOf(units),
                pmapOf(orders),
                pvectorMapOf(orderStacksByPlanet),
                pmapOf(bases),
                pmapOf(installations),
                pmapOf(transports),
                pmapOf(resourceCards),
                pmapOf(eventCards),
                eventDeck,
                pmapOf(guardTokens),
                pmapOf(conquestPointTokens),
                pmapOf(transportImmunity),
                pmapOf(scenarioItems),
                HashTreePSet.empty(),
                TreePVector.empty()
        );
    }

    private static <K, V> PMap<K, V> pmapOf(Map<K, V> source) {
        return HashTreePMap.from(source);
    }

    private static <K, V> PMap<K, PVector<V>> pvectorMapOf(Map<K, List<V>> source) {
        PMap<K, PVector<V>> result = HashTreePMap.empty();
        for (Map.Entry<K, List<V>> entry : source.entrySet()) {
            result = result.plus(entry.getKey(), TreePVector.from(entry.getValue()));
        }
        return result;
    }
}
