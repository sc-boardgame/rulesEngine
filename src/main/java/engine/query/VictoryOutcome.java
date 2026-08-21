package engine.query;

import engine.state.PlayerId;
import engine.state.VictoryResolution;
import org.pcollections.PSet;

/**
 * {@link WinQuery}'s answer to "this victory condition fired — who won, and why": exactly the two
 * fields {@code Event.GameEnded} carries, computed together because the tiebreak chain that
 * produces {@code winners} is the same pass that produces {@link VictoryResolution}'s reasoning.
 *
 * <p>Lives in {@code engine.query} rather than {@code engine.state} because it is a decide-time
 * result, not a stored shape: {@code Frame.GameOverFrame} keeps the two apart as its own fields,
 * so nothing ever serializes this record. {@code winners} stays separate from the resolution so
 * every {@link VictoryResolution} variant carries only what its own rule produced —
 * {@code RuleId.WIN_BG_030}'s shared victory means the winner set is never a single-variant fact.
 */
public record VictoryOutcome(VictoryResolution resolution, PSet<PlayerId> winners) {
}
