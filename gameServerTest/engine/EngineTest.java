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
import engine.state.BuildStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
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
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.RESEARCH, false, 0), GameStateFixtures.TARSONIS)),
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
        for (GameState state : List.of(
                GameStateFixtures.twoPlayerRoundStart(),
                GameStateFixtures.twoPlayerMidGame(),
                GameStateFixtures.twoPlayerExecutionPhase(),
                GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed(),
                GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS))) {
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

                for (OrderId id : state.orders().keySet()) {
                    Command revealCandidate = new Command.RevealOrder(player, id);
                    if (!offeredSet.contains(revealCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, revealCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }

                    Command executeCandidate = new Command.ExecuteOrder(player, id);
                    if (!offeredSet.contains(executeCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, executeCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }

                    Command drawCandidate = new Command.TakeEventCardOption(player, id);
                    if (!offeredSet.contains(drawCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, drawCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }

                    Command passCandidate = new Command.PassBuildStep(player, id);
                    if (!offeredSet.contains(passCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, passCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }
                }
            }
        }
    }

    /**
     * {@code RuleId.BLD_BG_030}: once a Build order's frame is open, {@code PassBuildStep} is the
     * only legal command — {@code RevealOrder}/{@code ExecuteOrder}/{@code TakeEventCardOption}
     * all require {@code Frame.ExecutionFrame} directly on top of the stack, which no longer holds.
     */
    @Test
    void legalCommandsOffersOnlyPassBuildStepWhileABuildFrameIsOpen() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertEquals(
                List.of(new Command.PassBuildStep(
                        GameStateFixtures.KERRIGAN, new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3))),
                offered);
    }

    /** {@code RuleId.EXEC_BG_030}: before anything is revealed, only {@code RevealOrder} is offered. */
    @Test
    void legalCommandsOffersOnlyRevealWhenNothingRevealedYet() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN, top of CHAR: index 3

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertEquals(
                List.of(new Command.RevealOrder(
                        GameStateFixtures.KERRIGAN, new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3))),
                offered);
    }

    /**
     * {@code RuleId.EXEC_BG_040}: passing is not allowed — {@code Command} has no bare Pass/skip
     * variant during the Execution Phase, so a player with a revealed order is offered no true
     * no-op. {@code RuleId.EXEC_BG_050}'s Event-card option is a legitimate alternative to
     * executing, so both shapes are offered for the same revealed order, and {@code RevealOrder}
     * is not (something is already revealed).
     */
    @Test
    void legalCommandsOffersBothExecutingAndTheEventCardOptionForAnExecutableOrder() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed(); // revealed: index 3
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertEquals(
                List.of(new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, order),
                        new Command.TakeEventCardOption(GameStateFixtures.KERRIGAN, order)),
                offered);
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
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.CHAR)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1), GameStateFixtures.CHAR)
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
     * The M3 proof-of-life (M4.2 updates its final assertion): eight commands (four clockwise
     * cycles between two players) fold to a state where each player placed exactly four orders
     * ({@code RuleId.PLAN_BG_010}), each planet's stack reflects the placement order ({@code
     * RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}), and the Planning Phase's {@code
     * PlanningFrame} has been replaced by the first {@code Frame.ExecutionFrame} ({@code
     * RuleId.EXEC_BG_010}) rather than leaving the
     * flow stack empty — Gap 1's fix (m4-build-order-plan.md), superseding M3's original
     * "closes back to empty" description of this same replay.
     */
    @Test
    void anEightCommandLogPlacesAllOrdersAndOpensTheExecutionPhase() {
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

        ReduceResult.Reduced lastReduced = null;
        for (Placement placement : placements) {
            lastReduced = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.PlaceOrder(placement.player(), placement.type(), placement.planet())));
            state = lastReduced.state();
        }

        assertEquals(
                List.of(
                        new Event.OrderPlaced(new OrderId(raynor, OrderType.MOBILIZE, false, 1), tarsonis),
                        new Event.ExecutionPhaseBegan(kerrigan)),
                lastReduced.events(),
                "decide, not Applier, announces the phase transition as its own event (architecture.md §3.1)");

        assertEquals(1, state.flow().stack().size());
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0));
        assertEquals(kerrigan, executionFrame.current(), "turnOrder's first player executes first (EXEC-BG-010)");
        assertEquals(8, state.orders().size());
        assertEquals(4, ownersOf(state, char_).size());
        assertEquals(4, ownersOf(state, tarsonis).size());
        assertEquals(List.of(kerrigan, kerrigan, raynor, kerrigan), ownersOf(state, char_));
        assertEquals(List.of(raynor, raynor, kerrigan, raynor), ownersOf(state, tarsonis));
    }

    /**
     * The M4.2 proof-of-life, updated for M4.4's {@code BuildFrame}: from a hand-built
     * Execution-Phase snapshot ({@code GameStateFixtures.twoPlayerExecutionPhase}), every one of
     * the eight placed Build orders is revealed, committed via {@code ExecuteOrder} (which opens
     * its {@code Frame.BuildFrame} at {@code BuildStep.UNITS} — both players have a base on their
     * own planet), then passed through its two reachable sub-steps via {@code PassBuildStep}
     * ({@code BuildStep.BASE} is never reachable for either player, since each already has a base)
     * — {@code RuleId.EXEC_BG_010}'s clockwise cycle holds throughout, strictly alternating
     * players, since the turn cursor never advances until an order's frame fully closes. Folds to
     * a state where both planets' order stacks and {@code GameState.orders} have closed back to
     * empty ({@code RuleId.EXEC_BG_030}/{@code RuleId.BLD_BG_030}), proving the Execution Phase's
     * turn-taking, including a full {@code BuildFrame} lifecycle, end to end.
     */
    @Test
    void anEightCommandExecutionLogExecutesAllOrdersAndClosesTheirStacks() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId char_ = GameStateFixtures.CHAR;
        PlanetId tarsonis = GameStateFixtures.TARSONIS;

        record Execution(PlayerId player, OrderId order) {
        }
        List<Execution> executions = List.of(
                new Execution(kerrigan, new OrderId(kerrigan, OrderType.BUILD, false, 3)),
                new Execution(raynor, new OrderId(raynor, OrderType.BUILD, false, 3)),
                new Execution(kerrigan, new OrderId(kerrigan, OrderType.BUILD, false, 2)),
                new Execution(raynor, new OrderId(raynor, OrderType.BUILD, false, 2)),
                new Execution(kerrigan, new OrderId(kerrigan, OrderType.BUILD, false, 1)),
                new Execution(raynor, new OrderId(raynor, OrderType.BUILD, false, 1)),
                new Execution(kerrigan, new OrderId(kerrigan, OrderType.BUILD, false, 0)),
                new Execution(raynor, new OrderId(raynor, OrderType.BUILD, false, 0)));

        for (Execution execution : executions) {
            ReduceResult.Reduced revealed = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.RevealOrder(execution.player(), execution.order())));
            state = revealed.state();

            ReduceResult.Reduced executed = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.ExecuteOrder(execution.player(), execution.order())));
            state = executed.state();

            ReduceResult.Reduced advancedToUpgrades = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.PassBuildStep(execution.player(), execution.order())));
            state = advancedToUpgrades.state();

            ReduceResult.Reduced closed = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.PassBuildStep(execution.player(), execution.order())));
            state = closed.state();
        }

        assertTrue(state.orders().isEmpty());
        assertTrue(state.orderStacks().get(char_).isEmpty());
        assertTrue(state.orderStacks().get(tarsonis).isEmpty());
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0));
        assertEquals(raynor, executionFrame.current(),
                "nobody has orders left, so the cursor's last hand-off (to Raynor, who just executed) sticks");
    }

    private static List<PlayerId> ownersOf(GameState state, PlanetId planet) {
        return state.orderStacks().get(planet).stream().map(OrderId::owner).toList();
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
