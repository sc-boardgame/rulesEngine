package engine.reduce.decider;

import static engine.UnitLossFixtures.otherEffect;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Side;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipCardOfferingQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.UnitId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * (BW11) The four Protoss Stage III Leadership cards — Aldaris's The Will Of The Conclave and
 * Destiny, Tassadar's Return To Aiur and Ultimate Sacrifice. Each is a one-time ability ({@code
 * RuleId.LEAD_BW_010}) that takes effect the instant it is revealed ({@code RuleId.LEAD_BW_050});
 * see {@code docs/plans/bw11-protoss-stage-three-leadership-plan.md} for the interpretations.
 */
class LeadershipDeciderProtossStageThreeTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ALDARIS = new PlayerId("aldaris");
    private static final PlayerId TASSADAR = new PlayerId("tassadar");
    private static final PlayerId RAYNOR = new PlayerId("raynor");

    private static final LeadershipCardId WILL_OF_THE_CONCLAVE = new LeadershipCardId(Faction.ALDARIS, Stage.III, 0);
    private static final LeadershipCardId DESTINY = new LeadershipCardId(Faction.ALDARIS, Stage.III, 1);
    private static final LeadershipCardId RETURN_TO_AIUR = new LeadershipCardId(Faction.TASSADAR, Stage.III, 0);
    private static final LeadershipCardId ULTIMATE_SACRIFICE = new LeadershipCardId(Faction.TASSADAR, Stage.III, 1);
    private static final LeadershipCardId JIM_RAYNOR = new LeadershipCardId(Faction.RAYNOR, Stage.II, 0);

    private static final PlanetId PRIDEWATER = GameStateFixtures.PRIDEWATER;
    private static final PlanetId TARSONIS = GameStateFixtures.TARSONIS;
    // Abaddon: areaCount 2, unitLimitPerArea [3, 4].
    private static final PlanetId ABADDON = new PlanetId("abaddon");

    private static final int PROTOSS_TRANSPORT_LIMIT =
            CATALOG.transports().get(Faction.TASSADAR.race()).componentCount();

    @Test
    void allFourProtossStageThreeCardsAreOffered() {
        for (LeadershipCardId card : List.of(WILL_OF_THE_CONCLAVE, DESTINY, RETURN_TO_AIUR, ULTIMATE_SACRIFICE)) {
            assertTrue(LeadershipCardOfferingQuery.isOffered(CATALOG.leadershipCards().get(card)), card.toString());
        }
    }

    // -- Destiny: this Regrouping Phase's victory checks are skipped --

    @Test
    void destinySkipsBothVictoryChecksOfThisRegroupingPhase() {
        GameState state = victoryCheckFixture();

        DecideOutcome.Decided decided = decided(state, new Command.ChooseLeadershipCard(ALDARIS, DESTINY));

        assertTrue(decided.events().contains(new Event.VictoryChecksSkippedByLeadershipCard(ALDARIS, DESTINY)));
        assertTrue(decided.events().stream().noneMatch(Event.GameEnded.class::isInstance));
        assertTrue(decided.events().stream().anyMatch(Event.PlanningPhaseBegan.class::isInstance));
    }

    /** The control case: the same board ends the game when Aldaris reveals a different card. */
    @Test
    void withoutDestinyTheSameBoardEndsTheGame() {
        GameState state = victoryCheckFixture();

        DecideOutcome.Decided decided = decided(state, new Command.ChooseLeadershipCard(ALDARIS, WILL_OF_THE_CONCLAVE));

        assertTrue(decided.events().stream().anyMatch(Event.GameEnded.class::isInstance));
        assertTrue(decided.events().stream().noneMatch(Event.VictoryChecksSkippedByLeadershipCard.class::isInstance));
    }

    /** Raynor already holds 25 conquest points — past any Normal Victory threshold. */
    private static GameState victoryCheckFixture() {
        Player raynor = PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR);
        raynor = new Player(
                raynor.id(), raynor.faction(), 25, raynor.workerPool(), raynor.buildingLevels(),
                raynor.moduleCounts(), raynor.combatCardDrawPile(), raynor.hand(), raynor.discardPile(),
                raynor.technologyDeck(), raynor.playAreaTechnologies(), raynor.eliminated(),
                raynor.resourceTokens(), raynor.chosenLeadershipCards(), raynor.leadershipCardsInPlayArea(),
                raynor.specialOrderPool());
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS))
                .player(raynor)
                .planet(ABADDON, 2)
                .base(new BaseId(ALDARIS, 0), ABADDON, 0)
                .base(new BaseId(RAYNOR, 0), ABADDON, 1)
                .stack(stageThreeChoice(ALDARIS))
                .build();
    }

    // -- The Will Of The Conclave: every placement of the next Planning Phase is doubled --

    @Test
    void theWillOfTheConclaveDoublesEachOfItsHoldersPlacementsInTheNextPlanningSchedule() {
        GameState state = willFixture(HashTreePSet.singleton(WILL_OF_THE_CONCLAVE));

        List<Event> events = RegroupingDecider.resolveStepConclusions(state, CATALOG);

        Event.PlanningPhaseBegan began = events.stream()
                .filter(Event.PlanningPhaseBegan.class::isInstance).map(Event.PlanningPhaseBegan.class::cast)
                .findFirst().orElseThrow();
        assertEquals(schedule(
                RAYNOR, ALDARIS, ALDARIS, RAYNOR, ALDARIS, ALDARIS,
                RAYNOR, ALDARIS, ALDARIS, RAYNOR, ALDARIS, ALDARIS), began.pending());
        assertEquals(new Event.DoubleOrderPlacementGranted(ALDARIS, WILL_OF_THE_CONCLAVE), events.get(events.size() - 1));

        GameState next = Applier.applyAll(state, events);
        Frame.PlanningFrame frame = (Frame.PlanningFrame) next.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(ALDARIS), frame.doubleOrderPlacers());
    }

    /** Only a card revealed during <em>this</em> Regrouping Phase doubles the next schedule. */
    @Test
    void aWillOfTheConclaveRevealedInAnEarlierPhaseDoublesNothing() {
        GameState state = willFixture(HashTreePSet.empty());

        List<Event> events = RegroupingDecider.resolveStepConclusions(state, CATALOG);

        Event.PlanningPhaseBegan began = (Event.PlanningPhaseBegan) events.get(events.size() - 1);
        assertEquals(schedule(RAYNOR, ALDARIS, RAYNOR, ALDARIS, RAYNOR, ALDARIS, RAYNOR, ALDARIS), began.pending());
    }

    private static GameState willFixture(org.pcollections.PSet<LeadershipCardId> revealedThisPhase) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS, RAYNOR)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), WILL_OF_THE_CONCLAVE))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS)
                        .withLeadershipCardsRevealedThisPhase(revealedThisPhase))
                .build();
    }

    @Test
    void theSecondPlacementOfADoubledTurnMayBeDeclined() {
        // Aldaris placed the first half of his pair; the head is its optional second half.
        GameState state = planningFixture(schedule(ALDARIS, RAYNOR, ALDARIS, ALDARIS));

        DecideOutcome.Decided decided = decided(state, new Command.DeclineBonusOrderPlacement(ALDARIS));

        assertEquals(List.of(new Event.BonusOrderPlacementDeclined(ALDARIS)), decided.events());
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(schedule(RAYNOR, ALDARIS, ALDARIS), ((Frame.PlanningFrame) next.flow().stack().get(0)).pending());
    }

    @Test
    void decliningTheRoundsLastPlacementBeginsTheExecutionPhase() {
        GameState state = planningFixture(schedule(ALDARIS));

        DecideOutcome.Decided decided = decided(state, new Command.DeclineBonusOrderPlacement(ALDARIS));

        assertEquals(
                List.of(new Event.BonusOrderPlacementDeclined(ALDARIS), new Event.ExecutionPhaseBegan(ALDARIS)),
                decided.events());
    }

    @Test
    void theFirstPlacementOfADoubledTurnCannotBeDeclined() {
        GameState state = planningFixture(schedule(ALDARIS, ALDARIS, RAYNOR));

        assertEquals(
                new Rejection.NoBonusOrderPlacementPending(ALDARIS, RuleId.PLAN_BG_020),
                refused(state, new Command.DeclineBonusOrderPlacement(ALDARIS)));
    }

    @Test
    void aPlayerWithoutTheWillOfTheConclaveCannotDecline() {
        GameState state = planningFixture(schedule(RAYNOR, ALDARIS, ALDARIS));

        assertEquals(
                new Rejection.NoBonusOrderPlacementPending(RAYNOR, RuleId.PLAN_BG_020),
                refused(state, new Command.DeclineBonusOrderPlacement(RAYNOR)));
    }

    @Test
    void declineIsOfferedOnlyOnTheBonusPlacement() {
        Engine engine = new EngineImpl(CATALOG);

        assertTrue(engine.legalCommands(planningFixture(schedule(ALDARIS, RAYNOR, ALDARIS, ALDARIS)), ALDARIS)
                .contains(new Command.DeclineBonusOrderPlacement(ALDARIS)));
        assertFalse(engine.legalCommands(planningFixture(schedule(ALDARIS, ALDARIS, RAYNOR)), ALDARIS)
                .contains(new Command.DeclineBonusOrderPlacement(ALDARIS)));
    }

    private static GameState planningFixture(PVector<PlayerId> pending) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS, RAYNOR)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), WILL_OF_THE_CONCLAVE))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .stack(new Frame.PlanningFrame(pending).withDoubleOrderPlacers(HashTreePSet.singleton(ALDARIS)))
                .build();
    }

    // -- Return To Aiur: up to 8 free transports, then immunity through the next round --

    @Test
    void revealingReturnToAiurGrantsImmunityAndHoldsStepFiveOpenForThePlacement() {
        GameState state = returnToAiurBoard()
                .player(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR))
                .stack(stageThreeChoice(TASSADAR))
                .build();

        DecideOutcome.Decided decided = decided(state, new Command.ChooseLeadershipCard(TASSADAR, RETURN_TO_AIUR));

        assertTrue(decided.events().contains(new Event.TransportImmunityGranted(TASSADAR, RETURN_TO_AIUR, 2)));
        assertTrue(decided.events().contains(new Event.LeadershipCardResolutionPending(TASSADAR, RETURN_TO_AIUR)));
        GameState next = Applier.applyAll(state, decided.events());
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) next.flow().stack().get(0);
        assertEquals(RegroupingStep.CHOOSE_LEADERSHIP_CARDS, frame.step());
        assertEquals(HashTreePSet.singleton(TASSADAR), frame.pendingLeadershipCardResolutions());
        assertEquals(HashTreePSet.singleton(RETURN_TO_AIUR), frame.leadershipCardsRevealedThisPhase());
        assertEquals(HashTreePMap.singleton(TASSADAR, 2), next.transportImmunity());

        // Resolving it releases the cascade into the next round, counting the immunity down once.
        DecideOutcome.Decided resolved = decided(next, new Command.UseReturnToAiur(TASSADAR, Set.of(), Set.of()));
        GameState after = Applier.applyAll(next, resolved.events());
        assertInstanceOf(Frame.PlanningFrame.class, after.flow().stack().get(0));
        assertEquals(HashTreePMap.singleton(TASSADAR, 1), after.transportImmunity());
    }

    @Test
    void returnToAiurPlacesFreeTransportsOnFreeRoutes() {
        GameState state = returnToAiurPending(returnToAiurBoard()
                .transport(new TransportId(TASSADAR, 0), new RouteId(0)));

        DecideOutcome.Decided decided = decided(state, new Command.UseReturnToAiur(TASSADAR, Set.of(), Set.of(new RouteId(1))));

        assertEquals(
                new Event.TransportsPlacedByLeadershipCard(
                        TASSADAR, RETURN_TO_AIUR, Map.of(new TransportId(TASSADAR, 1), new RouteId(1))),
                decided.events().get(0));
        GameState next = Applier.applyAll(state, decided.events().subList(0, 1));
        assertEquals(
                new Transport(new TransportId(TASSADAR, 1), new RouteId(1)),
                next.transports().get(new TransportId(TASSADAR, 1)));
        assertTrue(((Frame.RegroupingFrame) next.flow().stack().get(0)).pendingLeadershipCardResolutions().isEmpty());
    }

    @Test
    void returnToAiurMayFirstDestroyOwnTransportsWhenItCannotPlaceAllEight() {
        GameState state = returnToAiurPending(returnToAiurBoard()
                .transport(new TransportId(TASSADAR, 0), new RouteId(0)));

        DecideOutcome.Decided decided = decided(state, new Command.UseReturnToAiur(
                TASSADAR, Set.of(new TransportId(TASSADAR, 0)), Set.of(new RouteId(0), new RouteId(1))));

        Map<TransportId, RouteId> placed = new LinkedHashMap<>();
        placed.put(new TransportId(TASSADAR, 1), new RouteId(0));
        placed.put(new TransportId(TASSADAR, 2), new RouteId(1));
        assertEquals(
                List.of(new Event.TransportDestroyed(TASSADAR, new TransportId(TASSADAR, 0)),
                        new Event.TransportsPlacedByLeadershipCard(TASSADAR, RETURN_TO_AIUR, placed)),
                decided.events().subList(0, 2));
    }

    @Test
    void returnToAiurRejectsARouteAlreadyHoldingOneOfHisTransports() {
        GameState state = returnToAiurPending(returnToAiurBoard()
                .transport(new TransportId(TASSADAR, 0), new RouteId(0)));

        assertEquals(
                new Rejection.TransportAlreadyOnRoute(new RouteId(0), RuleId.BLD_BG_100),
                refused(state, new Command.UseReturnToAiur(TASSADAR, Set.of(), Set.of(new RouteId(0)))));
    }

    @Test
    void returnToAiurRejectsMoreThanEightRoutes() {
        GameState state = returnToAiurPending(returnToAiurBoard());
        Set<RouteId> nine = Set.copyOf(IntStream.range(0, 9).mapToObj(RouteId::new).toList());

        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(RETURN_TO_AIUR, RuleId.LEAD_BW_050),
                refused(state, new Command.UseReturnToAiur(TASSADAR, Set.of(), nine)));
    }

    @Test
    void returnToAiurRejectsDestroyingSomeoneElsesTransport() {
        GameState state = returnToAiurPending(returnToAiurBoard()
                .transport(new TransportId(RAYNOR, 0), new RouteId(0)));

        assertEquals(
                new Rejection.TransportNotOwnedByPlayer(new TransportId(RAYNOR, 0), RuleId.UNIT_BG_070),
                refused(state, new Command.UseReturnToAiur(
                        TASSADAR, Set.of(new TransportId(RAYNOR, 0)), Set.of(new RouteId(0)))));
    }

    @Test
    void returnToAiurRespectsTheTransportComponentLimit() {
        GameStateBuilder board = returnToAiurBoard();
        for (int i = 2; i <= PROTOSS_TRANSPORT_LIMIT; i++) {
            board.route(new RouteId(i), new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST));
        }
        for (int i = 0; i < PROTOSS_TRANSPORT_LIMIT; i++) {
            board.transport(new TransportId(TASSADAR, i), new RouteId(i));
        }
        GameState state = returnToAiurPending(board);

        assertEquals(
                new Rejection.TransportComponentLimitExceeded(PROTOSS_TRANSPORT_LIMIT, RuleId.UNIT_BG_050),
                refused(state, new Command.UseReturnToAiur(
                        TASSADAR, Set.of(), Set.of(new RouteId(PROTOSS_TRANSPORT_LIMIT)))));
    }

    @Test
    void returnToAiurIsRefusedWhenNothingIsPending() {
        GameState state = returnToAiurBoard()
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR), RETURN_TO_AIUR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS))
                .build();

        assertEquals(
                new Rejection.NoLeadershipCardResolutionPending(TASSADAR, RuleId.LEAD_BW_050),
                refused(state, new Command.UseReturnToAiur(TASSADAR, Set.of(), Set.of())));
    }

    @Test
    void everyOfferedReturnToAiurCommandIsAccepted() {
        GameState state = returnToAiurPending(returnToAiurBoard()
                .transport(new TransportId(TASSADAR, 0), new RouteId(0)));

        List<Command> offered = new EngineImpl(CATALOG).legalCommands(state, TASSADAR).stream()
                .filter(Command.UseReturnToAiur.class::isInstance).toList();

        assertEquals(List.of(
                new Command.UseReturnToAiur(TASSADAR, Set.of(), Set.of()),
                new Command.UseReturnToAiur(TASSADAR, Set.of(), Set.of(new RouteId(1))),
                new Command.UseReturnToAiur(TASSADAR, Set.of(new TransportId(TASSADAR, 0)),
                        Set.of(new RouteId(0), new RouteId(1)))), offered);
        offered.forEach(command -> decided(state, command));
    }

    /** Two routes between Pridewater and Tarsonis; Tassadar's base keeps his transports supported. */
    private static GameStateBuilder returnToAiurBoard() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(TASSADAR)
                .turnOrder(TASSADAR, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .base(new BaseId(TASSADAR, 0), PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 0), TARSONIS, 0)
                .route(new RouteId(0), new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .route(new RouteId(1), new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST));
    }

    private static GameState returnToAiurPending(GameStateBuilder board) {
        return board
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR), RETURN_TO_AIUR))
                .transportImmunity(TASSADAR, 2)
                .stack(new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS)
                        .withLeadershipCardsRevealedThisPhase(HashTreePSet.singleton(RETURN_TO_AIUR))
                        .withPendingLeadershipCardResolutions(HashTreePSet.singleton(TASSADAR)))
                .build();
    }

    @Test
    void transportImmunityIsCountedDownAtStepTenAndRemovedAtZero() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(TASSADAR)
                .turnOrder(TASSADAR, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .transportImmunity(TASSADAR, 1)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        List<Event> events = RegroupingDecider.resolveStepConclusions(state, CATALOG);

        assertTrue(events.contains(new Event.TransportImmunityCountedDown(TASSADAR, 0)));
        assertTrue(Applier.applyAll(state, events).transportImmunity().isEmpty());
    }

    @Test
    void applyingTransportImmunityGrantAndCountdownInstallsTheCarriedValue() {
        GameState state = new GameStateBuilder().firstPlayer(TASSADAR).turnOrder(TASSADAR).build();

        GameState granted = Applier.apply(state, new Event.TransportImmunityGranted(TASSADAR, RETURN_TO_AIUR, 2));
        GameState counted = Applier.apply(granted, new Event.TransportImmunityCountedDown(TASSADAR, 1));

        assertEquals(HashTreePMap.singleton(TASSADAR, 2), granted.transportImmunity());
        assertEquals(HashTreePMap.singleton(TASSADAR, 1), counted.transportImmunity());
    }

    // -- Ultimate Sacrifice: destroy a friendly unit, then every unit in an area of its planet --

    @Test
    void revealingUltimateSacrificeOpensTheChoiceWhenHeHasAUnitToSacrifice() {
        GameState state = sacrificeBoard()
                .player(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR))
                .stack(stageThreeChoice(TASSADAR))
                .build();

        DecideOutcome.Decided decided = decided(state, new Command.ChooseLeadershipCard(TASSADAR, ULTIMATE_SACRIFICE));

        assertTrue(decided.events().contains(new Event.LeadershipCardResolutionPending(TASSADAR, ULTIMATE_SACRIFICE)));
    }

    @Test
    void revealingUltimateSacrificeWithNoUnitOnTheBoardOpensNothing() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(TASSADAR)
                .turnOrder(TASSADAR, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(TASSADAR, 0), ABADDON, 0)
                .base(new BaseId(RAYNOR, 0), ABADDON, 1)
                .stack(stageThreeChoice(TASSADAR))
                .build();

        DecideOutcome.Decided decided = decided(state, new Command.ChooseLeadershipCard(TASSADAR, ULTIMATE_SACRIFICE));

        assertTrue(decided.events().stream().noneMatch(Event.LeadershipCardResolutionPending.class::isInstance));
        assertInstanceOf(Frame.PlanningFrame.class, Applier.applyAll(state, decided.events()).flow().stack().get(0));
    }

    /** Heroes never die to the wipe (owner ruling, extending {@code RuleId.HERO_BW_070}). */
    @Test
    void ultimateSacrificeDestroysEveryNonHeroUnitInTheChosenArea() {
        GameState state = sacrificePending(sacrificeBoard());

        DecideOutcome.Decided decided = decided(state, new Command.UseUltimateSacrifice(TASSADAR, zealot(), 1));

        assertEquals(
                List.of(
                        new Event.UnitDestroyed(TASSADAR, zealot(), otherEffect(TASSADAR)),
                        new Event.UltimateSacrificeResolved(TASSADAR, ULTIMATE_SACRIFICE, zealot(), ABADDON, 1),
                        new Event.UnitDestroyed(RAYNOR, marine(), otherEffect(TASSADAR)),
                        new Event.UnitDestroyed(TASSADAR, dragoon(), otherEffect(TASSADAR))),
                decided.events().subList(0, 4));
        assertFalse(decided.events().stream().anyMatch(
                event -> event instanceof Event.UnitDestroyed lost && lost.unit().equals(heroVulture())));
        GameState next = Applier.applyAll(state, decided.events().subList(0, 4));
        assertEquals(Set.of(heroVulture()), next.units().keySet());
        assertTrue(((Frame.RegroupingFrame) next.flow().stack().get(0)).pendingLeadershipCardResolutions().isEmpty());
    }

    /** Paying the cost is voluntary destruction, so the owner's own hero may be the sacrifice. */
    @Test
    void aHeroMayBeTheSacrificedUnit() {
        UnitId carrier = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_CARRIER, 0);
        GameState state = sacrificePending(sacrificeBoard()
                .heroUnit(carrier, ABADDON, 0, new LeadershipCardId(Faction.TASSADAR, Stage.II, 1)));

        DecideOutcome.Decided decided = decided(state, new Command.UseUltimateSacrifice(TASSADAR, carrier, 1));

        assertEquals(new Event.UnitDestroyed(TASSADAR, carrier, otherEffect(TASSADAR)), decided.events().get(0));
    }

    @Test
    void ultimateSacrificeRejectsSacrificingAnEnemyUnit() {
        GameState state = sacrificePending(sacrificeBoard());

        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(ULTIMATE_SACRIFICE, RuleId.LEAD_BW_050),
                refused(state, new Command.UseUltimateSacrifice(TASSADAR, marine(), 0)));
    }

    @Test
    void ultimateSacrificeRejectsAnAreaOffThePlanet() {
        GameState state = sacrificePending(sacrificeBoard());

        assertEquals(
                new Rejection.AreaIndexOutOfRange(ABADDON, 2, RuleId.LEAD_BW_050),
                refused(state, new Command.UseUltimateSacrifice(TASSADAR, zealot(), 2)));
    }

    @Test
    void ultimateSacrificeIsRefusedWhenNothingIsPending() {
        GameState state = sacrificeBoard()
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR), ULTIMATE_SACRIFICE))
                .stack(new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS))
                .build();

        assertEquals(
                new Rejection.NoLeadershipCardResolutionPending(TASSADAR, RuleId.LEAD_BW_050),
                refused(state, new Command.UseUltimateSacrifice(TASSADAR, zealot(), 1)));
    }

    @Test
    void everyFriendlyUnitAndAreaOfItsPlanetIsOffered() {
        GameState state = sacrificePending(sacrificeBoard());

        List<Command> offered = new EngineImpl(CATALOG).legalCommands(state, TASSADAR).stream()
                .filter(Command.UseUltimateSacrifice.class::isInstance).toList();

        assertEquals(List.of(
                new Command.UseUltimateSacrifice(TASSADAR, dragoon(), 0),
                new Command.UseUltimateSacrifice(TASSADAR, dragoon(), 1),
                new Command.UseUltimateSacrifice(TASSADAR, zealot(), 0),
                new Command.UseUltimateSacrifice(TASSADAR, zealot(), 1)), offered);
    }

    private static UnitId zealot() {
        return new UnitId(TASSADAR, CatalogFixtures.PROTOSS_ZEALOT, 0);
    }

    private static UnitId dragoon() {
        return new UnitId(TASSADAR, CatalogFixtures.PROTOSS_DRAGOON, 0);
    }

    private static UnitId marine() {
        return new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
    }

    private static UnitId heroVulture() {
        return new UnitId(RAYNOR, CatalogFixtures.TERRAN_VULTURE, 0);
    }

    /** Tassadar's Zealot in Abaddon area 0; his Dragoon and two Raynor units (one a hero) in area 1. */
    private static GameStateBuilder sacrificeBoard() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(TASSADAR)
                .turnOrder(TASSADAR, RAYNOR)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), JIM_RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(TASSADAR, 0), ABADDON, 0)
                .base(new BaseId(RAYNOR, 0), ABADDON, 1)
                .unit(zealot(), ABADDON, 0)
                .unit(dragoon(), ABADDON, 1)
                .unit(marine(), ABADDON, 1)
                .heroUnit(heroVulture(), ABADDON, 1, JIM_RAYNOR);
    }

    private static GameState sacrificePending(GameStateBuilder board) {
        return board
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR), ULTIMATE_SACRIFICE))
                .stack(new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS)
                        .withLeadershipCardsRevealedThisPhase(HashTreePSet.singleton(ULTIMATE_SACRIFICE))
                        .withPendingLeadershipCardResolutions(HashTreePSet.singleton(TASSADAR)))
                .build();
    }

    // -- shared helpers --

    private static Frame.RegroupingFrame stageThreeChoice(PlayerId chooser) {
        return new Frame.RegroupingFrame(
                RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                Optional.of(new PendingLeadershipChoice(Stage.III, HashTreePSet.singleton(chooser))));
    }

    private static DecideOutcome.Decided decided(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command));
    }

    private static Rejection refused(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG, command)).rejection();
    }

    private static PVector<PlayerId> schedule(PlayerId... entries) {
        return TreePVector.from(List.of(entries));
    }

    private static Player withChosenCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card), HashTreePMap.empty());
    }
}
