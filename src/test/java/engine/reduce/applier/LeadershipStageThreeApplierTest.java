package engine.reduce.applier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.event.Event;
import engine.query.LeadershipChoiceQuery;
import engine.state.ArmedLeadershipEffect;
import engine.state.BuildStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;

/**
 * Apply-fold tests ({@code docs/architecture.md §3.1}) for the four events BW11's Zerg Stage III
 * cards add ({@code RuleId.LEAD_BW_050}) — each folded against a hand-built state, independent of
 * whether {@code decide} would produce it there.
 */
class LeadershipStageThreeApplierTest {

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId OVERMIND = new PlayerId("overmind");
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final LeadershipCardId SUBTLE_INFLUENCE = new LeadershipCardId(Faction.KERRIGAN, Stage.III, 0);
    private static final LeadershipCardId DEATHBLOW = new LeadershipCardId(Faction.KERRIGAN, Stage.III, 1);
    private static final ArmedLeadershipEffect PLANNING = new ArmedLeadershipEffect(
            ArmedLeadershipEffect.Window.NEXT_PLANNING_PHASE, HashTreePSet.singleton(ABADDON));
    private static final ArmedLeadershipEffect ACTION = new ArmedLeadershipEffect(
            ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE, HashTreePSet.empty());

    @Test
    void leadershipCardArmedRecordsTheEffectUnderItsCard() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .build();

        GameState next = Applier.apply(state, new Event.LeadershipCardArmed(KERRIGAN, SUBTLE_INFLUENCE, PLANNING));

        assertEquals(HashTreePMap.singleton(SUBTLE_INFLUENCE, PLANNING),
                next.players().get(KERRIGAN).armedLeadershipCards());
    }

    @Test
    void armedLeadershipCardsExpiredRemovesOnlyTheListedCards() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN).withArmedLeadershipCards(
                        HashTreePMap.<LeadershipCardId, ArmedLeadershipEffect>empty()
                                .plus(SUBTLE_INFLUENCE, PLANNING).plus(DEATHBLOW, ACTION)))
                .build();

        GameState next = Applier.apply(state, new Event.ArmedLeadershipCardsExpired(
                HashTreePMap.singleton(KERRIGAN, HashTreePSet.singleton(SUBTLE_INFLUENCE))));

        assertEquals(HashTreePMap.singleton(DEATHBLOW, ACTION), next.players().get(KERRIGAN).armedLeadershipCards());
    }

    @Test
    void orderExecutedAsSpecialByLeadershipCardFlagsTheOpenExecutionFrame() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, true, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();

        GameState next = Applier.apply(
                state, new Event.OrderExecutedAsSpecialByLeadershipCard(order, DEATHBLOW, OrderType.MOBILIZE));

        Frame.ExecutionFrame frame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertTrue(frame.starTreatedAsSpecial());
        assertEquals(Optional.of(order), frame.revealed());
    }

    @Test
    void leadershipBuildOrderFinishedPopsItsBuildFrameOffTheRegroupingFrame() {
        OrderId order = LeadershipChoiceQuery.leadershipBuildOrder(OVERMIND);
        GameState state = new GameStateBuilder()
                .firstPlayer(OVERMIND)
                .turnOrder(OVERMIND)
                .player(PlaytestFixtures.minimalPlayer(OVERMIND, Faction.OVERMIND))
                .stack(
                        new Frame.BuildFrame(BuildStep.UPGRADES, order, ABADDON, 0, false, false, false, false,
                                HashTreePSet.empty()),
                        new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS))
                .build();

        GameState next = Applier.apply(state, new Event.LeadershipBuildOrderFinished(order));

        assertEquals(1, next.flow().stack().size());
        assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(0));
    }
}
