package engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GuardTokenId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * {@code DEF-BW-010}…{@code 040}, {@code BTL-BW-035} (BW6): {@code LegalCommandGenerator} proves
 * the Defend order's own commands are genuinely enumerable through {@code Engine.legalCommands} —
 * {@code DefendDeciderTest}/{@code GuardTokenBattleDeciderTest} already cover each command's own
 * decider behavior; this class proves the enumerators surface exactly the legal ones.
 */
class DefendOrderLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private final Engine engine = new EngineImpl(CATALOG);

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlanetId PRIDEWATER = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final UnitId ZERGLING_0 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);

    @Test
    void legalCommandsOffersUseDefendOrderOnlyForFriendlyAreas() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        assertTrue(offered.contains(new Command.UseDefendOrder(KERRIGAN, PRIDEWATER, 0)));
        assertFalse(offered.contains(new Command.UseDefendOrder(KERRIGAN, PRIDEWATER, 1)));
    }

    @Test
    void legalCommandsOffersMoveAndPassOnceADefendFrameIsOpen() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(
                        new Frame.DefendFrame(KERRIGAN, PRIDEWATER, 2),
                        new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        assertTrue(offered.contains(new Command.MoveUnitForDefend(KERRIGAN, ZERGLING_0)));
        assertTrue(offered.contains(new Command.PassDefendMoveUnits(KERRIGAN)));
        // Raynor isn't the Defend frame's own player (PLAN-BW-055 keeps Kerrigan at pending.get(0)).
        assertFalse(engine.legalCommands(state, RAYNOR).contains(new Command.PassDefendMoveUnits(RAYNOR)));
    }

    @Test
    void legalCommandsOffersUseGuardTokenOnlyForTheDefendersOwnTokenInTheContestedArea() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GuardTokenId defenderToken = new GuardTokenId(RAYNOR, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .guardToken(defenderToken, PRIDEWATER, 0)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, order, PRIDEWATER, 0, KERRIGAN, RAYNOR)
                                .withAwaiting(Optional.of(BattleSide.DEFENDER)),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();

        List<Command> offered = engine.legalCommands(state, RAYNOR);

        assertTrue(offered.contains(new Command.UseGuardToken(RAYNOR, order, defenderToken)));
        assertFalse(engine.legalCommands(state, KERRIGAN).contains(
                new Command.UseGuardToken(KERRIGAN, order, defenderToken)));
    }

    /**
     * {@code BTL-BW-035} (gap-fix — see {@code
     * docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md}): unlike every other Step-2
     * command, {@code UseGuardToken} is offered to the defender even while {@code awaiting} still
     * names the attacker — the direct {@code legalCommands} proof that it no longer shares {@code
     * BTL-BG-030}'s turn cursor.
     */
    @Test
    void legalCommandsOffersUseGuardTokenEvenWhileTheAttackersTurnIsStillAwaited() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GuardTokenId defenderToken = new GuardTokenId(RAYNOR, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .guardToken(defenderToken, PRIDEWATER, 0)
                .stack(
                        new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, order, PRIDEWATER, 0, KERRIGAN, RAYNOR)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER)),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();

        List<Command> offered = engine.legalCommands(state, RAYNOR);

        assertTrue(offered.contains(new Command.UseGuardToken(RAYNOR, order, defenderToken)));
    }

    /**
     * Fortified Position (BW11): Step 8 offers the card once per genuinely friendly area, as a
     * {@code DefendOrderChoice}; once its Defend order is open above the {@code
     * Frame.RegroupingFrame}, the holder is offered the same Move Units and pass commands a
     * Planning-Phase Defend order gets.
     */
    @Test
    void legalCommandsOffersFortifiedPositionPerFriendlyAreaAndItsDefendCommandsAfterward() {
        EventCardId fortifiedPosition = CATALOG.eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().printedName().equals("Fortified Position"))
                .map(java.util.Map.Entry::getKey)
                .findFirst().orElseThrow();
        UnitId zergling1 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .unit(zergling1, PRIDEWATER, 1)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(fortifiedPosition, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        List<Command> offered = engine.legalCommands(state, KERRIGAN);

        Command defendArea0 = new Command.PlayEventCard(
                KERRIGAN, fortifiedPosition, new EventCardResolution.DefendOrderChoice(PRIDEWATER, 0));
        assertTrue(offered.contains(defendArea0));
        assertTrue(offered.contains(new Command.PlayEventCard(
                KERRIGAN, fortifiedPosition, new EventCardResolution.DefendOrderChoice(PRIDEWATER, 1))));
        assertFalse(offered.contains(new Command.PlayEventCard(
                KERRIGAN, fortifiedPosition, new EventCardResolution.DefendOrderChoice(PRIDEWATER, 2))));

        GameState defending = ((ReduceResult.Reduced) engine.reduce(state, defendArea0)).state();
        List<Command> duringDefend = engine.legalCommands(defending, KERRIGAN);
        assertTrue(duringDefend.contains(new Command.MoveUnitForDefend(KERRIGAN, zergling1)));
        assertTrue(duringDefend.contains(new Command.PassDefendMoveUnits(KERRIGAN)));
        assertFalse(engine.legalCommands(defending, RAYNOR).contains(new Command.PassDefendMoveUnits(RAYNOR)));
    }
}
