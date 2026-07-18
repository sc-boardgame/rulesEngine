package engine.reduce.applier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.CatalogFixtures;
import engine.event.Event;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.Skirmish;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code BTL-BG-010}/{@code 020}/{@code 040}/{@code RCH-BG-080} (M8.2, docs/plans/
 * m8-combat-core-plan.md): {@code Event.OrderTokenPlacedInBattle}/{@code BattleStepAdvanced}/
 * {@code CombatCardsDrawn}/{@code BattleShortCircuited}'s folds — the {@code Frame.BattleFrame}
 * push/pop and step advances that replaced M7.3's stub. Mirrors {@code MobilizeApplierTest}'s own
 * {@code Frame.MobilizeFrame} coverage, which owned this job before the reshape. Also covers M8.3's
 * {@code SkirmishPaired}/{@code SkirmishUnpaired}/{@code BattleSideAwaited}/{@code
 * SupportAssigned}/{@code SupportUnassigned} folds.
 */
class BattleApplierTest {

    private static final UnitId ATTACKER_UNIT = new UnitId(CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId DEFENDER_UNIT = new UnitId(CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId SUPPORTING_UNIT = new UnitId(CatalogFixtures.ZERG_ZERGLING, 1);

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
     * {@code RuleId.MOB_BG_010} (M8.2's temporary short-circuit): pops the top-of-stack {@code
     * Frame.BattleFrame}, restoring the {@code Frame.MobilizeFrame} beneath it — independent of
     * whether {@code decide} would ever legally produce this event (docs/architecture.md §3.1).
     */
    @Test
    void battleShortCircuitedPopsTheBattleFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();

        GameState next = Applier.apply(
                state,
                new Event.BattleShortCircuited(
                        GameStateFixtures.PRIDEWATER, 0, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR));

        assertEquals(2, next.flow().stack().size());
        assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(1));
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
}
