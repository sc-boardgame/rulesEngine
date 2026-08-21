package engine.state;

import java.io.Serializable;
import java.util.Optional;
import org.pcollections.PMap;

/**
 * {@code RuleId.WIN_BG_030}: how a victory's candidate pool narrowed to its winner(s) — which rung
 * of the chain ended it, and what every candidate's numbers were when it did. Produced once by
 * {@code engine.query.WinQuery}, carried on {@link VictoryResolution}'s Normal/Special/End-game
 * variants and thence onto {@code Event.GameEnded} and {@code Frame.GameOverFrame}.
 *
 * <p>{@code standings} is keyed by the candidate pool the chain actually ran over, never by every
 * player in the game: every non-eliminated player for a Normal or End-game Victory ({@code
 * RuleId.WIN_BG_100} — an eliminated player may not qualify for any victory condition), the
 * qualifier set alone for a Special Victory ({@code RuleId.WIN_BG_050}).
 *
 * <p>{@code decidedBy} is empty in two distinguishable situations, told apart by the winner count
 * on the carrying event rather than by a third enum constant:
 * <ul>
 *   <li>empty with one winner — the pool held a single candidate, so no rung ever had to narrow
 *       anything;</li>
 *   <li>empty with several winners — the pool stayed tied through all five rungs, and {@code
 *       WIN-BG-030}'s "the tied players share the victory" applies.</li>
 * </ul>
 * A non-empty {@code decidedBy} always means that rung left exactly one candidate standing.
 *
 * <p>{@code java.util.Optional} does not itself implement {@code Serializable}, so this record
 * substitutes a serializable proxy on the wire, the same pattern {@link ResourceCard} uses.
 */
public record Tiebreak(
        Optional<Tiebreaker> decidedBy,
        PMap<PlayerId, VictoryStandings> standings
) implements Serializable {

    private Object writeReplace() {
        return new SerialProxy(decidedBy.orElse(null), standings);
    }

    private record SerialProxy(Tiebreaker decidedBy, PMap<PlayerId, VictoryStandings> standings)
            implements Serializable {
        private Object readResolve() {
            return new Tiebreak(Optional.ofNullable(decidedBy), standings);
        }
    }
}
