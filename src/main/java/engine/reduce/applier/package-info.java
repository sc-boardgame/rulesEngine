/**
 * {@code Applier.apply}: the deterministic event fold (state + event → state', no rule evaluation).
 * {@code Applier} is the dispatch seam; each phase gets its own applier sibling
 * ({@code PlanningApplier}, {@code ExecutionApplier}, {@code BuildApplier}, etc.).
 * {@code ResourcePaymentApplier} is a shared primitive for resource-payment events.
 */
package engine.reduce.applier;
