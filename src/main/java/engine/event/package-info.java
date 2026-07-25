/**
 * The sealed {@code Event} hierarchy — typed deltas describing what happened, emitted by every
 * {@link engine.Engine#reduce} call, expressive enough to be re-folded into a command log by
 * whatever wraps the engine, and consumed by the view projector (redacted before reaching a
 * client, docs/architecture.md §6). Events that consume randomness carry the resulting
 * {@code Rng} snapshot on {@code rngAfter()} (docs/architecture.md §3.1).
 *
 * <p>M2 introduced the skeletal sealed hierarchy ({@link engine.event.Event}) alongside
 * {@code Engine} and the {@code Decider}/{@code Applier} split, on a trivial scaffold event. M3
 * spends it on the Planning Phase's real {@code OrderPlaced} event.
 *
 * <p>See docs/architecture.md §9 for the full package layout and dependency-direction rationale.
 */
package engine.event;
