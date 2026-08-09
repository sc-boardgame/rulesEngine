package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.CatalogFixtures;
import engine.catalog.ResourceType;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.ResourcePaymentQuery.LegalPaymentOutcome;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.ResourceCardId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.RES_BW_105} (Brood War resource tokens): {@code BuildDecider#classifyPayment}'s
 * token-spend half, exercised through {@code Command.BuildWorkers} — Kerrigan's per-worker cost is
 * one printed mineral apiece ({@link DeciderTest#buildWorkersPaysAndBuildsThem}'s own fixture), the
 * same cost every test below reuses so a token's "shave one resource of the matching type" effect
 * is a whole worker either way.
 */
class ResourceTokensDeciderTest {

    private static final ResourceCardId KERRIGAN_MINERAL =
            new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 0);

    @Test
    void aTokenOnlyPaymentCoversTheFullCostWithNoWorkersAssigned() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(order, kerrigan(3, HashTreePMap.singleton(ResourceType.MINERAL, 2)));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(), Map.of(ResourceType.MINERAL, 2)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.WorkersBuilt(
                        order, 2, Map.of(), false, Map.of(ResourceType.MINERAL, 2))),
                decided.events());
    }

    @Test
    void aTokenAssistedPaymentCombinesWithAnOrdinaryWorkerAssignment() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(order, kerrigan(3, HashTreePMap.singleton(ResourceType.MINERAL, 1)));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2,
                new Payment(Map.of(KERRIGAN_MINERAL, 1), Map.of(ResourceType.MINERAL, 1)), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.WorkersBuilt(order, 2,
                        Map.of(KERRIGAN_MINERAL, new CardPayment(1, LegalPaymentOutcome.NORMAL)), false,
                        Map.of(ResourceType.MINERAL, 1))),
                decided.events());
    }

    @Test
    void claimingMoreTokensThanHeldIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(order, kerrigan(3, HashTreePMap.singleton(ResourceType.MINERAL, 1)));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(), Map.of(ResourceType.MINERAL, 2)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.InsufficientResourceTokens(ResourceType.MINERAL, RuleId.RES_BW_105),
                refused.rejection());
    }

    /**
     * A base-game player's {@code Player.resourceTokens} is always empty (nothing in the base game
     * grants one) — claiming even a single token is refused the same "more than held" way, so no
     * separate ruleset gate is needed anywhere in {@code classifyPayment}.
     */
    @Test
    void claimingATokenWithNoneHeldAtAllIsRefused() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = buildFrameState(order, kerrigan(3, HashTreePMap.empty()));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(), Map.of(ResourceType.MINERAL, 1)), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.InsufficientResourceTokens(ResourceType.MINERAL, RuleId.RES_BW_105),
                refused.rejection());
    }

    /**
     * {@code RuleId.SPO_BG_060}'s one-resource discount and a token spend reduce the same shared
     * total independently: a special order's 2-mineral cost discounts to 1, then a token shaves the
     * last one, leaving nothing for {@code payment.workers()} to cover at all.
     */
    @Test
    void aTokenSpendCombinesWithTheSpecialOrderDiscount() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = buildFrameState(order, kerrigan(3, HashTreePMap.singleton(ResourceType.MINERAL, 1)));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.BuildWorkers(
                GameStateFixtures.KERRIGAN, order, 2, new Payment(Map.of(), Map.of(ResourceType.MINERAL, 1)), true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.WorkersBuilt(order, 2, Map.of(), true, Map.of(ResourceType.MINERAL, 1))),
                decided.events());
    }

    private static Player kerrigan(int available, PMap<ResourceType, Integer> resourceTokens) {
        return new Player(
                GameStateFixtures.KERRIGAN,
                GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN),
                0,
                new WorkerPool(available, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false,
                resourceTokens, HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static GameState buildFrameState(OrderId order, Player player) {
        return new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(player)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();
    }
}
