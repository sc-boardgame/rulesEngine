/**
 * Pure reads over {@code GameState}: adjacency, control, legal targets, order-placement
 * legality. Depends only on {@code engine.state} and {@code engine.catalog}.
 *
 * <p>Empty until M3, which needs order-placement legality ({@code PLAN-BG-040}) for the
 * Planning Phase.
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.query;
