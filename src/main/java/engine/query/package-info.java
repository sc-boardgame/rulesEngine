/**
 * Pure reads over {@code GameState}: adjacency, control, legal targets, order-placement
 * legality. Depends only on {@code engine.state} and {@code engine.catalog}.
 *
 * <p>M3 adds {@link engine.query.OrderPlacementQuery} for {@code PLAN-BG-040}'s friendly-presence-
 * or-adjacency legality check, the Planning Phase's only order-placement rule.
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.query;
