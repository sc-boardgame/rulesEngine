/**
 * Hook points and the card/keyword/module handler registry (docs/architecture.md §8): named
 * pipeline hooks ({@link engine.effect.HookPoint}, e.g. {@code START_OF_BATTLE}, {@code
 * COMPUTE_VALUES}, {@code ON_UNIT_DESTROYED}) that {@link engine.catalog.Ability} data classifies
 * against via {@link engine.effect.HookRegistry}, so combat and build limits stay thin drivers
 * instead of monolithic methods. Depends on {@code engine.state}, {@code engine.catalog},
 * {@code engine.query}, and {@code engine.rules}.
 *
 * <p>Born at M9 (docs/plans/m9-combat-cards-keywords-plan.md), not earlier — it is shaped by the
 * ~60 real ability instances in the base game's Combat/Technology cards rather than built
 * speculatively ahead of them (docs/implementation-plan.md §1). M9.1 stands up the registry and
 * {@link engine.effect.ValuePipeline}'s ordered value-computation stages with zero behavior
 * change; M9.2 onward attaches the real {@code KEY-BG-*} keyword handlers.
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.effect;
