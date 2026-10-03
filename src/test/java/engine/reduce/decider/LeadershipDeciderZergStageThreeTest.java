package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Side;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.SpecialOrderQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.ArmedLeadershipEffect;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * (BW11, docs/plans/bw11-zerg-stage-three-leadership-plan.md) the four Zerg Stage III Leadership
 * cards — The Swarm Flies and Teeming Spawn (Overmind), Subtle Influence and Deathblow (Kerrigan) —
 * each one-time per {@code RuleId.LEAD_BW_050}: resolved at reveal, or armed for the next Planning
 * or Action Phase and expired when that phase ends.
 */
class LeadershipDeciderZergStageThreeTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId OVERMIND = new PlayerId("overmind");
    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");

    private static final LeadershipCardId THE_SWARM_FLIES = new LeadershipCardId(Faction.OVERMIND, Stage.III, 0);
    private static final LeadershipCardId TEEMING_SPAWN = new LeadershipCardId(Faction.OVERMIND, Stage.III, 1);
    private static final LeadershipCardId SUBTLE_INFLUENCE = new LeadershipCardId(Faction.KERRIGAN, Stage.III, 0);
    private static final LeadershipCardId DEATHBLOW = new LeadershipCardId(Faction.KERRIGAN, Stage.III, 1);

    // Abaddon: areaCount 2, unitLimitPerArea [3, 4]. Torus: any second planet.
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId TORUS = new PlanetId("torus");
    private static final RouteId ROUTE_A = new RouteId(0);
    private static final RouteId ROUTE_B = new RouteId(1);

    @Test
    void allFourZergStageThreeCardsAreOffered() {
        for (LeadershipCardId card : List.of(THE_SWARM_FLIES, TEEMING_SPAWN, SUBTLE_INFLUENCE, DEATHBLOW)) {
            assertTrue(LeadershipCardOfferingQuery.isOffered(CATALOG.leadershipCards().get(card)), card.toString());
        }
    }

    // -- The Swarm Flies --

    @Test
    void theSwarmFliesDestroysTheChosenEnemyTransportsOnePerRoute() {
        GameState state = swarmFliesState();
        TransportId onA = new TransportId(KERRIGAN, 0);
        TransportId onB = new TransportId(KERRIGAN, 1);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(
                OVERMIND, THE_SWARM_FLIES, Optional.of(new LeadershipCardResolution.DestroysTransports(
                        HashTreePSet.from(List.of(onA, onB))))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.TransportDestroyed(KERRIGAN, onA)));
        assertTrue(decided.events().contains(new Event.TransportDestroyed(KERRIGAN, onB)));
        GameState next = Applier.applyAll(state, decided.events());
        assertFalse(next.transports().containsKey(onA));
        assertFalse(next.transports().containsKey(onB));
        assertTrue(next.transports().containsKey(new TransportId(KERRIGAN, 2)));
        assertTrue(next.transports().containsKey(new TransportId(OVERMIND, 0)));
    }

    /** (Return To Aiur, {@code RuleId.LEAD_BW_050}) a protected player's transports survive The Swarm Flies. */
    @Test
    void theSwarmFliesSparesTransportsUnderReturnToAiursProtection() {
        GameState state = Applier.apply(swarmFliesState(), new Event.TransportImmunityGranted(
                KERRIGAN, new LeadershipCardId(Faction.TASSADAR, Stage.III, 0), 1));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(
                OVERMIND, THE_SWARM_FLIES, Optional.of(new LeadershipCardResolution.DestroysTransports(
                        HashTreePSet.singleton(new TransportId(KERRIGAN, 0))))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().noneMatch(Event.TransportDestroyed.class::isInstance));
    }

    @Test
    void theSwarmFliesRefusesTwoTransportsOnTheSameRoute() {
        DecideOutcome outcome = Decider.decide(swarmFliesState(), CATALOG, new Command.ChooseLeadershipCard(
                OVERMIND, THE_SWARM_FLIES, Optional.of(new LeadershipCardResolution.DestroysTransports(
                        HashTreePSet.from(List.of(new TransportId(KERRIGAN, 0), new TransportId(KERRIGAN, 2)))))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalLeadershipCardResolution(THE_SWARM_FLIES, RuleId.LEAD_BW_020),
                refused.rejection());
    }

    @Test
    void theSwarmFliesRefusesItsOwnersTransport() {
        DecideOutcome outcome = Decider.decide(swarmFliesState(), CATALOG, new Command.ChooseLeadershipCard(
                OVERMIND, THE_SWARM_FLIES, Optional.of(new LeadershipCardResolution.DestroysTransports(
                        HashTreePSet.singleton(new TransportId(OVERMIND, 0))))));

        assertInstanceOf(DecideOutcome.Refused.class, outcome);
    }

    @Test
    void theSwarmFliesWithNoTargetsDestroysNothing() {
        GameState state = swarmFliesState();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(OVERMIND, THE_SWARM_FLIES));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertFalse(decided.events().stream().anyMatch(e -> e instanceof Event.TransportDestroyed));
    }

    // -- Teeming Spawn --

    @Test
    void teemingSpawnOpensATokenlessBuildOrderAboveTheRegroupingFrame() {
        GameState state = teemingSpawnState();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(
                OVERMIND, TEEMING_SPAWN, Optional.of(new LeadershipCardResolution.ChoosesPlanet(ABADDON))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        OrderId order = LeadershipChoiceQuery.leadershipBuildOrder(OVERMIND);
        assertEquals(new Event.BuildingStarted(order, ABADDON, BuildStep.UNITS),
                decided.events().get(decided.events().size() - 1));
        GameState next = Applier.applyAll(state, decided.events());
        Frame.BuildFrame frame = assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        assertEquals(order, frame.order());
        assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(1));
    }

    @Test
    void teemingSpawnRefusesAMissingPlanetChoice() {
        DecideOutcome outcome =
                Decider.decide(teemingSpawnState(), CATALOG, new Command.ChooseLeadershipCard(OVERMIND, TEEMING_SPAWN));

        assertInstanceOf(DecideOutcome.Refused.class, outcome);
    }

    /**
     * The token-less order's last {@code PassBuildStep} retrieves every worker into the pool and
     * hands control back to the Regrouping cascade, which — in this single-seat fixture —
     * continues straight into the next Planning Phase, hence the "contains" assertions.
     */
    @Test
    void teemingSpawnsLastPassRetrievesEveryWorkerAndResumesRegrouping() {
        GameState state = Applier.applyAll(teemingSpawnState(), ((DecideOutcome.Decided) Decider.decide(
                teemingSpawnState(), CATALOG, new Command.ChooseLeadershipCard(OVERMIND, TEEMING_SPAWN,
                        Optional.of(new LeadershipCardResolution.ChoosesPlanet(ABADDON))))).events());
        OrderId order = LeadershipChoiceQuery.leadershipBuildOrder(OVERMIND);

        DecideOutcome.Decided toUpgrades = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.PassBuildStep(OVERMIND, order)));
        assertEquals(List.of(new Event.BuildStepAdvanced(order, BuildStep.UPGRADES)), toUpgrades.events());
        state = Applier.applyAll(state, toUpgrades.events());

        DecideOutcome.Decided finished = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.PassBuildStep(OVERMIND, order)));
        assertEquals(new Event.LeadershipBuildOrderFinished(order), finished.events().get(0));
        assertEquals(new Event.WorkersRetrieved(OVERMIND), finished.events().get(1));
        GameState next = Applier.applyAll(state, finished.events());
        assertEquals(new WorkerPool(3, 0, HashTreePMap.empty()), next.players().get(OVERMIND).workerPool());
        assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(0));
    }

    @Test
    void anotherPlayerCannotActOnTeemingSpawnsBuildOrder() {
        GameState state = Applier.applyAll(teemingSpawnState(), ((DecideOutcome.Decided) Decider.decide(
                teemingSpawnState(), CATALOG, new Command.ChooseLeadershipCard(OVERMIND, TEEMING_SPAWN,
                        Optional.of(new LeadershipCardResolution.ChoosesPlanet(ABADDON))))).events());

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.PassBuildStep(RAYNOR, LeadershipChoiceQuery.leadershipBuildOrder(OVERMIND)));

        assertInstanceOf(DecideOutcome.Refused.class, outcome);
    }

    @Test
    void teemingSpawnOnAPlanetWithNothingToBuildRetrievesTheWorkersAtOnce() {
        GameState state = teemingSpawnState();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(
                OVERMIND, TEEMING_SPAWN, Optional.of(new LeadershipCardResolution.ChoosesPlanet(TORUS))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.WorkersRetrieved(OVERMIND)));
        assertFalse(decided.events().stream().anyMatch(e -> e instanceof Event.BuildingStarted));
    }

    // -- Subtle Influence --

    @Test
    void subtleInfluenceArmsTheChosenPlanetForTheNextPlanningPhase() {
        GameState state = subtleInfluenceChoiceState();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(
                KERRIGAN, SUBTLE_INFLUENCE, Optional.of(new LeadershipCardResolution.ChoosesPlanet(ABADDON))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        ArmedLeadershipEffect armed = new ArmedLeadershipEffect(
                ArmedLeadershipEffect.Window.NEXT_PLANNING_PHASE, HashTreePSet.singleton(ABADDON));
        assertTrue(decided.events().contains(new Event.LeadershipCardArmed(KERRIGAN, SUBTLE_INFLUENCE, armed)));
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(armed, next.players().get(KERRIGAN).armedLeadershipCards().get(SUBTLE_INFLUENCE));
    }

    @Test
    void subtleInfluenceRefusesAPlanetWithoutAUnitMajority() {
        DecideOutcome outcome = Decider.decide(subtleInfluenceChoiceState(), CATALOG, new Command.ChooseLeadershipCard(
                KERRIGAN, SUBTLE_INFLUENCE, Optional.of(new LeadershipCardResolution.ChoosesPlanet(TORUS))));

        assertInstanceOf(DecideOutcome.Refused.class, outcome);
    }

    @Test
    void subtleInfluenceCapsAnOpponentAtOneOrderOnThePlanet() {
        GameState state = cappedPlanningState(new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceOrder(RAYNOR, OrderType.BUILD, ABADDON, false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OpponentOrderCapReached(ABADDON, 1, RuleId.LEAD_BW_050), refused.rejection());
    }

    @Test
    void subtleInfluenceStillLetsAnOpponentPlaceHisFirstOrderThere() {
        GameState state = cappedPlanningState(null);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceOrder(RAYNOR, OrderType.BUILD, ABADDON, false));

        assertInstanceOf(DecideOutcome.Decided.class, outcome);
    }

    @Test
    void subtleInfluenceNeverCapsItsOwnHolder() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(armed(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), SUBTLE_INFLUENCE,
                        ArmedLeadershipEffect.Window.NEXT_PLANNING_PHASE, ABADDON))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .order(new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0), ABADDON)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceOrder(KERRIGAN, OrderType.BUILD, ABADDON, false));

        assertInstanceOf(DecideOutcome.Decided.class, outcome);
    }

    @Test
    void subtleInfluenceExpiresWhenThePlanningPhaseEnds() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(armed(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), SUBTLE_INFLUENCE,
                        ArmedLeadershipEffect.Window.NEXT_PLANNING_PHASE, ABADDON))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .unit(new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0), ABADDON, 1)
                .stack(new Frame.PlanningFrame(TreePVector.singleton(RAYNOR)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceOrder(RAYNOR, OrderType.BUILD, ABADDON, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.ExecutionPhaseBegan(KERRIGAN)));
        assertTrue(decided.events().contains(new Event.ArmedLeadershipCardsExpired(
                HashTreePMap.singleton(KERRIGAN, HashTreePSet.singleton(SUBTLE_INFLUENCE)))));
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.players().get(KERRIGAN).armedLeadershipCards().isEmpty());
    }

    // -- Deathblow --

    @Test
    void deathblowArmsForTheNextActionPhase() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .stack(stageThreeRoster(KERRIGAN))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(KERRIGAN, DEATHBLOW));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.LeadershipCardArmed(KERRIGAN, DEATHBLOW,
                new ArmedLeadershipEffect(ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE, HashTreePSet.empty()))));
    }

    @Test
    void deathblowExecutesAnyRevealedOrderAsASpecialMobilizeOrder() {
        OrderId research = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = deathblowExecutionState(research, true);

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ExecuteOrder(KERRIGAN, research, Optional.of(OrderType.MOBILIZE), true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(
                new Event.OrderExecutedAsSpecialByLeadershipCard(research, DEATHBLOW, OrderType.MOBILIZE),
                new Event.MobilizationStarted(research, ABADDON)), decided.events());
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(SpecialOrderQuery.executesAsSpecial(next, CATALOG, research, ABADDON));
    }

    @Test
    void deathblowsGoldTokenSkipsThePoolGateAndGoesBackToUnused() {
        OrderId goldResearch = new OrderId(KERRIGAN, OrderType.RESEARCH, true, 0);
        GameState state = deathblowExecutionState(goldResearch, true);

        assertInstanceOf(DecideOutcome.Refused.class,
                Decider.decide(state, CATALOG, new Command.ExecuteOrder(KERRIGAN, goldResearch)));
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG,
                new Command.ExecuteOrder(KERRIGAN, goldResearch, Optional.of(OrderType.MOBILIZE), true)));
        GameState next = Applier.applyAll(state, decided.events());
        assertFalse(SpecialOrderQuery.returnsToSpecialOrderPool(next, CATALOG, goldResearch, ABADDON));
    }

    @Test
    void anOrderCannotBeRetypedWithoutAnArmedDeathblow() {
        OrderId research = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = deathblowExecutionState(research, false);

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ExecuteOrder(KERRIGAN, research, Optional.of(OrderType.MOBILIZE), true));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.OrderTypeOverrideNotGranted(research, RuleId.LEAD_BW_050), refused.rejection());
    }

    @Test
    void deathblowNeverRetypesWithoutTreatingTheOrderAsSpecial() {
        OrderId research = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = deathblowExecutionState(research, true);

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ExecuteOrder(KERRIGAN, research, Optional.of(OrderType.MOBILIZE), false));

        assertInstanceOf(DecideOutcome.Refused.class, outcome);
    }

    @Test
    void deathblowExpiresWhenTheActionPhaseEnds() {
        // A Build order with nothing of Kerrigan's on Torus returns at once (BLD-BG-070); as the
        // last order anywhere, its return opens the Regrouping Phase in the same command.
        OrderId build = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(armed(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), DEATHBLOW,
                        ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE, null))
                .planet(TORUS, 2)
                .order(build, TORUS)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(build)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ExecuteOrder(KERRIGAN, build));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().anyMatch(e -> e instanceof Event.RegroupingPhaseBegan));
        assertTrue(decided.events().contains(new Event.ArmedLeadershipCardsExpired(
                HashTreePMap.singleton(KERRIGAN, HashTreePSet.singleton(DEATHBLOW)))));
    }

    // -- fixtures --

    private static Frame.RegroupingFrame stageThreeRoster(PlayerId... awaiting) {
        return new Frame.RegroupingFrame(
                RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                Optional.of(new PendingLeadershipChoice(Stage.III, HashTreePSet.from(List.of(awaiting)))));
    }

    /** Kerrigan's transports 0 and 2 share route A, 1 sits on route B; the Overmind's own transport sits on B. */
    private static GameState swarmFliesState() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND)
                .turnOrder(OVERMIND, KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(OVERMIND, Faction.OVERMIND))
                .player(withChosenStageThree(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN)))
                .planet(ABADDON, 2)
                .planet(TORUS, 2)
                .route(ROUTE_A, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .route(ROUTE_B, new RouteEndpoint(ABADDON, Side.WEST), new RouteEndpoint(TORUS, Side.EAST))
                .transport(new TransportId(KERRIGAN, 0), ROUTE_A)
                .transport(new TransportId(KERRIGAN, 1), ROUTE_B)
                .transport(new TransportId(KERRIGAN, 2), ROUTE_A)
                .transport(new TransportId(OVERMIND, 0), ROUTE_B)
                .stack(stageThreeRoster(OVERMIND))
                .build();
    }

    /** The Overmind has a base on Abaddon and nothing on Torus; 1 available and 2 spent workers. */
    private static GameState teemingSpawnState() {
        Player minimal = PlaytestFixtures.minimalPlayer(OVERMIND, Faction.OVERMIND);
        Player overmind = new Player(
                minimal.id(), minimal.faction(), minimal.conquestPoints(), new WorkerPool(1, 2, HashTreePMap.empty()),
                minimal.buildingLevels(), minimal.moduleCounts(), minimal.combatCardDrawPile(), minimal.hand(),
                minimal.discardPile(), minimal.technologyDeck(), minimal.playAreaTechnologies(), minimal.eliminated(),
                minimal.resourceTokens(), minimal.chosenLeadershipCards(), minimal.leadershipCardsInPlayArea(),
                minimal.specialOrderPool());
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND)
                .turnOrder(OVERMIND)
                .player(overmind)
                .planet(ABADDON, 2)
                .planet(TORUS, 2)
                .base(new BaseId(OVERMIND, 0), ABADDON, 0)
                .stack(stageThreeRoster(OVERMIND))
                .build();
    }

    /** Kerrigan holds 2 of Abaddon's units to Raynor's 1, and 1 of Torus's to Raynor's 1. */
    private static GameState subtleInfluenceChoiceState() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(withChosenStageThree(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR)))
                .planet(ABADDON, 2)
                .planet(TORUS, 2)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), ABADDON, 0)
                .unit(new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0), ABADDON, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), TORUS, 0)
                .unit(new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 1), TORUS, 1)
                .stack(stageThreeRoster(KERRIGAN))
                .build();
    }

    /** Raynor to place on Abaddon under Kerrigan's armed Subtle Influence, optionally already holding one order there. */
    private static GameState cappedPlanningState(OrderId existing) {
        GameStateBuilder builder = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, KERRIGAN)
                .player(armed(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), SUBTLE_INFLUENCE,
                        ArmedLeadershipEffect.Window.NEXT_PLANNING_PHASE, ABADDON))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .unit(new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0), ABADDON, 1)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(RAYNOR, KERRIGAN, RAYNOR, KERRIGAN))));
        if (existing != null) {
            builder.order(existing, ABADDON);
        }
        return builder.build();
    }

    /** Kerrigan's {@code revealed} order on Abaddon, with Deathblow armed or not; no R&D module, so no pool room. */
    private static GameState deathblowExecutionState(OrderId revealed, boolean deathblowArmed) {
        Player kerrigan = PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN);
        if (deathblowArmed) {
            kerrigan = armed(kerrigan, DEATHBLOW, ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE, null);
        }
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(kerrigan)
                .planet(ABADDON, 2)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .order(revealed, ABADDON)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(revealed)))
                .build();
    }

    private static Player armed(Player player, LeadershipCardId card, ArmedLeadershipEffect.Window window, PlanetId planet) {
        return player.withArmedLeadershipCards(player.armedLeadershipCards().plus(card, new ArmedLeadershipEffect(
                window, planet == null ? HashTreePSet.empty() : HashTreePSet.singleton(planet))));
    }

    /** A seat that already resolved its Stage III card — off the roster, so the fixture's one chooser closes it. */
    private static Player withChosenStageThree(Player player) {
        LeadershipCardId card = new LeadershipCardId(player.faction(), Stage.III, 0);
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.empty(), HashTreePMap.empty());
    }
}
