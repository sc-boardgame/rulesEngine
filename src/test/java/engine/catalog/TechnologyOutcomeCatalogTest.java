package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import engine.state.CardId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * M8.1's deferred data-fidelity pass: {@link TechnologyOutcome}'s two new variants
 * ({@code JoinsCombatDeckAsStandard}/{@code JoinsCombatDeckAsReinforcement}, {@code
 * RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}) — a Technology card that joins the Combat deck
 * carries its own printed Combat-card face, transcribed from {@code docs/data/*_tech_cards.ods},
 * spot-checked here, plus the serialization round-trip both new record variants need.
 */
class TechnologyOutcomeCatalogTest {

    private static UnitDef unit(UnitDefId id) {
        return CatalogFixtures.m1Stub().units().get(id);
    }

    private static CardDef.TechnologyCard techCardAt(Faction faction, int indexAfterCombatDeck) {
        Map<CardId, CardDef> cards = CatalogFixtures.m1Stub().cards();
        List<CardId> pool = CatalogFixtures.m1Stub().factionCardPool().get(faction);
        // The first 18 pool entries are the Combat deck (CombatCardCatalogTest); Technology
        // cards follow in the exact order transcribed into *_TECH_CARDS.
        CardId id = pool.get(18 + indexAfterCombatDeck);
        return (CardDef.TechnologyCard) cards.get(id);
    }

    @Test
    void increasedCarrierCapacityHasThreeCopiesWithDistinctPrintedValues() {
        TechnologyOutcome.JoinsCombatDeckAsStandard first =
                assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsStandard.class, techCardAt(Faction.TASSADAR, 3).outcome());
        TechnologyOutcome.JoinsCombatDeckAsStandard second =
                assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsStandard.class, techCardAt(Faction.TASSADAR, 4).outcome());
        TechnologyOutcome.JoinsCombatDeckAsStandard third =
                assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsStandard.class, techCardAt(Faction.TASSADAR, 5).outcome());

        PVector<Ability> returnsToDeck = TreePVector.<Ability>empty().plus(new Ability.ReturnsToTechnologyDeck());
        assertEquals("Increased Carrier Capacity", techCardAt(Faction.TASSADAR, 3).techName());
        assertEquals(new TechnologyOutcome.JoinsCombatDeckAsStandard(
                9, 8, 5, 6, UnitIconSet.of(CatalogFixtures.PROTOSS_CARRIER), returnsToDeck), first);
        assertEquals(new TechnologyOutcome.JoinsCombatDeckAsStandard(
                9, 9, 5, 6, UnitIconSet.of(CatalogFixtures.PROTOSS_CARRIER), returnsToDeck), second);
        assertEquals(new TechnologyOutcome.JoinsCombatDeckAsStandard(
                10, 9, 5, 6, UnitIconSet.of(CatalogFixtures.PROTOSS_CARRIER), returnsToDeck), third);
    }

    @Test
    void hallucinationIsAReinforcementNamingTheHighTemplarWithSupportEligibility() {
        CardDef.TechnologyCard card = techCardAt(Faction.TASSADAR, 1);
        TechnologyOutcome.JoinsCombatDeckAsReinforcement outcome =
                assertInstanceOf(TechnologyOutcome.JoinsCombatDeckAsReinforcement.class, card.outcome());

        assertEquals("Hallucination", card.techName());
        assertTrue(outcome.matchesSupportUnits());
        assertTrue(outcome.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_HIGH_TEMPLAR), null));
        assertFalse(outcome.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_ZEALOT), null));
    }

    @Test
    void cloakingFieldStaysAPlayAreaEffectNotACombatCard() {
        CardDef.TechnologyCard card = techCardAt(Faction.TASSADAR, 0);

        assertEquals("Cloaking Field", card.techName());
        assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, card.outcome());
    }

    @Test
    void joinsCombatDeckAsStandardRoundTripsThroughSerialization() {
        TechnologyOutcome.JoinsCombatDeckAsStandard original =
                new TechnologyOutcome.JoinsCombatDeckAsStandard(9, 8, 5, 6, UnitIconSet.of(CatalogFixtures.PROTOSS_CARRIER));

        TechnologyOutcome.JoinsCombatDeckAsStandard restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void joinsCombatDeckAsReinforcementRoundTripsThroughSerialization() {
        TechnologyOutcome.JoinsCombatDeckAsReinforcement original =
                new TechnologyOutcome.JoinsCombatDeckAsReinforcement(UnitIconSet.of(CatalogFixtures.PROTOSS_HIGH_TEMPLAR), true);

        TechnologyOutcome.JoinsCombatDeckAsReinforcement restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code RuleId.BLG_BG_070}/{@code RuleId.BLG_BG_090} (M10.1): Summon Archon/Guardian Aspect
     * carry their whole printed Build-order-unlock text as a typed {@code TechRequiredUnitUnlock}
     * rather than an {@code Ability} — see that field's own Javadoc.
     */
    @Test
    void summonArchonAndGuardianAspectCarryTheirBuildOrderUnlock() {
        CardDef.TechnologyCard summonArchon = techCardNamed(Faction.TASSADAR, "Summon Archon");
        TechnologyOutcome.PermanentPlayAreaEffect summonArchonOutcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, summonArchon.outcome());
        assertTrue(summonArchonOutcome.abilities().isEmpty());
        assertEquals(
                new TechRequiredUnitUnlock(CatalogFixtures.PROTOSS_ARCHON, new Cost(0, 1), CatalogFixtures.PROTOSS_HIGH_TEMPLAR, 2),
                summonArchonOutcome.unlock().get(0));

        CardDef.TechnologyCard guardianAspect = techCardNamed(Faction.OVERMIND, "Guardian Aspect");
        TechnologyOutcome.PermanentPlayAreaEffect guardianAspectOutcome =
                assertInstanceOf(TechnologyOutcome.PermanentPlayAreaEffect.class, guardianAspect.outcome());
        assertTrue(guardianAspectOutcome.abilities().isEmpty());
        assertEquals(
                new TechRequiredUnitUnlock(CatalogFixtures.ZERG_GUARDIAN, new Cost(0, 1), CatalogFixtures.ZERG_MUTALISK, 1),
                guardianAspectOutcome.unlock().get(0));
    }

    @Test
    void permanentPlayAreaEffectWithNoUnlockRoundTripsThroughSerialization() {
        TechnologyOutcome.PermanentPlayAreaEffect original = new TechnologyOutcome.PermanentPlayAreaEffect();

        TechnologyOutcome.PermanentPlayAreaEffect restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.unlock().isEmpty());
    }

    @Test
    void permanentPlayAreaEffectWithAnUnlockRoundTripsThroughSerialization() {
        TechnologyOutcome.PermanentPlayAreaEffect original = new TechnologyOutcome.PermanentPlayAreaEffect(
                TreePVector.empty(),
                new TechRequiredUnitUnlock(
                        CatalogFixtures.ZERG_GUARDIAN, new Cost(0, 1), CatalogFixtures.ZERG_MUTALISK, 1));

        TechnologyOutcome.PermanentPlayAreaEffect restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(
                new TechRequiredUnitUnlock(CatalogFixtures.ZERG_GUARDIAN, new Cost(0, 1), CatalogFixtures.ZERG_MUTALISK, 1),
                restored.unlock().get(0));
    }

    /**
     * Brood War Finding F4: a card can unlock <em>two</em> units off one purchase, each with its
     * own cost/destroy-cost — {@code PermanentPlayAreaEffect.unlock}'s own reason for pluralizing
     * from {@code Optional} to {@code PVector} in the first place.
     */
    @Test
    void permanentPlayAreaEffectWithTwoUnlocksRoundTripsThroughSerialization() {
        TechRequiredUnitUnlock guardian = new TechRequiredUnitUnlock(
                CatalogFixtures.ZERG_GUARDIAN, new Cost(0, 1), CatalogFixtures.ZERG_MUTALISK, 1);
        TechRequiredUnitUnlock devourer = new TechRequiredUnitUnlock(
                CatalogFixtures.ZERG_DEVOURER, new Cost(1, 0), CatalogFixtures.ZERG_MUTALISK, 1);
        TechnologyOutcome.PermanentPlayAreaEffect original = new TechnologyOutcome.PermanentPlayAreaEffect(
                TreePVector.empty(), TreePVector.<TechRequiredUnitUnlock>empty().plus(guardian).plus(devourer));

        TechnologyOutcome.PermanentPlayAreaEffect restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(List.of(guardian, devourer), restored.unlock());
    }

    /** Mirrors {@code BattleDeciderTest#techCardNamed}: a real catalog technology card, addressed by printed name. */
    private static CardDef.TechnologyCard techCardNamed(Faction faction, String techName) {
        for (CardId id : CatalogFixtures.m1Stub().factionCardPool().get(faction)) {
            if (CatalogFixtures.m1Stub().cards().get(id) instanceof CardDef.TechnologyCard tech
                    && tech.techName().equals(techName)) {
                return tech;
            }
        }
        throw new IllegalStateException("no such tech card in " + faction + "'s pool: " + techName);
    }

    @SuppressWarnings("unchecked")
    private static <T> T roundTrip(T value) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(value);
            }
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (T) in.readObject();
            }
        } catch (IOException | ClassNotFoundException ex) {
            throw new AssertionError("TechnologyOutcome failed to round-trip through serialization", ex);
        }
    }
}
