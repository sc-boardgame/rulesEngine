/**
 * The per-player view projector (docs/architecture.md §6): redacts hidden information from both
 * bootstrap snapshots ({@link engine.view.PlayerView}) and event feed ({@link
 * engine.view.EventRedactor}) through the same mechanism. Visibility is a projection concern,
 * not a reducer concern; {@code engine.reduce} always operates on full state.
 * See docs/architecture.md §10 for package layout and dependency rationale.
 */
package engine.view;
