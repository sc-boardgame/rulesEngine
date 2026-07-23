package engine.state;

/**
 * {@code RuleId.BTL_BG_260}…{@code 290} (M8.6, Step 9): a battle's classified outcome, computed
 * once from both sides' surviving units in the contested area at the close of Step 7/8. {@code
 * Frame.BattleFrame} itself never stores this — it is a one-shot fact carried on {@code
 * Event.BattleOutcomeDetermined} for a client's benefit, then acted on immediately within the
 * same {@code decide} call that computed it (docs/architecture.md §3.1: {@code decide} judges,
 * {@code apply} only ever installs).
 */
public enum BattleOutcome {
    /** {@code BTL-BG-260}: every defending unit was destroyed and one or more attacking units survive. */
    ATTACKER_WINS,
    /** {@code BTL-BG-270}: every attacking unit was destroyed and one or more defending units survive. */
    DEFENDER_WINS_BY_SURVIVAL,
    /** {@code BTL-BG-280}: every unit on both sides was destroyed; the area is left empty. */
    MUTUAL_DESTRUCTION,
    /** {@code BTL-BG-290}: units on both sides survive; the attack failed and the attacker must retreat. */
    BOTH_SURVIVE,
    /**
     * {@code BTL-BG-290}'s own Assist exception ({@code KEY-BG-100}, M9.6): units on both sides
     * survive, but every one of the defender's own survivors has the Assist keyword — the attacker
     * is victorious after all, and the defender must retreat instead.
     */
    ATTACKER_WINS_BY_DEFENDER_ASSIST
}
