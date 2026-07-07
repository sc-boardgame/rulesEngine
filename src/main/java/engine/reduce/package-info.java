/**
 * {@code Decider.decide} (rule evaluation: state + command -&gt; events or a typed rejection,
 * never state) and {@code Applier.apply} (the deterministic event fold -&gt; state, no rule
 * evaluation), composed by {@link engine.Engine#reduce}, plus the per-phase/step/frame handlers
 * built on top of them (docs/architecture.md §3.1, §5). Depends on {@code engine.rules},
 * {@code engine.query}, {@code engine.effect}, and {@code engine.catalog}.
 *
 * <p>M2 introduced the {@link engine.reduce.Decider}/{@link engine.reduce.Applier} split on a
 * trivial scaffold order; M3 spends it on the Planning Phase's real {@code PlaceOrder}
 * ({@code PLAN-BG-*}): {@code Decider} reads {@code Flow.stack()} to decide who may place next
 * and whether the target planet is legal; {@code Applier} owns pushing, rewriting, and popping
 * the {@code PlanningFrame} in response.
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.reduce;
