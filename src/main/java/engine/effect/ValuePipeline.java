package engine.effect;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.GainCondition;
import engine.catalog.UnitType;
import engine.rules.CombatValueRules;
import engine.state.UnitId;
import java.util.Set;
import org.pcollections.PVector;

/**
 * {@code RuleId.BTL_BG_160} sub-step (b), as an ordered pipeline rather than a flat sum
 * (docs/plans/m9-combat-cards-keywords-plan.md's Decision 6): capability modification, then
 * support modification, then additive bonuses, then absolute overrides. A flat sum cannot express
 * a card like Stasis Field (*sets* both finals to 0) or Ensnare (*zeroes* opposing support) — this
 * ordering is what lets a later stage's ability override an earlier stage's result rather than
 * merely adding to it.
 *
 * <p>M9.2 gives the additive-bonus stage its real content: {@code standardAbilities} contributes
 * {@code BTL-BG-160} term (2) only if {@code RuleId.BTL_BG_180}'s icon match holds ({@code
 * majorUsed}, computed early — before {@link #modifyCapabilities}/{@link #modifySupport} run, since
 * neither stage has a real consumer yet and {@code majorUsed} needs no support data); {@code
 * reinforcementAbilities} contributes term (3) unconditionally — the caller ({@code
 * BattleDecider}) only ever supplies a reinforcement's abilities once {@code
 * CombatValueRules.reinforcementEligible} already holds, so no further gate belongs here. The
 * capability-modification and support-modification stages (M9.4: Lockdown/Dark Swarm, Ensnare) and
 * the absolute-override stage (M9.4: Stasis Field) still have no {@link Ability} variant that could
 * populate them and stay identity functions.
 *
 * <p>{@code RuleId.KEY_BG_010}: nothing here is stateful across calls — every ability list is
 * supplied fresh by the caller every time, so no ability can leak past the skirmish it was
 * computed for.
 */
public final class ValuePipeline {

    private ValuePipeline() {
    }

    /**
     * One side's final attack/health for {@code BTL-BG-160} sub-step (b). {@code
     * ownBaseInBattleArea} is {@code GainCondition.OwnBaseInBattleArea}'s one piece of context
     * {@link CombatValueRules} has no reason to know about (Bunker/Shield Battery/Sunken Colony).
     */
    public static CombatValueRules.SideValues compute(
            Catalog catalog, CardDef.CombatCard.Standard standard, UnitId frontLine,
            Set<UnitId> ownSupportingUnits, UnitType opposingFrontLineType,
            PVector<Ability> standardAbilities, PVector<Ability> reinforcementAbilities,
            boolean ownBaseInBattleArea) {
        PVector<Ability> activeAbilities = activeAbilities(standard, frontLine, standardAbilities, reinforcementAbilities);

        Set<UnitId> capableSupport = modifyCapabilities(ownSupportingUnits, activeAbilities);
        Set<UnitId> effectiveSupport = modifySupport(capableSupport, activeAbilities);

        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(catalog, standard, frontLine, effectiveSupport, opposingFrontLineType);
        CombatValueRules.SideValues withBonuses = applyAdditiveBonuses(
                base, activeAbilities, frontLine, ownSupportingUnits, opposingFrontLineType, ownBaseInBattleArea);
        return applyOverrides(withBonuses, activeAbilities);
    }

    /**
     * {@code RuleId.BTL_BG_180}: the standard card's own abilities apply only if one of its printed
     * icons matches the front-line unit — the same gate {@code BTL-BG-170} uses for major/minor
     * values. Reinforcement abilities carry no further gate here (the caller only ever supplies
     * them once {@code CombatValueRules.reinforcementEligible} already holds). Exposed publicly
     * (M9.3) so {@code engine.reduce.decider.BattleDecider} can look up a side's currently-active
     * abilities for hook points {@link #compute} doesn't itself dispatch (e.g. {@link
     * HookPoint#END_OF_DESTROY_UNITS}) without duplicating this same gate.
     */
    public static PVector<Ability> activeAbilities(
            CardDef.CombatCard.Standard standard, UnitId frontLine, PVector<Ability> standardAbilities,
            PVector<Ability> reinforcementAbilities) {
        boolean majorUsed = standard.matchingUnits().matches(frontLine.type());
        return majorUsed ? standardAbilities.plusAll(reinforcementAbilities) : reinforcementAbilities;
    }

    /**
     * Stage 1 (M9.4: Lockdown, Dark Swarm strip a unit's ground/air attack capability mid-
     * skirmish). No {@link Ability} variant targets this stage yet, so it is the identity
     * function.
     */
    private static Set<UnitId> modifyCapabilities(Set<UnitId> ownSupportingUnits, PVector<Ability> activeAbilities) {
        return ownSupportingUnits;
    }

    /**
     * Stage 2 (M9.4: Ensnare zeroes opposing support values). No {@link Ability} variant targets
     * this stage yet, so it is the identity function.
     */
    private static Set<UnitId> modifySupport(Set<UnitId> ownSupportingUnits, PVector<Ability> activeAbilities) {
        return ownSupportingUnits;
    }

    /**
     * Stage 3, {@code BTL-BG-160} terms (2)/(3): {@code RuleId.KEY_BG_110} Gain abilities add
     * their flat bonus on top of the base values, gated by every one of their own {@link
     * GainCondition}s ({@code RuleId.KEY_BG_070} **vs.** among them).
     */
    private static CombatValueRules.SideValues applyAdditiveBonuses(
            CombatValueRules.SideValues base, PVector<Ability> activeAbilities, UnitId frontLine,
            Set<UnitId> ownSupportingUnits, UnitType opposingFrontLineType, boolean ownBaseInBattleArea) {
        int attack = base.finalAttack();
        int health = base.finalHealth();
        for (Ability ability : HookRegistry.at(HookPoint.COMPUTE_VALUES, activeAbilities)) {
            if (ability instanceof Ability.Gain gain
                    && conditionsHold(gain.conditions(), frontLine, ownSupportingUnits, opposingFrontLineType, ownBaseInBattleArea)) {
                attack += gain.attackBonus();
                health += gain.healthBonus();
            }
        }
        return new CombatValueRules.SideValues(base.majorUsed(), attack, health);
    }

    /** Every one of {@code conditions} must hold — an AND-list, per {@link GainCondition}'s own Javadoc. */
    private static boolean conditionsHold(
            PVector<GainCondition> conditions, UnitId frontLine, Set<UnitId> ownSupportingUnits,
            UnitType opposingFrontLineType, boolean ownBaseInBattleArea) {
        for (GainCondition condition : conditions) {
            boolean holds = switch (condition) {
                case GainCondition.OwnFrontLineIs c -> frontLine.type().equals(c.unit());
                case GainCondition.OpposingFrontLineType c -> c.type() == opposingFrontLineType;
                case GainCondition.OwnSupportingUnitPresent c -> !ownSupportingUnits.isEmpty();
                case GainCondition.OwnBaseInBattleArea c -> ownBaseInBattleArea;
            };
            if (!holds) {
                return false;
            }
        }
        return true;
    }

    /**
     * Stage 4 (M9.4: Stasis Field sets both sides' final attack to 0). No {@link Ability} variant
     * targets this stage yet, so it is the identity function.
     */
    private static CombatValueRules.SideValues applyOverrides(
            CombatValueRules.SideValues values, PVector<Ability> activeAbilities) {
        return values;
    }
}
