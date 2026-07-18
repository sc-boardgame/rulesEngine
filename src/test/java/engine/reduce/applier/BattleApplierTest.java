package engine.reduce.applier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.event.Event;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code BTL-BG-010}/{@code 020}/{@code 040}/{@code RCH-BG-080} (M8.2, docs/plans/
 * m8-combat-core-plan.md): {@code Event.OrderTokenPlacedInBattle}/{@code BattleStepAdvanced}/
 * {@code CombatCardsDrawn}/{@code BattleShortCircuited}'s folds — the {@code Frame.BattleFrame}
 * push/pop and step advances that replaced M7.3's stub. Mirrors {@code MobilizeApplierTest}'s own
 * {@code Frame.MobilizeFrame} coverage, which owned this job before the reshape.
 */
class BattleApplierTest {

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
}
