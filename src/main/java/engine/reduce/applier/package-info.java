/**
 * {@code Applier.apply}: the deterministic event fold (state + event -&gt; state', no rule
 * evaluation), composed with {@link engine.reduce.decider.Decider#decide} by {@link
 * engine.Engine#reduce} (docs/architecture.md §3.1, §5). {@code Applier} owns the shared dispatch
 * seam, the small voluntary-destruction folds, and the {@code GameState}/{@code Player}
 * copy-constructor helpers every sibling needs; the bulk of per-phase content lives in its
 * siblings here — {@code PlanningApplier}, {@code ExecutionApplier}, {@code BuildApplier} — one
 * per {@code Frame}-producing phase, mirroring {@link engine.reduce.decider}'s {@code
 * PlanningDecider}/{@code ExecutionDecider}/{@code BuildDecider} split of the rule-evaluation
 * side. {@code ResourcePaymentApplier} — the pure resource-payment fold primitive shared across
 * every construction event — also lives here rather than as an {@code Applier} method, since it
 * folds no {@code Event} of its own (docs/architecture.md §3.1). Depends on nothing in {@code
 * engine.reduce.decider} — the dependency between the two subpackages runs one way only, decider
 * to applier, exactly as {@code Decider.decide} depends on {@code Applier.apply} but never the
 * reverse.
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.reduce.applier;
