package engine.reduce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.Decider.DecideOutcome;
import engine.state.GameState;
import engine.state.GameStateFixtures;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link Decider#decide} against {@code Pass} (implementation-plan.md M2): the
 * "simplest possible order" proving the {@code Decider}/{@code Applier} split and the flow
 * stack's push/pop mechanics ahead of any real order type (architecture.md §3.1, §5).
 */
class DeciderTest {

    @Test
    void firstPlayerInTurnOrderMayPassWhenTheStackIsEmpty() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        DecideOutcome outcome = Decider.decide(state, new Command.Pass(GameStateFixtures.KERRIGAN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(java.util.List.of(new Event.PlayerPassed(GameStateFixtures.KERRIGAN)), decided.events());
    }

    @Test
    void anyoneButTheFirstPlayerIsRefusedWhenTheStackIsEmpty() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        DecideOutcome outcome = Decider.decide(state, new Command.Pass(GameStateFixtures.RAYNOR));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR),
                refused.rejection());
    }

    @Test
    void thePendingHeadOfAnActivePlanningFrameMayPass() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // stack: PlanningFrame(pending=[RAYNOR])

        DecideOutcome outcome = Decider.decide(state, new Command.Pass(GameStateFixtures.RAYNOR));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(java.util.List.of(new Event.PlayerPassed(GameStateFixtures.RAYNOR)), decided.events());
    }

    @Test
    void aPlayerNotAtThePendingHeadIsRefused() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // stack: PlanningFrame(pending=[RAYNOR])

        DecideOutcome outcome = Decider.decide(state, new Command.Pass(GameStateFixtures.KERRIGAN));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN),
                refused.rejection());
    }
}
