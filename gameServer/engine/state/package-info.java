/**
 * Dumb, serializable, ID-keyed record types that make up {@code GameState} (architecture.md §4):
 * the flattened top-level record, the nested {@code Flow}, {@code Rng}, {@code Ruleset}, and the
 * entity records ({@code Player}, {@code Planet}, {@code Unit}, {@code Order}, ...). All
 * cross-entity relationships are IDs, never object references — entities never depend on
 * anything (pure data).
 *
 * <p>Only {@link engine.state.Rng} exists here today: it is carried over unchanged from the
 * superseded implementation (architecture.md's redesign kept its shape exactly) so that
 * {@code engine.rng.Prng} — the seeded stepper, independent of the state-model reset — keeps
 * compiling. The rest of this package is rebuilt from scratch starting at M1, per the state model
 * in architecture.md §4.
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.state;
