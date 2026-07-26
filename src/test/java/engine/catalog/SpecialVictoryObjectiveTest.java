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
 * The gap-fixes plan's Part B ({@code RuleId.WIN_BG_040}): {@link SpecialVictoryObjective}'s four
 * variants, plain data serializable like every other catalog type — mirrors {@code AbilityTest}'s
 * own per-variant round-trip treatment.
 */
class SpecialVictoryObjectiveTest {

    @Test
    void areasControlledAtLeastRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        SpecialVictoryObjective original =
                new SpecialVictoryObjective.AreasControlledAtLeast(6, SpecialVictoryObjective.AreaKind.RESOURCE);

        SpecialVictoryObjective restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void basesOnDistinctPlanetsAtLeastRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        SpecialVictoryObjective original = new SpecialVictoryObjective.BasesOnDistinctPlanetsAtLeast(3);

        SpecialVictoryObjective restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void fullyControlsDistinctPlanetsAtLeastRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        SpecialVictoryObjective original = new SpecialVictoryObjective.FullyControlsDistinctPlanetsAtLeast(2);

        SpecialVictoryObjective restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void controlsMoreAreasThanEveryOpponentRoundTripsThroughSerialization() throws IOException, ClassNotFoundException {
        SpecialVictoryObjective original = new SpecialVictoryObjective.ControlsMoreAreasThanEveryOpponent();

        SpecialVictoryObjective restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    private static SpecialVictoryObjective roundTrip(SpecialVictoryObjective original)
            throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (SpecialVictoryObjective) in.readObject();
        }
    }
}
