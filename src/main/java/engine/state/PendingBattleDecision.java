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
 * <p>One variant for Step 7, because the four Step-7 concerns are not mutually exclusive
 * alternatives: {@code SkirmishPipeline}'s own {@code COMPARE_AND_DESTROY} stage can,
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
     * while both cloaked, so both can owe one at once. The defender settles his first.
     *
     * <p>{@code withdrawalAbility}: the already settled ability that destroyed the unit in {@code
     * awaitingCloakWithdrawal}, so the skirmish resumes right after it; empty if an attack did.
     *
     * <p>{@code awaitingAbilityChoice} ({@code BTL-BG-210}, {@code BTL-BW-205}, F13): the one
     * ability-triggered pause a skirmish can be parked on — see {@link AbilityPause}. This is a
     * single slot, not one facet per keyword, because the pipeline resolves abilities strictly one
     * at a time: {@code SkirmishPipeline} runs the attacker's own end-of-Destroy-Units abilities in
     * order, then the defender's, pausing on the first that needs an answer, so two of them can
     * never be outstanding at once. Splitting them into three {@code Optional<BattleSide>} facets
     * (as this record did through BW9) let a discharged one linger while the next was set, and
     * {@code engine.LegalCommandGenerator} gates purely on facet presence — so a stale facet
     * offered an already-answered command. One slot makes that unrepresentable.
     *
     * <p>{@code awaitingRechargeChoice} ({@code RuleId.KEY_BW_270}, BW8.5): the side whose own
     * about-to-be-discarded card matches an active Recharge grant and whose controller still owes
     * {@code Command.UseRecharge}/{@code DeclineRecharge} — checked strictly after every {@code
     * awaitingAbilityChoice} has settled, one side at a time (attacker then defender): at most one
     * Recharge grant exists per player, so at most one card per side can ever be a candidate. Kept
     * separate from {@code awaitingAbilityChoice} because it is a card choice, not an ability
     * trigger, and carries no ability index; {@code engine.reduce.applier.BattleApplier} keeps the
     * two mutually exclusive, since the pipeline can only ever be parked on one of them.
     */
    record SkirmishResolution(
            int skirmishIndex,
            PSet<BattleSide> awaitingCancelReplacement,
            PSet<BattleSide> awaitingTargetChoice,
            PMap<BattleSide, UnitId> awaitingCloakWithdrawal,
            Optional<AbilityPause> awaitingAbilityChoice,
            Optional<BattleSide> awaitingRechargeChoice,
            Optional<AbilityPause> withdrawalAbility
    ) implements PendingBattleDecision {

        /** Every facet empty — the shape a skirmish's resolution opens with before anything is known. */
        public static SkirmishResolution beginning(int skirmishIndex) {
            return new SkirmishResolution(
                    skirmishIndex, HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty());
        }

        /** Whether any facet still owes a player decision — {@code false} means this skirmish is done. */
        public boolean hasOutstanding() {
            return !awaitingCancelReplacement.isEmpty() || !awaitingTargetChoice.isEmpty()
                    || !awaitingCloakWithdrawal.isEmpty() || awaitingAbilityChoice.isPresent()
                    || awaitingRechargeChoice.isPresent();
        }

        /** {@code this} with {@code awaitingCancelReplacement} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingCancelReplacement(PSet<BattleSide> awaitingCancelReplacement) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingAbilityChoice, awaitingRechargeChoice, withdrawalAbility);
        }

        /** {@code this} with {@code awaitingTargetChoice} replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingTargetChoice(PSet<BattleSide> awaitingTargetChoice) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingAbilityChoice, awaitingRechargeChoice, withdrawalAbility);
        }

        /** {@code this} with {@code awaitingCloakWithdrawal} replaced, no ability behind it. */
        public SkirmishResolution withAwaitingCloakWithdrawal(PMap<BattleSide, UnitId> awaitingCloakWithdrawal) {
            return withAwaitingCloakWithdrawal(awaitingCloakWithdrawal, Optional.empty());
        }

        /** {@code this} with {@code awaitingCloakWithdrawal} and what caused it replaced — every other field carried over verbatim. */
        public SkirmishResolution withAwaitingCloakWithdrawal(
                PMap<BattleSide, UnitId> awaitingCloakWithdrawal, Optional<AbilityPause> withdrawalAbility) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingAbilityChoice, awaitingRechargeChoice, withdrawalAbility);
        }

        /**
         * {@code this} parked on {@code awaitingAbilityChoice} — every other field carried over
         * verbatim except {@code awaitingRechargeChoice}, which is cleared: the pipeline is parked
         * on exactly one thing at a time, and these two are the mutually exclusive single-pause
         * slots.
         */
        public SkirmishResolution withAwaitingAbilityChoice(Optional<AbilityPause> awaitingAbilityChoice) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingAbilityChoice, Optional.empty(), withdrawalAbility);
        }

        /** {@code this} parked on {@code awaitingRechargeChoice} — clears {@code awaitingAbilityChoice}, see {@link #withAwaitingAbilityChoice}. */
        public SkirmishResolution withAwaitingRechargeChoice(Optional<BattleSide> awaitingRechargeChoice) {
            return new SkirmishResolution(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    Optional.empty(), awaitingRechargeChoice, withdrawalAbility);
        }

        private Object writeReplace() {
            return new SerialProxy(
                    skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                    awaitingAbilityChoice.orElse(null), awaitingRechargeChoice.orElse(null),
                    withdrawalAbility.orElse(null));
        }

        private record SerialProxy(
                int skirmishIndex, PSet<BattleSide> awaitingCancelReplacement, PSet<BattleSide> awaitingTargetChoice,
                PMap<BattleSide, UnitId> awaitingCloakWithdrawal, AbilityPause awaitingAbilityChoice,
                BattleSide awaitingRechargeChoice, AbilityPause withdrawalAbility)
                implements Serializable {
            private Object readResolve() {
                return new SkirmishResolution(
                        skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice, awaitingCloakWithdrawal,
                        Optional.ofNullable(awaitingAbilityChoice), Optional.ofNullable(awaitingRechargeChoice),
                        Optional.ofNullable(withdrawalAbility));
            }
        }
    }

    /**
     * The single ability-triggered pause {@link SkirmishResolution#awaitingAbilityChoice} holds.
     *
     * <p>{@code kind} names which keyword parked the skirmish, and so which {@code Command} settles
     * it and which player owes it. It also disambiguates the two Step-7 timings {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} can trigger at ({@code
     * AbilityTiming#ON_CARDS_REVEALED} before values are computed, versus the ordinary
     * end-of-Destroy-Units timing): before this record existed both wrote one shared {@code
     * awaitingForcedDestroyChoice} facet, and the decider told them apart by re-deriving the
     * ability and reading its own {@code timing()} — which takes the <em>first</em> such ability in
     * the side's active list regardless of timing, and so resumed at the wrong stage for a side
     * holding one of each.
     *
     * <p>{@code side} is the ability's own owner (not necessarily the player who chooses — Spawn
     * Broodling and the forced destroys are answered by the <em>opposing</em> side). Collateral
     * Damage ({@code KEY-BW-240}) is deliberately not a {@code Kind}: it never parks a skirmish,
     * since its choice waits until every skirmish has resolved — see {@code
     * Frame.BattleFrame.triggeredCollateralDamage}.
     *
     * <p>{@code abilityIndex} is the position, within {@code side}'s own currently-active ability
     * list for the relevant hook point, of the ability that paused. The pipeline resumes at {@code
     * abilityIndex + 1} for that same side, so a side holding two pausing abilities resolves both:
     * resuming by side alone silently skipped every ability after the one that paused. It indexes a
     * list recomputed fresh on the far side of the pause — sound for the same reason every other
     * Step-7 candidate pool is recomputed rather than threaded ({@code
     * SkirmishResolutionDecider#decideChooseSkirmishTarget}'s own Javadoc): nothing between the
     * pause and its answering command touches the skirmish's cards or supporting units.
     */
    record AbilityPause(Kind kind, BattleSide side, int abilityIndex) implements Serializable {

        /** Which keyword parked the skirmish — see {@link AbilityPause}. */
        public enum Kind {
            /** {@code BTL-BG-210} (D4/BW9.9, Feedback): a forced destroy timed {@code ON_CARDS_REVEALED}, before values are computed. */
            PRE_VALUE_FORCED_DESTROY,
            /** {@code BTL-BG-210}: Spawn Broodling — the opposing side chooses the casualty. */
            SPAWN_BROODLING,
            /** F13 (BW8.6): an end-of-Destroy-Units forced destroy — the opposing side chooses, battle-wide pool. */
            FORCED_DESTROY,
            /** The Scourge card's own destruction of the opposing unit: nobody chooses, so only ever a {@code withdrawalAbility}. */
            SCOURGE
        }
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2, D4/BW9.9 — Charon Boosters/Leg Enhancements; BW10.4 —
     * Zeratul): {@code abilityOwner}'s just-used {@code Ability.ForcesOpponentToDestroyMatchingUnit}
     * start-of-battle activation still owes its opponent {@code
     * Command.ChooseStartOfBattleForcedDestroyTarget} before Step 2's turn cycle can continue — the
     * same opponent-chooses mechanism {@link AbilityPause.Kind#FORCED_DESTROY} uses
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
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310} (Step 9): {@code side} has {@code
     * requiredCount} units too many in the contested area and no way to retreat them, and owes
     * {@code Command.DestroyExcessUnits} naming which ones are lost.
     */
    record ExcessUnitLoss(BattleSide side, int requiredCount) implements PendingBattleDecision {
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
