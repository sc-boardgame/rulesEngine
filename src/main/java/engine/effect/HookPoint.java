package engine.effect;

/**
 * Named seams in the flow machine that cards/keywords/modules attach behavior to
 * (docs/architecture.md §8, docs/plans/m9-combat-cards-keywords-plan.md's hook-point catalogue —
 * each name below is evidenced by at least two real card designs). The driver at each seam stays
 * keyword-blind: it fires the hook and lets whatever {@link Ability} data is in scope do the
 * variable work, per {@link HookRegistry}.
 *
 * <p>M9.1 gives every point its name up front (the catalogue is already evidenced off the real
 * card data, not speculative) but wires real dispatch only for {@link #COMPUTE_VALUES}, whose
 * ordered sub-stages are {@link ValuePipeline}. The rest gain real consumers as M9.2–M9.7 author
 * the abilities that need them.
 */
public enum HookPoint {
    /** {@code BTL-BG-030}: start-of-battle abilities, attacker then defender, one per player. */
    START_OF_BATTLE,
    /** Before Step 6: constraints on how an opponent may place his own cards (e.g. Parasite). */
    CARD_PLAY_CONSTRAINTS,
    /** {@code BTL-BG-150}, before all other abilities ({@code KEY-BG-060}): Cancel. */
    ON_CARDS_REVEALED,
    /** Before value computation: strips a unit's ground/flying attack capability (e.g. Lockdown). */
    MODIFY_CAPABILITIES,
    /** Before value computation: alters opposing support values (e.g. Ensnare). */
    MODIFY_SUPPORT,
    /** {@code BTL-BG-160} sub-step (b): the ordered value pipeline itself ({@link ValuePipeline}). */
    COMPUTE_VALUES,
    /**
     * During value computation: a unit or side gains a keyword for the skirmish (e.g. Cloaking,
     * Detector). {@code KEY-BG-080} Assist (M9.6) is classified here too but consumed on a
     * different timeline: it must be known before {@code BattleStep.ESTABLISH_SKIRMISHES} even
     * opens, so {@code engine.query.BattleQuery#hasAssist} reads it directly off a player's own
     * play-area technologies rather than through {@link ValuePipeline}'s per-skirmish gate.
     */
    GRANT_KEYWORD,
    /** {@code BTL-BG-210} timing: resolves at the end of the Destroy Units step (e.g. Scourge, Nuke). */
    END_OF_DESTROY_UNITS,
    /** {@code KEY-BG-150}: splash trigger, on an opposing unit's destruction. */
    ON_UNIT_DESTROYED,
    /** {@code BTL-BG-240}, Step 8: splash resolution and other end-of-battle effects. */
    RESOLVE_END_OF_BATTLE,
    /** {@code BTL-BG-230}: a card returning to its owner's Technology deck instead of the discard pile. */
    ON_CARD_DISCARDED,
    /** Outside any battle: fires after a Mobilize order's Move Units step (e.g. Recall). */
    AFTER_MOBILIZE_MOVE
}
