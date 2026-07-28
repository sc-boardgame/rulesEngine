/**
 * Pure reads over {@code GameState}: adjacency, control, legal targets, order-placement
 * legality. Depends only on {@code engine.state} and {@code engine.catalog}.
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.query;
