package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.Skirmish;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.MOD_BW_120}/{@code RuleId.BTL_BW_065} (BW7.1): the Defensive module's Step-5 unit
 * switch — mirrors {@code GuardTokenBattleDeciderTest}'s own shape, kept in its own file since the
 * module needs a genuine two-skirmish battle fixture no other Step-5 test builds.
 */
class DefensiveModuleBattleDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

    // Skirmish 0's attacker: a Zergling can target ground only (CatalogFixtures: canTargetFlying == false).
    private static final UnitId ZERGLING = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 0);
    // Skirmish 1's attacker: a Hydralisk can target both ground and flying.
    private static final UnitId HYDRALISK = new UnitId(ATTACKER, CatalogFixtures.ZERG_HYDRALISK, 0);
    private static final UnitId MARINE_0 = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId MARINE_1 = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 1);
    private static final UnitId MARINE_2 = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 2);
    // A flying unit, so switching it into ZERGLING's own front-line exercises BTL-BW-065's restriction.
    private static final UnitId WRAITH = new UnitId(DEFENDER, CatalogFixtures.TERRAN_WRAITH, 0);
    // A printed Assist unit (UnitDef.assist == true) — MOD-BW-120's own exclusion.
    private static final UnitId MEDIC = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MEDIC, 0);

    private static Player defenderWithDefensiveModule() {
        return PlaytestFixtures.withModule(PlaytestFixtures.minimalPlayer(DEFENDER, Faction.RAYNOR), ModuleType.DEFENSIVE);
    }

    /**
     * Two skirmishes: {@code [0] ZERGLING vs MARINE_0} (attacker can't target flying), {@code [1]
     * HYDRALISK vs MARINE_1} (attacker can target both) — {@code MARINE_2} sits unpaired/
     * unassigned so tests can exercise {@code Rejection.UnitNotFrontLineOrSupport}.
     */
    private static GameStateBuilder twoSkirmishState(PVector<Skirmish> skirmishes) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(PlaytestFixtures.minimalPlayer(ATTACKER, Faction.OVERMIND))
                .player(defenderWithDefensiveModule())
                .planet(PLANET, 2)
                .unit(ZERGLING, PLANET, 0)
                .unit(HYDRALISK, PLANET, 0)
                .unit(MARINE_0, PLANET, 0)
                .unit(MARINE_1, PLANET, 0)
                .unit(MARINE_2, PLANET, 0)
                .unit(WRAITH, PLANET, 0)
                .stack(
                        new Frame.BattleFrame(BattleStep.ASSIGN_SUPPORT, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.DEFENDER))
                                .withSkirmishes(skirmishes),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    private static PVector<Skirmish> baseSkirmishes(UnitId wraithSupportIn) {
        Skirmish skirmish0 = new Skirmish(ZERGLING, MARINE_0,
                wraithSupportIn.equals(ZERGLING) ? HashTreePSet.singleton(WRAITH) : HashTreePSet.empty());
        Skirmish skirmish1 = new Skirmish(HYDRALISK, MARINE_1,
                wraithSupportIn.equals(HYDRALISK) ? HashTreePSet.singleton(WRAITH) : HashTreePSet.empty());
        return TreePVector.<Skirmish>empty().plus(skirmish0).plus(skirmish1);
    }

    /**
     * Happy path: {@code MARINE_1} (front-line, skirmish 1) swaps with {@code WRAITH} (support,
     * skirmish 0) — {@code WRAITH} enters skirmish 1's own front-line, legal since {@code
     * HYDRALISK} can target flying; {@code MARINE_1} becomes a plain support unit in skirmish 0.
     */
    @Test
    void useDefensiveModuleSwapsAFrontLineUnitWithASupportingUnitAcrossSkirmishes() {
        GameState state = twoSkirmishState(baseSkirmishes(ZERGLING)).build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_1, WRAITH));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.DefensiveModuleUnitsSwapped(ORDER, DEFENDER, MARINE_1, 1, true, WRAITH, 0, false)),
                decided.events());

        GameState folded = Applier.applyAll(state, decided.events());
        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, folded.flow().stack().get(0));
        assertTrue(frame.defensiveModuleUsed());
        assertEquals(new Skirmish(ZERGLING, MARINE_0, HashTreePSet.singleton(MARINE_1)), frame.skirmishes().get(0));
        assertEquals(new Skirmish(HYDRALISK, WRAITH, HashTreePSet.empty()), frame.skirmishes().get(1));
    }

    /**
     * {@code BTL-BW-065}: switching {@code WRAITH} (support, skirmish 1) into skirmish 0's own
     * front-line is refused — {@code ZERGLING}, skirmish 0's attacker, can't target a flying unit.
     */
    @Test
    void useDefensiveModuleRefusesSwappingAFlyingUnitIntoAFrontLineTheOpposingUnitCannotTarget() {
        GameState state = twoSkirmishState(baseSkirmishes(HYDRALISK)).build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_0, WRAITH));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.DefensiveModuleTargetIneligible(WRAITH, RuleId.BTL_BW_065), refused.rejection());
    }

    @Test
    void useDefensiveModuleRefusesWhenUsedByTheAttacker() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(PlaytestFixtures.minimalPlayer(ATTACKER, Faction.OVERMIND))
                .player(defenderWithDefensiveModule())
                .planet(PLANET, 2)
                .unit(ZERGLING, PLANET, 0)
                .unit(HYDRALISK, PLANET, 0)
                .unit(MARINE_0, PLANET, 0)
                .unit(MARINE_1, PLANET, 0)
                .stack(
                        new Frame.BattleFrame(BattleStep.ASSIGN_SUPPORT, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER))
                                .withSkirmishes(baseSkirmishes(ZERGLING)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseDefensiveModule(ATTACKER, ORDER, ZERGLING, HYDRALISK));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.DefensiveModuleDefenderOnly(RuleId.MOD_BW_120), refused.rejection());
    }

    @Test
    void useDefensiveModuleRefusesWithoutTheModuleBuilt() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(PlaytestFixtures.minimalPlayer(ATTACKER, Faction.OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(DEFENDER, Faction.RAYNOR))
                .planet(PLANET, 2)
                .unit(ZERGLING, PLANET, 0)
                .unit(HYDRALISK, PLANET, 0)
                .unit(MARINE_0, PLANET, 0)
                .unit(MARINE_1, PLANET, 0)
                .unit(MARINE_2, PLANET, 0)
                .unit(WRAITH, PLANET, 0)
                .stack(
                        new Frame.BattleFrame(BattleStep.ASSIGN_SUPPORT, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.DEFENDER))
                                .withSkirmishes(baseSkirmishes(ZERGLING)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_1, WRAITH));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ModuleNotOwned(ModuleType.DEFENSIVE, RuleId.MOD_BW_120), refused.rejection());
    }

    @Test
    void useDefensiveModuleRefusesASecondUseInTheSameBattle() {
        GameState state = twoSkirmishState(baseSkirmishes(ZERGLING)).build();
        DecideOutcome first =
                Decider.decide(state, CATALOG, new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_1, WRAITH));
        GameState folded = Applier.applyAll(state, ((DecideOutcome.Decided) first).events());

        DecideOutcome outcome =
                Decider.decide(folded, CATALOG, new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_0, MARINE_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.DefensiveModuleAlreadyUsed(RuleId.MOD_BW_120), refused.rejection());
    }

    @Test
    void useDefensiveModuleRefusesAnAssistUnit() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(PlaytestFixtures.minimalPlayer(ATTACKER, Faction.OVERMIND))
                .player(defenderWithDefensiveModule())
                .planet(PLANET, 2)
                .unit(ZERGLING, PLANET, 0)
                .unit(HYDRALISK, PLANET, 0)
                .unit(MARINE_0, PLANET, 0)
                .unit(MARINE_1, PLANET, 0)
                .unit(MEDIC, PLANET, 0)
                .stack(
                        new Frame.BattleFrame(BattleStep.ASSIGN_SUPPORT, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.DEFENDER))
                                .withSkirmishes(TreePVector.<Skirmish>empty()
                                        .plus(new Skirmish(ZERGLING, MARINE_0, HashTreePSet.singleton(MEDIC)))
                                        .plus(new Skirmish(HYDRALISK, MARINE_1))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseDefensiveModule(DEFENDER, ORDER, MEDIC, MARINE_1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitHasAssist(MEDIC, RuleId.MOD_BW_120), refused.rejection());
    }

    /** The front-line unit of one skirmish may switch with its own supporting unit, named in either order. */
    @Test
    void useDefensiveModuleSwapsFrontLineAndSupportOfTheSameSkirmish() {
        GameState state = twoSkirmishState(baseSkirmishes(HYDRALISK)).build();

        for (Command.UseDefensiveModule command : List.of(
                new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_1, WRAITH),
                new Command.UseDefensiveModule(DEFENDER, ORDER, WRAITH, MARINE_1))) {
            DecideOutcome.Decided decided =
                    assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command));
            GameState folded = Applier.applyAll(state, decided.events());

            Frame.BattleFrame frame = (Frame.BattleFrame) folded.flow().stack().get(0);
            assertEquals(new Skirmish(HYDRALISK, WRAITH, HashTreePSet.singleton(MARINE_1)), frame.skirmishes().get(1));
            assertEquals(new Skirmish(ZERGLING, MARINE_0), frame.skirmishes().get(0));
            assertTrue(frame.defensiveModuleUsed());
        }
    }

    /** {@code RuleId.BTL_BW_065} holds within one skirmish too: a Zergling can't attack a Wraith. */
    @Test
    void useDefensiveModuleRefusesASameSkirmishSwapTheOpponentCouldNotTarget() {
        GameState state = twoSkirmishState(baseSkirmishes(ZERGLING)).build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_0, WRAITH));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.DefensiveModuleTargetIneligible(WRAITH, RuleId.BTL_BW_065), refused.rejection());
    }

    @Test
    void useDefensiveModuleRefusesUnitsHoldingTheSamePosition() {
        GameState state = twoSkirmishState(baseSkirmishes(ZERGLING))
                .build();
        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_0, MARINE_0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.DefensiveModuleUnitsMustDifferSkirmishes(RuleId.MOD_BW_120), refused.rejection());
    }

    @Test
    void useDefensiveModuleRefusesAUnitNotYetFrontLineOrSupport() {
        GameState state = twoSkirmishState(baseSkirmishes(ZERGLING)).build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_0, MARINE_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotFrontLineOrSupport(MARINE_2, RuleId.MOD_BW_120), refused.rejection());
    }

    @Test
    void useDefensiveModuleRefusesAUnitNotOwnedByTheActingPlayer() {
        GameState state = twoSkirmishState(baseSkirmishes(ZERGLING)).build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UseDefensiveModule(DEFENDER, ORDER, MARINE_0, ZERGLING));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitNotInContestedArea(ZERGLING, PLANET, 0, RuleId.MOD_BW_120), refused.rejection());
    }

    /**
     * Apply-fold test (docs/architecture.md §3.1): given a state and the event directly — not
     * routed through {@code decide} — the exact expected next state, independent of whether {@code
     * decide} would ever legally produce this particular event.
     */
    @Test
    void applyDefensiveModuleUnitsSwappedFoldsBothSkirmishesAndMarksTheModuleUsed() {
        GameState state = twoSkirmishState(baseSkirmishes(ZERGLING)).build();
        Event.DefensiveModuleUnitsSwapped event =
                new Event.DefensiveModuleUnitsSwapped(ORDER, DEFENDER, MARINE_1, 1, true, WRAITH, 0, false);

        GameState folded = Applier.apply(state, event);

        Frame.BattleFrame frame = assertInstanceOf(Frame.BattleFrame.class, folded.flow().stack().get(0));
        assertTrue(frame.defensiveModuleUsed());
        assertEquals(new Skirmish(ZERGLING, MARINE_0, HashTreePSet.singleton(MARINE_1)), frame.skirmishes().get(0));
        assertEquals(new Skirmish(HYDRALISK, WRAITH, HashTreePSet.empty()), frame.skirmishes().get(1));
        assertFalse(((Frame.BattleFrame) state.flow().stack().get(0)).defensiveModuleUsed());
    }
}
