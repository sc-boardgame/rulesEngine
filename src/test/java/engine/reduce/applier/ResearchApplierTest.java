package engine.reduce.applier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Faction;
import engine.event.Event;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.ResourcePaymentQuery.LegalPaymentOutcome;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResearchStep;
import engine.state.ResourceCardId;
import engine.state.Rng;
import engine.state.TechnologyDestination;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * {@code RCH-BG-010}…{@code 070} (M10.2): {@code Event.ResearchStarted}/{@code
 * ResearchStepAdvanced}/{@code TechnologyPurchased}'s folds, plus {@code Event.OrderReturned}'s
 * extended pop of a matching {@code Frame.ResearchFrame}. Mirrors {@code
 * MobilizeApplierTest}'s own house style.
 */
class ResearchApplierTest {

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlanetId ABADDON = new PlanetId("abaddon");

    private static Player player(PlayerId id, Faction faction, int workersAvailable) {
        return new Player(
                id, faction, 0, new WorkerPool(workersAvailable, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static Player playerWithDecks(
            PlayerId id, Faction faction, int workersAvailable, PSet<CardId> technologyDeck,
            List<CardId> combatCardDrawPile, PSet<CardId> discardPile, PSet<CardId> playAreaTechnologies) {
        return new Player(
                id, faction, 0, new WorkerPool(workersAvailable, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty(), HashTreePMap.empty(),
                TreePVector.from(combatCardDrawPile), HashTreePSet.empty(), discardPile, technologyDeck,
                playAreaTechnologies, false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** A minimal Execution-Phase state with {@code order} revealed for Kerrigan, no sub-frame open yet. */
    private static GameStateBuilder executionState(Player kerrigan, OrderId order) {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(kerrigan)
                .player(player(RAYNOR, Faction.RAYNOR, 0))
                .planet(ABADDON, 2)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON);
    }

    /** {@code RuleId.RCH_BG_010}/{@code RCH_BG_020}: pushes {@code Frame.ResearchFrame} above the {@code Frame.ExecutionFrame}. */
    @Test
    void researchStartedPushesAFrameAboveTheExecutionFrame() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = executionState(player(KERRIGAN, Faction.OVERMIND, 0), order).build();

        GameState next = Applier.apply(state, new Event.ResearchStarted(order, ABADDON));

        assertEquals(2, next.flow().stack().size());
        Frame.ResearchFrame frame = assertInstanceOf(Frame.ResearchFrame.class, next.flow().stack().get(0));
        assertEquals(order, frame.order());
        assertEquals(ABADDON, frame.planet());
        assertEquals(ResearchStep.COMBAT_CARDS, frame.step());
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(1));
        assertEquals(KERRIGAN, executionFrame.current());
        assertEquals(state.orders(), next.orders());
    }

    /** {@code RuleId.RCH_BG_020}: installs the new step, carrying {@code order}/{@code planet} over verbatim. */
    @Test
    void researchStepAdvancedInstallsTheNewStep() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = executionState(player(KERRIGAN, Faction.OVERMIND, 0), order)
                .stack(
                        new Frame.ResearchFrame(order, ABADDON, ResearchStep.COMBAT_CARDS, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();

        GameState next = Applier.apply(state, new Event.ResearchStepAdvanced(order, ResearchStep.TECHNOLOGY));

        Frame.ResearchFrame frame = assertInstanceOf(Frame.ResearchFrame.class, next.flow().stack().get(0));
        assertEquals(order, frame.order());
        assertEquals(ABADDON, frame.planet());
        assertEquals(ResearchStep.TECHNOLOGY, frame.step());
    }

    /**
     * {@code RuleId.RCH_BG_050}/{@code RuleId.RCH_BG_060}/{@code RuleId.RCH_BG_070}: for {@code
     * TechnologyDestination.COMBAT_DECK}, installs the reshuffled draw/discard pile pair and the
     * post-purchase Technology deck, folds {@code payments}, and leaves {@code
     * playAreaTechnologies}/{@code hand} untouched.
     */
    @Test
    void technologyPurchasedInstallsTheCombatDeckRouting() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        CardId gained = new CardId(500);
        CardId keptInDeck = new CardId(501);
        Player kerrigan = playerWithDecks(
                KERRIGAN, Faction.OVERMIND, 2, HashTreePSet.from(List.of(gained, keptInDeck)),
                List.of(), HashTreePSet.empty(), HashTreePSet.empty());
        GameState state = executionState(kerrigan, order)
                .stack(
                        new Frame.ResearchFrame(order, ABADDON, ResearchStep.TECHNOLOGY, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();
        ResourceCardId gasCard = new ResourceCardId.PermanentResourceId(KERRIGAN, 1);
        Map<ResourceCardId, CardPayment> payments = Map.of(gasCard, new CardPayment(2, LegalPaymentOutcome.NORMAL));
        org.pcollections.PVector<CardId> reshuffled = TreePVector.from(List.of(new CardId(600), new CardId(601)));
        Event.TechnologyPurchased event = new Event.TechnologyPurchased(
                order, KERRIGAN, "Some Tech", HashTreePSet.singleton(gained), TechnologyDestination.COMBAT_DECK,
                HashTreePSet.singleton(keptInDeck), reshuffled, HashTreePSet.empty(),
                HashTreePSet.empty(), payments, Map.of(), new Rng(1L, 2L));

        GameState next = Applier.apply(state, event);

        Player updated = next.players().get(KERRIGAN);
        assertEquals(HashTreePSet.singleton(keptInDeck), updated.technologyDeck());
        assertEquals(reshuffled, updated.combatCardDrawPile());
        assertTrue(updated.discardPile().isEmpty());
        assertTrue(updated.playAreaTechnologies().isEmpty(), "no play-area routing for a Combat-deck purchase");
        assertEquals(0, updated.workerPool().available(), "both workers assigned to pay the technology's cost");
        assertEquals(new Rng(1L, 2L), next.rng(), "Applier installs the event's own rngAfter()");
    }

    /**
     * {@code RuleId.RCH_BG_050}/{@code RuleId.RCH_BG_060}: for {@code
     * TechnologyDestination.PLAY_AREA}, installs the gained card into {@code
     * playAreaTechnologies}, leaving {@code combatCardDrawPile}/{@code discardPile} untouched.
     */
    @Test
    void technologyPurchasedInstallsThePlayAreaRouting() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        CardId gained = new CardId(700);
        CardId existingDrawPileCard = new CardId(701);
        Player kerrigan = playerWithDecks(
                KERRIGAN, Faction.OVERMIND, 2, HashTreePSet.singleton(gained),
                List.of(existingDrawPileCard), HashTreePSet.empty(), HashTreePSet.empty());
        GameState state = executionState(kerrigan, order)
                .stack(
                        new Frame.ResearchFrame(order, ABADDON, ResearchStep.TECHNOLOGY, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();
        Map<ResourceCardId, CardPayment> payments = Map.of();
        Event.TechnologyPurchased event = new Event.TechnologyPurchased(
                order, KERRIGAN, "Recall", HashTreePSet.singleton(gained), TechnologyDestination.PLAY_AREA,
                HashTreePSet.empty(), TreePVector.from(List.of(existingDrawPileCard)), HashTreePSet.empty(),
                HashTreePSet.singleton(gained), payments, Map.of(), state.rng());

        GameState next = Applier.apply(state, event);

        Player updated = next.players().get(KERRIGAN);
        assertTrue(updated.technologyDeck().isEmpty());
        assertEquals(HashTreePSet.singleton(gained), updated.playAreaTechnologies());
        assertEquals(TreePVector.from(List.of(existingDrawPileCard)), updated.combatCardDrawPile());
        assertTrue(updated.discardPile().isEmpty());
    }

    /**
     * {@code RuleId.SPO_BG_110} (M10.4): on a special order, a Combat-deck-bound purchase also
     * stores {@code event.cardsGained()} onto the still-open {@code
     * Frame.ResearchFrame.purchasedCombatDeckCards} — both facts the event already carries.
     */
    @Test
    void technologyPurchasedOnASpecialOrderTracksTheGainedCardsForTheSpecialCapabilityChoice() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, true, 0);
        CardId gained = new CardId(500);
        CardId keptInDeck = new CardId(501);
        Player kerrigan = playerWithDecks(
                KERRIGAN, Faction.OVERMIND, 2, HashTreePSet.from(List.of(gained, keptInDeck)),
                List.of(), HashTreePSet.empty(), HashTreePSet.empty());
        GameState state = executionState(kerrigan, order)
                .stack(
                        new Frame.ResearchFrame(order, ABADDON, ResearchStep.TECHNOLOGY, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();
        org.pcollections.PVector<CardId> reshuffled = TreePVector.from(List.of(new CardId(600), new CardId(601)));
        Event.TechnologyPurchased event = new Event.TechnologyPurchased(
                order, KERRIGAN, "Some Tech", HashTreePSet.singleton(gained), TechnologyDestination.COMBAT_DECK,
                HashTreePSet.singleton(keptInDeck), reshuffled, HashTreePSet.empty(),
                HashTreePSet.empty(), Map.of(), Map.of(), state.rng());

        GameState next = Applier.apply(state, event);

        Frame.ResearchFrame frame = assertInstanceOf(Frame.ResearchFrame.class, next.flow().stack().get(0));
        assertEquals(HashTreePSet.singleton(gained), frame.purchasedCombatDeckCards());
    }

    /**
     * {@code RuleId.SPO_BG_110}: installs {@code event.combatCardDrawPile()}/{@code event.hand()}
     * verbatim — {@code decide} already picked which purchased card moved.
     */
    @Test
    void technologyCardMovedToHandInstallsTheHandAndDrawPile() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, true, 0);
        CardId moved = new CardId(900);
        CardId remaining = new CardId(901);
        Player kerrigan = playerWithDecks(
                KERRIGAN, Faction.OVERMIND, 0, HashTreePSet.empty(),
                List.of(moved, remaining), HashTreePSet.empty(), HashTreePSet.empty());
        GameState state = executionState(kerrigan, order)
                .stack(
                        new Frame.ResearchFrame(
                                order, ABADDON, ResearchStep.SPECIAL_CAPABILITY, HashTreePSet.singleton(moved)),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();
        Event.TechnologyCardMovedToHand event = new Event.TechnologyCardMovedToHand(
                order, KERRIGAN, moved, TreePVector.singleton(remaining), HashTreePSet.singleton(moved));

        GameState next = Applier.apply(state, event);

        Player updated = next.players().get(KERRIGAN);
        assertEquals(HashTreePSet.singleton(moved), updated.hand());
        assertEquals(TreePVector.singleton(remaining), updated.combatCardDrawPile());
    }

    /**
     * {@code RuleId.RCH_BG_020}: returning a Research order whose frame is open also pops that
     * frame — the {@code Frame.ResearchFrame} counterpart of {@code
     * MobilizeApplierTest#orderReturnedAlsoPopsAMatchingOpenMobilizeFrame}.
     */
    @Test
    void orderReturnedAlsoPopsAMatchingOpenResearchFrame() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = executionState(player(KERRIGAN, Faction.OVERMIND, 0), order)
                .stack(
                        new Frame.ResearchFrame(order, ABADDON, ResearchStep.TECHNOLOGY, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .build();

        GameState next = Applier.apply(state, new Event.OrderReturned(order, ABADDON));

        assertEquals(1, next.flow().stack().size());
        assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertFalse(next.orders().containsKey(order));
    }
}
