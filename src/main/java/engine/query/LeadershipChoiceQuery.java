package engine.query;

import engine.state.Frame;
import engine.state.GameState;
import engine.state.PendingLeadershipChoice;
import java.util.Optional;

/**
 * Locates the {@link PendingLeadershipChoice} on whichever frame currently carries one — {@code
 * Frame.SetupFrame} ({@code SET-BW-075}) or {@code Frame.RegroupingFrame} ({@code REGR-BW-107}),
 * per docs/brood-war-plan.md §3 Decision D3's "one implementation" note. Like {@link RoundQuery},
 * this is structural navigation ("which frame, if either, holds one"), not a rule judgment, so —
 * following that class's own precedent — it is safe to call from both {@code Decider} and {@code
 * Applier}.
 */
public final class LeadershipChoiceQuery {

    private LeadershipChoiceQuery() {
    }

    /** The open {@link PendingLeadershipChoice} on the stack's top frame, if any. */
    public static Optional<PendingLeadershipChoice> pendingChoice(GameState state) {
        if (state.flow().stack().isEmpty()) {
            return Optional.empty();
        }
        return switch (state.flow().stack().get(0)) {
            case Frame.SetupFrame f -> f.pendingLeadershipChoice();
            case Frame.RegroupingFrame f -> f.pendingLeadershipChoice();
            default -> Optional.empty();
        };
    }
}
