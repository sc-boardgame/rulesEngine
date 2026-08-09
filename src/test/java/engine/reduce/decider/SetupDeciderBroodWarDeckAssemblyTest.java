package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.ComponentAvailability;
import engine.catalog.Faction;
import engine.event.Event;
import engine.query.CatalogAvailabilityQuery;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.SetupStep;
import engine.state.WorkerPool;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.2 ({@code SET-BW-006}'s "add" half):
 * {@code CatalogFixtures.factionDecks()} now appends every race's Brood War replacement/addition
 * Combat cards ({@code BW9.1}) from a reserved id block, and {@code SetupDecider.splitFactionDecks}
 * gates the resulting pool by {@code CatalogAvailabilityQuery}. This is the milestone's sharpest
 * completeness gate (Finding F1): a Brood War game's Combat draw pile is exactly 20 cards for
 * every race, and a base-game game's stays exactly 18 — proven end to end through the real
 * {@code SetupStep.SPLIT_DECKS} cascade, not just by counting catalog entries.
 */
class SetupDeciderBroodWarDeckAssemblyTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static Player player(PlayerId id, Faction faction) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static GameState stateAtSplitDecks(boolean broodWar, Faction faction) {
        PlayerId playerId = new PlayerId("player1");
        return new GameStateBuilder()
                .broodWar(broodWar)
                .firstPlayer(playerId)
                .turnOrder(playerId)
                .stack(new Frame.SetupFrame(SetupStep.SPLIT_DECKS))
                .player(player(playerId, faction))
                .seed(7L)
                .build();
    }

    private static Event.FactionDecksSplit split(boolean broodWar, Faction faction) {
        GameState state = stateAtSplitDecks(broodWar, faction);
        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);
        return assertInstanceOf(Event.FactionDecksSplit.class, events.get(0));
    }

    /**
     * {@code SET-BW-006}, Finding F1: Zerg 18 - 5 removed + 7 added, Terran 18 - 5 removed + 7
     * added, Protoss 18 - 3 removed + 5 added — all three land on 20.
     */
    @Test
    void aBroodWarGameDealsATwentyCardCombatDrawPileForEveryRace() {
        assertEquals(20, split(true, Faction.OVERMIND).combatCardDrawPile().size(), "Zerg (Overmind)");
        assertEquals(20, split(true, Faction.KERRIGAN).combatCardDrawPile().size(), "Zerg (Kerrigan)");
        assertEquals(20, split(true, Faction.RAYNOR).combatCardDrawPile().size(), "Terran (Raynor)");
        assertEquals(20, split(true, Faction.MENGSK).combatCardDrawPile().size(), "Terran (Mengsk)");
        assertEquals(20, split(true, Faction.TASSADAR).combatCardDrawPile().size(), "Protoss (Tassadar)");
        assertEquals(20, split(true, Faction.ALDARIS).combatCardDrawPile().size(), "Protoss (Aldaris)");
    }

    /**
     * A base-game (non-Brood-War) game's Combat draw pile stays exactly the printed 18 for every
     * race — none of BW9.1's 19 Brood War replacement/addition designs leaks in, even though
     * {@code CatalogFixtures.factionDecks()} now carries them in the same physical pool.
     */
    @Test
    void aBaseGameGameStillDealsAnEighteenCardCombatDrawPileForEveryRace() {
        for (Faction faction : Faction.values()) {
            assertEquals(18, split(false, faction).combatCardDrawPile().size(), faction.toString());
        }
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.3: the eleven Brood War Technology
     * designs (16 copies) added to the reachable pool. Zerg 16 reachable-under-BW + 5 added = 21;
     * Terran 17 + 5 = 22; Protoss 16 + 6 = 22 — see that plan's own §1.2/§5 arithmetic. Base-game
     * totals are untouched (22/21/20), since only {@code BROOD_WAR_ONLY} entries were added.
     * BW9.4 (F6) then adds Zerg's own <em>Improved Flyer attack</em> (2 copies): 21 + 2 = 23.
     * BW9.5 (F7) then adds Terran's own <em>Heal</em> (2 copies): 22 + 2 = 24.
     * BW9.6 (D3) then adds Zerg's own <em>Metabolic Boost</em> (1 copy, not two): 23 + 1 = 24.
     * BW9.7 (F10) then adds Terran's own <em>Optic Flare</em> (1 copy, not two): 24 + 1 = 25.
     * BW9.8 (F5) then adds Protoss's own <em>Disruptive Web</em> (2 copies): 22 + 2 = 24.
     * BW9.11 then adds Terran's own <em>Charon Boosters</em> (1 copy): 25 + 1 = 26; Protoss's own
     * <em>Feedback</em> (2 copies) and <em>Leg Enhancements</em> (1 copy): 24 + 3 = 27.
     * BW9.12 then adds Terran's own <em>Restoration</em> (1 copy): 26 + 1 = 27.
     * BW9.13 then adds Zerg's own <em>Pneumatic Carapace</em> (1 copy): 24 + 1 = 25.
     * BW9.14 then adds Protoss's own <em>Maelstrom</em> (1 copy): 27 + 1 = 28.
     * BW9.15 then adds Zerg's own <em>Infest Command Center</em> (1 copy): 25 + 1 = 26.
     * BW9.16 then adds <em>Psionic Storm and Cloaking</em> (2 copies) — unlike every other addition
     * in this list, keyed to the Kerrigan faction rather than the whole Zerg race, so only
     * Kerrigan's own Technology deck grows: 26 + 2 = 28; Overmind's stays at 26.
     */
    @Test
    void aBroodWarGameHasTheExpandedTechnologyDeckSizePerRace() {
        assertEquals(26, split(true, Faction.OVERMIND).technologyDeck().size(), "Zerg (Overmind)");
        assertEquals(28, split(true, Faction.KERRIGAN).technologyDeck().size(), "Zerg (Kerrigan)");
        assertEquals(27, split(true, Faction.RAYNOR).technologyDeck().size(), "Terran (Raynor)");
        assertEquals(27, split(true, Faction.MENGSK).technologyDeck().size(), "Terran (Mengsk)");
        assertEquals(28, split(true, Faction.TASSADAR).technologyDeck().size(), "Protoss (Tassadar)");
        assertEquals(28, split(true, Faction.ALDARIS).technologyDeck().size(), "Protoss (Aldaris)");
    }

    @Test
    void aBaseGameGameStillHasTheOriginalTechnologyDeckSizePerRace() {
        assertEquals(22, split(false, Faction.OVERMIND).technologyDeck().size(), "Zerg");
        assertEquals(21, split(false, Faction.RAYNOR).technologyDeck().size(), "Terran");
        assertEquals(20, split(false, Faction.TASSADAR).technologyDeck().size(), "Protoss");
    }

    /**
     * Regression: {@code SetupDeciderStartingHandsTest} already proves a base-game split partitions
     * the whole *reachable* pool with no leftovers; here the same is proven for a Brood War split,
     * now that BW9.3 added real Brood War Technology copies to the pool.
     */
    @Test
    void aBroodWarSplitAccountsForExactlyTheReachablePool() {
        Event.FactionDecksSplit splitEvent = split(true, Faction.OVERMIND);
        long reachable = CATALOG.factionCardPool().get(Faction.OVERMIND).stream()
                .filter(id -> CatalogAvailabilityQuery.isReachable(CATALOG.cards().get(id), true))
                .count();
        assertEquals(reachable, splitEvent.technologyDeck().size() + splitEvent.combatCardDrawPile().size());
    }

    /**
     * Finding F2: every Brood War Combat card's {@code CardId} is allocated strictly after every
     * base-game faction's own deck ids — {@code CatalogFixtures.factionDecks()}'s reserved-block
     * allocation, proved without reaching into that private method by comparing the min/max ids
     * the two {@code ComponentAvailability} groups actually carry across the whole pool.
     */
    @Test
    void everyBroodWarCombatCardIdIsAllocatedAfterEveryBaseGameFactionDeckId() {
        int maxBaseGameId = Integer.MIN_VALUE;
        int minBroodWarId = Integer.MAX_VALUE;
        for (Faction faction : Faction.values()) {
            for (CardId id : CATALOG.factionCardPool().get(faction)) {
                var card = CATALOG.cards().get(id);
                if (card.availability() == ComponentAvailability.BROOD_WAR_ONLY) {
                    minBroodWarId = Math.min(minBroodWarId, id.index());
                } else {
                    maxBaseGameId = Math.max(maxBaseGameId, id.index());
                }
            }
        }
        assertTrue(maxBaseGameId < minBroodWarId,
                "every base-game deck id (max " + maxBaseGameId + ") must precede every Brood War id (min " + minBroodWarId + ")");
    }
}
