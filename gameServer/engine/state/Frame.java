package engine.state;

import java.io.Serializable;
import org.pcollections.PVector;

/**
 * The flow machine's continuation (architecture.md §5): {@code Flow.stack()}'s head is the frame
 * currently being resolved. {@code RegroupingFrame}, {@code BuildFrame}, {@code BattleFrame},
 * {@code SkirmishFrame} arrive with the milestones that need them (M4/M5/M8).
 */
public sealed interface Frame extends Serializable {

    /** {@code PLAN-BG-020}'s flat, repeating cycle of whose turn is next. */
    record PlanningFrame(PVector<PlayerId> pending) implements Frame {
    }

    /**
     * {@code EXEC-BG-*}'s cursor: {@code current} is whose turn it is during the Execution
     * Phase. Cursor-only, per architecture.md §5's stated intent — "who still has orders" is a
     * query over {@code GameState.orders} ({@code engine.query.ExecutionTurnQuery}), not a
     * stored roster.
     */
    record ExecutionFrame(PlayerId current) implements Frame {
    }
}
