package engine.state;

import java.io.Serializable;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;

/**
 * A player decision {@code Frame.BattleFrame} is genuinely paused on — held in {@code
 * Frame.BattleFrame.pending}.
 *
 * <p>Four variants, not five/six, because the four Step-7 concerns are not mutually exclusive
 * alternatives: {@code SkirmishResolutionDecider.continueSkirmishResolution}/{@code resolveDestruction} can,
 * within one skirmish, open a cloak-withdrawal pause for one side and a {@code GVF-BG-040} target
 * choice for the other in the very same {@code decide} call — both are genuinely outstanding at
 * once, on the very same {@code skirmishIndex}. {@link SkirmishResolution} therefore groups all
 * four Step-7 facets as fields of one record rather than sealed alternatives of their own. {@link
 * Retreat} (Step 9, {@code BTL-BG-260}/{@code 290}) never coexists with a skirmish resolution — by
 * the time any retreat is owed, {@code RuleId.BTL_BG_130}'s Step 7 has already closed every
 * skirmish out — so it unifies cleanly as its own disjoint variant. {@link StartOfBattleForcedDestroy}
 * (Step 2, {@code BTL-BG-030}, D4/BW9.9) is disjoint from both for the same reason: Step 2 precedes
 * Step 5's skirmish arrangement entirely, so its own forced-destroy pause can never coexist with a
 * {@link SkirmishResolution} — there is no skirmish yet to hold it as one more facet of. {@link
 * InstallationSwapOffer} (Step 9 close-out, {@code INST-BW-050}, BW9.15) is disjoint from {@link
 * Retreat} the same way: {@code BattleOutcomeDecider.concludeBattle} only ever opens it once any
 * retreat this same Step 9 owed has already resolved (or none was owed at all), so the two never
 * coexist either.
 */
public sealed interface PendingBattleDecision extends Serializable {

    /**
     * {@code RuleId.BTL_BG_130} (Step 7, {@code RESOLVE_SKIRMISHES}): the one skirmish at {@code
     * skirmishIndex} currently mid-resolution, and its concurrent pending sub-facets. {@code
     * Command.ResolveSkirmish} refuses to open a second skirmish while this is present ({@code
     * SkirmishResolutionDecider.decideResolveSkirmish}), so exactly one {@code SkirmishResolution} — naming
     * exactly one {@code skirmishIndex} — is ever open at a time; every facet below shares that
     * one index rather than each carrying its own.
     *
     * <p>{@code awaitingCancelReplacement} ({@code RuleId.KEY_BG_050}): the sides whose canceled
     * {@code CombatCardSlot.STANDARD} card still needs a replacement (Hallucination).
     *
     * <p>{@code awaitingTargetChoice} ({@code RuleId.GVF_BG_040}): the sides whose controller
     * still owes {@code Command.ChooseSkirmishTarget}.
     *
     * <p>{@code awaitingCloakWithdrawal} ({@code RuleId.KEY_BG_020}): per {@link BattleSide}, the
     * cloaked-and-undetected unit up for {@code Command.WithdrawCloakedUnit}/{@code
     * DeclineCloakWithdrawal} — a map because both sides' own front lines can destroy each other
     * while both cloaked, so both can owe one at once.
     *
     * <p>{@code awaitingEndOfDestroyChoice} ({@code BTL-BG-210}): the side whose Spawn
     * Broodling-style ability triggered a forced casualty the opposing side still owes via {@code
     * Command.ChooseEndOfDestroyUnitsCasualty}.
     *
     * <p>{@code awaitingCollateralDamageChoice} ({@code RuleId.KEY_BW_240}): the side whose own
     * surviving front-line unit granted Collateral Damage still owes {@code
     * Command.ChooseCollateralDamageTarget} — kept as its own facet rather than folded into {@code
     * awaitingEndOfDestroyChoice}, since the two name genuinely different candidate sets and
     * different deciding players (Spawn Broodling's opposing side chooses; Collateral Damage's own
     * side chooses) and each currently has only the one instance evidencing it.
     *
     * <p>{@code awaitingRechargeChoice} ({@code RuleId.KEY_BW_270}, BW8.5): the side whose own
     * about-to-be-discarded card matches an active Recharge grant and whose controller still owes
     * {@code Command.UseRecharge}/{@code DeclineRecharge} — checked strictly after every {@code
     * awaitingEndOfDestroyChoice}/{@code awaitingCollateralDamageChoice} facet has settled, one side
     * at a time (attacker then defender), the same sequential shape those two already use rather
     * than a per-side map: at most one Recharge grant exists per player, so at most one card per
     * side can ever be a candidate.
     *
     * <p>{@code awaitingForcedDestroyChoice} (F13, BW8.6): the side whose {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} grant triggered, whose opposing side still owes
     * {@code Command.ChooseForcedDestroyTarget} — kept as its own facet rather than folded into
     * {@code awaitingEndOfDestroyChoice}, since its own candidate set spans the whole battle (every
     * one of the opposing side's own units in the contested area, not just this skirmish's own
     * front-line/supporting pool), the same "genuinely different candidate set" reasoning that kept
     * {@code awaitingCollateralDamageChoice} separate.
     */
    record SkirmishResolution(
            int skirmishIndex,
            PSet<BattleSide> awaitingCancelReplacement,
            PSet<BattleSide> awaitingTargetChoice,
            PMap<BattleSide, UnitId> awaitingCloakWithdrawal,
            Optional<BattleSide> awaitingEndOfDestroyChoice,
            Optional<BattleSide> awaitingCollateralDamageChoice,
            Optional<BattleSide> awaitingRechargeChoice,
            Optional<BattleSide> awaitingForcedDestroyChoice
    ) implements PendingBattleDecision {

        /** Every facet empty — the shape a skirmish's resolution opens with before anything is known. */
        public static SkirmishResolution beginning(int skirmishIndex) {
            return new SkirmishResolution(
                    skirmishIndex, HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        }

        /** Whether any facet still owes a player decision — {@code false} means this skirmish is done. */
        public boolean hasOutstanding() {
            return !awaitingCancelReplacement.isEmpty() || !awaitingTargetChoice.isEmpty()
                    || !awaitingCloakWithdrawal.isEmpty() || awaitingEndOfDestroyChoice.isPresent()
                    || awaitingCollateralDamageChoice.isPresent() || awaitingRechargeChoice.isPresent()
                    || awaitingForcedDestroyChoice.isPresent();
        }

        /** {@code this} with {@code awaitingCancelReplacement} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingCancelReplacement(PSet<BattleSide> awaitingCancelReplacement) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice, awaitingCollateralDamageChoice, awaitingRechargeChoice,
                    awaitingForcedDestroyChoice);
        }

        /** {@code this} with {@code awaitingTargetChoice} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingTargetChoice(PSet<BattleSide> awaitingTargetChoice) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice, awaitingCollateralDamageChoice, awaitingRechargeChoice,
                    awaitingForcedDestroyChoice);
        }

        /** {@code this} with {@code awaitingCloakWithdrawal} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingCloakWithdrawal(PMap<BattleSide, UnitId> awaitingCloakWithdrawal) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice, awaitingCollateralDamageChoice, awaitingRechargeChoice,
                    awaitingForcedDestroyChoice);
        }

        /** {@code this} with {@code awaitingEndOfDestroyChoice} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingEndOfDestroyChoice(Optional<BattleSide> awaitingEndOfDestroyChoice) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice, awaitingCollateralDamageChoice, awaitingRechargeChoice,
                    awaitingForcedDestroyChoice);
        }

        /** {@code this} with {@code awaitingCollateralDamageChoice} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingCollateralDamageChoice(Optional<BattleSide> awaitingCollateralDamageChoice) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice, awaitingCollateralDamageChoice, awaitingRechargeChoice,
                    awaitingForcedDestroyChoice);
        }

        /** {@code this} with {@code awaitingRechargeChoice} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingRechargeChoice(Optional<BattleSide> awaitingRechargeChoice) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice, awaitingCollateralDamageChoice, awaitingRechargeChoice,
                    awaitingForcedDestroyChoice);
        }

        /** {@code this} with {@code awaitingForcedDestroyChoice} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingForcedDestroyChoice(Optional<BattleSide> awaitingForcedDestroyChoice) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice, awaitingCollateralDamageChoice, awaitingRechargeChoice,
                    awaitingForcedDestroyChoice);
        }

        private Object writeReplace() {
            return new SerialProxy(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingEndOfDestroyChoice.orElse(null), awaitingCollateralDamageChoice.orElse(null),
                    awaitingRechargeChoice.orElse(null), awaitingForcedDestroyChoice.orElse(null));
        }

        private record SerialProxy(
                int skirmishIndex, PSet<BattleSide> awaitingCancelReplacement, PSet<BattleSide> awaitingTargetChoice,
                PMap<BattleSide, UnitId> awaitingCloakWithdrawal, BattleSide awaitingEndOfDestroyChoice,
                BattleSide awaitingCollateralDamageChoice, BattleSide awaitingRechargeChoice,
                BattleSide awaitingForcedDestroyChoice)
                implements Serializable {
            private Object readResolve() {
                return new SkirmishResolution(
                        skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                        Optional.ofNullable(awaitingEndOfDestroyChoice), Optional.ofNullable(awaitingCollateralDamageChoice),
                        Optional.ofNullable(awaitingRechargeChoice), Optional.ofNullable(awaitingForcedDestroyChoice));
            }
        }
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2, D4/BW9.9 — Charon Boosters/Leg Enhancements; BW10.4 —
     * Zeratul): {@code abilityOwner}'s just-used {@code Ability.ForcesOpponentToDestroyMatchingUnit}
     * start-of-battle activation still owes its opponent {@code
     * Command.ChooseStartOfBattleForcedDestroyTarget} before Step 2's turn cycle can continue — the
     * same opponent-chooses mechanism {@link SkirmishResolution#awaitingForcedDestroyChoice} uses
     * inside a skirmish, but with no skirmish to scope it to, so it needs no {@code skirmishIndex}.
     * {@code heroSource} mirrors {@code Event.StartOfBattleForcedDestroyChoiceAwaited}'s own field —
     * see that event's Javadoc for why a bare {@code abilityOwner} can't disambiguate the trigger on
     * its own.
     */
    record StartOfBattleForcedDestroy(BattleSide abilityOwner, Optional<UnitId> heroSource)
            implements PendingBattleDecision {

        private Object writeReplace() {
            return new SerialProxy(abilityOwner, heroSource.orElse(null));
        }

        private record SerialProxy(BattleSide abilityOwner, UnitId heroSource) implements Serializable {
            private Object readResolve() {
                return new StartOfBattleForcedDestroy(abilityOwner, Optional.ofNullable(heroSource));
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
     * all ({@code BTL-BG-270}/{@code 280}).
     */
    record Retreat(BattleSide side, int requiredCount) implements PendingBattleDecision {
    }

    /**
     * {@code RuleId.INST_BW_050} (Step 9 close-out, BW9.15's Infest Command Center): {@code
     * holder}'s own {@code Ability.OffersEndOfBattleInstallationSwap} grant fired and still owes
     * {@code Command.UseInfestCommandCenterSwap}/{@code DeclineInfestCommandCenterSwap} before the
     * battle can finally close ({@code BTL-BG-320}).
     */
    record InstallationSwapOffer(BattleSide holder) implements PendingBattleDecision {
    }
}
