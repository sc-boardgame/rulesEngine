package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CardDef;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.event.Event;
import engine.state.BaseId;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.EventCardId;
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
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * M10.2 exit criterion (docs/plans/m10-research-modules-buildings-plan.md): a full Research order
 * — mandatory Event draw, optional Combat-card draw, optional technology purchase with correct
 * Combat-deck-vs-play-area routing and reshuffle — resolves via {@link Engine}, end to end, in a
 * golden replay; {@code legalCommands} covers every reachable step/pass/purchase combination.
 * Self-contained ({@link GameStateBuilder} fixtures, not {@code GameStateFixtures}) so this file
 * never collides with edits elsewhere in the suite.
 */
class ResearchEngineTest {

    private final Engine engine = new EngineImpl(CatalogFixtures.m1Stub());

    private static final PlayerId TASSADAR = new PlayerId("tassadar");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId TARSONIS = new PlanetId("tarsonis");

    private static CardId techCardNamed(String techName) {
        for (CardId id : CatalogFixtures.m1Stub().factionCardPool().get(Faction.TASSADAR)) {
            if (CatalogFixtures.m1Stub().cards().get(id) instanceof CardDef.TechnologyCard tech
                    && tech.techName().equals(techName)) {
                return id;
            }
        }
        throw new IllegalStateException("no such tech card: " + techName);
    }

    private static final CardId RECALL_CARD = techCardNamed("Recall");

    /**
     * Tassadar's Research order (index 0, on ABADDON, where he has a base — {@code RCH-BG-010}),
     * revealed but not yet executed; Raynor's own Build order (index 0, on TARSONIS, where he has
     * neither a base nor a unit — {@code BLD-BG-070}'s own reachable-nothing fallthrough) sits
     * untouched throughout, so closing Tassadar's order never empties {@code state.orders()}.
     */
    private static GameState initialState() {
        OrderId researchOrder = new OrderId(TASSADAR, OrderType.RESEARCH, false, 0);
        Player tassadar = new Player(
                TASSADAR, Faction.TASSADAR, 0, new WorkerPool(4, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(new CardId(9001), new CardId(9002), new CardId(9003), new CardId(9004))),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.singleton(RECALL_CARD),
                HashTreePSet.empty(), false);
        Player raynor = new Player(
                RAYNOR, Faction.RAYNOR, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false);
        return new GameStateBuilder()
                .firstPlayer(TASSADAR)
                .turnOrder(TASSADAR, RAYNOR)
                .player(tassadar)
                .player(raynor)
                .planet(ABADDON, 2)
                .planet(TARSONIS, 2)
                .base(new BaseId(TASSADAR, 0), ABADDON, 0)
                .stack(new Frame.ExecutionFrame(TASSADAR, Optional.of(researchOrder)))
                .order(researchOrder, ABADDON)
                .order(new OrderId(RAYNOR, OrderType.BUILD, false, 0), TARSONIS)
                .eventDeck(new EventCardId(42))
                .build();
    }

    @Test
    void aResearchOrderResolvesEndToEndThroughTheEngineFacade() {
        OrderId order = new OrderId(TASSADAR, OrderType.RESEARCH, false, 0);
        GameState state = initialState();

        // RCH-BG-010/020/030: committing to the order draws the mandatory Event card and opens
        // Frame.ResearchFrame at Step 2.
        ReduceResult.Reduced afterExecute = assertInstanceOf(
                ReduceResult.Reduced.class, engine.reduce(state, new Command.ExecuteOrder(TASSADAR, order)));
        assertEquals(
                List.of(new Event.ResearchStarted(order, ABADDON), new Event.EventCardDrawn(TASSADAR, new EventCardId(42))),
                afterExecute.events());
        Frame.ResearchFrame openedFrame =
                assertInstanceOf(Frame.ResearchFrame.class, afterExecute.state().flow().stack().get(0));
        assertEquals(ResearchStep.COMBAT_CARDS, openedFrame.step());

        // legalCommands at Step 2 offers the draw and the decline, not a purchase (wrong step).
        List<Command> atStepTwo = engine.legalCommands(afterExecute.state(), TASSADAR);
        assertTrue(atStepTwo.contains(new Command.DrawResearchCombatCards(TASSADAR, order)));
        assertTrue(atStepTwo.contains(new Command.PassResearchStep(TASSADAR, order)));
        assertFalse(atStepTwo.stream().anyMatch(c -> c instanceof Command.PurchaseTechnology));

        // RCH-BG-040: drawing three Combat cards advances to Step 3.
        ReduceResult.Reduced afterDraw = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(afterExecute.state(), new Command.DrawResearchCombatCards(TASSADAR, order)));
        Event.CombatCardsDrawn drawn = assertInstanceOf(Event.CombatCardsDrawn.class, afterDraw.events().get(0));
        assertEquals(3, drawn.hand().size());
        Frame.ResearchFrame atTechnologyStep =
                assertInstanceOf(Frame.ResearchFrame.class, afterDraw.state().flow().stack().get(0));
        assertEquals(ResearchStep.TECHNOLOGY, atTechnologyStep.step());

        // legalCommands at Step 3 offers the purchase and the decline, not another draw (already resolved).
        List<Command> atStepThree = engine.legalCommands(afterDraw.state(), TASSADAR);
        assertTrue(atStepThree.stream().anyMatch(c -> c instanceof Command.PurchaseTechnology purchase
                && purchase.techName().equals("Recall")));
        assertTrue(atStepThree.contains(new Command.PassResearchStep(TASSADAR, order)));
        assertFalse(atStepThree.stream().anyMatch(c -> c instanceof Command.DrawResearchCombatCards));

        // RCH-BG-050/060: purchasing "Recall" (a play-area technology) closes the order out and
        // hands the turn to Raynor, whose own order is still reachable.
        Map<ResourceCardId, Integer> payment = Map.of(new ResourceCardId.PermanentResourceId(TASSADAR, 1), 2);
        ReduceResult.Reduced afterPurchase = assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(
                afterDraw.state(), new Command.PurchaseTechnology(TASSADAR, order, "Recall", payment)));
        Event.TechnologyPurchased purchased =
                assertInstanceOf(Event.TechnologyPurchased.class, afterPurchase.events().get(0));
        assertEquals(HashTreePSet.singleton(RECALL_CARD), purchased.cardsGained());
        assertInstanceOf(Event.OrderReturned.class, afterPurchase.events().get(1));

        GameState finalState = afterPurchase.state();
        Player tassadarAfter = finalState.players().get(TASSADAR);
        assertTrue(tassadarAfter.technologyDeck().isEmpty(), "Recall left the Technology deck");
        assertEquals(HashTreePSet.singleton(RECALL_CARD), tassadarAfter.playAreaTechnologies());
        Frame.ExecutionFrame executionFrame = assertInstanceOf(Frame.ExecutionFrame.class, finalState.flow().stack().get(0));
        assertEquals(RAYNOR, executionFrame.current(), "the turn advances once Tassadar's order genuinely returns");
        assertFalse(finalState.orders().containsKey(order), "the returned order's token is gone");
    }

    /** {@code RuleId.RCH_BG_020}: declining both remaining sub-steps closes the order with no purchase and no draw. */
    @Test
    void decliningBothRemainingSubStepsClosesTheOrderWithNoSideEffects() {
        OrderId order = new OrderId(TASSADAR, OrderType.RESEARCH, false, 0);
        GameState state = initialState();
        ReduceResult.Reduced afterExecute = assertInstanceOf(
                ReduceResult.Reduced.class, engine.reduce(state, new Command.ExecuteOrder(TASSADAR, order)));

        ReduceResult.Reduced afterFirstPass = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(afterExecute.state(), new Command.PassResearchStep(TASSADAR, order)));
        Frame.ResearchFrame atTechnologyStep =
                assertInstanceOf(Frame.ResearchFrame.class, afterFirstPass.state().flow().stack().get(0));
        assertEquals(ResearchStep.TECHNOLOGY, atTechnologyStep.step());

        ReduceResult.Reduced afterSecondPass = assertInstanceOf(ReduceResult.Reduced.class,
                engine.reduce(afterFirstPass.state(), new Command.PassResearchStep(TASSADAR, order)));
        assertEquals(new Event.OrderReturned(order, ABADDON), afterSecondPass.events().get(0));

        Player tassadarAfter = afterSecondPass.state().players().get(TASSADAR);
        assertEquals(HashTreePSet.singleton(RECALL_CARD), tassadarAfter.technologyDeck(), "no purchase happened");
        assertTrue(tassadarAfter.hand().isEmpty(), "no draw happened");
    }
}
