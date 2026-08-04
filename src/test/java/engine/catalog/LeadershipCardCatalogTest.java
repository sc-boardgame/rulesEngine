package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.state.LeadershipCardId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * {@code LEAD-BW-010} (BW3): the full 42-card Leadership library — mirrors {@code
 * CombatCardCatalogTest}'s own house style of asserting completeness/consistency facts about a
 * hand-transcribed data table rather than any one card's mechanics (that's each card's own
 * {@code Decider} test, once authored).
 */
class LeadershipCardCatalogTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    @Test
    void catalogHasExactlySixFactionsTimesSevenCards() {
        assertEquals(42, CATALOG.leadershipCards().size());
    }

    @Test
    void everyFactionHasThreeStageIAndTwoStageIIAndTwoStageIIICards() {
        for (Faction faction : Faction.values()) {
            long stageI = countByFactionAndStage(faction, Stage.I);
            long stageII = countByFactionAndStage(faction, Stage.II);
            long stageIII = countByFactionAndStage(faction, Stage.III);
            assertEquals(3, stageI, faction + " Stage I count");
            assertEquals(2, stageII, faction + " Stage II count");
            assertEquals(2, stageIII, faction + " Stage III count");
        }
    }

    @Test
    void everyStageICardCarriesItsPrintedStartingRosterAndNoLaterStageCardDoes() {
        for (Map.Entry<LeadershipCardId, LeadershipCardDef> entry : CATALOG.leadershipCards().entrySet()) {
            LeadershipCardDef def = entry.getValue();
            if (entry.getKey().stage() == Stage.I) {
                assertTrue(!def.startingUnits().isEmpty(), def.printedName() + " should print a starting roster");
                assertTrue(def.startingWorkers() > 0, def.printedName() + " should print starting workers");
                assertTrue(def.startingTransports() > 0, def.printedName() + " should print starting transports");
            } else {
                assertTrue(def.startingUnits().isEmpty(), def.printedName() + " (Stage " + entry.getKey().stage()
                        + ") should print no starting roster");
            }
        }
    }

    /** {@code LEAD-BW-070}: exactly one Special-Victory-trait Stage I card per faction. */
    @Test
    void exactlyOneSpecialVictoryTraitCardPerFaction() {
        for (Faction faction : Faction.values()) {
            long count = CATALOG.leadershipCards().entrySet().stream()
                    .filter(e -> e.getKey().faction() == faction && e.getValue().specialVictoryTrait())
                    .count();
            assertEquals(1, count, faction + " should have exactly one Special Victory card");
        }
        long total = CATALOG.leadershipCards().values().stream().filter(LeadershipCardDef::specialVictoryTrait).count();
        assertEquals(6, total);
    }

    /**
     * {@code LEAD-BW-080}: at least one Hero-trait Stage II card per faction — Tassadar has two
     * (Zeratul, Gantrithor; F17), every other faction exactly one, for seven heroes total.
     */
    @Test
    void everyFactionHasAtLeastOneHeroTraitStageIICardAndTassadarHasTwo() {
        for (Faction faction : Faction.values()) {
            long count = CATALOG.leadershipCards().entrySet().stream()
                    .filter(e -> e.getKey().faction() == faction && e.getKey().stage() == Stage.II
                            && e.getValue().heroTrait())
                    .count();
            long expected = faction == Faction.TASSADAR ? 2 : 1;
            assertEquals(expected, count, faction + " hero-trait Stage II count");
        }
        long total = CATALOG.leadershipCards().values().stream().filter(LeadershipCardDef::heroTrait).count();
        assertEquals(7, total, "seven heroes total (F17)");
    }

    /**
     * docs/brood-war-plan.md §6's own scheduling table: 17 of the 18 Stage I cards are now
     * authored (authored with a real {@code LeadershipCardEffect} or the {@code
     * specialVictoryTrait} flag alone) — 15 BW3-scoped, plus The Overmind/Warp Gate (BW4.4); only
     * The Sons Of Korhal (BW5) is transcribed but carries neither yet.
     */
    @Test
    void seventeenOfEighteenStageICardsAreAuthoredAndOneIsDeferred() {
        // BW4.4 authored The Overmind/Warp Gate; only The Sons Of Korhal (BW5) is still deferred.
        List<String> deferred = List.of("The Sons Of Korhal");
        long deferredCount = 0;
        long authoredCount = 0;
        for (Map.Entry<LeadershipCardId, LeadershipCardDef> entry : CATALOG.leadershipCards().entrySet()) {
            if (entry.getKey().stage() != Stage.I) {
                continue;
            }
            LeadershipCardDef def = entry.getValue();
            boolean bw3Scoped = def.specialVictoryTrait() || !def.effects().isEmpty();
            if (deferred.contains(def.printedName())) {
                assertTrue(!bw3Scoped, def.printedName() + " should not be BW3-scoped yet");
                deferredCount++;
            } else {
                assertTrue(bw3Scoped, def.printedName() + " should be BW3-scoped");
                authoredCount++;
            }
        }
        assertEquals(1, deferredCount);
        assertEquals(17, authoredCount);
    }

    /** A Special-Victory-trait card carries no separate {@link LeadershipCardEffect} of its own (see that field's Javadoc). */
    @Test
    void specialVictoryTraitCardsCarryNoLeadershipCardEffect() {
        for (LeadershipCardDef def : CATALOG.leadershipCards().values()) {
            if (def.specialVictoryTrait()) {
                assertTrue(def.effects().isEmpty(), def.printedName() + " should carry no LeadershipCardEffect");
            }
        }
    }

    private static long countByFactionAndStage(Faction faction, Stage stage) {
        return CATALOG.leadershipCards().keySet().stream()
                .filter(id -> id.faction() == faction && id.stage() == stage)
                .count();
    }
}
