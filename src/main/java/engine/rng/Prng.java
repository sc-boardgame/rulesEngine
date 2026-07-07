package engine.rng;

import engine.state.Rng;
import java.util.Objects;

/**
 * The seeded pseudo-random number generator's stepping algorithm — a pure
 * {@code (Rng) -> (value, Rng')} function (docs/architecture.md §6). All randomness in the engine flows
 * through this: shuffles (SET-BG-100), Event/Combat draws (EXEC-BG-060, RCH-BG-*), deck reshuffles
 * (RCH-BG-080). Because the {@link Rng} is carried in {@link engine.state.GameState} and every draw
 * returns the advanced generator, re-running the same seed and the same command log reproduces the
 * game exactly. Never use {@code Math.random()} or ambient randomness.
 *
 * <p>The algorithm is SplitMix64 (Steele, Lea &amp; Flood): a fast, well-distributed generator whose
 * state transition is a single addition, making each step trivially pure and deterministic. The
 * {@link engine.state.Rng} record holds the original {@code seed} (kept for the log) and the current
 * internal {@code state}; {@code seed} never changes as the generator advances.
 */
public final class Prng {

    private static final long GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;

    private Prng() {
    }

    /** The outcome of one draw: the produced {@code value} and the advanced generator {@code next}. */
    public record Draw(long value, Rng next) {
        public Draw {
            Objects.requireNonNull(next, "next");
        }
    }

    /** Draws one uniformly-distributed {@code long} and returns it with the advanced generator. */
    public static Draw nextLong(Rng rng) {
        Objects.requireNonNull(rng, "rng");
        long nextState = rng.state() + GOLDEN_GAMMA;
        long z = nextState;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        return new Draw(z, new Rng(rng.seed(), nextState));
    }

    /**
     * Draws a uniformly-distributed {@code int} in {@code [0, bound)} and returns it with the
     * advanced generator.
     *
     * @throws IllegalArgumentException if {@code bound <= 0}
     */
    public static IntDraw nextInt(Rng rng, int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive: " + bound);
        }
        Draw draw = nextLong(rng);
        int value = (int) Long.remainderUnsigned(draw.value(), bound);
        return new IntDraw(value, draw.next());
    }

    /** The outcome of a bounded draw: the produced {@code value} and the advanced generator. */
    public record IntDraw(int value, Rng next) {
        public IntDraw {
            Objects.requireNonNull(next, "next");
        }
    }
}
