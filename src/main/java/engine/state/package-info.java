/**
 * Dumb, serializable, ID-keyed record types that make up {@code GameState} (docs/architecture.md §4):
 * the flattened top-level record, the nested {@code Flow}, {@code Rng}, {@code Ruleset}, and the
 * entity records ({@code Player}, {@code Planet}, {@code Unit}, {@code Order}, ...). All
 * cross-entity relationships are IDs, never object references — entities never depend on
 * anything (pure data), except on {@code engine.catalog} id types for the ids that are
 * catalog-bound ({@code UnitId} embeds a {@code UnitDefId}).
 *
 * <p>Normalized maps/lists/sets use PCollections ({@code PMap}/{@code PVector}/{@code PSet}) per
 * CLAUDE.md's tech-stack decision, so consecutive game states share structure instead of
 * deep-copying on every micro-step of combat.
 *
 * <p>{@link engine.state.Rng} is the one record carried over unchanged from the superseded
 * implementation; everything else was rebuilt from scratch at M1 per the state model in
 * docs/architecture.md §4. {@code Flow}'s {@code Frame} hierarchy only has {@code PlanningFrame} so
 * far — {@code ExecutionFrame}/{@code BuildFrame}/{@code RegroupingFrame}/{@code BattleFrame}/
 * {@code SkirmishFrame} arrive with the milestones that need them (§5).
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.state;
