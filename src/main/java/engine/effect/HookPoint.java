package engine.effect;

/**
 * Named seams in the flow machine that cards/keywords/modules attach behavior to. The driver at
 * each seam stays keyword-blind: it fires the hook and lets whatever {@link Ability} data is in
 * scope do the variable work, per {@link HookRegistry}.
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
     * Detector).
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
    AFTER_MOBILIZE_MOVE,
    /**
     * Outside any battle: {@code RuleId.REGR_BG_180}'s Combat-card hand-limit discard (e.g. F12's
     * Gamete Meiosis/Improved Reactors/Khaydarin Core) — read directly by {@code
     * engine.query.EventCardTurnQuery#combatCardHandLimit}, not dispatched through {@link
     * HookRegistry#at}, the same "classified for exhaustiveness, queried directly" treatment {@code
     * ON_CARD_DISCARDED}'s own Recharge grant already gets.
     */
    MODIFIES_COMBAT_CARD_HAND_LIMIT,
    /**
     * Outside any battle: {@code RuleId.MOB_BG_090}'s attacker unit-limit allowance (BW9.13's
     * Pneumatic Carapace) — read directly by {@code
     * engine.query.ConstructionQuery#attackerUnitLimitBonus}, not dispatched through {@link
     * HookRegistry#at}, the same "classified for exhaustiveness, queried directly" treatment {@link
     * #MODIFIES_COMBAT_CARD_HAND_LIMIT} already gets.
     */
    MODIFIES_ATTACKER_UNIT_LIMIT,
    /**
     * Outside any battle: {@code RuleId.EXEC_BG_030}'s Decision-D12 order-reveal reaction window
     * (BW9.14's Maelstrom) — read directly by {@code
     * engine.reduce.decider.ExecutionDecider#orderRevealReactionRoster} and {@code
     * engine.reduce.decider.MobilizeDecider}'s own destination gate, not dispatched through {@link
     * HookRegistry#at}, the same "classified for exhaustiveness, queried directly" treatment {@link
     * #MODIFIES_ATTACKER_UNIT_LIMIT} already gets.
     */
    ORDER_REVEAL_REACTION,
    /**
     * {@code RuleId.INST_BW_050}'s Step-9 close-out optional base→installation swap (BW9.15's
     * Infest Command Center) — read directly by {@code
     * engine.reduce.decider.BattleOutcomeDecider#maybeOfferInstallationSwap}, not dispatched
     * through {@link HookRegistry#at}, the same "classified for exhaustiveness, queried directly"
     * treatment {@link #ORDER_REVEAL_REACTION} already gets.
     */
    INSTALLATION_SWAP_OFFER,
    /**
     * {@code HERO-BW-030} (BW10.3): a hero's own extension to {@code BTL-BG-180}'s Combat-card icon
     * match (Fenix's own {@code Ability.ExtendsCombatCardMatching}) or its major/minor value
     * selector (Kerrigan's own {@code Ability.UsesMajorCombatCardValues}) — read directly at {@code
     * engine.rules.CombatValueRules}/{@code engine.effect.ValuePipeline}'s own {@code
     * matchingUnits()} sites once BW10.4/BW10.6 wires each in, not dispatched through {@link
     * HookRegistry#at}: both abilities must be consulted <em>before</em> a side's active-ability list
     * even exists (matching decides what becomes active), the same "classified for exhaustiveness,
     * queried directly" treatment {@link #ORDER_REVEAL_REACTION} already gets.
     */
    MODIFIES_COMBAT_CARD_MATCHING,
    /**
     * {@code HERO-BW-030} (BW10.5): a hero's own on-destruction retaliation (Gantrithor's {@code
     * Ability.OnDestructionDestroyEnemyOnPlanet}) — read directly by {@code
     * engine.query.HeroRetaliationQuery}, not dispatched through {@link HookRegistry#at}, the same
     * "classified for exhaustiveness, queried directly" treatment {@link
     * #MODIFIES_COMBAT_CARD_MATCHING} already gets: the trigger fires wherever a unit dies, in and
     * out of battle alike, so there is no active-ability-list context to dispatch through in the
     * first place.
     */
    HERO_ON_DESTRUCTION
}
