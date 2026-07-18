package engine.reduce.applier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.event.Event;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitId;
import org.junit.jupiter.api.Test;

/**
 * {@code MOB-BG-010}…{@code 030} (M7.1, docs/plans/m7-mobilize-plan.md): {@code
 * Event.MobilizationStarted}/{@code Event.UnitMoved}'s folds, plus {@code
 * Event.OrderReturned}'s extended pop of a matching {@code Frame.MobilizeFrame}. M7.3 adds {@code
 * Event.BattleStarted}/{@code BattleStubResolved}'s own {@code Frame.BattleFrame} push/pop.
 * Mirrors {@code ApplierTest}'s own {@code Frame.BuildFrame} coverage.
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
        UnitId zergling = new UnitId(engine.catalog.CatalogFixtures.ZERG_ZERGLING, 0);

        GameState next = Applier.apply(state, new Event.UnitMoved(zergling, GameStateFixtures.PRIDEWATER, 2));

        Unit moved = next.units().get(zergling);
        assertEquals(GameStateFixtures.PRIDEWATER, moved.planet());
        assertEquals(2, moved.areaIndex());
        assertEquals(GameStateFixtures.KERRIGAN, moved.controller());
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

    /**
     * {@code RuleId.MOB_BG_010}/{@code MOB_BG_060} (M7.3): pushes {@code Frame.BattleFrame} above
     * whatever's on top — here the {@code Frame.MobilizeFrame} {@code Event.BattleStarted} always
     * fires above, mirroring {@link #mobilizationStartedPushesAFrameAboveTheExecutionFrame}.
     */
    @Test
    void battleStartedPushesAFrameAboveTheMobilizeFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        GameState next = Applier.apply(
                state,
                new Event.BattleStarted(id, GameStateFixtures.PRIDEWATER, 0, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR));

        assertEquals(3, next.flow().stack().size());
        Frame.BattleFrame battleFrame = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(GameStateFixtures.KERRIGAN, battleFrame.attacker());
        assertEquals(GameStateFixtures.RAYNOR, battleFrame.defender());
        assertEquals(GameStateFixtures.PRIDEWATER, battleFrame.planet());
        assertEquals(0, battleFrame.areaIndex());
        assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(1));
        assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(2));
    }

    /**
     * {@code RuleId.MOB_BG_010} (M7.3): pops the top-of-stack {@code Frame.BattleFrame}, restoring
     * the {@code Frame.MobilizeFrame} beneath it — independent of whether {@code decide} would ever
     * legally produce this event (docs/architecture.md §3.1).
     */
    @Test
    void battleStubResolvedPopsTheBattleFrame() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        PlayerId kerrigan = GameStateFixtures.KERRIGAN;
        PlayerId raynor = GameStateFixtures.RAYNOR;

        GameState next = Applier.apply(
                state, new Event.BattleStubResolved(GameStateFixtures.PRIDEWATER, 0, kerrigan, raynor));

        assertEquals(2, next.flow().stack().size());
        assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(1));
    }
}
