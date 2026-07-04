package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import engine.command.Command;
import engine.event.Event;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Phase;
import engine.state.PlayerId;
import engine.state.Serialization;
import org.junit.jupiter.api.Test;

/**
 * Serialization round-trips for the serializable command/event shapes M3 introduces outside
 * {@code engine.state} (the standing convention in implementation-plan.md §2: every new state
 * shape gets a round-trip test in the milestone that introduces it). {@code engine.state} shapes
 * themselves ({@code Frame}, {@code InputRequest}, the populated {@code Flow}) are covered in
 * {@link engine.state.StateShapeSerializationTest}. The M3 view types ({@code PlayerView},
 * {@code OrderView}, {@code EventView}) are deliberately NOT {@code Serializable} — they are
 * transient per-viewer projections, never persisted state — so they have no round-trip test here.
 */
class M3SerializationTest {

    private static final PlayerId P1 = new PlayerId("p1");

    @Test
    void commandPlaceOrderRoundTrips() {
        Command.PlaceOrder value = new Command.PlaceOrder(P1, new PlanetId("char"), OrderType.BUILD);
        assertEquals(value, Serialization.roundTrip(value));
    }

    @Test
    void eventOrderPlacedRoundTrips() {
        Event.OrderPlaced value =
                new Event.OrderPlaced(new OrderId("o1"), P1, new PlanetId("char"), OrderType.MOBILIZE, 0);
        assertEquals(value, Serialization.roundTrip(value));
    }

    @Test
    void eventPhaseAdvancedRoundTrips() {
        Event.PhaseAdvanced value = new Event.PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION);
        assertEquals(value, Serialization.roundTrip(value));
    }
}
