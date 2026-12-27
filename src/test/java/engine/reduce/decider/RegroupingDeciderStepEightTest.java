package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.EventCardDef;
import engine.catalog.EventCardKind;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.EventCardTurnQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.VictoryResolution;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * M5.5 ({@code RuleId.REGR_BG_140}…{@code RuleId.REGR_BG_170}, {@code RuleId.WIN_BG_070}/{@code
 * RuleId.WIN_BG_120}, {@code RuleId.RND_BG_050}): Regrouping Step 8's private reveal cascade and
 * command-driven "play or decline" turn cycle. Mirrors {@code RegroupingDeciderTest}/{@code
 * RegroupingDeciderStepsFiveThroughSevenTest}'s house style: direct calls to {@code Decider.decide}
 * against hand-built states, threading {@code Applier.applyAll} between successive commands to
 * prove the turn cursor actually advances.
 */
class RegroupingDeciderStepEightTest {

    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final PlayerId TASSADAR = GameStateFixtures.TASSADAR;
    private static final PlayerId ALDARIS = new PlayerId("aldaris");

    private static Player player(PlayerId id) {
        return player(id, 0);
    }

    private static Player player(PlayerId id, int conquestPoints) {
        return new Player(
                id, GameStateFixtures.factionOf(id), conquestPoints, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static Catalog catalogWithEventCards(Map<EventCardId, EventCardDef> defs) {
        Catalog base = CatalogFixtures.m1Stub();
        return new Catalog(
                base.cards(), base.units(), base.planets(), base.buildings(), base.workers(), base.transports(),
                base.bases(), base.modules(), base.resourceCards(), base.permanentResources(), defs,
                base.ordersPerRound(), base.factionCardPool(), base.eventDeckRemovalCounts(),
                base.specialVictoryObjectives(), base.factionSheets(), base.broodWarFactionSheets(),
                base.broodWarUnitOverlays(), base.installations(), base.leadershipCards(),
                base.guardTokenComponentLimit());
    }

    /**
     * {@code RuleId.REGR_BG_140}'s opening reveal: fires once per player (seating order) who holds
     * a {@code DrawnUnread} card, skipped entirely for a player with nothing drawn this round —
     * exercised via the real cascade seam ({@code Decider.decide} on the round's last order).
     */
    @Test
    void revealsOnlyPlayersWithDrawnCardsInSeatingOrderAndSkipsEveryoneElse() {
        // A BUILD order, not Research (M10.2 gave Research real ExecuteOrder content) — Kerrigan
        // holds no base or unit anywhere in this fixture, so it has nothing reachable
        // (RuleId.BLD_BG_070) and still closes in one Command.ExecuteOrder, the still-no-op shape
        // this test needs to reach Step 8's own reveal cascade in a single decide call.
        OrderId kerriganBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        EventCardId kerriganCard = new EventCardId(101);
        EventCardId tassadarCard = new EventCardId(104);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .player(player(KERRIGAN)).player(player(RAYNOR)).player(player(TASSADAR))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(kerriganBuild)))
                .order(kerriganBuild, GameStateFixtures.PRIDEWATER)
                .eventCard(kerriganCard, new EventCardLocation.DrawnUnread(KERRIGAN))
                .eventCard(tassadarCard, new EventCardLocation.DrawnUnread(TASSADAR))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CatalogFixtures.m1Stub(), new Command.ExecuteOrder(KERRIGAN, kerriganBuild));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        List<Event> events = decided.events();
        int index = events.indexOf(new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS));
        List<Event> reveals = events.subList(index + 1, events.size());
        assertEquals(
                List.of(
                        new Event.EventCardsRevealedToOwner(KERRIGAN, HashTreePSet.singleton(kerriganCard)),
                        new Event.EventCardsRevealedToOwner(TASSADAR, HashTreePSet.singleton(tassadarCard))),
                reveals);
    }

    /**
     * The M5.5 exit criterion: a three-player clockwise cycle where one player executes a normal
     * card and keeps it, one is forced through his mandatory "The End Draws Near" card(s) (his
     * other card force-discarded alongside), and one declines entirely (his one card revealed-and-
     * discarded) — the turn cursor ({@code EventCardTurnQuery.currentPlayer}) advances correctly
     * after each command and empties once everyone has gone.
     */
    @Test
    void executesTheFullClockwiseCycleAcrossAThreePlayerRound() {
        EventCardId kerriganNormalKept = new EventCardId(111);
        EventCardId raynorMandatory = new EventCardId(112);
        EventCardId raynorExtra = new EventCardId(113);
        EventCardId tassadarCard = new EventCardId(114);
        Catalog catalog = catalogWithEventCards(Map.of(
                kerriganNormalKept, new EventCardDef("Normal Event", EventCardKind.NORMAL, Stage.I, true, "", TreePVector.empty(), false, TreePVector.empty()),
                raynorMandatory, new EventCardDef("The End Draws Near", EventCardKind.END_DRAWS_NEAR, Stage.III, false, "", TreePVector.empty(), false, TreePVector.empty()),
                raynorExtra, new EventCardDef("Normal Event", EventCardKind.NORMAL, Stage.I, false, "", TreePVector.empty(), false, TreePVector.empty()),
                tassadarCard, new EventCardDef("Normal Event", EventCardKind.NORMAL, Stage.I, false, "", TreePVector.empty(), false, TreePVector.empty())));
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .player(player(KERRIGAN)).player(player(RAYNOR)).player(player(TASSADAR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(kerriganNormalKept, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(raynorMandatory, new EventCardLocation.Revealed(RAYNOR))
                .eventCard(raynorExtra, new EventCardLocation.Revealed(RAYNOR))
                .eventCard(tassadarCard, new EventCardLocation.Revealed(TASSADAR))
                .build();

        DecideOutcome.Decided kerriganDecided = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, catalog, new Command.PlayEventCard(KERRIGAN, kerriganNormalKept)));
        assertEquals(
                List.of(new Event.EventCardExecuted(
                        KERRIGAN, kerriganNormalKept, new EventCardLocation.InPlayArea(KERRIGAN))),
                kerriganDecided.events());
        GameState afterKerrigan = Applier.applyAll(state, kerriganDecided.events());
        assertEquals(Optional.of(RAYNOR), EventCardTurnQuery.currentPlayer(afterKerrigan));

        DecideOutcome.Decided raynorDecided = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(afterKerrigan, catalog, new Command.PlayEventCard(RAYNOR, raynorMandatory)));
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(RAYNOR, raynorMandatory, new EventCardLocation.InCommonPlayArea()),
                        new Event.EventCardsDiscardedUnexecuted(RAYNOR, HashTreePSet.singleton(raynorExtra))),
                raynorDecided.events());
        GameState afterRaynor = Applier.applyAll(afterKerrigan, raynorDecided.events());
        assertEquals(Optional.of(TASSADAR), EventCardTurnQuery.currentPlayer(afterRaynor));

        DecideOutcome.Decided tassadarDecided = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(afterRaynor, catalog, new Command.DeclineEventCards(TASSADAR)));
        // Everyone's hand here is empty (the player() helper), so M5.6's cascade continuation
        // falls straight through Steps 9/10 the instant Tassadar's decline closes out Step 8:
        // turnOrder is [KERRIGAN, RAYNOR, TASSADAR], first player Kerrigan, so Raynor is next.
        assertEquals(
                List.of(
                        new Event.EventCardsDiscardedUnexecuted(TASSADAR, HashTreePSet.singleton(tassadarCard)),
                        new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS),
                        new Event.FirstPlayerPassed(RAYNOR),
                        new Event.PlanningPhaseBegan(2, RAYNOR, TreePVector.from(List.of(
                                RAYNOR, TASSADAR, KERRIGAN, RAYNOR, TASSADAR, KERRIGAN,
                                RAYNOR, TASSADAR, KERRIGAN, RAYNOR, TASSADAR, KERRIGAN)))),
                tassadarDecided.events());
        GameState afterTassadar = Applier.applyAll(afterRaynor, tassadarDecided.events());
        assertEquals(Optional.empty(), EventCardTurnQuery.currentPlayer(afterTassadar));
    }

    /**
     * {@code RuleId.WIN_BG_070}: the first resolved "The End Draws Near" card doesn't end the
     * game; the second (a different player, same round) does, via {@code RuleId.WIN_BG_030}'s
     * ordinary tiebreaker chain since Aldaris isn't in this game.
     */
    @Test
    void secondEndDrawsNearCardEndsTheGameWithoutAldaris() {
        EventCardId kerriganCard = new EventCardId(121);
        EventCardId raynorCard = new EventCardId(122);
        Catalog catalog = catalogWithEventCards(Map.of(
                kerriganCard, new EventCardDef("The End Draws Near", EventCardKind.END_DRAWS_NEAR, Stage.III, false, "", TreePVector.empty(), false, TreePVector.empty()),
                raynorCard, new EventCardDef("The End Draws Near", EventCardKind.END_DRAWS_NEAR, Stage.III, false, "", TreePVector.empty(), false, TreePVector.empty())));
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, 5)).player(player(RAYNOR, 2))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(kerriganCard, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(raynorCard, new EventCardLocation.Revealed(RAYNOR))
                .build();

        DecideOutcome.Decided kerriganDecided = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, catalog, new Command.PlayEventCard(KERRIGAN, kerriganCard)));
        assertEquals(
                List.of(new Event.EventCardExecuted(KERRIGAN, kerriganCard, new EventCardLocation.InCommonPlayArea())),
                kerriganDecided.events());
        GameState afterKerrigan = Applier.applyAll(state, kerriganDecided.events());

        DecideOutcome.Decided raynorDecided = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(afterKerrigan, catalog, new Command.PlayEventCard(RAYNOR, raynorCard)));
        assertEquals(
                List.of(new Event.EventCardExecuted(RAYNOR, raynorCard, new EventCardLocation.InCommonPlayArea())),
                raynorDecided.events().subList(0, raynorDecided.events().size() - 1));
        VictoryResolution.EndGame endGame = assertEndGameVictory(raynorDecided.events(), KERRIGAN);
        assertEquals(2, endGame.endDrawsNearCards());
        assertFalse(endGame.aldarisOverride());
    }

    /**
     * {@code RuleId.WIN_BG_120}: while Aldaris is in play, the second "The End Draws Near" card
     * hands Aldaris the End-game Victory outright — Kerrigan's much larger conquest-point total is
     * irrelevant.
     */
    @Test
    void endGameVictoryGoesToAldarisRegardlessOfConquestPointsWhenAldarisIsInPlay() {
        EventCardId kerriganCard = new EventCardId(123);
        EventCardId raynorCard = new EventCardId(124);
        Catalog catalog = catalogWithEventCards(Map.of(
                kerriganCard, new EventCardDef("The End Draws Near", EventCardKind.END_DRAWS_NEAR, Stage.III, false, "", TreePVector.empty(), false, TreePVector.empty()),
                raynorCard, new EventCardDef("The End Draws Near", EventCardKind.END_DRAWS_NEAR, Stage.III, false, "", TreePVector.empty(), false, TreePVector.empty())));
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR, ALDARIS)
                .player(player(KERRIGAN, 50)).player(player(RAYNOR, 0)).player(player(ALDARIS, 0))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(kerriganCard, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(raynorCard, new EventCardLocation.Revealed(RAYNOR))
                .build();

        GameState afterKerrigan = Applier.applyAll(state, assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, catalog, new Command.PlayEventCard(KERRIGAN, kerriganCard))).events());

        DecideOutcome.Decided raynorDecided = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(afterKerrigan, catalog, new Command.PlayEventCard(RAYNOR, raynorCard)));
        assertEquals(
                List.of(new Event.EventCardExecuted(RAYNOR, raynorCard, new EventCardLocation.InCommonPlayArea())),
                raynorDecided.events().subList(0, raynorDecided.events().size() - 1));
        VictoryResolution.EndGame endGame = assertEndGameVictory(raynorDecided.events(), ALDARIS);
        assertEquals(2, endGame.endDrawsNearCards());
        // RuleId.WIN_BG_120: the override is what handed it to him, so no tiebreak chain ran.
        assertTrue(endGame.aldarisOverride());
        assertEquals(Optional.empty(), endGame.tiebreak());
    }

    /** {@code RuleId.REGR_BG_140}: refused when it's a different player's turn. */
    @Test
    void playEventCardRefusesWhenItIsNotThatPlayersTurn() {
        GameState state = GameStateFixtures.twoPlayerRegroupingStepEight();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(RAYNOR, CatalogFixtures.EVENT_CARD_NORMAL));

        Rejection.NotYourTurn rejection = assertInstanceOf(Rejection.NotYourTurn.class,
                assertInstanceOf(DecideOutcome.Refused.class, outcome).rejection());
        assertEquals(KERRIGAN, rejection.expected());
        assertEquals(RuleId.REGR_BG_140, rejection.rule());
    }

    /**
     * {@code RuleId.REGR_BG_140}: refused once every player's Step 8 turn has concluded — built
     * directly at that juncture (nobody holding a {@code Revealed} card at all) rather than reached
     * by actually playing through Step 8 via {@code Decider.decide}: since M5.6, the instant the
     * last such turn concludes for real, the cascade continuation falls straight through to Steps
     * 9/10 and pops the {@code Frame.RegroupingFrame} entirely, so this exact precondition-refusal
     * state is only reachable as a hand-built fixture, never as a real post-command result.
     */
    @Test
    void noEventCardTurnPendingOnceEveryPlayersTurnHasConcluded() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(), new Command.DeclineEventCards(RAYNOR));

        Rejection.NoEventCardTurnPending rejection = assertInstanceOf(Rejection.NoEventCardTurnPending.class,
                assertInstanceOf(DecideOutcome.Refused.class, outcome).rejection());
        assertEquals(RuleId.REGR_BG_140, rejection.rule());
    }

    /** {@code RuleId.RND_BG_050}: refused outright outside the Regrouping Phase's Step 8. */
    @Test
    void playEventCardRefusedOutsideRegroupingStepEight() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhase();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, CatalogFixtures.EVENT_CARD_NORMAL));

        Rejection.WrongPhase rejection = assertInstanceOf(Rejection.WrongPhase.class,
                assertInstanceOf(DecideOutcome.Refused.class, outcome).rejection());
        assertEquals(RuleId.RND_BG_050, rejection.rule());
    }

    /** {@code RuleId.REGR_BG_140}: refused when the named card isn't one of the acting player's own. */
    @Test
    void playEventCardRefusesACardTheActingPlayerDoesNotHold() {
        GameState state = GameStateFixtures.twoPlayerRegroupingStepEight();

        DecideOutcome outcome = Decider.decide(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR));

        Rejection.EventCardNotHeld rejection = assertInstanceOf(Rejection.EventCardNotHeld.class,
                assertInstanceOf(DecideOutcome.Refused.class, outcome).rejection());
        assertEquals(CatalogFixtures.EVENT_CARD_END_DRAWS_NEAR, rejection.card());
        assertEquals(RuleId.REGR_BG_140, rejection.rule());
    }

    /** {@code RuleId.REGR_BG_160}: a mandatory "The End Draws Near" card cannot be declined away. */
    @Test
    void declineIsRefusedWhilePlayerHoldsAnEndDrawsNearCard() {
        EventCardId mandatory = new EventCardId(131);
        Catalog catalog = catalogWithEventCards(
                Map.of(mandatory, new EventCardDef("The End Draws Near", EventCardKind.END_DRAWS_NEAR, Stage.III, false, "", TreePVector.empty(), false, TreePVector.empty())));
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(mandatory, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = Decider.decide(state, catalog, new Command.DeclineEventCards(KERRIGAN));

        Rejection.EndDrawsNearCardMustBePlayedFirst rejection = assertInstanceOf(
                Rejection.EndDrawsNearCardMustBePlayedFirst.class,
                assertInstanceOf(DecideOutcome.Refused.class, outcome).rejection());
        assertEquals(RuleId.REGR_BG_160, rejection.rule());
    }

    /**
     * {@code RuleId.REGR_BG_160}: while a mandatory "The End Draws Near" card is held, naming a
     * different (non-mandatory) card is refused the same way.
     */
    @Test
    void playEventCardRefusesANonMandatoryCardWhilePlayerHoldsAnEndDrawsNearCard() {
        EventCardId mandatory = new EventCardId(132);
        EventCardId normal = new EventCardId(133);
        Catalog catalog = catalogWithEventCards(Map.of(
                mandatory, new EventCardDef("The End Draws Near", EventCardKind.END_DRAWS_NEAR, Stage.III, false, "", TreePVector.empty(), false, TreePVector.empty()),
                normal, new EventCardDef("Normal Event", EventCardKind.NORMAL, Stage.I, false, "", TreePVector.empty(), false, TreePVector.empty())));
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(mandatory, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(normal, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = Decider.decide(state, catalog, new Command.PlayEventCard(KERRIGAN, normal));

        Rejection.EndDrawsNearCardMustBePlayedFirst rejection = assertInstanceOf(
                Rejection.EndDrawsNearCardMustBePlayedFirst.class,
                assertInstanceOf(DecideOutcome.Refused.class, outcome).rejection());
        assertEquals(RuleId.REGR_BG_160, rejection.rule());
    }

    /**
     * Asserts {@code events} ends in an End-game Victory won by {@code winner} alone, returning the
     * {@code VictoryResolution.EndGame} so the caller can pin its own fields ({@code
     * RuleId.WIN_BG_070}'s card count, {@code RuleId.WIN_BG_120}'s Aldaris override).
     */
    private static VictoryResolution.EndGame assertEndGameVictory(List<Event> events, PlayerId winner) {
        Event.GameEnded ended = assertInstanceOf(Event.GameEnded.class, events.get(events.size() - 1));
        assertEquals(HashTreePSet.singleton(winner), ended.winners());
        return assertInstanceOf(VictoryResolution.EndGame.class, ended.resolution());
    }
}
