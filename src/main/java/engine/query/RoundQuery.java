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
}
