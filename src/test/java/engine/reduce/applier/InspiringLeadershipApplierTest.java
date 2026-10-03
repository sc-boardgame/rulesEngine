package engine.reduce.applier;

import static org.junit.jupiter.api.Assertions.assertEquals;

import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.event.Event;
import engine.state.EventCardId;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;

/**
 * Apply-fold tests ({@code docs/architecture.md §3.1}) for Inspiring Leadership's {@code
 * Event.UnusedLeadershipCardExecuted} (BW11, {@code RuleId.LEAD_BW_050}) — folded against a
 * hand-built state, independent of whether {@code decide} would produce it there.
 */
class InspiringLeadershipApplierTest {

    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final EventCardId INSPIRING_LEADERSHIP = new EventCardId(77);
    private static final LeadershipCardId FIRST = new LeadershipCardId(Faction.RAYNOR, Stage.II, 0);
    private static final LeadershipCardId SECOND = new LeadershipCardId(Faction.RAYNOR, Stage.II, 1);

    @Test
    void aKeptCardJoinsBothTheChosenCardsAndThePlayArea() {
        Player next = fold(new Event.UnusedLeadershipCardExecuted(RAYNOR, INSPIRING_LEADERSHIP, SECOND, true));

        assertEquals(HashTreePSet.from(List.of(FIRST, SECOND)), next.chosenLeadershipCards());
        assertEquals(HashTreePSet.from(List.of(FIRST, SECOND)), next.leadershipCardsInPlayArea());
    }

    @Test
    void aOneTimeCardJoinsOnlyTheChosenCards() {
        Player next = fold(new Event.UnusedLeadershipCardExecuted(RAYNOR, INSPIRING_LEADERSHIP, SECOND, false));

        assertEquals(HashTreePSet.from(List.of(FIRST, SECOND)), next.chosenLeadershipCards());
        assertEquals(HashTreePSet.singleton(FIRST), next.leadershipCardsInPlayArea());
    }

    /** Raynor, having chosen and kept {@code FIRST}, after folding {@code event}. */
    private static Player fold(Event event) {
        Player base = PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR);
        Player raynor = new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), base.combatCardDrawPile(), base.hand(), base.discardPile(),
                base.technologyDeck(), base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(),
                HashTreePSet.singleton(FIRST), HashTreePSet.singleton(FIRST), base.specialOrderPool());
        GameState state = new GameStateBuilder().firstPlayer(RAYNOR).turnOrder(RAYNOR).player(raynor).build();
        return Applier.apply(state, event).players().get(RAYNOR);
    }
}
