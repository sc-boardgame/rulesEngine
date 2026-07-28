/**
 * {@code Decider.decide}: rule evaluation (state + command -&gt; events or a typed rejection,
 * never state), composed with {@link engine.reduce.applier.Applier#apply} by {@link
 * engine.Engine#reduce}. {@code Decider} owns the shared dispatch/cascade seam and the small
 * voluntary-destruction commands; the bulk of per-phase content lives in its siblings here —
 * {@code PlanningDecider}, {@code ExecutionDecider}, {@code BuildDecider} — one per {@code
 * Frame}-producing phase, mirroring {@code engine.reduce.applier}'s {@code PlanningApplier}/
 * {@code ExecutionApplier}/{@code BuildApplier} split of the fold side. Depends on {@code
 * engine.rules}, {@code engine.query}, {@code engine.effect}, {@code engine.catalog}, and {@link
 * engine.reduce.applier} (only through its public {@code Applier.apply}, for the obstruction
 * cascade's local scratch fold).
 */
package engine.reduce.decider;
