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

/**
 * M8.1's deferred data-fidelity pass: {@code RuleId.CBT_BG_110}'s standard/reinforcement split,
 * {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}'s printed values and matching-unit icons,
 * and {@code RuleId.BTL_BG_100}'s specialty support icon — transcribed verbatim from
 * {@code docs/data/*_combat_cards.ods}, spot-checked here (first/last card of each race), plus the
 * serialization round-trip {@code CardDef.CombatCard}'s {@code Standard}/{@code Reinforcement}
 * split needs, per CLAUDE.md "Serialization is proven continuously".
 */
class CombatCardCatalogTest {

    private static UnitDef unit(UnitDefId id) {
        return CatalogFixtures.m1Stub().units().get(id);
    }

    private static List<CardId> combatCardIds(Faction faction) {
        // The first COMBAT_CARDS_PER_RACE (18) entries of a faction's pool are its Combat deck
        // (docs/plans/m8-combat-core-plan.md's factionDecks() Javadoc); Technology cards follow.
        return CatalogFixtures.m1Stub().factionCardPool().get(faction).subList(0, 18);
    }

    private static CardDef.CombatCard cardAt(Faction faction, int printedNumber) {
        Map<CardId, CardDef> cards = CatalogFixtures.m1Stub().cards();
        CardId id = combatCardIds(faction).get(printedNumber - 1);
        return (CardDef.CombatCard) cards.get(id);
    }

    @Test
    void everyFactionHasEighteenCombatCardsSixteenStandardAndTwoReinforcement() {
        for (Faction faction : Faction.values()) {
            List<CardId> ids = combatCardIds(faction);
            assertEquals(18, ids.size(), faction + " combat deck size");

            Map<CardId, CardDef> cards = CatalogFixtures.m1Stub().cards();
            long standardCount = ids.stream().filter(id -> cards.get(id) instanceof CardDef.CombatCard.Standard).count();
            long reinforcementCount =
                    ids.stream().filter(id -> cards.get(id) instanceof CardDef.CombatCard.Reinforcement).count();

            assertEquals(16, standardCount, faction + " standard count");
            assertEquals(2, reinforcementCount, faction + " reinforcement count");
        }
    }

    /**
     * {@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}: a standard card's final attack/health
     * are the major values when a printed icon matches the front-line unit, the minor values
     * otherwise — term (1) of {@code RuleId.BTL_BG_160}'s sum, both halves of which live on this
     * one printed card.
     */
    @Test
    void zergCombatCardOneIsAFourFiveFourThreeZergling() {
        CardDef.CombatCard.Standard card = assertInstanceOf(CardDef.CombatCard.Standard.class, cardAt(Faction.OVERMIND, 1));

        assertEquals("Zerg Combat 1", card.printedName());
        assertEquals(4, card.majorAttack());
        assertEquals(5, card.majorHealth());
        assertEquals(4, card.minorAttack());
        assertEquals(3, card.minorHealth());
        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.ZERG_ZERGLING), null));
        assertFalse(card.matchingUnits().matches(unit(CatalogFixtures.ZERG_HYDRALISK), null));
    }

    @Test
    void zergCombatCardSeventeenIsAWildcardReinforcement() {
        CardDef.CombatCard.Reinforcement card =
                assertInstanceOf(CardDef.CombatCard.Reinforcement.class, cardAt(Faction.OVERMIND, 17));

        assertFalse(card.matchesSupportUnits());
        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.ZERG_ZERGLING), null));
        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.TERRAN_MARINE), null));
    }

    @Test
    void terranCombatCardOneMatchesThreeUnitsWithSharedIcons() {
        CardDef.CombatCard.Standard card = assertInstanceOf(CardDef.CombatCard.Standard.class, cardAt(Faction.RAYNOR, 1));

        assertEquals(6, card.majorAttack());
        assertEquals(4, card.majorHealth());
        assertEquals(2, card.minorAttack());
        assertEquals(5, card.minorHealth());
        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.TERRAN_MARINE), null));
        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.TERRAN_GHOST), null));
        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.TERRAN_FIREBAT), null));
        assertFalse(card.matchingUnits().matches(unit(CatalogFixtures.TERRAN_VULTURE), null));
    }

    @Test
    void terranCombatCardSeventeenIsANonWildcardReinforcementNamingSixUnits() {
        CardDef.CombatCard.Reinforcement card =
                assertInstanceOf(CardDef.CombatCard.Reinforcement.class, cardAt(Faction.RAYNOR, 17));

        assertFalse(card.matchesSupportUnits());
        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.TERRAN_BATTLECRUISER), null));
        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.TERRAN_GOLIATH), null));
        assertFalse(card.matchingUnits().matches(unit(CatalogFixtures.TERRAN_MARINE), null));
    }

    @Test
    void protossCombatCardOneIsASixSevenTwoFiveZealot() {
        CardDef.CombatCard.Standard card = assertInstanceOf(CardDef.CombatCard.Standard.class, cardAt(Faction.TASSADAR, 1));

        assertEquals(6, card.majorAttack());
        assertEquals(7, card.majorHealth());
        assertEquals(2, card.minorAttack());
        assertEquals(5, card.minorHealth());
        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_ZEALOT), null));
        assertFalse(card.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_DRAGOON), null));
    }

    @Test
    void protossCombatCardTwelveNamesTheArchon() {
        CardDef.CombatCard.Standard card = assertInstanceOf(CardDef.CombatCard.Standard.class, cardAt(Faction.TASSADAR, 12));

        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_ARCHON), null));
        assertTrue(card.matchingUnits().matches(unit(CatalogFixtures.PROTOSS_REAVER), null));
    }

    @Test
    void standardCombatCardRoundTripsThroughSerialization() {
        CardDef.CombatCard.Standard original = assertInstanceOf(CardDef.CombatCard.Standard.class, cardAt(Faction.OVERMIND, 1));

        CardDef.CombatCard.Standard restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void reinforcementCombatCardRoundTripsThroughSerialization() {
        CardDef.CombatCard.Reinforcement original =
                assertInstanceOf(CardDef.CombatCard.Reinforcement.class, cardAt(Faction.RAYNOR, 17));

        CardDef.CombatCard.Reinforcement restored = roundTrip(original);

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
            throw new AssertionError("CombatCard failed to round-trip through serialization", ex);
        }
    }
}
