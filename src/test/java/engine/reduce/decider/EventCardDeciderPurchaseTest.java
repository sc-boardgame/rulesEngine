package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.ModuleDefId;
import engine.catalog.Race;
import engine.command.Command;
import engine.command.Payment;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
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
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.TechnologyDestination;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * M11.5 (purchase cards): {@code Decider.decide} tests for {@code
 * EventCardDecider.decidePlayEventCard}'s new {@code EventCardEffect.GrantsBuildingOrModule}/{@code
 * GrantsTechnology} resolution paths (Base Construction, Brilliant Engineering, Technological
 * Advance, Technological Breakthrough), plus apply-fold tests for the four new events they emit —
 * mirrors {@code EventCardDeciderResourceTransportGalaxyTest}'s house style: real catalog
 * Event-card data, found by printed name.
 */
class EventCardDeciderPurchaseTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;

    private static final ResourceCardId KERRIGAN_MINERAL = new ResourceCardId.PermanentResourceId(KERRIGAN, 0);
    private static final ResourceCardId KERRIGAN_GAS = new ResourceCardId.PermanentResourceId(KERRIGAN, 1);

    private static final ModuleDefId ZERG_RESEARCH_MODULE =
            new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT);

    /** Every {@code CardId} in {@code faction}'s own catalog pool whose {@code techName} matches, sorted by index. */
    private static List<CardId> techCardsNamed(Faction faction, String techName) {
        return CATALOG.factionCardPool().get(faction).stream()
                .filter(id -> CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals(techName))
                .sorted((a, b) -> Integer.compare(a.index(), b.index()))
                .toList();
    }

    // "Chitinous Plating" (Zerg, 1 mineral/1 gas): a two-copy TechnologyOutcome.JoinsCombatDeckAsStandard.
    private static final List<CardId> CHITINOUS_PLATING_CARDS = techCardsNamed(Faction.KERRIGAN, "Chitinous Plating");
    // "Consume" (Zerg, 0 mineral/1 gas): a single-copy TechnologyOutcome.PermanentPlayAreaEffect.
    private static final CardId CONSUME_CARD = techCardsNamed(Faction.KERRIGAN, "Consume").get(0);

    private static EventCardId eventCardNamed(String printedName) {
        for (var entry : CATALOG.eventCards().entrySet()) {
            if (entry.getValue().printedName().equals(printedName)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("no such Event card in the catalog: " + printedName);
    }

    /** A Kerrigan/Zerg player already at building-level {@code FIRST = 1}, with {@code available} workers to spend. */
    private static Player player(int available) {
        return new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, new WorkerPool(available, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** Same shape as {@link #player}, but seeded with {@code technologyDeck} — the technology purchase's own tests need real deck content. */
    private static Player playerWithTechnologyDeck(int available, PSet<CardId> technologyDeck) {
        return new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, new WorkerPool(available, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), technologyDeck, HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static Player raynor() {
        return new Player(
                RAYNOR, GameStateFixtures.factionOf(RAYNOR), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static GameStateBuilder baseState(EventCardId revealedCard, Player kerrigan) {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(kerrigan).player(raynor())
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(revealedCard, new EventCardLocation.Revealed(KERRIGAN));
    }

    // -- Base Construction (GrantsBuildingOrModule, one-resource discount) --

    @Test
    void baseConstructionPurchasesABuildingAtTheOneResourceDiscount() {
        EventCardId card = eventCardNamed("Base Construction");
        GameState state = baseState(card, player(1)).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.PurchaseBuildingOrModuleChoice(
                        new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.ZERG_SPAWNING_POOL_2), new Payment(Map.of()))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                        new Event.BuildingGrantedByEventCard(
                                KERRIGAN, card, CatalogFixtures.ZERG_SPAWNING_POOL_2, BuildingType.FIRST, 2, Map.of(), Map.of())),
                decided.events());
    }

    @Test
    void baseConstructionPurchasesAModuleAtFullPriceWhenTheDiscountIsUnused() {
        EventCardId card = eventCardNamed("Base Construction");
        GameState state = baseState(card, player(2)).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.PurchaseBuildingOrModuleChoice(
                        new Command.PurchaseBuildingOrModule.Upgrade.Module(ZERG_RESEARCH_MODULE), new Payment(Map.of(KERRIGAN_MINERAL, 2)))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.ModuleGrantedByEventCard granted =
                assertInstanceOf(Event.ModuleGrantedByEventCard.class, decided.events().get(1));
        assertEquals(ZERG_RESEARCH_MODULE, granted.module());
        assertEquals(2, granted.payments().get(KERRIGAN_MINERAL).additionalWorkers());
    }

    @Test
    void baseConstructionRejectsABuildingOfTheWrongRace() {
        EventCardId card = eventCardNamed("Base Construction");
        GameState state = baseState(card, player(1)).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.PurchaseBuildingOrModuleChoice(
                        new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.TERRAN_BARRACKS_1), new Payment(Map.of()))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongRaceUpgrade(Race.TERRAN, Race.ZERG, RuleId.BLG_BG_010), refused.rejection());
    }

    @Test
    void baseConstructionWithoutAResolutionIsRefused() {
        EventCardId card = eventCardNamed("Base Construction");
        GameState state = baseState(card, player(1)).build();

        DecideOutcome outcome =
                EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(KERRIGAN, card));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    // -- Brilliant Engineering (GrantsBuildingOrModule, free) --

    @Test
    void brilliantEngineeringGrantsABuildingForFree() {
        EventCardId card = eventCardNamed("Brilliant Engineering");
        GameState state = baseState(card, player(0)).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.PurchaseBuildingOrModuleChoice(
                        new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.ZERG_SPAWNING_POOL_2), new Payment(Map.of()))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                        new Event.BuildingGrantedByEventCard(
                                KERRIGAN, card, CatalogFixtures.ZERG_SPAWNING_POOL_2, BuildingType.FIRST, 2, Map.of(), Map.of())),
                decided.events());
    }

    @Test
    void brilliantEngineeringRejectsAnAttemptToPayForTheFreeGrant() {
        EventCardId card = eventCardNamed("Brilliant Engineering");
        GameState state = baseState(card, player(1)).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.PurchaseBuildingOrModuleChoice(
                        new Command.PurchaseBuildingOrModule.Upgrade.Building(CatalogFixtures.ZERG_SPAWNING_POOL_2), new Payment(Map.of(KERRIGAN_MINERAL, 1)))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(RuleId.RES_BG_020, ((Rejection.IncorrectResourcePayment) refused.rejection()).rule());
    }

    // -- Technological Advance (GrantsTechnology, one-resource discount) --

    @Test
    void technologicalAdvancePurchasesATechnologyAtTheOneResourceDiscount() {
        EventCardId card = eventCardNamed("Technological Advance");
        PSet<CardId> technologyDeck = HashTreePSet.from(CHITINOUS_PLATING_CARDS);
        GameState state = baseState(card, playerWithTechnologyDeck(1, technologyDeck)).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.PurchaseTechnologyChoice(
                        "Chitinous Plating", new Payment(Map.of(KERRIGAN_MINERAL, 1)), false)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(2, decided.events().size());
        Event.TechnologyGrantedByEventCard granted =
                assertInstanceOf(Event.TechnologyGrantedByEventCard.class, decided.events().get(1));
        assertEquals("Chitinous Plating", granted.techName());
        assertEquals(HashTreePSet.from(CHITINOUS_PLATING_CARDS), granted.cardsGained());
        assertEquals(TechnologyDestination.COMBAT_DECK, granted.destination());
        assertTrue(granted.technologyDeck().isEmpty(), "both copies left the Technology deck");
        assertTrue(
                granted.combatCardDrawPile().containsAll(CHITINOUS_PLATING_CARDS),
                "both copies joined the reshuffled Combat draw pile");
    }

    @Test
    void technologicalAdvanceMayAddOnePurchasedCardDirectlyToHand() {
        EventCardId card = eventCardNamed("Technological Advance");
        PSet<CardId> technologyDeck = HashTreePSet.from(CHITINOUS_PLATING_CARDS);
        GameState state = baseState(card, playerWithTechnologyDeck(2, technologyDeck)).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.PurchaseTechnologyChoice(
                        "Chitinous Plating", new Payment(Map.of(KERRIGAN_MINERAL, 1, KERRIGAN_GAS, 1)), true)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(3, decided.events().size());
        Event.TechnologyGrantedByEventCard granted =
                assertInstanceOf(Event.TechnologyGrantedByEventCard.class, decided.events().get(1));
        Event.TechnologyCardMovedToHandByEventCard moved =
                assertInstanceOf(Event.TechnologyCardMovedToHandByEventCard.class, decided.events().get(2));

        CardId lowestIndexCopy = CHITINOUS_PLATING_CARDS.stream()
                .min((a, b) -> Integer.compare(a.index(), b.index())).orElseThrow();
        assertEquals(lowestIndexCopy, moved.movedCard());
        assertEquals(HashTreePSet.singleton(lowestIndexCopy), moved.hand());
        assertTrue(!moved.combatCardDrawPile().contains(lowestIndexCopy), "the moved card left the Combat draw pile");
        assertTrue(
                moved.combatCardDrawPile().containsAll(granted.combatCardDrawPile().minus(lowestIndexCopy)),
                "every other gained card stays in the Combat draw pile");
    }

    @Test
    void technologicalAdvanceRejectsAddingToHandForAPlayAreaTechnology() {
        EventCardId card = eventCardNamed("Technological Advance");
        PSet<CardId> technologyDeck = HashTreePSet.singleton(CONSUME_CARD);
        GameState state = baseState(card, playerWithTechnologyDeck(1, technologyDeck)).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.PurchaseTechnologyChoice(
                        "Consume", new Payment(Map.of()), true)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void technologicalAdvanceRejectsATechnologyNotInTheDeck() {
        EventCardId card = eventCardNamed("Technological Advance");
        GameState state = baseState(card, playerWithTechnologyDeck(1, HashTreePSet.empty())).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.PurchaseTechnologyChoice(
                        "Chitinous Plating", new Payment(Map.of()), false)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TechnologyNotInDeck("Chitinous Plating", RuleId.RCH_BG_050), refused.rejection());
    }

    @Test
    void technologicalAdvanceWithoutAResolutionIsRefused() {
        EventCardId card = eventCardNamed("Technological Advance");
        GameState state = baseState(card, playerWithTechnologyDeck(1, HashTreePSet.from(CHITINOUS_PLATING_CARDS))).build();

        DecideOutcome outcome =
                EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(KERRIGAN, card));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    // -- Technological Breakthrough (GrantsTechnology, free) --

    @Test
    void technologicalBreakthroughGrantsATechnologyForFree() {
        EventCardId card = eventCardNamed("Technological Breakthrough");
        PSet<CardId> technologyDeck = HashTreePSet.from(CHITINOUS_PLATING_CARDS);
        GameState state = baseState(card, playerWithTechnologyDeck(0, technologyDeck)).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.PurchaseTechnologyChoice("Chitinous Plating", new Payment(Map.of()), false)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.TechnologyGrantedByEventCard granted =
                assertInstanceOf(Event.TechnologyGrantedByEventCard.class, decided.events().get(1));
        assertTrue(granted.payments().isEmpty(), "a free grant needs no worker payment");
        assertEquals(HashTreePSet.from(CHITINOUS_PLATING_CARDS), granted.cardsGained());
    }

    // -- Apply-fold: Applier installs exactly what the event carries, independent of decide --

    @Test
    void applyingBuildingGrantedByEventCardInstallsTheLevelAndFoldsPayment() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(1)).player(raynor())
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();
        EventCardId card = eventCardNamed("Base Construction");

        GameState next = Applier.apply(state, new Event.BuildingGrantedByEventCard(
                KERRIGAN, card, CatalogFixtures.ZERG_SPAWNING_POOL_2, BuildingType.FIRST, 2, Map.of(), Map.of()));

        assertEquals(2, next.players().get(KERRIGAN).buildingLevels().get(BuildingType.FIRST));
    }

    @Test
    void applyingModuleGrantedByEventCardIncrementsModuleCount() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(0)).player(raynor())
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();
        EventCardId card = eventCardNamed("Brilliant Engineering");

        GameState next = Applier.apply(
                state, new Event.ModuleGrantedByEventCard(KERRIGAN, card, ZERG_RESEARCH_MODULE, Map.of(), Map.of()));

        assertEquals(1, next.players().get(KERRIGAN).moduleCounts().get(ModuleType.RESEARCH_AND_DEVELOPMENT));
    }

    @Test
    void applyingTechnologyGrantedByEventCardRoutesToTheCombatDeck() {
        PSet<CardId> technologyDeck = HashTreePSet.from(CHITINOUS_PLATING_CARDS);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(playerWithTechnologyDeck(0, technologyDeck)).player(raynor())
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();
        EventCardId card = eventCardNamed("Technological Breakthrough");
        PSet<CardId> gained = HashTreePSet.from(CHITINOUS_PLATING_CARDS);

        GameState next = Applier.apply(state, new Event.TechnologyGrantedByEventCard(
                KERRIGAN, card, "Chitinous Plating", gained, TechnologyDestination.COMBAT_DECK,
                HashTreePSet.empty(), TreePVector.from(CHITINOUS_PLATING_CARDS), HashTreePSet.empty(),
                HashTreePSet.empty(), Map.of(), Map.of(), state.rng()));

        Player kerrigan = next.players().get(KERRIGAN);
        assertTrue(kerrigan.technologyDeck().isEmpty());
        assertTrue(kerrigan.combatCardDrawPile().containsAll(CHITINOUS_PLATING_CARDS));
    }

    @Test
    void applyingTechnologyCardMovedToHandByEventCardMovesTheCardFromDrawPileToHand() {
        CardId chosen = CHITINOUS_PLATING_CARDS.get(0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(0)).player(raynor())
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();
        EventCardId card = eventCardNamed("Technological Advance");

        GameState next = Applier.apply(state, new Event.TechnologyCardMovedToHandByEventCard(
                KERRIGAN, card, chosen, TreePVector.empty(), HashTreePSet.singleton(chosen)));

        Player kerrigan = next.players().get(KERRIGAN);
        assertEquals(HashTreePSet.singleton(chosen), kerrigan.hand());
        assertTrue(kerrigan.combatCardDrawPile().isEmpty());
    }
}
