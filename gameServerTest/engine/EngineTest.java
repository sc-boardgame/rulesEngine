package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.UnitId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * M3 exit criterion (implementation-plan.md): two players place all eight orders in correct turn
 * order via commands alone; illegal placements are rejected with the rule ID that governs them;
 * the {@code legalCommands} accept/offer round-trip property and the "state stays
 * serializable-and-reloadable after every command" property (CLAUDE.md layered tests) both hold
 * for {@code PlaceOrder}.
 */
class EngineTest {

    private final Engine engine = new EngineImpl(CatalogFixtures.m1Stub());

    @Test
    void placeOrderFlowsThroughReduceAdvancesTheStackAndEmitsAnEvent() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // pending head: RAYNOR

        ReduceResult result = engine.reduce(state,
                new Command.PlaceOrder(GameStateFixtures.RAYNOR, OrderType.RESEARCH, GameStateFixtures.TARSONIS));

        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class, result);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.RESEARCH, false, 0), GameStateFixtures.TARSONIS, 0)),
                reduced.events());
        Frame.PlanningFrame frame = assertInstanceOf(Frame.PlanningFrame.class, reduced.state().flow().stack().get(0));
        assertEquals(6, frame.pending().size()); // 7 remaining before this placement, minus RAYNOR's own slot
        assertNotSame(state, reduced.state());
    }

    @Test
    void anIllegalPlacementIsRefusedWithTheTypedRejection() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // pending head: RAYNOR

        ReduceResult result = engine.reduce(state,
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.CHAR));

        ReduceResult.Refused refused = assertInstanceOf(ReduceResult.Refused.class, result);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, RuleId.PLAN_BG_020),
                refused.rejection());
    }

    @Test
    void legalCommandsOffersExactlyWhatDecideWouldAccept() {
        for (GameState state : List.of(GameStateFixtures.twoPlayerRoundStart(), GameStateFixtures.twoPlayerMidGame())) {
            for (PlayerId player : List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)) {
                List<Command> offered = engine.legalCommands(state, player);
                Set<Command> offeredSet = new HashSet<>(offered);

                for (Command command : offered) {
                    assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, command),
                            "every command legalCommands offers must be accepted by reduce");
                }

                for (OrderType type : OrderType.values()) {
                    for (PlanetId planet : state.planets().keySet()) {
                        Command candidate = new Command.PlaceOrder(player, type, planet);
                        if (!offeredSet.contains(candidate)) {
                            assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, candidate),
                                    "a command legalCommands did not offer must not be accepted by reduce");
                        }
                    }
                }
            }
        }
    }

    /**
     * {@code RuleId.PLAN_BG_015}: once a player's two Build tokens are both already placed,
     * {@code legalCommands} must stop offering {@code Build} for them — proving the cap is
     * enforced through the same {@code decide} predicate {@code legalCommands} tries, not a
     * separate check that could drift from it.
     */
    @Test
    void legalCommandsStopsOfferingAnOrderTypeOnceItsTokensAreExhausted() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.CHAR, 3)
                .unit(new UnitId(CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.KERRIGAN, GameStateFixtures.CHAR, 0)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR, 0)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1), GameStateFixtures.CHAR, 1)
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().noneMatch(command ->
                        command instanceof Command.PlaceOrder place && place.type() == OrderType.BUILD),
                "Build must not be offered once both of Kerrigan's Build tokens are placed: " + offered);
        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state,
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.CHAR)));
    }

    @Test
    void stateStaysSerializableAndReloadableAfterReduce() {
        GameState state = GameStateFixtures.twoPlayerMidGame();

        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.PlaceOrder(
                        GameStateFixtures.RAYNOR, OrderType.RESEARCH, GameStateFixtures.TARSONIS)));

        GameState restored = roundTrip(reduced.state());
        assertEquals(reduced.state(), restored);
    }

    /**
     * The M3 proof-of-life: eight commands (four clockwise cycles between two players) fold to a
     * state where the Planning Phase's flow stack has closed back to empty
     * ({@code RuleId.PLAN_BG_010}), each player placed exactly four orders, and each planet's
     * stack reflects the placement order ({@code RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}).
     */
    @Test
    void anEightCommandLogPlacesAllOrdersAndClosesThePlanningPhase() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId char_ = GameStateFixtures.CHAR;
        PlanetId tarsonis = GameStateFixtures.TARSONIS;

        record Placement(PlayerId player, OrderType type, PlanetId planet) {
        }
        List<Placement> placements = List.of(
                new Placement(kerrigan, OrderType.BUILD, char_),
                new Placement(raynor, OrderType.MOBILIZE, tarsonis),
                new Placement(kerrigan, OrderType.RESEARCH, char_),
                new Placement(raynor, OrderType.BUILD, tarsonis),
                new Placement(kerrigan, OrderType.BUILD, tarsonis),
                new Placement(raynor, OrderType.RESEARCH, char_),
                new Placement(kerrigan, OrderType.MOBILIZE, char_),
                new Placement(raynor, OrderType.MOBILIZE, tarsonis));

        for (Placement placement : placements) {
            ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.PlaceOrder(placement.player(), placement.type(), placement.planet())));
            state = reduced.state();
        }

        assertTrue(state.flow().stack().isEmpty(), "the Planning Phase closes once all eight orders are placed");
        assertEquals(8, state.orders().size());
        assertEquals(4, ownersOf(state, char_).size());
        assertEquals(4, ownersOf(state, tarsonis).size());
        assertEquals(List.of(kerrigan, kerrigan, raynor, kerrigan), ownersOf(state, char_));
        assertEquals(List.of(raynor, raynor, kerrigan, raynor), ownersOf(state, tarsonis));
    }

    private static List<PlayerId> ownersOf(GameState state, PlanetId planet) {
        return state.orders().values().stream()
                .filter(order -> order.planet().equals(planet))
                .sorted(java.util.Comparator.comparingInt(Order::stackIndex))
                .map(order -> order.id().owner())
                .toList();
    }

    private static GameState roundTrip(GameState state) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(state);
            }
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (GameState) in.readObject();
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError("GameState failed to round-trip through serialization", e);
        }
    }
}
