package engine.effect;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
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
 * <p>M9.1 stands up the shape with zero behavior change: {@link Ability} has only one variant
 * ({@link Ability#Gain}, the only one M9.2 needs first), so the capability-modification and
 * support-modification stages (M9.4: Lockdown/Dark Swarm, Ensnare) and the absolute-override stage
 * (M9.4: Stasis Field) have no ability variant that could ever populate them yet and stay
 * identity functions until those variants exist; only the additive-bonus stage has a real
 * consumer today. {@code CombatValueRules.finalValues} — {@code BTL-BG-160} terms (1) and (4), M8
 * unchanged — supplies the base values the additive stage adds {@code Gain} on top of, per terms
 * (2)/(3). Every {@code BattleDecider} call site passes an empty ability list until {@code
 * CardDef} itself carries abilities (M9.2), so {@link CombatValueRules}'s and {@code
 * BattleDecider}'s existing tests observe exactly M8's output.
 *
 * <p>{@code RuleId.KEY_BG_010}: nothing here is stateful across calls — {@code activeAbilities}
 * is supplied fresh by the caller every time, so no ability can leak past the skirmish it was
 * computed for.
 */
public final class ValuePipeline {

    private ValuePipeline() {
    }

    /**
     * One side's final attack/health for {@code BTL-BG-160} sub-step (b), threading {@code
     * activeAbilities} (every {@link Ability} currently in effect for this side in this skirmish —
     * e.g. from its standard and reinforcement cards, once M9.2 wires {@code CardDef} to carry
     * them) through the four ordered stages.
     */
    public static CombatValueRules.SideValues compute(
            Catalog catalog, CardDef.CombatCard.Standard standard, UnitId frontLine,
            Set<UnitId> ownSupportingUnits, UnitType opposingFrontLineType, PVector<Ability> activeAbilities) {
        Set<UnitId> capableSupport = modifyCapabilities(ownSupportingUnits, activeAbilities);
        Set<UnitId> effectiveSupport = modifySupport(capableSupport, activeAbilities);

        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(catalog, standard, frontLine, effectiveSupport, opposingFrontLineType);
        CombatValueRules.SideValues withBonuses = applyAdditiveBonuses(base, activeAbilities);
        return applyOverrides(withBonuses, activeAbilities);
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
     * their flat bonus on top of the base values.
     */
    private static CombatValueRules.SideValues applyAdditiveBonuses(
            CombatValueRules.SideValues base, PVector<Ability> activeAbilities) {
        int attack = base.finalAttack();
        int health = base.finalHealth();
        for (Ability ability : HookRegistry.at(HookPoint.COMPUTE_VALUES, activeAbilities)) {
            if (ability instanceof Ability.Gain gain) {
                attack += gain.attackBonus();
                health += gain.healthBonus();
            }
        }
        return new CombatValueRules.SideValues(base.majorUsed(), attack, health);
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
