package engine.reduce.applier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.ResourceType;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.ResourcePaymentQuery.LegalPaymentOutcome;
import engine.state.Depletion;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.WorkerPool;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * Apply-fold tests for {@link ResourcePaymentApplier} ({@code RuleId.RES_BG_020}…{@code 100},
 * {@code RuleId.CORE_BG_120}…{@code 140}): given a state and an already-decided
 * {@link CardPayment} (as a future {@code Decider.decide} would hand this primitive), the exact
 * expected {@code WorkerPool}/{@code ResourceCard}/{@code Planet.depletion} deltas, independent of
 * whether {@code decide} would ever legally produce that outcome (docs/architecture.md §3.1) — the
 * applier itself never classifies, so these tests hardcode each scenario's outcome rather than
 * deriving it from {@code ResourcePaymentQuery.classify}.
 */
class ResourcePaymentApplierTest {

    private static final ResourceCardId.AreaResourceCardId CHAR_RESOURCE =
            new ResourceCardId.AreaResourceCardId(GameStateFixtures.PRIDEWATER, 0);

    @Test
    void normalPaymentMovesWorkersFromAvailableIntoWorking() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        // Kerrigan starts with 3 available, 2 already working on CHAR_RESOURCE (capacity 3).

        GameState result = ResourcePaymentApplier.applyResourcePayment(
                state, kerrigan, Map.of(CHAR_RESOURCE, new CardPayment(1, LegalPaymentOutcome.NORMAL)), Map.of());

        WorkerPool pool = result.players().get(kerrigan).workerPool();
        assertEquals(2, pool.available());
        assertEquals(1, pool.unavailable());
        assertEquals(3, pool.working().get(CHAR_RESOURCE));
        assertTrue(result.resourceCards().containsKey(CHAR_RESOURCE));
        assertEquals(Depletion.NONE, result.planets().get(GameStateFixtures.PRIDEWATER).depletion().get(0));
    }

    @Test
    void singleForceMineFlipsDepletionButKeepsWorkersWorking() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;

        GameState result = ResourcePaymentApplier.applyResourcePayment(
                state, kerrigan, Map.of(CHAR_RESOURCE, new CardPayment(2, LegalPaymentOutcome.SINGLE_FORCE_MINE)), Map.of());

        WorkerPool pool = result.players().get(kerrigan).workerPool();
        assertEquals(1, pool.available());
        assertEquals(1, pool.unavailable());
        assertEquals(4, pool.working().get(CHAR_RESOURCE));
        assertTrue(result.resourceCards().containsKey(CHAR_RESOURCE));
        assertEquals(Depletion.PARTIALLY_DEPLETED, result.planets().get(GameStateFixtures.PRIDEWATER).depletion().get(0));
    }

    @Test
    void doubleForceMineInOneActionRemovesTheCardAndUnavailsAllItsWorkers() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;

        GameState result = ResourcePaymentApplier.applyResourcePayment(
                state, kerrigan,
                Map.of(CHAR_RESOURCE, new CardPayment(3, LegalPaymentOutcome.DOUBLE_FORCE_MINE_FULL_DEPLETE)), Map.of());

        WorkerPool pool = result.players().get(kerrigan).workerPool();
        assertEquals(0, pool.available());
        assertEquals(6, pool.unavailable());
        assertFalse(pool.working().containsKey(CHAR_RESOURCE));
        assertFalse(result.resourceCards().containsKey(CHAR_RESOURCE));
        assertEquals(Depletion.FULLY_DEPLETED, result.planets().get(GameStateFixtures.PRIDEWATER).depletion().get(0));
    }

    @Test
    void aSecondForceMineOnAnAlreadyPartiallyDepletedCardFullyDepletesIt() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .depleteArea(GameStateFixtures.PRIDEWATER, 0, Depletion.PARTIALLY_DEPLETED)
                .resourceCard(CHAR_RESOURCE, kerrigan)
                .player(new Player(
                        kerrigan, GameStateFixtures.factionOf(kerrigan), 0,
                        new WorkerPool(5, 0, HashTreePMap.singleton(CHAR_RESOURCE, 3)),
                        HashTreePMap.empty(),
                        HashTreePMap.empty(),
                        TreePVector.empty(),
                        HashTreePSet.empty(),
                        HashTreePSet.empty(),
                        HashTreePSet.empty(),
                        HashTreePSet.empty(),
                        false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .build();

        GameState result = ResourcePaymentApplier.applyResourcePayment(
                state, kerrigan,
                Map.of(CHAR_RESOURCE, new CardPayment(1, LegalPaymentOutcome.DOUBLE_FORCE_MINE_FULL_DEPLETE)), Map.of());

        WorkerPool pool = result.players().get(kerrigan).workerPool();
        assertEquals(4, pool.available());
        assertEquals(4, pool.unavailable());
        assertFalse(pool.working().containsKey(CHAR_RESOURCE));
        assertFalse(result.resourceCards().containsKey(CHAR_RESOURCE));
        assertEquals(Depletion.FULLY_DEPLETED, result.planets().get(GameStateFixtures.PRIDEWATER).depletion().get(0));
    }

    /**
     * {@code RuleId.RES_BW_105}: a token spend decrements {@code Player.resourceTokens} by exactly
     * the folded amount per type, independent of any card payment folded in the same call — proven
     * here with an empty {@code payments} map, since the two channels never interact.
     */
    @Test
    void tokenSpendDecrementsResourceTokensByType() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(new Player(
                        kerrigan, GameStateFixtures.factionOf(kerrigan), 0,
                        new WorkerPool(0, 0, HashTreePMap.empty()),
                        HashTreePMap.empty(),
                        HashTreePMap.empty(),
                        TreePVector.empty(),
                        HashTreePSet.empty(),
                        HashTreePSet.empty(),
                        HashTreePSet.empty(),
                        HashTreePSet.empty(),
                        false,
                        HashTreePMap.<ResourceType, Integer>empty()
                                .plus(ResourceType.MINERAL, 3).plus(ResourceType.GAS, 2), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .build();

        GameState result = ResourcePaymentApplier.applyResourcePayment(
                state, kerrigan, Map.of(), Map.of(ResourceType.MINERAL, 2, ResourceType.GAS, 1));

        Map<ResourceType, Integer> tokens = result.players().get(kerrigan).resourceTokens();
        assertEquals(1, tokens.get(ResourceType.MINERAL));
        assertEquals(1, tokens.get(ResourceType.GAS));
    }
}
