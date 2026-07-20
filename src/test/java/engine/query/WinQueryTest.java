package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.state.BaseId;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.Player;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.UnitId;
import engine.state.WorkerPool;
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
                eliminated);
    }

    /** {@code RuleId.WIN_BG_110}: Aldaris's presence is a bare seat lookup, no catalog data needed. */
    @Test
    void isAldarisInPlayReflectsWhetherTheSeatExists() {
        GameState withAldaris = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, ALDARIS)
                .player(player(KERRIGAN, 0)).player(player(ALDARIS, 0))
                .build();
        GameState withoutAldaris = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .build();

        assertTrue(WinQuery.isAldarisInPlay(withAldaris));
        assertFalse(WinQuery.isAldarisInPlay(withoutAldaris));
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

        assertEquals(20, WinQuery.normalVictoryThreshold(withAldaris, KERRIGAN));
        assertEquals(15, WinQuery.normalVictoryThreshold(withAldaris, ALDARIS));
        assertEquals(15, WinQuery.normalVictoryThreshold(withoutAldaris, KERRIGAN));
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

    /** {@code RuleId.WIN_BG_030}: a clear leader by conquest points alone needs no tiebreaker at all. */
    @Test
    void resolveNormalVictoryWinnersPicksTheSoleLeaderByConquestPoints() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 10))
                .build();

        assertEquals(HashTreePSet.singleton(KERRIGAN), WinQuery.resolveNormalVictoryWinners(state, CATALOG));
    }

    /** {@code RuleId.WIN_BG_030}: tied on conquest points, broken by total resources. */
    @Test
    void resolveNormalVictoryWinnersBreaksATieByTotalResources() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 15))
                .resourceCard(CHAR_CARD, KERRIGAN)
                .build();

        assertEquals(HashTreePSet.singleton(KERRIGAN), WinQuery.resolveNormalVictoryWinners(state, CATALOG));
    }

    /** {@code RuleId.WIN_BG_030}: tied on points and resources, broken by areas controlled. */
    @Test
    void resolveNormalVictoryWinnersBreaksATieByAreasControlledWhenResourcesAreEqual() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 15))
                .planet(PRIDEWATER, 3)
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .base(new BaseId(KERRIGAN, 1), PRIDEWATER, 2)
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 1)
                .build();

        assertEquals(HashTreePSet.singleton(KERRIGAN), WinQuery.resolveNormalVictoryWinners(state, CATALOG));
    }

    /**
     * {@code RuleId.WIN_BG_030}: tied on points, resources, and areas controlled, broken by bases
     * in play — Kerrigan's two bases share one area (so areas controlled ties at 1-vs-1) while
     * still outnumbering Raynor's one base, isolating this tiebreaker from the areas-controlled one.
     */
    @Test
    void resolveNormalVictoryWinnersBreaksATieByBasesInPlayWhenAreasAreEqual() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 15))
                .planet(PRIDEWATER, 2)
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .base(new BaseId(KERRIGAN, 1), PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 0), PRIDEWATER, 1)
                .build();

        assertEquals(HashTreePSet.singleton(KERRIGAN), WinQuery.resolveNormalVictoryWinners(state, CATALOG));
    }

    /** {@code RuleId.WIN_BG_030}: tied through the first three tiebreakers, broken by workers in the pool. */
    @Test
    void resolveNormalVictoryWinnersBreaksATieByWorkersInPoolWhenBasesAreEqual() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15, new WorkerPool(5, 0, HashTreePMap.empty())))
                .player(player(RAYNOR, 15, new WorkerPool(2, 0, HashTreePMap.empty())))
                .build();

        assertEquals(HashTreePSet.singleton(KERRIGAN), WinQuery.resolveNormalVictoryWinners(state, CATALOG));
    }

    /** {@code RuleId.WIN_BG_030}: tied through every tiebreaker shares the victory. */
    @Test
    void resolveNormalVictoryWinnersSharesTheVictoryWhenStillTiedAfterEveryTiebreaker() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 15))
                .build();

        PSet<PlayerId> winners = WinQuery.resolveNormalVictoryWinners(state, CATALOG);
        assertEquals(HashTreePSet.from(java.util.List.of(KERRIGAN, RAYNOR)), winners);
    }

    /**
     * {@code RuleId.WIN_BG_070}: with no Aldaris in play, End-game Victory falls back to {@code
     * RuleId.WIN_BG_030}'s ordinary Normal Victory tiebreaker chain.
     */
    @Test
    void resolveEndGameVictoryWinnersFallsBackToNormalVictoryTiebreakersWithoutAldaris() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 15)).player(player(RAYNOR, 10))
                .build();

        assertEquals(HashTreePSet.singleton(KERRIGAN), WinQuery.resolveEndGameVictoryWinners(state, CATALOG));
    }

    /**
     * {@code RuleId.WIN_BG_120}: Aldaris alone wins an End-game Victory whenever he's in play,
     * regardless of conquest points — Kerrigan's higher total is irrelevant here.
     */
    @Test
    void resolveEndGameVictoryWinnersIsAldarisAloneWheneverAldarisIsInPlay() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, ALDARIS)
                .player(player(KERRIGAN, 30)).player(player(ALDARIS, 1))
                .build();

        assertEquals(HashTreePSet.singleton(ALDARIS), WinQuery.resolveEndGameVictoryWinners(state, CATALOG));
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
                .unit(new UnitId(CatalogFixtures.ZERG_ZERGLING, 0), KERRIGAN, PRIDEWATER, 0)
                .build();
        GameState both = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 0)).player(player(RAYNOR, 0))
                .planet(PRIDEWATER, 1)
                .base(new BaseId(KERRIGAN, 0), PRIDEWATER, 0)
                .unit(new UnitId(CatalogFixtures.ZERG_ZERGLING, 0), KERRIGAN, PRIDEWATER, 0)
                .build();

        assertTrue(WinQuery.isEliminated(neither, KERRIGAN));
        assertFalse(WinQuery.isEliminated(baseOnly, KERRIGAN));
        assertFalse(WinQuery.isEliminated(unitOnly, KERRIGAN));
        assertFalse(WinQuery.isEliminated(both, KERRIGAN));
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
    void resolveNormalVictoryWinnersExcludesAnEliminatedPlayerEvenWithTheMostConquestPoints() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(eliminatedPlayer(KERRIGAN, 30)).player(player(RAYNOR, 10))
                .build();

        assertEquals(HashTreePSet.singleton(RAYNOR), WinQuery.resolveNormalVictoryWinners(state, CATALOG));
    }
}
