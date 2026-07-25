package engine.state;

import java.io.Serializable;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;

/**
 * A player decision {@code Frame.BattleFrame} is genuinely paused on — held in {@code
 * Frame.BattleFrame.pending}. Consolidates what M8.5 through M9.4 each shipped as its own
 * dedicated {@code Optional<...>} field on {@code BattleFrame} directly ({@code
 * PendingSkirmishResolution}, {@code PendingCancelReplacement}, {@code
 * PendingEndOfDestroyUnitsChoice}, {@code PendingCloakWithdrawal}, {@code PendingRetreat} — see
 * {@code docs/plans/m9-combat-cards-keywords-plan.md}'s "Standalone fixes" for the consolidation's
 * own rationale and history).
 *
 * <p>Only two variants, not five, because the four Step-7 concerns are not mutually exclusive
 * alternatives: {@code BattleDecider.continueSkirmishResolution}/{@code resolveDestruction} can,
 * within one skirmish, open a cloak-withdrawal pause for one side and a {@code GVF-BG-040} target
 * choice for the other in the very same {@code decide} call — both are genuinely outstanding at
 * once, on the very same {@code skirmishIndex}. {@link SkirmishResolution} therefore groups all
 * four Step-7 facets as fields of one record rather than sealed alternatives of their own. {@link
 * Retreat} (Step 9, {@code BTL-BG-260}/{@code 290}) never coexists with a skirmish resolution — by
 * the time any retreat is owed, {@code RuleId.BTL_BG_130}'s Step 7 has already closed every
 * skirmish out — so it unifies cleanly as this interface's second, disjoint variant.
 */
public sealed interface PendingBattleDecision extends Serializable {

    /**
     * {@code RuleId.BTL_BG_130} (Step 7, {@code RESOLVE_SKIRMISHES}): the one skirmish at {@code
     * skirmishIndex} currently mid-resolution, and its concurrent pending sub-facets. {@code
     * Command.ResolveSkirmish} refuses to open a second skirmish while this is present ({@code
     * BattleDecider.decideResolveSkirmish}), so exactly one {@code SkirmishResolution} — naming
     * exactly one {@code skirmishIndex} — is ever open at a time; every facet below shares that
     * one index rather than each carrying its own.
     *
     * <p>{@code awaitingCancelReplacement} ({@code RuleId.KEY_BG_050}, M9.3): the sides whose
     * canceled {@code CombatCardSlot.STANDARD} card still needs a replacement (Hallucination) —
     * was {@code Frame.PendingCancelReplacement.awaitingReplacement}.
     *
     * <p>{@code awaitingTargetChoice} ({@code RuleId.GVF_BG_040}, M8.5): the sides whose
     * controller still owes {@code Command.ChooseSkirmishTarget} — was {@code
     * Frame.PendingSkirmishResolution.awaitingChoice}.
     *
     * <p>{@code awaitingCloakWithdrawal} ({@code RuleId.KEY_BG_020}, M9.4): per {@link
     * BattleSide}, the cloaked-and-undetected unit up for {@code Command.WithdrawCloakedUnit}/
     * {@code DeclineCloakWithdrawal} — a map because both sides' own front lines can destroy each
     * other while both cloaked, so both can owe one at once. Was {@code
     * Frame.PendingCloakWithdrawal.awaitingWithdrawal}.
     *
     * <p>{@code awaitingEndOfDestroyChoice} ({@code BTL-BG-210}, M9.3): the side whose Spawn
     * Broodling-style ability triggered a forced casualty the opposing side still owes via {@code
     * Command.ChooseEndOfDestroyUnitsCasualty} — was {@code
     * Frame.PendingEndOfDestroyUnitsChoice.abilityOwner}.
     */
    record SkirmishResolution(
            int skirmishIndex,
            PSet<BattleSide> awaitingCancelReplacement,
            PSet<BattleSide> awaitingTargetChoice,
            PMap<BattleSide, UnitId> awaitingCloakWithdrawal,
            Optional<BattleSide> awaitingEndOfDestroyChoice
    ) implements PendingBattleDecision {

        /** Every facet empty — the shape a skirmish's resolution opens with before anything is known. */
        public static SkirmishResolution beginning(int skirmishIndex) {
            return new SkirmishResolution(
                    skirmishIndex, HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty(),
                    Optional.empty());
        }

        /** Whether any facet still owes a player decision — {@code false} means this skirmish is done. */
        public boolean hasOutstanding() {
            return !awaitingCancelReplacement.isEmpty() || !awaitingTargetChoice.isEmpty()
                    || !awaitingCloakWithdrawal.isEmpty() || awaitingEndOfDestroyChoice.isPresent();
        }

        /** {@code this} with {@code awaitingCancelReplacement} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingCancelReplacement(PSet<BattleSide> awaitingCancelReplacement) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice);
        }

        /** {@code this} with {@code awaitingTargetChoice} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingTargetChoice(PSet<BattleSide> awaitingTargetChoice) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice);
        }

        /** {@code this} with {@code awaitingCloakWithdrawal} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingCloakWithdrawal(PMap<BattleSide, UnitId> awaitingCloakWithdrawal) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice);
        }

        /** {@code this} with {@code awaitingEndOfDestroyChoice} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingEndOfDestroyChoice(Optional<BattleSide> awaitingEndOfDestroyChoice) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice);
        }

        private Object writeReplace() {
            return new SerialProxy(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice.orElse(null));
        }

        private record SerialProxy(
                int skirmishIndex, PSet<BattleSide> awaitingCancelReplacement, PSet<BattleSide> awaitingTargetChoice,
                PMap<BattleSide, UnitId> awaitingCloakWithdrawal, BattleSide awaitingEndOfDestroyChoice)
                implements Serializable {
            private Object readResolve() {
                return new SkirmishResolution(
                        skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                        Optional.ofNullable(awaitingEndOfDestroyChoice));
            }
        }
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290} (Step 9, {@code RESOLVE_RETREATS}):
     * {@code side} owes a retreat of exactly {@code requiredCount} of his own units currently in
     * the contested area — either {@code BTL-BG-290}'s full mandatory retreat (every surviving
     * attacking unit, when the defender also has survivors) or {@code BTL-BG-260}'s narrower
     * excess-only retreat (just enough attacking units to bring the area back within its printed
     * unit limit, the attacker's own choice of which). {@code Command.Retreat} reads this back to
     * validate itself, and it is never populated when the battle closes with no retreat owed at
     * all ({@code BTL-BG-270}/{@code 280}). Was {@code Frame.PendingRetreat}, moved here verbatim.
     */
    record Retreat(BattleSide side, int requiredCount) implements PendingBattleDecision {
    }
}
