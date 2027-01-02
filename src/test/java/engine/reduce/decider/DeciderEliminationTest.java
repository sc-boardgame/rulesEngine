package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.catalog.UnitDefId;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.ResourceCardId;
import engine.state.UnitId;
import engine.state.VictoryResolution;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * M5.7 ({@code RuleId.WIN_BG_080}/{@code RuleId.WIN_BG_090}/{@code RuleId.WIN_BG_100}), continuous:
 * {@code Decider}'s elimination cascade — a command-less, engine-driven consequence resolved
 * entirely inside {@code Decider.decide}'s dispatch seam (mirroring M4.7's own obstruction
 * cascade, {@link DeciderObstructionTest}), not a pseudo-command or a dedicated {@code Rejection}.
 * No new {@code Rejection} exists for an eliminated player acting: {@code RuleId.WIN_BG_100}'s
 * consequences are enforced structurally instead — an eliminated {@code Frame.ExecutionFrame
 * .current} is force-advanced past within the very same {@code decide} call that eliminated him
 * (see {@link #eliminationForcesTheCurrentPlayersReachableOrderToBeDiscardedWithoutACardDraw}), so
 * he can never again be the player a later command is legitimately submitted as.
 */
class DeciderEliminationTest {

    private static final PlanetId PRIDEWATER = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final PlanetId TARSONIS = new PlanetId(CatalogFixtures.TARSONIS.name());
    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlayerId TASSADAR = new PlayerId("tassadar");

    private static Player player(PlayerId id, boolean eliminated) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                eliminated, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static OrderId mobilize(PlayerId player) {
        return new OrderId(player, OrderType.MOBILIZE, false, 0);
    }

    /** {@code player} is executing an order, so he may destroy his own base ({@code RuleId.UNIT_BG_070}). */
    private static Frame[] executing(PlayerId player) {
        OrderId order = mobilize(player);
        return new Frame[] {new Frame.MobilizeFrame(order, PRIDEWATER), new Frame.ExecutionFrame(player, Optional.of(order))};
    }

    /**
     * {@code RuleId.WIN_BG_090}: destroying a player's last base (with no units anywhere) flags him
     * eliminated within the same {@code decide} call — no command needed beyond the voluntary
     * destruction itself (M4.6), and the order being executed ends with him. A third player,
     * Tassadar, sits in the game throughout with no board presence of his own at all (never
     * eliminated by the transition-based {@code WinQuery.isEliminated} check — he never *had*
     * anything to lose) purely so this fixture's roster stays above {@code RuleId.WIN_BG_080}'s
     * two-eliminated-of-three threshold and Kerrigan's own elimination alone stays this test's only
     * concern, not a spurious Elimination Victory.
     */
    @Test
    void destroyingHisLastBaseFlagsThePlayerEliminatedImmediately() {
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .player(player(KERRIGAN, false)).player(player(RAYNOR, false)).player(player(TASSADAR, false))
                .planet(PRIDEWATER, 1).planet(TARSONIS, 1)
                .base(kerriganBase, PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 0), TARSONIS, 0)
                .unit(new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0), TARSONIS, 0)
                .stack(executing(KERRIGAN))
                .order(mobilize(KERRIGAN), PRIDEWATER).order(mobilize(RAYNOR), TARSONIS)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.DestroyBase(KERRIGAN, kerriganBase));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BaseDestroyed(KERRIGAN, kerriganBase),
                        new Event.PlayerEliminated(KERRIGAN),
                        new Event.OrderReturned(mobilize(KERRIGAN), PRIDEWATER),
                        new Event.ExecutionTurnAdvanced(RAYNOR)),
                decided.events());
    }

    /**
     * {@code RuleId.WIN_BG_090}: a Dragoon held on Aldaris's Conclave Fleet card is not on the board,
     * so losing his last base eliminates him, and the Dragoon goes with him ({@code
     * RuleId.WIN_BG_100}). He used to stay in the game with no planet to place an order on ({@code
     * RuleId.PLAN_BG_040}), and the next Planning Phase waited for him forever.
     */
    @Test
    void aUnitHeldOnALeadershipCardDoesNotSaveItsOwnerFromElimination() {
        PlayerId aldaris = new PlayerId("aldaris");
        LeadershipCardId conclaveFleet = new LeadershipCardId(Faction.ALDARIS, Stage.I, 0);
        UnitId dragoon = new UnitId(aldaris, new UnitDefId("protoss_dragoon"), 0);
        BaseId aldarisBase = new BaseId(aldaris, 0);
        GameState state = Applier.apply(new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(aldaris).turnOrder(aldaris, RAYNOR, TASSADAR)
                .player(PlaytestFixtures.minimalPlayer(aldaris, Faction.ALDARIS))
                .player(player(RAYNOR, false)).player(player(TASSADAR, false))
                .planet(PRIDEWATER, 1).planet(TARSONIS, 1)
                .base(aldarisBase, PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 0), TARSONIS, 0)
                .unit(new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0), TARSONIS, 0)
                .stack(executing(aldaris))
                .order(mobilize(aldaris), PRIDEWATER).order(mobilize(RAYNOR), TARSONIS)
                .build(), new Event.UnitsMintedOnLeadershipCard(
                        aldaris, conclaveFleet, HashTreePSet.singleton(dragoon)));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.DestroyBase(aldaris, aldarisBase));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BaseDestroyed(aldaris, aldarisBase),
                        new Event.PlayerEliminated(aldaris),
                        new Event.EliminatedPlayerPiecesRemoved(aldaris, HashTreePSet.singleton(dragoon),
                                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                                HashTreePSet.empty()),
                        new Event.OrderReturned(mobilize(aldaris), PRIDEWATER),
                        new Event.ExecutionTurnAdvanced(RAYNOR)),
                decided.events());
        assertFalse(Applier.applyAll(state, decided.events()).units().containsKey(dragoon));
    }

    /**
     * {@code RuleId.WIN_BG_100}: the instant Kerrigan is eliminated, her one remaining (reachable)
     * order is discarded without effect and the turn hands straight to Raynor — no {@code
     * Event.EventCardDrawn} penalty, unlike ordinary obstruction ({@code RuleId.EXEC_BG_070}), since
     * an eliminated player may not otherwise affect the game at all. Tassadar, as above, is a
     * presence-free bystander purely to keep the roster above {@code RuleId.WIN_BG_080}'s threshold.
     */
    @Test
    void eliminationForcesTheCurrentPlayersReachableOrderToBeDiscardedWithoutACardDraw() {
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        OrderId kerriganOrder = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId raynorOrder = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .player(player(KERRIGAN, false)).player(player(RAYNOR, false)).player(player(TASSADAR, false))
                .planet(PRIDEWATER, 1).planet(TARSONIS, 1)
                .base(kerriganBase, PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 0), TARSONIS, 0)
                .unit(new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0), TARSONIS, 0)
                .stack(executing(KERRIGAN))
                .order(kerriganOrder, PRIDEWATER)
                .order(raynorOrder, TARSONIS)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.DestroyBase(KERRIGAN, kerriganBase));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BaseDestroyed(KERRIGAN, kerriganBase),
                        new Event.PlayerEliminated(KERRIGAN),
                        new Event.OrderReturned(kerriganOrder, PRIDEWATER),
                        new Event.ExecutionTurnAdvanced(RAYNOR)),
                decided.events());
    }

    /**
     * {@code RuleId.WIN_BG_080}: in a three-player game where Kerrigan is already eliminated,
     * Raynor destroying his own last base leaves Tassadar the sole non-eliminated player — the
     * game ends by Elimination Victory immediately, mid-Execution-Phase, without waiting for
     * Regrouping at all.
     */
    @Test
    void theSecondEliminationOfAThreePlayerGameEndsItBySoleSurvivor() {
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .player(player(KERRIGAN, true))
                .player(player(RAYNOR, false))
                .player(player(TASSADAR, false))
                .planet(PRIDEWATER, 1).planet(TARSONIS, 1)
                .base(raynorBase, PRIDEWATER, 0)
                .base(new BaseId(TASSADAR, 0), TARSONIS, 0)
                .unit(new UnitId(TASSADAR, CatalogFixtures.PROTOSS_ZEALOT, 0), TARSONIS, 0)
                .stack(executing(RAYNOR))
                .order(mobilize(RAYNOR), PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.DestroyBase(RAYNOR, raynorBase));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BaseDestroyed(RAYNOR, raynorBase),
                        new Event.PlayerEliminated(RAYNOR),
                        new Event.GameEnded(new VictoryResolution.Elimination(TASSADAR), HashTreePSet.singleton(TASSADAR))),
                decided.events());
    }

    /**
     * {@code RuleId.WIN_BG_100} composing with {@code RuleId.RND_BG_020}: when the order forced out
     * of an eliminated player's hand is the very last order left anywhere, it ends the Execution
     * Phase exactly like a genuine player-driven return would — this is the termination edge case
     * that makes the turn-skip loop provably finite even when it is the one removing orders, not
     * just skipping turns. The cascade then runs straight through the rest of the round (Raynor
     * alone controls TARSONIS's area 0, worth 1 conquest point for real, and is the planet's sole
     * base holder so he also gains both its other resource areas — nowhere near Step 6's 15-point
     * threshold, so nothing ends the game there either), and Step 10's fresh schedule ({@code
     * RuleId.PLAN_BG_010}) excludes Kerrigan entirely — the other half of {@code RuleId.WIN_BG_100}:
     * he may not place orders next round.
     */
    @Test
    void eliminationsForcedDiscardCanEndTheExecutionPhaseAndTheNextRoundsScheduleExcludesHim() {
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        OrderId kerriganOrder = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .player(player(KERRIGAN, false)).player(player(RAYNOR, false)).player(player(TASSADAR, false))
                .planet(PRIDEWATER, 1).planet(TARSONIS, 3)
                .base(kerriganBase, PRIDEWATER, 0)
                .base(new BaseId(RAYNOR, 0), TARSONIS, 0)
                .unit(new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0), TARSONIS, 0)
                .stack(executing(KERRIGAN))
                .order(kerriganOrder, PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.DestroyBase(KERRIGAN, kerriganBase));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BaseDestroyed(KERRIGAN, kerriganBase),
                        new Event.PlayerEliminated(KERRIGAN),
                        new Event.OrderReturned(kerriganOrder, PRIDEWATER),
                        new Event.RegroupingPhaseBegan(),
                        new Event.RegroupingStepAdvanced(engine.state.RegroupingStep.LOSE_RESOURCE_CARDS),
                        new Event.RegroupingStepAdvanced(engine.state.RegroupingStep.GAIN_RESOURCE_CARDS),
                        new Event.ResourceCardGained(RAYNOR, new ResourceCardId.AreaResourceCardId(TARSONIS, 1)),
                        new Event.ResourceCardGained(RAYNOR, new ResourceCardId.AreaResourceCardId(TARSONIS, 2)),
                        new Event.RegroupingStepAdvanced(engine.state.RegroupingStep.RETRIEVE_WORKERS),
                        new Event.RegroupingStepAdvanced(engine.state.RegroupingStep.GAIN_CONQUEST_POINTS),
                        new Event.ConquestPointsGained(RAYNOR, 1),
                        new Event.RegroupingStepAdvanced(engine.state.RegroupingStep.CHECK_NORMAL_VICTORY),
                        new Event.RegroupingStepAdvanced(engine.state.RegroupingStep.CHECK_SPECIAL_VICTORY),
                        new Event.RegroupingStepAdvanced(engine.state.RegroupingStep.PLAY_EVENT_CARDS),
                        new Event.RegroupingStepAdvanced(engine.state.RegroupingStep.DISCARD_COMBAT_CARDS),
                        new Event.FirstPlayerPassed(RAYNOR),
                        new Event.PlanningPhaseBegan(2, RAYNOR, TreePVector.from(List.of(
                                RAYNOR, TASSADAR, RAYNOR, TASSADAR, RAYNOR, TASSADAR, RAYNOR, TASSADAR)))),
                decided.events());
    }
}
