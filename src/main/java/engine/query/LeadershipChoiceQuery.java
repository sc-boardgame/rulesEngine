package engine.query;

import engine.catalog.Stage;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.Player;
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

    /**
     * {@code LEAD-BW-030}: whether every non-eliminated seated player already holds a chosen
     * Leadership card for {@code stage} — the "already chosen for this stage" fact both {@code
     * SET-BW-075} (has the roster for this game's one-and-only Stage I choose finished?) and
     * {@code REGR-BW-107} (should this Regrouping Phase's own Choose-Leadership-Cards step be
     * skipped entirely?) read, derived from {@code Player.chosenLeadershipCards} rather than
     * stored, since nothing else ever removes an entry from that set once added.
     */
    public static boolean alreadyChosenForStage(GameState state, Stage stage) {
        for (Player player : state.players().values()) {
            if (player.eliminated()) {
                continue;
            }
            boolean chosen = false;
            for (LeadershipCardId card : player.chosenLeadershipCards()) {
                if (card.stage() == stage) {
                    chosen = true;
                    break;
                }
            }
            if (!chosen) {
                return false;
            }
        }
        return true;
    }
}
