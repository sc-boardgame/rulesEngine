package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.command.Command;
import engine.reduce.ReduceOutcome.Accepted;
import engine.reduce.ReduceOutcome.Rejected;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Serialization;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The {@code legalCommands} property-test harness (implementation-plan.md §2, CLAUDE.md
 * "layered tests"): every command {@code legalCommands} offers must be accepted by {@code
 * reduce}, every accepted command was offered, and state must stay serializable-and-reloadable
 * after every command. Exercised here across the full M3 Planning Phase — the eight-placement
 * game to the Execution boundary.
 */
class LegalCommandsPropertyTest {

    private static final PlayerId P1 = new PlayerId("p1");
    private static final PlayerId P2 = new PlayerId("p2");
    private static final PlanetId CHAR = new PlanetId("char");
    private static final PlanetId AIUR = new PlanetId("aiur");

    @Test
    void offersPlaceOrdersForTheActivePlayerOnly() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        List<Command> offered = LegalCommands.legalCommands(start, P1);

        assertFalse(offered.isEmpty());
        for (Command command : offered) {
            Command.PlaceOrder place = assertInstanceOf(Command.PlaceOrder.class, command);
            assertEquals(P1, place.player());
            assertTrue(place.type() == OrderType.BUILD || place.type() == OrderType.MOBILIZE
                    || place.type() == OrderType.RESEARCH);
        }
        assertTrue(offered.contains(new Command.PlaceOrder(P1, CHAR, OrderType.BUILD)));
        assertTrue(offered.contains(new Command.PlaceOrder(P1, AIUR, OrderType.BUILD)));

        assertEquals(List.of(), LegalCommands.legalCommands(start, P2));
    }

    @Test
    void everyOfferedCommandIsAcceptedAndUnofferedAreRejectedAcrossAFullGame() {
        Engine engine = Engine.create();
        GameState state = GameStateBuilder.twoPlayerPlanningStart();

        int placements = 0;
        while (true) {
            List<Frame> stack = List.copyOf(state.flow().stack());
            if (stack.isEmpty() || !(stack.get(0) instanceof Frame.TurnFrame turnFrame)) {
                break; // the flow machine has parked at the Execution boundary
            }
            PlayerId active = turnFrame.player();
            PlayerId other = active.equals(P1) ? P2 : P1;

            List<Command> offered = engine.legalCommands(state, active);
            assertFalse(offered.isEmpty());
            for (Command legal : offered) {
                assertInstanceOf(Accepted.class, engine.reduce(state, legal),
                        () -> "offered command " + legal + " was not accepted");
            }

            assertTrue(engine.legalCommands(state, other).isEmpty());
            assertInstanceOf(Rejected.class, engine.reduce(state, new Command.PlaceOrder(other, CHAR, OrderType.BUILD)));

            // SPECIAL orders are never offered (out of scope until M4) and must be rejected.
            assertInstanceOf(Rejected.class,
                    engine.reduce(state, new Command.PlaceOrder(active, CHAR, OrderType.SPECIAL_BUILD)));

            Command chosen = offered.get(0);
            Accepted accepted = assertInstanceOf(Accepted.class, engine.reduce(state, chosen));
            GameState next = accepted.result().state();

            assertEquals(next, Serialization.roundTrip(next));

            state = next;
            placements++;
        }

        assertEquals(8, placements);
    }
}
