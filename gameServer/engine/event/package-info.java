/**
 * The sealed {@code Event} hierarchy — typed deltas describing what happened, emitted by every
 * {@link engine.Engine#reduce} call and consumed by both persistence (the re-foldable command
 * log, architecture.md §7) and the view projector (redacted before reaching a client,
 * architecture.md §6). Events that consume randomness carry the resulting {@code Rng} snapshot
 * on {@code rngAfter()} (architecture.md §3.1).
 *
 * <p>M2 introduces the skeletal sealed hierarchy ({@link engine.event.Event}) alongside
 * {@code Engine} and the {@code Decider}/{@code Applier} split, on the trivial {@code Pass}
 * order's {@code PlayerPassed} event.
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.event;
