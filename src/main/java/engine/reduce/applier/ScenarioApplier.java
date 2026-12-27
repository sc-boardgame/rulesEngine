package engine.reduce.applier;

import engine.event.Event;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.Player;
import java.util.Map;
import java.util.Optional;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/** Mechanical folds for the events only a scenario produces ({@code SCEN-BW-*}). */
final class ScenarioApplier {

    private ScenarioApplier() {
    }

    static GameState applyPlayersSeated(GameState state, Event.PlayersSeated event) {
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), event.firstPlayer(), event.turnOrder(), flow.stack()));
    }

    static GameState applyOvermindOrdersPlaced(GameState state, Event.OvermindOrdersPlaced event) {
        PMap<OrderId, Order> orders = state.orders();
        PMap<PlanetId, PVector<OrderId>> stacks = state.orderStacks();
        for (Order order : state.orders().values()) {
            if (order.id().owner().equals(event.overmind())) {
                orders = orders.minus(order.id());
                stacks = stacks.plus(order.planet(), stacks.get(order.planet()).minus(order.id()));
            }
        }
        for (Map.Entry<PlanetId, OrderId> entry : event.orders().entrySet()) {
            orders = orders.plus(entry.getValue(), new Order(entry.getValue(), entry.getKey()));
            stacks = stacks.plus(entry.getKey(),
                    stacks.getOrDefault(entry.getKey(), TreePVector.empty()).plus(entry.getValue()));
        }
        Frame turn = new Frame.ExecutionFrame(event.overmind(), Optional.empty());
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack().get(0) instanceof Frame.ExecutionFrame
                ? flow.stack().with(0, turn) : flow.stack().plus(0, turn);
        return Applier.withFlow(Applier.withOrderStacks(Applier.withOrders(state, orders), stacks),
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack));
    }

    static GameState applyOvermindTurnEnded(GameState state) {
        Flow flow = state.flow();
        return Applier.withFlow(state,
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), flow.stack().minus(0)));
    }

    static GameState applyStartingForcesListed(GameState state, Event.StartingForcesListed event) {
        return withPendingStartingForces(state, event.forces());
    }

    /** One force is on the board; the next is up. Nothing to do outside a scenario. */
    static GameState popPendingStartingForce(GameState state) {
        Frame.SetupFrame frame = (Frame.SetupFrame) state.flow().stack().get(0);
        return frame.pendingStartingForces().isEmpty()
                ? state : withPendingStartingForces(state, frame.pendingStartingForces().minus(0));
    }

    private static GameState withPendingStartingForces(
            GameState state, PVector<Frame.PendingStartingForce> forces) {
        Flow flow = state.flow();
        Frame.SetupFrame frame = (Frame.SetupFrame) flow.stack().get(0);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(),
                flow.stack().with(0, frame.withPendingStartingForces(forces))));
    }

    static GameState applyStartingUpgradesGranted(GameState state, Event.StartingUpgradesGranted event) {
        Player player = Applier.withModuleCounts(
                Applier.withBuildingLevels(state.players().get(event.player()), event.buildingLevels()),
                event.moduleCounts());
        return Applier.withPlayers(state, state.players().plus(event.player(), player));
    }

    static GameState applyEventCardsSetAside(GameState state, Event.EventCardsSetAside event) {
        PMap<EventCardId, EventCard> eventCards = state.eventCards();
        for (EventCardId id : event.cards()) {
            eventCards = eventCards.plus(id, new EventCard(id, new EventCardLocation.SetAside(event.player())));
        }
        return Applier.withEventCards(state, eventCards);
    }

    static GameState applyBunkerRepaired(GameState state, Event.BunkerRepaired event) {
        GameState paid = ResourcePaymentApplier.applyResourcePayment(
                state, event.player(), event.payments(), event.tokensSpent());
        Player player = paid.players().get(event.player());
        GameState taken = Applier.withPlayers(paid, paid.players().plus(event.player(),
                Applier.withHandDiscardAndCombatCardDrawPile(player, player.hand().plus(event.card()),
                        event.combatCardDrawPile(), event.discardPile())));
        Flow flow = taken.flow();
        Frame.ResearchFrame frame = (Frame.ResearchFrame) flow.stack().get(0);
        return Applier.withFlow(taken, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(),
                flow.stack().with(0, new Frame.ResearchFrame(frame.order(), frame.planet(), frame.step(),
                        frame.purchasedCombatDeckCards(), true))));
    }
}
