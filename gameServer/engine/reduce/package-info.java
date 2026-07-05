/**
 * {@code Decider.decide} (rule evaluation: state + command -&gt; events or a typed rejection,
 * never state) and {@code Applier.apply} (the deterministic event fold -&gt; state, no rule
 * evaluation), composed by {@link engine.Engine#reduce}, plus the per-phase/step/frame handlers
 * built on top of them (architecture.md §3.1, §5). Depends on {@code engine.rules},
 * {@code engine.query}, {@code engine.effect}, and {@code engine.catalog}.
 *
 * <p>Empty until M2, which introduces the {@code Decider}/{@code Applier} split on the first
 * trivial order type.
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.reduce;
