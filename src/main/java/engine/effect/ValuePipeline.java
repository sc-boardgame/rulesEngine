package engine.effect;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.GainCondition;
import engine.catalog.UnitDefId;
import engine.catalog.UnitType;
import engine.rules.CombatValueRules;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.BTL_BG_160} sub-step (b), as an ordered pipeline rather than a flat sum:
 * capability modification, then support modification, then additive bonuses, then absolute
 * overrides. A flat sum cannot express a card like Stasis Field (*sets* both finals to 0) or
 * Ensnare (*zeroes* opposing support) — this ordering is what lets a later stage's ability
 * override an earlier stage's result rather than merely adding to it. Capability modification
 * (Lockdown/Dark Swarm, {@code RuleId.GVF_BG_020}), support modification (Ensnare, {@code
 * RuleId.GVF_BG_060}), and absolute override (Stasis Field) can all be triggered by the
 * <em>opposing</em> side's own card, so {@code opposingActiveAbilities} carries that side's
 * already-gated active list into {@link #compute}.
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
     * ownBaseInBattleArea} is {@code GainCondition.OwnBaseInBattleArea}'s own context (Bunker/
     * Shield Battery/Sunken Colony); {@code isAttacker} is {@code GainCondition.IsAttacker}'s own
     * (Metabolic Boost). {@code playAreaAbilities} is the side's own owned {@code TechnologyOutcome.
     * PermanentPlayAreaEffect} abilities (Defense Matrix) — merged into the active list ungated by
     * {@code BTL-BG-180}'s icon match, since no card in this skirmish carries them at all. {@code
     * opposingActiveAbilities} is the opposing side's own already-gated active list ({@code
     * engine.reduce.decider.BattleDecider}'s own {@code activeAbilitiesFor} computes it the same
     * way this side's is computed); {@code overrides} is {@link #capabilityOverrides}'
     * skirmish-wide result. {@code opposingFrontLineUnit} is the opposing front line's own printed
     * {@code UnitDefId} — {@code GainCondition.OpposingFrontLineIs}/{@code OpposingFrontLineRace}/
     * {@code OpposingFrontLineIsNot}'s own context (EMP Shockwave), alongside the coarser
     * ground/flying {@code opposingFrontLineType} every other stage already used. {@code
     * opposingFinalHealth} is {@code GainCondition.HasSufficientStrength}'s own context (BW9.6,
     * Metabolic Boost) — the opposing side's own already-fully-resolved final health (Stage 4 never
     * modifies health, so this is genuinely {@code BTL-BG-200}'s final value, not an approximation);
     * the caller must compute the opposing side first when it might be read. See {@link
     * #applyAdditiveBonuses} for exactly where it's consumed. {@code broodWar} ({@code SET-BW-008},
     * BW9.17) is threaded straight through to {@link CombatValueRules#finalValues} — the one place
     * this pipeline resolves a printed stat ({@code supportValue}) that a {@code
     * broodWarUnitOverlays()} entry can actually change (Protoss Archon).
     */
    public static CombatValueRules.SideValues compute(
            Catalog catalog, PMap<UnitId, Unit> units, boolean broodWar, CardDef.CombatCard.Standard standard,
            UnitId frontLine, Set<UnitId> ownSupportingUnits, UnitType opposingFrontLineType,
            UnitDefId opposingFrontLineUnit,
            PVector<Ability> standardAbilities, PVector<Ability> reinforcementAbilities,
            PVector<Ability> playAreaAbilities,
            PVector<Ability> opposingActiveAbilities, CombatValueRules.CapabilityOverrides overrides,
            boolean ownBaseInBattleArea, boolean isAttacker, int opposingFinalHealth) {
        PVector<Ability> activeAbilities = activeAbilities(
                catalog, units, standard, frontLine, standardAbilities, reinforcementAbilities, playAreaAbilities);

        Set<UnitId> capableSupport = modifyCapabilities(ownSupportingUnits, opposingFrontLineType, overrides);
        Set<UnitId> effectiveSupport = modifySupport(capableSupport, opposingActiveAbilities);

        CombatValueRules.SideValues base = CombatValueRules.finalValues(
                catalog, units, broodWar, standard, frontLine, effectiveSupport, opposingFrontLineType);
        CombatValueRules.SideValues withBonuses = applyAdditiveBonuses(
                catalog, units.get(frontLine), base, activeAbilities, frontLine, ownSupportingUnits, opposingFrontLineType,
                opposingFrontLineUnit, ownBaseInBattleArea, isAttacker, opposingFinalHealth, opposingActiveAbilities);
        return applyOverrides(withBonuses, activeAbilities, opposingActiveAbilities, ownSupportingUnits);
    }

    /**
     * {@code RuleId.BTL_BG_180}: the standard card's own abilities apply only if one of its printed
     * icons matches the front-line unit — the same gate {@code BTL-BG-170} uses for major/minor
     * values. Reinforcement abilities carry no further gate here (the caller only ever supplies
     * them once {@code CombatValueRules.reinforcementEligible} already holds). Exposed publicly so
     * {@code engine.reduce.decider.BattleDecider} can look up a side's currently-active abilities
     * for hook points {@link #compute} doesn't itself dispatch (e.g. {@link
     * HookPoint#END_OF_DESTROY_UNITS}, {@link HookPoint#GRANT_KEYWORD}) without duplicating this
     * same gate. {@code playAreaAbilities} is appended ungated — a play-area technology's own
     * ability isn't attached to any card placed in this skirmish, so {@code BTL-BG-180}'s icon
     * match has nothing to check it against; it applies whenever its own {@code GainCondition}s
     * (or lack thereof) say so.
     */
    public static PVector<Ability> activeAbilities(
            Catalog catalog, PMap<UnitId, Unit> units, CardDef.CombatCard.Standard standard, UnitId frontLine,
            PVector<Ability> standardAbilities, PVector<Ability> reinforcementAbilities,
            PVector<Ability> playAreaAbilities) {
        // matches only reads id/type plus (BW10.3) the live instance's own heroFrom — base entry is
        // correct (SET-BW-008); the def half never differs under broodWarUnitOverlays().
        boolean majorUsed = standard.matchingUnits().matches(catalog.units().get(frontLine.type()), units.get(frontLine));
        PVector<Ability> gated = majorUsed ? standardAbilities.plusAll(reinforcementAbilities) : reinforcementAbilities;
        return gated.plusAll(playAreaAbilities);
    }

    /**
     * {@code RuleId.GVF_BG_020} (Lockdown/Dark Swarm): every skirmish-wide capability
     * override in effect, derived once from both sides' front-line/supporting units and active
     * ability lists — shared verbatim by this class's own Stage 1 (below) and {@code
     * engine.reduce.decider.BattleDecider}'s own front-line targeting ({@code
     * CombatValueRules.targetOutcome}), so a unit's stripped capability is honored identically
     * whether it's contributing support or standing as a front-line target. {@code
     * Ability.StripsOpposingCapability} (Lockdown) strips only the side <em>opposing</em> its own
     * player; {@code Ability.StripsGroundCapabilityExcept} (Dark Swarm) strips every unit on
     * either side not in its own exempt list, regardless of who played it.
     */
    public static CombatValueRules.CapabilityOverrides capabilityOverrides(
            Catalog catalog,
            UnitId attackerFrontLine, Set<UnitId> attackerSupport, PVector<Ability> attackerActiveAbilities,
            UnitId defenderFrontLine, Set<UnitId> defenderSupport, PVector<Ability> defenderActiveAbilities) {
        Set<UnitId> attackerUnits = new HashSet<>(attackerSupport);
        attackerUnits.add(attackerFrontLine);
        Set<UnitId> defenderUnits = new HashSet<>(defenderSupport);
        defenderUnits.add(defenderFrontLine);

        Set<UnitId> groundStripped = new HashSet<>();
        Set<UnitId> airStripped = new HashSet<>();

        stripOpposingCapability(catalog, attackerActiveAbilities, defenderUnits, groundStripped, airStripped);
        stripOpposingCapability(catalog, defenderActiveAbilities, attackerUnits, groundStripped, airStripped);

        stripGroundExcept(catalog, attackerActiveAbilities, attackerUnits, groundStripped);
        stripGroundExcept(catalog, attackerActiveAbilities, defenderUnits, groundStripped);
        stripGroundExcept(catalog, defenderActiveAbilities, attackerUnits, groundStripped);
        stripGroundExcept(catalog, defenderActiveAbilities, defenderUnits, groundStripped);

        return new CombatValueRules.CapabilityOverrides(HashTreePSet.from(groundStripped), HashTreePSet.from(airStripped));
    }

    /** {@code Ability.StripsOpposingCapability} (Lockdown): {@code sourceAbilities}' own side strips its printed capabilities from every matching unit in {@code targetUnits}. */
    private static void stripOpposingCapability(
            Catalog catalog, PVector<Ability> sourceAbilities, Set<UnitId> targetUnits,
            Set<UnitId> groundStripped, Set<UnitId> airStripped) {
        for (Ability ability : HookRegistry.at(HookPoint.MODIFY_CAPABILITIES, sourceAbilities)) {
            if (ability instanceof Ability.StripsOpposingCapability strip) {
                // matches only reads id/type — base entry is correct (SET-BW-008). No printed
                // StripsOpposingCapability carries a UnitIconSet.Hero target (BW10.3), so the live
                // instance is never consulted here — null is safe.
                for (UnitId unit : targetUnits) {
                    if (strip.targets().matches(catalog.units().get(unit.type()), null)) {
                        if (strip.ground()) {
                            groundStripped.add(unit);
                        }
                        if (strip.air()) {
                            airStripped.add(unit);
                        }
                    }
                }
            }
        }
    }

    /** {@code Ability.StripsGroundCapabilityExcept} (Dark Swarm): strips ground capability from every unit in {@code targetUnits} not in the ability's own exempt list. */
    private static void stripGroundExcept(
            Catalog catalog, PVector<Ability> sourceAbilities, Set<UnitId> targetUnits, Set<UnitId> groundStripped) {
        for (Ability ability : HookRegistry.at(HookPoint.MODIFY_CAPABILITIES, sourceAbilities)) {
            if (ability instanceof Ability.StripsGroundCapabilityExcept strip) {
                // matches only reads id/type — base entry is correct (SET-BW-008). No printed
                // StripsGroundCapabilityExcept carries a UnitIconSet.Hero exemption (BW10.3), so the
                // live instance is never consulted here — null is safe.
                for (UnitId unit : targetUnits) {
                    if (!strip.exempt().matches(catalog.units().get(unit.type()), null)) {
                        groundStripped.add(unit);
                    }
                }
            }
        }
    }

    /**
     * Stage 1 ({@code RuleId.GVF_BG_020}/{@code RuleId.GVF_BG_060}): a supporting unit whose
     * relevant capability (targeting {@code opposingFrontLineType}) is stripped by {@code overrides}
     * contributes nothing — removed from the set outright, so {@code CombatValueRules.finalValues}
     * simply never sums it, the same "contributes 0" result a unit lacking the printed capability
     * already gets there.
     */
    private static Set<UnitId> modifyCapabilities(
            Set<UnitId> ownSupportingUnits, UnitType opposingFrontLineType, CombatValueRules.CapabilityOverrides overrides) {
        Set<UnitId> result = new HashSet<>();
        for (UnitId unit : ownSupportingUnits) {
            boolean stripped = opposingFrontLineType == UnitType.GROUND
                    ? overrides.groundStripped().contains(unit) : overrides.airStripped().contains(unit);
            if (!stripped) {
                result.add(unit);
            }
        }
        return result;
    }

    /**
     * Stage 2 ({@code RuleId.GVF_BG_060}, Ensnare): if the <em>opposing</em> side has an
     * active {@code Ability.NullifiesOpposingSupport}, this side's own supporting units contribute
     * nothing at all, regardless of capability — the whole set is cleared rather than filtered.
     */
    private static Set<UnitId> modifySupport(Set<UnitId> ownSupportingUnits, PVector<Ability> opposingActiveAbilities) {
        for (Ability ability : HookRegistry.at(HookPoint.MODIFY_SUPPORT, opposingActiveAbilities)) {
            if (ability instanceof Ability.NullifiesOpposingSupport) {
                return Set.of();
            }
        }
        return ownSupportingUnits;
    }

    /**
     * Stage 3, {@code BTL-BG-160} terms (2)/(3): {@code RuleId.KEY_BG_110} Gain abilities add
     * their flat bonus on top of the base values, gated by every one of their own {@link
     * GainCondition}s ({@code RuleId.KEY_BG_070} **vs.** among them). {@code Ability.
     * GrantsBattleWideBonus} (Flawless Defense/Attack Plan) is unconditional — a whole-battle
     * grant carries no {@link GainCondition} list of its own, unlike a per-card {@link Gain}.
     *
     * <p>{@code GainCondition.HasSufficientStrength} (BW9.6, Metabolic Boost) reads {@code attack} as
     * "the ability owner's own final attack", so every {@code Gain} behind it is added last, once
     * all other bonuses are in. It is still read <em>before</em> {@link #applyOverrides}' Stage 4
     * (Stasis Field can zero the true final attack afterward).
     *
     * <p>{@code RuleId.MOD_BG_050} (Air Support — Anti-aircraft Defenses): {@code
     * Ability.GrantsAntiAircraftDefensesIfOwnBaseInArea} contributes the same {@code (+1, 0)} a
     * {@link Gain} would, gated directly on {@code ownBaseInBattleArea}/{@code
     * opposingFrontLineType} rather than a {@link GainCondition} list (it isn't a {@link Gain} —
     * the same "dedicated variant, condition baked into its own identity" treatment {@code
     * GrantsDetectorIfOwnBaseInArea} already gets) — unless {@code opposingActiveAbilities} (BW9.8,
     * Disruptive Web) carries {@code Ability.SuppressesOpposingAntiAircraftDefenses}, read here
     * ("the module-bonus site") rather than as a {@link CombatValueRules.CapabilityOverrides}
     * override, since it suppresses a specific granted ability rather than a unit's own printed
     * capability.
     */
    private static CombatValueRules.SideValues applyAdditiveBonuses(
            Catalog catalog, Unit frontLineInstance, CombatValueRules.SideValues base, PVector<Ability> activeAbilities,
            UnitId frontLine, Set<UnitId> ownSupportingUnits, UnitType opposingFrontLineType,
            UnitDefId opposingFrontLineUnit, boolean ownBaseInBattleArea, boolean isAttacker, int opposingFinalHealth,
            PVector<Ability> opposingActiveAbilities) {
        int attack = base.finalAttack();
        int health = base.finalHealth();
        boolean antiAircraftDefensesSuppressed = hasSuppressesOpposingAntiAircraftDefenses(opposingActiveAbilities);
        List<Ability> bonuses = new ArrayList<>(HookRegistry.at(HookPoint.COMPUTE_VALUES, activeAbilities));
        bonuses.sort(Comparator.comparing(ValuePipeline::dependsOnOwnFinalAttack)); // stable, false first
        for (Ability ability : bonuses) {
            if (ability instanceof Ability.Gain gain
                    && conditionsHold(catalog, gain.conditions(), frontLineInstance, frontLine, ownSupportingUnits,
                            opposingFrontLineType, opposingFrontLineUnit, ownBaseInBattleArea, isAttacker, attack,
                            opposingFinalHealth, Integer.MIN_VALUE)) {
                attack += gain.attackBonus();
                health += gain.healthBonus();
            } else if (ability instanceof Ability.GrantsBattleWideBonus bonus) {
                attack += bonus.attackBonus();
                health += bonus.healthBonus();
            } else if (ability instanceof Ability.GrantsAntiAircraftDefensesIfOwnBaseInArea
                    && !antiAircraftDefensesSuppressed && ownBaseInBattleArea
                    && opposingFrontLineType == UnitType.FLYING) {
                attack += 1;
            }
        }
        return new CombatValueRules.SideValues(base.majorUsed(), attack, health);
    }

    private static boolean dependsOnOwnFinalAttack(Ability ability) {
        return ability instanceof Ability.Gain gain
                && gain.conditions().stream().anyMatch(GainCondition.HasSufficientStrength.class::isInstance);
    }

    private static boolean hasSuppressesOpposingAntiAircraftDefenses(PVector<Ability> abilities) {
        for (Ability ability : HookRegistry.at(HookPoint.COMPUTE_VALUES, abilities)) {
            if (ability instanceof Ability.SuppressesOpposingAntiAircraftDefenses) {
                return true;
            }
        }
        return false;
    }

    /**
     * Every one of {@code conditions} must hold — an AND-list, per {@link GainCondition}'s own
     * Javadoc. Public so {@code engine.reduce.decider.BattleDecider} can gate {@code
     * Ability.Splash}'s own {@code conditions} through the identical evaluator {@link Ability.Gain}
     * already uses, rather than duplicating the switch. {@code ownFinalAttack}/{@code
     * opposingFinalHealth} are {@link GainCondition.HasSufficientStrength}'s own context (BW9.6);
     * no printed {@code Splash}/{@code GrantsCollateralDamage} carries that condition today, so
     * those two callers pass values that make it provably evaluate {@code false} rather than
     * recomputing a real answer nothing currently reads. {@code ownFinalHealth}/{@code
     * opposingFinalHealth} are {@link GainCondition.ExceedsOpposingHealthBy}'s own context (BW11,
     * Heroic Strategy): only {@code GrantsCollateralDamage}'s end-of-Destroy-Units check feeds
     * real revealed values; every value-computation-time caller passes {@code
     * Integer.MIN_VALUE} for {@code ownFinalHealth}, so the condition provably evaluates {@code
     * false} there (a {@code Gain} gated on a health lead would be circular anyway). {@code frontLineInstance} (BW10.4, D4) is
     * the live {@link Unit} backing {@code frontLine}'s own id — {@code null} where no live unit is
     * in scope, safe since only {@link GainCondition.OwnFrontLineIs}'s own {@code UnitIconSet.Hero}
     * case ever reads it.
     */
    public static boolean conditionsHold(
            Catalog catalog, PVector<GainCondition> conditions, Unit frontLineInstance, UnitId frontLine,
            Set<UnitId> ownSupportingUnits, UnitType opposingFrontLineType, UnitDefId opposingFrontLineUnit,
            boolean ownBaseInBattleArea, boolean isAttacker, int ownFinalAttack, int opposingFinalHealth,
            int ownFinalHealth) {
        for (GainCondition condition : conditions) {
            // matches/race only read id/type/race, none of which differ under
            // broodWarUnitOverlays() (SET-BW-008) — base entries are correct throughout this switch.
            boolean holds = switch (condition) {
                case GainCondition.OwnFrontLineIs c ->
                        c.units().matches(catalog.units().get(frontLine.type()), frontLineInstance);
                case GainCondition.OpposingFrontLineType c -> c.type() == opposingFrontLineType;
                case GainCondition.OwnSupportingUnitPresent c -> !ownSupportingUnits.isEmpty();
                case GainCondition.OwnBaseInBattleArea c -> ownBaseInBattleArea;
                case GainCondition.OwnSupportingUnitIs c ->
                        ownSupportingUnits.stream().anyMatch(unit -> unit.type().equals(c.unit()));
                case GainCondition.IsAttacker c -> isAttacker;
                case GainCondition.OpposingFrontLineIs c -> opposingFrontLineUnit.equals(c.unit());
                case GainCondition.OpposingFrontLineRace c ->
                        catalog.units().get(opposingFrontLineUnit).race() == c.race();
                case GainCondition.OpposingFrontLineIsNot c -> !opposingFrontLineUnit.equals(c.unit());
                case GainCondition.HasSufficientStrength c -> ownFinalAttack >= opposingFinalHealth;
                case GainCondition.OwnFrontLineIsAnyHero c ->
                        frontLineInstance != null && frontLineInstance.heroFrom().isPresent();
                // long arithmetic: the "no real value" sentinels sit at the int extremes.
                case GainCondition.ExceedsOpposingHealthBy c ->
                        (long) ownFinalHealth - opposingFinalHealth >= c.margin();
                case GainCondition.AnyOf c -> c.anyOf().stream().anyMatch(alternative -> conditionsHold(
                        catalog, TreePVector.singleton(alternative), frontLineInstance, frontLine,
                        ownSupportingUnits, opposingFrontLineType, opposingFrontLineUnit, ownBaseInBattleArea,
                        isAttacker, ownFinalAttack, opposingFinalHealth, ownFinalHealth));
            };
            if (!holds) {
                return false;
            }
        }
        return true;
    }

    /**
     * Stage 4 (Stasis Field, Optic Flare): if either side's own active abilities carry {@code
     * Ability.SetsBothAttackToZero}, this side's final attack becomes 0 — symmetric by the card's
     * own printed text ("both you and your opponent"), so both {@code activeAbilities} and {@code
     * opposingActiveAbilities} are checked identically. {@code Ability.
     * SetsOpposingAttackToZeroIfUnsupported} (BW9.7, Optic Flare) is one-sided instead: only the
     * <em>opposing</em> side's own active list can zero this side's attack, and only when this
     * side ({@code ownSupportingUnits}, the same structural-presence reading {@code
     * GainCondition.OwnSupportingUnitPresent} already uses) has no supporting unit in the skirmish.
     */
    private static CombatValueRules.SideValues applyOverrides(
            CombatValueRules.SideValues values, PVector<Ability> activeAbilities, PVector<Ability> opposingActiveAbilities,
            Set<UnitId> ownSupportingUnits) {
        boolean zeroed = hasSetsBothAttackToZero(activeAbilities) || hasSetsBothAttackToZero(opposingActiveAbilities)
                || (ownSupportingUnits.isEmpty() && hasSetsOpposingAttackToZeroIfUnsupported(opposingActiveAbilities));
        if (!zeroed) {
            return values;
        }
        return new CombatValueRules.SideValues(values.majorUsed(), 0, values.finalHealth());
    }

    private static boolean hasSetsBothAttackToZero(PVector<Ability> abilities) {
        for (Ability ability : HookRegistry.at(HookPoint.COMPUTE_VALUES, abilities)) {
            if (ability instanceof Ability.SetsBothAttackToZero) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasSetsOpposingAttackToZeroIfUnsupported(PVector<Ability> abilities) {
        for (Ability ability : HookRegistry.at(HookPoint.COMPUTE_VALUES, abilities)) {
            if (ability instanceof Ability.SetsOpposingAttackToZeroIfUnsupported) {
                return true;
            }
        }
        return false;
    }
}
