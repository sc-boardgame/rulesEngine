package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.AbilityTiming;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.UnitDef;
import engine.catalog.UnitType;
import engine.effect.ValuePipeline;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.query.CombatCardQuery;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.ExecutionTurnQuery;
import engine.query.ScenarioQuery;
import engine.query.SpecialOrderQuery;
import engine.query.UnitQuery;
import engine.rules.CombatValueRules;
import engine.state.BattleSide;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.PendingBattleDecision;
import engine.state.PlayerId;
import engine.state.Skirmish;
import engine.state.TriggeredCollateralDamage;
import engine.state.TriggeredSplash;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code BTL-BG-140}'s Step 7 — resolving one skirmish — as a single, re-enterable stage machine.
 *
 * <p>{@link #resolveFrom} is the whole path in one place: a loop over {@link Stage} in rulebook
 * order, running each stage's own handler and stopping the moment one parks awaiting a player
 * command. <strong>No stage handler names its successor</strong> — a handler does its own work,
 * appends its own events, and answers only {@link StageResult#CONTINUE} or {@link
 * StageResult#PAUSED}; the driver alone decides what comes next. That is the invariant this class
 * exists to hold: before it, Step 7 was a chain of methods each calling the next by name
 * ({@code resolvePreValueForcedDestroyThenContinue} → {@code continueSkirmishResolution} →
 * {@code continueOrFinalize} → {@code resolveEndOfDestroyUnitsThenFinalize} → {@code
 * finalizeSkirmish} → {@code checkRechargeOpportunities} → {@code finishSkirmish}), with eight
 * different command handlers splicing into six different depths of it and no single place showing
 * the rule's own ordering.
 *
 * <p>Every pause is resumed by a command handler in {@link SkirmishResolutionDecider} (or, for the
 * cloak withdrawal, {@link BattleOutcomeDecider}; for a Cancel replacement, {@link
 * SkirmishArrangementDecider}) that validates its own command, appends its own events, and calls
 * {@link #resolveFrom} again with the {@link Cursor} naming where to pick up — see {@link
 * Cursor#after} for the attacker-then-defender handoff ({@code BTL-BG-220}) the per-side stages
 * share, and {@link Cursor#afterAbility} for picking up mid-way through one side's own list.
 *
 * <p>The keyword-specific {@code Ability} branching lives in the stage handlers, never in the
 * driver — the same "the battle driver stays keyword-blind" separation {@code
 * BattleDeciderDriverPurityTest} already asserts for the {@code BattleStep} driver, and asserts for
 * {@link #resolveFrom} too.
 *
 * <p>Rule evaluation that several stages and several command validators share stays in {@link
 * SkirmishResolutionDecider} (which side's abilities are active, whether a unit is cloaked and
 * undetected, the candidate pools each pause offers); this class owns only the sequencing and the
 * per-stage work.
 */
final class SkirmishPipeline {

    private static final Ability SPECIAL_MOBILIZE_BONUS = new Ability.GrantsBattleWideBonus(1, 0);

    private SkirmishPipeline() {
    }

    /**
     * Step 7's stages, in {@code BTL-BG-140} sub-step order ((a) reveal, (b) compare values,
     * (c) destroy units and discard cards) with {@code BTL-BG-210}/{@code BTL-BW-205}'s timed
     * abilities interleaved where the rules put them. The three {@code AWAIT_*} stages are pure
     * barrier gates: they do no work, they only refuse to let the pipeline advance while an
     * obligation both sides can owe simultaneously is still outstanding.
     */
    enum Stage {
        /** {@code KEY-BG-050}/{@code KEY-BG-060}: Cancel resolves before every other ability. */
        CANCELS,
        /** Barrier: a side whose standard card was canceled owes a replacement ({@code KEY-BG-050}). */
        AWAIT_CANCEL_REPLACEMENTS,
        /** {@code BTL-BG-210} (D4/F4): {@code AbilityTiming#ON_CARDS_REVEALED} forced destroys (Feedback), per side. */
        PRE_VALUE_FORCED_DESTROY,
        /** {@code BTL-BG-150}/{@code BTL-BG-160}/{@code BTL-BG-170}/{@code BTL-BG-180}: sub-steps (a) and (b). */
        REVEAL,
        /** {@code BTL-BG-200}, {@code GVF-BG-030}/{@code GVF-BG-040}/{@code GVF-BG-050}: sub-step (c)'s destruction. */
        COMPARE_AND_DESTROY,
        /** Barrier: either side may owe a {@code GVF-BG-040} target choice. */
        AWAIT_TARGET_CHOICES,
        /** Barrier: either side may owe a {@code KEY-BG-020} cloak withdrawal decision. */
        AWAIT_CLOAK_WITHDRAWALS,
        /** {@code BTL-BG-210}/{@code BTL-BG-220}, {@code BTL-BW-205}: end-of-Destroy-Units abilities, per side. */
        END_OF_DESTROY_UNITS,
        /** {@code KEY-BW-270}: Recharge's own "may", offered per side. */
        RECHARGE,
        /** {@code BTL-BG-230}, {@code KEY-BG-150}/{@code KEY-BG-160}: discard, splash crediting, {@code Event.SkirmishResolved}. */
        DISCARD_AND_SPLASH
    }

    /** Whether a stage finished, or parked awaiting a player command. */
    enum StageResult {
        CONTINUE, PAUSED
    }

    /**
     * Where a resumed pipeline re-enters: the {@link Stage} to run next, for the three per-side
     * stages which side to start with, and for the two ability-iterating ones how far into that
     * side's own ability list to skip. {@code side}/{@code abilityIndex} apply only to {@code
     * stage} itself — the driver resets them to {@code ATTACKER}/{@code 0} for any stage past the
     * cursor's own, and a per-side stage resets {@code abilityIndex} to 0 when it hands from the
     * attacker to the defender.
     */
    record Cursor(Stage stage, BattleSide side, int abilityIndex) {

        /** A fresh entry at {@code stage}, attacker first, from the start of his ability list. */
        static Cursor at(Stage stage) {
            return new Cursor(stage, BattleSide.ATTACKER, 0);
        }

        /**
         * {@code BTL-BG-220}: the cursor that follows finishing {@code side} entirely at a per-side
         * {@code stage} — the defender's own turn at the same stage if the attacker's just ended,
         * else the next stage. This is the single home of the {@code if (side == ATTACKER)
         * resumeOtherSide() else moveOn()} tail that used to be copy-pasted at four separate resume
         * sites. Use {@link #afterAbility} instead wherever a single ability, not the whole side,
         * is what just finished.
         */
        static Cursor after(Stage stage, BattleSide side) {
            return side == BattleSide.ATTACKER
                    ? new Cursor(stage, BattleSide.DEFENDER, 0)
                    : Cursor.at(Stage.values()[stage.ordinal() + 1]);
        }

        /**
         * D3 (Step 7 refactor, Part 2): the cursor that follows settling the ability at {@code
         * abilityIndex} in {@code side}'s own list at a per-side {@code stage} — the <em>same</em>
         * side, resuming at the next ability. {@link #after} was used here too before, so a side
         * holding two pausing abilities only ever resolved the first: settling the attacker's
         * handed straight to the defender, and settling the defender's straight to the next stage.
         */
        static Cursor afterAbility(Stage stage, BattleSide side, int abilityIndex) {
            return new Cursor(stage, side, abilityIndex + 1);
        }
    }

    /**
     * One {@code decide} call's own working set for a single skirmish — a local accumulator, never
     * part of {@code GameState}, holding exactly what every stage handler used to receive as seven
     * to nine positional parameters.
     *
     * <p>{@code skirmish} is deliberately a <em>local, advanceable view</em> rather than a re-read
     * of {@code state}: a Cancel's own emptied slot ({@link #resolveCancels}) and a Cancel
     * replacement's own brand-new card ({@code SkirmishArrangementDecider}) are both true for the
     * rest of this call but are not folded into {@code state} until {@code reduce} applies the
     * events this call returns.
     *
     * <p>{@code targetChoicesRemaining}/{@code cloakWithdrawalsRemaining} are the obligations the
     * resuming command has <em>already discharged</em> this call, which {@code frame}'s own
     * pre-call {@code pending} still shows as outstanding. They override the frame for the two
     * barriers that read them, and replace the old {@code justResolvedCloakSide} parameter and the
     * caller-side {@code remaining.isEmpty()} check that used to do the same job in two different
     * shapes. {@code null} means "nothing discharged, read the frame".
     */
    static final class Ctx {

        final GameState state;
        final Catalog catalog;
        final Frame.BattleFrame frame;
        final OrderId order;
        final int skirmishIndex;
        final List<Event> events;
        Skirmish skirmish;
        Event.SkirmishCardsRevealed revealed;
        PSet<BattleSide> targetChoicesRemaining;
        PMap<BattleSide, UnitId> cloakWithdrawalsRemaining;

        Ctx(GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
                Skirmish skirmish, List<Event> events) {
            this.state = state;
            this.catalog = catalog;
            this.frame = frame;
            this.order = order;
            this.skirmishIndex = skirmishIndex;
            this.skirmish = skirmish;
            this.events = events;
        }

        PlayerId controllerOf(BattleSide side) {
            return side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        }

        UnitId frontLineOf(BattleSide side) {
            return side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        }

        Optional<PendingBattleDecision.SkirmishResolution> pending() {
            return frame.resolvingSkirmish();
        }
    }

    /**
     * {@code side}'s front-line final health as revealed at {@code BTL-BG-180} (BW11, Heroic
     * Strategy): this call's own {@code ctx.revealed} when the reveal ran in this same call, else
     * the value {@code Event.SkirmishCardsRevealed} already folded into {@code
     * Skirmish.revealedFinalHealth} before the pipeline parked and resumed. The front line itself
     * may be gone from {@code GameState.units} by then, so the value is never recomputed.
     */
    private static int revealedFinalHealth(Ctx ctx, BattleSide side) {
        if (ctx.revealed != null) {
            return finalValuesOf(ctx.revealed, side).finalHealth();
        }
        return ctx.skirmish.revealedFinalHealth().get(side);
    }

    /** {@code BattleSide}'s own opposite — the pairing half this class's per-side stages all need. */
    private static BattleSide opposing(BattleSide side) {
        return side == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
    }

    /**
     * {@code BTL-BG-140}'s Step 7, start to finish: runs every {@link Stage} from {@code from}
     * onward against {@code ctx}, stopping at the first one that parks awaiting a player command.
     * Returns {@code ctx}'s own accumulated event list — the caller's list, appended to in place,
     * so a resuming command's own already-emitted events stay ahead of whatever the pipeline adds.
     *
     * <p>{@code from.side()}/{@code from.abilityIndex()} apply only to {@code from.stage()} itself;
     * every later stage starts at the attacker ({@code BTL-BG-220}), from the start of his own
     * ability list.
     */
    static List<Event> resolveFrom(Ctx ctx, Cursor from) {
        for (Stage stage : Stage.values()) {
            if (stage.ordinal() < from.stage().ordinal()) {
                continue;
            }
            boolean resumingHere = stage == from.stage();
            BattleSide side = resumingHere ? from.side() : BattleSide.ATTACKER;
            int abilityIndex = resumingHere ? from.abilityIndex() : 0;
            StageResult result = switch (stage) {
                case CANCELS -> resolveCancels(ctx);
                case AWAIT_CANCEL_REPLACEMENTS -> awaitCancelReplacements(ctx);
                case PRE_VALUE_FORCED_DESTROY -> resolvePreValueForcedDestroy(ctx, side, abilityIndex);
                case REVEAL -> revealCardsAndValues(ctx);
                case COMPARE_AND_DESTROY -> compareValuesAndDestroy(ctx);
                case AWAIT_TARGET_CHOICES -> awaitTargetChoices(ctx);
                case AWAIT_CLOAK_WITHDRAWALS -> awaitCloakWithdrawals(ctx);
                case END_OF_DESTROY_UNITS -> resolveEndOfDestroyUnitsAbilities(ctx, side, abilityIndex);
                case RECHARGE -> offerRecharge(ctx, side);
                case DISCARD_AND_SPLASH -> discardCardsAndCreditSplash(ctx);
            };
            if (result == StageResult.PAUSED) {
                break;
            }
        }
        return ctx.events;
    }

    // ------------------------------------------------------------------------------------------
    // Stage: CANCELS
    // ------------------------------------------------------------------------------------------

    /**
     * {@code RuleId.KEY_BG_050}/{@code RuleId.KEY_BG_060} (sub-step (a)): Cancel resolves before
     * every other ability, attacker's before defender's. If it empties a side's own standard slot
     * that side owes a replacement and this skirmish parks right here, before any value is ever
     * computed; otherwise the canceled slots are cleared from {@code ctx.skirmish}'s own local view
     * and the pipeline carries on against the post-cancel card set.
     */
    private static StageResult resolveCancels(Ctx ctx) {
        CancelResolution cancels = computeCancels(ctx.state, ctx.catalog, ctx.frame, ctx.skirmishIndex, ctx.skirmish);
        ctx.events.addAll(cancels.events());
        if (!cancels.standardCanceledSides().isEmpty()) {
            ctx.events.add(new Event.CancelReplacementAwaited(
                    ctx.order, ctx.skirmishIndex, cancels.standardCanceledSides()));
            return StageResult.PAUSED;
        }
        ctx.skirmish = withCanceledSlotsCleared(ctx.skirmish, cancels);
        return StageResult.CONTINUE;
    }

    /**
     * {@code RuleId.KEY_BG_050}/{@code RuleId.KEY_BG_060} (sub-step (a)): every card the
     * skirmish's own attacker- or defender-placed cards cancel — {@code Ability.Cancel} abilities
     * resolve before every other ability, attacker's before defender's ({@code KEY-BG-060}),
     * evaluated strictly in that order against {@code skirmish}'s own placement as it stood when
     * {@code Command.ResolveSkirmish} was submitted (before this call's own results are folded): a
     * Cancel-bearing card the attacker's own Cancel just canceled never itself resolves, the
     * natural consequence of evaluating the attacker's ability first and only then checking whether
     * the defender's own Cancel-bearing slot survived. {@code standardCanceledSides} names every
     * side owing a replacement.
     */
    private record CancelResolution(PSet<BattleSide> standardCanceledSides, List<Event.CombatCardCanceled> events) {
    }

    /** Which {@code CombatCardSlot} carries a side's own eligible Cancel ability, and what it targets — see {@link #computeCancels}. */
    private record CancelSource(CombatCardSlot sourceSlot, CombatCardSlot target) {
    }

    private static CancelResolution computeCancels(
            GameState state, Catalog catalog, Frame.BattleFrame frame, int skirmishIndex, Skirmish skirmish) {
        List<Event.CombatCardCanceled> events = new ArrayList<>();
        PSet<BattleSide> standardCanceled = HashTreePSet.empty();
        Set<CombatCardSlot> victimSlotsCanceledByAttacker = new HashSet<>();

        Optional<CancelSource> attackerSource = eligibleCancelSource(
                state, catalog, skirmish, BattleSide.ATTACKER, skirmish.attackerUnit(), frame.attacker());
        if (attackerSource.isPresent()) {
            CombatCardSlot target = attackerSource.get().target();
            Optional<CardId> victim = cardIn(skirmish.cardsOf(BattleSide.DEFENDER), target);
            if (victim.isPresent()) {
                events.add(new Event.CombatCardCanceled(
                        frame.order(), skirmishIndex, BattleSide.DEFENDER, target, victim.get()));
                victimSlotsCanceledByAttacker.add(target);
                if (target == CombatCardSlot.STANDARD) {
                    standardCanceled = standardCanceled.plus(BattleSide.DEFENDER);
                }
            }
        }

        Optional<CancelSource> defenderSource = eligibleCancelSource(
                state, catalog, skirmish, BattleSide.DEFENDER, skirmish.defenderUnit(), frame.defender());
        if (defenderSource.isPresent() && !victimSlotsCanceledByAttacker.contains(defenderSource.get().sourceSlot())) {
            CombatCardSlot target = defenderSource.get().target();
            Optional<CardId> victim = cardIn(skirmish.cardsOf(BattleSide.ATTACKER), target);
            if (victim.isPresent()) {
                events.add(new Event.CombatCardCanceled(
                        frame.order(), skirmishIndex, BattleSide.ATTACKER, target, victim.get()));
                if (target == CombatCardSlot.STANDARD) {
                    standardCanceled = standardCanceled.plus(BattleSide.ATTACKER);
                }
            }
        }
        return new CancelResolution(standardCanceled, events);
    }

    /**
     * {@code side}'s own eligible {@code Ability.Cancel} source, if any: the standard card's own
     * ability, gated by {@code RuleId.BTL_BG_180}'s icon match (no shipped card carries Cancel this
     * way, but the gate is general); otherwise the reinforcement card's own ability, gated by {@code
     * RuleId.BTL_BG_090}/{@code RuleId.BTL_BG_100}'s ordinary eligibility (Hallucination/EMP
     * Shockwave both carry Cancel exactly this way) — an ineligible reinforcement's Cancel never
     * fires, the same "discarded without further effect" treatment every other reinforcement
     * ability already gets.
     */
    private static Optional<CancelSource> eligibleCancelSource(
            GameState state, Catalog catalog, Skirmish skirmish, BattleSide side, UnitId ownFrontLine,
            PlayerId controller) {
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        Optional<CardDef.CombatCard.Standard> standardOpt = placement.standard().isPresent()
                ? CombatCardQuery.asStandard(catalog, placement.standard().get()) : Optional.empty();
        if (standardOpt.isPresent()) {
            CardDef.CombatCard.Standard standard = standardOpt.get();
            Optional<CombatCardSlot> target = cancelTargetOf(standard.abilities());
            // matches reads id/type plus (BW10.3) the live instance's own heroFrom — base entry is
            // correct (SET-BW-008), see SkirmishResolutionDecider.anyUnitMatches.
            if (target.isPresent()
                    && standard.matchingUnits().matches(catalog.units().get(ownFrontLine.type()), state.units().get(ownFrontLine))) {
                return Optional.of(new CancelSource(CombatCardSlot.STANDARD, target.get()));
            }
        }
        Optional<CardDef.CombatCard.Reinforcement> reinforcementOpt = placement.reinforcement().isPresent()
                ? CombatCardQuery.asReinforcement(catalog, placement.reinforcement().get()) : Optional.empty();
        if (reinforcementOpt.isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement = reinforcementOpt.get();
            Optional<CombatCardSlot> target = cancelTargetOf(reinforcement.abilities());
            if (target.isPresent()) {
                Set<UnitId> ownSupport = SkirmishResolutionDecider.ownSupportingUnits(state, skirmish, controller);
                if (CombatValueRules.reinforcementEligible(catalog, state.units(), reinforcement, ownFrontLine, ownSupport)) {
                    return Optional.of(new CancelSource(CombatCardSlot.REINFORCEMENT, target.get()));
                }
            }
        }
        return Optional.empty();
    }

    /** The {@code Ability.Cancel} target among {@code abilities}, if any. */
    private static Optional<CombatCardSlot> cancelTargetOf(PVector<Ability> abilities) {
        for (Ability ability : abilities) {
            if (ability instanceof Ability.Cancel cancel) {
                return Optional.of(cancel.target());
            }
        }
        return Optional.empty();
    }

    /** {@code placement}'s own card in {@code slot}, if any. */
    private static Optional<CardId> cardIn(Skirmish.CardPlacement placement, CombatCardSlot slot) {
        return slot == CombatCardSlot.STANDARD ? placement.standard() : placement.reinforcement();
    }

    /** {@code skirmish} with every {@code cancels}-named slot cleared back to empty. */
    private static Skirmish withCanceledSlotsCleared(Skirmish skirmish, CancelResolution cancels) {
        Skirmish result = skirmish;
        for (Event.CombatCardCanceled event : cancels.events()) {
            result = SkirmishResolutionDecider.clearSlot(result, event.side(), event.slot());
        }
        return result;
    }

    // ------------------------------------------------------------------------------------------
    // Stage: AWAIT_CANCEL_REPLACEMENTS
    // ------------------------------------------------------------------------------------------

    /**
     * {@code RuleId.KEY_BG_050}: parks while any side still owes a replacement standard card. Both
     * sides can owe one at once (a same-skirmish Hallucination-style exchange cancels both standard
     * cards), so this is a barrier, not a per-side hand-off: the pipeline advances only once the
     * last replacement is in.
     */
    private static StageResult awaitCancelReplacements(Ctx ctx) {
        PSet<BattleSide> outstanding = ctx.pending()
                .map(PendingBattleDecision.SkirmishResolution::awaitingCancelReplacement)
                .orElse(HashTreePSet.empty());
        for (Event event : ctx.events) {
            if (event instanceof Event.CancelReplacementFulfilled fulfilled) {
                outstanding = outstanding.minus(fulfilled.side());
            }
        }
        return outstanding.isEmpty() ? StageResult.CONTINUE : StageResult.PAUSED;
    }

    // ------------------------------------------------------------------------------------------
    // Stage: PRE_VALUE_FORCED_DESTROY
    // ------------------------------------------------------------------------------------------

    /**
     * {@code RuleId.BTL_BG_140}/{@code RuleId.BTL_BG_210} (D4/F4, BW9.9): {@code side}'s own
     * {@code AbilityTiming#ON_CARDS_REVEALED}-timed {@code Ability.ForcesOpponentToDestroyMatchingUnit}
     * trigger (Feedback), resolved between {@link #resolveCancels} and sub-step (b)'s value
     * computation. Per {@code RuleId.BTL_BG_210} a card with no printed timing resolves during
     * sub-step (b), which is <em>after</em> sub-step (a)'s reveal ({@code RuleId.BTL_BG_150}) —
     * Feedback's own printed text carries no italicized timing, so this must run post-reveal,
     * pre-value: the pause it opens is preceded by {@link Event.CombatCardsFlipped} (sub-step (a)
     * alone), so the client sees what was actually played before being asked to destroy a unit, and
     * only the still-uncomputed final values are ever deferred — nothing published gets retracted.
     *
     * <p>A fresh entry is {@code side == ATTACKER} at {@code fromIndex == 0}; every resumption
     * carries either a later side or a later ability index (see {@code
     * SkirmishResolutionDecider#decideChooseForcedDestroyTarget}), so the flip fires at most once
     * per skirmish, right before whichever side's trigger pauses first.
     */
    private static StageResult resolvePreValueForcedDestroy(Ctx ctx, BattleSide side, int fromIndex) {
        boolean freshEntry = side == BattleSide.ATTACKER && fromIndex == 0;
        StageResult result = resolvePreValueForcedDestroyFor(ctx, side, fromIndex, freshEntry);
        if (result == StageResult.PAUSED) {
            return result;
        }
        return side == BattleSide.ATTACKER
                ? resolvePreValueForcedDestroyFor(ctx, BattleSide.DEFENDER, 0, freshEntry)
                : StageResult.CONTINUE;
    }

    /**
     * One side's own pre-value triggers, from {@code fromIndex} onward in that side's own active
     * ability list — {@code Event.PreValueForcedDestroyChoiceAwaited} carries the index of whichever
     * one pauses so the resumption picks up at the next, rather than skipping the rest of this
     * side's (D3). {@code mayFlip} carries {@link #resolvePreValueForcedDestroy}'s "this is the
     * skirmish's first entry" fact down to the one place it matters, so {@link
     * Event.CombatCardsFlipped} fires at most once per skirmish: true throughout a fresh entry
     * (either side may be the first to pause), false for a resumption, which always re-enters with
     * the flip already published.
     */
    private static StageResult resolvePreValueForcedDestroyFor(
            Ctx ctx, BattleSide side, int fromIndex, boolean mayFlip) {
        PlayerId ownController = ctx.controllerOf(side);
        PlayerId opposingController = ctx.controllerOf(opposing(side));
        PVector<Ability> abilities = SkirmishResolutionDecider.activeAbilitiesFor(
                ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, side);
        for (int index = fromIndex; index < abilities.size(); index++) {
            if (abilities.get(index) instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy
                    && forcesDestroy.timing() == AbilityTiming.ON_CARDS_REVEALED) {
                PSet<UnitId> candidates = SkirmishResolutionDecider.forcedDestroyCandidates(
                        ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, opposing(side), ownController,
                        opposingController, forcesDestroy, Set.of());
                if (!candidates.isEmpty()) {
                    if (mayFlip) {
                        ctx.events.add(combatCardsFlippedEvent(ctx));
                    }
                    ctx.events.add(new Event.PreValueForcedDestroyChoiceAwaited(
                            ctx.order, ctx.skirmishIndex, side, index));
                    return StageResult.PAUSED;
                }
            }
        }
        return StageResult.CONTINUE;
    }

    /**
     * {@code RuleId.BTL_BG_150}: {@code skirmish}'s own placed cards, sub-step (a)'s "flip face-up"
     * fact alone — {@code standard} is guaranteed present by Step 7 ({@code BTL-BG-070}), so {@code
     * .orElseThrow()} is safe.
     */
    private static Event.CombatCardsFlipped combatCardsFlippedEvent(Ctx ctx) {
        return new Event.CombatCardsFlipped(
                ctx.order, ctx.skirmishIndex, ctx.skirmish.attackerCards().standard().orElseThrow(),
                ctx.skirmish.attackerCards().reinforcement(), ctx.skirmish.defenderCards().standard().orElseThrow(),
                ctx.skirmish.defenderCards().reinforcement());
    }

    // ------------------------------------------------------------------------------------------
    // Stage: REVEAL
    // ------------------------------------------------------------------------------------------

    /**
     * {@code RuleId.BTL_BG_150}/{@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code
     * RuleId.BTL_BG_180} (sub-steps (a) and (b)): both sides' revealed cards and frozen final
     * values, bundled into one {@link Event.SkirmishCardsRevealed}. Never pauses.
     */
    private static StageResult revealCardsAndValues(Ctx ctx) {
        PVector<Ability> attackerActive = SkirmishResolutionDecider.activeAbilitiesFor(
                ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, BattleSide.ATTACKER);
        PVector<Ability> defenderActive = SkirmishResolutionDecider.activeAbilitiesFor(
                ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, BattleSide.DEFENDER);
        CombatValueRules.CapabilityOverrides overrides = ValuePipeline.capabilityOverrides(ctx.catalog,
                ctx.skirmish.attackerUnit(),
                SkirmishResolutionDecider.ownSupportingUnits(ctx.state, ctx.skirmish, ctx.frame.attacker()),
                attackerActive, ctx.skirmish.defenderUnit(),
                SkirmishResolutionDecider.ownSupportingUnits(ctx.state, ctx.skirmish, ctx.frame.defender()),
                defenderActive);

        // GainCondition.HasSufficientStrength (BW9.6, Metabolic Boost) needs the OPPOSING side's
        // own final health already resolved — a one-directional dependency, since the condition is
        // only ever printed on an IsAttacker-gated Gain, so only the attacker's own SideResult ever
        // reads it. The defender is therefore always computed first; its own "opposing final
        // health" input is unused (no defender-side Gain reads it today) and gets a sentinel that
        // provably makes the condition evaluate false rather than true if that ever changes.
        Event.SkirmishCardsRevealed.SideResult defenderResult = sideResult(
                ctx, BattleSide.DEFENDER, attackerActive, overrides,
                SkirmishResolutionDecider.NO_SUFFICIENT_STRENGTH_HEALTH);
        Event.SkirmishCardsRevealed.SideResult attackerResult = sideResult(
                ctx, BattleSide.ATTACKER, defenderActive, overrides, defenderResult.finalHealth());

        ctx.revealed = new Event.SkirmishCardsRevealed(ctx.order, ctx.skirmishIndex, attackerResult, defenderResult);
        ctx.events.add(ctx.revealed);
        return StageResult.CONTINUE;
    }

    /**
     * One side's own {@link Event.SkirmishCardsRevealed.SideResult}, per {@link
     * ValuePipeline#compute}/{@link CombatValueRules#reinforcementEligible}. {@code
     * reinforcementEligible} is computed first: only an eligible reinforcement's {@code
     * abilities} contribute {@code BTL-BG-160} term (3) — the standard card's own term (2) gate
     * ({@code RuleId.BTL_BG_180}) lives inside {@link ValuePipeline#compute} itself, since it needs
     * {@code majorUsed}, which isn't known until the pipeline runs. {@code opposingActiveAbilities}/
     * {@code overrides} are the opposing side's own already-gated active list and the
     * skirmish-wide capability overrides {@link #revealCardsAndValues} computed once for both sides.
     * {@code opposingFinalHealth} is {@code GainCondition.HasSufficientStrength}'s own context
     * (BW9.6) — see {@link #revealCardsAndValues}'s own body for why the defender is always
     * computed first.
     */
    private static Event.SkirmishCardsRevealed.SideResult sideResult(
            Ctx ctx, BattleSide side, PVector<Ability> opposingActiveAbilities,
            CombatValueRules.CapabilityOverrides overrides, int opposingFinalHealth) {
        PlayerId controller = ctx.controllerOf(side);
        UnitId frontLine = ctx.frontLineOf(side);
        UnitId opposingFrontLine = ctx.frontLineOf(opposing(side));
        Skirmish.CardPlacement placement = ctx.skirmish.cardsOf(side);
        CardDef.CombatCard.Standard standard =
                CombatCardQuery.asStandard(ctx.catalog, placement.standard().orElseThrow()).orElseThrow();
        Set<UnitId> ownSupport = SkirmishResolutionDecider.ownSupportingUnits(ctx.state, ctx.skirmish, controller);
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType opposingType = ctx.catalog.units().get(opposingFrontLine.type()).type();

        boolean reinforcementEligible = false;
        PVector<Ability> reinforcementAbilities = TreePVector.empty();
        if (placement.reinforcement().isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement =
                    CombatCardQuery.asReinforcement(ctx.catalog, placement.reinforcement().get()).orElseThrow();
            reinforcementEligible = CombatValueRules.reinforcementEligible(
                    ctx.catalog, ctx.state.units(), reinforcement, frontLine, ownSupport);
            if (reinforcementEligible) {
                reinforcementAbilities = reinforcement.abilities();
            }
        }
        boolean ownBaseInBattleArea = ConstructionQuery.hasFriendlyBaseInArea(
                ctx.state, controller, ctx.frame.planet(), ctx.frame.areaIndex());
        PVector<Ability> playAreaAbilities =
                SkirmishResolutionDecider.playAreaAbilitiesFor(ctx.state, ctx.catalog, ctx.frame, side);
        if (!ownBaseInBattleArea && side == BattleSide.DEFENDER && ScenarioQuery.isEntrenched(
                ctx.state, controller, ctx.frame.planet(), ctx.frame.areaIndex())) {
            // RuleId.SCEN_BW_450: the guard token is a base for his Bunkers, the only Terran cards that
            // ask for one, but not for the Air Support module.
            ownBaseInBattleArea = true;
            playAreaAbilities = TreePVector.from(playAreaAbilities.stream()
                    .filter(ability -> !(ability instanceof Ability.GrantsAntiAircraftDefensesIfOwnBaseInArea))
                    .toList());
        }
        // RuleId.HERO_BW_030: a hero's own "when this hero is a front-line unit, gain ..." clause counts too.
        playAreaAbilities = playAreaAbilities.plusAll(
                SkirmishResolutionDecider.innateAbilitiesFor(ctx.state, ctx.catalog, frontLine, ownSupport));
        // RuleId.SPO_BG_080: +1 attack in every skirmish of a battle that a special Mobilize order started,
        // or an ordinary one that counts as special (RuleId.SPO_BW_037).
        if (side == BattleSide.ATTACKER && SpecialOrderQuery.executesAsSpecial(
                ctx.state, ctx.catalog, ctx.frame.order(), ctx.frame.planet())) {
            playAreaAbilities = playAreaAbilities.plus(SPECIAL_MOBILIZE_BONUS);
        }
        CombatValueRules.SideValues values = ValuePipeline.compute(
                ctx.catalog, ctx.state.units(), ctx.state.ruleset().broodWar(), standard, frontLine, ownSupport,
                opposingType, opposingFrontLine.type(), standard.abilities(), reinforcementAbilities,
                playAreaAbilities, opposingActiveAbilities, overrides, ownBaseInBattleArea, side == BattleSide.ATTACKER,
                opposingFinalHealth);
        // RuleId.DEF_BW_060: a guard token's +2 health doesn't add to other health bonuses, the higher counts.
        int finalHealth = values.finalHealth();
        if (ctx.frame.guardTokenHealthBonus().contains(side)) {
            int cardHealth = values.majorUsed() ? standard.majorHealth() : standard.minorHealth();
            finalHealth = Math.max(
                    finalHealth, cardHealth + BattleAbilityDecider.GUARD_TOKEN_HEALTH_BONUS.healthBonus());
        }

        return new Event.SkirmishCardsRevealed.SideResult(
                placement.standard().orElseThrow(), placement.reinforcement(), reinforcementEligible,
                values.majorUsed(), values.finalAttack(), finalHealth);
    }

    // ------------------------------------------------------------------------------------------
    // Stage: COMPARE_AND_DESTROY
    // ------------------------------------------------------------------------------------------

    /**
     * {@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050} (sub-step (c)):
     * resolves both directions of the skirmish at once — attacker's front line targeting the
     * defender's side, and vice versa — destroying immediately for whichever side(s) need no
     * choice ({@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_050}), and emitting {@link
     * Event.SkirmishTargetChoiceAwaited} naming the sides that still owe a {@code
     * Command.ChooseSkirmishTarget}. Always continues: it is {@link #awaitTargetChoices}, the very
     * next stage, that actually parks on those obligations.
     */
    private static StageResult compareValuesAndDestroy(Ctx ctx) {
        PSet<BattleSide> awaiting = HashTreePSet.empty();
        CombatValueRules.CapabilityOverrides overrides =
                SkirmishResolutionDecider.capabilityOverridesFor(ctx.state, ctx.catalog, ctx.frame, ctx.skirmish);

        if (ctx.revealed.attacker().finalAttack() >= ctx.revealed.defender().finalHealth()) {
            Set<UnitId> defenderSupport =
                    SkirmishResolutionDecider.ownSupportingUnits(ctx.state, ctx.skirmish, ctx.frame.defender());
            CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(
                    ctx.catalog, ctx.skirmish.attackerUnit(), ctx.skirmish.defenderUnit(), defenderSupport, overrides);
            if (outcome instanceof CombatValueRules.TargetOutcome.DestroyFrontLine) {
                destroyOrCloak(ctx, BattleSide.DEFENDER, ctx.skirmish.defenderUnit());
            } else if (outcome instanceof CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits) {
                awaiting = awaiting.plus(BattleSide.DEFENDER);
            }
        }
        if (ctx.revealed.defender().finalAttack() >= ctx.revealed.attacker().finalHealth()) {
            Set<UnitId> attackerSupport =
                    SkirmishResolutionDecider.ownSupportingUnits(ctx.state, ctx.skirmish, ctx.frame.attacker());
            CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(
                    ctx.catalog, ctx.skirmish.defenderUnit(), ctx.skirmish.attackerUnit(), attackerSupport, overrides);
            if (outcome instanceof CombatValueRules.TargetOutcome.DestroyFrontLine) {
                destroyOrCloak(ctx, BattleSide.ATTACKER, ctx.skirmish.attackerUnit());
            } else if (outcome instanceof CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits) {
                awaiting = awaiting.plus(BattleSide.ATTACKER);
            }
        }
        if (!awaiting.isEmpty()) {
            ctx.events.add(new Event.SkirmishTargetChoiceAwaited(ctx.order, ctx.skirmishIndex, awaiting));
        }
        return StageResult.CONTINUE;
    }

    /**
     * {@code RuleId.KEY_BG_020}/{@code RuleId.KEY_BG_030}: {@code victim}, controlled by
     * {@code victimSide}, would be destroyed — appends an ordinary {@link Event.UnitDestroyed}
     * unless {@code victim} is cloaked and undetected ({@code SkirmishResolutionDecider
     * #isCloakedAndUndetected}) and its controller has at least one legal withdrawal destination
     * ({@link BattleOutcomeDecider#canWithdrawCloakedUnit}), in which case it appends {@link Event.CloakWithdrawalAwaited} instead — his own {@code
     * Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal} decides what actually happens to
     * it. {@code RuleId.KEY_BG_030}: with no eligible destination anywhere, cloaking has nothing left
     * to offer, so this destroys {@code victim} after all rather than opening a decision with no
     * legal answer, and says why with {@link Event.CloakWithdrawalImpossible}. {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_220}: either way, also credits
     * the opposing side with {@link Event.SplashTriggerCredited} — a cloak withdrawal still triggers
     * splash, per {@code KEY-BG-220}.
     *
     * <p>Shared with {@code SkirmishResolutionDecider#decideChooseSkirmishTarget}, which destroys
     * the very same way once its own {@code GVF-BG-040} choice lands.
     */
    static void destroyOrCloak(Ctx ctx, BattleSide victimSide, UnitId victim) {
        PlayerId controller = ctx.controllerOf(victimSide);
        BattleSide destroyingSide = opposing(victimSide);
        if (SkirmishResolutionDecider.isCloakedAndUndetected(
                ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, victimSide, victim)) {
            if (BattleOutcomeDecider.canWithdrawCloakedUnit(ctx.state, ctx.catalog, controller, victim, ctx.frame)) {
                ctx.events.add(new Event.CloakWithdrawalAwaited(ctx.order, ctx.skirmishIndex, victimSide, victim));
                ctx.events.add(new Event.SplashTriggerCredited(ctx.order, ctx.skirmishIndex, destroyingSide));
                return;
            }
            ctx.events.add(new Event.CloakWithdrawalImpossible(ctx.order, ctx.skirmishIndex, victimSide, victim));
        }
        ctx.events.add(new Event.UnitDestroyed(
                controller, victim,
                ctx.revealed == null
                        ? hitOn(ctx.skirmish, ctx.skirmishIndex, victimSide, victim)
                        : hitOn(ctx.skirmish, ctx.skirmishIndex, victimSide, victim,
                                finalValuesOf(ctx.revealed, destroyingSide).finalAttack(),
                                finalValuesOf(ctx.revealed, victimSide).finalHealth())));
        ctx.events.add(new Event.SplashTriggerCredited(ctx.order, ctx.skirmishIndex, destroyingSide));
    }

    /** {@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}: as below, with the values {@code skirmish} kept from its reveal. */
    static UnitLossCause hitOn(Skirmish skirmish, int skirmishIndex, BattleSide victimSide, UnitId victim) {
        return hitOn(skirmish, skirmishIndex, victimSide, victim,
                skirmish.revealedFinalAttack().get(opposing(victimSide)),
                skirmish.revealedFinalHealth().get(victimSide));
    }

    /** {@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}: {@code victim} lost to the opposing front-line unit's own attack. */
    private static UnitLossCause hitOn(
            Skirmish skirmish, int skirmishIndex, BattleSide victimSide, UnitId victim, int attack, int health) {
        boolean attackerLost = victimSide == BattleSide.ATTACKER;
        UnitId frontLine = attackerLost ? skirmish.attackerUnit() : skirmish.defenderUnit();
        return new UnitLossCause.SkirmishHit(
                skirmishIndex, attackerLost ? skirmish.defenderUnit() : skirmish.attackerUnit(), attack, health,
                victim.equals(frontLine) ? Optional.empty() : Optional.of(frontLine));
    }

    private static Event.SkirmishCardsRevealed.SideResult finalValuesOf(
            Event.SkirmishCardsRevealed revealed, BattleSide side) {
        return side == BattleSide.ATTACKER ? revealed.attacker() : revealed.defender();
    }

    // ------------------------------------------------------------------------------------------
    // Stage: AWAIT_TARGET_CHOICES
    // ------------------------------------------------------------------------------------------

    /**
     * {@code RuleId.GVF_BG_040}: parks while either side still owes a target choice. Both sides can
     * owe one at once (mutual destruction where each has supporting units to choose among), so this
     * is a barrier: the pipeline advances only once the last choice is in.
     */
    private static StageResult awaitTargetChoices(Ctx ctx) {
        return outstandingTargetChoices(ctx).isEmpty() ? StageResult.CONTINUE : StageResult.PAUSED;
    }

    /**
     * Which sides still owe a {@code GVF-BG-040} target choice: what the resuming command left
     * outstanding if it discharged one ({@code Ctx#targetChoicesRemaining}), else the set this call
     * just published, else {@code frame}'s own pre-call pending.
     */
    private static PSet<BattleSide> outstandingTargetChoices(Ctx ctx) {
        if (ctx.targetChoicesRemaining != null) {
            return ctx.targetChoicesRemaining;
        }
        for (Event event : ctx.events) {
            if (event instanceof Event.SkirmishTargetChoiceAwaited awaited
                    && awaited.skirmishIndex() == ctx.skirmishIndex) {
                return awaited.awaiting();
            }
        }
        return ctx.pending()
                .map(PendingBattleDecision.SkirmishResolution::awaitingTargetChoice)
                .orElse(HashTreePSet.empty());
    }

    // ------------------------------------------------------------------------------------------
    // Stage: AWAIT_CLOAK_WITHDRAWALS
    // ------------------------------------------------------------------------------------------

    /**
     * {@code RuleId.KEY_BG_020}: parks while either side still owes a cloak-withdrawal decision —
     * one this call just opened, or one {@code frame} was already carrying that the resuming
     * command did not discharge. Both sides can owe one at once ({@code
     * PendingBattleDecision.SkirmishResolution#awaitingCloakWithdrawal} is a map for exactly that
     * reason), so this is a barrier.
     */
    private static StageResult awaitCloakWithdrawals(Ctx ctx) {
        PMap<BattleSide, UnitId> outstanding = ctx.cloakWithdrawalsRemaining != null
                ? ctx.cloakWithdrawalsRemaining
                : ctx.pending()
                        .map(PendingBattleDecision.SkirmishResolution::awaitingCloakWithdrawal)
                        .orElse(HashTreePMap.empty());
        for (Event event : ctx.events) {
            if (event instanceof Event.CloakWithdrawalAwaited awaited && awaited.skirmishIndex() == ctx.skirmishIndex) {
                outstanding = outstanding.plus(awaited.side(), awaited.unit());
            }
        }
        return outstanding.isEmpty() ? StageResult.CONTINUE : StageResult.PAUSED;
    }

    // ------------------------------------------------------------------------------------------
    // Stage: END_OF_DESTROY_UNITS
    // ------------------------------------------------------------------------------------------

    /**
     * {@code RuleId.BTL_BG_210} ({@code endOfDestroyUnits} timing): {@code side}'s own
     * end-of-Destroy-Units abilities (Scourge, Spawn Broodling, Nuke, {@code RuleId.KEY_BW_280}
     * Sacrifice, {@code RuleId.KEY_BW_240} Collateral Damage, {@code RuleId.KEY_BW_260} Mind
     * Control — {@code RuleId.BTL_BW_205}'s own sub-step (c) placement of all three, Sacrifice/
     * Collateral Damage during Resolve Skirmishes and Mind Control at the end of this same step),
     * attacker's before defender's ({@code RuleId.BTL_BG_220}: no more specific rule governs this
     * pair, unlike {@code RuleId.KEY_BG_060}'s own Cancel-specific instance of the same principle).
     *
     * <p>A Spawn Broodling or forced-destroy trigger parks this skirmish awaiting
     * {@code Command.ChooseEndOfDestroyUnitsCasualty}/{@code ChooseForcedDestroyTarget},
     * publishing the index of the ability that paused; the resuming
     * command re-enters at {@link Cursor#afterAbility}, so this side's remaining abilities run
     * before the handoff to the defender and, after his, to {@link #offerRecharge}.
     *
     * <p>{@code destroyed} accumulates every unit removed so far this call (not yet reflected in
     * {@code state}), seeded from the events already appended and grown here by Scourge's or
     * Sacrifice's own self-destruct — {@code Ability.Sacrifice} mirrors {@code Ability.Scourge}'s own
     * destroy call but is gated by {@code CombatValueRules#canTarget} (the printed "unless it is
     * unable to attack the opposing front-line unit" carve-out) and carries no opposing-flying-
     * destroy/splash-credit secondary clause. {@code Ability.NukeExtraCasualties}: if the card-playing
     * side's own front-line unit survived, immediately emits {@link Event.ExtraCasualtiesScheduled}
     * rather than destroying anything itself — this event, not a local accumulator, is what survives
     * a possible pause on a later side in the very same call. Collateral Damage is recorded the same
     * way ({@link Event.CollateralDamageTriggered}) and never pauses here: its owner chooses only
     * once every skirmish has resolved ({@code docs/reference/Ambiguous_rules_HQ_revised.pdf}).
     */
    private static StageResult resolveEndOfDestroyUnitsAbilities(Ctx ctx, BattleSide side, int fromIndex) {
        Set<UnitId> destroyed = destroyedUnitsSoFar(ctx.events);
        StageResult result = resolveEndOfDestroyUnitsAbilitiesFor(ctx, side, fromIndex, destroyed);
        if (result == StageResult.PAUSED) {
            return result;
        }
        return side == BattleSide.ATTACKER
                ? resolveEndOfDestroyUnitsAbilitiesFor(ctx, BattleSide.DEFENDER, 0, destroyed)
                : StageResult.CONTINUE;
    }

    /**
     * One side's own end-of-Destroy-Units abilities, from {@code fromIndex} onward — the three that
     * can pause publish their own index, so {@link Cursor#afterAbility} resumes at the next one
     * rather than abandoning the rest of this side's list (D3).
     */
    private static StageResult resolveEndOfDestroyUnitsAbilitiesFor(
            Ctx ctx, BattleSide side, int fromIndex, Set<UnitId> destroyed) {
        UnitId ownFrontLine = ctx.frontLineOf(side);
        UnitId opposingFrontLine = ctx.frontLineOf(opposing(side));
        PlayerId ownController = ctx.controllerOf(side);
        PlayerId opposingController = ctx.controllerOf(opposing(side));

        PVector<Ability> abilities = SkirmishResolutionDecider.endOfDestroyUnitsAbilities(
                ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, side);
        for (int index = fromIndex; index < abilities.size(); index++) {
            Ability ability = abilities.get(index);
            if (ability instanceof Ability.Scourge) {
                if (!SkirmishResolutionDecider.isDestroyed(ctx.state, destroyed, ownFrontLine)) {
                    ctx.events.add(new Event.UnitDestroyed(
                            ownController, ownFrontLine, cardEffect(ctx, side, ability)));
                    destroyed.add(ownFrontLine);
                    // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
                    UnitType opposingType = ctx.catalog.units().get(opposingFrontLine.type()).type();
                    if (opposingType == UnitType.FLYING
                            && !SkirmishResolutionDecider.isDestroyed(ctx.state, destroyed, opposingFrontLine)) {
                        ctx.events.add(new Event.UnitDestroyed(
                                opposingController, opposingFrontLine, cardEffect(ctx, side, ability)));
                        destroyed.add(opposingFrontLine);
                        ctx.events.add(new Event.SplashTriggerCredited(ctx.order, ctx.skirmishIndex, side));
                    }
                }
            } else if (ability instanceof Ability.NukeExtraCasualties) {
                if (!SkirmishResolutionDecider.isDestroyed(ctx.state, destroyed, ownFrontLine)) {
                    ctx.events.add(new Event.ExtraCasualtiesScheduled(ctx.order, side, 2));
                }
            } else if (ability instanceof Ability.SpawnBroodling spawnBroodling) {
                PSet<UnitId> candidates = SkirmishResolutionDecider.spawnBroodlingCandidates(
                        ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, side, spawnBroodling, destroyed);
                if (!candidates.isEmpty()) {
                    ctx.events.add(new Event.EndOfDestroyUnitsCasualtyAwaited(
                            ctx.order, ctx.skirmishIndex, side, index));
                    return StageResult.PAUSED;
                }
            } else if (ability instanceof Ability.MovesWorkerToUnavailablePool) {
                if (ctx.state.players().get(ownController).workerPool().available() > 0) {
                    ctx.events.add(new Event.WorkerMovedToUnavailablePool(ownController, ctx.order, ctx.skirmishIndex));
                }
            } else if (ability instanceof Ability.Sacrifice) {
                // canTarget below only reads canTargetGround/canTargetFlying/type, none of which
                // differ under broodWarUnitOverlays() (SET-BW-008) — base entries are correct.
                UnitDef ownDef = ctx.catalog.units().get(ownFrontLine.type());
                UnitType opposingType = ctx.catalog.units().get(opposingFrontLine.type()).type();
                if (!SkirmishResolutionDecider.isDestroyed(ctx.state, destroyed, ownFrontLine)
                        && CombatValueRules.canTarget(ownDef, opposingType)) {
                    ctx.events.add(new Event.UnitDestroyed(
                            ownController, ownFrontLine, cardEffect(ctx, side, ability)));
                    destroyed.add(ownFrontLine);
                }
            } else if (ability instanceof Ability.GrantsCollateralDamage grantsCollateralDamage) {
                // Recorded, never paused on: the owner's choice waits until every skirmish has
                // resolved (docs/reference/Ambiguous_rules_HQ_revised.pdf, "Collateral Damage
                // Timing"), where survival and candidates are checked again.
                if (!SkirmishResolutionDecider.isDestroyed(ctx.state, destroyed, ownFrontLine)
                        && SkirmishResolutionDecider.collateralDamageConditionsHold(
                                ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, side, grantsCollateralDamage,
                                revealedFinalHealth(ctx, side), revealedFinalHealth(ctx, opposing(side)))) {
                    ctx.events.add(new Event.CollateralDamageTriggered(
                            ctx.order, new TriggeredCollateralDamage(ctx.skirmishIndex, side)));
                }
            } else if (ability instanceof Ability.MindControlsOpponentFrontLine) {
                if (!SkirmishResolutionDecider.isDestroyed(ctx.state, destroyed, opposingFrontLine)
                        && ComponentLimitQuery.mindControlledUnitsInPlay(ctx.state, ownController)
                                < ComponentLimitQuery.MIND_CONTROL_TOKEN_LIMIT
                        && !UnitQuery.isHero(ctx.state.units().get(opposingFrontLine))) {
                    ctx.events.add(new Event.UnitMindControlled(opposingFrontLine, ownController));
                }
            } else if (ability instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy) {
                if (!SkirmishResolutionDecider.forcedDestroyCandidates(
                                ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, opposing(side), ownController,
                                opposingController, forcesDestroy, destroyed)
                        .isEmpty()) {
                    ctx.events.add(new Event.ForcedDestroyChoiceAwaited(
                            ctx.order, ctx.skirmishIndex, side, index));
                    return StageResult.PAUSED;
                }
            }
        }
        return StageResult.CONTINUE;
    }

    /** The cause of a unit lost to {@code ability}, one of {@code side}'s own active abilities in this skirmish. */
    static UnitLossCause cardEffect(Ctx ctx, BattleSide side, Ability ability) {
        PlayerId owner = ctx.controllerOf(side);
        Skirmish.CardPlacement placed = ctx.skirmish.cardsOf(side);
        List<CardId> cards = new ArrayList<>();
        placed.reinforcement().ifPresent(cards::add);
        placed.standard().ifPresent(cards::add);
        Optional<CardId> card = BattleQuery.cardGranting(ctx.state, ctx.catalog, owner, cards, ability);
        if (card.isPresent()) {
            return new UnitLossCause.CardEffect(owner, card, Optional.empty());
        }
        List<UnitId> units = new ArrayList<>(List.of(ctx.frontLineOf(side)));
        units.addAll(SkirmishResolutionDecider.ownSupportingUnits(ctx.state, ctx.skirmish, owner));
        return new UnitLossCause.CardEffect(owner, Optional.empty(), units.stream()
                .filter(unit -> SkirmishResolutionDecider.innateAbilitiesFor(
                        ctx.state, ctx.catalog, unit, Set.of()).contains(ability))
                .findFirst());
    }

    /** Every {@link Event.UnitDestroyed}'s own {@code unit} already appended to {@code events} this call. */
    private static Set<UnitId> destroyedUnitsSoFar(List<Event> events) {
        Set<UnitId> destroyed = new HashSet<>();
        for (Event event : events) {
            if (event instanceof Event.UnitDestroyed destroyedEvent) {
                destroyed.add(destroyedEvent.unit());
            }
        }
        return destroyed;
    }

    // ------------------------------------------------------------------------------------------
    // Stage: RECHARGE
    // ------------------------------------------------------------------------------------------

    /**
     * {@code RuleId.KEY_BW_270} (Recharge, BW8.5): offers {@code side} — then, if {@code side} is
     * the attacker, the defender — any active, not-yet-depleted Recharge grant matching a card that
     * side is about to discard, parking with {@link Event.RechargeChoiceAwaited} on the first one
     * found. The printed "may" is a genuine choice (this Action Phase's one use might be worth more
     * on a card discarded later) rather than an automatic effect, so it cannot simply be applied.
     * {@code Command.UseRecharge}/{@code DeclineRecharge} re-enter at {@link Cursor#after}, so a
     * decline is never re-offered the same card.
     */
    private static StageResult offerRecharge(Ctx ctx, BattleSide side) {
        StageResult result = offerRechargeTo(ctx, side);
        if (result == StageResult.PAUSED) {
            return result;
        }
        return side == BattleSide.ATTACKER ? offerRechargeTo(ctx, BattleSide.DEFENDER) : StageResult.CONTINUE;
    }

    private static StageResult offerRechargeTo(Ctx ctx, BattleSide side) {
        Optional<RechargeCandidate> candidate = rechargeCandidateFor(ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, side);
        if (candidate.isEmpty()) {
            return StageResult.CONTINUE;
        }
        ctx.events.add(new Event.RechargeChoiceAwaited(
                ctx.order, ctx.skirmishIndex, side, candidate.get().slot(), candidate.get().card(),
                candidate.get().grantingTechnology()));
        return StageResult.PAUSED;
    }

    /** {@code side}'s own placed card, if any, matching an active, not-yet-depleted {@code Ability.GrantsRecharge} — see {@link #offerRecharge}. */
    record RechargeCandidate(CombatCardSlot slot, CardId card, CardId grantingTechnology) {
    }

    static Optional<RechargeCandidate> rechargeCandidateFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        PlayerId owner = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        Skirmish.CardPlacement placement = side == BattleSide.ATTACKER ? skirmish.attackerCards() : skirmish.defenderCards();
        PSet<CardId> depleted = ExecutionTurnQuery.currentExecutionFrame(state).rechargeDepletedThisPhase();
        for (CombatCardSlot slot : CombatCardSlot.values()) {
            Optional<CardId> card = slot == CombatCardSlot.STANDARD ? placement.standard() : placement.reinforcement();
            if (card.isEmpty()) {
                continue;
            }
            Optional<CardId> grant = BattleQuery.activeRechargeGrant(state, catalog, owner, slot, depleted);
            if (grant.isPresent()) {
                return Optional.of(new RechargeCandidate(slot, card.get(), grant.get()));
            }
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------------------------------
    // Stage: DISCARD_AND_SPLASH
    // ------------------------------------------------------------------------------------------

    /**
     * {@code RuleId.BTL_BG_130}/{@code RuleId.BTL_BG_230} (sub-step (c) close-out): appends
     * {@link Event.SkirmishResolved} and returns — it does not itself check whether this was the
     * battle's last unresolved skirmish. {@code Decider}'s own auto-transition loop's {@code
     * BattleDecider.autoTransition} arm picks that up uniformly on its next iteration, re-reading
     * {@code BattleQuery.unresolvedSkirmishIndices} against the now-applied state.
     *
     * <p>{@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_160}: splash-trigger crediting reads {@code
     * skirmish.splashTriggeredBy()} (accurate for a cross-call resume, e.g. Spawn Broodling's own
     * pause) unioned with {@link #splashCreditedThisCall}'s own scan of the events accumulated since
     * {@code state} (accurate for same-call credits — {@code ctx.skirmish}, being a local view,
     * never gets one folded back in).
     */
    private static StageResult discardCardsAndCreditSplash(Ctx ctx) {
        PSet<BattleSide> splashTriggeredBy =
                ctx.skirmish.splashTriggeredBy().plusAll(splashCreditedThisCall(ctx.events, ctx.skirmishIndex));
        PVector<TriggeredSplash> triggered = evaluateSplashTriggers(ctx, splashTriggeredBy);
        ctx.events.add(new Event.SkirmishResolved(
                ctx.order, ctx.skirmishIndex,
                SkirmishResolutionDecider.cardsReturningToTechnologyDeck(ctx.catalog, ctx.skirmish), triggered));
        return StageResult.CONTINUE;
    }

    /** {@code Event.SplashTriggerCredited} entries in {@code events} naming {@code skirmishIndex} — this call's own same-skirmish splash credits. */
    private static PSet<BattleSide> splashCreditedThisCall(List<Event> events, int skirmishIndex) {
        PSet<BattleSide> sides = HashTreePSet.empty();
        for (Event event : events) {
            if (event instanceof Event.SplashTriggerCredited credited && credited.skirmishIndex() == skirmishIndex) {
                sides = sides.plus(credited.side());
            }
        }
        return sides;
    }

    /**
     * {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_160}/{@code RuleId.BTL_BG_180}: every
     * {@code engine.state.TriggeredSplash.CardTriggered} entry this skirmish triggers, both sides in
     * turn.
     */
    private static PVector<TriggeredSplash> evaluateSplashTriggers(Ctx ctx, PSet<BattleSide> splashTriggeredBy) {
        List<TriggeredSplash> triggered = new ArrayList<>();
        triggered.addAll(splashTriggersFor(ctx, BattleSide.ATTACKER, splashTriggeredBy));
        triggered.addAll(splashTriggersFor(ctx, BattleSide.DEFENDER, splashTriggeredBy));
        return TreePVector.from(triggered);
    }

    /**
     * {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_220}: {@code side}'s own {@link
     * #splashCandidatesFor} that actually trigger — {@code splash.triggersWithoutDestruction()}
     * (Plague's own override) or {@code splashTriggeredBy.contains(side)} ({@code KEY-BG-150},
     * crediting a cloak withdrawal per {@code KEY-BG-220} — see {@code
     * engine.state.Skirmish.splashTriggeredBy}'s own Javadoc), every one of {@code splash}'s own
     * {@code engine.catalog.GainCondition}s holds ({@code engine.effect.ValuePipeline#conditionsHold},
     * the identical evaluator {@link Ability.Gain} uses), and — if {@code splash.
     * requiresOpposingLacksDetector()} (Spider Mines) — the opposing side currently has no
     * active Detector ({@code SkirmishResolutionDecider#hasActiveDetector}).
     */
    private static List<TriggeredSplash> splashTriggersFor(
            Ctx ctx, BattleSide side, PSet<BattleSide> splashTriggeredBy) {
        boolean destroyedOpposingUnit = splashTriggeredBy.contains(side);
        PlayerId controller = ctx.controllerOf(side);
        UnitId frontLine = ctx.frontLineOf(side);
        UnitId opposingFrontLine = ctx.frontLineOf(opposing(side));
        Set<UnitId> ownSupport = SkirmishResolutionDecider.ownSupportingUnits(ctx.state, ctx.skirmish, controller);
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType opposingFrontLineType = ctx.catalog.units().get(opposingFrontLine.type()).type();
        boolean ownBaseInBattleArea = ConstructionQuery.hasFriendlyBaseInArea(
                ctx.state, controller, ctx.frame.planet(), ctx.frame.areaIndex());
        boolean isAttacker = side == BattleSide.ATTACKER;

        List<TriggeredSplash> triggered = new ArrayList<>();
        for (SplashCandidate candidate : splashCandidatesFor(ctx, side)) {
            Ability.Splash splash = candidate.ability();
            if (!splash.triggersWithoutDestruction() && !destroyedOpposingUnit) {
                continue;
            }
            if (!ValuePipeline.conditionsHold(ctx.catalog, splash.conditions(), ctx.state.units().get(frontLine),
                    frontLine, ownSupport, opposingFrontLineType, opposingFrontLine.type(), ownBaseInBattleArea,
                    isAttacker, SkirmishResolutionDecider.NO_SUFFICIENT_STRENGTH_ATTACK,
                    SkirmishResolutionDecider.NO_SUFFICIENT_STRENGTH_HEALTH, Integer.MIN_VALUE)) {
                continue;
            }
            if (splash.requiresOpposingLacksDetector() && SkirmishResolutionDecider.hasActiveDetector(
                    ctx.state, ctx.catalog, ctx.frame, ctx.skirmish, opposing(side))) {
                continue;
            }
            triggered.add(new TriggeredSplash.CardTriggered(side, candidate.card()));
        }
        return triggered;
    }

    /** One of {@code side}'s own placed cards and its own {@code Ability.Splash} — see {@link #splashCandidatesFor}. */
    private record SplashCandidate(CardId card, Ability.Splash ability) {
    }

    /**
     * {@code RuleId.BTL_BG_180}: {@code side}'s own currently-active {@code Ability.Splash}
     * abilities this skirmish, paired with the card each came from — the standard card's own (gated
     * by the icon match every other standard ability already needs) and the reinforcement's (gated
     * by {@code CombatValueRules.reinforcementEligible}), mirroring {@code
     * SkirmishResolutionDecider#activeAbilitiesFor}'s own gating exactly but keeping each ability's
     * own {@code CardId} rather than merging into one flat list — {@code KEY-BG-210}'s own "goes to
     * its owner's discard pile" needs the specific card. Play-area technologies are deliberately not
     * scanned: no shipped one carries {@code Ability.Splash}, and {@code KEY-BG-210} presumes a card
     * to discard, which a play-area ability (permanent, not placed into any one skirmish) does not have.
     */
    private static List<SplashCandidate> splashCandidatesFor(Ctx ctx, BattleSide side) {
        PlayerId controller = ctx.controllerOf(side);
        UnitId frontLine = ctx.frontLineOf(side);
        Skirmish.CardPlacement placement = ctx.skirmish.cardsOf(side);

        List<SplashCandidate> candidates = new ArrayList<>();
        CardDef.CombatCard.Standard standard =
                CombatCardQuery.asStandard(ctx.catalog, placement.standard().orElseThrow()).orElseThrow();
        // matches reads id/type plus (BW10.3) the live instance's own heroFrom — base entry is
        // correct (SET-BW-008), see SkirmishResolutionDecider.anyUnitMatches.
        if (standard.matchingUnits().matches(
                ctx.catalog.units().get(frontLine.type()), ctx.state.units().get(frontLine))) {
            addSplashCandidates(standard.abilities(), placement.standard().get(), candidates);
        }
        if (placement.reinforcement().isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement =
                    CombatCardQuery.asReinforcement(ctx.catalog, placement.reinforcement().get()).orElseThrow();
            Set<UnitId> ownSupport = SkirmishResolutionDecider.ownSupportingUnits(ctx.state, ctx.skirmish, controller);
            if (CombatValueRules.reinforcementEligible(
                    ctx.catalog, ctx.state.units(), reinforcement, frontLine, ownSupport)) {
                addSplashCandidates(reinforcement.abilities(), placement.reinforcement().get(), candidates);
            }
        }
        return candidates;
    }

    /** Every {@code Ability.Splash} among {@code abilities}, paired with {@code card} — see {@link #splashCandidatesFor}. */
    private static void addSplashCandidates(PVector<Ability> abilities, CardId card, List<SplashCandidate> candidates) {
        for (Ability ability : abilities) {
            if (ability instanceof Ability.Splash splash) {
                candidates.add(new SplashCandidate(card, splash));
            }
        }
    }
}
