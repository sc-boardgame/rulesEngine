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
        assertTrue(outcome.matchingUnits().matches(CatalogFixtures.PROTOSS_HIGH_TEMPLAR));
        assertFalse(outcome.matchingUnits().matches(CatalogFixtures.PROTOSS_ZEALOT));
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
