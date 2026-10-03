package engine.reduce.applier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.event.Event;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Unit;
import engine.state.UnitId;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * {@code MOB-BG-010}…{@code 030} (M7.1, docs/plans/m7-mobilize-plan.md): {@code
 * Event.MobilizationStarted}/{@code Event.UnitMoved}'s folds, plus {@code
 * Event.OrderReturned}'s extended pop of a matching {@code Frame.MobilizeFrame}. {@code
 * Frame.BattleFrame}'s own push/pop moved to {@code BattleApplierTest} at M8.2, once {@code
 * Frame.BattleFrame} was reshaped into the real nine-step battle cursor. Mirrors {@code
 * ApplierTest}'s own {@code Frame.BuildFrame} coverage.
 */
class MobilizeApplierTest {

    /**
     * {@code RuleId.MOB_BG_010}/{@code MOB_BG_020}: pushes {@code Frame.MobilizeFrame} above the
     * {@code Frame.ExecutionFrame}, leaving {@code orders}/{@code orderStacks} untouched.
     */
    @Test
    void mobilizationStartedPushesAFrameAboveTheExecutionFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.MobilizationStarted(id, GameStateFixtures.PRIDEWATER));

        assertEquals(2, next.flow().stack().size());
        Frame.MobilizeFrame mobilizeFrame = assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertEquals(id, mobilizeFrame.order());
        assertEquals(GameStateFixtures.PRIDEWATER, mobilizeFrame.planet());
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(1));
        assertEquals(GameStateFixtures.KERRIGAN, executionFrame.current());
        assertEquals(state.orders(), next.orders());
        assertEquals(state.orderStacks(), next.orderStacks());
    }

    /** {@code RuleId.CORE_BG_040}/{@code RuleId.MOB_BG_030}: installs the unit's new location verbatim. */
    @Test
    void unitMovedInstallsTheNewLocation() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, engine.catalog.CatalogFixtures.ZERG_ZERGLING, 0);

        GameState next = Applier.apply(state, new Event.UnitMoved(zergling, GameStateFixtures.PRIDEWATER, 2));

        Unit moved = next.units().get(zergling);
        assertEquals(GameStateFixtures.PRIDEWATER, moved.inArea().orElseThrow().planet());
        assertEquals(2, moved.inArea().orElseThrow().areaIndex());
        assertEquals(GameStateFixtures.KERRIGAN, moved.id().owner());
    }

    /**
     * {@code RuleId.MOB_BG_130} (Terran Liftoff): installs the base's new location verbatim,
     * mirroring {@link #unitMovedInstallsTheNewLocation} exactly.
     */
    @Test
    void baseMovedInstallsTheNewLocation() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();
        BaseId kerriganBase = new BaseId(GameStateFixtures.KERRIGAN, 0);

        GameState next = Applier.apply(state, new Event.BaseMoved(kerriganBase, GameStateFixtures.PRIDEWATER, 2));

        Base moved = next.bases().get(kerriganBase);
        assertEquals(GameStateFixtures.PRIDEWATER, moved.planet());
        assertEquals(2, moved.areaIndex());
        assertEquals(kerriganBase, moved.id());
    }

    /**
     * {@code RuleId.MOB_BG_020}: returning a Mobilize order whose frame is open also pops that
     * frame — the {@code Frame.MobilizeFrame} counterpart of {@code
     * ApplierTest#orderReturnedAlsoPopsAMatchingOpenBuildFrame}.
     */
    @Test
    void orderReturnedAlsoPopsAMatchingOpenMobilizeFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.OrderReturned(id, GameStateFixtures.PRIDEWATER));

        assertEquals(1, next.flow().stack().size());
        assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertFalse(next.orders().containsKey(id));
    }

    /** {@code KEY-BG-130} (M9.5, Recall): flips the open {@code Frame.MobilizeFrame.recallUsed} to {@code true}. */
    @Test
    void recallUsedFlipsTheOpenMobilizeFramesFlag() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(state, new Event.RecallUsed(id));

        Frame.MobilizeFrame mobilizeFrame = assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertEquals(id, mobilizeFrame.order());
        assertEquals(true, mobilizeFrame.recallUsed());
    }

    /**
     * Gap-fix: with a {@code Frame.MobilizeFrame} open on top of the stack, {@code
     * Event.UnitMoved} also folds the moved unit into {@code movedThisOrder}, alongside installing
     * its new location.
     */
    @Test
    void unitMovedFoldsTheUnitIntoTheOpenMobilizeFramesMovedSet() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, engine.catalog.CatalogFixtures.ZERG_ZERGLING, 0);

        GameState next = Applier.apply(state, new Event.UnitMoved(zergling, GameStateFixtures.PRIDEWATER, 2));

        Unit moved = next.units().get(zergling);
        assertEquals(GameStateFixtures.PRIDEWATER, moved.inArea().orElseThrow().planet());
        assertEquals(2, moved.inArea().orElseThrow().areaIndex());
        Frame.MobilizeFrame mobilizeFrame = assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertTrue(mobilizeFrame.movedThisOrder().contains(zergling));
    }

    /**
     * {@code RuleId.MOD_BW_130} (BW7.2): with {@code Event.UnitMoved.usedAssistModuleForAttack}
     * true, the fold also flips the open {@code Frame.MobilizeFrame.assistModuleUsedThisOrder} —
     * the event {@code is} the used-fact, mirroring {@code Event.RecallUsed}'s own applier.
     */
    @Test
    void unitMovedWithUsedAssistModuleForAttackFlipsTheOpenMobilizeFramesFlag() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, engine.catalog.CatalogFixtures.ZERG_ZERGLING, 0);

        GameState next = Applier.apply(state, new Event.UnitMoved(zergling, GameStateFixtures.PRIDEWATER, 2, true));

        Frame.MobilizeFrame mobilizeFrame = assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertTrue(mobilizeFrame.assistModuleUsedThisOrder());
    }

    /** Mirrors {@link #unitMovedWithUsedAssistModuleForAttackFlipsTheOpenMobilizeFramesFlag}: {@code false} leaves the flag untouched. */
    @Test
    void unitMovedWithoutUsedAssistModuleForAttackLeavesTheFlagFalse() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, engine.catalog.CatalogFixtures.ZERG_ZERGLING, 0);

        GameState next = Applier.apply(state, new Event.UnitMoved(zergling, GameStateFixtures.PRIDEWATER, 2));

        Frame.MobilizeFrame mobilizeFrame = assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertFalse(mobilizeFrame.assistModuleUsedThisOrder());
    }

    /**
     * {@code RuleId.MOD_BW_140} (BW7.3): with {@code
     * Event.UnitMoved.offensiveModuleTransportUsed} present, the fold also adds that transport to
     * the open {@code Frame.MobilizeFrame.offensiveModuleTransportsUsedThisOrder} — the event
     * {@code is} the used-fact, mirroring {@link
     * #unitMovedWithUsedAssistModuleForAttackFlipsTheOpenMobilizeFramesFlag} exactly.
     */
    @Test
    void unitMovedWithOffensiveModuleTransportUsedAddsItToTheOpenMobilizeFramesSet() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, engine.catalog.CatalogFixtures.ZERG_ZERGLING, 0);
        engine.state.TransportId transport = new engine.state.TransportId(GameStateFixtures.KERRIGAN, 0);

        GameState next = Applier.apply(state, new Event.UnitMoved(
                zergling, GameStateFixtures.PRIDEWATER, 2, false, java.util.Optional.of(transport)));

        Frame.MobilizeFrame mobilizeFrame = assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertTrue(mobilizeFrame.offensiveModuleTransportsUsedThisOrder().contains(transport));
    }

    /** Mirrors {@link #unitMovedWithOffensiveModuleTransportUsedAddsItToTheOpenMobilizeFramesSet}: an empty {@code Optional} leaves the set empty. */
    @Test
    void unitMovedWithoutOffensiveModuleTransportUsedLeavesTheSetEmpty() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, engine.catalog.CatalogFixtures.ZERG_ZERGLING, 0);

        GameState next = Applier.apply(state, new Event.UnitMoved(zergling, GameStateFixtures.PRIDEWATER, 2));

        Frame.MobilizeFrame mobilizeFrame = assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertTrue(mobilizeFrame.offensiveModuleTransportsUsedThisOrder().isEmpty());
    }

    /**
     * Gap-fix: when the top of the stack is not a {@code Frame.MobilizeFrame} (e.g. mid-battle,
     * where {@code Frame.BattleFrame} sits above the still-open {@code Frame.MobilizeFrame} — the
     * shape Battle retreat/cloak-withdrawal's own {@code Event.UnitMoved} folds against), the new
     * fold is a no-op: the unit's location still installs verbatim, and the untouched {@code
     * Frame.MobilizeFrame} one level down keeps its own {@code movedThisOrder} exactly as it was.
     */
    @Test
    void unitMovedDoesNotTouchAnyFrameWhenTheTopOfStackIsNotAMobilizeFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, engine.catalog.CatalogFixtures.ZERG_ZERGLING, 0);
        Frame.MobilizeFrame mobilizeFrameBefore = assertInstanceOf(Frame.MobilizeFrame.class, state.flow().stack().get(1));

        GameState next = Applier.apply(state, new Event.UnitMoved(zergling, GameStateFixtures.PRIDEWATER, 2));

        Unit moved = next.units().get(zergling);
        assertEquals(GameStateFixtures.PRIDEWATER, moved.inArea().orElseThrow().planet());
        assertEquals(2, moved.inArea().orElseThrow().areaIndex());
        assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        Frame.MobilizeFrame mobilizeFrameAfter = assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(1));
        assertEquals(mobilizeFrameBefore, mobilizeFrameAfter);
    }

    /**
     * {@code DEF-BW-030} (BW6): with a {@code Frame.DefendFrame} open on top of the stack instead
     * of a {@code Frame.MobilizeFrame}, {@code Event.UnitMoved} folds the moved unit into that
     * frame's own {@code movedThisOrder} — mirrors {@link
     * #unitMovedFoldsTheUnitIntoTheOpenMobilizeFramesMovedSet} exactly.
     */
    @Test
    void unitMovedFoldsTheUnitIntoTheOpenDefendFramesMovedSet() {
        UnitId zergling = new UnitId(GameStateFixtures.KERRIGAN, engine.catalog.CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .unit(zergling, GameStateFixtures.PRIDEWATER, 0)
                .stack(
                        new Frame.DefendFrame(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER, 2),
                        new Frame.PlanningFrame(TreePVector.singleton(GameStateFixtures.KERRIGAN)))
                .build();

        GameState next = Applier.apply(state, new Event.UnitMoved(zergling, GameStateFixtures.PRIDEWATER, 2));

        Frame.DefendFrame defendFrame = assertInstanceOf(Frame.DefendFrame.class, next.flow().stack().get(0));
        assertTrue(defendFrame.movedThisOrder().contains(zergling));
    }
}
