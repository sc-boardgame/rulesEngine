package engine.reduce.applier;

import engine.event.Event;
import engine.state.AdaptiveStrategyDraw;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PendingBattleDecision;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Skirmish;
import engine.state.TriggeredSplash;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * {@code BTL-BG-010}'s nine-step battle sequence's state transitions: M8.2's own Steps 1–3 (the
 * {@code Frame.BattleFrame} push, its step advances, and the Combat-card draw fold) plus M8.3's
 * own Steps 4–5 (skirmish pairing/unpairing, the awaited-side flip, and support
 * assignment/unassignment) and the temporary short-circuit pop, moved forward from immediately
 * after Step 3 to immediately after Step 5 (docs/plans/m8-combat-core-plan.md's M8.2 sub-milestone).
 * See {@code engine.reduce.decider.BattleDecider} for the rule evaluation these events already
 * passed — this class only ever installs what the event already carries (docs/architecture.md
 * §3.1). Mirrors {@code MobilizeApplier}'s own push/pop pair, which owned this job before M8.2's
 * reshape.
 */
final class BattleApplier {

    private BattleApplier() {
    }

    /**
     * Pushes {@code Frame.BattleFrame(BattleStep.PLACE_ORDER_TOKEN, event.order(), event.planet(),
     * event.areaIndex(), event.attacker(), event.defender())} above whatever frame is currently on
     * top ({@code RuleId.MOB_BG_010}/{@code MOB_BG_060}/{@code BTL_BG_020}) — mirrors {@code
     * MobilizeApplier#applyMobilizationStarted} exactly.
     */
    static GameState applyOrderTokenPlacedInBattle(GameState state, Event.OrderTokenPlacedInBattle event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.BattleFrame battleFrame = new Frame.BattleFrame(
                BattleStep.PLACE_ORDER_TOKEN, event.order(), event.planet(), event.areaIndex(), event.attacker(),
                event.defender());
        PVector<Frame> newStack = stack.plus(0, battleFrame);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Installs {@code event.step()} as the top-of-stack {@code Frame.BattleFrame.step} — {@code
     * decide} already computed which step comes next (docs/architecture.md §3.1); this never
     * re-derives it. Mirrors {@code BuildApplier#applyBuildStepAdvanced}/{@code
     * RegroupingApplier#applyRegroupingStepAdvanced} exactly. {@code Frame.BattleFrame.withStep}
     * carries every other field — including {@code battleWideDetector} — over from the current
     * frame verbatim, so a step advance out of {@code BattleStep.START_OF_BATTLE_ABILITIES} (the
     * first point that field can hold real state, M9.5) can't lose it.
     */
    static GameState applyBattleStepAdvanced(GameState state, Event.BattleStepAdvanced event) {
        return replaceBattleFrame(state, frame -> frame.withStep(event.step()));
    }

    /**
     * Installs {@code event.hand()}/{@code combatCardDrawPile()}/{@code discardPile()} verbatim
     * onto {@code event.player()}'s {@link Player} entity ({@code RuleId.BTL_BG_040}/{@code
     * RCH_BG_080}) — {@code decide} already computed the draw, and any reshuffle it needed; {@code
     * event.rng()} folds separately via {@code Applier.apply}'s own {@code Event#rngAfter} install.
     */
    static GameState applyCombatCardsDrawn(GameState state, Event.CombatCardsDrawn event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withHandDiscardAndCombatCardDrawPile(
                player, event.hand(), event.combatCardDrawPile(), event.discardPile());
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * {@code RuleId.BTL_BG_260}…{@code 290} (M8.6, Step 9): a genuine no-op fold, mirroring {@link
     * #applySkirmishCardsRevealed} exactly — {@code decide} already classified {@code
     * event.outcome()} purely from state this class already had; the event exists only for a
     * client's own benefit.
     */
    static GameState applyBattleOutcomeDetermined(GameState state, Event.BattleOutcomeDetermined event) {
        return state;
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290} (M8.6, Step 9): installs {@code
     * PendingBattleDecision.Retreat(event.side(), event.requiredCount())} as the open {@code
     * Frame.BattleFrame.pending} — {@code decide} already computed who owes a retreat and how many
     * units it covers.
     */
    static GameState applyRetreatPending(GameState state, Event.RetreatPending event) {
        return replaceBattleFrame(state, frame -> frame.withPending(
                Optional.of(new PendingBattleDecision.Retreat(event.side(), event.requiredCount()))));
    }

    /**
     * {@code RuleId.BTL_BG_320} (M8.6, Step 9 close-out): pops the top-of-stack {@code
     * Frame.BattleFrame} {@link #applyOrderTokenPlacedInBattle} pushed — the order token leaves
     * the contested area and the battle is over. Replaces the deleted M8.2 placeholder {@code
     * Event.BattleShortCircuited}'s own fold, which did exactly this and nothing else.
     */
    static GameState applyBattleConcluded(GameState state, Event.BattleConcluded event) {
        PVector<Frame> stack = state.flow().stack();
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.minus(0)));
    }

    /**
     * {@code RuleId.CBT_BG_040} (M8.3, Step 4): appends {@code new
     * Skirmish(event.attackerUnit(), event.defenderUnit())} to the open {@code
     * Frame.BattleFrame.skirmishes} — {@code decide} already validated the pairing; this only ever
     * installs it, at whichever index is next (the same mechanical append {@code
     * Event.OrderPlaced}'s own stack fold already uses).
     */
    static GameState applySkirmishPaired(GameState state, Event.SkirmishPaired event) {
        return replaceBattleFrame(state, frame -> frame.withSkirmishes(
                frame.skirmishes().plus(new Skirmish(event.attackerUnit(), event.defenderUnit()))));
    }

    /**
     * {@code RuleId.CBT_BG_040} (M8.3, Step 4): removes the skirmish at {@code
     * event.skirmishIndex()} from the open {@code Frame.BattleFrame.skirmishes} — {@code decide}
     * already validated the index.
     */
    static GameState applySkirmishUnpaired(GameState state, Event.SkirmishUnpaired event) {
        return replaceBattleFrame(state, frame -> frame.withSkirmishes(frame.skirmishes().minus(event.skirmishIndex())));
    }

    /**
     * {@code RuleId.BTL_BG_060} (M8.3, Step 5; also Step 2, M9.5): installs {@code event.side()} as
     * the open {@code Frame.BattleFrame.awaiting} — {@code decide} already computed which side comes
     * next.
     */
    static GameState applyBattleSideAwaited(GameState state, Event.BattleSideAwaited event) {
        return replaceBattleFrame(state, frame -> frame.withAwaiting(Optional.of(event.side())));
    }

    /**
     * {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_090} (M8.3, Step 5): adds {@code
     * event.supportingUnit()} to the {@code Skirmish} at {@code event.skirmishIndex()}'s own {@code
     * supportingUnits} — {@code decide} already validated the assignment.
     */
    static GameState applySupportAssigned(GameState state, Event.SupportAssigned event) {
        return replaceBattleFrame(state, frame -> {
            Skirmish skirmish = frame.skirmishes().get(event.skirmishIndex());
            Skirmish updated = new Skirmish(
                    skirmish.attackerUnit(), skirmish.defenderUnit(),
                    skirmish.supportingUnits().plus(event.supportingUnit()));
            return frame.withSkirmishes(frame.skirmishes().with(event.skirmishIndex(), updated));
        });
    }

    /**
     * {@code RuleId.CBT_BG_090} (M8.3, Step 5): removes {@code event.supportingUnit()} from the
     * {@code Skirmish} at {@code event.skirmishIndex()}'s own {@code supportingUnits} — {@code
     * decide} already located which skirmish held it.
     */
    static GameState applySupportUnassigned(GameState state, Event.SupportUnassigned event) {
        return replaceBattleFrame(state, frame -> {
            Skirmish skirmish = frame.skirmishes().get(event.skirmishIndex());
            Skirmish updated = new Skirmish(
                    skirmish.attackerUnit(), skirmish.defenderUnit(),
                    skirmish.supportingUnits().minus(event.supportingUnit()));
            return frame.withSkirmishes(frame.skirmishes().with(event.skirmishIndex(), updated));
        });
    }

    /**
     * {@code RuleId.CBT_BG_120} (M8.4, Step 6): installs {@code event.card()} as {@code
     * event.side()}'s own standard card in the skirmish at {@code event.skirmishIndex()}, and
     * removes it from {@code event.player()}'s hand — {@code decide} already validated both.
     */
    static GameState applyStandardCardPlaced(GameState state, Event.StandardCardPlaced event) {
        GameState withSkirmish = updateCardPlacement(
                state, event.side(), event.skirmishIndex(),
                placement -> new Skirmish.CardPlacement(
                        Optional.of(event.card()), placement.reinforcement(), false, event.faceUp()));
        return withCardRemovedFromHand(withSkirmish, event.player(), event.card());
    }

    /**
     * {@code RuleId.CBT_BG_130} (M8.4, Step 6): installs {@code event.card()} as {@code
     * event.side()}'s own reinforcement card in the skirmish at {@code event.skirmishIndex()}, and
     * removes it from {@code event.player()}'s hand.
     */
    static GameState applyReinforcementCardPlaced(GameState state, Event.ReinforcementCardPlaced event) {
        GameState withSkirmish = updateCardPlacement(
                state, event.side(), event.skirmishIndex(),
                placement -> new Skirmish.CardPlacement(
                        placement.standard(), Optional.of(event.card()), placement.standardFromDeck(), event.faceUp()));
        return withCardRemovedFromHand(withSkirmish, event.player(), event.card());
    }

    /**
     * {@code RuleId.BTL_BG_070} (M8.4, Step 6): clears {@code event.slot()} of {@code
     * event.side()}'s own card placement in the skirmish at {@code event.skirmishIndex()}, and
     * returns {@code event.card()} to {@code event.player()}'s hand — {@code decide} already
     * located the card there.
     */
    static GameState applyCombatCardUnplaced(GameState state, Event.CombatCardUnplaced event) {
        GameState withSkirmish = updateCardPlacement(state, event.side(), event.skirmishIndex(), placement ->
                switch (event.slot()) {
                    case STANDARD -> new Skirmish.CardPlacement(
                            Optional.empty(), placement.reinforcement(), false, placement.faceUp());
                    case REINFORCEMENT -> new Skirmish.CardPlacement(
                            placement.standard(), Optional.empty(), placement.standardFromDeck(), placement.faceUp());
                });
        Player player = withSkirmish.players().get(event.player());
        Player updated = Applier.withHand(player, player.hand().plus(event.card()));
        return Applier.withPlayers(withSkirmish, withSkirmish.players().plus(event.player(), updated));
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120} (M8.4, Step 6): installs {@code
     * event.standardCard()} as {@code event.side()}'s own standard card in the skirmish at {@code
     * event.skirmishIndex()}, marked as played from the deck, and installs {@code event.player()}'s
     * post-cascade {@code combatCardDrawPile}/{@code discardPile} verbatim — {@code decide} already
     * ran {@code BTL-BG-120}'s singleton cascade and any {@code RCH-BG-080} reshuffle it needed.
     */
    static GameState applyCombatCardPlacedFromDeck(GameState state, Event.CombatCardPlacedFromDeck event) {
        GameState withSkirmish = updateCardPlacement(
                state, event.side(), event.skirmishIndex(),
                placement -> new Skirmish.CardPlacement(
                        Optional.of(event.standardCard()), placement.reinforcement(), true, event.faceUp()));
        Player player = withSkirmish.players().get(event.player());
        Player updated = Applier.withHandDiscardAndCombatCardDrawPile(
                player, player.hand(), event.combatCardDrawPile(), event.discardPile());
        return Applier.withPlayers(withSkirmish, withSkirmish.players().plus(event.player(), updated));
    }

    /**
     * {@code RuleId.BTL_BG_150}/{@code RuleId.BTL_BG_160}…{@code 180} (M8.5, Step 7): a genuine
     * no-op fold. {@code decide} already validated and computed everything this event carries
     * (both sides' revealed cards, frozen final values) purely from state {@link
     * engine.reduce.decider.BattleDecider} already had — nothing about a skirmish's own {@code
     * Skirmish.CardPlacement} changes because it was "revealed" (the identities were already
     * present since Step 6; only their *visibility* changes, and visibility is a view-projector
     * concern derived from {@code Frame.BattleFrame.resolvingSkirmish}, not a persisted
     * {@code GameState} fact — see {@code engine.view.PlayerView}/{@code EventRedactor}). The event
     * exists so a client rendering off the event stream alone can animate the flip
     * (docs/architecture.md §3.1's event-expressiveness bar), not because {@code apply} has
     * anything to install.
     */
    static GameState applySkirmishCardsRevealed(GameState state, Event.SkirmishCardsRevealed event) {
        return state;
    }

    /**
     * {@code RuleId.GVF_BG_040} (M8.5, Step 7 sub-step c): installs {@code event.awaiting()} as the
     * open {@code Frame.BattleFrame.pending}'s own {@code
     * PendingBattleDecision.SkirmishResolution.awaitingTargetChoice} (opening a fresh {@code
     * SkirmishResolution} at {@code event.skirmishIndex()} if none is open yet) — {@code decide}
     * already computed which side(s) still owe a {@code Command.ChooseSkirmishTarget}.
     */
    static GameState applySkirmishTargetChoiceAwaited(GameState state, Event.SkirmishTargetChoiceAwaited event) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.of(
                skirmishResolution(frame, event.skirmishIndex()).withAwaitingTargetChoice(event.awaiting()))));
    }

    /**
     * {@code RuleId.BTL_BG_130}/{@code RuleId.BTL_BG_230} (M8.5, Step 7 sub-step c): moves both
     * sides' own placed cards (standard plus any reinforcement) at the skirmish's own {@code
     * Skirmish.CardPlacement} into their owner's discard pile, clears that placement back to empty
     * ({@code engine.query.BattleQuery.isSkirmishResolved} reads this back afterward), and clears
     * the open {@code Frame.BattleFrame.pending} entirely (not just one facet — every one of {@code
     * PendingBattleDecision.SkirmishResolution}'s facets belongs to this one now-finished skirmish,
     * so a stale facet can never survive into the next skirmish's own resolution) — {@code
     * decide}'s own {@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050}
     * destruction already folded in as separate {@code Event.UnitDestroyed} events before this one.
     */
    static GameState applySkirmishResolved(GameState state, Event.SkirmishResolved event) {
        Frame.BattleFrame frame = (Frame.BattleFrame) state.flow().stack().get(0);
        Skirmish skirmish = frame.skirmishes().get(event.skirmishIndex());
        Set<CardId> triggeredCards = triggeredSplashCardIds(event.triggeredSplash());

        GameState withDiscards = discardSkirmishCards(
                state, frame.attacker(), skirmish.attackerCards(), event.returnedToTechnologyDeck(), triggeredCards);
        withDiscards = discardSkirmishCards(
                withDiscards, frame.defender(), skirmish.defenderCards(), event.returnedToTechnologyDeck(), triggeredCards);

        Skirmish cleared = new Skirmish(
                skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(),
                Skirmish.CardPlacement.empty(), Skirmish.CardPlacement.empty());
        return replaceBattleFrame(withDiscards, current -> current
                .withSkirmishes(current.skirmishes().with(event.skirmishIndex(), cleared))
                .withPending(Optional.empty())
                .withTriggeredSplash(current.triggeredSplash().plusAll(event.triggeredSplash())));
    }

    /** {@code TriggeredSplash.CardTriggered}'s own {@code card} among {@code triggeredSplash}, if any (M9.7). */
    private static Set<CardId> triggeredSplashCardIds(PVector<TriggeredSplash> triggeredSplash) {
        Set<CardId> cards = new HashSet<>();
        for (TriggeredSplash entry : triggeredSplash) {
            if (entry instanceof TriggeredSplash.CardTriggered cardTriggered) {
                cards.add(cardTriggered.card());
            }
        }
        return cards;
    }

    /**
     * Moves {@code placement}'s own standard/reinforcement cards, if any, either into {@code
     * owner}'s discard pile or — for whichever of them {@code returnedToTechnologyDeck} (M9.5,
     * {@code RuleId.KEY_BG_120}) names — into his Technology deck instead. {@code
     * triggeredSplashCards} (M9.7, {@code BTL-BG-230}'s exception) are skipped entirely: their fate
     * is decided later, at Step 8's own {@link #applySplashCasualtyResolved}.
     */
    private static GameState discardSkirmishCards(
            GameState state, PlayerId owner, Skirmish.CardPlacement placement, PSet<CardId> returnedToTechnologyDeck,
            Set<CardId> triggeredSplashCards) {
        Set<CardId> used = new HashSet<>();
        placement.standard().ifPresent(used::add);
        placement.reinforcement().ifPresent(used::add);
        used.removeAll(triggeredSplashCards);
        if (used.isEmpty()) {
            return state;
        }
        Player player = state.players().get(owner);
        PSet<CardId> discarded = HashTreePSet.from(used);
        PSet<CardId> returned = HashTreePSet.empty();
        for (CardId card : used) {
            if (returnedToTechnologyDeck.contains(card)) {
                discarded = discarded.minus(card);
                returned = returned.plus(card);
            }
        }
        Player updated = Applier.withDiscardPileAndTechnologyDeck(
                player, player.discardPile().plusAll(discarded), player.technologyDeck().plusAll(returned));
        return Applier.withPlayers(state, state.players().plus(owner, updated));
    }

    /**
     * Shared fold for every M8.4 card-placement event: applies {@code transform} to {@code side}'s
     * own {@code Skirmish.CardPlacement} in the skirmish at {@code skirmishIndex}, leaving the
     * other side's placement, the front-line pairing, and the supporting units untouched.
     * {@code withSkirmishes} carries {@code frame}'s own {@code pending} over verbatim (M9.3):
     * {@code StandardCardPlaced}/{@code CombatCardPlacedFromDeck} also fire mid-{@code
     * BattleStep.RESOLVE_SKIRMISHES} (a {@code RuleId.KEY_BG_050} Cancel replacement), exactly when
     * {@code pending}'s own {@code awaitingCancelReplacement} is genuinely non-empty — losing it
     * here would erase the very cursor {@code Event.CancelReplacementFulfilled} still needs to
     * narrow.
     */
    private static GameState updateCardPlacement(
            GameState state, BattleSide side, int skirmishIndex, UnaryOperator<Skirmish.CardPlacement> transform) {
        return replaceBattleFrame(state, frame -> {
            Skirmish skirmish = frame.skirmishes().get(skirmishIndex);
            Skirmish.CardPlacement updated = transform.apply(skirmish.cardsOf(side));
            Skirmish updatedSkirmish = side == BattleSide.ATTACKER
                    ? new Skirmish(
                            skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(), updated,
                            skirmish.defenderCards())
                    : new Skirmish(
                            skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(),
                            skirmish.attackerCards(), updated);
            return frame.withSkirmishes(frame.skirmishes().with(skirmishIndex, updatedSkirmish));
        });
    }

    /**
     * {@code RuleId.KEY_BG_050} (M9.3, Step 7 sub-step a): clears {@code event.slot()} of {@code
     * event.side()}'s own card placement in the skirmish at {@code event.skirmishIndex()} — mirrors
     * {@link #applyCombatCardUnplaced}'s own clearing fold — and moves {@code event.card()} directly
     * into {@code event.side()}'s owner's discard pile (KEY-BG-050: a canceled card is discarded
     * immediately, not left for {@link #applySkirmishResolved}'s own end-of-skirmish sweep, since a
     * canceled standard slot must already read empty while its replacement is still pending).
     */
    static GameState applyCombatCardCanceled(GameState state, Event.CombatCardCanceled event) {
        Frame.BattleFrame frame = (Frame.BattleFrame) state.flow().stack().get(0);
        PlayerId owner = event.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        GameState withSlotCleared = updateCardPlacement(state, event.side(), event.skirmishIndex(), placement ->
                switch (event.slot()) {
                    case STANDARD -> new Skirmish.CardPlacement(
                            Optional.empty(), placement.reinforcement(), false, placement.faceUp());
                    case REINFORCEMENT -> new Skirmish.CardPlacement(
                            placement.standard(), Optional.empty(), placement.standardFromDeck(), placement.faceUp());
                });
        Player player = withSlotCleared.players().get(owner);
        Player updated = Applier.withHandAndDiscardPile(player, player.hand(), player.discardPile().plus(event.card()));
        return Applier.withPlayers(withSlotCleared, withSlotCleared.players().plus(owner, updated));
    }

    /**
     * {@code RuleId.KEY_BG_050} (M9.3, Step 7 sub-step a): installs {@code event.awaiting()} as the
     * open {@code Frame.BattleFrame.pending}'s own {@code
     * PendingBattleDecision.SkirmishResolution.awaitingCancelReplacement} (opening a fresh {@code
     * SkirmishResolution} if none is open yet) — {@code decide} already computed which side(s) owe
     * a replacement standard card.
     */
    static GameState applyCancelReplacementAwaited(GameState state, Event.CancelReplacementAwaited event) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.of(
                skirmishResolution(frame, event.skirmishIndex()).withAwaitingCancelReplacement(event.awaiting()))));
    }

    /**
     * {@code RuleId.KEY_BG_050} (M9.3, Step 7 sub-step a): narrows the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCancelReplacement} by {@code event.side()} —
     * {@code decide} already confirmed the match before emitting this alongside {@code
     * Event.StandardCardPlaced}/{@code CombatCardPlacedFromDeck}. Narrowing to empty does not clear
     * {@code pending} itself — the skirmish's own other facets (if any) may still be outstanding;
     * {@link #applySkirmishResolved} is the only place the whole cursor clears.
     */
    static GameState applyCancelReplacementFulfilled(GameState state, Event.CancelReplacementFulfilled event) {
        return replaceBattleFrame(state, frame -> {
            PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().orElseThrow();
            PSet<BattleSide> remaining = pending.awaitingCancelReplacement().minus(event.side());
            return frame.withPending(Optional.of(pending.withAwaitingCancelReplacement(remaining)));
        });
    }

    /**
     * {@code BTL-BG-210} (M9.3, Step 7's end-of-Destroy-Units timing): installs {@code
     * event.abilityOwner()} as the open {@code Frame.BattleFrame.pending}'s own {@code
     * PendingBattleDecision.SkirmishResolution.awaitingEndOfDestroyChoice} (opening a fresh {@code
     * SkirmishResolution} if none is open yet) — {@code decide} already computed whose ability
     * triggered the forced casualty. An unconditional install (mirrors {@link
     * #applySkirmishTargetChoiceAwaited}): a fresh trigger for the opposing side simply overwrites
     * whatever this facet held a moment before, which is always empty by the time a second trigger
     * can fire (M9.3's own sequential attacker-then-defender resolution) — and even if it weren't,
     * {@link #applySkirmishResolved} clears the whole cursor the instant this skirmish finalizes,
     * so a stale value here can never leak into a later skirmish's own resolution.
     */
    static GameState applyEndOfDestroyUnitsCasualtyAwaited(GameState state, Event.EndOfDestroyUnitsCasualtyAwaited event) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.of(skirmishResolution(
                frame, event.skirmishIndex()).withAwaitingEndOfDestroyChoice(Optional.of(event.abilityOwner())))));
    }

    /**
     * {@code RuleId.KEY_BG_020} (M9.4): merges {@code (event.side(), event.unit())} into the open
     * {@code Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} — opening a fresh
     * {@code PendingBattleDecision.SkirmishResolution} if this is the skirmish's first cloak-
     * withdrawal pause, or adding a second entry if the other side already owes one (both sides'
     * own front lines destroying each other, each cloaked). {@code decide} already confirmed {@code
     * event.unit()} is cloaked and undetected with at least one legal destination.
     */
    static GameState applyCloakWithdrawalAwaited(GameState state, Event.CloakWithdrawalAwaited event) {
        return replaceBattleFrame(state, frame -> {
            PendingBattleDecision.SkirmishResolution pending = skirmishResolution(frame, event.skirmishIndex());
            PMap<BattleSide, UnitId> updated = pending.awaitingCloakWithdrawal().plus(event.side(), event.unit());
            return frame.withPending(Optional.of(pending.withAwaitingCloakWithdrawal(updated)));
        });
    }

    /**
     * {@code RuleId.KEY_BG_020} (M9.4): narrows the open {@code Frame.BattleFrame.pending}'s own
     * {@code awaitingCloakWithdrawal} by {@code event.side()} — {@code decide} already resolved his
     * decision (a preceding {@code Event.UnitMoved} if he withdrew, none if he declined) before
     * emitting this. Mirrors {@link #applyCancelReplacementFulfilled} exactly: narrowing to empty
     * does not clear {@code pending} itself.
     */
    static GameState applyCloakWithdrawalResolved(GameState state, Event.CloakWithdrawalResolved event) {
        return replaceBattleFrame(state, frame -> {
            PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().orElseThrow();
            PMap<BattleSide, UnitId> remaining = pending.awaitingCloakWithdrawal().minus(event.side());
            return frame.withPending(Optional.of(pending.withAwaitingCloakWithdrawal(remaining)));
        });
    }

    /**
     * {@code frame.pending()}'s own {@code PendingBattleDecision.SkirmishResolution} if it's
     * already open on {@code skirmishIndex}, otherwise a fresh one beginning there ({@code
     * RuleId.BTL_BG_130}: at most one skirmish is ever mid-resolution, so an existing {@code
     * pending} always matches). The shared get-or-create every facet-setting applier above uses.
     */
    private static PendingBattleDecision.SkirmishResolution skirmishResolution(Frame.BattleFrame frame, int skirmishIndex) {
        return frame.resolvingSkirmish()
                .filter(resolution -> resolution.skirmishIndex() == skirmishIndex)
                .orElseGet(() -> PendingBattleDecision.SkirmishResolution.beginning(skirmishIndex));
    }

    /**
     * {@code RuleId.BTL_BG_030} (M9.5, Step 2, Observers/Scanner Sweep): folds {@code
     * event.payment()} via {@code ResourcePaymentApplier.applyResourcePayment} (a no-op when
     * empty, Scanner Sweep's own free cost) against whichever player {@code event.side()} names,
     * then adds {@code event.side()} to the open {@code Frame.BattleFrame.battleWideDetector}.
     */
    static GameState applyBattleWideDetectorGranted(GameState state, Event.BattleWideDetectorGranted event) {
        Frame.BattleFrame frame = (Frame.BattleFrame) state.flow().stack().get(0);
        PlayerId player = event.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        GameState afterPayment = event.payment().isEmpty()
                ? state
                : ResourcePaymentApplier.applyResourcePayment(state, player, event.payment());
        return replaceBattleFrame(afterPayment, current -> current.withBattleWideDetector(
                current.battleWideDetector().plus(event.side())));
    }

    /**
     * {@code KEY-BG-130} (M9.5, Scanner Sweep): moves {@code event.card()} out of {@code
     * event.player()}'s {@code Player.playAreaTechnologies} and into his Technology deck — the
     * card's own printed cost for triggering {@link #applyBattleWideDetectorGranted}.
     */
    static GameState applyPlayAreaTechnologyReturnedToDeck(GameState state, Event.PlayAreaTechnologyReturnedToDeck event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withPlayAreaTechnologiesAndTechnologyDeck(
                player, player.playAreaTechnologies().minus(event.card()), player.technologyDeck().plus(event.card()));
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * (M11.1, Step 2): moves {@code event.card()} out of {@code GameState.eventCards()}'s {@code
     * EventCardLocation.InPlayArea} and into {@code EventCardLocation.Discarded} — the printed cost
     * of using a battle-modifier Event card's own start-of-battle ability.
     */
    static GameState applyEventCardDiscardedFromPlayArea(GameState state, Event.EventCardDiscardedFromPlayArea event) {
        PMap<EventCardId, EventCard> eventCards =
                state.eventCards().plus(event.card(), new EventCard(event.card(), new EventCardLocation.Discarded()));
        return Applier.withEventCards(state, eventCards);
    }

    /**
     * (M11.1, Step 2, Flawless Defense/Attack Plan): installs {@code event.bonus()} onto the open
     * {@code Frame.BattleFrame.battleWideBonus} for {@code event.side()} — read back for the rest
     * of the battle by {@code BattleDecider}'s own {@code playAreaAbilitiesFor}.
     */
    static GameState applyBattleWideBonusGranted(GameState state, Event.BattleWideBonusGranted event) {
        return replaceBattleFrame(state, frame -> frame.withBattleWideBonus(
                frame.battleWideBonus().plus(event.side(), event.bonus())));
    }

    /**
     * (M11.1, Step 2, Advanced Reconnaissance): installs {@code event.constrainedSide()} onto the
     * open {@code Frame.BattleFrame.mustPlayCardsFirstFaceUp} — read back when Step 6 opens and by
     * every Step 6 card-placement event's own {@code faceUp} field.
     */
    static GameState applyCardPlayConstraintImposed(GameState state, Event.CardPlayConstraintImposed event) {
        return replaceBattleFrame(state, frame -> frame.withMustPlayCardsFirstFaceUp(
                Optional.of(event.constrainedSide())));
    }

    /**
     * {@code RuleId.BTL_BG_030} (M9.5, Consume): decrements {@code event.player()}'s {@code
     * WorkerPool.available} by one — Consume's own "destroy a worker from your Worker Pool" cost.
     */
    static GameState applyWorkerDestroyed(GameState state, Event.WorkerDestroyed event) {
        Player player = state.players().get(event.player());
        WorkerPool pool = player.workerPool();
        WorkerPool updated = new WorkerPool(pool.available() - 1, pool.unavailable(), pool.working());
        Player withPool = Applier.withWorkerPool(player, updated);
        return Applier.withPlayers(state, state.players().plus(event.player(), withPool));
    }

    /**
     * {@code RuleId.KEY_BG_290} (Terran Combat 17/18): moves one worker from {@code
     * event.player()}'s {@code WorkerPool.available} to {@code WorkerPool.unavailable} —
     * {@code decide} already confirmed a worker was available before emitting this event.
     */
    static GameState applyWorkerMovedToUnavailablePool(GameState state, Event.WorkerMovedToUnavailablePool event) {
        Player player = state.players().get(event.player());
        WorkerPool pool = player.workerPool();
        WorkerPool updated = new WorkerPool(pool.available() - 1, pool.unavailable() + 1, pool.working());
        Player withPool = Applier.withWorkerPool(player, updated);
        return Applier.withPlayers(state, state.players().plus(event.player(), withPool));
    }

    /**
     * {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_220} (M9.7): adds {@code event.side()} to the
     * skirmish at {@code event.skirmishIndex()}'s own {@code Skirmish.splashTriggeredBy} — {@code
     * decide} already determined {@code side} destroyed (or attempted to, via cloaking) an opposing
     * unit there.
     */
    static GameState applySplashTriggerCredited(GameState state, Event.SplashTriggerCredited event) {
        return replaceBattleFrame(state, frame -> {
            Skirmish skirmish = frame.skirmishes().get(event.skirmishIndex());
            Skirmish updated = new Skirmish(
                    skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(),
                    skirmish.attackerCards(), skirmish.defenderCards(),
                    skirmish.splashTriggeredBy().plus(event.side()));
            return frame.withSkirmishes(frame.skirmishes().with(event.skirmishIndex(), updated));
        });
    }

    /**
     * {@code BTL-BG-210} (M9.7, Nuke): appends {@code event.count()} copies of {@code
     * TriggeredSplash.ExtraCasualty(event.side())} to the open {@code
     * Frame.BattleFrame.triggeredSplash} — {@code decide} already confirmed {@code event.side()}'s
     * own front line survived this skirmish.
     */
    static GameState applyExtraCasualtiesScheduled(GameState state, Event.ExtraCasualtiesScheduled event) {
        return replaceBattleFrame(state, frame -> {
            PVector<TriggeredSplash> updated = frame.triggeredSplash();
            for (int i = 0; i < event.count(); i++) {
                updated = updated.plus(new TriggeredSplash.ExtraCasualty(event.side()));
            }
            return frame.withTriggeredSplash(updated);
        });
    }

    /**
     * {@code RuleId.KEY_BG_190}/{@code RuleId.KEY_BG_210}/{@code RuleId.BTL_BG_240} (M9.7, Step 8):
     * removes {@code event.resolved()} from the open {@code Frame.BattleFrame.triggeredSplash} (the
     * one occurrence {@code decide} determined comes next — {@code PVector.minus(Object)} removes a
     * single matching element, correct even when several structurally-identical {@code
     * TriggeredSplash.ExtraCasualty} entries are queued), and — for a {@code TriggeredSplash.
     * CardTriggered} entry only — moves its own card into its owner's discard pile or Technology
     * deck per {@code decide}'s own {@code event.returnedToTechnologyDeck()} classification ({@code
     * KEY-BG-210}). Any destruction {@code decide} found is already a separate, preceding {@link
     * Event.UnitDestroyed} this class installs generically.
     */
    static GameState applySplashCasualtyResolved(GameState state, Event.SplashCasualtyResolved event) {
        Frame.BattleFrame frame = (Frame.BattleFrame) state.flow().stack().get(0);
        GameState withCard = state;
        if (event.resolved() instanceof TriggeredSplash.CardTriggered cardTriggered) {
            PlayerId owner = cardTriggered.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
            Player player = state.players().get(owner);
            Player updated = event.returnedToTechnologyDeck()
                    ? Applier.withDiscardPileAndTechnologyDeck(
                            player, player.discardPile(), player.technologyDeck().plus(cardTriggered.card()))
                    : Applier.withHandAndDiscardPile(
                            player, player.hand(), player.discardPile().plus(cardTriggered.card()));
            withCard = Applier.withPlayers(state, state.players().plus(owner, updated));
        }
        return replaceBattleFrame(withCard, current ->
                current.withTriggeredSplash(current.triggeredSplash().minus(event.resolved())));
    }

    /** Removes {@code card} from {@code owner}'s hand — the shared tail every hand-placed M8.4 card event needs. */
    private static GameState withCardRemovedFromHand(GameState state, PlayerId owner, CardId card) {
        Player player = state.players().get(owner);
        Player updated = Applier.withHand(player, player.hand().minus(card));
        return Applier.withPlayers(state, state.players().plus(owner, updated));
    }

    /**
     * (M11.2, Adaptive Strategy) Installs {@code event}'s two candidates onto {@code
     * Frame.BattleFrame.pendingAdaptiveDraw} and folds the post-draw pile state, the same shape
     * {@link #applyCombatCardPlacedFromDeck} already uses — neither candidate is placed in any
     * skirmish yet.
     */
    static GameState applyAdaptiveStrategyCardsDrawn(GameState state, Event.AdaptiveStrategyCardsDrawn event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withHandDiscardAndCombatCardDrawPile(
                player, player.hand(), event.combatCardDrawPile(), event.discardPile());
        GameState withPlayer = Applier.withPlayers(state, state.players().plus(event.player(), updated));
        return replaceBattleFrame(withPlayer, frame -> frame.withPendingAdaptiveDraw(Optional.of(
                new AdaptiveStrategyDraw(event.side(), event.skirmishIndex(), event.candidateA(), event.candidateB()))));
    }

    /**
     * (M11.2, Adaptive Strategy) Installs {@code event.chosen()} as {@code event.side()}'s own
     * standard card in the skirmish at {@code event.skirmishIndex()} (mirrors {@link
     * #applyCombatCardPlacedFromDeck}'s own {@code Skirmish.CardPlacement} fold), moves {@code
     * event.discarded()} to {@code event.player()}'s discard pile, and clears {@code
     * Frame.BattleFrame.pendingAdaptiveDraw}.
     */
    static GameState applyAdaptiveStrategyCardChosen(GameState state, Event.AdaptiveStrategyCardChosen event) {
        GameState withSkirmish = updateCardPlacement(
                state, event.side(), event.skirmishIndex(),
                placement -> new Skirmish.CardPlacement(
                        Optional.of(event.chosen()), placement.reinforcement(), true, event.faceUp()));
        Player player = withSkirmish.players().get(event.player());
        Player updated = Applier.withHandAndDiscardPile(player, player.hand(), player.discardPile().plus(event.discarded()));
        GameState withPlayer = Applier.withPlayers(withSkirmish, withSkirmish.players().plus(event.player(), updated));
        return replaceBattleFrame(withPlayer, frame -> frame.withPendingAdaptiveDraw(Optional.empty()));
    }

    /**
     * Shared fold for every M8.3/M8.4 event that edits the top-of-stack {@code Frame.BattleFrame}
     * in place, leaving the rest of the flow stack untouched — the same shape {@link
     * #applyBattleStepAdvanced} uses inline for its own single field.
     */
    private static GameState replaceBattleFrame(GameState state, UnaryOperator<Frame.BattleFrame> transform) {
        PVector<Frame> stack = state.flow().stack();
        Frame.BattleFrame frame = (Frame.BattleFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, transform.apply(frame));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }
}
