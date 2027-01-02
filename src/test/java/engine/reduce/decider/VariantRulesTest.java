package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.ReduceResult;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.EventCardDef;
import engine.catalog.EventCardKind;
import engine.catalog.Faction;
import engine.catalog.Side;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.BuildOrderQuery;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.RegroupingQuery;
import engine.query.RoundQuery;
import engine.query.SetupQuery;
import engine.query.VariantQuery;
import engine.query.WinQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.InstallationId;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.catalog.ResourceType;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Ruleset;

import engine.state.SetupStep;
import engine.state.UnitId;
import engine.state.Variant;
import engine.state.VictoryResolution;
import engine.state.WorkerPool;
import engine.view.EventRedactor;
import engine.view.RedactedEvent;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * Every {@code VAR-*} option, rule by rule. Seats are named the way a real game names them
 * ("player1"), never after the faction sitting there. {@code VariantPlayoutTest} plays whole games.
 */
class VariantRulesTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final Engine ENGINE = new EngineImpl(CATALOG);
    private static final PlanetId PRIDEWATER = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final PlanetId TARSONIS = new PlanetId(CatalogFixtures.TARSONIS.name());
    private static final List<PlayerId> P = seats(6);
    private static final PlayerId P1 = P.get(0);
    private static final PlayerId P2 = P.get(1);
    private static final PlayerId P3 = P.get(2);
    private static final PlayerId P4 = P.get(3);

    // -- Which options go together --

    @Test
    void illegalCombinationsAreRefusedBeforeAGameExists() {
        assertEquals(RuleId.VAR_BW_210, violation(true, 2, Variant.SURVIVAL, Variant.LARGER_GALAXY));
        assertEquals(RuleId.VAR_BW_150, violation(false, 2, Variant.NO_LEADERSHIP_CARDS));
        assertEquals(RuleId.VAR_BG_050, violation(true, 3, Variant.TEAM_PLAY));
        assertEquals(Optional.empty(), new Ruleset(false,
                HashTreePSet.from(List.of(Variant.TEAM_PLAY, Variant.GALACTIC_CONQUEST))).violation(4), "VAR-BG-040");
        assertThrows(IllegalArgumentException.class, () -> newGame(3, true, 1, Variant.TEAM_PLAY));
    }

    // -- Setup options --

    /** {@code RuleId.VAR_BW_160}: nobody chooses, and the deal is visible before anybody has sent a command. */
    @Test
    void randomizedFactionsAreDealtBeforeTheFirstCommand() {
        GameState fresh = newGame(4, true, 7, Variant.RANDOMIZED_FACTIONS);
        Set<Faction> dealt = new HashSet<>();
        ENGINE.viewFor(fresh, P1).state().players().values().forEach(player -> dealt.add(player.faction()));

        assertEquals(4, dealt.size());
        for (PlayerId seat : fresh.flow().turnOrder()) {
            List<Command> legal = ENGINE.legalCommands(fresh, seat);
            assertFalse(legal.isEmpty(), "everybody chooses a Leadership card at once");
            assertTrue(legal.stream().allMatch(Command.ChooseLeadershipCard.class::isInstance));
        }
        Set<Faction> otherSeed = new HashSet<>();
        ENGINE.viewFor(newGame(1, true, 8, Variant.RANDOMIZED_FACTIONS), P1)
                .state().players().values().forEach(player -> otherSeed.add(player.faction()));
        assertEquals(1, otherSeed.size());
    }

    /** {@code RuleId.VAR_BG_060}: Team Play assigns factions at random too, base game included. */
    @Test
    void teamPlayDealsFactions() {
        GameState opened = Decider.opened(newGame(4, false, 3, Variant.TEAM_PLAY), CATALOG);

        assertEquals(4, opened.players().values().stream().map(Player::faction).distinct().count());
        assertEquals(SetupStep.PLACE_PLANETS_ROUND_1, setup(opened).step());
    }

    /** {@code RuleId.VAR_BG_170}: teams choose in the normal order, and stay who they were. */
    @Test
    void teamsCanChooseTheirFactions() {
        GameState opened = Decider.opened(
                newGame(4, false, 3, Variant.TEAM_PLAY, Variant.TEAMS_CHOOSE_FACTIONS), CATALOG);
        assertEquals(SetupStep.CHOOSE_FACTIONS, setup(opened).step());

        // Raynor and Mengsk are both Terran, and go to teammates.
        List<Faction> wanted = List.of(Faction.RAYNOR, Faction.ALDARIS, Faction.MENGSK, Faction.KERRIGAN);
        List<PlayerId> order = List.copyOf(RoundQuery.seatingOrder(opened));
        GameState state = opened;
        for (int i = 0; i < order.size(); i++) {
            assertEquals(Optional.of(order.get(i)), SetupQuery.currentFactionChooser(state));
            state = reduced(state, new Command.ChooseFaction(order.get(i), wanted.get(i)));
        }

        assertEquals(SetupStep.PLACE_PLANETS_ROUND_1, setup(state).step());
        for (int i = 0; i < order.size(); i++) {
            assertEquals(wanted.get(i), state.players().get(order.get(i)).faction());
        }
        assertTrue(VariantQuery.areTeammates(state, order.get(0), order.get(2)));
        assertTrue(VariantQuery.areTeammates(state, order.get(1), order.get(3)));
    }

    /** {@code RuleId.VAR_BG_170}: nothing to choose without teams, or where the factions are dealt anyway. */
    @Test
    void choosingTeamsNeedTeamPlayAndNoRandomizedFactions() {
        assertEquals(RuleId.VAR_BG_170, violation(true, 4, Variant.TEAMS_CHOOSE_FACTIONS));
        assertEquals(RuleId.VAR_BG_170, violation(true, 4,
                Variant.TEAM_PLAY, Variant.TEAMS_CHOOSE_FACTIONS, Variant.RANDOMIZED_FACTIONS));
        assertEquals(Optional.empty(), new Ruleset(true, HashTreePSet.from(List.of(Variant.TEAM_PLAY,
                Variant.TEAMS_CHOOSE_FACTIONS, Variant.SURVIVAL, Variant.AI_FACTIONS_LAST, Variant.UNDO))).violation(6));
    }

    /** {@code RuleId.VAR_BW_180}: three planets to choose from, two placed, the third goes back to the box. */
    @Test
    void moreStartingPlanetTokensDealsThreeAndPlacesTwo() {
        GameState dealt = playUntil(newGame(3, true, 5, Variant.MORE_STARTING_PLANET_TOKENS),
                state -> setupStep(state) == SetupStep.PLACE_PLANETS_ROUND_1);
        assertEquals(9, dealt.planets().size());

        GameState placed = playUntil(dealt, state -> setupStep(state) != SetupStep.PLACE_PLANETS_ROUND_1
                && setupStep(state) != SetupStep.PLACE_PLANETS_ROUND_2);
        assertEquals(6, placed.planets().size());
        assertTrue(placed.planets().values().stream().allMatch(planet -> planet.inPlayerHand().isEmpty()));
        assertOneStartingBaseEach(placed);
    }

    /** {@code RuleId.VAR_BW_185}: the third planets go down clockwise from the first player, one base each in all. */
    @Test
    void largerGalaxyPlacesAThirdPlanetEach() {
        GameState state = newGame(3, true, 5, Variant.LARGER_GALAXY);
        List<PlayerId> placers = new ArrayList<>();
        while (setupStep(state) != SetupStep.PLACE_Z_AXIS_ROUTES
                && setupStep(state) != SetupStep.PLACE_STARTING_FORCES) {
            Command command = firstLegal(state);
            if (command instanceof Command.PlacePlanet place) {
                placers.add(place.player());
            }
            state = reduced(state, command);
        }
        PlayerId first = state.flow().firstPlayer();
        List<PlayerId> clockwise = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            clockwise.add(P.get((P.indexOf(first) + i) % 3));
        }
        List<PlayerId> expected = new ArrayList<>(clockwise);
        expected.addAll(clockwise.reversed());
        expected.addAll(clockwise);

        assertEquals(expected, placers);
        assertEquals(9, state.planets().size());
        assertOneStartingBaseEach(state);
    }

    /** {@code RuleId.VAR_BW_185}: the base may wait for the third planet, but no longer. */
    @Test
    void largerGalaxyMakesTheBaseMandatoryOnTheThirdPlanetOnly() {
        for (SetupStep step : List.of(
                SetupStep.PLACE_PLANETS_ROUND_1, SetupStep.PLACE_PLANETS_ROUND_2, SetupStep.PLACE_PLANETS_ROUND_3)) {
            GameState state = game(true, Variant.LARGER_GALAXY)
                    .player(player(P1, Faction.OVERMIND, 0))
                    .planet(PRIDEWATER, 3)
                    .stack(new Frame.SetupFrame(step, Optional.of(new Frame.PendingBaseDecision(P1, PRIDEWATER))))
                    .build();
            boolean mayDecline = Decider.decide(state, CATALOG, new Command.DeclineBasePlacement(P1))
                    instanceof Decider.DecideOutcome.Decided;
            assertEquals(step != SetupStep.PLACE_PLANETS_ROUND_3, mayDecline, step.name());
        }
    }

    /** {@code RuleId.VAR_BW_185}: 25 points to win, and no special-victory Leadership card on offer. */
    @Test
    void largerGalaxyRaisesTheThresholdAndDropsTheSpecialVictoryCard() {
        GameState state = playUntil(newGame(2, true, 9, Variant.LARGER_GALAXY),
                s -> setupStep(s) == SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS);
        for (PlayerId seat : List.of(P1, P2)) {
            List<LeadershipCardId> offered = ENGINE.legalCommands(state, seat).stream()
                    .map(command -> ((Command.ChooseLeadershipCard) command).card()).toList();
            assertFalse(offered.isEmpty());
            assertTrue(offered.stream().noneMatch(card -> CATALOG.leadershipCards().get(card).specialVictoryTrait()));
        }
        assertEquals(25, WinQuery.normalVictoryThreshold(state, CATALOG, P1));
    }

    /**
     * {@code RuleId.VAR_BW_190}: everybody starts with his special-victory card, three named Event
     * cards are gone, and one fewer random card leaves each of the first two stages.
     */
    @Test
    void withoutLeadershipCardsEverybodyHoldsHisSpecialVictoryCard() {
        GameState normal = playUntil(newGame(2, true, 4), s -> !s.eventDeck().isEmpty());
        GameState state = playUntil(newGame(2, true, 4, Variant.NO_LEADERSHIP_CARDS),
                s -> setupStep(s) == SetupStep.PLACE_PLANETS_ROUND_1);

        for (Player player : state.players().values()) {
            assertEquals(1, player.chosenLeadershipCards().size());
            assertTrue(CATALOG.leadershipCards().get(player.chosenLeadershipCards().iterator().next())
                    .specialVictoryTrait());
        }
        Set<String> names = new HashSet<>();
        state.eventDeck().forEach(card -> names.add(CATALOG.eventCards().get(card).printedName()));
        for (String removed : List.of("Subtle Planning", "Heroic Strategy", "Inspiring Leadership")) {
            assertFalse(names.contains(removed), removed);
        }
        assertEquals(normal.eventDeck().size() - 1, state.eventDeck().size(),
                "stages I and II lose a named card instead of a random one; stage III only the named one");
        assertFalse(LeadershipChoiceQuery.needsChoiceThisRegroupingPhase(state, CATALOG));
    }

    // -- Disposable Special Orders --

    /** {@code RuleId.VAR_BW_170}: a full pool no longer stops the order, and the token never comes back. */
    @Test
    void aSpecialOrderMayBeExecutedAtTheCostOfItsToken() {
        OrderId gold = new OrderId(P1, OrderType.BUILD, true, 0);
        GameState state = executing(gold, Variant.DISPOSABLE_SPECIAL_ORDERS);
        assertInstanceOf(Rejection.SpecialOrderPoolExhausted.class,
                refusal(state, new Command.ExecuteOrder(P1, gold)));
        Command execute = new Command.ExecuteOrderRemovingToken(P1, gold);
        assertTrue(ENGINE.legalCommands(state, P1).contains(execute));

        List<Event> events = decided(state, execute);
        assertEquals(new Event.SpecialOrderTokenRemoved(gold), events.get(0));
        assertTrue(events.contains(new Event.OrderReturned(gold, PRIDEWATER, false)), "not into the pool");
        GameState after = Applier.applyAll(state, events);
        assertEquals(1, after.players().get(P1).lostComponents().specialOrders().get(OrderType.BUILD));
        assertTrue(after.players().get(P1).specialOrderPool().isEmpty());

        GameState planning = game(true, Variant.DISPOSABLE_SPECIAL_ORDERS)
                .player(after.players().get(P1)).player(player(P2, Faction.RAYNOR, 0))
                .planet(PRIDEWATER, 3).base(new BaseId(P1, 0), PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(P1, P2)))).build();
        assertEquals(new Rejection.OrderTypeExhausted(OrderType.BUILD, RuleId.PLAN_BG_015),
                refusal(planning, new Command.PlaceOrder(P1, OrderType.BUILD, PRIDEWATER, true)));
    }

    @Test
    void aTokenIsOnlyRemovableWithTheOptionAndWhenItWouldGoToThePool() {
        OrderId gold = new OrderId(P1, OrderType.BUILD, true, 0);
        OrderId ordinary = new OrderId(P1, OrderType.BUILD, false, 0);
        assertEquals(new Rejection.SpecialOrderTokenNotRemovable(gold, RuleId.VAR_BW_170),
                refusal(executing(gold), new Command.ExecuteOrderRemovingToken(P1, gold)));
        assertEquals(new Rejection.SpecialOrderTokenNotRemovable(ordinary, RuleId.VAR_BW_170),
                refusal(executing(ordinary, Variant.DISPOSABLE_SPECIAL_ORDERS),
                        new Command.ExecuteOrderRemovingToken(P1, ordinary)));
    }

    // -- Galactic Conquest --

    /** {@code RuleId.VAR_BG_020}. */
    @Test
    void galacticConquestSetsTheEndDrawsNearAside() {
        GameState state = playUntil(newGame(2, false, 4, Variant.GALACTIC_CONQUEST), s -> !s.eventDeck().isEmpty());

        assertTrue(state.eventDeck().stream()
                .noneMatch(card -> CATALOG.eventCards().get(card).kind() == EventCardKind.END_DRAWS_NEAR));
    }

    /** {@code RuleId.VAR_BG_010}: no conquest points are gained, and points won't win. */
    @Test
    void galacticConquestGivesNoConquestPointsAndIsWonByEliminationOnly() {
        List<Event> events = regroup(game(true, Variant.GALACTIC_CONQUEST)
                .player(player(P1, Faction.OVERMIND, 99)).player(player(P2, Faction.RAYNOR, 0)));

        assertTrue(events.stream().noneMatch(Event.ConquestPointsGained.class::isInstance));
        assertTrue(events.stream().noneMatch(Event.GameEnded.class::isInstance));
    }

    /** {@code RuleId.VAR_BG_030}: an empty Event deck is rebuilt from the discarded Stage III cards. */
    @Test
    void galacticConquestRebuildsTheEventDeckFromDiscardedStageThreeCards() {
        List<EventCardId> stageThree = CATALOG.eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().stage() == Stage.III)
                .map(Map.Entry::getKey).limit(3).toList();
        EventCardId stageOne = CATALOG.eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().stage() == Stage.I)
                .map(Map.Entry::getKey).findFirst().orElseThrow();
        GameStateBuilder builder = game(false, Variant.GALACTIC_CONQUEST)
                .eventCard(stageOne, new EventCardLocation.Discarded());
        assertTrue(VariantDecider.rebuildEventDeck(builder.build(), CATALOG).isEmpty(), "no Stage III card yet");
        stageThree.forEach(card -> builder.eventCard(card, new EventCardLocation.Discarded()));
        GameState state = builder.build();

        GameState rebuilt = Applier.applyAll(state, VariantDecider.rebuildEventDeck(state, CATALOG));

        assertEquals(Set.copyOf(stageThree), Set.copyOf(rebuilt.eventDeck()));
        assertEquals(Set.of(stageOne), rebuilt.eventCards().keySet());
        assertFalse(rebuilt.rng().equals(state.rng()));
        assertEquals(rebuilt, roundTrip(rebuilt));
    }

    // -- Survival --

    /** {@code RuleId.VAR_BW_200}: units alone keep nobody in the game, and his pieces leave the board. */
    @Test
    void survivalEliminatesAPlayerWithHisLastBase() {
        GameState before = game(true, Variant.SURVIVAL)
                .turnOrder(P1, P2, P3)
                .player(player(P1, Faction.OVERMIND, 0)).player(player(P2, Faction.RAYNOR, 0))
                .player(player(P3, Faction.TASSADAR, 0))
                .planet(PRIDEWATER, 3).planet(TARSONIS, 3)
                .base(new BaseId(P1, 0), PRIDEWATER, 0)
                .base(new BaseId(P2, 0), PRIDEWATER, 1).base(new BaseId(P3, 0), PRIDEWATER, 2)
                .unit(marine(P2), TARSONIS, 0).unit(zergling(P1), PRIDEWATER, 1)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS)).build();

        List<Event> events = RegroupingDecider.resolveSteps1Through7(before, CATALOG);
        GameState after = Applier.applyAll(before, events);

        assertTrue(events.contains(new Event.PlayerEliminated(P2)));
        assertTrue(after.players().get(P2).eliminated());
        assertFalse(after.units().containsKey(marine(P2)));
        assertEquals(1, after.players().get(P2).lostComponents().bases());
    }

    /** {@code RuleId.VAR_BW_200}: a destroyed base can't be built again, so the limit shrinks. */
    @Test
    void survivalLosesDestroyedBasesForGood() {
        GameState state = game(true, Variant.SURVIVAL).player(player(P1, Faction.OVERMIND, 0))
                .planet(PRIDEWATER, 3).base(new BaseId(P1, 0), PRIDEWATER, 0).build();
        GameState normal = game(true).player(player(P1, Faction.OVERMIND, 0))
                .planet(PRIDEWATER, 3).base(new BaseId(P1, 0), PRIDEWATER, 0).build();
        Event destroyed = new Event.BaseDestroyed(P1, new BaseId(P1, 0));

        assertEquals(baseLimit(state) - 1, baseLimit(Applier.apply(state, destroyed)));
        assertEquals(baseLimit(normal), baseLimit(Applier.apply(normal, destroyed)));
    }

    /** {@code RuleId.VAR_BW_205}: three bases for the entire game, so a lost one still counts as built. */
    @Test
    void fasterSurvivalAllowsThreeBasesInTheEntireGame() {
        OrderId order = new OrderId(P1, OrderType.BUILD, false, 0);
        PlanetId second = new PlanetId("second");
        PlanetId third = new PlanetId("third");
        GameStateBuilder builder = game(true, Variant.SURVIVAL, Variant.FASTER_SURVIVAL)
                .turnOrder(P1, P2)
                .player(player(P1, Faction.OVERMIND, 0)).player(player(P2, Faction.RAYNOR, 0))
                .planet(PRIDEWATER, 3).planet(TARSONIS, 3).planet(second, 1).planet(third, 1)
                .base(new BaseId(P2, 0), TARSONIS, 0)
                .base(new BaseId(P1, 0), TARSONIS, 1).base(new BaseId(P1, 1), second, 0)
                .unit(zergling(P1), PRIDEWATER, 0)
                .stack(new Frame.BuildFrame(BuildStep.BASE, order, PRIDEWATER, 0, false, false, false, false,
                        HashTreePSet.empty()), new Frame.ExecutionFrame(P1, Optional.of(order)))
                .order(order, PRIDEWATER);
        GameState twoBases = builder.build();
        GameState threeBases = builder.base(new BaseId(P1, 2), third, 0).build();
        Command build = new Command.BuildBase(P1, order, 0, new Payment(Map.of(), Map.of()), false);

        assertEquals(3, baseLimit(twoBases));
        assertFalse(refusal(twoBases, build) instanceof Rejection.BaseComponentLimitExceeded, "the third is allowed");
        assertEquals(new Rejection.BaseComponentLimitExceeded(3, RuleId.UNIT_BG_050), refusal(threeBases, build));
        GameState oneLost = Applier.apply(threeBases, new Event.BaseDestroyed(P1, new BaseId(P1, 2)));
        assertEquals(new Rejection.BaseComponentLimitExceeded(2, RuleId.UNIT_BG_050), refusal(oneLost, build));
    }

    /** {@code RuleId.VAR_BW_205}: it shortens Survival and nothing else. */
    @Test
    void fasterSurvivalNeedsSurvival() {
        assertEquals(RuleId.VAR_BW_205, violation(true, 3, Variant.FASTER_SURVIVAL));
        assertEquals(RuleId.VAR_BW_205, violation(true, 3, Variant.FASTER_SURVIVAL, Variant.GALACTIC_CONQUEST));
        assertEquals(RuleId.SCEN_BW_090, violation(true, 3, Variant.TRUMP_CARD, Variant.FASTER_SURVIVAL));
        assertEquals(Optional.empty(), new Ruleset(true, HashTreePSet.from(List.of(
                Variant.SURVIVAL, Variant.FASTER_SURVIVAL, Variant.TEAM_PLAY, Variant.UNDO))).violation(4));
    }

    /** {@code RuleId.VAR_BW_200}: conquest points become resource tokens, which hold up the end of the round. */
    @Test
    void survivalOwesResourceTokensInsteadOfConquestPoints() {
        GameState state = game(true, Variant.SURVIVAL)
                .player(player(P1, Faction.OVERMIND, 0)).player(player(P2, Faction.RAYNOR, 0))
                .planet(PRIDEWATER, 3)
                .base(new BaseId(P1, 0), PRIDEWATER, 0).base(new BaseId(P2, 0), PRIDEWATER, 1)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS)).build();
        assertEquals(List.of(new Event.ResourceTokensOwed(P1, 2)), VariantDecider.conquestPoints(state, P1, 2));
        GameState owed = Applier.applyAll(Applier.applyAll(state, VariantDecider.conquestPoints(state, P1, 2)),
                VariantDecider.conquestPoints(state, P1, 1));
        assertTrue(RegroupingDecider.resolveStepConclusions(owed, CATALOG).isEmpty(), "the round waits");
        assertEquals(4, ENGINE.legalCommands(owed, P1).stream()
                .filter(Command.TakeOwedResourceTokens.class::isInstance).count());

        assertEquals(new Rejection.InvalidResourceTokenChoice(RuleId.VAR_BW_200),
                refusal(owed, new Command.TakeOwedResourceTokens(P1, Map.of(ResourceType.GAS, 2))));
        assertEquals(new Rejection.InvalidResourceTokenChoice(RuleId.VAR_BW_200), refusal(owed,
                new Command.TakeOwedResourceTokens(P1, Map.of(ResourceType.GAS, 4, ResourceType.MINERAL, -1))));
        assertEquals(new Rejection.NoResourceTokenChoicePending(P2, RuleId.VAR_BW_200),
                refusal(owed, new Command.TakeOwedResourceTokens(P2, Map.of(ResourceType.GAS, 1))));
        assertEquals(owed, roundTrip(owed));

        GameState taken = reduced(owed, new Command.TakeOwedResourceTokens(
                P1, Map.of(ResourceType.GAS, 1, ResourceType.MINERAL, 2)));
        assertEquals(1, taken.players().get(P1).resourceTokens().get(ResourceType.GAS));
        assertEquals(2, taken.players().get(P1).resourceTokens().get(ResourceType.MINERAL));
        assertInstanceOf(Frame.PlanningFrame.class, taken.flow().stack().get(0), "and then goes on");
    }

    /** {@code RuleId.VAR_BW_200}: should everybody left lose his last base at one stroke, they share the win. */
    @Test
    void survivalEndsWhenTheLastPlayersFallTogether() {
        GameStateBuilder board = game(true, Variant.SURVIVAL)
                .player(player(P1, Faction.OVERMIND, 0)).player(player(P2, Faction.RAYNOR, 0)).planet(PRIDEWATER, 3);
        GameState after = board.build();
        GameState before = board.base(new BaseId(P1, 0), PRIDEWATER, 0).base(new BaseId(P2, 0), PRIDEWATER, 1).build();

        assertEquals(List.of(new Event.GameEnded(
                        new VictoryResolution.Elimination(P1), HashTreePSet.from(List.of(P1, P2)))),
                Decider.resolveEliminationAgainst(before, after));
    }

    // -- Team Play --

    /** {@code RuleId.VAR_BG_080}: a teammate's area may not be entered; an opponent's may be attacked. */
    @Test
    void teammatesAreNeitherAttackedNorJoined() {
        OrderId order = new OrderId(P1, OrderType.MOBILIZE, false, 0);
        for (PlayerId holder : List.of(P2, P3)) {
            GameState state = teams(0, 0, 0, 0)
                    .planet(PRIDEWATER, 3).planet(TARSONIS, 3)
                    .unit(zergling(P1), PRIDEWATER, 0)
                    .base(new BaseId(holder, 0), PRIDEWATER, 1)
                    .unit(marine(holder), PRIDEWATER, 2)
                    .order(order, PRIDEWATER)
                    .stack(new Frame.MobilizeFrame(order, PRIDEWATER), new Frame.ExecutionFrame(P1, Optional.of(order)))
                    .build();
            for (int area : List.of(1, 2)) {
                Decider.DecideOutcome outcome =
                        Decider.decide(state, CATALOG, new Command.MoveUnit(P1, order, zergling(P1), area));
                if (holder.equals(P3)) {
                    assertEquals(new Decider.DecideOutcome.Refused(
                            new Rejection.AreaHeldByTeammate(PRIDEWATER, area, RuleId.VAR_BG_080)), outcome);
                } else {
                    assertInstanceOf(Decider.DecideOutcome.Decided.class, outcome);
                }
            }
        }
    }

    /** {@code RuleId.VAR_BG_090}: a teammate's area is an enemy area; {@code RuleId.VAR_BG_100}: and nobody else's. */
    @Test
    void aTeammatesAreasAreEnemyAreas() {
        GameState state = teams(0, 0, 0, 0).planet(PRIDEWATER, 3)
                .base(new BaseId(P1, 0), PRIDEWATER, 0).base(new BaseId(P3, 0), PRIDEWATER, 1).build();

        assertTrue(ConstructionQuery.isEnemyArea(state, P1, PRIDEWATER, 1));
        assertFalse(RegroupingQuery.controlsArea(state, P1, PRIDEWATER, 1));
    }

    /** {@code RuleId.VAR_BG_140}: 30 together, whoever holds them; the whole team wins. */
    @Test
    void aTeamWinsWithThirtyCombinedConquestPoints() {
        assertTrue(ended(regroup(teams(14, 28, 15, 0))).isEmpty(), "29 and 28 are not enough");

        Event.GameEnded ended = ended(regroup(teams(12, 16, 18, 13))).orElseThrow();
        assertEquals(Set.of(P1, P3), Set.copyOf(ended.winners()));
        VictoryResolution.Normal normal = assertInstanceOf(VictoryResolution.Normal.class, ended.resolution());
        assertEquals(Set.of(P1, P3), Set.copyOf(normal.crossers()));
        assertEquals(30, normal.thresholds().get(P2));
        assertEquals(30, normal.tiebreak().standings().get(P1).conquestPoints());
    }

    /** {@code RuleId.VAR_BG_140}: 40 against Aldaris' team, which itself still needs 30. */
    @Test
    void aldarisRaisesTheOtherTeamsThresholdToForty() {
        GameState state = teams(Faction.ALDARIS, 0, 0, 0, 0).build();

        assertEquals(List.of(30, 40, 30, 40),
                P.subList(0, 4).stream().map(seat -> WinQuery.normalVictoryThreshold(state, CATALOG, seat)).toList());
        assertEquals(Set.of(P1, P3), Set.copyOf(WinQuery.resolveEndGameVictory(state, CATALOG, 2).winners()),
                "VAR-BG-120");
    }

    /** {@code RuleId.VAR_BG_110}/{@code RuleId.VAR_BG_120}: teams are compared by what both members have. */
    @Test
    void teamTiebreaksCombineBothMembers() {
        GameState state = teams(9, 10, 8, 6).build();

        assertEquals(Set.of(P1, P3), Set.copyOf(WinQuery.resolveEndGameVictory(state, CATALOG, 2).winners()));
        assertEquals(Set.of(P1, P3), Set.copyOf(WinQuery.resolveSpecialVictory(
                state, CATALOG, HashTreePSet.from(List.of(P1, P2))).winners()));
        assertEquals(Set.of(P2, P4), Set.copyOf(WinQuery.resolveSpecialVictory(
                state, CATALOG, HashTreePSet.singleton(P4)).winners()), "either member's objective is enough");
    }

    /** {@code RuleId.VAR_BG_130}, and {@code RuleId.VAR_BG_040}: Galactic Conquest in teams ends the same way. The last team standing wins, its eliminated member included. */
    @Test
    void theLastTeamStandingWinsTogether() {
        GameState before = Applier.apply(teams(0, 0, 0, 0).planet(PRIDEWATER, 3)
                .base(new BaseId(P1, 0), PRIDEWATER, 0)
                .base(new BaseId(P2, 0), PRIDEWATER, 1).base(new BaseId(P4, 0), PRIDEWATER, 2).build(),
                new Event.PlayerEliminated(P3));
        GameState oneLeft = Applier.apply(before, new Event.BaseDestroyed(P2, new BaseId(P2, 0)));
        assertEquals(List.of(new Event.PlayerEliminated(P2)), Decider.resolveEliminationAgainst(before, oneLeft));

        GameState out = Applier.apply(oneLeft, new Event.PlayerEliminated(P2));
        GameState noneLeft = Applier.apply(out, new Event.BaseDestroyed(P4, new BaseId(P4, 0)));
        assertEquals(List.of(new Event.PlayerEliminated(P4), new Event.GameEnded(
                        new VictoryResolution.Elimination(P1), HashTreePSet.from(List.of(P1, P3)))),
                Decider.resolveEliminationAgainst(out, noneLeft));
    }

    /** {@code RuleId.VAR_BG_070}: with six players, teammates sit three seats apart. */
    @Test
    void sixPlayersFormThreeTeams() {
        GameState state = newGame(6, true, 2, Variant.TEAM_PLAY);

        assertEquals(List.of(P.get(1), P.get(4)), VariantQuery.teamOf(state, P.get(4)));
        assertFalse(VariantQuery.areTeammates(state, P1, P3));
    }

    // -- Found while building the options --

    /** {@code RuleId.WIN_BG_110}/{@code RuleId.WIN_BG_120}: Aldaris is a faction, whatever his seat is called. */
    @Test
    void aldarisIsFoundByFactionNotBySeatName() {
        GameState state = game(false).player(player(P1, Faction.OVERMIND, 14)).player(player(P2, Faction.ALDARIS, 1))
                .build();

        assertEquals(20, WinQuery.normalVictoryThreshold(state, CATALOG, P1));
        assertEquals(15, WinQuery.normalVictoryThreshold(state, CATALOG, P2));
        assertEquals(Set.of(P2), Set.copyOf(WinQuery.resolveEndGameVictory(state, CATALOG, 2).winners()));
    }

    /** (Storage Facilities) The roster the Regrouping Phase opens with has to reach the frame. */
    @Test
    void theRegroupingPhaseOpensWithItsResourceTokenRoster() {
        GameState state = game(true).stack(new Frame.ExecutionFrame(P1, Optional.empty())).build();

        GameState began = Applier.apply(state, new Event.RegroupingPhaseBegan(
                TreePVector.empty(), TreePVector.singleton(P1)));

        assertEquals(Set.of(P1), Set.copyOf(
                ((Frame.RegroupingFrame) began.flow().stack().get(0)).pendingResourceTokenChoices()));
    }

    /** {@code RuleId.REGR_BG_140}: a card Accelerated Progress drew may be passed up; "The End Draws Near" may not. */
    @Test
    void aDrawnEventCardMayBePassedUp() {
        for (Map.Entry<EventCardId, EventCardDef> entry : CATALOG.eventCards().entrySet()) {
            boolean endDrawsNear = entry.getValue().kind() == EventCardKind.END_DRAWS_NEAR;
            if (!endDrawsNear && !entry.getValue().printedName().equals("Flagship")) {
                continue;
            }
            GameState state = game(false).player(player(P1, Faction.OVERMIND, 0)).player(player(P2, Faction.RAYNOR, 0))
                    .planet(PRIDEWATER, 3)
                    .base(new BaseId(P1, 0), PRIDEWATER, 0).base(new BaseId(P2, 0), PRIDEWATER, 1)
                    .eventCard(entry.getKey(), new EventCardLocation.DrawnForImmediateExecution(P1))
                    .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS)).build();
            Command decline = new Command.DeclineEventCards(P1);
            if (endDrawsNear) {
                assertInstanceOf(Rejection.RecursiveEventCardResolutionMustBeResolvedFirst.class,
                        refusal(state, decline));
            } else {
                assertEquals(new EventCardLocation.Discarded(),
                        reduced(state, decline).eventCards().get(entry.getKey()).location());
            }
        }
    }

    // -- Applier folds not reached above --

    @Test
    void anEliminatedPlayersPiecesLeaveTheBoard() {
        InstallationId installation = new InstallationId(
                P2, CATALOG.installations().keySet().iterator().next(), 0);
        GameState state = Applier.apply(game(true, Variant.SURVIVAL)
                .player(player(P1, Faction.OVERMIND, 0)).player(player(P2, Faction.RAYNOR, 0))
                .planet(PRIDEWATER, 3).planet(TARSONIS, 3)
                .unit(marine(P2), PRIDEWATER, 0).unit(zergling(P1), TARSONIS, 0)
                .installation(installation, PRIDEWATER, 1).build(), new Event.PlayerEliminated(P2));

        List<Event> events = VariantDecider.removeEliminatedPlayersPieces(state);
        GameState after = Applier.applyAll(state, events);

        assertEquals(Set.of(zergling(P1)), after.units().keySet());
        assertTrue(after.installations().isEmpty());
        assertTrue(VariantDecider.removeEliminatedPlayersPieces(after).isEmpty(), "once is enough");
        assertInstanceOf(RedactedEvent.EliminatedPlayerPiecesRemoved.class,
                EventRedactor.redact(events.get(0), P1));
    }

    /** {@code RuleId.VAR_BG_095}: a team may not have a base in every area of a planet, except in Brood War. */
    @Test
    void aTeamMayNotHaveABaseInEveryAreaOfAPlanet() {
        PlanetId abaddon = new PlanetId(CatalogFixtures.ABADDON.name());
        Command build = new Command.BuildBase(P3, BUILD_P3, 1, payment(P3, 2), false);

        assertEquals(new Rejection.TeamWouldHoldEveryArea(abaddon, RuleId.VAR_BG_095),
                refusal(teamBuildingBase(abaddon, 2, P1, false), build));
        for (GameState allowed : List.of(teamBuildingBase(abaddon, 2, P2, false),
                teamBuildingBase(abaddon, 2, P1, true), teamBuildingBase(TARSONIS, 3, P1, false))) {
            assertInstanceOf(Event.BaseBuilt.class, decided(allowed, build).get(0));
        }
    }

    private static Payment payment(PlayerId player, int minerals) {
        return new Payment(Map.of(new ResourceCardId.PermanentResourceId(player, 0), minerals));
    }

    private static final OrderId BUILD_P3 = new OrderId(P3, OrderType.BUILD, false, 0);

    /** player3, teamed with player1, may build a base in area 1 of {@code planet}; area 0 holds one of {@code other}. */
    private static GameState teamBuildingBase(PlanetId planet, int areas, PlayerId other, boolean broodWar) {
        return teams(0, 0, 0, 0).broodWar(broodWar)
                .planet(planet, areas)
                .base(new BaseId(other, 0), planet, 0)
                .unit(new UnitId(P3, CatalogFixtures.PROTOSS_ZEALOT, 0), planet, 1)
                .order(BUILD_P3, planet)
                .stack(new Frame.BuildFrame(BuildStep.BASE, BUILD_P3, planet, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(P3, Optional.of(BUILD_P3)))
                .build();
    }

    /** {@code RuleId.VAR_BW_200}, the official FAQ: in Survival a controlled area is enough to build transports. */
    @Test
    void survivalBuildsTransportsWithoutABase() {
        OrderId order = new OrderId(P1, OrderType.BUILD, false, 0);
        Command build = new Command.BuildTransport(P1, order, new RouteId(0), payment(P1, 1), false);

        GameState survival = buildingWithoutABase(order, zergling(P1), Variant.SURVIVAL);
        assertEquals(Optional.of(BuildStep.UNITS),
                BuildOrderQuery.firstReachableStep(survival, CATALOG, P1, PRIDEWATER));
        assertInstanceOf(Event.TransportBuilt.class, decided(survival, build).get(0));
        assertEquals(new Rejection.NoFriendlyBase(PRIDEWATER, RuleId.BLD_BG_040),
                refusal(survival, new Command.BuildWorkers(P1, order, 1, payment(P1, 1), false)));
        assertEquals(new Rejection.NoFriendlyBase(PRIDEWATER, RuleId.BLD_BG_040),
                refusal(buildingWithoutABase(order, zergling(P1)), build));
        assertEquals(new Rejection.NoFriendlyBase(PRIDEWATER, RuleId.BLD_BG_040),
                refusal(buildingWithoutABase(order, marine(P2), Variant.SURVIVAL), build));
    }

    private static GameState buildingWithoutABase(OrderId order, UnitId onThePlanet, Variant... variants) {
        return game(true, variants)
                .player(player(P1, Faction.OVERMIND, 0)).player(player(P2, Faction.RAYNOR, 0))
                .planet(PRIDEWATER, 3).planet(TARSONIS, 3)
                .base(new BaseId(P1, 0), TARSONIS, 0)
                .route(new RouteId(0), new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .unit(onThePlanet, PRIDEWATER, 0)
                .order(order, PRIDEWATER)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(P1, Optional.of(order)))
                .build();
    }

    // -- Helpers --

    private static List<PlayerId> seats(int count) {
        List<PlayerId> seats = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            seats.add(new PlayerId("player" + i));
        }
        return seats;
    }

    private static RuleId violation(boolean broodWar, int players, Variant... variants) {
        return new Ruleset(broodWar, HashTreePSet.from(List.of(variants))).violation(players).orElseThrow().rule();
    }

    private static GameState newGame(int players, boolean broodWar, long seed, Variant... variants) {
        return GameState.newGame(TreePVector.from(seats(players)),
                new Ruleset(broodWar, HashTreePSet.from(List.of(variants))), seed);
    }

    /** Two seats, player1 first. */
    private static GameStateBuilder game(boolean broodWar, Variant... variants) {
        GameStateBuilder builder = new GameStateBuilder().broodWar(broodWar).firstPlayer(P1).turnOrder(P1, P2);
        for (Variant variant : variants) {
            builder.variant(variant);
        }
        return builder;
    }

    private static GameStateBuilder teams(int... conquestPoints) {
        return teams(Faction.OVERMIND, conquestPoints);
    }

    /** Four seats in two teams, player1 playing {@code first}, with these conquest points. */
    private static GameStateBuilder teams(Faction first, int... conquestPoints) {
        GameStateBuilder builder = game(false, Variant.TEAM_PLAY).turnOrder(P1, P2, P3, P4);
        List<Faction> factions = List.of(first, Faction.RAYNOR, Faction.TASSADAR, Faction.KERRIGAN);
        for (int i = 0; i < 4; i++) {
            builder.player(player(P.get(i), factions.get(i), conquestPoints[i]));
        }
        return builder;
    }

    private static Player player(PlayerId id, Faction faction, int conquestPoints) {
        return new Player(id, faction, conquestPoints, new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false,
                HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static UnitId marine(PlayerId owner) {
        return new UnitId(owner, CatalogFixtures.TERRAN_MARINE, 0);
    }

    private static UnitId zergling(PlayerId owner) {
        return new UnitId(owner, CatalogFixtures.ZERG_ZERGLING, 0);
    }

    /** One base each, or the two that Kerrigan's Forward Planning grants. */
    private static void assertOneStartingBaseEach(GameState state) {
        for (PlayerId seat : state.flow().turnOrder()) {
            assertEquals(LeadershipChoiceQuery.grantsSecondBasePerPlanet(state, CATALOG, seat) ? 2 : 1,
                    ComponentLimitQuery.basesInPlay(state, seat));
        }
    }

    private static int baseLimit(GameState state) {
        return ComponentLimitQuery.baseComponentLimit(state, CATALOG, state.players().get(P1));
    }

    /** player1's revealed {@code order}, with no room in his Special Order Pool. */
    private static GameState executing(OrderId order, Variant... variants) {
        OrderId other = new OrderId(P2, OrderType.BUILD, false, 0);
        return game(true, variants)
                .player(player(P1, Faction.OVERMIND, 0)).player(player(P2, Faction.RAYNOR, 0))
                .planet(PRIDEWATER, 3).planet(TARSONIS, 3)
                .order(other, TARSONIS).order(order, PRIDEWATER)
                .stack(new Frame.ExecutionFrame(P1, Optional.of(order))).build();
    }

    /** The Regrouping Phase up to its victory checks, everybody holding a base worth a conquest point or not. */
    private static List<Event> regroup(GameStateBuilder builder) {
        builder.planet(PRIDEWATER, 3).stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS));
        return RegroupingDecider.resolveSteps1Through7(builder.build(), CATALOG);
    }

    private static Optional<Event.GameEnded> ended(List<Event> events) {
        return events.stream().filter(Event.GameEnded.class::isInstance).map(Event.GameEnded.class::cast).findFirst();
    }

    private static Frame.SetupFrame setup(GameState state) {
        return (Frame.SetupFrame) state.flow().stack().get(0);
    }

    private static SetupStep setupStep(GameState state) {
        return state.flow().stack().get(0) instanceof Frame.SetupFrame frame ? frame.step() : null;
    }

    private static Command firstLegal(GameState state) {
        return state.flow().turnOrder().stream()
                .flatMap(seat -> ENGINE.legalCommands(state, seat).stream()).findFirst().orElseThrow();
    }

    /** Plays the first legal command over and over until {@code reached}. */
    private static GameState playUntil(GameState start, Predicate<GameState> reached) {
        GameState state = start;
        while (!reached.test(Decider.opened(state, CATALOG))) {
            state = reduced(state, firstLegal(state));
            assertEquals(state, roundTrip(state));
        }
        return Decider.opened(state, CATALOG);
    }

    private static GameState reduced(GameState state, Command command) {
        return assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, command)).state();
    }

    private static List<Event> decided(GameState state, Command command) {
        return assertInstanceOf(Decider.DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command)).events();
    }

    private static Rejection refusal(GameState state, Command command) {
        return assertInstanceOf(Decider.DecideOutcome.Refused.class, Decider.decide(state, CATALOG, command)).rejection();
    }

    private static GameState roundTrip(GameState state) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(state);
            }
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (GameState) in.readObject();
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }
}
