package engine.reduce.applier;

import engine.event.Event;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Player;
import org.pcollections.PMap;
import org.pcollections.PVector;

/** Mechanical folds for the events only a scenario produces ({@code SCEN-BW-*}). */
final class ScenarioApplier {

    private ScenarioApplier() {
    }

    static GameState applyPlayersSeated(GameState state, Event.PlayersSeated event) {
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), event.firstPlayer(), event.turnOrder(), flow.stack()));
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
