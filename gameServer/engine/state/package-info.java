/**
 * Dumb, serializable, ID-keyed record types: {@code GameState}, {@code Entities}, {@code Flow},
 * {@code Rng}, {@code Ruleset}, {@code Visibility}, and the entity records. All cross-entity
 * relationships are IDs, never object references — entities never depend on anything (pure
 * data).
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.state;
