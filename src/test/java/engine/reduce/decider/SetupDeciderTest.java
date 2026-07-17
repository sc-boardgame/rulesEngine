package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.EventCardDef;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rng.Prng;
import engine.rules.RuleId;
import engine.state.BuildingType;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.Ruleset;
import engine.state.SetupStep;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code SET-BG-010}/{@code 020}/{@code 050}/{@code 060}/{@code 070}, {@code BLG-BG-060} (M6.3,
 * docs/plans/m6-setup-galaxy-plan.md): pre-galaxy Setup — first-player determination, the
 * Choose-Factions turn cycle, and Event-deck assembly. Every command-driven fixture here starts
 * from {@code GameState.newGame}, the production bootstrap (M6.2), never {@code
 * GameStateBuilder}/{@code GameStateFixtures} — those model an already-mid-game board, the thing
 * this milestone replaces the need for.
 */
class SetupDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static PVector<PlayerId> players(int count) {
        List<PlayerId> ids = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            ids.add(new PlayerId("player" + i));
        }
        return TreePVector.from(ids);
    }

    /**
     * {@code decide} is pure, so trying every seat against the same {@code state} with the same
     * (guaranteed still-unclaimed) {@code faction} is side-effect-free — exactly one seat is ever
     * accepted at a time during {@code CHOOSE_FACTIONS}.
     */
    private static PlayerId findCurrentChooser(GameState state, PVector<PlayerId> candidates, Faction faction) {
        for (PlayerId candidate : candidates) {
            if (Decider.decide(state, CATALOG, new Command.ChooseFaction(candidate, faction))
                    instanceof DecideOutcome.Decided) {
                return candidate;
            }
        }
        throw new IllegalStateException("no seat is currently the Choose-Factions chooser");
    }

    // -- SET-BG-010: DETERMINE_FIRST_PLAYER --

    /**
     * {@code RuleId.SET_BG_010}: nothing exists yet to trigger this except {@code Decider.decide}'s
     * own pre-dispatch cascade (see {@code SetupDecider}'s Javadoc) — the very first command any
     * client ever sends (necessarily {@code Command.ChooseFaction}) is decided against a state
     * where {@code Flow.firstPlayer} already holds the real, randomly-determined answer, and the
     * leading two events of that first {@code decide} call's own result report the draw.
     */
    @Test
    void theFirstEverCommandTriggersFirstPlayerDeterminationAsALeadingCascade() {
        PVector<PlayerId> ids = players(2);
        GameState state = GameState.newGame(ids, new Ruleset(false, HashTreePSet.empty()), 2L);
        Prng.IntDraw draw = Prng.nextInt(Rng.seeded(2L), 2);
        PlayerId expectedFirst = ids.get(draw.value());

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseFaction(expectedFirst, Faction.OVERMIND));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.FirstPlayerDetermined(expectedFirst, draw.next()),
                        new Event.SetupStepAdvanced(SetupStep.CHOOSE_FACTIONS),
                        new Event.FactionChosen(expectedFirst, Faction.OVERMIND)),
                decided.events());
    }

    /**
     * {@code RuleId.SET_BG_020}: only the randomly-determined first player may choose first — every
     * other seat is refused {@code Rejection.NotYourTurn}, even though nothing had chosen yet.
     */
    @Test
    void onlyTheDeterminedFirstPlayerMayChooseFirst() {
        PVector<PlayerId> ids = players(2);
        GameState state = GameState.newGame(ids, new Ruleset(false, HashTreePSet.empty()), 2L);
        Prng.IntDraw draw = Prng.nextInt(Rng.seeded(2L), 2);
        PlayerId expectedFirst = ids.get(draw.value());
        PlayerId other = ids.get(1 - draw.value());

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseFaction(other, Faction.OVERMIND));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(expectedFirst, other, RuleId.SET_BG_020), refused.rejection());
    }

    // -- SET-BG-020 / BLG-BG-060: CHOOSE_FACTIONS --

    @Test
    void factionAlreadyClaimedIsRefused() {
        PVector<PlayerId> ids = players(2);
        GameState state = fastForwardPastFirstPlayerDetermination(GameState.newGame(
                ids, new Ruleset(false, HashTreePSet.empty()), 5L));
        PlayerId chooser = findCurrentChooser(state, ids, Faction.OVERMIND);
        DecideOutcome.Decided firstChoice =
                assertInstanceOf(DecideOutcome.Decided.class,
                        Decider.decide(state, CATALOG, new Command.ChooseFaction(chooser, Faction.OVERMIND)));
        state = Applier.applyAll(state, firstChoice.events());
        PlayerId nextChooser = findCurrentChooser(state, ids, Faction.RAYNOR);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseFaction(nextChooser, Faction.OVERMIND));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.FactionAlreadyClaimed(Faction.OVERMIND, RuleId.SET_BG_020), refused.rejection());
    }

    @Test
    void wrongSetupStepIsRefusedOnceChooseFactionsHasConcluded() {
        GameState state = twoPlayerStateAtStep(SetupStep.DRAW_PLANETS);

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ChooseFaction(new PlayerId("player1"), Faction.OVERMIND));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongSetupStep(SetupStep.DRAW_PLANETS, RuleId.SET_BG_020), refused.rejection());
    }

    /**
     * {@code RuleId.SET_BG_020}/{@code RuleId.BLG_BG_060}: the last player to choose triggers, in
     * the very same {@code decide} call, both {@code SET-BG-020}'s own {@code Event.FactionChosen}
     * and — immediately cascading — {@code SET-BG-050}/{@code 060}/{@code 070}'s Event-deck
     * assembly, landing on {@code SetupStep.DRAW_PLANETS} with no further command needed.
     */
    @Test
    void theLastChooserCascadesStraightIntoEventDeckAssembly() {
        PVector<PlayerId> ids = players(2);
        GameState state = fastForwardPastFirstPlayerDetermination(GameState.newGame(
                ids, new Ruleset(false, HashTreePSet.empty()), 5L));
        PlayerId firstChooser = findCurrentChooser(state, ids, Faction.OVERMIND);
        DecideOutcome.Decided firstChoice =
                assertInstanceOf(DecideOutcome.Decided.class,
                        Decider.decide(state, CATALOG, new Command.ChooseFaction(firstChooser, Faction.OVERMIND)));
        state = Applier.applyAll(state, firstChoice.events());
        PlayerId lastChooser = findCurrentChooser(state, ids, Faction.RAYNOR);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseFaction(lastChooser, Faction.RAYNOR));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        List<Event> events = decided.events();
        assertEquals(new Event.FactionChosen(lastChooser, Faction.RAYNOR), events.get(0));
        assertEquals(new Event.SetupStepAdvanced(SetupStep.ASSEMBLE_EVENT_DECK), events.get(1));
        assertInstanceOf(Event.EventDeckAssembled.class, events.get(2));
        assertEquals(new Event.SetupStepAdvanced(SetupStep.DRAW_PLANETS), events.get(3));
        assertEquals(4, events.size());

        GameState next = Applier.applyAll(state, events);
        Frame.SetupFrame setupFrame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertEquals(SetupStep.DRAW_PLANETS, setupFrame.step());
        for (PlayerId id : ids) {
            Player player = next.players().get(id);
            assertTrue(player != null && player.buildingLevels().get(BuildingType.FIRST) == 1);
        }
    }

    /**
     * The milestone's own exit criterion (docs/plans/m6-setup-galaxy-plan.md's M6.3), Decision 5's
     * 5-player spot-check: driven entirely by {@code Command.ChooseFaction} from {@code
     * GameState.newGame}'s real bootstrap, no fixture standing in for Setup — every seat chooses a
     * distinct faction in the randomly-determined turn order, and the last seat's own {@code
     * decide} call cascades straight through Event-deck assembly to {@code
     * SetupStep.DRAW_PLANETS} with no further command.
     */
    @Test
    void fullChooseFactionsCycleForFivePlayersCascadesIntoEventDeckAssembly() {
        PVector<PlayerId> ids = players(5);
        Faction[] factions = Faction.values();
        GameState state = GameState.newGame(
                ids, new Ruleset(false, HashTreePSet.empty()), 17L);
        state = fastForwardPastFirstPlayerDetermination(state);
        Set<PlayerId> chosen = new HashSet<>();

        for (int i = 0; i < ids.size(); i++) {
            Faction faction = factions[i];
            PlayerId chooser = findCurrentChooser(state, ids, faction);
            assertTrue(chosen.add(chooser), "each seat chooses exactly once: " + chooser);
            DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseFaction(chooser, faction));
            DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
            state = Applier.applyAll(state, decided.events());
        }

        assertEquals(new HashSet<>(ids), chosen);
        Frame.SetupFrame setupFrame = assertInstanceOf(Frame.SetupFrame.class, state.flow().stack().get(0));
        assertEquals(SetupStep.DRAW_PLANETS, setupFrame.step());
        assertEquals(5, state.players().size());
        Set<Faction> distinctFactions = new HashSet<>();
        for (PlayerId id : ids) {
            Player player = state.players().get(id);
            assertTrue(distinctFactions.add(player.faction()), "no two players share a faction");
            assertEquals(1, player.buildingLevels().get(BuildingType.FIRST));
        }
        // Stage I 25, Stage II 25, Stage III 10; 5 players -> remove 5 from each of I/II (SET-BG-060).
        assertEquals((25 - 5) + (25 - 5) + 10, state.eventDeck().size());
    }

    // -- SET-BG-050 / 060 / 070: ASSEMBLE_EVENT_DECK --

    @Test
    void eventDeckAssemblyRemovesTheCorrectCountForTwoPlayers() {
        GameState state = twoPlayerStateAtStep(SetupStep.ASSEMBLE_EVENT_DECK);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.EventDeckAssembled assembled = assertInstanceOf(Event.EventDeckAssembled.class, events.get(0));
        // Stage I 25, Stage II 25, Stage III 10 per CatalogFixtures; 2 players -> remove 20 from each of I/II.
        assertEquals(5 + 5 + 10, assembled.deckOrder().size());
        assertStageStackingOrder(assembled.deckOrder(), 5, 5, 10);
        assertEquals(new Event.SetupStepAdvanced(SetupStep.DRAW_PLANETS), events.get(1));
        assertEquals(2, events.size());
    }

    @Test
    void eventDeckAssemblyRemovesTheCorrectCountForFivePlayers() {
        GameState state = fivePlayerStateAtStep(SetupStep.ASSEMBLE_EVENT_DECK);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.EventDeckAssembled assembled = assertInstanceOf(Event.EventDeckAssembled.class, events.get(0));
        // 5 players -> remove 5 from each of Stage I/II, per SET-BG-060's table.
        assertEquals(20 + 20 + 10, assembled.deckOrder().size());
        assertStageStackingOrder(assembled.deckOrder(), 20, 20, 10);
    }

    @Test
    void eventDeckAssemblyHasNoDuplicateCardsAndConsumesTheRng() {
        GameState state = twoPlayerStateAtStep(SetupStep.ASSEMBLE_EVENT_DECK);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.EventDeckAssembled assembled = assertInstanceOf(Event.EventDeckAssembled.class, events.get(0));
        assertEquals(new HashSet<>(assembled.deckOrder()).size(), assembled.deckOrder().size());
        assertNotEquals(state.rng(), assembled.rngAfter().orElseThrow());
    }

    @Test
    void eventDeckAssemblyIsDeterministicGivenTheSameState() {
        GameState state = twoPlayerStateAtStep(SetupStep.ASSEMBLE_EVENT_DECK);

        List<Event> first = SetupDecider.resolveAutoSteps(state, CATALOG);
        List<Event> second = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(first, second);
    }

    private static void assertStageStackingOrder(PVector<EventCardId> deckOrder, int stageOneCount, int stageTwoCount, int stageThreeCount) {
        for (int i = 0; i < stageOneCount; i++) {
            assertEquals(Stage.I, defOf(deckOrder.get(i)).stage());
        }
        for (int i = stageOneCount; i < stageOneCount + stageTwoCount; i++) {
            assertEquals(Stage.II, defOf(deckOrder.get(i)).stage());
        }
        for (int i = stageOneCount + stageTwoCount; i < stageOneCount + stageTwoCount + stageThreeCount; i++) {
            assertEquals(Stage.III, defOf(deckOrder.get(i)).stage());
        }
    }

    private static EventCardDef defOf(EventCardId id) {
        return CATALOG.eventCards().get(id);
    }

    // -- fixtures --

    private static GameState fastForwardPastFirstPlayerDetermination(GameState state) {
        List<Event> prelude = SetupDecider.resolveAutoSteps(state, CATALOG);
        return Applier.applyAll(state, prelude);
    }

    private static GameState twoPlayerStateAtStep(SetupStep step) {
        return new GameStateBuilder()
                .firstPlayer(new PlayerId("player1"))
                .turnOrder(new PlayerId("player1"), new PlayerId("player2"))
                .stack(new Frame.SetupFrame(step))
                .seed(3L)
                .build();
    }

    private static GameState fivePlayerStateAtStep(SetupStep step) {
        PVector<PlayerId> ids = players(5);
        return new GameStateBuilder()
                .firstPlayer(ids.get(0))
                .turnOrder(ids.get(0), ids.get(1), ids.get(2), ids.get(3), ids.get(4))
                .stack(new Frame.SetupFrame(step))
                .seed(11L)
                .build();
    }
}
