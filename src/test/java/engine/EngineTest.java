package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.ComponentAvailability;
import engine.catalog.Faction;
import engine.catalog.FactionSheetDef;
import engine.catalog.Race;
import engine.catalog.ModuleDefId;
import engine.command.Command;
import engine.command.Payment;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.rules.RuleId;
import engine.query.CatalogAvailabilityQuery;
import engine.query.FactionSheetQuery;
import engine.query.GalaxyPlacementQuery;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.ResourcePaymentQuery.LegalPaymentOutcome;
import engine.query.RoundQuery;
import engine.query.UnitLocationQuery;
import engine.state.BaseId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.Depletion;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.GuardTokenId;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingBattleDecision;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.catalog.Side;
import engine.state.NavigationRoute;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Ruleset;
import engine.state.SetupStep;
import engine.state.Skirmish;
import engine.state.SpecialResearchCapability;
import engine.state.TechnologyDestination;
import engine.state.TransportId;
import engine.state.TriggeredSplash;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.TreePVector;

/**
 * M3 exit criterion (docs/implementation-plan.md): two players place all eight orders in correct turn
 * order via commands alone; illegal placements are rejected with the rule ID that governs them;
 * the {@code legalCommands} accept/offer round-trip property and the "state stays
 * serializable-and-reloadable after every command" property (CLAUDE.md layered tests) both hold
 * for {@code PlaceOrder}.
 */
class EngineTest {

    private final Engine engine = new EngineImpl(CatalogFixtures.m1Stub());

    /** (M11.1): the first real Event card whose printed name matches, mirroring the file's own tech-card lookups. */
    private static EventCardId eventCardNamed(String printedName) {
        for (var entry : CatalogFixtures.m1Stub().eventCards().entrySet()) {
            if (entry.getValue().printedName().equals(printedName)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("no such Event card in the catalog: " + printedName);
    }

    @Test
    void placeOrderFlowsThroughReduceAdvancesTheStackAndEmitsAnEvent() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // pending head: RAYNOR

        ReduceResult result = engine.reduce(state,
                new Command.PlaceOrder(GameStateFixtures.RAYNOR, OrderType.RESEARCH, GameStateFixtures.TARSONIS, false));

        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class, result);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(GameStateFixtures.RAYNOR, OrderType.RESEARCH, false, 0), GameStateFixtures.TARSONIS)),
                reduced.events());
        Frame.PlanningFrame frame = assertInstanceOf(Frame.PlanningFrame.class, reduced.state().flow().stack().get(0));
        assertEquals(6, frame.pending().size()); // 7 remaining before this placement, minus RAYNOR's own slot
        assertNotSame(state, reduced.state());
    }

    @Test
    void anIllegalPlacementIsRefusedWithTheTypedRejection() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // pending head: RAYNOR

        ReduceResult result = engine.reduce(state,
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, false));

        ReduceResult.Refused refused = assertInstanceOf(ReduceResult.Refused.class, result);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN, RuleId.PLAN_BG_020),
                refused.rejection());
    }

    @Test
    void legalCommandsOffersExactlyWhatDecideWouldAccept() {
        for (GameState state : List.of(
                GameStateFixtures.twoPlayerRoundStart(),
                GameStateFixtures.twoPlayerMidGame(),
                GameStateFixtures.twoPlayerExecutionPhase(),
                GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed(),
                GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS),
                GameStateFixtures.twoPlayerRegroupingStepEight())) {
            for (PlayerId player : List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)) {
                List<Command> offered = engine.legalCommands(state, player);
                Set<Command> offeredSet = new HashSet<>(offered);

                for (Command command : offered) {
                    assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, command),
                            "every command legalCommands offers must be accepted by reduce");
                }

                for (OrderType type : OrderType.values()) {
                    for (PlanetId planet : state.planets().keySet()) {
                        for (boolean special : List.of(false, true)) {
                            Command candidate = new Command.PlaceOrder(player, type, planet, special);
                            if (!offeredSet.contains(candidate)) {
                                assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, candidate),
                                        "a command legalCommands did not offer must not be accepted by reduce");
                            }
                        }
                    }
                }

                for (PlanetId planet : state.planets().keySet()) {
                    Command revealCandidate = new Command.RevealOrder(player, planet);
                    if (!offeredSet.contains(revealCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, revealCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }
                }

                for (OrderId id : state.orders().keySet()) {
                    Command executeCandidate = new Command.ExecuteOrder(player, id);
                    if (!offeredSet.contains(executeCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, executeCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }

                    Command drawCandidate = new Command.TakeEventCardOption(player, id);
                    if (!offeredSet.contains(drawCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, drawCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }

                    Command passCandidate = new Command.PassBuildStep(player, id);
                    if (!offeredSet.contains(passCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, passCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }
                }

                for (UnitId id : state.units().keySet()) {
                    Command destroyCandidate = new Command.DestroyUnit(player, id);
                    if (!offeredSet.contains(destroyCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, destroyCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }
                }

                for (BaseId id : state.bases().keySet()) {
                    Command destroyCandidate = new Command.DestroyBase(player, id);
                    if (!offeredSet.contains(destroyCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, destroyCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }
                }

                for (EventCardId id : List.of(
                        CatalogFixtures.EVENT_CARD_NORMAL,
                        CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR)) {
                    Command playCandidate = new Command.PlayEventCard(player, id);
                    if (!offeredSet.contains(playCandidate)) {
                        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, playCandidate),
                                "a command legalCommands did not offer must not be accepted by reduce");
                    }
                }

                Command declineCandidate = new Command.DeclineEventCards(player);
                if (!offeredSet.contains(declineCandidate)) {
                    assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state, declineCandidate),
                            "a command legalCommands did not offer must not be accepted by reduce");
                }
            }
        }
    }

    /**
     * {@code RuleId.BLD_BG_030}: once a Build order's frame is open, the order-level commands
     * disappear — {@code RevealOrder}/{@code ExecuteOrder}/{@code TakeEventCardOption} all require
     * {@code Frame.ExecutionFrame} directly on top of the stack, which no longer holds — while
     * {@code PassBuildStep} and (since M4.5) whichever construction commands the open {@code
     * BuildStep.UNITS} sub-step and Kerrigan's resources make reachable are offered instead. This
     * no longer asserts the full offered list verbatim (M4.5 added real construction candidates
     * whose count depends on exact resource math, per {@code
     * LegalCommandGenerator.canonicalPayment}) — only the order-level/sub-step-level distinction
     * this test is actually about.
     */
    @Test
    void legalCommandsOffersOnlyPassBuildStepWhileABuildFrameIsOpen() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.PassBuildStep(GameStateFixtures.KERRIGAN, order)));
        assertTrue(offered.stream().noneMatch(command ->
                        command instanceof Command.RevealOrder
                                || command instanceof Command.ExecuteOrder
                                || command instanceof Command.TakeEventCardOption),
                "order-level commands must not be offered while a BuildFrame is open: " + offered);
    }

    /**
     * Standalone fix, {@code RuleId.BLG_BG_010}/{@code MOD_BG_010}: once Kerrigan's (Zerg) Build
     * order sits at {@code BuildStep.UPGRADES}, {@code legalCommands} must never offer a
     * {@code Command.PurchaseBuildingOrModule} naming a building/module cataloged under another
     * race — confirms {@code LegalCommandGenerator.legalPurchaseBuildingOrModule}'s existing
     * decide-filtered offered set excludes them for free now that {@code decide} itself refuses
     * cross-race purchases with {@code Rejection.WrongRaceUpgrade}.
     */
    @Test
    void legalCommandsExcludesCrossRaceBuildingAndModulePurchases() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UPGRADES);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().noneMatch(command ->
                        command instanceof Command.PurchaseBuildingOrModule purchase
                                && switch (purchase.upgrade()) {
                                    case Command.PurchaseBuildingOrModule.Upgrade.Building building ->
                                            CatalogFixtures.m1Stub().buildings().get(building.id()).race() != Race.ZERG;
                                    case Command.PurchaseBuildingOrModule.Upgrade.Module module ->
                                            module.id().race() != Race.ZERG;
                                }),
                "legalCommands must never offer a building/module belonging to another race: " + offered);
    }

    /**
     * {@code RuleId.BLD_BG_110}'s area-unit-limit clause: with Pridewater area 0 already at its
     * printed 4-unit cap, {@code legalCommands} must not offer a {@code Command.BuildUnit}
     * targeting that area — confirms {@code LegalCommandGenerator.legalBuildUnit}'s
     * decide-filtered offered set excludes it for free now that {@code decide} itself refuses an
     * over-limit area.
     */
    @Test
    void legalCommandsExcludesBuildUnitIntoAFullArea() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 3), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().noneMatch(command ->
                        command instanceof Command.BuildUnit build && build.areaIndex() == 0),
                "legalCommands must never offer BuildUnit into an area already at its printed unit limit: " + offered);
    }

    /**
     * Gap-fix regression, end to end through the real facade: {@code RuleId.BLG_BG_090}'s
     * "existing" requirement means a Mutalisk built by an earlier {@code Command.BuildUnit} within
     * this same order can't pay a Guardian's destroy-cost, even once it's genuinely sitting in
     * {@code state.units()} after {@code engine.reduce} applies that first build. Chains two real
     * {@code engine.reduce} calls — the scenario neither {@code DeciderTest} (single {@code decide}
     * calls) nor this class's other single-command tests exercise — then checks both layers: the
     * attempt itself is refused, and {@code legalCommands} never offers it in the first place.
     */
    @Test
    void aMutaliskBuiltEarlierInTheSameOrderCannotPayAGuardiansDestroyCost() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        CardId guardianAspect = techCardNamed(Faction.KERRIGAN, "Guardian Aspect");
        BaseId base = new BaseId(GameStateFixtures.KERRIGAN, 0);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1).plus(BuildingType.THIRD, 2),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.singleton(guardianAspect),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan)
                .base(base, GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        ResourceCardId kerriganMineral = new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 0);
        ResourceCardId kerriganGas = new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 1);
        ReduceResult buildMutaliskResult = engine.reduce(state, new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_MUTALISK, 0,
                new Payment(Map.of(kerriganMineral, 2, kerriganGas, 1)), Set.of(), false));
        ReduceResult.Reduced afterMutalisk = assertInstanceOf(ReduceResult.Reduced.class, buildMutaliskResult);
        UnitId mutalisk = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 0);

        ReduceResult buildGuardianResult = engine.reduce(afterMutalisk.state(), new Command.BuildUnit(
                GameStateFixtures.KERRIGAN, order, CatalogFixtures.ZERG_GUARDIAN, 0, new Payment(Map.of(kerriganGas, 1)),
                Set.of(mutalisk), false));
        ReduceResult.Refused refused = assertInstanceOf(ReduceResult.Refused.class, buildGuardianResult);
        assertEquals(
                new Rejection.InvalidTechRequiredUnitDestroyCost(CatalogFixtures.ZERG_MUTALISK, 1, RuleId.BLG_BG_090),
                refused.rejection());

        List<Command> offered = engine.legalCommands(afterMutalisk.state(), GameStateFixtures.KERRIGAN);
        assertTrue(offered.stream().noneMatch(command -> command instanceof Command.BuildUnit build
                        && build.unit().equals(CatalogFixtures.ZERG_GUARDIAN)),
                "legalCommands must never offer a Guardian build whose only destroy-cost candidate was built this same order: "
                        + offered);
    }

    /**
     * A real catalog technology card's {@code CardId}, addressed by printed name rather than a
     * hand-picked index — mirrors {@code DeciderTest#techCardNamed}.
     */
    private static CardId techCardNamed(Faction faction, String techName) {
        for (CardId id : CatalogFixtures.m1Stub().factionCardPool().get(faction)) {
            if (CatalogFixtures.m1Stub().cards().get(id) instanceof CardDef.TechnologyCard tech
                    && tech.techName().equals(techName)) {
                return id;
            }
        }
        throw new IllegalStateException("no such technology card in the catalog: " + techName);
    }

    // -- RuleId.SPO_BG_060: the special Build order's one-resource discount, as offered by legalCommands
    //    (sc-boardgame/ui-browser#9: the discount was implemented in decide but never enumerated here,
    //    so a client with nothing affordable at full price was shown no construction at all).

    private static final ResourceCardId KERRIGAN_PERMANENT_MINERAL =
            new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 0);

    /**
     * {@code RuleId.SPO_BG_060}: on a special Build order, {@code Command.BuildWorkers} is offered
     * twice — once at the printed one-mineral price ({@code useSpecialDiscount = false}), once
     * claiming the discount, which for a one-mineral cost means an entirely empty payment.
     */
    @Test
    void legalCommandsOffersBuildWorkersAtBothItsFullPriceAndItsSpecialDiscount() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = specialBuildFrameState(
                BuildStep.UNITS, order, kerriganWorkers(3, HashTreePMap.empty()), false);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.BuildWorkers(
                        GameStateFixtures.KERRIGAN, order, 1, new Payment(Map.of(KERRIGAN_PERMANENT_MINERAL, 1)), false)),
                "the full-price candidate must still be offered: " + offered);
        assertTrue(offered.contains(new Command.BuildWorkers(
                        GameStateFixtures.KERRIGAN, order, 1, new Payment(Map.of()), true)),
                "the discounted candidate must be offered too: " + offered);
    }

    /** {@code RuleId.SPO_BG_060}: the same two prices for {@code Command.BuildTransport}. */
    @Test
    void legalCommandsOffersBuildTransportAtBothItsFullPriceAndItsSpecialDiscount() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = specialBuildFrameState(
                BuildStep.UNITS, order, kerriganWorkers(3, HashTreePMap.empty()), false);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.BuildTransport(GameStateFixtures.KERRIGAN, order,
                        new RouteId(0), new Payment(Map.of(KERRIGAN_PERMANENT_MINERAL, 1)), false)),
                "the full-price candidate must still be offered: " + offered);
        assertTrue(offered.contains(new Command.BuildTransport(
                        GameStateFixtures.KERRIGAN, order, new RouteId(0), new Payment(Map.of()), true)),
                "the discounted candidate must be offered too: " + offered);
    }

    /** {@code RuleId.SPO_BG_060}: the same two prices for {@code Command.BuildUnit}. */
    @Test
    void legalCommandsOffersBuildUnitAtBothItsFullPriceAndItsSpecialDiscount() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = specialBuildFrameState(
                BuildStep.UNITS, order, kerriganWorkers(3, HashTreePMap.empty()), false);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.BuildUnit(GameStateFixtures.KERRIGAN, order,
                        CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(KERRIGAN_PERMANENT_MINERAL, 1)), Set.of(), false)),
                "the full-price candidate must still be offered: " + offered);
        assertTrue(offered.contains(new Command.BuildUnit(GameStateFixtures.KERRIGAN, order,
                        CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of()), Set.of(), true)),
                "the discounted candidate must be offered too: " + offered);
    }

    /**
     * {@code RuleId.SPO_BG_060}: the same two prices for {@code Command.BuildBase} — a two-mineral
     * cost, so the discounted candidate is a real one-worker payment rather than an empty one.
     */
    @Test
    void legalCommandsOffersBuildBaseAtBothItsFullPriceAndItsSpecialDiscount() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = specialBuildFrameState(
                BuildStep.BASE, order, kerriganWorkers(3, HashTreePMap.empty()), false);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.BuildBase(
                        GameStateFixtures.KERRIGAN, order, 0, new Payment(Map.of(KERRIGAN_PERMANENT_MINERAL, 2)), false)),
                "the full-price candidate must still be offered: " + offered);
        assertTrue(offered.contains(new Command.BuildBase(
                        GameStateFixtures.KERRIGAN, order, 0, new Payment(Map.of(KERRIGAN_PERMANENT_MINERAL, 1)), true)),
                "the discounted candidate must be offered too: " + offered);
    }

    /** {@code RuleId.SPO_BG_060}: the same two prices for {@code Command.PurchaseBuildingOrModule}. */
    @Test
    void legalCommandsOffersPurchaseBuildingOrModuleAtBothItsFullPriceAndItsSpecialDiscount() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = specialBuildFrameState(
                BuildStep.UPGRADES, order, kerriganWorkers(3, HashTreePMap.empty()), false);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        Command.PurchaseBuildingOrModule.Upgrade spawningPool2 =
                new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.ZERG_SPAWNING_POOL_2);
        assertTrue(offered.contains(new Command.PurchaseBuildingOrModule(GameStateFixtures.KERRIGAN, order,
                        spawningPool2, new Payment(Map.of(KERRIGAN_PERMANENT_MINERAL, 1)), false)),
                "the full-price candidate must still be offered: " + offered);
        assertTrue(offered.contains(new Command.PurchaseBuildingOrModule(
                        GameStateFixtures.KERRIGAN, order, spawningPool2, new Payment(Map.of()), true)),
                "the discounted candidate must be offered too: " + offered);
        Command.PurchaseBuildingOrModule.Upgrade research = new Command.PurchaseBuildingOrModule.Upgrade.Module(
                new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT));
        assertTrue(offered.contains(new Command.PurchaseBuildingOrModule(GameStateFixtures.KERRIGAN, order,
                        research, new Payment(Map.of(KERRIGAN_PERMANENT_MINERAL, 2)), false)),
                "a module's own full-price candidate must still be offered: " + offered);
        assertTrue(offered.contains(new Command.PurchaseBuildingOrModule(GameStateFixtures.KERRIGAN, order,
                        research, new Payment(Map.of(KERRIGAN_PERMANENT_MINERAL, 1)), true)),
                "a module's own discounted candidate must be offered too: " + offered);
    }

    /**
     * {@code RuleId.SPO_BG_060}: the discount is a special-Build capability, so an ordinary Build
     * order's construction commands are never offered claiming it — {@code decide} would refuse
     * every one of them with {@code Rejection.NotASpecialOrder}.
     */
    @Test
    void legalCommandsNeverOffersADiscountedConstructionOnAnOrdinaryOrder() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = specialBuildFrameState(
                BuildStep.UNITS, order, kerriganWorkers(3, HashTreePMap.empty()), false);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().anyMatch(command -> command instanceof Command.BuildWorkers),
                "the ordinary full-price candidates are still offered: " + offered);
        assertTrue(offered.stream().noneMatch(EngineTest::claimsTheSpecialDiscount),
                "no construction command may claim the discount on an ordinary order: " + offered);
    }

    /**
     * {@code RuleId.SPO_BG_060}: at most one discount per special order — once {@code
     * Frame.BuildFrame.specialDiscountUsed} is set, nothing is offered claiming it again.
     */
    @Test
    void legalCommandsNeverOffersADiscountedConstructionOnceTheSpecialDiscountIsUsed() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = specialBuildFrameState(
                BuildStep.UNITS, order, kerriganWorkers(3, HashTreePMap.empty()), true);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().anyMatch(command -> command instanceof Command.BuildWorkers),
                "the full-price candidates are unaffected by the spent discount: " + offered);
        assertTrue(offered.stream().noneMatch(EngineTest::claimsTheSpecialDiscount),
                "this order's one discount is already spent: " + offered);
    }

    /**
     * sc-boardgame/ui-browser#9, reproduced: the reporting player held a special Build order but
     * every mineral he could reach was already fully worked, so nothing costing a mineral was
     * affordable at its printed price and {@code legalCommands} offered him no construction at all.
     * With {@code RuleId.SPO_BG_060} enumerated, the one-mineral unit discounts to nothing and is
     * offered — and {@code reduce} accepts the offered command verbatim, the standing
     * "everything offered is accepted" property.
     */
    @Test
    void legalCommandsOffersTheUnitThatIsAffordableOnlyBecauseOfTheSpecialDiscount() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = specialBuildFrameState(BuildStep.UNITS, order,
                kerriganWorkers(2, HashTreePMap.singleton(KERRIGAN_PERMANENT_MINERAL, 4)), false);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().noneMatch(command -> command instanceof Command.BuildUnit build
                        && build.unit().equals(CatalogFixtures.ZERG_ZERGLING)
                        && !build.useSpecialDiscount()),
                "the printed one-mineral price is unaffordable — that mineral card is fully worked: " + offered);
        Command discounted = new Command.BuildUnit(GameStateFixtures.KERRIGAN, order,
                CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of()), Set.of(), true);
        assertTrue(offered.contains(discounted),
                "the discount makes the one-mineral unit free, so it must be offered: " + offered);
        assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, discounted),
                "every command legalCommands offers must be accepted by reduce");
    }

    /** Whether {@code command} is one of the five construction commands claiming {@code SPO-BG-060}'s discount. */
    private static boolean claimsTheSpecialDiscount(Command command) {
        return switch (command) {
            case Command.BuildWorkers build -> build.useSpecialDiscount();
            case Command.BuildTransport build -> build.useSpecialDiscount();
            case Command.BuildUnit build -> build.useSpecialDiscount();
            case Command.BuildBase build -> build.useSpecialDiscount();
            case Command.PurchaseBuildingOrModule purchase -> purchase.useSpecialDiscount();
            default -> false;
        };
    }

    /** Kerrigan with her level-1 first building, {@code available} free workers and {@code working} already placed. */
    private static Player kerriganWorkers(int available, PMap<ResourceCardId, Integer> working) {
        return new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(available, 0, working), HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(), TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * A Build order open at {@code step} on Pridewater — one friendly Zergling in area 0 (so a base
     * and a unit are both placeable there) and one route out to Tarsonis (so a transport is).
     * Raynor gets a bare {@link #minimalPlayer} entry because {@code legalPassBuildSteps} tries
     * closing the order, whose Regrouping cascade reads every seated player.
     */
    private static GameState specialBuildFrameState(
            BuildStep step, OrderId order, Player player, boolean specialDiscountUsed) {
        return specialBuildFrameState(step, order, player, specialDiscountUsed, Map.of());
    }

    /**
     * The same board, plus one Resource card per {@code ownedCards} entry — owned by Kerrigan, its
     * area set to that entry's {@link Depletion}. The force-mining cases below need real area cards
     * to force mine; every other case gets by on her two permanent resources alone.
     */
    private static GameState specialBuildFrameState(
            BuildStep step, OrderId order, Player player, boolean specialDiscountUsed,
            Map<ResourceCardId.AreaResourceCardId, Depletion> ownedCards) {
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .route(new RouteId(0), new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .player(player)
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0),
                        GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(step, order, GameStateFixtures.PRIDEWATER, 0, false, false, false,
                                specialDiscountUsed, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER);
        if (step != BuildStep.BASE) {
            // RuleId.BLD_BG_040/BLD_BG_130: every step but BASE needs a real friendly base present
            // (BuildStep.BASE's own reachability/legality is exactly "a unit but no base yet").
            builder.base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 0);
        }
        ownedCards.forEach((card, depletion) -> builder
                .resourceCard(card, GameStateFixtures.KERRIGAN)
                .depleteArea(card.planet(), card.areaIndex(), depletion));
        return builder.build();
    }

    // -- RuleId.RES_BG_070…RuleId.RES_BG_100 / RuleId.CORE_BG_130 / RuleId.CORE_BG_140: force mining,
    //    as offered by legalCommands (sc-boardgame/ui-browser#9's second half: depletion was fully
    //    implemented in decide/apply but never enumerated, so a client that submits offered
    //    candidates verbatim could never force mine and was shown nothing to build at all).

    /** Pridewater's area 2 Resource card: mineral, printed capacity 1 — the smallest one to fill. */
    private static final ResourceCardId.AreaResourceCardId PRIDEWATER_MINERAL =
            new ResourceCardId.AreaResourceCardId(GameStateFixtures.PRIDEWATER, 2);

    /** Tarsonis's area 2 Resource card: mineral, printed capacity 2 — a second card to spread across. */
    private static final ResourceCardId.AreaResourceCardId TARSONIS_MINERAL =
            new ResourceCardId.AreaResourceCardId(GameStateFixtures.TARSONIS, 2);

    /**
     * {@code RuleId.RES_BG_070}/{@code RuleId.RES_BG_080}/{@code RuleId.CORE_BG_140}: with every
     * mineral Kerrigan can reach already fully worked, the one-mineral Zergling is unaffordable at
     * ordinary capacity — so {@code legalCommands} offers it paid by one worker beyond an area
     * card's capacity, {@code reduce} accepts that command verbatim, and the area flips to
     * {@code Depletion.PARTIALLY_DEPLETED}.
     */
    @Test
    void legalCommandsOffersAForceMinedPaymentForAnOtherwiseUnaffordableUnit() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = specialBuildFrameState(BuildStep.UNITS, order,
                kerriganWorkers(3, HashTreePMap.<ResourceCardId, Integer>empty()
                        .plus(KERRIGAN_PERMANENT_MINERAL, 4).plus(PRIDEWATER_MINERAL, 1)),
                false, Map.of(PRIDEWATER_MINERAL, Depletion.NONE));

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        Command forceMined = new Command.BuildUnit(GameStateFixtures.KERRIGAN, order,
                CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(PRIDEWATER_MINERAL, 1)), Set.of(), false);
        assertTrue(offered.contains(forceMined),
                "the only way to pay the printed price is to force mine, so that is what must be offered: " + offered);
        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, forceMined),
                "every command legalCommands offers must be accepted by reduce");
        assertEquals(Depletion.PARTIALLY_DEPLETED,
                reduced.state().planets().get(GameStateFixtures.PRIDEWATER).depletion().get(2),
                "one worker beyond capacity partially depletes the area (RuleId.CORE_BG_140)");
    }

    /**
     * {@code RuleId.RES_BG_060}: a permanent resource can never be force mined, so a fully worked
     * one leaves nothing offerable at all — {@code legalCommands} must not paper over that by
     * offering a payment beyond its capacity, which {@code decide} would refuse.
     */
    @Test
    void legalCommandsNeverForceMinesAPermanentResource() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = specialBuildFrameState(BuildStep.UNITS, order,
                kerriganWorkers(3, HashTreePMap.singleton(KERRIGAN_PERMANENT_MINERAL, 4)), false);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().noneMatch(command ->
                        paymentOf(command).containsKey(KERRIGAN_PERMANENT_MINERAL)),
                "her permanent mineral is fully worked and can never be force mined: " + offered);
        assertTrue(offered.stream().noneMatch(command -> command instanceof Command.BuildWorkers),
                "nothing costing a mineral is affordable, and no force mine can fix that: " + offered);
    }

    /**
     * {@code RuleId.CORE_BG_130}: a fully-depleted area is barren for the rest of the game — its
     * card takes no worker at all, force mined or not.
     */
    @Test
    void legalCommandsNeverForceMinesAFullyDepletedCard() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = specialBuildFrameState(BuildStep.UNITS, order,
                kerriganWorkers(3, HashTreePMap.singleton(KERRIGAN_PERMANENT_MINERAL, 4)),
                false, Map.of(PRIDEWATER_MINERAL, Depletion.FULLY_DEPLETED));

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().noneMatch(command -> paymentOf(command).containsKey(PRIDEWATER_MINERAL)),
                "the area is barren — no payment may name its card: " + offered);
        assertTrue(offered.stream().noneMatch(command -> command instanceof Command.BuildWorkers),
                "with her permanent mineral worked out and that area barren, nothing is affordable: " + offered);
    }

    /**
     * {@code RuleId.RES_BG_090}/{@code RuleId.CORE_BG_130}: force mining an already
     * partially-depleted card again is legal and offered — and {@code reduce} accepting the offered
     * command removes the card from the game, flips the area to {@code Depletion.FULLY_DEPLETED},
     * and moves every worker on it to the unavailable pool.
     */
    @Test
    void legalCommandsOffersTheSecondForceMineOfAPartiallyDepletedCard() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = specialBuildFrameState(BuildStep.UNITS, order,
                kerriganWorkers(3, HashTreePMap.<ResourceCardId, Integer>empty()
                        .plus(KERRIGAN_PERMANENT_MINERAL, 4).plus(PRIDEWATER_MINERAL, 1)),
                false, Map.of(PRIDEWATER_MINERAL, Depletion.PARTIALLY_DEPLETED));

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        Command forceMined = new Command.BuildUnit(GameStateFixtures.KERRIGAN, order,
                CatalogFixtures.ZERG_ZERGLING, 0, new Payment(Map.of(PRIDEWATER_MINERAL, 1)), Set.of(), false);
        assertTrue(offered.contains(forceMined), "a partially-depleted card may still be force mined once: " + offered);
        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, forceMined),
                "every command legalCommands offers must be accepted by reduce");
        assertEquals(Depletion.FULLY_DEPLETED,
                reduced.state().planets().get(GameStateFixtures.PRIDEWATER).depletion().get(2));
        assertFalse(reduced.state().resourceCards().containsKey(PRIDEWATER_MINERAL),
                "RuleId.CORE_BG_130 removes the card from the game");
        assertEquals(2, reduced.state().players().get(GameStateFixtures.KERRIGAN).workerPool().unavailable(),
                "both workers on the removed card become unavailable");
    }

    /**
     * {@code RuleId.RES_BG_100}: both force mines may land in one command when there is nowhere
     * else to put them — a two-mineral base paid entirely by two workers beyond one card's
     * capacity, fully depleting it on the spot.
     */
    @Test
    void legalCommandsOffersBothForceMinesInOneCommandWhenOneCardIsAllThereIs() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = specialBuildFrameState(BuildStep.BASE, order,
                kerriganWorkers(3, HashTreePMap.<ResourceCardId, Integer>empty()
                        .plus(KERRIGAN_PERMANENT_MINERAL, 4).plus(PRIDEWATER_MINERAL, 1)),
                false, Map.of(PRIDEWATER_MINERAL, Depletion.NONE));

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        Command forceMined = new Command.BuildBase(
                GameStateFixtures.KERRIGAN, order, 0, new Payment(Map.of(PRIDEWATER_MINERAL, 2)), false);
        assertTrue(offered.contains(forceMined),
                "two workers beyond capacity pay the base's two minerals: " + offered);
        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, forceMined),
                "every command legalCommands offers must be accepted by reduce");
        assertEquals(Depletion.FULLY_DEPLETED,
                reduced.state().planets().get(GameStateFixtures.PRIDEWATER).depletion().get(2));
    }

    /**
     * {@code RuleId.RES_BG_080}/{@code RuleId.RES_BG_090}: the offered force mine is the least
     * destructive one available — with two fully worked cards to choose from, the two minerals a
     * base costs are taken as one first force mine from each (both cards survive, partially
     * depleted) rather than twice from either (which would remove that card from the game).
     */
    @Test
    void legalCommandsSpreadsAForceMinedPaymentRatherThanFullyDepletingOneCard() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = specialBuildFrameState(BuildStep.BASE, order,
                kerriganWorkers(3, HashTreePMap.<ResourceCardId, Integer>empty()
                        .plus(KERRIGAN_PERMANENT_MINERAL, 4).plus(PRIDEWATER_MINERAL, 1).plus(TARSONIS_MINERAL, 2)),
                false, Map.of(PRIDEWATER_MINERAL, Depletion.NONE, TARSONIS_MINERAL, Depletion.NONE));

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.BuildBase(GameStateFixtures.KERRIGAN, order, 0, new Payment(Map.of(PRIDEWATER_MINERAL, 1, TARSONIS_MINERAL, 1)), false)),
                "one force mine from each card leaves both of them in the game: " + offered);
        assertTrue(offered.stream().noneMatch(command -> paymentOf(command).entrySet().stream()
                        .anyMatch(entry -> entry.getValue() > 1)),
                "no card may be force mined twice while another can still take a first one: " + offered);
    }

    /**
     * {@code RuleId.SPO_BG_060} × {@code RuleId.RES_BG_070}: the two prices {@link
     * LegalCommandGenerator}'s {@code pricings} offers fall back to force mining independently. Here
     * the base's full two minerals need a force mine on top of her last free permanent worker, while
     * the special order's discount brings it down to that one worker alone — so both are offered,
     * and the discounted one depletes nothing.
     */
    @Test
    void legalCommandsForceMinesTheFullPriceWhileTheSpecialDiscountedPriceStillNeedsNoDepletion() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = specialBuildFrameState(BuildStep.BASE, order,
                kerriganWorkers(3, HashTreePMap.<ResourceCardId, Integer>empty()
                        .plus(KERRIGAN_PERMANENT_MINERAL, 3).plus(PRIDEWATER_MINERAL, 1)),
                false, Map.of(PRIDEWATER_MINERAL, Depletion.NONE));

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        Command fullPrice = new Command.BuildBase(GameStateFixtures.KERRIGAN, order, 0, new Payment(Map.of(KERRIGAN_PERMANENT_MINERAL, 1, PRIDEWATER_MINERAL, 1)), false);
        assertTrue(offered.contains(fullPrice),
                "the full price is payable only by force mining the area card: " + offered);
        assertTrue(offered.contains(new Command.BuildBase(
                        GameStateFixtures.KERRIGAN, order, 0, new Payment(Map.of(KERRIGAN_PERMANENT_MINERAL, 1)), true)),
                "the discounted price still fits inside ordinary capacity, so it force mines nothing: " + offered);
        assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, fullPrice),
                "every command legalCommands offers must be accepted by reduce");
    }

    /** The worker payment of whichever construction command {@code command} is, or an empty map for anything else. */
    private static Map<ResourceCardId, Integer> paymentOf(Command command) {
        return switch (command) {
            case Command.BuildWorkers build -> build.payment().workers();
            case Command.BuildTransport build -> build.payment().workers();
            case Command.BuildUnit build -> build.payment().workers();
            case Command.BuildBase build -> build.payment().workers();
            case Command.PurchaseBuildingOrModule purchase -> purchase.payment().workers();
            case Command.PurchaseTechnology purchase -> purchase.payment().workers();
            default -> Map.of();
        };
    }

    /**
     * {@code RuleId.UNIT_BG_050} (gap-fix, docs/plans/gap-fix-component-count-limits-plan.md Step
     * 1): with Kerrigan already at Zerg's printed 15-worker component cap, {@code legalCommands}
     * must not offer {@code Command.BuildWorkers} at all — {@code LegalCommandGenerator
     * .legalBuildWorkers}'s decide-filtered offered set excludes it for free now that {@code
     * decide} itself refuses an over-cap worker build, the same mechanism {@link
     * #legalCommandsExcludesBuildUnitIntoAFullArea} already proves for the area-unit-limit case.
     */
    @Test
    void legalCommandsExcludesBuildWorkersAtTheComponentLimit() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(15, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan)
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().noneMatch(command -> command instanceof Command.BuildWorkers),
                "legalCommands must never offer BuildWorkers once the player is already at the printed component cap: " + offered);
    }

    /**
     * {@code RuleId.UNIT_BG_050} (gap-fix Step 2, docs/plans/gap-fix-component-count-limits-plan.md):
     * with Kerrigan already at the Zergling's printed 9-figure component cap (spread across
     * Pridewater's three areas so no single area's own {@code BLD-BG-110} cap is the reason),
     * {@code legalCommands} must not offer {@code Command.BuildUnit} for that type in any area.
     */
    @Test
    void legalCommandsExcludesBuildUnitAtTheComponentLimit() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(kerrigan)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, GameStateFixtures.PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER);
        int index = 0;
        for (int areaIndex : new int[] {0, 0, 0, 0, 1, 1, 1, 1, 2}) {
            builder.unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, index++),
                    GameStateFixtures.PRIDEWATER, areaIndex);
        }
        GameState state = builder.build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().noneMatch(command ->
                        command instanceof Command.BuildUnit build && build.unit().equals(CatalogFixtures.ZERG_ZERGLING)),
                "legalCommands must never offer BuildUnit for a type already at its printed component cap: " + offered);
    }

    /**
     * {@code RuleId.MOB_BG_010}/{@code MOB_BG_020} (M7.1): once a Mobilize order's {@code
     * Frame.MobilizeFrame} is open, {@code Command.MoveUnit} (one per unit Kerrigan controls on
     * the active planet, per legal destination area) and {@code Command.PassMobilizeStep} are
     * offered instead of any order-level command — mirrors {@link
     * #legalCommandsOffersOnlyPassBuildStepWhileABuildFrameIsOpen} exactly.
     */
    @Test
    void legalCommandsOffersMoveUnitAndPassMobilizeStepWhileAMobilizeFrameIsOpen() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.PassMobilizeStep(GameStateFixtures.KERRIGAN, order)));
        assertTrue(offered.contains(new Command.MoveUnit(
                        GameStateFixtures.KERRIGAN, order, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), 1)),
                "Kerrigan's own zergling on PRIDEWATER may move to another friendly-or-empty area: " + offered);
        assertTrue(offered.stream().noneMatch(command ->
                        command instanceof Command.RevealOrder
                                || command instanceof Command.ExecuteOrder
                                || command instanceof Command.TakeEventCardOption),
                "order-level commands must not be offered while a MobilizeFrame is open: " + offered);
    }

    /**
     * {@code RuleId.MOB_BG_040}/{@code RuleId.MOB_BG_070} (M7.2): once a friendly transport sits on
     * a route connecting the open {@code Frame.MobilizeFrame}'s active planet to another planet,
     * {@code Command.TransportUnit} is offered for each of Kerrigan's own units sitting there, per
     * legal destination area — proving {@link LegalCommandGenerator}'s new cross-product is wired
     * into the same {@code decide} predicate every other offered command already goes through.
     */
    @Test
    void legalCommandsOffersTransportUnitOnceAFriendlyTransportConnectsAnAdjacentPlanet() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        RouteId route = new RouteId(0);
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .route(route,
                        new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .transport(new TransportId(GameStateFixtures.KERRIGAN, 0), route)
                .unit(zergling, GameStateFixtures.TARSONIS, 0)
                .stack(
                        new Frame.MobilizeFrame(order, GameStateFixtures.PRIDEWATER),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.TransportUnit(GameStateFixtures.KERRIGAN, order, zergling, route, 0)),
                "Kerrigan's zergling on TARSONIS may transport onto the active planet: " + offered);
    }

    /**
     * {@code RuleId.MOB_BG_060}/{@code RuleId.MOB_BG_090} (M7.3): once an enemy area exists on the
     * open {@code Frame.MobilizeFrame}'s active planet, {@code Command.MoveUnit} into it is offered
     * too — proving {@link LegalCommandGenerator}'s existing area cross-product (which always tries
     * every area, per its own Javadoc) now includes a destination {@code decide} used to refuse
     * before M7.3.
     */
    @Test
    void legalCommandsOffersMoveUnitIntoAnEnemyArea() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(zergling, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 1)
                .stack(
                        new Frame.MobilizeFrame(order, GameStateFixtures.PRIDEWATER),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.MoveUnit(GameStateFixtures.KERRIGAN, order, zergling, 1)),
                "Kerrigan's zergling may move into Raynor's area, up to the limit plus two: " + offered);
    }

    /**
     * {@code RuleId.MOB_BG_130} (Terran Liftoff, M7 standalone fix): once a Mobilize order's
     * {@code Frame.MobilizeFrame} is open for a Terran player who has a base on the active planet,
     * {@code Command.LiftBase} is offered into every genuinely friendly area — proving {@link
     * LegalCommandGenerator}'s base/area cross-product reaches {@code decide} the same way {@code
     * legalMoveUnits}'s own already does.
     */
    @Test
    void legalCommandsOffersLiftBaseForATerranBaseOnTheActivePlanet() {
        OrderId order = new OrderId(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, false, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        BaseId raynorBase = new BaseId(GameStateFixtures.RAYNOR, 0);
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.RAYNOR)
                .turnOrder(GameStateFixtures.RAYNOR)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .base(raynorBase, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 1)
                .stack(
                        new Frame.MobilizeFrame(order, GameStateFixtures.PRIDEWATER),
                        new Frame.ExecutionFrame(GameStateFixtures.RAYNOR, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.RAYNOR);

        assertTrue(offered.contains(new Command.LiftBase(GameStateFixtures.RAYNOR, order, raynorBase, 1)),
                "Raynor's base may lift off into his own friendly area 1: " + offered);
        assertTrue(offered.contains(new Command.LiftBase(GameStateFixtures.RAYNOR, order, raynorBase, 0)),
                "lifting into the base's own current area is a legal no-op: " + offered);
        assertFalse(offered.contains(new Command.LiftBase(GameStateFixtures.RAYNOR, order, raynorBase, 2)),
                "area 2 is empty, not genuinely friendly: " + offered);
    }

    /**
     * {@code RuleId.CBT_BG_040}/{@code RuleId.CBT_BG_050} (M8.3, Step 4): with Kerrigan fielding two
     * unpaired units against Raynor's one in the contested area, {@code Command.PairSkirmish} is
     * offered once per Kerrigan unit (each against Raynor's sole unit — {@code
     * BattleQuery.unpairedUnits} keeps the O(N×M) space Finding 8 requires) and {@code
     * Command.ConfirmArrangement} is withheld until the pairing is maximal. Pairing one skirmish
     * through the real facade shrinks the offered {@code PairSkirmish} set to nothing (both
     * players' unpaired pools are now empty) and makes {@code ConfirmArrangement}/{@code
     * UnpairSkirmish} appear — proving the incremental revise-then-confirm shape end to end.
     */
    @Test
    void legalCommandsOffersPairSkirmishAndConfirmArrangementDuringStepFour() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId zergling0 = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId zergling1 = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(zergling0, GameStateFixtures.PRIDEWATER, 0)
                .unit(zergling1, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.ESTABLISH_SKIRMISHES, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> beforePairing = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        assertTrue(beforePairing.contains(new Command.PairSkirmish(GameStateFixtures.KERRIGAN, order, zergling0, marine)));
        assertTrue(beforePairing.contains(new Command.PairSkirmish(GameStateFixtures.KERRIGAN, order, zergling1, marine)));
        assertFalse(beforePairing.contains(new Command.ConfirmArrangement(GameStateFixtures.KERRIGAN, order)),
                "arrangement isn't maximal yet: " + beforePairing);

        GameState afterPair = reduced(engine.reduce(
                state, new Command.PairSkirmish(GameStateFixtures.KERRIGAN, order, zergling0, marine)));
        List<Command> afterPairing = engine.legalCommands(afterPair, GameStateFixtures.KERRIGAN);
        assertTrue(afterPairing.stream().noneMatch(command -> command instanceof Command.PairSkirmish),
                "both players' unpaired pools are now empty: " + afterPairing);
        assertTrue(afterPairing.contains(new Command.UnpairSkirmish(GameStateFixtures.KERRIGAN, order, 0)));
        assertTrue(afterPairing.contains(new Command.ConfirmArrangement(GameStateFixtures.KERRIGAN, order)),
                "the pairing is now maximal: " + afterPairing);
    }

    /**
     * {@code RuleId.BTL_BG_030} (M9.5, Step 2): with the attacker (Kerrigan, Zerg) awaited and
     * owning Consume, {@code legalCommands} offers his own {@code Command.
     * PassStartOfBattleAbilities} unconditionally and {@code Command.UseConsume} twice — once
     * destroying his own Defiler (the unit present in the contested area) and once destroying a
     * worker instead ({@code Optional.empty()}) — since Consume's own printed condition (a Defiler
     * present) holds. Raynor, not yet awaited, is offered neither.
     */
    @Test
    void legalCommandsOffersUseConsumeAndPassStartOfBattleAbilitiesDuringStepTwo() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId defiler = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_DEFILER, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        CardId consumeCard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.OVERMIND).stream()
                .filter(id -> CatalogFixtures.m1Stub().cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals("Consume"))
                .findFirst().orElseThrow();
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(1, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(new CardId(9601), new CardId(9602), new CardId(9603))),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.singleton(consumeCard), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(defiler, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.START_OF_BATTLE_ABILITIES, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> kerriganOffered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        assertTrue(kerriganOffered.contains(new Command.PassStartOfBattleAbilities(GameStateFixtures.KERRIGAN, order)));
        assertTrue(kerriganOffered.contains(
                new Command.UseConsume(GameStateFixtures.KERRIGAN, order, consumeCard, Optional.of(defiler))));
        assertTrue(kerriganOffered.contains(
                new Command.UseConsume(GameStateFixtures.KERRIGAN, order, consumeCard, Optional.empty())));

        List<Command> raynorOffered = engine.legalCommands(state, GameStateFixtures.RAYNOR);
        assertTrue(raynorOffered.stream().noneMatch(command ->
                        command instanceof Command.PassStartOfBattleAbilities || command instanceof Command.UseConsume),
                "Raynor isn't awaited yet: " + raynorOffered);
    }

    /**
     * {@code RuleId.BTL_BG_030} (M9.5, Step 2, M9.8's own {@code legalCommands} coverage for {@code
     * Command.UseStartOfBattleAbility} itself — {@link
     * #legalCommandsOffersUseConsumeAndPassStartOfBattleAbilitiesDuringStepTwo} above only exercises
     * {@code Command.UseConsume}): Raynor's own Scanner Sweep (a free play-area technology, {@code
     * Ability.GrantsBattleWideDetectorForCardReturn}) is offered with an empty payment the instant
     * he's awaited; Kerrigan, not yet awaited, is offered nothing.
     */
    @Test
    void legalCommandsOffersUseStartOfBattleAbilityDuringStepTwo() {
        OrderId order = new OrderId(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, false, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        CardId scannerSweepCard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).stream()
                .filter(id -> CatalogFixtures.m1Stub().cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals("Scanner Sweep"))
                .findFirst().orElseThrow();
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.singleton(scannerSweepCard), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.RAYNOR)
                .turnOrder(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN)
                .player(raynorPlayer)
                .player(kerriganPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .unit(zergling, GameStateFixtures.PRIDEWATER, 0)
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.START_OF_BATTLE_ABILITIES, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(GameStateFixtures.RAYNOR, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> raynorOffered = engine.legalCommands(state, GameStateFixtures.RAYNOR);
        assertTrue(raynorOffered.contains(
                new Command.UseStartOfBattleAbility(GameStateFixtures.RAYNOR, order, scannerSweepCard, new Payment(Map.of()))));

        List<Command> kerriganOffered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        assertTrue(kerriganOffered.stream().noneMatch(command -> command instanceof Command.UseStartOfBattleAbility),
                "Kerrigan isn't awaited yet: " + kerriganOffered);
    }

    /**
     * (M11.1, Step 2): with the attacker (Raynor) awaited and owning Flawless Defense Plan and
     * Retreat in his own play area, {@code legalCommands} offers {@code Command.
     * UseEventCardStartOfBattleAbility} for the former and {@code Command.UseRetreatEventCard} for
     * the latter (area 1, the only other area on the fixture's own two-area planet); the defender,
     * not yet awaited, is offered neither.
     */
    @Test
    void legalCommandsOffersUseEventCardStartOfBattleAbilityAndUseRetreatEventCardDuringStepTwo() {
        OrderId order = new OrderId(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, false, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        EventCardId flawlessDefensePlan = eventCardNamed("Flawless Defense Plan");
        EventCardId retreatCard = eventCardNamed("Retreat");
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(new CardId(9701)), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.RAYNOR)
                .turnOrder(GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN)
                .player(raynorPlayer)
                .player(kerriganPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .unit(zergling, GameStateFixtures.PRIDEWATER, 0)
                .eventCard(flawlessDefensePlan, new EventCardLocation.InPlayArea(GameStateFixtures.RAYNOR))
                .eventCard(retreatCard, new EventCardLocation.InPlayArea(GameStateFixtures.RAYNOR))
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.START_OF_BATTLE_ABILITIES, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.RAYNOR, GameStateFixtures.KERRIGAN)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(GameStateFixtures.RAYNOR, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> raynorOffered = engine.legalCommands(state, GameStateFixtures.RAYNOR);
        assertTrue(raynorOffered.contains(new Command.UseEventCardStartOfBattleAbility(
                GameStateFixtures.RAYNOR, order, flawlessDefensePlan)));
        assertTrue(raynorOffered.contains(
                new Command.UseRetreatEventCard(GameStateFixtures.RAYNOR, order, retreatCard, 1, List.of(marine))));

        List<Command> kerriganOffered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        assertTrue(kerriganOffered.stream().noneMatch(command ->
                        command instanceof Command.UseEventCardStartOfBattleAbility
                                || command instanceof Command.UseRetreatEventCard),
                "Kerrigan isn't awaited yet: " + kerriganOffered);
    }

    /**
     * {@code RuleId.UNIT_BW_015} (ui-browser#97): a Retreat card is never offered into a
     * flying-only area for an all-ground stack — on Hydrax, only area 0 (any units) remains once
     * area 2 is the contested one and areas 1 and 3 are flying-only.
     */
    @Test
    void legalCommandsNeverOfferARetreatCardIntoAFlyingOnlyAreaForGroundUnits() {
        PlanetId hydrax = new PlanetId(CatalogFixtures.HYDRAX.name());
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId hydralisk = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_HYDRALISK, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        EventCardId retreatCard = eventCardNamed("Retreat");
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(raynorPlayer)
                .player(kerriganPlayer)
                .planet(hydrax, 4)
                .unit(hydralisk, hydrax, 2)
                .unit(marine, hydrax, 2)
                .eventCard(retreatCard, new EventCardLocation.InPlayArea(GameStateFixtures.KERRIGAN))
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.START_OF_BATTLE_ABILITIES, order, hydrax, 2,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, hydrax)
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN).stream()
                .filter(command -> command instanceof Command.UseRetreatEventCard)
                .toList();
        assertEquals(
                List.of(new Command.UseRetreatEventCard(
                        GameStateFixtures.KERRIGAN, order, retreatCard, 0, List.of(hydralisk))),
                offered);
    }

    /**
     * M11.1's own exit criterion, through the real {@link Engine} facade: the attacker (Kerrigan)
     * plays Advanced Reconnaissance during Step 2, forcing the defender to place his own Combat
     * cards first and face-up in Step 6 ({@code Frame.BattleFrame.mustPlayCardsFirstFaceUp}); the
     * defender (Raynor) then plays Flawless Defense Plan, gaining a whole-battle +2 health bonus
     * ({@code Frame.BattleFrame.battleWideBonus}) — closing Step 2 and auto-advancing straight
     * through Step 3's draw into Step 4, since both sides' own draw piles hold exactly enough cards.
     */
    @Test
    void advancedReconnaissanceAndFlawlessDefensePlanResolveThroughTheEngineFacade() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        EventCardId advancedReconnaissance = eventCardNamed("Advanced Reconnaissance");
        EventCardId flawlessDefensePlan = eventCardNamed("Flawless Defense Plan");

        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(new CardId(9710), new CardId(9711), new CardId(9712))),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(new CardId(9713)),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(zergling, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .eventCard(advancedReconnaissance, new EventCardLocation.InPlayArea(GameStateFixtures.KERRIGAN))
                .eventCard(flawlessDefensePlan, new EventCardLocation.InPlayArea(GameStateFixtures.RAYNOR))
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.START_OF_BATTLE_ABILITIES, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        GameState afterAttacker = reduced(engine.reduce(state, new Command.UseEventCardStartOfBattleAbility(
                GameStateFixtures.KERRIGAN, order, advancedReconnaissance)));
        Frame.BattleFrame frameAfterAttacker = (Frame.BattleFrame) afterAttacker.flow().stack().get(0);
        assertEquals(Optional.of(BattleSide.DEFENDER), frameAfterAttacker.mustPlayCardsFirstFaceUp());
        assertEquals(Optional.of(BattleSide.DEFENDER), frameAfterAttacker.awaiting());
        assertInstanceOf(
                EventCardLocation.Discarded.class, afterAttacker.eventCards().get(advancedReconnaissance).location());

        GameState afterDefender = reduced(engine.reduce(afterAttacker, new Command.UseEventCardStartOfBattleAbility(
                GameStateFixtures.RAYNOR, order, flawlessDefensePlan)));
        Frame.BattleFrame frameAfterDefender = (Frame.BattleFrame) afterDefender.flow().stack().get(0);
        assertEquals(
                new Ability.GrantsBattleWideBonus(0, 2), frameAfterDefender.battleWideBonus().get(BattleSide.DEFENDER));
        assertEquals(BattleStep.ESTABLISH_SKIRMISHES, frameAfterDefender.step());
    }

    /**
     * Gap-fix regression (see {@code docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md}),
     * through the real {@link Engine} facade: the defender (Raynor) discards a guard token for its
     * +2 health, which does not close Step 2 or consume the shared {@code BTL-BG-030} slot — proved
     * by a second attempt, Flawless Defense Plan, being refused for {@code DEF-BW-060}'s own
     * "may not be combined with any other health-bonus ability" rather than succeeding and silently
     * stacking to +4.
     */
    @Test
    void guardTokenThenFlawlessDefensePlanIsRefusedThroughTheEngineFacade() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        EventCardId flawlessDefensePlan = eventCardNamed("Flawless Defense Plan");
        GuardTokenId guardToken = new GuardTokenId(GameStateFixtures.RAYNOR, 0);

        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(zergling, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .eventCard(flawlessDefensePlan, new EventCardLocation.InPlayArea(GameStateFixtures.RAYNOR))
                .guardToken(guardToken, GameStateFixtures.PRIDEWATER, 0)
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.START_OF_BATTLE_ABILITIES, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                                .withAwaiting(Optional.of(BattleSide.DEFENDER)),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        GameState afterGuardToken = reduced(
                engine.reduce(state, new Command.UseGuardToken(GameStateFixtures.RAYNOR, order, guardToken)));
        Frame.BattleFrame frameAfterGuardToken = (Frame.BattleFrame) afterGuardToken.flow().stack().get(0);
        assertEquals(BattleStep.START_OF_BATTLE_ABILITIES, frameAfterGuardToken.step());
        assertEquals(Optional.of(BattleSide.DEFENDER), frameAfterGuardToken.awaiting());
        assertTrue(frameAfterGuardToken.guardTokenHealthBonus().contains(BattleSide.DEFENDER));

        ReduceResult refused = engine.reduce(afterGuardToken, new Command.UseEventCardStartOfBattleAbility(
                GameStateFixtures.RAYNOR, order, flawlessDefensePlan));
        ReduceResult.Refused refusedResult = assertInstanceOf(ReduceResult.Refused.class, refused);
        assertEquals(new Rejection.HealthBonusAlreadyGranted(RuleId.DEF_BW_060), refusedResult.rejection());
    }

    /**
     * M11.1's own Retreat exit criterion, through the real {@link Engine} facade: the attacker
     * discards his own Retreat card before Step 3's draw ever happens, moving his own unit to a
     * friendly area and popping the {@code Frame.BattleFrame} entirely (the order returns to the
     * planet).
     */
    @Test
    void retreatEventCardCancelsTheBattleThroughTheEngineFacade() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId otherOrder = new OrderId(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, false, 0);
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        EventCardId retreatCard = eventCardNamed("Retreat");

        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(new CardId(9720)),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(zergling, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .eventCard(retreatCard, new EventCardLocation.InPlayArea(GameStateFixtures.KERRIGAN))
                .order(otherOrder, GameStateFixtures.PRIDEWATER)
                .order(order, GameStateFixtures.PRIDEWATER)
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.START_OF_BATTLE_ABILITIES, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .build();

        GameState next = reduced(engine.reduce(
                state, new Command.UseRetreatEventCard(GameStateFixtures.KERRIGAN, order, retreatCard, 1)));

        assertTrue(next.flow().stack().stream().noneMatch(frame -> frame instanceof Frame.BattleFrame),
                "the battle frame is popped once Retreat concludes it: " + next.flow().stack());
        assertEquals(GameStateFixtures.PRIDEWATER, next.units().get(zergling).inArea().orElseThrow().planet());
        assertEquals(1, next.units().get(zergling).inArea().orElseThrow().areaIndex());
        assertInstanceOf(EventCardLocation.Discarded.class, next.eventCards().get(retreatCard).location());
    }

    /**
     * M11.3 exit criterion: Reinforcements' first printed OR-branch ("1 free Marine and 1 free
     * Siege Tank") lands both units in the same chosen area, in one command, through the real
     * facade — a golden replay exercising the milestone's own multi-unit gift shape.
     */
    @Test
    void reinforcementsGrantsBothUnitsOfItsChosenOptionAtomicallyThroughTheEngineFacade() {
        EventCardId reinforcements = eventCardNamed("Reinforcements");
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .eventCard(reinforcements, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        GameState next = reduced(engine.reduce(state, new Command.PlayEventCard(
                GameStateFixtures.KERRIGAN, reinforcements,
                new EventCardResolution.GainUnitsChoice(1, GameStateFixtures.PRIDEWATER, 0))));

        UnitId hydralisk = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_HYDRALISK, 0);
        UnitId ultralisk = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ULTRALISK, 0);
        assertEquals(GameStateFixtures.KERRIGAN, next.units().get(hydralisk).id().owner());
        assertEquals(GameStateFixtures.PRIDEWATER, next.units().get(hydralisk).inArea().orElseThrow().planet());
        assertEquals(0, next.units().get(hydralisk).inArea().orElseThrow().areaIndex());
        assertEquals(GameStateFixtures.KERRIGAN, next.units().get(ultralisk).id().owner());
        assertEquals(GameStateFixtures.PRIDEWATER, next.units().get(ultralisk).inArea().orElseThrow().planet());
        assertEquals(0, next.units().get(ultralisk).inArea().orElseThrow().areaIndex());
        assertInstanceOf(EventCardLocation.Discarded.class, next.eventCards().get(reinforcements).location());
    }

    /**
     * M11.3: {@code legalCommands} offers a {@code Command.PlayEventCard} naming a legal {@code
     * GainUnitsChoice} destination for Scouting Party's own gift, and never one whose area is
     * already at {@code RuleId.UNIT_BG_010}'s printed limit (Pridewater area 0's printed limit is
     * 4, already met here).
     */
    @Test
    void legalCommandsOffersAGainUnitsChoiceForAFriendlyOrEmptyAreaAndNeverAnOverLimitOne() {
        EventCardId scoutingParty = eventCardNamed("Scouting Party");
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 3), GameStateFixtures.PRIDEWATER, 0)
                .eventCard(scoutingParty, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.PlayEventCard(GameStateFixtures.KERRIGAN, scoutingParty,
                new EventCardResolution.GainUnitsChoice(1, GameStateFixtures.PRIDEWATER, 1))));
        assertTrue(offered.stream().noneMatch(command ->
                        command instanceof Command.PlayEventCard played
                                && played.resolutions().values().stream().anyMatch(resolution ->
                                        resolution instanceof EventCardResolution.GainUnitsChoice choice
                                                && choice.planet().equals(GameStateFixtures.PRIDEWATER)
                                                && choice.areaIndex() == 0)),
                "area 0 is already at its printed unit limit: " + offered);
    }

    /**
     * M11.4 exit criterion: Navigation Error's endpoint swap through the real facade, confirming
     * {@code GalaxyPlacementQuery.derivePlacements} — which derives 2D position/orientation from
     * {@code NavigationRoute.NormalRoute} edges only — still succeeds and is unaffected by a
     * z-axis route's own runtime endpoint mutation (no stale cache, since nothing caches it).
     */
    @Test
    void navigationErrorSwapsZAxisRouteEndpointsThroughTheEngineFacadeLeavingNormalRouteAdjacencyIntact() {
        EventCardId navigationError = eventCardNamed("Navigation Error");
        PlanetId abaddon = new PlanetId(CatalogFixtures.ABADDON.name());
        PlanetId bhekarRo = new PlanetId(CatalogFixtures.BHEKAR_RO.name());
        RouteId normalRoute = new RouteId(0);
        RouteId zAxisRouteA = new RouteId(1);
        RouteId zAxisRouteB = new RouteId(2);
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .route(normalRoute,
                        new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.WEST),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.NORTH))
                .zAxisRoute(zAxisRouteA,
                        new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.EAST),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .zAxisRoute(zAxisRouteB,
                        new RouteEndpoint(abaddon, Side.EAST),
                        new RouteEndpoint(bhekarRo, Side.WEST))
                .eventCard(navigationError, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();
        var placementsBefore = GalaxyPlacementQuery.derivePlacements(state);

        GameState next = reduced(engine.reduce(state, new Command.PlayEventCard(
                GameStateFixtures.KERRIGAN, navigationError,
                new EventCardResolution.SwapZAxisRouteEndpointsChoice(zAxisRouteA, false, zAxisRouteB, true))));

        NavigationRoute.ZAxisRoute newA = (NavigationRoute.ZAxisRoute) next.routes().get(zAxisRouteA);
        NavigationRoute.ZAxisRoute newB = (NavigationRoute.ZAxisRoute) next.routes().get(zAxisRouteB);
        assertEquals(new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.EAST), newA.majorEnd());
        assertEquals(new RouteEndpoint(abaddon, Side.EAST), newA.minorEnd());
        assertEquals(new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH), newB.majorEnd());
        assertEquals(new RouteEndpoint(bhekarRo, Side.WEST), newB.minorEnd());
        assertInstanceOf(EventCardLocation.Discarded.class, next.eventCards().get(navigationError).location());
        assertEquals(placementsBefore, GalaxyPlacementQuery.derivePlacements(next),
                "a z-axis endpoint swap must not disturb 2D placement/orientation derived from NormalRoute edges alone");
    }

    /**
     * M11.4: {@code legalCommands} offers a {@code Command.PlayEventCard} naming a legal {@code
     * DepleteAreasChoice} for Refinery Bombardement, and never one naming an already-{@code
     * FULLY_DEPLETED} area.
     */
    @Test
    void legalCommandsOffersADepleteAreasChoiceForAnEligibleAreaAndNeverAFullyDepletedOne() {
        EventCardId refineryBombardement = eventCardNamed("Refinery Bombardement");
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .depleteArea(GameStateFixtures.TARSONIS, 1, Depletion.FULLY_DEPLETED)
                .eventCard(refineryBombardement, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.contains(new Command.PlayEventCard(GameStateFixtures.KERRIGAN, refineryBombardement,
                new EventCardResolution.DepleteAreasChoice(
                        HashTreePSet.singleton(new ResourceCardId.AreaResourceCardId(GameStateFixtures.PRIDEWATER, 0))))));
        assertTrue(offered.stream().noneMatch(command ->
                        command instanceof Command.PlayEventCard played
                                && played.resolutions().values().stream().anyMatch(resolution ->
                                        resolution instanceof EventCardResolution.DepleteAreasChoice choice
                                                && choice.areas().contains(new ResourceCardId.AreaResourceCardId(
                                                        GameStateFixtures.TARSONIS, 1)))),
                "an already fully-depleted area must never be offered: " + offered);
    }

    /**
     * M11.5 exit criterion: Base Construction purchases a building at its own printed
     * one-resource discount through the real facade, confirming the discount stays scoped to this
     * Event card's own resolution and never leaks into an ordinary (non-Event-card-funded)
     * purchase's own cost check — {@code Command.PurchaseBuildingOrModule}'s own {@code
     * useSpecialDiscount} path is untouched by this milestone.
     */
    @Test
    void baseConstructionPurchasesABuildingAtItsDiscountThroughTheEngineFacade() {
        EventCardId baseConstruction = eventCardNamed("Base Construction");
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(1, 0, HashTreePMap.empty()), HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(), TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .eventCard(baseConstruction, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        GameState next = reduced(engine.reduce(state, new Command.PlayEventCard(
                GameStateFixtures.KERRIGAN, baseConstruction,
                new EventCardResolution.PurchaseBuildingOrModuleChoice(
                        new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.ZERG_SPAWNING_POOL_2), new Payment(Map.of())))));

        assertEquals(2, next.players().get(GameStateFixtures.KERRIGAN).buildingLevels().get(BuildingType.FIRST));
        assertEquals(1, next.players().get(GameStateFixtures.KERRIGAN).workerPool().available(),
                "the printed discount paid nothing, so the worker stays available");
        assertInstanceOf(EventCardLocation.Discarded.class, next.eventCards().get(baseConstruction).location());
    }

    /**
     * M11.5 exit criterion: Technological Breakthrough receives a technology entirely for free
     * through the real facade.
     */
    @Test
    void technologicalBreakthroughGrantsAFreeTechnologyThroughTheEngineFacade() {
        List<CardId> plating = CatalogFixtures.m1Stub().factionCardPool().get(Faction.KERRIGAN).stream()
                .filter(id -> CatalogFixtures.m1Stub().cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals("Chitinous Plating"))
                .toList();
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.from(plating),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        EventCardId technologicalBreakthrough = eventCardNamed("Technological Breakthrough");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .eventCard(technologicalBreakthrough, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        GameState next = reduced(engine.reduce(state, new Command.PlayEventCard(
                GameStateFixtures.KERRIGAN, technologicalBreakthrough,
                new EventCardResolution.PurchaseTechnologyChoice("Chitinous Plating", new Payment(Map.of()), false))));

        Player kerrigan = next.players().get(GameStateFixtures.KERRIGAN);
        assertTrue(kerrigan.technologyDeck().isEmpty(), "both copies left the Technology deck, paid for free");
        assertTrue(kerrigan.combatCardDrawPile().containsAll(plating));
        assertInstanceOf(EventCardLocation.Discarded.class, next.eventCards().get(technologicalBreakthrough).location());
    }

    /**
     * M11.5: {@code legalCommands} offers a {@code Command.PlayEventCard} naming a legal {@code
     * PurchaseBuildingOrModuleChoice} for Base Construction's own building branch.
     */
    @Test
    void legalCommandsOffersAPurchaseBuildingOrModuleChoiceForBaseConstruction() {
        EventCardId baseConstruction = eventCardNamed("Base Construction");
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(1, 0, HashTreePMap.empty()), HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.empty(), TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .eventCard(baseConstruction, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().anyMatch(command ->
                        command instanceof Command.PlayEventCard played
                                && played.resolutions().values().stream().anyMatch(resolution ->
                                        resolution instanceof EventCardResolution.PurchaseBuildingOrModuleChoice choice
                                                && choice.upgrade() instanceof Command.PurchaseBuildingOrModule.Upgrade.Building building
                                                && building.id().equals(CatalogFixtures.ZERG_SPAWNING_POOL_2))),
                "a legal Spawning Pool level-2 purchase must be offered: " + offered);
    }

    /**
     * M11.5 regression: a zero-cost item (any first-level building, printed cost 0 minerals/0 gas)
     * must still be offered under Base Construction even with zero workers available — {@code
     * LegalCommandGenerator}'s own canonical-discounted-payment helper tries the item's undiscounted
     * cost first, so a cost that's already zero is never skipped for lack of a resource to discount.
     */
    @Test
    void legalCommandsOffersAZeroCostBuildingForBaseConstructionEvenWithNoWorkers() {
        EventCardId baseConstruction = eventCardNamed("Base Construction");
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .eventCard(baseConstruction, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().anyMatch(command ->
                        command instanceof Command.PlayEventCard played
                                && played.resolutions().values().stream().anyMatch(resolution ->
                                        resolution instanceof EventCardResolution.PurchaseBuildingOrModuleChoice choice
                                                && choice.upgrade() instanceof Command.PurchaseBuildingOrModule.Upgrade.Building building
                                                && building.id().equals(CatalogFixtures.ZERG_SPAWNING_POOL_1))),
                "a free first-level building must be offered even with no workers: " + offered);
    }

    /**
     * {@code RuleId.KEY_BG_020} (M9.4, Step 7, M9.8's own {@code legalCommands} coverage): with
     * {@code Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} already naming
     * Kerrigan's own Hydralisk, both {@code Command.WithdrawCloakedUnit} (to area 1 — the only area
     * other than the battle's own area 0, so the only legal destination) and {@code
     * Command.DeclineCloakWithdrawal} are offered to her; Raynor, not the one owed this decision, is
     * offered neither.
     */
    @Test
    void legalCommandsOffersWithdrawCloakedUnitAndDeclineCloakWithdrawalDuringStepSeven() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId hydralisk = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_HYDRALISK, 0);
        UnitId wraith = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_WRAITH, 0);
        CardId zergStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.KERRIGAN).get(3);
        CardId terranStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(0);
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(hydralisk, GameStateFixtures.PRIDEWATER, 0)
                .unit(wraith, GameStateFixtures.PRIDEWATER, 0)
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.RESOLVE_SKIRMISHES, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                                .withSkirmishes(TreePVector.singleton(new Skirmish(
                                        hydralisk, wraith, HashTreePSet.empty(),
                                        new Skirmish.CardPlacement(Optional.of(zergStandard), Optional.empty(), false),
                                        new Skirmish.CardPlacement(Optional.of(terranStandard), Optional.empty(), false))))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingCloakWithdrawal(
                                                HashTreePMap.singleton(BattleSide.ATTACKER, hydralisk)))),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> kerriganOffered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        assertTrue(kerriganOffered.contains(new Command.WithdrawCloakedUnit(GameStateFixtures.KERRIGAN, order, 0, 1)));
        assertTrue(kerriganOffered.contains(new Command.DeclineCloakWithdrawal(GameStateFixtures.KERRIGAN, order, 0)));

        List<Command> raynorOffered = engine.legalCommands(state, GameStateFixtures.RAYNOR);
        assertTrue(raynorOffered.stream().noneMatch(command ->
                        command instanceof Command.WithdrawCloakedUnit || command instanceof Command.DeclineCloakWithdrawal),
                "Raynor isn't owed this decision: " + raynorOffered);
    }

    /**
     * {@code RuleId.KEY_BG_190} (M9.7, Step 8, M9.8's own {@code legalCommands} coverage): with an
     * attacker-triggered {@code TriggeredSplash.ExtraCasualty} open, only Raynor ({@code
     * BattleQuery.affectedPlayer} for an attacker-triggered entry is the defender) is offered {@code
     * Command.ChooseSplashCasualty}, naming his own Marine — the only eligible candidate present;
     * Kerrigan, not the affected player, is offered nothing.
     */
    @Test
    void legalCommandsOffersChooseSplashCasualtyDuringStepEight() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 1)
                .unit(zergling, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.RESOLVE_SPLASH_DAMAGE, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                                .withTriggeredSplash(
                                        TreePVector.singleton(new TriggeredSplash.ExtraCasualty(BattleSide.ATTACKER))),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> raynorOffered = engine.legalCommands(state, GameStateFixtures.RAYNOR);
        assertTrue(raynorOffered.contains(new Command.ChooseSplashCasualty(GameStateFixtures.RAYNOR, order, marine)));

        List<Command> kerriganOffered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        assertTrue(kerriganOffered.stream().noneMatch(command -> command instanceof Command.ChooseSplashCasualty),
                "Kerrigan isn't the affected player: " + kerriganOffered);
    }

    /**
     * {@code RuleId.BTL_BG_060}/{@code RuleId.CBT_BG_070}/{@code RuleId.CBT_BG_080}/{@code
     * RuleId.CBT_BG_090} (M8.3, Step 5): with the attacker awaited first, {@code
     * Command.AssignSupport} is offered only to Kerrigan (his own leftover unit against the one
     * skirmish) and {@code Command.ConfirmSupport} is withheld until his assignment is complete;
     * Raynor, not yet awaited, is offered neither. Confirming through the real facade hands {@code
     * awaiting} to Raynor, who — with nothing of his own to assign ({@code RuleId.CBT_BG_100}'s
     * "normally only one side has supporting units") — is immediately offered his own trivial
     * {@code Command.ConfirmSupport}, while Kerrigan is offered nothing further.
     */
    @Test
    void legalCommandsOffersAssignSupportAndConfirmSupportGatedByTheAwaitedSideDuringStepFive() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId zergling0 = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId zergling1 = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(zergling0, GameStateFixtures.PRIDEWATER, 0)
                .unit(zergling1, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.ASSIGN_SUPPORT, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER))
                                .withSkirmishes(TreePVector.singleton(new Skirmish(zergling0, marine))),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> kerriganOffered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        assertTrue(kerriganOffered.contains(new Command.AssignSupport(GameStateFixtures.KERRIGAN, order, zergling1, 0)));
        assertFalse(kerriganOffered.contains(new Command.ConfirmSupport(GameStateFixtures.KERRIGAN, order)),
                "zergling1 isn't assigned yet: " + kerriganOffered);
        List<Command> raynorOffered = engine.legalCommands(state, GameStateFixtures.RAYNOR);
        assertTrue(raynorOffered.isEmpty(), "Raynor isn't awaited yet: " + raynorOffered);

        GameState afterAssign = reduced(engine.reduce(
                state, new Command.AssignSupport(GameStateFixtures.KERRIGAN, order, zergling1, 0)));
        List<Command> afterAssignOffered = engine.legalCommands(afterAssign, GameStateFixtures.KERRIGAN);
        assertTrue(afterAssignOffered.contains(new Command.ConfirmSupport(GameStateFixtures.KERRIGAN, order)));
        assertTrue(afterAssignOffered.contains(new Command.UnassignSupport(GameStateFixtures.KERRIGAN, order, zergling1)));

        GameState afterConfirm = reduced(engine.reduce(
                afterAssign, new Command.ConfirmSupport(GameStateFixtures.KERRIGAN, order)));
        List<Command> kerriganAfterConfirm = engine.legalCommands(afterConfirm, GameStateFixtures.KERRIGAN);
        assertTrue(kerriganAfterConfirm.isEmpty(), "Kerrigan already confirmed: " + kerriganAfterConfirm);
        List<Command> raynorAfterConfirm = engine.legalCommands(afterConfirm, GameStateFixtures.RAYNOR);
        assertTrue(raynorAfterConfirm.contains(new Command.ConfirmSupport(GameStateFixtures.RAYNOR, order)),
                "Raynor has nothing of his own to assign, so his confirm is trivially legal: " + raynorAfterConfirm);
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.BTL_BG_070}/{@code RuleId.BTL_BG_080} (M8.4, Step 6):
     * with the attacker awaited first, {@code Command.PlaceStandardCard} (from hand) and {@code
     * Command.PlaceCombatCardFromDeck} are offered only to Kerrigan, and {@code
     * Command.ConfirmCardPlacement} is withheld until his own skirmish holds a standard card;
     * Raynor, not yet awaited, is offered neither. Placing from hand replaces the hand-placement
     * offers with {@code Command.UnplaceCombatCard} and unlocks {@code Command.ConfirmCardPlacement};
     * confirming through the real facade hands {@code awaiting} to Raynor, who is then offered his
     * own hand/deck placement commands in turn.
     */
    @Test
    void legalCommandsOffersCardPlacementCommandsGatedByTheAwaitedSideDuringStepSix() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId zergling0 = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        CardId kerriganStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.OVERMIND).get(0);
        CardId kerriganStandardInDeck = CatalogFixtures.m1Stub().factionCardPool().get(Faction.OVERMIND).get(1);
        CardId raynorStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(0);
        CardId raynorStandardInDeck = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(1);
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(kerriganStandardInDeck), HashTreePSet.singleton(kerriganStandard),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(raynorStandardInDeck), HashTreePSet.singleton(raynorStandard),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(zergling0, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.PLACE_COMBAT_CARDS, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER))
                                .withSkirmishes(TreePVector.singleton(new Skirmish(zergling0, marine))),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> kerriganOffered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        assertTrue(kerriganOffered.contains(new Command.PlaceStandardCard(GameStateFixtures.KERRIGAN, order, 0, kerriganStandard)));
        assertTrue(kerriganOffered.contains(new Command.PlaceCombatCardFromDeck(GameStateFixtures.KERRIGAN, order, 0)));
        assertFalse(kerriganOffered.contains(new Command.ConfirmCardPlacement(GameStateFixtures.KERRIGAN, order)),
                "no standard card placed yet: " + kerriganOffered);
        List<Command> raynorOffered = engine.legalCommands(state, GameStateFixtures.RAYNOR);
        assertTrue(raynorOffered.isEmpty(), "Raynor isn't awaited yet: " + raynorOffered);

        GameState afterPlace = reduced(engine.reduce(
                state, new Command.PlaceStandardCard(GameStateFixtures.KERRIGAN, order, 0, kerriganStandard)));
        List<Command> afterPlaceOffered = engine.legalCommands(afterPlace, GameStateFixtures.KERRIGAN);
        assertTrue(afterPlaceOffered.stream().noneMatch(command -> command instanceof Command.PlaceStandardCard
                        || command instanceof Command.PlaceCombatCardFromDeck),
                "the skirmish's only slot already holds a standard card: " + afterPlaceOffered);
        assertTrue(afterPlaceOffered.contains(
                new Command.UnplaceCombatCard(GameStateFixtures.KERRIGAN, order, 0, CombatCardSlot.STANDARD)));
        assertTrue(afterPlaceOffered.contains(new Command.ConfirmCardPlacement(GameStateFixtures.KERRIGAN, order)));

        GameState afterConfirm = reduced(engine.reduce(
                afterPlace, new Command.ConfirmCardPlacement(GameStateFixtures.KERRIGAN, order)));
        List<Command> kerriganAfterConfirm = engine.legalCommands(afterConfirm, GameStateFixtures.KERRIGAN);
        assertTrue(kerriganAfterConfirm.isEmpty(), "Kerrigan already confirmed: " + kerriganAfterConfirm);
        List<Command> raynorAfterConfirm = engine.legalCommands(afterConfirm, GameStateFixtures.RAYNOR);
        assertTrue(raynorAfterConfirm.contains(new Command.PlaceStandardCard(GameStateFixtures.RAYNOR, order, 0, raynorStandard)));
        assertTrue(raynorAfterConfirm.contains(new Command.PlaceCombatCardFromDeck(GameStateFixtures.RAYNOR, order, 0)));
    }

    /**
     * {@code RuleId.KEY_BG_050} (M9.3): once a Cancel ability empties a side's own standard slot
     * mid-Step-7 ({@code BattleStep.RESOLVE_SKIRMISHES}, not {@code PLACE_COMBAT_CARDS}), {@code
     * Command.PlaceStandardCard}/{@code PlaceCombatCardFromDeck} are still offered to exactly the
     * owing side — {@code LegalCommandGenerator}'s own second, replacement-context try, alongside
     * its ordinary Step 6 one.
     */
    @Test
    void legalCommandsOffersCardReplacementCommandsDuringACancelReplacement() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId zergling0 = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        CardId kerriganStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.OVERMIND).get(0);
        CardId raynorReplacement = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(0);
        CardId raynorReplacementInDeck = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(1);
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(raynorReplacementInDeck), HashTreePSet.singleton(raynorReplacement),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        // The attacker's own standard card is already placed and untouched — only the defender's
        // was canceled (KEY-BG-050, Hallucination-style); the canceling card itself already
        // resolved and isn't part of this fixture, only the resulting pendingCancelReplacement is.
        Skirmish skirmish = new Skirmish(
                zergling0, marine, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(kerriganStandard), Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(zergling0, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 0)
                .order(order, GameStateFixtures.PRIDEWATER)
                .stack(
                        new Frame.BattleFrame(
                                BattleStep.RESOLVE_SKIRMISHES, order, GameStateFixtures.PRIDEWATER, 0,
                                GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                                .withSkirmishes(TreePVector.singleton(skirmish))
                                .withPending(Optional.of(PendingBattleDecision.SkirmishResolution.beginning(0)
                                        .withAwaitingCancelReplacement(HashTreePSet.singleton(BattleSide.DEFENDER)))),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .build();

        List<Command> kerriganOffered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        assertTrue(kerriganOffered.isEmpty(), "the attacker owes nothing: " + kerriganOffered);

        List<Command> raynorOffered = engine.legalCommands(state, GameStateFixtures.RAYNOR);
        assertTrue(raynorOffered.contains(
                new Command.PlaceStandardCard(GameStateFixtures.RAYNOR, order, 0, raynorReplacement)));
        assertTrue(raynorOffered.contains(new Command.PlaceCombatCardFromDeck(GameStateFixtures.RAYNOR, order, 0)));
    }

    /**
     * {@code RuleId.MOB_BG_010}/{@code MOB_BG_060}/{@code BTL_BG_020}/{@code BTL_BG_040}/{@code
     * CBT_BG_040}/{@code CBT_BG_050}/{@code BTL_BG_060}/{@code CBT_BG_070}/{@code CBT_BG_120}/
     * {@code BTL_BG_070}/{@code BTL_BG_130}/{@code GVF_BG_030}, M8.3–M8.5's sub-milestones
     * (docs/plans/m8-combat-core-plan.md): a golden replay through the {@link Engine} facade —
     * moving into an enemy area, closing Move Units (which now only opens the battle through Step 4
     * rather than resolving it outright), pairing the one skirmish there is, confirming the
     * arrangement, both sides confirming their (empty) support assignment, each side placing and
     * confirming its own single standard card (M8.4), then resolving that one skirmish (M8.5) —
     * folds deterministically to a final state with both front-line units gone: the marine and the
     * zergling both use their card's major values against each other (both ground, both capable),
     * so {@code GVF-BG-030} destroys both for real, ahead of the still-temporary short-circuit's own
     * blunt (and here redundant) re-destruction of the marine. Both Kerrigan and Raynor keep a base
     * elsewhere on their own engaged planet so losing their only unit here — for real now, unlike
     * the old placeholder, which only ever destroyed the defender's — doesn't also trigger {@code
     * RuleId.WIN_BG_080}'s Elimination
     * Victory cascade.
     */
    @Test
    void aMobilizeOrderThatEntersAnEnemyAreaResolvesTheBattleInitSequenceThroughTheEngineFacade() {
        OrderId kerriganOrder = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId raynorOrder = new OrderId(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, false, 0);
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId marine = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        CardId kerriganStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.OVERMIND).get(0);
        CardId raynorStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(0);
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(new CardId(1001), new CardId(1002), new CardId(1003))),
                HashTreePSet.singleton(kerriganStandard), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(new CardId(2001))),
                HashTreePSet.singleton(raynorStandard), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .unit(zergling, GameStateFixtures.PRIDEWATER, 0)
                .unit(marine, GameStateFixtures.PRIDEWATER, 1)
                .base(new BaseId(GameStateFixtures.KERRIGAN, 0), GameStateFixtures.PRIDEWATER, 2)
                .base(new BaseId(GameStateFixtures.RAYNOR, 0), GameStateFixtures.TARSONIS, 0)
                .stack(
                        new Frame.MobilizeFrame(kerriganOrder, GameStateFixtures.PRIDEWATER),
                        new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(kerriganOrder)))
                .order(kerriganOrder, GameStateFixtures.PRIDEWATER)
                .order(raynorOrder, GameStateFixtures.TARSONIS)
                .build();

        GameState afterMove = reduced(engine.reduce(
                state, new Command.MoveUnit(GameStateFixtures.KERRIGAN, kerriganOrder, zergling, 1)));
        GameState afterPass = reduced(engine.reduce(
                afterMove, new Command.PassMobilizeStep(GameStateFixtures.KERRIGAN, kerriganOrder)));
        assertInstanceOf(Frame.BattleFrame.class, afterPass.flow().stack().get(0),
                "the battle stays open at Step 2 rather than resolving outright (M9.5)");

        GameState afterAttackerStartOfBattle = reduced(engine.reduce(
                afterPass, new Command.PassStartOfBattleAbilities(GameStateFixtures.KERRIGAN, kerriganOrder)));
        GameState afterStartOfBattle = reduced(engine.reduce(
                afterAttackerStartOfBattle, new Command.PassStartOfBattleAbilities(GameStateFixtures.RAYNOR, kerriganOrder)));
        assertInstanceOf(Frame.BattleFrame.class, afterStartOfBattle.flow().stack().get(0),
                "the battle stays open at Step 4 rather than resolving outright (M8.3)");

        GameState afterPair = reduced(engine.reduce(
                afterStartOfBattle, new Command.PairSkirmish(GameStateFixtures.KERRIGAN, kerriganOrder, zergling, marine)));
        GameState afterArrangement = reduced(engine.reduce(
                afterPair, new Command.ConfirmArrangement(GameStateFixtures.KERRIGAN, kerriganOrder)));
        GameState afterAttackerSupport = reduced(engine.reduce(
                afterArrangement, new Command.ConfirmSupport(GameStateFixtures.KERRIGAN, kerriganOrder)));
        GameState afterDefenderSupport = reduced(engine.reduce(
                afterAttackerSupport, new Command.ConfirmSupport(GameStateFixtures.RAYNOR, kerriganOrder)));
        assertInstanceOf(Frame.BattleFrame.class, afterDefenderSupport.flow().stack().get(0),
                "the battle stays open at Step 6 rather than resolving outright (M8.4)");

        GameState afterAttackerCard = reduced(engine.reduce(
                afterDefenderSupport,
                new Command.PlaceStandardCard(GameStateFixtures.KERRIGAN, kerriganOrder, 0, kerriganStandard)));
        GameState afterAttackerCardConfirm = reduced(engine.reduce(
                afterAttackerCard, new Command.ConfirmCardPlacement(GameStateFixtures.KERRIGAN, kerriganOrder)));
        GameState afterDefenderCard = reduced(engine.reduce(
                afterAttackerCardConfirm,
                new Command.PlaceStandardCard(GameStateFixtures.RAYNOR, kerriganOrder, 0, raynorStandard)));
        GameState afterDefenderCardConfirm = reduced(engine.reduce(
                afterDefenderCard, new Command.ConfirmCardPlacement(GameStateFixtures.RAYNOR, kerriganOrder)));
        assertInstanceOf(Frame.BattleFrame.class, afterDefenderCardConfirm.flow().stack().get(0),
                "the battle stays open at Step 7 rather than resolving outright (M8.5)");

        GameState afterResolve = reduced(engine.reduce(
                afterDefenderCardConfirm,
                new Command.ResolveSkirmish(GameStateFixtures.KERRIGAN, kerriganOrder, 0)));

        assertFalse(
                afterResolve.units().containsKey(marine),
                "GVF-BG-030 (both ground, both capable): the marine is destroyed by Kerrigan's own zergling");
        assertFalse(
                afterResolve.units().containsKey(zergling),
                "GVF-BG-030 (both ground, both capable): the zergling is destroyed right back by the marine");
        Frame.ExecutionFrame executionFrame =
                assertInstanceOf(Frame.ExecutionFrame.class, afterResolve.flow().stack().get(0));
        assertEquals(GameStateFixtures.RAYNOR, executionFrame.current());
    }

    /**
     * {@code RuleId.MOB_BG_060} ({@code CORE-BG-020}'s "no alliance" rule), a three-faction extension of {@link
     * #aMobilizeOrderThatEntersAnEnemyAreaResolvesTheBattleInitSequenceThroughTheEngineFacade}: on the real
     * base-game Helios (four areas), Kerrigan's second zergling leaves her home area (0) and enters
     * Raynor's area (1) alone — Tassadar's zealot sits untouched in a third area (3) of the very
     * same planet the whole time. Closing Move Units resolves M8.2's placeholder outcome against
     * Raynor only; Tassadar's unit, on a completely different planet from the battle, must survive,
     * and the turn must hand off to Raynor next (the seat immediately after Kerrigan in turn order
     * that still has an order left), proving the battle-init sequence's defender lookup ({@code
     * ConstructionQuery.otherControllerInArea}) never reaches past the one actually-engaged area
     * into a third player's holdings elsewhere on the board. Raynor keeps a base on Tarsonis
     * (mirroring the two-player version above) so losing his one marine here doesn't also trigger
     * {@code RuleId.WIN_BG_080}'s Elimination Victory cascade, which would otherwise force the
     * turn straight past him to Tassadar instead of the plain hand-off this test is about.
     */
    @Test
    void aThreePlayerBattleInitSequenceOnlyDestroysTheEngagedDefenderNotAThirdPlayerElsewhereOnThePlanet() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlayerId tassadar = GameStateFixtures.TASSADAR;
        PlanetId helios = new PlanetId(CatalogFixtures.HELIOS.name());
        PlanetId tarsonis = GameStateFixtures.TARSONIS;
        PlanetId vyctorV = new PlanetId(CatalogFixtures.VYCTOR_V.name());
        OrderId kerriganOrder = new OrderId(kerrigan, OrderType.MOBILIZE, false, 0);
        OrderId raynorOrder = new OrderId(raynor, OrderType.MOBILIZE, false, 0);
        OrderId tassadarOrder = new OrderId(tassadar, OrderType.MOBILIZE, false, 0);
        UnitId zerglingHome = new UnitId(kerrigan, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId zerglingAttacker = new UnitId(kerrigan, CatalogFixtures.ZERG_ZERGLING, 1);
        UnitId marine = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId zealot = new UnitId(tassadar, CatalogFixtures.PROTOSS_ZEALOT, 0);
        CardId kerriganStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.OVERMIND).get(0);
        CardId raynorStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(0);
        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(new CardId(1001), new CardId(1002), new CardId(1003))),
                HashTreePSet.singleton(kerriganStandard), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(new CardId(2001))),
                HashTreePSet.singleton(raynorStandard), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player tassadarPlayer = new Player(
                tassadar, GameStateFixtures.factionOf(tassadar), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor, tassadar)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .player(tassadarPlayer)
                .planet(helios, 4)
                .planet(tarsonis, 3)
                .planet(vyctorV, 2)
                .unit(zerglingHome, helios, 0)
                .unit(zerglingAttacker, helios, 0)
                .unit(marine, helios, 1)
                .unit(zealot, helios, 3)
                .base(new BaseId(raynor, 0), tarsonis, 0)
                .stack(
                        new Frame.MobilizeFrame(kerriganOrder, helios),
                        new Frame.ExecutionFrame(kerrigan, Optional.of(kerriganOrder)))
                .order(kerriganOrder, helios)
                .order(raynorOrder, tarsonis)
                .order(tassadarOrder, vyctorV)
                .build();

        GameState afterMove = reduced(engine.reduce(
                state, new Command.MoveUnit(kerrigan, kerriganOrder, zerglingAttacker, 1)));
        GameState afterPass = reduced(engine.reduce(
                afterMove, new Command.PassMobilizeStep(kerrigan, kerriganOrder)));
        assertInstanceOf(Frame.BattleFrame.class, afterPass.flow().stack().get(0),
                "the battle stays open at Step 2 rather than resolving outright (M9.5)");

        GameState afterAttackerStartOfBattle = reduced(engine.reduce(
                afterPass, new Command.PassStartOfBattleAbilities(kerrigan, kerriganOrder)));
        GameState afterStartOfBattle = reduced(engine.reduce(
                afterAttackerStartOfBattle, new Command.PassStartOfBattleAbilities(raynor, kerriganOrder)));
        assertInstanceOf(Frame.BattleFrame.class, afterStartOfBattle.flow().stack().get(0),
                "the battle stays open at Step 4 rather than resolving outright (M8.3)");

        GameState afterPair = reduced(engine.reduce(
                afterStartOfBattle, new Command.PairSkirmish(kerrigan, kerriganOrder, zerglingAttacker, marine)));
        GameState afterArrangement = reduced(engine.reduce(
                afterPair, new Command.ConfirmArrangement(kerrigan, kerriganOrder)));
        GameState afterAttackerSupport = reduced(engine.reduce(
                afterArrangement, new Command.ConfirmSupport(kerrigan, kerriganOrder)));
        GameState afterDefenderSupport = reduced(engine.reduce(
                afterAttackerSupport, new Command.ConfirmSupport(raynor, kerriganOrder)));
        assertInstanceOf(Frame.BattleFrame.class, afterDefenderSupport.flow().stack().get(0),
                "the battle stays open at Step 6 rather than resolving outright (M8.4)");

        GameState afterAttackerCard = reduced(engine.reduce(
                afterDefenderSupport, new Command.PlaceStandardCard(kerrigan, kerriganOrder, 0, kerriganStandard)));
        GameState afterAttackerCardConfirm = reduced(engine.reduce(
                afterAttackerCard, new Command.ConfirmCardPlacement(kerrigan, kerriganOrder)));
        GameState afterDefenderCard = reduced(engine.reduce(
                afterAttackerCardConfirm, new Command.PlaceStandardCard(raynor, kerriganOrder, 0, raynorStandard)));
        GameState afterDefenderCardConfirm = reduced(engine.reduce(
                afterDefenderCard, new Command.ConfirmCardPlacement(raynor, kerriganOrder)));
        assertInstanceOf(Frame.BattleFrame.class, afterDefenderCardConfirm.flow().stack().get(0),
                "the battle stays open at Step 7 rather than resolving outright (M8.5)");

        GameState afterResolve = reduced(engine.reduce(
                afterDefenderCardConfirm, new Command.ResolveSkirmish(kerrigan, kerriganOrder, 0)));

        assertFalse(
                afterResolve.units().containsKey(marine),
                "Raynor's marine, the engaged defender, is destroyed");
        assertFalse(
                afterResolve.units().containsKey(zerglingAttacker),
                "GVF-BG-030 (both ground, both capable): Kerrigan's attacking zergling is destroyed right back");
        assertEquals(
                helios, afterResolve.units().get(zealot).inArea().orElseThrow().planet(), "Tassadar's zealot is never touched");
        assertEquals(3, afterResolve.units().get(zealot).inArea().orElseThrow().areaIndex());
        assertEquals(
                0, afterResolve.units().get(zerglingHome).inArea().orElseThrow().areaIndex(),
                "Kerrigan's home-area unit never moved");
        Frame.ExecutionFrame executionFrame =
                assertInstanceOf(Frame.ExecutionFrame.class, afterResolve.flow().stack().get(0));
        assertEquals(raynor, executionFrame.current(), "turn order hands off to Raynor next, not Tassadar");

        engine.viewFor(afterResolve, kerrigan);
        engine.viewFor(afterResolve, raynor);
        engine.viewFor(afterResolve, tassadar);
        assertEquals(afterResolve, roundTrip(afterResolve));
    }

    /**
     * A genuinely multi-command Mobilize order through the real facade: Raynor's entire real
     * starting roster ({@code CatalogFixtures.baseStartingUnits()}: 2 Marine, 1 Firebat, 1 Vulture)
     * arrives on Pridewater by transport across three sequential {@code Command.TransportUnit}
     * calls, joining one marine already there and filling area 0's real printed unit limit
     * ({@code PlanetDef.unitLimitPerArea}, 4) exactly. A fourth arrival — an extra Ghost, no longer
     * part of the roster — is then refused by that same real number, proving {@code
     * RuleId.UNIT_BG_010} accumulates correctly across several commands within one Mobilize order
     * (through {@code Engine.reduce}'s real state threading), not just within a single {@code
     * decide} call.
     */
    @Test
    void aMobilizeOrderTransportsAWholeRealStartingRosterUpToTheAreasRealCatalogLimit() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId pridewater = GameStateFixtures.PRIDEWATER;
        PlanetId tarsonis = GameStateFixtures.TARSONIS;
        RouteId route = new RouteId(0);
        OrderId raynorOrder = new OrderId(raynor, OrderType.MOBILIZE, false, 0);
        UnitId marineAlreadyThere = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId marineArriving = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 1);
        UnitId firebatArriving = new UnitId(raynor, CatalogFixtures.TERRAN_FIREBAT, 0);
        UnitId vultureArriving = new UnitId(raynor, CatalogFixtures.TERRAN_VULTURE, 0);
        UnitId ghostExtra = new UnitId(raynor, CatalogFixtures.TERRAN_GHOST, 0);
        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(raynor)
                .turnOrder(raynor, kerrigan)
                .player(raynorPlayer)
                .player(kerriganPlayer)
                .planet(pridewater, 3)
                .planet(tarsonis, 3)
                .route(route, new RouteEndpoint(pridewater, Side.NORTH), new RouteEndpoint(tarsonis, Side.SOUTH))
                .transport(new TransportId(raynor, 0), route)
                .unit(marineAlreadyThere, pridewater, 0)
                .unit(marineArriving, tarsonis, 0)
                .unit(firebatArriving, tarsonis, 0)
                .unit(vultureArriving, tarsonis, 0)
                .unit(ghostExtra, tarsonis, 0)
                .stack(
                        new Frame.MobilizeFrame(raynorOrder, pridewater),
                        new Frame.ExecutionFrame(raynor, Optional.of(raynorOrder)))
                .order(raynorOrder, pridewater)
                .build();

        GameState afterMarine = reduced(engine.reduce(
                state, new Command.TransportUnit(raynor, raynorOrder, marineArriving, route, 0)));
        GameState afterFirebat = reduced(engine.reduce(
                afterMarine, new Command.TransportUnit(raynor, raynorOrder, firebatArriving, route, 0)));
        GameState afterVulture = reduced(engine.reduce(
                afterFirebat, new Command.TransportUnit(raynor, raynorOrder, vultureArriving, route, 0)));

        assertEquals(pridewater, afterVulture.units().get(marineArriving).inArea().orElseThrow().planet());
        assertEquals(pridewater, afterVulture.units().get(firebatArriving).inArea().orElseThrow().planet());
        assertEquals(pridewater, afterVulture.units().get(vultureArriving).inArea().orElseThrow().planet());
        assertEquals(4, afterVulture.units().values().stream()
                .filter(unit -> UnitLocationQuery.isInArea(unit, pridewater, 0))
                .count(), "the area now sits exactly at its real printed limit of 4");

        ReduceResult overLimit = engine.reduce(
                afterVulture, new Command.TransportUnit(raynor, raynorOrder, ghostExtra, route, 0));
        ReduceResult.Refused refused = assertInstanceOf(ReduceResult.Refused.class, overLimit);
        assertEquals(
                new Rejection.AreaUnitLimitExceeded(pridewater, 0, 4, RuleId.UNIT_BG_010), refused.rejection(),
                "a fifth unit is refused by Pridewater area 0's real catalog limit");

        assertEquals(afterVulture, roundTrip(afterVulture));
    }

    /**
     * {@code RuleId.EXEC_BG_030}: before anything is revealed, {@code RevealOrder} is the only
     * order-level command offered — {@code RuleId.UNIT_BG_070}'s voluntary destruction is still
     * offered alongside it, though, since destruction never depends on anything being revealed.
     */
    @Test
    void legalCommandsOffersOnlyRevealWhenNothingRevealedYet() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase(); // current: KERRIGAN, top of PRIDEWATER: index 3

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertEquals(
                List.of(new Command.RevealOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER),
                        new Command.DestroyUnit(GameStateFixtures.KERRIGAN, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0)),
                        new Command.DestroyBase(GameStateFixtures.KERRIGAN, new BaseId(GameStateFixtures.KERRIGAN, 0))),
                offered);
    }

    /**
     * {@code RuleId.EXEC_BG_040}: passing is not allowed — {@code Command} has no bare Pass/skip
     * variant during the Execution Phase, so a player with a revealed order is offered no true
     * no-op. {@code RuleId.EXEC_BG_050}'s Event-card option is a legitimate alternative to
     * executing, so both shapes are offered for the same revealed order, and {@code RevealOrder}
     * is not (something is already revealed). {@code RuleId.UNIT_BG_070}'s voluntary destruction
     * is offered too, independent of what's revealed.
     */
    @Test
    void legalCommandsOffersBothExecutingAndTheEventCardOptionForAnExecutableOrder() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed(); // revealed: index 3
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertEquals(
                List.of(new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, order),
                        new Command.TakeEventCardOption(GameStateFixtures.KERRIGAN, order),
                        new Command.DestroyUnit(GameStateFixtures.KERRIGAN, new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0)),
                        new Command.DestroyBase(GameStateFixtures.KERRIGAN, new BaseId(GameStateFixtures.KERRIGAN, 0))),
                offered);
    }

    /**
     * {@code RuleId.PLAN_BG_015}: once a player's two Build tokens are both already placed,
     * {@code legalCommands} must stop offering {@code Build} for them — proving the cap is
     * enforced through the same {@code decide} predicate {@code legalCommands} tries, not a
     * separate check that could drift from it.
     */
    @Test
    void legalCommandsStopsOfferingAnOrderTypeOnceItsTokensAreExhausted() {
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1), GameStateFixtures.PRIDEWATER)
                .stack(new Frame.PlanningFrame(TreePVector.singleton(GameStateFixtures.KERRIGAN)))
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().anyMatch(command ->
                        command instanceof Command.PlaceOrder place && place.type() == OrderType.MOBILIZE),
                "Mobilize must still be offered: " + offered);
        assertTrue(offered.stream().noneMatch(command ->
                        command instanceof Command.PlaceOrder place && place.type() == OrderType.BUILD),
                "Build must not be offered once both of Kerrigan's Build tokens are placed: " + offered);
        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(state,
                new Command.PlaceOrder(GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, false)));
    }

    /**
     * {@code RuleId.SPO_BG_020}/{@code SPO_BG_030} (M10.4): with no R&D modules built at all
     * (round 1's own forced case), {@code legalCommands} never offers a special {@code
     * Command.PlaceOrder} — proven through the real {@code Engine} facade, not just {@code
     * Decider.decide} directly.
     */
    @Test
    void legalCommandsNeverOffersASpecialOrderPlacementWithNoRAndDModulesBuilt() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().noneMatch(command -> command instanceof Command.PlaceOrder place && place.special()),
                "no special order should ever be offered with zero R&D modules built: " + offered);
    }

    /**
     * {@code RuleId.SPO_BG_020}: once Kerrigan has one built R&D module, {@code legalCommands}
     * offers exactly the special orders his own {@code specialOrderTokenCounts} pool still has —
     * proven through the real {@code Engine} facade.
     */
    @Test
    void legalCommandsOffersASpecialOrderPlacementOnceAnRAndDModuleIsBuilt() {
        Player kerriganPlayer = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(),
                HashTreePMap.singleton(ModuleType.RESEARCH_AND_DEVELOPMENT, 1),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(kerriganPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR))))
                .build();

        List<Command> offered = engine.legalCommands(state, GameStateFixtures.KERRIGAN);

        assertTrue(offered.stream().anyMatch(command ->
                        command instanceof Command.PlaceOrder place && place.special()
                                && place.type() == OrderType.BUILD),
                "a special Build order should be offered once one R&D module is built: " + offered);
        long specialOffers = offered.stream()
                .filter(command -> command instanceof Command.PlaceOrder place && place.special())
                .count();
        assertEquals(3, specialOffers, "Build, Mobilize, and Research special orders are all legal here (one "
                + "R&D module allows one placement; placement itself never depends on order type, so Research "
                + "places fine even without a base — RCH-BG-010's base requirement is an execution precondition, "
                + "not a placement one): " + offered);
    }

    /**
     * M10.5's own exit-criterion golden replay (docs/plans/m10-research-modules-buildings-plan.md):
     * a full round exercising every M10-scoped order shape through the real {@link Engine} facade
     * back to back, on top of M10.1-M10.4's own targeted {@code Decider}-level tests. Two separate
     * planets keep each player's own order stack independent ({@code RuleId.PLAN_BG_080}'s LIFO
     * per-stack execution), mirroring the M8.7/M9.8 golden replays' own two-planet shape.
     *
     * <p>Kerrigan (Pridewater, a base, two built R&D modules) places all four of her orders there:
     * an ordinary Research order exercising {@code RCH-BG-040}'s optional Combat-card draw plus a
     * {@code TechnologyDestination.COMBAT_DECK}-routed purchase ("Chitinous Plating", two copies);
     * a special Research order exercising a {@code TechnologyDestination.PLAY_AREA}-routed purchase
     * ("Consume") followed by {@code SPO-BG-100}'s {@code DRAW_EVENT_CARD} capability choice; a
     * special Build order exercising {@code SPO-BG-060}'s one-mineral discount on two workers; and a
     * trivial ordinary Mobilize order (nothing of hers sits on Pridewater to move).
     *
     * <p>Raynor (Tarsonis, no base, a placeholder Marine so his Build orders' UPGRADES/BASE steps
     * stay reachable per the M8.7 pattern, one built R&D module) places two trivial ordinary Build
     * orders, a trivial ordinary Mobilize order, and a special Mobilize order that moves his own
     * second Marine into Kerrigan's Zergling's area, triggering a real battle: {@code SPO-BG-070}'s
     * five-card attacker draw and {@code SPO-BG-080}'s +1 final attack are both asserted directly off
     * {@code Event.SkirmishCardsRevealed}'s own numeric fields, the same style {@code
     * BattleDeciderTest}'s own Air Support tests use. The Marine's own plain standard card (major 6
     * attack) becomes a final attack of 7 under the bonus, which (being {@code >=} the Zergling's
     * major 5 health) destroys it; the Zergling's own plain 4 attack in turn meets the Marine's own 4
     * health, so the battle ends in {@code BattleOutcome.MUTUAL_DESTRUCTION} — no Step 9 retreat, the
     * simplest possible close once every skirmish is resolved.
     */
    @Test
    void aFullRoundExercisesEveryM10ScopedOrderShapeBackToBack() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId pridewater = GameStateFixtures.PRIDEWATER;
        PlanetId tarsonis = GameStateFixtures.TARSONIS;

        UnitId raynorMarine = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId raynorPlaceholder = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 1);
        UnitId kerriganZergling = new UnitId(kerrigan, CatalogFixtures.ZERG_ZERGLING, 0);

        CardId terranStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(0);
        CardId zergStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.KERRIGAN).get(0);
        List<CardId> chitinousPlating = techCardsNamed(Faction.KERRIGAN, "Chitinous Plating");
        List<CardId> consume = techCardsNamed(Faction.KERRIGAN, "Consume");

        ResourceCardId kerriganMineral = new ResourceCardId.PermanentResourceId(kerrigan, 0);
        ResourceCardId kerriganGas = new ResourceCardId.PermanentResourceId(kerrigan, 1);

        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0, new WorkerPool(4, 0, HashTreePMap.empty()),
                HashTreePMap.empty(),
                HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.RESEARCH_AND_DEVELOPMENT, 2),
                TreePVector.from(List.of(
                        new CardId(91001), new CardId(91002), new CardId(91003),
                        new CardId(91004), new CardId(91005))),
                HashTreePSet.singleton(zergStandard), HashTreePSet.empty(),
                HashTreePSet.<CardId>empty().plusAll(chitinousPlating).plusAll(consume),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(),
                HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.RESEARCH_AND_DEVELOPMENT, 1),
                TreePVector.from(List.of(
                        new CardId(92001), new CardId(92002), new CardId(92003),
                        new CardId(92004), new CardId(92005))),
                HashTreePSet.singleton(terranStandard), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());

        var seatingOrder = TreePVector.from(List.of(kerrigan, raynor));
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(pridewater, 1)
                .planet(tarsonis, 3)
                .base(new BaseId(kerrigan, 0), pridewater, 0)
                .unit(raynorMarine, tarsonis, 0)
                .unit(raynorPlaceholder, tarsonis, 2)
                .unit(kerriganZergling, tarsonis, 1)
                .eventDeck(
                        CatalogFixtures.EVENT_CARD_NORMAL, CatalogFixtures.EVENT_CARD_NORMAL,
                        CatalogFixtures.EVENT_CARD_NORMAL)
                .stack(new Frame.PlanningFrame(
                        RoundQuery.fullPlacementSchedule(seatingOrder, CatalogFixtures.ORDERS_PER_ROUND)))
                .build();

        // Planning: 8 placements, each player's own 4 orders all on his own planet, so the two
        // planets' order stacks never interact (RuleId.PLAN_BG_080's LIFO holds independently).
        record Placement(PlayerId player, OrderType type, PlanetId planet, boolean special) {
        }
        List<Placement> placements = List.of(
                new Placement(kerrigan, OrderType.RESEARCH, pridewater, false),
                new Placement(raynor, OrderType.BUILD, tarsonis, false),
                new Placement(kerrigan, OrderType.RESEARCH, pridewater, true),
                new Placement(raynor, OrderType.BUILD, tarsonis, false),
                new Placement(kerrigan, OrderType.BUILD, pridewater, true),
                new Placement(raynor, OrderType.MOBILIZE, tarsonis, false),
                new Placement(kerrigan, OrderType.MOBILIZE, pridewater, false),
                new Placement(raynor, OrderType.MOBILIZE, tarsonis, true));
        for (Placement placement : placements) {
            state = reduced(engine.reduce(state, new Command.PlaceOrder(
                    placement.player(), placement.type(), placement.planet(), placement.special())));
        }
        assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0));

        OrderId kerriganResearchOrdinary = new OrderId(kerrigan, OrderType.RESEARCH, false, 0);
        OrderId kerriganResearchSpecial = new OrderId(kerrigan, OrderType.RESEARCH, true, 0);
        OrderId kerriganBuildSpecial = new OrderId(kerrigan, OrderType.BUILD, true, 0);
        OrderId kerriganMobilizeOrdinary = new OrderId(kerrigan, OrderType.MOBILIZE, false, 0);
        OrderId raynorBuild0 = new OrderId(raynor, OrderType.BUILD, false, 0);
        OrderId raynorBuild1 = new OrderId(raynor, OrderType.BUILD, false, 1);
        OrderId raynorMobilizeOrdinary = new OrderId(raynor, OrderType.MOBILIZE, false, 0);
        OrderId raynorMobilizeSpecial = new OrderId(raynor, OrderType.MOBILIZE, true, 0);

        // Turn 1 (Kerrigan, LIFO top of her stack): a trivial Mobilize order — nothing of hers
        // sits on Pridewater to move (RuleId.MOB_BG_010's legal no-op).
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganMobilizeOrdinary)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(kerrigan, kerriganMobilizeOrdinary)));

        // Turn 2 (Raynor, LIFO top of his stack): the special Mobilize order — moves his Marine
        // into Kerrigan's Zergling's area, triggering a real battle.
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorMobilizeSpecial)));
        state = reduced(engine.reduce(state, new Command.MoveUnit(raynor, raynorMobilizeSpecial, raynorMarine, 1)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(raynor, raynorMobilizeSpecial)));
        assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0));
        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(raynor, raynorMobilizeSpecial)));
        ReduceResult.Reduced afterStartOfBattle = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.PassStartOfBattleAbilities(kerrigan, raynorMobilizeSpecial)));
        Event.CombatCardsDrawn raynorDraw = null;
        for (Event event : afterStartOfBattle.events()) {
            if (event instanceof Event.CombatCardsDrawn drawn && drawn.player().equals(raynor)) {
                raynorDraw = drawn;
            }
        }
        state = afterStartOfBattle.state();
        assertEquals(6, raynorDraw.hand().size(),
                "RuleId.SPO_BG_070: five drawn, on top of the pre-seeded Marine standard card, not three");

        state = reduced(engine.reduce(
                state, new Command.PairSkirmish(raynor, raynorMobilizeSpecial, raynorMarine, kerriganZergling)));
        state = reduced(engine.reduce(state, new Command.ConfirmArrangement(raynor, raynorMobilizeSpecial)));
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(raynor, raynorMobilizeSpecial)));
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(kerrigan, raynorMobilizeSpecial)));
        state = reduced(engine.reduce(
                state, new Command.PlaceStandardCard(raynor, raynorMobilizeSpecial, 0, terranStandard)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(raynor, raynorMobilizeSpecial)));
        state = reduced(engine.reduce(
                state, new Command.PlaceStandardCard(kerrigan, raynorMobilizeSpecial, 0, zergStandard)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(kerrigan, raynorMobilizeSpecial)));

        ReduceResult.Reduced afterResolve = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.ResolveSkirmish(raynor, raynorMobilizeSpecial, 0)));
        Event.SkirmishCardsRevealed revealed = assertInstanceOf(
                Event.SkirmishCardsRevealed.class, afterResolve.events().get(0));
        assertEquals(7, revealed.attacker().finalAttack(),
                "RuleId.SPO_BG_080: the Marine's plain major attack (6) plus the special order's +1");
        assertEquals(4, revealed.defender().finalAttack(), "the Zergling's own plain major attack, no bonus");
        state = afterResolve.state();
        assertFalse(state.units().containsKey(raynorMarine), "7 >= the Zergling's 5 health: the Marine destroys it");
        assertFalse(state.units().containsKey(kerriganZergling), "4 >= the Marine's 4 health: mutual destruction");
        Frame.ExecutionFrame afterBattle = assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0),
                "RuleId.CBT_BG_030: mutual destruction leaves no survivor to retreat, so the battle concludes outright");
        assertEquals(kerrigan, afterBattle.current());

        // Turn 3 (Kerrigan): the special Build order — SPO-BG-060's one-mineral discount on two
        // workers, then two passes close the order (UPGRADES reachable, BASE unreachable: she
        // already has one).
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganBuildSpecial)));
        ReduceResult.Reduced afterWorkers = assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state,
                new Command.BuildWorkers(kerrigan, kerriganBuildSpecial, 2, new Payment(Map.of(kerriganMineral, 1)), true)));
        assertEquals(
                List.of(new Event.WorkersBuilt(kerriganBuildSpecial, 2,
                        Map.of(kerriganMineral, new CardPayment(1, LegalPaymentOutcome.NORMAL)), true, Map.of())),
                afterWorkers.events());
        state = afterWorkers.state();
        state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, kerriganBuildSpecial)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, kerriganBuildSpecial)));

        // Turn 4 (Raynor): a trivial ordinary Mobilize order.
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorMobilizeOrdinary)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(raynor, raynorMobilizeOrdinary)));

        // Turn 5 (Kerrigan): the special Research order — a mandatory Event draw, declining the
        // Combat-card draw, a TechnologyDestination.PLAY_AREA purchase ("Consume"), and SPO-BG-100's
        // DRAW_EVENT_CARD capability choice.
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganResearchSpecial)));
        state = reduced(engine.reduce(state, new Command.PassResearchStep(kerrigan, kerriganResearchSpecial)));
        ReduceResult.Reduced afterConsume = assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state,
                new Command.PurchaseTechnology(
                        kerrigan, kerriganResearchSpecial, "Consume", new Payment(Map.of(kerriganGas, 1)))));
        Event.TechnologyPurchased consumePurchased =
                assertInstanceOf(Event.TechnologyPurchased.class, afterConsume.events().get(0));
        assertEquals(TechnologyDestination.PLAY_AREA, consumePurchased.destination());
        state = afterConsume.state();
        state = reduced(engine.reduce(state, new Command.ChooseSpecialResearchCapability(
                kerrigan, kerriganResearchSpecial, SpecialResearchCapability.DRAW_EVENT_CARD, Optional.empty())));
        assertTrue(state.players().get(kerrigan).playAreaTechnologies().containsAll(consume));

        // Turn 6 (Raynor): a trivial ordinary Build order.
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorBuild1)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild1)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild1)));

        // Turn 7 (Kerrigan): the ordinary Research order — both draws (RCH-BG-030's mandatory Event
        // draw, RCH-BG-040's optional Combat-card draw of three), then a
        // TechnologyDestination.COMBAT_DECK purchase ("Chitinous Plating", both copies).
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganResearchOrdinary)));
        ReduceResult.Reduced afterDraw = assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(
                state, new Command.DrawResearchCombatCards(kerrigan, kerriganResearchOrdinary)));
        Event.CombatCardsDrawn kerriganDraw =
                assertInstanceOf(Event.CombatCardsDrawn.class, afterDraw.events().get(0));
        assertEquals(5, kerriganDraw.hand().size(),
                "RuleId.RCH_BG_040: three newly drawn, on top of the two unused Combat cards already in "
                        + "hand from the Turn 2 battle's own defender and Zerg-healing draws");
        state = afterDraw.state();
        ReduceResult.Reduced afterChitinous = assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state,
                new Command.PurchaseTechnology(kerrigan, kerriganResearchOrdinary, "Chitinous Plating", new Payment(Map.of(kerriganMineral, 1, kerriganGas, 1)))));
        Event.TechnologyPurchased chitinousPurchased =
                assertInstanceOf(Event.TechnologyPurchased.class, afterChitinous.events().get(0));
        assertEquals(TechnologyDestination.COMBAT_DECK, chitinousPurchased.destination());
        assertEquals(HashTreePSet.from(chitinousPlating), chitinousPurchased.cardsGained());
        state = afterChitinous.state();

        // Turn 8 (Raynor): the last trivial ordinary Build order.
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorBuild0)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild0)));
        ReduceResult.Reduced lastReduced = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild0)));
        state = lastReduced.state();

        assertTrue(state.orders().isEmpty());
        assertTrue(state.orderStacks().get(pridewater).isEmpty());
        assertTrue(state.orderStacks().get(tarsonis).isEmpty());
        assertInstanceOf(Frame.RegroupingFrame.class, state.flow().stack().get(0),
                "the round's last order returning ends the Execution Phase (RND-BG-020), every M10-scoped "
                        + "order shape now exercised through the real facade");

        engine.viewFor(state, kerrigan);
        engine.viewFor(state, raynor);
        assertEquals(state, roundTrip(state));
    }

    private static List<CardId> techCardsNamed(Faction faction, String techName) {
        List<CardId> matches = new ArrayList<>();
        for (CardId id : CatalogFixtures.m1Stub().factionCardPool().get(faction)) {
            if (CatalogFixtures.m1Stub().cards().get(id) instanceof CardDef.TechnologyCard tech
                    && tech.techName().equals(techName)) {
                matches.add(id);
            }
        }
        if (matches.isEmpty()) {
            throw new IllegalStateException("no such tech card in " + faction + "'s pool: " + techName);
        }
        return matches;
    }

    /**
     * {@code RuleId.REGR_BG_180}: {@code legalCommands} offers {@code Command.DiscardCombatCards}
     * only for a player still on the open {@code Frame.RegroupingFrame.owesDiscard} roster — never
     * for one who never owed a discard at all.
     */
    @Test
    void discardCombatCardsIsOfferedOnlyForAPlayerWhoStillOwesOne() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.from(List.of(
                        new CardId(1), new CardId(2), new CardId(3), new CardId(4),
                        new CardId(5), new CardId(6), new CardId(7))),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.singleton(kerrigan)))
                .build();

        List<Command> kerriganOffered = engine.legalCommands(state, kerrigan);
        assertTrue(kerriganOffered.stream().anyMatch(c -> c instanceof Command.DiscardCombatCards),
                "Kerrigan still owes a discard: " + kerriganOffered);
        for (Command command : kerriganOffered) {
            assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, command),
                    "every command legalCommands offers must be accepted by reduce");
        }

        List<Command> raynorOffered = engine.legalCommands(state, raynor);
        assertTrue(raynorOffered.stream().noneMatch(c -> c instanceof Command.DiscardCombatCards),
                "Raynor never owed a discard: " + raynorOffered);
    }

    /**
     * {@code RuleId.WIN_BG_100}: once eliminated, a player is offered nothing at all — no dedicated
     * {@code Rejection} exists for this; it holds structurally, because {@code Decider}'s own
     * elimination cascade (M5.7) force-advances the turn away from an eliminated {@code
     * Frame.ExecutionFrame.current} within the very command that eliminated him, so he can never
     * again be the player a later command is legitimately submitted as.
     */
    @Test
    void legalCommandsOffersNothingToAnEliminatedPlayer() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlayerId tassadar = new PlayerId("tassadar");
        BaseId kerriganBase = new BaseId(kerrigan, 0);
        OrderId kerriganOrder = new OrderId(kerrigan, OrderType.MOBILIZE, false, 0);
        OrderId raynorOrder = new OrderId(raynor, OrderType.MOBILIZE, false, 0);
        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player tassadarPlayer = new Player(
                tassadar, GameStateFixtures.factionOf(tassadar), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor, tassadar)
                .player(kerriganPlayer).player(raynorPlayer).player(tassadarPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 1).planet(GameStateFixtures.TARSONIS, 1)
                .base(kerriganBase, GameStateFixtures.PRIDEWATER, 0)
                .base(new BaseId(raynor, 0), GameStateFixtures.TARSONIS, 0)
                .unit(new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0), GameStateFixtures.TARSONIS, 0)
                .stack(new Frame.ExecutionFrame(kerrigan, Optional.empty()))
                .order(kerriganOrder, GameStateFixtures.PRIDEWATER)
                .order(raynorOrder, GameStateFixtures.TARSONIS)
                .build();

        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.DestroyBase(kerrigan, kerriganBase)));
        assertTrue(reduced.state().players().get(kerrigan).eliminated());

        List<Command> kerriganOffered = engine.legalCommands(reduced.state(), kerrigan);
        assertTrue(kerriganOffered.isEmpty(), "an eliminated player must be offered nothing: " + kerriganOffered);
        assertInstanceOf(ReduceResult.Refused.class,
                engine.reduce(reduced.state(), new Command.RevealOrder(kerrigan, GameStateFixtures.PRIDEWATER)),
                "an eliminated player's stray command must still be refused, even with no dedicated Rejection for it");
    }

    @Test
    void stateStaysSerializableAndReloadableAfterReduce() {
        GameState state = GameStateFixtures.twoPlayerMidGame();

        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.PlaceOrder(
                        GameStateFixtures.RAYNOR, OrderType.RESEARCH, GameStateFixtures.TARSONIS, false)));

        GameState restored = roundTrip(reduced.state());
        assertEquals(reduced.state(), restored);
    }

    /**
     * M5.5's new state shape: {@code EventCardLocation.Revealed} — round-tripped directly against a
     * hand-built fixture (simpler than driving a real game to Regrouping Step 8 through commands,
     * which {@link #aFullRoundClosesOutAndOpensTheNextRoundsPlanningPhase()} does separately, for a
     * different reason), per CLAUDE.md's "every new state shape gets a round-trip test in the same
     * milestone that introduces it."
     */
    @Test
    void stateWithARevealedEventCardStaysSerializableAndReloadable() {
        GameState state = GameStateFixtures.twoPlayerRegroupingStepEight();

        GameState restored = roundTrip(state);

        assertEquals(state, restored);
    }

    /**
     * The M3 proof-of-life (M4.2 updates its final assertion): eight commands (four clockwise
     * cycles between two players) fold to a state where each player placed exactly four orders
     * ({@code RuleId.PLAN_BG_010}), each planet's stack reflects the placement order ({@code
     * RuleId.PLAN_BG_050}/{@code RuleId.PLAN_BG_080}), and the Planning Phase's {@code
     * PlanningFrame} has been replaced by the first {@code Frame.ExecutionFrame} ({@code
     * RuleId.EXEC_BG_010}) rather than leaving the
     * flow stack empty — Gap 1's fix (docs/plans/m4-build-order-plan.md), superseding M3's original
     * "closes back to empty" description of this same replay.
     */
    @Test
    void anEightCommandLogPlacesAllOrdersAndOpensTheExecutionPhase() {
        GameState state = GameStateFixtures.twoPlayerRoundStart();
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId char_ = GameStateFixtures.PRIDEWATER;
        PlanetId tarsonis = GameStateFixtures.TARSONIS;

        record Placement(PlayerId player, OrderType type, PlanetId planet) {
        }
        // Each player's own RESEARCH placement targets his own home planet (kerrigan: char_,
        // raynor: tarsonis), which happens to be where his base sits too, though placement itself
        // (PLAN-BG-040) only needs presence, same as every other order type.
        List<Placement> placements = List.of(
                new Placement(kerrigan, OrderType.BUILD, char_),
                new Placement(raynor, OrderType.MOBILIZE, tarsonis),
                new Placement(kerrigan, OrderType.RESEARCH, char_),
                new Placement(raynor, OrderType.BUILD, char_),
                new Placement(kerrigan, OrderType.BUILD, tarsonis),
                new Placement(raynor, OrderType.RESEARCH, tarsonis),
                new Placement(kerrigan, OrderType.MOBILIZE, char_),
                new Placement(raynor, OrderType.MOBILIZE, tarsonis));

        ReduceResult.Reduced lastReduced = null;
        for (Placement placement : placements) {
            lastReduced = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.PlaceOrder(placement.player(), placement.type(), placement.planet(), false)));
            state = lastReduced.state();
        }

        assertEquals(
                List.of(
                        new Event.OrderPlaced(new OrderId(raynor, OrderType.MOBILIZE, false, 1), tarsonis),
                        new Event.ExecutionPhaseBegan(kerrigan)),
                lastReduced.events(),
                "decide, not Applier, announces the phase transition as its own event (docs/architecture.md §3.1)");

        assertEquals(1, state.flow().stack().size());
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0));
        assertEquals(kerrigan, executionFrame.current(), "turnOrder's first player executes first (EXEC-BG-010)");
        assertEquals(8, state.orders().size());
        assertEquals(4, ownersOf(state, char_).size());
        assertEquals(4, ownersOf(state, tarsonis).size());
        assertEquals(List.of(kerrigan, kerrigan, raynor, kerrigan), ownersOf(state, char_));
        assertEquals(List.of(raynor, kerrigan, raynor, raynor), ownersOf(state, tarsonis));
    }

    /**
     * The M4.2 proof-of-life, updated for M4.4's {@code BuildFrame}: from a hand-built
     * Execution-Phase snapshot ({@code GameStateFixtures.twoPlayerExecutionPhase}), every one of
     * the eight placed Build orders is revealed, committed via {@code ExecuteOrder} (which opens
     * its {@code Frame.BuildFrame} at {@code BuildStep.UNITS} — both players have a base on their
     * own planet), then passed through its two reachable sub-steps via {@code PassBuildStep}
     * ({@code BuildStep.BASE} is never reachable for either player, since each already has a base)
     * — {@code RuleId.EXEC_BG_010}'s clockwise cycle holds throughout, strictly alternating
     * players, since the turn cursor never advances until an order's frame fully closes. Folds to
     * a state where both planets' order stacks and {@code GameState.orders} have closed back to
     * empty ({@code RuleId.EXEC_BG_030}/{@code RuleId.BLD_BG_030}), proving the Execution Phase's
     * turn-taking, including a full {@code BuildFrame} lifecycle, end to end.
     */
    @Test
    void anEightCommandExecutionLogExecutesAllOrdersAndClosesTheirStacks() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId char_ = GameStateFixtures.PRIDEWATER;
        PlanetId tarsonis = GameStateFixtures.TARSONIS;

        record Execution(PlayerId player, PlanetId planet, OrderId order) {
        }
        List<Execution> executions = List.of(
                new Execution(kerrigan, char_, new OrderId(kerrigan, OrderType.BUILD, false, 3)),
                new Execution(raynor, tarsonis, new OrderId(raynor, OrderType.BUILD, false, 3)),
                new Execution(kerrigan, char_, new OrderId(kerrigan, OrderType.BUILD, false, 2)),
                new Execution(raynor, tarsonis, new OrderId(raynor, OrderType.BUILD, false, 2)),
                new Execution(kerrigan, char_, new OrderId(kerrigan, OrderType.BUILD, false, 1)),
                new Execution(raynor, tarsonis, new OrderId(raynor, OrderType.BUILD, false, 1)),
                new Execution(kerrigan, char_, new OrderId(kerrigan, OrderType.BUILD, false, 0)),
                new Execution(raynor, tarsonis, new OrderId(raynor, OrderType.BUILD, false, 0)));

        for (Execution execution : executions) {
            ReduceResult.Reduced revealed = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.RevealOrder(execution.player(), execution.planet())));
            state = revealed.state();

            ReduceResult.Reduced executed = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.ExecuteOrder(execution.player(), execution.order())));
            state = executed.state();

            ReduceResult.Reduced advancedToUpgrades = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.PassBuildStep(execution.player(), execution.order())));
            state = advancedToUpgrades.state();

            ReduceResult.Reduced closed = assertInstanceOf(ReduceResult.Reduced.class,
                    engine.reduce(state, new Command.PassBuildStep(execution.player(), execution.order())));
            state = closed.state();
        }

        assertTrue(state.orders().isEmpty());
        assertTrue(state.orderStacks().get(char_).isEmpty());
        assertTrue(state.orderStacks().get(tarsonis).isEmpty());
        Frame.RegroupingFrame regroupingFrame =
                assertInstanceOf(Frame.RegroupingFrame.class, state.flow().stack().get(0),
                        "the round's last order returning ends the Execution Phase (M5.2, RND-BG-020)");
        assertEquals(
                RegroupingStep.PLAY_EVENT_CARDS, regroupingFrame.step(),
                "M5.3/M5.4's Steps 1-7 cascade fold automatically inline, landing the frame past them");
    }

    /**
     * {@code docs/implementation-plan.md}'s M5 exit criterion, end to end through the real facade
     * and no other: a full base-game, no-combat round — Planning's eight placements, Execution's
     * eight turns (one via the Event-card option, so Step 8 has a real card to resolve), and
     * Regrouping's automatic Steps 1–7 plus its two remaining interactive steps — closes out via
     * commands alone and opens the next round's Planning Phase, first player rotated ({@code
     * RuleId.REGR_BG_190}) and Kerrigan's seeded seven-card hand (one over Zerg's six-card limit)
     * brought back within it via {@code Command.DiscardCombatCards} ({@code RuleId.REGR_BG_180}).
     * Every order is Mobilize/Build (never Research — M10.2 gave Research a mandatory per-order
     * Event-card draw, RCH-BG-030, which would give every order-holder a drawn card and break this
     * test's own single-drawn-card Step 8/9 premise; ResearchDeciderTest and
     * RegroupingDeciderStepEightTest cover that content directly), so every execution commits to
     * either {@code Frame.MobilizeFrame} (real content since M7.1) or {@code Frame.BuildFrame}
     * (each player has only a unit, no base, so {@code BuildStep.UPGRADES}/{@code BASE} are both
     * reachable but {@code UNITS} is not, RuleId.BLD_BG_040/050/060) and is closed straight back
     * out via immediate {@code Command.PassMobilizeStep}/{@code PassBuildStep} calls with nothing
     * moved or purchased (each itself a legal no-op) — this test's whole point is the round
     * *loop*, not construction/movement content.
     */
    @Test
    void aFullRoundClosesOutAndOpensTheNextRoundsPlanningPhase() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId char_ = GameStateFixtures.PRIDEWATER;
        PlanetId tarsonis = GameStateFixtures.TARSONIS;

        List<CardId> kerriganHand = List.of(
                new CardId(11), new CardId(12), new CardId(13), new CardId(14),
                new CardId(15), new CardId(16), new CardId(17)); // 7 cards: one over Zerg's limit of 6
        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.from(kerriganHand), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());

        var seatingOrder = TreePVector.from(List.of(kerrigan, raynor));
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(char_, 1)
                .planet(tarsonis, 1)
                .unit(new UnitId(kerrigan, CatalogFixtures.ZERG_ZERGLING, 0), char_, 0)
                .unit(new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0), tarsonis, 0)
                .stack(new Frame.PlanningFrame(
                        RoundQuery.fullPlacementSchedule(seatingOrder, CatalogFixtures.ORDERS_PER_ROUND)))
                .eventDeck(CatalogFixtures.EVENT_CARD_NORMAL)
                .build();

        // Planning: 8 placements in schedule order (Kerrigan, Raynor, ...), 2 Mobilize + 2 Build each.
        for (OrderType type : List.of(OrderType.MOBILIZE, OrderType.BUILD, OrderType.MOBILIZE, OrderType.BUILD)) {
            state = reduced(engine.reduce(state, new Command.PlaceOrder(kerrigan, type, char_, false)));
            state = reduced(engine.reduce(state, new Command.PlaceOrder(raynor, type, tarsonis, false)));
        }
        assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0));

        // Execution: 4 turns each, alternating Kerrigan/Raynor, top-of-stack first (LIFO placement
        // order reversed) — Kerrigan's first turn takes the Event-card option instead of executing.
        List<OrderId> kerriganExecOrder = List.of(
                new OrderId(kerrigan, OrderType.BUILD, false, 1),
                new OrderId(kerrigan, OrderType.MOBILIZE, false, 1),
                new OrderId(kerrigan, OrderType.BUILD, false, 0),
                new OrderId(kerrigan, OrderType.MOBILIZE, false, 0));
        List<OrderId> raynorExecOrder = List.of(
                new OrderId(raynor, OrderType.BUILD, false, 1),
                new OrderId(raynor, OrderType.MOBILIZE, false, 1),
                new OrderId(raynor, OrderType.BUILD, false, 0),
                new OrderId(raynor, OrderType.MOBILIZE, false, 0));
        for (int turn = 0; turn < 4; turn++) {
            OrderId ko = kerriganExecOrder.get(turn);
            state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, char_)));
            state = reduced(engine.reduce(state, turn == 0
                    ? new Command.TakeEventCardOption(kerrigan, ko)
                    : new Command.ExecuteOrder(kerrigan, ko)));
            if (turn != 0 && ko.type() == OrderType.MOBILIZE) {
                state = reduced(engine.reduce(state, new Command.PassMobilizeStep(kerrigan, ko)));
            } else if (turn != 0 && ko.type() == OrderType.BUILD) {
                // UPGRADES then BASE are both reachable (a unit, no base); PassBuildStep walks
                // through each in turn, purchasing/founding nothing.
                state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, ko)));
                state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, ko)));
            }

            OrderId ro = raynorExecOrder.get(turn);
            state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
            state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, ro)));
            if (ro.type() == OrderType.MOBILIZE) {
                state = reduced(engine.reduce(state, new Command.PassMobilizeStep(raynor, ro)));
            } else if (ro.type() == OrderType.BUILD) {
                state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, ro)));
                state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, ro)));
            }
        }

        // Regrouping: Steps 1-7 and Step 8's opening reveal already folded automatically into the
        // last ExecuteOrder above; Kerrigan alone holds a Revealed card (her forced draw).
        Frame.RegroupingFrame atStepEight =
                assertInstanceOf(Frame.RegroupingFrame.class, state.flow().stack().get(0));
        assertEquals(RegroupingStep.PLAY_EVENT_CARDS, atStepEight.step());

        ReduceResult.Reduced declined = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.DeclineEventCards(kerrigan)));
        assertEquals(
                List.of(
                        new Event.EventCardsDiscardedUnexecuted(kerrigan, HashTreePSet.singleton(CatalogFixtures.EVENT_CARD_NORMAL)),
                        new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS),
                        new Event.HandLimitExceeded(kerrigan)),
                declined.events(),
                "Step 8 concludes (Raynor never drew), Step 9 opens, and only Kerrigan's seven-card hand exceeds her limit");
        state = declined.state();
        Frame.RegroupingFrame atStepNine =
                assertInstanceOf(Frame.RegroupingFrame.class, state.flow().stack().get(0));
        assertEquals(RegroupingStep.DISCARD_COMBAT_CARDS, atStepNine.step());
        assertEquals(HashTreePSet.singleton(kerrigan), atStepNine.owesDiscard());

        ReduceResult.Reduced discarded = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.DiscardCombatCards(kerrigan, Set.of(new CardId(11)))));
        var freshSchedule = RoundQuery.fullPlacementSchedule(
                TreePVector.from(List.of(raynor, kerrigan)), CatalogFixtures.ORDERS_PER_ROUND);
        assertEquals(
                List.of(
                        new Event.CombatCardsDiscarded(kerrigan, HashTreePSet.singleton(new CardId(11))),
                        new Event.HandLimitSatisfied(kerrigan),
                        new Event.FirstPlayerPassed(raynor),
                        new Event.PlanningPhaseBegan(2, raynor, freshSchedule)),
                discarded.events(),
                "the last remaining discard closes Step 9, so Step 10 fires in the same beat (RuleId.REGR_BG_190)");
        state = discarded.state();

        assertEquals(1, state.flow().stack().size());
        Frame.PlanningFrame nextRoundFrame =
                assertInstanceOf(Frame.PlanningFrame.class, state.flow().stack().get(0));
        assertEquals(freshSchedule, nextRoundFrame.pending());
        assertEquals(raynor, state.flow().firstPlayer());
        assertEquals(6, state.players().get(kerrigan).hand().size());
        assertEquals(HashTreePSet.singleton(new CardId(11)), state.players().get(kerrigan).discardPile());

        // "Correct redacted views" and "a re-foldable command log" (docs/implementation-plan.md's
        // M5 exit criterion): the final state still projects a per-player view without error, and
        // still round-trips through serialization.
        engine.viewFor(state, kerrigan);
        engine.viewFor(state, raynor);
        assertEquals(state, roundTrip(state));
    }

    private static GameState reduced(ReduceResult result) {
        return assertInstanceOf(ReduceResult.Reduced.class, result).state();
    }

    /**
     * M4.5's exit criterion, end to end through the real facade: Kerrigan has only a unit (no
     * base) on PRIDEWATER, so her Build order's frame opens directly at {@code BuildStep.UPGRADES}
     * ({@code RuleId.BLD_BG_070}/{@code BLD_BG_040}: sub-step 1 needs a base) — she purchases a
     * module there, advances to {@code BuildStep.BASE} (still reachable: a unit and no base),
     * founds a base, then closes the order out. Exercises real construction commands joining
     * M4.1's payment primitive with M4.4's frame for the first time, across two different
     * Resource cards (a permanent resource for the module, an area card for the base) so the same
     * permanent resource isn't asked to cover more than {@code RES-BG-060} ever allows (permanent
     * resources can never be force mined).
     */
    @Test
    void aBuildOrderPurchasesAModuleThenFoundsABaseAcrossItsSubSteps() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId char_ = GameStateFixtures.PRIDEWATER;
        OrderId order = new OrderId(kerrigan, OrderType.BUILD, false, 0);
        ResourceCardId permanentMineral = new ResourceCardId.PermanentResourceId(kerrigan, 0);
        ResourceCardId.AreaResourceCardId areaMineral =
                new ResourceCardId.AreaResourceCardId(char_, 0); // catalog: MINERAL, capacity 3

        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0,
                new WorkerPool(5, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor)
                .planet(char_, 3)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .unit(new UnitId(kerrigan, CatalogFixtures.ZERG_ZERGLING, 0), char_, 0)
                .resourceCard(areaMineral, kerrigan)
                .stack(new Frame.ExecutionFrame(kerrigan, Optional.of(order)))
                .order(order, char_)
                .build();

        ReduceResult.Reduced executed = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.ExecuteOrder(kerrigan, order)));
        assertEquals(
                List.of(new Event.BuildingStarted(order, char_, BuildStep.UPGRADES)),
                executed.events());
        state = executed.state();

        ModuleDefId module = new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT);
        ReduceResult.Reduced purchased = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.PurchaseBuildingOrModule(kerrigan, order,
                        new Command.PurchaseBuildingOrModule.Upgrade.Module(module), new Payment(Map.of(permanentMineral, 2)), false)));
        state = purchased.state();
        assertEquals(1, state.players().get(kerrigan).moduleCounts().get(ModuleType.RESEARCH_AND_DEVELOPMENT));

        ReduceResult.Reduced advancedToBase = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.PassBuildStep(kerrigan, order)));
        assertEquals(List.of(new Event.BuildStepAdvanced(order, BuildStep.BASE)), advancedToBase.events());
        state = advancedToBase.state();

        BaseId newBase = new BaseId(kerrigan, 0);
        ReduceResult.Reduced built = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.BuildBase(kerrigan, order, 0, new Payment(Map.of(areaMineral, 2)), false)));
        state = built.state();
        assertEquals(new engine.state.Base(newBase, char_, 0), state.bases().get(newBase));

        ReduceResult.Reduced closed = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.PassBuildStep(kerrigan, order)));
        assertEquals(
                List.of(
                        new Event.OrderReturned(order, char_),
                        new Event.RegroupingPhaseBegan(),
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.ResourceCardGained(kerrigan, new ResourceCardId.AreaResourceCardId(char_, 1)),
                        new Event.ResourceCardGained(kerrigan, new ResourceCardId.AreaResourceCardId(char_, 2)),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.WorkersRetrieved(kerrigan),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS),
                        new Event.FirstPlayerPassed(raynor),
                        new Event.PlanningPhaseBegan(2, raynor, TreePVector.from(List.of(
                                raynor, kerrigan, raynor, kerrigan, raynor, kerrigan, raynor, kerrigan)))),
                closed.events(),
                "no other order exists anywhere, so this was the Execution Phase's last order (M5.2, RND-BG-020);"
                        + " M5.3/M5.4's Steps 1-7 cascade fold automatically right after: Kerrigan is Pridewater's"
                        + " sole base holder, so Step 3 also grants her its other two real resource areas (1: GAS,"
                        + " 2: MINERAL); Step 4 retrieves her module/base payment workers; Pridewater's area 0 is"
                        + " worth 0 real conquest points, so Step 5 credits nothing and Step 6/7 pass through"
                        + " trivially; and (M5.6) the round closes out immediately since both empty-handed players"
                        + " owe neither an Event-card turn nor a Combat-card discard this round");
        state = closed.state();

        assertTrue(state.orders().isEmpty());
        assertEquals(1, state.flow().stack().size(), "RegroupingFrame replaced by the next round's PlanningFrame");
        assertInstanceOf(Frame.PlanningFrame.class, state.flow().stack().get(0));
        WorkerPool finalPool = state.players().get(kerrigan).workerPool();
        assertEquals(5, finalPool.available(),
                "5 available minus 2 (module) minus 2 (base), all retrieved back by Step 4 (REGR-BG-100)"
                        + " since Kerrigan still controls PRIDEWATER");
        assertTrue(finalPool.working().isEmpty());
        assertEquals(0, finalPool.unavailable());
    }

    /**
     * M4.6's exit criterion, end to end through the real facade: Kerrigan voluntarily destroys her
     * own unit ({@code RuleId.UNIT_BG_070}) while a {@code Frame.BuildFrame} for a completely
     * different order sits open above her {@code Frame.ExecutionFrame} — proving destruction is
     * legal independent of whether a Build order is mid-flight, and that it disturbs nothing else
     * (the frame, the order stacks, the turn cursor) since it isn't tied to any order at all.
     */
    @Test
    void aPlayerVoluntarilyDestroysAUnitWhileAnUnrelatedBuildFrameIsOpen() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        UnitId zergling = new UnitId(kerrigan, CatalogFixtures.ZERG_ZERGLING, 0);
        Frame stackBefore = state.flow().stack().get(0);

        ReduceResult.Reduced destroyed = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.DestroyUnit(kerrigan, zergling)));

        assertEquals(List.of(new Event.UnitDestroyed(kerrigan, zergling)), destroyed.events());
        GameState next = destroyed.state();
        assertFalse(next.units().containsKey(zergling), "the unit is gone from state");
        assertEquals(stackBefore, next.flow().stack().get(0), "the open BuildFrame is untouched");
        assertEquals(8, next.orders().size(), "no order was revealed, executed, or returned");
    }

    /**
     * M4.7's exit criterion, end to end through the real facade ({@code EXEC-BG-070}, composing
     * with the already-implemented {@code EXEC-BG-080}): a chain of two consecutively-obstructed
     * players (Raynor, then Tassadar) is drawn past automatically, with no command from any
     * client, folding all the way through {@code Applier} rather than only asserting the decided
     * event list — both drawn cards land face-down in {@code eventCards} at
     * {@code EventCardLocation.DrawnUnread}, both planets' order stacks reflect the single real
     * return, and the turn cursor ends up back on Kerrigan.
     */
    @Test
    void aChainOfObstructedPlayersIsDrawnPastAutomaticallyThroughTheRealFacade() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlayerId tassadar = GameStateFixtures.TASSADAR;
        GameState state = GameStateFixtures.threePlayerExecutionPhaseWithConsecutiveObstruction();
        OrderId kerriganSecondBuild = new OrderId(kerrigan, OrderType.BUILD, false, 1);

        ReduceResult.Reduced reduced = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganSecondBuild)));

        assertEquals(6, reduced.events().size(),
                "OrderReturned + 2x(EventCardDrawn, ExecutionTurnAdvanced) + the command's own ExecutionTurnAdvanced");
        GameState next = reduced.state();
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertEquals(kerrigan, executionFrame.current(), "the cascade lands back on the only non-obstructed player");
        assertTrue(next.eventCards().values().stream()
                        .anyMatch(card -> card.location() instanceof EventCardLocation.DrawnUnread drawn
                                && drawn.player().equals(raynor)),
                "Raynor's forced draw was filed face-down");
        assertTrue(next.eventCards().values().stream()
                        .anyMatch(card -> card.location() instanceof EventCardLocation.DrawnUnread drawn
                                && drawn.player().equals(tassadar)),
                "Tassadar's forced draw was filed face-down");
        assertFalse(next.orders().containsKey(kerriganSecondBuild), "the one real execution actually returned its token");
        assertEquals(3, next.orders().size(), "Raynor's and Tassadar's buried orders are untouched by the cascade");
    }

    /**
     * {@code RuleId.SET_BG_010}/{@code RuleId.SET_BG_020} (M6.3): {@code legalCommands}/{@code
     * viewFor} are sane against a freshly bootstrapped game with zero new wiring on their own —
     * {@code Decider.decide}'s pre-dispatch cascade (see {@code SetupDecider}'s Javadoc) already
     * resolves {@code SET-BG-010} internally the moment any candidate {@code Command.ChooseFaction}
     * is tried, so exactly the randomly-determined first player — never the other seat — has
     * anything legal to do yet, one candidate per still-unclaimed {@link Faction}.
     */
    @Test
    void legalCommandsAndViewForAreSaneAgainstAFreshlyBootstrappedGame() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState state = GameState.newGame(
                TreePVector.from(List.of(player1, player2)), new Ruleset(false, HashTreePSet.empty()), 1L);

        List<Command> offeredToPlayer1 = engine.legalCommands(state, player1);
        List<Command> offeredToPlayer2 = engine.legalCommands(state, player2);

        List<Command> offeredToFirstPlayer =
                offeredToPlayer1.isEmpty() ? offeredToPlayer2 : offeredToPlayer1;
        List<Command> offeredToOtherPlayer =
                offeredToPlayer1.isEmpty() ? offeredToPlayer1 : offeredToPlayer2;
        assertTrue(offeredToOtherPlayer.isEmpty(), "only the determined first player has anything legal to do yet");
        assertEquals(Faction.values().length, offeredToFirstPlayer.size());
        assertTrue(offeredToFirstPlayer.stream().allMatch(command -> command instanceof Command.ChooseFaction));
        assertEquals(player1, engine.viewFor(state, player1).player());
    }

    /**
     * {@code RuleId.SET_BG_020}: once a faction is claimed, {@code legalCommands} stops offering it
     * to the next chooser — proving the exclusion is enforced through the same {@code decide}
     * predicate {@code legalCommands} tries, not a separate check that could drift from it.
     */
    @Test
    void legalCommandsNeverOffersAnAlreadyClaimedFaction() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState fresh = GameState.newGame(
                TreePVector.from(List.of(player1, player2)), new Ruleset(false, HashTreePSet.empty()), 1L);
        PlayerId firstChooser = engine.legalCommands(fresh, player1).isEmpty() ? player2 : player1;
        PlayerId secondChooser = firstChooser.equals(player1) ? player2 : player1;
        Command.ChooseFaction claimOvermind =
                new Command.ChooseFaction(firstChooser, Faction.OVERMIND);
        GameState afterFirstChoice = reduced(engine.reduce(fresh, claimOvermind));

        List<Command> offered = engine.legalCommands(afterFirstChoice, secondChooser);

        assertTrue(offered.stream().noneMatch(command ->
                command instanceof Command.ChooseFaction choose && choose.faction() == Faction.OVERMIND));
        assertEquals(Faction.values().length - 1, offered.size());
    }

    /**
     * {@code GAL-BG-030}…{@code 160}, {@code SET-BG-090}/{@code 100} (M6.5–M6.8), end to end
     * through the real facade: from a freshly bootstrapped 2-player game (both factions already
     * chosen, cascaded straight through to {@code SetupStep.PLACE_PLANETS_ROUND_1}), repeatedly
     * takes whichever command {@code legalCommands} offers first to whichever seat currently has
     * anything legal to do — proving the whole turn-order/forced-route/base-decision/
     * starting-forces machinery lands correctly through both placement rounds, the z-axis route
     * step, and starting-forces placement. The last {@code Command.PlaceStartingForces} then
     * cascades — with no further command needed — straight through {@code SPLIT_DECKS}/{@code
     * DRAW_STARTING_HANDS} into the game's first-ever {@code Frame.PlanningFrame} (M6's own exit
     * criterion), so the loop's own stopping condition is simply "the stack is no longer a {@code
     * Frame.SetupFrame} at all". Checks each player owns exactly one base, no planet left in
     * anyone's hand, every player's own z-axis-route turn resolved (placed or bounced per {@code
     * GAL-BG-120} alike, per the now-empty {@code pendingZAxisRoutePlacement}), every route a real
     * {@code NavigationRoute.NormalRoute} or {@code NavigationRoute.ZAxisRoute}, every player
     * owning his faction's full starting-unit roster, exactly one transport, and his race's
     * starting Worker Pool — plus {@code SET-BG-090}/{@code 100}'s own new facts: each player's
     * hand is exactly his race's printed limit, his technology deck holds every {@code
     * CardDef.TechnologyCard} his faction pool has, and the fresh {@code Frame.PlanningFrame}'s
     * {@code pending} is the real four-orders-per-player schedule.
     */
    @Test
    void twoPlayerGalaxyPlacementRunsEndToEndThroughStartingForcesIntoTheFirstPlanningFrame() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState state = GameState.newGame(
                TreePVector.from(List.of(player1, player2)), new Ruleset(false, HashTreePSet.empty()), 5L);
        PlayerId firstChooser = engine.legalCommands(state, player1).isEmpty() ? player2 : player1;
        PlayerId secondChooser = firstChooser.equals(player1) ? player2 : player1;
        state = reduced(engine.reduce(state, new Command.ChooseFaction(firstChooser, Faction.OVERMIND)));
        state = reduced(engine.reduce(state, new Command.ChooseFaction(secondChooser, Faction.RAYNOR)));

        Frame.SetupFrame afterDraw = assertInstanceOf(Frame.SetupFrame.class, state.flow().stack().get(0));
        assertEquals(SetupStep.PLACE_PLANETS_ROUND_1, afterDraw.step());

        int guard = 0;
        while (state.flow().stack().get(0) instanceof Frame.SetupFrame) {
            assertTrue(++guard < 300, "runaway loop driving galaxy placement");
            List<Command> offered = engine.legalCommands(state, player1);
            if (offered.isEmpty()) {
                offered = engine.legalCommands(state, player2);
            }
            assertFalse(offered.isEmpty(), "someone must have something legal to do while Setup is incomplete");
            state = reduced(engine.reduce(state, offered.get(0)));
        }

        assertEquals(2, state.bases().size(), "each player ends with exactly one base");
        assertEquals(0, state.planets().values().stream().filter(p -> p.inPlayerHand().isPresent()).count());
        assertFalse(state.routes().isEmpty());
        assertTrue(state.routes().values().stream()
                .allMatch(r -> r instanceof NavigationRoute.NormalRoute || r instanceof NavigationRoute.ZAxisRoute));
        for (PlayerId player : List.of(player1, player2)) {
            Player p = state.players().get(player);
            long unitCount = state.units().values().stream().filter(u -> u.id().owner().equals(player)).count();
            FactionSheetDef sheet = FactionSheetQuery.of(CatalogFixtures.m1Stub(), p.faction(), false);
            assertEquals(sheet.startingUnits().size(), unitCount);
            long transportCount =
                    state.transports().keySet().stream().filter(id -> id.owner().equals(player)).count();
            assertEquals(1, transportCount, "each player ends with exactly one starting transport");
            assertEquals(sheet.startingWorkers(), p.workerPool().available());
            assertEquals(sheet.combatCardHandLimit(), p.hand().size());
            // docs/plans/bw9-combat-technology-cards-plan.md BW9.3: factionCardPool() now also
            // carries BROOD_WAR_ONLY Technology cards, so the raw pool count must be filtered by
            // reachability under this (base-game) ruleset the same way SetupDecider.splitFactionDecks
            // itself gates p.technologyDeck() — mirrors the SetupDeciderStartingHandsTest fix BW9.2
            // already made for the same underlying reason.
            long technologyCardCount = CatalogFixtures.m1Stub().factionCardPool().get(p.faction()).stream()
                    .map(id -> CatalogFixtures.m1Stub().cards().get(id))
                    .filter(card -> card instanceof CardDef.TechnologyCard && CatalogAvailabilityQuery.isReachable(card, false))
                    .count();
            assertEquals(technologyCardCount, p.technologyDeck().size());
        }

        Frame.PlanningFrame planningFrame = assertInstanceOf(Frame.PlanningFrame.class, state.flow().stack().get(0));
        assertEquals(
                RoundQuery.fullPlacementSchedule(RoundQuery.seatingOrder(state), CatalogFixtures.m1Stub().ordersPerRound()),
                planningFrame.pending());

        engine.viewFor(state, player1);
        engine.viewFor(state, player2);
        assertEquals(state, roundTrip(state));
    }

    /**
     * {@code RuleId.GVF_BG_040}/{@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290}/{@code
     * RuleId.BTL_BG_300}/{@code RuleId.BTL_BG_140} (M8.6, Steps 7 and 9 — {@code BTL-BG-140}'s own
     * three sub-steps, reveal/compare/destroy, all fire within the one {@code
     * Command.ResolveSkirmish} call below), through {@code legalCommands} end to end: the same
     * Guardian-vs-Wraith-plus-Marine skirmish {@code BattleDeciderTest}'s own {@code
     * resolveSkirmishAwaitsATargetChoiceWhenTheFrontLineCanOnlyReachASupportingUnit} proves at the
     * {@code Decider.decide} layer — the Guardian (flying, can target ground but not flying) can't
     * reach the Wraith front-line, only the Marine supporting it — driven instead through the real
     * facade's {@code legalCommands}: {@code Command.ResolveSkirmish} is offered only to the
     * attacker; resolving it leaves both front lines alive (neither's final attack reaches the
     * other's final health) and awaits the defender's {@code Command.ChooseSkirmishTarget}
     * (offered only to Raynor, naming the Marine as the sole candidate, never to Kerrigan);
     * choosing it destroys the Marine and closes the skirmish, and since both front lines survived
     * ({@code BattleOutcome.BOTH_SURVIVE}), {@code RuleId.BTL_BG_290} forces every attacker
     * survivor — just the Guardian — to retreat, offering {@code Command.Retreat} only to
     * Kerrigan, into her own empty area 0 (destination legality reuses {@code
     * Command.TransportUnit}'s own route/friendly-area checks). A second, untouched Research order
     * keeps this from being the round's very last order, so the automatic Regrouping cascade
     * doesn't fire and complicate the assertions (mirrors {@code
     * BattleDeciderTest.pendingTargetChoiceState}'s own reasoning).
     */
    @Test
    void legalCommandsOffersChooseSkirmishTargetThenRetreatAcrossStepsSevenAndNine() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        OrderId order = new OrderId(kerrigan, OrderType.MOBILIZE, false, 0);
        OrderId untouchedOrder = new OrderId(raynor, OrderType.RESEARCH, false, 0);
        UnitId guardian = new UnitId(kerrigan, CatalogFixtures.ZERG_GUARDIAN, 0);
        UnitId wraith = new UnitId(raynor, CatalogFixtures.TERRAN_WRAITH, 0);
        UnitId marine = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0);
        CardId guardianStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.OVERMIND).get(6);
        CardId wraithStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(0);
        Skirmish skirmish = new Skirmish(
                guardian, wraith, HashTreePSet.singleton(marine),
                new Skirmish.CardPlacement(Optional.of(guardianStandard), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(wraithStandard), Optional.empty(), false));
        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(new CardId(9999)), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .unit(guardian, GameStateFixtures.PRIDEWATER, 1)
                .unit(wraith, GameStateFixtures.PRIDEWATER, 1)
                .unit(marine, GameStateFixtures.PRIDEWATER, 1)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, order, GameStateFixtures.PRIDEWATER, 1, kerrigan, raynor)
                                .withSkirmishes(TreePVector.singleton(skirmish)),
                        new Frame.ExecutionFrame(kerrigan, Optional.of(order)))
                .order(untouchedOrder, GameStateFixtures.PRIDEWATER)
                .order(order, GameStateFixtures.PRIDEWATER)
                .build();

        List<Command> beforeResolve = engine.legalCommands(state, kerrigan);
        assertTrue(beforeResolve.contains(new Command.ResolveSkirmish(kerrigan, order, 0)));
        assertTrue(engine.legalCommands(state, raynor).isEmpty(), "only the attacker resolves a skirmish");

        GameState afterResolve = reduced(engine.reduce(state, new Command.ResolveSkirmish(kerrigan, order, 0)));
        Frame.BattleFrame midChoice = assertInstanceOf(Frame.BattleFrame.class, afterResolve.flow().stack().get(0));
        assertTrue(midChoice.resolvingSkirmish().isPresent());
        assertTrue(afterResolve.units().containsKey(guardian),
                "sufficient strength but no reachable front line: neither dies yet");
        assertTrue(afterResolve.units().containsKey(wraith));

        List<Command> kerriganDuringChoice = engine.legalCommands(afterResolve, kerrigan);
        assertTrue(kerriganDuringChoice.stream().noneMatch(c -> c instanceof Command.ChooseSkirmishTarget),
                "Kerrigan's own front line reached nothing, so she owes no choice: " + kerriganDuringChoice);
        List<Command> raynorDuringChoice = engine.legalCommands(afterResolve, raynor);
        assertTrue(raynorDuringChoice.contains(new Command.ChooseSkirmishTarget(raynor, order, 0, marine)),
                "the Marine is the sole reachable candidate: " + raynorDuringChoice);

        GameState afterChoice = reduced(engine.reduce(
                afterResolve, new Command.ChooseSkirmishTarget(raynor, order, 0, marine)));
        assertFalse(afterChoice.units().containsKey(marine), "the chosen supporting unit is destroyed");
        assertTrue(afterChoice.units().containsKey(guardian), "both front lines survive: BattleOutcome.BOTH_SURVIVE");
        assertTrue(afterChoice.units().containsKey(wraith));

        Frame.BattleFrame midRetreat = assertInstanceOf(Frame.BattleFrame.class, afterChoice.flow().stack().get(0));
        assertEquals(BattleStep.RESOLVE_RETREATS, midRetreat.step());
        assertEquals(Optional.of(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1)), midRetreat.pendingRetreat(),
                "BOTH_SURVIVE forces every attacker survivor to retreat (RuleId.BTL_BG_290)");

        List<Command> kerriganDuringRetreat = engine.legalCommands(afterChoice, kerrigan);
        assertTrue(kerriganDuringRetreat.contains(
                new Command.Retreat(kerrigan, order, List.of(guardian), Optional.empty(), 0)));
        assertTrue(engine.legalCommands(afterChoice, raynor).isEmpty(),
                "the base game never sends the defender into a retreat");

        GameState afterRetreat = reduced(engine.reduce(
                afterChoice, new Command.Retreat(kerrigan, order, List.of(guardian), Optional.empty(), 0)));
        assertEquals(0, afterRetreat.units().get(guardian).inArea().orElseThrow().areaIndex(), "the Guardian retreats to its own empty area 0");
        assertInstanceOf(Frame.ExecutionFrame.class, afterRetreat.flow().stack().get(0),
                "the battle concludes and pops back to the enclosing ExecutionFrame");
        assertFalse(afterRetreat.orders().containsKey(order), "the attacker's order returns");

        engine.viewFor(afterRetreat, kerrigan);
        engine.viewFor(afterRetreat, raynor);
        assertEquals(afterRetreat, roundTrip(afterRetreat));
    }

    /**
     * {@code docs/plans/m8-combat-core-plan.md}'s M8.7 exit criterion (Decision 10): a full
     * round — Planning, Execution including a real resolved battle ({@code RuleId.CBT_BG_010}'s own
     * attacker/defender trigger, {@code RuleId.CBT_BG_020}'s single skirmish) through a mandatory
     * retreat, Regrouping — folded from a recorded command log to a known final state, through the
     * real facade alone. Kerrigan's Ultralisk (7 attack, 8 health with her seeded standard card) and
     * Raynor's Battlecruiser (7 attack, 8 health with his) each survive the other's attack
     * ({@code BattleOutcome.BOTH_SURVIVE}, {@code RuleId.CBT_BG_030}'s "if any defending units
     * remain the defender is victorious and the attacker must retreat"), so {@code
     * RuleId.BTL_BG_290} forces Kerrigan's own lone survivor to retreat — the mandatory-full-
     * retreat branch M8.6's own {@code aMobilizeOrderThatEntersAnEnemyAreaResolvesTheBattleInit
     * SequenceThroughTheEngineFacade} (mutual destruction) and {@code
     * legalCommandsOffersChooseSkirmishTargetThenRetreatAcrossStepsSevenAndNine} (a target-choice
     * detour) don't otherwise exercise here in a full-round context. Kerrigan's Zerg Healing draw
     * ({@code RuleId.BTL_BG_340}) fires unconditionally at the battle's close; her seeded
     * four-card draw pile covers Step 3's draw of three plus the healing draw exactly, and her
     * resulting five-card hand never approaches Zerg's six-card limit, so {@code
     * RuleId.REGR_BG_190}'s whole Steps 1-10 cascade folds automatically into the next round's
     * Planning Phase within the round's very last {@code Command.PassMobilizeStep} — mirroring
     * {@code aBuildOrderPurchasesAModuleThenFoundsABaseAcrossItsSubSteps}'s own "no Event cards,
     * no hand-limit overflow" shape, the exact conditions under which the whole cascade needs zero
     * further commands.
     */
    @Test
    void aFullRoundWithARealResolvedBattleAndAMandatoryRetreatFoldsThroughRegroupingIntoTheNextPlanningPhase() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId pridewater = GameStateFixtures.PRIDEWATER;
        PlanetId tarsonis = GameStateFixtures.TARSONIS;
        UnitId ultralisk = new UnitId(kerrigan, CatalogFixtures.ZERG_ULTRALISK, 0);
        UnitId battlecruiser = new UnitId(raynor, CatalogFixtures.TERRAN_BATTLECRUISER, 0);
        UnitId raynorTarsonisPlaceholder = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 5);
        CardId ultraStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.OVERMIND).get(7);
        // Terran Combat 11 (index 10): major (7, 7) plus M9.2's own "if your front-line unit is a
        // Battlecruiser, gain +1 health" — final (7, 8), preserving this test's scripted
        // "7 attack < 8 health both ways" arithmetic exactly (index 11's card grants +1 attack too,
        // which would let the Battlecruiser destroy the Ultralisk instead).
        CardId bcStandard = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(10);

        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(
                        new CardId(31001), new CardId(31002), new CardId(31003), new CardId(31004))),
                HashTreePSet.singleton(ultraStandard), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(new CardId(32001)),
                HashTreePSet.singleton(bcStandard), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());

        var seatingOrder = TreePVector.from(List.of(kerrigan, raynor));
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(pridewater, 2)
                .planet(tarsonis, 1)
                .unit(ultralisk, pridewater, 0)
                .unit(battlecruiser, pridewater, 1)
                .unit(raynorTarsonisPlaceholder, tarsonis, 0)
                .stack(new Frame.PlanningFrame(
                        RoundQuery.fullPlacementSchedule(seatingOrder, CatalogFixtures.ORDERS_PER_ROUND)))
                .build();

        // Planning: 8 placements, 2 Mobilize + 2 Build each, Kerrigan on Pridewater (where her
        // Ultralisk sits), Raynor on Tarsonis. Build, not Research (M10.2 gave Research a mandatory
        // per-order Event-card draw and RCH-BG-010 requires a friendly base neither player has
        // here — only units): each Build order's UPGRADES/BASE steps are both reachable (a unit,
        // no base, RuleId.BLD_BG_050/060) but purchase/found nothing, the same still-inert stand-in
        // shape Research used to be.
        for (OrderType type : List.of(OrderType.MOBILIZE, OrderType.BUILD, OrderType.MOBILIZE, OrderType.BUILD)) {
            state = reduced(engine.reduce(state, new Command.PlaceOrder(kerrigan, type, pridewater, false)));
            state = reduced(engine.reduce(state, new Command.PlaceOrder(raynor, type, tarsonis, false)));
        }
        assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0));

        OrderId kerriganBuild1 = new OrderId(kerrigan, OrderType.BUILD, false, 1);
        OrderId kerriganMobilize1 = new OrderId(kerrigan, OrderType.MOBILIZE, false, 1);
        OrderId kerriganBuild0 = new OrderId(kerrigan, OrderType.BUILD, false, 0);
        OrderId kerriganMobilize0 = new OrderId(kerrigan, OrderType.MOBILIZE, false, 0);
        OrderId raynorBuild1 = new OrderId(raynor, OrderType.BUILD, false, 1);
        OrderId raynorMobilize1 = new OrderId(raynor, OrderType.MOBILIZE, false, 1);
        OrderId raynorBuild0 = new OrderId(raynor, OrderType.BUILD, false, 0);
        OrderId raynorMobilize0 = new OrderId(raynor, OrderType.MOBILIZE, false, 0);

        // Turn 0: both Build orders — UPGRADES then BASE, purchasing/founding nothing (still inert).
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganBuild1)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, kerriganBuild1)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, kerriganBuild1)));
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorBuild1)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild1)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild1)));

        // Turn 1: Kerrigan's real battle — Move Units, then all nine BTL-BG-010 steps through a
        // mandatory retreat.
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganMobilize1)));
        state = reduced(engine.reduce(state, new Command.MoveUnit(kerrigan, kerriganMobilize1, ultralisk, 1)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(kerrigan, kerriganMobilize1)));
        assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0),
                "Move Units leaves the battle open at Step 2 rather than resolving outright (M9.5)");
        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(kerrigan, kerriganMobilize1)));
        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(raynor, kerriganMobilize1)));
        assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0),
                "Step 2 closing leaves the battle open at Step 4 rather than resolving outright (M8.3)");

        state = reduced(engine.reduce(
                state, new Command.PairSkirmish(kerrigan, kerriganMobilize1, ultralisk, battlecruiser)));
        state = reduced(engine.reduce(state, new Command.ConfirmArrangement(kerrigan, kerriganMobilize1)));
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(kerrigan, kerriganMobilize1)));
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(raynor, kerriganMobilize1)));
        state = reduced(engine.reduce(
                state, new Command.PlaceStandardCard(kerrigan, kerriganMobilize1, 0, ultraStandard)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(kerrigan, kerriganMobilize1)));
        state = reduced(engine.reduce(
                state, new Command.PlaceStandardCard(raynor, kerriganMobilize1, 0, bcStandard)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(raynor, kerriganMobilize1)));

        GameState afterResolve = reduced(engine.reduce(
                state, new Command.ResolveSkirmish(kerrigan, kerriganMobilize1, 0)));
        assertTrue(afterResolve.units().containsKey(ultralisk), "7 attack < 8 health both ways: both front lines survive");
        assertTrue(afterResolve.units().containsKey(battlecruiser));
        Frame.BattleFrame midRetreat = assertInstanceOf(Frame.BattleFrame.class, afterResolve.flow().stack().get(0));
        assertEquals(BattleStep.RESOLVE_RETREATS, midRetreat.step());
        assertEquals(Optional.of(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1)), midRetreat.pendingRetreat(),
                "BattleOutcome.BOTH_SURVIVE forces every attacker survivor to retreat (RuleId.BTL_BG_290)");
        state = afterResolve;

        state = reduced(engine.reduce(
                state, new Command.Retreat(kerrigan, kerriganMobilize1, List.of(ultralisk), Optional.empty(), 0)));
        assertEquals(0, state.units().get(ultralisk).inArea().orElseThrow().areaIndex(), "the Ultralisk retreats back to its own empty area 0");
        Frame.ExecutionFrame afterBattle = assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0),
                "the battle concludes (RuleId.BTL_BG_320) and the order returns");
        assertEquals(raynor, afterBattle.current(), "the turn hands off to Raynor next");

        // Raynor's own Mobilize order: nothing of his sits on Tarsonis, so Move Units closes as a
        // legal no-op (RuleId.MOB_BG_010).
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorMobilize1)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(raynor, raynorMobilize1)));

        // Turn 2: both Build orders again.
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganBuild0)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, kerriganBuild0)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, kerriganBuild0)));
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorBuild0)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild0)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild0)));

        // Turn 3: both remaining Mobilize orders, trivial no-op passes.
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganMobilize0)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(kerrigan, kerriganMobilize0)));
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorMobilize0)));
        ReduceResult.Reduced lastReduced = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.PassMobilizeStep(raynor, raynorMobilize0)));
        state = lastReduced.state();

        // Regrouping: nobody drew an Event card and nobody's hand exceeds their limit, so
        // RuleId.REGR_BG_190's whole Steps 1-10 cascade folds automatically into the next round's
        // Planning Phase within that very last PassMobilizeStep.
        assertEquals(1, state.flow().stack().size());
        Frame.PlanningFrame nextRoundFrame = assertInstanceOf(Frame.PlanningFrame.class, state.flow().stack().get(0),
                "the round's last order returning cascades Regrouping straight into the next Planning Phase");
        assertEquals(
                RoundQuery.fullPlacementSchedule(
                        TreePVector.from(List.of(raynor, kerrigan)), CatalogFixtures.ORDERS_PER_ROUND),
                nextRoundFrame.pending(), "RuleId.REGR_BG_190: first player rotates to Raynor");
        assertTrue(state.orders().isEmpty());
        assertTrue(state.units().containsKey(ultralisk), "the Ultralisk survived the battle and its retreat");
        assertTrue(state.units().containsKey(battlecruiser), "the Battlecruiser was never destroyed either");

        engine.viewFor(state, kerrigan);
        engine.viewFor(state, raynor);
        assertEquals(state, roundTrip(state));
    }

    /**
     * M9.8's own golden replay: a full round including a battle in which real, catalog-authored
     * keyword abilities from three different families — Gain/vs. ({@code KEY-BG-070}/{@code 110}),
     * Splash damage ({@code KEY-BG-140}…{@code 220}), and {@code BTL-BG-210}'s own timing family
     * (Scourge) — each materially change which units survive, not merely fire inertly. Three
     * skirmishes within one battle, each isolating one family:
     *
     * <p><b>Skirmish 0 (Gain):</b> Kerrigan's Ultralisk (Zerg Combat 8: major 7/8, no ability) vs.
     * Raynor's Battlecruiser (Terran Combat 12: major 7/8, {@code Gain(1, 1, ownFrontLineIs(
     * BATTLECRUISER))}). Without the Gain bonus the Battlecruiser's own attack (7) would fall short
     * of the Ultralisk's health (8) — the Ultralisk would survive; the bonus pushes it to 8, exactly
     * destroying it. The Ultralisk's own attack (7) still falls short of the boosted health (9), so
     * the Battlecruiser survives untouched.
     *
     * <p><b>Skirmish 1 (Splash):</b> Kerrigan's Mutalisk (Zerg Combat 14: major 7/8, {@code Splash(
     * GROUND, {Marine, Zealot, Zergling})}) vs. Raynor's first Marine (Terran Combat 1: major 6/4,
     * no ability). The Mutalisk's attack (7) destroys the Marine outright, crediting Kerrigan's own
     * splash trigger ({@code KEY-BG-150}); Step 8 then destroys a second, previously-untouched Marine
     * elsewhere in the area — a casualty ordinary combat alone never would have produced.
     *
     * <p><b>Skirmish 2 (Scourge):</b> Kerrigan's Scourge (Zerg Combat 10: major 0/8, {@code
     * Ability.Scourge}) vs. Raynor's Wraith (Terran Combat 9: major 6/7, no active ability — its own
     * printed {@code Gain(2, 0, ownFrontLineIs(GOLIATH), vs. flying)} never applies, since the front
     * line here is a Wraith, not a Goliath). Ordinary combat threatens neither: the Scourge's own
     * printed attack is always 0, and the Wraith's attack (6) falls short of the Scourge's health
     * (8) — without Scourge's own ability, both would simply survive. But {@code BTL-BG-210}'s own
     * end-of-Destroy-Units timing fires because the Scourge's own front line was not destroyed: it
     * destroys itself, and because the opposing front line (the Wraith) is flying, destroys that too
     * — a mutual kill neither side's printed combat values alone would ever produce.
     *
     * <p>Both sides end with exactly one survivor in the contested area (Kerrigan's Mutalisk;
     * Raynor's Battlecruiser), so {@code BTL-BG-290}'s {@code BOTH_SURVIVE} outcome forces the
     * Mutalisk's own mandatory retreat at Step 9, the same shape {@link
     * #aFullRoundWithARealResolvedBattleAndAMandatoryRetreatFoldsThroughRegroupingIntoTheNextPlanningPhase}
     * already proves end-to-end — this test's own new ground is the three families' material effect
     * on Steps 7/8, not the retreat tail itself.
     */
    @Test
    void aFullRoundWithABattleWhereThreeDifferentKeywordFamiliesEachMateriallyChangeTheOutcome() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId pridewater = GameStateFixtures.PRIDEWATER;
        PlanetId tarsonis = GameStateFixtures.TARSONIS;

        UnitId ultralisk = new UnitId(kerrigan, CatalogFixtures.ZERG_ULTRALISK, 0);
        UnitId mutalisk = new UnitId(kerrigan, CatalogFixtures.ZERG_MUTALISK, 0);
        UnitId scourge = new UnitId(kerrigan, CatalogFixtures.ZERG_SCOURGE, 0);
        UnitId battlecruiser = new UnitId(raynor, CatalogFixtures.TERRAN_BATTLECRUISER, 0);
        UnitId marine1 = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId marine2 = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 1);
        UnitId wraith = new UnitId(raynor, CatalogFixtures.TERRAN_WRAITH, 0);
        UnitId raynorTarsonisPlaceholder = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 3);

        List<CardId> zergPool = CatalogFixtures.m1Stub().factionCardPool().get(Faction.KERRIGAN);
        List<CardId> terranPool = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR);
        CardId zergCombat8 = zergPool.get(7);
        CardId zergCombat10 = zergPool.get(9);
        CardId zergCombat14 = zergPool.get(13);
        CardId terranCombat9 = terranPool.get(8);
        CardId terranCombat12 = terranPool.get(11);
        CardId terranCombat1 = terranPool.get(0);

        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(new CardId(31001), new CardId(31002), new CardId(31003), new CardId(31004))),
                HashTreePSet.from(List.of(zergCombat8, zergCombat14, zergCombat10)),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(new CardId(32001)),
                HashTreePSet.from(List.of(terranCombat12, terranCombat1, terranCombat9)),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());

        var seatingOrder = TreePVector.from(List.of(kerrigan, raynor));
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(pridewater, 2)
                .planet(tarsonis, 1)
                .unit(ultralisk, pridewater, 0)
                .unit(mutalisk, pridewater, 0)
                .unit(scourge, pridewater, 0)
                .unit(battlecruiser, pridewater, 1)
                .unit(marine1, pridewater, 1)
                .unit(marine2, pridewater, 1)
                .unit(wraith, pridewater, 1)
                .unit(raynorTarsonisPlaceholder, tarsonis, 0)
                .stack(new Frame.PlanningFrame(
                        RoundQuery.fullPlacementSchedule(seatingOrder, CatalogFixtures.ORDERS_PER_ROUND)))
                .build();

        // Planning: 8 placements, 2 Mobilize + 2 Build each (mirrors the M8.7 golden replay above;
        // Build, not Research — see that replay's own updated comment for why).
        for (OrderType type : List.of(OrderType.MOBILIZE, OrderType.BUILD, OrderType.MOBILIZE, OrderType.BUILD)) {
            state = reduced(engine.reduce(state, new Command.PlaceOrder(kerrigan, type, pridewater, false)));
            state = reduced(engine.reduce(state, new Command.PlaceOrder(raynor, type, tarsonis, false)));
        }
        assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0));

        OrderId kerriganBuild1 = new OrderId(kerrigan, OrderType.BUILD, false, 1);
        OrderId kerriganMobilize1 = new OrderId(kerrigan, OrderType.MOBILIZE, false, 1);
        OrderId kerriganBuild0 = new OrderId(kerrigan, OrderType.BUILD, false, 0);
        OrderId kerriganMobilize0 = new OrderId(kerrigan, OrderType.MOBILIZE, false, 0);
        OrderId raynorBuild1 = new OrderId(raynor, OrderType.BUILD, false, 1);
        OrderId raynorMobilize1 = new OrderId(raynor, OrderType.MOBILIZE, false, 1);
        OrderId raynorBuild0 = new OrderId(raynor, OrderType.BUILD, false, 0);
        OrderId raynorMobilize0 = new OrderId(raynor, OrderType.MOBILIZE, false, 0);

        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganBuild1)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, kerriganBuild1)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, kerriganBuild1)));
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorBuild1)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild1)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild1)));

        // Kerrigan's battle: Move Units brings all three attackers into Raynor's own area 1.
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganMobilize1)));
        state = reduced(engine.reduce(state, new Command.MoveUnit(kerrigan, kerriganMobilize1, ultralisk, 1)));
        state = reduced(engine.reduce(state, new Command.MoveUnit(kerrigan, kerriganMobilize1, mutalisk, 1)));
        state = reduced(engine.reduce(state, new Command.MoveUnit(kerrigan, kerriganMobilize1, scourge, 1)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(kerrigan, kerriganMobilize1)));
        assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0));
        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(kerrigan, kerriganMobilize1)));
        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(raynor, kerriganMobilize1)));

        // Step 4: Kerrigan pairs all three of her own units (her own front-line-eligible count, 3, is
        // the smaller side — Raynor's 4 — so RuleId.CBT_BG_050's maximal arrangement is exactly these
        // three pairs, leaving Raynor's second Marine as his own automatic support candidate).
        state = reduced(engine.reduce(state, new Command.PairSkirmish(kerrigan, kerriganMobilize1, ultralisk, battlecruiser)));
        state = reduced(engine.reduce(state, new Command.PairSkirmish(kerrigan, kerriganMobilize1, mutalisk, marine1)));
        state = reduced(engine.reduce(state, new Command.PairSkirmish(kerrigan, kerriganMobilize1, scourge, wraith)));
        state = reduced(engine.reduce(state, new Command.ConfirmArrangement(kerrigan, kerriganMobilize1)));

        // Step 5: Kerrigan has nothing left to assign (every one of her units is already front-line);
        // Raynor's own second Marine (CBT-BG-070's "every unit participates somehow") must be assigned
        // to one of his own skirmishes — skirmish 0, alongside the Battlecruiser.
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(kerrigan, kerriganMobilize1)));
        state = reduced(engine.reduce(state, new Command.AssignSupport(raynor, kerriganMobilize1, marine2, 0)));
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(raynor, kerriganMobilize1)));

        // Step 6: attacker's skirmishes fully, then the defender's.
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(kerrigan, kerriganMobilize1, 0, zergCombat8)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(kerrigan, kerriganMobilize1, 1, zergCombat14)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(kerrigan, kerriganMobilize1, 2, zergCombat10)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(kerrigan, kerriganMobilize1)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(raynor, kerriganMobilize1, 0, terranCombat12)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(raynor, kerriganMobilize1, 1, terranCombat1)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(raynor, kerriganMobilize1, 2, terranCombat9)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(raynor, kerriganMobilize1)));

        // Step 7, skirmish 0: Gain flips the Ultralisk's fate — see this test's own Javadoc.
        state = reduced(engine.reduce(state, new Command.ResolveSkirmish(kerrigan, kerriganMobilize1, 0)));
        assertFalse(state.units().containsKey(ultralisk),
                "base attack 7 < health 8 would survive; the Battlecruiser's own Gain(1, 1, ownFrontLineIs) makes it 8 >= 8");
        assertTrue(state.units().containsKey(battlecruiser), "7 attack < 9 boosted health: the Battlecruiser is never threatened");

        // Step 7, skirmish 1: ordinary destruction, but it also credits Kerrigan's own Splash trigger.
        state = reduced(engine.reduce(state, new Command.ResolveSkirmish(kerrigan, kerriganMobilize1, 1)));
        assertFalse(state.units().containsKey(marine1), "7 attack >= 4 health: the first Marine is destroyed outright");
        assertTrue(state.units().containsKey(mutalisk), "6 attack < 8 health: the Mutalisk is never threatened");
        assertTrue(state.units().containsKey(marine2), "Splash resolves later, at Step 8 — not as part of ordinary destruction");

        // Step 7, skirmish 2: ordinary combat threatens neither unit, but Scourge's own end-of-step
        // ability destroys both anyway — see this test's own Javadoc.
        state = reduced(engine.reduce(state, new Command.ResolveSkirmish(kerrigan, kerriganMobilize1, 2)));
        assertFalse(state.units().containsKey(scourge),
                "0 attack < 7 health and 6 attack < 8 health: ordinary combat threatens neither, but "
                        + "BTL-BG-210's own end-of-Destroy-Units timing destroys the Scourge's own front line anyway");
        assertFalse(state.units().containsKey(wraith),
                "the opposing front line is flying, so Scourge's own self-destruct destroys it too");

        // Step 8: Kerrigan's own Splash trigger from skirmish 1 destroys a second, untouched Marine —
        // a casualty ordinary combat alone never would have produced.
        Frame.BattleFrame atSplash = assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0));
        assertEquals(BattleStep.RESOLVE_SPLASH_DAMAGE, atSplash.step());
        state = reduced(engine.reduce(state, new Command.ChooseSplashCasualty(raynor, kerriganMobilize1, marine2)));
        assertFalse(state.units().containsKey(marine2), "the Splash-triggered casualty, distinct from skirmish 1's own victim");

        // Step 9: both sides still have exactly one survivor in the contested area (Kerrigan's
        // Mutalisk; Raynor's Battlecruiser) — BTL-BG-290's BOTH_SURVIVE outcome forces the Mutalisk's
        // own mandatory retreat.
        Frame.BattleFrame atRetreat = assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0));
        assertEquals(BattleStep.RESOLVE_RETREATS, atRetreat.step());
        assertEquals(Optional.of(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1)), atRetreat.pendingRetreat());
        state = reduced(engine.reduce(
                state, new Command.Retreat(kerrigan, kerriganMobilize1, List.of(mutalisk), Optional.empty(), 0)));
        assertEquals(0, state.units().get(mutalisk).inArea().orElseThrow().areaIndex());
        Frame.ExecutionFrame afterBattle = assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0),
                "the battle concludes (RuleId.BTL_BG_320) and the order returns");
        assertEquals(raynor, afterBattle.current());

        // Raynor's own Mobilize order: nothing of his sits anywhere else, so Move Units closes as a
        // legal no-op (RuleId.MOB_BG_010).
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorMobilize1)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(raynor, raynorMobilize1)));

        // Both remaining Build orders, then both remaining Mobilize orders (trivial no-op passes).
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganBuild0)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, kerriganBuild0)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(kerrigan, kerriganBuild0)));
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorBuild0)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild0)));
        state = reduced(engine.reduce(state, new Command.PassBuildStep(raynor, raynorBuild0)));
        state = reduced(engine.reduce(state, new Command.RevealOrder(kerrigan, pridewater)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(kerrigan, kerriganMobilize0)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(kerrigan, kerriganMobilize0)));
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorMobilize0)));
        ReduceResult.Reduced lastReduced = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.PassMobilizeStep(raynor, raynorMobilize0)));
        state = lastReduced.state();

        // Regrouping cascades automatically (nobody drew an Event card, nobody exceeds hand limits)
        // straight into the next round's Planning Phase, RuleId.REGR_BG_190.
        assertEquals(1, state.flow().stack().size());
        assertInstanceOf(Frame.PlanningFrame.class, state.flow().stack().get(0));
        assertTrue(state.orders().isEmpty());
        assertTrue(state.units().containsKey(mutalisk), "the Mutalisk survived the battle and its retreat");
        assertTrue(state.units().containsKey(battlecruiser));
        assertFalse(state.units().containsKey(ultralisk), "destroyed by Gain");
        assertFalse(state.units().containsKey(marine1), "destroyed by ordinary combat");
        assertFalse(state.units().containsKey(marine2), "destroyed by Splash");
        assertFalse(state.units().containsKey(scourge), "destroyed by its own end-of-step ability");
        assertFalse(state.units().containsKey(wraith), "destroyed by the Scourge's own self-destruct");

        engine.viewFor(state, kerrigan);
        engine.viewFor(state, raynor);
        assertEquals(state, roundTrip(state));
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.18's own close-out golden replay: a
     * Brood War-ruleset battle (seeded directly at {@code Frame.BattleFrame} — {@code
     * GuardTokenBattleDeciderTest}'s own shape, since the point here is the battle mechanics, not
     * re-proving Planning/Mobilize navigation) in which a real, catalog-authored Brood War card on
     * <em>each</em> side materially changes who survives, not merely fires inertly.
     *
     * <p><b>Skirmish 0 (Zerg's own Splash):</b> Kerrigan's Lurker (Zerg Combat 6, Brood War: major
     * 6/6 — Lurker matches that card's own icon set — {@code Splash(GROUND, any,
     * [OwnFrontLineIs(LURKER)])}) vs. Raynor's first Marine (Terran Combat 19, Brood War: minor 1/6,
     * since Marine doesn't match that card's own Goliath/Valkyrie icon set). The Lurker's major
     * attack (6) meets the Marine's minor health (6) exactly, destroying it; the Marine's own minor
     * attack (1) falls far short of the Lurker's major health (6), so the Lurker survives untouched
     * (and never reaches its own Cloaking's withdrawal choice — that's a "would be destroyed" facet
     * this scenario deliberately avoids, to keep the Splash story uncluttered). Because the
     * destroyed unit was the opposing front line, the Lurker's own Splash grant (gated on {@code
     * OwnFrontLineIs(LURKER)} — a genuinely Brood War-only combat card, not some base-game ability
     * riding a Brood War unit) triggers at Step 8, destroying a second, previously-untouched Marine
     * — a casualty ordinary combat alone never would have produced.
     *
     * <p><b>Skirmish 1 (Terran's own Gain):</b> Kerrigan's Mutalisk (Zerg Combat 14, Brood War:
     * major 7/8) vs. Raynor's Siege Tank (Terran Combat 15, Brood War: major 7/7, {@code
     * Gain(0, 1, OwnFrontLineIs(SIEGE_TANK))}). Without the Gain bonus the Siege Tank's own health
     * (7) would exactly meet the Mutalisk's attack (7 &gt;= 7) and be destroyed; the bonus pushes it
     * to 8, exactly surviving (7 &lt; 8). The Mutalisk's own health (8) comfortably exceeds the Siege
     * Tank's own attack (7) either way, so the Mutalisk is never threatened.
     *
     * <p>Both sides end with survivors in the contested area (Kerrigan's Lurker and Mutalisk;
     * Raynor's Siege Tank) — {@code BTL-BG-290}'s {@code BOTH_SURVIVE} outcome forces every one of
     * the attacker's own survivors to retreat.
     */
    @Test
    void aBroodWarBattleWhereARealCombatCardOnEachSideMateriallyChangesTheOutcome() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId pridewater = GameStateFixtures.PRIDEWATER;

        UnitId lurker = new UnitId(kerrigan, CatalogFixtures.ZERG_LURKER, 0);
        UnitId mutalisk = new UnitId(kerrigan, CatalogFixtures.ZERG_MUTALISK, 0);
        UnitId marine1 = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId marine2 = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 1);
        UnitId siegeTank = new UnitId(raynor, CatalogFixtures.TERRAN_SIEGE_TANK, 0);

        CardId zergCombat6 = broodWarCardId(Faction.KERRIGAN, "Zerg Combat 6");
        CardId zergCombat14 = broodWarCardId(Faction.KERRIGAN, "Zerg Combat 14");
        CardId terranCombat19 = broodWarCardId(Faction.RAYNOR, "Terran Combat 19");
        CardId terranCombat15 = broodWarCardId(Faction.RAYNOR, "Terran Combat 15");

        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.from(List.of(zergCombat6, zergCombat14)),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.from(List.of(terranCombat19, terranCombat15)),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());

        OrderId order = new OrderId(kerrigan, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(pridewater, 2)
                .order(order, pridewater)
                .unit(lurker, pridewater, 1)
                .unit(mutalisk, pridewater, 1)
                .unit(marine1, pridewater, 1)
                .unit(marine2, pridewater, 1)
                .unit(siegeTank, pridewater, 1)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, order, pridewater, 1, kerrigan, raynor)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(kerrigan, Optional.of(order)))
                .build();

        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(kerrigan, order)));
        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(raynor, order)));
        assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0));

        state = reduced(engine.reduce(state, new Command.PairSkirmish(kerrigan, order, lurker, marine1)));
        state = reduced(engine.reduce(state, new Command.PairSkirmish(kerrigan, order, mutalisk, siegeTank)));
        state = reduced(engine.reduce(state, new Command.ConfirmArrangement(kerrigan, order)));

        state = reduced(engine.reduce(state, new Command.ConfirmSupport(kerrigan, order)));
        state = reduced(engine.reduce(state, new Command.AssignSupport(raynor, order, marine2, 1)));
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(raynor, order)));

        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(kerrigan, order, 0, zergCombat6)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(kerrigan, order, 1, zergCombat14)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(kerrigan, order)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(raynor, order, 0, terranCombat19)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(raynor, order, 1, terranCombat15)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(raynor, order)));

        state = reduced(engine.reduce(state, new Command.ResolveSkirmish(kerrigan, order, 0)));
        assertFalse(state.units().containsKey(marine1), "minor health 6 <= the Lurker's major attack 6");
        assertTrue(state.units().containsKey(lurker), "minor attack 1 < the Lurker's own major health 6");

        state = reduced(engine.reduce(state, new Command.ResolveSkirmish(kerrigan, order, 1)));
        assertTrue(state.units().containsKey(siegeTank),
                "base health 7 would exactly meet attack 7, but Terran Combat 15's own Gain(0, 1) pushes it to 8");
        assertTrue(state.units().containsKey(mutalisk), "attack 7 < the Mutalisk's own major health 8 regardless");

        Frame.BattleFrame atSplash = assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0));
        assertEquals(BattleStep.RESOLVE_SPLASH_DAMAGE, atSplash.step(),
                "Zerg Combat 6's own Splash grant triggered off the Marine 1 kill in skirmish 0");
        state = reduced(engine.reduce(state, new Command.ChooseSplashCasualty(raynor, order, marine2)));
        assertFalse(state.units().containsKey(marine2), "the Splash-triggered casualty, distinct from skirmish 0's own victim");

        Frame.BattleFrame atRetreat = assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0));
        assertEquals(BattleStep.RESOLVE_RETREATS, atRetreat.step());
        assertEquals(Optional.of(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 2)), atRetreat.pendingRetreat(),
                "BOTH_SURVIVE: every one of the attacker's own survivors must retreat");
        state = reduced(engine.reduce(
                state, new Command.Retreat(kerrigan, order, List.of(lurker, mutalisk), Optional.empty(), 0)));

        // The battle concludes (RuleId.BTL_BG_320); this order was the round's only one, so its own
        // return cascades straight through Regrouping into the next round's Planning Phase, exactly
        // as the base-game golden replay above ends.
        assertEquals(1, state.flow().stack().size());
        assertInstanceOf(Frame.PlanningFrame.class, state.flow().stack().get(0));
        assertTrue(state.orders().isEmpty());
        assertEquals(0, state.units().get(lurker).inArea().orElseThrow().areaIndex());
        assertEquals(0, state.units().get(mutalisk).inArea().orElseThrow().areaIndex());
        assertEquals(1, state.units().get(siegeTank).inArea().orElseThrow().areaIndex(), "never threatened, never moved");

        engine.viewFor(state, kerrigan);
        engine.viewFor(state, raynor);
        assertEquals(state, roundTrip(state));
    }

    /** The real Brood War-only {@link CardId} for {@code printedName} in {@code faction}'s own deck. */
    private static CardId broodWarCardId(Faction faction, String printedName) {
        Catalog catalog = CatalogFixtures.m1Stub();
        for (CardId id : catalog.factionCardPool().get(faction)) {
            CardDef def = catalog.cards().get(id);
            if (def.printedName().equals(printedName) && def.availability() == ComponentAvailability.BROOD_WAR_ONLY) {
                return id;
            }
        }
        throw new IllegalStateException("no Brood War card named \"" + printedName + "\" in " + faction + "'s pool");
    }

    /**
     * {@code RuleId.BTL_BG_020}/{@code RuleId.BTL_BG_320} (M8.7's own multi-battle exit
     * criterion), through the real facade: two independent battles close out within the same
     * Execution Phase, each with a different attacker — Kerrigan's zergling against Raynor's
     * marine on Pridewater, then (after the turn hands off) Raynor's own second marine against
     * Kerrigan's second zergling on Tarsonis — both using the exact mutual-destruction combat-card
     * combo {@link #aMobilizeOrderThatEntersAnEnemyAreaResolvesTheBattleInitSequenceThroughTheEngineFacade}
     * already proves at the single-battle level (index-0 and index-1 standard cards give the same
     * (attack, health) pair for both races, so the math is symmetric regardless of which player
     * holds the attacker role). Each order's own token is placed into its own contested area
     * ({@code BTL-BG-020}) and removed again the instant its battle concludes ({@code
     * BTL-BG-320}) — proven here by the {@code Frame.BattleFrame} popping cleanly back to {@code
     * Frame.ExecutionFrame} between the two battles, not just at the very end — and with both
     * orders being the round's only two orders, the second battle's own conclusion also closes the
     * round into Regrouping.
     */
    @Test
    void twoDifferentPlayersEachResolveABattleInTheSameRoundThroughTheEngineFacade() {
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId pridewater = GameStateFixtures.PRIDEWATER;
        PlanetId tarsonis = GameStateFixtures.TARSONIS;
        OrderId kerriganOrder = new OrderId(kerrigan, OrderType.MOBILIZE, false, 0);
        OrderId raynorOrder = new OrderId(raynor, OrderType.MOBILIZE, false, 0);
        UnitId zergling0 = new UnitId(kerrigan, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId zergling1 = new UnitId(kerrigan, CatalogFixtures.ZERG_ZERGLING, 1);
        UnitId marine0 = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId marine1 = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 1);
        CardId kerriganStandard0 = CatalogFixtures.m1Stub().factionCardPool().get(Faction.OVERMIND).get(0);
        CardId kerriganStandard1 = CatalogFixtures.m1Stub().factionCardPool().get(Faction.OVERMIND).get(1);
        CardId raynorStandard0 = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(0);
        CardId raynorStandard1 = CatalogFixtures.m1Stub().factionCardPool().get(Faction.RAYNOR).get(1);

        Player kerriganPlayer = new Player(
                kerrigan, GameStateFixtures.factionOf(kerrigan), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(
                        new CardId(41001), new CardId(41002), new CardId(41003), new CardId(41004),
                        new CardId(41005), new CardId(41006))),
                HashTreePSet.from(List.of(kerriganStandard0, kerriganStandard1)),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynorPlayer = new Player(
                raynor, GameStateFixtures.factionOf(raynor), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(
                        new CardId(42001), new CardId(42002), new CardId(42003), new CardId(42004))),
                HashTreePSet.from(List.of(raynorStandard0, raynorStandard1)),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, raynor)
                .player(kerriganPlayer)
                .player(raynorPlayer)
                .planet(pridewater, 2)
                .planet(tarsonis, 2)
                .unit(zergling0, pridewater, 0)
                .unit(marine0, pridewater, 1)
                .unit(marine1, tarsonis, 0)
                .unit(zergling1, tarsonis, 1)
                // Both players' last units die at once in Battle B; their bases keep them in the game.
                .planet(new PlanetId("abaddon"), 2)
                .base(new BaseId(kerrigan, 0), new PlanetId("abaddon"), 0)
                .base(new BaseId(raynor, 0), new PlanetId("abaddon"), 1)
                .stack(
                        new Frame.MobilizeFrame(kerriganOrder, pridewater),
                        new Frame.ExecutionFrame(kerrigan, Optional.of(kerriganOrder)))
                .order(kerriganOrder, pridewater)
                .order(raynorOrder, tarsonis)
                .build();

        // Battle A: Kerrigan attacks Raynor on Pridewater — mutual destruction (M8.2's own combo).
        state = reduced(engine.reduce(state, new Command.MoveUnit(kerrigan, kerriganOrder, zergling0, 1)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(kerrigan, kerriganOrder)));
        assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0),
                "Battle A: RuleId.BTL_BG_020's token is placed");
        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(kerrigan, kerriganOrder)));
        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(raynor, kerriganOrder)));
        state = reduced(engine.reduce(state, new Command.PairSkirmish(kerrigan, kerriganOrder, zergling0, marine0)));
        state = reduced(engine.reduce(state, new Command.ConfirmArrangement(kerrigan, kerriganOrder)));
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(kerrigan, kerriganOrder)));
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(raynor, kerriganOrder)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(kerrigan, kerriganOrder, 0, kerriganStandard0)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(kerrigan, kerriganOrder)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(raynor, kerriganOrder, 0, raynorStandard0)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(raynor, kerriganOrder)));
        state = reduced(engine.reduce(state, new Command.ResolveSkirmish(kerrigan, kerriganOrder, 0)));

        assertFalse(state.units().containsKey(zergling0), "Battle A: mutual destruction");
        assertFalse(state.units().containsKey(marine0));
        Frame.ExecutionFrame betweenBattles = assertInstanceOf(Frame.ExecutionFrame.class, state.flow().stack().get(0),
                "Battle A concludes (RuleId.BTL_BG_320's token removal) and pops cleanly back");
        assertEquals(raynor, betweenBattles.current(), "the turn hands off to Raynor next");
        assertFalse(state.orders().containsKey(kerriganOrder), "Kerrigan's own order fully returned");
        assertTrue(state.orders().containsKey(raynorOrder), "Raynor's order is still untouched");

        // Battle B: Raynor attacks Kerrigan on Tarsonis — the same combo, roles reversed.
        state = reduced(engine.reduce(state, new Command.RevealOrder(raynor, tarsonis)));
        state = reduced(engine.reduce(state, new Command.ExecuteOrder(raynor, raynorOrder)));
        state = reduced(engine.reduce(state, new Command.MoveUnit(raynor, raynorOrder, marine1, 1)));
        state = reduced(engine.reduce(state, new Command.PassMobilizeStep(raynor, raynorOrder)));
        assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0),
                "Battle B: a fresh RuleId.BTL_BG_020 token placement");
        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(raynor, raynorOrder)));
        state = reduced(engine.reduce(state, new Command.PassStartOfBattleAbilities(kerrigan, raynorOrder)));
        state = reduced(engine.reduce(state, new Command.PairSkirmish(raynor, raynorOrder, marine1, zergling1)));
        state = reduced(engine.reduce(state, new Command.ConfirmArrangement(raynor, raynorOrder)));
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(raynor, raynorOrder)));
        state = reduced(engine.reduce(state, new Command.ConfirmSupport(kerrigan, raynorOrder)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(raynor, raynorOrder, 0, raynorStandard1)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(raynor, raynorOrder)));
        state = reduced(engine.reduce(state, new Command.PlaceStandardCard(kerrigan, raynorOrder, 0, kerriganStandard1)));
        state = reduced(engine.reduce(state, new Command.ConfirmCardPlacement(kerrigan, raynorOrder)));
        ReduceResult.Reduced lastReduced = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(state, new Command.ResolveSkirmish(raynor, raynorOrder, 0)));
        state = lastReduced.state();

        assertFalse(state.units().containsKey(marine1), "Battle B: mutual destruction again, roles reversed");
        assertFalse(state.units().containsKey(zergling1));
        assertTrue(state.orders().isEmpty(), "both of the round's only two orders have now returned");
        assertInstanceOf(Frame.PlanningFrame.class, state.flow().stack().get(0),
                "RuleId.RND_BG_020: the round's last order closes straight into Regrouping, and — nobody drew"
                        + " an Event card, and neither Zerg hand (Kerrigan's own two healing draws land her"
                        + " exactly at the six-card limit) exceeds its own limit — RuleId.REGR_BG_190 folds"
                        + " the whole cascade straight into the next Planning Phase");

        engine.viewFor(state, kerrigan);
        engine.viewFor(state, raynor);
        assertEquals(state, roundTrip(state));
    }

    // -- M11.6: Preemptive Action / Accelerated Progress through the real facade --

    private static Player minimalPlayer(PlayerId id) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * M11.6 exit criterion: Preemptive Action places a bonus order at Planning-phase-open, through
     * the real facade — {@code Engine.reduce}'s own {@code Decider.decide} dispatch, not a bare
     * {@code EventCardDecider} call — and the ordinary four-order schedule is untouched by it.
     */
    @Test
    void preemptiveActionPlacesABonusOrderThroughTheEngineFacade() {
        EventCardId preemptiveAction = eventCardNamed("Preemptive Action");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .player(minimalPlayer(GameStateFixtures.KERRIGAN))
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .eventCard(preemptiveAction, new EventCardLocation.InPlayArea(GameStateFixtures.KERRIGAN))
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)),
                        HashTreePSet.singleton(GameStateFixtures.KERRIGAN)))
                .build();

        GameState next = reduced(engine.reduce(state, new Command.UsePreemptiveAction(
                GameStateFixtures.KERRIGAN, preemptiveAction, OrderType.BUILD, false, GameStateFixtures.PRIDEWATER)));

        assertTrue(next.orders().containsKey(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0)),
                "the bonus order landed outside the ordinary schedule");
        Frame.PlanningFrame frame = assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(0));
        assertEquals(2, frame.pending().size(), "the ordinary four-order schedule is untouched");
        assertTrue(frame.pendingPreemptiveActionChoices().isEmpty());
        assertInstanceOf(EventCardLocation.Discarded.class, next.eventCards().get(preemptiveAction).location());

        engine.viewFor(next, GameStateFixtures.KERRIGAN);
        engine.viewFor(next, GameStateFixtures.RAYNOR);
        assertEquals(next, roundTrip(next));
    }

    /**
     * M11.6 exit criterion (Finding 6): Accelerated Progress's own recursion resolves correctly
     * through the real facade — {@code Engine.reduce}'s full {@code runAutoTransitions}/{@code
     * Applier} round trip, not a bare {@code Decider.decide} call.
     */
    @Test
    void acceleratedProgressChainResolvesThroughTheEngineFacade() {
        EventCardId acceleratedProgress = eventCardNamed("Accelerated Progress");
        EventCardId drawn = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(minimalPlayer(GameStateFixtures.KERRIGAN))
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(acceleratedProgress, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .eventDeck(drawn)
                .build();

        GameState afterDraw = reduced(engine.reduce(
                state, new Command.PlayEventCard(GameStateFixtures.KERRIGAN, acceleratedProgress)));

        assertInstanceOf(EventCardLocation.Discarded.class, afterDraw.eventCards().get(acceleratedProgress).location());
        assertInstanceOf(EventCardLocation.DrawnForImmediateExecution.class, afterDraw.eventCards().get(drawn).location());
        assertTrue(afterDraw.eventDeck().isEmpty());
        engine.viewFor(afterDraw, GameStateFixtures.KERRIGAN);
        engine.viewFor(afterDraw, GameStateFixtures.RAYNOR);
        assertEquals(afterDraw, roundTrip(afterDraw));

        GameState next = reduced(engine.reduce(
                afterDraw, new Command.ResolveDrawnEventCard(GameStateFixtures.KERRIGAN, drawn)));

        assertInstanceOf(EventCardLocation.InPlayArea.class, next.eventCards().get(drawn).location());

        engine.viewFor(next, GameStateFixtures.KERRIGAN);
        engine.viewFor(next, GameStateFixtures.RAYNOR);
        assertEquals(next, roundTrip(next));
    }

    /**
     * Gap-fix (reported live, GitHub issue #23): a player couldn't play a held Accelerated Progress
     * at all when the Event deck's own top card itself needs a resolution (here, The End Draws
     * Near's own gain-a-point-or-execute-another choice) — {@code LegalCommandGenerator
     * .legalPlayEventCards} only ever tried Accelerated Progress with an empty {@code resolutions}
     * map, so {@code Decider.decide} always refused it once the drawn card's own resolution came
     * back missing, and no legal command for playing it ever existed. An early version of this fix
     * "solved" that by having {@code legalCommands} compute the drawn card's resolution up front and
     * hand it back pre-filled — which necessarily leaked the still-undrawn card's identity to the
     * querying player through the shape of what was offered (caught in review; see {@link
     * #legalCommandsNeverNamesTheIdentityOfEventDecksHiddenTopCard}). The real fix splits Accelerated
     * Progress into two commands: {@code PlayEventCard} draws and reveals the card to its owner
     * ({@code Event.EventCardDrawnForImmediateExecution}, visible only to him, nothing offered in
     * {@code resolutions}), then {@code Command.ResolveDrawnEventCard} — offered only once that
     * reveal has already happened — finishes it, following {@code Frame.BattleFrame
     * .pendingAdaptiveDraw}'s own two-command precedent instead of leaking anything.
     */
    @Test
    void acceleratedProgressCanNowBePlayedWhenItsDrawnCardNeedsAResolution() {
        EventCardId acceleratedProgress = eventCardNamed("Accelerated Progress");
        EventCardId endDrawsNear = eventCardNamed("The End Draws Near");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(minimalPlayer(GameStateFixtures.KERRIGAN))
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(acceleratedProgress, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .eventDeck(endDrawsNear)
                .build();

        List<Command> legalBeforeDraw = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        Command playAcceleratedProgress = legalBeforeDraw.stream()
                .filter(c -> c.equals(new Command.PlayEventCard(GameStateFixtures.KERRIGAN, acceleratedProgress)))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Accelerated Progress itself needs no resolution to play"));

        GameState afterDraw = reduced(engine.reduce(state, playAcceleratedProgress));
        assertEquals(Optional.of(endDrawsNear),
                engine.legalCommands(afterDraw, GameStateFixtures.KERRIGAN).stream()
                        .filter(Command.ResolveDrawnEventCard.class::isInstance)
                        .map(Command.ResolveDrawnEventCard.class::cast)
                        .map(Command.ResolveDrawnEventCard::card)
                        .findFirst());

        List<Command> legalAfterDraw = engine.legalCommands(afterDraw, GameStateFixtures.KERRIGAN);
        Command resolveEndDrawsNear = legalAfterDraw.stream()
                .filter(Command.ResolveDrawnEventCard.class::isInstance)
                .map(Command.ResolveDrawnEventCard.class::cast)
                .filter(c -> c.card().equals(endDrawsNear)
                        && c.resolutions().get(endDrawsNear) instanceof EventCardResolution.GainConquestPointChoice)
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "no legal command resolves the drawn The End Draws Near card via its gain-a-point branch"));
        assertFalse(legalAfterDraw.stream().anyMatch(Command.PlayEventCard.class::isInstance),
                "an ordinary PlayEventCard must stay refused while a recursive resolution is pending");

        GameState next = reduced(engine.reduce(afterDraw, resolveEndDrawsNear));
        assertInstanceOf(EventCardLocation.InCommonPlayArea.class, next.eventCards().get(endDrawsNear).location());
        assertEquals(1, next.players().get(GameStateFixtures.KERRIGAN).conquestPoints());

        engine.viewFor(next, GameStateFixtures.KERRIGAN);
        engine.viewFor(next, GameStateFixtures.RAYNOR);
        assertEquals(next, roundTrip(next));
    }

    /**
     * Gap-fix (reported live, GitHub issue #23): {@code LegalCommandGenerator} never enumerated a
     * {@code resolutions} entry for the card a recursive Event-card effect reaches into (Informant's
     * stolen card, The End Draws Near's "execute another"), so a candidate naming one of those
     * families was always tried with an empty map and refused by {@code decide} whenever the nested
     * card needed a resolution of its own — leaving no legal command to play it at all. Accelerated
     * Progress's own recursive target — {@code state.eventDeck()}'s top card — is deliberately
     * <em>not</em> included in that same-command fix: unlike Informant's target (public, sitting in
     * an opponent's {@code InPlayArea}) or The End Draws Near's (the player's own other held card),
     * the Event deck's order is genuinely hidden info ({@code PlayerView} blanks it), so naming it in
     * a {@code Command} that {@code legalCommands(state, player)} hands back to that very player
     * would leak it before he's drawn anything — a real regression an early version of this fix
     * introduced, caught in review. Accelerated Progress gets its own fix instead — a genuine
     * two-command "reveal via event, then resolve" flow, {@link
     * #acceleratedProgressCanNowBePlayedWhenItsDrawnCardNeedsAResolution} — but this test locks in
     * that the ordinary same-command path specifically never leaks, independent of that.
     */
    @Test
    void legalCommandsNeverNamesTheIdentityOfEventDecksHiddenTopCard() {
        EventCardId acceleratedProgress = eventCardNamed("Accelerated Progress");
        EventCardId endDrawsNear = eventCardNamed("The End Draws Near");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(minimalPlayer(GameStateFixtures.KERRIGAN))
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(acceleratedProgress, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .eventDeck(endDrawsNear)
                .build();

        List<Command> legal = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        for (Command command : legal) {
            if (command instanceof Command.PlayEventCard play) {
                assertFalse(play.resolutions().containsKey(endDrawsNear),
                        "a legal command must never name the identity of a still-undrawn Event "
                                + "card — state.eventDeck() order is hidden info");
            }
        }
    }

    /**
     * Gap-fix (GitHub issue #23, the safe half): The End Draws Near's own "execute another"
     * recursion now correctly reaches into a nested card's own resolution when that nested card
     * needs one — here, Flagship's own {@code GainUnitsChoice} destination. Safe to enumerate
     * because the target is one of the player's own other already-{@code Revealed} cards, adding no
     * information he doesn't already have (unlike Accelerated Progress's deck-peek, deliberately
     * excluded — see {@link #legalCommandsNeverNamesTheIdentityOfEventDecksHiddenTopCard}).
     */
    @Test
    void legalCommandsOffersTheEndDrawsNearExecutingAnotherHeldCardThatItselfNeedsAResolution() {
        EventCardId endDrawsNear = eventCardNamed("The End Draws Near");
        EventCardId flagship = eventCardNamed("Flagship");
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(minimalPlayer(GameStateFixtures.KERRIGAN))
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(endDrawsNear, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .eventCard(flagship, new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .build();

        List<Command> legal = engine.legalCommands(state, GameStateFixtures.KERRIGAN);
        Optional<Command.PlayEventCard> playEndDrawsNear = legal.stream()
                .filter(Command.PlayEventCard.class::isInstance)
                .map(Command.PlayEventCard.class::cast)
                .filter(c -> c.cards().equals(TreePVector.singleton(endDrawsNear)))
                .filter(c -> c.resolutions().get(endDrawsNear)
                        instanceof EventCardResolution.ExecuteAnotherEventCardChoice choice
                        && choice.card().equals(flagship))
                .findFirst();
        assertTrue(playEndDrawsNear.isPresent(),
                "no legal command executes The End Draws Near's own \"execute another\" branch into "
                        + "Flagship even though both cards, and Flagship's own destination options, "
                        + "are already fully known to the player");

        GameState next = reduced(engine.reduce(state, playEndDrawsNear.get()));
        assertInstanceOf(EventCardLocation.InCommonPlayArea.class, next.eventCards().get(endDrawsNear).location());
        assertInstanceOf(EventCardLocation.Discarded.class, next.eventCards().get(flagship).location());
        assertTrue(next.units().values().stream()
                .anyMatch(u -> u.id().owner().equals(GameStateFixtures.KERRIGAN)),
                "Flagship's own gift was granted as part of the same recursive resolution");

        engine.viewFor(next, GameStateFixtures.KERRIGAN);
        engine.viewFor(next, GameStateFixtures.RAYNOR);
        assertEquals(next, roundTrip(next));
    }

    /** M11.6: {@code legalCommands} offers {@code UsePreemptiveAction}/{@code DeclinePreemptiveAction} only while owed. */
    @Test
    void legalCommandsOffersPreemptiveActionOnlyWhileTheChoiceIsPending() {
        EventCardId preemptiveAction = eventCardNamed("Preemptive Action");
        GameState pending = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .player(minimalPlayer(GameStateFixtures.KERRIGAN))
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .eventCard(preemptiveAction, new EventCardLocation.InPlayArea(GameStateFixtures.KERRIGAN))
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)),
                        HashTreePSet.singleton(GameStateFixtures.KERRIGAN)))
                .build();

        List<Command> legal = engine.legalCommands(pending, GameStateFixtures.KERRIGAN);
        assertTrue(legal.contains(new Command.DeclinePreemptiveAction(GameStateFixtures.KERRIGAN)));
        assertTrue(legal.stream().anyMatch(Command.UsePreemptiveAction.class::isInstance));
        assertFalse(legal.stream().anyMatch(Command.PlaceOrder.class::isInstance),
                "ordinary placement is paused while the Preemptive Action choice is pending");

        GameState notPending = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .player(minimalPlayer(GameStateFixtures.KERRIGAN))
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .eventCard(preemptiveAction, new EventCardLocation.InPlayArea(GameStateFixtures.KERRIGAN))
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR))))
                .build();

        List<Command> legalWithoutPending = engine.legalCommands(notPending, GameStateFixtures.KERRIGAN);
        assertFalse(legalWithoutPending.stream().anyMatch(Command.UsePreemptiveAction.class::isInstance));
        assertFalse(legalWithoutPending.stream().anyMatch(Command.DeclinePreemptiveAction.class::isInstance));
        assertTrue(legalWithoutPending.stream().anyMatch(Command.PlaceOrder.class::isInstance));
    }

    /** M11.6: {@code legalCommands} offers {@code UseDoubleTime} only while an order sits revealed for its holder. */
    @Test
    void legalCommandsOffersDoubleTimeOnlyWhileAnOrderIsRevealed() {
        EventCardId doubleTime = eventCardNamed("Double Time");
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);
        GameState revealed = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(minimalPlayer(GameStateFixtures.KERRIGAN))
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .order(order, GameStateFixtures.PRIDEWATER)
                .eventCard(doubleTime, new EventCardLocation.InPlayArea(GameStateFixtures.KERRIGAN))
                .eventDeck(CatalogFixtures.EVENT_CARD_NORMAL)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.of(order)))
                .build();

        assertTrue(engine.legalCommands(revealed, GameStateFixtures.KERRIGAN).stream()
                .anyMatch(Command.UseDoubleTime.class::isInstance));

        GameState unrevealed = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .player(minimalPlayer(GameStateFixtures.KERRIGAN))
                .player(minimalPlayer(GameStateFixtures.RAYNOR))
                .order(order, GameStateFixtures.PRIDEWATER)
                .eventCard(doubleTime, new EventCardLocation.InPlayArea(GameStateFixtures.KERRIGAN))
                .eventDeck(CatalogFixtures.EVENT_CARD_NORMAL)
                .stack(new Frame.ExecutionFrame(GameStateFixtures.KERRIGAN, Optional.empty()))
                .build();

        assertFalse(engine.legalCommands(unrevealed, GameStateFixtures.KERRIGAN).stream()
                .anyMatch(Command.UseDoubleTime.class::isInstance));
    }

    private static List<PlayerId> ownersOf(GameState state, PlanetId planet) {
        return state.orderStacks().get(planet).stream().map(OrderId::owner).toList();
    }

    private static GameState roundTrip(GameState state) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(state);
            }
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (GameState) in.readObject();
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError("GameState failed to round-trip through serialization", e);
        }
    }
}
