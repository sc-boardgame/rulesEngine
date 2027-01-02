package engine.reduce.applier;

import static engine.UnitLossFixtures.hit;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.CatalogFixtures;
import engine.event.Event;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.ResourcePaymentQuery.LegalPaymentOutcome;
import engine.state.BattleOutcome;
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
import engine.state.GameStateFixtures;
import engine.state.GuardToken;
import engine.state.GuardTokenId;
import engine.state.Installation;
import engine.state.InstallationId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingBattleDecision;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.Skirmish;
import engine.state.TriggeredCollateralDamage;
import engine.state.TriggeredSplash;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code BTL-BG-010}/{@code 020}/{@code 040}/{@code RCH-BG-080} (M8.2, docs/plans/
 * m8-combat-core-plan.md): {@code Event.OrderTokenPlacedInBattle}/{@code BattleStepAdvanced}/
 * {@code CombatCardsDrawn}'s folds — the {@code Frame.BattleFrame} push and step advances that
 * replaced M7.3's stub. Mirrors {@code MobilizeApplierTest}'s own {@code Frame.MobilizeFrame}
 * coverage, which owned this job before the reshape. Also covers M8.3's {@code SkirmishPaired}/
 * {@code SkirmishUnpaired}/{@code BattleSideAwaited}/{@code SupportAssigned}/{@code
 * SupportUnassigned} folds, and M8.6's {@code BattleOutcomeDetermined}/{@code RetreatPending}/
 * {@code BattleConcluded} — the frame pop that replaced the deleted M8.2 placeholder {@code
 * BattleShortCircuited}.
 */
class BattleApplierTest {

    private static final UnitId ATTACKER_UNIT =
            new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId DEFENDER_UNIT =
            new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId SUPPORTING_UNIT =
            new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);

    /**
     * {@code RuleId.MOB_BG_010}/{@code MOB_BG_060}/{@code BTL_BG_020}: pushes {@code
     * Frame.BattleFrame} above whatever's on top, opened at {@code BattleStep.PLACE_ORDER_TOKEN}
     * — here the {@code Frame.MobilizeFrame} it always fires above, mirroring {@code
     * MobilizeApplierTest#mobilizationStartedPushesAFrameAboveTheExecutionFrame}.
     */
    @Test
    void orderTokenPlacedInBattlePushesAFrameAboveTheMobilizeFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(
                state,
                new Event.OrderTokenPlacedInBattle(
                        id, GameStateFixtures.PRIDEWATER, 0, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR));

        assertEquals(3, next.flow().stack().size());
        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(BattleStep.PLACE_ORDER_TOKEN, battleFrame.step());
        assertEquals(GameStateFixtures.KERRIGAN, battleFrame.attacker());
        assertEquals(GameStateFixtures.RAYNOR, battleFrame.defender());
        assertEquals(GameStateFixtures.PRIDEWATER, battleFrame.planet());
        assertEquals(0, battleFrame.areaIndex());
        assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(1));
        assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(2));
    }

    /**
     * {@code RuleId.BTL_BG_010}: installs the new step on the open {@code Frame.BattleFrame},
     * leaving every other field untouched — mirrors {@code ApplierTest}'s own {@code
     * BuildStepAdvanced}/{@code RegroupingStepAdvanced} fold tests.
     */
    @Test
    void battleStepAdvancedInstallsTheNewStep() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();

        GameState next = Applier.apply(state, new Event.BattleStepAdvanced(BattleStep.PLACE_COMBAT_CARDS));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(BattleStep.PLACE_COMBAT_CARDS, battleFrame.step());
        assertEquals(GameStateFixtures.KERRIGAN, battleFrame.attacker());
        assertEquals(GameStateFixtures.RAYNOR, battleFrame.defender());
        assertEquals(GameStateFixtures.PRIDEWATER, battleFrame.planet());
        assertEquals(0, battleFrame.areaIndex());
    }

    /**
     * {@code RuleId.BTL_BG_040}/{@code RuleId.RCH_BG_080}: installs {@code hand}/{@code
     * combatCardDrawPile}/{@code discardPile} verbatim onto the drawing player's {@link Player}
     * entity — independent of whether {@code decide} would ever legally produce this event
     * (docs/architecture.md §3.1).
     */
    @Test
    void combatCardsDrawnInstallsHandDrawPileAndDiscardPile() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        CardId inHand = new CardId(101);
        CardId inDrawPile = new CardId(102);
        CardId inDiscardPile = new CardId(103);

        GameState next = Applier.apply(
                state,
                new Event.CombatCardsDrawn(
                        GameStateFixtures.KERRIGAN,
                        HashTreePSet.singleton(inHand),
                        TreePVector.singleton(inDrawPile),
                        HashTreePSet.singleton(inDiscardPile),
                        state.rng()));

        Player kerrigan = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(HashTreePSet.singleton(inHand), kerrigan.hand());
        assertEquals(List.of(inDrawPile), kerrigan.combatCardDrawPile());
        assertEquals(HashTreePSet.singleton(inDiscardPile), kerrigan.discardPile());
    }

    /**
     * {@code RuleId.BTL_BG_320} (M8.6): pops the top-of-stack {@code Frame.BattleFrame}, restoring
     * the {@code Frame.MobilizeFrame} beneath it — independent of whether {@code decide} would
     * ever legally produce this event (docs/architecture.md §3.1).
     */
    @Test
    void battleConcludedPopsTheBattleFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(
                state,
                new Event.BattleConcluded(
                        order, GameStateFixtures.PRIDEWATER, 0, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR));

        assertEquals(2, next.flow().stack().size());
        assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(1));
    }

    /**
     * {@code RuleId.BTL_BG_260}…{@code 290} (M8.6): a genuine no-op fold — {@code decide} already
     * classified the outcome purely from state this class already had.
     */
    @Test
    void battleOutcomeDeterminedIsANoOp() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(
                state, new Event.BattleOutcomeDetermined(order, BattleOutcome.ATTACKER_WINS));

        assertEquals(state, next);
    }

    /** {@code RuleId.KEY_BG_100} (M9.6): {@code BTL-BG-290}'s Assist exception is just another no-op-fold outcome value. */
    @Test
    void battleOutcomeDeterminedIsANoOpForTheAssistExceptionToo() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(
                state, new Event.BattleOutcomeDetermined(order, BattleOutcome.ATTACKER_WINS_BY_DEFENDER_ASSIST));

        assertEquals(state, next);
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290} (M8.6): installs {@code
     * PendingBattleDecision.Retreat(side, requiredCount)} as the open {@code
     * Frame.BattleFrame.pending}.
     */
    @Test
    void retreatPendingInstallsThePendingRetreat() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.RetreatPending(order, BattleSide.ATTACKER, 2));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(
                Optional.of(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 2)), battleFrame.pendingRetreat());
    }

    /** {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310}: installs the choice of which excess units are lost. */
    @Test
    void excessUnitLossPendingInstallsThePendingChoice() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.ExcessUnitLossPending(order, BattleSide.ATTACKER, 2));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(Optional.of(new PendingBattleDecision.ExcessUnitLoss(BattleSide.ATTACKER, 2)),
                battleFrame.pendingExcessUnitLoss());
    }

    /**
     * {@code RuleId.KEY_BG_100} (M9.6, {@code BTL-BG-290}'s exception): the same fold, but for the
     * defender's own retreat obligation — {@code PendingBattleDecision.Retreat} was already generic
     * over {@code BattleSide} since M8.6, so this is the same code path proven with the other side.
     */
    @Test
    void retreatPendingInstallsThePendingRetreatForTheDefenderToo() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.RetreatPending(order, BattleSide.DEFENDER, 1));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(
                Optional.of(new PendingBattleDecision.Retreat(BattleSide.DEFENDER, 1)), battleFrame.pendingRetreat());
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15): installs {@code PendingBattleDecision
     * .InstallationSwapOffer(holder)} as the open {@code Frame.BattleFrame.pending} — mirrors
     * {@link #retreatPendingInstallsThePendingRetreat}.
     */
    @Test
    void installationSwapOfferAwaitedInstallsThePendingOffer() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.InstallationSwapOfferAwaited(order, BattleSide.ATTACKER));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(
                Optional.of(new PendingBattleDecision.InstallationSwapOffer(BattleSide.ATTACKER)),
                battleFrame.pendingInstallationSwapOffer());
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15): clears the open {@code Frame.BattleFrame.pending} back
     * to empty — this event's own Javadoc explains why the fold must do this itself, unlike {@code
     * Event.RechargeChoiceResolved}'s no-op sibling.
     */
    @Test
    void installationSwapOfferResolvedClearsThePendingOffer() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState withOffer =
                Applier.apply(state, new Event.InstallationSwapOfferAwaited(order, BattleSide.ATTACKER));

        GameState next =
                Applier.apply(withOffer, new Event.InstallationSwapOfferResolved(order, BattleSide.ATTACKER));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(Optional.empty(), battleFrame.pending());
    }

    /**
     * {@code RuleId.INST_BW_050}/{@code RuleId.UNIT_BG_050} (BW9.15): installs the new {@code
     * Installation} into {@code state.installations()} — the swap's own destroyed-base half folds
     * separately via {@code Event.BaseDestroyed}'s own ordinary path.
     */
    @Test
    void installationSwapUsedInstallsTheNewInstallation() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        InstallationId installationId =
                new InstallationId(GameStateFixtures.KERRIGAN, CatalogFixtures.INFESTED_COMMAND_CENTER, 0);

        GameState next = Applier.apply(
                state,
                new Event.InstallationSwapUsed(
                        GameStateFixtures.KERRIGAN, installationId, GameStateFixtures.PRIDEWATER, 0));

        assertEquals(
                new Installation(installationId, GameStateFixtures.PRIDEWATER, 0),
                next.installations().get(installationId));
    }

    /**
     * {@code RuleId.CBT_BG_040} (M8.3): appends a fresh {@code Skirmish(attackerUnit, defenderUnit)}
     * to the open {@code Frame.BattleFrame.skirmishes}, leaving every other field untouched.
     */
    @Test
    void skirmishPairedAppendsANewSkirmish() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(List.of(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)), battleFrame.skirmishes());
        assertEquals(BattleStep.ESTABLISH_SKIRMISHES, battleFrame.step());
    }

    /** {@code RuleId.CBT_BG_040} (M8.3): removes the skirmish at the given index, addressed positionally. */
    @Test
    void skirmishUnpairedRemovesTheSkirmishAtItsIndex() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));

        GameState next = Applier.apply(paired, new Event.SkirmishUnpaired(order, 0));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(List.of(), battleFrame.skirmishes());
    }

    /** {@code RuleId.BTL_BG_060} (M8.3): installs the awaited side, independent of the previous value. */
    @Test
    void battleSideAwaitedInstallsTheAwaitedSide() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.BattleSideAwaited(order, BattleSide.ATTACKER));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(Optional.of(BattleSide.ATTACKER), battleFrame.awaiting());
    }

    /**
     * {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_090} (M8.3): adds the supporting unit to the
     * named skirmish's own {@code supportingUnits}, leaving its front-line pairing untouched.
     */
    @Test
    void supportAssignedAddsToTheSkirmishsSupportingUnits() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));

        GameState next = Applier.apply(paired, new Event.SupportAssigned(order, SUPPORTING_UNIT, 0));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        Skirmish skirmish = battleFrame.skirmishes().get(0);
        assertEquals(ATTACKER_UNIT, skirmish.attackerUnit());
        assertEquals(DEFENDER_UNIT, skirmish.defenderUnit());
        assertEquals(HashTreePSet.singleton(SUPPORTING_UNIT), skirmish.supportingUnits());
    }

    /** {@code RuleId.CBT_BG_090} (M8.3): removes the supporting unit from the named skirmish's own {@code supportingUnits}. */
    @Test
    void supportUnassignedRemovesFromTheSkirmishsSupportingUnits() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        GameState assigned = Applier.apply(paired, new Event.SupportAssigned(order, SUPPORTING_UNIT, 0));

        GameState next = Applier.apply(assigned, new Event.SupportUnassigned(order, SUPPORTING_UNIT, 0));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(HashTreePSet.empty(), battleFrame.skirmishes().get(0).supportingUnits());
    }

    /**
     * {@code RuleId.CBT_BG_120} (M8.4): installs {@code event.card()} as the attacker's own
     * standard card in the named skirmish, and removes it from {@code event.player()}'s hand —
     * {@code GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen}'s Kerrigan already
     * holds {@code CatalogFixtures.COMBAT_CARD_1} in hand (a real {@code
     * CardDef.CombatCard.Standard}).
     */
    @Test
    void standardCardPlacedInstallsTheCardAndRemovesItFromHand() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));

        GameState next = Applier.apply(
                paired,
                new Event.StandardCardPlaced(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, CatalogFixtures.COMBAT_CARD_1, false));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        Skirmish skirmish = battleFrame.skirmishes().get(0);
        assertEquals(Optional.of(CatalogFixtures.COMBAT_CARD_1), skirmish.attackerCards().standard());
        assertEquals(Optional.empty(), skirmish.attackerCards().reinforcement());
        assertEquals(Skirmish.CardPlacement.empty(), skirmish.defenderCards());
        assertEquals(false, next.players().get(GameStateFixtures.KERRIGAN).hand().contains(CatalogFixtures.COMBAT_CARD_1));
    }

    /**
     * (post-M11.6 gap-fix): installs {@code event.faceUp()} onto the resulting {@code
     * Skirmish.CardPlacement} — the fact a client needs to tell "still secret" from "already known
     * to my opponent" (Advanced Reconnaissance/Parasite), never re-derived here (apply is a
     * mechanical fold of what the event already carries).
     */
    @Test
    void standardCardPlacedInstallsFaceUpWhenTheEventCarriesIt() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));

        GameState next = Applier.apply(
                paired,
                new Event.StandardCardPlaced(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, CatalogFixtures.COMBAT_CARD_1, true));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertTrue(battleFrame.skirmishes().get(0).attackerCards().faceUp());
    }

    /**
     * {@code RuleId.CBT_BG_130} (M8.4): installs {@code event.card()} as the named side's own
     * reinforcement card, leaving its own already-placed standard card untouched, and removes it
     * from {@code event.player()}'s hand.
     */
    @Test
    void reinforcementCardPlacedInstallsTheCardAlongsideAnExistingStandardAndRemovesItFromHand() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        GameState standardPlaced = Applier.apply(
                paired,
                new Event.StandardCardPlaced(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, CatalogFixtures.COMBAT_CARD_1, false));
        CardId reinforcement = new CardId(9001);
        GameState withReinforcementInHand = withHand(standardPlaced, GameStateFixtures.KERRIGAN, HashTreePSet.singleton(reinforcement));

        GameState next = Applier.apply(
                withReinforcementInHand,
                new Event.ReinforcementCardPlaced(order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, reinforcement, false));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        Skirmish.CardPlacement placement = battleFrame.skirmishes().get(0).attackerCards();
        assertEquals(Optional.of(CatalogFixtures.COMBAT_CARD_1), placement.standard());
        assertEquals(Optional.of(reinforcement), placement.reinforcement());
        assertEquals(false, next.players().get(GameStateFixtures.KERRIGAN).hand().contains(reinforcement));
    }

    /**
     * (post-M11.6 gap-fix): a reinforcement placement's own {@code event.faceUp()} governs the
     * whole {@code CardPlacement} — installed fresh, not carried over from the standard card's
     * placement (both are recomputed identically within Step 6, since front-line/support is fixed
     * by then, but {@code apply} always installs what the event in hand actually carries).
     */
    @Test
    void reinforcementCardPlacedInstallsFaceUpWhenTheEventCarriesIt() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        GameState standardPlaced = Applier.apply(
                paired,
                new Event.StandardCardPlaced(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, CatalogFixtures.COMBAT_CARD_1, false));
        CardId reinforcement = new CardId(9006);
        GameState withReinforcementInHand = withHand(standardPlaced, GameStateFixtures.KERRIGAN, HashTreePSet.singleton(reinforcement));

        GameState next = Applier.apply(
                withReinforcementInHand,
                new Event.ReinforcementCardPlaced(order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, reinforcement, true));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertTrue(battleFrame.skirmishes().get(0).attackerCards().faceUp());
    }

    /**
     * {@code RuleId.BTL_BG_070} (M8.4): clears the named slot of the named side's own card
     * placement, and returns the card to {@code event.player()}'s hand.
     */
    @Test
    void combatCardUnplacedClearsTheSlotAndReturnsTheCardToHand() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        GameState standardPlaced = Applier.apply(
                paired,
                new Event.StandardCardPlaced(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, CatalogFixtures.COMBAT_CARD_1, false));

        GameState next = Applier.apply(
                standardPlaced,
                new Event.CombatCardUnplaced(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, CombatCardSlot.STANDARD,
                        CatalogFixtures.COMBAT_CARD_1));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(Skirmish.CardPlacement.empty(), battleFrame.skirmishes().get(0).attackerCards());
        assertTrue(next.players().get(GameStateFixtures.KERRIGAN).hand().contains(CatalogFixtures.COMBAT_CARD_1));
    }

    /**
     * (post-M11.6 gap-fix): clearing the reinforcement slot doesn't reset the side's own {@code
     * faceUp} fact — the standard card left standing in the other slot is still under whatever
     * forcing condition put it there, unaffected by pulling the reinforcement back to hand.
     */
    @Test
    void combatCardUnplacedCarriesOverFaceUpWhenAnotherSlotRemains() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        GameState standardPlaced = Applier.apply(
                paired,
                new Event.StandardCardPlaced(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, CatalogFixtures.COMBAT_CARD_1, true));
        CardId reinforcement = new CardId(9007);
        GameState withReinforcementInHand = withHand(standardPlaced, GameStateFixtures.KERRIGAN, HashTreePSet.singleton(reinforcement));
        GameState reinforcementPlaced = Applier.apply(
                withReinforcementInHand,
                new Event.ReinforcementCardPlaced(order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, reinforcement, true));

        GameState next = Applier.apply(
                reinforcementPlaced,
                new Event.CombatCardUnplaced(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, CombatCardSlot.REINFORCEMENT,
                        reinforcement));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        Skirmish.CardPlacement placement = battleFrame.skirmishes().get(0).attackerCards();
        assertEquals(Optional.of(CatalogFixtures.COMBAT_CARD_1), placement.standard());
        assertEquals(Optional.empty(), placement.reinforcement());
        assertTrue(placement.faceUp());
    }

    /** {@code RuleId.BTL_BG_080}: a deck-played card goes back on top of the draw pile, not to the hand. */
    @Test
    void combatCardReturnedToDeckClearsTheSlotAndPutsTheCardOnTopOfTheDrawPile() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        CardId card = new CardId(9002);
        CardId below = new CardId(9003);
        CardId discarded = new CardId(9004);
        GameState placed = Applier.apply(
                paired,
                new Event.CombatCardPlacedFromDeck(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, card,
                        TreePVector.singleton(below), HashTreePSet.singleton(discarded), state.rng(), false));

        GameState next = Applier.apply(
                placed,
                new Event.CombatCardReturnedToDeck(order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, card));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(Skirmish.CardPlacement.empty(), battleFrame.skirmishes().get(0).attackerCards());
        Player before = placed.players().get(GameStateFixtures.KERRIGAN);
        Player kerrigan = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(List.of(card, below), kerrigan.combatCardDrawPile());
        assertEquals(HashTreePSet.singleton(discarded), kerrigan.discardPile());
        assertEquals(before.hand(), kerrigan.hand());
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120} (M8.4): installs {@code
     * event.standardCard()} marked as played from the deck, and installs {@code event.player()}'s
     * post-cascade hand/draw pile/discard pile verbatim — {@code decide} already computed all of
     * it.
     */
    @Test
    void combatCardPlacedFromDeckInstallsTheStandardCardAndThePostCascadePiles() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        CardId standardCard = new CardId(9002);
        CardId remainingInPile = new CardId(9003);
        CardId discardedReinforcement = new CardId(9004);

        GameState next = Applier.apply(
                paired,
                new Event.CombatCardPlacedFromDeck(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, standardCard,
                        TreePVector.singleton(remainingInPile), HashTreePSet.singleton(discardedReinforcement),
                        state.rng(), false));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        Skirmish.CardPlacement placement = battleFrame.skirmishes().get(0).attackerCards();
        assertEquals(Optional.of(standardCard), placement.standard());
        assertTrue(placement.standardFromDeck());
        Player kerrigan = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(List.of(remainingInPile), kerrigan.combatCardDrawPile());
        assertEquals(HashTreePSet.singleton(discardedReinforcement), kerrigan.discardPile());
    }

    /** {@code RuleId.KEY_BW_260}: a mind-controlled unit's card that came from its owner's hand leaves that hand. */
    @Test
    void combatCardPlacedFromDeckTakesTheCardOutOfTheHandWhenTheEventSaysSo() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        Player before = paired.players().get(GameStateFixtures.KERRIGAN);
        CardId fromHand = before.hand().iterator().next();

        GameState next = Applier.apply(paired, new Event.CombatCardPlacedFromDeck(
                order, GameStateFixtures.KERRIGAN, BattleSide.DEFENDER, 0, fromHand,
                before.combatCardDrawPile(), before.discardPile(), state.rng(), false, true));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(Optional.of(fromHand), battleFrame.skirmishes().get(0).defenderCards().standard());
        assertEquals(before.hand().minus(fromHand), next.players().get(GameStateFixtures.KERRIGAN).hand());
    }

    /** (post-M11.6 gap-fix): same {@code faceUp} installation as {@link #standardCardPlacedInstallsFaceUpWhenTheEventCarriesIt}, off a deck-drawn standard. */
    @Test
    void combatCardPlacedFromDeckInstallsFaceUpWhenTheEventCarriesIt() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        CardId standardCard = new CardId(9008);

        GameState next = Applier.apply(
                paired,
                new Event.CombatCardPlacedFromDeck(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, standardCard,
                        TreePVector.empty(), HashTreePSet.empty(), state.rng(), true));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertTrue(battleFrame.skirmishes().get(0).attackerCards().faceUp());
    }

    // -- M9.3: KEY-BG-050 Cancel, BTL-BG-210 end-of-Destroy-Units --

    /**
     * {@code RuleId.KEY_BG_050}: clears the named slot of the named side's own card placement — the
     * same fold {@link #combatCardUnplacedClearsTheSlotAndReturnsTheCardToHand} uses — but sends the
     * card straight to its owner's discard pile instead of back to his hand.
     */
    @Test
    void combatCardCanceledClearsTheSlotAndDiscardsTheCard() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        GameState standardPlaced = Applier.apply(
                paired,
                new Event.StandardCardPlaced(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, CatalogFixtures.COMBAT_CARD_1, false));

        GameState next = Applier.apply(
                standardPlaced,
                new Event.CombatCardCanceled(
                        order, 0, BattleSide.ATTACKER, CombatCardSlot.STANDARD, CatalogFixtures.COMBAT_CARD_1));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(Skirmish.CardPlacement.empty(), battleFrame.skirmishes().get(0).attackerCards());
        Player kerrigan = next.players().get(GameStateFixtures.KERRIGAN);
        assertTrue(kerrigan.discardPile().contains(CatalogFixtures.COMBAT_CARD_1));
        assertEquals(false, kerrigan.hand().contains(CatalogFixtures.COMBAT_CARD_1), "not returned to hand — KEY-BG-050 discards it");
    }

    /** (post-M11.6 gap-fix): mirrors {@link #combatCardUnplacedCarriesOverFaceUpWhenAnotherSlotRemains} for a Cancel's own slot-clearing fold. */
    @Test
    void combatCardCanceledCarriesOverFaceUpWhenAnotherSlotRemains() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState paired = Applier.apply(state, new Event.SkirmishPaired(order, ATTACKER_UNIT, DEFENDER_UNIT));
        GameState standardPlaced = Applier.apply(
                paired,
                new Event.StandardCardPlaced(
                        order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, CatalogFixtures.COMBAT_CARD_1, true));
        CardId reinforcement = new CardId(9009);
        GameState withReinforcementInHand = withHand(standardPlaced, GameStateFixtures.KERRIGAN, HashTreePSet.singleton(reinforcement));
        GameState reinforcementPlaced = Applier.apply(
                withReinforcementInHand,
                new Event.ReinforcementCardPlaced(order, GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, reinforcement, true));

        GameState next = Applier.apply(
                reinforcementPlaced,
                new Event.CombatCardCanceled(order, 0, BattleSide.ATTACKER, CombatCardSlot.REINFORCEMENT, reinforcement));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        Skirmish.CardPlacement placement = battleFrame.skirmishes().get(0).attackerCards();
        assertEquals(Optional.of(CatalogFixtures.COMBAT_CARD_1), placement.standard());
        assertTrue(placement.faceUp());
    }

    /** {@code RuleId.KEY_BG_050}: installs {@code awaitingCancelReplacement} on a fresh {@code PendingBattleDecision.SkirmishResolution} as the open {@code Frame.BattleFrame.pending}. */
    @Test
    void cancelReplacementAwaitedInstallsThePendingReplacement() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(
                state, new Event.CancelReplacementAwaited(order, 0, HashTreePSet.singleton(BattleSide.DEFENDER)));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(HashTreePSet.singleton(BattleSide.DEFENDER),
                battleFrame.resolvingSkirmish().orElseThrow().awaitingCancelReplacement());
        assertEquals(0, battleFrame.resolvingSkirmish().orElseThrow().skirmishIndex());
    }

    /**
     * {@code RuleId.KEY_BG_050}: narrows {@code pending}'s own {@code awaitingCancelReplacement} by
     * the fulfilling side down to empty — {@code pending} itself stays present (this skirmish's
     * resolution isn't over just because Cancel's own replacement is settled; only {@code
     * Event.SkirmishResolved} clears the whole cursor).
     */
    @Test
    void cancelReplacementFulfilledNarrowsThenClearsThePendingReplacement() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        PSet<BattleSide> both = HashTreePSet.<BattleSide>empty().plus(BattleSide.ATTACKER).plus(BattleSide.DEFENDER);
        GameState awaited = Applier.apply(state, new Event.CancelReplacementAwaited(order, 0, both));

        GameState afterOne = Applier.apply(awaited, new Event.CancelReplacementFulfilled(order, 0, BattleSide.DEFENDER));

        Frame.BattleFrame afterOneFrame = assertInstanceOf(Frame.BattleFrame.class, afterOne.flow().stack().get(0));
        assertEquals(HashTreePSet.singleton(BattleSide.ATTACKER),
                afterOneFrame.resolvingSkirmish().orElseThrow().awaitingCancelReplacement());

        GameState afterBoth = Applier.apply(afterOne, new Event.CancelReplacementFulfilled(order, 0, BattleSide.ATTACKER));

        Frame.BattleFrame afterBothFrame = assertInstanceOf(Frame.BattleFrame.class, afterBoth.flow().stack().get(0));
        assertEquals(HashTreePSet.empty(), afterBothFrame.resolvingSkirmish().orElseThrow().awaitingCancelReplacement());
    }

    /** {@code BTL-BG-210}: installs {@code awaitingAbilityChoice} on a fresh {@code PendingBattleDecision.SkirmishResolution} as the open {@code Frame.BattleFrame.pending}. */
    @Test
    void endOfDestroyUnitsCasualtyAwaitedInstallsThePendingChoice() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(
                state, new Event.EndOfDestroyUnitsCasualtyAwaited(order, 0, BattleSide.ATTACKER, 2));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(
                Optional.of(new PendingBattleDecision.AbilityPause(
                        PendingBattleDecision.AbilityPause.Kind.SPAWN_BROODLING, BattleSide.ATTACKER, 2)),
                battleFrame.resolvingSkirmish().orElseThrow().awaitingAbilityChoice(),
                "the event's own abilityIndex is installed verbatim — the resume position, not a re-derived 0");
        assertEquals(0, battleFrame.resolvingSkirmish().orElseThrow().skirmishIndex());
    }

    /**
     * F13/D4: the other ability pauses fold into the same single slot,
     * each tagged with its own {@code Kind} — the fact {@code
     * engine.reduce.decider.SkirmishResolutionDecider} reads to know which command settles the pause
     * and which stage to resume at, and {@code engine.LegalCommandGenerator} reads to know which
     * command to offer.
     */
    @Test
    void eachAbilityPauseEventInstallsItsOwnKind() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        assertEquals(
                Optional.of(new PendingBattleDecision.AbilityPause(
                        PendingBattleDecision.AbilityPause.Kind.FORCED_DESTROY, BattleSide.ATTACKER, 0)),
                pendingAbilityPause(Applier.apply(
                        state, new Event.ForcedDestroyChoiceAwaited(order, 0, BattleSide.ATTACKER, 0))));
        assertEquals(
                Optional.of(new PendingBattleDecision.AbilityPause(
                        PendingBattleDecision.AbilityPause.Kind.PRE_VALUE_FORCED_DESTROY, BattleSide.ATTACKER, 3)),
                pendingAbilityPause(Applier.apply(
                        state, new Event.PreValueForcedDestroyChoiceAwaited(order, 0, BattleSide.ATTACKER, 3))));
    }

    /**
     * D2: a second ability pause <em>replaces</em> the first rather than sitting alongside it. The
     * three per-keyword {@code Optional<BattleSide>} facets this slot replaced were only ever
     * written, never cleared, so a discharged Spawn Broodling stayed "pending" while the next
     * ability's own facet was set — and {@code engine.LegalCommandGenerator}, gating on bare facet
     * presence, went on offering the answered command. One slot makes that state unrepresentable.
     */
    @Test
    void asecondAbilityPauseReplacesTheFirst() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState afterSpawnBroodling = Applier.apply(
                state, new Event.EndOfDestroyUnitsCasualtyAwaited(order, 0, BattleSide.ATTACKER, 0));

        GameState afterForcedDestroy = Applier.apply(
                afterSpawnBroodling, new Event.ForcedDestroyChoiceAwaited(order, 0, BattleSide.ATTACKER, 1));

        assertEquals(
                Optional.of(new PendingBattleDecision.AbilityPause(
                        PendingBattleDecision.AbilityPause.Kind.FORCED_DESTROY, BattleSide.ATTACKER, 1)),
                pendingAbilityPause(afterForcedDestroy),
                "the Spawn Broodling pause is gone, not carried alongside");
    }

    /**
     * {@code RuleId.KEY_BW_240}: {@code Event.CollateralDamageTriggered} appends to the battle's
     * Collateral Damage queue without parking the skirmish, and {@code
     * Event.CollateralDamageResolved} removes exactly that one entry again.
     */
    @Test
    void collateralDamageTriggeredAppendsAndResolvedRemovesTheEntry() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        TriggeredCollateralDamage first = new TriggeredCollateralDamage(0, BattleSide.DEFENDER);
        TriggeredCollateralDamage second = new TriggeredCollateralDamage(1, BattleSide.ATTACKER);

        GameState triggered = Applier.applyAll(state, List.of(
                new Event.CollateralDamageTriggered(order, first),
                new Event.CollateralDamageTriggered(order, second)));

        Frame.BattleFrame triggeredFrame = (Frame.BattleFrame) triggered.flow().stack().get(0);
        assertEquals(TreePVector.from(List.of(first, second)), triggeredFrame.triggeredCollateralDamage());
        assertEquals(
                ((Frame.BattleFrame) state.flow().stack().get(0)).pending(), triggeredFrame.pending(),
                "a trigger never parks the skirmish");

        GameState resolved = Applier.apply(triggered, new Event.CollateralDamageResolved(order, first));

        assertEquals(
                TreePVector.singleton(second),
                ((Frame.BattleFrame) resolved.flow().stack().get(0)).triggeredCollateralDamage());
    }

    /**
     * D2's Recharge half: {@code Event.RechargeChoiceResolved}'s own fold clears {@code
     * awaitingRechargeChoice}. It used to be a deliberate no-op, on the reasoning that a later event
     * in the same {@code decide} call always overwrites the facet — true of the call's end state,
     * but not of the state between the two folds, which {@code engine.LegalCommandGenerator} is free
     * to read.
     */
    @Test
    void rechargeChoiceResolvedClearsTheAwaitingRechargeFacet() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState awaiting = Applier.apply(state, new Event.RechargeChoiceAwaited(
                order, 0, BattleSide.ATTACKER, CombatCardSlot.STANDARD, new CardId(9601), new CardId(9602)));
        Frame.BattleFrame awaitingFrame = assertInstanceOf(Frame.BattleFrame.class, awaiting.flow().stack().get(0));
        assertEquals(Optional.of(BattleSide.ATTACKER),
                awaitingFrame.resolvingSkirmish().orElseThrow().awaitingRechargeChoice(),
                "fixture sanity: the facet is populated before the choice resolves");

        GameState next = Applier.apply(awaiting, new Event.RechargeChoiceResolved(order, 0, BattleSide.ATTACKER));

        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(Optional.empty(), frame.resolvingSkirmish().orElseThrow().awaitingRechargeChoice());
    }

    /** The open skirmish resolution's {@code awaitingAbilityChoice} — the four ability-pause fold tests' shared read. */
    private static Optional<PendingBattleDecision.AbilityPause> pendingAbilityPause(GameState state) {
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0));
        return frame.resolvingSkirmish().orElseThrow().awaitingAbilityChoice();
    }

    /**
     * {@code RuleId.KEY_BG_020} (M9.4): installs {@code awaitingCloakWithdrawal} on the open {@code
     * Frame.BattleFrame.pending}'s own {@code PendingBattleDecision.SkirmishResolution} — a fresh
     * cursor for the skirmish's first cloak-withdrawal pause, or one more entry merged into an
     * existing cursor if the other side already owes a decision for the same skirmish (both front
     * lines destroying each other, both cloaked).
     */
    @Test
    void cloakWithdrawalAwaitedMergesIntoThePendingWithdrawal() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState afterFirst = Applier.apply(
                state, new Event.CloakWithdrawalAwaited(order, 0, BattleSide.DEFENDER, DEFENDER_UNIT));

        Frame.BattleFrame afterFirstFrame = assertInstanceOf(Frame.BattleFrame.class, afterFirst.flow().stack().get(0));
        assertEquals(
                HashTreePMap.singleton(BattleSide.DEFENDER, DEFENDER_UNIT),
                afterFirstFrame.resolvingSkirmish().orElseThrow().awaitingCloakWithdrawal());

        GameState afterBoth = Applier.apply(
                afterFirst, new Event.CloakWithdrawalAwaited(order, 0, BattleSide.ATTACKER, ATTACKER_UNIT));

        Frame.BattleFrame afterBothFrame = assertInstanceOf(Frame.BattleFrame.class, afterBoth.flow().stack().get(0));
        assertEquals(
                HashTreePMap.<BattleSide, UnitId>singleton(BattleSide.DEFENDER, DEFENDER_UNIT)
                        .plus(BattleSide.ATTACKER, ATTACKER_UNIT),
                afterBothFrame.resolvingSkirmish().orElseThrow().awaitingCloakWithdrawal());
    }

    /**
     * {@code RuleId.KEY_BG_020} (M9.4): narrows {@code pending}'s own {@code
     * awaitingCloakWithdrawal} by the resolving side down to empty — {@code pending} itself stays
     * present, mirrors {@link #cancelReplacementFulfilledNarrowsThenClearsThePendingReplacement}
     * exactly.
     */
    @Test
    void cloakWithdrawalResolvedNarrowsThenClearsThePendingWithdrawal() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState awaited = Applier.apply(
                state, new Event.CloakWithdrawalAwaited(order, 0, BattleSide.DEFENDER, DEFENDER_UNIT));
        GameState bothAwaited = Applier.apply(
                awaited, new Event.CloakWithdrawalAwaited(order, 0, BattleSide.ATTACKER, ATTACKER_UNIT));

        GameState afterOne = Applier.apply(bothAwaited, new Event.CloakWithdrawalResolved(order, 0, BattleSide.DEFENDER));

        Frame.BattleFrame afterOneFrame = assertInstanceOf(Frame.BattleFrame.class, afterOne.flow().stack().get(0));
        assertEquals(
                HashTreePMap.singleton(BattleSide.ATTACKER, ATTACKER_UNIT),
                afterOneFrame.resolvingSkirmish().orElseThrow().awaitingCloakWithdrawal());

        GameState afterBoth = Applier.apply(afterOne, new Event.CloakWithdrawalResolved(order, 0, BattleSide.ATTACKER));

        Frame.BattleFrame afterBothFrame = assertInstanceOf(Frame.BattleFrame.class, afterBoth.flow().stack().get(0));
        assertEquals(HashTreePMap.empty(), afterBothFrame.resolvingSkirmish().orElseThrow().awaitingCloakWithdrawal());
    }

    /** {@code RuleId.KEY_BG_030}: only says why; the {@code Event.UnitDestroyed} after it does the work. */
    @Test
    void cloakWithdrawalImpossibleFoldsNothing() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        assertEquals(state, Applier.apply(
                state, new Event.CloakWithdrawalImpossible(order, 0, BattleSide.DEFENDER, DEFENDER_UNIT)));
    }

    private static GameState withHand(GameState state, PlayerId playerId, PSet<CardId> hand) {
        Player player = state.players().get(playerId);
        Player updated = new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(), player.buildingLevels(),
                player.moduleCounts(), player.combatCardDrawPile(), hand, player.discardPile(),
                player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(), HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        return new GameState(
                state.flow(), state.rng(), state.ruleset(), state.players().plus(playerId, updated), state.planets(),
                state.routes(), state.units(), state.orders(), state.orderStacks(), state.bases(), state.installations(), state.transports(),
                state.resourceCards(), state.eventCards(), state.eventDeck(), state.guardTokens(), state.conquestPointTokens());
    }

    private static GameState withPlayAreaTechnologies(GameState state, PlayerId playerId, PSet<CardId> playAreaTechnologies) {
        Player player = state.players().get(playerId);
        Player updated = new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(), player.buildingLevels(),
                player.moduleCounts(), player.combatCardDrawPile(), player.hand(), player.discardPile(),
                player.technologyDeck(), playAreaTechnologies, player.eliminated(), HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        return new GameState(
                state.flow(), state.rng(), state.ruleset(), state.players().plus(playerId, updated), state.planets(),
                state.routes(), state.units(), state.orders(), state.orderStacks(), state.bases(), state.installations(), state.transports(),
                state.resourceCards(), state.eventCards(), state.eventDeck(), state.guardTokens(), state.conquestPointTokens());
    }

    private static GameState withWorkerPool(GameState state, PlayerId playerId, WorkerPool pool) {
        Player player = state.players().get(playerId);
        Player updated = new Player(
                player.id(), player.faction(), player.conquestPoints(), pool, player.buildingLevels(),
                player.moduleCounts(), player.combatCardDrawPile(), player.hand(), player.discardPile(),
                player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(), HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        return new GameState(
                state.flow(), state.rng(), state.ruleset(), state.players().plus(playerId, updated), state.planets(),
                state.routes(), state.units(), state.orders(), state.orderStacks(), state.bases(), state.installations(), state.transports(),
                state.resourceCards(), state.eventCards(), state.eventDeck(), state.guardTokens(), state.conquestPointTokens());
    }

    // -- M9.5 (BTL-BG-030, Step 2): Event.BattleWideDetectorGranted/PlayAreaTechnologyReturnedToDeck/WorkerDestroyed --

    /**
     * {@code RuleId.BTL_BG_030} (M9.5, Observers/Scanner Sweep): adds {@code event.side()} to the
     * open {@code Frame.BattleFrame.battleWideDetector} and folds {@code event.payment()} via
     * {@code ResourcePaymentApplier} — independent of whether {@code decide} would ever legally
     * produce this event.
     */
    @Test
    void battleWideDetectorGrantedAddsTheSideAndFoldsPayment() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        Map<ResourceCardId, CardPayment> payment = Map.of(
                new ResourceCardId.PermanentResourceId(GameStateFixtures.KERRIGAN, 1),
                new CardPayment(1, LegalPaymentOutcome.NORMAL));

        GameState next = Applier.apply(state, new Event.BattleWideDetectorGranted(order, BattleSide.ATTACKER, payment, Map.of()));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(HashTreePSet.singleton(BattleSide.ATTACKER), battleFrame.battleWideDetector());
    }

    /** {@code KEY-BG-130} (M9.5, Scanner Sweep): moves the card from the play area into the Technology deck. */
    @Test
    void playAreaTechnologyReturnedToDeckMovesTheCardFromPlayAreaToDeck() {
        CardId card = new CardId(9500);
        GameState state = withPlayAreaTechnologies(
                GameStateFixtures.twoPlayerExecutionPhase(), GameStateFixtures.KERRIGAN, HashTreePSet.singleton(card));

        GameState next = Applier.apply(state, new Event.PlayAreaTechnologyReturnedToDeck(GameStateFixtures.KERRIGAN, card));

        Player kerrigan = next.players().get(GameStateFixtures.KERRIGAN);
        assertTrue(kerrigan.technologyDeck().contains(card));
        assertEquals(0, kerrigan.playAreaTechnologies().size());
    }

    /** {@code RuleId.BTL_BG_030} (M9.5, Consume): decrements {@code WorkerPool.available} by one. */
    @Test
    void workerDestroyedDecrementsAvailableWorkers() {
        GameState state = withWorkerPool(
                GameStateFixtures.twoPlayerExecutionPhase(), GameStateFixtures.KERRIGAN,
                new WorkerPool(3, 1, HashTreePMap.empty()));

        GameState next = Applier.apply(state, new Event.WorkerDestroyed(GameStateFixtures.KERRIGAN));

        Player kerrigan = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(2, kerrigan.workerPool().available());
        assertEquals(1, kerrigan.workerPool().unavailable());
    }

    /** {@code RuleId.KEY_BG_290} (Terran Combat 17/18): moves one worker {@code available -> unavailable}. */
    @Test
    void workerMovedToUnavailablePoolMovesOneWorker() {
        GameState state = withWorkerPool(
                GameStateFixtures.twoPlayerExecutionPhase(), GameStateFixtures.KERRIGAN,
                new WorkerPool(3, 1, HashTreePMap.empty()));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(
                state, new Event.WorkerMovedToUnavailablePool(GameStateFixtures.KERRIGAN, order, 0));

        Player kerrigan = next.players().get(GameStateFixtures.KERRIGAN);
        assertEquals(2, kerrigan.workerPool().available());
        assertEquals(2, kerrigan.workerPool().unavailable());
    }

    // -- M11.1 (Step 2): Event.EventCardDiscardedFromPlayArea/BattleWideBonusGranted/CardPlayConstraintImposed --

    /** (M11.1): moves the named Event card from {@code InPlayArea} to {@code Discarded}. */
    @Test
    void eventCardDiscardedFromPlayAreaMovesTheCardToDiscarded() {
        EventCardId card = new EventCardId(9600);
        GameState state = withEventCardInPlayArea(
                GameStateFixtures.twoPlayerExecutionPhase(), GameStateFixtures.KERRIGAN, card);

        GameState next = Applier.apply(state, new Event.EventCardDiscardedFromPlayArea(GameStateFixtures.KERRIGAN, card));

        assertInstanceOf(EventCardLocation.Discarded.class, next.eventCards().get(card).location());
    }

    /** (M11.1, Flawless Defense/Attack Plan): installs the granted bonus onto the named side. */
    @Test
    void battleWideBonusGrantedInstallsTheBonusForTheNamedSide() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        EventCardId card = new EventCardId(9601);
        Ability.GrantsBattleWideBonus bonus = new Ability.GrantsBattleWideBonus(0, 2);

        GameState next = Applier.apply(state, new Event.BattleWideBonusGranted(order, BattleSide.ATTACKER, card, bonus));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(bonus, battleFrame.battleWideBonus().get(BattleSide.ATTACKER));
    }

    /**
     * {@code RuleId.BTL_BW_035}/{@code RuleId.DEF_BW_060} (BW6, gap-fix): removes the named guard
     * token and marks the named side as having its guard-token health bonus — a set membership on
     * {@code Frame.BattleFrame.guardTokenHealthBonus}, deliberately kept disjoint from {@code
     * battleWideBonus} (see {@code Frame.BattleFrame}'s own javadoc), not a fold into the same map
     * {@link #battleWideBonusGrantedInstallsTheBonusForTheNamedSide} installs into.
     */
    @Test
    void guardTokenDiscardedForHealthBonusRemovesTheTokenAndInstallsTheBonus() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        GuardTokenId token = new GuardTokenId(GameStateFixtures.KERRIGAN, 0);
        GameState state = Applier.withGuardTokens(
                base, base.guardTokens().plus(token, new GuardToken(token, GameStateFixtures.PRIDEWATER, 0)));
        Ability.GrantsBattleWideBonus bonus = new Ability.GrantsBattleWideBonus(0, 2);

        GameState next = Applier.apply(
                state,
                new Event.GuardTokenDiscardedForHealthBonus(GameStateFixtures.KERRIGAN, BattleSide.DEFENDER, token, bonus));

        assertFalse(next.guardTokens().containsKey(token));
        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertTrue(battleFrame.guardTokenHealthBonus().contains(BattleSide.DEFENDER));
        assertFalse(battleFrame.battleWideBonus().containsKey(BattleSide.DEFENDER));
    }

    /** (M11.1, Advanced Reconnaissance): installs the constrained side onto the open {@code BattleFrame}. */
    @Test
    void cardPlayConstraintImposedInstallsTheConstrainedSide() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        EventCardId card = new EventCardId(9602);

        GameState next = Applier.apply(state, new Event.CardPlayConstraintImposed(order, BattleSide.DEFENDER, card));

        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(Optional.of(BattleSide.DEFENDER), battleFrame.mustPlayCardsFirstFaceUp());
    }

    private static GameState withEventCardInPlayArea(GameState state, PlayerId playerId, EventCardId card) {
        return new GameState(
                state.flow(), state.rng(), state.ruleset(), state.players(), state.planets(),
                state.routes(), state.units(), state.orders(), state.orderStacks(), state.bases(), state.installations(), state.transports(),
                state.resourceCards(), state.eventCards().plus(card, new EventCard(card, new EventCardLocation.InPlayArea(playerId))),
                state.eventDeck(), state.guardTokens(), state.conquestPointTokens());
    }

    /**
     * {@code RuleId.KEY_BG_120} (M9.5): {@code Event.SkirmishResolved.returnedToTechnologyDeck}
     * routes exactly the named cards into their owner's Technology deck instead of his discard
     * pile, leaving every other used card discarded normally.
     */
    @Test
    void skirmishResolvedRoutesMarkedCardsToTheTechnologyDeckInsteadOfDiscard() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        CardId attackerReturns = new CardId(9501);
        CardId defenderOrdinary = new CardId(9502);
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(attackerReturns), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(defenderOrdinary), Optional.empty(), false));
        GameState state = replaceBattleFrameSkirmishes(base, TreePVector.singleton(skirmish));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(
                state, new Event.SkirmishResolved(order, 0, HashTreePSet.singleton(attackerReturns)));

        Player attacker = next.players().get(GameStateFixtures.KERRIGAN);
        Player defender = next.players().get(GameStateFixtures.RAYNOR);
        assertTrue(attacker.technologyDeck().contains(attackerReturns));
        assertEquals(0, attacker.discardPile().size());
        assertTrue(defender.discardPile().contains(defenderOrdinary));
    }

    /**
     * {@code RuleId.KEY_BG_140}/{@code RuleId.KEY_BG_170}/{@code RuleId.BTL_BG_230} (M9.7): a
     * triggered splash card is excluded from the ordinary discard fold and instead appended to the
     * open {@code Frame.BattleFrame.triggeredSplash} — {@code KEY-BG-140}'s own "accumulates across
     * all skirmishes" is exactly this field surviving {@code Event.SkirmishResolved} rather than
     * being cleared by it.
     */
    @Test
    void skirmishResolvedExcludesTriggeredSplashCardsFromDiscardAndAccumulatesThemOnTheFrame() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        CardId attackerTriggered = new CardId(9503);
        CardId defenderOrdinary = new CardId(9504);
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(attackerTriggered), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(defenderOrdinary), Optional.empty(), false));
        GameState state = replaceBattleFrameSkirmishes(base, TreePVector.singleton(skirmish));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        PVector<TriggeredSplash> triggered = TreePVector.<TriggeredSplash>empty()
                .plus(new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, attackerTriggered, GameStateFixtures.KERRIGAN, 0));

        GameState next = Applier.apply(
                state, new Event.SkirmishResolved(order, 0, HashTreePSet.empty(), triggered));

        Player attacker = next.players().get(GameStateFixtures.KERRIGAN);
        Player defender = next.players().get(GameStateFixtures.RAYNOR);
        assertEquals(0, attacker.discardPile().size(), "the triggered card is held aside, not discarded yet");
        assertTrue(defender.discardPile().contains(defenderOrdinary), "the untriggered card discards normally");
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(triggered, frame.triggeredSplash());
    }

    /**
     * The consolidation's own bug fix: before {@code PendingBattleDecision}, {@code
     * applySkirmishResolved} cleared only {@code pendingResolution} — {@code
     * pendingEndOfDestroyUnitsChoice} (Spawn Broodling's own facet) was never cleared by any
     * applier at all, so it would silently survive into the next skirmish's own resolution and
     * incorrectly block it. Under the grouped model {@code Event.SkirmishResolved} clears the whole
     * {@code pending} cursor at once, so a populated {@code awaitingAbilityChoice} — deliberately
     * left non-empty here, unlike a real end-to-end fold where it would already be resolved — must
     * come back empty afterward.
     */
    @Test
    void skirmishResolvedClearsAPopulatedAwaitingEndOfDestroyChoiceEntirely() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Skirmish skirmish = new Skirmish(
                ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(new CardId(9505)), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(new CardId(9506)), Optional.empty(), false));
        GameState withSkirmish = replaceBattleFrameSkirmishes(base, TreePVector.singleton(skirmish));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState state = Applier.apply(
                withSkirmish, new Event.EndOfDestroyUnitsCasualtyAwaited(order, 0, BattleSide.ATTACKER, 0));
        Frame.BattleFrame beforeResolve = assertInstanceOf(Frame.BattleFrame.class, state.flow().stack().get(0));
        assertTrue(beforeResolve.resolvingSkirmish().orElseThrow().awaitingAbilityChoice().isPresent(),
                "fixture sanity: the facet is populated before SkirmishResolved fires");

        GameState next = Applier.apply(state, new Event.SkirmishResolved(order, 0, HashTreePSet.empty()));

        Frame.BattleFrame afterResolve = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(Optional.empty(), afterResolve.resolvingSkirmish(),
                "the whole pending cursor clears, not just the facet SkirmishResolved's own predecessor read");
    }

    /**
     * {@code SkirmishResolutionDecider.resolveDestruction} can, within one skirmish, open a {@code
     * awaitingCloakWithdrawal} pause for one side and leave the other still owing a {@code
     * GVF-BG-040} target choice ({@code awaitingTargetChoice}) — the structural reason the two
     * couldn't be sealed alternatives of {@code PendingBattleDecision} and had to become concurrent
     * facets of one {@code SkirmishResolution} instead (see that type's own Javadoc). Proves the
     * two facets, installed by two separate awaited events, genuinely coexist in one {@code pending}.
     */
    @Test
    void cloakWithdrawalAndTargetChoiceCoexistInOnePendingSkirmishResolution() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Skirmish skirmish = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT);
        GameState withSkirmish = replaceBattleFrameSkirmishes(base, TreePVector.singleton(skirmish));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState afterCloak = Applier.apply(
                withSkirmish, new Event.CloakWithdrawalAwaited(order, 0, BattleSide.DEFENDER, DEFENDER_UNIT));
        GameState afterBoth = Applier.apply(
                afterCloak, new Event.SkirmishTargetChoiceAwaited(order, 0, HashTreePSet.singleton(BattleSide.ATTACKER)));

        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, afterBoth.flow().stack().get(0));
        PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().orElseThrow();
        assertEquals(HashTreePMap.singleton(BattleSide.DEFENDER, DEFENDER_UNIT), pending.awaitingCloakWithdrawal());
        assertEquals(HashTreePSet.singleton(BattleSide.ATTACKER), pending.awaitingTargetChoice());
    }

    /** {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_220}: credits {@code side} onto the named skirmish's own {@code splashTriggeredBy}. */
    @Test
    void splashTriggerCreditedAddsTheSideToTheSkirmishOwnSplashTriggeredBy() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Skirmish skirmish = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT);
        GameState state = replaceBattleFrameSkirmishes(base, TreePVector.singleton(skirmish));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.SplashTriggerCredited(order, 0, BattleSide.DEFENDER));

        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(HashTreePSet.singleton(BattleSide.DEFENDER), frame.skirmishes().get(0).splashTriggeredBy());
    }

    /**
     * {@code RuleId.BTL_BG_150} (D5): folding {@code Event.SkirmishCardsRevealed} sets the named
     * skirmish's {@code cardsRevealed} flag — the fact {@link engine.view.PlayerView} reads to keep
     * a revealed skirmish's cards public regardless of which Step-7 barrier it later parks on.
     */
    @Test
    void skirmishCardsRevealedMarksTheSkirmishOwnCardsRevealedFlag() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Skirmish skirmish = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT);
        GameState state = replaceBattleFrameSkirmishes(base, TreePVector.singleton(skirmish));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        CardId attackerStandard = new CardId(9101);
        CardId defenderStandard = new CardId(9102);
        Event.SkirmishCardsRevealed.SideResult attackerResult = new Event.SkirmishCardsRevealed.SideResult(
                attackerStandard, Optional.empty(), false, true, 4, 5);
        Event.SkirmishCardsRevealed.SideResult defenderResult = new Event.SkirmishCardsRevealed.SideResult(
                defenderStandard, Optional.empty(), false, true, 4, 5);

        GameState next = Applier.apply(
                state, new Event.SkirmishCardsRevealed(order, 0, attackerResult, defenderResult));

        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertTrue(frame.skirmishes().get(0).cardsRevealed());
    }

    /**
     * (BW11, Heroic Strategy) folding {@code Event.SkirmishCardsRevealed} also installs both sides'
     * revealed final health values verbatim, so a Collateral Damage check resumed in a later
     * command can still read them after the front line is gone.
     */
    @Test
    void skirmishCardsRevealedStoresBothSidesFinalValues() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        GameState state = replaceBattleFrameSkirmishes(base, TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        Event.SkirmishCardsRevealed.SideResult attackerResult = new Event.SkirmishCardsRevealed.SideResult(
                new CardId(9101), Optional.empty(), false, true, 4, 8);
        Event.SkirmishCardsRevealed.SideResult defenderResult = new Event.SkirmishCardsRevealed.SideResult(
                new CardId(9102), Optional.empty(), false, true, 6, 5);

        GameState next = Applier.apply(
                state, new Event.SkirmishCardsRevealed(order, 0, attackerResult, defenderResult));

        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(
                HashTreePMap.<BattleSide, Integer>empty().plus(BattleSide.ATTACKER, 8).plus(BattleSide.DEFENDER, 5),
                frame.skirmishes().get(0).revealedFinalHealth());
        assertEquals(
                HashTreePMap.<BattleSide, Integer>empty().plus(BattleSide.ATTACKER, 4).plus(BattleSide.DEFENDER, 6),
                frame.skirmishes().get(0).revealedFinalAttack());
    }

    /** A unit destroyed during a battle leaves its reason on the frame, whose skirmish still names the unit. */
    @Test
    void unitDestroyedFilesItsCauseWithTheOpenBattle() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        GameState state = replaceBattleFrameSkirmishes(base, TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)));

        GameState next = Applier.apply(
                state, new Event.UnitDestroyed(DEFENDER_UNIT.owner(), DEFENDER_UNIT, hit(ATTACKER_UNIT, 6, 5)));

        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(HashTreePMap.singleton(DEFENDER_UNIT, hit(ATTACKER_UNIT, 6, 5)), frame.losses());
    }

    /**
     * {@code RuleId.BTL_BG_150} (D4/F4, BW9.9; D5): folding {@code Event.CombatCardsFlipped} sets
     * the same {@code cardsRevealed} flag as {@link
     * #skirmishCardsRevealedMarksTheSkirmishOwnCardsRevealedFlag} — this is the sub-step-(a)-alone
     * event a pre-value forced-destroy pause fires ahead of a full {@code SkirmishCardsRevealed}.
     */
    @Test
    void combatCardsFlippedMarksTheSkirmishOwnCardsRevealedFlag() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Skirmish skirmish = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT);
        GameState state = replaceBattleFrameSkirmishes(base, TreePVector.singleton(skirmish));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        CardId attackerStandard = new CardId(9103);
        CardId defenderStandard = new CardId(9104);

        GameState next = Applier.apply(
                state, new Event.CombatCardsFlipped(
                        order, 0, attackerStandard, Optional.empty(), defenderStandard, Optional.empty()));

        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertTrue(frame.skirmishes().get(0).cardsRevealed());
    }

    /**
     * {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_220} (D5 regression): {@code
     * applySplashTriggerCredited} rebuilds the skirmish it updates, so it must carry {@code
     * cardsRevealed} forward explicitly rather than default it back to {@code false} — otherwise
     * crediting a splash trigger during the Destroy Units step (always after cards are revealed)
     * would silently re-hide an already-public skirmish.
     */
    @Test
    void splashTriggerCreditedPreservesAnAlreadyRevealedSkirmishOwnCardsRevealedFlag() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Skirmish skirmish = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT).withCardsRevealed(true);
        GameState state = replaceBattleFrameSkirmishes(base, TreePVector.singleton(skirmish));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.SplashTriggerCredited(order, 0, BattleSide.DEFENDER));

        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertTrue(frame.skirmishes().get(0).cardsRevealed());
    }

    /** {@code BTL-BG-210} (M9.7, Nuke): appends {@code count} unrestricted, cardless casualty entries to the open {@code Frame.BattleFrame.triggeredSplash}. */
    @Test
    void extraCasualtiesScheduledAppendsTheGivenCountOfEntries() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.ExtraCasualtiesScheduled(order, BattleSide.ATTACKER, 2));

        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(
                TreePVector.<TriggeredSplash>empty()
                        .plus(new TriggeredSplash.ExtraCasualty(BattleSide.ATTACKER))
                        .plus(new TriggeredSplash.ExtraCasualty(BattleSide.ATTACKER)),
                frame.triggeredSplash());
    }

    /**
     * {@code RuleId.KEY_BG_210}/{@code RuleId.BTL_BG_240} (M9.7, Step 8): removes the resolved entry
     * from the open {@code Frame.BattleFrame.triggeredSplash} and moves {@code
     * TriggeredSplash.CardTriggered}'s own card to its owner's discard pile — or, when {@code
     * returnedToTechnologyDeck}, his Technology deck instead ({@code KEY-BG-120}).
     */
    @Test
    void splashCasualtyResolvedRemovesTheEntryAndDiscardsOrReturnsTheCardPerDecidesClassification() {
        CardId ordinaryCard = new CardId(9505);
        CardId returningCard = new CardId(9506);
        TriggeredSplash ordinary = new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, ordinaryCard, GameStateFixtures.KERRIGAN, 0);
        TriggeredSplash returning = new TriggeredSplash.CardTriggered(BattleSide.DEFENDER, returningCard, GameStateFixtures.RAYNOR, 0);
        TriggeredSplash extra = new TriggeredSplash.ExtraCasualty(BattleSide.ATTACKER);
        PVector<TriggeredSplash> triggered =
                TreePVector.<TriggeredSplash>empty().plus(ordinary).plus(returning).plus(extra);
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Frame.BattleFrame frame = (Frame.BattleFrame) base.flow().stack().get(0);
        GameState state = withBattleFrame(base, frame.withTriggeredSplash(triggered));
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState afterOrdinary = Applier.apply(state, new Event.SplashCasualtyResolved(order, ordinary, false));
        Frame.BattleFrame afterOrdinaryFrame = assertInstanceOf(Frame.BattleFrame.class, afterOrdinary.flow().stack().get(0));
        assertEquals(TreePVector.<TriggeredSplash>empty().plus(returning).plus(extra), afterOrdinaryFrame.triggeredSplash());
        assertTrue(afterOrdinary.players().get(GameStateFixtures.KERRIGAN).discardPile().contains(ordinaryCard));

        GameState afterReturning = Applier.apply(state, new Event.SplashCasualtyResolved(order, returning, true));
        Frame.BattleFrame afterReturningFrame = assertInstanceOf(Frame.BattleFrame.class, afterReturning.flow().stack().get(0));
        assertEquals(TreePVector.<TriggeredSplash>empty().plus(ordinary).plus(extra), afterReturningFrame.triggeredSplash());
        assertTrue(afterReturning.players().get(GameStateFixtures.RAYNOR).technologyDeck().contains(returningCard));
        assertFalseCardInDiscard(afterReturning.players().get(GameStateFixtures.RAYNOR), returningCard);

        // KEY-BW-260: a card a mind-controlled unit used on the attacker's side goes back to its own owner.
        TriggeredSplash borrowed =
                new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, ordinaryCard, GameStateFixtures.RAYNOR, 0);
        GameState afterBorrowed = Applier.apply(
                withBattleFrame(base, frame.withTriggeredSplash(TreePVector.singleton(borrowed))),
                new Event.SplashCasualtyResolved(order, borrowed, false));
        assertTrue(afterBorrowed.players().get(GameStateFixtures.RAYNOR).discardPile().contains(ordinaryCard));

        GameState afterExtra = Applier.apply(state, new Event.SplashCasualtyResolved(order, extra, false));
        Frame.BattleFrame afterExtraFrame = assertInstanceOf(Frame.BattleFrame.class, afterExtra.flow().stack().get(0));
        assertEquals(TreePVector.<TriggeredSplash>empty().plus(ordinary).plus(returning), afterExtraFrame.triggeredSplash());
    }

    private static void assertFalseCardInDiscard(Player player, CardId card) {
        assertEquals(false, player.discardPile().contains(card));
    }

    private static GameState withBattleFrame(GameState state, Frame.BattleFrame frame) {
        Flow flow = state.flow();
        return new GameState(
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), flow.stack().with(0, frame)),
                state.rng(), state.ruleset(), state.players(), state.planets(), state.routes(), state.units(),
                state.orders(), state.orderStacks(), state.bases(), state.installations(), state.transports(), state.resourceCards(),
                state.eventCards(), state.eventDeck(), state.guardTokens(), state.conquestPointTokens());
    }

    private static GameState replaceBattleFrameSkirmishes(GameState state, PVector<Skirmish> skirmishes) {
        Frame.BattleFrame frame = (Frame.BattleFrame) state.flow().stack().get(0);
        Frame.BattleFrame updated = frame.withSkirmishes(skirmishes);
        Flow flow = state.flow();
        return new GameState(
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), flow.stack().with(0, updated)),
                state.rng(), state.ruleset(), state.players(), state.planets(), state.routes(), state.units(),
                state.orders(), state.orderStacks(), state.bases(), state.installations(), state.transports(), state.resourceCards(),
                state.eventCards(), state.eventDeck(), state.guardTokens(), state.conquestPointTokens());
    }
}
