package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.state.BaseId;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.LeadershipCardId;
import engine.state.Player;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.Tiebreak;
import engine.state.Tiebreaker;
import engine.state.UnitId;
import engine.state.VictoryResolution;
import engine.state.VictoryStandings;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * M5.4 ({@code RuleId.WIN_BG_020}…{@code RuleId.WIN_BG_030}, {@code RuleId.WIN_BG_060}, {@code
 * RuleId.WIN_BG_110}): {@link WinQuery}'s Normal Victory threshold, {@code RuleId.WIN_BG_030}'s
 * full tiebreaker chain, and the (not-yet-wired) Stage III gate — tested directly against
 * constructed states, since these are pure query calculations, not command dispatch. {@code
 * RegroupingDeciderStepsFiveThroughSevenTest} proves the cascade actually calls into these.
 */
class WinQueryTest {

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlayerId ALDARIS = new PlayerId("aldaris");
    private static final PlayerId TASSADAR = new PlayerId("tassadar");
    private static final PlayerId MENGSK = new PlayerId("mengsk");
    private static final PlayerId OVERMIND = new PlayerId("overmind");
    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlanetId PRIDEWATER = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final ResourceCardId.AreaResourceCardId CHAR_CARD =
            new ResourceCardId.AreaResourceCardId(PRIDEWATER, 0);

    private static Player player(PlayerId id, int conquestPoints) {
        return player(id, conquestPoints, new WorkerPool(0, 0, HashTreePMap.empty()));
    }

    private static Player player(PlayerId id, int conquestPoints, WorkerPool pool) {
        return player(id, conquestPoints, pool, false);
    }

    private static Player eliminatedPlayer(PlayerId id, int conquestPoints) {
        return player(id, conquestPoints, new WorkerPool(0, 0, HashTreePMap.empty()), true);
    }

    private static Player player(PlayerId id, int conquestPoints, WorkerPool pool, boolean eliminated) {
        return new Player(
                id, GameStateFixtures.factionOf(id), conquestPoints, pool,
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                eliminated, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** {@code RuleId.WIN_BG_110}. */
    @Test
    void aldarisInPlayFindsTheSeatPlayingAldaris() {
        GameState withAldaris = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, ALDARIS)
                .player(player(KERRIGAN, 0)).player(player(ALDARIS, 0))
                .build();
        GameState withoutAldaris = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .build();

        assertTrue(WinQuery.aldarisInPlay(withAldaris, CATALOG).isPresent());
        assertFalse(WinQuery.aldarisInPlay(withoutAldaris, CATALOG).isPresent());
    }

    /** {@code RuleId.WIN_BG_020}/{@code RuleId.WIN_BG_110}: 15 normally, 20 for a non-Aldaris player while Aldaris is in play. */
    @Test
    void normalVictoryThresholdRaisesToTwentyForNonAldarisPlayersWhileAldarisIsInPlay() {
        GameState withAldaris = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, ALDARIS)
                .player(player(KERRIGAN, 0)).player(player(ALDARIS, 0))
                .build();
        GameState withoutAldaris = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .build();

        assertEquals(20, WinQuery.normalVictoryThreshold(withAldaris, CATALOG, KERRIGAN));
        assertEquals(15, WinQuery.normalVictoryThreshold(withAldaris, CATALOG, ALDARIS));
        assertEquals(15, WinQuery.normalVictoryThreshold(withoutAldaris, CATALOG, KERRIGAN));
    }

    /**
     * {@code RuleId.WIN_BG_030}'s first tiebreaker: owned area cards' printed capacity plus both
     * permanent resources (always 2+2 per {@code CatalogFixtures.m1Stub}) — never a count of
     * workers currently mining.
     */
    @Test
    void totalResourcesSumsOwnedCardCapacitiesPlusPermanentResources() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .resourceCard(CHAR_CARD, KERRIGAN)
                .build();

        assertEquals(3 + 6, WinQuery.totalResources(state, CATALOG, KERRIGAN));
        assertEquals(6, WinQuery.totalResources(state, CATALOG, RAYNOR));
    }

    /** {@code RuleId.WIN_BG_030}'s third tiebreaker: a count of bases, not areas or units. */
    @Test
    void basesInPlayCountsOnlyThatPlayersBases() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(PRIDEWATER, 3)
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .base(new BaseId(KERRIGAN, 1), PRIDEWATER, 1)
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 2)
                .build();

        assertEquals(2, WinQuery.basesInPlay(state, KERRIGAN));
        assertEquals(1, WinQuery.basesInPlay(state, RAYNOR));
    }

    /** {@code RuleId.WIN_BG_030}'s fourth tiebreaker: every worker regardless of pool status. */
    @Test
    void workersInPoolCountsAvailableUnavailableAndWorking() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0, new WorkerPool(2, 1, HashTreePMap.singleton(CHAR_CARD, 3))))
                .player(player(RAYNOR, 0))
                .build();

        assertEquals(6, WinQuery.workersInPool(state, KERRIGAN));
        assertEquals(0, WinQuery.workersInPool(state, RAYNOR));
    }

    /** {@code RuleId.WIN_BG_030}: a clear leader by conquest points alone needs no further rung. */
    @Test
    void resolveNormalVictoryPicksTheSoleLeaderByConquestPoints() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 10))
                .build();

        assertWonBy(KERRIGAN, Tiebreaker.CONQUEST_POINTS, normalVictory(state));
    }

    /** {@code RuleId.WIN_BG_030}: tied on conquest points, broken by total resources. */
    @Test
    void resolveNormalVictoryBreaksATieByTotalResources() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 15))
                .resourceCard(CHAR_CARD, KERRIGAN)
                .build();

        assertWonBy(KERRIGAN, Tiebreaker.TOTAL_RESOURCES, normalVictory(state));
    }

    /** {@code RuleId.WIN_BG_030}: tied on points and resources, broken by areas controlled. */
    @Test
    void resolveNormalVictoryBreaksATieByAreasControlledWhenResourcesAreEqual() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 15))
                .planet(PRIDEWATER, 3)
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .base(new BaseId(KERRIGAN, 1), PRIDEWATER, 2)
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 1)
                .build();

        assertWonBy(KERRIGAN, Tiebreaker.AREAS_CONTROLLED, normalVictory(state));
    }

    /**
     * {@code RuleId.WIN_BG_030}: tied on points, resources, and areas controlled, broken by bases
     * in play — Kerrigan's two bases share one area (so areas controlled ties at 1-vs-1) while
     * still outnumbering Raynor's one base, isolating this tiebreaker from the areas-controlled one.
     */
    @Test
    void resolveNormalVictoryBreaksATieByBasesInPlayWhenAreasAreEqual() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 15))
                .planet(PRIDEWATER, 2)
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .base(new BaseId(KERRIGAN, 1), PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 1)
                .build();

        assertWonBy(KERRIGAN, Tiebreaker.BASES_IN_PLAY, normalVictory(state));
    }

    /** {@code RuleId.WIN_BG_030}: tied through the first three tiebreakers, broken by workers in the pool. */
    @Test
    void resolveNormalVictoryBreaksATieByWorkersInPoolWhenBasesAreEqual() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15, new WorkerPool(5, 0, HashTreePMap.empty())))
                .player(player(RAYNOR, 15, new WorkerPool(2, 0, HashTreePMap.empty())))
                .build();

        assertWonBy(KERRIGAN, Tiebreaker.WORKERS, normalVictory(state));
    }

    /** {@code RuleId.WIN_BG_030}: tied through every tiebreaker shares the victory. */
    @Test
    void resolveNormalVictorySharesTheVictoryWhenStillTiedAfterEveryTiebreaker() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 15))
                .build();

        VictoryOutcome outcome = normalVictory(state);

        assertEquals(HashTreePSet.from(List.of(KERRIGAN, RAYNOR)), outcome.winners());
        // Tiebreak's own contract: empty decidedBy with several winners is the shared victory,
        // not a lone candidate that never needed a rung.
        assertEquals(Optional.empty(), tiebreakOf(outcome).decidedBy());
    }

    /**
     * {@code RuleId.WIN_BG_070}: with no Aldaris in play, End-game Victory falls back to {@code
     * RuleId.WIN_BG_030}'s ordinary Normal Victory tiebreaker chain.
     */
    @Test
    void resolveEndGameVictoryFallsBackToNormalVictoryTiebreakersWithoutAldaris() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 10))
                .build();

        VictoryOutcome outcome = WinQuery.resolveEndGameVictory(state, CATALOG, 2);

        assertEquals(HashTreePSet.singleton(KERRIGAN), outcome.winners());
        VictoryResolution.EndGame endGame =
                assertInstanceOf(VictoryResolution.EndGame.class, outcome.resolution());
        assertEquals(2, endGame.endDrawsNearCards());
        assertFalse(endGame.aldarisOverride());
        assertEquals(Optional.of(Tiebreaker.CONQUEST_POINTS), endGame.tiebreak().orElseThrow().decidedBy());
    }

    /**
     * {@code RuleId.WIN_BG_120}: Aldaris alone wins an End-game Victory whenever he's in play,
     * regardless of conquest points — Kerrigan's higher total is irrelevant here.
     */
    @Test
    void resolveEndGameVictoryIsAldarisAloneWheneverAldarisIsInPlay() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, ALDARIS)
                .player(player(KERRIGAN, 30)).player(player(ALDARIS, 1))
                .build();

        VictoryOutcome outcome = WinQuery.resolveEndGameVictory(state, CATALOG, 3);

        assertEquals(HashTreePSet.singleton(ALDARIS), outcome.winners());
        VictoryResolution.EndGame endGame =
                assertInstanceOf(VictoryResolution.EndGame.class, outcome.resolution());
        assertEquals(3, endGame.endDrawsNearCards());
        assertTrue(endGame.aldarisOverride());
        // The override hands him the win outright, so no RuleId.WIN_BG_030 chain ever ran.
        assertEquals(Optional.empty(), endGame.tiebreak());
    }

    /** {@code RuleId.WIN_BG_060}: real, tested, but not wired to anything since Special Victory has no live objective yet. */
    @Test
    void isTopEventCardStageIIIReflectsTheEventDecksTopCard() {
        GameState stageOneTop = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .eventDeck(CatalogFixtures.EVENT_CARD_NORMAL)
                .build();
        GameState stageThreeTop = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .eventDeck(CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR)
                .build();
        GameState emptyDeck = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .build();

        assertFalse(WinQuery.isTopEventCardStageIII(stageOneTop, CATALOG));
        assertTrue(WinQuery.isTopEventCardStageIII(stageThreeTop, CATALOG));
        assertFalse(WinQuery.isTopEventCardStageIII(emptyDeck, CATALOG));
    }

    /**
     * {@code RuleId.WIN_BG_090}: eliminated only once both a base and a unit are absent — either
     * one alone is enough to keep a player in the game.
     */
    @Test
    void isEliminatedRequiresBothNoBasesAndNoUnits() {
        GameState neither = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .build();
        GameState baseOnly = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(PRIDEWATER, 1)
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .build();
        GameState unitOnly = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(PRIDEWATER, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .build();
        GameState both = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(PRIDEWATER, 1)
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), PRIDEWATER, 0)
                .build();

        assertTrue(WinQuery.isEliminated(neither, KERRIGAN));
        assertFalse(WinQuery.isEliminated(baseOnly, KERRIGAN));
        assertFalse(WinQuery.isEliminated(unitOnly, KERRIGAN));
        assertFalse(WinQuery.isEliminated(both, KERRIGAN));
    }

    /**
     * {@code RuleId.WIN_BG_090} (F8 audit, BW4.3): an installation without a base or unit does
     * <em>not</em> save a player from elimination — the mirror image of Decision D11's off-board-
     * unit answer, and the one place D11 and F8 give opposite answers to "does this count?".
     */
    @Test
    void isEliminatedIsNotSavedByAnInstallationAlone() {
        GameState installationOnly = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(PRIDEWATER, 1)
                .installation(
                        new engine.state.InstallationId(KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER, 0),
                        PRIDEWATER, 0)
                .build();

        assertTrue(WinQuery.isEliminated(installationOnly, KERRIGAN));
    }

    /**
     * {@code RuleId.KEY_BW_260} (Mind Control, docs/brood-war-plan.md §3 Decision D5): a player
     * with no base and no unit of his own, but who currently controls another player's
     * mind-controlled unit, is <em>not</em> eliminated — "treats the figure as his own" applies to
     * {@code WIN-BG-090} exactly like every other control-flavored rule. The player those figures
     * were taken from still has zero of his own here too, so if he also has no base he <em>is</em>
     * eliminated despite the figure still existing on the board under his name.
     */
    @Test
    void isEliminatedTreatsAMindControlledUnitAsItsControllersNotItsOriginalOwners() {
        UnitId stolenMarine = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(PRIDEWATER, 1)
                .mindControlledUnit(stolenMarine, PRIDEWATER, 0, KERRIGAN)
                .build();

        assertFalse(WinQuery.isEliminated(state, KERRIGAN));
        assertTrue(WinQuery.isEliminated(state, RAYNOR));
    }

    /**
     * {@code RuleId.WIN_BG_090} (Decision D11): a unit held on a Leadership card is not on the
     * board, so like {@link #isEliminatedIsNotSavedByAnInstallationAlone}'s installation it doesn't
     * save its owner, who could place no order any more ({@code RuleId.PLAN_BG_040}).
     */
    @Test
    void isEliminatedIsNotSavedByAUnitHeldOffBoardOnALeadershipCard() {
        LeadershipCardId coveredOperations = new LeadershipCardId(Faction.RAYNOR, Stage.I, 0);
        UnitId ghost = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_GHOST, 0);
        GameState offBoardOnly = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(PRIDEWATER, 1)
                .build();
        offBoardOnly = new GameState(
                offBoardOnly.flow(), offBoardOnly.rng(), offBoardOnly.ruleset(), offBoardOnly.players(),
                offBoardOnly.planets(), offBoardOnly.routes(),
                offBoardOnly.units().plus(
                        ghost, new engine.state.Unit(ghost, new engine.state.UnitLocation.HeldOnLeadershipCard(coveredOperations))),
                offBoardOnly.orders(), offBoardOnly.orderStacks(), offBoardOnly.bases(), offBoardOnly.installations(),
                offBoardOnly.transports(), offBoardOnly.resourceCards(), offBoardOnly.eventCards(), offBoardOnly.eventDeck(), offBoardOnly.guardTokens(), offBoardOnly.conquestPointTokens());

        assertTrue(WinQuery.isEliminated(offBoardOnly, KERRIGAN));
    }

    /**
     * {@code RuleId.WIN_BG_080}: fires only once a roster of at least two players has had all but
     * one eliminated — never for a single-player roster, where "one non-eliminated player remains"
     * is trivially true without anyone ever having been eliminated.
     */
    @Test
    void eliminationVictoryWinnerRequiresAtLeastTwoPlayersAndAllButOneEliminated() {
        GameState onePlayer = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN)
                .player(player(KERRIGAN, 0))
                .build();
        GameState twoActive = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .build();
        GameState oneEliminated = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(eliminatedPlayer(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .build();
        GameState twoOfThreeEliminated = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR, ALDARIS)
                .player(eliminatedPlayer(KERRIGAN, 0))
                .player(eliminatedPlayer(RAYNOR, 0))
                .player(player(ALDARIS, 0))
                .build();

        assertEquals(Optional.empty(), WinQuery.eliminationVictoryWinner(onePlayer));
        assertEquals(Optional.empty(), WinQuery.eliminationVictoryWinner(twoActive));
        assertEquals(Optional.of(RAYNOR), WinQuery.eliminationVictoryWinner(oneEliminated));
        assertEquals(Optional.of(ALDARIS), WinQuery.eliminationVictoryWinner(twoOfThreeEliminated));
    }

    /**
     * {@code RuleId.WIN_BG_100}: an eliminated player may not qualify for any victory condition —
     * excluded from {@code RuleId.WIN_BG_030}'s tiebreaker chain outright, even holding the highest
     * conquest-point total of anyone in the game.
     */
    @Test
    void resolveNormalVictoryExcludesAnEliminatedPlayerEvenWithTheMostConquestPoints() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(eliminatedPlayer(KERRIGAN, 30)).player(player(RAYNOR, 10))
                .build();

        VictoryOutcome outcome = normalVictory(state);

        assertEquals(HashTreePSet.singleton(RAYNOR), outcome.winners());
        // WIN-BG-100 keeps him out of the standings entirely, not merely out of the winner set.
        assertFalse(tiebreakOf(outcome).standings().containsKey(KERRIGAN));
        assertEquals(Optional.empty(), tiebreakOf(outcome).decidedBy());
    }

    /**
     * {@code RuleId.WIN_BG_040}, Tassadar's printed objective: strictly more areas controlled than
     * every other opponent — a 2-vs-1 lead qualifies, a 1-vs-1 tie does not (his own tied opponent
     * is "not fewer," failing "more than each other opponent").
     */
    @Test
    void meetsSpecialVictoryObjectiveTassadarRequiresControllingMoreAreasThanEveryOpponent() {
        GameState leading = new GameStateBuilder()
                .firstPlayer(TASSADAR).turnOrder(TASSADAR, RAYNOR)
                .player(player(TASSADAR, 0)).player(player(RAYNOR, 0))
                .planet(PRIDEWATER, 3)
                .base(new BaseId(TASSADAR, 0), PRIDEWATER, 0)
                .base(new BaseId(TASSADAR, 1), PRIDEWATER, 1)
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 2)
                .build();
        GameState tied = new GameStateBuilder()
                .firstPlayer(TASSADAR).turnOrder(TASSADAR, RAYNOR)
                .player(player(TASSADAR, 0)).player(player(RAYNOR, 0))
                .planet(PRIDEWATER, 3)
                .base(new BaseId(TASSADAR, 0), PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 1)
                .build();

        assertTrue(WinQuery.meetsSpecialVictoryObjective(leading, CATALOG, TASSADAR));
        assertFalse(WinQuery.meetsSpecialVictoryObjective(tied, CATALOG, TASSADAR));
    }

    /**
     * {@code RuleId.WIN_BG_040}, Raynor's printed objective: at least 6 areas containing minerals
     * and/or gas — Bhekar Ro's 3 real resource areas plus Pridewater's own 3 reach exactly 6;
     * dropping one falls short.
     */
    @Test
    void meetsSpecialVictoryObjectiveRaynorRequiresAtLeastSixResourceAreas() {
        PlanetId bhekarRo = new PlanetId(CatalogFixtures.BHEKAR_RO.name());
        GameState sixAreas = new GameStateBuilder()
                .firstPlayer(RAYNOR).turnOrder(RAYNOR, KERRIGAN)
                .player(player(RAYNOR, 0)).player(player(KERRIGAN, 0))
                .planet(bhekarRo, 3)
                .planet(PRIDEWATER, 3)
                .base(new BaseId(RAYNOR, 0), bhekarRo, 0)
                .base(new BaseId(RAYNOR, 1), bhekarRo, 1)
                .base(new BaseId(RAYNOR, 2), bhekarRo, 2)
                .base(new BaseId(RAYNOR, 3), PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 4), PRIDEWATER, 1)
                .base(new BaseId(RAYNOR, 5), PRIDEWATER, 2)
                .build();
        GameState fiveAreas = new GameStateBuilder()
                .firstPlayer(RAYNOR).turnOrder(RAYNOR, KERRIGAN)
                .player(player(RAYNOR, 0)).player(player(KERRIGAN, 0))
                .planet(bhekarRo, 3)
                .planet(PRIDEWATER, 3)
                .base(new BaseId(RAYNOR, 0), bhekarRo, 0)
                .base(new BaseId(RAYNOR, 1), bhekarRo, 1)
                .base(new BaseId(RAYNOR, 2), bhekarRo, 2)
                .base(new BaseId(RAYNOR, 3), PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 4), PRIDEWATER, 1)
                .build();

        assertTrue(WinQuery.meetsSpecialVictoryObjective(sixAreas, CATALOG, RAYNOR));
        assertFalse(WinQuery.meetsSpecialVictoryObjective(fiveAreas, CATALOG, RAYNOR));
    }

    /**
     * {@code RuleId.WIN_BG_040}, Mengsk's printed objective: control every area on 2 different
     * planets — fully controlling both Abaddon (2 areas) and Vyctor V (2 areas) qualifies; leaving
     * Vyctor V's second area uncontrolled falls short of the second <em>full</em> planet.
     */
    @Test
    void meetsSpecialVictoryObjectiveMengskRequiresFullyControllingTwoDistinctPlanets() {
        PlanetId abaddon = new PlanetId(CatalogFixtures.ABADDON.name());
        PlanetId vyctorV = new PlanetId(CatalogFixtures.VYCTOR_V.name());
        GameState twoPlanets = new GameStateBuilder()
                .firstPlayer(MENGSK).turnOrder(MENGSK, KERRIGAN)
                .player(player(MENGSK, 0)).player(player(KERRIGAN, 0))
                .planet(abaddon, 2)
                .planet(vyctorV, 2)
                .base(new BaseId(MENGSK, 0), abaddon, 0)
                .base(new BaseId(MENGSK, 1), abaddon, 1)
                .base(new BaseId(MENGSK, 2), vyctorV, 0)
                .base(new BaseId(MENGSK, 3), vyctorV, 1)
                .build();
        GameState onePlanet = new GameStateBuilder()
                .firstPlayer(MENGSK).turnOrder(MENGSK, KERRIGAN)
                .player(player(MENGSK, 0)).player(player(KERRIGAN, 0))
                .planet(abaddon, 2)
                .planet(vyctorV, 2)
                .base(new BaseId(MENGSK, 0), abaddon, 0)
                .base(new BaseId(MENGSK, 1), abaddon, 1)
                .base(new BaseId(MENGSK, 2), vyctorV, 0)
                .build();

        assertTrue(WinQuery.meetsSpecialVictoryObjective(twoPlanets, CATALOG, MENGSK));
        assertFalse(WinQuery.meetsSpecialVictoryObjective(onePlanet, CATALOG, MENGSK));
    }

    /**
     * {@code RuleId.WIN_BG_040}, Overmind's printed objective: a base on at least 3 different
     * planets — two planets alone falls short regardless of how many bases sit on either one.
     */
    @Test
    void meetsSpecialVictoryObjectiveOvermindRequiresBasesOnThreeDistinctPlanets() {
        PlanetId vyctorV = new PlanetId(CatalogFixtures.VYCTOR_V.name());
        GameState threePlanets = new GameStateBuilder()
                .firstPlayer(OVERMIND).turnOrder(OVERMIND, KERRIGAN)
                .player(player(OVERMIND, 0)).player(player(KERRIGAN, 0))
                .planet(PRIDEWATER, 3).planet(GameStateFixtures.TARSONIS, 3).planet(vyctorV, 2)
                .base(new BaseId(OVERMIND, 0), PRIDEWATER, 0)
                .base(new BaseId(OVERMIND, 1), GameStateFixtures.TARSONIS, 0)
                .base(new BaseId(OVERMIND, 2), vyctorV, 0)
                .build();
        GameState twoPlanets = new GameStateBuilder()
                .firstPlayer(OVERMIND).turnOrder(OVERMIND, KERRIGAN)
                .player(player(OVERMIND, 0)).player(player(KERRIGAN, 0))
                .planet(PRIDEWATER, 3).planet(GameStateFixtures.TARSONIS, 3)
                .base(new BaseId(OVERMIND, 0), PRIDEWATER, 0)
                .base(new BaseId(OVERMIND, 1), GameStateFixtures.TARSONIS, 0)
                .build();

        assertTrue(WinQuery.meetsSpecialVictoryObjective(threePlanets, CATALOG, OVERMIND));
        assertFalse(WinQuery.meetsSpecialVictoryObjective(twoPlanets, CATALOG, OVERMIND));
    }

    /**
     * {@code RuleId.WIN_BG_040}, Kerrigan's printed objective: at least 3 areas that provide
     * conquest points — Tarsonis/Braken/Chau Sara's own area 0 each print one.
     */
    @Test
    void meetsSpecialVictoryObjectiveKerriganRequiresAtLeastThreeConquestPointAreas() {
        PlanetId braken = new PlanetId(CatalogFixtures.BRAKEN.name());
        PlanetId chauSara = new PlanetId(CatalogFixtures.CHAU_SARA.name());
        GameState threeAreas = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(GameStateFixtures.TARSONIS, 3).planet(braken, 3).planet(chauSara, 3)
                .base(new BaseId(KERRIGAN, 0), GameStateFixtures.TARSONIS, 0)
                .base(new BaseId(KERRIGAN, 1), braken, 0)
                .base(new BaseId(KERRIGAN, 2), chauSara, 0)
                .build();
        GameState twoAreas = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(GameStateFixtures.TARSONIS, 3).planet(braken, 3).planet(chauSara, 3)
                .base(new BaseId(KERRIGAN, 0), GameStateFixtures.TARSONIS, 0)
                .base(new BaseId(KERRIGAN, 1), braken, 0)
                .build();

        assertTrue(WinQuery.meetsSpecialVictoryObjective(threeAreas, CATALOG, KERRIGAN));
        assertFalse(WinQuery.meetsSpecialVictoryObjective(twoAreas, CATALOG, KERRIGAN));
    }

    /** {@code RuleId.WIN_BG_040}, the official FAQ: with fewer such areas on the board, all of them are enough. */
    @Test
    void controllingEveryConquestPointAreaIsEnoughWhenThereAreFewerThanThree() {
        PlanetId braken = new PlanetId(CatalogFixtures.BRAKEN.name());
        GameStateBuilder board = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(GameStateFixtures.TARSONIS, 3).planet(braken, 3)
                .base(new BaseId(KERRIGAN, 0), GameStateFixtures.TARSONIS, 0);
        assertFalse(WinQuery.meetsSpecialVictoryObjective(board.build(), CATALOG, KERRIGAN));
        GameState both = board.base(new BaseId(KERRIGAN, 1), braken, 0).build();
        GameState noSuchArea = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .build();

        assertTrue(WinQuery.meetsSpecialVictoryObjective(both, CATALOG, KERRIGAN));
        assertFalse(WinQuery.meetsSpecialVictoryObjective(noSuchArea, CATALOG, KERRIGAN));
    }

    /**
     * {@code RuleId.WIN_BW_045}: the same board state that satisfies Kerrigan's printed objective
     * under the base game is no longer enough under Brood War unless she also chose her own
     * Special-Victory-trait Stage I Leadership card ("A New Power Rising") — "a player who did not
     * take that card can win only by conquest points."
     */
    @Test
    void meetsSpecialVictoryObjectiveUnderBroodWarAlsoRequiresTheChosenSpecialVictoryCard() {
        PlanetId braken = new PlanetId(CatalogFixtures.BRAKEN.name());
        PlanetId chauSara = new PlanetId(CatalogFixtures.CHAU_SARA.name());
        LeadershipCardId kerriganSv = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 2);
        GameStateBuilder boardOnly = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.TARSONIS, 3).planet(braken, 3).planet(chauSara, 3)
                .base(new BaseId(KERRIGAN, 0), GameStateFixtures.TARSONIS, 0)
                .base(new BaseId(KERRIGAN, 1), braken, 0)
                .base(new BaseId(KERRIGAN, 2), chauSara, 0);
        GameState withoutCard = boardOnly.player(player(KERRIGAN, 0)).player(player(RAYNOR, 0)).build();
        GameState withCard = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.TARSONIS, 3).planet(braken, 3).planet(chauSara, 3)
                .base(new BaseId(KERRIGAN, 0), GameStateFixtures.TARSONIS, 0)
                .base(new BaseId(KERRIGAN, 1), braken, 0)
                .base(new BaseId(KERRIGAN, 2), chauSara, 0)
                .player(withChosenLeadershipCard(player(KERRIGAN, 0), kerriganSv))
                .player(player(RAYNOR, 0))
                .build();

        assertFalse(WinQuery.meetsSpecialVictoryObjective(withoutCard, CATALOG, KERRIGAN));
        assertTrue(WinQuery.meetsSpecialVictoryObjective(withCard, CATALOG, KERRIGAN));
    }

    /**
     * {@code RuleId.WIN_BW_045}: Aldaris's own special objective ({@code WIN-BG-110}/{@code 120})
     * is gated the same way — his threshold-raise/End-game override only apply once he's chosen
     * "Predestined," not merely by playing the Aldaris faction.
     */
    @Test
    void aldarisSpecialObjectiveUnderBroodWarRequiresPredestinedChosen() {
        LeadershipCardId predestined = new LeadershipCardId(Faction.ALDARIS, Stage.I, 1);
        GameState withoutCard = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS).turnOrder(ALDARIS, KERRIGAN)
                .player(player(ALDARIS, 0)).player(player(KERRIGAN, 0))
                .build();
        GameState withCard = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS).turnOrder(ALDARIS, KERRIGAN)
                .player(withChosenLeadershipCard(player(ALDARIS, 0), predestined)).player(player(KERRIGAN, 0))
                .build();

        assertFalse(WinQuery.aldarisInPlay(withoutCard, CATALOG).isPresent());
        assertTrue(WinQuery.aldarisInPlay(withCard, CATALOG).isPresent());
        assertEquals(15, WinQuery.normalVictoryThreshold(withoutCard, CATALOG, KERRIGAN));
        assertEquals(20, WinQuery.normalVictoryThreshold(withCard, CATALOG, KERRIGAN));
    }

    private static Player withChosenLeadershipCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card), HashTreePMap.empty());
    }

    /**
     * {@code RuleId.WIN_BG_130}: Aldaris carries no catalog {@code SpecialVictoryObjective} at all
     * — false regardless of board state, since {@code SpecialVictoryObjective}'s own text is
     * entirely {@code WIN-BG-110}/{@code WIN-BG-120}'s already-enforced exceptions, not a Step 7
     * objective of his own. {@code RuleId.WIN_BG_100}: an eliminated player never qualifies either,
     * even holding a board state that would otherwise satisfy his own objective.
     */
    @Test
    void meetsSpecialVictoryObjectiveIsFalseForAldarisAndForAnEliminatedQualifyingPlayer() {
        GameState aldarisState = new GameStateBuilder()
                .firstPlayer(ALDARIS).turnOrder(ALDARIS, KERRIGAN)
                .player(player(ALDARIS, 0)).player(player(KERRIGAN, 0))
                .planet(PRIDEWATER, 3).planet(GameStateFixtures.TARSONIS, 3)
                .planet(new PlanetId(CatalogFixtures.VYCTOR_V.name()), 2)
                .base(new BaseId(ALDARIS, 0), PRIDEWATER, 0)
                .base(new BaseId(ALDARIS, 1), GameStateFixtures.TARSONIS, 0)
                .base(new BaseId(ALDARIS, 2), new PlanetId(CatalogFixtures.VYCTOR_V.name()), 0)
                .build();
        GameState eliminatedKerrigan = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(eliminatedPlayer(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(new PlanetId(CatalogFixtures.BRAKEN.name()), 3)
                .planet(new PlanetId(CatalogFixtures.CHAU_SARA.name()), 3)
                .planet(GameStateFixtures.TARSONIS, 3)
                .base(new BaseId(KERRIGAN, 0), GameStateFixtures.TARSONIS, 0)
                .base(new BaseId(KERRIGAN, 1), new PlanetId(CatalogFixtures.BRAKEN.name()), 0)
                .base(new BaseId(KERRIGAN, 2), new PlanetId(CatalogFixtures.CHAU_SARA.name()), 0)
                .build();

        assertFalse(WinQuery.meetsSpecialVictoryObjective(aldarisState, CATALOG, ALDARIS));
        assertFalse(WinQuery.meetsSpecialVictoryObjective(eliminatedKerrigan, CATALOG, KERRIGAN));
    }

    /**
     * {@code RuleId.WIN_BG_050}: among simultaneous qualifiers, the tiebreak is the same {@code
     * RuleId.WIN_BG_030} chain — most conquest points first — starting only from the qualifying
     * set, not every player in the game (Raynor, well ahead on points but never named a qualifier
     * here, must never win).
     */
    @Test
    void resolveSpecialVictoryBreaksATieByConquestPointsAmongQualifiersOnly() {
        GameState state = new GameStateBuilder()
                .firstPlayer(TASSADAR).turnOrder(TASSADAR, KERRIGAN, RAYNOR)
                .player(player(TASSADAR, 5)).player(player(KERRIGAN, 10)).player(player(RAYNOR, 30))
                .build();

        PSet<PlayerId> qualifiers = HashTreePSet.from(List.of(TASSADAR, KERRIGAN));
        VictoryOutcome outcome = WinQuery.resolveSpecialVictory(state, CATALOG, qualifiers);

        assertEquals(HashTreePSet.singleton(KERRIGAN), outcome.winners());
        VictoryResolution.Special special =
                assertInstanceOf(VictoryResolution.Special.class, outcome.resolution());
        assertEquals(qualifiers, special.qualifiers());
        assertEquals(Optional.of(Tiebreaker.CONQUEST_POINTS), special.tiebreak().decidedBy());
        // The pool is the qualifying set alone — Raynor's 30 points never entered the chain.
        assertEquals(qualifiers, HashTreePSet.from(special.tiebreak().standings().keySet()));
    }

    /**
     * {@code RuleId.WIN_BG_020}/{@code RuleId.WIN_BG_110}: {@code crossers} rides through
     * untouched and {@code thresholds} names each candidate's own number — Kerrigan crossed his
     * 20 (Aldaris is in play), Aldaris himself sits below his own 15 and never crossed, yet
     * {@code WIN-BG-020}'s "the player with the most conquest points wins" still resolves over
     * both of them.
     */
    @Test
    void resolveNormalVictoryCarriesCrossersAndEachCandidatesOwnThreshold() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, ALDARIS)
                .player(player(KERRIGAN, 20)).player(player(ALDARIS, 3))
                .build();

        VictoryOutcome outcome =
                WinQuery.resolveNormalVictory(state, CATALOG, HashTreePSet.singleton(KERRIGAN));

        VictoryResolution.Normal normal =
                assertInstanceOf(VictoryResolution.Normal.class, outcome.resolution());
        assertEquals(HashTreePSet.singleton(KERRIGAN), normal.crossers());
        assertEquals(Integer.valueOf(20), normal.thresholds().get(KERRIGAN));
        assertEquals(Integer.valueOf(15), normal.thresholds().get(ALDARIS));
        assertWonBy(KERRIGAN, Tiebreaker.CONQUEST_POINTS, outcome);
    }

    /**
     * {@link VictoryStandings} carries all five of {@link Tiebreaker}'s metrics for every
     * candidate even when the chain exits on the first rung — that completeness is the point (see
     * {@code VictoryStandings}'s own Javadoc), since two of the five are not derivable by a client
     * without re-running engine logic.
     */
    @Test
    void resolveNormalVictoryFillsEveryStandingsMetricEvenWhenTheFirstRungDecides() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15, new WorkerPool(5, 0, HashTreePMap.empty())))
                .player(player(RAYNOR, 10))
                .planet(PRIDEWATER, 2)
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .resourceCard(CHAR_CARD, KERRIGAN)
                .build();

        VictoryOutcome outcome = normalVictory(state);

        VictoryStandings kerrigan = tiebreakOf(outcome).standings().get(KERRIGAN);
        assertEquals(15, kerrigan.conquestPoints());
        assertEquals(WinQuery.totalResources(state, CATALOG, KERRIGAN), kerrigan.totalResources());
        assertEquals(RegroupingQuery.controlledAreaCount(state, CATALOG, KERRIGAN), kerrigan.areasControlled());
        assertEquals(1, kerrigan.basesInPlay());
        assertEquals(5, kerrigan.workers());
    }

    /**
     * {@code RuleId.WIN_BG_030}'s chain over these fixtures, where {@code crossers} is pass-through
     * and irrelevant to the narrowing — pinned to Kerrigan so the tests stay about the chain.
     */
    private static VictoryOutcome normalVictory(GameState state) {
        return WinQuery.resolveNormalVictory(state, CATALOG, HashTreePSet.singleton(KERRIGAN));
    }

    /** The {@link Tiebreak} of whichever {@link VictoryResolution} variant {@code outcome} carries. */
    private static Tiebreak tiebreakOf(VictoryOutcome outcome) {
        return switch (outcome.resolution()) {
            case VictoryResolution.Normal normal -> normal.tiebreak();
            case VictoryResolution.Special special -> special.tiebreak();
            case VictoryResolution.EndGame endGame -> endGame.tiebreak().orElseThrow();
            case VictoryResolution.Elimination ignored ->
                    throw new AssertionError("an Elimination Victory has no tiebreak chain (WIN-BG-080)");
            case VictoryResolution.Scenario ignored -> throw new AssertionError("no scenario here");
        };
    }

    private static void assertWonBy(PlayerId winner, Tiebreaker decidedBy, VictoryOutcome outcome) {
        assertEquals(HashTreePSet.singleton(winner), outcome.winners());
        assertEquals(Optional.of(decidedBy), tiebreakOf(outcome).decidedBy());
    }
}
