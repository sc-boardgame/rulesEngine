package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.event.Event.PhaseAdvanced;
import engine.event.Event.TurnPassed;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.InputRequest;
import engine.state.Phase;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Race;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * {@link Applier}'s fold, tested directly against synthetic events (architecture.md §3.1's
 * apply-fold test layer, implementation-plan.md §2) — independent of whether {@link Decider}
 * would ever legally produce these events. Covers the {@code Frame}-stack transition table
 * {@code apply} owns for {@code TurnPassed}/{@code PhaseAdvanced}; the generic {@code rngAfter}
 * copy has no exerciser yet (no M2 event overrides it) and gets its first real test at M6's
 * first shuffle.
 */
class ApplierTest {

    private static final PlayerId P1 = new PlayerId("p1");
    private static final PlayerId P2 = new PlayerId("p2");

    @Test
    void turnPassedHandsTheTurnToTheNextPendingPlayer() {
        GameState start = twoPlayerState()
                .stack(new Frame.TurnFrame(P1),
                        new Frame.PhaseFrame(Phase.PLANNING, TreePVector.from(List.of(P1, P2))))
                .open(new InputRequest.AwaitTurnAction(P1))
                .build();

        GameState next = Applier.apply(start, new TurnPassed(P1));

        Flow flow = next.flow();
        assertEquals(
                List.of(new Frame.TurnFrame(P2), new Frame.PhaseFrame(Phase.PLANNING, TreePVector.singleton(P2))),
                List.copyOf(flow.stack()));
        assertEquals(List.of(new InputRequest.AwaitTurnAction(P2)), flow.open());
        assertEquals(P2, flow.activePlayer());
        assertEquals(start.rng(), next.rng());
    }

    @Test
    void turnPassedWithNoRemainingPendingClearsTheStackForPhaseAdvanced() {
        GameState start = twoPlayerState()
                .stack(new Frame.TurnFrame(P2), new Frame.PhaseFrame(Phase.PLANNING, TreePVector.singleton(P2)))
                .open(new InputRequest.AwaitTurnAction(P2))
                .build();

        GameState next = Applier.apply(start, new TurnPassed(P2));

        assertTrue(next.flow().stack().isEmpty());
        assertTrue(next.flow().open().isEmpty());
    }

    @Test
    void phaseAdvancedRebuildsTheStackForTheNewPhaseWithoutBeginningANewRound() {
        GameState start = twoPlayerState().build(); // empty stack, as TurnPassed would have left it

        GameState next = Applier.apply(start, new PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION));

        Flow flow = next.flow();
        assertEquals(Phase.EXECUTION, flow.phase());
        assertEquals(1, flow.round());
        assertEquals(P1, flow.activePlayer());
        assertEquals(
                List.of(new Frame.TurnFrame(P1),
                        new Frame.PhaseFrame(Phase.EXECUTION, TreePVector.from(List.of(P1, P2)))),
                List.copyOf(flow.stack()));
        assertEquals(List.of(new InputRequest.AwaitTurnAction(P1)), flow.open());
    }

    @Test
    void phaseAdvancedFromRegroupingBeginsANewRound() {
        GameState start = twoPlayerState().phase(Phase.REGROUPING).round(3).build();

        GameState next = Applier.apply(start, new PhaseAdvanced(Phase.REGROUPING, Phase.PLANNING));

        assertEquals(4, next.flow().round());
        assertEquals(Phase.PLANNING, next.flow().phase());
    }

    @Test
    void applyAllFoldsEventsInOrder() {
        GameState start = twoPlayerState()
                .stack(new Frame.TurnFrame(P2), new Frame.PhaseFrame(Phase.PLANNING, TreePVector.singleton(P2)))
                .open(new InputRequest.AwaitTurnAction(P2))
                .build();

        GameState next = Applier.applyAll(start,
                List.of(new TurnPassed(P2), new PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION)));

        assertEquals(Phase.EXECUTION, next.flow().phase());
        assertEquals(P1, next.flow().activePlayer());
        assertEquals(List.of(new InputRequest.AwaitTurnAction(P1)), next.flow().open());
    }

    @Test
    void applyIsPure() {
        GameState start = GameStateBuilder.twoPlayerPlanningStart();

        Applier.apply(start, new TurnPassed(P1));

        assertEquals(GameStateBuilder.twoPlayerPlanningStart(), start);
    }

    private static GameStateBuilder twoPlayerState() {
        return new GameStateBuilder()
                .phase(Phase.PLANNING).round(1)
                .firstPlayer(P1).turnOrder(P1, P2).activePlayer(P2)
                .player(new Player(P1, Race.TERRAN, "raynor", 2))
                .player(new Player(P2, Race.PROTOSS, "tassadar", 2));
    }
}
