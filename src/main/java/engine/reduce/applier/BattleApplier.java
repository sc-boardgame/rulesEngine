package engine.reduce.applier;

import engine.catalog.Ability;
import engine.event.Event;
import engine.state.AdaptiveStrategyDraw;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Installation;
import engine.state.PendingBattleDecision;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Skirmish;
import engine.state.TriggeredSplash;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import engine.state.WorkerPool;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * {@code BTL-BG-010}'s nine-step battle sequence's state transitions.
 * Installs events onto state; rule evaluation happens in {@code engine.reduce.decider.BattleDecider}.
 */
final class BattleApplier {

    private BattleApplier() {
    }

    /**
     * {@code RuleId.MOB_BG_010}/{@code MOB_BG_060}/{@code BTL_BG_020}: pushes a new {@code BattleFrame}
     * above the current frame stack.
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
     * Installs {@code event.step()} as the top-of-stack {@code Frame.BattleFrame.step}.
     * All other frame fields carry over unchanged.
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
     * {@code RuleId.BTL_BG_260}…{@code 290}: a no-op fold.
     * The outcome is computed by {@code decide} and carried on the event for client use.
     */
    static GameState applyBattleOutcomeDetermined(GameState state, Event.BattleOutcomeDetermined event) {
        return state;
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290}: installs a retreat decision onto the frame.
     */
    static GameState applyRetreatPending(GameState state, Event.RetreatPending event) {
        return replaceBattleFrame(state, frame -> frame.withPending(
                Optional.of(new PendingBattleDecision.Retreat(event.side(), event.requiredCount()))));
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310}: installs the choice of which excess units
     * are destroyed onto the frame.
     */
    static GameState applyExcessUnitLossPending(GameState state, Event.ExcessUnitLossPending event) {
        return replaceBattleFrame(state, frame -> frame.withPending(
                Optional.of(new PendingBattleDecision.ExcessUnitLoss(event.side(), event.requiredCount()))));
    }

    /**
     * {@code RuleId.BTL_BG_320}: pops the top-of-stack {@code Frame.BattleFrame}.
     * The battle ends and the order token leaves the contested area.
     */
    static GameState applyBattleConcluded(GameState state, Event.BattleConcluded event) {
        PVector<Frame> stack = state.flow().stack();
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.minus(0)));
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15): installs an installation-swap offer decision onto the
     * frame — mirrors {@link #applyRetreatPending}.
     */
    static GameState applyInstallationSwapOfferAwaited(GameState state, Event.InstallationSwapOfferAwaited event) {
        return replaceBattleFrame(state, frame -> frame.withPending(
                Optional.of(new PendingBattleDecision.InstallationSwapOffer(event.holder()))));
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15): clears the frame's own installation-swap offer decision
     * back to empty — this event's own Javadoc explains why the fold must do this itself. It clears
     * the whole of {@code pending} rather than one facet of it, unlike {@link
     * #applyRechargeChoiceResolved}'s own narrower sibling, since no skirmish is open here to keep.
     */
    static GameState applyInstallationSwapOfferResolved(GameState state, Event.InstallationSwapOfferResolved event) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.empty()));
    }

    /**
     * {@code RuleId.INST_BW_050}/{@code RuleId.UNIT_BG_050} (BW9.15): installs {@code
     * event.installation()} into {@code state.installations()} — the swap's own destroyed-base half
     * folds separately via {@code Event.BaseDestroyed}'s own ordinary path, since both events are
     * emitted together by {@code Command.UseInfestCommandCenterSwap}.
     */
    static GameState applyInstallationSwapUsed(GameState state, Event.InstallationSwapUsed event) {
        Installation installation = new Installation(event.installation(), event.planet(), event.areaIndex());
        return Applier.withInstallations(state, state.installations().plus(event.installation(), installation));
    }

    /**
     * {@code RuleId.CBT_BG_040}: appends a new skirmish to the frame's skirmish list.
     */
    static GameState applySkirmishPaired(GameState state, Event.SkirmishPaired event) {
        return replaceBattleFrame(state, frame -> frame.withSkirmishes(
                frame.skirmishes().plus(new Skirmish(event.attackerUnit(), event.defenderUnit()))));
    }

    /**
     * {@code RuleId.CBT_BG_040}: removes a skirmish from the frame's skirmish list.
     */
    static GameState applySkirmishUnpaired(GameState state, Event.SkirmishUnpaired event) {
        return replaceBattleFrame(state, frame -> frame.withSkirmishes(frame.skirmishes().minus(event.skirmishIndex())));
    }

    /**
     * {@code RuleId.BTL_BG_060}: installs the awaiting side onto the frame.
     */
    static GameState applyBattleSideAwaited(GameState state, Event.BattleSideAwaited event) {
        return replaceBattleFrame(state, frame -> frame.withAwaiting(Optional.of(event.side())));
    }

    /**
     * {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_090}: adds a supporting unit to a skirmish.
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
     * {@code RuleId.CBT_BG_090}: removes a supporting unit from a skirmish.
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
     * {@code RuleId.MOD_BW_120}/{@code RuleId.BTL_BW_065}: swaps {@code event.unitA()}/{@code
     * unitB()} into each other's old skirmish/role and marks the battle's own one Defensive-module
     * switch spent. Front-line installs onto {@code Skirmish.defenderUnit} — the module is
     * defender-only ({@code decide} already refuses an attacker's own attempt), so a front-line
     * position named here can never be the attacker's {@code attackerUnit} slot.
     */
    static GameState applyDefensiveModuleUnitsSwapped(GameState state, Event.DefensiveModuleUnitsSwapped event) {
        return replaceBattleFrame(state, frame -> {
            Skirmish skirmishA = frame.skirmishes().get(event.skirmishIndexA());
            Skirmish skirmishB = frame.skirmishes().get(event.skirmishIndexB());
            if (event.skirmishIndexA() == event.skirmishIndexB()) {
                UnitId incoming = event.frontLineA() ? event.unitB() : event.unitA();
                UnitId outgoing = event.frontLineA() ? event.unitA() : event.unitB();
                return frame.withSkirmishes(frame.skirmishes().with(event.skirmishIndexA(), new Skirmish(
                                skirmishA.attackerUnit(), incoming,
                                skirmishA.supportingUnits().minus(incoming).plus(outgoing))))
                        .withDefensiveModuleUsed(true);
            }
            Skirmish updatedA = event.frontLineA()
                    ? new Skirmish(skirmishA.attackerUnit(), event.unitB(), skirmishA.supportingUnits())
                    : new Skirmish(skirmishA.attackerUnit(), skirmishA.defenderUnit(),
                            skirmishA.supportingUnits().minus(event.unitA()).plus(event.unitB()));
            Skirmish updatedB = event.frontLineB()
                    ? new Skirmish(skirmishB.attackerUnit(), event.unitA(), skirmishB.supportingUnits())
                    : new Skirmish(skirmishB.attackerUnit(), skirmishB.defenderUnit(),
                            skirmishB.supportingUnits().minus(event.unitB()).plus(event.unitA()));
            PVector<Skirmish> updated = frame.skirmishes()
                    .with(event.skirmishIndexA(), updatedA)
                    .with(event.skirmishIndexB(), updatedB);
            return frame.withSkirmishes(updated).withDefensiveModuleUsed(true);
        });
    }

    /**
     * {@code RuleId.CBT_BG_120}: places a standard card in a skirmish and removes it from hand.
     */
    static GameState applyStandardCardPlaced(GameState state, Event.StandardCardPlaced event) {
        GameState withSkirmish = updateCardPlacement(
                state, event.side(), event.skirmishIndex(),
                placement -> new Skirmish.CardPlacement(
                        Optional.of(event.card()), placement.reinforcement(), false, event.faceUp()));
        return withCardRemovedFromHand(withSkirmish, event.player(), event.card());
    }

    /**
     * {@code RuleId.CBT_BG_130}: places a reinforcement card in a skirmish and removes it from hand.
     */
    static GameState applyReinforcementCardPlaced(GameState state, Event.ReinforcementCardPlaced event) {
        GameState withSkirmish = updateCardPlacement(
                state, event.side(), event.skirmishIndex(),
                placement -> new Skirmish.CardPlacement(
                        placement.standard(), Optional.of(event.card()), placement.standardFromDeck(), event.faceUp()));
        return withCardRemovedFromHand(withSkirmish, event.player(), event.card());
    }

    /**
     * {@code RuleId.BTL_BG_070}: unplaces a card from a skirmish and returns it to hand.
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
     * {@code RuleId.BTL_BG_080}: takes a deck-played standard card out of a skirmish and puts it
     * back on top of {@code event.player()}'s draw pile.
     */
    static GameState applyCombatCardReturnedToDeck(GameState state, Event.CombatCardReturnedToDeck event) {
        GameState withSkirmish = updateCardPlacement(
                state, event.side(), event.skirmishIndex(),
                placement -> new Skirmish.CardPlacement(
                        Optional.empty(), placement.reinforcement(), false, placement.faceUp()));
        Player player = withSkirmish.players().get(event.player());
        Player updated = Applier.withHandDiscardAndCombatCardDrawPile(
                player, player.hand(), player.combatCardDrawPile().plus(0, event.card()), player.discardPile());
        return Applier.withPlayers(withSkirmish, withSkirmish.players().plus(event.player(), updated));
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120}: places a card drawn from the deck
     * as a standard card in a skirmish, and installs the updated draw pile and discard pile.
     */
    static GameState applyCombatCardPlacedFromDeck(GameState state, Event.CombatCardPlacedFromDeck event) {
        GameState withSkirmish = updateCardPlacement(
                state, event.side(), event.skirmishIndex(),
                placement -> new Skirmish.CardPlacement(
                        Optional.of(event.standardCard()), placement.reinforcement(), true, event.faceUp()));
        Player player = withSkirmish.players().get(event.player());
        Player updated = Applier.withHandDiscardAndCombatCardDrawPile(
                player, event.fromHand() ? player.hand().minus(event.standardCard()) : player.hand(),
                event.combatCardDrawPile(), event.discardPile());
        return Applier.withPlayers(withSkirmish, withSkirmish.players().plus(event.player(), updated));
    }

    /**
     * {@code RuleId.BTL_BG_150}/{@code RuleId.BTL_BG_160}…{@code 180} (D5): marks the skirmish's
     * {@code cardsRevealed} flag, so a bootstrap/reconnect view of a skirmish parked on a
     * post-reveal barrier (a cloak withdrawal, an ability pause) still shows its now-public cards
     * rather than inferring publicity from which barrier happens to be open. Card identities
     * themselves are already known from Step 6; only visibility state changes. Also installs both
     * sides' revealed final values ({@code Skirmish.revealedFinalHealth}/{@code
     * revealedFinalAttack}) verbatim from the event.
     */
    static GameState applySkirmishCardsRevealed(GameState state, Event.SkirmishCardsRevealed event) {
        GameState revealed = markCardsRevealed(state, event.skirmishIndex());
        PMap<BattleSide, Integer> finalHealth = HashTreePMap.<BattleSide, Integer>empty()
                .plus(BattleSide.ATTACKER, event.attacker().finalHealth())
                .plus(BattleSide.DEFENDER, event.defender().finalHealth());
        PMap<BattleSide, Integer> finalAttack = HashTreePMap.<BattleSide, Integer>empty()
                .plus(BattleSide.ATTACKER, event.attacker().finalAttack())
                .plus(BattleSide.DEFENDER, event.defender().finalAttack());
        PSet<BattleSide> eligibleReinforcements = HashTreePSet.empty();
        if (event.attacker().reinforcementEligible()) {
            eligibleReinforcements = eligibleReinforcements.plus(BattleSide.ATTACKER);
        }
        if (event.defender().reinforcementEligible()) {
            eligibleReinforcements = eligibleReinforcements.plus(BattleSide.DEFENDER);
        }
        PSet<BattleSide> eligible = eligibleReinforcements;
        return replaceBattleFrame(revealed, frame -> {
            Skirmish skirmish = frame.skirmishes().get(event.skirmishIndex());
            return frame.withSkirmishes(frame.skirmishes().with(
                    event.skirmishIndex(), skirmish.withRevealedValues(finalHealth, finalAttack, eligible)));
        });
    }

    /**
     * {@code RuleId.BTL_BG_150} (D4/F4, BW9.9; D5): the same {@code cardsRevealed} fold {@link
     * #applySkirmishCardsRevealed} carries — card identities are already known from Step 6; only
     * visibility state changes.
     */
    static GameState applyCombatCardsFlipped(GameState state, Event.CombatCardsFlipped event) {
        return markCardsRevealed(state, event.skirmishIndex());
    }

    /** Sets {@code cardsRevealed} on the skirmish at {@code skirmishIndex}, leaving every other field untouched. */
    private static GameState markCardsRevealed(GameState state, int skirmishIndex) {
        return replaceBattleFrame(state, frame -> {
            Skirmish skirmish = frame.skirmishes().get(skirmishIndex);
            return frame.withSkirmishes(frame.skirmishes().with(skirmishIndex, skirmish.withCardsRevealed(true)));
        });
    }

    /**
     * {@code RuleId.GVF_BG_040}: installs the awaiting target-choice set on the frame.
     */
    static GameState applySkirmishTargetChoiceAwaited(GameState state, Event.SkirmishTargetChoiceAwaited event) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.of(
                skirmishResolution(frame, event.skirmishIndex()).withAwaitingTargetChoice(event.awaiting()))));
    }

    /**
     * {@code RuleId.BTL_BG_130}/{@code RuleId.BTL_BG_230}: moves placed cards to discard piles,
     * clears the card placements, and clears all pending decisions for this skirmish.
     */
    static GameState applySkirmishResolved(GameState state, Event.SkirmishResolved event) {
        Frame.BattleFrame frame = (Frame.BattleFrame) state.flow().stack().get(0);
        Skirmish skirmish = frame.skirmishes().get(event.skirmishIndex());
        Set<CardId> triggeredCards = triggeredSplashCardIds(event.triggeredSplash());

        GameState withDiscards = discardSkirmishCards(
                state, frame.attacker(), skirmish, BattleSide.ATTACKER, event.returnedToTechnologyDeck(), triggeredCards);
        withDiscards = discardSkirmishCards(
                withDiscards, frame.defender(), skirmish, BattleSide.DEFENDER, event.returnedToTechnologyDeck(), triggeredCards);

        Skirmish cleared = new Skirmish(
                skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(),
                Skirmish.CardPlacement.empty(), Skirmish.CardPlacement.empty());
        return replaceBattleFrame(withDiscards, current -> current
                .withSkirmishes(current.skirmishes().with(event.skirmishIndex(), cleared))
                .withPending(Optional.empty())
                .withTriggeredSplash(current.triggeredSplash().plusAll(event.triggeredSplash())));
    }

    /** Extracts {@code card} IDs from {@code TriggeredSplash.CardTriggered} entries. */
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
     * Moves placed cards to discard pile or Technology deck per {@code RuleId.KEY_BG_120}.
     * Triggered splash cards are skipped; their fate is resolved later. A card that recharged
     * ({@code RuleId.KEY_BW_270}, BW8.5) is skipped too — it already left this {@code
     * Skirmish.CardPlacement} via {@code Event.CardRecharged}'s own earlier fold, so it is never in
     * {@code placement} by the time this event fires at all.
     */
    private static GameState discardSkirmishCards(
            GameState state, PlayerId controller, Skirmish skirmish, BattleSide side,
            PSet<CardId> returnedToTechnologyDeck, Set<CardId> triggeredSplashCards) {
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        GameState result = state;
        for (CombatCardSlot slot : CombatCardSlot.values()) {
            Optional<CardId> used = slot == CombatCardSlot.STANDARD ? placement.standard() : placement.reinforcement();
            if (used.isPresent() && !triggeredSplashCards.contains(used.get())) {
                result = withUsedCardPutAway(result, skirmish.cardOwner(side, slot, controller), used.get(),
                        returnedToTechnologyDeck.contains(used.get()));
            }
        }
        return result;
    }

    /** Puts a used card on {@code owner}'s discard pile, or back into his Technology deck. */
    private static GameState withUsedCardPutAway(
            GameState state, PlayerId owner, CardId card, boolean returnedToTechnologyDeck) {
        Player player = state.players().get(owner);
        Player updated = returnedToTechnologyDeck
                ? Applier.withDiscardPileAndTechnologyDeck(
                        player, player.discardPile(), player.technologyDeck().plus(card))
                : Applier.withHandAndDiscardPile(player, player.hand(), player.discardPile().plus(card));
        return Applier.withPlayers(state, state.players().plus(owner, updated));
    }

    /**
     * {@code RuleId.KEY_BW_270} (BW8.5): installs the side awaiting a Recharge choice.
     */
    static GameState applyRechargeChoiceAwaited(GameState state, Event.RechargeChoiceAwaited event) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.of(skirmishResolution(
                frame, event.skirmishIndex()).withAwaitingRechargeChoice(Optional.of(event.side())))));
    }

    /**
     * {@code RuleId.KEY_BW_270} (BW8.5): discharges the Recharge choice — {@code
     * Event.CardRecharged} (fired alongside this one when accepted) carries the actual effect, so
     * clearing {@code awaitingRechargeChoice} is all this fold does.
     *
     * <p>It used to do nothing at all, on the reasoning that a fresh {@code
     * Event.RechargeChoiceAwaited} for the other side or an {@code Event.SkirmishResolved} always
     * follows in the same {@code decide} call and overwrites the facet anyway. That holds for the
     * state the reducer hands back, but not for the state <em>between</em> the two folds: {@code
     * engine.LegalCommandGenerator} gates purely on facet presence, so an already-answered Recharge
     * stayed on offer in any window where only this event had been applied. Clearing here makes the
     * facet mean what its name says at every point in the fold, not just at the end of a call.
     */
    static GameState applyRechargeChoiceResolved(GameState state, Event.RechargeChoiceResolved event) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.of(
                skirmishResolution(frame, event.skirmishIndex()).withAwaitingRechargeChoice(Optional.empty()))));
    }

    /**
     * {@code RuleId.KEY_BW_270} (BW8.5): {@code event.card()} leaves the skirmish's own {@code
     * Skirmish.CardPlacement} for {@code event.side()} entirely — mirrors {@code
     * applyCombatCardCanceled}'s own early-removal precedent — so {@code Event.SkirmishResolved}'s
     * later discard fold never sees it. Moves the card to its owner's hand and marks {@code
     * event.grantingTechnology()}'s own depletion token on {@code Frame.ExecutionFrame
     * .rechargeDepletedThisPhase} for the rest of this Action Phase.
     */
    static GameState applyCardRecharged(GameState state, Event.CardRecharged event) {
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
        Player updated = Applier.withHand(player, player.hand().plus(event.card()));
        GameState withHand = Applier.withPlayers(withSlotCleared, withSlotCleared.players().plus(owner, updated));
        return withRechargeDepleted(withHand, Set.of(event.grantingTechnology()));
    }

    /**
     * {@code RuleId.KEY_BW_270}: folds {@code depletedGrants} onto whichever {@code Frame
     * .ExecutionFrame} is currently on the stack, found by scanning rather than assuming a fixed
     * depth — a battle sits above at least a {@code Frame.BattleFrame} and, when triggered from a
     * Mobilize order's own Move Units step, a {@code MobilizeFrame} too, the same variable-depth
     * fact {@code engine.query.SpecialOrderQuery}'s own stack scan already documents.
     */
    private static GameState withRechargeDepleted(GameState state, Set<CardId> depletedGrants) {
        PVector<Frame> stack = state.flow().stack();
        for (int i = 0; i < stack.size(); i++) {
            if (stack.get(i) instanceof Frame.ExecutionFrame executionFrame) {
                Frame.ExecutionFrame updated = executionFrame.withRechargeDepletedThisPhase(
                        executionFrame.rechargeDepletedThisPhase().plusAll(depletedGrants));
                PVector<Frame> newStack = stack.with(i, updated);
                Flow flow = state.flow();
                return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
            }
        }
        throw new IllegalStateException("No Frame.ExecutionFrame on the stack");
    }

    /**
     * Shared fold for card-placement events: applies a transform to one side's card placement
     * in a skirmish, leaving the other side's placement and units untouched.
     * Preserves {@code frame.pending} for Cancel replacements.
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
     * {@code RuleId.KEY_BG_050}: clears a card slot and immediately discards the canceled card.
     */
    static GameState applyCombatCardCanceled(GameState state, Event.CombatCardCanceled event) {
        Frame.BattleFrame frame = (Frame.BattleFrame) state.flow().stack().get(0);
        PlayerId owner = frame.skirmishes().get(event.skirmishIndex()).cardOwner(event.side(), event.slot(),
                event.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender());
        GameState withSlotCleared = updateCardPlacement(state, event.side(), event.skirmishIndex(), placement ->
                switch (event.slot()) {
                    case STANDARD -> new Skirmish.CardPlacement(
                            Optional.empty(), placement.reinforcement(), false, placement.faceUp());
                    case REINFORCEMENT -> new Skirmish.CardPlacement(
                            placement.standard(), Optional.empty(), placement.standardFromDeck(), placement.faceUp());
                });
        return withUsedCardPutAway(withSlotCleared, owner, event.card(), false);
    }

    /**
     * {@code RuleId.KEY_BG_050}: installs the awaiting cancel-replacement set on the frame.
     */
    static GameState applyCancelReplacementAwaited(GameState state, Event.CancelReplacementAwaited event) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.of(
                skirmishResolution(frame, event.skirmishIndex()).withAwaitingCancelReplacement(event.awaiting()))));
    }

    /**
     * {@code RuleId.KEY_BG_050}: narrows the awaiting cancel-replacement set by one side.
     * Does not clear pending if other facets remain outstanding.
     */
    static GameState applyCancelReplacementFulfilled(GameState state, Event.CancelReplacementFulfilled event) {
        return replaceBattleFrame(state, frame -> {
            PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().orElseThrow();
            PSet<BattleSide> remaining = pending.awaitingCancelReplacement().minus(event.side());
            return frame.withPending(Optional.of(pending.withAwaitingCancelReplacement(remaining)));
        });
    }

    /**
     * {@code RuleId.BTL_BG_210}: installs the ability owner awaiting an end-of-destroy casualty choice.
     */
    static GameState applyEndOfDestroyUnitsCasualtyAwaited(GameState state, Event.EndOfDestroyUnitsCasualtyAwaited event) {
        return applyAbilityPause(
                state, event.skirmishIndex(), PendingBattleDecision.AbilityPause.Kind.SPAWN_BROODLING,
                event.abilityOwner(), event.abilityIndex());
    }

    /**
     * {@code RuleId.KEY_BW_240}: appends a triggered Collateral Damage grant to the battle's queue,
     * to be settled once every skirmish has resolved.
     */
    static GameState applyCollateralDamageTriggered(GameState state, Event.CollateralDamageTriggered event) {
        return replaceBattleFrame(state, frame ->
                frame.withTriggeredCollateralDamage(frame.triggeredCollateralDamage().plus(event.triggered())));
    }

    /**
     * {@code RuleId.KEY_BW_240}: removes a settled Collateral Damage entry from the battle's queue.
     * Whatever it destroyed already folded from the events {@code decide} emitted before it.
     */
    static GameState applyCollateralDamageResolved(GameState state, Event.CollateralDamageResolved event) {
        return replaceBattleFrame(state, frame ->
                frame.withTriggeredCollateralDamage(frame.triggeredCollateralDamage().minus(event.resolved())));
    }

    /**
     * F13 (BW8.6): installs the ability owner awaiting an end-of-Destroy-Units forced-destroy choice.
     */
    static GameState applyForcedDestroyChoiceAwaited(GameState state, Event.ForcedDestroyChoiceAwaited event) {
        return applyAbilityPause(
                state, event.skirmishIndex(), PendingBattleDecision.AbilityPause.Kind.FORCED_DESTROY,
                event.abilityOwner(), event.abilityIndex());
    }

    /**
     * D4 (Step 7 refactor, Part 2): installs the pre-value forced-destroy pause — the same shape as
     * {@link #applyForcedDestroyChoiceAwaited}, differing only in the {@code Kind} it records, which
     * is what tells {@code engine.reduce.decider.SkirmishResolutionDecider} which stage to resume at.
     */
    static GameState applyPreValueForcedDestroyChoiceAwaited(
            GameState state, Event.PreValueForcedDestroyChoiceAwaited event) {
        return applyAbilityPause(
                state, event.skirmishIndex(), PendingBattleDecision.AbilityPause.Kind.PRE_VALUE_FORCED_DESTROY,
                event.abilityOwner(), event.abilityIndex());
    }

    /**
     * Shared fold for the four {@code *Awaited} events that park a skirmish on an ability: each
     * names its own {@code Kind} as a literal and passes its event's own components through. No rule
     * is evaluated here — {@code decide} already chose the {@code Kind} by choosing which event to
     * emit, exactly as the three per-keyword {@code withAwaiting*} calls this replaced did.
     *
     * <p>Installing the pause replaces whatever the previous one was ({@code
     * PendingBattleDecision.SkirmishResolution} holds a single slot), so a discharged ability's own
     * pause can never linger behind the next one's — the staleness the three separate
     * {@code Optional<BattleSide>} facets allowed.
     */
    private static GameState applyAbilityPause(
            GameState state, int skirmishIndex, PendingBattleDecision.AbilityPause.Kind kind, BattleSide side,
            int abilityIndex) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.of(
                skirmishResolution(frame, skirmishIndex).withAwaitingAbilityChoice(
                        Optional.of(new PendingBattleDecision.AbilityPause(kind, side, abilityIndex))))));
    }

    /**
     * D4 (BW9.9): installs the Step-2 forced-destroy pause — {@code frame.pending} has no open
     * skirmish to fold into here (unlike {@link #applyForcedDestroyChoiceAwaited}), so this
     * installs a fresh {@link PendingBattleDecision.StartOfBattleForcedDestroy} directly.
     */
    static GameState applyStartOfBattleForcedDestroyChoiceAwaited(
            GameState state, Event.StartOfBattleForcedDestroyChoiceAwaited event) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.of(
                new PendingBattleDecision.StartOfBattleForcedDestroy(event.abilityOwner(), event.heroSource()))));
    }

    /**
     * D4 (BW9.9): closes the Step-2 forced-destroy pause. {@code Event.UnitDestroyed} (fired
     * alongside this one) carries the actual casualty; this clears the whole of {@code pending}
     * rather than one facet of it, unlike {@link #applyRechargeChoiceResolved}'s own narrower
     * sibling — Step 2 has no open skirmish resolution to preserve, and no later terminal event
     * (mirroring {@code Event.SkirmishResolved}'s own blanket clear) that would otherwise do it
     * before {@code BattleSideAwaited}/{@code BattleStepAdvanced} carries Step 2's turn cycle onward.
     */
    static GameState applyStartOfBattleForcedDestroyResolved(
            GameState state, Event.StartOfBattleForcedDestroyResolved event) {
        return replaceBattleFrame(state, frame -> frame.withPending(Optional.empty()));
    }

    /**
     * {@code RuleId.KEY_BG_020}: adds a cloaked unit awaiting withdrawal to the frame.
     */
    static GameState applyCloakWithdrawalAwaited(GameState state, Event.CloakWithdrawalAwaited event) {
        return replaceBattleFrame(state, frame -> {
            PendingBattleDecision.SkirmishResolution pending = skirmishResolution(frame, event.skirmishIndex());
            PMap<BattleSide, UnitId> updated = pending.awaitingCloakWithdrawal().plus(event.side(), event.unit());
            // An ability that destroyed the unit is settled: only the withdrawal is still owed.
            PendingBattleDecision.SkirmishResolution open = event.ability().isPresent()
                    ? pending.withAwaitingAbilityChoice(Optional.empty()) : pending;
            return frame.withPending(Optional.of(open.withAwaitingCloakWithdrawal(updated, event.ability())));
        });
    }

    /**
     * {@code RuleId.KEY_BG_020}: narrows the awaiting cloaked-withdrawal set by one side.
     * Does not clear pending if other facets remain outstanding.
     */
    static GameState applyCloakWithdrawalResolved(GameState state, Event.CloakWithdrawalResolved event) {
        return replaceBattleFrame(state, frame -> {
            PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().orElseThrow();
            PMap<BattleSide, UnitId> remaining = pending.awaitingCloakWithdrawal().minus(event.side());
            return frame.withPending(Optional.of(pending.withAwaitingCloakWithdrawal(remaining)));
        });
    }

    /**
     * Returns the open {@code SkirmishResolution} for this skirmish, creating one if necessary.
     * Per {@code RuleId.BTL_BG_130}, at most one skirmish is mid-resolution at any time.
     */
    private static PendingBattleDecision.SkirmishResolution skirmishResolution(Frame.BattleFrame frame, int skirmishIndex) {
        return frame.resolvingSkirmish()
                .filter(resolution -> resolution.skirmishIndex() == skirmishIndex)
                .orElseGet(() -> PendingBattleDecision.SkirmishResolution.beginning(skirmishIndex));
    }

    /**
     * {@code RuleId.BTL_BG_030}: applies any required payment and adds the side to the frame's detector set.
     */
    static GameState applyBattleWideDetectorGranted(GameState state, Event.BattleWideDetectorGranted event) {
        Frame.BattleFrame frame = (Frame.BattleFrame) state.flow().stack().get(0);
        PlayerId player = event.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        GameState afterPayment = event.payment().isEmpty() && event.tokensSpent().isEmpty()
                ? state
                : ResourcePaymentApplier.applyResourcePayment(state, player, event.payment(), event.tokensSpent());
        return replaceBattleFrame(afterPayment, current -> current.withBattleWideDetector(
                current.battleWideDetector().plus(event.side())));
    }

    /**
     * {@code RuleId.KEY_BG_130}: moves a play-area technology back to the Technology deck.
     */
    static GameState applyPlayAreaTechnologyReturnedToDeck(GameState state, Event.PlayAreaTechnologyReturnedToDeck event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withPlayAreaTechnologiesAndTechnologyDeck(
                player, player.playAreaTechnologies().minus(event.card()), player.technologyDeck().plus(event.card()));
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * Moves an event card from play area to discarded. Called when a battle-modifier Event card's ability is used.
     */
    static GameState applyEventCardDiscardedFromPlayArea(GameState state, Event.EventCardDiscardedFromPlayArea event) {
        PMap<EventCardId, EventCard> eventCards =
                state.eventCards().plus(event.card(), new EventCard(event.card(), new EventCardLocation.Discarded()));
        return Applier.withEventCards(state, eventCards);
    }

    /**
     * Installs a battle-wide bonus onto the frame for a side — {@code Frame.BattleFrame
     * .battleWideBonus}'s own one fold, for {@link #applyBattleWideBonusGranted} (Flawless
     * Defense/Attack Plan, {@code BTL-BG-030}'s shared Step-2 slot).
     */
    private static GameState installBattleWideBonus(GameState state, BattleSide side, Ability.GrantsBattleWideBonus bonus) {
        return replaceBattleFrame(state, frame -> frame.withBattleWideBonus(frame.battleWideBonus().plus(side, bonus)));
    }

    /**
     * Installs a battle-wide bonus onto the frame for a side.
     */
    static GameState applyBattleWideBonusGranted(GameState state, Event.BattleWideBonusGranted event) {
        return installBattleWideBonus(state, event.side(), event.bonus());
    }

    /**
     * {@code BTL-BW-035}/{@code DEF-BW-060} (gap-fix): marks {@code side} as having banked its one
     * guard-token health grant — a set membership onto {@code Frame.BattleFrame.guardTokenHealthBonus},
     * not a {@code battleWideBonus} map entry, since the value is always the fixed printed {@code
     * +2} ({@code BattleAbilityDecider#GUARD_TOKEN_HEALTH_BONUS}) and this field is deliberately
     * kept disjoint from the shared-slot grant map (see {@code Frame.BattleFrame}'s own javadoc).
     */
    private static GameState installGuardTokenHealthBonus(GameState state, BattleSide side) {
        return replaceBattleFrame(
                state, frame -> frame.withGuardTokenHealthBonus(frame.guardTokenHealthBonus().plus(side)));
    }

    /**
     * {@code BTL-BW-035}/{@code DEF-BW-060} (gap-fix): removes {@code event.token()} from {@code
     * GameState.guardTokens()} and marks {@code event.side()} as having its guard-token health
     * bonus. {@code event.bonus()} is carried on the event for client expressiveness (which grant,
     * exactly) but its magnitude is fixed and no longer read here — presence in {@code
     * guardTokenHealthBonus} is the whole fact {@code apply} installs.
     */
    static GameState applyGuardTokenDiscardedForHealthBonus(
            GameState state, Event.GuardTokenDiscardedForHealthBonus event) {
        GameState withoutToken = Applier.withGuardTokens(state, state.guardTokens().minus(event.token()));
        return installGuardTokenHealthBonus(withoutToken, event.side());
    }

    /**
     * {@code HERO-BW-030} (gap-fix — see {@code docs/plans/gap-fix-raynor-automatic-bonus-plan.md}):
     * installs {@code bonus} onto {@code event.side()}'s own {@code Frame.BattleFrame
     * .heroBattleWideBonus}, not {@code battleWideBonus} — Jim Raynor's own automatic grant, decided
     * by {@code BattleDecider#battleInitEvents} rather than a player command, so it's kept disjoint
     * from the shared {@code BTL-BG-030} slot's own map for the identical reason {@code
     * guardTokenHealthBonus} is (see {@code Frame.BattleFrame}'s own javadoc): it must combine
     * additively with whatever that shared slot separately grants the same side, not be silently
     * overwritten by it. Nothing is removed, since the hero stays on the board.
     */
    static GameState applyHeroBattleWideBonusGranted(GameState state, Event.HeroBattleWideBonusGranted event) {
        return replaceBattleFrame(
                state, frame -> frame.withHeroBattleWideBonus(frame.heroBattleWideBonus().plus(event.side(), event.bonus())));
    }

    /**
     * Installs a card-play constraint (face-up requirement) onto the frame.
     */
    static GameState applyCardPlayConstraintImposed(GameState state, Event.CardPlayConstraintImposed event) {
        return replaceBattleFrame(state, frame -> frame.withMustPlayCardsFirstFaceUp(
                Optional.of(event.constrainedSide())));
    }

    /**
     * {@code RuleId.BTL_BG_030}: decrements a player's available worker count.
     */
    static GameState applyWorkerDestroyed(GameState state, Event.WorkerDestroyed event) {
        Player player = state.players().get(event.player());
        WorkerPool pool = player.workerPool();
        WorkerPool updated = new WorkerPool(pool.available() - 1, pool.unavailable(), pool.working());
        Player withPool = Applier.withWorkerPool(player, updated);
        return Applier.withPlayers(state, state.players().plus(event.player(), withPool));
    }

    /**
     * {@code RuleId.KEY_BG_290}: moves a worker from available to unavailable pool.
     */
    static GameState applyWorkerMovedToUnavailablePool(GameState state, Event.WorkerMovedToUnavailablePool event) {
        Player player = state.players().get(event.player());
        WorkerPool pool = player.workerPool();
        WorkerPool updated = new WorkerPool(pool.available() - 1, pool.unavailable() + 1, pool.working());
        Player withPool = Applier.withWorkerPool(player, updated);
        return Applier.withPlayers(state, state.players().plus(event.player(), withPool));
    }

    /**
     * {@code RuleId.KEY_BW_240} (Collateral Damage's "destroy all enemy workers" branch): removes
     * {@code event.player()}'s own working-count entry for {@code event.card()} outright — mirrors
     * {@code engine.reduce.applier.RegroupingApplier#applyResourceCardLost}'s own worker-removal
     * shape (not returned to {@code WorkerPool.available}/{@code unavailable}), but leaves the
     * Resource card's own ownership untouched.
     */
    static GameState applyWorkersDestroyedOnResourceCard(GameState state, Event.WorkersDestroyedOnResourceCard event) {
        Player player = state.players().get(event.player());
        WorkerPool pool = player.workerPool();
        WorkerPool updated = new WorkerPool(pool.available(), pool.unavailable(), pool.working().minus(event.card()));
        Player withPool = Applier.withWorkerPool(player, updated);
        return Applier.withPlayers(state, state.players().plus(event.player(), withPool));
    }

    /**
     * {@code RuleId.KEY_BW_260} (Mind Control): sets {@code event.unit()}'s {@code
     * Unit.mindControlledBy} to {@code event.newController()} — its permanent {@code id.owner()}
     * and its {@code location} are untouched.
     */
    static GameState applyUnitMindControlled(GameState state, Event.UnitMindControlled event) {
        Unit unit = state.units().get(event.unit());
        Unit updated = unit.withMindControlledBy(Optional.of(event.newController()));
        return Applier.withUnits(state, state.units().plus(event.unit(), updated));
    }

    /**
     * {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_220}: credits a side as the splash trigger for
     * a skirmish. Runs during the Destroy Units step, after cards are revealed ({@code
     * SkirmishPipeline.Stage#COMPARE_AND_DESTROY}), so {@code cardsRevealed} must be carried
     * forward explicitly rather than left to default {@code false} &mdash; otherwise this fold
     * would silently re-hide an already-public skirmish's cards (D5).
     */
    static GameState applySplashTriggerCredited(GameState state, Event.SplashTriggerCredited event) {
        return replaceBattleFrame(state, frame -> {
            Skirmish skirmish = frame.skirmishes().get(event.skirmishIndex());
            Skirmish updated = new Skirmish(
                    skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(),
                    skirmish.attackerCards(), skirmish.defenderCards(),
                    skirmish.splashTriggeredBy().plus(event.side()), skirmish.cardsRevealed(),
                    skirmish.revealedFinalHealth(), skirmish.revealedFinalAttack(),
                    skirmish.eligibleReinforcements());
            return frame.withSkirmishes(frame.skirmishes().with(event.skirmishIndex(), updated));
        });
    }

    /**
     * {@code RuleId.BTL_BG_210}: schedules extra casualties from a splash effect.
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
     * {@code RuleId.KEY_BG_190}/{@code RuleId.KEY_BG_210}/{@code RuleId.BTL_BG_240}: removes a triggered splash
     * from the queue. If a card triggered it, moves the card to discard or Technology deck.
     */
    static GameState applySplashCasualtyResolved(GameState state, Event.SplashCasualtyResolved event) {
        Frame.BattleFrame frame = (Frame.BattleFrame) state.flow().stack().get(0);
        GameState withCard = state;
        if (event.resolved() instanceof TriggeredSplash.CardTriggered cardTriggered) {
            withCard = withUsedCardPutAway(
                    state, cardTriggered.owner(), cardTriggered.card(), event.returnedToTechnologyDeck());
        }
        return replaceBattleFrame(withCard, current ->
                current.withTriggeredSplash(current.triggeredSplash().minus(event.resolved())));
    }

    /** Shared tail for card-placement events: removes a card from a player's hand. */
    private static GameState withCardRemovedFromHand(GameState state, PlayerId owner, CardId card) {
        Player player = state.players().get(owner);
        Player updated = Applier.withHand(player, player.hand().minus(card));
        return Applier.withPlayers(state, state.players().plus(owner, updated));
    }

    /**
     * Installs two candidate cards for Adaptive Strategy and updates the draw pile state.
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
     * Places the chosen Adaptive Strategy candidate in a skirmish, discards the other, and clears the pending state.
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

    /** Files {@code cause} under {@code unit} in the battle being fought, {@code state} itself when none is on top. */
    static GameState withLoss(GameState state, UnitId unit, UnitLossCause cause) {
        PVector<Frame> stack = state.flow().stack();
        return !stack.isEmpty() && stack.get(0) instanceof Frame.BattleFrame
                ? replaceBattleFrame(state, frame -> frame.withLosses(frame.losses().plus(unit, cause)))
                : state;
    }

    /**
     * Shared fold for events that edit the top-of-stack {@code Frame.BattleFrame} in place.
     */
    private static GameState replaceBattleFrame(GameState state, UnaryOperator<Frame.BattleFrame> transform) {
        PVector<Frame> stack = state.flow().stack();
        Frame.BattleFrame frame = (Frame.BattleFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, transform.apply(frame));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }
}
