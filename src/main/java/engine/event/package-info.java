/**
 * The sealed {@code Event} hierarchy — typed deltas describing what happened, emitted by every
 * {@link engine.Engine#reduce} call, expressive enough to be re-folded into a command log, and
 * consumed by the view projector (redacted before reaching a client). Events that consume
 * randomness carry the resulting {@code Rng} snapshot on {@code rngAfter()}.
 */
package engine.event;
