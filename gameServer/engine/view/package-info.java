/**
 * The per-player view projector (architecture.md §6): redacts hidden information — face-down
 * order types, opponents' hands, unread Event cards — from both the {@code viewFor}
 * bootstrap/reconnect snapshot and the steady-state event feed. Visibility is a projection
 * concern here, not a reducer concern; {@code engine.reduce} always operates on full state.
 *
 * <p>M2 introduces {@link engine.view.PlayerView} as a first pass that redacts nothing yet.
 * M3's Planning Phase is the first real exercise of event redaction ({@code PLAN-BG-060}).
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.view;
