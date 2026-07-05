/**
 * The sealed {@code Command} hierarchy (player intent submitted to {@link engine.Engine#reduce})
 * and the typed {@code Rejection} hierarchy returned when a command is refused, each rejection
 * carrying the {@code RuleId} that governs it (architecture.md §3).
 *
 * <p>Empty until M2, which introduces the skeletal sealed hierarchies alongside {@code Engine}
 * and the {@code Decider}/{@code Applier} split.
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.command;
