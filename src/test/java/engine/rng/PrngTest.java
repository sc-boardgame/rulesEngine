package engine.rng;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.rng.Prng.Draw;
import engine.rng.Prng.IntDraw;
import engine.state.Rng;
import org.junit.jupiter.api.Test;

/**
 * Tests the SplitMix64 stepping algorithm (docs/architecture.md §6): a pure
 * {@code (Rng) -> (value, Rng')} function. All randomness in the engine flows through this, so
 * determinism and seed-preservation here underpin the whole "replayable from a seed" property
 * (CLAUDE.md "Non-negotiable properties").
 *
 * <p>{@code Prng} is infrastructure, not a rule — this file deliberately cites no {@link
 * engine.rules.RuleId}.
 */
class PrngTest {

    @Test
    void nextLongIsDeterministic() {
        Rng r = Rng.seeded(42L);

        Draw first = Prng.nextLong(r);
        Draw second = Prng.nextLong(r);

        assertEquals(first.value(), second.value());
        assertEquals(first.next(), second.next());
    }

    @Test
    void nextLongPreservesSeedButAdvancesState() {
        Rng r = Rng.seeded(1234L);

        Draw draw = Prng.nextLong(r);

        assertEquals(r.seed(), draw.next().seed());
        assertNotEquals(r.state(), draw.next().state());
    }

    @Test
    void aShortSequenceIsDistinctAndReproducible() {
        Rng start = Rng.seeded(7L);

        Draw d1 = Prng.nextLong(start);
        Draw d2 = Prng.nextLong(d1.next());
        Draw d3 = Prng.nextLong(d2.next());

        assertNotEquals(d1.value(), d2.value());
        assertNotEquals(d2.value(), d3.value());
        assertNotEquals(d1.value(), d3.value());

        // Folding the same seed through the same sequence again reproduces every value exactly.
        Draw e1 = Prng.nextLong(start);
        Draw e2 = Prng.nextLong(e1.next());
        Draw e3 = Prng.nextLong(e2.next());

        assertEquals(d1.value(), e1.value());
        assertEquals(d2.value(), e2.value());
        assertEquals(d3.value(), e3.value());
    }

    @Test
    void nextIntStaysWithinBoundAndMatchesNextLongsAdvance() {
        Rng r = Rng.seeded(99L);

        for (int bound : new int[] {1, 2, 5, 100, 1_000_000}) {
            IntDraw draw = Prng.nextInt(r, bound);

            assertTrue(draw.value() >= 0 && draw.value() < bound,
                    "value " + draw.value() + " out of [0, " + bound + ")");
            assertEquals(Prng.nextLong(r).next(), draw.next());

            r = draw.next();
        }
    }

    @Test
    void nextIntRejectsNonPositiveBound() {
        Rng r = Rng.seeded(5L);

        assertThrows(IllegalArgumentException.class, () -> Prng.nextInt(r, 0));
        assertThrows(IllegalArgumentException.class, () -> Prng.nextInt(r, -1));
    }
}
