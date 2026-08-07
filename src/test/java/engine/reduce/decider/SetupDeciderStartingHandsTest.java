package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.event.Event;
import engine.query.CatalogAvailabilityQuery;
import engine.query.RoundQuery;
import engine.reduce.applier.Applier;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.SetupStep;
import engine.state.WorkerPool;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code SET-BG-090}/{@code SET-BG-100}, {@code PLAN-BG-010} (M6.8,
 * docs/plans/m6-setup-galaxy-plan.md): the Technology/Combat deck split, the starting hand draw,
 * and the transition into the game's first-ever {@code Frame.PlanningFrame}. {@code
 * SetupStep.SPLIT_DECKS}/{@code DRAW_STARTING_HANDS} are both zero-agency with no interactive step
 * after either, so {@code SetupDecider.resolveAutoSteps} never rests between them — exercising
 * either means asserting the whole cascade in one call, the same style {@code SetupDeciderTest}'s
 * own {@code ASSEMBLE_EVENT_DECK}/{@code DRAW_PLANETS} tests already use for shuffle-dependent
 * output.
 */
class SetupDeciderStartingHandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ZERG_PLAYER = new PlayerId("player1");
    private static final PlayerId TERRAN_PLAYER = new PlayerId("player2");

    private static Player player(PlayerId id, Faction faction) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static GameState stateAtSplitDecks(long seed) {
        return new GameStateBuilder()
                .firstPlayer(ZERG_PLAYER)
                .turnOrder(ZERG_PLAYER, TERRAN_PLAYER)
                .stack(new Frame.SetupFrame(SetupStep.SPLIT_DECKS))
                .player(player(ZERG_PLAYER, Faction.OVERMIND))
                .player(player(TERRAN_PLAYER, Faction.RAYNOR))
                .seed(seed)
                .build();
    }

    /**
     * {@code RuleId.SET_BG_090}/{@code RuleId.SET_BG_100}/{@code RuleId.PLAN_BG_010}: the full
     * cascade from {@code SPLIT_DECKS} lands on the game's first-ever {@code Frame.PlanningFrame}
     * in one {@code resolveAutoSteps} call — one {@code FactionDecksSplit} and one {@code
     * StartingHandDrawn} per seated player, in {@code RoundQuery.seatingOrder}, then {@code
     * Event.PlanningPhaseBegan}.
     */
    @Test
    void cascadeSplitsDecksDrawsHandsAndOpensTheFirstPlanningFrame() {
        GameState state = stateAtSplitDecks(7L);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(6, events.size());
        Event.FactionDecksSplit splitZerg = assertInstanceOf(Event.FactionDecksSplit.class, events.get(0));
        Event.FactionDecksSplit splitTerran = assertInstanceOf(Event.FactionDecksSplit.class, events.get(1));
        assertEquals(ZERG_PLAYER, splitZerg.player());
        assertEquals(TERRAN_PLAYER, splitTerran.player());
        assertEquals(new Event.SetupStepAdvanced(SetupStep.DRAW_STARTING_HANDS), events.get(2));
        Event.StartingHandDrawn handZerg = assertInstanceOf(Event.StartingHandDrawn.class, events.get(3));
        Event.StartingHandDrawn handTerran = assertInstanceOf(Event.StartingHandDrawn.class, events.get(4));
        assertEquals(ZERG_PLAYER, handZerg.player());
        assertEquals(TERRAN_PLAYER, handTerran.player());
        Event.PlanningPhaseBegan planningBegan =
                assertInstanceOf(Event.PlanningPhaseBegan.class, events.get(5));

        assertEquals(ZERG_PLAYER, planningBegan.firstPlayer(), "unchanged — SET-BG-010 already determined it");
        assertEquals(
                RoundQuery.fullPlacementSchedule(RoundQuery.seatingOrder(state), CATALOG.ordersPerRound()),
                planningBegan.pending());
    }

    /**
     * {@code RuleId.SET_BG_090}: every <em>reachable</em> pool card (`docs/plans/
     * bw9-combat-technology-cards-plan.md` BW9.2: {@code catalog.factionCardPool()} holds a
     * faction's full physical pool across both rulesets, so a base-game split must still exclude
     * the {@code BROOD_WAR_ONLY} replacement cards BW9.2 added) lands in exactly one of the two
     * decks, partitioned by {@code CardDef} kind.
     */
    @Test
    void splitPartitionsTheFullFactionPoolByCardKind() {
        GameState state = stateAtSplitDecks(7L);
        assertFalse(state.ruleset().broodWar());

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.FactionDecksSplit splitZerg = assertInstanceOf(Event.FactionDecksSplit.class, events.get(0));
        PVector<CardId> pool = CATALOG.factionCardPool().get(Faction.OVERMIND);
        long reachable = pool.stream()
                .filter(id -> CatalogAvailabilityQuery.isReachable(CATALOG.cards().get(id), false))
                .count();
        assertEquals(reachable, splitZerg.technologyDeck().size() + splitZerg.combatCardDrawPile().size());
        for (CardId id : splitZerg.technologyDeck()) {
            assertInstanceOf(CardDef.TechnologyCard.class, CATALOG.cards().get(id));
        }
        for (CardId id : splitZerg.combatCardDrawPile()) {
            assertInstanceOf(CardDef.CombatCard.class, CATALOG.cards().get(id));
        }
    }

    /**
     * {@code RuleId.SET_BG_100}: each player's hand is exactly {@code
     * Catalog.combatCardHandLimit()}'s printed count for his race (six, eight for Terran), and the
     * remainder pile plus the hand together account for every card the split gave that player,
     * with no overlap.
     */
    @Test
    void handDrawSizesMatchTheRacesPrintedLimitAndAccountForEveryCard() {
        GameState state = stateAtSplitDecks(7L);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.FactionDecksSplit splitZerg = assertInstanceOf(Event.FactionDecksSplit.class, events.get(0));
        Event.FactionDecksSplit splitTerran = assertInstanceOf(Event.FactionDecksSplit.class, events.get(1));
        Event.StartingHandDrawn handZerg = assertInstanceOf(Event.StartingHandDrawn.class, events.get(3));
        Event.StartingHandDrawn handTerran = assertInstanceOf(Event.StartingHandDrawn.class, events.get(4));

        assertEquals(6, handZerg.hand().size(), "Zerg draws six");
        assertEquals(8, handTerran.hand().size(), "Terran draws eight");

        Set<CardId> zergAccounted = new HashSet<>(handZerg.hand());
        zergAccounted.addAll(handZerg.combatCardDrawPile());
        assertEquals(new HashSet<>(splitZerg.combatCardDrawPile()), zergAccounted);
        assertEquals(0, intersectionSize(handZerg.hand(), handZerg.combatCardDrawPile()));

        Set<CardId> terranAccounted = new HashSet<>(handTerran.hand());
        terranAccounted.addAll(handTerran.combatCardDrawPile());
        assertEquals(new HashSet<>(splitTerran.combatCardDrawPile()), terranAccounted);
        assertEquals(0, intersectionSize(handTerran.hand(), handTerran.combatCardDrawPile()));
    }

    @Test
    void handDrawConsumesTheRng() {
        GameState state = stateAtSplitDecks(7L);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.StartingHandDrawn handZerg = assertInstanceOf(Event.StartingHandDrawn.class, events.get(3));
        assertNotEquals(state.rng(), handZerg.rngAfter().orElseThrow());
    }

    @Test
    void cascadeIsDeterministicGivenTheSameState() {
        GameState state = stateAtSplitDecks(7L);

        List<Event> first = SetupDecider.resolveAutoSteps(state, CATALOG);
        List<Event> second = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(first, second);
    }

    /** Folding the whole cascade lands the flow stack on a fresh {@code Frame.PlanningFrame}, with each player's cards installed. */
    @Test
    void foldingTheCascadeInstallsCardsAndOpensThePlanningFrame() {
        GameState state = stateAtSplitDecks(7L);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);
        GameState next = Applier.applyAll(state, events);

        assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(0));
        Player zerg = next.players().get(ZERG_PLAYER);
        Player terran = next.players().get(TERRAN_PLAYER);
        assertEquals(6, zerg.hand().size());
        assertEquals(8, terran.hand().size());
        assertTrue(zerg.technologyDeck().size() >= 1);
        assertTrue(terran.technologyDeck().size() >= 1);
        long reachableOvermindPool = CATALOG.factionCardPool().get(Faction.OVERMIND).stream()
                .filter(id -> CatalogAvailabilityQuery.isReachable(CATALOG.cards().get(id), false))
                .count();
        assertEquals(
                reachableOvermindPool,
                zerg.technologyDeck().size() + zerg.hand().size() + zerg.combatCardDrawPile().size());
    }

    private static int intersectionSize(Iterable<CardId> a, Iterable<CardId> b) {
        Set<CardId> setA = new HashSet<>();
        a.forEach(setA::add);
        Set<CardId> setB = new HashSet<>();
        b.forEach(setB::add);
        setA.retainAll(setB);
        return setA.size();
    }
}
