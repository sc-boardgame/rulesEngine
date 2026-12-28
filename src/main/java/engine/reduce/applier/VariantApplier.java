package engine.reduce.applier;

import engine.catalog.ResourceType;
import engine.event.Event;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.HashMap;
import java.util.Map;
import org.pcollections.PMap;
import org.pcollections.PVector;

/** Mechanical folds for the events only an optional rule or game mode produces ({@code VAR-*}). */
final class VariantApplier {

    private VariantApplier() {
    }

    static GameState applyFactionDealt(GameState state, Event.FactionDealt event) {
        return Applier.withRng(
                SetupApplier.applyFactionChosen(state, new Event.FactionChosen(event.player(), event.faction())),
                event.rng());
    }

    static GameState applyUnplacedPlanetsReturned(GameState state, Event.UnplacedPlanetsReturned event) {
        return Applier.withPlanets(state, state.planets().minusAll(event.planets()));
    }

    /**
     * Counts the token as lost and sets {@code Frame.ExecutionFrame.starTreatedAsSpecial}, the flag
     * {@code SpecialOrderQuery#returnsToSpecialOrderPool} reads to keep a token out of the pool, as
     * {@code ExecutionApplier#applyDesperateMeasuresUsed} does.
     */
    static GameState applySpecialOrderTokenRemoved(GameState state, Event.SpecialOrderTokenRemoved event) {
        PlayerId owner = event.order().owner();
        Player player = state.players().get(owner);
        GameState lost = Applier.withPlayers(state, state.players().plus(owner,
                player.withLostComponents(player.lostComponents().withSpecialOrderLost(event.order().type()))));
        Frame.ExecutionFrame frame = (Frame.ExecutionFrame) lost.flow().stack().get(0);
        return withTopFrame(lost, frame.withStarTreatedAsSpecial(true));
    }

    static GameState applyEventDeckRebuilt(GameState state, Event.EventDeckRebuilt event) {
        PMap<EventCardId, EventCard> remaining = state.eventCards().minusAll(event.deck());
        return Applier.withRng(
                Applier.withEventDeck(Applier.withEventCards(state, remaining), event.deck()), event.rng());
    }

    static GameState applyResourceTokensOwed(GameState state, Event.ResourceTokensOwed event) {
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) state.flow().stack().get(0);
        int owed = frame.owedResourceTokens().getOrDefault(event.player(), 0) + event.amount();
        return withTopFrame(state, frame.withOwedResourceTokens(frame.owedResourceTokens().plus(event.player(), owed)));
    }

    static GameState applyOwedResourceTokensTaken(GameState state, Event.OwedResourceTokensTaken event) {
        Player player = state.players().get(event.player());
        Map<ResourceType, Integer> tokens = new HashMap<>(player.resourceTokens());
        event.tokens().forEach((type, amount) -> tokens.merge(type, amount, Integer::sum));
        GameState granted = Applier.withPlayers(state, state.players().plus(
                event.player(), LeadershipApplier.withResourceTokens(player, tokens)));
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) granted.flow().stack().get(0);
        return withTopFrame(granted, frame.withOwedResourceTokens(frame.owedResourceTokens().minus(event.player())));
    }

    static GameState applyEliminatedPlayerPiecesRemoved(GameState state, Event.EliminatedPlayerPiecesRemoved event) {
        GameState cleared = Applier.withUnits(state, state.units().minusAll(event.units()));
        cleared = Applier.withBases(cleared, cleared.bases().minusAll(event.bases()));
        cleared = Applier.withInstallations(cleared, cleared.installations().minusAll(event.installations()));
        cleared = Applier.withTransports(cleared, cleared.transports().minusAll(event.transports()));
        return Applier.withGuardTokens(cleared, cleared.guardTokens().minusAll(event.guardTokens()));
    }

    private static GameState withTopFrame(GameState state, Frame frame) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack().with(0, frame);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack));
    }
}
