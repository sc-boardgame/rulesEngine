package engine.state;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

/**
 * Test-only serialization round-trip helper. Proves the non-negotiable "serializable snapshot"
 * property (architecture.md §1) by writing a value through Java object serialization and reading
 * it back; combined with records' value-based {@code equals}, a passing round-trip demonstrates
 * that a state shape survives serialize → deserialize unchanged.
 *
 * <p>Java built-in serialization is used deliberately here: it is dependency-free and directly
 * proves the property. The durable wire/persistence format is a separate, later decision behind
 * the {@code Engine} facade (architecture.md §7) and does not affect these tests.
 */
public final class Serialization {

    private Serialization() {
    }

    /** Serializes {@code value} and deserializes it back, returning the reconstructed instance. */
    @SuppressWarnings("unchecked")
    public static <T> T roundTrip(T value) {
        byte[] bytes = toBytes(value);
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            return (T) in.readObject();
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError("Failed to deserialize " + value, e);
        }
    }

    private static byte[] toBytes(Object value) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(buffer)) {
            out.writeObject(value);
        } catch (IOException e) {
            throw new AssertionError("Failed to serialize " + value, e);
        }
        return buffer.toByteArray();
    }
}
