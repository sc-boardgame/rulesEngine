package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.Race;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.query.CombatCardQuery;
import engine.query.ConstructionQuery;
import engine.query.EventCardTurnQuery;
import engine.query.ExecutionTurnQuery;
import engine.query.ScenarioQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitQuery;
import engine.rng.Prng;
import engine.rules.CombatValueRules;
import engine.rules.RuleId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.PendingBattleDecision;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.TriggeredCollateralDamage;
import engine.state.TriggeredSplash;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code BTL-BG-010}'s nine-step battle sequence is split across five sibling files, this one the
 * thin shared home every other one reaches into: order-token placement and Step 3's Combat-card
 * draw ({@link #battleInitEvents}/{@link #drawCombatCardsForBattle}, called from {@code
 * MobilizeDecider.decidePassMobilizeStep} when Move Units leaves a player coexisting with an
 * enemy), the {@code Decider} auto-transition loop's own {@code Frame.BattleFrame} router ({@link
 * #autoTransition}), Step 8's splash-casualty auto-resolution/{@code Command.ChooseSplashCasualty}
 * ({@link #autoTransitionSplash}/{@link #decideChooseSplashCasualty}), the shared frame/step/
 * placement-context lookups every sibling needs ({@link #currentBattleFrame}/{@link
 * #currentAwaitedStep}/{@link #currentCardPlacementContext}/{@link #sideOf}), and the Combat-card
 * draw/shuffle primitives ({@link #drawCombatCards}/{@link #shuffle}) {@code ResearchDecider} and
 * {@code EventCardDecider} also reuse verbatim. {@link BattleAbilityDecider} owns Step 2 (start-of-
 * battle abilities); {@link SkirmishArrangementDecider} owns Steps 4–6 (pairing, support, card
 * placement); {@link SkirmishResolutionDecider} owns Step 7 (skirmish resolution, Cancel, splash
 * triggers, end-of-Destroy-Units abilities); {@link BattleOutcomeDecider} owns Steps 9–10 (outcome,
 * retreat, cloak withdrawal, battle close).
 */
final class BattleDecider {

    private BattleDecider() {
    }

    /**
     * {@code RuleId.MOB_BG_010}/{@code RuleId.MOB_BG_060}/{@code RuleId.CBT_BG_010} (whether a
     * battle happens at all, and against whom — {@code CBT-BG-010}'s own attacker/defender
     * definition): the bracketed battle-init event sequence for {@code attacker}'s Mobilize
     * {@code order} on {@code planet}, or an empty list if Move Units never left him coexisting
     * with another player anywhere on it. When a battle does begin: {@link
     * Event.OrderTokenPlacedInBattle} (Step 1, {@code BTL-BG-020}), any automatic hero whole-battle
     * grants ({@link #heroPresenceGrantEvents}, {@code HERO-BW-030} — Jim Raynor's own "when it is
     * present at the start of a battle, receive +1 attack," gap-fix), and an {@link
     * Event.BattleStepAdvanced} into Step 2, left open there awaiting the attacker ({@code
     * Event.BattleSideAwaited}) for {@code Command.UseStartOfBattleAbility}/{@code UseConsume}/
     * {@code PassStartOfBattleAbilities}. Step 2 closing (either side's own turn there) is what
     * pushes Step 3's Combat-card draw and Step 4's opening ({@link BattleAbilityDecider#closeStartOfBattleTurn}).
     * Unlike every other order-resolving command's own tail, {@code
     * MobilizeDecider.decidePassMobilizeStep} does not emit a bare {@code Event.OrderReturned} when
     * this list is non-empty: the order stays in progress until the battle itself concludes
     * ({@link #autoTransition}'s own tail).
     */
    static List<Event> battleInitEvents(GameState state, Catalog catalog, OrderId order, PlayerId attacker, PlanetId planet) {
        Optional<Integer> engaged = ConstructionQuery.enemyEngagementArea(state, attacker, planet);
        if (engaged.isEmpty()) {
            return List.of();
        }
        int areaIndex = engaged.get();
        PlayerId defender = ConstructionQuery.otherControllerInArea(state, attacker, planet, areaIndex).orElseThrow();

        List<Event> events = new ArrayList<>();
        events.add(new Event.OrderTokenPlacedInBattle(order, planet, areaIndex, attacker, defender));
        events.addAll(heroPresenceGrantEvents(state, catalog, order, attacker, defender, planet, areaIndex));
        events.add(new Event.BattleStepAdvanced(BattleStep.START_OF_BATTLE_ABILITIES));
        events.add(new Event.BattleSideAwaited(order, BattleSide.ATTACKER));
        return events;
    }

    /**
     * {@code HERO-BW-030} (gap-fix — see {@code docs/plans/gap-fix-raynor-automatic-bonus-plan.md}):
     * one {@link Event.HeroBattleWideBonusGranted} for each side that has a hero present in {@code
     * areaIndex} of {@code planet} whose own {@code CombatValueRules#heroAbilities} include an
     * {@code Ability.GrantsBattleWideBonus} clause (Jim Raynor's own "when it is present at the
     * start of a battle, receive +1 attack in each skirmish" — unlike Zeratul's "At the start of a
     * battle:" clause, Raynor's prints no optionality, so it is not one of {@code BTL-BG-030}'s
     * Step-2 abilities and needs no player command at all). Not registered as its own {@code
     * DRIVER_METHODS} entry in {@code BattleDeciderDriverPurityTest} — it never itself advances
     * {@code BattleStep} — but kept a separate method from {@link #battleInitEvents} specifically so
     * that driver's own body stays free of any {@code engine.catalog.Ability} reference, per that
     * test's "the driver must stay keyword-blind" check.
     */
    private static List<Event> heroPresenceGrantEvents(
            GameState state, Catalog catalog, OrderId order, PlayerId attacker, PlayerId defender,
            PlanetId planet, int areaIndex) {
        List<Event> events = new ArrayList<>();
        for (BattleSide side : BattleSide.values()) {
            PlayerId player = side == BattleSide.ATTACKER ? attacker : defender;
            for (UnitId unitId : BattleQuery.unitsInContestedArea(state, player, planet, areaIndex)) {
                for (Ability ability : CombatValueRules.heroAbilities(catalog, state.units().get(unitId))) {
                    if (ability instanceof Ability.GrantsBattleWideBonus bonus) {
                        events.add(new Event.HeroBattleWideBonusGranted(order, side, unitId, bonus));
                    }
                }
            }
        }
        return events;
    }

    /**
     * {@code RuleId.BTL_BG_040}/{@code RuleId.BTL_BG_330} (Step 3): the attacker's and defender's
     * own Combat-card draw plus the {@code Event.BattleStepAdvanced} into Step 4 — shared by {@link
     * #battleInitEvents}'s auto-skip call site and {@link BattleAbilityDecider#closeStartOfBattleTurn}'s interactive
     * one. {@code startingRng} is threaded rather than re-read from {@code state.rng()}, so a
     * caller that already consumed randomness earlier in the same {@code decide} call (Consume's
     * own draw) never has it double-spent. {@code attackerOrderSpecial} ({@code RuleId.SPO_BG_070})
     * draws the attacker five Combat cards instead of three — the triggering Mobilize order's own
     * {@code OrderId.special()}, read directly off {@code Frame.BattleFrame.order()} at every call
     * site rather than a new frame field, since the order id already carries the fact for as long
     * as the battle stays open.
     */
    static List<Event> drawCombatCardsForBattle(
            GameState state, Catalog catalog, Rng startingRng, PlayerId attacker, PlayerId defender,
            boolean attackerOrderSpecial) {
        List<Event> events = new ArrayList<>();
        Player attackerPlayer = state.players().get(attacker);
        int attackerBonus = EventCardTurnQuery.bonusCombatCardDraw(state, catalog, attacker, true);
        DrawResult attackerDraw =
                drawCombatCards(startingRng, attackerPlayer, (attackerOrderSpecial ? 5 : 3) + attackerBonus);
        events.add(new Event.CombatCardsDrawn(
                attacker, attackerDraw.hand(), attackerDraw.drawPile(), attackerDraw.discardPile(), attackerDraw.rng()));

        Player defenderPlayer = state.players().get(defender);
        int defenderDrawCount = defenderPlayer.faction().race() == Race.PROTOSS ? 3 : 1;
        int defenderBonus = EventCardTurnQuery.bonusCombatCardDraw(state, catalog, defender, false);
        if (ScenarioQuery.isUnplayedOvermind(state, defender)) {
            // RuleId.SCEN_BW_590: "cards equal to the number of Overmind units plus two".
            Frame.BattleFrame frame = (Frame.BattleFrame) state.flow().stack().get(0);
            defenderDrawCount = 2 + (int) state.units().values().stream()
                    .filter(unit -> UnitQuery.controllerOf(unit).equals(defender)
                            && UnitLocationQuery.isInArea(unit, frame.planet(), frame.areaIndex()))
                    .count();
        }
        DrawResult defenderDraw = drawCombatCards(attackerDraw.rng(), defenderPlayer, defenderDrawCount + defenderBonus);
        events.add(new Event.CombatCardsDrawn(
                defender, defenderDraw.hand(), defenderDraw.drawPile(), defenderDraw.discardPile(), defenderDraw.rng()));

        events.add(new Event.BattleStepAdvanced(BattleStep.ESTABLISH_SKIRMISHES));
        return events;
    }

    /**
     * {@code Decider}'s auto-transition loop's own {@code Frame.BattleFrame} arm: a pure router
     * dispatch over three mutually exclusive, non-ambiguous guards (distinct {@code BattleStep}
     * values, so at most one matches per call). {@code RESOLVE_SKIRMISHES} with every skirmish
     * resolved ({@code BattleQuery.unresolvedSkirmishIndices} vacuously empty when {@code
     * frame.skirmishes()} itself is empty too, covering an undefended contested area with no
     * special case) first settles every triggered Collateral Damage grant ({@code KEY-BW-240},
     * {@link #autoTransitionCollateralDamage}), then advances into {@code RESOLVE_SPLASH_DAMAGE}
     * ({@code BTL-BG-240}); that step
     * itself hands off to {@link #autoTransitionSplash}. {@code RESOLVE_RETREATS} with {@code
     * pending} empty — true when {@link BattleOutcomeDecider#concludeBattleOutcome} never set a
     * retreat (no retreat owed, or one forced by destruction instead), once {@link
     * BattleOutcomeDecider#decideRetreat} has just cleared the obligation it raised, or once BW9.15's
     * own {@code Command.UseInfestCommandCenterSwap}/{@code DeclineInfestCommandCenterSwap} has just
     * cleared its own installation-swap pause — checked generally rather than narrowed to {@code
     * pendingRetreat}, so a still-open swap offer doesn't get skipped straight past into a second,
     * spurious {@link BattleOutcomeDecider#concludeBattle} call — hands off to {@link
     * BattleOutcomeDecider#concludeBattle}.
     */
    static List<Event> autoTransition(GameState state, Catalog catalog, Frame.BattleFrame frame) {
        if (frame.step() == BattleStep.RESOLVE_SKIRMISHES && BattleQuery.unresolvedSkirmishIndices(frame).isEmpty()) {
            Optional<TriggeredCollateralDamage> collateral = BattleQuery.nextCollateralDamageEntry(frame);
            if (collateral.isPresent()) {
                return autoTransitionCollateralDamage(state, frame, collateral.get());
            }
            return List.of(new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE));
        }
        if (frame.step() == BattleStep.RESOLVE_SPLASH_DAMAGE) {
            return autoTransitionSplash(state, catalog, frame);
        }
        if (frame.step() == BattleStep.RESOLVE_RETREATS && frame.pending().isEmpty()) {
            return BattleOutcomeDecider.concludeBattle(state, catalog, frame, new ArrayList<>());
        }
        return List.of();
    }

    /**
     * {@code RuleId.KEY_BW_240} (end of Step 7): {@code entry} is the next triggered Collateral
     * Damage grant due ({@code BattleQuery.nextCollateralDamageEntry}). Per {@code
     * docs/reference/Ambiguous_rules_HQ_revised.pdf} it is only now, with every skirmish resolved,
     * checked for: if its front-line unit was destroyed during the step, or nothing is left in the
     * area to destroy, it fizzles ({@link Event.CollateralDamageResolved} alone); otherwise this
     * returns no events at all — its owner owes {@code Command.ChooseCollateralDamageTarget}.
     */
    private static List<Event> autoTransitionCollateralDamage(
            GameState state, Frame.BattleFrame frame, TriggeredCollateralDamage entry) {
        if (SkirmishResolutionDecider.collateralDamageStillDue(state, frame, entry)) {
            return List.of();
        }
        return List.of(new Event.CollateralDamageResolved(frame.order(), entry));
    }

    /**
     * {@code RuleId.BTL_BG_240} (Step 8): {@code BattleQuery.nextSplashEntry} names the next
     * triggered-splash entry due, in {@code KEY-BG-190}/{@code KEY-BG-200} priority order. Once
     * none remain, hands off to {@link BattleOutcomeDecider#concludeBattleOutcome} — it does not advance the step into
     * {@code RESOLVE_SPLASH_DAMAGE} itself, {@link #autoTransition}'s own first arm already did.
     * Otherwise, if the affected player has no eligible surviving unit to destroy, resolves the
     * entry automatically with no destruction ({@code KEY-BG-200}'s own "as many as possible" —
     * nothing left for this one); if he does, returns no events at all — a real decision is owed,
     * {@code Command.ChooseSplashCasualty}. Nor does it while a Recharge choice is owed.
     */
    static List<Event> autoTransitionSplash(GameState state, Catalog catalog, Frame.BattleFrame frame) {
        if (frame.pending().isPresent()) {
            return List.of();
        }
        Optional<TriggeredSplash> next = BattleQuery.nextSplashEntry(catalog, frame);
        if (next.isEmpty()) {
            return BattleOutcomeDecider.concludeBattleOutcome(state, catalog, frame);
        }
        PSet<UnitId> candidates = BattleQuery.splashCasualtyCandidates(state, catalog, frame, next.get());
        if (!candidates.isEmpty()) {
            return List.of();
        }
        return resolveSplashEntry(state, catalog, frame, next.get(), Optional.empty());
    }

    /**
     * {@code RuleId.KEY_BG_190}/{@code RuleId.KEY_BG_210} (Step 8): the event(s) resolving
     * {@code entry} — a preceding {@link Event.UnitDestroyed} when {@code target} is present,
     * followed by {@link #splashEntryResolved}, or by the choice to take the card back first if
     * its side may ({@link #splashCardRecharge}).
     */
    private static List<Event> resolveSplashEntry(
            GameState state, Catalog catalog, Frame.BattleFrame frame, TriggeredSplash entry, Optional<UnitId> target) {
        List<Event> events = new ArrayList<>();
        target.ifPresent(unit -> events.add(new Event.UnitDestroyed(
                BattleQuery.affectedPlayer(frame, entry), unit,
                new UnitLossCause.SplashDamage(
                        entry.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender(),
                        entry instanceof TriggeredSplash.CardTriggered triggered
                                ? Optional.of(triggered.card()) : Optional.empty()))));
        Optional<Event.CardRecharged> recharge = splashCardRecharge(state, catalog, frame, entry);
        events.add(recharge.isPresent()
                ? new Event.RechargeChoiceAwaited(
                        frame.order(), recharge.get().skirmishIndex(), entry.side(), recharge.get().slot(),
                        recharge.get().card(), recharge.get().grantingTechnology())
                : splashEntryResolved(catalog, frame, entry));
        return events;
    }

    /**
     * Removes {@code entry} from the open {@code Frame.BattleFrame.triggeredSplash} and, for a
     * {@code TriggeredSplash.CardTriggered} entry, routes its own card to discard or the Technology
     * deck per {@code KEY-BG-210}/{@code KEY-BG-120}.
     */
    private static Event splashEntryResolved(Catalog catalog, Frame.BattleFrame frame, TriggeredSplash entry) {
        boolean returnsToTechDeck = entry instanceof TriggeredSplash.CardTriggered cardTriggered
                && BattleQuery.hasReturnsToTechnologyDeck(catalog, cardTriggered.card());
        return new Event.SplashCasualtyResolved(frame.order(), entry, returnsToTechDeck);
    }

    /**
     * {@code RuleId.KEY_BW_270}/{@code RuleId.KEY_BG_210}: a triggered splash card is discarded only
     * once its damage is resolved, so that is when Recharge may take it back. Empty if {@code
     * entry}'s side has no Recharge for it, or if the card is not his own.
     */
    private static Optional<Event.CardRecharged> splashCardRecharge(
            GameState state, Catalog catalog, Frame.BattleFrame frame, TriggeredSplash entry) {
        PlayerId controller = entry.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!(entry instanceof TriggeredSplash.CardTriggered triggered) || !triggered.owner().equals(controller)) {
            return Optional.empty();
        }
        CombatCardSlot slot = CombatCardQuery.asReinforcement(catalog, triggered.card()).isPresent()
                ? CombatCardSlot.REINFORCEMENT : CombatCardSlot.STANDARD;
        return BattleQuery.activeRechargeGrant(
                        state, catalog, controller, slot,
                        ExecutionTurnQuery.currentExecutionFrame(state).rechargeDepletedThisPhase())
                .map(grant -> new Event.CardRecharged(
                        frame.order(), triggered.skirmishIndex(), entry.side(), slot, triggered.card(), grant));
    }

    /** {@code RuleId.KEY_BW_270}: {@code side}'s answer to the choice {@link #resolveSplashEntry} opened. */
    static List<Event> settleSplashCardRecharge(
            GameState state, Catalog catalog, Frame.BattleFrame frame, int skirmishIndex, BattleSide side,
            boolean accept) {
        TriggeredSplash entry = BattleQuery.nextSplashEntry(catalog, frame).orElseThrow();
        List<Event> events = new ArrayList<>();
        events.add(new Event.RechargeChoiceResolved(frame.order(), skirmishIndex, side));
        if (accept) {
            events.add(splashCardRecharge(state, catalog, frame, entry).orElseThrow());
        }
        events.add(splashEntryResolved(catalog, frame, entry));
        return events;
    }

    /**
     * {@code RuleId.KEY_BG_190} (Step 8): {@code choose.player()} must be {@link
     * BattleQuery#affectedPlayer} for the current head of the open {@code
     * Frame.BattleFrame.triggeredSplash} ({@code BattleQuery.nextSplashEntry}); {@code
     * choose.target()} must be one of {@code BattleQuery.splashCasualtyCandidates}'s own recomputed
     * pool for it.
     */
    static Decider.DecideOutcome decideChooseSplashCasualty(
            GameState state, Catalog catalog, Command.ChooseSplashCasualty choose) {
        FrameTurn turn = battleFrameTurn(state, choose.order());
        if (!(turn instanceof FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((FrameTurn.Refused) turn).outcome();
        }
        if (frame.step() != BattleStep.RESOLVE_SPLASH_DAMAGE) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.KEY_BG_190));
        }
        if (frame.resolvingSkirmish().isPresent()) {
            return new Decider.DecideOutcome.Refused(new Rejection.SkirmishResolutionPending(
                    frame.resolvingSkirmish().get().skirmishIndex(), RuleId.KEY_BW_270));
        }
        Optional<TriggeredSplash> next = BattleQuery.nextSplashEntry(catalog, frame);
        if (next.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoSplashCasualtyPending(RuleId.KEY_BG_190));
        }
        PlayerId affected = BattleQuery.affectedPlayer(frame, next.get());
        if (!choose.player().equals(affected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(affected, choose.player(), RuleId.KEY_BG_190));
        }
        PSet<UnitId> candidates = BattleQuery.splashCasualtyCandidates(state, catalog, frame, next.get());
        if (!candidates.contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAValidTarget(choose.target(), RuleId.KEY_BG_190));
        }
        return new Decider.DecideOutcome.Decided(
                resolveSplashEntry(state, catalog, frame, next.get(), Optional.of(choose.target())));
    }

    /** Rule evaluation's result for locating the open battle frame: the frame itself, or why there isn't one. */
    sealed interface BattleFrameCheck {
        record Ok(Frame.BattleFrame frame) implements BattleFrameCheck {
        }

        record Refused(Rejection rejection) implements BattleFrameCheck {
        }
    }

    /**
     * The shared frame lookup every battle-step command needs: a {@code Frame.BattleFrame} for
     * exactly {@code order} sits on top of the stack (else {@code Rejection.NoBattleInProgress},
     * {@code RuleId.BTL_BG_010}) — mirrors {@code MobilizeDecider#currentMobilizeFrame} exactly,
     * except a battle command's legality never turns on {@code Frame.ExecutionFrame.current()}: the
     * defender, not just the attacker, must be able to act during Step 5.
     */
    static BattleFrameCheck currentBattleFrame(GameState state, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BattleFrame battleFrame)
                || !battleFrame.order().equals(order)) {
            return new BattleFrameCheck.Refused(new Rejection.NoBattleInProgress(order, RuleId.BTL_BG_010));
        }
        return new BattleFrameCheck.Ok(battleFrame);
    }

    /**
     * {@link #currentBattleFrame} resolved straight to a decide-method result: either the frame to
     * proceed with, or the {@code Decider.DecideOutcome.Refused} to return immediately. Every
     * decide method that only needs {@code currentBattleFrame}'s frame (not
     * {@code currentAwaitedStep}'s side, nor {@code currentCardPlacementContext}'s
     * side-plus-replacement) unwraps through this single call instead of repeating the
     * check-then-cast boilerplate at each call site, so a future change to how a refusal is
     * reported only has to happen here.
     */
    sealed interface FrameTurn {
        record Ready(Frame.BattleFrame frame) implements FrameTurn {
        }

        record Refused(Decider.DecideOutcome.Refused outcome) implements FrameTurn {
        }
    }

    static FrameTurn battleFrameTurn(GameState state, OrderId order) {
        BattleFrameCheck check = currentBattleFrame(state, order);
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new FrameTurn.Refused(new Decider.DecideOutcome.Refused(refused.rejection()));
        }
        return new FrameTurn.Ready(((BattleFrameCheck.Ok) check).frame());
    }

    /** Rule evaluation's result for a Step-5/Step-6 command: the frame and the acting side, or why it's refused. */
    sealed interface AwaitedStepCheck {
        record Ok(Frame.BattleFrame frame, BattleSide side) implements AwaitedStepCheck {
        }

        record Refused(Rejection rejection) implements AwaitedStepCheck {
        }
    }

    /**
     * The shared legality every Step-2 (start-of-battle abilities), Step-5 (support assignment)
     * and Step-6 (card placement) command needs: an open {@code Frame.BattleFrame} at {@code step}
     * for exactly {@code order}, {@code player} is one of its two combatants ({@code
     * Rejection.NotABattleParticipant}), no {@code PendingBattleDecision.StartOfBattleForcedDestroy}
     * is still open ({@code Rejection.StartOfBattleForcedDestroyChoicePending} — BW9.11 bugfix, see
     * below), and {@code player}'s side is exactly the one {@code frame.awaiting()} currently names
     * ({@code Rejection.NotYourTurn}, citing {@code rule}).
     *
     * <p>The pending check exists because a {@code START_OF_BATTLE}-timed {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} trigger (D4, BW9.9; real cards Charon Boosters/
     * Leg Enhancements, BW9.11) pauses on {@code Event.StartOfBattleForcedDestroyChoiceAwaited}
     * <em>without</em> advancing {@code frame.awaiting()} — the turn only actually closes once
     * {@code Command.ChooseStartOfBattleForcedDestroyTarget} resolves the pause and calls {@code
     * BattleAbilityDecider.closeStartOfBattleTurn} itself. Left unchecked, the ability's own owner
     * still reads as "awaiting" for the whole pause window and could submit a second Step-2 command
     * (another {@code UseStartOfBattleAbility}, or {@code PassStartOfBattleAbilities}) before the
     * opponent ever answers the first one — silently granting a second start-of-battle action in
     * violation of {@code BTL-BG-030}'s one-per-battle cap. `Command
     * .ChooseStartOfBattleForcedDestroyTarget` itself is unaffected: it resolves via {@link
     * #battleFrameTurn}, not this method, so the pending check here never blocks its own resolution.
     */
    static AwaitedStepCheck currentAwaitedStep(
            GameState state, OrderId order, PlayerId player, BattleStep step, RuleId rule) {
        BattleFrameCheck check = currentBattleFrame(state, order);
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new AwaitedStepCheck.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != step) {
            return new AwaitedStepCheck.Refused(new Rejection.WrongBattleStep(frame.step(), rule));
        }
        if (frame.pending().isPresent()
                && frame.pending().get() instanceof PendingBattleDecision.StartOfBattleForcedDestroy) {
            return new AwaitedStepCheck.Refused(new Rejection.StartOfBattleForcedDestroyChoicePending(rule));
        }
        Optional<BattleSide> side = sideOf(frame, player);
        if (side.isEmpty()) {
            return new AwaitedStepCheck.Refused(new Rejection.NotABattleParticipant(player, rule));
        }
        if (frame.awaiting().isEmpty() || frame.awaiting().get() != side.get()) {
            return new AwaitedStepCheck.Refused(new Rejection.NotYourTurn(awaitedPlayer(frame), player, rule));
        }
        return new AwaitedStepCheck.Ok(frame, side.get());
    }

    /**
     * {@link #currentAwaitedStep} resolved straight to a decide-method result: either the frame
     * and acting side to proceed with, or the {@code Decider.DecideOutcome.Refused} to return
     * immediately. See {@link #battleFrameTurn}'s own Javadoc for why this exists.
     */
    sealed interface AwaitedTurn {
        record Ready(Frame.BattleFrame frame, BattleSide side) implements AwaitedTurn {
        }

        record Refused(Decider.DecideOutcome.Refused outcome) implements AwaitedTurn {
        }
    }

    static AwaitedTurn awaitedTurn(GameState state, OrderId order, PlayerId player, BattleStep step, RuleId rule) {
        AwaitedStepCheck check = currentAwaitedStep(state, order, player, step, rule);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new AwaitedTurn.Refused(new Decider.DecideOutcome.Refused(refused.rejection()));
        }
        AwaitedStepCheck.Ok ok = (AwaitedStepCheck.Ok) check;
        return new AwaitedTurn.Ready(ok.frame(), ok.side());
    }

    /**
     * {@link #awaitedTurn}'s own frame/side resolution, minus the {@code awaiting}-cursor and
     * pending-forced-destroy checks — for a Step-2 action that isn't one of {@code BTL-BG-030}'s
     * shared-slot abilities and so doesn't participate in that slot's attacker→defender turn
     * handoff at all: {@code Command.UseGuardToken} ({@code BTL-BW-035}/{@code DEF-BW-060}, gap-fix
     * — see {@code docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md}). Legal for
     * either side to be a participant of ({@code Rejection.NotABattleParticipant} if not), at any
     * point while {@code step} is still open, regardless of whose turn {@code frame.awaiting()}
     * currently names and regardless of an open {@code
     * PendingBattleDecision.StartOfBattleForcedDestroy} pause (orthogonal to a guard token, which
     * touches neither field).
     */
    sealed interface OpenStepTurn {
        record Ready(Frame.BattleFrame frame, BattleSide side) implements OpenStepTurn {
        }

        record Refused(Decider.DecideOutcome.Refused outcome) implements OpenStepTurn {
        }
    }

    static OpenStepTurn openStep(GameState state, OrderId order, PlayerId player, BattleStep step, RuleId rule) {
        BattleFrameCheck check = currentBattleFrame(state, order);
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new OpenStepTurn.Refused(new Decider.DecideOutcome.Refused(refused.rejection()));
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != step) {
            return new OpenStepTurn.Refused(
                    new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), rule)));
        }
        Optional<BattleSide> side = sideOf(frame, player);
        if (side.isEmpty()) {
            return new OpenStepTurn.Refused(
                    new Decider.DecideOutcome.Refused(new Rejection.NotABattleParticipant(player, rule)));
        }
        return new OpenStepTurn.Ready(frame, side.get());
    }

    /** Rule evaluation's result for {@code Command.PlaceStandardCard}/{@code PlaceCombatCardFromDeck}: the frame, acting side, and whether this is a Cancel replacement, or why it's refused. */
    sealed interface PlacementContext {
        record Ok(Frame.BattleFrame frame, BattleSide side, boolean replacement) implements PlacementContext {
        }

        record Refused(Rejection rejection) implements PlacementContext {
        }
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.BTL_BG_070} (Step 6) or {@code
     * RuleId.KEY_BG_050} (a Cancel replacement): either an open {@code Frame.BattleFrame} at
     * {@link BattleStep#PLACE_COMBAT_CARDS} with {@code player}'s own side currently awaited — the
     * ordinary path, {@link #currentAwaitedStep}'s own shape — or one at {@link
     * BattleStep#RESOLVE_SKIRMISHES} whose {@code pending}'s own {@code awaitingCancelReplacement}
     * both names {@code skirmishIndex} and still awaits {@code player}'s own side. Tried in that
     * order: the ordinary path first, since the two steps never overlap.
     */
    static PlacementContext currentCardPlacementContext(
            GameState state, OrderId order, PlayerId player, int skirmishIndex, RuleId rule) {
        BattleFrameCheck battleCheck = currentBattleFrame(state, order);
        if (battleCheck instanceof BattleFrameCheck.Refused refused) {
            return new PlacementContext.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) battleCheck).frame();

        if (frame.step() == BattleStep.PLACE_COMBAT_CARDS) {
            Optional<BattleSide> side = sideOf(frame, player);
            if (side.isEmpty()) {
                return new PlacementContext.Refused(new Rejection.NotABattleParticipant(player, rule));
            }
            if (frame.awaiting().isEmpty() || frame.awaiting().get() != side.get()) {
                return new PlacementContext.Refused(new Rejection.NotYourTurn(awaitedPlayer(frame), player, rule));
            }
            return new PlacementContext.Ok(frame, side.get(), false);
        }

        if (frame.step() == BattleStep.RESOLVE_SKIRMISHES && frame.resolvingSkirmish().isPresent()
                && frame.resolvingSkirmish().get().skirmishIndex() == skirmishIndex) {
            PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().get();
            Optional<BattleSide> side = sideOf(frame, player);
            if (side.isEmpty()) {
                return new PlacementContext.Refused(new Rejection.NotABattleParticipant(player, rule));
            }
            if (!pending.awaitingCancelReplacement().contains(side.get())) {
                return new PlacementContext.Refused(new Rejection.NotAwaitingCancelReplacement(player, rule));
            }
            return new PlacementContext.Ok(frame, side.get(), true);
        }

        if (frame.step() == BattleStep.RESOLVE_SKIRMISHES) {
            return new PlacementContext.Refused(new Rejection.NoCancelReplacementPending(rule));
        }
        return new PlacementContext.Refused(new Rejection.WrongBattleStep(frame.step(), rule));
    }

    /**
     * {@link #currentCardPlacementContext} resolved straight to a decide-method result: either
     * the frame, acting side, and Cancel-replacement flag to proceed with, or the {@code
     * Decider.DecideOutcome.Refused} to return immediately. See {@link #battleFrameTurn}'s own
     * Javadoc for why this exists.
     */
    sealed interface PlacementTurn {
        record Ready(Frame.BattleFrame frame, BattleSide side, boolean replacement) implements PlacementTurn {
        }

        record Refused(Decider.DecideOutcome.Refused outcome) implements PlacementTurn {
        }
    }

    static PlacementTurn cardPlacementTurn(
            GameState state, OrderId order, PlayerId player, int skirmishIndex, RuleId rule) {
        PlacementContext check = currentCardPlacementContext(state, order, player, skirmishIndex, rule);
        if (check instanceof PlacementContext.Refused refused) {
            return new PlacementTurn.Refused(new Decider.DecideOutcome.Refused(refused.rejection()));
        }
        PlacementContext.Ok ok = (PlacementContext.Ok) check;
        return new PlacementTurn.Ready(ok.frame(), ok.side(), ok.replacement());
    }

    /** Which side of {@code frame} {@code player} is, if either. */
    static Optional<BattleSide> sideOf(Frame.BattleFrame frame, PlayerId player) {
        if (player.equals(frame.attacker())) {
            return Optional.of(BattleSide.ATTACKER);
        }
        if (player.equals(frame.defender())) {
            return Optional.of(BattleSide.DEFENDER);
        }
        return Optional.empty();
    }

    /** {@code frame.awaiting()}'s side, resolved to the {@link PlayerId} who controls it. Only called once {@code awaiting} is known present. */
    private static PlayerId awaitedPlayer(Frame.BattleFrame frame) {
        return frame.awaiting().orElseThrow() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
    }

    /**
     * One player's Combat-card draw outcome: his post-draw hand, draw pile, discard pile, and the
     * advanced {@link Rng}. Package-private: {@code ResearchDecider} reuses {@link
     * #drawCombatCards} verbatim for {@code RCH-BG-040}'s own Step 2 draw.
     */
    record DrawResult(PSet<CardId> hand, PVector<CardId> drawPile, PSet<CardId> discardPile, Rng rng) {
    }

    /**
     * {@code RuleId.BTL_BG_040}/{@code RuleId.RCH_BG_080}: draws {@code count} cards off the top
     * of {@code player.combatCardDrawPile()} into his hand. {@code BTL-BG-040} draws from an
     * already-shuffled pile (last shuffled at {@code SET-BG-100}, or by an earlier reshuffle), so
     * this never shuffles the draw pile itself — only {@code RCH-BG-080}'s reshuffle-on-exhaustion
     * consumes {@code rng}, the instant the pile runs out mid-draw; {@code rng} comes back
     * unchanged whenever a reshuffle was never needed. Package-private: {@code
     * ResearchDecider.decideDrawResearchCombatCards} reuses this verbatim for {@code RCH-BG-040}.
     * {@code RCH-BG-080} gap-fix: since hand-limit discard is deferred to Regrouping Step 9
     * ({@code REGR-BG-180}), a single round's own draws can exhaust both piles at once — this is a
     * mandatory, automatic entitlement rather than a refusable command, so the draw is simply
     * capped short of {@code count} (possibly zero) once both piles are empty, instead of throwing.
     */
    static DrawResult drawCombatCards(Rng rng, Player player, int count) {
        List<CardId> drawPile = new ArrayList<>(player.combatCardDrawPile());
        List<CardId> discardPile = new ArrayList<>(player.discardPile());
        List<CardId> hand = new ArrayList<>(player.hand());
        Rng current = rng;
        for (int i = 0; i < count; i++) {
            if (drawPile.isEmpty()) {
                if (discardPile.isEmpty()) {
                    break;
                }
                Shuffled<CardId> reshuffled = shuffle(current, discardPile);
                drawPile = new ArrayList<>(reshuffled.items());
                discardPile = new ArrayList<>();
                current = reshuffled.next();
            }
            hand.add(drawPile.remove(0));
        }
        return new DrawResult(HashTreePSet.from(hand), TreePVector.from(drawPile), HashTreePSet.from(discardPile), current);
    }

    /**
     * {@code RuleId.RCH_BG_080} gap-fix: whether a standard Combat card exists anywhere in the
     * combined {@code drawPile}/{@code discardPile} pool. {@code decidePlaceCombatCardFromDeck}/
     * {@code decideUseAdaptiveStrategy}'s own reinforcement-skip cascades never shrink this pool on
     * a non-standard draw (a discarded reinforcement stays reachable via the next reshuffle), so
     * without this upfront check a pool containing no standard card at all would reshuffle forever
     * rather than terminate — checked as a plain membership test rather than an iteration-count
     * bound, since only membership is correct regardless of shuffle order.
     */
    static boolean anyStandardCardReachable(
            Catalog catalog, List<CardId> drawPile, List<CardId> discardPile) {
        return Stream.concat(drawPile.stream(), discardPile.stream())
                .anyMatch(id -> CombatCardQuery.asStandard(catalog, id).isPresent());
    }

    /**
     * A shuffled copy of {@code items} plus the {@link Rng} advanced past every draw the shuffle
     * consumed. Package-private: {@code ResearchDecider} reuses {@link #shuffle} verbatim
     * for {@code RCH-BG-070}'s own whole-Combat-deck reshuffle.
     */
    record Shuffled<T>(List<T> items, Rng next) {
    }

    /**
     * An in-place Fisher–Yates shuffle over a fresh copy of {@code items}, deterministic given
     * {@code rng}. Package-private: reused verbatim by {@code ResearchDecider} — see
     * {@link Shuffled}'s own Javadoc.
     */
    static <T> Shuffled<T> shuffle(Rng rng, List<T> items) {
        List<T> mutable = new ArrayList<>(items);
        Rng current = rng;
        for (int i = mutable.size() - 1; i > 0; i--) {
            Prng.IntDraw draw = Prng.nextInt(current, i + 1);
            current = draw.next();
            Collections.swap(mutable, i, draw.value());
        }
        return new Shuffled<>(mutable, current);
    }
}
