package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.state.BaseId;
import engine.state.BuildStep;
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
import engine.state.VictoryKind;
import engine.state.VictoryResolution;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * M5.4 ({@code RuleId.REGR_BG_110}…{@code RuleId.REGR_BG_130}, {@code RuleId.WIN_BG_010}…{@code
 * RuleId.WIN_BG_030}, {@code RuleId.WIN_BG_110}): Steps 5–7's conquest-point gain, Normal Victory
 * check, and Special Victory's documented no-op — the continuation of {@code
 * RegroupingDeciderTest}'s M5.3 coverage, proving {@code RegroupingDecider} actually calls into
 * {@code engine.query.WinQuery} (which {@code WinQueryTest} exercises directly). Every fixture
 * closes out Kerrigan's one remaining order (a BUILD order on PRIDEWATER whose {@code
 * Frame.BuildFrame} is already open at {@link BuildStep#BASE} — the fixed order's last step, so
 * {@code Command.PassBuildStep} closes it regardless of board state; one unit was built, so {@code
 * RuleId.EXEC_BG_055} draws nothing), mirroring
 * {@code RegroupingDeciderTest}'s own fix once Research got real content at M10.2, via {@code
 * Command.PassBuildStep}, then asserts the cascade tail from {@code
 * RegroupingStep.GAIN_CONQUEST_POINTS} onward.
 */
class RegroupingDeciderStepsFiveThroughSevenTest {

    private static final PlanetId PRIDEWATER = GameStateFixtures.PRIDEWATER;
    private static final PlanetId TARSONIS = GameStateFixtures.TARSONIS;
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final PlayerId ALDARIS = new PlayerId("aldaris");
    private static final OrderId KERRIGAN_BUILD = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);

    private static GameState withBoard(List<PlayerId> turnOrder, List<Player> players, Consumer<GameStateBuilder> board) {
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(turnOrder.get(0))
                .turnOrder(turnOrder.toArray(new PlayerId[0]))
                .stack(
                        new Frame.BuildFrame(BuildStep.BASE, KERRIGAN_BUILD, PRIDEWATER, 1, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(KERRIGAN_BUILD)))
                .order(KERRIGAN_BUILD, PRIDEWATER);
        for (Player player : players) {
            builder.player(player);
        }
        board.accept(builder);
        return builder.build();
    }

    private static Player player(PlayerId id, int conquestPoints) {
        return new Player(
                id, GameStateFixtures.factionOf(id), conquestPoints, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** Everything from Step 5's {@code Event.RegroupingStepAdvanced} marker onward. */
    private static List<Event> stepsFiveOnward(GameState state) {
        return stepsFiveOnward(state, CatalogFixtures.m1Stub());
    }

    private static List<Event> stepsFiveOnward(GameState state, Catalog catalog) {
        DecideOutcome outcome = Decider.decide(state, catalog, new Command.PassBuildStep(KERRIGAN, KERRIGAN_BUILD));
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        List<Event> events = decided.events();
        int index = events.indexOf(new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS));
        return events.subList(index, events.size());
    }

    /**
     * Both fixtures reaching Step 8 here seed empty hands and draw no Event card, so M5.6's
     * cascade continuation falls straight through Steps 8–10 the instant Step 7 lands on {@code
     * PLAY_EVENT_CARDS} — {@code turnOrder} is {@code [KERRIGAN, RAYNOR]}, first player Kerrigan,
     * so Raynor is next and the fresh round's schedule starts with him.
     */
    private static List<Event> withRoundClosing(List<Event> leading) {
        List<Event> events = new java.util.ArrayList<>(leading);
        events.add(new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS));
        events.add(new Event.FirstPlayerPassed(RAYNOR));
        events.add(new Event.PlanningPhaseBegan(2, RAYNOR, TreePVector.from(List.of(
                RAYNOR, KERRIGAN, RAYNOR, KERRIGAN, RAYNOR, KERRIGAN, RAYNOR, KERRIGAN))));
        return events;
    }

    /** {@code RuleId.REGR_BG_110}: a player's conquest-point gain sums every controlled area, across planets. */
    @Test
    void conquestPointsGainedSumsEveryControlledAreaAcrossPlanets() {
        engine.state.PlanetId vyctorV = new engine.state.PlanetId(CatalogFixtures.VYCTOR_V.name());
        GameState state = withBoard(List.of(KERRIGAN, RAYNOR), List.of(player(KERRIGAN, 0), player(RAYNOR, 0)), b -> b
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .planet(vyctorV, 2)
                // TARSONIS's area 0 is worth 1; VYCTOR_V's area 0 is worth 2; PRIDEWATER's areas
                // are all worth 0 for real (real base-game galaxy, M6.1/M6.10).
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .base(new BaseId(KERRIGAN, 1), TARSONIS, 0)
                .base(new BaseId(KERRIGAN, 2), vyctorV, 0));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.ConquestPointsGained(KERRIGAN, 3),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                stepsFiveOnward(state));
    }

    /**
     * {@code RuleId.REGR_BG_120}/{@code RuleId.WIN_BG_020}: reaching the 15-point threshold ends
     * the game immediately — the cascade stops at {@code Event.GameEnded}, never reaching Step 7.
     */
    @Test
    void normalVictoryEndsTheGameTheInstantAPlayerReachesTheThreshold() {
        // TARSONIS's area 0 is worth 1 real conquest point (PRIDEWATER's own area 0 is worth 0).
        GameState state = withBoard(List.of(KERRIGAN, RAYNOR), List.of(player(KERRIGAN, 14), player(RAYNOR, 0)), b -> b
                .planet(TARSONIS, 1)
                .base(new BaseId(KERRIGAN, 0), TARSONIS, 0));

        assertCascadeEndsWith(
                List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.ConquestPointsGained(KERRIGAN, 1),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY)),
                VictoryKind.NORMAL, KERRIGAN, stepsFiveOnward(state));
    }

    /**
     * {@code RuleId.WIN_BG_110}: Aldaris's own threshold stays 15 while every other player needs
     * 20 — Aldaris's 15 total triggers the check, but {@code RuleId.WIN_BG_020}'s winner is
     * whichever player has the most conquest points overall, even one who hasn't personally
     * crossed his own (raised) threshold this check.
     */
    @Test
    void normalVictoryWinnerIsTheMostConquestPointsEvenIfTheTriggeringPlayerIsNotTheLeader() {
        GameState state = withBoard(List.of(KERRIGAN, ALDARIS), List.of(player(KERRIGAN, 18), player(ALDARIS, 15)), b -> { });

        assertCascadeEndsWith(
                List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY)),
                VictoryKind.NORMAL, KERRIGAN, stepsFiveOnward(state));
    }

    /**
     * {@code RuleId.REGR_BG_130}/{@code RuleId.WIN_BG_040}: with neither player's own faction
     * objective satisfied, Step 7 advances cleanly regardless of the Event deck's top card.
     */
    @Test
    void belowThresholdContinuesCleanlyThroughStepsSixAndSevenWithoutEndingTheGame() {
        GameState state = withBoard(List.of(KERRIGAN, RAYNOR), List.of(player(KERRIGAN, 0), player(RAYNOR, 0)), b -> { });

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                stepsFiveOnward(state));
    }

    /**
     * {@code RuleId.WIN_BG_060}: Raynor's own objective (6 resource areas — Bhekar Ro's 3 plus
     * Pridewater's own 3) is fully satisfied, but the Event deck's top card is Stage I, so Step 7
     * still cannot fire — play continues normally instead of ending the game.
     */
    @Test
    void satisfiedObjectiveDoesNotEndTheGameOutsideStageIII() {
        PlanetId bhekarRo = new PlanetId(CatalogFixtures.BHEKAR_RO.name());
        GameState state = withBoard(List.of(KERRIGAN, RAYNOR), List.of(player(KERRIGAN, 0), player(RAYNOR, 0)), b -> b
                .eventDeck(CatalogFixtures.EVENT_CARD_NORMAL)
                .planet(bhekarRo, 3).planet(PRIDEWATER, 3)
                .base(new BaseId(RAYNOR, 0), bhekarRo, 0)
                .base(new BaseId(RAYNOR, 1), bhekarRo, 1)
                .base(new BaseId(RAYNOR, 2), bhekarRo, 2)
                .base(new BaseId(RAYNOR, 3), PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 4), PRIDEWATER, 1)
                .base(new BaseId(RAYNOR, 5), PRIDEWATER, 2));

        assertEquals(
                withRoundClosing(List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS))),
                stepsFiveOnward(state));
    }

    /**
     * {@code RuleId.WIN_BG_040}/{@code RuleId.WIN_BG_060}: the same board as {@link
     * #satisfiedObjectiveDoesNotEndTheGameOutsideStageIII}, but with a Stage III card on top —
     * Raynor's own Special Victory fires for real, ending the game at Step 7 rather than reaching
     * Step 8 at all.
     */
    @Test
    void satisfiedObjectiveEndsTheGameAtStepSevenDuringStageIII() {
        PlanetId bhekarRo = new PlanetId(CatalogFixtures.BHEKAR_RO.name());
        GameState state = withBoard(List.of(KERRIGAN, RAYNOR), List.of(player(KERRIGAN, 0), player(RAYNOR, 0)), b -> b
                .eventDeck(CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR)
                .planet(bhekarRo, 3).planet(PRIDEWATER, 3)
                .base(new BaseId(RAYNOR, 0), bhekarRo, 0)
                .base(new BaseId(RAYNOR, 1), bhekarRo, 1)
                .base(new BaseId(RAYNOR, 2), bhekarRo, 2)
                .base(new BaseId(RAYNOR, 3), PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 4), PRIDEWATER, 1)
                .base(new BaseId(RAYNOR, 5), PRIDEWATER, 2));

        assertCascadeEndsWith(
                List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY)),
                VictoryKind.SPECIAL, RAYNOR, stepsFiveOnward(state));
    }

    /**
     * {@code RuleId.WIN_BG_050}: Kerrigan (3 conquest-point areas — Tarsonis/Braken/Chau Sara's own
     * area 0) and Raynor (6 resource areas) both satisfy their own objective in the same Step 7.
     * Kerrigan's own controlled areas are themselves conquest-point-bearing, so Step 5 credits her
     * 3 points while Raynor's own resource areas credit him none — the tiebreak resolves to
     * Kerrigan alone without falling through to the {@code RuleId.WIN_BG_030} chain.
     */
    @Test
    void simultaneousQualifiersResolveViaTheConquestPointTiebreak() {
        PlanetId braken = new PlanetId(CatalogFixtures.BRAKEN.name());
        PlanetId chauSara = new PlanetId(CatalogFixtures.CHAU_SARA.name());
        PlanetId bhekarRo = new PlanetId(CatalogFixtures.BHEKAR_RO.name());
        GameState state = withBoard(List.of(KERRIGAN, RAYNOR), List.of(player(KERRIGAN, 0), player(RAYNOR, 0)), b -> b
                .eventDeck(CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR)
                .planet(TARSONIS, 3).planet(braken, 3).planet(chauSara, 3).planet(bhekarRo, 3).planet(PRIDEWATER, 3)
                .base(new BaseId(KERRIGAN, 0), TARSONIS, 0)
                .base(new BaseId(KERRIGAN, 1), braken, 0)
                .base(new BaseId(KERRIGAN, 2), chauSara, 0)
                .base(new BaseId(RAYNOR, 0), bhekarRo, 0)
                .base(new BaseId(RAYNOR, 1), bhekarRo, 1)
                .base(new BaseId(RAYNOR, 2), bhekarRo, 2)
                .base(new BaseId(RAYNOR, 3), PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 4), PRIDEWATER, 1)
                .base(new BaseId(RAYNOR, 5), PRIDEWATER, 2));

        List<Event> events = stepsFiveOnward(state);

        assertCascadeEndsWith(
                List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.ConquestPointsGained(KERRIGAN, 3),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY)),
                VictoryKind.SPECIAL, KERRIGAN, events);
        // The event names everyone who qualified, not just whoever the tiebreak then picked.
        VictoryResolution.Special special = assertInstanceOf(VictoryResolution.Special.class,
                assertInstanceOf(Event.GameEnded.class, events.get(events.size() - 1)).resolution());
        assertEquals(HashTreePSet.from(List.of(KERRIGAN, RAYNOR)), special.qualifiers());
    }

    /**
     * {@code RuleId.WIN_BG_130}: Aldaris being in play (and his own raised Normal Victory
     * threshold, {@code RuleId.WIN_BG_110}) does not gate or suppress Kerrigan's own Special
     * Victory check — her 3 conquest-point areas still win Step 7 outright, with Aldaris (no
     * catalog objective of his own) never a candidate at all.
     */
    @Test
    void aldarisInPlayDoesNotSuppressAnotherFactionsSpecialVictory() {
        PlanetId braken = new PlanetId(CatalogFixtures.BRAKEN.name());
        PlanetId chauSara = new PlanetId(CatalogFixtures.CHAU_SARA.name());
        GameState state = withBoard(List.of(KERRIGAN, ALDARIS), List.of(player(KERRIGAN, 0), player(ALDARIS, 0)), b -> b
                .eventDeck(CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR)
                .planet(TARSONIS, 3).planet(braken, 3).planet(chauSara, 3)
                .base(new BaseId(KERRIGAN, 0), TARSONIS, 0)
                .base(new BaseId(KERRIGAN, 1), braken, 0)
                .base(new BaseId(KERRIGAN, 2), chauSara, 0));

        assertCascadeEndsWith(
                List.of(
                        new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.ConquestPointsGained(KERRIGAN, 3),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY)),
                VictoryKind.SPECIAL, KERRIGAN, stepsFiveOnward(state));
    }

    /**
     * {@code RuleId.WIN_BG_020}/{@code RuleId.WIN_BG_110}: {@code VictoryResolution.Normal} names
     * every player who actually crossed his own threshold, and each candidate's own number —
     * Aldaris's 15 trips the check while Kerrigan, on 18, is below her raised 20 and so never
     * appears among the crossers, yet still wins on points. The one case where "who ended it" and
     * "who won it" are genuinely different players, which is the whole reason the event carries
     * both.
     */
    @Test
    void normalVictoryCarriesTheThresholdCrossersAndThresholdsOntoTheEvent() {
        GameState state = withBoard(List.of(KERRIGAN, ALDARIS), List.of(player(KERRIGAN, 18), player(ALDARIS, 15)), b -> { });

        List<Event> events = stepsFiveOnward(state);

        Event.GameEnded ended = assertInstanceOf(Event.GameEnded.class, events.get(events.size() - 1));
        VictoryResolution.Normal normal =
                assertInstanceOf(VictoryResolution.Normal.class, ended.resolution());
        assertEquals(HashTreePSet.singleton(ALDARIS), normal.crossers());
        assertEquals(HashTreePSet.singleton(KERRIGAN), ended.winners());
        assertEquals(Integer.valueOf(20), normal.thresholds().get(KERRIGAN));
        assertEquals(Integer.valueOf(15), normal.thresholds().get(ALDARIS));
    }

    /**
     * Asserts the Steps 5–7 cascade emitted exactly {@code expectedPrefix} and then ended the game
     * with a {@code kind} victory won by {@code winner} alone.
     *
     * <p>Deliberately does not spell the whole {@code Event.GameEnded} out inside the list
     * equality: {@code VictoryResolution}'s {@code Tiebreak} carries a five-metric {@code
     * VictoryStandings} snapshot of every candidate, and hand-writing that per fixture would bury
     * what each of these tests is actually about — which cascade step fired. {@code WinQueryTest}
     * owns the standings/{@code decidedBy} contract directly; the crossers and qualifiers these
     * checks feed in get their own focused tests above.
     */
    private static void assertCascadeEndsWith(
            List<Event> expectedPrefix, VictoryKind kind, PlayerId winner, List<Event> actual) {
        assertEquals(expectedPrefix, actual.subList(0, actual.size() - 1));
        Event.GameEnded ended = assertInstanceOf(Event.GameEnded.class, actual.get(actual.size() - 1));
        assertEquals(kind, ended.resolution().kind());
        assertEquals(HashTreePSet.singleton(winner), ended.winners());
    }
}
