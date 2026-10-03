package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;

/**
 * A gate on an {@link Ability.Gain}'s bonus: every condition in a {@code Gain}'s list must hold
 * for its bonus to apply — an AND-list. The one OR node,
 * {@link AnyOf}, exists only for Brood War's Heroic Strategy, the one printed "either/or" condition on
 * a single benefit. Kept as its
 * own small sealed hierarchy rather than one variant per condition-combination on {@link
 * Ability.Gain} itself: {@code KEY-BG-070}/{@code KEY-BG-110} both describe the same additive-bonus
 * mechanic gated by different printed conditions, so composing a handful of primitive conditions
 * covers every printed combination (e.g. "if your front-line unit is a Dragoon, gain +1 attack
 * vs. a flying unit" is {@link OwnFrontLineIs} + {@link OpposingFrontLineType} together) without a
 * combinatorial explosion of near-duplicate {@link Ability} variants that all just add a bonus.
 */
public sealed interface GainCondition extends Serializable {

    /**
     * {@code RuleId.KEY_BG_110}: the bonus applies only if the player's own front-line unit is one
     * of {@code units} — narrower than the card's printed {@code matchingUnits} (which may name
     * several units for major/minor purposes, {@code BTL-BG-170}/{@code BTL-BG-180}) when the
     * ability text itself names only some of them, e.g. "if your front-line unit is an Ultralisk".
     * A {@link UnitIconSet} rather than a bare {@link UnitDefId} (BW9.5) since some printed
     * conditions name several eligible front-line units at once, e.g. Brood War's <em>Heal</em>:
     * "if your Medic is supporting a front-line Marine, Firebat, or Ghost".
     */
    record OwnFrontLineIs(UnitIconSet units) implements GainCondition {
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

    /**
     * {@code KEY-BG-130} (Defense Matrix): the bonus applies only if the player has a
     * supporting unit of exactly {@code unit} present in this skirmish — narrower than {@link
     * OwnSupportingUnitPresent}'s "any supporting unit at all", the same specific-type narrowing
     * {@link OwnFrontLineIs} gives {@link OwnSupportingUnitPresent}'s front-line counterpart.
     */
    record OwnSupportingUnitIs(UnitDefId unit) implements GainCondition {
    }

    /**
     * {@code KEY-BG-130} (Metabolic Boost): the bonus applies only while the player is the
     * battle's attacker ({@code CBT-BG-010}) — no base-game card conditions a {@code Gain} on
     * being the <em>defender</em> instead, so this is the one role-based gate the printed data
     * actually needs, rather than a two-value {@code engine.state.BattleSide} field.
     */
    record IsAttacker() implements GainCondition {
    }

    /**
     * {@code RuleId.KEY_BG_070} **vs.**: the bonus applies only if the opposing front-line unit is
     * exactly {@code unit} — the opposing-side counterpart of {@link OwnFrontLineIs}, e.g. "gain
     * +3 attack vs. an Archon unit" (EMP Shockwave).
     */
    record OpposingFrontLineIs(UnitDefId unit) implements GainCondition {
    }

    /**
     * {@code RuleId.KEY_BG_070} **vs.**: the bonus applies only if the opposing front-line unit's
     * printed race ({@link UnitDef#race()}) matches {@code race} — e.g. "gain +1 attack vs. any
     * other Protoss unit" (EMP Shockwave), narrower than {@link OpposingFrontLineType}'s
     * ground/flying match.
     */
    record OpposingFrontLineRace(Race race) implements GainCondition {
    }

    /**
     * {@code RuleId.KEY_BG_070} **vs.**: the bonus applies only if the opposing front-line unit is
     * <em>not</em> exactly {@code unit} — the one exclusion gate in this otherwise purely additive
     * AND-list vocabulary, needed only to express EMP Shockwave's own "+3 attack vs. an Archon unit
     * or +1 attack vs. any <em>other</em> Protoss unit": paired with {@link OpposingFrontLineRace}
     * so the +1 bonus doesn't also fire (wrongly stacking to +4) when the opponent is specifically
     * the Archon the +3 {@code Gain} already covers. No other base-game card needs this.
     */
    record OpposingFrontLineIsNot(UnitDefId unit) implements GainCondition {
    }

    /**
     * {@code RuleId.BTL_BG_200} (BW9.6, Metabolic Boost, both printings): the bonus applies only
     * if the ability owner's own final attack value is at least the opposing side's final health
     * value — {@code BTL-BG-200}'s own sufficiency test, reused rather than re-derived, replacing
     * M9's mis-transcription of this same card as a plain {@link OpposingFrontLineType}. Unlike
     * every other condition here, this one reads a live numeric fact computed earlier in the same
     * combat resolution rather than a printed/derived catalog fact — see {@code
     * engine.effect.ValuePipeline#conditionsHold}'s own Javadoc for exactly which values it reads
     * and why.
     */
    record HasSufficientStrength() implements GainCondition {
    }

    /**
     * (BW11, Heroic Strategy) {@code HERO-BW-030}: the condition holds only if the player's own
     * front-line unit is a hero — any hero, unlike {@link OwnFrontLineIs}'s {@code
     * UnitIconSet.Hero} case, which names one specific granting Leadership card. Reads the live
     * front-line {@code engine.state.Unit}'s own {@code heroFrom} — the same fact {@code
     * engine.query.UnitQuery#isHero} reads.
     */
    record OwnFrontLineIsAnyHero() implements GainCondition {
    }

    /**
     * (BW11, Heroic Strategy) the condition holds only if the player's own front-line final health
     * value exceeds the opposing front line's final health value by at least {@code margin} — "you
     * exceed your opponent's health by 3 or more". Like {@link HasSufficientStrength} this reads
     * live numeric facts frozen at {@code BTL-BG-180}'s reveal ({@code Event.SkirmishCardsRevealed}),
     * not printed catalog facts — see {@code engine.effect.ValuePipeline#conditionsHold}.
     */
    record ExceedsOpposingHealthBy(int margin) implements GainCondition {
    }

    /**
     * (BW11, Heroic Strategy) holds if <em>any</em> of {@code anyOf} holds — the one OR node in
     * this otherwise AND-only vocabulary, needed because Heroic Strategy prints a single benefit
     * behind an "either/or" condition ("where you exceed your opponent's health by 3 or more,
     * <em>or</em> you have a front-line hero unit"). Granting Collateral Damage twice instead
     * would double-trigger {@code KEY-BW-240}, so the disjunction must live inside one grant.
     */
    record AnyOf(PVector<GainCondition> anyOf) implements GainCondition {
    }
}
