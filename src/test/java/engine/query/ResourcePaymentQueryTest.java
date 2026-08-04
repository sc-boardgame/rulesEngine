package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.query.ResourcePaymentQuery.PaymentOutcome;
import engine.state.Depletion;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.WorkerPool;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * Unit tests for {@code RuleId.RES_BG_010}…{@code 100} and {@code RuleId.CORE_BG_100}…{@code 150}
 * via {@link ResourcePaymentQuery}.
 */
class ResourcePaymentQueryTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final ResourceCardId.AreaResourceCardId PRIDEWATER_RESOURCE =
            new ResourceCardId.AreaResourceCardId(GameStateFixtures.PRIDEWATER, 0);
    private static final ResourceCardId.AreaResourceCardId TARSONIS_RESOURCE =
            new ResourceCardId.AreaResourceCardId(GameStateFixtures.TARSONIS, 1);

    /** {@code RuleId.RES_BG_030}, {@code RuleId.CORE_BG_150}. */
    @Test
    void availableResourceCardsIncludesOwnedAreaCardsAndBothPermanentResources() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        Set<ResourceCardId> kerrigan = ResourcePaymentQuery.availableResourceCards(state, GameStateFixtures.KERRIGAN);

        assertTrue(kerrigan.contains(PRIDEWATER_RESOURCE));
        assertTrue(kerrigan.contains(new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 0)));
        assertTrue(kerrigan.contains(new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 1)));
    }

    /**
     * {@code RuleId.RES_BW_105} (Endless Hunger): a player who chose it gets two further granted
     * permanent resources — indices beyond the catalog's own fixed two — visible only through the
     * catalog-aware overload, resolving to the printed capacities/types the card grants, and never
     * force-minable (the same {@code PermanentResourceId} type check {@code RES-BG-060} already
     * enforces for the base two).
     */
    @Test
    void aChosenPermanentResourceGrantCardWidensAvailableResourceCards() {
        engine.state.LeadershipCardId endlessHunger =
                new engine.state.LeadershipCardId(engine.catalog.Faction.OVERMIND, engine.catalog.Stage.I, 1);
        PlayerId overmindPlayer = new PlayerId("overmind");
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(overmindPlayer)
                .turnOrder(overmindPlayer)
                .player(withChosenCard(
                        engine.state.PlaytestFixtures.minimalPlayer(overmindPlayer, engine.catalog.Faction.OVERMIND),
                        endlessHunger))
                .build();

        Set<ResourceCardId> available = ResourcePaymentQuery.availableResourceCards(state, CATALOG, overmindPlayer);
        ResourceCardId grantedMineral = new ResourceCardId.PermanentResourceId(overmindPlayer, 2);
        ResourceCardId grantedGas = new ResourceCardId.PermanentResourceId(overmindPlayer, 3);

        assertTrue(available.contains(grantedMineral));
        assertTrue(available.contains(grantedGas));
        assertEquals(Optional.of(1), ResourcePaymentQuery.capacityOf(state, CATALOG, grantedMineral));
        assertEquals(Optional.of(engine.catalog.ResourceType.MINERAL), ResourcePaymentQuery.typeOf(state, CATALOG, grantedMineral));
        assertEquals(Optional.of(engine.catalog.ResourceType.GAS), ResourcePaymentQuery.typeOf(state, CATALOG, grantedGas));
        assertEquals(
                PaymentOutcome.NORMAL, ResourcePaymentQuery.classify(state, CATALOG, overmindPlayer, grantedMineral, 1));
        assertEquals(
                PaymentOutcome.ILLEGAL,
                ResourcePaymentQuery.classify(state, CATALOG, overmindPlayer, grantedMineral, 2),
                "a granted permanent resource can never be force mined either");
    }

    /** A player who chose no such card has nothing beyond the base two, under either ruleset. */
    @Test
    void aPlayerWithNoGrantCardHasNoGrantedPermanentResources() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        Set<ResourceCardId> available =
                ResourcePaymentQuery.availableResourceCards(state, CATALOG, GameStateFixtures.KERRIGAN);

        assertFalse(available.contains(new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 2)));
    }

    private static Player withChosenCard(Player player, engine.state.LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card), HashTreePMap.empty());
    }

    @Test
    void aPlayerMayNotAssignToAnotherPlayersAreaCard() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        Set<ResourceCardId> kerrigan = ResourcePaymentQuery.availableResourceCards(state, GameStateFixtures.KERRIGAN);

        assertFalse(kerrigan.contains(TARSONIS_RESOURCE));
    }

    /**
     * {@code RuleId.RES_BG_020}, {@code RuleId.RES_BG_050}, {@code RuleId.CORE_BG_110}. Also
     * exercises {@code RuleId.RES_BG_040}: the 2 workers already {@code working} on this card
     * from an earlier fixture placement count toward the total, since they stay assigned until
     * Regrouping.
     */
    @Test
    void assigningWithinCapacityIsNormalPayment() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        // Kerrigan already has 2 workers working on PRIDEWATER_RESOURCE (capacity 3); +1 = 3, at capacity.
        PaymentOutcome outcome = ResourcePaymentQuery.classify(
                state, CATALOG, GameStateFixtures.KERRIGAN, PRIDEWATER_RESOURCE, 1);

        assertEquals(PaymentOutcome.NORMAL, outcome);
    }

    /** {@code RuleId.RES_BG_070}, {@code RuleId.RES_BG_080}, {@code RuleId.CORE_BG_140}. */
    @Test
    void assigningOneBeyondCapacityIsASingleForceMine() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        // 2 existing + 2 additional = 4 = capacity(3) + 1.
        PaymentOutcome outcome = ResourcePaymentQuery.classify(
                state, CATALOG, GameStateFixtures.KERRIGAN, PRIDEWATER_RESOURCE, 2);

        assertEquals(PaymentOutcome.SINGLE_FORCE_MINE, outcome);
    }

    /** {@code RuleId.RES_BG_100}, {@code RuleId.CORE_BG_130}. */
    @Test
    void assigningTwoBeyondCapacityInOneActionFullyDepletes() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        // 2 existing + 3 additional = 5 = capacity(3) + 2.
        PaymentOutcome outcome = ResourcePaymentQuery.classify(
                state, CATALOG, GameStateFixtures.KERRIGAN, PRIDEWATER_RESOURCE, 3);

        assertEquals(PaymentOutcome.DOUBLE_FORCE_MINE_FULL_DEPLETE, outcome);
    }

    @Test
    void assigningMoreThanTwoBeyondCapacityIsIllegal() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        // 2 existing + 4 additional = 6 = capacity(3) + 3, beyond the two-force-mine maximum.
        PaymentOutcome outcome = ResourcePaymentQuery.classify(
                state, CATALOG, GameStateFixtures.KERRIGAN, PRIDEWATER_RESOURCE, 4);

        assertEquals(PaymentOutcome.ILLEGAL, outcome);
    }

    /** {@code RuleId.RES_BG_090}. */
    @Test
    void aSecondForceMineOnAPartiallyDepletedCardFullyDepletesIt() {
        GameState state = partiallyDepletedPridewaterState();
        // 3 existing (at capacity from the first force mine) + 1 additional = capacity(3) + 1.
        PaymentOutcome outcome = ResourcePaymentQuery.classify(
                state, CATALOG, GameStateFixtures.KERRIGAN, PRIDEWATER_RESOURCE, 1);

        assertEquals(PaymentOutcome.DOUBLE_FORCE_MINE_FULL_DEPLETE, outcome);
    }

    /** {@code RuleId.CORE_BG_120}: still on its partially-depleted side, a third force mine is illegal. */
    @Test
    void aThirdForceMineIsIllegal() {
        GameState state = partiallyDepletedPridewaterState();
        PaymentOutcome outcome = ResourcePaymentQuery.classify(
                state, CATALOG, GameStateFixtures.KERRIGAN, PRIDEWATER_RESOURCE, 2);

        assertEquals(PaymentOutcome.ILLEGAL, outcome);
    }

    @Test
    void aFullyDepletedCardIsNoLongerAvailable() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                // No .resourceCard(PRIDEWATER_RESOURCE, ...): CORE-BG-130, already removed from the game.
                .build();

        PaymentOutcome outcome = ResourcePaymentQuery.classify(
                state, CATALOG, GameStateFixtures.KERRIGAN, PRIDEWATER_RESOURCE, 1);

        assertEquals(PaymentOutcome.ILLEGAL, outcome);
    }

    /** {@code RuleId.RES_BG_060}. */
    @Test
    void aPermanentResourceMayNeverBeForceMined() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        ResourceCardId.PermanentResourceId permanent =
                new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 0);

        assertEquals(PaymentOutcome.NORMAL,
                ResourcePaymentQuery.classify(state, CATALOG, GameStateFixtures.KERRIGAN, permanent, 4));
        assertEquals(PaymentOutcome.ILLEGAL,
                ResourcePaymentQuery.classify(state, CATALOG, GameStateFixtures.KERRIGAN, permanent, 5));
    }

    @Test
    void anAssignmentWithinWorkerCountAndCapacityIsLegal() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        boolean legal = ResourcePaymentQuery.isLegalAssignment(
                state, CATALOG, GameStateFixtures.KERRIGAN, Map.of(PRIDEWATER_RESOURCE, 1));

        assertTrue(legal);
    }

    @Test
    void anAssignmentExceedingAvailableWorkersIsIllegal() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        // Kerrigan has 3 available workers (baseTwoPlayerSetup) — 4 exceeds that.
        boolean legal = ResourcePaymentQuery.isLegalAssignment(
                state, CATALOG, GameStateFixtures.KERRIGAN, Map.of(PRIDEWATER_RESOURCE, 4));

        assertFalse(legal);
    }

    @Test
    void anAssignmentToAnotherPlayersCardIsIllegal() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        boolean legal = ResourcePaymentQuery.isLegalAssignment(
                state, CATALOG, GameStateFixtures.KERRIGAN, Map.of(TARSONIS_RESOURCE, 1));

        assertFalse(legal);
    }

    /** Char's resource card already at capacity, one force mine in (Depletion.PARTIALLY_DEPLETED). */
    private static GameState partiallyDepletedPridewaterState() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        return new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .depleteArea(GameStateFixtures.PRIDEWATER, 0, Depletion.PARTIALLY_DEPLETED)
                .resourceCard(PRIDEWATER_RESOURCE, kerrigan)
                .player(new Player(
                        kerrigan, GameStateFixtures.factionOf(kerrigan), 0,
                        new WorkerPool(5, 0, HashTreePMap.singleton(PRIDEWATER_RESOURCE, 3)),
                        HashTreePMap.empty(),
                        HashTreePMap.empty(),
                        TreePVector.empty(),
                        HashTreePSet.empty(),
                        HashTreePSet.empty(),
                        HashTreePSet.empty(),
                        HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .build();
    }
}
