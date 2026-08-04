package engine;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.reduce.decider.Decider;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * Reproduction for sc-boardgame/ui-browser#27: <i>"When trying to use the event card Unexpected
 * Action at the end of the planning phase, which grants an extra order placed, both me and another
 * player get an unexpected HTTP 500: Server error."</i>
 *
 * <p>A 500 means something <b>threw</b> rather than returning a {@code Rejection}. That BOTH
 * players saw it points away from the submit path and at {@link Engine#legalCommands}, which every
 * seat's view refresh runs — a throw there breaks the endpoint for everyone, not just the player
 * holding the card.
 *
 * <p>The state below rebuilds the reported position from the issue's attached {@code GameState}:
 * player2 holds Unexpected Action in his play area, the Planning schedule is exhausted ({@code
 * pending: []}), and only player2 is on {@code pendingUnexpectedActionChoices}.
 */
class UnexpectedActionIssue27Test {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId P1 = GameStateFixtures.KERRIGAN;
    private static final PlayerId P2 = GameStateFixtures.RAYNOR;
    private static final PlanetId PRIDEWATER = GameStateFixtures.PRIDEWATER;
    private static final PlanetId TARSONIS = GameStateFixtures.TARSONIS;

    private final Engine engine = new EngineImpl(CATALOG);

    private static EventCardId unexpectedAction() {
        return CATALOG.eventCards().entrySet().stream()
                .filter(e -> e.getValue().printedName().equals("Unexpected Action"))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow();
    }

    /** Any Event card other than Unexpected Action — deck filler, never played by these tests. */
    private static EventCardId otherEventCard() {
        return CATALOG.eventCards().keySet().stream()
                .filter(id -> !id.equals(unexpectedAction()))
                .findFirst()
                .orElseThrow();
    }

    private static Player player(PlayerId id) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * The reported position: the Planning schedule is exhausted, both players' order tokens are on
     * the board, and player2 alone still owes an Unexpected Action choice.
     */
    private static GameState reportedState() {
        return new GameStateBuilder()
                .firstPlayer(P1)
                .turnOrder(P1, P2)
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .player(player(P1))
                .player(player(P2))
                // Real board presence for both, so placement legality has somewhere to go.
                .unit(new UnitId(P1, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .unit(new UnitId(P2, CatalogFixtures.TERRAN_MARINE, 0), TARSONIS, 0)
                // The eight placed orders of the reported round — the schedule is spent.
                .order(new OrderId(P1, OrderType.RESEARCH, false, 0), TARSONIS)
                .order(new OrderId(P1, OrderType.MOBILIZE, false, 0), PRIDEWATER)
                .order(new OrderId(P1, OrderType.BUILD, false, 0), PRIDEWATER)
                .order(new OrderId(P1, OrderType.BUILD, false, 1), PRIDEWATER)
                .order(new OrderId(P2, OrderType.RESEARCH, false, 0), TARSONIS)
                .order(new OrderId(P2, OrderType.MOBILIZE, false, 0), TARSONIS)
                .order(new OrderId(P2, OrderType.MOBILIZE, true, 0), PRIDEWATER)
                .order(new OrderId(P2, OrderType.BUILD, false, 0), TARSONIS)
                .eventCard(unexpectedAction(), new EventCardLocation.InPlayArea(P2))
                // A non-empty Event deck, as the reported game has (26 cards). Without it the
                // downstream obstruction cascade's own `state.eventDeck().get(0)` throws — a
                // FIXTURE artifact, not the reported defect, but one that would otherwise mask it.
                .eventDeck(otherEventCard())
                .stack(new Frame.PlanningFrame(TreePVector.empty())
                        .withPendingUnexpectedActionChoices(HashTreePSet.singleton(P2)))
                .build();
    }

    @Test
    void legalCommandsNeverThrowsForEitherSeat() {
        GameState state = reportedState();
        // The reported symptom: EVERY seat's view refresh runs this, which is why BOTH players saw
        // a 500 rather than only the one holding the card.
        assertDoesNotThrow(() -> engine.legalCommands(state, P2), "legalCommands threw for the card holder");
        assertDoesNotThrow(() -> engine.legalCommands(state, P1), "legalCommands threw for the other seat");
    }

    @Test
    void usingTheCardNeverThrows() {
        GameState state = reportedState();
        Command use = new Command.UseUnexpectedAction(P2, unexpectedAction(), OrderType.BUILD, false, TARSONIS);
        // A refusal would be an acceptable outcome here; a THROWN exception is the bug.
        assertDoesNotThrow(() -> engine.reduce(state, use), "reduce threw instead of deciding/refusing");
    }

    @Test
    void everyOfferedUnexpectedActionIsAcceptedByDecide() {
        GameState state = reportedState();
        List<Command> offered = engine.legalCommands(state, P2).stream()
                .filter(c -> c instanceof Command.UseUnexpectedAction)
                .toList();

        for (Command c : offered) {
            assertInstanceOf(
                    Decider.DecideOutcome.Decided.class, Decider.decide(state, CATALOG, c), "offered but refused: " + c);
        }
    }
}
