package engine.state;

/**
 * Which of {@code WIN-BG-010}'s four ways, or by which scenario goal, a game ended — {@code NORMAL} ({@code WIN-BG-020}),
 * {@code SPECIAL} ({@code WIN-BG-040}, produced by {@code RegroupingDecider}'s Special Victory
 * check once a player's faction achieves its own printed {@code
 * engine.catalog.SpecialVictoryObjective}), {@code END_GAME} ({@code WIN-BG-070}), {@code
 * ELIMINATION} ({@code WIN-BG-080}).
 *
 * <p>The bare tag only. <em>Why</em> a game ended each way lives on {@link VictoryResolution},
 * the sealed type {@code Event.GameEnded} and {@code Frame.GameOverFrame} actually carry; this
 * enum is its {@link VictoryResolution#kind()} projection, kept for the cheap switch {@code
 * engine.reduce.decider.Decider#victoryRuleId} needs and for clients that only want the tag.
 */
public enum VictoryKind {
    NORMAL,
    SPECIAL,
    END_GAME,
    ELIMINATION,
    /** The winners reached the goal their scenario set them ({@code SCEN-BW-030}). */
    SCENARIO
}
