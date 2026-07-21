package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.jupiter.api.Test;

/**
 * M9.1's first {@link Ability} variant (docs/plans/m9-combat-cards-keywords-plan.md, {@code
 * RuleId.KEY_BG_110} Gain): plain data, serializable like every other catalog type, ahead of
 * {@code CardDef} actually carrying it (M9.2).
 */
class AbilityTest {

    @Test
    void gainCarriesItsPrintedBonuses() {
        Ability.Gain gain = new Ability.Gain(2, 1);

        assertEquals(2, gain.attackBonus());
        assertEquals(1, gain.healthBonus());
    }

    @Test
    void gainRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        Ability original = new Ability.Gain(3, 0);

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
