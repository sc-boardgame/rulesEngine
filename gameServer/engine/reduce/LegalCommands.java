package engine.reduce;

import engine.command.Command;
import engine.query.OrderPlacement;
import engine.state.Frame;
import engine.state.Frame.PhaseFrame;
import engine.state.Frame.TurnFrame;
import engine.state.GameState;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.ArrayList;
import java.util.List;
import org.pcollections.PStack;

/**
 * Legal-move generation: what {@code player} may legally do right now (architecture.md §3). This is
 * a first-class testing instrument, not an afterthought (implementation-plan.md §1): it powers the
 * property test "every command {@code legalCommands} offers is accepted by {@code reduce}, and every
 * accepted command was offered", and later drives the UI and bots for free.
 *
 * <p>It lives in {@code engine.reduce} rather than {@code engine.query} because it assembles concrete
 * {@link Command} objects; {@code engine.query} is reserved for pure reads that depend only on
 * {@code state} (adjacency, control, legal targets — architecture.md §10). The two compose: query
 * answers the predicates, this package assembles them into offered commands.
 *
 * <p>At M3 the offer is a {@link Command.PlaceOrder} for each of the three base order types, on
 * every planet where {@code player} has friendly presence or reach (PLAN-BG-040), and only to
 * whoever's {@link TurnFrame} is on top.
 */
public final class LegalCommands {

    private static final OrderType[] BASE_ORDER_TYPES = {OrderType.BUILD, OrderType.MOBILIZE, OrderType.RESEARCH};

    private LegalCommands() {
    }

    /** The commands {@code player} may legally issue against {@code state} right now. */
    public static List<Command> legalCommands(GameState state, PlayerId player) {
        PStack<Frame> stack = state.flow().stack();
        if (stack.isEmpty()) {
            return List.of();
        }
        Frame top = stack.get(0);
        return switch (top) {
            case TurnFrame turn -> turn.player().equals(player) ? placementOffers(state, player) : List.of();
            case PhaseFrame ignored -> List.of();
        };
    }

    private static List<Command> placementOffers(GameState state, PlayerId player) {
        List<Command> offers = new ArrayList<>();
        for (PlanetId planet : state.entities().planets().keySet()) {
            if (!OrderPlacement.canPlaceOrder(state, player, planet)) {
                continue;
            }
            for (OrderType type : BASE_ORDER_TYPES) {
                offers.add(new Command.PlaceOrder(player, planet, type));
            }
        }
        return List.copyOf(offers);
    }
}
