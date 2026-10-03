package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.ResourceType;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.TechnologyDestination;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * BW11: Encrypted Data Chip and Xel'Naga Artifact — {@code EventCardEffect
 * .GrantsResourceTokensThenOffersFreeRaceTechnology}. Both grant resource tokens ({@code
 * RuleId.RES_BW_105}), then optionally the holder's own race's named technology for free through the
 * ordinary {@code RuleId.RCH_BG_050} "still in your Technology deck" legality; resolved during Step 8
 * ({@code RuleId.REGR_BG_140}).
 */
class EventCardDeciderResourceTechnologyGrantTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;

    private static EventCardId eventCardNamed(String printedName) {
        return CATALOG.eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().printedName().equals(printedName))
                .map(java.util.Map.Entry::getKey)
                .findFirst().orElseThrow();
    }

    private static PSet<CardId> techCardsNamed(Faction faction, String techName) {
        return HashTreePSet.from(CATALOG.factionCardPool().get(faction).stream()
                .filter(id -> CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals(techName))
                .toList());
    }

    private static Player player(PlayerId id, PSet<CardId> technologyDeck) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), technologyDeck, HashTreePSet.empty(), false,
                HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** {@code holder} owes the Step 8 turn, holding {@code card} revealed. */
    private static GameState state(PlayerId holder, EventCardId card, PSet<CardId> technologyDeck) {
        PlayerId other = holder.equals(KERRIGAN) ? RAYNOR : KERRIGAN;
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(holder)
                .turnOrder(holder, other)
                .player(player(holder, technologyDeck))
                .player(player(other, HashTreePSet.empty()))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(card, new EventCardLocation.Revealed(holder))
                .build();
    }

    private static DecideOutcome play(GameState state, PlayerId player, EventCardId card,
            Optional<ResourceType> tokenType, boolean takeTechnology) {
        return EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(player, card,
                new EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice(tokenType, takeTechnology)));
    }

    // -- Encrypted Data Chip --

    @Test
    void encryptedDataChipGrantsTheChosenTokenAndTheHoldersOwnRaceTechnologyForFree() {
        EventCardId card = eventCardNamed("Encrypted Data Chip");
        PSet<CardId> parasite = techCardsNamed(Faction.KERRIGAN, "Parasite");
        GameState state = state(KERRIGAN, card, parasite);

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                play(state, KERRIGAN, card, Optional.of(ResourceType.GAS), true));

        assertEquals(new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                decided.events().get(0));
        assertEquals(new Event.ResourceTokensGranted(KERRIGAN, HashTreePMap.singleton(ResourceType.GAS, 1)),
                decided.events().get(1));
        Event.TechnologyGrantedByEventCard granted =
                assertInstanceOf(Event.TechnologyGrantedByEventCard.class, decided.events().get(2));
        assertEquals("Parasite", granted.techName());
        assertEquals(parasite, granted.cardsGained());
        assertEquals(TechnologyDestination.PLAY_AREA, granted.destination());
        assertTrue(granted.payments().isEmpty() && granted.tokensSpent().isEmpty(), "the purchase is free");

        Player after = Applier.applyAll(state, decided.events()).players().get(KERRIGAN);
        assertEquals(1, after.resourceTokens().get(ResourceType.GAS));
        assertEquals(parasite, after.playAreaTechnologies());
        assertTrue(after.technologyDeck().isEmpty());
    }

    @Test
    void encryptedDataChipMayDeclineTheTechnology() {
        EventCardId card = eventCardNamed("Encrypted Data Chip");
        GameState state = state(KERRIGAN, card, techCardsNamed(Faction.KERRIGAN, "Parasite"));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                play(state, KERRIGAN, card, Optional.of(ResourceType.MINERAL), false));

        assertEquals(List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                        new Event.ResourceTokensGranted(KERRIGAN, HashTreePMap.singleton(ResourceType.MINERAL, 1))),
                decided.events());
    }

    @Test
    void encryptedDataChipRequiresATokenTypeChoice() {
        EventCardId card = eventCardNamed("Encrypted Data Chip");
        GameState state = state(KERRIGAN, card, HashTreePSet.empty());

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class,
                play(state, KERRIGAN, card, Optional.empty(), false));

        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void encryptedDataChipWithoutAResolutionIsRefused() {
        EventCardId card = eventCardNamed("Encrypted Data Chip");
        GameState state = state(KERRIGAN, card, HashTreePSet.empty());

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class,
                EventCardDecider.decidePlayEventCard(state, CATALOG, new Command.PlayEventCard(KERRIGAN, card)));

        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    /** Per-race reading: a Terran holder may only take Restoration, never his own "Cloaking Field". */
    @Test
    void encryptedDataChipOffersATerranHolderRestorationOnly() {
        EventCardId card = eventCardNamed("Encrypted Data Chip");
        PSet<CardId> terranCloaking = techCardsNamed(Faction.RAYNOR, "Cloaking Field");
        assertTrue(!terranCloaking.isEmpty(), "fixture: Terran owns a technology named Cloaking Field");
        GameState state = state(RAYNOR, card, terranCloaking);

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class,
                play(state, RAYNOR, card, Optional.of(ResourceType.GAS), true));

        assertEquals(new Rejection.TechnologyNotInDeck("Restoration", RuleId.RCH_BG_050), refused.rejection());
    }

    @Test
    void encryptedDataChipGrantsATerranHolderRestoration() {
        EventCardId card = eventCardNamed("Encrypted Data Chip");
        PSet<CardId> restoration = techCardsNamed(Faction.RAYNOR, "Restoration");
        GameState state = state(RAYNOR, card, restoration);

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                play(state, RAYNOR, card, Optional.of(ResourceType.MINERAL), true));

        Event.TechnologyGrantedByEventCard granted =
                assertInstanceOf(Event.TechnologyGrantedByEventCard.class, decided.events().get(2));
        assertEquals("Restoration", granted.techName());
        assertEquals(restoration, granted.cardsGained());
    }

    // -- Xel'Naga Artifact --

    @Test
    void xelNagaArtifactGrantsTwoMineralsAndOneGasThenConsume() {
        EventCardId card = eventCardNamed("Xel'Naga Artifact");
        PSet<CardId> consume = techCardsNamed(Faction.KERRIGAN, "Consume");
        GameState state = state(KERRIGAN, card, consume);

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                play(state, KERRIGAN, card, Optional.empty(), true));

        assertEquals(new Event.ResourceTokensGranted(KERRIGAN,
                        HashTreePMap.<ResourceType, Integer>empty().plus(ResourceType.MINERAL, 2).plus(ResourceType.GAS, 1)),
                decided.events().get(1));
        Event.TechnologyGrantedByEventCard granted =
                assertInstanceOf(Event.TechnologyGrantedByEventCard.class, decided.events().get(2));
        assertEquals("Consume", granted.techName());

        Player after = Applier.applyAll(state, decided.events()).players().get(KERRIGAN);
        assertEquals(2, after.resourceTokens().get(ResourceType.MINERAL));
        assertEquals(1, after.resourceTokens().get(ResourceType.GAS));
        assertEquals(consume, after.playAreaTechnologies());
    }

    @Test
    void xelNagaArtifactRefusesAChosenTokenType() {
        EventCardId card = eventCardNamed("Xel'Naga Artifact");
        GameState state = state(KERRIGAN, card, HashTreePSet.empty());

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class,
                play(state, KERRIGAN, card, Optional.of(ResourceType.GAS), false));

        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void xelNagaArtifactRefusesATechnologyAlreadyBought() {
        EventCardId card = eventCardNamed("Xel'Naga Artifact");
        GameState state = state(KERRIGAN, card, HashTreePSet.empty());

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class,
                play(state, KERRIGAN, card, Optional.empty(), true));

        assertEquals(new Rejection.TechnologyNotInDeck("Consume", RuleId.RCH_BG_050), refused.rejection());
    }

    /** "Defensive Matrix" on the card names the Terran technology catalogued as "Defense Matrix". */
    @Test
    void xelNagaArtifactGrantsATerranHolderDefenseMatrix() {
        EventCardId card = eventCardNamed("Xel'Naga Artifact");
        PSet<CardId> defenseMatrix = techCardsNamed(Faction.RAYNOR, "Defense Matrix");
        assertTrue(!defenseMatrix.isEmpty(), "fixture: Terran owns Defense Matrix");
        GameState state = state(RAYNOR, card, defenseMatrix);

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                play(state, RAYNOR, card, Optional.empty(), true));

        assertEquals("Defense Matrix",
                assertInstanceOf(Event.TechnologyGrantedByEventCard.class, decided.events().get(2)).techName());
    }

    // -- legalCommands --

    /** Every offered resolution is accepted, and the technology is offered only while it is still in the deck. */
    @Test
    void legalCommandsOfferEachTokenTypeWithAndWithoutTheTechnology() {
        Engine engine = new EngineImpl(CATALOG);
        EventCardId card = eventCardNamed("Encrypted Data Chip");
        GameState withParasite = state(KERRIGAN, card, techCardsNamed(Faction.KERRIGAN, "Parasite"));

        Set<EventCardResolution> offered = offeredResolutions(engine, withParasite, card);
        assertEquals(Set.of(
                new EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice(Optional.of(ResourceType.MINERAL), false),
                new EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice(Optional.of(ResourceType.MINERAL), true),
                new EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice(Optional.of(ResourceType.GAS), false),
                new EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice(Optional.of(ResourceType.GAS), true)),
                offered);
        for (EventCardResolution resolution : offered) {
            assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(withParasite, CATALOG,
                    new Command.PlayEventCard(KERRIGAN, card, resolution)));
        }

        GameState withoutParasite = state(KERRIGAN, card, HashTreePSet.empty());
        assertEquals(Set.of(
                new EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice(Optional.of(ResourceType.MINERAL), false),
                new EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice(Optional.of(ResourceType.GAS), false)),
                offeredResolutions(engine, withoutParasite, card));
    }

    private static Set<EventCardResolution> offeredResolutions(Engine engine, GameState state, EventCardId card) {
        return engine.legalCommands(state, KERRIGAN).stream()
                .filter(command -> command instanceof Command.PlayEventCard play && play.cards().contains(card))
                .map(command -> ((Command.PlayEventCard) command).resolutions().get(card))
                .collect(Collectors.toSet());
    }
}
