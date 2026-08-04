package engine.reduce.applier;

import engine.event.Event;
import engine.query.LeadershipChoiceQuery;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.Map;
import java.util.Optional;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * Folds for the "Choose Leadership Cards" mechanism ({@code LEAD-BW-020}, BW3, Decision D3) —
 * shared verbatim between {@code Frame.SetupFrame} ({@code SET-BW-075}) and {@code
 * Frame.RegroupingFrame} ({@code REGR-BW-107}) via {@link #withPendingLeadershipChoice}.
 */
final class LeadershipApplier {

    private LeadershipApplier() {
    }

    static GameState applyLeadershipChoiceOpened(GameState state, Event.LeadershipChoiceOpened event) {
        return withPendingLeadershipChoice(
                state, Optional.of(new PendingLeadershipChoice(event.stage(), event.awaiting())));
    }

    static GameState applyLeadershipCardCommitted(GameState state, Event.LeadershipCardCommitted event) {
        PendingLeadershipChoice choice = LeadershipChoiceQuery.pendingChoice(state).orElseThrow();
        PendingLeadershipChoice updated = new PendingLeadershipChoice(
                choice.stage(),
                choice.committed().plus(event.player(), event.card()),
                choice.awaiting().minus(event.player()),
                choice.deferred(),
                event.resolution().map(r -> choice.resolutions().plus(event.player(), r)).orElse(choice.resolutions()));
        return withPendingLeadershipChoice(state, Optional.of(updated));
    }

    /**
     * {@code LEAD-BW-020}/{@code LEAD-BW-050}: folds {@code chosenLeadershipCards} for every named
     * player and {@code leadershipCardsInPlayArea} for those in {@code event.keptInPlayArea()},
     * then clears the pending choice off the current frame — the roster is closed.
     */
    static GameState applyLeadershipCardsRevealed(GameState state, Event.LeadershipCardsRevealed event) {
        GameState working = state;
        for (Map.Entry<PlayerId, LeadershipCardId> entry : event.chosen().entrySet()) {
            PlayerId playerId = entry.getKey();
            LeadershipCardId card = entry.getValue();
            Player player = working.players().get(playerId);
            boolean keepInPlayArea = event.keptInPlayArea().contains(playerId);
            Player updated = withChosenCard(player, card, keepInPlayArea);
            working = Applier.withPlayers(working, working.players().plus(playerId, updated));
        }
        return withPendingLeadershipChoice(working, Optional.empty());
    }

    private static Player withChosenCard(Player player, LeadershipCardId card, boolean keepInPlayArea) {
        PSet<LeadershipCardId> chosen = player.chosenLeadershipCards().plus(card);
        PSet<LeadershipCardId> playArea =
                keepInPlayArea ? player.leadershipCardsInPlayArea().plus(card) : player.leadershipCardsInPlayArea();
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(), player.buildingLevels(),
                player.moduleCounts(), player.combatCardDrawPile(), player.hand(), player.discardPile(),
                player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(), player.resourceTokens(),
                chosen, playArea);
    }

    private static GameState withPendingLeadershipChoice(GameState state, Optional<PendingLeadershipChoice> choice) {
        PVector<Frame> stack = state.flow().stack();
        Frame top = stack.get(0);
        Frame updated = switch (top) {
            case Frame.SetupFrame f -> f.withPendingLeadershipChoice(choice);
            case Frame.RegroupingFrame f -> f.withPendingLeadershipChoice(choice);
            default -> throw new IllegalStateException(
                    "Leadership choice event folded with no Setup/RegroupingFrame open: " + top);
        };
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.with(0, updated)));
    }
}
