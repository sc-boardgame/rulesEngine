package engine.rules;

import engine.state.Phase;

/**
 * Pure calculators for the round's phase structure (architecture.md §10: {@code rules} holds pure
 * predicates and value calculators, depends only on {@code state}, and cites the rule IDs it
 * enforces).
 *
 * <p>This is the durable home of <b>RND-BG-020</b>: each round resolves its phases in the fixed
 * order Planning → Execution → Regrouping. The flow machine (M2) enforces that order by advancing
 * through {@link #nextPhase(Phase)} whenever every player has acted in the current phase; later
 * milestones fill in each phase's <em>content</em> without changing this succession.
 */
public final class RoundStructure {

    /** The rule this calculator enforces: the fixed phase resolution order (RND-BG-020). */
    public static final RuleId PHASE_ORDER = RuleId.RND_BG_020;

    private RoundStructure() {
    }

    /**
     * The phase that follows {@code current} in a round (RND-BG-020). Regrouping wraps back to
     * Planning, beginning the next round (see {@link #beginsNewRound(Phase)}).
     */
    public static Phase nextPhase(Phase current) {
        return switch (current) {
            case PLANNING -> Phase.EXECUTION;
            case EXECUTION -> Phase.REGROUPING;
            case REGROUPING -> Phase.PLANNING;
        };
    }

    /**
     * Whether advancing out of {@code current} begins a new game round — true exactly when leaving
     * Regrouping, the last phase of a round (RND-BG-020).
     */
    public static boolean beginsNewRound(Phase current) {
        return current == Phase.REGROUPING;
    }
}
