package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.ComponentAvailability;
import engine.catalog.EventCardDef;
import engine.catalog.Stage;
import engine.event.Event;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.PlayerId;
import engine.state.SetupStep;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.pcollections.PVector;

/**
 * BW11's shared Event-card seam: {@code RuleId.SET_BW_009} shuffles the seven Brood War Event
 * cards into their Stage groups under a Brood War ruleset only, and {@code RuleId.SET_BW_065}'s
 * removal table supersedes {@code SET-BG-060}'s there.
 */
class SetupDeciderBroodWarEventDeckTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final Set<String> BROOD_WAR_NAMES = Set.of(
            "Desperate Measures", "Encrypted Data Chip", "Subtle Planning",
            "Fortified Position", "Heroic Strategy", "Xel'Naga Artifact",
            "Inspiring Leadership");

    /** {@code RuleId.SET_BW_009}: the catalog holds the seven Brood War designs, marked Brood War-only. */
    @Test
    void catalogHoldsTheSevenBroodWarDesignsAsBroodWarOnly() {
        Map<String, EventCardDef> broodWar = CATALOG.eventCards().values().stream()
                .filter(def -> def.availability() == ComponentAvailability.BROOD_WAR_ONLY)
                .collect(Collectors.toMap(EventCardDef::printedName, def -> def));

        assertEquals(BROOD_WAR_NAMES, broodWar.keySet());
        assertEquals(Stage.I, broodWar.get("Desperate Measures").stage());
        assertEquals(Stage.I, broodWar.get("Encrypted Data Chip").stage());
        assertEquals(Stage.I, broodWar.get("Subtle Planning").stage());
        assertEquals(Stage.II, broodWar.get("Fortified Position").stage());
        assertEquals(Stage.II, broodWar.get("Heroic Strategy").stage());
        assertEquals(Stage.II, broodWar.get("Xel'Naga Artifact").stage());
        assertEquals(Stage.III, broodWar.get("Inspiring Leadership").stage());
        // REGR-BG-150: exactly the three "Place in your play area" designs stay in play.
        assertTrue(broodWar.get("Desperate Measures").keepInPlayArea());
        assertTrue(broodWar.get("Subtle Planning").keepInPlayArea());
        assertTrue(broodWar.get("Heroic Strategy").keepInPlayArea());
        assertFalse(broodWar.get("Fortified Position").keepInPlayArea());
        // REGR-BG-145: Heroic Strategy is the only Brood War Strategy design.
        assertEquals(Set.of("Heroic Strategy"), broodWar.values().stream()
                .filter(EventCardDef::strategy).map(EventCardDef::printedName).collect(Collectors.toSet()));
    }

    /** The 70 base-game cards keep ids 1..70; the Brood War designs are minted after them. */
    @Test
    void baseGameCardsKeepTheirIdsAndBroodWarCardsFollowThem() {
        for (Map.Entry<EventCardId, EventCardDef> entry : CATALOG.eventCards().entrySet()) {
            boolean broodWar = entry.getValue().availability() == ComponentAvailability.BROOD_WAR_ONLY;
            assertEquals(broodWar, entry.getKey().index() > 70, entry.getValue().printedName());
            if (!broodWar) {
                assertEquals(ComponentAvailability.BOTH, entry.getValue().availability());
            }
        }
        assertEquals(77, CATALOG.eventCards().size());
    }

    /** {@code RuleId.SET_BW_065}: six players remove 3 from each of Stage I/II; every Brood War Stage III card stays. */
    @Test
    void sixPlayerBroodWarDeckRemovesThreeFromEachOfStagesOneAndTwo() {
        Event.EventDeckAssembled assembled = assemble(6, true);

        // Stage I 25+3, Stage II 25+3, Stage III 20+1.
        assertStageStackingOrder(assembled.deckOrder(), 25, 25, 21);
        assertTrue(namesIn(assembled.deckOrder()).contains("Inspiring Leadership"),
                "SET-BW-065 never removes Stage III cards");
    }

    /** {@code RuleId.SET_BW_065}: the remaining rows of the printed table. */
    @Test
    void broodWarRemovalCountsFollowTheBroodWarTable() {
        assertStageStackingOrder(assemble(2, true).deckOrder(), 9, 9, 21);
        assertStageStackingOrder(assemble(3, true).deckOrder(), 13, 13, 21);
        assertStageStackingOrder(assemble(4, true).deckOrder(), 17, 17, 21);
        assertStageStackingOrder(assemble(5, true).deckOrder(), 21, 21, 21);
    }

    /** {@code RuleId.SET_BW_009}: a base-game deck never holds a Brood War design, and keeps SET-BG-060's counts. */
    @Test
    void baseGameDeckNeverHoldsABroodWarDesign() {
        Event.EventDeckAssembled sixPlayers = assemble(6, false);
        assertStageStackingOrder(sixPlayers.deckOrder(), 25, 25, 20);
        assertTrue(namesIn(sixPlayers.deckOrder()).stream().noneMatch(BROOD_WAR_NAMES::contains));

        assertStageStackingOrder(assemble(2, false).deckOrder(), 5, 5, 20);
    }

    private static Event.EventDeckAssembled assemble(int playerCount, boolean broodWar) {
        List<PlayerId> ids = new ArrayList<>();
        for (int i = 1; i <= playerCount; i++) {
            ids.add(new PlayerId("player" + i));
        }
        GameState state = new GameStateBuilder()
                .broodWar(broodWar)
                .firstPlayer(ids.get(0))
                .turnOrder(ids.toArray(PlayerId[]::new))
                .stack(new Frame.SetupFrame(SetupStep.ASSEMBLE_EVENT_DECK))
                .seed(7L)
                .build();
        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);
        return assertInstanceOf(Event.EventDeckAssembled.class, events.get(0));
    }

    private static Set<String> namesIn(PVector<EventCardId> deck) {
        return deck.stream().map(id -> CATALOG.eventCards().get(id).printedName()).collect(Collectors.toSet());
    }

    private static void assertStageStackingOrder(PVector<EventCardId> deck, int stageOne, int stageTwo, int stageThree) {
        assertEquals(stageOne + stageTwo + stageThree, deck.size());
        for (int i = 0; i < deck.size(); i++) {
            Stage expected = i < stageOne ? Stage.I : i < stageOne + stageTwo ? Stage.II : Stage.III;
            assertEquals(expected, CATALOG.eventCards().get(deck.get(i)).stage(), "position " + i);
        }
    }
}
