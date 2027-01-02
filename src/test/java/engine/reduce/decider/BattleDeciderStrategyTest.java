package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.ReduceResult;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Skirmish;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * M11.2 (Aggressive/Defensive/Adaptive Strategy): direct {@code BattleDecider} tests against the
 * exact battle-flow call sites these three designs override — mirrors {@code BattleDeciderTest}'s
 * house style, real catalog Event/Combat-card data throughout.
 */
class BattleDeciderStrategyTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

    private static final CardId ZERG_STANDARD_1 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(0);
    private static final CardId ZERG_STANDARD_2 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(1);
    private static final CardId ZERG_STANDARD_3 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(2);
    private static final CardId ZERG_STANDARD_4 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(3);
    private static final CardId ZERG_REINFORCEMENT_1 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(16);
    private static final CardId TERRAN_STANDARD_1 = CATALOG.factionCardPool().get(Faction.RAYNOR).get(0);
    private static final CardId TERRAN_STANDARD_2 = CATALOG.factionCardPool().get(Faction.RAYNOR).get(1);
    private static final CardId TERRAN_STANDARD_3 = CATALOG.factionCardPool().get(Faction.RAYNOR).get(2);

    private static EventCardId eventCardNamed(String printedName) {
        for (var entry : CATALOG.eventCards().entrySet()) {
            if (entry.getValue().printedName().equals(printedName)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("no such Event card in the catalog: " + printedName);
    }

    private static final EventCardId AGGRESSIVE_STRATEGY = eventCardNamed("Aggressive Strategy");
    private static final EventCardId DEFENSIVE_STRATEGY = eventCardNamed("Defensive Strategy");
    private static final EventCardId ADAPTIVE_STRATEGY = eventCardNamed("Adaptive Strategy");

    private static Player player(PlayerId id, Faction faction, List<CardId> combatCardDrawPile) {
        return player(id, faction, combatCardDrawPile, Set.of());
    }

    private static Player player(PlayerId id, Faction faction, List<CardId> combatCardDrawPile, Set<CardId> hand) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.from(combatCardDrawPile), HashTreePSet.from(hand), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    // -- Aggressive/Defensive Strategy: Step 3 bonus Combat-card draws --

    /** (Aggressive Strategy) The attacker's own Step 3 draw gains +1 when he holds an active Aggressive Strategy card. */
    @Test
    void aggressiveStrategyGrantsTheAttackerOneBonusCombatCardDraw() {
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND,
                        List.of(ZERG_STANDARD_1, ZERG_STANDARD_2, ZERG_STANDARD_3, ZERG_STANDARD_4)))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(TERRAN_STANDARD_1)))
                .planet(PLANET, 2)
                .eventCard(AGGRESSIVE_STRATEGY, new EventCardLocation.InPlayArea(ATTACKER))
                .build();

        List<Event> events = BattleDecider.drawCombatCardsForBattle(state, CATALOG, state.rng(), ATTACKER, DEFENDER, false);

        Event.CombatCardsDrawn attackerDrawn = (Event.CombatCardsDrawn) events.get(0);
        assertEquals(ATTACKER, attackerDrawn.player());
        assertEquals(4, attackerDrawn.hand().size(), "3 (base) + 1 (Aggressive Strategy)");
    }

    /** (Defensive Strategy) The defender's own Step 3 draw gains +2 when he holds an active Defensive Strategy card. */
    @Test
    void defensiveStrategyGrantsTheDefenderTwoBonusCombatCardDraws() {
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND,
                        List.of(ZERG_STANDARD_1, ZERG_STANDARD_2, ZERG_STANDARD_3)))
                .player(player(DEFENDER, Faction.RAYNOR,
                        List.of(TERRAN_STANDARD_1, TERRAN_STANDARD_2, TERRAN_STANDARD_3)))
                .planet(PLANET, 2)
                .eventCard(DEFENSIVE_STRATEGY, new EventCardLocation.InPlayArea(DEFENDER))
                .build();

        List<Event> events = BattleDecider.drawCombatCardsForBattle(state, CATALOG, state.rng(), ATTACKER, DEFENDER, false);

        Event.CombatCardsDrawn defenderDrawn = (Event.CombatCardsDrawn) events.get(1);
        assertEquals(DEFENDER, defenderDrawn.player());
        assertEquals(3, defenderDrawn.hand().size(), "1 (base, non-Protoss) + 2 (Defensive Strategy)");
    }

    /** Control: without either card, the ordinary base draw counts apply. */
    @Test
    void withoutEitherStrategyCardTheOrdinaryDrawCountsApply() {
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_1, ZERG_STANDARD_2, ZERG_REINFORCEMENT_1)))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(ZERG_STANDARD_1)))
                .planet(PLANET, 2)
                .build();

        List<Event> events = BattleDecider.drawCombatCardsForBattle(state, CATALOG, state.rng(), ATTACKER, DEFENDER, false);

        assertEquals(3, ((Event.CombatCardsDrawn) events.get(0)).hand().size());
        assertEquals(1, ((Event.CombatCardsDrawn) events.get(1)).hand().size());
    }

    // -- Adaptive Strategy: draw 2, look, choose 1 to play and 1 to discard --

    private static GameStateBuilder cardPlacementState(List<CardId> attackerDrawPile) {
        Skirmish skirmish = new Skirmish(
                new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 0), new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 0),
                HashTreePSet.empty(), Skirmish.CardPlacement.empty(), Skirmish.CardPlacement.empty());
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, attackerDrawPile))
                .player(player(DEFENDER, Faction.RAYNOR, List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.PLACE_COMBAT_CARDS, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER))
                                .withSkirmishes(TreePVector.singleton(skirmish)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .eventCard(ADAPTIVE_STRATEGY, new EventCardLocation.InPlayArea(ATTACKER));
    }

    /** The player has seen the card he picked, so it can't go back to the deck ({@code RuleId.BTL_BG_080}). */
    @Test
    void aCardPickedWithAdaptiveStrategyCannotBeTakenBack() {
        GameState state = cardPlacementState(List.of(ZERG_STANDARD_1, ZERG_STANDARD_2)).build();
        for (Command command : List.of(
                new Command.UseAdaptiveStrategy(ATTACKER, ORDER, 0, ADAPTIVE_STRATEGY),
                new Command.ChooseAdaptiveStrategyCard(ATTACKER, ORDER, 0, ZERG_STANDARD_1))) {
            state = Applier.applyAll(state, assertInstanceOf(
                    DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command)).events());
        }

        DecideOutcome outcome = Decider.decide(
                state, CATALOG,
                new Command.UnplaceCombatCard(ATTACKER, ORDER, 0, CombatCardSlot.STANDARD));

        assertEquals(
                new Rejection.CannotUnplaceCardPlayedFromDeck(0, engine.rules.RuleId.BTL_BG_080),
                assertInstanceOf(DecideOutcome.Refused.class, outcome).rejection());
    }

    /**
     * {@code EventCardEffect.OffersDrawTwoChooseOneFromDeck}: draws two standard cards (skipping a
     * reinforcement along the way, same cascade {@code PlaceCombatCardFromDeck} uses), then places
     * whichever of the two the player names and discards the other.
     */
    @Test
    void adaptiveStrategyDrawsTwoCandidatesThenPlacesTheChosenOneAndDiscardsTheOther() {
        GameState state = cardPlacementState(
                List.of(ZERG_REINFORCEMENT_1, ZERG_STANDARD_1, ZERG_STANDARD_2)).build();

        DecideOutcome drawOutcome = SkirmishArrangementDecider.decideUseAdaptiveStrategy(
                state, CATALOG, new Command.UseAdaptiveStrategy(ATTACKER, ORDER, 0, ADAPTIVE_STRATEGY));

        DecideOutcome.Decided drawDecided = assertInstanceOf(DecideOutcome.Decided.class, drawOutcome);
        assertEquals(1, drawDecided.events().size());
        Event.AdaptiveStrategyCardsDrawn drawn = assertInstanceOf(
                Event.AdaptiveStrategyCardsDrawn.class, drawDecided.events().get(0));
        assertEquals(ZERG_STANDARD_1, drawn.candidateA());
        assertEquals(ZERG_STANDARD_2, drawn.candidateB());
        assertEquals(HashTreePSet.singleton(ZERG_REINFORCEMENT_1), drawn.discardPile());
        assertTrue(drawn.combatCardDrawPile().isEmpty());

        GameState afterDraw = Applier.applyAll(state, drawDecided.events());
        Frame.BattleFrame frameAfterDraw = (Frame.BattleFrame) afterDraw.flow().stack().get(0);
        assertEquals(Optional.of(new engine.state.AdaptiveStrategyDraw(BattleSide.ATTACKER, 0, ZERG_STANDARD_1, ZERG_STANDARD_2)),
                frameAfterDraw.pendingAdaptiveDraw());

        DecideOutcome chooseOutcome = SkirmishArrangementDecider.decideChooseAdaptiveStrategyCard(
                afterDraw, CATALOG, new Command.ChooseAdaptiveStrategyCard(ATTACKER, ORDER, 0, ZERG_STANDARD_1));

        DecideOutcome.Decided chooseDecided = assertInstanceOf(DecideOutcome.Decided.class, chooseOutcome);
        assertEquals(
                List.of(new Event.AdaptiveStrategyCardChosen(
                        ORDER, ATTACKER, BattleSide.ATTACKER, 0, ZERG_STANDARD_1, ZERG_STANDARD_2, false)),
                chooseDecided.events());

        GameState afterChoice = Applier.applyAll(afterDraw, chooseDecided.events());
        Frame.BattleFrame frameAfterChoice = (Frame.BattleFrame) afterChoice.flow().stack().get(0);
        assertEquals(Optional.empty(), frameAfterChoice.pendingAdaptiveDraw());
        assertEquals(Optional.of(ZERG_STANDARD_1), frameAfterChoice.skirmishes().get(0).attackerCards().standard());
        assertTrue(afterChoice.players().get(ATTACKER).discardPile().contains(ZERG_STANDARD_2));
    }

    /** {@code RuleId.BTL_BG_080}: nor can a reinforcement card left behind join a card picked from the deck. */
    @Test
    void adaptiveStrategyReturnsAReinforcementLeftBehindToTheHand() {
        GameState state = cardPlacementState(List.of())
                .player(player(ATTACKER, Faction.OVERMIND,
                        List.of(ZERG_STANDARD_1, ZERG_STANDARD_2), Set.of(ZERG_STANDARD_4, ZERG_REINFORCEMENT_1)))
                .build();
        Engine engine = new EngineImpl(CATALOG);
        for (Command command : List.of(
                new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_STANDARD_4),
                new Command.PlaceReinforcementCard(ATTACKER, ORDER, 0, ZERG_REINFORCEMENT_1),
                new Command.UnplaceCombatCard(ATTACKER, ORDER, 0, CombatCardSlot.STANDARD),
                new Command.UseAdaptiveStrategy(ATTACKER, ORDER, 0, ADAPTIVE_STRATEGY))) {
            state = reduced(engine, state, command);
        }

        assertEquals(Optional.empty(), ((Frame.BattleFrame) state.flow().stack().get(0))
                .skirmishes().get(0).attackerCards().reinforcement());
        assertTrue(state.players().get(ATTACKER).hand().contains(ZERG_REINFORCEMENT_1));
    }

    /**
     * The two drawn cards hold the skirmish's slot open until one is chosen. Before, a hand card could
     * take the slot and the battle went on, so the late choice put a card into a skirmish that was
     * already resolved, and the next {@code legalCommands} threw.
     */
    @Test
    void theBattleWaitsForTheAdaptiveStrategyChoice() {
        GameState state = cardPlacementState(List.of())
                .player(player(ATTACKER, Faction.OVERMIND,
                        List.of(ZERG_STANDARD_1, ZERG_STANDARD_2, ZERG_STANDARD_3), Set.of(ZERG_STANDARD_4)))
                .build();
        Engine engine = new EngineImpl(CATALOG);
        GameState drawn = reduced(engine, state, new Command.UseAdaptiveStrategy(ATTACKER, ORDER, 0, ADAPTIVE_STRATEGY));

        assertEquals(new ReduceResult.Refused(new Rejection.SkirmishAlreadyHasStandardCard(0, RuleId.CBT_BG_120)),
                engine.reduce(drawn, new Command.PlaceStandardCard(ATTACKER, ORDER, 0, ZERG_STANDARD_4)));
        assertEquals(new ReduceResult.Refused(new Rejection.SkirmishAlreadyHasStandardCard(0, RuleId.BTL_BG_080)),
                engine.reduce(drawn, new Command.PlaceCombatCardFromDeck(ATTACKER, ORDER, 0)));
        assertEquals(new ReduceResult.Refused(new Rejection.CardPlacementIncomplete(RuleId.CBT_BG_120)),
                engine.reduce(drawn, new Command.ConfirmCardPlacement(ATTACKER, ORDER)));

        Command.ChooseAdaptiveStrategyCard chooseFirst =
                new Command.ChooseAdaptiveStrategyCard(ATTACKER, ORDER, 0, ZERG_STANDARD_1);
        Command.ChooseAdaptiveStrategyCard chooseSecond =
                new Command.ChooseAdaptiveStrategyCard(ATTACKER, ORDER, 0, ZERG_STANDARD_2);
        List<Command> offeredInBattle = engine.legalCommands(drawn, ATTACKER).stream()
                .filter(command -> !(command instanceof Command.Forfeit)).toList();
        assertEquals(List.of(chooseFirst, chooseSecond), offeredInBattle);

        GameState chosen = reduced(engine, drawn, chooseFirst);
        GameState confirmed = reduced(engine, chosen, new Command.ConfirmCardPlacement(ATTACKER, ORDER));
        assertEquals(Optional.of(BattleSide.DEFENDER),
                ((Frame.BattleFrame) confirmed.flow().stack().get(0)).awaiting());
    }

    private static GameState reduced(Engine engine, GameState state, Command command) {
        return assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, command)).state();
    }

    /** Control: without Adaptive Strategy, {@code Command.UseAdaptiveStrategy} is refused outright. */
    @Test
    void useAdaptiveStrategyIsRefusedWithoutTheCard() {
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(ZERG_STANDARD_1, ZERG_STANDARD_2)))
                .player(player(DEFENDER, Faction.RAYNOR, List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(BattleStep.PLACE_COMBAT_CARDS, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withAwaiting(Optional.of(BattleSide.ATTACKER))
                                .withSkirmishes(TreePVector.singleton(new Skirmish(
                                        new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 0), new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 0),
                                        HashTreePSet.empty(), Skirmish.CardPlacement.empty(), Skirmish.CardPlacement.empty()))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome outcome = SkirmishArrangementDecider.decideUseAdaptiveStrategy(
                state, CATALOG, new Command.UseAdaptiveStrategy(ATTACKER, ORDER, 0, ADAPTIVE_STRATEGY));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.EventCardNotHeld(ADAPTIVE_STRATEGY, RuleId.BTL_BG_080), refused.rejection());
    }

    /**
     * {@code RuleId.RCH_BG_080} gap-fix: exactly one standard card is reachable in the whole pool
     * (the rest is a single reinforcement) — the first of Adaptive Strategy's two draws succeeds
     * trivially, but the second search, run against the now-smaller remaining pool, finds no
     * standard card left at all and is refused, rather than reshuffling the same reinforcement
     * forever.
     */
    @Test
    void useAdaptiveStrategySecondDrawIsRefusedWhenOnlyOneStandardCardIsReachableTotal() {
        GameState state = cardPlacementState(List.of(ZERG_STANDARD_1, ZERG_REINFORCEMENT_1)).build();

        DecideOutcome outcome = SkirmishArrangementDecider.decideUseAdaptiveStrategy(
                state, CATALOG, new Command.UseAdaptiveStrategy(ATTACKER, ORDER, 0, ADAPTIVE_STRATEGY));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoStandardCombatCardRemaining(RuleId.RCH_BG_080), refused.rejection());
    }
}
