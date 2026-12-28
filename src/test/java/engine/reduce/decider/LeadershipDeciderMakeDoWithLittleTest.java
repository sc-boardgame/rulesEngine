package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.ModuleDefId;
import engine.catalog.Race;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ConstructionQuery;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.ModuleQuery;
import engine.query.SpecialOrderQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlaytestFixtures;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.catalog.Side;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * (Make Do With Little, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.11, Decision
 * D9) {@code LeadershipCardEffect.GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules}:
 * the once-per-Build-order free worker or transport ({@code Command.BuildFreeWorker}/{@code
 * BuildFreeTransport}, {@code RuleId.LEAD_BW_050}'s play-area grant) and {@code
 * ModuleQuery.effectiveModuleCount}'s doubled R&D/Supply reading at {@code RuleId.MOD_BG_020}'s
 * unit build limit and {@code RuleId.MOD_BG_030}/{@code RuleId.SPO_BW_035}'s special-order
 * allowance. Also carries {@code RuleId.MOD_BW_110}'s citation-only gap-fix test.
 */
class LeadershipDeciderMakeDoWithLittleTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlayerId OTHER = new PlayerId("other");
    private static final LeadershipCardId MAKE_DO_WITH_LITTLE = new LeadershipCardId(Faction.RAYNOR, Stage.II, 1);
    private static final PlanetId PRIDEWATER = new PlanetId("pridewater");
    private static final PlanetId TARSONIS = new PlanetId("tarsonis");
    private static final RouteId ROUTE = new RouteId(0);
    private static final OrderId ORDER = new OrderId(RAYNOR, OrderType.BUILD, false, 0);
    private static final ResourceCardId RAYNOR_MINERAL = new ResourceCardId.PermanentResourceId(RAYNOR, 0);

    @Test
    void makeDoWithLittleIsOffered() {
        assertTrue(LeadershipCardOfferingQuery.isOffered(CATALOG.leadershipCards().get(MAKE_DO_WITH_LITTLE)));
    }

    /** {@code RuleId.LEAD_BW_050}: "Place in your play area" — revealing it keeps it in play, with no effect event of its own. */
    @Test
    void revealingMakeDoWithLittleKeepsItInThePlayArea() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(raynor(HashTreePMap.empty(), HashTreePSet.empty()))
                .planet(PRIDEWATER, 3)
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.II, HashTreePSet.singleton(RAYNOR)))))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(RAYNOR, MAKE_DO_WITH_LITTLE));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.players().get(RAYNOR).leadershipCardsInPlayArea().contains(MAKE_DO_WITH_LITTLE));
        assertTrue(LeadershipChoiceQuery.hasMakeDoWithLittle(next, CATALOG, RAYNOR));
    }

    // -- The free worker or transport, once per Build order --

    @Test
    void buildFreeWorkerBuildsOneUnpaidWorkerAndMarksTheFrame() {
        GameState state = buildFrameState(withCard(), false);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.BuildFreeWorker(RAYNOR, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.FreeBuildClaimed(ORDER), new Event.WorkersBuilt(ORDER, 1, Map.of(), false, Map.of())),
                decided.events());
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(new WorkerPool(3, 1, HashTreePMap.empty()), next.players().get(RAYNOR).workerPool());
        assertTrue(((Frame.BuildFrame) next.flow().stack().get(0)).freeBuildUsed());
    }

    @Test
    void buildFreeTransportBuildsOneUnpaidTransportOnAConnectedRoute() {
        GameState state = buildFrameState(withCard(), false);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.BuildFreeTransport(RAYNOR, ORDER, ROUTE));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        TransportId transport = new TransportId(RAYNOR, 0);
        assertEquals(
                List.of(new Event.FreeBuildClaimed(ORDER),
                        new Event.TransportBuilt(ORDER, transport, ROUTE, Map.of(), false, Map.of())),
                decided.events());
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(new Transport(transport, ROUTE), next.transports().get(transport));
        assertEquals(new WorkerPool(3, 0, HashTreePMap.empty()), next.players().get(RAYNOR).workerPool());
    }

    @Test
    void aSecondFreeBuildInTheSameOrderIsRefused() {
        GameState state = buildFrameState(withCard(), true);

        DecideOutcome worker = Decider.decide(state, CATALOG, new Command.BuildFreeWorker(RAYNOR, ORDER));
        DecideOutcome transport = Decider.decide(state, CATALOG, new Command.BuildFreeTransport(RAYNOR, ORDER, ROUTE));

        assertEquals(new Rejection.FreeBuildAlreadyUsed(RuleId.LEAD_BW_050),
                assertInstanceOf(DecideOutcome.Refused.class, worker).rejection());
        assertEquals(new Rejection.FreeBuildAlreadyUsed(RuleId.LEAD_BW_050),
                assertInstanceOf(DecideOutcome.Refused.class, transport).rejection());
    }

    @Test
    void aFreeBuildWithoutTheCardInPlayIsRefused() {
        GameState state = buildFrameState(raynor(HashTreePMap.empty(), HashTreePSet.empty()), false);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.BuildFreeWorker(RAYNOR, ORDER));

        assertEquals(new Rejection.NoFreeBuildGranted(RuleId.LEAD_BW_050),
                assertInstanceOf(DecideOutcome.Refused.class, outcome).rejection());
    }

    /** The free build still follows {@code RuleId.BLD_BG_040}/{@code BLD_BG_100}'s ordinary construction rules. */
    @Test
    void aFreeBuildFollowsTheOrdinaryConstructionRules() {
        GameState noBase = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, OTHER)
                .planet(PRIDEWATER, 3)
                .player(withCard())
                .stack(new Frame.BuildFrame(BuildStep.UNITS, ORDER, PRIDEWATER, 0, false, false, false, false,
                                HashTreePSet.empty()),
                        new Frame.ExecutionFrame(RAYNOR, Optional.of(ORDER)))
                .order(ORDER, PRIDEWATER)
                .build();
        assertEquals(new Rejection.NoFriendlyBase(PRIDEWATER, RuleId.BLD_BG_040),
                assertInstanceOf(DecideOutcome.Refused.class,
                        Decider.decide(noBase, CATALOG, new Command.BuildFreeWorker(RAYNOR, ORDER))).rejection());

        GameState routeTaken = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, OTHER)
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .route(ROUTE, new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .transport(new TransportId(RAYNOR, 0), ROUTE)
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 0)
                .player(withCard())
                .stack(new Frame.BuildFrame(BuildStep.UNITS, ORDER, PRIDEWATER, 0, false, false, false, false,
                                HashTreePSet.empty()),
                        new Frame.ExecutionFrame(RAYNOR, Optional.of(ORDER)))
                .order(ORDER, PRIDEWATER)
                .build();
        assertEquals(new Rejection.TransportAlreadyOnRoute(ROUTE, RuleId.BLD_BG_100),
                assertInstanceOf(DecideOutcome.Refused.class,
                        Decider.decide(routeTaken, CATALOG, new Command.BuildFreeTransport(RAYNOR, ORDER, ROUTE)))
                        .rejection());
    }

    @Test
    void legalCommandsOffersTheFreeBuildOnlyWhileItIsUnclaimed() {
        Engine engine = new EngineImpl(CATALOG);

        List<Command> offered = engine.legalCommands(buildFrameState(withCard(), false), RAYNOR);
        assertTrue(offered.contains(new Command.BuildFreeWorker(RAYNOR, ORDER)));
        assertTrue(offered.contains(new Command.BuildFreeTransport(RAYNOR, ORDER, ROUTE)));

        List<Command> afterClaim = engine.legalCommands(buildFrameState(withCard(), true), RAYNOR);
        assertFalse(afterClaim.stream().anyMatch(c -> c instanceof Command.BuildFreeWorker
                || c instanceof Command.BuildFreeTransport));

        List<Command> withoutCard = engine.legalCommands(
                buildFrameState(raynor(HashTreePMap.empty(), HashTreePSet.empty()), false), RAYNOR);
        assertFalse(withoutCard.stream().anyMatch(c -> c instanceof Command.BuildFreeWorker
                || c instanceof Command.BuildFreeTransport));
    }

    // -- Decision D9: R&D and Supply modules each count as two --

    @Test
    void effectiveModuleCountDoublesOnlyResearchAndSupplyForTheCardsHolder() {
        PMap<ModuleType, Integer> modules = HashTreePMap.<ModuleType, Integer>empty()
                .plus(ModuleType.SUPPLY, 1)
                .plus(ModuleType.RESEARCH_AND_DEVELOPMENT, 2)
                .plus(ModuleType.AIR_SUPPORT, 1);
        GameState holder = stateWith(raynor(modules, HashTreePSet.singleton(MAKE_DO_WITH_LITTLE)));
        GameState nonHolder = stateWith(raynor(modules, HashTreePSet.empty()));

        assertEquals(2, ModuleQuery.effectiveModuleCount(holder, CATALOG, RAYNOR, ModuleType.SUPPLY));
        assertEquals(4, ModuleQuery.effectiveModuleCount(holder, CATALOG, RAYNOR, ModuleType.RESEARCH_AND_DEVELOPMENT));
        assertEquals(1, ModuleQuery.effectiveModuleCount(holder, CATALOG, RAYNOR, ModuleType.AIR_SUPPORT));
        assertEquals(1, ModuleQuery.effectiveModuleCount(nonHolder, CATALOG, RAYNOR, ModuleType.SUPPLY));
        assertEquals(2, ModuleQuery.effectiveModuleCount(nonHolder, CATALOG, RAYNOR, ModuleType.RESEARCH_AND_DEVELOPMENT));
        // The raw stored count — what ComponentLimitQuery and MOD-BG-010's space cap read — is untouched.
        assertEquals(1, holder.players().get(RAYNOR).moduleCounts().get(ModuleType.SUPPLY));
    }

    /** {@code RuleId.MOD_BG_020}: each Supply module raises the unit build limit by two for the card's holder. */
    @Test
    void supplyModulesCountDoubleTowardTheUnitBuildLimit() {
        PMap<ModuleType, Integer> modules = HashTreePMap.singleton(ModuleType.SUPPLY, 2);
        GameState holder = stateWith(raynor(modules, HashTreePSet.singleton(MAKE_DO_WITH_LITTLE)));
        GameState nonHolder = stateWith(raynor(modules, HashTreePSet.empty()));

        assertEquals(2 + 4, ConstructionQuery.unitBuildLimit(
                holder, CATALOG, holder.players().get(RAYNOR), false));
        assertEquals(2 + 2, ConstructionQuery.unitBuildLimit(
                nonHolder, CATALOG, nonHolder.players().get(RAYNOR), false));
    }

    /**
     * {@code RuleId.MOD_BG_030}/{@code RuleId.SPO_BW_035}: each R&D module allows two special orders
     * in the Special Order Pool for the card's holder.
     */
    @Test
    void researchModulesCountDoubleTowardTheSpecialOrderPool() {
        PMap<ModuleType, Integer> modules = HashTreePMap.singleton(ModuleType.RESEARCH_AND_DEVELOPMENT, 1);
        GameState holder = stateWith(raynor(modules, HashTreePSet.singleton(MAKE_DO_WITH_LITTLE)));
        GameState nonHolder = stateWith(raynor(modules, HashTreePSet.empty()));

        assertEquals(2, SpecialOrderQuery.poolCapacity(holder, CATALOG, RAYNOR));
        assertEquals(1, SpecialOrderQuery.poolCapacity(nonHolder, CATALOG, RAYNOR));
    }

    // -- MOD-BW-110 (citation-only gap-fix) --

    /**
     * {@code RuleId.MOD_BW_110}: the new module types occupy module spaces like any other, against
     * the Brood War Faction Sheet's larger cap (Terran: 6) — a 7th module of any type is refused.
     */
    @Test
    void aBroodWarModulePurchasePastTheBroodWarSheetsSpacesIsRefused() {
        PMap<ModuleType, Integer> modules = HashTreePMap.<ModuleType, Integer>empty()
                .plus(ModuleType.SUPPLY, 2)
                .plus(ModuleType.RESEARCH_AND_DEVELOPMENT, 2)
                .plus(ModuleType.AIR_SUPPORT, 1)
                .plus(ModuleType.DEFENSIVE, 1);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, OTHER)
                .planet(PRIDEWATER, 3)
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 0)
                .player(raynor(modules, HashTreePSet.empty()))
                .stack(new Frame.BuildFrame(BuildStep.UPGRADES, ORDER, PRIDEWATER, 0, false, false, false, false,
                                HashTreePSet.empty()),
                        new Frame.ExecutionFrame(RAYNOR, Optional.of(ORDER)))
                .order(ORDER, PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PurchaseBuildingOrModule(
                RAYNOR, ORDER,
                new Command.PurchaseBuildingOrModule.Upgrade.Module(new ModuleDefId(Race.TERRAN, ModuleType.OFFENSIVE)),
                new Payment(Map.of(RAYNOR_MINERAL, 1)), false));

        assertEquals(new Rejection.ModuleSpaceExhausted(6, RuleId.MOD_BW_110),
                assertInstanceOf(DecideOutcome.Refused.class, outcome).rejection());
    }

    // -- fixtures --

    private static GameState buildFrameState(Player raynor, boolean freeBuildUsed) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, OTHER)
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .route(ROUTE, new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 0)
                .player(raynor)
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.KERRIGAN))
                .stack(new Frame.BuildFrame(BuildStep.UNITS, ORDER, PRIDEWATER, 0, false, false, false, false,
                                HashTreePSet.empty(), freeBuildUsed),
                        new Frame.ExecutionFrame(RAYNOR, Optional.of(ORDER)))
                .order(ORDER, PRIDEWATER)
                .build();
    }

    private static GameState stateWith(Player raynor) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(raynor)
                .build();
    }

    private static Player withCard() {
        return raynor(HashTreePMap.empty(), HashTreePSet.singleton(MAKE_DO_WITH_LITTLE));
    }

    private static Player raynor(PMap<ModuleType, Integer> moduleCounts, PSet<LeadershipCardId> inPlayArea) {
        return new Player(
                RAYNOR, Faction.RAYNOR, 0,
                new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                moduleCounts,
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), inPlayArea, inPlayArea, HashTreePMap.empty());
    }
}
