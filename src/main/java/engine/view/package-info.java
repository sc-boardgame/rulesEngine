/**
 * The per-player view projector (docs/architecture.md §6): redacts hidden information from both the
 * {@code viewFor} bootstrap/reconnect snapshot ({@link engine.view.PlayerView}) and the
 * steady-state event feed ({@link engine.view.EventRedactor}), through the same mechanism so the
 * two channels can never drift apart. Visibility is a projection concern here, not a reducer
 * concern; {@code engine.reduce} always operates on full state.
 *
 * <p>M3's Planning Phase is the first real exercise of redaction: face-down order tokens
 * ({@code PLAN-BG-060}), redacted to {@link engine.view.RedactedOrder}/
 * {@link engine.view.RedactedEvent.OrderPlaced} uniformly for every viewer, including an order's
 * own owner. Opponents' hands, unread Event cards, and the seeded {@code Rng} remain unredacted
 * until the milestone that actually needs to hide them.
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.view;
