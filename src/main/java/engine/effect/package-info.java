/**
 * Hook points and the card/keyword/module handler registry (docs/architecture.md §8): named
 * pipeline hooks (e.g. {@code onStartOfBattle}, {@code resolveTargeting}, {@code onDestroyUnit})
 * that cards/keywords/modules register data-driven handlers against, so combat and build limits
 * stay thin drivers instead of monolithic methods. Depends on {@code engine.state},
 * {@code engine.catalog}, {@code engine.query}, and {@code engine.rules}.
 *
 * <p>Deliberately empty until the first cards/keywords arrive at M8 (combat) — this system is
 * not built speculatively ahead of a real handler to shape it (docs/implementation-plan.md §1).
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.effect;
