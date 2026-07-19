package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.Race;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.query.ConstructionQuery;
import engine.rng.Prng;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.Skirmish;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The battle sequence ({@code BTL-BG-010}'s nine steps): M8.2's own Steps 1–3 (order-token
 * placement, the auto-skipped start-of-battle-abilities step, and the Combat-card draw), and
 * M8.3's own Steps 4–5 (skirmish formation, {@code CBT-BG-040}/{@code 050}, and support
 * assignment, {@code CBT-BG-080}…{@code 100}) — the first battle steps genuinely left open across
 * separate commands, per {@code Frame.BattleFrame}'s own Javadoc. The temporary short-circuit that
 * closes the frame back out (docs/plans/m8-combat-core-plan.md's M8.2 sub-milestone) has moved
 * forward accordingly, from immediately after Step 3's draw to immediately after Step 5's defender
 * confirmation — still marked for deletion wholesale at M8.6, once Step 6 gives {@code
 * BattleStep.PLACE_COMBAT_CARDS} real commands. Mirrors {@code engine.reduce.decider.
 * MobilizeDecider}'s house style; {@code MobilizeDecider} calls {@link #battleInitEvents} from
 * {@code decidePassMobilizeStep} the same way it called its own now-deleted {@code
 * battleStubEvents} helper before M8.2's reshape.
 */
final class BattleDecider {

    private BattleDecider() {
    }

    /**
     * {@code RuleId.MOB_BG_010}/{@code RuleId.MOB_BG_060} (whether a battle happens at all, and
     * against whom): the bracketed battle-init event sequence for {@code attacker}'s Mobilize
     * {@code order} on {@code planet}, or an empty list if Move Units never left him coexisting
     * with another player anywhere on it. When a battle does begin: {@link
     * Event#OrderTokenPlacedInBattle} (Step 1, {@code BTL-BG-020}), an auto-skip {@link
     * Event#BattleStepAdvanced} into Step 2 and then Step 3, the attacker's and defender's {@link
     * Event#CombatCardsDrawn} (Step 3, {@code BTL-BG-040}/{@code BTL-BG-330}), and one more {@code
     * BattleStepAdvanced} into Step 4 — left open there for {@code Command.PairSkirmish}/{@code
     * UnpairSkirmish}/{@code ConfirmArrangement} (M8.3). Unlike every other order-resolving
     * command's own tail, {@code MobilizeDecider.decidePassMobilizeStep} does not follow this with
     * {@code ExecutionDecider.returnOrderAndAdvance} when this list is non-empty: the order stays
     * in progress until the battle itself concludes ({@link #decideConfirmSupport}'s own tail, for
     * now; a real Step 9 conclusion from M8.6 onward).
     */
    static List<Event> battleInitEvents(GameState state, OrderId order, PlayerId attacker, PlanetId planet) {
        Optional<Integer> engaged = ConstructionQuery.enemyEngagementArea(state, attacker, planet);
        if (engaged.isEmpty()) {
            return List.of();
        }
        int areaIndex = engaged.get();
        PlayerId defender = ConstructionQuery.otherControllerInArea(state, attacker, planet, areaIndex).orElseThrow();

        List<Event> events = new ArrayList<>();
        events.add(new Event.OrderTokenPlacedInBattle(order, planet, areaIndex, attacker, defender));
        events.add(new Event.BattleStepAdvanced(BattleStep.START_OF_BATTLE_ABILITIES));
        events.add(new Event.BattleStepAdvanced(BattleStep.DRAW_COMBAT_CARDS));

        Player attackerPlayer = state.players().get(attacker);
        DrawResult attackerDraw = drawCombatCards(state.rng(), attackerPlayer, 3);
        events.add(new Event.CombatCardsDrawn(
                attacker, attackerDraw.hand(), attackerDraw.drawPile(), attackerDraw.discardPile(),
                attackerDraw.rng()));

        Player defenderPlayer = state.players().get(defender);
        int defenderDrawCount = defenderPlayer.faction().race() == Race.PROTOSS ? 3 : 1;
        DrawResult defenderDraw = drawCombatCards(attackerDraw.rng(), defenderPlayer, defenderDrawCount);
        events.add(new Event.CombatCardsDrawn(
                defender, defenderDraw.hand(), defenderDraw.drawPile(), defenderDraw.discardPile(),
                defenderDraw.rng()));

        events.add(new Event.BattleStepAdvanced(BattleStep.ESTABLISH_SKIRMISHES));
        return events;
    }

    /**
     * {@code RuleId.CBT_BG_040} (M8.3, Step 4): {@code pair.player()} must be the open {@code
     * Frame.BattleFrame}'s {@code attacker} — the only side who arranges front-line pairings —
     * and both named units must currently be unpaired members of their own controller's presence
     * in the contested area ({@code BattleQuery.unpairedUnits}).
     */
    static Decider.DecideOutcome decidePairSkirmish(GameState state, Command.PairSkirmish pair) {
        BattleFrameCheck check = currentBattleFrame(state, pair.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != BattleStep.ESTABLISH_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.BTL_BG_050));
        }
        if (!pair.player().equals(frame.attacker())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(frame.attacker(), pair.player(), RuleId.CBT_BG_040));
        }

        Set<UnitId> frontLine = BattleQuery.frontLineUnits(frame);
        Optional<Decider.DecideOutcome.Refused> attackerCheck =
                checkUnpaired(state, frame, frame.attacker(), pair.attackerUnit(), frontLine);
        if (attackerCheck.isPresent()) {
            return attackerCheck.get();
        }
        Optional<Decider.DecideOutcome.Refused> defenderCheck =
                checkUnpaired(state, frame, frame.defender(), pair.defenderUnit(), frontLine);
        if (defenderCheck.isPresent()) {
            return defenderCheck.get();
        }

        return new Decider.DecideOutcome.Decided(
                List.of(new Event.SkirmishPaired(pair.order(), pair.attackerUnit(), pair.defenderUnit())));
    }

    /** Shared {@code CBT-BG-040} legality {@link #decidePairSkirmish} needs for each side of a proposed pairing. */
    private static Optional<Decider.DecideOutcome.Refused> checkUnpaired(
            GameState state, Frame.BattleFrame frame, PlayerId controller, UnitId unit, Set<UnitId> frontLine) {
        Unit entity = state.units().get(unit);
        if (entity == null || !entity.controller().equals(controller) || !entity.planet().equals(frame.planet())
                || entity.areaIndex() != frame.areaIndex()) {
            return Optional.of(new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotInContestedArea(unit, frame.planet(), frame.areaIndex(), RuleId.CBT_BG_040)));
        }
        if (frontLine.contains(unit)) {
            return Optional.of(
                    new Decider.DecideOutcome.Refused(new Rejection.UnitAlreadyFrontLine(unit, RuleId.CBT_BG_040)));
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.CBT_BG_040} (M8.3, Step 4): {@code unpair.player()} must be the open {@code
     * Frame.BattleFrame}'s {@code attacker}; {@code unpair.skirmishIndex()} must be a valid index
     * into {@code frame.skirmishes()}.
     */
    static Decider.DecideOutcome decideUnpairSkirmish(GameState state, Command.UnpairSkirmish unpair) {
        BattleFrameCheck check = currentBattleFrame(state, unpair.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != BattleStep.ESTABLISH_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.BTL_BG_050));
        }
        if (!unpair.player().equals(frame.attacker())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(frame.attacker(), unpair.player(), RuleId.CBT_BG_040));
        }
        if (unpair.skirmishIndex() < 0 || unpair.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(unpair.skirmishIndex(), RuleId.CBT_BG_040));
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.SkirmishUnpaired(unpair.order(), unpair.skirmishIndex())));
    }

    /**
     * {@code RuleId.CBT_BG_050} (M8.3, Step 4): {@code confirm.player()} must be the open {@code
     * Frame.BattleFrame}'s {@code attacker}; the current pairing must already be maximal ({@code
     * BattleQuery.arrangementComplete}). Opens Step 5 with the attacker awaited first ({@code
     * RuleId.BTL_BG_060}).
     */
    static Decider.DecideOutcome decideConfirmArrangement(GameState state, Command.ConfirmArrangement confirm) {
        BattleFrameCheck check = currentBattleFrame(state, confirm.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != BattleStep.ESTABLISH_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.CBT_BG_050));
        }
        if (!confirm.player().equals(frame.attacker())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(frame.attacker(), confirm.player(), RuleId.CBT_BG_050));
        }
        if (!BattleQuery.arrangementComplete(state, frame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.ArrangementIncomplete(RuleId.CBT_BG_050));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.BattleStepAdvanced(BattleStep.ASSIGN_SUPPORT),
                new Event.BattleSideAwaited(confirm.order(), BattleSide.ATTACKER)));
    }

    /**
     * {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_090} (M8.3, Step 5): {@code assign.player()}
     * must be whichever side {@code frame.awaiting()} currently names; {@code
     * assign.supportingUnit()} must be an unpaired member of his own presence in the contested area
     * ({@code BattleQuery.unassignedSupportCandidates}); {@code assign.skirmishIndex()} must be
     * valid — {@code CBT-BG-090} places no further restriction on which skirmish.
     */
    static Decider.DecideOutcome decideAssignSupport(GameState state, Command.AssignSupport assign) {
        AwaitedStepCheck check =
                currentAwaitedStep(state, assign.order(), assign.player(), BattleStep.ASSIGN_SUPPORT, RuleId.CBT_BG_090);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();

        Unit entity = state.units().get(assign.supportingUnit());
        if (entity == null || !entity.controller().equals(assign.player()) || !entity.planet().equals(frame.planet())
                || entity.areaIndex() != frame.areaIndex()) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitNotInContestedArea(
                    assign.supportingUnit(), frame.planet(), frame.areaIndex(), RuleId.CBT_BG_090));
        }
        if (BattleQuery.frontLineUnits(frame).contains(assign.supportingUnit())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitAlreadyFrontLine(assign.supportingUnit(), RuleId.CBT_BG_090));
        }
        if (BattleQuery.supportingUnits(frame).contains(assign.supportingUnit())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitAlreadyAssignedAsSupport(assign.supportingUnit(), RuleId.CBT_BG_090));
        }
        if (assign.skirmishIndex() < 0 || assign.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(assign.skirmishIndex(), RuleId.CBT_BG_090));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.SupportAssigned(assign.order(), assign.supportingUnit(), assign.skirmishIndex())));
    }

    /**
     * {@code RuleId.CBT_BG_090} (M8.3, Step 5): {@code unassign.player()} must be whichever side
     * {@code frame.awaiting()} currently names; {@code unassign.supportingUnit()} must currently be
     * assigned to some skirmish — {@code BattleQuery.skirmishIndexOfSupportingUnit} locates it
     * (docs/architecture.md §3.1: {@code decide} computes the fact, the event carries it).
     */
    static Decider.DecideOutcome decideUnassignSupport(GameState state, Command.UnassignSupport unassign) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, unassign.order(), unassign.player(), BattleStep.ASSIGN_SUPPORT, RuleId.CBT_BG_090);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();

        Optional<Integer> skirmishIndex = BattleQuery.skirmishIndexOfSupportingUnit(frame, unassign.supportingUnit());
        if (skirmishIndex.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SupportNotAssigned(unassign.supportingUnit(), RuleId.CBT_BG_090));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.SupportUnassigned(unassign.order(), unassign.supportingUnit(), skirmishIndex.get())));
    }

    /**
     * {@code RuleId.BTL_BG_060}/{@code RuleId.CBT_BG_070} (M8.3, Step 5): {@code confirm.player()}
     * must be whichever side {@code frame.awaiting()} currently names, and his own support
     * assignment must be complete ({@code BattleQuery.supportAssignmentComplete}). The attacker's
     * confirmation hands {@code awaiting} to the defender; the defender's confirmation closes Step
     * 5 and — since Step 6 has no real commands until M8.4 — immediately fires the same temporary
     * short-circuit {@link #battleInitEvents} used to end here at M8.2, now moved one step later:
     * the placeholder outcome (defender's units/base in the contested area destroyed), {@link
     * Event#BattleShortCircuited} popping the frame, and the ordinary order-return/turn-advance
     * tail {@code MobilizeDecider.decidePassMobilizeStep} deferred when the battle began (this
     * method's own {@code state} is exactly the one that tail needs, since nothing during Steps
     * 4–5 moves units or returns orders).
     */
    static Decider.DecideOutcome decideConfirmSupport(GameState state, Command.ConfirmSupport confirm) {
        AwaitedStepCheck check =
                currentAwaitedStep(state, confirm.order(), confirm.player(), BattleStep.ASSIGN_SUPPORT, RuleId.BTL_BG_060);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        if (!BattleQuery.supportAssignmentComplete(state, frame, confirm.player())) {
            return new Decider.DecideOutcome.Refused(new Rejection.SupportAssignmentIncomplete(RuleId.CBT_BG_070));
        }

        if (side == BattleSide.ATTACKER) {
            return new Decider.DecideOutcome.Decided(
                    List.of(new Event.BattleSideAwaited(confirm.order(), BattleSide.DEFENDER)));
        }

        return new Decider.DecideOutcome.Decided(List.of(
                new Event.BattleStepAdvanced(BattleStep.PLACE_COMBAT_CARDS),
                new Event.BattleSideAwaited(confirm.order(), BattleSide.ATTACKER)));
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.BTL_BG_070} (M8.4, Step 6): {@code place.player()}
     * must be whichever side {@code frame.awaiting()} currently names; {@code place.card()} must be
     * a {@code CardDef.CombatCard.Standard} currently in his own hand; the skirmish at {@code
     * place.skirmishIndex()} must not already hold a standard card of his own ({@code
     * BattleQuery.hasStandardCard}).
     */
    static Decider.DecideOutcome decidePlaceStandardCard(GameState state, Catalog catalog, Command.PlaceStandardCard place) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, place.order(), place.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_070);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        if (place.skirmishIndex() < 0 || place.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(place.skirmishIndex(), RuleId.CBT_BG_120));
        }
        Player player = state.players().get(place.player());
        if (!player.hand().contains(place.card())) {
            return new Decider.DecideOutcome.Refused(new Rejection.CardNotInHand(place.card(), RuleId.BTL_BG_070));
        }
        if (!(catalog.cards().get(place.card()) instanceof CardDef.CombatCard.Standard)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.CardNotStandardCard(place.card(), RuleId.CBT_BG_120));
        }
        if (BattleQuery.hasStandardCard(frame, side, place.skirmishIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasStandardCard(place.skirmishIndex(), RuleId.CBT_BG_120));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.StandardCardPlaced(place.order(), place.player(), side, place.skirmishIndex(), place.card())));
    }

    /**
     * {@code RuleId.CBT_BG_130} (M8.4, Step 6): {@code place.player()} must be whichever side
     * {@code frame.awaiting()} currently names; {@code place.card()} must be a {@code
     * CardDef.CombatCard.Reinforcement} currently in his own hand; the skirmish at {@code
     * place.skirmishIndex()} must already hold a hand-placed standard card of his own (not one from
     * the deck, {@code RuleId.BTL_BG_080}) and no reinforcement yet.
     */
    static Decider.DecideOutcome decidePlaceReinforcementCard(
            GameState state, Catalog catalog, Command.PlaceReinforcementCard place) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, place.order(), place.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_070);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        if (place.skirmishIndex() < 0 || place.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(place.skirmishIndex(), RuleId.CBT_BG_130));
        }
        Player player = state.players().get(place.player());
        if (!player.hand().contains(place.card())) {
            return new Decider.DecideOutcome.Refused(new Rejection.CardNotInHand(place.card(), RuleId.BTL_BG_070));
        }
        if (!(catalog.cards().get(place.card()) instanceof CardDef.CombatCard.Reinforcement)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.CardNotReinforcementCard(place.card(), RuleId.CBT_BG_130));
        }
        Skirmish.CardPlacement existing = frame.skirmishes().get(place.skirmishIndex()).cardsOf(side);
        if (existing.standard().isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishStandardCardMissing(place.skirmishIndex(), RuleId.CBT_BG_130));
        }
        if (existing.standardFromDeck()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishStandardCardFromDeck(place.skirmishIndex(), RuleId.BTL_BG_080));
        }
        if (existing.reinforcement().isPresent()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasReinforcementCard(place.skirmishIndex(), RuleId.CBT_BG_130));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.ReinforcementCardPlaced(
                place.order(), place.player(), side, place.skirmishIndex(), place.card())));
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120} (M8.4, Step 6): {@code place.player()}
     * must be whichever side {@code frame.awaiting()} currently names; the skirmish at {@code
     * place.skirmishIndex()} must not already hold a standard card of his own. Draws the top card
     * of his own Combat deck, discarding and redrawing every reinforcement in a row ({@code
     * BTL-BG-120}'s singleton cascade) until a standard card appears, reshuffling from his discard
     * pile ({@code RCH-BG-080}) whenever the draw pile itself runs out mid-cascade.
     */
    static Decider.DecideOutcome decidePlaceCombatCardFromDeck(
            GameState state, Catalog catalog, Command.PlaceCombatCardFromDeck place) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, place.order(), place.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_080);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        if (place.skirmishIndex() < 0 || place.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(place.skirmishIndex(), RuleId.BTL_BG_080));
        }
        if (BattleQuery.hasStandardCard(frame, side, place.skirmishIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasStandardCard(place.skirmishIndex(), RuleId.BTL_BG_080));
        }

        Player player = state.players().get(place.player());
        List<CardId> drawPile = new ArrayList<>(player.combatCardDrawPile());
        List<CardId> discardPile = new ArrayList<>(player.discardPile());
        Rng rng = state.rng();
        CardId standard = null;
        while (standard == null) {
            if (drawPile.isEmpty()) {
                Shuffled<CardId> reshuffled = shuffle(rng, discardPile);
                drawPile = new ArrayList<>(reshuffled.items());
                discardPile = new ArrayList<>();
                rng = reshuffled.next();
            }
            CardId drawn = drawPile.remove(0);
            if (catalog.cards().get(drawn) instanceof CardDef.CombatCard.Standard) {
                standard = drawn;
            } else {
                discardPile.add(drawn);
            }
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.CombatCardPlacedFromDeck(
                place.order(), place.player(), side, place.skirmishIndex(), standard,
                TreePVector.from(drawPile), HashTreePSet.from(discardPile), rng)));
    }

    /**
     * {@code RuleId.BTL_BG_070} (M8.4, Step 6): {@code unplace.player()} must be whichever side
     * {@code frame.awaiting()} currently names; {@code unplace.slot()} of the skirmish at {@code
     * unplace.skirmishIndex()} must currently hold one of his own hand-placed cards — rejected
     * against a {@code CombatCardSlot.STANDARD} slot filled by {@code
     * Command.PlaceCombatCardFromDeck} (Decision 11: committed the moment it's drawn).
     */
    static Decider.DecideOutcome decideUnplaceCombatCard(GameState state, Command.UnplaceCombatCard unplace) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, unplace.order(), unplace.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_070);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        if (unplace.skirmishIndex() < 0 || unplace.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(unplace.skirmishIndex(), RuleId.BTL_BG_070));
        }
        Skirmish.CardPlacement placement = frame.skirmishes().get(unplace.skirmishIndex()).cardsOf(side);
        Optional<CardId> card = unplace.slot() == CombatCardSlot.STANDARD
                ? placement.standard() : placement.reinforcement();
        if (card.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.CombatCardSlotEmpty(
                    unplace.skirmishIndex(), unplace.slot(), RuleId.BTL_BG_070));
        }
        if (unplace.slot() == CombatCardSlot.STANDARD && placement.standardFromDeck()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.CannotUnplaceCardPlayedFromDeck(unplace.skirmishIndex(), RuleId.BTL_BG_080));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.CombatCardUnplaced(
                unplace.order(), unplace.player(), side, unplace.skirmishIndex(), unplace.slot(), card.get())));
    }

    /**
     * {@code RuleId.BTL_BG_070}/{@code RuleId.CBT_BG_120} (M8.4, Step 6): {@code confirm.player()}
     * must be whichever side {@code frame.awaiting()} currently names; every one of his own
     * skirmishes must already hold a standard card ({@code BattleQuery.cardPlacementComplete}). The
     * attacker's confirmation hands {@code awaiting} to the defender; the defender's confirmation
     * closes Step 6 and — since Step 7 has no real commands until M8.5 — immediately fires the same
     * temporary short-circuit used since M8.2, now moved one step later still: the placeholder
     * outcome (defender's units/base in the contested area destroyed), {@link
     * Event#BattleShortCircuited} popping the frame, and the ordinary order-return/turn-advance
     * tail {@code MobilizeDecider.decidePassMobilizeStep} deferred when the battle began.
     */
    static Decider.DecideOutcome decideConfirmCardPlacement(GameState state, Command.ConfirmCardPlacement confirm) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, confirm.order(), confirm.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_070);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        if (!BattleQuery.cardPlacementComplete(frame, side)) {
            return new Decider.DecideOutcome.Refused(new Rejection.CardPlacementIncomplete(RuleId.CBT_BG_120));
        }

        if (side == BattleSide.ATTACKER) {
            return new Decider.DecideOutcome.Decided(
                    List.of(new Event.BattleSideAwaited(confirm.order(), BattleSide.DEFENDER)));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.BattleStepAdvanced(BattleStep.RESOLVE_SKIRMISHES));
        PlayerId attacker = frame.attacker();
        PlayerId defender = frame.defender();
        PlanetId planet = frame.planet();
        int areaIndex = frame.areaIndex();
        for (Unit unit : state.units().values()) {
            if (unit.controller().equals(defender) && unit.planet().equals(planet) && unit.areaIndex() == areaIndex) {
                events.add(new Event.UnitDestroyed(defender, unit.id()));
            }
        }
        for (Base base : state.bases().values()) {
            if (base.id().owner().equals(defender) && base.planet().equals(planet) && base.areaIndex() == areaIndex) {
                events.add(new Event.BaseDestroyed(defender, base.id()));
            }
        }
        events.add(new Event.BattleShortCircuited(planet, areaIndex, attacker, defender));
        return new Decider.DecideOutcome.Decided(
                ExecutionDecider.returnOrderAndAdvance(state, attacker, frame.order(), planet, events));
    }

    /** Rule evaluation's result for locating the open battle frame: the frame itself, or why there isn't one. */
    private sealed interface BattleFrameCheck {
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
    private static BattleFrameCheck currentBattleFrame(GameState state, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BattleFrame battleFrame)
                || !battleFrame.order().equals(order)) {
            return new BattleFrameCheck.Refused(new Rejection.NoBattleInProgress(order, RuleId.BTL_BG_010));
        }
        return new BattleFrameCheck.Ok(battleFrame);
    }

    /** Rule evaluation's result for a Step-5/Step-6 command: the frame and the acting side, or why it's refused. */
    private sealed interface AwaitedStepCheck {
        record Ok(Frame.BattleFrame frame, BattleSide side) implements AwaitedStepCheck {
        }

        record Refused(Rejection rejection) implements AwaitedStepCheck {
        }
    }

    /**
     * The shared legality every Step-5 (support assignment, M8.3) and Step-6 (card placement,
     * M8.4) command needs: an open {@code Frame.BattleFrame} at {@code step} for exactly {@code
     * order}, {@code player} is one of its two combatants ({@code
     * Rejection.NotABattleParticipant}), and {@code player}'s side is exactly the one {@code
     * frame.awaiting()} currently names ({@code Rejection.NotYourTurn}, citing {@code rule}).
     */
    private static AwaitedStepCheck currentAwaitedStep(
            GameState state, OrderId order, PlayerId player, BattleStep step, RuleId rule) {
        BattleFrameCheck check = currentBattleFrame(state, order);
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new AwaitedStepCheck.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != step) {
            return new AwaitedStepCheck.Refused(new Rejection.WrongBattleStep(frame.step(), rule));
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

    /** Which side of {@code frame} {@code player} is, if either. */
    private static Optional<BattleSide> sideOf(Frame.BattleFrame frame, PlayerId player) {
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

    /** One player's Combat-card draw outcome: his post-draw hand, draw pile, discard pile, and the advanced {@link Rng}. */
    private record DrawResult(PSet<CardId> hand, PVector<CardId> drawPile, PSet<CardId> discardPile, Rng rng) {
    }

    /**
     * {@code RuleId.BTL_BG_040}/{@code RuleId.RCH_BG_080}: draws {@code count} cards off the top
     * of {@code player.combatCardDrawPile()} into his hand. {@code BTL-BG-040} draws from an
     * already-shuffled pile (last shuffled at {@code SET-BG-100}, or by an earlier reshuffle), so
     * this never shuffles the draw pile itself — only {@code RCH-BG-080}'s reshuffle-on-exhaustion
     * consumes {@code rng}, the instant the pile runs out mid-draw; {@code rng} comes back
     * unchanged whenever a reshuffle was never needed.
     */
    private static DrawResult drawCombatCards(Rng rng, Player player, int count) {
        List<CardId> drawPile = new ArrayList<>(player.combatCardDrawPile());
        List<CardId> discardPile = new ArrayList<>(player.discardPile());
        List<CardId> hand = new ArrayList<>(player.hand());
        Rng current = rng;
        for (int i = 0; i < count; i++) {
            if (drawPile.isEmpty()) {
                Shuffled<CardId> reshuffled = shuffle(current, discardPile);
                drawPile = new ArrayList<>(reshuffled.items());
                discardPile = new ArrayList<>();
                current = reshuffled.next();
            }
            hand.add(drawPile.remove(0));
        }
        return new DrawResult(HashTreePSet.from(hand), TreePVector.from(drawPile), HashTreePSet.from(discardPile), current);
    }

    /** A shuffled copy of {@code items} plus the {@link Rng} advanced past every draw the shuffle consumed. */
    private record Shuffled<T>(List<T> items, Rng next) {
    }

    /** An in-place Fisher–Yates shuffle over a fresh copy of {@code items}, deterministic given {@code rng}. */
    private static <T> Shuffled<T> shuffle(Rng rng, List<T> items) {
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
