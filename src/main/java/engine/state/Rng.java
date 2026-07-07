package engine.state;

import java.io.Serializable;

/**
 * The seeded pseudo-random number generator carried <em>in state</em> (docs/architecture.md §6).
 * All randomness — shuffles (SET-BG-100), Event/Combat draws (EXEC-BG-060, RCH-BG-*), deck
 * reshuffles (RCH-BG-080) — flows through this value so that re-running the same seed and the
 * same command log reproduces the game exactly. Never use {@code Math.random()} or ambient
 * randomness.
 *
 * <p>At M1 this is a dumb data carrier: {@code seed} is the original game seed (kept for the
 * record/log) and {@code state} is the current internal PRNG state. The stepping algorithm — a
 * pure {@code (Rng) -> (value, Rng')} function — lives in {@code engine.rng} and arrives with
 * the reducer in M2; nothing here advances the state.
 */
public record Rng(long seed, long state) implements Serializable {

    /** A fresh generator whose internal state starts at the seed. */
    public static Rng seeded(long seed) {
        return new Rng(seed, seed);
    }
}
