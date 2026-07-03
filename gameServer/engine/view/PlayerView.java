package engine.view;

import engine.state.GameState;
import engine.state.PlayerId;
import java.io.Serializable;
import java.util.Objects;

/**
 * A per-player, redacted projection of the game state (architecture.md §6): what one player is
 * allowed to see. The authoritative {@link GameState} contains everything — all hands, deck orders,
 * face-down order identities — and the engine never ships that to a client; {@link ViewProjector}
 * strips hidden information on the way out.
 *
 * <p><b>At M2 this is a first-pass, non-redacting projection</b> (implementation-plan.md M2: "a
 * first-pass {@code viewFor}, even if it redacts nothing yet"): it simply carries the full state so
 * the facade's third operation exists and threads through end to end. Real redaction — opponents'
 * hands as counts, face-down orders as backs only (PLAN-BG-060), unread Event cards as opaque tokens
 * (EXEC-BG-060) — arrives in M3 when the Planning Phase makes hidden information real.
 */
public record PlayerView(PlayerId viewer, GameState state) implements Serializable {

    public PlayerView {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(state, "state");
    }
}
