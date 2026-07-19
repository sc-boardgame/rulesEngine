package engine.reduce.applier;

import engine.event.Event;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Skirmish;
import java.util.Optional;
import java.util.function.UnaryOperator;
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

    /**
     * {@code RuleId.CBT_BG_040} (M8.3, Step 4): appends {@code new
     * Skirmish(event.attackerUnit(), event.defenderUnit())} to the open {@code
     * Frame.BattleFrame.skirmishes} — {@code decide} already validated the pairing; this only ever
     * installs it, at whichever index is next (the same mechanical append {@code
     * Event.OrderPlaced}'s own stack fold already uses).
     */
    static GameState applySkirmishPaired(GameState state, Event.SkirmishPaired event) {
        return replaceBattleFrame(state, frame -> new Frame.BattleFrame(
                frame.step(), frame.awaiting(), frame.order(), frame.planet(), frame.areaIndex(), frame.attacker(),
                frame.defender(), frame.skirmishes().plus(new Skirmish(event.attackerUnit(), event.defenderUnit()))));
    }

    /**
     * {@code RuleId.CBT_BG_040} (M8.3, Step 4): removes the skirmish at {@code
     * event.skirmishIndex()} from the open {@code Frame.BattleFrame.skirmishes} — {@code decide}
     * already validated the index.
     */
    static GameState applySkirmishUnpaired(GameState state, Event.SkirmishUnpaired event) {
        return replaceBattleFrame(state, frame -> new Frame.BattleFrame(
                frame.step(), frame.awaiting(), frame.order(), frame.planet(), frame.areaIndex(), frame.attacker(),
                frame.defender(), frame.skirmishes().minus(event.skirmishIndex())));
    }

    /**
     * {@code RuleId.BTL_BG_060} (M8.3, Step 5): installs {@code event.side()} as the open {@code
     * Frame.BattleFrame.awaiting} — {@code decide} already computed which side comes next.
     */
    static GameState applyBattleSideAwaited(GameState state, Event.BattleSideAwaited event) {
        return replaceBattleFrame(state, frame -> new Frame.BattleFrame(
                frame.step(), Optional.of(event.side()), frame.order(), frame.planet(), frame.areaIndex(),
                frame.attacker(), frame.defender(), frame.skirmishes()));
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
            return new Frame.BattleFrame(
                    frame.step(), frame.awaiting(), frame.order(), frame.planet(), frame.areaIndex(),
                    frame.attacker(), frame.defender(), frame.skirmishes().with(event.skirmishIndex(), updated));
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
            return new Frame.BattleFrame(
                    frame.step(), frame.awaiting(), frame.order(), frame.planet(), frame.areaIndex(),
                    frame.attacker(), frame.defender(), frame.skirmishes().with(event.skirmishIndex(), updated));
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
                placement -> new Skirmish.CardPlacement(Optional.of(event.card()), placement.reinforcement(), false));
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
                placement -> new Skirmish.CardPlacement(placement.standard(), Optional.of(event.card()), placement.standardFromDeck()));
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
                    case STANDARD -> new Skirmish.CardPlacement(Optional.empty(), placement.reinforcement(), false);
                    case REINFORCEMENT ->
                            new Skirmish.CardPlacement(placement.standard(), Optional.empty(), placement.standardFromDeck());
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
                placement -> new Skirmish.CardPlacement(Optional.of(event.standardCard()), placement.reinforcement(), true));
        Player player = withSkirmish.players().get(event.player());
        Player updated = Applier.withHandDiscardAndCombatCardDrawPile(
                player, player.hand(), event.combatCardDrawPile(), event.discardPile());
        return Applier.withPlayers(withSkirmish, withSkirmish.players().plus(event.player(), updated));
    }

    /**
     * Shared fold for every M8.4 card-placement event: applies {@code transform} to {@code side}'s
     * own {@code Skirmish.CardPlacement} in the skirmish at {@code skirmishIndex}, leaving the
     * other side's placement, the front-line pairing, and the supporting units untouched.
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
            return new Frame.BattleFrame(
                    frame.step(), frame.awaiting(), frame.order(), frame.planet(), frame.areaIndex(),
                    frame.attacker(), frame.defender(), frame.skirmishes().with(skirmishIndex, updatedSkirmish));
        });
    }

    /** Removes {@code card} from {@code owner}'s hand — the shared tail every hand-placed M8.4 card event needs. */
    private static GameState withCardRemovedFromHand(GameState state, PlayerId owner, CardId card) {
        Player player = state.players().get(owner);
        Player updated = Applier.withHand(player, player.hand().minus(card));
        return Applier.withPlayers(state, state.players().plus(owner, updated));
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
