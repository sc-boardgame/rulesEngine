package engine.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.CatalogFixtures;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.state.BattleSide;
import engine.state.CardId;
import engine.state.EventCard;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingBattleDecision;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.RegroupingStep;
import engine.state.Rng;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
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
     * {@code RuleId.PLAN_BG_030}/{@code RuleId.PLAN_BG_060}: the viewer's own placed orders are
     * exposed as an {@code OrderId → PlanetId} join key, correctly per planet even when two of them
     * share an {@code index} across different {@code (type)} piles — the exact case a client mis-maps
     * without this field, since {@code OrderId.index} is minted per {@code (owner, type, special)},
     * not globally per owner (Kerrigan's BUILD#0 and MOBILIZE#0 sit on different planets). Strictly
     * viewer-scoped: no other player's order appears, since that would leak the type/placement facts
     * {@link RedactedOrder} deliberately blurs.
     */
    @Test
    void ownOrdersAreMappedToTheirPlanetsAcrossTypesWhileOthersAreExcluded() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.PlanningFrame(TreePVector.empty()))
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.TARSONIS)
                .order(new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)
                .build();

        PlayerView view = engine.viewFor(state, GameStateFixtures.KERRIGAN);

        assertEquals(2, view.orderLocations().size());
        assertEquals(
                GameStateFixtures.PRIDEWATER,
                view.orderLocations().get(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0)));
        assertEquals(
                GameStateFixtures.TARSONIS,
                view.orderLocations().get(new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0)));
        assertNull(
                view.orderLocations().get(new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0)),
                "another player's order location must never leak into the viewer's join key");
    }

    /**
     * {@code RuleId.PLAN_BG_030}/{@code RuleId.PLAN_BG_060}, from the opposite viewer: Raynor sees
     * only his own order's location, never either of Kerrigan's.
     */
    @Test
    void orderLocationsAreScopedToTheViewerFromEitherSide() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.PlanningFrame(TreePVector.empty()))
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)
                .order(new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.TARSONIS)
                .order(new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)
                .build();

        PlayerView view = engine.viewFor(state, GameStateFixtures.RAYNOR);

        assertEquals(1, view.orderLocations().size());
        assertEquals(
                GameStateFixtures.PRIDEWATER,
                view.orderLocations().get(new OrderId(GameStateFixtures.RAYNOR, OrderType.BUILD, false, 0)));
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

    /**
     * A standalone fix alongside M9.4: {@code withoutHiddenBattleCards} used to rebuild the
     * redacted {@code Frame.BattleFrame} via a constructor that silently defaulted every pending
     * cursor field newer than {@code pendingResolution} back to empty — invisible while those
     * fields stayed empty in every M8.6–M9.3 fixture, a real bug the instant one of them held real
     * state during an active battle a player is actually viewing. The M9.7 consolidation
     * ({@code PendingBattleDecision}) closes the underlying bug class off structurally (a single
     * {@code pending} field, always carried forward by {@code withSkirmishes}), but this still
     * proves the pending cursor survives a player's own view redaction.
     */
    @Test
    void pendingRetreatSurvivesAPlayersOwnView() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        GameState withRetreat = Applier.apply(base, new Event.RetreatPending(order, BattleSide.ATTACKER, 1));

        PlayerView view = engine.viewFor(withRetreat, GameStateFixtures.RAYNOR);

        Frame.BattleFrame frame = (Frame.BattleFrame) view.state().flow().stack().get(0);
        assertEquals(Optional.of(new PendingBattleDecision.Retreat(BattleSide.ATTACKER, 1)), frame.pendingRetreat());
    }

    /** Mirrors {@link #pendingRetreatSurvivesAPlayersOwnView} for a Step-7 {@code awaitingCloakWithdrawal} facet. */
    @Test
    void pendingCloakWithdrawalSurvivesAPlayersOwnView() {
        OrderId order = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        UnitId unit = new UnitId(CatalogFixtures.ZERG_ZERGLING, 0);
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        GameState withCloak = Applier.apply(
                base, new Event.CloakWithdrawalAwaited(order, 0, BattleSide.DEFENDER, unit));

        PlayerView view = engine.viewFor(withCloak, GameStateFixtures.RAYNOR);

        Frame.BattleFrame frame = (Frame.BattleFrame) view.state().flow().stack().get(0);
        assertEquals(
                HashTreePMap.singleton(BattleSide.DEFENDER, unit),
                frame.resolvingSkirmish().orElseThrow().awaitingCloakWithdrawal());
    }

    /**
     * CLAUDE.md "Serialization is proven continuously": the new {@code PMap<OrderId, PlanetId>}
     * shape {@code orderLocations} introduces round-trips (serialize → deserialize → equals) like
     * every other state/view shape. {@code OrderId}/{@code PlanetId} are already {@link
     * java.io.Serializable} state records; this proves the map composing them survives too.
     */
    @Test
    void orderLocationsMapRoundTripsThroughSerialization() {
        PMap<OrderId, PlanetId> original = HashTreePMap.<OrderId, PlanetId>empty()
                .plus(new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)
                .plus(new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.TARSONIS);

        PMap<OrderId, PlanetId> restored = roundTrip(original);

        assertEquals(original, restored);
    }

    @SuppressWarnings("unchecked")
    private static PMap<OrderId, PlanetId> roundTrip(PMap<OrderId, PlanetId> original) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(original);
            }
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (PMap<OrderId, PlanetId>) in.readObject();
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError(e);
        }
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

    /**
     * {@code docs/architecture.md §6} (M6.3): {@code state.rng()} must never reach a client — it
     * would let any viewer replay {@code engine.rng.Prng} forward and predict every future
     * shuffle/draw. {@code viewFor} blanks it to a fixed, non-informative placeholder uniformly,
     * regardless of the real underlying seed/state.
     */
    @Test
    void rngIsNeverExposedToAnyViewer() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .seed(123456789L)
                .build();

        PlayerView kerriganView = engine.viewFor(state, GameStateFixtures.KERRIGAN);
        PlayerView raynorView = engine.viewFor(state, GameStateFixtures.RAYNOR);

        assertEquals(new Rng(0, 0), kerriganView.state().rng());
        assertEquals(new Rng(0, 0), raynorView.state().rng());
    }

    /**
     * {@code docs/architecture.md §6}/{@code RuleId.SET_BG_070} (M6.3): the Event deck's exact
     * card-by-position order must never reach a client either — only its size, the one publicly
     * observable fact about it, survives redaction.
     */
    @Test
    void eventDeckOrderIsNeverExposedButItsSizeIs() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventDeck(CatalogFixtures.EVENT_CARD_NORMAL, CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR)
                .build();

        PlayerView view = engine.viewFor(state, GameStateFixtures.KERRIGAN);

        assertTrue(view.state().eventDeck().isEmpty());
        assertEquals(2, view.eventDeckSize());
    }

    /**
     * {@code docs/architecture.md §6}/{@code RuleId.SET_BG_090}/{@code RuleId.SET_BG_100} (M6.8):
     * "your own hand in full; opponents' hands as counts" extended to {@code combatCardDrawPile}/
     * {@code technologyDeck} — both hidden entirely, with {@code combatCardDrawPileSizes}/{@code
     * technologyDeckSizes} carrying the opaque count replacement (unlike {@code handSizes}, every
     * player's own size is included too — see this milestone's post-M8.7 fix). {@code discardPile}
     * stays verbatim for every viewer, since discarded Combat cards are face-up and physically
     * public.
     */
    @Test
    void opponentHandAndDecksAreRedactedButOwnHandStaysVisible() {
        CardId ownHandCard = new CardId(1);
        CardId opponentHandCard = new CardId(2);
        CardId opponentDeckCard = new CardId(3);
        CardId opponentTechCard = new CardId(4);
        CardId opponentDiscardCard = new CardId(5);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.singleton(ownHandCard), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false);
        Player raynor = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(opponentDeckCard), HashTreePSet.singleton(opponentHandCard),
                HashTreePSet.singleton(opponentDiscardCard), HashTreePSet.singleton(opponentTechCard),
                HashTreePSet.empty(), false);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.PlanningFrame(TreePVector.empty()))
                .player(kerrigan)
                .player(raynor)
                .build();

        PlayerView view = engine.viewFor(state, GameStateFixtures.KERRIGAN);

        Player ownView = view.state().players().get(GameStateFixtures.KERRIGAN);
        assertEquals(HashTreePSet.singleton(ownHandCard), ownView.hand());

        Player opponentView = view.state().players().get(GameStateFixtures.RAYNOR);
        assertTrue(opponentView.hand().isEmpty());
        assertTrue(opponentView.combatCardDrawPile().isEmpty());
        assertTrue(opponentView.technologyDeck().isEmpty());
        assertEquals(HashTreePSet.singleton(opponentDiscardCard), opponentView.discardPile());

        assertEquals(1, view.handSizes().get(GameStateFixtures.RAYNOR));
        assertNull(view.handSizes().get(GameStateFixtures.KERRIGAN), "own hand size isn't restated — it's visible in full");

        assertEquals(1, view.combatCardDrawPileSizes().get(GameStateFixtures.RAYNOR));
        assertEquals(1, view.technologyDeckSizes().get(GameStateFixtures.RAYNOR));
    }

    /**
     * {@code docs/architecture.md §6}, same leak class as {@code state.rng()}/{@code
     * state.eventDeck()} (M6.3), post-M8.7: the viewer's own {@code combatCardDrawPile}/{@code
     * technologyDeck} are face-down, so neither their draw ORDER nor their composition may reach
     * even their own owner — a face-down pile is hidden entirely, same as {@code state.eventDeck()};
     * only {@code combatCardDrawPileSizes}/{@code technologyDeckSizes} carry the pile's size,
     * uniformly for every viewer including the owner himself.
     */
    @Test
    void ownDrawPileAndTechnologyDeckAreHiddenEntirelyButTheirSizeIsExposed() {
        CardId third = new CardId(9);
        CardId first = new CardId(2);
        CardId second = new CardId(5);
        CardId techCard = new CardId(11);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.<CardId>empty().plus(third).plus(first).plus(second), // stored order: 9, 2, 5
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.singleton(techCard), HashTreePSet.empty(),
                false);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN)
                .stack(new Frame.PlanningFrame(TreePVector.empty()))
                .player(kerrigan)
                .build();

        PlayerView view = engine.viewFor(state, GameStateFixtures.KERRIGAN);

        Player ownView = view.state().players().get(GameStateFixtures.KERRIGAN);
        assertTrue(ownView.combatCardDrawPile().isEmpty());
        assertTrue(ownView.technologyDeck().isEmpty());
        assertEquals(3, view.combatCardDrawPileSizes().get(GameStateFixtures.KERRIGAN));
        assertEquals(1, view.technologyDeckSizes().get(GameStateFixtures.KERRIGAN));
    }
}
