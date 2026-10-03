package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.Stage;
import engine.command.Command;
import engine.event.Event;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.LeadershipChoiceQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * (Hasten The End, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.10) {@code
 * LeadershipCardEffect.DrawsEventCards}: "Draw the top 4 cards from the Event deck", resolved at
 * reveal as four ordinary {@code Event.EventCardDrawn} (Finding F6), capped at the deck's remaining
 * size. Covers the two orderings the plan calls out: the drawn cards are playable at Step 9 of the
 * <em>same</em> Regrouping Phase, and a draw that flips the deck's top card into a new stage moves
 * {@code LeadershipChoiceQuery.currentStage} without re-opening the Step 5 already in progress.
 * Mirrors {@code LeadershipDeciderCerebrateDoggathTest}'s own house style.
 */
class LeadershipDeciderHastenTheEndTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN_PLAYER = new PlayerId("kerrigan");
    private static final LeadershipCardId HASTEN_THE_END = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 1);

    @Test
    void hastenTheEndIsAuthoredAsAFourCardDrawAndOffered() {
        assertEquals(
                List.of(new LeadershipCardEffect.DrawsEventCards(4)),
                CATALOG.leadershipCards().get(HASTEN_THE_END).effects());
        assertTrue(LeadershipCardOfferingQuery.isOffered(CATALOG.leadershipCards().get(HASTEN_THE_END)));
    }

    @Test
    void revealingHastenTheEndDrawsTheTopFourEventCardsInDeckOrder() {
        List<EventCardId> deck = eventCardsOfStage(Stage.II, 6);
        GameState state = atStepFive(deck);

        DecideOutcome.Decided decided = choose(state);

        List<Event.EventCardDrawn> draws = draws(decided);
        assertEquals(
                List.of(
                        new Event.EventCardDrawn(KERRIGAN_PLAYER, deck.get(0)),
                        new Event.EventCardDrawn(KERRIGAN_PLAYER, deck.get(1)),
                        new Event.EventCardDrawn(KERRIGAN_PLAYER, deck.get(2)),
                        new Event.EventCardDrawn(KERRIGAN_PLAYER, deck.get(3))),
                draws);
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(TreePVector.from(deck.subList(4, 6)), next.eventDeck());
    }

    /** {@code RuleId.SET_BG_070}: the Event deck is never reshuffled, so a short deck yields what it holds. */
    @Test
    void aDeckHoldingFewerThanFourCardsYieldsOnlyWhatItHolds() {
        List<EventCardId> deck = eventCardsOfStage(Stage.II, 2);
        GameState state = atStepFive(deck);

        DecideOutcome.Decided decided = choose(state);

        assertEquals(
                List.of(
                        new Event.EventCardDrawn(KERRIGAN_PLAYER, deck.get(0)),
                        new Event.EventCardDrawn(KERRIGAN_PLAYER, deck.get(1))),
                draws(decided));
        assertTrue(Applier.applyAll(state, decided.events()).eventDeck().isEmpty());
    }

    /**
     * {@code RuleId.EXEC_BG_060}/{@code RuleId.REGR_BG_140}: the drawn cards are filed {@code
     * DrawnUnread} and read at this same Regrouping Phase's own Step 9 — the reveal's cascade runs
     * straight on through Steps 6–8 and stops at Step 9 with every one of the four in hand.
     */
    @Test
    void theDrawnCardsAreReadAndPlayableAtStepNineOfTheSameRegroupingPhase() {
        List<EventCardId> deck = eventCardsOfStage(Stage.II, 6);
        GameState state = atStepFive(deck);

        DecideOutcome.Decided decided = choose(state);

        assertTrue(decided.events().contains(new Event.EventCardsRevealedToOwner(
                KERRIGAN_PLAYER, HashTreePSet.from(deck.subList(0, 4)))));
        GameState next = Applier.applyAll(state, decided.events());
        Frame.RegroupingFrame frame = assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(0));
        assertEquals(RegroupingStep.PLAY_EVENT_CARDS, frame.step());
        for (EventCardId card : deck.subList(0, 4)) {
            assertEquals(
                    new EventCardLocation.Revealed(KERRIGAN_PLAYER), next.eventCards().get(card).location());
        }
    }

    /**
     * {@code RuleId.LEAD_BW_030}: drawing into Stage III moves {@code
     * currentStage} for every later reader, but the Step 5 already in progress closes the way it
     * always does — no second (Stage III) roster opens in the same phase.
     */
    @Test
    void drawingIntoANewStageMovesTheCurrentStageWithoutReopeningTheStepInProgress() {
        List<EventCardId> deck = new java.util.ArrayList<>(eventCardsOfStage(Stage.II, 4));
        deck.addAll(eventCardsOfStage(Stage.III, 2));
        GameState state = atStepFive(deck);
        assertEquals(Optional.of(Stage.II), LeadershipChoiceQuery.currentStage(state, CATALOG));

        DecideOutcome.Decided decided = choose(state);

        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(Optional.of(Stage.III), LeadershipChoiceQuery.currentStage(next, CATALOG));
        assertFalse(decided.events().stream().anyMatch(e -> e instanceof Event.LeadershipChoiceOpened));
        Frame.RegroupingFrame frame = assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(0));
        assertEquals(Optional.empty(), frame.pendingLeadershipChoice());
        assertEquals(RegroupingStep.PLAY_EVENT_CARDS, frame.step());
    }

    private static DecideOutcome.Decided choose(GameState state) {
        return assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(
                state, CATALOG, new Command.ChooseLeadershipCard(KERRIGAN_PLAYER, HASTEN_THE_END)));
    }

    private static List<Event.EventCardDrawn> draws(DecideOutcome.Decided decided) {
        return decided.events().stream()
                .filter(Event.EventCardDrawn.class::isInstance)
                .map(Event.EventCardDrawn.class::cast)
                .toList();
    }

    private static GameState atStepFive(List<EventCardId> deck) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN_PLAYER)
                .turnOrder(KERRIGAN_PLAYER)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN_PLAYER, Faction.KERRIGAN))
                .eventDeck(deck.toArray(EventCardId[]::new))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.II, HashTreePSet.singleton(KERRIGAN_PLAYER)))))
                .build();
    }

    private static List<EventCardId> eventCardsOfStage(Stage stage, int count) {
        return CATALOG.eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().stage() == stage)
                .map(Map.Entry::getKey)
                .sorted(java.util.Comparator.comparingInt(EventCardId::index))
                .limit(count)
                .toList();
    }
}
