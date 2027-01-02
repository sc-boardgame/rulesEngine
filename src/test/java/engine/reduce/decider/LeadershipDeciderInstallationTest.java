package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipChoiceQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.Installation;
import engine.state.InstallationId;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.SetupStep;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;

/**
 * BW4.4's two installation-placing Stage I cards: The Overmind ({@code LeadershipCardEffect
 * .PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay}) and Warp Gate ({@code
 * PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd}) — mirrors {@code
 * LeadershipDeciderResourceTokensAndUndepleteTest}'s own house style for BW3.10's pair.
 */
class LeadershipDeciderInstallationTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId OVERMIND_PLAYER = new PlayerId("overmind");
    private static final PlayerId TASSADAR_PLAYER = new PlayerId("tassadar");
    private static final PlayerId OTHER = new PlayerId("other");
    private static final LeadershipCardId THE_OVERMIND = new LeadershipCardId(Faction.OVERMIND, Stage.I, 0);
    private static final LeadershipCardId WARP_GATE = new LeadershipCardId(Faction.TASSADAR, Stage.I, 1);

    // Abaddon: areaCount 2, unitLimitPerArea [3, 4].
    private static final PlanetId ABADDON = new PlanetId("abaddon");

    // -- Command.PlaceStartingForces opens Event.InstallationDecisionPending --

    @Test
    void placingStartingForcesForTheOvermindsHolderOpensAnInstallationDecision() {
        PlanetId torus = new PlanetId("torus");
        engine.state.RouteId route = new engine.state.RouteId(0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), THE_OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(torus, 4)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .route(route, new engine.state.RouteEndpoint(ABADDON, engine.catalog.Side.EAST),
                        new engine.state.RouteEndpoint(torus, engine.catalog.Side.WEST))
                .build();

        // "The Overmind"'s own printed Stage I roster is 3 Zergling + 2 Hydralisk (GAL-BW-145).
        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceStartingForces(
                OVERMIND_PLAYER, List.of(0, 0, 0, 1, 1), route));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event last = decided.events().get(decided.events().size() - 1);
        assertEquals(
                new Event.InstallationDecisionPending(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN), last);
    }

    /**
     * {@code RuleId.INST_BW_010}/{@code RuleId.UNIT_BW_017} (rulesEngine#27): the decision is NOT
     * opened when the holder has nowhere legal to put the token, instead of parking an unanswerable
     * one on the frame.
     *
     * <p>Erebus Station is exactly that board: area 0 is flying-only ({@code UNIT-BW-017} forbids
     * an installation there) and area 1, the only ground area, already holds his own base ({@code
     * INST-BW-010}'s one-base-or-one-installation-per-area cap). Every other planet is somebody
     * else's or empty, so no friendly area qualifies either. Opening the decision left no legal
     * command for any seat and Setup could not be driven past this step.
     */
    @Test
    void noInstallationDecisionOpensWhenTheHolderHasNowhereLegalToPutTheToken() {
        PlanetId erebus = new PlanetId(CatalogFixtures.EREBUS_STATION.name());
        PlanetId torus = new PlanetId("torus");
        engine.state.RouteId route = new engine.state.RouteId(0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), THE_OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(erebus, 2)
                .planet(torus, 4)
                .base(new BaseId(OVERMIND_PLAYER, 0), erebus, 1)
                .route(route, new engine.state.RouteEndpoint(erebus, engine.catalog.Side.EAST),
                        new engine.state.RouteEndpoint(torus, engine.catalog.Side.WEST))
                .build();

        // Area 1 is the only ground area and holds 4 of the 5 units; the fifth cannot be placed.
        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceStartingForces(
                OVERMIND_PLAYER, List.of(1, 1, 1, 1, 1), route));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(
                decided.events().stream().noneMatch(e -> e instanceof Event.InstallationDecisionPending),
                "an installation decision with no legal area must not be opened");
        Event.StartingForcesPlaced placed =
                assertInstanceOf(Event.StartingForcesPlaced.class, decided.events().get(0));
        assertEquals(4, placed.unitAreas().size());
        assertEquals(1, placed.unplaced().size());
    }

    /** The query behind that gate, read directly — true on a board with a spare friendly area. */
    @Test
    void hasLegalInstallationAreaSeesASpareFriendlyArea() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), THE_OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 1)
                .build();

        assertTrue(engine.query.LeadershipChoiceQuery.hasLegalInstallationArea(
                state, CATALOG, OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN));
    }

    // -- Command.PlaceInstallation --

    private static GameState withPendingInstallationDecision(PlayerId player, engine.catalog.InstallationDefId type) {
        return new GameStateBuilder()
                .firstPlayer(player)
                .turnOrder(player, OTHER)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_STARTING_FORCES, Optional.empty(), org.pcollections.TreePVector.empty(),
                        Optional.empty(), Optional.of(new Frame.PendingInstallationDecision(player, type))))
                .player(PlaytestFixtures.minimalPlayer(player, Faction.OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(player, 0), ABADDON, 0)
                .build();
    }

    /**
     * The target area (1) is friendly via a unit alone, not the player's own base (area 0) —
     * proving {@code INST-BW-010}'s one-base-or-one-installation-per-area cap doesn't collapse
     * "friendly" and "unoccupied by any base/installation" into the same area.
     */
    @Test
    void placingTheInstallationInAFriendlyAreaIsAccepted() {
        GameState state = new GameStateBuilder()
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_STARTING_FORCES, Optional.empty(), org.pcollections.TreePVector.empty(),
                        Optional.empty(),
                        Optional.of(new Frame.PendingInstallationDecision(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN))))
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 1)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceInstallation(OVERMIND_PLAYER, ABADDON, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.InstallationPlaced(
                        OVERMIND_PLAYER, new InstallationId(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN, 0),
                        ABADDON, 1)),
                decided.events());
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(
                new Installation(new InstallationId(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN, 0), ABADDON, 1),
                next.installations().get(new InstallationId(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN, 0)));
        Frame.SetupFrame frame = (Frame.SetupFrame) next.flow().stack().get(0);
        assertEquals(Optional.empty(), frame.pendingInstallationDecision());
    }

    @Test
    void placingWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .planet(ABADDON, 2)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceInstallation(OVERMIND_PLAYER, ABADDON, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoInstallationDecisionPending(RuleId.INST_BW_010), refused.rejection());
    }

    @Test
    void placingByTheWrongPlayerIsRefused() {
        GameState state = withPendingInstallationDecision(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceInstallation(OTHER, ABADDON, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoInstallationDecisionPending(RuleId.INST_BW_010), refused.rejection());
    }

    /** {@code RuleId.UNIT_BW_017}: Avernus Station's own area 1 is {@code FLYING_ONLY}. */
    @Test
    void placingInAFlyingOnlyAreaIsRefused() {
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        GameState state = new GameStateBuilder()
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_STARTING_FORCES, Optional.empty(), org.pcollections.TreePVector.empty(),
                        Optional.empty(),
                        Optional.of(new Frame.PendingInstallationDecision(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN))))
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .planet(avernus, 3)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_MUTALISK, 0), avernus, 1)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceInstallation(OVERMIND_PLAYER, avernus, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.AreaRestrictsBaseOrInstallation(avernus, 1, RuleId.UNIT_BW_017), refused.rejection());
    }

    /** {@code RuleId.INST_BW_010}: an area already holding any base is refused, regardless of owner. */
    @Test
    void placingInAnAreaAlreadyHoldingABaseIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_STARTING_FORCES, Optional.empty(), org.pcollections.TreePVector.empty(),
                        Optional.empty(),
                        Optional.of(new Frame.PendingInstallationDecision(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN))))
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(OTHER, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceInstallation(OVERMIND_PLAYER, ABADDON, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.AreaAlreadyHasBaseOrInstallation(ABADDON, 0, RuleId.INST_BW_010), refused.rejection());
    }

    /** {@code RuleId.INST_BW_010}: an area with no friendly presence at all is not a "friendly area." */
    @Test
    void placingInAnUncontrolledAreaIsRefused() {
        GameState state = withPendingInstallationDecision(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceInstallation(OVERMIND_PLAYER, ABADDON, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaNotFriendly(ABADDON, 1, RuleId.INST_BW_010), refused.rejection());
    }

    /**
     * {@code RuleId.INST_BW_010} (BW4.4 follow-up to BW4.1's own query): {@code
     * SetupQuery.currentStartingForcesPlacer} blocks while a decision is pending, so {@code
     * resolveAutoSteps} must not cascade past {@code PLACE_STARTING_FORCES} even once every seat
     * already holds a transport.
     */
    @Test
    void resolveAutoStepsDoesNothingWhileAnInstallationDecisionIsPending() {
        GameState state = new GameStateBuilder()
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_STARTING_FORCES, Optional.empty(), org.pcollections.TreePVector.empty(),
                        Optional.empty(),
                        Optional.of(new Frame.PendingInstallationDecision(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN))))
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .transport(new engine.state.TransportId(OVERMIND_PLAYER, 0), new engine.state.RouteId(0))
                .transport(new engine.state.TransportId(OTHER, 0), new engine.state.RouteId(0))
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(List.of(), events);
    }

    // -- The Overmind: the recurring per-Regrouping-Phase conquest point --

    @Test
    void overmindConquestPointGrantHolderRequiresTheInstallationStillOnTheBoard() {
        GameState withInstallation = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), THE_OVERMIND))
                .planet(ABADDON, 2)
                .installation(new InstallationId(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN, 0), ABADDON, 0)
                .build();
        GameState withoutInstallation = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), THE_OVERMIND))
                .build();

        assertEquals(
                Optional.of(OVERMIND_PLAYER),
                LeadershipChoiceQuery.overmindConquestPointGrantHolder(withInstallation, CATALOG));
        assertEquals(
                Optional.empty(), LeadershipChoiceQuery.overmindConquestPointGrantHolder(withoutInstallation, CATALOG));
    }

    /** {@code RuleId.REGR_BG_110}: the installation's point comes with the other conquest points. */
    @Test
    void theOvermindsConquestPointComesInTheGainConquestPointsStep() {
        List<Event> events = eventsOfTheLastOrderReturning(new PlanetId("other_planet"));

        assertTrue(events.contains(new Event.ConquestPointsGained(OVERMIND_PLAYER, 1)));
    }

    /** No point in a round whose own Step 1 ({@code RuleId.REGR_BW_025}) destroys the installation. */
    @Test
    void theOvermindGainsNoPointInTheRoundHisInstallationIsDestroyed() {
        List<Event> events = eventsOfTheLastOrderReturning(new PlanetId("far_planet"));

        assertTrue(events.stream().anyMatch(Event.InstallationDestroyed.class::isInstance));
        assertTrue(events.stream().noneMatch(Event.ConquestPointsGained.class::isInstance));
    }

    /** The Overmind's installation stands on {@code far_planet}; the other player's only unit on {@code enemyAt}. */
    private static List<Event> eventsOfTheLastOrderReturning(PlanetId enemyAt) {
        OrderId order = new OrderId(OVERMIND_PLAYER, OrderType.BUILD, false, 0);
        PlanetId farPlanet = new PlanetId("far_planet");
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .player(withChosenCard(
                        PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), THE_OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(farPlanet, 1)
                .planet(new PlanetId("other_planet"), 1)
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .installation(new InstallationId(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN, 0), farPlanet, 0)
                .unit(new UnitId(OTHER, CatalogFixtures.TERRAN_MARINE, 0), enemyAt, 0)
                .stack(new Frame.ExecutionFrame(OVERMIND_PLAYER, Optional.of(order)))
                .order(order, farPlanet)
                .eventDeck(new EventCardId(10))
                .build();
        return assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.ExecuteOrder(OVERMIND_PLAYER, order))).events();
    }

    // -- Warp Gate: the end-of-Regrouping relocation option --

    @Test
    void pendingWarpGateRelocationChoiceRosterIncludesTheHolderOnlyWithAUnitInTheArea() {
        GameState withUnit = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(TASSADAR_PLAYER)
                .turnOrder(TASSADAR_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(TASSADAR_PLAYER, Faction.TASSADAR), WARP_GATE))
                .planet(ABADDON, 2)
                .installation(new InstallationId(TASSADAR_PLAYER, CatalogFixtures.WARP_GATE_TOKEN, 0), ABADDON, 0)
                .unit(new UnitId(TASSADAR_PLAYER, CatalogFixtures.PROTOSS_ZEALOT, 0), ABADDON, 0)
                .build();
        GameState withoutUnit = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(TASSADAR_PLAYER)
                .turnOrder(TASSADAR_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(TASSADAR_PLAYER, Faction.TASSADAR), WARP_GATE))
                .planet(ABADDON, 2)
                .installation(new InstallationId(TASSADAR_PLAYER, CatalogFixtures.WARP_GATE_TOKEN, 0), ABADDON, 0)
                .build();

        assertEquals(
                List.of(TASSADAR_PLAYER),
                LeadershipChoiceQuery.pendingWarpGateRelocationChoiceRoster(withUnit, CATALOG));
        assertTrue(LeadershipChoiceQuery.pendingWarpGateRelocationChoiceRoster(withoutUnit, CATALOG).isEmpty());
    }

    private static GameState warpGateRelocationPending() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(TASSADAR_PLAYER)
                .turnOrder(TASSADAR_PLAYER, OTHER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(TASSADAR_PLAYER, Faction.TASSADAR), WARP_GATE))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .installation(new InstallationId(TASSADAR_PLAYER, CatalogFixtures.WARP_GATE_TOKEN, 0), ABADDON, 0)
                .unit(new UnitId(TASSADAR_PLAYER, CatalogFixtures.PROTOSS_ZEALOT, 0), ABADDON, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(TASSADAR_PLAYER)))
                .build();
    }

    @Test
    void relocatingToAFriendlyOrEmptyAreaIsAccepted() {
        // The fixture's own roster (just Tassadar) empties the instant this command resolves, so
        // decide's own cascade seam (RegroupingDecider.resolveStepConclusions) continues straight
        // through Step 10 in this same call — matching LeadershipDeciderResourceTokensAndUndepleteTest's
        // own "contains", not exact-list, assertion style for that reason.
        GameState state = warpGateRelocationPending();
        UnitId zealot = new UnitId(TASSADAR_PLAYER, CatalogFixtures.PROTOSS_ZEALOT, 0);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseWarpGateRelocation(
                TASSADAR_PLAYER, HashTreePSet.singleton(zealot), ABADDON, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.UnitsRelocatedByWarpGate(
                TASSADAR_PLAYER, HashTreePSet.singleton(zealot), ABADDON, 1)));
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.units().get(zealot).inArea().isPresent());
        assertEquals(1, next.units().get(zealot).inArea().get().areaIndex());
    }

    @Test
    void relocatingAUnitNotInTheWarpGatesAreaIsRefused() {
        GameState state = warpGateRelocationPending();
        UnitId elsewhere = new UnitId(TASSADAR_PLAYER, CatalogFixtures.PROTOSS_DRAGOON, 0);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseWarpGateRelocation(
                TASSADAR_PLAYER, HashTreePSet.singleton(elsewhere), ABADDON, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitsNotInWarpGateArea(RuleId.REGR_BG_190), refused.rejection());
    }

    @Test
    void relocatingWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(TASSADAR_PLAYER)
                .turnOrder(TASSADAR_PLAYER)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseWarpGateRelocation(
                TASSADAR_PLAYER, HashTreePSet.singleton(new UnitId(TASSADAR_PLAYER, CatalogFixtures.PROTOSS_ZEALOT, 0)),
                ABADDON, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoWarpGateRelocationChoicePending(TASSADAR_PLAYER, RuleId.REGR_BG_190),
                refused.rejection());
    }

    @Test
    void decliningIsAcceptedAndDrainsTheRoster() {
        GameState state = warpGateRelocationPending();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.DeclineWarpGateRelocation(TASSADAR_PLAYER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.WarpGateRelocationDeclined(TASSADAR_PLAYER)));
    }

    @Test
    void decliningWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(TASSADAR_PLAYER)
                .turnOrder(TASSADAR_PLAYER)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.DeclineWarpGateRelocation(TASSADAR_PLAYER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoWarpGateRelocationChoicePending(TASSADAR_PLAYER, RuleId.REGR_BG_190),
                refused.rejection());
    }

    private static Player withChosenCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card), HashTreePMap.empty());
    }
}
