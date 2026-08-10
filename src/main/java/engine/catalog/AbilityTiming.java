package engine.catalog;

/**
 * {@link Ability.ForcesOpponentToDestroyMatchingUnit}'s own printed timing (D4,
 * docs/plans/bw9-combat-technology-cards-plan.md BW9.9) — the subset of {@code
 * engine.effect.HookPoint} its printed cards need, expressed as catalog-owned data rather than a
 * direct {@code HookPoint} field: {@code catalog} depends on nothing (docs/architecture.md §9), so
 * a card's own printed data can't reference a type from {@code engine.effect}. {@code
 * engine.effect.HookRegistry#pointOf} translates this to the real {@link engine.effect.HookPoint}
 * the flow machine dispatches on.
 */
public enum AbilityTiming {
    /** Charon Boosters, Leg Enhancements — Step 2. */
    START_OF_BATTLE,
    /** Feedback — Step 7, before {@code BTL-BG-150}'s reveal ({@code RuleId.BTL_BG_150}). */
    ON_CARDS_REVEALED,
    /**
     * BW8.6's own original classification — {@code BTL-BG-210}. Reserved for BW10's Zeratul at the
     * time this constant was introduced, but his own printed text turned out to read "At the start
     * of a battle:" (docs/plans/bw10-heroes-stage-two-leadership-plan.md §2.3), so he is {@link
     * #START_OF_BATTLE} instead (BW10.4) — kept as a coherent classification with no current
     * consumer rather than removed for one wrong guess.
     */
    END_OF_DESTROY_UNITS
}
