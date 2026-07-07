package engine.state;

/**
 * Which of {@code WIN-BG-010}'s four ways a game ended, carried on {@code
 * Frame.GameOverFrame.kind} — {@code NORMAL} ({@code WIN-BG-020}), {@code END_GAME} ({@code
 * WIN-BG-070}), {@code ELIMINATION} ({@code WIN-BG-080}). Deliberately no {@code SPECIAL} variant:
 * {@code WIN-BG-040} (Special Victory) has no catalog data modeling any faction's objective yet
 * (docs/plans/m5-regrouping-plan.md's confirmed scope boundary), so nothing can ever produce that kind — add
 * it when the milestone that gives Special Victory real conditions lands, not speculatively now.
 */
public enum VictoryKind {
    NORMAL,
    END_GAME,
    ELIMINATION
}
