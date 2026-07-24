package engine.state;

/**
 * {@code RuleId.BTL_BG_010}'s nine fixed battle steps, visited in this order and never reordered
 * or revisited (mirrors {@link BuildStep}/{@link RegroupingStep}'s own fixed-order cursor role).
 * {@code Frame.BattleFrame.step} names whichever of these is currently open. Steps 2 and 8 were
 * content-free through M8 (docs/plans/m8-combat-core-plan.md's M8/M9 seam: M9 owns every rule
 * that reads printed ability text, including both of these) — {@code Decider} advanced through
 * them emitting only {@code Event.BattleStepAdvanced}, offering no legal commands, the same
 * "skeleton before content" treatment {@code RegroupingFrame}'s M5.2-era steps got. Both are real
 * as of M9: Step 2 since M9.5 ({@code BTL-BG-030}), Step 8 since M9.7 ({@code BTL-BG-240}).
 */
public enum BattleStep {
    /** Step 1: the attacker's order token comes off his stack and into the contested area — {@code BTL-BG-020}. */
    PLACE_ORDER_TOKEN,
    /** Step 2: "start of battle" abilities, attacker then defender, one each — {@code BTL-BG-030}. */
    START_OF_BATTLE_ABILITIES,
    /** Step 3: the attacker draws three Combat cards, the defender one (three if Protoss defending) — {@code BTL-BG-040}/{@code 330}. */
    DRAW_COMBAT_CARDS,
    /** Step 4: the attacker pairs every unit in the contested area into skirmishes — {@code BTL-BG-050}, {@code CBT-BG-040}/{@code 050}. */
    ESTABLISH_SKIRMISHES,
    /** Step 5: supporting units are assigned to skirmishes, attacker first — {@code BTL-BG-060}, {@code CBT-BG-080}…{@code 100}. */
    ASSIGN_SUPPORT,
    /** Step 6: face-down Combat cards are placed, attacker's skirmishes fully then the defender's — {@code BTL-BG-070}/{@code 080}/{@code 120}. */
    PLACE_COMBAT_CARDS,
    /** Step 7: skirmishes resolve one at a time, attacker's choice of order — {@code BTL-BG-130}…{@code 200}. */
    RESOLVE_SKIRMISHES,
    /** Step 8: triggered splash-damage casualties are applied — {@code BTL-BG-240}. */
    RESOLVE_SPLASH_DAMAGE,
    /** Step 9: survivors return to the area, the outcome is classified, and retreats resolve — {@code BTL-BG-250}…{@code 320}. */
    RESOLVE_RETREATS
}
