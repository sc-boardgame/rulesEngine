package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.EngineImpl;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.EventCardEffect;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipChoiceQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.SetupStep;
import engine.view.EventRedactor;
import engine.view.RedactedEvent;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * Subtle Planning (BW11 Brood War Event card, {@code RuleId.LEAD_BW_020}/{@code
 * RuleId.REGR_BW_107}): "During the 'Choose Leadership cards' step of the Regrouping Phase, you
 * may discard this card to choose your Leadership card after all other players have revealed
 * theirs" — the consumer of {@code PendingLeadershipChoice.deferred}, the seam BW3 built for it.
 */
class LeadershipDeciderSubtlePlanningTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlayerId OVERMIND = new PlayerId("overmind");
    private static final PlanetId ABADDON = new PlanetId("abaddon");

    private static final LeadershipCardId KERRIGAN_SV = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 2);
    private static final LeadershipCardId RAYNOR_SV = new LeadershipCardId(Faction.RAYNOR, Stage.I, 2);
    private static final LeadershipCardId TEEMING_SPAWN = new LeadershipCardId(Faction.OVERMIND, Stage.III, 1);

    private static final EventCardId SUBTLE_PLANNING = CATALOG.eventCards().entrySet().stream()
            .filter(e -> e.getValue().effects().stream()
                    .anyMatch(EventCardEffect.DefersOwnLeadershipChoiceUntilOthersReveal.class::isInstance))
            .map(Map.Entry::getKey)
            .findFirst()
            .orElseThrow();
    private static final EventCardId DOUBLE_TIME = CATALOG.eventCards().entrySet().stream()
            .filter(e -> e.getValue().printedName().equals("Double Time"))
            .map(Map.Entry::getKey)
            .findFirst()
            .orElseThrow();

    @Test
    void theCatalogCardIsTheBroodWarSubtlePlanningKeptInThePlayArea() {
        var def = CATALOG.eventCards().get(SUBTLE_PLANNING);
        assertEquals("Subtle Planning", def.printedName());
        assertEquals(Stage.I, def.stage());
        assertTrue(def.keepInPlayArea());
    }

    @Test
    void usingItDiscardsTheCardAndDefersTheHolderWhileOthersStillChoose() {
        GameState state = stageOneRoster(KERRIGAN, RAYNOR);

        List<Event> events = decidedEvents(state, new Command.UseSubtlePlanning(KERRIGAN, SUBTLE_PLANNING));

        assertEquals(List.of(new Event.SubtlePlanningUsed(KERRIGAN, SUBTLE_PLANNING)), events);
        GameState next = Applier.applyAll(state, events);
        PendingLeadershipChoice choice = LeadershipChoiceQuery.pendingChoice(next).orElseThrow();
        assertEquals(HashTreePSet.singleton(RAYNOR), choice.awaiting());
        assertEquals(HashTreePSet.singleton(KERRIGAN), choice.deferred());
        assertEquals(new EventCardLocation.Discarded(), next.eventCards().get(SUBTLE_PLANNING).location());
    }

    /** {@code LEAD-BW-040}: the others reveal and resolve first; then a roster opens for the deferred holder alone. */
    @Test
    void theLastOtherCommitRevealsTheOthersAndReopensTheRosterForTheDeferredHolder() {
        GameState deferred = applyDecided(
                stageOneRoster(KERRIGAN, RAYNOR), new Command.UseSubtlePlanning(KERRIGAN, SUBTLE_PLANNING));

        List<Event> events = decidedEvents(deferred, new Command.ChooseLeadershipCard(RAYNOR, RAYNOR_SV));

        assertEquals(List.of(
                new Event.LeadershipCardCommitted(RAYNOR, RAYNOR_SV, Optional.empty()),
                new Event.LeadershipCardsRevealed(Stage.I, HashTreePMap.singleton(RAYNOR, RAYNOR_SV),
                        HashTreePSet.singleton(RAYNOR)),
                new Event.LeadershipChoiceOpened(Stage.I, HashTreePSet.singleton(KERRIGAN))), events);
        GameState next = Applier.applyAll(deferred, events);
        assertEquals(HashTreePSet.singleton(RAYNOR_SV), next.players().get(RAYNOR).chosenLeadershipCards());
        Frame.RegroupingFrame frame = assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(0));
        assertEquals(RegroupingStep.CHOOSE_LEADERSHIP_CARDS, frame.step());
        PendingLeadershipChoice choice = frame.pendingLeadershipChoice().orElseThrow();
        assertEquals(HashTreePSet.singleton(KERRIGAN), choice.awaiting());
        assertTrue(choice.deferred().isEmpty());
        assertTrue(choice.committed().isEmpty());
    }

    @Test
    void theDeferredHoldersOwnCommitThenRevealsAndClosesTheStep() {
        GameState secondWave = applyDecided(
                applyDecided(stageOneRoster(KERRIGAN, RAYNOR), new Command.UseSubtlePlanning(KERRIGAN, SUBTLE_PLANNING)),
                new Command.ChooseLeadershipCard(RAYNOR, RAYNOR_SV));

        List<Event> events = decidedEvents(secondWave, new Command.ChooseLeadershipCard(KERRIGAN, KERRIGAN_SV));

        assertTrue(events.contains(new Event.LeadershipCardsRevealed(
                Stage.I, HashTreePMap.singleton(KERRIGAN, KERRIGAN_SV), HashTreePSet.singleton(KERRIGAN))));
        assertFalse(events.stream().anyMatch(Event.LeadershipChoiceOpened.class::isInstance));
        GameState next = Applier.applyAll(secondWave, events);
        assertEquals(HashTreePSet.singleton(KERRIGAN_SV), next.players().get(KERRIGAN).chosenLeadershipCards());
        assertTrue(LeadershipChoiceQuery.pendingChoice(next).isEmpty());
    }

    /** Using it after every other player has already committed closes the first wave in the same command. */
    @Test
    void usingItAsTheLastOneAwaitingRevealsEveryoneElseAtOnce() {
        GameState othersCommitted = applyDecided(
                stageOneRoster(KERRIGAN, RAYNOR), new Command.ChooseLeadershipCard(RAYNOR, RAYNOR_SV));

        List<Event> events = decidedEvents(othersCommitted, new Command.UseSubtlePlanning(KERRIGAN, SUBTLE_PLANNING));

        assertEquals(List.of(
                new Event.SubtlePlanningUsed(KERRIGAN, SUBTLE_PLANNING),
                new Event.LeadershipCardsRevealed(Stage.I, HashTreePMap.singleton(RAYNOR, RAYNOR_SV),
                        HashTreePSet.singleton(RAYNOR)),
                new Event.LeadershipChoiceOpened(Stage.I, HashTreePSet.singleton(KERRIGAN))), events);
    }

    /** Nobody else in the roster: nothing to reveal, the roster simply re-opens for the holder. */
    @Test
    void aLoneHolderGetsAFreshRosterWithNothingRevealed() {
        GameState state = stageOneRoster(KERRIGAN);

        List<Event> events = decidedEvents(state, new Command.UseSubtlePlanning(KERRIGAN, SUBTLE_PLANNING));

        assertEquals(List.of(
                new Event.SubtlePlanningUsed(KERRIGAN, SUBTLE_PLANNING),
                new Event.LeadershipChoiceOpened(Stage.I, HashTreePSet.singleton(KERRIGAN))), events);
    }

    /**
     * A Teeming Spawn revealed in the first wave opens its Build order above the Regrouping frame;
     * the deferred roster waits beneath it, so the holder chooses only once that Build order ends.
     */
    @Test
    void theDeferredRosterWaitsBeneathATeemingSpawnBuildOrder() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND)
                .turnOrder(OVERMIND, KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(OVERMIND, Faction.OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND, 0), ABADDON, 0)
                .eventCard(SUBTLE_PLANNING, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(roster(Stage.III, OVERMIND, KERRIGAN))
                .build();
        GameState deferred = applyDecided(state, new Command.UseSubtlePlanning(KERRIGAN, SUBTLE_PLANNING));

        List<Event> events = decidedEvents(deferred, new Command.ChooseLeadershipCard(
                OVERMIND, TEEMING_SPAWN, Optional.of(new LeadershipCardResolution.ChoosesPlanet(ABADDON))));

        int reopened = events.indexOf(new Event.LeadershipChoiceOpened(Stage.III, HashTreePSet.singleton(KERRIGAN)));
        assertTrue(reopened >= 0);
        assertInstanceOf(Event.BuildingStarted.class, events.get(events.size() - 1));
        assertTrue(reopened < events.size() - 1);
        GameState next = Applier.applyAll(deferred, events);
        assertInstanceOf(Frame.BuildFrame.class, next.flow().stack().get(0));
        Frame.RegroupingFrame below = assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(1));
        assertEquals(HashTreePSet.singleton(KERRIGAN), below.pendingLeadershipChoice().orElseThrow().awaiting());
        assertTrue(LeadershipChoiceQuery.pendingChoice(next).isEmpty());
    }

    @Test
    void refusedOnceTheHolderHasAlreadyCommitted() {
        GameState committed = applyDecided(
                stageOneRoster(KERRIGAN, RAYNOR), new Command.ChooseLeadershipCard(KERRIGAN, KERRIGAN_SV));

        assertEquals(new Rejection.NotAwaitingLeadershipChoice(KERRIGAN, RuleId.LEAD_BW_020),
                refusal(committed, new Command.UseSubtlePlanning(KERRIGAN, SUBTLE_PLANNING)));
    }

    @Test
    void refusedForACardNotInTheHoldersPlayArea() {
        GameState state = stageOneRoster(KERRIGAN, RAYNOR);

        assertEquals(new Rejection.WrongEventCardEffectCommand(SUBTLE_PLANNING, RuleId.LEAD_BW_020),
                refusal(state, new Command.UseSubtlePlanning(RAYNOR, SUBTLE_PLANNING)));
    }

    @Test
    void refusedForAnotherPlayAreaCard() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .eventCard(DOUBLE_TIME, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(roster(Stage.I, KERRIGAN, RAYNOR))
                .build();

        assertEquals(new Rejection.WrongEventCardEffectCommand(DOUBLE_TIME, RuleId.LEAD_BW_020),
                refusal(state, new Command.UseSubtlePlanning(KERRIGAN, DOUBLE_TIME)));
    }

    /** {@code RuleId.REGR_BW_107}: the card names the Regrouping Phase's step, never Setup's. */
    @Test
    void refusedAtSetupsChooseLeadershipCardsStep() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .eventCard(SUBTLE_PLANNING, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.SetupFrame(
                        SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, Optional.empty(), TreePVector.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.I, HashTreePSet.from(List.of(KERRIGAN, RAYNOR))))))
                .build();

        assertEquals(new Rejection.NoLeadershipChoicePending(RuleId.REGR_BW_107),
                refusal(state, new Command.UseSubtlePlanning(KERRIGAN, SUBTLE_PLANNING)));
    }

    @Test
    void refusedWithNoRosterOpen() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .eventCard(SUBTLE_PLANNING, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        assertEquals(new Rejection.NoLeadershipChoicePending(RuleId.REGR_BW_107),
                refusal(state, new Command.UseSubtlePlanning(KERRIGAN, SUBTLE_PLANNING)));
    }

    /** {@code RuleId.LEAD_BW_020}: {@code legalCommands} offers it only while the holder has yet to commit. */
    @Test
    void legalCommandsOffersItOnlyWhileTheHolderIsStillAwaiting() {
        EngineImpl engine = new EngineImpl(CATALOG);
        Command use = new Command.UseSubtlePlanning(KERRIGAN, SUBTLE_PLANNING);
        GameState state = stageOneRoster(KERRIGAN, RAYNOR);

        assertTrue(engine.legalCommands(state, KERRIGAN).contains(use));
        assertFalse(engine.legalCommands(state, RAYNOR).stream().anyMatch(Command.UseSubtlePlanning.class::isInstance));
        GameState committed = applyDecided(state, new Command.ChooseLeadershipCard(KERRIGAN, KERRIGAN_SV));
        assertFalse(engine.legalCommands(committed, KERRIGAN).contains(use));
    }

    /** Apply-fold: the event alone moves the card and the player, whatever {@code decide} would allow. */
    @Test
    void applyMovesTheCardToTheDiscardPileAndThePlayerToDeferred() {
        GameState state = stageOneRoster(KERRIGAN, RAYNOR);

        GameState next = Applier.apply(state, new Event.SubtlePlanningUsed(KERRIGAN, SUBTLE_PLANNING));

        assertEquals(new EventCard(SUBTLE_PLANNING, new EventCardLocation.Discarded()),
                next.eventCards().get(SUBTLE_PLANNING));
        PendingLeadershipChoice choice = LeadershipChoiceQuery.pendingChoice(next).orElseThrow();
        assertEquals(HashTreePSet.singleton(RAYNOR), choice.awaiting());
        assertEquals(HashTreePSet.singleton(KERRIGAN), choice.deferred());
    }

    @Test
    void theEventIsFullyPublic() {
        Event used = new Event.SubtlePlanningUsed(KERRIGAN, SUBTLE_PLANNING);

        assertEquals(new RedactedEvent.SubtlePlanningUsed(KERRIGAN, SUBTLE_PLANNING),
                EventRedactor.redact(used, RAYNOR));
    }

    // -- fixtures --

    /** A Regrouping Step 5 roster for {@code awaiting}, Kerrigan holding Subtle Planning in her play area. */
    private static GameState stageOneRoster(PlayerId... awaiting) {
        GameStateBuilder builder = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(awaiting)
                .eventCard(SUBTLE_PLANNING, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(roster(Stage.I, awaiting));
        for (PlayerId player : awaiting) {
            builder.player(PlaytestFixtures.minimalPlayer(
                    player, player.equals(KERRIGAN) ? Faction.KERRIGAN : Faction.RAYNOR));
        }
        return builder.build();
    }

    private static Frame.RegroupingFrame roster(Stage stage, PlayerId... awaiting) {
        return new Frame.RegroupingFrame(
                RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                Optional.of(new PendingLeadershipChoice(stage, HashTreePSet.from(List.of(awaiting)))));
    }

    private static List<Event> decidedEvents(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command)).events();
    }

    private static GameState applyDecided(GameState state, Command command) {
        return Applier.applyAll(state, decidedEvents(state, command));
    }

    private static Rejection refusal(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG, command)).rejection();
    }
}
