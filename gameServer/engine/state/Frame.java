package engine.state;

import java.io.Serializable;
import java.util.Optional;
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
     * Phase — "who still has orders" is a query over {@code GameState.orders} ({@code
     * engine.query.ExecutionTurnQuery}), not a stored roster. {@code revealed}, when present, is
     * the order {@code current} has revealed this turn and is still awaiting resolution
     * ({@code Command.ExecuteOrder}/{@code TakeEventCardOption}); empty means {@code current}'s
     * only legal act is {@code Command.RevealOrder}.
     *
     * <p>{@code java.util.Optional} does not itself implement {@code Serializable}, so this
     * record substitutes a serializable proxy on the wire (the same pattern {@link Planet}/
     * {@link ResourceCard} already use) rather than weakening the public {@code
     * Optional<OrderId>} accessor type.
     */
    record ExecutionFrame(PlayerId current, Optional<OrderId> revealed) implements Frame {

        private Object writeReplace() {
            return new SerialProxy(current, revealed.orElse(null));
        }

        private record SerialProxy(PlayerId current, OrderId revealed) implements Serializable {
            private Object readResolve() {
                return new ExecutionFrame(current, Optional.ofNullable(revealed));
            }
        }
    }
}
