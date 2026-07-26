package engine.state;

/**
 * Which of {@code WIN-BG-010}'s four ways a game ended, carried on {@code
 * Frame.GameOverFrame.kind} — {@code NORMAL} ({@code WIN-BG-020}), {@code SPECIAL} ({@code
 * WIN-BG-040}, produced by {@code RegroupingDecider}'s Step 7 once a player's faction achieves its
 * own printed {@code engine.catalog.SpecialVictoryObjective}), {@code END_GAME} ({@code
 * WIN-BG-070}), {@code ELIMINATION} ({@code WIN-BG-080}).
 */
public enum VictoryKind {
    NORMAL,
    SPECIAL,
    END_GAME,
    ELIMINATION
}
