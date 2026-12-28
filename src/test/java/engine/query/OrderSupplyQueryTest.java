package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;

import engine.Engine;
import engine.EngineImpl;
import engine.ReduceResult;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.LeadershipCardId;
import engine.state.LostComponents;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/** {@code RuleId.PLAN_BG_015}: the order tokens left in a player's own pile, per type. */
class OrderSupplyQueryTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId MENGSK = new PlayerId("mengsk");
    private static final PlayerId OTHER = new PlayerId("kerrigan");
    private static final PlanetId PLANET = GameStateFixtures.PRIDEWATER;
    private static final LeadershipCardId SONS_OF_KORHAL = new LeadershipCardId(Faction.MENGSK, Stage.I, 2);

    @Test
    void placedTokensLeaveThePileAndTheTwoKindsAreCountedApart() {
        GameState state = planning(mengsk(HashTreePSet.empty(), HashTreePMap.empty()))
                .order(new OrderId(MENGSK, OrderType.BUILD, false, 0), PLANET)
                .order(new OrderId(MENGSK, OrderType.MOBILIZE, false, 0), PLANET)
                .order(new OrderId(MENGSK, OrderType.MOBILIZE, false, 1), PLANET)
                .order(new OrderId(MENGSK, OrderType.RESEARCH, true, 0), PLANET)
                .order(new OrderId(OTHER, OrderType.RESEARCH, false, 0), PLANET)
                .build();

        assertEquals(Map.of(OrderType.BUILD, 1, OrderType.MOBILIZE, 0, OrderType.RESEARCH, 2),
                OrderSupplyQuery.unusedByType(state, CATALOG, MENGSK, false));
        assertEquals(Map.of(OrderType.BUILD, 1, OrderType.MOBILIZE, 1, OrderType.RESEARCH, 0),
                OrderSupplyQuery.unusedByType(state, CATALOG, MENGSK, true));
    }

    /** {@code RuleId.SPO_BW_035}/{@code RuleId.VAR_BW_170}. */
    @Test
    void specialTokensInThePoolOrGivenUpAreNotInThePile() {
        Player player = mengsk(HashTreePSet.empty(), HashTreePMap.singleton(OrderType.BUILD, 1))
                .withLostComponents(LostComponents.NONE.withSpecialOrderLost(OrderType.MOBILIZE));

        assertEquals(Map.of(OrderType.BUILD, 0, OrderType.MOBILIZE, 0, OrderType.RESEARCH, 1),
                OrderSupplyQuery.unusedByType(planning(player).build(), CATALOG, MENGSK, true));
    }

    @Test
    void theStarOrderIsCountedOnlyForWhoeverIsGrantedIt() {
        GameState without = planning(mengsk(HashTreePSet.empty(), HashTreePMap.empty())).build();
        GameState with = planning(mengsk(HashTreePSet.singleton(SONS_OF_KORHAL), HashTreePMap.empty())).build();

        assertEquals(null, OrderSupplyQuery.unusedByType(without, CATALOG, MENGSK, false).get(OrderType.STAR));
        assertEquals(1, OrderSupplyQuery.unusedByType(with, CATALOG, MENGSK, false).get(OrderType.STAR));
        assertEquals(null, OrderSupplyQuery.unusedByType(with, CATALOG, MENGSK, true).get(OrderType.STAR));
    }

    /** A type can be placed exactly while its count is above zero, all the way down ({@code RuleId.PLAN_BG_015}). */
    @Test
    void theCountAgreesWithTheOrdersOffered() {
        Engine engine = new EngineImpl(CATALOG);
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        while (state.flow().stack().get(0) instanceof Frame.PlanningFrame frame) {
            PlayerId player = frame.pending().get(0);
            List<Command.PlaceOrder> offered = engine.legalCommands(state, player).stream()
                    .filter(Command.PlaceOrder.class::isInstance).map(Command.PlaceOrder.class::cast).toList();
            for (Map.Entry<OrderType, Integer> entry
                    : OrderSupplyQuery.unusedByType(state, CATALOG, player, false).entrySet()) {
                assertEquals(entry.getValue() > 0,
                        offered.stream().anyMatch(o -> o.type() == entry.getKey() && !o.special()),
                        RuleId.PLAN_BG_015 + " " + entry);
            }
            state = ((ReduceResult.Reduced) engine.reduce(state, offered.get(0))).state();
        }
    }

    private static GameStateBuilder planning(Player mengsk) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK, OTHER)
                .player(mengsk)
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.KERRIGAN))
                .planet(PLANET, 3)
                .stack(new Frame.PlanningFrame(TreePVector.singleton(MENGSK)));
    }

    private static Player mengsk(PSet<LeadershipCardId> inPlay, PMap<OrderType, Integer> pool) {
        Player base = PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK);
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), base.combatCardDrawPile(), base.hand(), base.discardPile(), base.technologyDeck(),
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(), base.chosenLeadershipCards(),
                inPlay, pool);
    }
}
