package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.state.EventCardId;
import engine.state.GameState;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * M4.7 ({@code EXEC-BG-070}, composing with the already-implemented {@code EXEC-BG-080}):
 * {@code Decider}'s obstruction cascade — a command-less, engine-driven transition resolved
 * entirely inside {@code Decider.decide} rather than a pseudo-command, per
 * {@code docs/plans/m4-build-order-plan.md}'s M4.7.
 */
class DeciderObstructionTest {

    private static final PlanetId PRIDEWATER = GameStateFixtures.PRIDEWATER;
    private static final PlanetId TARSONIS = GameStateFixtures.TARSONIS;

    /**
     * A single obstructed player's turn resolves automatically with no command from any client:
     * Raynor's only remaining order stays buried once Kerrigan's order returns via {@code
     * Command.TakeEventCardOption} (Kerrigan holds a base/unit on PRIDEWATER, so her RESEARCH
     * order's own {@code Command.ExecuteOrder} path is real as of M10.2 and no longer closes in
     * one command — voluntary forfeiture still does, order-type-agnostic, with its own forced
     * draw), so the cascade forces Raynor's draw too and hands the turn on to Kerrigan (not
     * obstructed) in the same {@code decide} call.
     */
    @Test
    void anObstructedPlayerIsAutomaticallyDrawnPastWithinTheSameDecideCall() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithSingleObstruction();
        OrderId kerriganResearch = new OrderId(GameStateFixtures.KERRIGAN, OrderType.RESEARCH, false, 0);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.TakeEventCardOption(GameStateFixtures.KERRIGAN, kerriganResearch));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(10)),
                        new Event.OrderReturned(kerriganResearch, PRIDEWATER),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR),
                        new Event.EventCardDrawn(GameStateFixtures.RAYNOR, new EventCardId(11)),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.KERRIGAN)),
                decided.events());
    }

    /**
     * A chain of two consecutively-obstructed players (Raynor, then Tassadar) both resolve within
     * one {@code Decider.decide} call before landing on Kerrigan, who is not obstructed — the
     * local fold is load-bearing here: Tassadar's obstruction can only be checked correctly after
     * Raynor's forced draw/turn-advance has already been folded.
     */
    @Test
    void aChainOfConsecutivelyObstructedPlayersAllResolveWithinOneDecideCall() {
        GameState state = GameStateFixtures.threePlayerExecutionPhaseWithConsecutiveObstruction();
        OrderId kerriganSecondBuild = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, kerriganSecondBuild));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(10)),
                        new Event.OrderReturned(kerriganSecondBuild, PRIDEWATER),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR),
                        new Event.EventCardDrawn(GameStateFixtures.RAYNOR, new EventCardId(11)),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.TASSADAR),
                        new Event.EventCardDrawn(GameStateFixtures.TASSADAR, new EventCardId(12)),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.KERRIGAN)),
                decided.events(),
                "the cascade must terminate within turnOrder.size() (3) synthesized steps");
    }

    /**
     * {@code EXEC-BG-080} composes with the cascade: Raynor has already executed all four of his
     * orders and is silently skipped (no synthesized event for him at all, via {@code
     * ExecutionTurnQuery.nextTurn}'s own zero-orders filter), while Tassadar — genuinely obstructed
     * — is forced to draw before the turn lands on Kerrigan.
     */
    @Test
    void aFinishedPlayerIsBypassedWhileAnObstructedPlayerStillDrawsInTheSameCascade() {
        GameState state = GameStateFixtures.threePlayerExecutionPhaseMixedWithFinishedPlayer();
        OrderId kerriganSecondBuild = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 1);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.ExecuteOrder(GameStateFixtures.KERRIGAN, kerriganSecondBuild));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(10)),
                        new Event.OrderReturned(kerriganSecondBuild, TARSONIS),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.TASSADAR),
                        new Event.EventCardDrawn(GameStateFixtures.TASSADAR, new EventCardId(11)),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.KERRIGAN)),
                decided.events(),
                "Raynor (finished) must not appear anywhere in the event list");
    }

    /**
     * The very first player of Execution can be obstructed from turn one: Kerrigan's four orders
     * are all buried under Raynor's the instant Raynor's last placement of the round emits
     * {@code Event.ExecutionPhaseBegan} — the cascade must fire off that event just as readily as
     * off {@code Event.ExecutionTurnAdvanced}.
     */
    @Test
    void theFirstPlayerOfExecutionCanBeObstructedFromTurnOne() {
        GameState state = GameStateFixtures.twoPlayerRoundStartWithFirstPlayerObstructedAtRoundEnd();
        OrderId raynorLast = new OrderId(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, false, 1);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlaceOrder(GameStateFixtures.RAYNOR, OrderType.MOBILIZE, PRIDEWATER, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.OrderPlaced(raynorLast, PRIDEWATER),
                        new Event.ExecutionPhaseBegan(GameStateFixtures.KERRIGAN),
                        new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(0)),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR)),
                decided.events());
    }

    /**
     * A non-obstructed transition produces no synthesized events at all — no regression on
     * M4.2/M4.3's existing golden replays, which never put any player in an obstructed state.
     */
    @Test
    void aNonObstructedTransitionSynthesizesNoExtraEvents() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 3);

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.TakeEventCardOption(GameStateFixtures.KERRIGAN, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(3, decided.events().size(), "EventCardDrawn + OrderReturned + ExecutionTurnAdvanced, nothing more");
    }
}
