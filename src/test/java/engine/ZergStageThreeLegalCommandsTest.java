package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Side;
import engine.catalog.Stage;
import engine.command.Command;
import engine.query.LeadershipChoiceQuery;
import engine.state.ArmedLeadershipEffect;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;

/**
 * (BW11, {@code LEAD-BW-050}) {@code legalCommands} surfaces the Zerg Stage III cards'
 * extra command shapes: commit-time target resolutions for The Swarm Flies/Subtle Influence/
 * Teeming Spawn, Deathblow's "as a special Mobilize order" execution, and the {@code
 * PassBuildStep} for Teeming Spawn's token-less Build order. {@code
 * LeadershipDeciderZergStageThreeTest} proves the decider side.
 */
class ZergStageThreeLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private final Engine engine = new EngineImpl(CATALOG);

    private static final PlayerId OVERMIND = new PlayerId("overmind");
    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId TORUS = new PlanetId("torus");
    private static final LeadershipCardId THE_SWARM_FLIES = new LeadershipCardId(Faction.OVERMIND, Stage.III, 0);
    private static final LeadershipCardId TEEMING_SPAWN = new LeadershipCardId(Faction.OVERMIND, Stage.III, 1);
    private static final LeadershipCardId DEATHBLOW = new LeadershipCardId(Faction.KERRIGAN, Stage.III, 1);

    @Test
    void overmindsStageThreeRosterOffersTargetResolutions() {
        RouteId route = new RouteId(0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND)
                .turnOrder(OVERMIND, KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(OVERMIND, Faction.OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(ABADDON, 2)
                .planet(TORUS, 2)
                .route(route, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .transport(new TransportId(KERRIGAN, 0), route)
                .transport(new TransportId(KERRIGAN, 1), route)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.III, HashTreePSet.singleton(OVERMIND)))))
                .build();

        List<Command> offered = engine.legalCommands(state, OVERMIND);

        assertTrue(offered.contains(new Command.ChooseLeadershipCard(OVERMIND, THE_SWARM_FLIES)), offered.toString());
        assertTrue(offered.contains(new Command.ChooseLeadershipCard(OVERMIND, THE_SWARM_FLIES, Optional.of(
                new LeadershipCardResolution.DestroysTransports(HashTreePSet.singleton(new TransportId(KERRIGAN, 0)))))));
        for (PlanetId planet : List.of(ABADDON, TORUS)) {
            assertTrue(offered.contains(new Command.ChooseLeadershipCard(OVERMIND, TEEMING_SPAWN,
                    Optional.of(new LeadershipCardResolution.ChoosesPlanet(planet)))));
        }
        assertFalse(offered.contains(new Command.ChooseLeadershipCard(OVERMIND, TEEMING_SPAWN)),
                "Teeming Spawn always needs a planet");
    }

    @Test
    void deathblowAddsTheSpecialMobilizeExecutionForEachRevealedOrder() {
        OrderId research = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, OVERMIND)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN).withArmedLeadershipCards(
                        HashTreePMap.singleton(DEATHBLOW, new ArmedLeadershipEffect(
                                ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE, HashTreePSet.empty()))))
                .player(PlaytestFixtures.minimalPlayer(OVERMIND, Faction.OVERMIND))
                .planet(ABADDON, 2)
                .base(new BaseId(KERRIGAN, 0), ABADDON, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .order(research, ABADDON)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(research)))
                .eventDeck(new EventCardId(10))
                .build();

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        assertTrue(offered.contains(new Command.ExecuteOrder(KERRIGAN, research)), offered.toString());
        assertTrue(offered.contains(
                new Command.ExecuteOrder(KERRIGAN, research, Optional.of(OrderType.MOBILIZE), true)));
        assertEquals(2, offered.stream().filter(c -> c instanceof Command.ExecuteOrder).count());
    }

    @Test
    void teemingSpawnsTokenlessBuildOrderOffersItsPassBuildStep() {
        OrderId order = LeadershipChoiceQuery.leadershipBuildOrder(OVERMIND);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND)
                .turnOrder(OVERMIND)
                .player(PlaytestFixtures.minimalPlayer(OVERMIND, Faction.OVERMIND))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND, 0), ABADDON, 0)
                .stack(
                        new Frame.BuildFrame(BuildStep.UPGRADES, order, ABADDON, 0, false, false, false, false,
                                HashTreePSet.empty()),
                        new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS))
                .build();

        List<Command> offered = engine.legalCommands(state, OVERMIND);

        assertTrue(offered.contains(new Command.PassBuildStep(OVERMIND, order)), offered.toString());
    }
}
