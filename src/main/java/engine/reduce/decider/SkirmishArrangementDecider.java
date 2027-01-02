package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.EventCardEffect;
import engine.catalog.UnitDef;
import engine.command.Command;
import engine.command.Rejection;
import engine.effect.HookPoint;
import engine.effect.HookRegistry;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.query.CombatCardQuery;
import engine.query.EventCardTurnQuery;
import engine.query.UnitDefQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitQuery;
import engine.rules.CombatValueRules;
import engine.rules.RuleId;
import engine.state.AdaptiveStrategyDraw;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.Skirmish;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code BTL-BG-010}'s Step 4 (front-line pairing), Step 5 (support assignment, plus Brood War's
 * Defensive module swap), and Step 6 (Combat-card placement, including Adaptive Strategy's two-card
 * draw-and-choose) — every command that arranges a battle before its skirmishes are resolved. {@link
 * BattleDecider#currentBattleFrame}/{@link BattleDecider#currentAwaitedStep}/{@link
 * BattleDecider#currentCardPlacementContext} supply the shared frame lookups; {@link
 * SkirmishResolutionDecider} owns what happens once a card placement fulfills a pending Cancel
 * replacement or a skirmish is actually resolved.
 */
final class SkirmishArrangementDecider {

    private SkirmishArrangementDecider() {
    }

    /**
     * {@code RuleId.CBT_BG_040}/{@code RuleId.KEY_BG_080} (Step 4): {@code
     * pair.player()} must be the open {@code Frame.BattleFrame}'s {@code attacker} — the only side
     * who arranges front-line pairings — and both named units must currently be unpaired,
     * front-line-eligible members of their own controller's presence in the contested area ({@code
     * BattleQuery.unpairedUnits}, which excludes Assist units per {@code KEY-BG-080} unless {@code
     * KEY-BG-100}'s all-Assist exception applies).
     */
    static Decider.DecideOutcome decidePairSkirmish(GameState state, Catalog catalog, Command.PairSkirmish pair) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, pair.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.step() != BattleStep.ESTABLISH_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.BTL_BG_050));
        }
        if (!pair.player().equals(frame.attacker())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(frame.attacker(), pair.player(), RuleId.CBT_BG_040));
        }

        Set<UnitId> frontLine = BattleQuery.frontLineUnits(frame);
        Optional<Decider.DecideOutcome.Refused> attackerCheck =
                checkUnpaired(state, catalog, frame, frame.attacker(), pair.attackerUnit(), frontLine);
        if (attackerCheck.isPresent()) {
            return attackerCheck.get();
        }
        Optional<Decider.DecideOutcome.Refused> defenderCheck =
                checkUnpaired(state, catalog, frame, frame.defender(), pair.defenderUnit(), frontLine);
        if (defenderCheck.isPresent()) {
            return defenderCheck.get();
        }

        return new Decider.DecideOutcome.Decided(
                List.of(new Event.SkirmishPaired(pair.order(), pair.attackerUnit(), pair.defenderUnit())));
    }

    /**
     * Shared {@code CBT-BG-040}/{@code KEY-BG-080} legality {@link #decidePairSkirmish} needs for
     * each side of a proposed pairing: present, owned, and located in the contested area; not
     * already a front-line unit; and currently front-line-eligible ({@code
     * BattleQuery.unpairedUnits}'s own pool, which already folds in both checks above — this method
     * still checks {@code frontLine} directly first so an already-paired unit gets the more specific
     * {@code UnitAlreadyFrontLine} rejection rather than the generic Assist one).
     */
    private static Optional<Decider.DecideOutcome.Refused> checkUnpaired(
            GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId controller, UnitId unit,
            Set<UnitId> frontLine) {
        Unit entity = state.units().get(unit);
        if (entity == null || !UnitQuery.controllerOf(entity).equals(controller)
                || !UnitLocationQuery.isInArea(entity, frame.planet(), frame.areaIndex())) {
            return Optional.of(new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotInContestedArea(unit, frame.planet(), frame.areaIndex(), RuleId.CBT_BG_040)));
        }
        if (frontLine.contains(unit)) {
            return Optional.of(
                    new Decider.DecideOutcome.Refused(new Rejection.UnitAlreadyFrontLine(unit, RuleId.CBT_BG_040)));
        }
        if (!BattleQuery.unpairedUnits(state, catalog, frame, controller).contains(unit)) {
            return Optional.of(
                    new Decider.DecideOutcome.Refused(new Rejection.UnitHasAssist(unit, RuleId.KEY_BG_080)));
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.CBT_BG_040} (Step 4): {@code unpair.player()} must be the open {@code
     * Frame.BattleFrame}'s {@code attacker}; {@code unpair.skirmishIndex()} must be a valid index
     * into {@code frame.skirmishes()}.
     */
    static Decider.DecideOutcome decideUnpairSkirmish(GameState state, Command.UnpairSkirmish unpair) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, unpair.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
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
     * {@code RuleId.CBT_BG_050} (Step 4): {@code confirm.player()} must be the
     * open {@code Frame.BattleFrame}'s {@code attacker}; the current pairing must already be maximal
     * ({@code BattleQuery.arrangementComplete}, {@code KEY-BG-100}'s all-Assist exception folded in).
     * Opens Step 5 with the attacker awaited first ({@code RuleId.BTL_BG_060}).
     */
    static Decider.DecideOutcome decideConfirmArrangement(
            GameState state, Catalog catalog, Command.ConfirmArrangement confirm) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, confirm.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.step() != BattleStep.ESTABLISH_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.CBT_BG_050));
        }
        if (!confirm.player().equals(frame.attacker())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(frame.attacker(), confirm.player(), RuleId.CBT_BG_050));
        }
        if (!BattleQuery.arrangementComplete(state, catalog, frame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.ArrangementIncomplete(RuleId.CBT_BG_050));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.BattleStepAdvanced(BattleStep.ASSIGN_SUPPORT),
                new Event.BattleSideAwaited(confirm.order(), BattleSide.ATTACKER)));
    }

    /**
     * {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_090} (Step 5): {@code assign.player()}
     * must be whichever side {@code frame.awaiting()} currently names; {@code
     * assign.supportingUnit()} must be an unpaired member of his own presence in the contested area
     * ({@code BattleQuery.unassignedSupportCandidates}); {@code assign.skirmishIndex()} must be
     * valid — {@code CBT-BG-090} places no further restriction on which skirmish.
     */
    static Decider.DecideOutcome decideAssignSupport(GameState state, Command.AssignSupport assign) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(state, assign.order(), assign.player(), BattleStep.ASSIGN_SUPPORT, RuleId.CBT_BG_090);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide _))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

        Unit entity = state.units().get(assign.supportingUnit());
        if (entity == null || !UnitQuery.controllerOf(entity).equals(assign.player())
                || !UnitLocationQuery.isInArea(entity, frame.planet(), frame.areaIndex())) {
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
     * {@code RuleId.CBT_BG_090} (Step 5): {@code unassign.player()} must be whichever side
     * {@code frame.awaiting()} currently names; {@code unassign.supportingUnit()} must currently be
     * assigned to some skirmish — {@code BattleQuery.skirmishIndexOfSupportingUnit} locates it.
     */
    static Decider.DecideOutcome decideUnassignSupport(GameState state, Command.UnassignSupport unassign) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, unassign.order(), unassign.player(), BattleStep.ASSIGN_SUPPORT, RuleId.CBT_BG_090);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide _))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

        Optional<Integer> skirmishIndex = BattleQuery.skirmishIndexOfSupportingUnit(frame, unassign.supportingUnit());
        if (skirmishIndex.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SupportNotAssigned(unassign.supportingUnit(), RuleId.CBT_BG_090));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.SupportUnassigned(unassign.order(), unassign.supportingUnit(), skirmishIndex.get())));
    }

    /**
     * {@code RuleId.BTL_BG_060}/{@code RuleId.CBT_BG_070} (Step 5): {@code confirm.player()} must
     * be whichever side {@code frame.awaiting()} currently names, and his own support assignment
     * must be complete ({@code BattleQuery.supportAssignmentComplete}). The attacker's confirmation
     * hands {@code awaiting} to the defender; the defender's confirmation closes Step 5 and opens
     * Step 6 ({@code PLACE_COMBAT_CARDS}), awaiting whichever side {@code
     * frame.mustPlayCardsFirstFaceUp} names (Advanced Reconnaissance) or the attacker by default.
     */
    static Decider.DecideOutcome decideConfirmSupport(GameState state, Command.ConfirmSupport confirm) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(state, confirm.order(), confirm.player(), BattleStep.ASSIGN_SUPPORT, RuleId.BTL_BG_060);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

        if (!BattleQuery.supportAssignmentComplete(state, frame, confirm.player())) {
            return new Decider.DecideOutcome.Refused(new Rejection.SupportAssignmentIncomplete(RuleId.CBT_BG_070));
        }

        if (side == BattleSide.ATTACKER) {
            return new Decider.DecideOutcome.Decided(
                    List.of(new Event.BattleSideAwaited(confirm.order(), BattleSide.DEFENDER)));
        }

        // RuleId.BTL_BG_070, overridden by Ability.ForcesOpponentCardsFirstFaceUp (Advanced
        // Reconnaissance): Step 6 ordinarily opens awaiting the attacker, but a player who used
        // Advanced Reconnaissance during Step 2 forces his own opponent to place first instead.
        BattleSide opensStep6Awaiting = frame.mustPlayCardsFirstFaceUp().orElse(BattleSide.ATTACKER);
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.BattleStepAdvanced(BattleStep.PLACE_COMBAT_CARDS),
                new Event.BattleSideAwaited(confirm.order(), opensStep6Awaiting)));
    }

    /**
     * {@code RuleId.MOD_BW_120}/{@code RuleId.BTL_BW_065} (Step 5, Brood War): {@code use.player()}
     * must currently be the awaited side <em>and</em> the battle's own defender (the module only
     * ever triggers "when defending"), must have built a Defensive module and not already spent
     * this battle's own one use, and {@code use.unitA()}/{@code unitB()} must each be his own
     * non-Assist unit currently front-line or supporting in a different skirmish ({@code
     * BattleQuery#positionOf}). A unit swapped into a skirmish's front-line must be targetable by
     * that skirmish's own opposing front-line unit ({@code CombatValueRules#canTarget}). Doesn't
     * touch {@code frame.awaiting()}/{@code step()} — see {@code Command.UseDefensiveModule}'s own
     * Javadoc.
     */
    static Decider.DecideOutcome decideUseDefensiveModule(GameState state, Catalog catalog, Command.UseDefensiveModule use) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, use.order(), use.player(), BattleStep.ASSIGN_SUPPORT, RuleId.MOD_BW_120);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }
        if (side != BattleSide.DEFENDER) {
            return new Decider.DecideOutcome.Refused(new Rejection.DefensiveModuleDefenderOnly(RuleId.MOD_BW_120));
        }

        Player player = state.players().get(use.player());
        Integer owned = player.moduleCounts().get(ModuleType.DEFENSIVE);
        if (owned == null || owned <= 0) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.ModuleNotOwned(ModuleType.DEFENSIVE, RuleId.MOD_BW_120));
        }
        if (frame.defensiveModuleUsed()) {
            return new Decider.DecideOutcome.Refused(new Rejection.DefensiveModuleAlreadyUsed(RuleId.MOD_BW_120));
        }

        Rejection unitAIssue = ineligibleDefensiveModuleUnit(state, catalog, frame, use.player(), use.unitA());
        if (unitAIssue != null) {
            return new Decider.DecideOutcome.Refused(unitAIssue);
        }
        Rejection unitBIssue = ineligibleDefensiveModuleUnit(state, catalog, frame, use.player(), use.unitB());
        if (unitBIssue != null) {
            return new Decider.DecideOutcome.Refused(unitBIssue);
        }

        BattleQuery.UnitPosition posA = BattleQuery.positionOf(frame, use.unitA()).orElseThrow();
        BattleQuery.UnitPosition posB = BattleQuery.positionOf(frame, use.unitB()).orElseThrow();
        // One skirmish's front-line unit may switch with its own supporting unit.
        if (posA.skirmishIndex() == posB.skirmishIndex() && posA.frontLine() == posB.frontLine()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.DefensiveModuleUnitsMustDifferSkirmishes(RuleId.MOD_BW_120));
        }

        boolean broodWar = state.ruleset().broodWar();
        if (posB.frontLine()) {
            UnitDef attackerDef = UnitDefQuery.of(
                    catalog, broodWar, frame.skirmishes().get(posB.skirmishIndex()).attackerUnit().type());
            UnitDef movedDef = catalog.units().get(use.unitA().type());
            if (!CombatValueRules.canTarget(attackerDef, movedDef.type())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.DefensiveModuleTargetIneligible(use.unitA(), RuleId.BTL_BW_065));
            }
        }
        if (posA.frontLine()) {
            UnitDef attackerDef = UnitDefQuery.of(
                    catalog, broodWar, frame.skirmishes().get(posA.skirmishIndex()).attackerUnit().type());
            UnitDef movedDef = catalog.units().get(use.unitB().type());
            if (!CombatValueRules.canTarget(attackerDef, movedDef.type())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.DefensiveModuleTargetIneligible(use.unitB(), RuleId.BTL_BW_065));
            }
        }

        return new Decider.DecideOutcome.Decided(List.of(new Event.DefensiveModuleUnitsSwapped(
                use.order(), use.player(), use.unitA(), posA.skirmishIndex(), posA.frontLine(), use.unitB(),
                posB.skirmishIndex(), posB.frontLine())));
    }

    /**
     * {@code null} if {@code unit} is a legal {@code Command.UseDefensiveModule} candidate for
     * {@code controller}, else the {@code Rejection} explaining why not — mirrors {@code
     * decideAssignSupport}'s own owner/location check, plus {@code MOD-BW-120}'s Assist exclusion
     * and its "must be front-line or support already" requirement.
     */
    private static Rejection ineligibleDefensiveModuleUnit(
            GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId controller, UnitId unit) {
        Unit entity = state.units().get(unit);
        if (entity == null || !UnitQuery.controllerOf(entity).equals(controller)
                || !UnitLocationQuery.isInArea(entity, frame.planet(), frame.areaIndex())) {
            return new Rejection.UnitNotInContestedArea(unit, frame.planet(), frame.areaIndex(), RuleId.MOD_BW_120);
        }
        if (BattleQuery.hasAssist(catalog, unit)) {
            return new Rejection.UnitHasAssist(unit, RuleId.MOD_BW_120);
        }
        if (BattleQuery.positionOf(frame, unit).isEmpty()) {
            return new Rejection.UnitNotFrontLineOrSupport(unit, RuleId.MOD_BW_120);
        }
        return null;
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.BTL_BG_070} (Step 6) or {@code
     * RuleId.KEY_BG_050} (a Cancel replacement — {@code place.player()} named by the open
     * {@code Frame.BattleFrame.pending}'s own {@code awaitingCancelReplacement} instead):
     * {@code place.card()} must be a {@code CardDef.CombatCard.Standard} currently in his own hand;
     * the skirmish at {@code place.skirmishIndex()} must not already hold a standard card of his own
     * ({@code BattleQuery.hasStandardCard} — always true of a just-canceled slot). In the
     * replacement case, once every side owing one has replaced, Step 7 resolution of that skirmish
     * continues in this same call ({@link SkirmishResolutionDecider#fulfillCancelReplacement}).
     */
    static Decider.DecideOutcome decidePlaceStandardCard(GameState state, Catalog catalog, Command.PlaceStandardCard place) {
        BattleDecider.PlacementTurn turn = BattleDecider.cardPlacementTurn(
                state, place.order(), place.player(), place.skirmishIndex(), RuleId.BTL_BG_070);
        if (!(turn instanceof BattleDecider.PlacementTurn.Ready(Frame.BattleFrame frame, BattleSide side, boolean replacement))) {
            return ((BattleDecider.PlacementTurn.Refused) turn).outcome();
        }

        if (place.skirmishIndex() < 0 || place.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(place.skirmishIndex(), RuleId.CBT_BG_120));
        }
        Player player = state.players().get(place.player());
        if (!player.hand().contains(place.card())) {
            return new Decider.DecideOutcome.Refused(new Rejection.CardNotInHand(place.card(), RuleId.BTL_BG_070));
        }
        if (CombatCardQuery.asStandard(catalog, place.card()).isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.CardNotStandardCard(place.card(), RuleId.CBT_BG_120));
        }
        if (BattleQuery.hasStandardCard(frame, side, place.skirmishIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasStandardCard(place.skirmishIndex(), RuleId.CBT_BG_120));
        }
        Skirmish targetSkirmish = frame.skirmishes().get(place.skirmishIndex());
        if (usesOriginalOwnersCards(state, catalog, targetSkirmish, side)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.MindControlledUnitUsesOwnersDeck(place.skirmishIndex(), RuleId.KEY_BW_260));
        }
        Event.StandardCardPlaced placed = new Event.StandardCardPlaced(
                place.order(), place.player(), side, place.skirmishIndex(), place.card(),
                mustPlayFaceUp(state, catalog, frame, targetSkirmish, side));
        if (!replacement) {
            return new Decider.DecideOutcome.Decided(List.of(placed));
        }
        Skirmish effective = SkirmishResolutionDecider.withStandardCard(targetSkirmish, side, place.card(), false, placed.faceUp());
        return new Decider.DecideOutcome.Decided(SkirmishResolutionDecider.fulfillCancelReplacement(
                state, catalog, frame, place.order(), place.skirmishIndex(), side, placed, effective));
    }

    /**
     * {@code RuleId.CBT_BG_130} (Step 6): {@code place.player()} must be whichever side
     * {@code frame.awaiting()} currently names; {@code place.card()} must be a {@code
     * CardDef.CombatCard.Reinforcement} currently in his own hand; the skirmish at {@code
     * place.skirmishIndex()} must already hold a hand-placed standard card of his own (not one from
     * the deck, {@code RuleId.BTL_BG_080}, unless his front-line unit is mind-controlled and had no
     * other choice, {@code RuleId.KEY_BW_260}) and no reinforcement yet.
     */
    static Decider.DecideOutcome decidePlaceReinforcementCard(
            GameState state, Catalog catalog, Command.PlaceReinforcementCard place) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, place.order(), place.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_070);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

        if (place.skirmishIndex() < 0 || place.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(place.skirmishIndex(), RuleId.CBT_BG_130));
        }
        Player player = state.players().get(place.player());
        if (!player.hand().contains(place.card())) {
            return new Decider.DecideOutcome.Refused(new Rejection.CardNotInHand(place.card(), RuleId.BTL_BG_070));
        }
        if (CombatCardQuery.asReinforcement(catalog, place.card()).isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.CardNotReinforcementCard(place.card(), RuleId.CBT_BG_130));
        }
        Skirmish.CardPlacement existing = frame.skirmishes().get(place.skirmishIndex()).cardsOf(side);
        if (existing.standard().isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishStandardCardMissing(place.skirmishIndex(), RuleId.CBT_BG_130));
        }
        if (existing.standardFromDeck()
                && !isMindControlled(state, frame.skirmishes().get(place.skirmishIndex()), side)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishStandardCardFromDeck(place.skirmishIndex(), RuleId.BTL_BG_080));
        }
        if (existing.reinforcement().isPresent()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasReinforcementCard(place.skirmishIndex(), RuleId.CBT_BG_130));
        }
        Skirmish targetSkirmish = frame.skirmishes().get(place.skirmishIndex());
        return new Decider.DecideOutcome.Decided(List.of(new Event.ReinforcementCardPlaced(
                place.order(), place.player(), side, place.skirmishIndex(), place.card(),
                mustPlayFaceUp(state, catalog, frame, targetSkirmish, side))));
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120} (Step 6) or {@code
     * RuleId.KEY_BG_050} (a Cancel replacement — see {@link #decidePlaceStandardCard}'s own
     * dual-context Javadoc): the skirmish at {@code place.skirmishIndex()} must not already hold a
     * standard card of his own. Draws the top card of his own Combat deck, discarding and redrawing
     * every reinforcement in a row ({@code BTL-BG-120}'s singleton cascade) until a standard card
     * appears, reshuffling from his discard pile ({@code RCH-BG-080}) whenever the draw pile itself
     * runs out mid-cascade. {@code RCH-BG-080} gap-fix: refused up front via {@code
     * Rejection.NoStandardCombatCardRemaining} if no standard card exists anywhere in his combined
     * draw/discard pool, rather than reshuffling forever looking for one that isn't there.
     *
     * <p>{@code RuleId.KEY_BW_260} (Mind Control): "in battle a mind-controlled unit uses the top
     * card of its <em>original</em> owner's Combat deck" — when {@code side}'s own front-line unit
     * is mind-controlled, the deck actually drawn from (and redealt into) belongs to {@code
     * frontLine.id().owner()}, not {@code place.player()}. {@code place.player()} still names the
     * controller for every other purpose (it is still his turn to place a card in his own
     * skirmish) — only the deck identity changes, so {@code Event.CombatCardPlacedFromDeck.player()}
     * carries the deck owner, the one player whose {@code combatCardDrawPile}/{@code discardPile}
     * this event's own {@code Applier} fold actually updates. With no standard card left in either of
     * his piles, a random one of his hand is used ({@code Ambiguous_rules_HQ_revised.pdf}).
     *
     * <p>A reinforcement card still lying in the skirmish goes back to hand first ({@link
     * #withReinforcementTakenBack}), except in the replacement case, where it was played and
     * revealed with the canceled card.
     */
    static Decider.DecideOutcome decidePlaceCombatCardFromDeck(
            GameState state, Catalog catalog, Command.PlaceCombatCardFromDeck place) {
        BattleDecider.PlacementTurn turn = BattleDecider.cardPlacementTurn(
                state, place.order(), place.player(), place.skirmishIndex(), RuleId.BTL_BG_080);
        if (!(turn instanceof BattleDecider.PlacementTurn.Ready(Frame.BattleFrame frame, BattleSide side, boolean replacement))) {
            return ((BattleDecider.PlacementTurn.Refused) turn).outcome();
        }

        if (place.skirmishIndex() < 0 || place.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(place.skirmishIndex(), RuleId.BTL_BG_080));
        }
        if (BattleQuery.hasStandardCard(frame, side, place.skirmishIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasStandardCard(place.skirmishIndex(), RuleId.BTL_BG_080));
        }

        Skirmish targetSkirmish = frame.skirmishes().get(place.skirmishIndex());
        PlayerId deckOwner = deckOwner(state, targetSkirmish, side, place.player());

        Player player = state.players().get(deckOwner);
        List<CardId> drawPile = new ArrayList<>(player.combatCardDrawPile());
        List<CardId> discardPile = new ArrayList<>(player.discardPile());
        Rng rng = state.rng();
        CardId standard = null;
        boolean fromHand = false;
        if (!BattleDecider.anyStandardCardReachable(catalog, drawPile, discardPile)) {
            List<CardId> inHand = standardCardsInHand(catalog, player);
            if (inHand.isEmpty() || !isMindControlled(state, targetSkirmish, side)) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.NoStandardCombatCardRemaining(RuleId.RCH_BG_080));
            }
            BattleDecider.Shuffled<CardId> shuffled = BattleDecider.shuffle(rng, inHand);
            standard = shuffled.items().get(0);
            rng = shuffled.next();
            fromHand = true;
        }
        while (standard == null) {
            if (drawPile.isEmpty()) {
                BattleDecider.Shuffled<CardId> reshuffled = BattleDecider.shuffle(rng, discardPile);
                drawPile = new ArrayList<>(reshuffled.items());
                discardPile = new ArrayList<>();
                rng = reshuffled.next();
            }
            CardId drawn = drawPile.remove(0);
            if (CombatCardQuery.asStandard(catalog, drawn).isPresent()) {
                standard = drawn;
            } else {
                discardPile.add(drawn);
            }
        }
        Event.CombatCardPlacedFromDeck placed = new Event.CombatCardPlacedFromDeck(
                place.order(), deckOwner, side, place.skirmishIndex(), standard,
                TreePVector.from(drawPile), HashTreePSet.from(discardPile), rng,
                mustPlayFaceUp(state, catalog, frame, targetSkirmish, side), fromHand);
        if (!replacement) {
            return new Decider.DecideOutcome.Decided(withReinforcementTakenBack(
                    state, place.order(), place.player(), side, place.skirmishIndex(), targetSkirmish, placed));
        }
        Skirmish effective = SkirmishResolutionDecider.withStandardCard(targetSkirmish, side, standard, true, placed.faceUp());
        return new Decider.DecideOutcome.Decided(SkirmishResolutionDecider.fulfillCancelReplacement(
                state, catalog, frame, place.order(), place.skirmishIndex(), side, placed, effective));
    }

    /**
     * {@code RuleId.BTL_BG_080}: a card played from the deck can't have a reinforcement card from
     * hand. One left behind when its own standard card was taken back therefore returns to hand
     * before {@code fromDeck}, unless the front-line unit is mind-controlled ({@code
     * RuleId.KEY_BW_260}).
     */
    private static List<Event> withReinforcementTakenBack(
            GameState state, OrderId order, PlayerId player, BattleSide side, int skirmishIndex,
            Skirmish skirmish, Event fromDeck) {
        Optional<CardId> reinforcement = skirmish.cardsOf(side).reinforcement();
        if (reinforcement.isEmpty() || isMindControlled(state, skirmish, side)) {
            return List.of(fromDeck);
        }
        return List.of(
                new Event.CombatCardUnplaced(
                        order, player, side, skirmishIndex, CombatCardSlot.REINFORCEMENT, reinforcement.get()),
                fromDeck);
    }

    /**
     * {@code RuleId.KEY_BW_260}: whose Combat deck {@code controller} plays from in {@code
     * skirmish} — his own, or the original owner's of his mind-controlled front-line unit.
     */
    private static PlayerId deckOwner(GameState state, Skirmish skirmish, BattleSide side, PlayerId controller) {
        return isMindControlled(state, skirmish, side) ? frontLineOf(skirmish, side).owner() : controller;
    }

    /** {@code RuleId.KEY_BW_260}: whether {@code side}'s front-line unit in {@code skirmish} is mind-controlled. */
    private static boolean isMindControlled(GameState state, Skirmish skirmish, BattleSide side) {
        Unit frontLineUnit = state.units().get(frontLineOf(skirmish, side));
        return frontLineUnit != null && frontLineUnit.mindControlledBy().isPresent();
    }

    private static UnitId frontLineOf(Skirmish skirmish, BattleSide side) {
        return side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
    }

    /**
     * {@code RuleId.KEY_BW_260}: whether {@code side} must use a standard card of its mind-controlled
     * front-line unit's original owner. Should that player have none left at all, {@code side} plays
     * from its own hand, so that the battle can go on.
     */
    private static boolean usesOriginalOwnersCards(
            GameState state, Catalog catalog, Skirmish skirmish, BattleSide side) {
        if (!isMindControlled(state, skirmish, side)) {
            return false;
        }
        Player owner = state.players().get(frontLineOf(skirmish, side).owner());
        return BattleDecider.anyStandardCardReachable(
                catalog, owner.combatCardDrawPile(), List.copyOf(owner.discardPile()))
                || !standardCardsInHand(catalog, owner).isEmpty();
    }

    private static List<CardId> standardCardsInHand(Catalog catalog, Player player) {
        return player.hand().stream()
                .filter(card -> CombatCardQuery.asStandard(catalog, card).isPresent())
                .sorted(Comparator.comparingInt(CardId::index))
                .toList();
    }

    /**
     * (Adaptive Strategy) {@code EventCardEffect.OffersDrawTwoChooseOneFromDeck}'s own
     * "draw 2, look at them" half — legal only where an ordinary {@link
     * #decidePlaceCombatCardFromDeck} would be (the Cancel-replacement path, {@code
     * RuleId.KEY_BG_050}, is out of scope: Adaptive Strategy's own printed text is "when playing a
     * Combat card directly from your deck," the ordinary Step 6 action, not a Hallucination
     * replacement). Draws two standard cards via the same singleton reinforcement-skip cascade
     * {@link #decidePlaceCombatCardFromDeck} uses, run twice in a row, into {@code
     * Frame.BattleFrame.pendingAdaptiveDraw} — neither is placed yet. {@code RuleId.RCH_BG_080}
     * gap-fix: each of the two draws is refused via {@code Rejection.NoStandardCombatCardRemaining}
     * if no standard card is reachable in the then-current draw/discard pool at the moment that
     * draw starts — checked per draw, not once upfront, since finding the first candidate removes a
     * real standard card from the pool the second draw searches next.
     */
    static Decider.DecideOutcome decideUseAdaptiveStrategy(GameState state, Catalog catalog, Command.UseAdaptiveStrategy use) {
        BattleDecider.PlacementTurn turn = BattleDecider.cardPlacementTurn(
                state, use.order(), use.player(), use.skirmishIndex(), RuleId.BTL_BG_080);
        if (!(turn instanceof BattleDecider.PlacementTurn.Ready(Frame.BattleFrame frame, BattleSide side, boolean replacement))) {
            return ((BattleDecider.PlacementTurn.Refused) turn).outcome();
        }
        if (replacement) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.EventCardNotHeld(use.card(), RuleId.BTL_BG_080));
        }

        if (use.skirmishIndex() < 0 || use.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(use.skirmishIndex(), RuleId.BTL_BG_080));
        }
        if (BattleQuery.hasStandardCard(frame, side, use.skirmishIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasStandardCard(use.skirmishIndex(), RuleId.BTL_BG_080));
        }
        if (usesOriginalOwnersCards(state, catalog, frame.skirmishes().get(use.skirmishIndex()), side)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.MindControlledUnitUsesOwnersDeck(use.skirmishIndex(), RuleId.KEY_BW_260));
        }
        if (frame.pendingAdaptiveDraw().isPresent()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoAdaptiveStrategyChoicePending(RuleId.BTL_BG_080));
        }
        Optional<EventCardId> active = EventCardTurnQuery.activeStrategyCard(state, catalog, use.player());
        if (active.isEmpty() || !active.get().equals(use.card())
                || !holdsAdaptiveStrategy(state, catalog, use.player())) {
            return new Decider.DecideOutcome.Refused(new Rejection.EventCardNotHeld(use.card(), RuleId.BTL_BG_080));
        }

        Player player = state.players().get(use.player());
        List<CardId> drawPile = new ArrayList<>(player.combatCardDrawPile());
        List<CardId> discardPile = new ArrayList<>(player.discardPile());
        Rng rng = state.rng();
        CardId[] candidates = new CardId[2];
        for (int i = 0; i < 2; i++) {
            if (!BattleDecider.anyStandardCardReachable(catalog, drawPile, discardPile)) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.NoStandardCombatCardRemaining(RuleId.RCH_BG_080));
            }
            CardId standard = null;
            while (standard == null) {
                if (drawPile.isEmpty()) {
                    BattleDecider.Shuffled<CardId> reshuffled = BattleDecider.shuffle(rng, discardPile);
                    drawPile = new ArrayList<>(reshuffled.items());
                    discardPile = new ArrayList<>();
                    rng = reshuffled.next();
                }
                CardId drawnCard = drawPile.remove(0);
                if (CombatCardQuery.asStandard(catalog, drawnCard).isPresent()) {
                    standard = drawnCard;
                } else {
                    discardPile.add(drawnCard);
                }
            }
            candidates[i] = standard;
        }

        Event.AdaptiveStrategyCardsDrawn drawn = new Event.AdaptiveStrategyCardsDrawn(
                use.order(), use.player(), side, use.skirmishIndex(), use.card(), candidates[0], candidates[1],
                TreePVector.from(drawPile), HashTreePSet.from(discardPile), rng);
        return new Decider.DecideOutcome.Decided(withReinforcementTakenBack(
                state, use.order(), use.player(), side, use.skirmishIndex(),
                frame.skirmishes().get(use.skirmishIndex()), drawn));
    }

    /**
     * (Adaptive Strategy) {@code EventCardEffect.OffersDrawTwoChooseOneFromDeck}'s own
     * "choose 1 to play and 1 to discard" half: {@code choose.chosen()} must be one of {@code
     * Frame.BattleFrame.pendingAdaptiveDraw}'s own two candidates, open for {@code choose.player()}
     * 's own side at exactly {@code choose.skirmishIndex()}.
     */
    static Decider.DecideOutcome decideChooseAdaptiveStrategyCard(
            GameState state, Catalog catalog, Command.ChooseAdaptiveStrategyCard choose) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, choose.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        Optional<BattleSide> side = BattleDecider.sideOf(frame, choose.player());
        if (side.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotABattleParticipant(choose.player(), RuleId.BTL_BG_080));
        }
        Optional<AdaptiveStrategyDraw> pending = frame.pendingAdaptiveDraw();
        if (pending.isEmpty() || pending.get().side() != side.get()
                || pending.get().skirmishIndex() != choose.skirmishIndex()
                || !pending.get().isCandidate(choose.chosen())) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoAdaptiveStrategyChoicePending(RuleId.BTL_BG_080));
        }

        CardId discarded = pending.get().other(choose.chosen());
        Skirmish targetSkirmish = frame.skirmishes().get(choose.skirmishIndex());
        Event.AdaptiveStrategyCardChosen chosen = new Event.AdaptiveStrategyCardChosen(
                choose.order(), choose.player(), side.get(), choose.skirmishIndex(), choose.chosen(), discarded,
                mustPlayFaceUp(state, catalog, frame, targetSkirmish, side.get()));
        return new Decider.DecideOutcome.Decided(List.of(chosen));
    }

    /**
     * {@code RuleId.BTL_BG_070} (Step 6): {@code unplace.player()} must be whichever side
     * {@code frame.awaiting()} currently names; {@code unplace.slot()} of the skirmish at {@code
     * unplace.skirmishIndex()} must currently hold one of his own cards. A hand-placed card goes
     * back to his hand. A card from {@code Command.PlaceCombatCardFromDeck} ({@code
     * RuleId.BTL_BG_080}) goes back on top of the deck it came from, still unseen, so playing from
     * the deck again gives the same card; reinforcements discarded on the way to it stay
     * discarded. It is refused once a player has seen the card: played face-up, or possibly picked
     * with Adaptive Strategy — the placement doesn't record which deck cards were picked that way,
     * so holding that card commits all of them.
     */
    static Decider.DecideOutcome decideUnplaceCombatCard(
            GameState state, Catalog catalog, Command.UnplaceCombatCard unplace) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, unplace.order(), unplace.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_070);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

        if (unplace.skirmishIndex() < 0 || unplace.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(unplace.skirmishIndex(), RuleId.BTL_BG_070));
        }
        Skirmish skirmish = frame.skirmishes().get(unplace.skirmishIndex());
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        Optional<CardId> card = unplace.slot() == CombatCardSlot.STANDARD
                ? placement.standard() : placement.reinforcement();
        if (card.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.CombatCardSlotEmpty(
                    unplace.skirmishIndex(), unplace.slot(), RuleId.BTL_BG_070));
        }
        if (unplace.slot() == CombatCardSlot.STANDARD && placement.standardFromDeck()) {
            if (placement.faceUp() || holdsAdaptiveStrategy(state, catalog, unplace.player())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.CannotUnplaceCardPlayedFromDeck(unplace.skirmishIndex(), RuleId.BTL_BG_080));
            }
            return new Decider.DecideOutcome.Decided(List.of(new Event.CombatCardReturnedToDeck(
                    unplace.order(), deckOwner(state, skirmish, side, unplace.player()), side,
                    unplace.skirmishIndex(), card.get())));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.CombatCardUnplaced(
                unplace.order(), unplace.player(), side, unplace.skirmishIndex(), unplace.slot(), card.get())));
    }

    /** Whether {@code player}'s active Strategy card is Adaptive Strategy. */
    private static boolean holdsAdaptiveStrategy(GameState state, Catalog catalog, PlayerId player) {
        return EventCardTurnQuery.activeStrategyEffects(state, catalog, player).stream()
                .anyMatch(effect -> effect instanceof EventCardEffect.OffersDrawTwoChooseOneFromDeck);
    }

    /**
     * {@code RuleId.BTL_BG_070}/{@code RuleId.CBT_BG_120} (Step 6): {@code confirm.player()}
     * must be whichever side {@code frame.awaiting()} currently names; every one of his own
     * skirmishes must already hold a standard card ({@code BattleQuery.cardPlacementComplete}). The
     * attacker's confirmation hands {@code awaiting} to the defender; the defender's confirmation
     * closes Step 6 and opens {@code BattleStep.RESOLVE_SKIRMISHES}, with {@code
     * Command.ResolveSkirmish} next and no order-return tail. {@code frame.skirmishes()} can
     * genuinely be empty here (the defender had zero units in the contested area to begin with —
     * an undefended area entered under {@code MOB-BG-060}): {@code Decider}'s own auto-transition
     * loop's {@code BattleDecider.autoTransition} arm treats an empty skirmish list as vacuously
     * fully-resolved and concludes the battle on its very next iteration, the same as it would
     * after any genuinely last skirmish resolves.
     */
    static Decider.DecideOutcome decideConfirmCardPlacement(GameState state, Catalog catalog, Command.ConfirmCardPlacement confirm) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, confirm.order(), confirm.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_070);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

        if (!BattleQuery.cardPlacementComplete(frame, side)) {
            return new Decider.DecideOutcome.Refused(new Rejection.CardPlacementIncomplete(RuleId.CBT_BG_120));
        }

        // RuleId.BTL_BG_070, overridden by Ability.ForcesOpponentCardsFirstFaceUp: whichever
        // side placed first this Step 6 (ordinarily the attacker; the reconnaissance-user's own
        // opponent if Advanced Reconnaissance is active) confirming hands off to the other side;
        // the other side confirming closes Step 6.
        BattleSide firstSide = frame.mustPlayCardsFirstFaceUp().orElse(BattleSide.ATTACKER);
        if (side == firstSide) {
            BattleSide otherSide = firstSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
            return new Decider.DecideOutcome.Decided(
                    List.of(new Event.BattleSideAwaited(confirm.order(), otherSide)));
        }

        return new Decider.DecideOutcome.Decided(
                List.of(new Event.BattleStepAdvanced(BattleStep.RESOLVE_SKIRMISHES)));
    }

    /**
     * {@code true} once {@code side} must play its Combat cards face-up in {@code skirmish} — the
     * fact {@link Event.StandardCardPlaced}/{@link Event.ReinforcementCardPlaced}/{@link
     * Event.CombatCardPlacedFromDeck}'s own {@code faceUp} field carries so {@code EventRedactor}
     * never has to look at {@code Frame} state itself. Two independent sources, either sufficient:
     * (Advanced Reconnaissance) {@code side} is the open {@code
     * Frame.BattleFrame.mustPlayCardsFirstFaceUp}, a whole-battle grant; or (Parasite) {@code
     * side}'s opponent currently holds an {@code Ability.ForcesOpponentCardsFaceUpIfUnitPresent}
     * in his own play area, is this battle's defender, and has a matching unit (a Queen)
     * front-line or supporting in this one {@code skirmish} — read directly off {@code
     * playAreaAbilitiesFor} rather than a stored frame flag, since which skirmish(es) qualify can
     * change from one card placement to the next, unlike a whole-battle grant.
     */
    private static boolean mustPlayFaceUp(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        if (frame.mustPlayCardsFirstFaceUp().filter(s -> s == side).isPresent()) {
            return true;
        }
        BattleSide opposingSide = side == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        if (opposingSide != BattleSide.DEFENDER) {
            return false;
        }
        Set<UnitId> defenderSupport = SkirmishResolutionDecider.ownSupportingUnits(state, frame, skirmish, frame.defender());
        PVector<Ability> opposingPlayArea = SkirmishResolutionDecider.playAreaAbilitiesFor(state, catalog, frame, opposingSide);
        for (Ability ability : HookRegistry.at(HookPoint.CARD_PLAY_CONSTRAINTS, opposingPlayArea)) {
            // UnitIconSet.matches reads id/type plus (BW10.3) the live instance's own heroFrom —
            // the def half never differs under broodWarUnitOverlays() (SET-BW-008).
            if (ability instanceof Ability.ForcesOpponentCardsFaceUpIfUnitPresent forces
                    && (forces.requiredUnit().matches(catalog.units().get(skirmish.defenderUnit().type()),
                                state.units().get(skirmish.defenderUnit()))
                            || SkirmishResolutionDecider.anyUnitMatches(catalog, defenderSupport, forces.requiredUnit()))) {
                return true;
            }
        }
        return false;
    }
}
