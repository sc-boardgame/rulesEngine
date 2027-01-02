package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.CatalogFixtures;
import engine.catalog.Race;
import engine.catalog.ModuleDefId;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.EventCardId;
import engine.state.GameState;
import engine.state.GameStateFixtures;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import engine.state.VictoryKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;

/**
 * M5.2 ({@code RuleId.RND_BG_020}, {@code RuleId.REGR_BG_010}, {@code RuleId.WIN_BG_010}): the
 * Execution Phase's last order returning ends the phase and begins Regrouping, and {@code
 * Frame.GameOverFrame} refuses every command outright — both new, command-less/dispatch-guard
 * behaviors added to {@code Decider}, per docs/plans/m5-regrouping-plan.md's M5.2.
 */
class DeciderRegroupingTransitionTest {

    private static final OrderId KERRIGAN_RESEARCH =
            new OrderId(GameStateFixtures.KERRIGAN, OrderType.RESEARCH, false, 0);
    private static final OrderId KERRIGAN_BUILD =
            new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0);

    /**
     * M5.3's Steps 1–4 cascade plus M5.4's Steps 5–7, folded automatically the instant {@code
     * RegroupingPhaseBegan} fires, for {@code baseTwoPlayerSetup}'s board: no base/transport loses
     * a defender (Step 1), neither player loses their own held card (Step 2 no-op). Step 3 is not
     * a no-op with the real 12-planet galaxy (M6.1/M6.10): Kerrigan is Pridewater's sole base
     * holder, so she also gains its two other empty resource areas (1: GAS, 2: MINERAL); Raynor is
     * Tarsonis's sole base holder, so he also gains its area 2 (MINERAL) — area 1's GAS card he
     * already holds via {@code baseTwoPlayerSetup}. Both have something to retrieve in Step 4
     * (Kerrigan's spent worker plus both players' working assignments). In Step 5, Pridewater's
     * area 0 (Kerrigan's) is worth 0 conquest points for real, but Tarsonis's area 0 (Raynor's,
     * sole control, no resource card there) is worth 1 — the opposite pairing from the old M1 stub
     * — and nobody is anywhere near Step 6's 15-point threshold. {@code
     * engine.reduce.decider.RegroupingDeciderTest} exercises each step's actual content on its own;
     * this fixture just proves the seam fires inline with whatever ended the Execution Phase.
     * Excludes Step 8's opening {@code Event.EventCardsRevealedToOwner} — {@code
     * baseTwoPlayerSetup} seeds Kerrigan with one {@code DrawnUnread} card (index 2), but which
     * other cards he also holds by the time Step 8 opens differs per fixture below (the
     * Event-card-option path draws a second), so each test appends its own.
     */
    private static final List<Event> REGROUPING_CASCADE = List.of(
            new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS),
            new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS),
            new Event.ResourceCardGained(GameStateFixtures.KERRIGAN,
                    new engine.state.ResourceCardId.AreaResourceCardId(GameStateFixtures.PRIDEWATER, 1)),
            new Event.ResourceCardGained(GameStateFixtures.KERRIGAN,
                    new engine.state.ResourceCardId.AreaResourceCardId(GameStateFixtures.PRIDEWATER, 2)),
            new Event.ResourceCardGained(GameStateFixtures.RAYNOR,
                    new engine.state.ResourceCardId.AreaResourceCardId(GameStateFixtures.TARSONIS, 2)),
            new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS),
            new Event.WorkersRetrieved(GameStateFixtures.KERRIGAN),
            new Event.WorkersRetrieved(GameStateFixtures.RAYNOR),
            new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS),
            new Event.ConquestPointsGained(GameStateFixtures.RAYNOR, 1),
            new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY),
            new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY),
            new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS));

    /**
     * {@code Command.ExecuteOrder}'s ordinary no-reachable-steps close-out path (a Build order on
     * a planet where Kerrigan holds no base or unit at all, {@code RuleId.BLD_BG_070} — Research's
     * own {@code ExecuteOrder} path became real at M10.2, so it no longer closes in one command;
     * see {@code GameStateFixtures.twoPlayerExecutionPhaseWithOnlyOneBuildOrderLeftAndNoReachableSteps})
     * emits {@code Event.RegroupingPhaseBegan} instead of {@code Event.ExecutionTurnAdvanced} once
     * this order is the very last one left anywhere.
     */
    @Test
    void executingTheLastOrderOfTheExecutionPhaseEndsItAndBeginsRegrouping() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithOnlyOneBuildOrderLeftAndNoReachableSteps();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, KERRIGAN_BUILD));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        List<Event> expected = new ArrayList<>(List.of(
                new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(10)),
                new Event.OrderReturned(KERRIGAN_BUILD, GameStateFixtures.TARSONIS),
                new Event.RegroupingPhaseBegan()));
        expected.addAll(REGROUPING_CASCADE);
        expected.add(new Event.EventCardsRevealedToOwner(
                GameStateFixtures.KERRIGAN, HashTreePSet.from(List.of(new EventCardId(2), new EventCardId(10)))));
        assertEquals(expected, decided.events());
    }

    /**
     * {@code Command.TakeEventCardOption}'s voluntary-forfeiture path also ends the phase, with
     * the forced draw still preceding the return, exactly like the ordinary case.
     */
    @Test
    void takingTheEventCardOptionOnTheLastOrderEndsExecutionAndBeginsRegrouping() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithOnlyOneOrderLeft();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.TakeEventCardOption(GameStateFixtures.KERRIGAN, KERRIGAN_RESEARCH));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        List<Event> expected = new ArrayList<>(List.of(
                new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(10)),
                new Event.OrderReturned(KERRIGAN_RESEARCH, GameStateFixtures.PRIDEWATER),
                new Event.RegroupingPhaseBegan()));
        expected.addAll(REGROUPING_CASCADE);
        expected.add(new Event.EventCardsRevealedToOwner(
                GameStateFixtures.KERRIGAN, HashTreePSet.from(List.of(new EventCardId(2), new EventCardId(10)))));
        assertEquals(expected, decided.events());
    }

    /**
     * {@code Command.PassBuildStep}'s last-reachable-sub-step close-out path (the frame already at
     * {@code BuildStep.BASE}, the fixed order's last step) ends the phase the same way.
     */
    @Test
    void passingTheLastBuildStepOfTheLastOrderEndsExecutionAndBeginsRegrouping() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOnlyOrderInBuildFrameAtBaseStep();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PassBuildStep(GameStateFixtures.KERRIGAN, KERRIGAN_BUILD));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        List<Event> expected = new ArrayList<>(List.of(
                new Event.OrderReturned(KERRIGAN_BUILD, GameStateFixtures.PRIDEWATER),
                new Event.RegroupingPhaseBegan()));
        expected.addAll(REGROUPING_CASCADE);
        expected.add(new Event.EventCardsRevealedToOwner(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new EventCardId(2))));
        assertEquals(expected, decided.events());
    }

    /**
     * {@code Rejection.GameOver}: once {@code Frame.GameOverFrame} sits on top of the stack, every
     * {@code Command} variant is refused, checked once at the very top of {@code decide}'s public
     * dispatcher — even though nothing in the engine can push this frame until M5.4.
     */
    @Test
    void gameOverFrameRefusesEveryCommandVariant() {
        GameState state = GameStateFixtures.twoPlayerGameOver();

        for (Command command : everyCommandVariant()) {
            DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), command);
            Rejection.GameOver rejection = assertInstanceOf(
                    Rejection.GameOver.class,
                    assertInstanceOf(DecideOutcome.Refused.class, outcome, command.getClass().getSimpleName())
                            .rejection(),
                    command.getClass().getSimpleName());
            assertEquals(RuleId.WIN_BG_020, rejection.rule(), command.getClass().getSimpleName());
        }
    }

    /**
     * {@code Rejection.GameOver.rule()} names whichever {@code WIN-BG-*} rule actually produced the
     * frame's own {@code VictoryResolution} — exercises every branch of {@code Decider}'s private
     * {@code victoryRuleId} mapping, now reached through {@code resolution.kind()} rather than a
     * stored enum.
     */
    @Test
    void gameOverFrameCitesTheRuleThatEndedTheGameForEachVictoryKind() {
        assertVictoryRule(VictoryKind.NORMAL, RuleId.WIN_BG_020);
        assertVictoryRule(VictoryKind.SPECIAL, RuleId.WIN_BG_040);
        assertVictoryRule(VictoryKind.END_GAME, RuleId.WIN_BG_070);
        assertVictoryRule(VictoryKind.ELIMINATION, RuleId.WIN_BG_080);
    }

    private static void assertVictoryRule(VictoryKind kind, RuleId expected) {
        GameState state = GameStateFixtures.twoPlayerGameOver(GameStateFixtures.victoryResolution(kind));

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, KERRIGAN_RESEARCH));

        Rejection.GameOver rejection = assertInstanceOf(Rejection.GameOver.class,
                assertInstanceOf(DecideOutcome.Refused.class, outcome).rejection());
        assertEquals(expected, rejection.rule(), kind.toString());
    }

    private static List<Command> everyCommandVariant() {
        var kerrigan = GameStateFixtures.KERRIGAN;
        var char_ = GameStateFixtures.PRIDEWATER;
        Map<ResourceCardId, Integer> noPayment = Map.of();
        return List.of(
                new Command.PlaceOrder(kerrigan, OrderType.MOBILIZE, char_, false),
                new Command.RevealOrder(kerrigan, char_),
                new Command.ExecuteOrder(kerrigan, KERRIGAN_RESEARCH),
                new Command.TakeEventCardOption(kerrigan, KERRIGAN_RESEARCH),
                new Command.PassBuildStep(kerrigan, KERRIGAN_BUILD),
                new Command.MoveUnit(kerrigan, KERRIGAN_RESEARCH, new UnitId(kerrigan, CatalogFixtures.ZERG_ZERGLING, 0), 0),
                new Command.PassMobilizeStep(kerrigan, KERRIGAN_RESEARCH),
                new Command.BuildWorkers(kerrigan, KERRIGAN_BUILD, 1, new Payment(noPayment), false),
                new Command.BuildTransport(kerrigan, KERRIGAN_BUILD, new RouteId(0), new Payment(noPayment), false),
                new Command.BuildUnit(kerrigan, KERRIGAN_BUILD, CatalogFixtures.ZERG_ZERGLING, 0, new Payment(noPayment), Set.of(), false),
                new Command.BuildBase(kerrigan, KERRIGAN_BUILD, 0, new Payment(noPayment), false),
                new Command.PurchaseBuildingOrModule(kerrigan, KERRIGAN_BUILD,
                        new Command.PurchaseBuildingOrModule.Upgrade.Module(
                                new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT)), new Payment(noPayment), false),
                new Command.DestroyUnit(kerrigan, new UnitId(kerrigan, CatalogFixtures.ZERG_ZERGLING, 0)),
                new Command.DestroyBase(kerrigan, new BaseId(kerrigan, 0)),
                new Command.DestroyTransport(kerrigan, new TransportId(kerrigan, 0)),
                new Command.PlayEventCard(kerrigan, new EventCardId(2)),
                new Command.DeclineEventCards(kerrigan));
    }
}
