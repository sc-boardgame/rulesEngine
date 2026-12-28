package engine.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Stage;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.state.BattleSide;
import engine.state.CardId;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingBattleDecision;
import engine.state.Player;
import engine.state.RegroupingStep;
import engine.state.Rng;
import engine.state.Skirmish;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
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
        UnitId unit = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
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
     * {@code RuleId.BTL_BG_150} (D5, {@code docs/plans/refactor-skirmish-pipeline-plan.md}): before
     * this fix, {@code withoutHiddenBattleCards} inferred "this skirmish's cards are public" from
     * {@code awaitingTargetChoice} being non-empty. A skirmish that has already revealed its cards
     * and then parks on a <em>cloak withdrawal</em> instead (no outstanding target choice at all)
     * kept its cards hidden under that proxy — wrong per {@code BTL-BG-150}'s "both players
     * simultaneously flip... face-up", which makes a skirmish's cards public the instant they
     * flip, independent of which barrier it parks on afterward. Both viewers, owner and opponent
     * alike, must see the real card identities once {@code cardsRevealed} is set.
     */
    @Test
    void aRevealedSkirmishStaysVisibleToBothPlayersEvenWhenItParksOnACloakWithdrawalInstead() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Frame.BattleFrame battleFrame = (Frame.BattleFrame) base.flow().stack().get(0);
        UnitId attackerUnit = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId defenderUnit = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        CardId attackerStandard = new CardId(213);
        CardId defenderStandard = new CardId(214);
        Skirmish.CardPlacement attackerCards =
                new Skirmish.CardPlacement(Optional.of(attackerStandard), Optional.empty(), false);
        Skirmish.CardPlacement defenderCards =
                new Skirmish.CardPlacement(Optional.of(defenderStandard), Optional.empty(), false);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(), attackerCards, defenderCards, HashTreePSet.empty())
                .withCardsRevealed(true);
        PendingBattleDecision.SkirmishResolution pending = PendingBattleDecision.SkirmishResolution.beginning(0)
                .withAwaitingCloakWithdrawal(HashTreePMap.singleton(BattleSide.DEFENDER, defenderUnit));
        Frame.BattleFrame updatedFrame = battleFrame.withSkirmishes(TreePVector.singleton(skirmish))
                .withPending(Optional.of(pending));
        Flow updatedFlow = new Flow(
                base.flow().round(), base.flow().firstPlayer(), base.flow().turnOrder(),
                base.flow().stack().with(0, updatedFrame));
        GameState withSkirmish = new GameState(
                updatedFlow, base.rng(), base.ruleset(), base.players(), base.planets(), base.routes(), base.units(),
                base.orders(), base.orderStacks(), base.bases(), base.installations(), base.transports(), base.resourceCards(),
                base.eventCards(), base.eventDeck(), base.guardTokens(), base.conquestPointTokens());

        PlayerView ownersView = engine.viewFor(withSkirmish, GameStateFixtures.KERRIGAN);
        PlayerView opponentsView = engine.viewFor(withSkirmish, GameStateFixtures.RAYNOR);

        Frame.BattleFrame ownersFrame = (Frame.BattleFrame) ownersView.state().flow().stack().get(0);
        Frame.BattleFrame opponentsFrame = (Frame.BattleFrame) opponentsView.state().flow().stack().get(0);
        assertEquals(Optional.of(attackerStandard), ownersFrame.skirmishes().get(0).attackerCards().standard());
        assertEquals(Optional.of(attackerStandard), opponentsFrame.skirmishes().get(0).attackerCards().standard());
        assertEquals(Optional.of(defenderStandard), ownersFrame.skirmishes().get(0).defenderCards().standard());
        assertEquals(Optional.of(defenderStandard), opponentsFrame.skirmishes().get(0).defenderCards().standard());
    }

    /**
     * {@code BTL-BG-080}: a deck-drawn standard card is a blind draw the player never saw — the
     * bootstrap/reconnect channel must hide it from its own drawer too, mirroring {@link
     * EventRedactorTest#combatCardPlacedFromDeckHidesTheStandardCardEvenFromItsOwnDrawer}. Unlike a
     * hand-played card (visible to its own player, see {@link
     * #pendingRetreatSurvivesAPlayersOwnView}'s sibling tests), a {@code standardFromDeck} card
     * must stay hidden even to {@code battleFrame.attacker()} himself.
     */
    @Test
    void aDeckDrawnStandardCardIsHiddenFromItsOwnDrawersOwnView() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Frame.BattleFrame battleFrame = (Frame.BattleFrame) base.flow().stack().get(0);
        UnitId attackerUnit = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId defenderUnit = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        CardId standardCard = new CardId(204);
        Skirmish.CardPlacement attackerCards =
                new Skirmish.CardPlacement(Optional.of(standardCard), Optional.empty(), true);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(), attackerCards, Skirmish.CardPlacement.empty(),
                HashTreePSet.empty());
        Frame.BattleFrame updatedFrame = battleFrame.withSkirmishes(TreePVector.singleton(skirmish));
        Flow updatedFlow = new Flow(
                base.flow().round(), base.flow().firstPlayer(), base.flow().turnOrder(),
                base.flow().stack().with(0, updatedFrame));
        GameState withSkirmish = new GameState(
                updatedFlow, base.rng(), base.ruleset(), base.players(), base.planets(), base.routes(), base.units(),
                base.orders(), base.orderStacks(), base.bases(), base.installations(), base.transports(), base.resourceCards(),
                base.eventCards(), base.eventDeck(), base.guardTokens(), base.conquestPointTokens());

        PlayerView ownDrawersView = engine.viewFor(withSkirmish, GameStateFixtures.KERRIGAN);
        PlayerView opponentsView = engine.viewFor(withSkirmish, GameStateFixtures.RAYNOR);

        Frame.BattleFrame ownDrawersFrame = (Frame.BattleFrame) ownDrawersView.state().flow().stack().get(0);
        Frame.BattleFrame opponentsFrame = (Frame.BattleFrame) opponentsView.state().flow().stack().get(0);
        assertEquals(Optional.empty(), ownDrawersFrame.skirmishes().get(0).attackerCards().standard());
        assertEquals(Optional.empty(), opponentsFrame.skirmishes().get(0).attackerCards().standard());
        assertTrue(ownDrawersFrame.skirmishes().get(0).attackerCards().standardFromDeck());
    }

    /**
     * Sibling of {@link #aDeckDrawnStandardCardIsHiddenFromItsOwnDrawersOwnView}: a deck-drawn
     * standard card forced face-up by a card-play constraint (e.g. Advanced Reconnaissance/
     * Parasite) is revealed to its own drawer too — {@code BTL-BG-080}'s blind draw is overridden
     * for every viewer including the drawer, mirroring {@link
     * EventRedactorTest#combatCardPlacedFromDeckRevealsTheStandardCardToEveryViewerWhenForcedFaceUp}
     * (gap-fix, {@code docs/plans/gap-fix-reconnect-faceup-card-reveal-plan.md}).
     */
    @Test
    void aForcedFaceUpDeckDrawnStandardCardIsRevealedToItsOwnDrawersOwnView() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Frame.BattleFrame battleFrame = (Frame.BattleFrame) base.flow().stack().get(0);
        UnitId attackerUnit = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId defenderUnit = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        CardId standardCard = new CardId(204);
        Skirmish.CardPlacement attackerCards =
                new Skirmish.CardPlacement(Optional.of(standardCard), Optional.empty(), true, true);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(), attackerCards, Skirmish.CardPlacement.empty(),
                HashTreePSet.empty());
        Frame.BattleFrame updatedFrame = battleFrame.withSkirmishes(TreePVector.singleton(skirmish));
        Flow updatedFlow = new Flow(
                base.flow().round(), base.flow().firstPlayer(), base.flow().turnOrder(),
                base.flow().stack().with(0, updatedFrame));
        GameState withSkirmish = new GameState(
                updatedFlow, base.rng(), base.ruleset(), base.players(), base.planets(), base.routes(), base.units(),
                base.orders(), base.orderStacks(), base.bases(), base.installations(), base.transports(), base.resourceCards(),
                base.eventCards(), base.eventDeck(), base.guardTokens(), base.conquestPointTokens());

        PlayerView ownDrawersView = engine.viewFor(withSkirmish, GameStateFixtures.KERRIGAN);

        Frame.BattleFrame ownDrawersFrame = (Frame.BattleFrame) ownDrawersView.state().flow().stack().get(0);
        assertEquals(Optional.of(standardCard), ownDrawersFrame.skirmishes().get(0).attackerCards().standard());
        assertTrue(ownDrawersFrame.skirmishes().get(0).attackerCards().standardFromDeck());
        assertTrue(ownDrawersFrame.skirmishes().get(0).attackerCards().faceUp());
    }

    /**
     * (post-M11.6 gap-fix): before this fix, a reconnecting owner's bootstrap snapshot had no way
     * to recover whether his own already-placed card was forced face-up (Advanced Reconnaissance/
     * Parasite) or still ordinary/secret — {@code faceUp} wasn't real {@code GameState} at all. Now
     * that {@code Skirmish.CardPlacement} persists it, both the owner's and the opponent's own
     * bootstrap view expose {@code faceUp() == true} — {@code blanked}/{@code
     * hideOwnDeckDrawnStandard} carry it through untouched, the same "never itself a hidden fact"
     * treatment {@code standardFromDeck} already gets. Card *identity* redaction for a non-owner now
     * also mirrors this (gap-fix, {@code docs/plans/gap-fix-reconnect-faceup-card-reveal-plan.md}):
     * a non-owner who legitimately saw this card revealed via the live {@code EventRedactor} stream
     * must see it again on reconnect, so {@code blanked} now returns the card identity too once
     * {@code faceUp} is set — matching {@code EventRedactor}'s own {@code faceUp} gate exactly.
     */
    @Test
    void aForcedFaceUpCardPlacementSurvivesBothPlayersOwnBootstrapView() {
        GameState base = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Frame.BattleFrame battleFrame = (Frame.BattleFrame) base.flow().stack().get(0);
        UnitId attackerUnit = new UnitId(GameStateFixtures.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId defenderUnit = new UnitId(GameStateFixtures.RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        CardId standardCard = new CardId(212);
        Skirmish.CardPlacement attackerCards =
                new Skirmish.CardPlacement(Optional.of(standardCard), Optional.empty(), false, true);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(), attackerCards, Skirmish.CardPlacement.empty(),
                HashTreePSet.empty());
        Frame.BattleFrame updatedFrame = battleFrame.withSkirmishes(TreePVector.singleton(skirmish));
        Flow updatedFlow = new Flow(
                base.flow().round(), base.flow().firstPlayer(), base.flow().turnOrder(),
                base.flow().stack().with(0, updatedFrame));
        GameState withSkirmish = new GameState(
                updatedFlow, base.rng(), base.ruleset(), base.players(), base.planets(), base.routes(), base.units(),
                base.orders(), base.orderStacks(), base.bases(), base.installations(), base.transports(), base.resourceCards(),
                base.eventCards(), base.eventDeck(), base.guardTokens(), base.conquestPointTokens());

        PlayerView ownersView = engine.viewFor(withSkirmish, GameStateFixtures.KERRIGAN);
        PlayerView opponentsView = engine.viewFor(withSkirmish, GameStateFixtures.RAYNOR);

        Frame.BattleFrame ownersFrame = (Frame.BattleFrame) ownersView.state().flow().stack().get(0);
        Frame.BattleFrame opponentsFrame = (Frame.BattleFrame) opponentsView.state().flow().stack().get(0);
        assertEquals(Optional.of(standardCard), ownersFrame.skirmishes().get(0).attackerCards().standard());
        assertEquals(Optional.of(standardCard), opponentsFrame.skirmishes().get(0).attackerCards().standard());
        assertTrue(ownersFrame.skirmishes().get(0).attackerCards().faceUp());
        assertTrue(opponentsFrame.skirmishes().get(0).attackerCards().faceUp());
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
     * {@code RuleId.REGR_BW_107}/{@code RuleId.WIN_BG_060}/{@code RuleId.SET_BG_050} (ui-browser#139):
     * the printed stage on the top card's back is public, so the view carries it — the deck turning
     * to Stage III mid-round is what tells a player a Stage III Leadership choice is due at the next
     * Regrouping Phase. Everything below it stays hidden.
     */
    @Test
    void eventDeckTopStageIsTheTopCardsPrintedStage() {
        Catalog catalog = CatalogFixtures.m1Stub();
        EventCardId stageII = firstEventCardOfStage(catalog, Stage.II);
        EventCardId stageIII = firstEventCardOfStage(catalog, Stage.III);
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventDeck(stageIII, stageII)
                .build();

        PlayerView view = engine.viewFor(state, GameStateFixtures.RAYNOR);

        assertEquals(Stage.III, view.eventDeckTopStage());
        assertTrue(view.state().eventDeck().isEmpty());
    }

    /** An empty Event deck has no top card, so no stage (ui-browser#139). */
    @Test
    void eventDeckTopStageIsNullForAnEmptyDeck() {
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        assertNull(engine.viewFor(state, GameStateFixtures.KERRIGAN).eventDeckTopStage());
    }

    /**
     * {@code RuleId.PLAN_BG_015}: a player sees how many tokens of each type he has left, and only his
     * own: Raynor's view must not tell that Kerrigan's face-down order is a Build ({@code
     * RuleId.PLAN_BG_060}).
     */
    @Test
    void unusedOrdersAreTheViewersOwn() {
        GameState state = GameStateFixtures.twoPlayerMidGame();
        Map<OrderType, Integer> special = Map.of(OrderType.BUILD, 1, OrderType.MOBILIZE, 1, OrderType.RESEARCH, 1);

        PlayerView kerrigan = engine.viewFor(state, GameStateFixtures.KERRIGAN);
        PlayerView raynor = engine.viewFor(state, GameStateFixtures.RAYNOR);

        assertEquals(Map.of(OrderType.BUILD, 1, OrderType.MOBILIZE, 2, OrderType.RESEARCH, 2),
                kerrigan.unusedOrders());
        assertEquals(Map.of(OrderType.BUILD, 2, OrderType.MOBILIZE, 2, OrderType.RESEARCH, 2),
                raynor.unusedOrders());
        assertEquals(special, kerrigan.unusedSpecialOrders());
        assertEquals(special, raynor.unusedSpecialOrders());
    }

    private static EventCardId firstEventCardOfStage(Catalog catalog, Stage stage) {
        return catalog.eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().stage() == stage)
                .map(Map.Entry::getKey)
                .min(Comparator.comparingInt(EventCardId::index))
                .orElseThrow();
    }

    /**
     * {@code docs/architecture.md §6}/{@code RuleId.SET_BG_090} (M6.8): "your own hand in full;
     * opponents' hands as counts" extended to {@code combatCardDrawPile} — hidden entirely, with
     * {@code combatCardDrawPileSizes} carrying the opaque count replacement (unlike {@code
     * handSizes}, every player's own size is included too — see this milestone's post-M8.7 fix).
     * {@code technologyDeck}, by contrast, is exposed verbatim to every viewer including
     * non-owners — per the maintainer's later decision that no player's technology deck is ever
     * secret (see {@link PlayerView}'s own top-level Javadoc); this test's {@code opponentView} is
     * exactly that non-owner case, since it is asserted from {@code KERRIGAN}'s own view of {@code
     * RAYNOR}'s deck. {@code discardPile} stays verbatim for every viewer too, since discarded
     * Combat cards are face-up and physically public.
     */
    @Test
    void opponentHandAndCombatCardPileAreRedactedButOwnHandAndAnyPlayersTechnologyDeckStayVisible() {
        CardId ownHandCard = new CardId(1);
        CardId opponentHandCard = new CardId(2);
        CardId opponentDeckCard = new CardId(3);
        CardId opponentTechCard = new CardId(4);
        CardId opponentDiscardCard = new CardId(5);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.singleton(ownHandCard), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynor = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.singleton(opponentDeckCard), HashTreePSet.singleton(opponentHandCard),
                HashTreePSet.singleton(opponentDiscardCard), HashTreePSet.singleton(opponentTechCard),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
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
        assertEquals(
                HashTreePSet.singleton(opponentTechCard), opponentView.technologyDeck(),
                "a non-owner viewer (KERRIGAN here) sees another player's (RAYNOR's) technologyDeck in full");
        assertEquals(HashTreePSet.singleton(opponentDiscardCard), opponentView.discardPile());

        assertEquals(1, view.handSizes().get(GameStateFixtures.RAYNOR));
        assertNull(view.handSizes().get(GameStateFixtures.KERRIGAN), "own hand size isn't restated — it's visible in full");

        assertEquals(1, view.combatCardDrawPileSizes().get(GameStateFixtures.RAYNOR));
        assertEquals(
                1, view.technologyDeckSizes().get(GameStateFixtures.RAYNOR),
                "technologyDeckSizes is kept for compatibility even though technologyDeck itself is no longer redacted");
    }

    /**
     * {@code docs/architecture.md §6}, same leak class as {@code state.rng()}/{@code
     * state.eventDeck()} (M6.3), post-M8.7: the viewer's own {@code combatCardDrawPile} is
     * face-down, so neither its draw ORDER nor its composition may reach even its own owner — hidden
     * entirely, same as {@code state.eventDeck()}; only {@code combatCardDrawPileSizes} carries its
     * size, uniformly for every viewer including the owner himself. {@code technologyDeck}, unlike
     * the draw pile, is exposed verbatim even to its own owner — per the maintainer's later decision
     * that no player's technology deck is ever secret (see {@link PlayerView}'s own top-level
     * Javadoc); {@code technologyDeckSizes} is retained only for compatibility.
     */
    @Test
    void ownDrawPileIsHiddenEntirelyButOwnTechnologyDeckAndBothSizesAreExposed() {
        CardId third = new CardId(9);
        CardId first = new CardId(2);
        CardId second = new CardId(5);
        CardId techCard = new CardId(11);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.<CardId>empty().plus(third).plus(first).plus(second), // stored order: 9, 2, 5
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.singleton(techCard), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN)
                .stack(new Frame.PlanningFrame(TreePVector.empty()))
                .player(kerrigan)
                .build();

        PlayerView view = engine.viewFor(state, GameStateFixtures.KERRIGAN);

        Player ownView = view.state().players().get(GameStateFixtures.KERRIGAN);
        assertTrue(ownView.combatCardDrawPile().isEmpty());
        assertEquals(
                HashTreePSet.singleton(techCard), ownView.technologyDeck(),
                "an owner's own technologyDeck is visible verbatim, unlike combatCardDrawPile");
        assertEquals(3, view.combatCardDrawPileSizes().get(GameStateFixtures.KERRIGAN));
        assertEquals(
                1, view.technologyDeckSizes().get(GameStateFixtures.KERRIGAN),
                "technologyDeckSizes is kept for compatibility even though technologyDeck itself is no longer redacted");
    }

    /**
     * {@code HERO-BW-030} (BW10.8, The Norad II, Decision D11) carves an exception into the
     * previous test's own "own draw pile is hidden entirely" rule: while the viewer's own {@code
     * Frame.RegroupingFrame.pendingCombatDeckSearch} roster names him, his own {@code
     * combatCardDrawPile} is exposed verbatim — "you fan your own deck" to pick a card. An
     * opponent, and a viewer with no search of his own pending, both still see it blanked.
     */
    @Test
    void ownDrawPileIsUnredactedWhileACombatDeckSearchIsPendingForThatViewerAlone() {
        CardId first = new CardId(2);
        CardId second = new CardId(5);
        Player kerrigan = new Player(
                GameStateFixtures.KERRIGAN, GameStateFixtures.factionOf(GameStateFixtures.KERRIGAN), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.<CardId>empty().plus(first).plus(second), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePMap.empty());
        Player raynor = new Player(
                GameStateFixtures.RAYNOR, GameStateFixtures.factionOf(GameStateFixtures.RAYNOR), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()), HashTreePMap.empty(), HashTreePMap.empty(),
                TreePVector.<CardId>empty().plus(first), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(GameStateFixtures.KERRIGAN)
                .turnOrder(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty())
                        .withPendingCombatDeckSearch(HashTreePSet.singleton(GameStateFixtures.KERRIGAN)))
                .player(kerrigan)
                .player(raynor)
                .build();

        PlayerView searcherView = engine.viewFor(state, GameStateFixtures.KERRIGAN);
        Player searcherOwnView = searcherView.state().players().get(GameStateFixtures.KERRIGAN);
        assertEquals(
                TreePVector.<CardId>empty().plus(first).plus(second), searcherOwnView.combatCardDrawPile(),
                "the searching player's own draw pile is unredacted while his own search is pending");

        PlayerView opponentView = engine.viewFor(state, GameStateFixtures.RAYNOR);
        Player searcherFromOpponentView = opponentView.state().players().get(GameStateFixtures.KERRIGAN);
        assertTrue(searcherFromOpponentView.combatCardDrawPile().isEmpty(),
                "an opponent never sees the searcher's own draw pile, search pending or not");
        Player opponentOwnView = opponentView.state().players().get(GameStateFixtures.RAYNOR);
        assertTrue(opponentOwnView.combatCardDrawPile().isEmpty(),
                "the non-searching viewer's own draw pile stays redacted — no search is pending for him");
    }
}
