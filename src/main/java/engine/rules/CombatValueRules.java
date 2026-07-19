package engine.rules;

import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.UnitDef;
import engine.catalog.UnitType;
import engine.state.UnitId;
import java.util.Set;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/**
 * {@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code RuleId.BTL_BG_180}, {@code
 * RuleId.BTL_BG_090}/{@code RuleId.BTL_BG_100}/{@code RuleId.BTL_BG_110}, and {@code
 * RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050}/{@code
 * RuleId.GVF_BG_060} (M8.5, Step 7's sub-steps (b)/(c)): the pure arithmetic and targeting
 * predicates a skirmish's resolution needs. An ordinary {@code engine.rules} predicate/calculator
 * rather than an effect-system hook — docs/plans/m8-combat-core-plan.md's Decision 8: M8's only
 * caller is {@code engine.reduce.decider.BattleDecider}, and an API shaped by one consumer would
 * be the speculative generality CLAUDE.md warns against. M9 is what actually extracts the hook API
 * once ~20 real abilities are in hand.
 */
public final class CombatValueRules {

    private CombatValueRules() {
    }

    /**
     * {@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code RuleId.BTL_BG_180}: one side's
     * final attack/health for sub-step (b). {@code majorUsed} answers both {@code
     * RuleId.BTL_BG_170}'s major/minor selector and {@code RuleId.BTL_BG_180}'s "the standard
     * card's own special ability applies only if..." gate — the same icon-match test decides both,
     * so one boolean serves them; M8 computes and carries it without consuming it for an ability,
     * since no ability text is read until M9. Terms (2)/(3) (special-ability and reinforcement
     * bonuses) are M9's and are folded into {@code finalAttack}/{@code finalHealth} as zero here.
     */
    public record SideValues(boolean majorUsed, int finalAttack, int finalHealth) {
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
     * support total — the sum of {@code ownSupportingUnits}' own {@code UnitDef.supportValue},
     * counting only those capable of targeting {@code opposingFrontLineType}. An absent {@code
     * supportValue} contributes nothing (docs/plans/m8-combat-core-plan.md's Decision 1: never
     * silently defaulted to zero, which would conflate "nothing printed" with "a printed zero" —
     * though the two are behaviorally identical here, both contributing 0).
     */
    public static SideValues finalValues(
            Catalog catalog, CardDef.CombatCard.Standard standard, UnitId frontLine,
            Set<UnitId> ownSupportingUnits, UnitType opposingFrontLineType) {
        boolean majorUsed = standard.matchingUnits().matches(frontLine.type());
        int attack = majorUsed ? standard.majorAttack() : standard.minorAttack();
        int health = majorUsed ? standard.majorHealth() : standard.minorHealth();
        int supportTotal = 0;
        for (UnitId supporter : ownSupportingUnits) {
            UnitDef def = catalog.units().get(supporter.type());
            if (canTarget(def, opposingFrontLineType)) {
                supportTotal += def.supportValue().orElse(0);
            }
        }
        return new SideValues(majorUsed, attack + supportTotal, health);
    }

    /**
     * {@code RuleId.BTL_BG_090}/{@code RuleId.BTL_BG_100}: whether {@code reinforcement} stays in
     * effect once revealed — one of its own unit icons matches {@code frontLine}, or ({@code
     * matchesSupportUnits}) matches one of {@code ownSupportingUnits} — discarded without further
     * effect otherwise (still folded into the skirmish's own end-of-resolution discard either way;
     * M8 never reads {@code cardText}, so this flag has no other observable M8 effect). {@code
     * RuleId.BTL_BG_110}: once this returns {@code true}, the caller never re-evaluates it later in
     * the same skirmish — the eligibility check happens exactly once, at reveal.
     */
    public static boolean reinforcementEligible(
            CardDef.CombatCard.Reinforcement reinforcement, UnitId frontLine, Set<UnitId> ownSupportingUnits) {
        if (reinforcement.matchingUnits().matches(frontLine.type())) {
            return true;
        }
        if (!reinforcement.matchesSupportUnits()) {
            return false;
        }
        for (UnitId supporter : ownSupportingUnits) {
            if (reinforcement.matchingUnits().matches(supporter.type())) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050}: what {@code
     * ownFrontLine} destroys among {@code opposingFrontLine} and {@code opposingSupportingUnits} —
     * called only once sub-step (b) found sufficient strength ({@code RuleId.BTL_BG_200}: final
     * attack ≥ opponent's final health).
     */
    public static TargetOutcome targetOutcome(
            Catalog catalog, UnitId ownFrontLine, UnitId opposingFrontLine, Set<UnitId> opposingSupportingUnits) {
        UnitDef ownDef = catalog.units().get(ownFrontLine.type());
        UnitDef opposingFrontLineDef = catalog.units().get(opposingFrontLine.type());
        if (canTarget(ownDef, opposingFrontLineDef.type())) {
            return new TargetOutcome.DestroyFrontLine();
        }
        PSet<UnitId> candidates = HashTreePSet.empty();
        for (UnitId supporter : opposingSupportingUnits) {
            UnitDef supporterDef = catalog.units().get(supporter.type());
            if (canTarget(ownDef, supporterDef.type())) {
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
}
