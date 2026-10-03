package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.event.Event;
import engine.query.LeadershipChoiceQuery;
import engine.reduce.applier.Applier;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;

/**
 * {@code RuleId.REGR_BW_015}/{@code RuleId.LEAD_BW_030} (BW3.5): the eleven-step Brood War
 * Regrouping traversal's own new Step 5 — opened only under Brood War, only once per stage, never
 * visible to the base game at all (byte-identical replays).
 */
class RegroupingDeciderLeadershipTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");

    /** Any real catalog Stage I Event card — {@code LeadershipChoiceQuery.currentStage} reads the deck's own top card. */
    private static final engine.state.EventCardId STAGE_I_EVENT_CARD = CATALOG.eventCards().entrySet().stream()
            .filter(entry -> entry.getValue().stage() == Stage.I)
            .map(java.util.Map.Entry::getKey)
            .findFirst()
            .orElseThrow();

    private static GameState freshRegroupingState(boolean broodWar) {
        return new GameStateBuilder()
                .broodWar(broodWar)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS))
                .eventDeck(STAGE_I_EVENT_CARD)
                .build();
    }

    @Test
    void broodWarStepFiveOpensARosterAndPausesBeforeConquestPoints() {
        GameState state = freshRegroupingState(true);

        List<Event> events = RegroupingDecider.resolveSteps1Through7(state, CATALOG);

        assertEquals(
                new Event.RegroupingStepAdvanced(RegroupingStep.CHOOSE_LEADERSHIP_CARDS),
                events.get(events.size() - 2));
        Event.LeadershipChoiceOpened opened =
                assertInstanceOf(Event.LeadershipChoiceOpened.class, events.get(events.size() - 1));
        assertEquals(Stage.I, opened.stage());
        assertEquals(new HashSet<>(List.of(KERRIGAN, RAYNOR)), opened.awaiting());

        GameState next = Applier.applyAll(state, events);
        Frame.RegroupingFrame frame = assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(0));
        assertEquals(RegroupingStep.CHOOSE_LEADERSHIP_CARDS, frame.step());
        assertTrue(frame.pendingLeadershipChoice().isPresent());
    }

    @Test
    void baseGameNeverOpensARosterAndSkipsStraightToConquestPoints() {
        GameState state = freshRegroupingState(false);

        List<Event> events = RegroupingDecider.resolveSteps1Through7(state, CATALOG);

        assertFalse(events.stream().anyMatch(e -> e instanceof Event.LeadershipChoiceOpened));
        assertFalse(events.stream().anyMatch(
                e -> e.equals(new Event.RegroupingStepAdvanced(RegroupingStep.CHOOSE_LEADERSHIP_CARDS))));
        assertTrue(events.stream().anyMatch(
                e -> e.equals(new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS))));
    }

    /** {@code RuleId.LEAD_BW_030}: already-chosen-for-this-stage (e.g. Setup's own Stage I resolution) skips Step 5 entirely. */
    @Test
    void alreadyChosenForTheCurrentStageSkipsStepFiveEntirely() {
        LeadershipCardId kerriganSv = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 2);
        LeadershipCardId raynorSv = new LeadershipCardId(Faction.RAYNOR, Stage.I, 2);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), kerriganSv))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), raynorSv))
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS))
                .eventDeck(STAGE_I_EVENT_CARD)
                .build();

        List<Event> events = RegroupingDecider.resolveSteps1Through7(state, CATALOG);

        assertFalse(events.stream().anyMatch(e -> e instanceof Event.LeadershipChoiceOpened));
        assertTrue(events.stream().anyMatch(
                e -> e.equals(new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS))));
    }

    /**
     * {@code RuleId.REGR_BW_015}: once a genuinely-opened Step 5 roster closes via real {@code
     * Command.ChooseLeadershipCard}s, {@code resolveStepConclusions} — the same seam that resumes
     * Steps 9/10 after a command interrupts them — resumes Steps 6–8 on its own.
     */
    @Test
    void resolveStepConclusionsResumesOnceTheRosterCloses() {
        LeadershipCardId kerriganSv = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 2);
        LeadershipCardId raynorSv = new LeadershipCardId(Faction.RAYNOR, Stage.I, 2);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), kerriganSv))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), raynorSv))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty()))
                .eventDeck(STAGE_I_EVENT_CARD)
                .build();

        List<Event> events = RegroupingDecider.resolveStepConclusions(state, CATALOG);

        assertTrue(events.stream().anyMatch(
                e -> e.equals(new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS))));
    }

    /**
     * {@code RuleId.LEAD_BW_030} (rulesEngine#27 deadlock 1): the step is SKIPPED for a stage no
     * seat could answer, instead of opening a roster that nothing can drain.
     *
     * <p>When this was found, no Stage III card was authored yet, so {@code
     * LeadershipCardOfferingQuery.isOffered} rejected all of them and {@code legalCommands} offered
     * no {@code ChooseLeadershipCard} to anybody. Opening the roster anyway parked the game with
     * zero legal commands for EVERY seat — 26 of 40 bot-driven Brood War games ended there, and a
     * live game was reported stuck in exactly this position (ui-browser#68). BW11 authors Stage III
     * card by card, so the position is rebuilt here against a catalog whose Stage III effects are
     * stripped, keeping the guard tested however many of the real cards are authored.
     */
    @Test
    void aStageNoSeatCanAnswerSkipsStepFiveInsteadOfDeadlocking() {
        GameState state = stageIIIRegroupingState();
        Catalog unauthored = catalogWithStageIIIUnauthored();

        assertFalse(LeadershipChoiceQuery.needsChoiceThisRegroupingPhase(state, unauthored));
        assertTrue(LeadershipChoiceQuery.awaitingChoiceFor(state, unauthored, Stage.III).isEmpty());

        List<Event> events = RegroupingDecider.resolveSteps1Through7(state, unauthored);

        assertFalse(events.stream().anyMatch(
                e -> e.equals(new Event.RegroupingStepAdvanced(RegroupingStep.CHOOSE_LEADERSHIP_CARDS))));
        assertFalse(events.stream().anyMatch(e -> e instanceof Event.LeadershipChoiceOpened));
        assertTrue(events.stream().anyMatch(
                e -> e.equals(new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS))));
    }

    /**
     * {@code RuleId.LEAD_BW_030}: the roster carries only the seats that can genuinely answer it.
     * With every faction able to answer Stage I, that is still both seats — the filter narrows the
     * roster, it does not empty a real one.
     */
    @Test
    void aStageEverySeatCanAnswerStillEnrollsEverySeat() {
        GameState state = freshRegroupingState(true);

        assertEquals(
                HashTreePSet.from(List.of(KERRIGAN, RAYNOR)),
                LeadershipChoiceQuery.awaitingChoiceFor(state, CATALOG, Stage.I));
        assertTrue(LeadershipChoiceQuery.needsChoiceThisRegroupingPhase(state, CATALOG));
    }

    /**
     * A seat that already holds a card for the stage is off the roster — otherwise a roster opened
     * for a subset would re-open next round and ask the seats that already answered to choose a
     * second card of the same stage.
     */
    @Test
    void aSeatThatAlreadyChoseForTheStageIsNotAwaitedAgain() {
        LeadershipCardId kerriganSv = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 2);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), kerriganSv))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS))
                .eventDeck(STAGE_I_EVENT_CARD)
                .build();

        assertEquals(
                HashTreePSet.singleton(RAYNOR),
                LeadershipChoiceQuery.awaitingChoiceFor(state, CATALOG, Stage.I));
    }

    /** The base game never opens the step at all, whatever the deck's top card says. */
    @Test
    void theBaseGameNeverOpensStepFive() {
        assertFalse(LeadershipChoiceQuery.needsChoiceThisRegroupingPhase(freshRegroupingState(false), CATALOG));
    }

    /** {@link #CATALOG} with every Stage III Leadership card's effects emptied — "printed, not yet authored". */
    private static Catalog catalogWithStageIIIUnauthored() {
        java.util.Map<LeadershipCardId, engine.catalog.LeadershipCardDef> cards = new java.util.LinkedHashMap<>();
        CATALOG.leadershipCards().forEach((id, def) -> cards.put(id, id.stage() != Stage.III ? def
                : new engine.catalog.LeadershipCardDef(def.faction(), def.stage(), def.printedName(),
                        def.startingUnits(), def.startingWorkers(), def.startingTransports(), def.cardText(),
                        def.specialVictoryTrait(), def.heroTrait(), def.keepInPlayArea(),
                        org.pcollections.TreePVector.empty())));
        return new Catalog(CATALOG.cards(), CATALOG.units(), CATALOG.planets(), CATALOG.buildings(),
                CATALOG.workers(), CATALOG.transports(), CATALOG.bases(), CATALOG.modules(), CATALOG.resourceCards(),
                CATALOG.permanentResources(), CATALOG.eventCards(), CATALOG.ordersPerRound(),
                CATALOG.factionCardPool(), CATALOG.eventDeckRemovalCounts(), CATALOG.specialVictoryObjectives(),
                CATALOG.factionSheets(), CATALOG.broodWarFactionSheets(), CATALOG.broodWarUnitOverlays(),
                CATALOG.installations(), cards, CATALOG.guardTokenComponentLimit());
    }

    /** Any real catalog Stage III Event card, so {@code currentStage} reads Stage III. */
    private static GameState stageIIIRegroupingState() {
        engine.state.EventCardId stageIIICard = CATALOG.eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().stage() == Stage.III)
                .map(java.util.Map.Entry::getKey)
                .findFirst()
                .orElseThrow();
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS))
                .eventDeck(stageIIICard)
                .build();
    }

    private static Player withChosenCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card), HashTreePMap.empty());
    }
}
