/**
 * Pure reads over {@code GameState}: adjacency, control, legal targets, order-placement
 * legality, win-condition evaluation — anything that has to scan the live board ({@code
 * units()}, {@code bases()}, {@code players()}, ...) to answer "what's true right now." This is
 * deliberately the larger sibling of {@code engine.rules}: most facts this engine needs are
 * inherently board-shaped rather than computable from a few passed-in values alone. A handful of
 * small entity/catalog-scoped helper predicates that take no {@code GameState} at all (e.g.
 * {@code UnitQuery.controllerOf}, {@code UnitDefQuery}) live here too, kept alongside the
 * GameState-scanning code that is their only real caller rather than split out by content-kind
 * into {@code engine.rules}. Depends only on {@code engine.state} and {@code engine.catalog}.
 *
 * <p>See docs/architecture.md §9 for the full package layout and dependency-direction rationale.
 */
package engine.query;
