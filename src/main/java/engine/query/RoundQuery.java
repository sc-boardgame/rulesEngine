package engine.query;

import engine.state.Flow;
import engine.state.GameState;
import engine.state.PlayerId;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Round-level seating facts, pure reads over {@link GameState}. {@link #seatingOrder} rotates
 * {@code Flow.turnOrder} to begin at {@code Flow.firstPlayer} — the "who starts this cycle" fact
 * every Planning/Execution-Phase-opening computation needs (docs/plans/m5-regrouping-plan.md Finding 1:
 * {@code Flow.firstPlayer} was a fully inert field through M1–M4, with every such computation
 * hardcoding {@code turnOrder.get(0)} instead). Unlike {@link ExecutionTurnQuery}'s turn-legality
 * queries, this is not a rule evaluation — no legality judgment, no outcome classification, just
 * an index rotation over {@code Flow}'s own stored fields — so it is safe to call from both
 * {@code Decider} and {@code Applier} (docs/architecture.md's "apply is a mechanical fold" property
 * only forbids rule-evaluating query calls from {@code apply}).
 */
public final class RoundQuery {

    private RoundQuery() {
    }

    /** {@code turnOrder}, rotated so {@code firstPlayer} is first, seating order otherwise unchanged. */
    public static PVector<PlayerId> seatingOrder(GameState state) {
        Flow flow = state.flow();
        PVector<PlayerId> turnOrder = flow.turnOrder();
        int start = turnOrder.indexOf(flow.firstPlayer());
        int n = turnOrder.size();
        PVector<PlayerId> rotated = TreePVector.empty();
        for (int i = 0; i < n; i++) {
            rotated = rotated.plus(turnOrder.get((start + i) % n));
        }
        return rotated;
    }

    /**
     * {@code RuleId.GAL_BG_070}: {@link #seatingOrder} reversed — "the last player to place now
     * places first, then continues counter-clockwise." The first genuinely non-clockwise turn
     * cycle in the codebase; every other round-level cycle ({@code #seatingOrder}/
     * {@link #fullPlacementSchedule}) stays clockwise from {@code Flow.firstPlayer}.
     */
    public static PVector<PlayerId> reverseSeatingOrder(GameState state) {
        PVector<PlayerId> seating = seatingOrder(state);
        PVector<PlayerId> reversed = TreePVector.empty();
        for (int i = seating.size() - 1; i >= 0; i--) {
            reversed = reversed.plus(seating.get(i));
        }
        return reversed;
    }

    /**
     * {@code RuleId.PLAN_BG_010}/{@code RuleId.PLAN_BG_020}: the flattened, repeating clockwise
     * cycle of every placement a round has — {@code seatingOrder} repeated {@code ordersPerRound}
     * times. Not a rule-evaluating read (no legality judgment, just a repeated index walk over
     * already-given values), so — like {@link #seatingOrder} itself — it's safe to call from both
     * {@code Decider} (Step 10's fresh-round schedule) and test fixtures standing in for real Setup
     * (docs/architecture.md's "apply is a mechanical fold" property only forbids rule-evaluating
     * query calls from {@code apply}, and this milestone's fix means {@code Applier} itself never
     * calls this at all).
     */
    public static PVector<PlayerId> fullPlacementSchedule(PVector<PlayerId> seatingOrder, int ordersPerRound) {
        PVector<PlayerId> schedule = TreePVector.empty();
        for (int cycle = 0; cycle < ordersPerRound; cycle++) {
            for (PlayerId player : seatingOrder) {
                schedule = schedule.plus(player);
            }
        }
        return schedule;
    }
}
