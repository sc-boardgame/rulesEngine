package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.EventCardDef;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * M5.5 ({@code RuleId.REGR_BG_140}…{@code RuleId.REGR_BG_170}): {@link EventCardTurnQuery}'s
 * derived Step 8 turn facts — tested directly, since these are pure query calculations, not
 * command dispatch. {@code RegroupingDeciderStepEightTest} proves {@code RegroupingDecider}
 * actually calls into these.
 */
class EventCardTurnQueryTest {

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static Player player(PlayerId id) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * {@code RuleId.REGR_BG_140}: whoever, in seating order, still holds a {@code Revealed} card —
     * derived fresh from {@code state.eventCards()}, no stored roster needed.
     */
    @Test
    void currentPlayerIsWhoeverInSeatingOrderStillHoldsARevealedCard() {
        GameState nobodyHolds = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .build();
        GameState raynorHoldsOnly = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(CatalogFixtures.EVENT_CARD_NORMAL, new EventCardLocation.Revealed(RAYNOR))
                .build();

        assertEquals(Optional.empty(), EventCardTurnQuery.currentPlayer(nobodyHolds));
        assertEquals(Optional.of(RAYNOR), EventCardTurnQuery.currentPlayer(raynorHoldsOnly));
    }

    /** {@code RuleId.REGR_BG_140}: only {@code Revealed(player)} cards count, in deterministic id order. */
    @Test
    void heldRevealedCardsReturnsOnlyThatPlayersRevealedCardsInIdOrder() {
        EventCardId second = new EventCardId(20);
        EventCardId third = new EventCardId(21);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(second, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(CatalogFixtures.EVENT_CARD_NORMAL, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(third, new EventCardLocation.Revealed(RAYNOR))
                .eventCard(CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR, new EventCardLocation.DrawnUnread(KERRIGAN))
                .build();

        assertEquals(
                List.of(CatalogFixtures.EVENT_CARD_NORMAL, second),
                EventCardTurnQuery.heldRevealedCards(state, KERRIGAN));
        assertEquals(
                List.of(third),
                EventCardTurnQuery.heldRevealedCards(state, RAYNOR));
    }

    /** {@code RuleId.REGR_BG_160}: only "The End Draws Near" cards among those held are mandatory. */
    @Test
    void mandatoryCardsIsOnlyTheEndDrawsNearSubsetOfHeldCards() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(CatalogFixtures.EVENT_CARD_NORMAL, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        assertEquals(
                List.of(CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR),
                EventCardTurnQuery.mandatoryCards(state, CATALOG, KERRIGAN));
    }

    /** {@code RuleId.WIN_BG_070}: counts every {@code InCommonPlayArea} card, across every player. */
    @Test
    void commonPlayAreaCountCountsAcrossEveryPlayer() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .eventCard(CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR, new EventCardLocation.InCommonPlayArea())
                .eventCard(new EventCardId(99), new EventCardLocation.InCommonPlayArea())
                .eventCard(CatalogFixtures.EVENT_CARD_NORMAL, new EventCardLocation.Discarded())
                .build();

        assertEquals(2, EventCardTurnQuery.commonPlayAreaCount(state));
    }

    /**
     * {@code RuleId.REGR_BG_150}/{@code RuleId.REGR_BG_170}: "The End Draws Near" always goes to
     * the common play area, overriding its own {@code keepInPlayArea}; otherwise {@code
     * keepInPlayArea} decides between the player's own play area and the discard pile.
     */
    @Test
    void resultLocationForExecutionRoutesEndDrawsNearToTheCommonPlayAreaRegardlessOfKeepInPlayArea() {
        EventCardDef endDrawsNearKept = new EventCardDef(
                "The End Draws Near", engine.catalog.EventCardKind.END_DRAWS_NEAR, engine.catalog.Stage.III, true, "",
                TreePVector.empty(), false, TreePVector.empty());
        EventCardDef normalKept = new EventCardDef(
                "Normal Event", engine.catalog.EventCardKind.NORMAL, engine.catalog.Stage.I, true, "", TreePVector.empty(), false, TreePVector.empty());
        EventCardDef normalNotKept = new EventCardDef(
                "Normal Event", engine.catalog.EventCardKind.NORMAL, engine.catalog.Stage.I, false, "", TreePVector.empty(), false, TreePVector.empty());

        assertTrue(EventCardTurnQuery.resultLocationForExecution(endDrawsNearKept, KERRIGAN)
                instanceof EventCardLocation.InCommonPlayArea);
        assertEquals(
                new EventCardLocation.InPlayArea(KERRIGAN),
                EventCardTurnQuery.resultLocationForExecution(normalKept, KERRIGAN));
        assertEquals(
                new EventCardLocation.Discarded(),
                EventCardTurnQuery.resultLocationForExecution(normalNotKept, KERRIGAN));
    }
}
