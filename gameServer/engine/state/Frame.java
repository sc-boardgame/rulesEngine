package engine.state;

import java.io.Serializable;
import org.pcollections.PVector;

/**
 * The flow machine's continuation (architecture.md §5): {@code Flow.stack()}'s head is the frame
 * currently being resolved. Only {@code PlanningFrame} exists at M1 — {@code ExecutionFrame},
 * {@code RegroupingFrame}, {@code BuildFrame}, {@code BattleFrame}, {@code SkirmishFrame} arrive
 * with the milestones that need them (M2/M4/M5/M8).
 */
public sealed interface Frame extends Serializable {

    /** {@code PLAN-BG-020}'s flat, repeating cycle of whose turn is next. */
    record PlanningFrame(PVector<PlayerId> pending) implements Frame {
    }
}
