package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Cost;
import engine.catalog.EventCardDef;
import engine.catalog.Faction;
import engine.catalog.TechnologyOutcome;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.WorkerPool;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    private static Player playerWithPlayAreaTechnology(PlayerId id, CardId technology) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.singleton(technology),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    // F12: no real card carries Ability.IncreasesCombatCardHandLimit yet (BW9's job), so a
    // synthetic play-area Technology grants it, mirroring Ability.GrantsRecharge's own precedent
    // (docs/plans/bw8-new-combat-keywords-plan.md, BW8.5's own BattleDeciderTest fixtures).
    private static final CardId GRANTS_HAND_LIMIT_CARD = new CardId(9100);
    private static final CardDef.TechnologyCard GRANTS_HAND_LIMIT_TECH = new CardDef.TechnologyCard(
            GRANTS_HAND_LIMIT_CARD, "Test Hand Limit", "Test Hand Limit", new Cost(0, 0),
            new TechnologyOutcome.PermanentPlayAreaEffect(
                    TreePVector.<Ability>empty().plus(new Ability.IncreasesCombatCardHandLimit(1))),
            "");

    /** {@code CATALOG} plus {@code extra}'s own cards, addressed by their own ids. */
    private static Catalog withExtraCards(CardDef... extra) {
        Map<CardId, CardDef> cards = new HashMap<>(CATALOG.cards());
        for (CardDef card : extra) {
            cards.put(card.id(), card);
        }
        return new Catalog(
                cards, CATALOG.units(), CATALOG.planets(), CATALOG.buildings(), CATALOG.workers(),
                CATALOG.transports(), CATALOG.bases(), CATALOG.modules(), CATALOG.resourceCards(),
                CATALOG.permanentResources(), CATALOG.eventCards(), CATALOG.ordersPerRound(),
                CATALOG.factionCardPool(), CATALOG.eventDeckRemovalCounts(), CATALOG.specialVictoryObjectives(),
                CATALOG.factionSheets(), CATALOG.broodWarFactionSheets(), CATALOG.broodWarUnitOverlays(),
                CATALOG.installations(), CATALOG.leadershipCards(), CATALOG.guardTokenComponentLimit());
    }

    /**
     * F12 (docs/brood-war-plan.md §6, BW8.6): an active {@code Ability.IncreasesCombatCardHandLimit}
     * grant among a player's own {@code Player.playAreaTechnologies} raises {@code
     * combatCardHandLimit} the same way an active Strategy card's own bonus already does — proven
     * independent of any real card, since none exists yet (BW9's own job).
     */
    @Test
    void combatCardHandLimitIncludesAnActivePlayAreaTechnologyGrant() {
        Catalog testCatalog = withExtraCards(GRANTS_HAND_LIMIT_TECH);
        Player holder = playerWithPlayAreaTechnology(KERRIGAN, GRANTS_HAND_LIMIT_CARD);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(holder).player(player(RAYNOR))
                .build();
        int kerriganPrintedLimit =
                FactionSheetQuery.of(testCatalog, GameStateFixtures.factionOf(KERRIGAN), false).combatCardHandLimit();
        int raynorPrintedLimit =
                FactionSheetQuery.of(testCatalog, GameStateFixtures.factionOf(RAYNOR), false).combatCardHandLimit();

        assertEquals(kerriganPrintedLimit + 1, EventCardTurnQuery.combatCardHandLimit(state, testCatalog, KERRIGAN));
        assertEquals(raynorPrintedLimit, EventCardTurnQuery.combatCardHandLimit(state, testCatalog, RAYNOR));
    }

    /** {@code CATALOG}'s own real per-race pool, addressed by printed {@code techName}. */
    private static CardId technologyCardNamed(Faction faction, String techName) {
        for (CardId id : CATALOG.factionCardPool().get(faction)) {
            if (CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech && tech.techName().equals(techName)) {
                return id;
            }
        }
        throw new IllegalStateException("no such tech card in " + faction + "'s pool: " + techName);
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.3: the real printed carrier — Gamete
     * Meiosis (Zerg) — replaces {@link #combatCardHandLimitIncludesAnActivePlayAreaTechnologyGrant}'s
     * synthetic fixture for the hand-limit half of F12's proof (the Recharge half is proven through
     * this same card in {@code engine.reduce.decider.BattleDeciderTest
     * #rechargeFiresThroughTheRealGameteMeiosisGrant}).
     */
    @Test
    void combatCardHandLimitIncludesAnActiveGameteMeiosisGrant() {
        CardId gameteMeiosis = technologyCardNamed(Faction.KERRIGAN, "Gamete Meiosis");
        Player holder = playerWithPlayAreaTechnology(KERRIGAN, gameteMeiosis);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(holder).player(player(RAYNOR))
                .build();
        int kerriganPrintedLimit =
                FactionSheetQuery.of(CATALOG, GameStateFixtures.factionOf(KERRIGAN), false).combatCardHandLimit();

        assertEquals(kerriganPrintedLimit + 1, EventCardTurnQuery.combatCardHandLimit(state, CATALOG, KERRIGAN));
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
