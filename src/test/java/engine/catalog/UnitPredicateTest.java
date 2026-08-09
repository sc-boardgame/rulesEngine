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
 * D2 (BW9.10, docs/plans/bw9-combat-technology-cards-plan.md): {@link UnitPredicate} is pure,
 * exportable catalog data — no {@code matches} method (see the interface's own Javadoc for why).
 * Matching itself is proved at the query level, against synthetic fixtures, by
 * {@code engine.query.UnitPredicateQueryTest}; this class proves only the data shape round-trips.
 */
class UnitPredicateTest {

    @Test
    void ofTypeRoundTripsThroughSerialization() {
        UnitPredicate original = new UnitPredicate.OfType(UnitType.FLYING);

        UnitPredicate restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void assistUnitRoundTripsThroughSerialization() {
        UnitPredicate original = new UnitPredicate.AssistUnit();

        UnitPredicate restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    @Test
    void costBelowUnitCountRoundTripsThroughSerialization() {
        UnitPredicate original = new UnitPredicate.CostBelowUnitCount(UnitType.GROUND, CatalogFixtures.PROTOSS_ZEALOT);

        UnitPredicate restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    private static UnitPredicate roundTrip(UnitPredicate predicate) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(predicate);
            }
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (UnitPredicate) in.readObject();
            }
        } catch (IOException | ClassNotFoundException ex) {
            throw new AssertionError("UnitPredicate failed to round-trip through serialization", ex);
        }
    }
}
