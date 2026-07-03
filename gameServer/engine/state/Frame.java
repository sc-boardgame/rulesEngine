package engine.state;

import java.io.Serializable;
import java.util.Objects;
import org.pcollections.PVector;

/**
 * One entry on the flow machine's resolution stack (architecture.md §5). The stack <em>is</em> the
 * continuation: pausing mid-resolution to wait for a player is just "the state has a frame on top
 * whose turn it is." Because frames live in serializable {@link Flow} state — never in call-stack
 * memory — a game can be saved and resumed mid-resolution.
 *
 * <p>{@code Frame} is a {@code sealed interface} so the reducer's {@code switch} over it is
 * <em>exhaustive</em>: adding a new frame type (a {@code BuildFrame}, {@code BattleFrame}, …) will
 * not compile until every handler accounts for it (architecture.md §2). At M2 only the two frames
 * the walking skeleton needs exist:
 *
 * <ul>
 *   <li>{@link PhaseFrame} — the outer frame for a phase, tracking which players still have to act
 *       this phase.</li>
 *   <li>{@link TurnFrame} — the inner frame that sits on top while one player's input is awaited.</li>
 * </ul>
 *
 * <p>The per-phase and per-resolution frames named in architecture.md §5 ({@code PlanningFrame},
 * {@code BuildFrame}, {@code BattleFrame}, …) arrive with their milestones (M3+); the exhaustive
 * switch is what forces them to be handled when they do.
 */
public sealed interface Frame extends Serializable permits Frame.PhaseFrame, Frame.TurnFrame {

    /**
     * The outer frame for one phase of a round: the players in {@code pending} still have to take
     * a turn this phase, in order (head first). When {@code pending} empties, the phase is complete
     * and the reducer advances to the next phase (RND-BG-020).
     */
    record PhaseFrame(Phase phase, PVector<PlayerId> pending) implements Frame {
        public PhaseFrame {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(pending, "pending");
        }
    }

    /**
     * The inner frame that sits on top of the stack while {@code player}'s input is awaited. It is
     * popped once that player has acted, handing control back to the {@link PhaseFrame} beneath it.
     */
    record TurnFrame(PlayerId player) implements Frame {
        public TurnFrame {
            Objects.requireNonNull(player, "player");
        }
    }
}
