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
 * Research-order state transitions ({@code RCH-BG-*}, M10.2): the {@code Frame.ResearchFrame}
 * push, its sub-step advance, and a technology purchase's own fold. See {@code
 * engine.reduce.decider.ResearchDecider} (and {@code ExecutionDecider}, which decides {@code
 * Event.ResearchStarted} itself) for the rule evaluation these events already passed — this class
 * only ever installs what the event already carries (docs/architecture.md §3.1).
 */
final class ResearchApplier {

    private ResearchApplier() {
    }

    /**
     * Pushes {@code Frame.ResearchFrame(event.order(), event.planet())} above whatever frame is
     * currently on top ({@code RuleId.RCH_BG_010}/{@code RCH_BG_020}) — mirrors {@code
     * MobilizeApplier#applyMobilizationStarted} exactly.
     */
    static GameState applyResearchStarted(GameState state, Event.ResearchStarted event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.plus(0, new Frame.ResearchFrame(event.order(), event.planet()));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Installs {@code event.step()} on the open {@code Frame.ResearchFrame} — {@code decide}
     * already computed it ({@code RuleId.RCH_BG_020}); mirrors {@code
     * BuildApplier#applyBuildStepAdvanced}.
     */
    static GameState applyResearchStepAdvanced(GameState state, Event.ResearchStepAdvanced event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.ResearchFrame frame = (Frame.ResearchFrame) stack.get(0);
        Frame.ResearchFrame updated =
                new Frame.ResearchFrame(frame.order(), frame.planet(), event.step(), frame.purchasedCombatDeckCards());
        PVector<Frame> newStack = stack.with(0, updated);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.RCH_BG_050}/{@code RCH_BG_060}/{@code RCH_BG_070}: folds {@code
     * event.payments()}, then installs {@code event.destination()}'s own already-classified split —
     * {@code Applier.withTechnologyDeckCombatCardDrawPileAndDiscardPile} for {@code
     * TechnologyDestination.COMBAT_DECK}, {@code Applier.withPlayAreaTechnologiesAndTechnologyDeck}
     * for {@code PLAY_AREA} — never re-deriving which branch applies. {@code RuleId.SPO_BG_110}
     * (M10.4): when {@code event.order().special()} and the purchase went to the Combat deck, also
     * stores {@code event.cardsGained()} onto the still-open {@code
     * Frame.ResearchFrame.purchasedCombatDeckCards} — both facts the event already carries, never a
     * rule this class evaluates itself.
     */
    static GameState applyTechnologyPurchased(GameState state, Event.TechnologyPurchased event) {
        PlayerId owner = event.player();
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(state, owner, event.payments());
        Player player = afterPayment.players().get(owner);
        Player updated = switch (event.destination()) {
            case COMBAT_DECK -> Applier.withTechnologyDeckCombatCardDrawPileAndDiscardPile(
                    player, event.technologyDeck(), event.combatCardDrawPile(), event.discardPile());
            case PLAY_AREA -> Applier.withPlayAreaTechnologiesAndTechnologyDeck(
                    player, event.playAreaTechnologies(), event.technologyDeck());
        };
        GameState afterPurchase = Applier.withPlayers(afterPayment, afterPayment.players().plus(owner, updated));
        if (event.order().special() && event.destination() == TechnologyDestination.COMBAT_DECK) {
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
        Frame.ResearchFrame updated = new Frame.ResearchFrame(frame.order(), frame.planet(), frame.step(), gained);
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
