package engine.state;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.pcollections.ConsPStack;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;
import org.pcollections.PStack;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Test fixture builder that constructs legal {@link GameState}s directly — placing
 * planets/areas/units/bases/orders and seeding the RNG deterministically — instead of running
 * interactive Setup (implementation-plan.md §1, M1). Real command-driven Setup arrives in M6;
 * until then this is how every M2–M5 test starts from a realistic mid-game state.
 *
 * <p>Lives in test sources on purpose: it is a testing instrument with construction convenience,
 * not production logic. The engine's own state records stay dumb and logic-free.
 */
public final class GameStateBuilder {

    private Phase phase = Phase.PLANNING;
    private int round = 1;
    private PlayerId firstPlayer;
    private final List<PlayerId> turnOrder = new ArrayList<>();
    private PlayerId activePlayer;
    private Rng rng = Rng.seeded(1L);
    private Ruleset ruleset = Ruleset.baseGame();
    private long nextOrderSeq = 1L;

    /** Flow resolution stack, top-first: {@code stack.get(0)} is the frame on top. */
    private final List<Frame> stack = new ArrayList<>();
    private final List<InputRequest> open = new ArrayList<>();

    private final Map<PlayerId, Player> players = new LinkedHashMap<>();
    private final Map<PlanetId, Planet> planets = new LinkedHashMap<>();
    private final Map<AreaId, Area> areas = new LinkedHashMap<>();
    private final Map<RouteId, Route> routes = new LinkedHashMap<>();
    private final Map<UnitId, Unit> units = new LinkedHashMap<>();
    private final Map<BaseId, Base> bases = new LinkedHashMap<>();
    private final Map<TransportId, Transport> transports = new LinkedHashMap<>();
    private final Map<OrderId, Order> orders = new LinkedHashMap<>();
    private final Map<PlanetId, OrderStack> orderStacks = new LinkedHashMap<>();
    private final Map<ResourceCardId, ResourceCard> resourceCards = new LinkedHashMap<>();
    private final Map<PlayerId, WorkerPool> workerPools = new LinkedHashMap<>();
    private final Map<PlayerId, CombatDeck> combatDecks = new LinkedHashMap<>();
    private EventDeck eventDeck = new EventDeck(TreePVector.empty());
    private final Map<PlayerId, PVector<EventCardId>> drawnEventCards = new LinkedHashMap<>();
    private ConquestTrack conquest = new ConquestTrack(HashTreePMap.empty());

    public GameStateBuilder phase(Phase p) { this.phase = p; return this; }
    public GameStateBuilder round(int r) { this.round = r; return this; }
    public GameStateBuilder firstPlayer(PlayerId p) { this.firstPlayer = p; return this; }
    public GameStateBuilder activePlayer(PlayerId p) { this.activePlayer = p; return this; }
    public GameStateBuilder turnOrder(PlayerId... ps) { this.turnOrder.clear(); this.turnOrder.addAll(List.of(ps)); return this; }
    public GameStateBuilder rng(Rng r) { this.rng = r; return this; }
    public GameStateBuilder seed(long seed) { this.rng = Rng.seeded(seed); return this; }
    public GameStateBuilder ruleset(Ruleset r) { this.ruleset = r; return this; }
    public GameStateBuilder nextOrderSeq(long n) { this.nextOrderSeq = n; return this; }

    /** Sets the resolution stack, given top-first ({@code frames[0]} ends up on top). */
    public GameStateBuilder stack(Frame... frames) { this.stack.clear(); this.stack.addAll(List.of(frames)); return this; }
    public GameStateBuilder open(InputRequest... requests) { this.open.clear(); this.open.addAll(List.of(requests)); return this; }

    public GameStateBuilder player(Player p) { players.put(p.id(), p); return this; }
    public GameStateBuilder planet(Planet p) { planets.put(p.id(), p); return this; }
    public GameStateBuilder area(Area a) { areas.put(a.id(), a); return this; }
    public GameStateBuilder route(Route r) { routes.put(r.id(), r); return this; }
    public GameStateBuilder unit(Unit u) { units.put(u.id(), u); return this; }
    public GameStateBuilder base(Base b) { bases.put(b.id(), b); return this; }
    public GameStateBuilder transport(Transport t) { transports.put(t.id(), t); return this; }
    public GameStateBuilder order(Order o) { orders.put(o.id(), o); return this; }
    public GameStateBuilder orderStack(OrderStack s) { orderStacks.put(s.planet(), s); return this; }
    public GameStateBuilder resourceCard(ResourceCard c) { resourceCards.put(c.id(), c); return this; }
    public GameStateBuilder workerPool(WorkerPool w) { workerPools.put(w.owner(), w); return this; }
    public GameStateBuilder combatDeck(CombatDeck d) { combatDecks.put(d.owner(), d); return this; }
    public GameStateBuilder eventDeck(EventDeck d) { this.eventDeck = d; return this; }
    public GameStateBuilder drawnEventCards(PlayerId p, PVector<EventCardId> cards) { drawnEventCards.put(p, cards); return this; }
    public GameStateBuilder conquest(ConquestTrack c) { this.conquest = c; return this; }

    public GameState build() {
        Entities entities = new Entities(
                pmap(players), pmap(planets), pmap(areas), pmap(routes), pmap(units),
                pmap(bases), pmap(transports), pmap(orders), pmap(orderStacks),
                pmap(resourceCards), pmap(workerPools), pmap(combatDecks),
                eventDeck, pmap(drawnEventCards), conquest);
        Flow flow = new Flow(phase, round, firstPlayer, TreePVector.from(turnOrder), activePlayer,
                pstack(stack), TreePVector.from(open));
        return new GameState(entities, flow, rng, ruleset, visibility(), nextOrderSeq);
    }

    /** Builds a top-first {@link PStack}: {@code src.get(0)} becomes the head (top) of the stack. */
    private static PStack<Frame> pstack(List<Frame> src) {
        PStack<Frame> result = ConsPStack.empty();
        for (int i = src.size() - 1; i >= 0; i--) {
            result = result.plus(src.get(i));
        }
        return result;
    }

    private Visibility visibility() {
        return Visibility.empty();
    }

    private static <K, V> PMap<K, V> pmap(Map<K, V> src) {
        return HashTreePMap.from(src);
    }

    /**
     * A realistic base-game two-player mid-game state used across the M2–M5 suites. It is
     * internally coherent and deliberately exercises the trickier shapes: a permanent Resource
     * card with a {@code null} area (CORE-BG-150), an unclaimed Resource card with a {@code null}
     * owner, an order stack on a planet (PLAN-BG-050), a transport on a route (CORE-BG-070), and
     * the private per-player decks and unread Event cards that the M3 view projector will redact.
     */
    public static GameState twoPlayerMidGame() {
        PlayerId p1 = new PlayerId("p1");
        PlayerId p2 = new PlayerId("p2");

        PlanetId char_ = new PlanetId("char");
        PlanetId aiur = new PlanetId("aiur");
        AreaId char1 = new AreaId("char-1");
        AreaId char2 = new AreaId("char-2");
        AreaId aiur1 = new AreaId("aiur-1");
        AreaId aiur2 = new AreaId("aiur-2");
        RouteId route = new RouteId("char-aiur");

        return new GameStateBuilder()
                .phase(Phase.PLANNING).round(2)
                .firstPlayer(p1).turnOrder(p1, p2).activePlayer(p1)
                .seed(0xCAFEBABEL)
                .ruleset(Ruleset.baseGame())

                .player(new Player(p1, Race.TERRAN, "raynor", 2))
                .player(new Player(p2, Race.PROTOSS, "tassadar", 2))

                .planet(new Planet(char_, "Char", TreePVector.from(List.of(char1, char2))))
                .planet(new Planet(aiur, "Aiur", TreePVector.from(List.of(aiur1, aiur2))))
                .area(new Area(char1, char_, 3))
                .area(new Area(char2, char_, 2))
                .area(new Area(aiur1, aiur, 3))
                .area(new Area(aiur2, aiur, 2))
                .route(new Route(route, char_, aiur, RouteKind.NORMAL))

                .base(new Base(new BaseId("b-p1"), p1, char1))
                .base(new Base(new BaseId("b-p2"), p2, aiur1))
                .unit(new Unit(new UnitId("u1"), p1, "marine", UnitClass.GROUND, char1))
                .unit(new Unit(new UnitId("u2"), p1, "wraith", UnitClass.FLYING, char1))
                .unit(new Unit(new UnitId("u3"), p2, "zealot", UnitClass.GROUND, aiur1))
                .transport(new Transport(new TransportId("t1"), p1, route))

                .order(new Order(new OrderId("o1"), p1, OrderType.BUILD))
                .order(new Order(new OrderId("o2"), p1, OrderType.MOBILIZE))
                .order(new Order(new OrderId("o3"), p2, OrderType.RESEARCH))
                .orderStack(new OrderStack(char_,
                        TreePVector.from(List.of(new OrderId("o1"), new OrderId("o2")))))
                .orderStack(new OrderStack(aiur, TreePVector.from(List.of(new OrderId("o3")))))

                // p1's mineral card at char-1 (claimed); a permanent resource (no area);
                // an unclaimed gas card at aiur-2 (no owner).
                .resourceCard(new ResourceCard(new ResourceCardId("rc-char1"), ResourceKind.MINERAL,
                        3, DepletionState.NORMAL, char1, p1, false, 1))
                .resourceCard(new ResourceCard(new ResourceCardId("rc-perm-p1"), ResourceKind.GAS,
                        1, DepletionState.NORMAL, null, p1, true, 0))
                .resourceCard(new ResourceCard(new ResourceCardId("rc-aiur2"), ResourceKind.GAS,
                        2, DepletionState.PARTIALLY_DEPLETED, aiur2, null, false, 0))

                .workerPool(new WorkerPool(p1, 4, 1))
                .workerPool(new WorkerPool(p2, 5, 0))

                .combatDeck(new CombatDeck(p1,
                        TreePVector.from(List.of(new CombatCardId("t-c1"), new CombatCardId("t-c2"))),
                        TreePVector.from(List.of(new CombatCardId("t-c3"))),
                        TreePVector.empty()))
                .combatDeck(new CombatDeck(p2,
                        TreePVector.from(List.of(new CombatCardId("p-c1"))),
                        TreePVector.empty(),
                        TreePVector.from(List.of(new CombatCardId("p-c2")))))

                .eventDeck(new EventDeck(
                        TreePVector.from(List.of(new EventCardId("e1"), new EventCardId("e2")))))
                .drawnEventCards(p1, TreePVector.from(List.of(new EventCardId("e0"))))

                .conquest(new ConquestTrack(HashTreePMap.<PlayerId, Integer>empty()
                        .plus(p1, 3).plus(p2, 1)))

                .build();
    }

    /**
     * The two-player Planning Phase fixture (M3): a fresh round poised at the very start of the
     * phase, with the flow machine primed to await the first player's turn and real entities in
     * place — a base and a unit on each of two adjacent planets (the {@code twoPlayerMidGame}
     * Char/Aiur topology) so {@code PLAN-BG-040} placement legality is exercisable both on a
     * player's own planet and on the planet adjacent to it. The pending list on the
     * {@link Frame.PhaseFrame} is the flat 8-turn cycle {@code [p1,p2,p1,p2,p1,p2,p1,p2]}
     * (decision #1 in {@code m3-planning-phase-plan.md}: no dedicated {@code PlanningFrame}, four
     * orders per player) — {@code pending.minus(player)} removes only the first occurrence, so it
     * cycles the two players correctly across all eight turns. The stack is
     * {@code [TurnFrame(p1), PhaseFrame(PLANNING, [p1,p2,p1,p2,p1,p2,p1,p2])]} (TurnFrame on top).
     *
     * <p>The open request is still {@link InputRequest.AwaitTurnAction} — a placeholder until
     * {@code AwaitOrderPlacement} lands and supersedes it; the M2 skeleton's {@code Pass} /
     * {@code TurnPassed} vocabulary these tests were built against is being replaced in the same
     * milestone, not extended.
     */
    public static GameState twoPlayerPlanningStart() {
        PlayerId p1 = new PlayerId("p1");
        PlayerId p2 = new PlayerId("p2");

        PlanetId char_ = new PlanetId("char");
        PlanetId aiur = new PlanetId("aiur");
        AreaId char1 = new AreaId("char-1");
        AreaId char2 = new AreaId("char-2");
        AreaId aiur1 = new AreaId("aiur-1");
        AreaId aiur2 = new AreaId("aiur-2");
        RouteId route = new RouteId("char-aiur");

        return new GameStateBuilder()
                .phase(Phase.PLANNING).round(1)
                .firstPlayer(p1).turnOrder(p1, p2).activePlayer(p1)
                .seed(0xCAFEBABEL)
                .ruleset(Ruleset.baseGame())

                .player(new Player(p1, Race.TERRAN, "raynor", 2))
                .player(new Player(p2, Race.PROTOSS, "tassadar", 2))

                .planet(new Planet(char_, "Char", TreePVector.from(List.of(char1, char2))))
                .planet(new Planet(aiur, "Aiur", TreePVector.from(List.of(aiur1, aiur2))))
                .area(new Area(char1, char_, 3))
                .area(new Area(char2, char_, 2))
                .area(new Area(aiur1, aiur, 3))
                .area(new Area(aiur2, aiur, 2))
                .route(new Route(route, char_, aiur, RouteKind.NORMAL))

                .base(new Base(new BaseId("b-p1"), p1, char1))
                .base(new Base(new BaseId("b-p2"), p2, aiur1))
                .unit(new Unit(new UnitId("u1"), p1, "marine", UnitClass.GROUND, char1))
                .unit(new Unit(new UnitId("u2"), p2, "zealot", UnitClass.GROUND, aiur1))

                .stack(
                        new Frame.TurnFrame(p1),
                        new Frame.PhaseFrame(Phase.PLANNING,
                                TreePVector.from(List.of(p1, p2, p1, p2, p1, p2, p1, p2))))
                .open(new InputRequest.AwaitTurnAction(p1))
                .build();
    }
}
