package engine.reduce.applier;

import engine.event.Event;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Player;
import engine.state.PlayerId;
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
        Frame.ResearchFrame updated = new Frame.ResearchFrame(frame.order(), frame.planet(), event.step());
        PVector<Frame> newStack = stack.with(0, updated);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.RCH_BG_050}/{@code RCH_BG_060}/{@code RCH_BG_070}: folds {@code
     * event.payments()}, then installs {@code event.destination()}'s own already-classified split —
     * {@code Applier.withTechnologyDeckCombatCardDrawPileAndDiscardPile} for {@code
     * TechnologyDestination.COMBAT_DECK}, {@code Applier.withPlayAreaTechnologiesAndTechnologyDeck}
     * for {@code PLAY_AREA} — never re-deriving which branch applies.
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
        return Applier.withPlayers(afterPayment, afterPayment.players().plus(owner, updated));
    }
}
