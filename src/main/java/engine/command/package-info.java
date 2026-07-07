/**
 * The sealed {@code Command} hierarchy (player intent submitted to {@link engine.Engine#reduce})
 * and the typed {@code Rejection} hierarchy returned when a command is refused, each rejection
 * carrying the {@code RuleId} that governs it (docs/architecture.md §3).
 *
 * <p>M2 introduced the skeletal sealed hierarchies ({@link engine.command.Command},
 * {@link engine.command.Rejection}) alongside {@code Engine} and the {@code Decider}/
 * {@code Applier} split, on a trivial scaffold order. M3 spends them on the Planning Phase's
 * real {@code PlaceOrder} command and its {@code PLAN-BG-*}-citing rejections. Later milestones
 * grow both hierarchies further as more order types and rejections arrive.
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.command;
