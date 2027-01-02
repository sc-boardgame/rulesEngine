package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BuildingType;
import engine.state.BaseId;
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
import engine.state.TechnologyDestination;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * {@code RCH-BG-010}…{@code 080} (M10.2, docs/plans/m10-research-modules-buildings-plan.md): the
 * Research order's own execution precondition and commit-and-mandatory-draw ({@code
 * ExecutionDecider}), and its two remaining sub-steps ({@code ResearchDecider}) — placement itself
 * (Command.PlaceOrder, {@code PlanningDecider}) never depends on order type ({@code PLAN-BG-040}
 * alone governs it). Fixtures are built directly with {@link GameStateBuilder}, the same
 * "hand-placed geometry" convention {@code MobilizeDeciderTest} already uses.
 */
class ResearchDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlayerId TASSADAR = new PlayerId("tassadar");

    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId TARSONIS = new PlanetId("tarsonis");

    private static final UnitId ZERGLING_0 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);

    /** Every {@code CardId} in {@code faction}'s own catalog pool whose {@code techName} matches, sorted by index. */
    private static List<CardId> techCardsNamed(Faction faction, String techName) {
        return CATALOG.factionCardPool().get(faction).stream()
                .filter(id -> CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals(techName))
                .sorted((a, b) -> Integer.compare(a.index(), b.index()))
                .toList();
    }

    // "Recall" (Protoss, 0 mineral/2 gas): a single-copy TechnologyOutcome.PermanentPlayAreaEffect.
    private static final CardId RECALL_CARD = techCardsNamed(Faction.TASSADAR, "Recall").get(0);
    // "Hallucination" (Protoss, 0 mineral/2 gas): a two-copy TechnologyOutcome.JoinsCombatDeckAsReinforcement.
    private static final List<CardId> HALLUCINATION_CARDS = techCardsNamed(Faction.TASSADAR, "Hallucination");
    // "Yamato Gun" (Terran, 1 mineral/1 gas): a two-copy JoinsCombatDeckAsStandard whose copies are
    // NOT fungible — one carries major attack 9, the other major attack 10 (see TechCardFixtures).
    private static final List<CardId> YAMATO_GUN_CARDS = techCardsNamed(Faction.RAYNOR, "Yamato Gun");

    private static Player player(PlayerId id, Faction faction) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** Same shape as {@link #player}, but with {@code available} workers — technology purchases need real payment capacity. */
    private static Player playerWithWorkers(PlayerId id, Faction faction, int available) {
        return new Player(
                id, faction, 0, new WorkerPool(available, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty(), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Same shape as {@link #playerWithWorkers}, but seeded with {@code technologyDeck}/{@code
     * combatCardDrawPile}/{@code discardPile} — {@code Command.PurchaseTechnology}'s own tests need
     * real deck content to purchase from and (for a Combat-deck-bound technology) real piles to
     * reshuffle.
     */
    private static Player playerReadyToPurchase(
            PlayerId id, Faction faction, int available, PSet<CardId> technologyDeck,
            List<CardId> combatCardDrawPile, PSet<CardId> discardPile) {
        return new Player(
                id, faction, 0, new WorkerPool(available, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty(), HashTreePMap.empty(),
                TreePVector.from(combatCardDrawPile), HashTreePSet.empty(), discardPile, technologyDeck,
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * A minimal Execution-Phase state with {@code player}'s {@code order}'s {@code
     * Frame.ResearchFrame} open on ABADDON, plus a second player (Raynor, unless {@code player}
     * itself is Raynor, in which case Kerrigan) who still has an untouched order of his own on
     * TARSONIS — load-bearing whenever {@code order} is the one under test closes out: without a
     * second order left anywhere, {@code state.orders()} would go empty and {@code Decider}'s own
     * auto-transition cascade would run the entire Regrouping Phase, which is not this fixture's
     * concern.
     */
    private static GameStateBuilder researchFrameState(PlayerId player, Player playerRecord, OrderId order, ResearchStep step) {
        boolean otherIsRaynor = !player.equals(RAYNOR);
        PlayerId other = otherIsRaynor ? RAYNOR : KERRIGAN;
        Player otherRecord = otherIsRaynor ? player(RAYNOR, Faction.RAYNOR) : player(KERRIGAN, Faction.OVERMIND);
        OrderId otherOrder = new OrderId(other, OrderType.BUILD, false, 0);
        return new GameStateBuilder()
                .firstPlayer(player)
                .turnOrder(player, other)
                .player(playerRecord)
                .player(otherRecord)
                .planet(ABADDON, 2)
                .planet(TARSONIS, 2)
                .stack(
                        new Frame.ResearchFrame(order, ABADDON, step, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(player, Optional.of(order)))
                .order(order, ABADDON)
                .order(otherOrder, TARSONIS);
    }

    // -- PLAN-BG-040: Command.PlaceOrder's placement legality never depends on order type --

    /**
     * {@code RCH-BG-010}'s friendly-base requirement is an execution precondition (see the
     * {@code ExecuteOrder} tests below), not a placement one — a Research order places under the
     * same presence-or-adjacency rule (only a friendly unit, no base) as every other order type.
     */
    @Test
    void placingAResearchOrderWithOnlyAFriendlyUnitAndNoBaseSucceeds() {
        OrderId kerriganBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .order(kerriganBuild, ABADDON)
                .unit(ZERGLING_0, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceOrder(KERRIGAN, OrderType.RESEARCH, ABADDON, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0), ABADDON)),
                decided.events());
    }

    @Test
    void placingAResearchOrderOnAPlanetWithAFriendlyBaseFoldsAnOrderPlacedEvent() {
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .base(kerriganBase, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceOrder(KERRIGAN, OrderType.RESEARCH, ABADDON, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0), ABADDON)),
                decided.events());
    }

    // -- RCH-BG-010/020/030: Command.ExecuteOrder requires a friendly base and draws the mandatory Event card --

    /** {@code RuleId.RCH_BG_030}: with a friendly base present, Step 1's mandatory draw fires in the same {@code Decided} list as the commit itself. */
    @Test
    void executingAResearchOrderWithAFriendlyBaseCommitsAndDrawsTheMandatoryEventCard() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON)
                .base(kerriganBase, ABADDON, 0)
                .eventDeck(new EventCardId(7))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ExecuteOrder(KERRIGAN, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.ResearchStarted(order, ABADDON),
                        new Event.EventCardDrawn(KERRIGAN, new EventCardId(7))),
                decided.events());
    }

    /**
     * {@code RuleId.RCH_BG_010}: without a friendly base on the order's own planet (only a
     * friendly unit, or bare presence, sufficed at placement time), {@code ExecuteOrder} is
     * refused outright — {@code Command.TakeEventCardOption} ({@code EXEC-BG-050}) is the only
     * legal follow-up left for that revealed order.
     */
    @Test
    void executingAResearchOrderWithNoFriendlyBaseIsRefusedButTheEventCardOptionRemainsLegal() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        // A second, untouched order elsewhere keeps returning kerrigan's order from being the
        // Execution Phase's very last (RuleId.RND_BG_020) — not this test's concern.
        OrderId raynorOrder = new OrderId(RAYNOR, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TARSONIS, 2)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON)
                .order(raynorOrder, TARSONIS)
                .unit(ZERGLING_0, ABADDON, 0)
                .eventDeck(new EventCardId(7))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ExecuteOrder(KERRIGAN, order));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoFriendlyBase(ABADDON, RuleId.RCH_BG_010), refused.rejection());

        DecideOutcome fallback = Decider.decide(state, CATALOG, new Command.TakeEventCardOption(KERRIGAN, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, fallback);
        assertEquals(
                List.of(
                        new Event.EventCardDrawn(KERRIGAN, new EventCardId(7)),
                        new Event.OrderReturned(order, ABADDON),
                        new Event.ExecutionTurnAdvanced(RAYNOR)),
                decided.events());
    }

    // -- RCH-BG-040: Command.DrawResearchCombatCards --

    @Test
    void drawResearchCombatCardsWithNoResearchFrameOpenIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.DrawResearchCombatCards(KERRIGAN, order));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoResearchInProgress(order, RuleId.RCH_BG_020), refused.rejection());
    }

    @Test
    void drawResearchCombatCardsOutOfTurnIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = researchFrameState(KERRIGAN, player(KERRIGAN, Faction.OVERMIND), order, ResearchStep.COMBAT_CARDS)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DrawResearchCombatCards(RAYNOR, order));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(KERRIGAN, RAYNOR, RuleId.EXEC_BG_010), refused.rejection());
    }

    @Test
    void drawResearchCombatCardsAtTheWrongStepIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = researchFrameState(KERRIGAN, player(KERRIGAN, Faction.OVERMIND), order, ResearchStep.TECHNOLOGY)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DrawResearchCombatCards(KERRIGAN, order));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongResearchStep(ResearchStep.TECHNOLOGY, RuleId.RCH_BG_020), refused.rejection());
    }

    /** {@code RuleId.RCH_BG_040}: a legal draw folds the shared {@code Event.CombatCardsDrawn} and advances the frame. */
    @Test
    void aLegalDrawResearchCombatCardsFoldsCombatCardsDrawnAndAdvancesToTechnology() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        List<CardId> drawPile = List.of(new CardId(1), new CardId(2), new CardId(3), new CardId(4));
        Player kerrigan = playerReadyToPurchase(
                KERRIGAN, Faction.OVERMIND, 0, HashTreePSet.empty(), drawPile, HashTreePSet.empty());
        GameState state = researchFrameState(KERRIGAN, kerrigan, order, ResearchStep.COMBAT_CARDS).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DrawResearchCombatCards(KERRIGAN, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardsDrawn drawn = assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(0));
        assertEquals(KERRIGAN, drawn.player());
        assertEquals(3, drawn.hand().size());
        assertEquals(1, drawn.combatCardDrawPile().size());
        assertEquals(state.rng(), drawn.rng(), "ample cards left, no reshuffle needed");
        assertEquals(
                new Event.ResearchStepAdvanced(order, ResearchStep.TECHNOLOGY), decided.events().get(1));
    }

    /**
     * {@code RuleId.RCH_BG_080}: the draw pile has only one card left for the mandatory three-card
     * draw — the pile runs out mid-draw, so the discard pile is reshuffled into a fresh draw pile
     * and the remaining cards are drawn from it, exactly {@code BattleDecider}'s own Step 3 reuse of
     * this same shared helper.
     */
    @Test
    void aDrawThatExhaustsThePileReshufflesTheDiscardPile() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        CardId inDrawPile = new CardId(1);
        CardId discard1 = new CardId(101);
        CardId discard2 = new CardId(102);
        List<CardId> drawPile = List.of(inDrawPile);
        PSet<CardId> discardPile = HashTreePSet.from(List.of(discard1, discard2));
        Player kerrigan = playerReadyToPurchase(KERRIGAN, Faction.OVERMIND, 0, HashTreePSet.empty(), drawPile, discardPile);
        GameState state = researchFrameState(KERRIGAN, kerrigan, order, ResearchStep.COMBAT_CARDS).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DrawResearchCombatCards(KERRIGAN, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardsDrawn drawn = assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(0));
        assertEquals(3, drawn.hand().size());
        assertNotEquals(state.rng(), drawn.rng(), "the reshuffle consumed randomness");
        Set<CardId> accounted = new HashSet<>(drawn.hand());
        accounted.addAll(drawn.combatCardDrawPile());
        accounted.addAll(drawn.discardPile());
        assertEquals(Set.of(inDrawPile, discard1, discard2), accounted);
    }

    /**
     * {@code RuleId.RCH_BG_080} gap-fix: both the draw pile and discard pile are empty when the
     * mandatory three-card draw is owed — the draw is capped at zero instead of throwing, and
     * {@code RCH-BG-040}'s own "single, all-or-nothing action" still closes: the step still
     * advances to {@code TECHNOLOGY} regardless.
     */
    @Test
    void aDrawWithBothPilesEmptyIsCappedAtZeroAndStillAdvancesTheStep() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        Player kerrigan = playerReadyToPurchase(
                KERRIGAN, Faction.OVERMIND, 0, HashTreePSet.empty(), List.of(), HashTreePSet.empty());
        GameState state = researchFrameState(KERRIGAN, kerrigan, order, ResearchStep.COMBAT_CARDS).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DrawResearchCombatCards(KERRIGAN, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardsDrawn drawn = assertInstanceOf(Event.CombatCardsDrawn.class, decided.events().get(0));
        assertTrue(drawn.hand().isEmpty(), "nothing was left anywhere to draw");
        assertEquals(state.rng(), drawn.rng(), "no reshuffle was attempted, so rng is unchanged");
        assertEquals(new Event.ResearchStepAdvanced(order, ResearchStep.TECHNOLOGY), decided.events().get(1));
    }

    // -- RCH-BG-020: Command.PassResearchStep --

    /** {@code RuleId.RCH_BG_040}: the Combat cards must be drawn. */
    @Test
    void passResearchStepAtCombatCardsIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = researchFrameState(KERRIGAN, player(KERRIGAN, Faction.OVERMIND), order, ResearchStep.COMBAT_CARDS)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PassResearchStep(KERRIGAN, order));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongResearchStep(ResearchStep.COMBAT_CARDS, RuleId.RCH_BG_040), refused.rejection());
    }

    @Test
    void passResearchStepAtTechnologyClosesTheOrder() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = researchFrameState(KERRIGAN, player(KERRIGAN, Faction.OVERMIND), order, ResearchStep.TECHNOLOGY)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PassResearchStep(KERRIGAN, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderReturned(order, ABADDON), new Event.ExecutionTurnAdvanced(RAYNOR)),
                decided.events(),
                "Decider.closeOrderTail supplies the turn-advance tail once the order is genuinely gone");
    }

    @Test
    void passResearchStepWithNoResearchFrameOpenIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PassResearchStep(KERRIGAN, order));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoResearchInProgress(order, RuleId.RCH_BG_020), refused.rejection());
    }

    // -- RCH-BG-050/060/070: Command.PurchaseTechnology --

    @Test
    void purchaseTechnologyAtTheWrongStepIsRefused() {
        OrderId order = new OrderId(TASSADAR, OrderType.RESEARCH, false, 0);
        GameState state = researchFrameState(TASSADAR, playerWithWorkers(TASSADAR, Faction.TASSADAR, 2), order,
                ResearchStep.COMBAT_CARDS).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.PurchaseTechnology(TASSADAR, order, "Recall", new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongResearchStep(ResearchStep.COMBAT_CARDS, RuleId.RCH_BG_020), refused.rejection());
    }

    @Test
    void purchaseTechnologyNotInThePlayersDeckIsRefused() {
        OrderId order = new OrderId(TASSADAR, OrderType.RESEARCH, false, 0);
        GameState state = researchFrameState(TASSADAR, playerWithWorkers(TASSADAR, Faction.TASSADAR, 2), order,
                ResearchStep.TECHNOLOGY).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.PurchaseTechnology(TASSADAR, order, "Recall", new Payment(Map.of())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TechnologyNotInDeck("Recall", RuleId.RCH_BG_050), refused.rejection());
    }

    /**
     * {@code RuleId.RCH_BG_050}/{@code RuleId.RCH_BG_060}: "Recall" is a single-copy {@code
     * TechnologyOutcome.PermanentPlayAreaEffect} — no reshuffle, the gained card joins {@code
     * Player.playAreaTechnologies} untouched, and (Step 3 being the order's last sub-step) the
     * order closes in the same {@code Decided} list.
     */
    @Test
    void aLegalPurchaseOfAPlayAreaTechnologyClosesTheOrder() {
        OrderId order = new OrderId(TASSADAR, OrderType.RESEARCH, false, 0);
        Player tassadar = playerReadyToPurchase(
                TASSADAR, Faction.TASSADAR, 2, HashTreePSet.singleton(RECALL_CARD),
                List.of(), HashTreePSet.empty());
        GameState state = researchFrameState(TASSADAR, tassadar, order, ResearchStep.TECHNOLOGY).build();
        Map<ResourceCardId, Integer> payment = Map.of(new ResourceCardId.PermanentResourceId(TASSADAR, 1), 2);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PurchaseTechnology(TASSADAR, order, "Recall", new Payment(payment)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.TechnologyPurchased purchased =
                assertInstanceOf(Event.TechnologyPurchased.class, decided.events().get(0));
        assertEquals(TASSADAR, purchased.player());
        assertEquals("Recall", purchased.techName());
        assertEquals(HashTreePSet.singleton(RECALL_CARD), purchased.cardsGained());
        assertEquals(TechnologyDestination.PLAY_AREA, purchased.destination());
        assertTrue(purchased.technologyDeck().isEmpty(), "the purchased card left the Technology deck");
        assertEquals(HashTreePSet.singleton(RECALL_CARD), purchased.playAreaTechnologies());
        assertTrue(purchased.combatCardDrawPile().isEmpty(), "no reshuffle for a play-area technology");
        assertEquals(state.rng(), purchased.rng(), "no reshuffle needed, so rng is unchanged");
        assertEquals(new Event.OrderReturned(order, ABADDON), decided.events().get(1));
    }

    /**
     * {@code RuleId.RCH_BG_050}/{@code RuleId.RCH_BG_060}/{@code RuleId.RCH_BG_070}: "Hallucination"
     * has two copies in Tassadar's own Technology deck — purchasing it gains both, paying its shared
     * cost only once, and (being a {@code JoinsCombatDeckAsReinforcement} outcome) triggers a
     * whole-deck reshuffle: every card originally in the draw pile, the discard pile, or newly
     * gained is accounted for afterward, and the discard pile empties out.
     */
    @Test
    void aLegalPurchaseOfACombatDeckTechnologyGainsAllCopiesAndReshufflesTheCombatDeck() {
        OrderId order = new OrderId(TASSADAR, OrderType.RESEARCH, false, 0);
        CardId inDrawPile = new CardId(9001);
        CardId inDiscardPile = new CardId(9002);
        PSet<CardId> technologyDeck = HashTreePSet.from(HALLUCINATION_CARDS);
        Player tassadar = playerReadyToPurchase(
                TASSADAR, Faction.TASSADAR, 2, technologyDeck, List.of(inDrawPile),
                HashTreePSet.singleton(inDiscardPile));
        GameState state = researchFrameState(TASSADAR, tassadar, order, ResearchStep.TECHNOLOGY).build();
        Map<ResourceCardId, Integer> payment = Map.of(new ResourceCardId.PermanentResourceId(TASSADAR, 1), 2);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PurchaseTechnology(TASSADAR, order, "Hallucination", new Payment(payment)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.TechnologyPurchased purchased =
                assertInstanceOf(Event.TechnologyPurchased.class, decided.events().get(0));
        assertEquals(HashTreePSet.from(HALLUCINATION_CARDS), purchased.cardsGained());
        assertEquals(TechnologyDestination.COMBAT_DECK, purchased.destination());
        assertTrue(purchased.technologyDeck().isEmpty(), "both copies left the Technology deck");
        assertTrue(purchased.discardPile().isEmpty(), "every card was folded into the fresh draw pile");
        assertNotEquals(state.rng(), purchased.rng(), "the reshuffle consumed randomness");
        Set<CardId> accounted = new HashSet<>(purchased.combatCardDrawPile());
        accounted.addAll(purchased.discardPile());
        Set<CardId> expected = new HashSet<>(HALLUCINATION_CARDS);
        expected.add(inDrawPile);
        expected.add(inDiscardPile);
        assertEquals(expected, accounted);
        assertEquals(new Event.OrderReturned(order, ABADDON), decided.events().get(1));
    }

    // -- M10.4: SPO-BG-090/100/110 --

    /**
     * {@code RuleId.SPO_BG_090}: unlike an ordinary order ({@link #passResearchStepAtTechnologyClosesTheOrder}),
     * a special order's own {@code TECHNOLOGY} step advances into {@code SPECIAL_CAPABILITY}
     * instead of closing — even when the player declined the purchase.
     */
    @Test
    void passResearchStepAtTechnologyOnASpecialOrderAdvancesToSpecialCapability() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, true, 0);
        GameState state = researchFrameState(KERRIGAN, player(KERRIGAN, Faction.OVERMIND), order, ResearchStep.TECHNOLOGY)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PassResearchStep(KERRIGAN, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.ResearchStepAdvanced(order, ResearchStep.SPECIAL_CAPABILITY)), decided.events());
    }

    /** {@code RuleId.SPO_BG_090}: {@code Command.PassResearchStep} has nothing to decline there — it's a mandatory choice. */
    @Test
    void passResearchStepAtSpecialCapabilityIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, true, 0);
        GameState state =
                researchFrameState(KERRIGAN, player(KERRIGAN, Faction.OVERMIND), order, ResearchStep.SPECIAL_CAPABILITY)
                        .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PassResearchStep(KERRIGAN, order));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongResearchStep(ResearchStep.SPECIAL_CAPABILITY, RuleId.SPO_BG_090), refused.rejection());
    }

    /**
     * {@code RuleId.SPO_BG_090}/{@code SPO_BG_110}: on a special order, purchasing a Combat-deck-bound
     * technology ("Hallucination", two copies) advances to {@code SPECIAL_CAPABILITY} instead of
     * closing, and the gained cards are tracked onto {@code Frame.ResearchFrame.
     * purchasedCombatDeckCards} — proven end-to-end by then choosing {@code TECH_CARD_TO_HAND} and
     * naming one of the two copies, which moves exactly that card into hand.
     */
    @Test
    void purchasingACombatDeckTechnologyOnASpecialOrderTracksItForTheSpecialCapabilityChoice() {
        OrderId order = new OrderId(TASSADAR, OrderType.RESEARCH, true, 0);
        PSet<CardId> technologyDeck = HashTreePSet.from(HALLUCINATION_CARDS);
        Player tassadar = playerReadyToPurchase(
                TASSADAR, Faction.TASSADAR, 2, technologyDeck, List.of(), HashTreePSet.empty());
        GameState state = researchFrameState(TASSADAR, tassadar, order, ResearchStep.TECHNOLOGY).build();
        Map<ResourceCardId, Integer> payment = Map.of(new ResourceCardId.PermanentResourceId(TASSADAR, 1), 2);

        DecideOutcome purchaseOutcome = Decider.decide(
                state, CATALOG, new Command.PurchaseTechnology(TASSADAR, order, "Hallucination", new Payment(payment)));
        DecideOutcome.Decided purchaseDecided = assertInstanceOf(DecideOutcome.Decided.class, purchaseOutcome);
        assertEquals(
                new Event.ResearchStepAdvanced(order, ResearchStep.SPECIAL_CAPABILITY),
                purchaseDecided.events().get(1));
        GameState afterPurchase = Applier.applyAll(state, purchaseDecided.events());

        CardId chosenCard = HALLUCINATION_CARDS.get(0);
        DecideOutcome choiceOutcome = Decider.decide(afterPurchase, CATALOG,
                new Command.ChooseSpecialResearchCapability(
                        TASSADAR, order, SpecialResearchCapability.TECH_CARD_TO_HAND, Optional.of(chosenCard)));

        DecideOutcome.Decided choiceDecided = assertInstanceOf(DecideOutcome.Decided.class, choiceOutcome);
        Event.TechnologyCardMovedToHand moved =
                assertInstanceOf(Event.TechnologyCardMovedToHand.class, choiceDecided.events().get(0));
        assertEquals(TASSADAR, moved.player());
        assertEquals(chosenCard, moved.card());
        assertEquals(HashTreePSet.singleton(chosenCard), moved.hand());
        assertEquals(List.of(HALLUCINATION_CARDS.get(1)), moved.combatCardDrawPile());
        assertEquals(new Event.OrderReturned(order, ABADDON), choiceDecided.events().get(1));
    }

    /**
     * {@code RuleId.SPO_BG_110}: "Yamato Gun"'s two physical copies are NOT fungible (major attack 9
     * vs. 10, see {@code TechCardFixtures}) — the player must be able to name either one, not just
     * the lowest-index copy an earlier, incorrect implementation always picked automatically
     * (sc-boardgame/rulesEngine#16). Choosing the higher-index copy moves exactly that one into hand
     * and leaves the other in the draw pile.
     */
    @Test
    void chooseSpecialResearchCapabilityTechCardToHandLetsThePlayerNameEitherNonFungibleCopy() {
        OrderId order = new OrderId(RAYNOR, OrderType.RESEARCH, true, 0);
        PSet<CardId> technologyDeck = HashTreePSet.from(YAMATO_GUN_CARDS);
        Player raynor = playerReadyToPurchase(
                RAYNOR, Faction.RAYNOR, 2, technologyDeck, List.of(), HashTreePSet.empty());
        GameState state = researchFrameState(RAYNOR, raynor, order, ResearchStep.TECHNOLOGY).build();
        Map<ResourceCardId, Integer> payment = Map.of(
                new ResourceCardId.PermanentResourceId(RAYNOR, 0), 1,
                new ResourceCardId.PermanentResourceId(RAYNOR, 1), 1);

        DecideOutcome purchaseOutcome = Decider.decide(
                state, CATALOG, new Command.PurchaseTechnology(RAYNOR, order, "Yamato Gun", new Payment(payment)));
        DecideOutcome.Decided purchaseDecided = assertInstanceOf(DecideOutcome.Decided.class, purchaseOutcome);
        GameState afterPurchase = Applier.applyAll(state, purchaseDecided.events());

        CardId higherIndexCopy = YAMATO_GUN_CARDS.get(1);
        DecideOutcome choiceOutcome = Decider.decide(afterPurchase, CATALOG,
                new Command.ChooseSpecialResearchCapability(
                        RAYNOR, order, SpecialResearchCapability.TECH_CARD_TO_HAND, Optional.of(higherIndexCopy)));

        DecideOutcome.Decided choiceDecided = assertInstanceOf(DecideOutcome.Decided.class, choiceOutcome);
        Event.TechnologyCardMovedToHand moved =
                assertInstanceOf(Event.TechnologyCardMovedToHand.class, choiceDecided.events().get(0));
        assertEquals(higherIndexCopy, moved.card());
        assertEquals(HashTreePSet.singleton(higherIndexCopy), moved.hand());
        assertEquals(List.of(YAMATO_GUN_CARDS.get(0)), moved.combatCardDrawPile());
    }

    /**
     * {@code RuleId.SPO_BG_110}: a {@code card} not among {@code
     * Frame.ResearchFrame.purchasedCombatDeckCards} — whether it names some unrelated card or is
     * simply absent — is refused rather than silently substituting a different one.
     */
    @Test
    void chooseSpecialResearchCapabilityTechCardToHandRefusesACardNotAmongThePurchasedOnes() {
        OrderId order = new OrderId(TASSADAR, OrderType.RESEARCH, true, 0);
        PSet<CardId> technologyDeck = HashTreePSet.from(HALLUCINATION_CARDS);
        Player tassadar = playerReadyToPurchase(
                TASSADAR, Faction.TASSADAR, 2, technologyDeck, List.of(), HashTreePSet.empty());
        GameState state = researchFrameState(TASSADAR, tassadar, order, ResearchStep.TECHNOLOGY).build();
        Map<ResourceCardId, Integer> payment = Map.of(new ResourceCardId.PermanentResourceId(TASSADAR, 1), 2);
        DecideOutcome purchaseOutcome = Decider.decide(
                state, CATALOG, new Command.PurchaseTechnology(TASSADAR, order, "Hallucination", new Payment(payment)));
        GameState afterPurchase = Applier.applyAll(
                state, assertInstanceOf(DecideOutcome.Decided.class, purchaseOutcome).events());

        DecideOutcome unrelatedCardOutcome = Decider.decide(afterPurchase, CATALOG,
                new Command.ChooseSpecialResearchCapability(TASSADAR, order,
                        SpecialResearchCapability.TECH_CARD_TO_HAND, Optional.of(new CardId(9999))));
        DecideOutcome.Refused unrelatedCardRefused =
                assertInstanceOf(DecideOutcome.Refused.class, unrelatedCardOutcome);
        assertEquals(new Rejection.InvalidTechCardChoice(RuleId.SPO_BG_110), unrelatedCardRefused.rejection());

        DecideOutcome noCardOutcome = Decider.decide(afterPurchase, CATALOG,
                new Command.ChooseSpecialResearchCapability(
                        TASSADAR, order, SpecialResearchCapability.TECH_CARD_TO_HAND, Optional.empty()));
        DecideOutcome.Refused noCardRefused = assertInstanceOf(DecideOutcome.Refused.class, noCardOutcome);
        assertEquals(new Rejection.InvalidTechCardChoice(RuleId.SPO_BG_110), noCardRefused.rejection());
    }

    /** {@code RuleId.SPO_BG_100}: option A takes no {@code card} — naming one anyway is refused. */
    @Test
    void chooseSpecialResearchCapabilityDrawEventCardRefusesWhenACardIsNamed() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, true, 0);
        GameState state =
                researchFrameState(KERRIGAN, player(KERRIGAN, Faction.OVERMIND), order, ResearchStep.SPECIAL_CAPABILITY)
                        .eventDeck(new EventCardId(7))
                        .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseSpecialResearchCapability(
                KERRIGAN, order, SpecialResearchCapability.DRAW_EVENT_CARD, Optional.of(new CardId(9999))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.InvalidTechCardChoice(RuleId.SPO_BG_110), refused.rejection());
    }

    /** {@code RuleId.SPO_BG_100}: option A always draws one Event card and closes the order. */
    @Test
    void chooseSpecialResearchCapabilityDrawEventCardDrawsAndClosesTheOrder() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, true, 0);
        GameState state =
                researchFrameState(KERRIGAN, player(KERRIGAN, Faction.OVERMIND), order, ResearchStep.SPECIAL_CAPABILITY)
                        .eventDeck(new EventCardId(7))
                        .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseSpecialResearchCapability(
                KERRIGAN, order, SpecialResearchCapability.DRAW_EVENT_CARD, Optional.empty()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDrawn(KERRIGAN, new EventCardId(7)),
                        new Event.OrderReturned(order, ABADDON),
                        new Event.ExecutionTurnAdvanced(RAYNOR)),
                decided.events());
    }

    /**
     * {@code RuleId.SPO_BG_110}: no technology was purchased this order, so {@code
     * Frame.ResearchFrame.purchasedCombatDeckCards} is empty — {@code TECH_CARD_TO_HAND} is refused.
     */
    @Test
    void chooseSpecialResearchCapabilityTechCardToHandWithNoPurchaseIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, true, 0);
        GameState state =
                researchFrameState(KERRIGAN, player(KERRIGAN, Faction.OVERMIND), order, ResearchStep.SPECIAL_CAPABILITY)
                        .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseSpecialResearchCapability(
                KERRIGAN, order, SpecialResearchCapability.TECH_CARD_TO_HAND, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoTechnologyPurchasedThisOrder(RuleId.SPO_BG_110), refused.rejection());
    }

    /** {@code RuleId.SPO_BG_090}: only legal while the frame genuinely sits at {@code SPECIAL_CAPABILITY}. */
    @Test
    void chooseSpecialResearchCapabilityAtTheWrongStepIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.RESEARCH, true, 0);
        GameState state = researchFrameState(KERRIGAN, player(KERRIGAN, Faction.OVERMIND), order, ResearchStep.TECHNOLOGY)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseSpecialResearchCapability(
                KERRIGAN, order, SpecialResearchCapability.DRAW_EVENT_CARD, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongResearchStep(ResearchStep.TECHNOLOGY, RuleId.SPO_BG_090), refused.rejection());
    }
}
