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
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlanetId;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Side;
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
 * (a Mobilize order on CHAR) via {@code Command.ExecuteOrder}, then asserts the cascade tail that
 * follows {@code Event.OrderReturned}/{@code Event.RegroupingPhaseBegan} — the leading two events
 * {@code DeciderRegroupingTransitionTest} already covers. Every fixture's expected tail now also
 * carries M5.4's Steps 5–7 continuation (see {@code RegroupingDeciderStepsFiveThroughSevenTest}
 * for that milestone's own dedicated coverage): {@code CatalogFixtures.m1Stub}'s CHAR/TARSONIS
 * conquest-point values mean a fixture leaving a player in sole control of CHAR's area 0 emits an
 * {@code Event.ConquestPointsGained} here too (worth 1; TARSONIS's area 0 is worth 0), and every
 * fixture is far below Step 6's 15-point threshold, so none of them ever end the game.
 */
class RegroupingDeciderTest {

    private static final PlanetId CHAR = GameStateFixtures.CHAR;
    private static final PlanetId TARSONIS = GameStateFixtures.TARSONIS;
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final OrderId KERRIGAN_MOBILIZE = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);

    private static GameState withBoard(Consumer<GameStateBuilder> board) {
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(emptyPlayer(KERRIGAN))
                .player(emptyPlayer(RAYNOR))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(KERRIGAN_MOBILIZE)))
                .order(KERRIGAN_MOBILIZE, CHAR);
        board.accept(builder);
        return builder.build();
    }

    private static Player emptyPlayer(PlayerId id) {
        return new Player(
                id, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false);
    }

    private static List<Event> cascadeTail(GameState state) {
        return cascadeTail(state, CatalogFixtures.m1Stub());
    }

    private static List<Event> cascadeTail(GameState state, Catalog catalog) {
        DecideOutcome outcome = Decider.decide(state, catalog, new Command.ExecuteOrder(KERRIGAN, KERRIGAN_MOBILIZE));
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
        events.add(new Event.PlanningPhaseBegan(RAYNOR, NEW_ROUND_SCHEDULE));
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
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                Map.of(), defs, TreePVector.empty(), Map.of(), Map.of(), Map.of(), 4);
    }

    /**
     * {@code RuleId.REGR_BG_020}: a base sharing its area with an enemy unit is destroyed. Kerrigan
     * keeps a second, untouched unit on TARSONIS (area 0, printed conquest value 0 — no effect on
     * this fixture's expected {@code Event.ConquestPointsGained}) purely so this destruction doesn't
     * also zero her out and trigger {@code RuleId.WIN_BG_090} — that cascade is {@code
     * DeciderEliminationTest}'s own dedicated scope, not this one's.
     */
    @Test
    void baseSharingAnAreaWithAnEnemyUnitIsDestroyed() {
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        UnitId raynorMarine = new UnitId(CatalogFixtures.TERRAN_MARINE, 0);
        UnitId kerriganZergling = new UnitId(CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = withBoard(b -> b
                .planet(CHAR, 1)
                .planet(TARSONIS, 1)
                .base(kerriganBase, CHAR, 0)
                .unit(raynorMarine, RAYNOR, CHAR, 0)
                .unit(kerriganZergling, KERRIGAN, TARSONIS, 0));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.BaseDestroyed(KERRIGAN, kerriganBase),
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.ConquestPointsGained(RAYNOR, 1),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /** {@code RuleId.REGR_BG_030}: a transport with no friendly base on either connected planet is destroyed. */
    @Test
    void transportWithNoFriendlyBaseOnEitherConnectedPlanetIsDestroyed() {
        RouteId route = new RouteId(0);
        TransportId kerriganTransport = new TransportId(KERRIGAN, 0);
        GameState state = withBoard(b -> b
                .planet(CHAR, 1)
                .planet(TARSONIS, 1)
                .route(route, new RouteEndpoint(CHAR, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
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

    /** {@code RuleId.REGR_BG_030}: a transport survives if either connected planet still has a friendly base. */
    @Test
    void transportWithAFriendlyBaseOnOneConnectedPlanetSurvives() {
        RouteId route = new RouteId(0);
        TransportId kerriganTransport = new TransportId(KERRIGAN, 0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        // Kerrigan already legitimately owns TARSONIS's one catalog-defined Resource card here
        // (his own base, no enemy) — Steps 2/3 both leave it untouched, isolating this fixture to
        // Step 1's transport check alone.
        ResourceCardId.AreaResourceCardId tarsonisCard = new ResourceCardId.AreaResourceCardId(TARSONIS, 0);
        GameState state = withBoard(b -> b
                .planet(CHAR, 1)
                .planet(TARSONIS, 1)
                .route(route, new RouteEndpoint(CHAR, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .transport(kerriganTransport, route)
                .base(kerriganBase, TARSONIS, 0)
                .resourceCard(tarsonisCard, KERRIGAN));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                cascadeTail(state));
    }

    /** {@code RuleId.REGR_BG_040}: a Resource card is lost when its owner has no base on its planet at all. */
    @Test
    void resourceCardIsLostWhenOwnerHasNoBaseOnItsPlanet() {
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(CHAR, 0);
        GameState state = withBoard(b -> b
                .planet(CHAR, 1)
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
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(CHAR, 0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = withBoard(b -> b
                .planet(CHAR, 1)
                .base(kerriganBase, CHAR, 0)
                .base(raynorBase, CHAR, 0)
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
        ResourceCardId.AreaResourceCardId area0 = new ResourceCardId.AreaResourceCardId(CHAR, 0);
        ResourceCardId.AreaResourceCardId area1 = new ResourceCardId.AreaResourceCardId(CHAR, 1);
        GameState state = withBoard(b -> b
                .planet(CHAR, 2)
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

    /** {@code RuleId.REGR_BG_070}: a player gains the Resource card for a friendly area on a planet where he has a base. */
    @Test
    void playerGainsTheResourceCardForAFriendlyAreaOnAPlanetWhereHeHasABase() {
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(TARSONIS, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        UnitId raynorMarine = new UnitId(CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = withBoard(b -> b
                .planet(TARSONIS, 1)
                .base(raynorBase, TARSONIS, 0)
                .unit(raynorMarine, RAYNOR, TARSONIS, 0));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.ResourceCardGained(RAYNOR, card),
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
        ResourceCardId.AreaResourceCardId emptyAreaCard = new ResourceCardId.AreaResourceCardId(CHAR, 1);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        Catalog catalog = catalogWithResourceCards(emptyAreaCard);
        GameState state = withBoard(b -> b
                .planet(CHAR, 2)
                .base(kerriganBase, CHAR, 0));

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
        ResourceCardId.AreaResourceCardId emptyAreaCard = new ResourceCardId.AreaResourceCardId(CHAR, 1);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 2);
        Catalog catalog = catalogWithResourceCards(emptyAreaCard);
        GameState state = withBoard(b -> b
                .planet(CHAR, 3)
                .base(kerriganBase, CHAR, 0)
                .base(raynorBase, CHAR, 2));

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
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(CHAR, 0);
        Player kerrigan = new Player(
                KERRIGAN, 0, new WorkerPool(2, 1, HashTreePMap.singleton(card, 1)),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false);
        GameState state = withBoard(b -> b.planet(CHAR, 1).player(kerrigan));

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
