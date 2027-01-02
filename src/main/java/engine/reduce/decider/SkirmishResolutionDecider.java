package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.AbilityTiming;
import engine.catalog.CandidateScope;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.EventCardEffect;
import engine.catalog.UnitDef;
import engine.catalog.UnitDefId;
import engine.catalog.UnitIconSet;
import engine.catalog.UnitType;
import engine.command.CollateralDamageChoice;
import engine.command.Command;
import engine.command.Rejection;
import engine.effect.HookPoint;
import engine.effect.HookRegistry;
import engine.effect.ValuePipeline;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.query.CombatCardQuery;
import engine.query.EventCardTurnQuery;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.ScenarioQuery;
import engine.query.UnitDefQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitPredicateQuery;
import engine.query.UnitQuery;
import engine.reduce.applier.Applier;
import engine.rules.CombatValueRules;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Installation;
import engine.state.OrderId;
import engine.state.PendingBattleDecision;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.Skirmish;
import engine.state.TriggeredCollateralDamage;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code BTL-BG-010}'s Step 7 — the <em>command</em> half: every {@code Command} that opens or
 * resumes a skirmish's resolution, each one validating its own preconditions, emitting its own
 * events, and then handing control to {@link SkirmishPipeline#resolveFrom} with the {@link
 * SkirmishPipeline.Cursor} naming where the pipeline picks up. The sequencing itself — which stage
 * follows which, and which pauses block it — lives entirely in {@link SkirmishPipeline}; no handler
 * here knows what comes after its own resumption point.
 *
 * <p>This class also owns the Step 7 rule evaluation that both the pipeline's stages and these
 * validators need: which abilities are currently active for a side ({@link #activeAbilitiesFor},
 * which every other Battle decider reaches into too), whether a unit is cloaked and undetected
 * ({@link #isCloakedAndUndetected}) or has Detector ({@link #hasActiveDetector}), and the candidate
 * pools each pause offers ({@link #spawnBroodlingCandidates}, {@link #collateralDamageCandidates},
 * {@link #forcedDestroyCandidates}) — recomputed fresh on both sides of a pause rather than
 * threaded across it.
 */
final class SkirmishResolutionDecider {

    private SkirmishResolutionDecider() {
    }

    /**
     * {@code GainCondition.HasSufficientStrength} (BW9.6): sentinel values supplied wherever the
     * condition's real inputs are unavailable or provably irrelevant (the defender's own {@code
     * opposingFinalHealth} in {@code SkirmishPipeline#revealCardsAndValues}, and both values in
     * {@code SkirmishPipeline#splashTriggersFor}/{@link #collateralDamageConditionsHold}, since no
     * printed {@code Splash}/{@code GrantsCollateralDamage} carries this condition) — chosen so
     * {@code ownFinalAttack >= opposingFinalHealth} is false regardless of what real attack/health
     * values could ever be.
     */
    static final int NO_SUFFICIENT_STRENGTH_ATTACK = Integer.MIN_VALUE;
    static final int NO_SUFFICIENT_STRENGTH_HEALTH = Integer.MAX_VALUE;

    /**
     * {@code RuleId.BTL_BG_130} (Step 7): {@code resolve.player()} must be the open {@code
     * Frame.BattleFrame}'s {@code attacker}; no other skirmish may already be mid-resolution
     * ({@code frame.resolvingSkirmish()} empty — its facets are concurrent, not alternative, so one
     * check covers all of them); {@code resolve.skirmishIndex()} must name a not-yet-resolved
     * skirmish ({@code BattleQuery.isSkirmishResolved}). Everything the rules then do to the
     * skirmish is {@link SkirmishPipeline}'s, entered at its first stage.
     */
    static Decider.DecideOutcome decideResolveSkirmish(GameState state, Catalog catalog, Command.ResolveSkirmish resolve) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, resolve.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.step() != BattleStep.RESOLVE_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.BTL_BG_130));
        }
        if (!resolve.player().equals(frame.attacker())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(frame.attacker(), resolve.player(), RuleId.BTL_BG_130));
        }
        if (frame.resolvingSkirmish().isPresent()) {
            return new Decider.DecideOutcome.Refused(new Rejection.SkirmishResolutionPending(
                    frame.resolvingSkirmish().get().skirmishIndex(), RuleId.BTL_BG_130));
        }
        if (resolve.skirmishIndex() < 0 || resolve.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(resolve.skirmishIndex(), RuleId.BTL_BG_130));
        }
        if (BattleQuery.isSkirmishResolved(frame, resolve.skirmishIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyResolved(resolve.skirmishIndex(), RuleId.BTL_BG_130));
        }

        SkirmishPipeline.Ctx ctx = contextFor(state, catalog, frame, resolve.order(), resolve.skirmishIndex(),
                frame.skirmishes().get(resolve.skirmishIndex()), new ArrayList<>());
        return new Decider.DecideOutcome.Decided(
                SkirmishPipeline.resolveFrom(ctx, SkirmishPipeline.Cursor.at(SkirmishPipeline.Stage.CANCELS)));
    }

    /** A fresh {@link SkirmishPipeline.Ctx} — the one place this class constructs the pipeline's working set. */
    private static SkirmishPipeline.Ctx contextFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish, List<Event> events) {
        return new SkirmishPipeline.Ctx(state, catalog, frame, order, skirmishIndex, skirmish, events);
    }

    /**
     * {@code RuleId.GVF_BG_040} (Step 7 sub-step (c)): {@code choose.player()} must control the
     * side named by the pending skirmish's own {@code awaitingTargetChoice}; {@code choose.target()}
     * must be one of the candidates {@code CombatValueRules.targetOutcome} recomputes for that side
     * (pure given nothing else touches a skirmish's cards or supporting units between {@code
     * Command.ResolveSkirmish} and this command). Destroys {@code choose.target()} for its own
     * controller and hands back to the pipeline at its target-choice barrier, which advances only
     * once every awaited side has chosen.
     */
    static Decider.DecideOutcome decideChooseSkirmishTarget(
            GameState state, Catalog catalog, Command.ChooseSkirmishTarget choose) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, choose.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.step() != BattleStep.RESOLVE_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.GVF_BG_040));
        }
        if (frame.resolvingSkirmish().isEmpty()
                || frame.resolvingSkirmish().get().skirmishIndex() != choose.skirmishIndex()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoSkirmishTargetChoicePending(RuleId.GVF_BG_040));
        }
        PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().get();
        Optional<BattleSide> side = BattleDecider.sideOf(frame, choose.player());
        if (side.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotABattleParticipant(choose.player(), RuleId.GVF_BG_040));
        }
        if (!pending.awaitingTargetChoice().contains(side.get())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAwaitingTargetChoice(choose.player(), RuleId.GVF_BG_040));
        }

        Skirmish skirmish = frame.skirmishes().get(choose.skirmishIndex());
        BattleSide pendingSide = side.get();
        BattleSide attackingSide = pendingSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        UnitId attackingFrontLine = attackingSide == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        UnitId pendingFrontLine = pendingSide == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        PlayerId pendingController = pendingSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        Set<UnitId> pendingSupport = ownSupportingUnits(state, frame, skirmish, pendingController);

        CombatValueRules.CapabilityOverrides overrides = capabilityOverridesFor(state, catalog, frame, skirmish);
        CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(
                catalog, state.ruleset().broodWar(), attackingFrontLine, pendingFrontLine, pendingSupport, overrides);
        if (!(outcome instanceof CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits choice)
                || !choice.candidates().contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAValidTarget(choose.target(), RuleId.GVF_BG_040));
        }

        SkirmishPipeline.Ctx ctx = contextFor(
                state, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish, new ArrayList<>());
        SkirmishPipeline.destroyOrCloak(ctx, pendingSide, choose.target());
        PSet<BattleSide> remaining = pending.awaitingTargetChoice().minus(pendingSide);
        if (!remaining.isEmpty()) {
            ctx.events.add(new Event.SkirmishTargetChoiceAwaited(choose.order(), choose.skirmishIndex(), remaining));
        }
        int choiceSettledAt = ctx.events.size();
        ctx.targetChoicesRemaining = remaining;
        List<Event> events = SkirmishPipeline.resolveFrom(
                ctx, SkirmishPipeline.Cursor.at(SkirmishPipeline.Stage.AWAIT_TARGET_CHOICES));
        // rulesEngine#52: the last choice in, but the pipeline parked on something else before
        // Event.SkirmishResolved could blanket-clear pending (a cloak withdrawal destroyOrCloak just
        // opened for the chosen target, an end-of-Destroy-Units ability) — publish the now-empty
        // set so the pending record stops offering a choice this command already discharged.
        boolean resolved = events.stream().anyMatch(event -> event instanceof Event.SkirmishResolved settled
                && settled.skirmishIndex() == choose.skirmishIndex());
        if (remaining.isEmpty() && !resolved) {
            events.add(choiceSettledAt,
                    new Event.SkirmishTargetChoiceAwaited(choose.order(), choose.skirmishIndex(), remaining));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.KEY_BG_020}: the pipeline entry {@link BattleOutcomeDecider}'s own {@code
     * Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal} hand back through once they have
     * emitted their own events — {@code resolvedSide}'s obligation is discharged, and the pipeline
     * parks again if anything else about this skirmish is still outstanding.
     *
     * <p>Re-entry is at {@code AWAIT_TARGET_CHOICES}, the <em>first</em> of the two barriers, not at
     * the cloak barrier this command actually discharged: {@code COMPARE_AND_DESTROY} can open a
     * cloak withdrawal for one side and a {@code GVF-BG-040} target choice for the other in the same
     * call, and the two commands that settle them may arrive in either order. Resuming at the cloak
     * barrier alone would skip straight past a still-outstanding target choice — the gap-fix this
     * entry point exists to close (see {@code
     * BattleDeciderTest#theAttackersWithdrawalWaitsForTheDefendersTargetChoice}).
     * Re-entering at an earlier barrier is always safe because a barrier does no work of its own;
     * it only reads whether its obligation is still outstanding. A withdrawal that an ability caused
     * ({@code SkirmishResolution.withdrawalAbility}) instead resumes right after that ability.
     */
    static List<Event> resumeAfterCloakWithdrawal(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            List<Event> events) {
        GameState after = Applier.applyAll(state, events);
        Frame.BattleFrame current = (Frame.BattleFrame) after.flow().stack().get(0);
        SkirmishPipeline.Ctx ctx = contextFor(
                after, catalog, current, order, skirmishIndex, current.skirmishes().get(skirmishIndex), events);
        SkirmishPipeline.Cursor from = frame.resolvingSkirmish()
                .flatMap(PendingBattleDecision.SkirmishResolution::withdrawalAbility)
                .map(ability -> SkirmishPipeline.Cursor.afterAbility(
                        ability.kind() == PendingBattleDecision.AbilityPause.Kind.PRE_VALUE_FORCED_DESTROY
                                ? SkirmishPipeline.Stage.PRE_VALUE_FORCED_DESTROY
                                : SkirmishPipeline.Stage.END_OF_DESTROY_UNITS,
                        ability.side(), ability.abilityIndex()))
                .orElse(SkirmishPipeline.Cursor.at(SkirmishPipeline.Stage.AWAIT_TARGET_CHOICES));
        return SkirmishPipeline.resolveFrom(ctx, from);
    }

    /**
     * What destroys the unit whose withdrawal {@code side} declines or can no longer make: the
     * ability behind it if there was one, else the opposing front-line unit's attack.
     */
    static UnitLossCause withdrawalCause(
            GameState state, Catalog catalog, Frame.BattleFrame frame, int skirmishIndex, BattleSide side, UnitId unit) {
        Skirmish skirmish = frame.skirmishes().get(skirmishIndex);
        Optional<PendingBattleDecision.AbilityPause> settled =
                frame.resolvingSkirmish().flatMap(PendingBattleDecision.SkirmishResolution::withdrawalAbility);
        if (settled.isEmpty()) {
            return SkirmishPipeline.hitOn(skirmish, skirmishIndex, side, unit);
        }
        PendingBattleDecision.AbilityPause pause = settled.get();
        PVector<Ability> abilities = pause.kind() == PendingBattleDecision.AbilityPause.Kind.PRE_VALUE_FORCED_DESTROY
                ? activeAbilitiesFor(state, catalog, frame, skirmish, pause.side())
                : endOfDestroyUnitsAbilities(state, catalog, frame, skirmish, pause.side());
        return SkirmishPipeline.cardEffect(
                contextFor(state, catalog, frame, frame.order(), skirmishIndex, skirmish, new ArrayList<>()),
                pause.side(), abilities.get(pause.abilityIndex()));
    }

    /**
     * {@code RuleId.BTL_BG_150}/{@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code
     * RuleId.BTL_BG_180}: {@code side}'s own currently-active abilities for {@code skirmish} — the
     * standard card's own {@code RuleId.BTL_BG_180}-gated list, plus the reinforcement's if {@code
     * CombatValueRules.reinforcementEligible} holds, plus each present unit's own printed {@link
     * #innateAbilitiesFor} — the same {@link ValuePipeline#activeAbilities} gate the value
     * computation itself feeds into {@link ValuePipeline#compute}, exposed standalone so callers
     * that need a side's active list without a full value computation (capability overrides,
     * end-of-Destroy-Units abilities, cloak/detector checks) don't have to derive it from a
     * {@code SideResult} indirectly.
     */
    static PVector<Ability> activeAbilitiesFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        UnitId frontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        CardDef.CombatCard.Standard standard =
                CombatCardQuery.asStandard(catalog, placement.standard().orElseThrow()).orElseThrow();
        Set<UnitId> ownSupport = ownSupportingUnits(state, frame, skirmish, controller);

        PVector<Ability> reinforcementAbilities = TreePVector.empty();
        if (placement.reinforcement().isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement =
                    CombatCardQuery.asReinforcement(catalog, placement.reinforcement().get()).orElseThrow();
            if (reinforcementActive(state, catalog, frame, skirmish, side, reinforcement)) {
                reinforcementAbilities = reinforcement.abilities();
            }
        }
        return ValuePipeline.activeAbilities(
                catalog, state.units(), standard, frontLine, standard.abilities(), reinforcementAbilities,
                playAreaAbilitiesFor(state, catalog, frame, side))
                .plusAll(innateAbilitiesFor(state, catalog, frontLine, ownSupport));
    }

    /**
     * {@code RuleId.BTL_BG_090}/{@code RuleId.BTL_BG_100}, and {@code RuleId.BTL_BG_110}/{@code
     * RuleId.BTL_BG_190}: whether {@code side}'s {@code reinforcement} has its effect — as settled at
     * the reveal once that has happened, whatever became of the units since.
     */
    static boolean reinforcementActive(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side,
            CardDef.CombatCard.Reinforcement reinforcement) {
        if (!skirmish.revealedFinalHealth().isEmpty()) {
            return skirmish.eligibleReinforcements().contains(side);
        }
        boolean attacker = side == BattleSide.ATTACKER;
        return CombatValueRules.reinforcementEligible(
                catalog, state.units(), reinforcement, attacker ? skirmish.attackerUnit() : skirmish.defenderUnit(),
                ownSupportingUnits(state, frame, skirmish, attacker ? frame.attacker() : frame.defender()));
    }

    /**
     * {@code RuleId.KEY_BW_280}: whether {@code side}'s front-line unit has Sacrifice itself and
     * something to use it on. It attacks the opposing front-line unit, or its supporting units if it
     * can't target that one; Sacrifice is ignored if it can attack neither, or if everything it
     * could attack is cloaked and undetected. Units the skirmish has already removed still count.
     */
    static boolean sacrificesItself(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        boolean attacker = side == BattleSide.ATTACKER;
        UnitId ownFrontLine = attacker ? skirmish.attackerUnit() : skirmish.defenderUnit();
        if (!innateAbilitiesFor(state, catalog, ownFrontLine, Set.of()).contains(new Ability.Sacrifice())) {
            return false;
        }
        BattleSide opposingSide = attacker ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        PlayerId ownController = attacker ? frame.attacker() : frame.defender();
        UnitId opposingFrontLine = attacker ? skirmish.defenderUnit() : skirmish.attackerUnit();
        UnitDef own = UnitDefQuery.of(catalog, state.ruleset().broodWar(), ownFrontLine.type());
        Predicate<UnitId> attackable = unit -> CombatValueRules.canTarget(own, catalog.units().get(unit.type()).type());
        Set<UnitId> targets = attackable.test(opposingFrontLine)
                ? Set.of(opposingFrontLine)
                : skirmish.supportingUnits().stream()
                        .filter(unit -> {
                            Unit entity = state.units().get(unit);
                            return !ownController.equals(entity == null ? unit.owner() : UnitQuery.controllerOf(entity));
                        })
                        .filter(attackable)
                        .collect(Collectors.toSet());
        return targets.stream().anyMatch(
                unit -> !isCloakedAndUndetected(state, catalog, frame, skirmish, opposingSide, unit));
    }

    /**
     * {@code RuleId.KEY_BG_040} (Science Vessel's own printed Detector trait): {@code frontLine}'s
     * and each of {@code support}'s own catalog-printed {@code UnitDef.abilities} — unconditional
     * and ungated the same way {@link #playAreaAbilitiesFor}'s abilities are, since a unit's own
     * printed trait needs no {@code BTL-BG-180} icon match or reinforcement-eligibility check the
     * way a Combat card's own {@code abilities()} do. {@code RuleId.KEY_BW_250} (BW8.1, Lurker/Dark
     * Templar's own printed Cloaking): this is the same pool, so a printed {@code
     * Ability.GrantsCloaking} entry reaches {@link #isCloakedAndUndetected} with no card in play at
     * all needed to grant it — no separate branch exists or is needed for the Brood War case.
     * {@code RuleId.KEY_BW_280} (BW8.2, Zerg Scourge's own Sacrifice overlay): {@link UnitDefQuery
     * #of} rather than a plain {@code catalog.units().get(...)} read, since Scourge's Sacrifice
     * trait lives on its {@code broodWarUnitOverlays()} entry, not its base one — the one call site
     * this milestone wires the overlay accessor into (see that class's own Javadoc).
     *
     * <p>{@code HERO-BW-030} (BW10.4, F3/F4): each present unit's own hero-granted abilities
     * ({@link #heroInnateAbilities}) pool in the same ungated way — a hero's own trailing clauses
     * are self-gated by {@code GainCondition.OwnFrontLineIs(UnitIconSet.Hero(...))} on whichever of
     * them are {@code Ability.Gain}s, so pooling from a <em>supporting</em> hero is exactly as safe
     * as pooling his printed {@code UnitDef.abilities} would be — {@code ValuePipeline
     * #conditionsHold} evaluates that condition against the skirmish's real front line, not against
     * whichever unit contributed the ability, so a supporting hero's own "when this hero is a
     * front-line unit" clause correctly evaluates false.
     *
     * <p>{@code HERO-BW-030} (BW10.6, Sarah Kerrigan): each unit's own printed {@code
     * UnitDef.abilities} are filtered through {@link CombatValueRules#heroSuppressedTraits} first
     * (F3 — the seam BW8.2 built for exactly this) — Kerrigan's own Infested Terran figure prints
     * {@code Ability.Sacrifice} same as any other, but her granting card lists it as a trait she
     * lacks, so it never reaches the pool for her instance while an ordinary Infested Terran's
     * still does.
     */
    static PVector<Ability> innateAbilitiesFor(
            GameState state, Catalog catalog, UnitId frontLine, Set<UnitId> support) {
        boolean broodWar = state.ruleset().broodWar();
        PVector<Ability> result = printedAbilitiesFor(catalog, broodWar, frontLine, state.units().get(frontLine))
                .plusAll(heroInnateAbilities(catalog, state.units().get(frontLine)));
        for (UnitId unit : support) {
            result = result.plusAll(printedAbilitiesFor(catalog, broodWar, unit, state.units().get(unit)))
                    .plusAll(heroInnateAbilities(catalog, state.units().get(unit)));
        }
        return result;
    }

    /**
     * {@code unitId}'s own printed {@code UnitDef.abilities}, minus whichever ones {@code
     * CombatValueRules#heroSuppressedTraits} names for {@code instance} (BW10.6, Sarah Kerrigan) —
     * a no-op pass-through for any non-hero instance, since that always returns empty.
     */
    private static PVector<Ability> printedAbilitiesFor(Catalog catalog, boolean broodWar, UnitId unitId, Unit instance) {
        PVector<Ability> printed = TreePVector.from(UnitDefQuery.of(catalog, broodWar, unitId.type()).abilities());
        PVector<Ability> suppressed = CombatValueRules.heroSuppressedTraits(catalog, instance);
        if (suppressed.isEmpty()) {
            return printed;
        }
        PVector<Ability> filtered = TreePVector.empty();
        for (Ability ability : printed) {
            if (!suppressed.contains(ability)) {
                filtered = filtered.plus(ability);
            }
        }
        return filtered;
    }

    /**
     * {@code HERO-BW-030}: {@code instance}'s own hero-granted abilities ({@code
     * CombatValueRules#heroAbilities}), minus whichever one is that hero's own whole-battle
     * start-of-battle clause — Raynor's {@code Ability.GrantsBattleWideBonus} (gap-fix: granted
     * automatically by {@code BattleDecider#battleInitEvents}, see {@code
     * docs/plans/gap-fix-raynor-automatic-bonus-plan.md}) or Zeratul's {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} at {@code AbilityTiming#START_OF_BATTLE}
     * (`Command.UseHeroStartOfBattleAbility`, {@code BattleAbilityDecider#heroStartOfBattleAbilityOf})
     * — since both take effect once for the whole battle, not per skirmish this method's own
     * front-line/support split iterates. Filtered by identity, not by {@code
     * engine.effect.HookRegistry#pointOf}: {@code GrantsBattleWideBonus} itself classifies at {@code
     * HookPoint#COMPUTE_VALUES} (it's read additively once installed), so a {@code HookPoint}-based
     * filter would miss it and pool it a second time here — {@link #playAreaAbilitiesFor} already
     * appends the whole-battle grants {@code Frame.BattleFrame.battleWideBonus}/{@code
     * heroBattleWideBonus} installed, every skirmish, regardless of this method's own split.
     */
    private static PVector<Ability> heroInnateAbilities(Catalog catalog, Unit instance) {
        PVector<Ability> result = TreePVector.empty();
        for (Ability ability : CombatValueRules.heroAbilities(catalog, instance)) {
            boolean wholeBattleClause = ability instanceof Ability.GrantsBattleWideBonus
                    || (ability instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy
                            && forcesDestroy.timing() == AbilityTiming.START_OF_BATTLE);
            if (!wholeBattleClause) {
                result = result.plus(ability);
            }
        }
        return result;
    }

    /**
     * {@code KEY-BG-130}: {@code side}'s own controller's currently-owned {@code
     * TechnologyOutcome.PermanentPlayAreaEffect} abilities (Defense Matrix, Cloaking Field,
     * Metabolic Boost, Parasite) — unlike a Combat card's, these apply for as long as the
     * technology stays in {@code Player.playAreaTechnologies}, not just one skirmish, so they carry
     * no {@code BTL-BG-180} icon gate of their own ({@link ValuePipeline#activeAbilities} appends
     * them ungated). {@code frame.battleWideBonus()} (Flawless Defense/Attack Plan, {@code
     * BTL-BG-030}'s shared Step-2 slot) and {@code frame.heroBattleWideBonus()} ({@code
     * HERO-BW-030}, Raynor's own automatic grant) are folded in the same ungated way — both are
     * whole-battle grants no less permanent, for the purposes of this one battle, than an owned
     * Technology card. They are deliberately separate {@code Ability} instances rather than merged
     * into one, so a side that has both gets them summed additively by {@link
     * ValuePipeline#applyAdditiveBonuses}, which sums every {@code Ability.GrantsBattleWideBonus}
     * instance it's handed rather than expecting exactly one. The guard token's own bonus is not
     * among them: {@code DEF-BW-060} doesn't add it up, see {@code SkirmishPipeline#sideResult}.
     */
    static PVector<Ability> playAreaAbilitiesFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, BattleSide side) {
        PlayerId player = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        PVector<Ability> abilities = BattleQuery.playAreaAbilitiesFor(state, catalog, player);
        Ability.GrantsBattleWideBonus bonus = frame.battleWideBonus().get(side);
        if (bonus != null) {
            abilities = abilities.plus(bonus);
        }
        Ability.GrantsBattleWideBonus heroBonus = frame.heroBattleWideBonus().get(side);
        if (heroBonus != null) {
            abilities = abilities.plus(heroBonus);
        }
        // BW11 (Heroic Strategy): the active Strategy card's own standing battle grant.
        for (EventCardEffect effect : EventCardTurnQuery.activeStrategyEffects(state, catalog, player)) {
            if (effect instanceof EventCardEffect.GrantsBattleAbilities grant) {
                abilities = abilities.plusAll(grant.abilities());
            }
        }
        return abilities;
    }

    /**
     * {@code RuleId.GVF_BG_020}: the skirmish-wide capability overrides Lockdown/Dark Swarm
     * currently impose, recomputed fresh from {@code state}/{@code skirmish} — the same
     * "recompute, don't persist" treatment {@link #endOfDestroyUnitsAbilities} already gives a
     * side's active abilities.
     */
    static CombatValueRules.CapabilityOverrides capabilityOverridesFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish) {
        PVector<Ability> attackerActive = activeAbilitiesFor(state, catalog, frame, skirmish, BattleSide.ATTACKER);
        PVector<Ability> defenderActive = activeAbilitiesFor(state, catalog, frame, skirmish, BattleSide.DEFENDER);
        return ValuePipeline.capabilityOverrides(catalog,
                skirmish.attackerUnit(), ownSupportingUnits(state, frame, skirmish, frame.attacker()), attackerActive,
                skirmish.defenderUnit(), ownSupportingUnits(state, frame, skirmish, frame.defender()), defenderActive);
    }

    /**
     * {@code RuleId.KEY_BG_020}/{@code RuleId.KEY_BG_040}: whether {@code
     * victim} currently has cloaking active — one of {@code victimSide}'s own active {@code
     * Ability.GrantsCloaking} abilities names a matching unit type, or {@code
     * Ability.GrantsCloakingIfSupportingUnitPresent} (Cloaking Field — Protoss) does and its own
     * required supporting unit (an Arbiter) is present — and is not detected: the opposing side has
     * no active {@code Ability.GrantsDetector} (one such ability anywhere on that side cancels every
     * one of {@code victimSide}'s own cloaked units in this skirmish, {@code KEY-BG-040}'s own "one
     * front-line or supporting unit with detector suffices"), no active {@code
     * Ability.GrantsDetectorIfUnitPresent} (Parasite) whose own required unit (a Queen) is present,
     * and hasn't triggered a whole-battle Detector grant ({@code Frame.BattleFrame.
     * battleWideDetector}, Observers/Scanner Sweep).
     */
    static boolean isCloakedAndUndetected(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide victimSide,
            UnitId victim) {
        PlayerId ownController = victimSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        Set<UnitId> ownSupport = ownSupportingUnits(state, frame, skirmish, ownController);
        PVector<Ability> own = activeAbilitiesFor(state, catalog, frame, skirmish, victimSide);
        boolean cloaked = false;
        // UnitIconSet.matches below reads id/type plus (BW10.3) the live instance's own
        // heroFrom — the def half never differs under broodWarUnitOverlays() (SET-BW-008).
        // Sarah Kerrigan's own Psionic Storm and Cloaking (BW10.3) grants Cloaking to
        // UnitIconSet.Hero(SARAH_KERRIGAN), which only the live instance can identify.
        UnitDef victimDef = catalog.units().get(victim.type());
        Unit victimUnit = state.units().get(victim);
        for (Ability ability : HookRegistry.at(HookPoint.GRANT_KEYWORD, own)) {
            if (ability instanceof Ability.GrantsCloaking grants && grants.targets().matches(victimDef, victimUnit)) {
                cloaked = true;
            } else if (ability instanceof Ability.GrantsCloakingIfSupportingUnitPresent grants
                    && grants.targets().matches(victimDef, victimUnit)
                    && hasUnitOfType(ownSupport, grants.requiredSupportingUnit())) {
                cloaked = true;
            }
        }
        if (!cloaked) {
            return false;
        }
        BattleSide opposingSide = victimSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        return !hasActiveDetector(state, catalog, frame, skirmish, opposingSide);
    }

    /**
     * {@code RuleId.KEY_BG_040}: whether {@code side} currently has Detector active in {@code
     * skirmish} — a whole-battle grant ({@code Frame.BattleFrame.battleWideDetector}, {@code
     * BTL-BG-030}'s Observers/Scanner Sweep) or one of {@code side}'s own currently-active {@code
     * Ability.GrantsDetector}/{@code GrantsDetectorIfUnitPresent} (Parasite, gated on its own
     * required unit's presence)/{@code GrantsDetectorIfOwnBaseInArea} ({@code RuleId.MOD_BG_040},
     * Air Support's Cloaking Detector — gated on a base in the battle's own area, the only
     * one of the three whose condition isn't itself part of {@code active}'s already-gated list).
     * Shared by {@link #isCloakedAndUndetected}'s own opposing-side check and Spider Mines'
     * own {@code Ability.Splash.requiresOpposingLacksDetector} gate.
     */
    static boolean hasActiveDetector(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        if (frame.battleWideDetector().contains(side)) {
            return true;
        }
        PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        UnitId frontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        Set<UnitId> support = ownSupportingUnits(state, frame, skirmish, controller);
        PVector<Ability> active = activeAbilitiesFor(state, catalog, frame, skirmish, side);
        for (Ability ability : HookRegistry.at(HookPoint.GRANT_KEYWORD, active)) {
            if (ability instanceof Ability.GrantsDetector) {
                return true;
            }
            // matches only reads id/type — base entry is correct (SET-BW-008), see anyUnitMatches.
            // No printed GrantsDetectorIfUnitPresent carries a UnitIconSet.Hero requirement
            // (BW10.3), so the live instance is never consulted here — null is safe.
            if (ability instanceof Ability.GrantsDetectorIfUnitPresent grants
                    && (grants.requiredUnit().matches(catalog.units().get(frontLine.type()), null)
                            || anyUnitMatches(catalog, support, grants.requiredUnit()))) {
                return true;
            }
            if (ability instanceof Ability.GrantsDetectorIfOwnBaseInArea
                    && ConstructionQuery.hasFriendlyBaseInArea(state, controller, frame.planet(), frame.areaIndex())) {
                return true;
            }
        }
        return false;
    }

    /** Whether any unit in {@code units} is exactly {@code type} — Cloaking Field's own presence gate. */
    private static boolean hasUnitOfType(Set<UnitId> units, UnitDefId type) {
        return units.stream().anyMatch(unit -> unit.type().equals(type));
    }

    /**
     * Whether any unit in {@code units} matches {@code icons} — Parasite's own presence gate.
     * {@code catalog.units().get} rather than {@code UnitDefQuery.of}: {@code matches} only reads
     * id/type, neither of which differs under {@code broodWarUnitOverlays()} ({@code SET-BW-008}).
     */
    static boolean anyUnitMatches(Catalog catalog, Set<UnitId> units, UnitIconSet icons) {
        return units.stream().anyMatch(unit -> icons.matches(catalog.units().get(unit.type()), null));
    }

    /**
     * {@code controller}'s own units among {@code skirmish.supportingUnits()} — both sides share the
     * one unsplit set. A unit that withdrew ({@code RuleId.KEY_BG_020}) no longer supports.
     */
    static Set<UnitId> ownSupportingUnits(
            GameState state, Frame.BattleFrame frame, Skirmish skirmish, PlayerId controller) {
        Set<UnitId> result = new HashSet<>();
        for (UnitId unit : skirmish.supportingUnits()) {
            Unit entity = state.units().get(unit);
            if (entity != null && UnitLocationQuery.isInArea(entity, frame.planet(), frame.areaIndex())
                    && UnitQuery.controllerOf(entity).equals(controller)) {
                result.add(unit);
            }
        }
        return result;
    }

    /**
     * {@code RuleId.KEY_BW_270} (Recharge, BW8.5): {@code player} — named by {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingRechargeChoice} for his side, the grant's own
     * owner — settles that choice. {@code accept} true is {@code Command.UseRecharge} (also emits
     * {@code Event.CardRecharged}); false is {@code Command.DeclineRecharge} (bare {@code
     * Event.RechargeChoiceResolved} only). Hands back to the pipeline at the side after this one,
     * so a decline is never re-offered the same card.
     */
    private static Decider.DecideOutcome decideRechargeChoice(
            GameState state, Catalog catalog, PlayerId player, OrderId order, int skirmishIndex, boolean accept) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, order);
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.resolvingSkirmish().isEmpty() || frame.resolvingSkirmish().get().skirmishIndex() != skirmishIndex
                || frame.resolvingSkirmish().get().awaitingRechargeChoice().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoRechargeChoicePending(RuleId.KEY_BW_270));
        }
        BattleSide side = frame.resolvingSkirmish().get().awaitingRechargeChoice().get();
        PlayerId expected = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!player.equals(expected)) {
            return new Decider.DecideOutcome.Refused(new Rejection.NotYourTurn(expected, player, RuleId.KEY_BW_270));
        }
        if (frame.step() == BattleStep.RESOLVE_SPLASH_DAMAGE) {
            return new Decider.DecideOutcome.Decided(
                    BattleDecider.settleSplashCardRecharge(state, catalog, frame, skirmishIndex, side, accept));
        }

        Skirmish skirmish = frame.skirmishes().get(skirmishIndex);
        SkirmishPipeline.Ctx ctx = contextFor(state, catalog, frame, order, skirmishIndex, skirmish, new ArrayList<>());
        ctx.events.add(new Event.RechargeChoiceResolved(order, skirmishIndex, side));
        if (accept) {
            SkirmishPipeline.RechargeCandidate candidate =
                    SkirmishPipeline.rechargeCandidateFor(ctx, side).orElseThrow();
            ctx.events.add(new Event.CardRecharged(
                    order, skirmishIndex, side, candidate.slot(), candidate.card(), candidate.grantingTechnology()));
        }
        return new Decider.DecideOutcome.Decided(SkirmishPipeline.resolveFrom(
                ctx, SkirmishPipeline.Cursor.after(SkirmishPipeline.Stage.RECHARGE, side)));
    }

    /** {@code Command.UseRecharge}: see {@link #decideRechargeChoice}. */
    static Decider.DecideOutcome decideUseRecharge(GameState state, Catalog catalog, Command.UseRecharge use) {
        return decideRechargeChoice(state, catalog, use.player(), use.order(), use.skirmishIndex(), true);
    }

    /** {@code Command.DeclineRecharge}: see {@link #decideRechargeChoice}. */
    static Decider.DecideOutcome decideDeclineRecharge(GameState state, Catalog catalog, Command.DeclineRecharge decline) {
        return decideRechargeChoice(state, catalog, decline.player(), decline.order(), decline.skirmishIndex(), false);
    }

    /**
     * {@code RuleId.KEY_BG_120}: among {@code skirmish}'s own placed standard/reinforcement
     * cards (both sides), those carrying {@code Ability.ReturnsToTechnologyDeck} (Increased
     * Carrier/Reaver Capacity, Nuke) — {@code Applier}'s own {@code Event.SkirmishResolved} fold
     * files these into their owner's Technology deck instead of his discard pile. Checked directly
     * against the card's own full ability list, not {@link ValuePipeline#activeAbilities}'s {@code
     * BTL-BG-180} gate: the keyword fires whenever the card was genuinely used, regardless of
     * whether its own major/minor ability applied that particular time.
     */
    static PSet<CardId> cardsReturningToTechnologyDeck(Catalog catalog, Skirmish skirmish) {
        Set<CardId> result = new HashSet<>();
        addIfReturnsToTechnologyDeck(catalog, skirmish.attackerCards(), result);
        addIfReturnsToTechnologyDeck(catalog, skirmish.defenderCards(), result);
        return HashTreePSet.from(result);
    }

    private static void addIfReturnsToTechnologyDeck(Catalog catalog, Skirmish.CardPlacement placement, Set<CardId> result) {
        placement.standard().ifPresent(id -> addIfReturnsToTechnologyDeck(catalog, id, result));
        placement.reinforcement().ifPresent(id -> addIfReturnsToTechnologyDeck(catalog, id, result));
    }

    private static void addIfReturnsToTechnologyDeck(Catalog catalog, CardId id, Set<CardId> result) {
        PVector<Ability> abilities = CombatCardQuery.abilitiesOf(catalog, id);
        if (abilities.stream().anyMatch(a -> a instanceof Ability.ReturnsToTechnologyDeck)) {
            result.add(id);
        }
    }

    /** {@code skirmish} with {@code side}'s own {@code slot} cleared back to empty — mirrors {@code BattleApplier}'s own equivalent fold. */
    static Skirmish clearSlot(Skirmish skirmish, BattleSide side, CombatCardSlot slot) {
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        Skirmish.CardPlacement updated = slot == CombatCardSlot.STANDARD
                ? new Skirmish.CardPlacement(Optional.empty(), placement.reinforcement(), false, placement.faceUp())
                : new Skirmish.CardPlacement(
                        placement.standard(), Optional.empty(), placement.standardFromDeck(), placement.faceUp());
        return withCardsOf(skirmish, side, updated);
    }

    /** {@code skirmish} with {@code side}'s own standard slot set to {@code card} — the local view a Cancel replacement's own continuation reveals against. */
    static Skirmish withStandardCard(Skirmish skirmish, BattleSide side, CardId card, boolean fromDeck, boolean faceUp) {
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        Skirmish.CardPlacement updated =
                new Skirmish.CardPlacement(Optional.of(card), placement.reinforcement(), fromDeck, faceUp);
        return withCardsOf(skirmish, side, updated);
    }

    private static Skirmish withCardsOf(Skirmish skirmish, BattleSide side, Skirmish.CardPlacement updated) {
        return side == BattleSide.ATTACKER
                ? new Skirmish(
                        skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(), updated,
                        skirmish.defenderCards())
                : new Skirmish(
                        skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(),
                        skirmish.attackerCards(), updated);
    }

    /**
     * {@code RuleId.KEY_BG_050}: {@code side}'s own Cancel replacement standard card ({@code
     * placementEvent}) is in — appends it plus {@link Event.CancelReplacementFulfilled}, and hands
     * back to the pipeline at its Cancel-replacement barrier, which advances only once nobody else
     * still owes one. {@code effectiveSkirmish} is the local view reflecting {@code side}'s
     * brand-new card, which {@code state} does not yet carry.
     */
    static List<Event> fulfillCancelReplacement(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            BattleSide side, Event placementEvent, Skirmish effectiveSkirmish) {
        SkirmishPipeline.Ctx ctx =
                contextFor(state, catalog, frame, order, skirmishIndex, effectiveSkirmish, new ArrayList<>());
        ctx.events.add(placementEvent);
        ctx.events.add(new Event.CancelReplacementFulfilled(order, skirmishIndex, side));
        return SkirmishPipeline.resolveFrom(
                ctx, SkirmishPipeline.Cursor.at(SkirmishPipeline.Stage.AWAIT_CANCEL_REPLACEMENTS));
    }

    /** Whether {@code unit} is already gone — this call's own {@code destroyed} accumulator, or already removed from {@code state}. */
    static boolean isDestroyed(GameState state, Set<UnitId> destroyed, UnitId unit) {
        return destroyed.contains(unit) || !state.units().containsKey(unit);
    }

    /** Whether {@code unit} is destroyed or has withdrawn ({@code RuleId.KEY_BG_020}), so nothing in the skirmish can hit it any more. */
    static boolean hasLeftSkirmish(GameState state, Frame.BattleFrame frame, Set<UnitId> destroyed, UnitId unit) {
        return isDestroyed(state, destroyed, unit)
                || !UnitLocationQuery.isInArea(state.units().get(unit), frame.planet(), frame.areaIndex());
    }

    /**
     * {@code side}'s own {@code HookPoint#END_OF_DESTROY_UNITS} abilities, recomputed fresh from
     * {@code state} via {@link #activeAbilitiesFor} (mirrors {@link #decideChooseSkirmishTarget}'s
     * own "pure given nothing else touches a skirmish's cards or supporting units" recomputation,
     * rather than threading {@code Event.SkirmishCardsRevealed} across a possible {@code
     * Command.ChooseEndOfDestroyUnitsCasualty} pause boundary).
     */
    static PVector<Ability> endOfDestroyUnitsAbilities(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        return HookRegistry.at(HookPoint.END_OF_DESTROY_UNITS, activeAbilitiesFor(state, catalog, frame, skirmish, side));
    }

    /**
     * {@code ability}'s own eligible casualty pool: {@code abilityOwnerSide}'s opponent's front-line
     * and supporting units present in {@code skirmish}, restricted to {@code UnitType.GROUND} and
     * {@code ability.eligibleTargets()}'s own printed list, excluding anything already destroyed.
     */
    static PSet<UnitId> spawnBroodlingCandidates(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide abilityOwnerSide,
            Ability.SpawnBroodling ability, Set<UnitId> destroyed) {
        BattleSide opponentSide = abilityOwnerSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        UnitId opponentFrontLine = opponentSide == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        PlayerId opponentController = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();

        Set<UnitId> pool = new HashSet<>();
        pool.add(opponentFrontLine);
        pool.addAll(ownSupportingUnits(state, frame, skirmish, opponentController));

        PSet<UnitId> candidates = HashTreePSet.empty();
        for (UnitId unit : pool) {
            if (hasLeftSkirmish(state, frame, destroyed, unit)) {
                continue;
            }
            // RuleId.HERO_BW_070 (D3): a hero is never a legal Spawn Broodling target.
            if (UnitQuery.isHero(state.units().get(unit))) {
                continue;
            }
            // type/matches never differ under broodWarUnitOverlays() (SET-BW-008). The live
            // instance is never consulted (null): heroes are already excluded above (HERO-BW-070).
            UnitDef def = catalog.units().get(unit.type());
            if (def.type() != UnitType.GROUND || !ability.eligibleTargets().matches(def, null)) {
                continue;
            }
            candidates = candidates.plus(unit);
        }
        return candidates;
    }

    /**
     * The open {@code Frame.BattleFrame.pending}'s own {@link PendingBattleDecision.AbilityPause} —
     * present only if it names {@code skirmishIndex} and was opened by {@code kind}. Every {@code
     * decideChoose*} validator below starts here: one slot holds whichever ability parked the
     * skirmish, so "is this command's own pause the one outstanding?" is a single {@code kind}
     * comparison rather than a per-keyword facet lookup that a stale sibling could also answer.
     */
    private static Optional<PendingBattleDecision.AbilityPause> abilityPause(
            Frame.BattleFrame frame, int skirmishIndex, PendingBattleDecision.AbilityPause.Kind kind) {
        return frame.resolvingSkirmish()
                .filter(resolution -> resolution.skirmishIndex() == skirmishIndex)
                .flatMap(PendingBattleDecision.SkirmishResolution::awaitingAbilityChoice)
                .filter(pause -> pause.kind() == kind);
    }

    /**
     * {@code abilityOwnerSide}'s own end-of-Destroy-Units ability at {@code abilityIndex}, as
     * {@code type} — the ability that opened this pause, addressed by the index {@link
     * PendingBattleDecision.AbilityPause} recorded rather than by scanning for the first of its own
     * kind, which mis-answered for a side holding two (D3/D4). The list is recomputed here and
     * indexed on the same reasoning every Step-7 candidate pool is recomputed rather than threaded
     * (see {@link PendingBattleDecision.AbilityPause}'s own Javadoc): nothing between the pause and
     * its answering command touches the skirmish's cards or supporting units, so it comes back
     * identical. A mismatch is an engine bug, not a bad command — the pause could only have been
     * installed by this pipeline emitting the index — so it throws rather than rejecting.
     */
    private static <A extends Ability> A pausingAbility(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide abilityOwnerSide,
            int abilityIndex, Class<A> type) {
        PVector<Ability> abilities = endOfDestroyUnitsAbilities(state, catalog, frame, skirmish, abilityOwnerSide);
        if (abilityIndex < abilities.size() && type.isInstance(abilities.get(abilityIndex))) {
            return type.cast(abilities.get(abilityIndex));
        }
        throw new IllegalStateException(
                "AbilityPause at index " + abilityIndex + " names no " + type.getSimpleName() + " in "
                        + abilityOwnerSide + "'s end-of-Destroy-Units abilities: " + abilities);
    }

    /**
     * {@code BTL-BG-210} (Spawn Broodling): {@code choose.player()} must control the side
     * opposing the open {@code Frame.BattleFrame.pending}'s own {@link
     * PendingBattleDecision.AbilityPause.Kind#SPAWN_BROODLING} pause; {@code choose.target()} must
     * be one of {@link #spawnBroodlingCandidates}'s own recomputed candidates (pure given nothing
     * else touches the skirmish between the trigger and this command). Destroys {@code
     * choose.target()}, or lets it withdraw if it is cloaked ({@code RuleId.KEY_BG_020}), then hands
     * back to the pipeline at the ability after the one that paused. Never credits splash damage
     * ({@code RuleId.KEY_BG_150}): that takes a unit destroyed by the attack itself.
     */
    static Decider.DecideOutcome decideChooseEndOfDestroyUnitsCasualty(
            GameState state, Catalog catalog, Command.ChooseEndOfDestroyUnitsCasualty choose) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, choose.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        Optional<PendingBattleDecision.AbilityPause> pauseOpt = abilityPause(
                frame, choose.skirmishIndex(), PendingBattleDecision.AbilityPause.Kind.SPAWN_BROODLING);
        if (pauseOpt.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoEndOfDestroyUnitsChoicePending(RuleId.BTL_BG_210));
        }
        PendingBattleDecision.AbilityPause pause = pauseOpt.get();
        BattleSide abilityOwner = pause.side();
        BattleSide opponentSide = abilityOwner == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        PlayerId expected = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!choose.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, choose.player(), RuleId.BTL_BG_210));
        }

        Skirmish skirmish = frame.skirmishes().get(choose.skirmishIndex());
        Ability.SpawnBroodling ability = pausingAbility(
                state, catalog, frame, skirmish, abilityOwner, pause.abilityIndex(), Ability.SpawnBroodling.class);
        PSet<UnitId> candidates = spawnBroodlingCandidates(
                state, catalog, frame, skirmish, abilityOwner, ability, new HashSet<>());
        if (!candidates.contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAnEligibleCasualty(choose.target(), RuleId.BTL_BG_210));
        }

        SkirmishPipeline.Ctx ctx = contextFor(
                state, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish, new ArrayList<>());
        if (SkirmishPipeline.destroyOrWithdraw(ctx, opponentSide, choose.target(),
                SkirmishPipeline.cardEffect(ctx, abilityOwner, ability), Optional.of(pause))) {
            return new Decider.DecideOutcome.Decided(ctx.events);
        }
        return new Decider.DecideOutcome.Decided(SkirmishPipeline.resolveFrom(ctx, SkirmishPipeline.Cursor.afterAbility(
                SkirmishPipeline.Stage.END_OF_DESTROY_UNITS, abilityOwner, pause.abilityIndex())));
    }

    /**
     * F6 (BW9.4, Improved Flyer attack): whether {@code grantsCollateralDamage}'s own {@code
     * conditions} hold for {@code side}'s front line — evaluated through the identical {@code
     * ValuePipeline#conditionsHold} switch {@link Ability.Gain}/{@link Ability.Splash} already use,
     * fed the same facts {@code SkirmishPipeline#splashTriggersFor} computes for its own conditions
     * check. Every other printed carrier (Siege Mode, Increased Reaver Capacity) has an empty
     * condition list, which trivially holds. {@code ownFinalHealth}/{@code opposingFinalHealth}
     * (BW11, Heroic Strategy) are both sides' final health values as revealed at {@code
     * BTL-BG-180}, feeding {@code GainCondition.ExceedsOpposingHealthBy}.
     */
    static boolean collateralDamageConditionsHold(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side,
            Ability.GrantsCollateralDamage grantsCollateralDamage, int ownFinalHealth, int opposingFinalHealth) {
        PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        UnitId frontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        UnitId opposingFrontLine = side == BattleSide.ATTACKER ? skirmish.defenderUnit() : skirmish.attackerUnit();
        Set<UnitId> ownSupport = ownSupportingUnits(state, frame, skirmish, controller);
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType opposingFrontLineType = catalog.units().get(opposingFrontLine.type()).type();
        boolean ownBaseInBattleArea =
                ConstructionQuery.hasFriendlyBaseInArea(state, controller, frame.planet(), frame.areaIndex());
        boolean isAttacker = side == BattleSide.ATTACKER;
        return ValuePipeline.conditionsHold(catalog, grantsCollateralDamage.conditions(), state.units().get(frontLine),
                frontLine, ownSupport, opposingFrontLineType, opposingFrontLine.type(), ownBaseInBattleArea, isAttacker,
                NO_SUFFICIENT_STRENGTH_ATTACK, opposingFinalHealth, ownFinalHealth);
    }

    /**
     * {@code RuleId.KEY_BW_240}'s own recomputed candidate set for {@code side}'s Collateral
     * Damage trigger — the subset of {@code DestroyBase}/{@code DestroyInstallation}/{@code
     * DestroyAllWorkers} actually legal in the battle's own area: an enemy base or installation
     * present there, or the opposing side currently having at least one worker assigned to the
     * area's own Resource card. Pure given nothing else touches the area's own bases,
     * installations, or worker assignments between the trigger and a possible {@code
     * Command.ChooseCollateralDamageTarget} — the same recomputation shape {@link
     * #spawnBroodlingCandidates} already uses.
     */
    static Set<CollateralDamageChoice> collateralDamageCandidates(
            GameState state, Frame.BattleFrame frame, BattleSide side) {
        PlayerId ownController = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        PlayerId opposingController = side == BattleSide.ATTACKER ? frame.defender() : frame.attacker();

        Set<CollateralDamageChoice> candidates = new HashSet<>();
        if (ConstructionQuery.enemyBaseInArea(state, ownController, frame.planet(), frame.areaIndex()).isPresent()) {
            candidates.add(new CollateralDamageChoice.DestroyBase());
        }
        if (ConstructionQuery.enemyInstallationInArea(state, ownController, frame.planet(), frame.areaIndex())
                .filter(installation -> !ScenarioQuery.isIndestructible(state, installation.id())).isPresent()) {
            candidates.add(new CollateralDamageChoice.DestroyInstallation());
        }
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(frame.planet(), frame.areaIndex());
        Integer working = state.players().get(opposingController).workerPool().working().get(card);
        if (working != null && working > 0) {
            candidates.add(new CollateralDamageChoice.DestroyAllWorkers());
        }
        return candidates;
    }

    /**
     * {@code RuleId.KEY_BW_240}, checked once every skirmish has resolved ({@code
     * docs/reference/Ambiguous_rules_HQ_revised.pdf}, "Collateral Damage Timing"): whether {@code
     * entry} still owes its owner a choice — its front-line unit was not destroyed at any point
     * during the Resolve Skirmishes step (it is still in play; a later withdrawal or retreat does
     * not matter, the printed text triggers "even if the unit is later forced to retreat or
     * withdraw"), and {@link #collateralDamageCandidates} is non-empty right now (an earlier entry
     * may already have destroyed the only enemy base, installation or workers).
     */
    static boolean collateralDamageStillDue(GameState state, Frame.BattleFrame frame, TriggeredCollateralDamage entry) {
        Skirmish skirmish = frame.skirmishes().get(entry.skirmishIndex());
        UnitId frontLine = entry.side() == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        return state.units().containsKey(frontLine)
                && !collateralDamageCandidates(state, frame, entry.side()).isEmpty();
    }

    /**
     * {@code RuleId.KEY_BW_240} (Collateral Damage): only once every skirmish has resolved, {@code
     * choose.skirmishIndex()} must name the skirmish of the next due {@code
     * Frame.BattleFrame.triggeredCollateralDamage} entry ({@code
     * BattleQuery.nextCollateralDamageEntry}), and {@code choose.player()} must be that entry's own
     * side's controller — the grant's owner chooses, unlike {@code
     * Command.ChooseEndOfDestroyUnitsCasualty}'s opponent-chooses shape. {@code choose.choice()}
     * must be one of {@link #collateralDamageCandidates}'s own freshly recomputed set. Destroys the
     * named base/installation/worker set and settles the entry ({@link
     * Event.CollateralDamageResolved}); {@code BattleDecider.autoTransition} then moves on to the
     * next entry, or to Step 8.
     */
    static Decider.DecideOutcome decideChooseCollateralDamageTarget(
            GameState state, Catalog catalog, Command.ChooseCollateralDamageTarget choose) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, choose.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        Optional<TriggeredCollateralDamage> next = BattleQuery.nextCollateralDamageEntry(frame);
        if (next.isEmpty() || next.get().skirmishIndex() != choose.skirmishIndex()
                || !collateralDamageStillDue(state, frame, next.get())) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoCollateralDamageChoicePending(RuleId.KEY_BW_240));
        }
        TriggeredCollateralDamage entry = next.get();
        BattleSide side = entry.side();
        PlayerId expected = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!choose.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, choose.player(), RuleId.KEY_BW_240));
        }

        Set<CollateralDamageChoice> candidates = collateralDamageCandidates(state, frame, side);
        if (!candidates.contains(choose.choice())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.CollateralDamageChoiceNotEligible(choose.choice(), RuleId.KEY_BW_240));
        }

        PlayerId opposingController = side == BattleSide.ATTACKER ? frame.defender() : frame.attacker();
        List<Event> events = new ArrayList<>();
        switch (choose.choice()) {
            case CollateralDamageChoice.DestroyBase ignored -> {
                Base base = ConstructionQuery.enemyBaseInArea(state, expected, frame.planet(), frame.areaIndex())
                        .orElseThrow();
                events.add(new Event.BaseDestroyed(base.id().owner(), base.id()));
            }
            case CollateralDamageChoice.DestroyInstallation ignored -> {
                Installation installation = ConstructionQuery
                        .enemyInstallationInArea(state, expected, frame.planet(), frame.areaIndex()).orElseThrow();
                events.add(new Event.InstallationDestroyed(installation.id().owner(), installation.id()));
            }
            case CollateralDamageChoice.DestroyAllWorkers ignored -> {
                ResourceCardId.AreaResourceCardId card =
                        new ResourceCardId.AreaResourceCardId(frame.planet(), frame.areaIndex());
                events.add(new Event.WorkersDestroyedOnResourceCard(opposingController, card));
            }
        }
        events.add(new Event.CollateralDamageResolved(frame.order(), entry));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * F13 (BW8.6)/D4 (BW9.9): {@code opposingController}'s own units matching {@code
     * ability.predicate()} ({@code engine.query.UnitPredicateQuery}, D2/BW9.10; {@code
     * abilityOwnerController}'s own units are what {@code UnitPredicate.CostBelowUnitCount}
     * counts), excluding anything already destroyed, drawn from {@code ability.scope()}'s own pool
     * — {@code CandidateScope.BATTLE} reads {@code engine.query.BattleQuery#unitsInContestedArea}
     * (battle-wide, unlike {@link #spawnBroodlingCandidates}); {@code CandidateScope.SKIRMISH}
     * reads {@code opposingSide}'s own front-line unit plus {@link #ownSupportingUnits} in {@code
     * skirmish} only (Feedback's own "assist units in the skirmish"). Pure given nothing else
     * touches the candidate pool between the trigger and a possible {@code
     * Command.ChooseForcedDestroyTarget}/{@code ChooseStartOfBattleForcedDestroyTarget} — the same
     * recomputation shape {@link #spawnBroodlingCandidates}/{@link #collateralDamageCandidates}
     * already use.
     */
    static PSet<UnitId> forcedDestroyCandidates(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide opposingSide,
            PlayerId abilityOwnerController, PlayerId opposingController,
            Ability.ForcesOpponentToDestroyMatchingUnit ability, Set<UnitId> destroyed) {
        Set<UnitId> pool;
        if (ability.scope() == CandidateScope.SKIRMISH) {
            UnitId opposingFrontLine =
                    opposingSide == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
            pool = new HashSet<>(ownSupportingUnits(state, frame, skirmish, opposingController));
            pool.add(opposingFrontLine);
        } else {
            pool = new HashSet<>(BattleQuery.unitsInContestedArea(state, frame, opposingController));
        }
        PSet<UnitId> candidates = HashTreePSet.empty();
        for (UnitId unit : pool) {
            if (hasLeftSkirmish(state, frame, destroyed, unit)) {
                continue;
            }
            if (UnitPredicateQuery.matches(state, catalog, frame, abilityOwnerController, unit, ability.predicate())) {
                candidates = candidates.plus(unit);
            }
        }
        return candidates;
    }

    /**
     * F13 (BW8.6)/D4 (BW9.9): {@code choose.player()} must be the side opposing whichever side the
     * open {@code Frame.BattleFrame.pending}'s own forced-destroy {@link
     * PendingBattleDecision.AbilityPause} names — the ability owner's opponent, the same
     * opponent-chooses shape {@link #decideChooseEndOfDestroyUnitsCasualty} uses. {@code
     * choose.target()} must be one of {@link #forcedDestroyCandidates}'s own recomputed candidates.
     * Destroys {@code choose.target()}, then hands back to the pipeline at whichever of the two
     * Step-7 timings opened this pause.
     *
     * <p>Which one that is comes from the pause's own {@link
     * PendingBattleDecision.AbilityPause#kind}, recorded when the pipeline parked. It used to be
     * re-derived instead, by scanning the side's active abilities for the first of this type and
     * reading its {@code timing()} — which answers for the wrong ability whenever a side holds one
     * of each timing, validating the command against the wrong candidate pool and resuming at the
     * wrong stage. See {@code BattleDeciderTest#forcedDestroyResumesAtTheTimingThatActuallyPaused}.
     *
     * <p>For {@link PendingBattleDecision.AbilityPause.Kind#PRE_VALUE_FORCED_DESTROY}, {@code
     * choose.target()}'s own destruction is folded into a local {@code state} first ({@code
     * Applier.applyAll}) so the resumption recomputes candidate pools/reinforcement eligibility
     * against a state that already reflects it (D5: an opponent's reinforcement whose last matching
     * unit just died goes inert on its own, the same live-recomputation {@link
     * #decideChooseSkirmishTarget} already relies on).
     */
    static Decider.DecideOutcome decideChooseForcedDestroyTarget(
            GameState state, Catalog catalog, Command.ChooseForcedDestroyTarget choose) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, choose.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        Optional<PendingBattleDecision.AbilityPause> pauseOpt = abilityPause(
                        frame, choose.skirmishIndex(), PendingBattleDecision.AbilityPause.Kind.FORCED_DESTROY)
                .or(() -> abilityPause(frame, choose.skirmishIndex(),
                        PendingBattleDecision.AbilityPause.Kind.PRE_VALUE_FORCED_DESTROY));
        if (pauseOpt.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoForcedDestroyChoicePending(RuleId.BTL_BG_210));
        }
        PendingBattleDecision.AbilityPause pause = pauseOpt.get();
        boolean preValue = pause.kind() == PendingBattleDecision.AbilityPause.Kind.PRE_VALUE_FORCED_DESTROY;
        BattleSide abilityOwner = pause.side();
        BattleSide opponentSide = abilityOwner == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        PlayerId abilityOwnerController = abilityOwner == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        PlayerId expected = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!choose.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, choose.player(), RuleId.BTL_BG_210));
        }

        Skirmish skirmish = frame.skirmishes().get(choose.skirmishIndex());
        // The pre-value pause iterates the unfiltered active list, the end-of-Destroy-Units one the
        // HookPoint-filtered list, so each kind's own abilityIndex addresses its own list.
        Ability.ForcesOpponentToDestroyMatchingUnit ability = preValue
                ? pausingPreValueAbility(state, catalog, frame, skirmish, abilityOwner, pause.abilityIndex())
                : pausingAbility(state, catalog, frame, skirmish, abilityOwner, pause.abilityIndex(),
                        Ability.ForcesOpponentToDestroyMatchingUnit.class);
        PSet<UnitId> candidates = forcedDestroyCandidates(
                state, catalog, frame, skirmish, opponentSide, abilityOwnerController, expected, ability,
                new HashSet<>());
        if (!candidates.contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAnEligibleCasualty(choose.target(), RuleId.BTL_BG_210));
        }

        List<Event> events = new ArrayList<>();
        SkirmishPipeline.Ctx before =
                contextFor(state, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish, events);
        if (SkirmishPipeline.destroyOrWithdraw(before, opponentSide, choose.target(),
                SkirmishPipeline.cardEffect(before, abilityOwner, ability), Optional.of(pause))) {
            return new Decider.DecideOutcome.Decided(events);
        }
        GameState resumeState = preValue ? Applier.applyAll(state, events) : state;
        SkirmishPipeline.Stage stage = preValue
                ? SkirmishPipeline.Stage.PRE_VALUE_FORCED_DESTROY
                : SkirmishPipeline.Stage.END_OF_DESTROY_UNITS;
        SkirmishPipeline.Ctx ctx =
                contextFor(resumeState, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish, events);
        return new Decider.DecideOutcome.Decided(SkirmishPipeline.resolveFrom(
                ctx, SkirmishPipeline.Cursor.afterAbility(stage, abilityOwner, pause.abilityIndex())));
    }

    /**
     * {@link #pausingAbility}'s pre-value counterpart: {@code SkirmishPipeline}'s own {@code
     * PRE_VALUE_FORCED_DESTROY} stage iterates the whole active list rather than the {@code
     * HookPoint.END_OF_DESTROY_UNITS} subsequence, so its published index addresses that list. Same
     * recompute-and-index reasoning, same "a mismatch is an engine bug" throw.
     */
    private static Ability.ForcesOpponentToDestroyMatchingUnit pausingPreValueAbility(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide abilityOwnerSide,
            int abilityIndex) {
        PVector<Ability> abilities = activeAbilitiesFor(state, catalog, frame, skirmish, abilityOwnerSide);
        if (abilityIndex < abilities.size()
                && abilities.get(abilityIndex) instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy) {
            return forcesDestroy;
        }
        throw new IllegalStateException(
                "AbilityPause at index " + abilityIndex + " names no ForcesOpponentToDestroyMatchingUnit in "
                        + abilityOwnerSide + "'s active abilities: " + abilities);
    }
}
