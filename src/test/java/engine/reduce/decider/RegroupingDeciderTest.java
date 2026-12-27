package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.CatalogFixtures;
import engine.catalog.ResourceCardDef;
import engine.catalog.ResourceType;
import engine.catalog.Catalog;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.GuardTokenId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlanetId;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.catalog.Side;
import engine.state.TransportId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * M5.3 ({@code RuleId.REGR_BG_020}…{@code RuleId.REGR_BG_100}): Steps 1–4's automatic destroy/
 * lose/gain/retrieve cascade, folded inline the instant a command's own events end the Execution
 * Phase — see {@code RegroupingDecider.resolveSteps1Through7} and {@code
 * Decider.resolveRegroupingCascade}. Every fixture here closes out Kerrigan's one remaining order
 * (a BUILD order on PRIDEWATER whose {@code Frame.BuildFrame} is already open at {@link
 * BuildStep#BASE} — the fixed order's last step, so {@code Command.PassBuildStep} closes it
 * unconditionally regardless of board state, immune to whatever base/unit presence the individual
 * fixture below gives Kerrigan on PRIDEWATER — mirrors {@code
 * GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOnlyOrderInBuildFrameAtBaseStep}) via
 * {@code Command.PassBuildStep}, then asserts the cascade tail that follows {@code
 * Event.OrderReturned}/{@code Event.RegroupingPhaseBegan} — the leading two events {@code
 * DeciderRegroupingTransitionTest} already covers. Every fixture's expected tail now also
 * carries M5.4's Steps 5–7 continuation (see {@code RegroupingDeciderStepsFiveThroughSevenTest}
 * for that milestone's own dedicated coverage): with the real 12-planet galaxy (M6.1/M6.10),
 * PRIDEWATER's area 0 is worth 0 conquest points and TARSONIS's area 0 is worth 1, so a fixture
 * leaving a player in sole control of TARSONIS's area 0 emits an {@code Event.ConquestPointsGained}
 * here too, and every fixture is far below Step 6's 15-point threshold, so none of them ever end
 * the game.
 */
class RegroupingDeciderTest {

    private static final PlanetId PRIDEWATER = GameStateFixtures.PRIDEWATER;
    private static final PlanetId TARSONIS = GameStateFixtures.TARSONIS;
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final OrderId KERRIGAN_BUILD = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);

    private static GameState withBoard(Consumer<GameStateBuilder> board) {
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(emptyPlayer(KERRIGAN))
                .player(emptyPlayer(RAYNOR))
                .stack(
                        new Frame.BuildFrame(BuildStep.BASE, KERRIGAN_BUILD, PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(KERRIGAN_BUILD)))
                .order(KERRIGAN_BUILD, PRIDEWATER);
        board.accept(builder);
        return builder.build();
    }

    private static Player emptyPlayer(PlayerId id) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static List<Event> cascadeTail(GameState state) {
        return cascadeTail(state, CatalogFixtures.m1Stub());
    }

    private static List<Event> cascadeTail(GameState state, Catalog catalog) {
        DecideOutcome outcome = Decider.decide(state, catalog, new Command.PassBuildStep(KERRIGAN, KERRIGAN_BUILD));
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        // events[0]=OrderReturned, events[1]=RegroupingPhaseBegan — DeciderRegroupingTransitionTest's scope.
        return decided.events().subList(2, decided.events().size());
    }

    /**
     * Every fixture here seeds empty hands and draws no Event card this round, so M5.6's cascade
     * continuation falls straight through Steps 8–10 the instant Step 7 lands on {@code
     * PLAY_EVENT_CARDS}: nobody owes an Event-card turn or a Combat-card discard, so the round
     * closes out immediately in the same {@code decide} call ({@code turnOrder} is {@code
     * [KERRIGAN, RAYNOR]}, first player Kerrigan, so Raynor is next and the fresh round's schedule
     * starts with him).
     */
    private static List<Event> withRoundClosing(List<Event> leading) {
        List<Event> events = new java.util.ArrayList<>(leading);
        events.add(new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS));
        events.add(new Event.FirstPlayerPassed(RAYNOR));
        events.add(new Event.PlanningPhaseBegan(2, RAYNOR, NEW_ROUND_SCHEDULE));
        return events;
    }

    private static final org.pcollections.PVector<PlayerId> NEW_ROUND_SCHEDULE = TreePVector.from(List.of(
            RAYNOR, KERRIGAN, RAYNOR, KERRIGAN, RAYNOR, KERRIGAN, RAYNOR, KERRIGAN));

    private static Catalog catalogWithResourceCards(ResourceCardId.AreaResourceCardId... ids) {
        Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> defs = new LinkedHashMap<>();
        for (ResourceCardId.AreaResourceCardId id : ids) {
            defs.put(id, new ResourceCardDef(ResourceType.MINERAL, 3));
        }
        return new Catalog(
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                defs, TreePVector.empty(), Map.of(), 4,
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), 12);
    }

    /**
     * {@code RuleId.REGR_BG_020}: a base sharing its area with an enemy unit is destroyed. Kerrigan
     * keeps a second, untouched unit on TARSONIS (area 0, real printed conquest value 1 — the real
     * galaxy's {@code Event.ConquestPointsGained} for this fixture) purely so this destruction
     * doesn't also zero her out and trigger {@code RuleId.WIN_BG_090} — that cascade is {@code
     * DeciderEliminationTest}'s own dedicated scope, not this one's. Raynor's marine ends up alone
     * on PRIDEWATER's area 0 once Kerrigan's base there is destroyed, but that area is worth 0 for
     * real and neither player has a base left on PRIDEWATER at all, so Step 3 grants nothing there.
     */
    @Test
    void baseSharingAnAreaWithAnEnemyUnitIsDestroyed() {
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        UnitId raynorMarine = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId kerriganZergling = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 1)
                .planet(TARSONIS, 1)
                .base(kerriganBase, PRIDEWATER, 0)
                .unit(raynorMarine, PRIDEWATER, 0)
                .unit(kerriganZergling, TARSONIS, 0));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.BaseDestroyed(KERRIGAN, kerriganBase),
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.ConquestPointsGained(KERRIGAN, 1),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /**
     * {@code RuleId.REGR_BW_025} (BW4.3): an installation sharing its area with an enemy unit is
     * destroyed too — a base's own parallel destruction condition, sharing {@code
     * RegroupingQuery.hasEnemyUnitInArea}'s identical trigger. Mirrors {@link
     * #baseSharingAnAreaWithAnEnemyUnitIsDestroyed} in every other respect, including its own
     * conquest-point tail (Kerrigan never had a base on PRIDEWATER either way, so Steps 2/3 stay
     * a no-op for that planet regardless of which entity — base or installation — was destroyed).
     */
    @Test
    void installationSharingAnAreaWithAnEnemyUnitIsDestroyed() {
        engine.state.InstallationId kerriganInstallation =
                new engine.state.InstallationId(KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER, 0);
        UnitId raynorMarine = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId kerriganZergling = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 1)
                .planet(TARSONIS, 1)
                .installation(kerriganInstallation, PRIDEWATER, 0)
                .unit(raynorMarine, PRIDEWATER, 0)
                .unit(kerriganZergling, TARSONIS, 0));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.InstallationDestroyed(KERRIGAN, kerriganInstallation),
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.ConquestPointsGained(KERRIGAN, 1),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /**
     * {@code RuleId.DEF_BW_070} (BW6): a guard token whose area now holds an enemy unit is
     * discarded at Step 1 too — the adopted-interpretation timing {@code docs/rules.md}'s own
     * {@code DEF-BW-070} note records, sharing {@link #baseSharingAnAreaWithAnEnemyUnitIsDestroyed}
     * 's identical trigger and fixture shape (no base/installation in this one, so nothing else
     * about Step 1 fires alongside it).
     */
    @Test
    void guardTokenSharingAnAreaWithAnEnemyUnitIsDiscarded() {
        GuardTokenId kerriganToken = new GuardTokenId(KERRIGAN, 0);
        UnitId raynorMarine = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId kerriganZergling = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 1)
                .planet(TARSONIS, 1)
                .guardToken(kerriganToken, PRIDEWATER, 0)
                .unit(raynorMarine, PRIDEWATER, 0)
                .unit(kerriganZergling, TARSONIS, 0));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.GuardTokenDiscarded(KERRIGAN, kerriganToken),
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.ConquestPointsGained(KERRIGAN, 1),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /** {@code RuleId.REGR_BG_030}/{@code RuleId.CORE_BG_090}: a transport with no friendly base on either connected planet is destroyed. */
    @Test
    void transportWithNoFriendlyBaseOnEitherConnectedPlanetIsDestroyed() {
        RouteId route = new RouteId(0);
        TransportId kerriganTransport = new TransportId(KERRIGAN, 0);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 1)
                .planet(TARSONIS, 1)
                .route(route, new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .transport(kerriganTransport, route));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.TransportDestroyed(KERRIGAN, kerriganTransport),
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /**
     * (Return To Aiur, BW11, {@code RuleId.LEAD_BW_050}) a protected player's unsupported transport
     * survives Step 1; Step 10 then counts the protection down.
     */
    @Test
    void transportImmunityShieldsAnUnsupportedTransportFromStepOne() {
        RouteId route = new RouteId(0);
        TransportId kerriganTransport = new TransportId(KERRIGAN, 0);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 1)
                .planet(TARSONIS, 1)
                .route(route, new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .transport(kerriganTransport, route)
                .transportImmunity(KERRIGAN, 1));

        List<Event> events = new java.util.ArrayList<>(List.of(
                new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS),
                new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS),
                new Event.TransportImmunityCountedDown(KERRIGAN, 0),
                new Event.FirstPlayerPassed(RAYNOR),
                new Event.PlanningPhaseBegan(2, RAYNOR, NEW_ROUND_SCHEDULE)));
        assertEquals(events, cascadeTail(state));
    }

    /** {@code RuleId.REGR_BG_030}: a transport survives if either connected planet still has a friendly base. */
    @Test
    void transportWithAFriendlyBaseOnOneConnectedPlanetSurvives() {
        RouteId route = new RouteId(0);
        TransportId kerriganTransport = new TransportId(KERRIGAN, 0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        // Kerrigan already legitimately owns TARSONIS's area-1 Resource card here (his own base
        // somewhere on the planet, no enemy in area 1) — Step 2 leaves it untouched, isolating
        // that half of this fixture to Step 1's transport check alone. Steps 3/5 are not fully
        // inert though: Kerrigan is TARSONIS's sole base holder, so RuleId.REGR_BG_080 still
        // grants her the planet's other empty resource area (2, MINERAL) fresh, and her base sits
        // on area 0 (real conquest value 1), so Step 5 credits her that too.
        ResourceCardId.AreaResourceCardId tarsonisCard = new ResourceCardId.AreaResourceCardId(TARSONIS, 1);
        ResourceCardId.AreaResourceCardId otherEmptyCard = new ResourceCardId.AreaResourceCardId(TARSONIS, 2);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 1)
                .planet(TARSONIS, 3)
                .route(route, new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .transport(kerriganTransport, route)
                .base(kerriganBase, TARSONIS, 0)
                .resourceCard(tarsonisCard, KERRIGAN));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.ResourceCardGained(KERRIGAN, otherEmptyCard),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.ConquestPointsGained(KERRIGAN, 1),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /** {@code RuleId.REGR_BG_040}: a Resource card is lost when its owner has no base on its planet at all. */
    @Test
    void resourceCardIsLostWhenOwnerHasNoBaseOnItsPlanet() {
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(PRIDEWATER, 0);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 1)
                .resourceCard(card, KERRIGAN));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.ResourceCardLost(KERRIGAN, card),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /**
     * {@code RuleId.REGR_BG_040}: a Resource card is lost when an enemy base shares its area, even
     * though its owner still has his own base on the same planet — the "no enemy unit or base"
     * half of the keep condition, isolated from an enemy <em>unit</em> (which Step 1 would have
     * destroyed the base over already, per {@code RuleId.REGR_BG_020}).
     */
    @Test
    void resourceCardIsLostWhenAnEnemyBaseSharesItsAreaDespiteAFriendlyBaseOnThePlanet() {
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(PRIDEWATER, 0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 1)
                .base(kerriganBase, PRIDEWATER, 0)
                .base(raynorBase, PRIDEWATER, 0)
                .resourceCard(card, KERRIGAN));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.ResourceCardLost(KERRIGAN, card),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /**
     * {@code RuleId.REGR_BG_050}: losing a planet's Resource cards because of no base there applies
     * to every card the player held on that planet, not just one.
     */
    @Test
    void losingResourceCardsAppliesToEveryCardTheOwnerHeldOnAPlanetWithNoBase() {
        ResourceCardId.AreaResourceCardId area0 = new ResourceCardId.AreaResourceCardId(PRIDEWATER, 0);
        ResourceCardId.AreaResourceCardId area1 = new ResourceCardId.AreaResourceCardId(PRIDEWATER, 1);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 2)
                .resourceCard(area0, KERRIGAN)
                .resourceCard(area1, KERRIGAN));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.ResourceCardLost(KERRIGAN, area0),
                        new Event.ResourceCardLost(KERRIGAN, area1),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /**
     * {@code RuleId.REGR_BG_070}: a player gains the Resource card for a friendly area on a planet
     * where he has a base — TARSONIS's area 0 carries no Resource card for real, so this exercises
     * it via area 1 (GAS) instead. Real TARSONIS also has one other resource-bearing area (2,
     * MINERAL) which stays empty here, so this fixture incidentally exercises {@code
     * RuleId.REGR_BG_080} too (Raynor is the planet's sole base holder) — {@link
     * #soleBaseHolderGainsTheResourceCardForAnEmptyAreaOnThePlanet} below isolates that rule with
     * its own single-card catalog instead.
     */
    @Test
    void playerGainsTheResourceCardForAFriendlyAreaOnAPlanetWhereHeHasABase() {
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(TARSONIS, 1);
        ResourceCardId.AreaResourceCardId otherEmptyCard = new ResourceCardId.AreaResourceCardId(TARSONIS, 2);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        UnitId raynorMarine = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = withBoard(b -> b
                .planet(TARSONIS, 3)
                .base(raynorBase, TARSONIS, 1)
                .unit(raynorMarine, TARSONIS, 1));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.ResourceCardGained(RAYNOR, card),
                        new Event.ResourceCardGained(RAYNOR, otherEmptyCard),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /**
     * {@code RuleId.REGR_BG_080}: the sole base holder on a planet also gains the Resource card for
     * an empty area there — a catalog with a second, empty-area card def (M1's stub catalog only
     * defines area 0 of each illustrative planet) isolates this from {@code REGR-BG-070}'s own
     * friendly-area grant.
     */
    @Test
    void soleBaseHolderGainsTheResourceCardForAnEmptyAreaOnThePlanet() {
        ResourceCardId.AreaResourceCardId emptyAreaCard = new ResourceCardId.AreaResourceCardId(PRIDEWATER, 1);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        Catalog catalog = catalogWithResourceCards(emptyAreaCard);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 2)
                .base(kerriganBase, PRIDEWATER, 0));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.ResourceCardGained(KERRIGAN, emptyAreaCard),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state, catalog));
    }

    /** {@code RuleId.REGR_BG_080}: not granted once another player also has a base on the same planet. */
    @Test
    void emptyAreaIsNotGainedWhenAnotherPlayerAlsoHasABaseOnThePlanet() {
        ResourceCardId.AreaResourceCardId emptyAreaCard = new ResourceCardId.AreaResourceCardId(PRIDEWATER, 1);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 2);
        Catalog catalog = catalogWithResourceCards(emptyAreaCard);
        GameState state = withBoard(b -> b
                .planet(PRIDEWATER, 3)
                .base(kerriganBase, PRIDEWATER, 0)
                .base(raynorBase, PRIDEWATER, 2));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state, catalog));
    }

    /** {@code RuleId.REGR_BG_100}: only a player with something to retrieve gets {@code Event.WorkersRetrieved}. */
    @Test
    void workersRetrievedOnlyForPlayersWithSomethingToRetrieve() {
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(PRIDEWATER, 0);
        Player kerrigan = new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, new WorkerPool(2, 1, HashTreePMap.singleton(card, 1)),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = withBoard(b -> b.planet(PRIDEWATER, 1).player(kerrigan));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.WorkersRetrieved(KERRIGAN),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }
}
