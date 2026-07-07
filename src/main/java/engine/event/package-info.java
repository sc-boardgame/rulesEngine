/**
 * The sealed {@code Event} hierarchy — typed deltas describing what happened, emitted by every
 * {@link engine.Engine#reduce} call and consumed by both persistence (the re-foldable command
 * log, docs/architecture.md §7) and the view projector (redacted before reaching a client,
 * docs/architecture.md §6). Events that consume randomness carry the resulting {@code Rng} snapshot
 * on {@code rngAfter()} (docs/architecture.md §3.1).
 *
 * <p>M2 introduced the skeletal sealed hierarchy ({@link engine.event.Event}) alongside
 * {@code Engine} and the {@code Decider}/{@code Applier} split, on a trivial scaffold event. M3
 * spends it on the Planning Phase's real {@code OrderPlaced} event.
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.event;
