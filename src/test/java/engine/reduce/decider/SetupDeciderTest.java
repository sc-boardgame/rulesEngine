package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.ComponentAvailability;
import engine.catalog.EventCardDef;
import engine.catalog.Faction;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rng.Prng;
import engine.rules.RuleId;
import engine.state.BuildingType;
import engine.state.Depletion;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.Planet;
import engine.state.PlanetId;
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
        GameState state = twoPlayerStateAtStep(SetupStep.PLACE_PLANETS_ROUND_1);

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ChooseFaction(new PlayerId("player1"), Faction.OVERMIND));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongSetupStep(SetupStep.PLACE_PLANETS_ROUND_1, RuleId.SET_BG_020),
                refused.rejection());
    }

    /**
     * {@code RuleId.SET_BG_020}/{@code RuleId.BLG_BG_060}: the last player to choose triggers, in
     * the very same {@code decide} call, {@code SET-BG-020}'s own {@code Event.FactionChosen} and
     * — immediately cascading — {@code SET-BG-050}/{@code 060}/{@code 070}'s Event-deck assembly,
     * then {@code GAL-BG-010}/{@code 020}'s planet draw, landing on {@code
     * SetupStep.PLACE_PLANETS_ROUND_1} with no further command needed.
     */
    @Test
    void theLastChooserCascadesStraightThroughEventDeckAssemblyAndPlanetDraw() {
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
        Event.PlanetsDrawn drawn = assertInstanceOf(Event.PlanetsDrawn.class, events.get(4));
        assertEquals(new Event.SetupStepAdvanced(SetupStep.PLACE_PLANETS_ROUND_1), events.get(5));
        assertEquals(6, events.size());
        assertEquals(new HashSet<>(ids), drawn.hands().keySet());

        GameState next = Applier.applyAll(state, events);
        Frame.SetupFrame setupFrame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertEquals(SetupStep.PLACE_PLANETS_ROUND_1, setupFrame.step());
        for (PlayerId id : ids) {
            Player player = next.players().get(id);
            assertTrue(player != null && player.buildingLevels().get(BuildingType.FIRST) == 1);
        }
        assertEquals(4, next.planets().size());
    }

    /**
     * The milestone's own exit criterion (docs/plans/m6-setup-galaxy-plan.md's M6.3/M6.4),
     * Decision 5's 5-player spot-check: driven entirely by {@code Command.ChooseFaction} from
     * {@code GameState.newGame}'s real bootstrap, no fixture standing in for Setup — every seat
     * chooses a distinct faction in the randomly-determined turn order, and the last seat's own
     * {@code decide} call cascades straight through Event-deck assembly and the planet draw to
     * {@code SetupStep.PLACE_PLANETS_ROUND_1} with no further command.
     */
    @Test
    void fullChooseFactionsCycleForFivePlayersCascadesThroughEventDeckAssemblyAndPlanetDraw() {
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
        assertEquals(SetupStep.PLACE_PLANETS_ROUND_1, setupFrame.step());
        assertEquals(5, state.players().size());
        Set<Faction> distinctFactions = new HashSet<>();
        for (PlayerId id : ids) {
            Player player = state.players().get(id);
            assertTrue(distinctFactions.add(player.faction()), "no two players share a faction");
            assertEquals(1, player.buildingLevels().get(BuildingType.FIRST));
        }
        // Stage I 25, Stage II 25, Stage III 20 (M6.10 real data); 5 players -> remove 5 from each of I/II (SET-BG-060).
        assertEquals((25 - 5) + (25 - 5) + 20, state.eventDeck().size());
        // GAL-BG-010: 5 players * 2 planets each drawn, GAL-BG-020: the rest never minted.
        assertEquals(10, state.planets().size());
        Set<PlayerId> planetOwners = new HashSet<>();
        for (Planet planet : state.planets().values()) {
            assertTrue(planet.inPlayerHand().isPresent());
            planetOwners.add(planet.inPlayerHand().get());
        }
        assertEquals(new HashSet<>(ids), planetOwners);
    }

    // -- SET-BW-075: CHOOSE_STAGE_I_LEADERSHIP_CARDS (BW3.4) --

    /**
     * {@code RuleId.SET_BW_075}: under Brood War, the last chooser's own {@code decide} call cascades
     * only as far as opening the Stage I Leadership roster — every seat's own choice is a real
     * player command, so {@code resolveAutoSteps} correctly stops and awaits them rather than
     * drawing planets yet (contrast {@link #theLastChooserCascadesStraightThroughEventDeckAssemblyAndPlanetDraw},
     * the base-game sibling that sails straight through).
     */
    @Test
    void theLastChooserUnderBroodWarCascadesOnlyAsFarAsOpeningTheLeadershipRoster() {
        PVector<PlayerId> ids = players(2);
        GameState state = fastForwardPastFirstPlayerDetermination(
                GameState.newGame(ids, new Ruleset(true, HashTreePSet.empty()), 5L));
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
        assertEquals(new Event.SetupStepAdvanced(SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS), events.get(3));
        Event.LeadershipChoiceOpened opened = assertInstanceOf(Event.LeadershipChoiceOpened.class, events.get(4));
        assertEquals(Stage.I, opened.stage());
        assertEquals(new HashSet<>(ids), opened.awaiting());
        assertEquals(5, events.size());

        GameState next = Applier.applyAll(state, events);
        Frame.SetupFrame setupFrame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertEquals(SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, setupFrame.step());
        assertTrue(setupFrame.pendingLeadershipChoice().isPresent());
    }

    /**
     * {@code SET-BW-075}/{@code GAL-BW-145}: once both seats commit their Stage I card, the same
     * command that closes the roster (the last committer's own {@code Command
     * .ChooseLeadershipCard}) cascades onward through {@code DRAW_PLANETS}, exactly mirroring the
     * base game's own {@code CHOOSE_FACTIONS} → {@code ASSEMBLE_EVENT_DECK} → {@code DRAW_PLANETS}
     * chain one step later.
     */
    @Test
    void bothSeatsChoosingStageOneCascadesOnwardThroughThePlanetDraw() {
        PVector<PlayerId> ids = players(2);
        GameState state = fastForwardPastFirstPlayerDetermination(
                GameState.newGame(ids, new Ruleset(true, HashTreePSet.empty()), 5L));
        PlayerId overmindPlayer = findCurrentChooser(state, ids, Faction.OVERMIND);
        state = Applier.applyAll(state, decided(state, new Command.ChooseFaction(overmindPlayer, Faction.OVERMIND)));
        PlayerId raynorPlayer = findCurrentChooser(state, ids, Faction.RAYNOR);
        state = Applier.applyAll(state, decided(state, new Command.ChooseFaction(raynorPlayer, Faction.RAYNOR)));

        LeadershipCardId overmindSv = new engine.state.LeadershipCardId(Faction.OVERMIND, Stage.I, 2);
        LeadershipCardId raynorSv = new engine.state.LeadershipCardId(Faction.RAYNOR, Stage.I, 2);
        state = Applier.applyAll(
                state, decided(state, new Command.ChooseLeadershipCard(overmindPlayer, overmindSv)));

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(raynorPlayer, raynorSv));

        DecideOutcome.Decided decidedOutcome = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState next = Applier.applyAll(state, decidedOutcome.events());
        Frame.SetupFrame setupFrame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertEquals(SetupStep.PLACE_PLANETS_ROUND_1, setupFrame.step());
        assertTrue(setupFrame.pendingLeadershipChoice().isEmpty());
        assertEquals(4, next.planets().size(), "GAL-BG-010: both seats' planets drawn once DRAW_PLANETS runs");
    }

    private static List<Event> decided(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command)).events();
    }

    // -- SET-BG-050 / 060 / 070: ASSEMBLE_EVENT_DECK --

    /**
     * {@code resolveAutoSteps} doesn't stop at {@code DRAW_PLANETS} either — {@code GAL-BG-010}/
     * {@code 020}'s own zero-agency draw (M6.4) cascades straight through in the same call, landing
     * on {@code PLACE_PLANETS_ROUND_1}.
     */
    @Test
    void eventDeckAssemblyRemovesTheCorrectCountForTwoPlayers() {
        GameState state = twoPlayerStateAtStep(SetupStep.ASSEMBLE_EVENT_DECK);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.EventDeckAssembled assembled = assertInstanceOf(Event.EventDeckAssembled.class, events.get(0));
        // Stage I 25, Stage II 25, Stage III 20 (M6.10 real data); 2 players -> remove 20 from each of I/II.
        assertEquals(5 + 5 + 20, assembled.deckOrder().size());
        assertStageStackingOrder(assembled.deckOrder(), 5, 5, 20);
        assertEquals(new Event.SetupStepAdvanced(SetupStep.DRAW_PLANETS), events.get(1));
        assertInstanceOf(Event.PlanetsDrawn.class, events.get(2));
        assertEquals(new Event.SetupStepAdvanced(SetupStep.PLACE_PLANETS_ROUND_1), events.get(3));
        assertEquals(4, events.size());
    }

    @Test
    void eventDeckAssemblyRemovesTheCorrectCountForFivePlayers() {
        GameState state = fivePlayerStateAtStep(SetupStep.ASSEMBLE_EVENT_DECK);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.EventDeckAssembled assembled = assertInstanceOf(Event.EventDeckAssembled.class, events.get(0));
        // 5 players -> remove 5 from each of Stage I/II, per SET-BG-060's table.
        assertEquals(20 + 20 + 20, assembled.deckOrder().size());
        assertStageStackingOrder(assembled.deckOrder(), 20, 20, 20);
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

    // -- GAL-BG-010 / 020: DRAW_PLANETS --

    /**
     * {@code RuleId.GAL_BG_010}: each of the two players draws exactly two planets, distinct from
     * every other player's, in seating order from {@code Flow.firstPlayer}; advances to {@code
     * SetupStep.PLACE_PLANETS_ROUND_1}.
     */
    @Test
    void planetDrawAssignsTwoDistinctPlanetsPerPlayer() {
        GameState state = twoPlayerStateAtStep(SetupStep.DRAW_PLANETS);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.PlanetsDrawn drawn = assertInstanceOf(Event.PlanetsDrawn.class, events.get(0));
        assertEquals(new Event.SetupStepAdvanced(SetupStep.PLACE_PLANETS_ROUND_1), events.get(1));
        assertEquals(2, events.size());
        assertEquals(new HashSet<>(List.of(new PlayerId("player1"), new PlayerId("player2"))), drawn.hands().keySet());
        Set<PlanetDefId> allDrawn = new HashSet<>();
        for (PVector<PlanetDefId> hand : drawn.hands().values()) {
            assertEquals(2, hand.size());
            allDrawn.addAll(hand);
        }
        assertEquals(4, allDrawn.size(), "no planet is drawn by more than one player");
    }

    /** {@code RuleId.GAL_BG_020}: undrawn planets never get a {@code Planet} entity at all. */
    @Test
    void undrawnPlanetsHaveNoFootprintInState() {
        GameState state = twoPlayerStateAtStep(SetupStep.DRAW_PLANETS);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);
        GameState next = Applier.applyAll(state, events);

        assertEquals(4, next.planets().size());
        assertTrue(CATALOG.planets().size() > 4, "the catalog holds more planets than any 2-player game draws");
    }

    /**
     * Regression (BW1): a base-game (non-Brood-War) game's own planet-draw pool must stay exactly
     * the 12 base-game planets — {@code drawPlanets} filters {@code Catalog.planets()} by {@code
     * ComponentAvailability.reachableUnder(state.ruleset().broodWar())}, so none of BW1's 6 new
     * Brood War planets can ever be drawn into a base-game game. Runs with a full 6-player seating
     * order (12 planets drawn = the entire base-game pool) so a leaked Brood War planet would be
     * forced to appear if the filter were missing.
     */
    @Test
    void aBaseGameGameNeverDrawsABroodWarPlanet() {
        GameState state = new GameStateBuilder()
                .firstPlayer(new PlayerId("p1"))
                .turnOrder(
                        new PlayerId("p1"), new PlayerId("p2"), new PlayerId("p3"),
                        new PlayerId("p4"), new PlayerId("p5"), new PlayerId("p6"))
                .stack(new Frame.SetupFrame(SetupStep.DRAW_PLANETS))
                .build();
        assertFalse(state.ruleset().broodWar());

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);
        GameState next = Applier.applyAll(state, events);

        assertEquals(12, next.planets().size(), "a 6-player game draws the entire base-game pool");
        for (PlanetId planet : next.planets().keySet()) {
            PlanetDefId id = new PlanetDefId(planet.name());
            assertEquals(ComponentAvailability.BOTH, CATALOG.planets().get(id).availability(),
                    planet + " must be a base-game planet");
        }
    }

    /**
     * {@code RuleId.GAL_BG_010}: {@code Applier} sizes each drawn planet's {@code Depletion} vector
     * to its catalog {@code areaCount}, every area starting {@code Depletion.NONE} — the fact
     * {@code Event.PlanetsDrawn.areaCounts} exists to carry, since {@code Applier} has no {@code
     * Catalog} of its own.
     */
    @Test
    void drawnPlanetsGetADefaultUndepletedAreaVectorSizedToTheCatalog() {
        GameState state = twoPlayerStateAtStep(SetupStep.DRAW_PLANETS);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);
        GameState next = Applier.applyAll(state, events);

        for (Planet planet : next.planets().values()) {
            PlanetDef def = CATALOG.planets().get(new PlanetDefId(planet.id().name()));
            assertEquals(def.areaCount(), planet.depletion().size());
            for (Depletion depletion : planet.depletion()) {
                assertEquals(Depletion.NONE, depletion);
            }
        }
    }

    @Test
    void planetDrawConsumesTheRng() {
        GameState state = twoPlayerStateAtStep(SetupStep.DRAW_PLANETS);

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        Event.PlanetsDrawn drawn = assertInstanceOf(Event.PlanetsDrawn.class, events.get(0));
        assertNotEquals(state.rng(), drawn.rngAfter().orElseThrow());
    }

    @Test
    void planetDrawIsDeterministicGivenTheSameState() {
        GameState state = twoPlayerStateAtStep(SetupStep.DRAW_PLANETS);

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
