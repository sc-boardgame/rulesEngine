package engine.reduce.applier;

import engine.event.Event;
import engine.state.CardId;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.TechnologyDestination;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * Research-order state transitions ({@code RCH-BG-*}):
 * frame push/advance and technology purchases.
 */
final class ResearchApplier {

    private ResearchApplier() {
    }

    /**
     * {@code RuleId.RCH_BG_010}/{@code RCH_BG_020}: pushes a new {@code ResearchFrame} above the current frame stack.
     */
    static GameState applyResearchStarted(GameState state, Event.ResearchStarted event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.plus(0, new Frame.ResearchFrame(event.order(), event.planet()));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.RCH_BG_020}: advances the step on the open {@code ResearchFrame}.
     */
    static GameState applyResearchStepAdvanced(GameState state, Event.ResearchStepAdvanced event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ResearchFrame frame = (Frame.ResearchFrame) stack.get(0);
        Frame.ResearchFrame updated =
                new Frame.ResearchFrame(frame.order(), frame.planet(), event.step(), frame.purchasedCombatDeckCards(),
                        frame.bunkerRepaired());
        PVector<Frame> newStack = stack.with(0, updated);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.RCH_BG_050}/{@code RCH_BG_060}/{@code RCH_BG_070}: applies payment and installs the purchased technology.
     * {@code RuleId.SPO_BG_110}: also records cards gained going to the Combat deck, regardless of
     * whether {@code event.order()} is itself a genuinely gold order — a strategic-area-promoted
     * ordinary order ({@code SPO-BW-037}) can reach {@code ResearchStep.SPECIAL_CAPABILITY} too
     * (D6, BW5), and this record is only ever read there
     * ({@code ResearchDecider.decideChooseSpecialResearchCapability}'s own step guard), so
     * populating it unconditionally is harmless for every order that never reaches that step.
     */
    static GameState applyTechnologyPurchased(GameState state, Event.TechnologyPurchased event) {
        PlayerId owner = event.player();
        GameState afterPayment =
                ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments(), event.tokensSpent());
        Player player = afterPayment.players().get(owner);
        Player updated = switch (event.destination()) {
            case COMBAT_DECK -> Applier.withTechnologyDeckCombatCardDrawPileAndDiscardPile(
                    player, event.technologyDeck(), event.combatCardDrawPile(), event.discardPile());
            case PLAY_AREA -> Applier.withPlayAreaTechnologiesAndTechnologyDeck(
                    player, event.playAreaTechnologies(), event.technologyDeck());
        };
        GameState afterPurchase = Applier.withPlayers(afterPayment, afterPayment.players().plus(owner, updated));
        if (event.destination() == TechnologyDestination.COMBAT_DECK) {
            return withPurchasedCombatDeckCards(afterPurchase, event.cardsGained());
        }
        return afterPurchase;
    }

    /**
     * {@code RuleId.SPO_BG_110}: installs {@code gained} onto the currently-open {@code
     * Frame.ResearchFrame.purchasedCombatDeckCards} — mechanical, {@code decide} already judged
     * this purchase both special and Combat-deck-bound before calling this.
     */
    private static GameState withPurchasedCombatDeckCards(GameState state, PSet<CardId> gained) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ResearchFrame frame = (Frame.ResearchFrame) stack.get(0);
        Frame.ResearchFrame updated = new Frame.ResearchFrame(
                frame.order(), frame.planet(), frame.step(), gained, frame.bunkerRepaired());
        PVector<Frame> newStack = stack.with(0, updated);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.SPO_BG_110}: installs {@code event.combatCardDrawPile()}/{@code event.hand()} —
     * {@code decide} already picked which purchased card moved and folded it out of the draw pile
     * into hand; this only ever installs the already-computed pair.
     */
    static GameState applyTechnologyCardMovedToHand(GameState state, Event.TechnologyCardMovedToHand event) {
        PlayerId owner = event.player();
        Player player = state.players().get(owner);
        Player updated = Applier.withHandAndCombatCardDrawPile(player, event.hand(), event.combatCardDrawPile());
        return Applier.withPlayers(state, state.players().plus(owner, updated));
    }
}
