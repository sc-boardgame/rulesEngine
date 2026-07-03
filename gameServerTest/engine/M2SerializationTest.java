package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import engine.command.Command;
import engine.event.Event;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.Phase;
import engine.state.PlayerId;
import engine.state.Serialization;
import engine.view.PlayerView;
import engine.view.ViewProjector;
import org.junit.jupiter.api.Test;

/**
 * Serialization round-trips for the new serializable shapes M2 introduces outside
 * {@code engine.state} (the standing convention in implementation-plan.md §2: every new state
 * shape gets a round-trip test in the milestone that introduces it). {@code engine.state} shapes
 * themselves ({@code Frame}, {@code InputRequest}, the populated {@code Flow}) are covered in
 * {@link engine.state.StateShapeSerializationTest}.
 */
class M2SerializationTest {

    private static final PlayerId P1 = new PlayerId("p1");

    @Test
    void commandPassRoundTrips() {
        Command.Pass value = new Command.Pass(P1);
        assertEquals(value, Serialization.roundTrip(value));
    }

    @Test
    void eventTurnPassedRoundTrips() {
        Event.TurnPassed value = new Event.TurnPassed(P1);
        assertEquals(value, Serialization.roundTrip(value));
    }

    @Test
    void eventPhaseAdvancedRoundTrips() {
        Event.PhaseAdvanced value = new Event.PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION);
        assertEquals(value, Serialization.roundTrip(value));
    }

    @Test
    void playerViewRoundTrips() {
        PlayerView value = ViewProjector.viewFor(GameStateBuilder.twoPlayerPlanningStart(), P1);

        PlayerView copy = Serialization.roundTrip(value);

        assertEquals(value, copy);
        assertNotSame(value, copy);
    }

    @Test
    void viewForCarriesTheFullUnredactedStateAtM2() {
        GameState state = GameStateBuilder.twoPlayerPlanningStart();

        PlayerView view = ViewProjector.viewFor(state, P1);

        assertEquals(P1, view.viewer());
        assertEquals(state, view.state());
    }
}
