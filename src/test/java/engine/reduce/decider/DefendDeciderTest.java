package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Side;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GuardTokenId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code DEF-BW-010}…{@code 070}, {@code RuleId.PLAN_BW_055} (BW6, Decision D7): the Defend order's own
 * Planning-Phase resolution — {@code Command.UseDefendOrder}'s legality (D7's "spends a placement
 * turn but is never an {@code Order} entity"), {@code Command.MoveUnitForDefend}/{@code
 * TransportUnitForDefend}'s narrower Move Units sibling (F6), and {@code
 * Command.PassDefendMoveUnits}'s guard-token placement plus turn-advance tail.
 */
class DefendDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    // Pridewater: areaCount 3, connectorSides {NORTH, SOUTH, WEST}, unitLimitPerArea [4, 4, 3].
    private static final PlanetId PRIDEWATER = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    // Tarsonis: areaCount 3, connectorSides {NORTH, SOUTH, WEST}.
    private static final PlanetId TARSONIS = new PlanetId(CatalogFixtures.TARSONIS.name());
    private static final RouteId ROUTE = new RouteId(0);
    private static final TransportId KERRIGAN_TRANSPORT = new TransportId(KERRIGAN, 0);
    private static final UnitId ZERGLING_0 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);

    private static GameStateBuilder baseFixture() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR));
    }

    // -- DEF-BW-010/020/040/050: Command.UseDefendOrder --

    @Test
    void useDefendOrderUnderTheBaseGameRulesetIsRefused() {
        GameState state = baseFixture()
                .broodWar(false)
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseDefendOrder(KERRIGAN, PRIDEWATER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoDefendOrderTokenAvailable(RuleId.DEF_BW_010), refused.rejection());
    }

    @Test
    void useDefendOrderOnANonFriendlyAreaIsRefused() {
        GameState state = baseFixture()
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        // Area 1 of Pridewater is empty — friendly-or-empty isn't enough for DEF-BW-020.
        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseDefendOrder(KERRIGAN, PRIDEWATER, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaNotFriendly(PRIDEWATER, 1, RuleId.DEF_BW_020), refused.rejection());
    }

    @Test
    void useDefendOrderOnAFriendlyAreaPushesADefendFrameWithoutAdvancingPending() {
        GameState state = baseFixture()
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseDefendOrder(KERRIGAN, PRIDEWATER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.DefendOrderBegan(KERRIGAN, PRIDEWATER, 0)), decided.events());

        GameState folded = Applier.applyAll(state, decided.events());
        assertInstanceOf(Frame.DefendFrame.class, folded.flow().stack().get(0));
        Frame.PlanningFrame planningFrame = assertInstanceOf(Frame.PlanningFrame.class, folded.flow().stack().get(1));
        assertEquals(TreePVector.from(List.of(KERRIGAN, RAYNOR)), planningFrame.pending());
    }

    @Test
    void useDefendOrderAlreadyUsedThisPhaseIsRefused() {
        GameState state = baseFixture()
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(KERRIGAN, RAYNOR)), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(KERRIGAN)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseDefendOrder(KERRIGAN, PRIDEWATER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.DefendOrderAlreadyUsedThisPhase(RuleId.DEF_BW_050), refused.rejection());
    }

    @Test
    void useDefendOrderWhenTheSharedGuardTokenSupplyIsExhaustedIsRefused() {
        GameStateBuilder builder = baseFixture()
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))));
        for (int i = 0; i < 12; i++) {
            builder.guardToken(new GuardTokenId(RAYNOR, i), TARSONIS, 0);
        }
        GameState state = builder.build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseDefendOrder(KERRIGAN, PRIDEWATER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.GuardTokenComponentLimitExceeded(12, RuleId.DEF_BW_040), refused.rejection());
    }

    // -- DEF-BW-030: Command.MoveUnitForDefend/TransportUnitForDefend --

    @Test
    void moveUnitForDefendRelocatesTheUnitIntoTheChosenAreaOnly() {
        GameState state = baseFixture()
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(
                        new Frame.DefendFrame(KERRIGAN, PRIDEWATER, 2),
                        new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnitForDefend(KERRIGAN, ZERGLING_0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, PRIDEWATER, 2)), decided.events());
    }

    @Test
    void moveUnitForDefendRefusesAUnitAlreadyInTheDefendedArea() {
        GameState state = baseFixture()
                .unit(ZERGLING_0, PRIDEWATER, 2)
                .stack(
                        new Frame.DefendFrame(KERRIGAN, PRIDEWATER, 2),
                        new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnitForDefend(KERRIGAN, ZERGLING_0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyInArea(ZERGLING_0, PRIDEWATER, 2, RuleId.DEF_BW_030), refused.rejection());
    }

    @Test
    void moveUnitForDefendRefusesAUnitAlreadyMovedThisOrder() {
        GameState state = baseFixture()
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(
                        new Frame.DefendFrame(KERRIGAN, PRIDEWATER, 2, HashTreePSet.singleton(ZERGLING_0)),
                        new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnitForDefend(KERRIGAN, ZERGLING_0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyMovedThisOrder(ZERGLING_0, RuleId.DEF_BW_030), refused.rejection());
    }

    @Test
    void moveUnitForDefendWithNoDefendFrameOpenIsRefused() {
        GameState state = baseFixture()
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnitForDefend(KERRIGAN, ZERGLING_0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoDefendOrderInProgress(RuleId.DEF_BW_030), refused.rejection());
    }

    @Test
    void transportUnitForDefendMovesAUnitFromAnotherPlanetIntoTheChosenArea() {
        GameState state = baseFixture()
                .route(ROUTE, new RouteEndpoint(PRIDEWATER, Side.WEST), new RouteEndpoint(TARSONIS, Side.NORTH))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .stack(
                        new Frame.DefendFrame(KERRIGAN, PRIDEWATER, 1),
                        new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.TransportUnitForDefend(KERRIGAN, ZERGLING_0, ROUTE));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, PRIDEWATER, 1)), decided.events());
    }

    // -- DEF-BW-040/PLAN-BW-055: Command.PassDefendMoveUnits --

    @Test
    void passDefendMoveUnitsPlacesAGuardTokenAndClosesTheFrame() {
        GameState state = baseFixture()
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(
                        new Frame.DefendFrame(KERRIGAN, PRIDEWATER, 0),
                        new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR, KERRIGAN))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PassDefendMoveUnits(KERRIGAN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.GuardTokenPlaced(KERRIGAN, new GuardTokenId(KERRIGAN, 0), PRIDEWATER, 0)),
                decided.events());

        GameState folded = Applier.applyAll(state, decided.events());
        assertEquals(PRIDEWATER, folded.guardTokens().get(new GuardTokenId(KERRIGAN, 0)).planet());
        assertInstanceOf(Frame.PlanningFrame.class, folded.flow().stack().get(0));
        Frame.PlanningFrame planningFrame = (Frame.PlanningFrame) folded.flow().stack().get(0);
        assertTrue(planningFrame.usedDefendOrderThisPhase().contains(KERRIGAN));
        // PLAN-BW-055: the Defend order was Kerrigan's placement this turn — Raynor is up next.
        assertEquals(TreePVector.from(List.of(RAYNOR, KERRIGAN)), planningFrame.pending());
    }

    /**
     * {@code PLAN-BW-055}: when the Defend order's own turn is the round's last placement,
     * {@code PlanningDecider.planningTurnTail} fires right alongside the guard-token placement —
     * mirrors {@code Command.PlaceOrder}'s own last-placement-this-round tail.
     */
    @Test
    void passDefendMoveUnitsOnTheRoundsLastPlacementBeginsTheExecutionPhase() {
        GameState state = baseFixture()
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(
                        new Frame.DefendFrame(KERRIGAN, PRIDEWATER, 0),
                        new Frame.PlanningFrame(TreePVector.singleton(KERRIGAN)))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PassDefendMoveUnits(KERRIGAN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.GuardTokenPlaced(KERRIGAN, new GuardTokenId(KERRIGAN, 0), PRIDEWATER, 0),
                        new Event.ExecutionPhaseBegan(KERRIGAN)),
                decided.events());
    }
}
