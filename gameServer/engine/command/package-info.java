/**
 * The sealed {@code Command} hierarchy (player intent submitted to {@link engine.Engine#reduce})
 * and the typed {@code Rejection} hierarchy returned when a command is refused, each rejection
 * carrying the {@code RuleId} that governs it (architecture.md §3).
 *
 * <p>M2 introduces the skeletal sealed hierarchies ({@link engine.command.Command},
 * {@link engine.command.Rejection}) alongside {@code Engine} and the {@code Decider}/
 * {@code Applier} split, on the trivial {@code Pass} order. Later milestones grow both
 * hierarchies as real order types and their rejections arrive.
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.command;
