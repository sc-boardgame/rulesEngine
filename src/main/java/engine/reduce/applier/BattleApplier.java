package engine.reduce.applier;

import engine.event.Event;
import engine.state.BattleStep;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Player;
import org.pcollections.PVector;

/**
 * {@code BTL-BG-010}'s nine-step battle sequence's state transitions, M8.2's own Steps 1–3: the
 * {@code Frame.BattleFrame} push, its step advances, the Combat-card draw fold, and the temporary
 * short-circuit pop (docs/plans/m8-combat-core-plan.md's M8.2 sub-milestone). See {@code
 * engine.reduce.decider.BattleDecider} for the rule evaluation these events already passed — this
 * class only ever installs what the event already carries (docs/architecture.md §3.1). Mirrors
 * {@code MobilizeApplier}'s own push/pop pair, which owned this job before M8.2's reshape.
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
     * RegroupingApplier#applyRegroupingStepAdvanced} exactly.
     */
    static GameState applyBattleStepAdvanced(GameState state, Event.BattleStepAdvanced event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.BattleFrame frame = (Frame.BattleFrame) stack.get(0);
        Frame.BattleFrame advanced = new Frame.BattleFrame(
                event.step(), frame.awaiting(), frame.order(), frame.planet(), frame.areaIndex(), frame.attacker(),
                frame.defender(), frame.skirmishes());
        PVector<Frame> newStack = stack.with(0, advanced);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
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
     * Pops the top-of-stack {@code Frame.BattleFrame} {@link #applyOrderTokenPlacedInBattle} just
     * pushed, once M8.2's placeholder outcome has been folded (docs/plans/m8-combat-core-plan.md's
     * M8.2 sub-milestone; deleted wholesale at M8.6) — mirrors the deleted {@code
     * MobilizeApplier#applyBattleStubResolved} exactly.
     */
    static GameState applyBattleShortCircuited(GameState state, Event.BattleShortCircuited event) {
        PVector<Frame> stack = state.flow().stack();
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.minus(0)));
    }
}
