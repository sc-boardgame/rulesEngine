package engine.rules;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.UnitDef;
import engine.catalog.UnitDefId;
import engine.catalog.UnitIconSet;
import engine.catalog.UnitType;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.Collections;
import java.util.Set;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code RuleId.BTL_BG_180}, {@code
 * RuleId.BTL_BG_090}/{@code RuleId.BTL_BG_100}/{@code RuleId.BTL_BG_110}, and {@code
 * RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050}/{@code
 * RuleId.GVF_BG_060}: the pure arithmetic and targeting predicates a skirmish's resolution needs.
 */
public final class CombatValueRules {

    private CombatValueRules() {
    }

    /**
     * {@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code RuleId.BTL_BG_180}: one side's
     * final attack/health for sub-step (b). {@code majorUsed} answers both {@code
     * RuleId.BTL_BG_170}'s major/minor selector and {@code RuleId.BTL_BG_180}'s "the standard
     * card's own special ability applies only if..." gate — the same icon-match test decides both.
     */
    public record SideValues(boolean majorUsed, int finalAttack, int finalHealth) {
    }

    /**
     * {@code RuleId.GVF_BG_020} (Lockdown/Dark Swarm): which units currently have their printed
     * ground/air combat capability stripped for the rest of the skirmish — computed once per
     * skirmish resolution from both sides' active abilities, and threaded through {@link
     * #targetOutcome}. {@link #NONE} is the identity value when no capabilities are stripped.
     */
    public record CapabilityOverrides(PSet<UnitId> groundStripped, PSet<UnitId> airStripped) {
        public static final CapabilityOverrides NONE = new CapabilityOverrides(HashTreePSet.empty(), HashTreePSet.empty());
    }

    /** {@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050}: what a side with sufficient strength destroys. */
    public sealed interface TargetOutcome {

        /** {@code RuleId.GVF_BG_030}: the front-line unit's capability matches the opposing front-line unit's type. */
        record DestroyFrontLine() implements TargetOutcome {
        }

        /**
         * {@code RuleId.GVF_BG_040}: the front-line unit can't target the opposing front-line
         * unit, but can target one or more of its supporting units actually present in the
         * skirmish — the defending controller chooses which of {@code candidates} dies.
         */
        record ChooseAmongSupportingUnits(PSet<UnitId> candidates) implements TargetOutcome {
        }

        /** {@code RuleId.GVF_BG_050}: the front-line unit can't target anything opposing present in the skirmish. */
        record NoDestruction() implements TargetOutcome {
        }
    }

    /**
     * {@code RuleId.BTL_BG_160}: {@code standard}'s major or minor attack/health ({@code
     * RuleId.BTL_BG_170}'s icon match against {@code frontLine}), plus {@code RuleId.GVF_BG_060}'s
     * support total — the sum of {@code ownSupportingUnits}' own printed {@code UnitDef
     * .supportValue}, counting only those capable of targeting {@code opposingFrontLineType}. The
     * five printed-Assist units ({@code UnitDef.assist}) print a support value of {@code 0}, so they
     * already contribute nothing regardless of targeting.
     *
     * <p>{@code broodWar} ({@code SET-BW-008}, BW9.17): a supporter's {@code supportValue} is read
     * through {@code Catalog#broodWarUnitOverlays} when set — Protoss Archon's own overlay entry
     * lowers its printed support from 2 to 1. Inlined here rather than routed through {@code
     * engine.query.UnitDefQuery#of}: {@code docs/architecture.md §9}'s dependency direction has
     * {@code rules} depend only on {@code state}/{@code catalog}, never {@code query}.
     *
     * <p>{@code units} (BW10.3, D4): the live {@link Unit} instances backing {@code frontLine}'s own
     * {@code UnitId}, resolved so {@code standard.matchingUnits()} can distinguish a hero from an
     * ordinary unit of the same printed type ({@code UnitIconSet.Hero}) — {@code GameState.units()}
     * itself, threaded straight through rather than resolved via {@code engine.query}, the same
     * "{@code rules} depends only on {@code state}/{@code catalog}" reasoning as {@code broodWar}
     * above.
     *
     * <p>{@code majorUsed} (BW10.6, D4, Sarah Kerrigan): also {@code true} whenever {@code
     * frontLine}'s own hero abilities carry {@code Ability.UsesMajorCombatCardValues} — "this hero
     * always uses a standard Combat card's major values" — regardless of {@code
     * standard.matchingUnits()}'s own icon match. Standard-cards-only by construction: this method
     * is never called for a Reinforcement card.
     */
    public static SideValues finalValues(
            Catalog catalog, PMap<UnitId, Unit> units, boolean broodWar, CardDef.CombatCard.Standard standard,
            UnitId frontLine, Set<UnitId> ownSupportingUnits, UnitType opposingFrontLineType) {
        boolean majorUsed = standard.matchingUnits().matches(catalog.units().get(frontLine.type()), units.get(frontLine))
                || usesMajorCombatCardValues(catalog, units.get(frontLine));
        int attack = majorUsed ? standard.majorAttack() : standard.minorAttack();
        int health = majorUsed ? standard.majorHealth() : standard.minorHealth();
        int supportTotal = 0;
        for (UnitId supporter : ownSupportingUnits) {
            UnitDef def = unitDef(catalog, broodWar, supporter.type());
            if (canTarget(def, opposingFrontLineType)) {
                supportTotal += def.supportValue();
            }
        }
        return new SideValues(majorUsed, attack + supportTotal, health);
    }

    /** {@code catalog}'s own entry for {@code id} — {@code broodWarUnitOverlays()}'s if one exists under {@code broodWar}, else the base one. See {@link #finalValues}'s own Javadoc for why this isn't {@code engine.query.UnitDefQuery#of}. */
    private static UnitDef unitDef(Catalog catalog, boolean broodWar, UnitDefId id) {
        return broodWar ? catalog.broodWarUnitOverlays().getOrDefault(id, catalog.units().get(id)) : catalog.units().get(id);
    }

    /**
     * {@code RuleId.BTL_BG_090}/{@code RuleId.BTL_BG_100}/{@code RuleId.KEY_BG_230}: whether
     * {@code reinforcement} stays in effect once revealed — one of its own unit icons matches {@code
     * frontLine}, or ({@code matchesSupportUnits}) matches one of {@code ownSupportingUnits} —
     * discarded without further effect otherwise. {@code RuleId.BTL_BG_110}: once this returns
     * {@code true}, the caller never re-evaluates it later in the same skirmish. {@code
     * matchingUnits().matches} only reads id/type, neither of which differs under {@code
     * broodWarUnitOverlays()} ({@code SET-BW-008}), so this method needs no {@code broodWar}
     * parameter of its own.
     */
    public static boolean reinforcementEligible(
            Catalog catalog, PMap<UnitId, Unit> units, CardDef.CombatCard.Reinforcement reinforcement,
            UnitId frontLine, Set<UnitId> ownSupportingUnits) {
        if (matchesOrExtended(catalog, reinforcement.matchingUnits(), catalog.units().get(frontLine.type()), units.get(frontLine))) {
            return true;
        }
        if (!reinforcement.matchesSupportUnits()) {
            return false;
        }
        for (UnitId supporter : ownSupportingUnits) {
            if (matchesOrExtended(
                    catalog, reinforcement.matchingUnits(), catalog.units().get(supporter.type()), units.get(supporter))) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code HERO-BW-030} (BW10.4, Fenix): as {@code matchingUnits.matches(def, instance)}, but
     * also true if {@code instance} is a hero whose own {@code LeadershipCardEffect.GrantsHero
     * #abilities} carries {@code Ability.ExtendsCombatCardMatching} over an icon set overlapping
     * {@code matchingUnits} — Fenix's own printed "is able to use High Templar [Reinforcement]
     * Combat cards" on top of his native Dragoon matching. Only ever wired at the two printed
     * carriers of a High Templar-only {@code matchingUnits} (Hallucination, Psionic Storm), both
     * Reinforcement cards, so this is consulted from {@link #reinforcementEligible} alone — no
     * shipped Standard card is printed exclusively for a unit a hero could extend into, so {@link
     * #finalValues}'s own {@code majorUsed} read needs no equivalent call (docs/plans/
     * bw10-heroes-stage-two-leadership-plan.md §5 BW10.4). Both icon sets are {@link
     * UnitIconSet.Specific} for every shipped carrier — the only shape a set-intersection test is
     * defined for here; any other combination (e.g. a hypothetical {@code OfType} extension) is
     * simply never granted, so it correctly answers {@code false}.
     */
    private static boolean matchesOrExtended(Catalog catalog, UnitIconSet matchingUnits, UnitDef def, Unit instance) {
        if (matchingUnits.matches(def, instance)) {
            return true;
        }
        if (!(matchingUnits instanceof UnitIconSet.Specific card)) {
            return false;
        }
        for (Ability ability : heroAbilities(catalog, instance)) {
            if (ability instanceof Ability.ExtendsCombatCardMatching extend
                    && extend.extra() instanceof UnitIconSet.Specific extra
                    && !Collections.disjoint(card.units(), extra.units())) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code HERO-BW-030} (BW10.4): {@code instance}'s own hero-granted abilities — {@code
     * LeadershipCardEffect.GrantsHero#abilities} for whichever Leadership card granted {@code
     * instance.heroFrom()} — empty for a non-hero instance (including {@code null}, the sentinel
     * every caller with no live unit in scope already passes, {@code UnitIconSet}'s own Javadoc).
     * Lives here rather than {@code engine.query} so {@link #reinforcementEligible} can reach it
     * without crossing {@code rules}' own "depends only on state/catalog" boundary
     * (docs/architecture.md §9); {@code engine.reduce.decider.SkirmishResolutionDecider} reuses it
     * for the identical reason one layer up.
     */
    public static PVector<Ability> heroAbilities(Catalog catalog, Unit instance) {
        if (instance == null || instance.heroFrom().isEmpty()) {
            return TreePVector.empty();
        }
        LeadershipCardDef def = catalog.leadershipCards().get(instance.heroFrom().get());
        if (def == null || def.effects().isEmpty()
                || !(def.effects().get(0) instanceof LeadershipCardEffect.GrantsHero grant)) {
            return TreePVector.empty();
        }
        return grant.abilities();
    }

    /**
     * {@code HERO-BW-030} (BW10.6, D4, Sarah Kerrigan): {@code true} iff {@code instance}'s own
     * {@link #heroAbilities} carries {@code Ability.UsesMajorCombatCardValues}.
     */
    private static boolean usesMajorCombatCardValues(Catalog catalog, Unit instance) {
        for (Ability ability : heroAbilities(catalog, instance)) {
            if (ability instanceof Ability.UsesMajorCombatCardValues) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): the printed traits of {@code instance}'s own
     * figure type this particular hero instance lacks — {@code LeadershipCardEffect.GrantsHero
     * #suppressedTraits} for whichever Leadership card granted {@code instance.heroFrom()}, empty
     * for a non-hero instance (including {@code null}) — mirrors {@link #heroAbilities} exactly,
     * one field over. {@code engine.reduce.decider.SkirmishResolutionDecider#innateAbilitiesFor}
     * is the one consumer: it filters a unit's own printed {@code UnitDef.abilities} through this
     * before pooling them.
     */
    public static PVector<Ability> heroSuppressedTraits(Catalog catalog, Unit instance) {
        if (instance == null || instance.heroFrom().isEmpty()) {
            return TreePVector.empty();
        }
        LeadershipCardDef def = catalog.leadershipCards().get(instance.heroFrom().get());
        if (def == null || def.effects().isEmpty()
                || !(def.effects().get(0) instanceof LeadershipCardEffect.GrantsHero grant)) {
            return TreePVector.empty();
        }
        return grant.suppressedTraits();
    }

    /**
     * {@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050}: what {@code
     * ownFrontLine} destroys among {@code opposingFrontLine} and {@code opposingSupportingUnits} —
     * called only once sub-step (b) found sufficient strength ({@code RuleId.BTL_BG_200}: final
     * attack ≥ opponent's final health).
     */
    public static TargetOutcome targetOutcome(
            Catalog catalog, UnitId ownFrontLine, UnitId opposingFrontLine, Set<UnitId> opposingSupportingUnits) {
        return targetOutcome(catalog, ownFrontLine, opposingFrontLine, opposingSupportingUnits, CapabilityOverrides.NONE);
    }

    /**
     * {@code RuleId.GVF_BG_020}/{@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code
     * RuleId.GVF_BG_050}: as {@link #targetOutcome(Catalog, UnitId, UnitId, Set)}, but
     * {@code ownFrontLine}'s own capability is checked against {@code overrides} too
     * (Lockdown/Dark Swarm may have stripped it mid-skirmish). {@code canTarget} only reads
     * canTargetGround/canTargetFlying/type, none of which differ under {@code
     * broodWarUnitOverlays()} ({@code SET-BW-008}), so this method needs no {@code broodWar}
     * parameter of its own.
     */
    public static TargetOutcome targetOutcome(
            Catalog catalog, UnitId ownFrontLine, UnitId opposingFrontLine, Set<UnitId> opposingSupportingUnits,
            CapabilityOverrides overrides) {
        UnitDef ownDef = catalog.units().get(ownFrontLine.type());
        UnitDef opposingFrontLineDef = catalog.units().get(opposingFrontLine.type());
        if (canTarget(ownDef, ownFrontLine, opposingFrontLineDef.type(), overrides)) {
            return new TargetOutcome.DestroyFrontLine();
        }
        PSet<UnitId> candidates = HashTreePSet.empty();
        for (UnitId supporter : opposingSupportingUnits) {
            UnitDef supporterDef = catalog.units().get(supporter.type());
            if (canTarget(ownDef, ownFrontLine, supporterDef.type(), overrides)) {
                candidates = candidates.plus(supporter);
            }
        }
        return candidates.isEmpty()
                ? new TargetOutcome.NoDestruction() : new TargetOutcome.ChooseAmongSupportingUnits(candidates);
    }

    /** {@code RuleId.GVF_BG_020}: whether {@code attacker}'s combat capabilities let it target a unit of {@code targetType}. */
    public static boolean canTarget(UnitDef attacker, UnitType targetType) {
        return targetType == UnitType.GROUND ? attacker.canTargetGround() : attacker.canTargetFlying();
    }

    /**
     * {@code RuleId.GVF_BG_020}: as {@link #canTarget(UnitDef, UnitType)}, but {@code
     * attackerUnit}'s own relevant capability is additionally refused if {@code overrides} strips
     * it (Lockdown/Dark Swarm) — printed capability and a mid-skirmish override both have to hold.
     */
    public static boolean canTarget(
            UnitDef attacker, UnitId attackerUnit, UnitType targetType, CapabilityOverrides overrides) {
        if (!canTarget(attacker, targetType)) {
            return false;
        }
        return targetType == UnitType.GROUND
                ? !overrides.groundStripped().contains(attackerUnit)
                : !overrides.airStripped().contains(attackerUnit);
    }
}
