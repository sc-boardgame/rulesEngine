package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.EventCardEffect;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.EventCardTurnQuery;
import engine.query.FactionSheetQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.TreePVector;

/**
 * M11.2 ({@code RuleId.REGR_BG_145}, the eight Strategy designs): direct {@code Decider.decide}
 * tests against the exact rule/query each design overrides, mirroring {@code
 * RegroupingDeciderStepEightTest}'s house style — real catalog Event-card data throughout ({@code
 * CatalogFixtures.m1Stub()} already carries the real 70-card Event deck, M6.10), found by printed
 * name via {@link #eventCardNamed}.
 */
class RegroupingDeciderStrategyTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;

    private static final EventCardId AGGRESSIVE_STRATEGY = eventCardNamed("Aggressive Strategy");
    private static final EventCardId DEFENSIVE_STRATEGY = eventCardNamed("Defensive Strategy");
    private static final EventCardId VERSATILE_STRATEGY = eventCardNamed("Versatile Strategy");
    private static final EventCardId INDUSTRIAL_STRATEGY = eventCardNamed("Industrial Strategy");
    private static final EventCardId PROGRESSIVE_STRATEGY = eventCardNamed("Progressive Strategy");
    private static final EventCardId SPECIALIZED_STRATEGY = eventCardNamed("Specialized Strategy");
    private static final EventCardId UNCONVENTIONAL_STRATEGY = eventCardNamed("Unconventional Strategy");

    private static EventCardId eventCardNamed(String printedName) {
        for (var entry : CATALOG.eventCards().entrySet()) {
            if (entry.getValue().printedName().equals(printedName)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("no such Event card in the catalog: " + printedName);
    }

    private static Player player(PlayerId id) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(2, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static Player playerWithHand(PlayerId id, int handSize) {
        java.util.Set<CardId> hand = new java.util.LinkedHashSet<>();
        for (int i = 0; i < handSize; i++) {
            hand.add(new CardId(9500 + i));
        }
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(2, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.from(hand), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    // -- REGR-BG-145: Strategy mutual exclusion --

    /**
     * {@code RuleId.REGR_BG_145}: executing a second Strategy card discards the first the instant
     * it lands in the player's play area, in the very same command's own event list.
     */
    @Test
    void executingASecondStrategyCardSupersedesTheFirst() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(AGGRESSIVE_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .eventCard(DEFENSIVE_STRATEGY, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(KERRIGAN, DEFENSIVE_STRATEGY));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, DEFENSIVE_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN)),
                        new Event.StrategyCardSuperseded(KERRIGAN, AGGRESSIVE_STRATEGY)),
                decided.events());
        GameState after = Applier.applyAll(state, decided.events());
        assertEquals(new EventCardLocation.Discarded(), after.eventCards().get(AGGRESSIVE_STRATEGY).location());
        assertEquals(
                new EventCardLocation.InPlayArea(KERRIGAN), after.eventCards().get(DEFENSIVE_STRATEGY).location());
    }

    /** A non-Strategy card executed alongside an existing Strategy card never supersedes it. */
    @Test
    void executingAnOrdinaryCardNeverSupersedesAnActiveStrategyCard() {
        // (M11.6) Every non-Strategy design now carries real effects except the four M11.1
        // battle-modifier designs, whose own Ability data isn't dispatched through resolveEffect
        // at all — genuinely the last "ordinary card with no resolution" stand-in left.
        EventCardId ordinary = eventCardNamed("Advanced Reconnaissance");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(AGGRESSIVE_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .eventCard(ordinary, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(KERRIGAN, ordinary));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.EventCardExecuted(KERRIGAN, ordinary, new EventCardLocation.InPlayArea(KERRIGAN))),
                decided.events());
    }

    // -- Aggressive Strategy: hand limit +1 --

    /**
     * {@code RuleId.REGR_BG_180}: Aggressive Strategy's own printed hand-limit bonus is read at
     * the exact {@code EventCardTurnQuery.combatCardHandLimit} call site {@code
     * decideDiscardCombatCards} uses — a hand exactly one over the printed limit satisfies the
     * check without any discard at all, for a holder only.
     */
    @Test
    void aggressiveStrategyRaisesTheHandLimitByOneAtStepNine() {
        int printedLimit = FactionSheetQuery.of(CATALOG, GameStateFixtures.factionOf(KERRIGAN), false).combatCardHandLimit();
        Player holder = withHandSizeAndInPlayArea(KERRIGAN, printedLimit + 1, AGGRESSIVE_STRATEGY);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(holder).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.singleton(KERRIGAN)))
                .eventCard(AGGRESSIVE_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .build();

        DecideOutcome outcome = RegroupingDecider.decideDiscardCombatCards(
                state, CATALOG, new Command.DiscardCombatCards(KERRIGAN, java.util.Set.of()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.HandLimitSatisfied(KERRIGAN)), decided.events());
    }

    /** Control: the same hand size, no Aggressive Strategy, still owes a discard. */
    @Test
    void withoutAggressiveStrategyTheSameHandSizeStillOwesADiscard() {
        int printedLimit = FactionSheetQuery.of(CATALOG, GameStateFixtures.factionOf(KERRIGAN), false).combatCardHandLimit();
        Player nonHolder = playerWithHand(KERRIGAN, printedLimit + 1);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(nonHolder).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.singleton(KERRIGAN)))
                .build();

        DecideOutcome outcome = RegroupingDecider.decideDiscardCombatCards(
                state, CATALOG, new Command.DiscardCombatCards(KERRIGAN, java.util.Set.of()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().isEmpty(), "still one over the printed limit, so no HandLimitSatisfied yet");
    }

    private static Player withHandSizeAndInPlayArea(PlayerId id, int handSize, EventCardId inPlayArea) {
        java.util.Set<CardId> hand = new java.util.LinkedHashSet<>();
        for (int i = 0; i < handSize; i++) {
            hand.add(new CardId(9600 + i));
        }
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(2, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.from(hand), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    // -- Versatile Strategy: execute 2 event cards per Regrouping Phase --

    /**
     * {@code RuleId.REGR_BG_140}: a Versatile Strategy holder may execute 2 cards in one {@code
     * Command.PlayEventCard} — {@code EventCardTurnQuery.eventCardExecutionLimit}'s own override.
     */
    @Test
    void versatileStrategyAllowsExecutingTwoOrdinaryCardsInOneCommand() {
        // (M11.6) Repointed to the last two "ordinary card with no resolution" designs left —
        // see executingAnOrdinaryCardNeverSupersedesAnActiveStrategyCard's own note.
        EventCardId first = eventCardNamed("Advanced Reconnaissance");
        EventCardId second = eventCardNamed("Flawless Defense Plan");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(VERSATILE_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .eventCard(first, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(second, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(
                state, CATALOG, new Command.PlayEventCard(KERRIGAN, TreePVector.from(List.of(first, second))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, first, new EventCardLocation.InPlayArea(KERRIGAN)),
                        new Event.EventCardExecuted(KERRIGAN, second, new EventCardLocation.InPlayArea(KERRIGAN))),
                decided.events());
    }

    /** Control: without Versatile Strategy, naming two cards at once is refused outright. */
    @Test
    void withoutVersatileStrategyNamingTwoCardsAtOnceIsRefused() {
        EventCardId first = eventCardNamed("Saboteur");
        EventCardId second = eventCardNamed("Informant");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(first, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(second, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(
                state, CATALOG, new Command.PlayEventCard(KERRIGAN, TreePVector.from(List.of(first, second))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardSelection(RuleId.REGR_BG_140), refused.rejection());
    }

    // -- Industrial Strategy: spend 1 mineral + 1 gas for 1 conquest point, at Regrouping-open --

    /**
     * (Industrial Strategy) {@code Command.UseIndustrialStrategy} pays the printed 1 mineral + 1
     * gas via the permanent-resource worker mechanism and gains 1 conquest point, closing the
     * player's own {@code pendingStrategyChoices} entry.
     */
    @Test
    void industrialStrategyPaysForOneConquestPoint() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(),
                        HashTreePSet.singleton(KERRIGAN)))
                .eventCard(INDUSTRIAL_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .build();
        Map<ResourceCardId, Integer> payment = Map.of(
                new ResourceCardId.PermanentResourceId(KERRIGAN, 0), 1,
                new ResourceCardId.PermanentResourceId(KERRIGAN, 1), 1);

        DecideOutcome outcome = EventCardDecider.decideUseIndustrialStrategy(
                state, CATALOG, new Command.UseIndustrialStrategy(KERRIGAN, INDUSTRIAL_STRATEGY, new Payment(payment)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Map<ResourceCardId, engine.query.ResourcePaymentQuery.CardPayment> expectedPayment = Map.of(
                new ResourceCardId.PermanentResourceId(KERRIGAN, 0),
                new engine.query.ResourcePaymentQuery.CardPayment(1, engine.query.ResourcePaymentQuery.LegalPaymentOutcome.NORMAL),
                new ResourceCardId.PermanentResourceId(KERRIGAN, 1),
                new engine.query.ResourcePaymentQuery.CardPayment(1, engine.query.ResourcePaymentQuery.LegalPaymentOutcome.NORMAL));
        assertEquals(
                List.of(
                        new Event.IndustrialStrategyUsed(KERRIGAN, INDUSTRIAL_STRATEGY, expectedPayment, Map.of()),
                        new Event.ConquestPointsGained(KERRIGAN, 1),
                        new Event.StrategyChoiceResolved(KERRIGAN)),
                decided.events());
        GameState after = Applier.applyAll(state, decided.events());
        assertEquals(1, after.players().get(KERRIGAN).conquestPoints());
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) after.flow().stack().get(0);
        assertTrue(frame.pendingStrategyChoices().isEmpty());
    }

    // -- Progressive Strategy: draw the top Event-deck card, at Regrouping-open --

    @Test
    void progressiveStrategyDrawsTheTopOfTheEventDeck() {
        EventCardId topOfDeck = eventCardNamed("Rich Vein");
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(),
                        HashTreePSet.singleton(KERRIGAN)))
                .eventCard(PROGRESSIVE_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .eventDeck(topOfDeck)
                .build();

        DecideOutcome outcome = EventCardDecider.decideUseProgressiveStrategy(
                state, CATALOG, new Command.UseProgressiveStrategy(KERRIGAN, PROGRESSIVE_STRATEGY));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDrawn(KERRIGAN, topOfDeck),
                        new Event.StrategyChoiceResolved(KERRIGAN)),
                decided.events());
    }

    // -- Specialized Strategy: recover up to 2 Combat cards from discard/deck, at Regrouping-open --

    @Test
    void specializedStrategyRecoversCombatCardsFromDiscardAndDeck() {
        CardId fromDiscard = new CardId(9700);
        CardId fromDeck = new CardId(9701);
        Player holder = new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, new WorkerPool(2, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.singleton(fromDeck), HashTreePSet.empty(), HashTreePSet.singleton(fromDiscard),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(holder).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(),
                        HashTreePSet.singleton(KERRIGAN)))
                .eventCard(SPECIALIZED_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decideUseSpecializedStrategy(
                state, CATALOG, new Command.UseSpecializedStrategy(
                        KERRIGAN, SPECIALIZED_STRATEGY, HashTreePSet.from(List.of(fromDiscard, fromDeck))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.CombatCardsRecoveredByStrategy(
                                KERRIGAN, SPECIALIZED_STRATEGY, HashTreePSet.from(List.of(fromDiscard, fromDeck))),
                        new Event.StrategyChoiceResolved(KERRIGAN)),
                decided.events());
        GameState after = Applier.applyAll(state, decided.events());
        Player updated = after.players().get(KERRIGAN);
        assertTrue(updated.hand().contains(fromDiscard));
        assertTrue(updated.hand().contains(fromDeck));
        assertTrue(updated.discardPile().isEmpty());
        assertTrue(updated.combatCardDrawPile().isEmpty());
    }

    /** More than the printed maximum (2) is refused outright. */
    @Test
    void specializedStrategyRefusesMoreThanTheePrintedMaximum() {
        CardId a = new CardId(9702);
        CardId b = new CardId(9703);
        CardId c = new CardId(9704);
        Player holder = new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, new WorkerPool(2, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.from(List.of(a, b, c)),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(holder).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(),
                        HashTreePSet.singleton(KERRIGAN)))
                .eventCard(SPECIALIZED_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decideUseSpecializedStrategy(
                state, CATALOG, new Command.UseSpecializedStrategy(
                        KERRIGAN, SPECIALIZED_STRATEGY, HashTreePSet.from(List.of(a, b, c))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalCombatCardRecoverySelection(RuleId.REGR_BG_010), refused.rejection());
    }

    // -- Decline: closes the roster with no other effect --

    @Test
    void decliningAStrategyChoiceOnlyResolvesTheRoster() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(),
                        HashTreePSet.singleton(KERRIGAN)))
                .eventCard(PROGRESSIVE_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .eventDeck(eventCardNamed("Rich Vein"))
                .build();

        DecideOutcome outcome = EventCardDecider.decideDeclineStrategyChoice(state, CATALOG, new Command.DeclineStrategyChoice(KERRIGAN, PROGRESSIVE_STRATEGY));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.StrategyChoiceResolved(KERRIGAN)), decided.events());
    }

    // -- The pendingStrategyChoices roster blocks Steps 1-7 until resolved --

    /**
     * Finding 3: while a Strategy-holder's own start-of-Regrouping choice is still pending, Steps
     * 1-7's own automatic cascade does not run; the instant his choice resolves, the cascade
     * catches up in the same {@code runAutoTransitions} pass.
     */
    @Test
    void steps1Through7WaitForThePendingStrategyChoiceRosterToEmpty() {
        OrderId kerriganBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(kerriganBuild)))
                .order(kerriganBuild, GameStateFixtures.PRIDEWATER)
                .eventCard(PROGRESSIVE_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .eventDeck(eventCardNamed("Rich Vein"))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ExecuteOrder(KERRIGAN, kerriganBuild));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        // The automatic cascade must not have run Step 1 (RegroupingStepAdvanced to
        // LOSE_RESOURCE_CARDS) yet — only RegroupingPhaseBegan with the roster populated.
        assertTrue(decided.events().stream().anyMatch(e -> e instanceof Event.RegroupingPhaseBegan begun
                && begun.pendingStrategyChoices().contains(KERRIGAN)));
        assertTrue(decided.events().stream().noneMatch(
                e -> e instanceof Event.RegroupingStepAdvanced advanced
                        && advanced.step() == RegroupingStep.LOSE_RESOURCE_CARDS));

        GameState afterOpen = Applier.applyAll(state, decided.events());
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) afterOpen.flow().stack().get(0);
        assertEquals(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, frame.step());
        assertTrue(frame.pendingStrategyChoices().contains(KERRIGAN));

        DecideOutcome resolved = Decider.decide(
                afterOpen, CATALOG, new Command.UseProgressiveStrategy(KERRIGAN, PROGRESSIVE_STRATEGY));
        DecideOutcome.Decided resolvedDecided = assertInstanceOf(DecideOutcome.Decided.class, resolved);
        // Now that the roster is empty, the same cascade catches up: at least Step 1's own advance
        // must appear among the resolved events.
        assertTrue(resolvedDecided.events().stream().anyMatch(
                e -> e instanceof Event.RegroupingStepAdvanced advanced
                        && advanced.step() == RegroupingStep.LOSE_RESOURCE_CARDS));
    }

    // -- Unconventional Strategy: bypasses SPO-BG-020's R&D module cap --

    /**
     * {@code RuleId.SPO_BG_020}: a player with zero built R&D modules can normally never place a
     * special order (round-1 case); Unconventional Strategy bypasses the check entirely.
     */
    @Test
    void unconventionalStrategyBypassesTheRAndDModuleCap() {
        Player holder = new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(holder).player(player(RAYNOR))
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .eventCard(UNCONVENTIONAL_STRATEGY, new EventCardLocation.InPlayArea(KERRIGAN))
                .build();

        DecideOutcome outcome = PlanningDecider.decidePlaceOrder(
                state, CATALOG, new Command.PlaceOrder(KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(
                        new OrderId(KERRIGAN, OrderType.BUILD, true, 0), GameStateFixtures.PRIDEWATER)),
                decided.events());
    }

    /** Control: without the card, the same setup is refused. */
    @Test
    void withoutUnconventionalStrategyTheSameSetupIsRefused() {
        Player holder = new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .player(holder).player(player(RAYNOR))
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(KERRIGAN, RAYNOR))))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceOrder(KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, true));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.InsufficientResearchModules(0, RuleId.SPO_BG_020), refused.rejection());
    }
}
