package engine.view;

import engine.state.GameState;
import engine.state.PlayerId;

/**
 * A redacted projection of {@link GameState} for one player, scoped to bootstrap/reconnection
 * (architecture.md §6) — not the steady-state client channel, which is redacted events.
 *
 * <p>First-pass at M2 (implementation-plan.md): redacts nothing yet. {@code player} sees the
 * unredacted {@code state} verbatim. Real redaction (face-down orders, opponents' hands as
 * counts, unread Event cards as opaque tokens) arrives at M3, the first milestone with hidden
 * information to actually hide.
 */
public record PlayerView(PlayerId player, GameState state) {
}
