package engine.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.CatalogFixtures;
import engine.event.Event;
import engine.state.EventCard;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.RegroupingStep;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * {@code viewFor} smoke test (docs/implementation-plan.md M3): built through the same redaction
 * mechanism as {@link EventRedactor}, so a freshly-bootstrapped view agrees with what the
 * (redacted) event history already told a player — for either player, since
 * {@code RuleId.PLAN_BG_060} redacts uniformly.
 */
class PlayerViewTest {

    private final Engine engine = new EngineImpl(CatalogFixtures.m1Stub());

    @Test
    void ordersAreExposedOnlyThroughTheRedactedStacksNeverTheRawState() {
        GameState state = GameStateFixtures.twoPlayerMidGame(); // Kerrigan placed a BUILD order at PRIDEWATER#0

        PlayerView view = engine.viewFor(state, GameStateFixtures.RAYNOR);

        assertTrue(view.state().orders().isEmpty());
        assertTrue(view.state().orderStacks().isEmpty());
        assertEquals(
                TreePVector.singleton(new RedactedOrder(GameStateFixtures.KERRIGAN)),
                view.orderStacks().get(GameStateFixtures.PRIDEWATER));
    }

    @Test
    void theOwnersOwnViewAlsoHidesTheOrdersType() {
        GameState state = GameStateFixtures.twoPlayerMidGame();

        PlayerView view = engine.viewFor(state, GameStateFixtures.KERRIGAN);

        assertEquals(
                TreePVector.singleton(new RedactedOrder(GameStateFixtures.KERRIGAN)),
                view.orderStacks().get(GameStateFixtures.PRIDEWATER));
    }

    @Test
    void aFreshlyBootstrappedViewAgreesWithTheRedactedEventHistory() {
        GameState state = GameStateFixtures.twoPlayerMidGame();
        Event.OrderPlaced placed = new Event.OrderPlaced(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER);

        RedactedEvent.OrderPlaced fromEvent =
                (RedactedEvent.OrderPlaced) EventRedactor.redact(placed, GameStateFixtures.RAYNOR);
        RedactedOrder fromView = engine.viewFor(state, GameStateFixtures.RAYNOR)
                .orderStacks().get(GameStateFixtures.PRIDEWATER).get(0);

        assertEquals(new RedactedOrder(fromEvent.owner()), fromView);
    }

    /**
     * {@code RuleId.EXEC_BG_060}: a non-owner never sees a {@code DrawnUnread} card's identity —
     * only an opaque per-holder count. {@code baseTwoPlayerSetup} already seeds Kerrigan with one.
     */
    @Test
    void drawnEventCardsAreExposedOnlyAsOpaqueCountsNeverTheirIdentity() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();

        PlayerView view = engine.viewFor(state, GameStateFixtures.RAYNOR);

        assertTrue(view.state().eventCards().values().stream()
                .noneMatch(card -> card.location() instanceof EventCardLocation.DrawnUnread));
        assertEquals(1, view.drawnEventCardCounts().getOrDefault(GameStateFixtures.KERRIGAN, 0));
    }

    /** {@code RuleId.EXEC_BG_060}: secret from everyone, including the holder himself. */
    @Test
    void theHoldersOwnViewAlsoHidesWhichCardTheyDrew() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();

        PlayerView view = engine.viewFor(state, GameStateFixtures.KERRIGAN);

        assertTrue(view.state().eventCards().values().stream()
                .noneMatch(card -> card.location() instanceof EventCardLocation.DrawnUnread));
        assertEquals(1, view.drawnEventCardCounts().getOrDefault(GameStateFixtures.KERRIGAN, 0));
    }

    /**
     * {@code RuleId.REGR_BG_140}: once Step 8 opens, a {@code Revealed} card's identity is exposed
     * to its own holder — the first asymmetric case, unlike {@code DrawnUnread}'s uniform hiding.
     */
    @Test
    void theOwnersOwnViewExposesHisRevealedCardsIdentity() {
        GameState state = twoPlayerRegroupingStepEightWithKerriganHoldingOneRevealedCard();

        PlayerView view = engine.viewFor(state, GameStateFixtures.KERRIGAN);

        assertEquals(
                new EventCard(
                        CatalogFixtures.EVENT_CARD_NORMAL,
                        new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN)),
                view.state().eventCards().get(CatalogFixtures.EVENT_CARD_NORMAL));
        assertEquals(0, view.drawnEventCardCounts().getOrDefault(GameStateFixtures.KERRIGAN, 0));
    }

    /**
     * {@code RuleId.REGR_BG_140}: a non-owner sees only an opaque count for the same {@code
     * Revealed} card — indistinguishable from a still-unread one.
     */
    @Test
    void aNonOwnersViewHidesAnotherPlayersRevealedCardBehindAnOpaqueCount() {
        GameState state = twoPlayerRegroupingStepEightWithKerriganHoldingOneRevealedCard();

        PlayerView view = engine.viewFor(state, GameStateFixtures.RAYNOR);

        assertTrue(view.state().eventCards().values().stream()
                .noneMatch(card -> card.location() instanceof EventCardLocation.Revealed));
        assertEquals(1, view.drawnEventCardCounts().getOrDefault(GameStateFixtures.KERRIGAN, 0));
    }

    private static GameState twoPlayerRegroupingStepEightWithKerriganHoldingOneRevealedCard() {
        return new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(
                        CatalogFixtures.EVENT_CARD_NORMAL,
                        new EventCardLocation.Revealed(GameStateFixtures.KERRIGAN))
                .build();
    }
}
