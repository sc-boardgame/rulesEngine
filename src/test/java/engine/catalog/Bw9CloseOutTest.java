package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.18's own close-out: the milestone's exit
 * criterion restated as an executable completeness gate — `docs/brood-war-plan.md §6`'s "every
 * printed Brood War Combat and Technology card has typed effect data or a written justification
 * for having none," plus the independent arithmetic checks `docs/brood-war-plan.md §5` names.
 * {@code AbilityAuthoringAuditTest} already proves the per-card half of that exit criterion (it
 * iterates every card in {@link CatalogFixtures#m1Stub}, Brood War included, and its own
 * {@code DELIBERATELY_DEFERRED} set carries the three tech-required-unit-unlock designs' written
 * justification); this class proves the two counts that criterion never states as a bare literal —
 * 19 Combat + 24 Technology designs = 43 — and the {@code SET-BW-006} deck-size arithmetic those
 * counts feed, complementing {@code SetupDeciderBroodWarDeckAssemblyTest}'s own end-to-end proof of
 * the same fact through real deck assembly.
 */
class Bw9CloseOutTest {

    /**
     * `docs/brood-war-plan.md §6`'s own BW9 scope line — "19 Combat cards (Zerg 7, Terran 7,
     * Protoss 5)" and "24 Technology card designs" (the physical-copy figure corrected from 35 to
     * 34 by `docs/plans/bw9-combat-technology-cards-plan.md §1.3` item 1) — reconciled against the
     * real per-race/per-faction spec lists rather than restated as a literal.
     */
    @Test
    void nineteenCombatDesignsPlusTwentyFourTechnologyDesignsAccountForAllFortyThreeBroodWarCards() {
        int combatDesigns = CombatCardFixtures.broodWarCombatCardSpecs(Race.ZERG).size()
                + CombatCardFixtures.broodWarCombatCardSpecs(Race.TERRAN).size()
                + CombatCardFixtures.broodWarCombatCardSpecs(Race.PROTOSS).size();
        assertEquals(19, combatDesigns, "7 Zerg + 7 Terran + 5 Protoss");

        Set<String> techDesignNames = new HashSet<>();
        int techCopies = 0;
        for (Race race : Race.values()) {
            for (TechCardFixtures.TechCardSpec spec : TechCardFixtures.broodWarTechCards(race)) {
                techDesignNames.add(spec.name());
                techCopies++;
            }
        }
        // Decision D6: Psionic Storm and Cloaking is keyed to the Kerrigan faction, not the Zerg
        // race, so it lives outside broodWarTechCards(ZERG) and would otherwise be missed here.
        for (Faction faction : Faction.values()) {
            for (TechCardFixtures.TechCardSpec spec : TechCardFixtures.perFactionTechCards(faction)) {
                techDesignNames.add(spec.name());
                techCopies++;
            }
        }
        assertEquals(24, techDesignNames.size(), "docs/brood-war-plan.md §1.3 item 1: 24 designs");
        assertEquals(34, techCopies, "docs/brood-war-plan.md §1.3 item 1: 34 physical copies, corrected from the original plan's 35");

        assertEquals(43, combatDesigns + techDesignNames.size(),
                "docs/brood-war-plan.md §6's own BW9 exit criterion covers exactly this many designs");
    }

    /**
     * `docs/brood-war-plan.md §5`'s own {@code SET-BW-006} consistency check, restated as a
     * catalog-layer assertion: removed 5 Terran / 5 Zerg / 3 Protoss core Combat cards, added 7 / 7
     * / 5 — 18 − 5 + 7 = 20 for Terran and Zerg, 18 − 3 + 5 = 20 for Protoss, exactly as
     * {@code SET-BW-006} states. {@code SetupDeciderBroodWarDeckAssemblyTest
     * #aBroodWarGameDealsATwentyCardCombatDrawPileForEveryRace} proves the same fact end to end,
     * through real {@code SetupStep.SPLIT_DECKS} deck assembly rather than raw spec-list counts.
     */
    @Test
    void setBw006sCombatDeckArithmeticReconcilesForEveryRace() {
        for (Race race : Race.values()) {
            int baseDesigns = CombatCardFixtures.combatCardSpecs(race).size();
            int removed = CombatCardFixtures.combatCardIndexesRemovedUnderBroodWar(race).size();
            int added = CombatCardFixtures.broodWarCombatCardSpecs(race).size();
            assertEquals(20, baseDesigns - removed + added, race.toString());
        }
    }
}
