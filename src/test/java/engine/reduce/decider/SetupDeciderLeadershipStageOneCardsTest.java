package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.PlanetDefId;
import engine.catalog.Side;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.SetupStep;
import engine.state.TransportId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * BW3.9's three Setup-flow Stage I cards (docs/brood-war-plan.md §6): Forward Planning ({@code
 * LeadershipCardEffect.GrantsSecondStartingBaseOnePerPlanet}), Glimpse Of The Future ({@code
 * ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute}), and Emperor Arcturus I
 * ({@code SelectsOwnStartingPlanetsAndMayReassignFirstPlayer}, F15).
 */
class SetupDeciderLeadershipStageOneCardsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId PLAYER_1 = new PlayerId("player1");
    private static final PlayerId PLAYER_2 = new PlayerId("player2");

    // Abaddon: areaCount 2, connectorSides {EAST, WEST}.
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    // Torus: areaCount 4, connectorSides {NORTH, EAST, SOUTH, WEST}.
    private static final PlanetId TORUS = new PlanetId("torus");
    // Antiga Prime: areaCount 3, connectorSides {NORTH, SOUTH, WEST}.
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");

    private static Player withChosenCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card), HashTreePMap.empty());
    }

    // -- Forward Planning: GrantsSecondStartingBaseOnePerPlanet --

    @Test
    void forwardPlanningHolderGetsABaseDecisionEvenThoughHeAlreadyHasABase() {
        LeadershipCardId forwardPlanning = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_2))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(PLAYER_1, Faction.KERRIGAN), forwardPlanning))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .planetInHand(ANTIGA_PRIME, 3, PLAYER_1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlacePlanet(PLAYER_1, ANTIGA_PRIME,
                Optional.of(new Command.PlacePlanet.Attachment(ABADDON, Side.EAST, Side.WEST))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(
                decided.events().stream().anyMatch(event -> event instanceof Event.BaseDecisionPending),
                "Forward Planning's own holder is offered a base decision on every planet he places");
    }

    @Test
    void forwardPlanningHolderCannotDeclineHisBaseDecisionEvenInRoundOne() {
        LeadershipCardId forwardPlanning = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(PLAYER_1, Faction.KERRIGAN), forwardPlanning))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .build();
        GameState pending = Applier.apply(state, new Event.BaseDecisionPending(PLAYER_1, ABADDON));

        DecideOutcome outcome = Decider.decide(pending, CATALOG, new Command.DeclineBasePlacement(PLAYER_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.ForwardPlanningBaseIsMandatory(RuleId.GAL_BG_080), refused.rejection());
    }

    // -- Glimpse Of The Future: ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute --

    @Test
    void glimpseOfTheFutureHolderMayPlaceAnotherPlayersZAxisRouteOnHisBehalf() {
        LeadershipCardId glimpse = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 1);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_Z_AXIS_ROUTES, Optional.empty(), TreePVector.from(List.of(PLAYER_1, PLAYER_2))))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_1, Faction.RAYNOR))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(PLAYER_2, Faction.KERRIGAN), glimpse))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceZAxisRoute(
                PLAYER_2, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.ZAxisRouteCreated created = assertInstanceOf(Event.ZAxisRouteCreated.class, decided.events().get(0));
        assertEquals(PLAYER_1, created.player(), "the route still belongs to whoever's turn it nominally was");
    }

    @Test
    void glimpseOfTheFutureHolderReceivesOneTransportPerConnectedRoute() {
        LeadershipCardId glimpse = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 1);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(PLAYER_1, Faction.KERRIGAN), glimpse))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .planet(ANTIGA_PRIME, 3)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .route(new RouteId(1), new RouteEndpoint(ABADDON, Side.WEST), new RouteEndpoint(ANTIGA_PRIME, Side.NORTH))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0, 0, 1, 1), new RouteId(0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.StartingForcesPlaced placed =
                assertInstanceOf(Event.StartingForcesPlaced.class, decided.events().get(0));
        assertEquals(2, placed.transports().size());
        assertEquals(
                java.util.Set.of(new RouteId(0), new RouteId(1)), new java.util.HashSet<>(placed.transports().values()));
        assertEquals(
                java.util.Set.of(new TransportId(PLAYER_1, 0), new TransportId(PLAYER_1, 1)), placed.transports().keySet());
    }

    // -- Emperor Arcturus I: SelectsOwnStartingPlanetsAndMayReassignFirstPlayer (F15) --

    private static GameState arcturusChoiceOpen() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(
                        SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, Optional.empty(), TreePVector.empty(),
                        Optional.of(new engine.state.PendingLeadershipChoice(
                                Stage.I, HashTreePSet.from(List.of(PLAYER_1, PLAYER_2))))))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_1, Faction.MENGSK))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_2, Faction.KERRIGAN))
                .build();
    }

    @Test
    void aValidResolutionIsAcceptedAndStoredOnTheOpenRoster() {
        LeadershipCardId arcturusCard = new LeadershipCardId(Faction.MENGSK, Stage.I, 0);
        GameState state = arcturusChoiceOpen();
        LeadershipCardResolution resolution = new LeadershipCardResolution.SelectsStartingPlanetsAndReassignsFirstPlayer(
                Optional.of(TreePVector.from(List.of(new PlanetDefId("abaddon"), new PlanetDefId("torus")))),
                Optional.of(PLAYER_2));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseLeadershipCard(PLAYER_1, arcturusCard, Optional.of(resolution)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.LeadershipCardCommitted committed =
                assertInstanceOf(Event.LeadershipCardCommitted.class, decided.events().get(0));
        assertEquals(Optional.of(resolution), committed.resolution());
    }

    @Test
    void aResolutionNamingTheWrongNumberOfPlanetsIsRefused() {
        LeadershipCardId arcturusCard = new LeadershipCardId(Faction.MENGSK, Stage.I, 0);
        GameState state = arcturusChoiceOpen();
        LeadershipCardResolution resolution = new LeadershipCardResolution.SelectsStartingPlanetsAndReassignsFirstPlayer(
                Optional.of(TreePVector.from(List.of(new PlanetDefId("abaddon")))), Optional.empty());

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseLeadershipCard(PLAYER_1, arcturusCard, Optional.of(resolution)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(arcturusCard, RuleId.LEAD_BW_020),
                refused.rejection());
    }

    @Test
    void aResolutionNamingAnUnseatedFirstPlayerIsRefused() {
        LeadershipCardId arcturusCard = new LeadershipCardId(Faction.MENGSK, Stage.I, 0);
        GameState state = arcturusChoiceOpen();
        LeadershipCardResolution resolution = new LeadershipCardResolution.SelectsStartingPlanetsAndReassignsFirstPlayer(
                Optional.empty(), Optional.of(new PlayerId("nobody")));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseLeadershipCard(PLAYER_1, arcturusCard, Optional.of(resolution)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(arcturusCard, RuleId.LEAD_BW_020),
                refused.rejection());
    }

    @Test
    void aResolutionOnACardThatDoesNotNeedOneIsRefused() {
        LeadershipCardId kerriganSv = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 2);
        GameState state = arcturusChoiceOpen();
        LeadershipCardResolution resolution = new LeadershipCardResolution.SelectsStartingPlanetsAndReassignsFirstPlayer(
                Optional.empty(), Optional.of(PLAYER_1));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseLeadershipCard(PLAYER_2, kerriganSv, Optional.of(resolution)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(kerriganSv, RuleId.LEAD_BW_020),
                refused.rejection());
    }

    /**
     * The last committer's own command closes the roster: Mengsk's own Emperor Arcturus I
     * resolution fires within the same reveal, emitting {@code Event.PlanetsDrawn} (his own two
     * hand-picked planets, reusing that event verbatim) and {@code Event.FirstPlayerReassigned}.
     */
    @Test
    void resolvingEmperorArcturusIEmitsPlanetsDrawnAndFirstPlayerReassigned() {
        LeadershipCardId arcturusCard = new LeadershipCardId(Faction.MENGSK, Stage.I, 0);
        LeadershipCardId kerriganSv = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 2);
        GameState state = arcturusChoiceOpen();
        LeadershipCardResolution resolution = new LeadershipCardResolution.SelectsStartingPlanetsAndReassignsFirstPlayer(
                Optional.of(TreePVector.from(List.of(new PlanetDefId("abaddon"), new PlanetDefId("torus")))),
                Optional.of(PLAYER_2));
        GameState afterMengsk = Applier.applyAll(state, decidedEvents(
                state, new Command.ChooseLeadershipCard(PLAYER_1, arcturusCard, Optional.of(resolution))));

        DecideOutcome outcome = Decider.decide(
                afterMengsk, CATALOG, new Command.ChooseLeadershipCard(PLAYER_2, kerriganSv));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.PlanetsDrawn drawn = decided.events().stream()
                .filter(e -> e instanceof Event.PlanetsDrawn)
                .map(e -> (Event.PlanetsDrawn) e)
                .findFirst()
                .orElseThrow();
        assertEquals(
                List.of(new PlanetDefId("abaddon"), new PlanetDefId("torus")), drawn.hands().get(PLAYER_1));
        assertTrue(decided.events().contains(new Event.FirstPlayerReassigned(PLAYER_2)));
    }

    /**
     * Once Mengsk's own two planets are already in hand (folded eagerly during Leadership-card
     * resolution), {@code SetupDecider.drawPlanets} skips him and excludes both from its own
     * shuffle pool when dealing to everyone else.
     */
    @Test
    void drawPlanetsSkipsThePlayerWhoAlreadyReceivedPlanetsAndExcludesThemFromThePool() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.DRAW_PLANETS))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_1, Faction.MENGSK))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_2, Faction.KERRIGAN))
                .planetInHand(ABADDON, 2, PLAYER_1)
                .planetInHand(TORUS, 4, PLAYER_1)
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.PlanetsDrawn drawn = events.stream()
                .filter(e -> e instanceof Event.PlanetsDrawn)
                .map(e -> (Event.PlanetsDrawn) e)
                .findFirst()
                .orElseThrow();
        assertFalse(drawn.hands().containsKey(PLAYER_1), "already dealt directly by his own card");
        assertTrue(drawn.hands().containsKey(PLAYER_2));
        assertFalse(drawn.hands().get(PLAYER_2).contains(new PlanetDefId("abaddon")));
        assertFalse(drawn.hands().get(PLAYER_2).contains(new PlanetDefId("torus")));
    }

    private static List<Event> decidedEvents(GameState state, Command command) {
        return ((DecideOutcome.Decided) Decider.decide(state, CATALOG, command)).events();
    }
}
