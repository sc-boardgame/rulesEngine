package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.EventCardKind;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.EventCardTurnQuery;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Positions the seeded random playouts ({@code engine.playout.RandomPlayoutTest}) reached where an
 * offered command threw or no seat was offered anything at all. Each test pins one of them through
 * the {@code Engine} facade: {@code legalCommands} must offer a way forward and {@code reduce} must
 * accept it.
 */
class RandomPlayoutDefectsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final Engine ENGINE = new EngineImpl(CATALOG);
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final OrderId KERRIGAN_RESEARCH = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);

    // -- An empty Event deck (SET-BG-070: never reshuffled, so a draw from it draws nothing) --

    @Test
    void takingTheEventCardOptionFromAnEmptyDeckReturnsTheOrderAndDrawsNothing() {
        GameState state = withEmptyEventDeck(GameStateFixtures.twoPlayerExecutionPhaseWithOnlyOneOrderLeft());
        Command take = new Command.TakeEventCardOption(KERRIGAN, KERRIGAN_RESEARCH);

        assertTrue(ENGINE.legalCommands(state, KERRIGAN).contains(take));
        List<Event> events = assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, take)).events();

        assertTrue(events.contains(new Event.OrderReturned(KERRIGAN_RESEARCH, GameStateFixtures.PRIDEWATER)),
                () -> RuleId.EXEC_BG_050 + ": " + events);
        assertTrue(events.stream().noneMatch(e -> e instanceof Event.EventCardDrawn),
                () -> RuleId.SET_BG_070 + ": " + events);
    }

    @Test
    void everyOfferedCommandIsAcceptedWhileTheEventDeckIsEmpty() {
        GameState state = withEmptyEventDeck(GameStateFixtures.twoPlayerExecutionPhaseWithOnlyOneOrderLeft());

        List<Command> offered = ENGINE.legalCommands(state, KERRIGAN);

        assertFalse(offered.isEmpty());
        for (Command command : offered) {
            assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, command), command::toString);
        }
    }

    // -- Regrouping Step 8 (REGR-BG-140...170) --

    @Test
    void threeHeldEndDrawsNearCardsAreOfferedTogether() {
        List<EventCardId> endDrawsNear = eventCardsOfKind(EventCardKind.END_DRAWS_NEAR);
        assertEquals(3, endDrawsNear.size());
        GameState state = stepEight()
                .eventCard(endDrawsNear.get(0), new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(endDrawsNear.get(1), new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(endDrawsNear.get(2), new EventCardLocation.Revealed(KERRIGAN))
                .build();
        Map<EventCardId, EventCardResolution> allPoints = Map.of(
                endDrawsNear.get(0), new EventCardResolution.GainConquestPointChoice(),
                endDrawsNear.get(1), new EventCardResolution.GainConquestPointChoice(),
                endDrawsNear.get(2), new EventCardResolution.GainConquestPointChoice());
        Command playAll = new Command.PlayEventCard(KERRIGAN, TreePVector.from(endDrawsNear), allPoints);

        // RuleId.REGR_BG_160: the whole mandatory set, never fewer.
        assertTrue(ENGINE.legalCommands(state, KERRIGAN).contains(playAll), RuleId.REGR_BG_160::toString);
        assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, playAll));
    }

    @Test
    void twoHeldEndDrawsNearCardsAreOfferedInEveryCombination() {
        List<EventCardId> endDrawsNear = eventCardsOfKind(EventCardKind.END_DRAWS_NEAR).subList(0, 2);
        EventCardId doubleTime = eventCardNamed("Double Time");
        EventCardId retreat = eventCardNamed("Retreat");
        GameState state = stepEight()
                .eventCard(endDrawsNear.get(0), new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(endDrawsNear.get(1), new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(doubleTime, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(retreat, new EventCardLocation.Revealed(KERRIGAN))
                .build();
        EventCardResolution point = new EventCardResolution.GainConquestPointChoice();
        EventCardResolution first = new EventCardResolution.ExecuteAnotherEventCardChoice(doubleTime);
        EventCardResolution second = new EventCardResolution.ExecuteAnotherEventCardChoice(retreat);

        List<Command> offered = ENGINE.legalCommands(state, KERRIGAN);

        // RuleId.REGR_BG_160: either card takes the point or executes one of the other two cards, never both the same.
        List<Command> expected = new ArrayList<>();
        for (EventCardResolution a : List.of(point, first, second)) {
            for (EventCardResolution b : List.of(point, first, second)) {
                if (a.equals(point) || !a.equals(b)) {
                    expected.add(new Command.PlayEventCard(KERRIGAN, TreePVector.from(endDrawsNear),
                            Map.of(endDrawsNear.get(0), a, endDrawsNear.get(1), b)));
                }
            }
        }
        assertEquals(new HashSet<>(expected), new HashSet<>(offered));
        assertEquals(expected.size(), offered.size());
    }

    /**
     * RuleId.REGR_BG_160: "he resolves all of them one at a time". Accelerated Progress stops for the
     * card it draws, and a second "The End Draws Near" named after it used to be discarded unplayed.
     */
    @Test
    void bothEndDrawsNearCardsAreResolvedWhenOneExecutesAcceleratedProgress() {
        List<EventCardId> endDrawsNear = eventCardsOfKind(EventCardKind.END_DRAWS_NEAR).subList(0, 2);
        EventCardId acceleratedProgress = eventCardNamed("Accelerated Progress");
        GameState state = stepEight()
                .eventDeck(eventCardNamed("Double Time"))
                .eventCard(endDrawsNear.get(0), new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(endDrawsNear.get(1), new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(acceleratedProgress, new EventCardLocation.Revealed(KERRIGAN))
                .build();
        EventCardResolution point = new EventCardResolution.GainConquestPointChoice();
        EventCardResolution execute = new EventCardResolution.ExecuteAnotherEventCardChoice(acceleratedProgress);
        Map<EventCardId, EventCardResolution> firstExecutes =
                Map.of(endDrawsNear.get(0), execute, endDrawsNear.get(1), point);
        Map<EventCardId, EventCardResolution> secondExecutes =
                Map.of(endDrawsNear.get(0), point, endDrawsNear.get(1), execute);
        PVector<EventCardId> firstLast = TreePVector.from(List.of(endDrawsNear.get(1), endDrawsNear.get(0)));
        PVector<EventCardId> secondLast = TreePVector.from(endDrawsNear);

        assertEquals(Set.of(
                        new Command.PlayEventCard(KERRIGAN, secondLast, Map.of(endDrawsNear.get(0), point, endDrawsNear.get(1), point)),
                        new Command.PlayEventCard(KERRIGAN, firstLast, firstExecutes),
                        new Command.PlayEventCard(KERRIGAN, secondLast, secondExecutes)),
                Set.copyOf(ENGINE.legalCommands(state, KERRIGAN)));
        ReduceResult.Refused refused = assertInstanceOf(ReduceResult.Refused.class,
                ENGINE.reduce(state, new Command.PlayEventCard(KERRIGAN, secondLast, firstExecutes)));
        assertEquals(new Rejection.IllegalEventCardSelection(RuleId.REGR_BG_160), refused.rejection());

        // RuleId.WIN_BG_070: with both in the common play area the game ends, once the drawn card is resolved.
        for (Command play : List.of(new Command.PlayEventCard(KERRIGAN, firstLast, firstExecutes),
                new Command.PlayEventCard(KERRIGAN, secondLast, secondExecutes))) {
            GameState drawn = assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, play)).state();
            assertEquals(2, EventCardTurnQuery.commonPlayAreaCount(drawn), RuleId.REGR_BG_170::toString);
            for (Command next : ENGINE.legalCommands(drawn, KERRIGAN)) {
                List<Event> events = assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(drawn, next)).events();
                assertInstanceOf(Event.GameEnded.class, events.get(events.size() - 1), next::toString);
            }
        }
    }

    /** RuleId.REGR_BG_140: with Versatile Strategy the second card is executed too, so Accelerated Progress comes last. */
    @Test
    void acceleratedProgressIsTheLastOfTwoCards() {
        EventCardId acceleratedProgress = eventCardNamed("Accelerated Progress");
        EventCardId doubleTime = eventCardNamed("Double Time");
        GameState state = stepEight()
                .eventDeck(eventCardNamed("Retreat"))
                .eventCard(eventCardNamed("Versatile Strategy"), new EventCardLocation.InPlayArea(KERRIGAN))
                .eventCard(acceleratedProgress, new EventCardLocation.Revealed(KERRIGAN))
                .eventCard(doubleTime, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        List<PVector<EventCardId>> pairs = ENGINE.legalCommands(state, KERRIGAN).stream()
                .filter(command -> command instanceof Command.PlayEventCard play && play.cards().size() == 2)
                .map(command -> ((Command.PlayEventCard) command).cards()).toList();

        assertEquals(List.of(TreePVector.from(List.of(doubleTime, acceleratedProgress))), pairs);
        ReduceResult.Refused refused = assertInstanceOf(ReduceResult.Refused.class, ENGINE.reduce(state,
                new Command.PlayEventCard(KERRIGAN, TreePVector.from(List.of(acceleratedProgress, doubleTime)))));
        assertEquals(new Rejection.IllegalEventCardSelection(RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void informantDrawnForImmediateExecutionWithNothingToStealResolvesWithoutEffect() {
        EventCardId informant = eventCardNamed("Informant");
        GameState state = stepEight()
                .eventCard(informant, new EventCardLocation.DrawnForImmediateExecution(KERRIGAN))
                .build();
        Command resolve = new Command.ResolveDrawnEventCard(KERRIGAN, informant, Map.of());

        assertEquals(List.of(new Command.DeclineEventCards(KERRIGAN), resolve),
                ENGINE.legalCommands(state, KERRIGAN), RuleId.REGR_BG_140::toString);
        List<Event> events = assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, resolve)).events();
        assertTrue(events.stream().anyMatch(e -> e instanceof Event.EventCardExecuted executed
                && executed.card().equals(informant)), events::toString);
    }

    @Test
    void acceleratedProgressWithAnEmptyDeckResolvesWithoutEffect() {
        EventCardId acceleratedProgress = eventCardNamed("Accelerated Progress");
        GameState state = withEmptyEventDeck(stepEight()
                .eventCard(acceleratedProgress, new EventCardLocation.Revealed(KERRIGAN))
                .build());
        Command play = new Command.PlayEventCard(KERRIGAN, acceleratedProgress);

        assertTrue(ENGINE.legalCommands(state, KERRIGAN).contains(play), RuleId.SET_BG_070::toString);
        List<Event> events = assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, play)).events();
        assertTrue(events.stream().noneMatch(e -> e instanceof Event.EventCardDrawnForImmediateExecution),
                events::toString);
    }

    // -- Cerebrate Doggath's mid-game installation decision (INST-BW-010) --

    private static final PlayerId OVERMIND_PLAYER = new PlayerId("overmind");
    private static final LeadershipCardId CEREBRATE_DOGGATH = new LeadershipCardId(Faction.OVERMIND, Stage.II, 0);
    private static final PlanetId ABADDON = new PlanetId("abaddon");

    @Test
    void aPendingInstallationDecisionOnTheRegroupingFrameIsOffered() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS).withPendingInstallationDecision(
                        Optional.of(new Frame.PendingInstallationDecision(OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN))))
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 1)
                .build();

        assertEquals(List.of(new Command.PlaceInstallation(OVERMIND_PLAYER, ABADDON, 1)),
                ENGINE.legalCommands(state, OVERMIND_PLAYER), RuleId.INST_BW_010::toString);
    }

    @Test
    void revealingCerebrateDoggathWithNoLegalAreaOpensNoDecision() {
        // Only the base's own area is friendly, and it already holds the base (INST-BW-010).
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.II, HashTreePSet.singleton(OVERMIND_PLAYER)))))
                .build();

        List<Event> events = assertInstanceOf(ReduceResult.Reduced.class,
                ENGINE.reduce(state, new Command.ChooseLeadershipCard(OVERMIND_PLAYER, CEREBRATE_DOGGATH))).events();

        assertTrue(events.stream().noneMatch(e -> e instanceof Event.InstallationDecisionPending),
                () -> RuleId.INST_BW_010 + ": " + events);
    }

    // -- A hero placement whose only friendly area filled up (HERO-BW-020/040) --

    private static final LeadershipCardId TORRASQUE = new LeadershipCardId(Faction.OVERMIND, Stage.II, 1);

    @Test
    void aHeroWithNoUnbuiltFigureTakesThePlaceOfOneInTheOnlyFriendlyAreaThoughItIsFull() {
        List<UnitId> ultralisks = java.util.stream.IntStream.range(0, 3)
                .mapToObj(i -> new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, i)).toList();
        GameStateBuilder builder = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS).withPendingHeroPlacements(
                        HashTreePSet.singleton(OVERMIND_PLAYER)));
        // Abaddon area 0 holds 3 units at most, and there are 3 Ultralisk figures.
        ultralisks.forEach(ultralisk -> builder.unit(ultralisk, ABADDON, 0));
        GameState state = builder.build();
        List<Command> places = ultralisks.stream().<Command>map(ultralisk -> new Command.PlaceHero(
                OVERMIND_PLAYER, TORRASQUE, ABADDON, 0, Optional.of(ultralisk))).toList();

        assertEquals(places, ENGINE.legalCommands(state, OVERMIND_PLAYER), RuleId.HERO_BW_050::toString);
        assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, places.get(0)));
    }

    // -- A battle whose attacker lost his last unit before skirmishes were established (CBT-BG-030/070) --

    @Test
    void aBattleWithNoSkirmishRunsToItsOutcomeWithoutAssigningSupport() {
        PlayerId raynor = GameStateFixtures.RAYNOR;
        PlanetId pridewater = GameStateFixtures.PRIDEWATER;
        OrderId mobilize = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId marine = new UnitId(raynor, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, raynor)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(raynor, Faction.RAYNOR))
                .planet(pridewater, 2)
                .unit(marine, pridewater, 0)
                .order(mobilize, pridewater)
                .stack(new Frame.BattleFrame(BattleStep.ASSIGN_SUPPORT, mobilize, pridewater, 0, KERRIGAN, raynor)
                                .withAwaiting(Optional.of(BattleSide.DEFENDER)),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(mobilize)))
                .build();
        Command confirm = new Command.ConfirmSupport(raynor, mobilize);

        assertEquals(List.of(confirm), ENGINE.legalCommands(state, raynor), RuleId.CBT_BG_070::toString);
        for (int step = 0; step < 10 && state.flow().stack().get(0) instanceof Frame.BattleFrame; step++) {
            GameState current = state;
            Command next = java.util.stream.Stream.of(KERRIGAN, raynor)
                    .flatMap(p -> ENGINE.legalCommands(current, p).stream()).findFirst().orElseThrow();
            state = assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, next)).state();
        }

        assertFalse(state.flow().stack().get(0) instanceof Frame.BattleFrame, RuleId.CBT_BG_030::toString);
        assertTrue(state.units().containsKey(marine));
    }

    // -- The Execution Phase's first turn (EXEC-BG-010, EXEC-BG-080) --

    @Test
    void anOrderlessFirstPlayerIsSkippedWhenExecutionBegins() {
        PlayerId raynor = GameStateFixtures.RAYNOR;
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, raynor)
                .planet(GameStateFixtures.PRIDEWATER, 2)
                .order(new OrderId(raynor, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER)
                .build();

        assertEquals(raynor, engine.query.ExecutionTurnQuery.firstTurn(state), RuleId.EXEC_BG_080::toString);
    }

    // -- helpers --

    private static GameStateBuilder stepEight() {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS));
    }

    private static engine.state.Player withChosenCard(engine.state.Player player, LeadershipCardId card) {
        return new engine.state.Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card),
                org.pcollections.HashTreePMap.empty());
    }

    private static GameState withEmptyEventDeck(GameState s) {
        return new GameState(s.flow(), s.rng(), s.ruleset(), s.players(), s.planets(), s.routes(), s.units(),
                s.orders(), s.orderStacks(), s.bases(), s.installations(), s.transports(), s.resourceCards(),
                s.eventCards(), TreePVector.empty(), s.guardTokens(), s.conquestPointTokens());
    }

    private static EventCardId eventCardNamed(String name) {
        return CATALOG.eventCards().entrySet().stream()
                .filter(e -> e.getValue().printedName().equals(name))
                .map(Map.Entry::getKey)
                .min((a, b) -> Integer.compare(a.index(), b.index()))
                .orElseThrow();
    }

    private static List<EventCardId> eventCardsOfKind(EventCardKind kind) {
        return CATALOG.eventCards().entrySet().stream()
                .filter(e -> e.getValue().kind() == kind)
                .map(Map.Entry::getKey)
                .sorted((a, b) -> Integer.compare(a.index(), b.index()))
                .toList();
    }
}
