package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CardDef;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.Payment;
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
import engine.state.SpecialResearchCapability;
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
        return initialState(false, new EventCardId(42));
    }

    private static GameState initialState(boolean special, EventCardId... eventCards) {
        OrderId researchOrder = new OrderId(TASSADAR, OrderType.RESEARCH, special, 0);
        Player tassadar = new Player(
                TASSADAR, Faction.TASSADAR, 0, new WorkerPool(4, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty(), HashTreePMap.empty(),
                TreePVector.from(List.of(new CardId(9001), new CardId(9002), new CardId(9003), new CardId(9004))),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.singleton(RECALL_CARD),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        Player raynor = new Player(
                RAYNOR, Faction.RAYNOR, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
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
                .eventDeck(eventCards)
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
                afterDraw.state(), new Command.PurchaseTechnology(TASSADAR, order, "Recall", new Payment(payment))));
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

    /**
     * M10.5's own {@code legalCommands} coverage bullet (docs/plans/m10-research-modules-buildings-plan.md):
     * every command {@code Command.DrawResearchCombatCards}/{@code PassResearchStep}/{@code
     * PurchaseTechnology}/{@code ChooseSpecialResearchCapability} across a special Research
     * order's three steps, proven through the real {@code Engine} facade's own offer/accept
     * round-trip property ({@code legalCommands} offers exactly what {@code reduce} would accept)
     * — the one property {@code EngineTest#legalCommandsOffersExactlyWhatDecideWouldAccept}'s own
     * exhaustive candidate enumeration doesn't reach, since it never names these commands. {@code
     * RuleId.SPO_BG_090}: {@code PassResearchStep} is never offered at {@code SPECIAL_CAPABILITY}
     * (a mandatory choice); {@code RuleId.SPO_BG_110}: {@code TECH_CARD_TO_HAND} is never offered
     * either, since "Recall" is a play-area purchase with no Combat-deck cards gained.
     */
    @Test
    void legalCommandsCoversEverySpecialResearchStepIncludingTheCapabilityChoice() {
        OrderId order = new OrderId(TASSADAR, OrderType.RESEARCH, true, 0);
        GameState state = initialState(true, new EventCardId(42), new EventCardId(43));

        GameState atCombatCards = reduced(engine.reduce(state, new Command.ExecuteOrder(TASSADAR, order)));
        assertOfferedCommandsAreAllAccepted(atCombatCards);
        List<Command> offeredAtCombatCards = engine.legalCommands(atCombatCards, TASSADAR);
        assertTrue(offeredAtCombatCards.contains(new Command.DrawResearchCombatCards(TASSADAR, order)));
        assertTrue(offeredAtCombatCards.contains(new Command.PassResearchStep(TASSADAR, order)));
        assertFalse(offeredAtCombatCards.stream().anyMatch(c -> c instanceof Command.PurchaseTechnology));
        assertFalse(offeredAtCombatCards.stream().anyMatch(c -> c instanceof Command.ChooseSpecialResearchCapability));
        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(
                atCombatCards, new Command.PurchaseTechnology(TASSADAR, order, "Recall", new Payment(Map.of()))));

        GameState atTechnology = reduced(engine.reduce(atCombatCards, new Command.PassResearchStep(TASSADAR, order)));
        assertOfferedCommandsAreAllAccepted(atTechnology);
        List<Command> offeredAtTechnology = engine.legalCommands(atTechnology, TASSADAR);
        assertTrue(offeredAtTechnology.stream().anyMatch(c -> c instanceof Command.PurchaseTechnology purchase
                && purchase.techName().equals("Recall")));
        assertTrue(offeredAtTechnology.contains(new Command.PassResearchStep(TASSADAR, order)));
        assertFalse(offeredAtTechnology.stream().anyMatch(c -> c instanceof Command.DrawResearchCombatCards));
        assertInstanceOf(ReduceResult.Refused.class,
                engine.reduce(atTechnology, new Command.DrawResearchCombatCards(TASSADAR, order)));

        Map<ResourceCardId, Integer> payment = Map.of(new ResourceCardId.PermanentResourceId(TASSADAR, 1), 2);
        GameState atSpecialCapability = reduced(engine.reduce(
                atTechnology, new Command.PurchaseTechnology(TASSADAR, order, "Recall", new Payment(payment))));
        assertOfferedCommandsAreAllAccepted(atSpecialCapability);
        List<Command> offeredAtSpecialCapability = engine.legalCommands(atSpecialCapability, TASSADAR);
        assertTrue(offeredAtSpecialCapability.contains(new Command.ChooseSpecialResearchCapability(
                TASSADAR, order, SpecialResearchCapability.DRAW_EVENT_CARD, Optional.empty())));
        assertFalse(offeredAtSpecialCapability.stream().anyMatch(
                        c -> c instanceof Command.ChooseSpecialResearchCapability choose
                                && choose.choice() == SpecialResearchCapability.TECH_CARD_TO_HAND),
                "RuleId.SPO_BG_110: Recall gained no Combat-deck-bound cards this order");
        assertFalse(offeredAtSpecialCapability.stream().anyMatch(c -> c instanceof Command.PassResearchStep),
                "RuleId.SPO_BG_090: nothing to decline at SPECIAL_CAPABILITY");
        assertInstanceOf(ReduceResult.Refused.class,
                engine.reduce(atSpecialCapability, new Command.PassResearchStep(TASSADAR, order)));
        assertInstanceOf(ReduceResult.Refused.class, engine.reduce(atSpecialCapability,
                new Command.ChooseSpecialResearchCapability(
                        TASSADAR, order, SpecialResearchCapability.TECH_CARD_TO_HAND, Optional.empty())));

        ReduceResult.Reduced afterChoice = assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(
                atSpecialCapability,
                new Command.ChooseSpecialResearchCapability(
                        TASSADAR, order, SpecialResearchCapability.DRAW_EVENT_CARD, Optional.empty())));
        assertInstanceOf(Event.EventCardDrawn.class, afterChoice.events().get(0));
        assertInstanceOf(Event.OrderReturned.class, afterChoice.events().get(1));
    }

    private static GameState reduced(ReduceResult result) {
        return assertInstanceOf(ReduceResult.Reduced.class, result).state();
    }

    /** The offer/accept half of the {@code legalCommands} round-trip property, scoped to Tassadar. */
    private void assertOfferedCommandsAreAllAccepted(GameState state) {
        for (Command command : engine.legalCommands(state, TASSADAR)) {
            assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, command),
                    "every command legalCommands offers must be accepted by reduce: " + command);
        }
    }
}
