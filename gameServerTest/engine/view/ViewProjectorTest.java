package engine.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import engine.event.Event;
import engine.rules.RuleId;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Phase;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The M3 view projector's real per-player redaction (replacing the M2 identity passthrough): an
 * order's face is secret to every player but its owner (RuleId.PLAN_BG_030,
 * RuleId.PLAN_BG_060), while the public "back" of the token (owner, planet,
 * stack position) is visible to everyone. These tests would fail if redaction were a passthrough.
 */
class ViewProjectorTest {

    private static final PlayerId P1 = new PlayerId("p1");
    private static final PlayerId P2 = new PlayerId("p2");
    private static final PlanetId CHAR = new PlanetId("char");
    private static final PlanetId AIUR = new PlanetId("aiur");

    @Test
    void ownerSeesTheirOrderFaces() {
        GameState state = GameStateBuilder.twoPlayerMidGame();

        PlayerView view = ViewProjector.viewFor(state, P1);

        assertEquals(Optional.of(OrderType.BUILD), view.orders().get(new OrderId("o1")).face());
        assertEquals(Optional.of(OrderType.MOBILIZE), view.orders().get(new OrderId("o2")).face());
    }

    @Test
    void opponentFacesAreHidden() {
        GameState state = GameStateBuilder.twoPlayerMidGame();

        PlayerView p1View = ViewProjector.viewFor(state, P1);
        assertEquals(Optional.empty(), p1View.orders().get(new OrderId("o3")).face());

        PlayerView p2View = ViewProjector.viewFor(state, P2);
        assertEquals(Optional.empty(), p2View.orders().get(new OrderId("o1")).face());
        assertEquals(Optional.empty(), p2View.orders().get(new OrderId("o2")).face());
        assertEquals(Optional.of(OrderType.RESEARCH), p2View.orders().get(new OrderId("o3")).face());
    }

    @Test
    void stackShapeIsVisibleToBoth() {
        GameState state = GameStateBuilder.twoPlayerMidGame();

        PlayerView view = ViewProjector.viewFor(state, P1);

        OrderView o1 = view.orders().get(new OrderId("o1"));
        assertEquals(P1, o1.owner());
        assertEquals(CHAR, o1.planet());
        assertEquals(0, o1.stackPosition());

        OrderView o2 = view.orders().get(new OrderId("o2"));
        assertEquals(P1, o2.owner());
        assertEquals(CHAR, o2.planet());
        assertEquals(1, o2.stackPosition());

        OrderView o3 = view.orders().get(new OrderId("o3"));
        assertEquals(P2, o3.owner());
        assertEquals(AIUR, o3.planet());
        assertEquals(0, o3.stackPosition());
    }

    @Test
    void redactEventRevealsOnlyToOwner() {
        Event.OrderPlaced event = new Event.OrderPlaced(new OrderId("o9"), P1, CHAR, OrderType.BUILD, 0);

        EventView.OrderPlacedView ownerView = (EventView.OrderPlacedView) ViewProjector.redact(event, P1);
        assertEquals(Optional.of(OrderType.BUILD), ownerView.face());

        EventView.OrderPlacedView otherView = (EventView.OrderPlacedView) ViewProjector.redact(event, P2);
        assertEquals(Optional.empty(), otherView.face());

        EventView phaseView = ViewProjector.redact(new Event.PhaseAdvanced(Phase.PLANNING, Phase.EXECUTION), P1);
        EventView.PhaseAdvancedView phaseAdvancedView = (EventView.PhaseAdvancedView) phaseView;
        assertEquals(Phase.PLANNING, phaseAdvancedView.from());
        assertEquals(Phase.EXECUTION, phaseAdvancedView.to());
    }
}
