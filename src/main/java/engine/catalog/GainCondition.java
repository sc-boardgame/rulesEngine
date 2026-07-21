package engine.catalog;

import java.io.Serializable;

/**
 * A gate on an {@link Ability.Gain}'s bonus (docs/plans/m9-combat-cards-keywords-plan.md's M9.2):
 * every condition in a {@code Gain}'s list must hold for its bonus to apply — an AND-list, never
 * an OR, since no base-game card prints an "either/or" condition on a single benefit. Kept as its
 * own small sealed hierarchy rather than one variant per condition-combination on {@link
 * Ability.Gain} itself: {@code KEY-BG-070}/{@code KEY-BG-110} both describe the same additive-bonus
 * mechanic gated by different printed conditions, so composing a handful of primitive conditions
 * covers every printed combination (e.g. "if your front-line unit is a Dragoon, gain +1 attack
 * vs. a flying unit" is {@link OwnFrontLineIs} + {@link OpposingFrontLineType} together) without a
 * combinatorial explosion of near-duplicate {@link Ability} variants that all just add a bonus.
 */
public sealed interface GainCondition extends Serializable {

    /**
     * {@code RuleId.KEY_BG_110}: the bonus applies only if the player's own front-line unit is
     * exactly {@code unit} — narrower than the card's printed {@code matchingUnits} (which may
     * name several units for major/minor purposes, {@code BTL-BG-170}/{@code BTL-BG-180}) when the
     * ability text itself names just one of them, e.g. "if your front-line unit is an Ultralisk".
     */
    record OwnFrontLineIs(UnitDefId unit) implements GainCondition {
    }

    /**
     * {@code RuleId.KEY_BG_070} **vs.**: the bonus applies only if the opposing front-line unit's
     * printed type ({@code GVF-BG-010}) matches {@code type}, e.g. "gain +1 attack vs. a flying
     * unit".
     */
    record OpposingFrontLineType(UnitType type) implements GainCondition {
    }

    /** The bonus applies only if the player has at least one supporting unit in this skirmish. */
    record OwnSupportingUnitPresent() implements GainCondition {
    }

    /**
     * The bonus applies only if the player controls a base in the battle's own area — Bunker,
     * Shield Battery, and Sunken Colony's shared "if you have a base in the area of the battle"
     * printed condition.
     */
    record OwnBaseInBattleArea() implements GainCondition {
    }
}
