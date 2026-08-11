package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.AbilityTiming;
import engine.catalog.CandidateScope;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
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
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.ExecutionTurnQuery;
import engine.query.SpecialOrderQuery;
import engine.query.UnitDefQuery;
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
import engine.state.TriggeredSplash;
import engine.state.Unit;
import engine.state.UnitId;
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
 * {@code BTL-BG-010}'s Step 7, resolving one skirmish at a time: reveal ({@code
 * Command.ResolveSkirmish}), Cancel (sub-step a), value comparison and destruction/target-choice
 * (sub-steps b/c, {@code Command.ChooseSkirmishTarget}), cloak withdrawal, splash-trigger crediting,
 * and end-of-Destroy-Units abilities (Scourge/Spawn Broodling/Nuke/Sacrifice, {@code
 * Command.ChooseEndOfDestroyUnitsCasualty}) through to {@link Event.SkirmishResolved}. Also owns the
 * shared "which abilities are currently active for a side" pooling ({@link #activeAbilitiesFor})
 * every other Battle decider reaches into.
 */
final class SkirmishResolutionDecider {

    private SkirmishResolutionDecider() {
    }

    /**
     * {@code GainCondition.HasSufficientStrength} (BW9.6): sentinel values supplied wherever the
     * condition's real inputs are unavailable or provably irrelevant (the defender's own {@code
     * opposingFinalHealth} in {@link #revealEvent}, and both values in {@link #splashTriggersFor}/
     * {@link #collateralDamageConditionsHold}, since no printed {@code Splash}/{@code
     * GrantsCollateralDamage} carries this condition) — chosen so {@code ownFinalAttack >=
     * opposingFinalHealth} is false regardless of what real attack/health values could ever be.
     */
    private static final int NO_SUFFICIENT_STRENGTH_ATTACK = Integer.MIN_VALUE;
    private static final int NO_SUFFICIENT_STRENGTH_HEALTH = Integer.MAX_VALUE;

    /**
     * {@code RuleId.BTL_BG_130} (Step 7): {@code resolve.player()} must be the open {@code
     * Frame.BattleFrame}'s {@code attacker}; no other skirmish may already be mid-resolution
     * ({@code frame.resolvingSkirmish()} empty — its four facets are concurrent, not alternative,
     * so one check covers all of them); {@code resolve.skirmishIndex()} must name a
     * not-yet-resolved skirmish ({@code BattleQuery.isSkirmishResolved}). {@code RuleId.KEY_BG_050}/
     * {@code RuleId.KEY_BG_060} Cancel resolves first (sub-step (a), before any other ability
     * — {@link #resolveCancels}): if it empties a side's own standard slot, that side owes a
     * replacement card and this skirmish pauses right there ({@link
     * Event.CancelReplacementAwaited}), before any values are ever computed. Otherwise, any {@code
     * AbilityTiming#ON_CARDS_REVEALED}-timed {@code Ability.ForcesOpponentToDestroyMatchingUnit}
     * trigger (Feedback) resolves next, still before any values are computed ({@link
     * #resolvePreValueForcedDestroyThenContinue}, D4/F4, BW9.9); only once neither side has one
     * outstanding does this reveal both sides' cards and final values ({@link #revealEvent}) against
     * the post-cancel card set, then resolve destruction for whichever side(s) need no {@code
     * GVF-BG-040} target choice — see {@link #continueSkirmishResolution}.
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
        Skirmish skirmish = frame.skirmishes().get(resolve.skirmishIndex());

        CancelResolution cancels = resolveCancels(state, catalog, frame, resolve.skirmishIndex(), skirmish);
        List<Event> events = new ArrayList<>(cancels.events());
        if (!cancels.standardCanceledSides().isEmpty()) {
            events.add(new Event.CancelReplacementAwaited(
                    resolve.order(), resolve.skirmishIndex(), cancels.standardCanceledSides()));
            return new Decider.DecideOutcome.Decided(events);
        }

        Skirmish effective = withCanceledSlotsCleared(skirmish, cancels);
        resolvePreValueForcedDestroyThenContinue(
                state, catalog, frame, resolve.order(), resolve.skirmishIndex(), effective, BattleSide.ATTACKER,
                events);
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.BTL_BG_150}…{@code RuleId.GVF_BG_050}: the shared Step 7 tail once
     * {@code skirmish}'s card set is settled (no pending Cancel replacement) — reveals both sides'
     * cards and final values ({@link #revealEvent}), resolves destruction for whichever side(s) need
     * no {@code GVF-BG-040} target choice, and, if neither does, continues straight into {@code
     * BTL-BG-210}'s end-of-Destroy-Units-step abilities ({@link
     * #resolveEndOfDestroyUnitsThenFinalize}) rather than finalizing immediately. Shared by {@link
     * #decideResolveSkirmish}'s own straight-through path and its Cancel-replacement-fulfilled
     * continuation.
     */
    private static List<Event> continueSkirmishResolution(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish) {
        List<Event> events = new ArrayList<>();
        Event.SkirmishCardsRevealed revealed = revealEvent(state, catalog, frame, order, skirmishIndex, skirmish);
        events.add(revealed);

        PSet<BattleSide> awaiting =
                resolveDestruction(state, catalog, frame, skirmish, revealed, order, skirmishIndex, events);
        if (!awaiting.isEmpty()) {
            events.add(new Event.SkirmishTargetChoiceAwaited(order, skirmishIndex, awaiting));
            return events;
        }
        return continueOrFinalize(state, catalog, frame, order, skirmishIndex, skirmish, events, Optional.empty());
    }

    /**
     * {@code RuleId.GVF_BG_040} (Step 7 sub-step c): {@code choose.player()} must control the
     * side named by the pending skirmish's own {@code awaitingTargetChoice}; {@code choose.target()} must
     * be one of the candidates {@code CombatValueRules.targetOutcome} recomputes for that side (pure
     * given nothing else touches a skirmish's cards or supporting units between {@code
     * Command.ResolveSkirmish} and this command). Destroys {@code choose.target()} for its own
     * controller; once every awaited side has chosen, the skirmish finalizes ({@link
     * #finalizeSkirmish}), otherwise the remaining side is left awaiting.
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
        Set<UnitId> pendingSupport = ownSupportingUnits(state, skirmish, pendingController);

        CombatValueRules.CapabilityOverrides overrides = capabilityOverridesFor(state, catalog, frame, skirmish);
        CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(
                catalog, attackingFrontLine, pendingFrontLine, pendingSupport, overrides);
        if (!(outcome instanceof CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits choice)
                || !choice.candidates().contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAValidTarget(choose.target(), RuleId.GVF_BG_040));
        }

        List<Event> events = new ArrayList<>();
        destroyOrCloak(
                state, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish, pendingSide,
                choose.target(), events);
        PSet<BattleSide> remaining = pending.awaitingTargetChoice().minus(pendingSide);
        if (remaining.isEmpty()) {
            events = continueOrFinalize(
                    state, catalog, frame, frame.order(), choose.skirmishIndex(), skirmish, events, Optional.empty());
            return new Decider.DecideOutcome.Decided(events);
        }
        events.add(new Event.SkirmishTargetChoiceAwaited(choose.order(), choose.skirmishIndex(), remaining));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.BTL_BG_150}/{@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code
     * RuleId.BTL_BG_180} (sub-steps a/b): both sides' revealed cards and frozen final values
     * for the skirmish at {@code skirmishIndex}.
     */
    private static Event.SkirmishCardsRevealed revealEvent(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish) {
        PVector<Ability> attackerActive = activeAbilitiesFor(state, catalog, frame, skirmish, BattleSide.ATTACKER);
        PVector<Ability> defenderActive = activeAbilitiesFor(state, catalog, frame, skirmish, BattleSide.DEFENDER);
        CombatValueRules.CapabilityOverrides overrides = ValuePipeline.capabilityOverrides(catalog,
                skirmish.attackerUnit(), ownSupportingUnits(state, skirmish, frame.attacker()), attackerActive,
                skirmish.defenderUnit(), ownSupportingUnits(state, skirmish, frame.defender()), defenderActive);

        // GainCondition.HasSufficientStrength (BW9.6, Metabolic Boost) needs the OPPOSING side's
        // own final health already resolved — a one-directional dependency, since the condition is
        // only ever printed on an IsAttacker-gated Gain, so only the attacker's own SideResult ever
        // reads it. The defender is therefore always computed first; its own "opposing final
        // health" input is unused (no defender-side Gain reads it today) and gets a sentinel that
        // provably makes the condition evaluate false rather than true if that ever changes.
        Event.SkirmishCardsRevealed.SideResult defenderResult = sideResult(
                state, catalog, frame, skirmish, BattleSide.DEFENDER, frame.defender(), skirmish.defenderUnit(),
                skirmish.attackerUnit(), attackerActive, overrides, NO_SUFFICIENT_STRENGTH_HEALTH);
        Event.SkirmishCardsRevealed.SideResult attackerResult = sideResult(
                state, catalog, frame, skirmish, BattleSide.ATTACKER, frame.attacker(), skirmish.attackerUnit(),
                skirmish.defenderUnit(), defenderActive, overrides, defenderResult.finalHealth());
        return new Event.SkirmishCardsRevealed(order, skirmishIndex, attackerResult, defenderResult);
    }

    /**
     * One side's own {@link Event.SkirmishCardsRevealed.SideResult}, per {@link
     * ValuePipeline#compute}/{@link CombatValueRules#reinforcementEligible}. {@code
     * reinforcementEligible} is computed first: only an eligible reinforcement's {@code
     * abilities} contribute {@code BTL-BG-160} term (3) — the standard card's own term (2) gate
     * ({@code RuleId.BTL_BG_180}) lives inside {@link ValuePipeline#compute} itself, since it needs
     * {@code majorUsed}, which isn't known until the pipeline runs. {@code opposingActiveAbilities}/
     * {@code overrides} are the opposing side's own already-gated active list and the
     * skirmish-wide capability overrides {@link #revealEvent} computed once for both sides. {@code
     * opposingFinalHealth} is {@code GainCondition.HasSufficientStrength}'s own context (BW9.6) —
     * see {@link #revealEvent}'s own body for why the defender is always computed first.
     */
    private static Event.SkirmishCardsRevealed.SideResult sideResult(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side,
            PlayerId controller, UnitId frontLine, UnitId opposingFrontLine, PVector<Ability> opposingActiveAbilities,
            CombatValueRules.CapabilityOverrides overrides, int opposingFinalHealth) {
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        CardDef.CombatCard.Standard standard =
                CombatCardQuery.asStandard(catalog, placement.standard().orElseThrow()).orElseThrow();
        Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType opposingType = catalog.units().get(opposingFrontLine.type()).type();

        boolean reinforcementEligible = false;
        PVector<Ability> reinforcementAbilities = TreePVector.empty();
        if (placement.reinforcement().isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement =
                    CombatCardQuery.asReinforcement(catalog, placement.reinforcement().get()).orElseThrow();
            reinforcementEligible =
                    CombatValueRules.reinforcementEligible(catalog, state.units(), reinforcement, frontLine, ownSupport);
            if (reinforcementEligible) {
                reinforcementAbilities = reinforcement.abilities();
            }
        }
        boolean ownBaseInBattleArea =
                ConstructionQuery.hasFriendlyBaseInArea(state, controller, frame.planet(), frame.areaIndex());
        CombatValueRules.SideValues values = ValuePipeline.compute(
                catalog, state.units(), state.ruleset().broodWar(), standard, frontLine, ownSupport, opposingType,
                opposingFrontLine.type(), standard.abilities(),
                reinforcementAbilities, playAreaAbilitiesFor(state, catalog, frame, side), opposingActiveAbilities,
                overrides, ownBaseInBattleArea, side == BattleSide.ATTACKER, opposingFinalHealth);
        // RuleId.SPO_BG_080: a special Mobilize order adds one to the attacker's own final attack
        // value in every skirmish of the battle it starts — a flat, order-level fact rather than a
        // card/technology Ability, so it's applied here directly instead of through ValuePipeline.
        // SpecialOrderQuery.executesAsSpecial (D6/SPO-BW-037): a strategic-area-promoted ordinary
        // Mobilize order gets this bonus too, not just a genuinely gold one. Applied after
        // ValuePipeline.compute returns, so GainCondition.HasSufficientStrength's own "own final
        // attack" reading (evaluated inside compute, BW9.6) does not see this +1 — a documented,
        // narrow gap (ValuePipeline#applyAdditiveBonuses' own Javadoc) rather than a solved one,
        // since no card combines Metabolic Boost with a special/gold Mobilize order's own bonus.
        int finalAttack = values.finalAttack()
                + (side == BattleSide.ATTACKER && SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet()) ? 1 : 0);

        return new Event.SkirmishCardsRevealed.SideResult(
                placement.standard().orElseThrow(), placement.reinforcement(), reinforcementEligible,
                values.majorUsed(), finalAttack, values.finalHealth());
    }

    /**
     * {@code side}'s own currently-active abilities for {@code skirmish}: the standard
     * card's own {@code RuleId.BTL_BG_180}-gated list, plus the reinforcement's if {@code
     * CombatValueRules.reinforcementEligible} holds, plus each present unit's own printed {@link
     * #innateAbilitiesFor} — the same {@link ValuePipeline#activeAbilities} gate {@link
     * #sideResult} itself feeds into {@link ValuePipeline#compute}, exposed standalone so callers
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
        Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);

        PVector<Ability> reinforcementAbilities = TreePVector.empty();
        if (placement.reinforcement().isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement =
                    CombatCardQuery.asReinforcement(catalog, placement.reinforcement().get()).orElseThrow();
            if (CombatValueRules.reinforcementEligible(catalog, state.units(), reinforcement, frontLine, ownSupport)) {
                reinforcementAbilities = reinforcement.abilities();
            }
        }
        return ValuePipeline.activeAbilities(
                catalog, state.units(), standard, frontLine, standard.abilities(), reinforcementAbilities,
                playAreaAbilitiesFor(state, catalog, frame, side))
                .plusAll(innateAbilitiesFor(state, catalog, frontLine, ownSupport));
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
     * BTL-BG-030}'s shared Step-2 slot), {@code frame.guardTokenHealthBonus()} ({@code
     * BTL-BW-035}/{@code DEF-BW-060}), and {@code frame.heroBattleWideBonus()} ({@code
     * HERO-BW-030}, Raynor's own automatic grant) are folded in the same ungated way — all three are
     * whole-battle grants no less permanent, for the purposes of this one battle, than an owned
     * Technology card. They are deliberately separate {@code Ability} instances rather than merged
     * into one, so a side that has more than one of them (e.g. an attack-only shared-slot grant plus
     * an independently-discarded guard token plus Raynor's own automatic bonus) gets all of them
     * summed additively by {@link ValuePipeline#applyAdditiveBonuses}, which sums every {@code
     * Ability.GrantsBattleWideBonus} instance it's handed rather than expecting exactly one.
     */
    static PVector<Ability> playAreaAbilitiesFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, BattleSide side) {
        PlayerId player = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        PVector<Ability> abilities = BattleQuery.playAreaAbilitiesFor(state, catalog, player);
        Ability.GrantsBattleWideBonus bonus = frame.battleWideBonus().get(side);
        if (bonus != null) {
            abilities = abilities.plus(bonus);
        }
        if (frame.guardTokenHealthBonus().contains(side)) {
            abilities = abilities.plus(BattleAbilityDecider.GUARD_TOKEN_HEALTH_BONUS);
        }
        Ability.GrantsBattleWideBonus heroBonus = frame.heroBattleWideBonus().get(side);
        if (heroBonus != null) {
            abilities = abilities.plus(heroBonus);
        }
        return abilities;
    }

    /**
     * {@code RuleId.GVF_BG_020}: the skirmish-wide capability overrides Lockdown/Dark Swarm
     * currently impose, recomputed fresh from {@code state}/{@code skirmish} — the same
     * "recompute, don't persist" treatment {@link #endOfDestroyUnitsAbilities} already gives a
     * side's active abilities.
     */
    private static CombatValueRules.CapabilityOverrides capabilityOverridesFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish) {
        PVector<Ability> attackerActive = activeAbilitiesFor(state, catalog, frame, skirmish, BattleSide.ATTACKER);
        PVector<Ability> defenderActive = activeAbilitiesFor(state, catalog, frame, skirmish, BattleSide.DEFENDER);
        return ValuePipeline.capabilityOverrides(catalog,
                skirmish.attackerUnit(), ownSupportingUnits(state, skirmish, frame.attacker()), attackerActive,
                skirmish.defenderUnit(), ownSupportingUnits(state, skirmish, frame.defender()), defenderActive);
    }

    /**
     * {@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050} (sub-step c): resolves both directions of the
     * skirmish at once — attacker's front-line targeting the defender's side, and vice versa —
     * appending an {@link Event.UnitDestroyed} immediately for whichever side(s) need no choice
     * ({@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_050}), and returning the {@link BattleSide}s (named by whichever
     * controller owns the endangered units) still owing a {@code Command.ChooseSkirmishTarget}.
     */
    private static PSet<BattleSide> resolveDestruction(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish,
            Event.SkirmishCardsRevealed revealed, OrderId order, int skirmishIndex, List<Event> events) {
        PSet<BattleSide> awaiting = HashTreePSet.empty();
        CombatValueRules.CapabilityOverrides overrides = capabilityOverridesFor(state, catalog, frame, skirmish);

        if (revealed.attacker().finalAttack() >= revealed.defender().finalHealth()) {
            Set<UnitId> defenderSupport = ownSupportingUnits(state, skirmish, frame.defender());
            CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(
                    catalog, skirmish.attackerUnit(), skirmish.defenderUnit(), defenderSupport, overrides);
            if (outcome instanceof CombatValueRules.TargetOutcome.DestroyFrontLine) {
                destroyOrCloak(
                        state, catalog, frame, order, skirmishIndex, skirmish, BattleSide.DEFENDER,
                        skirmish.defenderUnit(), events);
            } else if (outcome instanceof CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits) {
                awaiting = awaiting.plus(BattleSide.DEFENDER);
            }
        }
        if (revealed.defender().finalAttack() >= revealed.attacker().finalHealth()) {
            Set<UnitId> attackerSupport = ownSupportingUnits(state, skirmish, frame.attacker());
            CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(
                    catalog, skirmish.defenderUnit(), skirmish.attackerUnit(), attackerSupport, overrides);
            if (outcome instanceof CombatValueRules.TargetOutcome.DestroyFrontLine) {
                destroyOrCloak(
                        state, catalog, frame, order, skirmishIndex, skirmish, BattleSide.ATTACKER,
                        skirmish.attackerUnit(), events);
            } else if (outcome instanceof CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits) {
                awaiting = awaiting.plus(BattleSide.ATTACKER);
            }
        }
        return awaiting;
    }

    /**
     * {@code RuleId.KEY_BG_020}/{@code RuleId.KEY_BG_030}: {@code victim}, controlled by
     * {@code victimSide}, would be destroyed — appends an ordinary {@link Event.UnitDestroyed}
     * unless {@code victim} is cloaked and undetected ({@link #isCloakedAndUndetected}) and its
     * controller has at least one legal withdrawal destination ({@link
     * BattleOutcomeDecider#hasFriendlyOrEmptyAreaOtherThan}, the same existence check {@code
     * BattleOutcomeDecider#hasAnyRetreatDestination} uses for {@code BTL-BG-300}), in which case it
     * appends {@link Event.CloakWithdrawalAwaited} instead — his own {@code
     * Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal} decides what actually happens to
     * it. {@code RuleId.KEY_BG_030}: with no eligible destination anywhere, cloaking has nothing left
     * to offer, so this destroys {@code victim} after all rather than opening a decision with no
     * legal answer. {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_220}: either way, also credits
     * the opposing side ({@code destroyingSide}) with {@link Event.SplashTriggerCredited} — a cloak
     * withdrawal still triggers splash, per {@code KEY-BG-220}.
     */
    private static void destroyOrCloak(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish, BattleSide victimSide, UnitId victim, List<Event> events) {
        PlayerId controller = victimSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        BattleSide destroyingSide = victimSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        if (isCloakedAndUndetected(state, catalog, frame, skirmish, victimSide, victim)
                && BattleOutcomeDecider.hasFriendlyOrEmptyAreaOtherThan(state, catalog, controller, frame.planet(), frame.areaIndex())) {
            events.add(new Event.CloakWithdrawalAwaited(order, skirmishIndex, victimSide, victim));
            events.add(new Event.SplashTriggerCredited(order, skirmishIndex, destroyingSide));
            return;
        }
        events.add(new Event.UnitDestroyed(controller, victim));
        events.add(new Event.SplashTriggerCredited(order, skirmishIndex, destroyingSide));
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
    private static boolean isCloakedAndUndetected(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide victimSide,
            UnitId victim) {
        PlayerId ownController = victimSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, ownController);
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
        Set<UnitId> support = ownSupportingUnits(state, skirmish, controller);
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
     * {@code RuleId.BTL_BG_210}: once a skirmish's own destruction/target-choice/cloak-
     * withdrawal decisions are all settled, continues into {@link
     * #resolveEndOfDestroyUnitsThenFinalize}; otherwise returns {@code events} unchanged, still
     * waiting. "Settled" means: no {@link Event.CloakWithdrawalAwaited} was just appended to {@code
     * events} this call, and {@code frame}'s own (pre-this-call) {@code pending}'s
     * {@code awaitingCloakWithdrawal} — minus {@code justResolvedCloakSide}, if this call is itself
     * resolving one side's decision — is empty. Shared by {@link #continueSkirmishResolution}'s own
     * tail, {@link #decideChooseSkirmishTarget}'s own {@code remaining.isEmpty()} tail, and {@code
     * Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal}'s own tail — the one seam where
     * every path that can possibly finish a skirmish's Step 7 resolution converges.
     */
    static List<Event> continueOrFinalize(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish, List<Event> events, Optional<BattleSide> justResolvedCloakSide) {
        for (Event event : events) {
            if (event instanceof Event.CloakWithdrawalAwaited) {
                return events;
            }
        }
        PMap<BattleSide, UnitId> stillPendingCloak = frame.resolvingSkirmish()
                .map(PendingBattleDecision.SkirmishResolution::awaitingCloakWithdrawal).orElse(HashTreePMap.empty());
        if (justResolvedCloakSide.isPresent()) {
            stillPendingCloak = stillPendingCloak.minus(justResolvedCloakSide.get());
        }
        if (!stillPendingCloak.isEmpty()) {
            return events;
        }
        Set<UnitId> destroyed = destroyedUnitsSoFar(events);
        return resolveEndOfDestroyUnitsThenFinalize(
                state, catalog, frame, order, skirmishIndex, skirmish, destroyed, BattleSide.ATTACKER, events);
    }

    /** {@code controller}'s own units among {@code skirmish.supportingUnits()} — both sides share the one unsplit set. */
    static Set<UnitId> ownSupportingUnits(GameState state, Skirmish skirmish, PlayerId controller) {
        Set<UnitId> result = new HashSet<>();
        for (UnitId unit : skirmish.supportingUnits()) {
            Unit entity = state.units().get(unit);
            if (entity != null && UnitQuery.controllerOf(entity).equals(controller)) {
                result.add(unit);
            }
        }
        return result;
    }

    /**
     * {@code RuleId.BTL_BG_130}/{@code RuleId.BTL_BG_230} (sub-step c close-out): appends
     * {@link Event.SkirmishResolved} to {@code events} and returns — does not itself check whether
     * this was the battle's last unresolved skirmish. {@code Decider}'s own auto-transition loop's
     * {@code BattleDecider.autoTransition} arm picks that up uniformly on its next iteration,
     * re-reading {@code BattleQuery.unresolvedSkirmishIndices} against the now-applied state.
     * {@code RuleId.BTL_BG_140}'s three sub-steps ((a) reveal, (b) compare values, (c) destroy units
     * and discard cards) span {@link #decideResolveSkirmish}/{@link #decideChooseSkirmishTarget} as
     * a whole: (a)/(b) are {@link #revealEvent}'s {@code Event.SkirmishCardsRevealed}, (c) is
     * {@link #resolveDestruction}'s destruction plus this method's own {@code Event.SkirmishResolved}
     * discard.
     *
     * <p>{@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_160}: {@code skirmish} is the
     * caller's own already-correct effective view (not re-derived from {@code state}, which a
     * Cancel replacement's own local {@code effective} skirmish never gets folded back into before
     * this runs) — the same "local view, not a fresh state read" treatment every other Step 7 helper
     * in this class already gives it. Splash-trigger crediting reads {@code
     * skirmish.splashTriggeredBy()} (accurate for a cross-call resume, e.g. Spawn Broodling's own
     * pause) unioned with {@link #splashCreditedThisCall}'s own scan of {@code events} (accurate for
     * same-call credits — a Cancel replacement's own local {@code effective} skirmish, like {@code
     * state}, never gets one folded back in either).
     */
    private static List<Event> finalizeSkirmish(
            Catalog catalog, GameState state, Frame.BattleFrame frame, Skirmish skirmish, OrderId order,
            int skirmishIndex, List<Event> events) {
        return checkRechargeOpportunities(
                state, catalog, frame, order, skirmishIndex, skirmish, BattleSide.ATTACKER, events);
    }

    /**
     * {@code RuleId.KEY_BW_270} (Recharge, BW8.5): checks {@code startSide} then (if {@code
     * startSide} is {@code ATTACKER}) the other side for an active, not-yet-depleted Recharge grant
     * matching a card either side is about to discard — pausing with {@link Event
     * .RechargeChoiceAwaited} on the first one found, since the printed "may" is a genuine choice
     * (this Action Phase's one use might be worth more on a card discarded later) rather than an
     * automatic effect. Mirrors {@link #resolveEndOfDestroyUnitsThenFinalize}'s own {@code
     * sidesToProcess} resumption shape: {@code Command.UseRecharge}/{@code DeclineRecharge}'s own
     * continuation re-enters here with {@code startSide = DEFENDER} once the attacker's own choice
     * settles, so a decline is never re-offered the same card. Proceeds to {@link #finishSkirmish}
     * once neither side (from {@code startSide} onward) has an outstanding opportunity.
     */
    private static List<Event> checkRechargeOpportunities(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish, BattleSide startSide, List<Event> events) {
        List<BattleSide> sidesToProcess = startSide == BattleSide.ATTACKER
                ? List.of(BattleSide.ATTACKER, BattleSide.DEFENDER) : List.of(BattleSide.DEFENDER);
        for (BattleSide side : sidesToProcess) {
            Optional<RechargeCandidate> candidate = rechargeCandidateFor(state, catalog, frame, skirmish, side);
            if (candidate.isPresent()) {
                events.add(new Event.RechargeChoiceAwaited(
                        order, skirmishIndex, side, candidate.get().slot(), candidate.get().card(),
                        candidate.get().grantingTechnology()));
                return events;
            }
        }
        return finishSkirmish(catalog, state, frame, skirmish, order, skirmishIndex, events);
    }

    /** {@code side}'s own placed card, if any, matching an active, not-yet-depleted {@code Ability.GrantsRecharge} — see {@link #checkRechargeOpportunities}. */
    private record RechargeCandidate(CombatCardSlot slot, CardId card, CardId grantingTechnology) {
    }

    private static Optional<RechargeCandidate> rechargeCandidateFor(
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

    /**
     * {@code RuleId.KEY_BW_270} (Recharge, BW8.5): {@code player} — named by {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingRechargeChoice} for his side, the grant's own
     * owner — settles that choice. {@code accept} true is {@code Command.UseRecharge} (also emits
     * {@code Event.CardRecharged}); false is {@code Command.DeclineRecharge} (bare {@code
     * Event.RechargeChoiceResolved} only). Continues into {@link #checkRechargeOpportunities} for
     * the other side, or straight to {@link #finishSkirmish}, exactly like {@code
     * decideChooseCollateralDamageTarget}'s own tail.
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

        Skirmish skirmish = frame.skirmishes().get(skirmishIndex);
        List<Event> events = new ArrayList<>();
        events.add(new Event.RechargeChoiceResolved(order, skirmishIndex, side));
        if (accept) {
            RechargeCandidate candidate = rechargeCandidateFor(state, catalog, frame, skirmish, side).orElseThrow();
            events.add(new Event.CardRecharged(
                    order, skirmishIndex, side, candidate.slot(), candidate.card(), candidate.grantingTechnology()));
        }
        if (side == BattleSide.ATTACKER) {
            checkRechargeOpportunities(state, catalog, frame, order, skirmishIndex, skirmish, BattleSide.DEFENDER, events);
        } else {
            finishSkirmish(catalog, state, frame, skirmish, order, skirmishIndex, events);
        }
        return new Decider.DecideOutcome.Decided(events);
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
     * {@code RuleId.BTL_BG_130}/{@code RuleId.BTL_BG_230} (sub-step c close-out): appends
     * {@link Event.SkirmishResolved} to {@code events} and returns — does not itself check whether
     * this was the battle's last unresolved skirmish. {@code Decider}'s own auto-transition loop's
     * {@code BattleDecider.autoTransition} arm picks that up uniformly on its next iteration,
     * re-reading {@code BattleQuery.unresolvedSkirmishIndices} against the now-applied state.
     * {@code RuleId.BTL_BG_140}'s three sub-steps ((a) reveal, (b) compare values, (c) destroy units
     * and discard cards) span {@link #decideResolveSkirmish}/{@link #decideChooseSkirmishTarget} as
     * a whole: (a)/(b) are {@link #revealEvent}'s {@code Event.SkirmishCardsRevealed}, (c) is
     * {@link #resolveDestruction}'s destruction plus this method's own {@code Event.SkirmishResolved}
     * discard.
     *
     * <p>{@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_160}: {@code skirmish} is the
     * caller's own already-correct effective view (not re-derived from {@code state}, which a
     * Cancel replacement's own local {@code effective} skirmish never gets folded back into before
     * this runs) — the same "local view, not a fresh state read" treatment every other Step 7 helper
     * in this class already gives it. Splash-trigger crediting reads {@code
     * skirmish.splashTriggeredBy()} (accurate for a cross-call resume, e.g. Spawn Broodling's own
     * pause) unioned with {@link #splashCreditedThisCall}'s own scan of {@code events} (accurate for
     * same-call credits — a Cancel replacement's own local {@code effective} skirmish, like {@code
     * state}, never gets one folded back in either).
     */
    private static List<Event> finishSkirmish(
            Catalog catalog, GameState state, Frame.BattleFrame frame, Skirmish skirmish, OrderId order,
            int skirmishIndex, List<Event> events) {
        PSet<BattleSide> splashTriggeredBy =
                skirmish.splashTriggeredBy().plusAll(splashCreditedThisCall(events, skirmishIndex));
        PVector<TriggeredSplash> triggered =
                evaluateSplashTriggers(state, catalog, frame, skirmish, splashTriggeredBy);
        events.add(new Event.SkirmishResolved(
                order, skirmishIndex, cardsReturningToTechnologyDeck(catalog, skirmish), triggered));
        return events;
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
     * {@code engine.state.TriggeredSplash.CardTriggered} entry {@code skirmish} triggers this call,
     * both sides in turn.
     */
    private static PVector<TriggeredSplash> evaluateSplashTriggers(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish,
            PSet<BattleSide> splashTriggeredBy) {
        List<TriggeredSplash> triggered = new ArrayList<>();
        triggered.addAll(splashTriggersFor(state, catalog, frame, skirmish, BattleSide.ATTACKER, splashTriggeredBy));
        triggered.addAll(splashTriggersFor(state, catalog, frame, skirmish, BattleSide.DEFENDER, splashTriggeredBy));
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
     * active Detector ({@link #hasActiveDetector}).
     */
    private static List<TriggeredSplash> splashTriggersFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side,
            PSet<BattleSide> splashTriggeredBy) {
        boolean destroyedOpposingUnit = splashTriggeredBy.contains(side);
        PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        UnitId frontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        UnitId opposingFrontLine = side == BattleSide.ATTACKER ? skirmish.defenderUnit() : skirmish.attackerUnit();
        Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType opposingFrontLineType = catalog.units().get(opposingFrontLine.type()).type();
        boolean ownBaseInBattleArea =
                ConstructionQuery.hasFriendlyBaseInArea(state, controller, frame.planet(), frame.areaIndex());
        boolean isAttacker = side == BattleSide.ATTACKER;
        BattleSide opposingSide = side == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;

        List<TriggeredSplash> triggered = new ArrayList<>();
        for (SplashCandidate candidate : splashCandidatesFor(state, catalog, frame, skirmish, side)) {
            Ability.Splash splash = candidate.ability();
            if (!splash.triggersWithoutDestruction() && !destroyedOpposingUnit) {
                continue;
            }
            if (!ValuePipeline.conditionsHold(catalog, splash.conditions(), state.units().get(frontLine), frontLine,
                    ownSupport, opposingFrontLineType, opposingFrontLine.type(), ownBaseInBattleArea, isAttacker,
                    NO_SUFFICIENT_STRENGTH_ATTACK, NO_SUFFICIENT_STRENGTH_HEALTH)) {
                continue;
            }
            if (splash.requiresOpposingLacksDetector() && hasActiveDetector(state, catalog, frame, skirmish, opposingSide)) {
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
     * by {@code CombatValueRules.reinforcementEligible}), mirroring {@link #activeAbilitiesFor}'s own
     * gating exactly but keeping each ability's own {@code CardId} rather than merging into one flat
     * list — {@code KEY-BG-210}'s own "goes to its owner's discard pile" needs the specific card.
     * Play-area technologies are deliberately not scanned: no shipped one carries {@code
     * Ability.Splash}, and {@code KEY-BG-210} presumes a card to discard, which a play-area ability
     * (permanent, not placed into any one skirmish) does not have.
     */
    private static List<SplashCandidate> splashCandidatesFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        UnitId frontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);

        List<SplashCandidate> candidates = new ArrayList<>();
        CardDef.CombatCard.Standard standard =
                CombatCardQuery.asStandard(catalog, placement.standard().orElseThrow()).orElseThrow();
        // matches reads id/type plus (BW10.3) the live instance's own heroFrom — base entry is
        // correct (SET-BW-008), see anyUnitMatches.
        if (standard.matchingUnits().matches(catalog.units().get(frontLine.type()), state.units().get(frontLine))) {
            addSplashCandidates(standard.abilities(), placement.standard().get(), candidates);
        }
        if (placement.reinforcement().isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement =
                    CombatCardQuery.asReinforcement(catalog, placement.reinforcement().get()).orElseThrow();
            Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);
            if (CombatValueRules.reinforcementEligible(catalog, state.units(), reinforcement, frontLine, ownSupport)) {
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

    /**
     * {@code RuleId.KEY_BG_050}/{@code RuleId.KEY_BG_060} (sub-step (a)): every card the
     * skirmish's own attacker- or defender-placed cards cancel — {@code {@code Ability.Cancel}}
     * abilities resolve before every other ability, attacker's before defender's ({@code
     * KEY-BG-060}), evaluated strictly in that order against {@code skirmish}'s own placement as it
     * stood when {@code Command.ResolveSkirmish} was submitted (before this call's own results are
     * folded): a Cancel-bearing card the attacker's own Cancel just canceled never itself resolves,
     * the natural consequence of evaluating the attacker's ability first and only then checking
     * whether the defender's own Cancel-bearing slot survived. {@link #standardCanceledSides} names
     * every side owing a replacement.
     */
    private record CancelResolution(PSet<BattleSide> standardCanceledSides, List<Event.CombatCardCanceled> events) {
    }

    /** Which {@code CombatCardSlot} carries a side's own eligible Cancel ability, and what it targets — see {@link #resolveCancels}. */
    private record CancelSource(CombatCardSlot sourceSlot, CombatCardSlot target) {
    }

    private static CancelResolution resolveCancels(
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
            // correct (SET-BW-008), see anyUnitMatches.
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
                Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);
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

    /** {@code skirmish} with every {@code cancels}-named slot cleared back to empty — the local view {@link #continueSkirmishResolution} reveals against. */
    private static Skirmish withCanceledSlotsCleared(Skirmish skirmish, CancelResolution cancels) {
        Skirmish result = skirmish;
        for (Event.CombatCardCanceled event : cancels.events()) {
            result = clearSlot(result, event.side(), event.slot());
        }
        return result;
    }

    /** {@code skirmish} with {@code side}'s own {@code slot} cleared back to empty — mirrors {@code BattleApplier}'s own equivalent fold. */
    private static Skirmish clearSlot(Skirmish skirmish, BattleSide side, CombatCardSlot slot) {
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
     * placementEvent}) is in — appends it plus {@link Event.CancelReplacementFulfilled}, and, once
     * {@code frame}'s own {@code pending} names nobody else still owing one via {@code
     * awaitingCancelReplacement}, continues this skirmish's Step 7 resolution in this same call
     * against {@code effectiveSkirmish} (the local view reflecting {@code side}'s brand-new card) —
     * via {@link #resolvePreValueForcedDestroyThenContinue} (D4/F4, BW9.9), the same post-reveal,
     * pre-value forced-destroy check {@code decideResolveSkirmish}'s own straight-through path runs.
     */
    static List<Event> fulfillCancelReplacement(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            BattleSide side, Event placementEvent, Skirmish effectiveSkirmish) {
        List<Event> events = new ArrayList<>();
        events.add(placementEvent);
        events.add(new Event.CancelReplacementFulfilled(order, skirmishIndex, side));
        PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().orElseThrow();
        PSet<BattleSide> remaining = pending.awaitingCancelReplacement().minus(side);
        if (remaining.isEmpty()) {
            resolvePreValueForcedDestroyThenContinue(
                    state, catalog, frame, order, skirmishIndex, effectiveSkirmish, BattleSide.ATTACKER, events);
        }
        return events;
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

    /**
     * {@code RuleId.BTL_BG_210} ({@code endOfDestroyUnits} timing): resolves {@code skirmish}'s
     * own end-of-Destroy-Units-step abilities (Scourge, Spawn Broodling, Nuke, {@code
     * RuleId.KEY_BW_280} Sacrifice, {@code RuleId.KEY_BW_240} Collateral Damage, {@code
     * RuleId.KEY_BW_260} Mind Control — {@code RuleId.BTL_BW_205}'s own sub-step (c) placement of
     * all three, Sacrifice/Collateral Damage during Resolve Skirmishes and Mind Control at the end
     * of this same step) in
     * {@code startSide}-then-other order ({@code RuleId.BTL_BG_220}: attacker's abilities resolve
     * before defender's — no more specific rule governs this pair, unlike {@code RuleId.KEY_BG_060}'s
     * own Cancel-specific instance of the same principle), then finalizes —
     * unless a Spawn Broodling or Collateral Damage trigger pauses this skirmish awaiting {@code
     * Command.ChooseEndOfDestroyUnitsCasualty}/{@code Command.ChooseCollateralDamageTarget}
     * respectively, in which case this returns immediately with that
     * pause as its own last event, to be resumed by that command with {@code startSide ==
     * DEFENDER} once {@code startSide == ATTACKER}'s own trigger is the one that just paused (a
     * defender's own trigger, resolved second, always has nothing left to hand off to). {@code
     * destroyed} accumulates every unit removed so far this call (not yet reflected in {@code
     * state}), fed by the caller's own already-built destruction events and grown here by Scourge's
     * or Sacrifice's own self-destruct — {@code Ability.Sacrifice} mirrors {@code Ability.Scourge}'s
     * own destroy call but is gated by {@code CombatValueRules#canTarget} (the printed "unless it is
     * unable to attack the opposing front-line unit" carve-out) and carries no opposing-flying-
     * destroy/splash-credit secondary clause. {@code Ability.NukeExtraCasualties}: if the card-playing side's own
     * front-line unit survived, immediately emits {@link Event.ExtraCasualtiesScheduled} rather than
     * destroying anything itself — this event, not a local accumulator, is what survives a possible
     * Spawn Broodling pause on a later side in the very same call (an early {@code return} still
     * carries every event appended so far). {@code events} is the caller's own accumulated
     * list from the very start of this {@code decide} call — not a fresh one — appended to and
     * returned in place: {@link #finalizeSkirmish}'s own {@link #splashCreditedThisCall} scan needs
     * every {@code Event.SplashTriggerCredited} since {@code state} (card placements, the reveal,
     * every destruction), not just whatever this one method call happens to add.
     */
    private static List<Event> resolveEndOfDestroyUnitsThenFinalize(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish, Set<UnitId> destroyed, BattleSide startSide, List<Event> events) {
        List<BattleSide> sidesToProcess = startSide == BattleSide.ATTACKER
                ? List.of(BattleSide.ATTACKER, BattleSide.DEFENDER) : List.of(BattleSide.DEFENDER);

        for (BattleSide side : sidesToProcess) {
            UnitId ownFrontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
            UnitId opposingFrontLine = side == BattleSide.ATTACKER ? skirmish.defenderUnit() : skirmish.attackerUnit();
            PlayerId ownController = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
            PlayerId opposingController = side == BattleSide.ATTACKER ? frame.defender() : frame.attacker();

            PVector<Ability> endAbilities = endOfDestroyUnitsAbilities(state, catalog, frame, skirmish, side);
            for (Ability ability : endAbilities) {
                if (ability instanceof Ability.Scourge) {
                    if (!isDestroyed(state, destroyed, ownFrontLine)) {
                        events.add(new Event.UnitDestroyed(ownController, ownFrontLine));
                        destroyed.add(ownFrontLine);
                        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
                        UnitType opposingType = catalog.units().get(opposingFrontLine.type()).type();
                        if (opposingType == UnitType.FLYING && !isDestroyed(state, destroyed, opposingFrontLine)) {
                            events.add(new Event.UnitDestroyed(opposingController, opposingFrontLine));
                            destroyed.add(opposingFrontLine);
                            events.add(new Event.SplashTriggerCredited(order, skirmishIndex, side));
                        }
                    }
                } else if (ability instanceof Ability.NukeExtraCasualties) {
                    if (!isDestroyed(state, destroyed, ownFrontLine)) {
                        events.add(new Event.ExtraCasualtiesScheduled(order, side, 2));
                    }
                } else if (ability instanceof Ability.SpawnBroodling spawnBroodling) {
                    PSet<UnitId> candidates = spawnBroodlingCandidates(
                            state, catalog, frame, skirmish, side, spawnBroodling, destroyed);
                    if (!candidates.isEmpty()) {
                        events.add(new Event.EndOfDestroyUnitsCasualtyAwaited(order, skirmishIndex, side));
                        return events;
                    }
                } else if (ability instanceof Ability.MovesWorkerToUnavailablePool) {
                    if (state.players().get(ownController).workerPool().available() > 0) {
                        events.add(new Event.WorkerMovedToUnavailablePool(ownController, order, skirmishIndex));
                    }
                } else if (ability instanceof Ability.Sacrifice) {
                    // canTarget below only reads canTargetGround/canTargetFlying/type, none of which
                    // differ under broodWarUnitOverlays() (SET-BW-008) — base entries are correct.
                    UnitDef ownDef = catalog.units().get(ownFrontLine.type());
                    UnitType opposingType = catalog.units().get(opposingFrontLine.type()).type();
                    if (!isDestroyed(state, destroyed, ownFrontLine) && CombatValueRules.canTarget(ownDef, opposingType)) {
                        events.add(new Event.UnitDestroyed(ownController, ownFrontLine));
                        destroyed.add(ownFrontLine);
                    }
                } else if (ability instanceof Ability.GrantsCollateralDamage grantsCollateralDamage) {
                    if (!isDestroyed(state, destroyed, ownFrontLine)
                            && collateralDamageConditionsHold(state, catalog, frame, skirmish, side, grantsCollateralDamage)
                            && !collateralDamageCandidates(state, frame, side).isEmpty()) {
                        events.add(new Event.CollateralDamageChoiceAwaited(order, skirmishIndex, side));
                        return events;
                    }
                } else if (ability instanceof Ability.MindControlsOpponentFrontLine) {
                    if (!isDestroyed(state, destroyed, opposingFrontLine)
                            && ComponentLimitQuery.mindControlledUnitsInPlay(state, ownController)
                                    < ComponentLimitQuery.MIND_CONTROL_TOKEN_LIMIT
                            && !UnitQuery.isHero(state.units().get(opposingFrontLine))) {
                        events.add(new Event.UnitMindControlled(opposingFrontLine, ownController));
                    }
                } else if (ability instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy) {
                    BattleSide opposingSide = side == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
                    if (!forcedDestroyCandidates(
                            state, catalog, frame, skirmish, opposingSide, ownController, opposingController,
                            forcesDestroy, destroyed)
                            .isEmpty()) {
                        events.add(new Event.ForcedDestroyChoiceAwaited(order, skirmishIndex, side));
                        return events;
                    }
                }
            }
        }
        return finalizeSkirmish(catalog, state, frame, skirmish, order, skirmishIndex, events);
    }

    /** Whether {@code unit} is already gone — this call's own {@code destroyed} accumulator, or already removed from {@code state}. */
    private static boolean isDestroyed(GameState state, Set<UnitId> destroyed, UnitId unit) {
        return destroyed.contains(unit) || !state.units().containsKey(unit);
    }

    /**
     * {@code side}'s own {@code HookPoint#END_OF_DESTROY_UNITS} abilities, recomputed fresh from
     * {@code state} via {@link #activeAbilitiesFor} (mirrors {@code decideChooseSkirmishTarget}'s
     * own "pure given nothing else touches a skirmish's cards or supporting units" recomputation,
     * rather than threading {@code Event.SkirmishCardsRevealed} across a possible {@code
     * Command.ChooseEndOfDestroyUnitsCasualty} pause boundary).
     */
    private static PVector<Ability> endOfDestroyUnitsAbilities(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        return HookRegistry.at(HookPoint.END_OF_DESTROY_UNITS, activeAbilitiesFor(state, catalog, frame, skirmish, side));
    }

    /**
     * {@code ability}'s own eligible casualty pool: {@code abilityOwnerSide}'s opponent's front-line
     * and supporting units present in {@code skirmish}, restricted to {@code UnitType.GROUND} and
     * {@code ability.eligibleTargets()}'s own printed list, excluding anything already destroyed.
     */
    private static PSet<UnitId> spawnBroodlingCandidates(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide abilityOwnerSide,
            Ability.SpawnBroodling ability, Set<UnitId> destroyed) {
        BattleSide opponentSide = abilityOwnerSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        UnitId opponentFrontLine = opponentSide == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        PlayerId opponentController = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();

        Set<UnitId> pool = new HashSet<>();
        pool.add(opponentFrontLine);
        pool.addAll(ownSupportingUnits(state, skirmish, opponentController));

        PSet<UnitId> candidates = HashTreePSet.empty();
        for (UnitId unit : pool) {
            if (isDestroyed(state, destroyed, unit)) {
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
     * {@code BTL-BG-210} (Spawn Broodling): {@code choose.player()} must control the side
     * opposing the open {@code Frame.BattleFrame.pending}'s own {@code
     * awaitingEndOfDestroyChoice}; {@code choose.target()} must be one of {@link #spawnBroodlingCandidates}'s own
     * recomputed candidates (pure given nothing else touches the skirmish between the trigger and
     * this command). Destroys {@code choose.target()}, then continues resolving any remaining
     * end-of-Destroy-Units abilities ({@code abilityOwner == ATTACKER} hands off to the defender's
     * own; {@code abilityOwner == DEFENDER} finalizes directly, nothing left to process).
     */
    static Decider.DecideOutcome decideChooseEndOfDestroyUnitsCasualty(
            GameState state, Catalog catalog, Command.ChooseEndOfDestroyUnitsCasualty choose) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, choose.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.resolvingSkirmish().isEmpty()
                || frame.resolvingSkirmish().get().skirmishIndex() != choose.skirmishIndex()
                || frame.resolvingSkirmish().get().awaitingEndOfDestroyChoice().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoEndOfDestroyUnitsChoicePending(RuleId.BTL_BG_210));
        }
        BattleSide abilityOwner = frame.resolvingSkirmish().get().awaitingEndOfDestroyChoice().get();
        BattleSide opponentSide = abilityOwner == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        PlayerId expected = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!choose.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, choose.player(), RuleId.BTL_BG_210));
        }

        Skirmish skirmish = frame.skirmishes().get(choose.skirmishIndex());
        Ability.SpawnBroodling ability = spawnBroodlingAbility(state, catalog, frame, skirmish, abilityOwner);
        Set<UnitId> destroyedSoFar = new HashSet<>();
        PSet<UnitId> candidates = spawnBroodlingCandidates(
                state, catalog, frame, skirmish, abilityOwner, ability, destroyedSoFar);
        if (!candidates.contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAnEligibleCasualty(choose.target(), RuleId.BTL_BG_210));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.UnitDestroyed(expected, choose.target()));
        events.add(new Event.SplashTriggerCredited(choose.order(), choose.skirmishIndex(), abilityOwner));
        if (abilityOwner == BattleSide.ATTACKER) {
            Set<UnitId> destroyed = destroyedUnitsSoFar(events);
            resolveEndOfDestroyUnitsThenFinalize(
                    state, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish, destroyed,
                    BattleSide.DEFENDER, events);
        } else {
            finalizeSkirmish(catalog, state, frame, skirmish, choose.order(), choose.skirmishIndex(), events);
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /** The single {@code Ability.SpawnBroodling} among {@code abilityOwnerSide}'s own currently-active end-of-Destroy-Units abilities. */
    private static Ability.SpawnBroodling spawnBroodlingAbility(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide abilityOwnerSide) {
        for (Ability ability : endOfDestroyUnitsAbilities(state, catalog, frame, skirmish, abilityOwnerSide)) {
            if (ability instanceof Ability.SpawnBroodling spawnBroodling) {
                return spawnBroodling;
            }
        }
        throw new IllegalStateException("awaitingEndOfDestroyChoice with no matching Ability.SpawnBroodling");
    }

    /**
     * F6 (BW9.4, Improved Flyer attack): whether {@code grantsCollateralDamage}'s own {@code
     * conditions} hold for {@code side}'s front line — evaluated through the identical {@code
     * ValuePipeline#conditionsHold} switch {@link Ability.Gain}/{@link Ability.Splash} already use,
     * fed the same facts {@link #splashTriggersFor} computes for its own conditions check. Every
     * other printed carrier (Siege Mode, Increased Reaver Capacity) has an empty condition list,
     * which trivially holds.
     */
    private static boolean collateralDamageConditionsHold(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side,
            Ability.GrantsCollateralDamage grantsCollateralDamage) {
        PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        UnitId frontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        UnitId opposingFrontLine = side == BattleSide.ATTACKER ? skirmish.defenderUnit() : skirmish.attackerUnit();
        Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType opposingFrontLineType = catalog.units().get(opposingFrontLine.type()).type();
        boolean ownBaseInBattleArea =
                ConstructionQuery.hasFriendlyBaseInArea(state, controller, frame.planet(), frame.areaIndex());
        boolean isAttacker = side == BattleSide.ATTACKER;
        return ValuePipeline.conditionsHold(catalog, grantsCollateralDamage.conditions(), state.units().get(frontLine),
                frontLine, ownSupport, opposingFrontLineType, opposingFrontLine.type(), ownBaseInBattleArea, isAttacker,
                NO_SUFFICIENT_STRENGTH_ATTACK, NO_SUFFICIENT_STRENGTH_HEALTH);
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
    private static Set<CollateralDamageChoice> collateralDamageCandidates(
            GameState state, Frame.BattleFrame frame, BattleSide side) {
        PlayerId ownController = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        PlayerId opposingController = side == BattleSide.ATTACKER ? frame.defender() : frame.attacker();

        Set<CollateralDamageChoice> candidates = new HashSet<>();
        if (ConstructionQuery.enemyBaseInArea(state, ownController, frame.planet(), frame.areaIndex()).isPresent()) {
            candidates.add(new CollateralDamageChoice.DestroyBase());
        }
        if (ConstructionQuery.enemyInstallationInArea(state, ownController, frame.planet(), frame.areaIndex())
                .isPresent()) {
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
     * {@code RuleId.KEY_BW_240} (Collateral Damage): {@code choose.player()} must be {@code side}'s
     * own controller — the ability's own owner, named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCollateralDamageChoice} — unlike {@code
     * Command.ChooseEndOfDestroyUnitsCasualty}'s opponent-chooses shape. {@code choose.choice()}
     * must be one of {@link #collateralDamageCandidates}'s own freshly recomputed set. Destroys the
     * named base/installation/worker set, then continues resolving any remaining end-of-Destroy-Units
     * abilities exactly as {@link #decideChooseEndOfDestroyUnitsCasualty} does.
     */
    static Decider.DecideOutcome decideChooseCollateralDamageTarget(
            GameState state, Catalog catalog, Command.ChooseCollateralDamageTarget choose) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, choose.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.resolvingSkirmish().isEmpty()
                || frame.resolvingSkirmish().get().skirmishIndex() != choose.skirmishIndex()
                || frame.resolvingSkirmish().get().awaitingCollateralDamageChoice().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoCollateralDamageChoicePending(RuleId.KEY_BW_240));
        }
        BattleSide side = frame.resolvingSkirmish().get().awaitingCollateralDamageChoice().get();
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

        Skirmish skirmish = frame.skirmishes().get(choose.skirmishIndex());
        if (side == BattleSide.ATTACKER) {
            Set<UnitId> destroyed = destroyedUnitsSoFar(events);
            resolveEndOfDestroyUnitsThenFinalize(
                    state, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish, destroyed,
                    BattleSide.DEFENDER, events);
        } else {
            finalizeSkirmish(catalog, state, frame, skirmish, choose.order(), choose.skirmishIndex(), events);
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * F13 (BW8.6)/D4 (BW9.9): {@code opposingController}'s own units matching {@code
     * ability.predicate()} ({@code engine.query.UnitPredicateQuery}, D2/BW9.10; {@code
     * abilityOwnerController}'s own units are what {@link UnitPredicate.CostBelowUnitCount}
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
    private static PSet<UnitId> forcedDestroyCandidates(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide opposingSide,
            PlayerId abilityOwnerController, PlayerId opposingController,
            Ability.ForcesOpponentToDestroyMatchingUnit ability, Set<UnitId> destroyed) {
        Set<UnitId> pool;
        if (ability.scope() == CandidateScope.SKIRMISH) {
            UnitId opposingFrontLine =
                    opposingSide == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
            pool = new HashSet<>(ownSupportingUnits(state, skirmish, opposingController));
            pool.add(opposingFrontLine);
        } else {
            pool = new HashSet<>(BattleQuery.unitsInContestedArea(state, frame, opposingController));
        }
        PSet<UnitId> candidates = HashTreePSet.empty();
        for (UnitId unit : pool) {
            if (isDestroyed(state, destroyed, unit)) {
                continue;
            }
            if (UnitPredicateQuery.matches(state, catalog, frame, abilityOwnerController, unit, ability.predicate())) {
                candidates = candidates.plus(unit);
            }
        }
        return candidates;
    }

    /**
     * {@code RuleId.BTL_BG_140}/{@code BTL_BG_210} (D4/F4, BW9.9): resolves {@code skirmish}'s own
     * {@code AbilityTiming#ON_CARDS_REVEALED}-timed {@code Ability.ForcesOpponentToDestroyMatchingUnit}
     * triggers (Feedback) in {@code startSide}-then-other order, mirroring {@link
     * #resolveEndOfDestroyUnitsThenFinalize}'s own attacker-before-defender/early-return-on-pause
     * shape — between {@code resolveCancels} and sub-step (b)'s value computation ({@code
     * revealEvent}). Per {@code RuleId.BTL_BG_210}, a card with no printed timing resolves during
     * sub-step (b), which is *after* sub-step (a)'s reveal ({@code RuleId.BTL_BG_150}) — Feedback's
     * own printed text carries no italicized timing, so this must run post-reveal, pre-value, not
     * pre-reveal: the first pause this call opens is preceded by {@link Event.CombatCardsFlipped}
     * (sub-step (a) alone), so the client sees what was actually played before being asked to
     * destroy a unit, and only the still-uncomputed final values are ever deferred — nothing
     * published gets retracted. {@code startSide == ATTACKER} marks the first entry for this
     * skirmish (never a resumption — see {@link #decideChooseForcedDestroyTarget}), so the flip
     * fires at most once per skirmish, right before whichever side's trigger pauses first. Once
     * neither remaining side has a live trigger, continues into {@link #continueSkirmishResolution}
     * (sub-steps a+b bundled into one {@link Event.SkirmishCardsRevealed}, unchanged for every
     * skirmish that never needed the split). {@code events} is the caller's own accumulated list,
     * appended to and returned in place — mirrors {@link #resolveEndOfDestroyUnitsThenFinalize}'s
     * own convention.
     */
    private static List<Event> resolvePreValueForcedDestroyThenContinue(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish, BattleSide startSide, List<Event> events) {
        List<BattleSide> sidesToProcess = startSide == BattleSide.ATTACKER
                ? List.of(BattleSide.ATTACKER, BattleSide.DEFENDER) : List.of(BattleSide.DEFENDER);

        for (BattleSide side : sidesToProcess) {
            BattleSide opposingSide = side == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
            PlayerId ownController = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
            PlayerId opposingController = side == BattleSide.ATTACKER ? frame.defender() : frame.attacker();
            for (Ability ability : activeAbilitiesFor(state, catalog, frame, skirmish, side)) {
                if (ability instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy
                        && forcesDestroy.timing() == AbilityTiming.ON_CARDS_REVEALED) {
                    PSet<UnitId> candidates = forcedDestroyCandidates(
                            state, catalog, frame, skirmish, opposingSide, ownController, opposingController,
                            forcesDestroy, Set.of());
                    if (!candidates.isEmpty()) {
                        if (startSide == BattleSide.ATTACKER) {
                            events.add(combatCardsFlippedEvent(order, skirmishIndex, skirmish));
                        }
                        events.add(new Event.ForcedDestroyChoiceAwaited(order, skirmishIndex, side));
                        return events;
                    }
                }
            }
        }
        events.addAll(continueSkirmishResolution(state, catalog, frame, order, skirmishIndex, skirmish));
        return events;
    }

    /**
     * {@code RuleId.BTL_BG_150}: {@code skirmish}'s own placed cards, sub-step (a)'s "flip face-up"
     * fact alone — {@code standard} is guaranteed present by Step 7 ({@code BTL-BG-070}), so {@code
     * .orElseThrow()} is safe.
     */
    private static Event.CombatCardsFlipped combatCardsFlippedEvent(OrderId order, int skirmishIndex, Skirmish skirmish) {
        return new Event.CombatCardsFlipped(
                order, skirmishIndex, skirmish.attackerCards().standard().orElseThrow(),
                skirmish.attackerCards().reinforcement(), skirmish.defenderCards().standard().orElseThrow(),
                skirmish.defenderCards().reinforcement());
    }

    /**
     * F13 (BW8.6)/D4 (BW9.9): {@code choose.player()} must be the side opposing whichever side the
     * open {@code Frame.BattleFrame.pending}'s own {@code awaitingForcedDestroyChoice} names — the
     * ability owner's opponent, the same opponent-chooses shape {@link
     * #decideChooseEndOfDestroyUnitsCasualty} uses. {@code choose.target()} must be one of {@link
     * #forcedDestroyCandidates}'s own recomputed candidates. Destroys {@code choose.target()}, then
     * continues from wherever this pause interrupted, branching on {@code
     * abilityOwner}'s own triggering ability's {@code timing()} (the pending facet's own {@code
     * BattleSide} doesn't distinguish the two Step-7 timings — the ability that owns the pause
     * does): {@code AbilityTiming#ON_CARDS_REVEALED} resumes into {@link
     * #resolvePreValueForcedDestroyThenContinue} (the still-unrevealed skirmish); {@code
     * END_OF_DESTROY_UNITS} resumes into {@link #resolveEndOfDestroyUnitsThenFinalize} exactly as
     * {@link #decideChooseEndOfDestroyUnitsCasualty} does. Either way, {@code choose.target()}'s own
     * destruction is folded into a local {@code state} first ({@code Applier.applyAll}) so the
     * resumption recomputes candidate pools/reinforcement eligibility against a state that already
     * reflects it (D5: an opponent's reinforcement whose last matching unit just died goes inert on
     * its own, the same live-recomputation {@link #decideChooseSkirmishTarget} already relies on).
     */
    static Decider.DecideOutcome decideChooseForcedDestroyTarget(
            GameState state, Catalog catalog, Command.ChooseForcedDestroyTarget choose) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, choose.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.resolvingSkirmish().isEmpty()
                || frame.resolvingSkirmish().get().skirmishIndex() != choose.skirmishIndex()
                || frame.resolvingSkirmish().get().awaitingForcedDestroyChoice().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoForcedDestroyChoicePending(RuleId.BTL_BG_210));
        }
        BattleSide abilityOwner = frame.resolvingSkirmish().get().awaitingForcedDestroyChoice().get();
        BattleSide opponentSide = abilityOwner == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        PlayerId abilityOwnerController = abilityOwner == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        PlayerId expected = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!choose.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, choose.player(), RuleId.BTL_BG_210));
        }

        Skirmish skirmish = frame.skirmishes().get(choose.skirmishIndex());
        Ability.ForcesOpponentToDestroyMatchingUnit ability =
                forcesOpponentToDestroyMatchingUnitAbility(state, catalog, frame, skirmish, abilityOwner);
        Set<UnitId> destroyedSoFar = new HashSet<>();
        PSet<UnitId> candidates = forcedDestroyCandidates(
                state, catalog, frame, skirmish, opponentSide, abilityOwnerController, expected, ability, destroyedSoFar);
        if (!candidates.contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAnEligibleCasualty(choose.target(), RuleId.BTL_BG_210));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.UnitDestroyed(expected, choose.target()));
        if (ability.timing() == AbilityTiming.ON_CARDS_REVEALED) {
            GameState afterForcedDestroy = Applier.applyAll(state, events);
            if (abilityOwner == BattleSide.ATTACKER) {
                resolvePreValueForcedDestroyThenContinue(
                        afterForcedDestroy, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish,
                        BattleSide.DEFENDER, events);
            } else {
                events.addAll(continueSkirmishResolution(
                        afterForcedDestroy, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish));
            }
        } else if (abilityOwner == BattleSide.ATTACKER) {
            Set<UnitId> destroyed = destroyedUnitsSoFar(events);
            resolveEndOfDestroyUnitsThenFinalize(
                    state, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish, destroyed,
                    BattleSide.DEFENDER, events);
        } else {
            finalizeSkirmish(catalog, state, frame, skirmish, choose.order(), choose.skirmishIndex(), events);
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * The single {@code Ability.ForcesOpponentToDestroyMatchingUnit} among {@code abilityOwnerSide}'s
     * own currently-active abilities — unfiltered by {@code HookPoint}/{@code AbilityTiming}, since
     * this resumes a pause that could have been opened at either Step-7 timing (D4, BW9.9); reading
     * the found ability's own {@code timing()} is exactly how {@link #decideChooseForcedDestroyTarget}
     * tells the two apart.
     */
    private static Ability.ForcesOpponentToDestroyMatchingUnit forcesOpponentToDestroyMatchingUnitAbility(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide abilityOwnerSide) {
        for (Ability ability : activeAbilitiesFor(state, catalog, frame, skirmish, abilityOwnerSide)) {
            if (ability instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy) {
                return forcesDestroy;
            }
        }
        throw new IllegalStateException(
                "awaitingForcedDestroyChoice with no matching Ability.ForcesOpponentToDestroyMatchingUnit");
    }
}
