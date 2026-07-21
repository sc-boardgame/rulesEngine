package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * M9.1's first {@link Ability} variant (docs/plans/m9-combat-cards-keywords-plan.md, {@code
 * RuleId.KEY_BG_110} Gain): plain data, serializable like every other catalog type. M9.2 gives it
 * its full {@link GainCondition}-gated shape ({@code RuleId.KEY_BG_070} **vs.** among the possible
 * conditions) and wires {@code CardDef} to actually carry it.
 */
class AbilityTest {

    @Test
    void gainCarriesItsPrintedBonuses() {
        Ability.Gain gain = new Ability.Gain(2, 1);

        assertEquals(2, gain.attackBonus());
        assertEquals(1, gain.healthBonus());
    }

    /** The 2-arg constructor is unconditional — the shape every M9.1 call site used before {@link GainCondition} existed. */
    @Test
    void theTwoArgConstructorIsUnconditional() {
        Ability.Gain gain = new Ability.Gain(2, 1);

        assertTrue(gain.conditions().isEmpty());
    }

    @Test
    void gainCarriesItsConditions() {
        GainCondition condition = new GainCondition.OpposingFrontLineType(UnitType.FLYING);
        Ability.Gain gain = new Ability.Gain(1, 0, TreePVector.<GainCondition>empty().plus(condition));

        assertEquals(TreePVector.<GainCondition>empty().plus(condition), gain.conditions());
    }

    @Test
    void gainRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.Gain(3, 0);

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void gainWithConditionsRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.Gain(1, 0, TreePVector.<GainCondition>empty()
                .plus(new GainCondition.OwnFrontLineIs(CatalogFixtures.ZERG_ULTRALISK))
                .plus(new GainCondition.OpposingFrontLineType(UnitType.FLYING)));

        Ability restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    private static Ability roundTrip(Ability original) throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (Ability) in.readObject();
        }
    }
}
