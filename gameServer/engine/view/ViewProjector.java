package engine.view;

import engine.state.GameState;
import engine.state.PlayerId;

/**
 * Produces the per-player redacted {@link PlayerView} of a state (architecture.md §6). Redaction is
 * a projection concern, applied on the way out — the reducer always operates on full state — which
 * centralizes the "who can see what" policy here rather than scattering it through the rules.
 *
 * <p>At M2 this redacts nothing yet (see {@link PlayerView}); it exists so the facade's {@code
 * viewFor} operation is real and exercised. M3 replaces the body with genuine per-player redaction.
 */
public final class ViewProjector {

    private ViewProjector() {
    }

    /** The redacted view of {@code state} for {@code player}. (M2: identity projection.) */
    public static PlayerView viewFor(GameState state, PlayerId player) {
        return new PlayerView(player, state);
    }
}
