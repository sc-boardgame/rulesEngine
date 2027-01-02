package engine.reduce.decider;

import static engine.UnitLossFixtures.givenUp;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.ReduceResult;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.EventCardDef;
import engine.catalog.EventCardEffect;
import engine.catalog.EventCardKind;
import engine.catalog.Faction;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.ScenarioDef;
import engine.catalog.Scenarios;
import engine.catalog.Side;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.EventCardTurnQuery;
import engine.query.GalaxyPlacementQuery;
import engine.query.GridCoordinate;
import engine.query.OrderSupplyQuery;
import engine.query.ResourcePaymentQuery;
import engine.query.ScenarioQuery;
import engine.query.SetupQuery;
import engine.query.VariantQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GuardTokenId;
import engine.state.InstallationId;
import engine.state.ModuleType;
import engine.state.NavigationRoute;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.RouteId;
import engine.state.Ruleset;
import engine.state.ScenarioGoal;
import engine.state.ScenarioItem;
import engine.state.ScenarioItemPlace;
import engine.state.SetupStep;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import engine.state.Variant;
import engine.state.VictoryResolution;
import engine.view.PlayerView;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * The scenarios, rule by rule. Each test sets a real game up and then moves pieces about with the
 * events that would have moved them. {@code ScenarioPlayoutTest} plays whole games.
 */
class ScenarioRulesTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final Engine ENGINE = new EngineImpl(CATALOG);
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");
    private static final PlanetId TARSONIS = new PlanetId("tarsonis");
    private static final PlanetId TORUS = new PlanetId("torus");
    private static final PlanetId BRAKEN = new PlanetId("braken");

    private static final PlanetId DYLAR_IV = new PlanetId("dylar_iv");
    private static final PlanetId AVERNUS_STATION = new PlanetId("avernus_station");

    /** What a player taking the first thing on offer would go back and forth between forever. */
    private static final Pattern UNDOES = Pattern.compile("Un(pair|assign|place)|Destroy");

    private static final GameState QUEST = afterSetup(Variant.QUEST_FOR_URAJ_AND_KHALIS, 4);
    private static final GameState EYE_WITH_SIX = afterSetup(Variant.EYE_OF_THE_STORM, 6);
    private static final GameState EYE_WITH_THREE = afterSetup(Variant.EYE_OF_THE_STORM, 3);
    private static final GameState DESPERATE = afterSetup(Variant.DESPERATE_ALLIANCE, 2);
    private static final GameState TRUMP = afterSetup(Variant.TRUMP_CARD, 3);
    private static final PlayerId ZERG = ScenarioQuery.UNPLAYED_OVERMIND;

    // -- Every scenario --

    @Test
    void aScenarioNeedsBroodWarTheRightNumberOfPlayersAndNothingElse() {
        Variant quest = Variant.QUEST_FOR_URAJ_AND_KHALIS;
        assertEquals(RuleId.VAR_BW_150, violation(false, 4, quest));
        assertEquals(RuleId.SCEN_BW_010, violation(true, 3, quest));
        assertEquals(RuleId.SCEN_BW_090, violation(true, 4, quest, Variant.TEAM_PLAY));
        assertThrows(IllegalArgumentException.class, () -> newGame(quest, 5));
    }

    /**
     * The printed maps ({@code RuleId.SCEN_BW_020}) are data nobody plays through the placement
     * rules, so this holds them to the same geometry: every side exists and is used once, no two
     * planets share a spot, and planets that end up side by side are linked where both have a
     * connector.
     */
    @Test
    void thePrintedMapsFitTogether() {
        for (Variant variant : Variant.values()) {
            Optional<ScenarioDef> def = Scenarios.of(variant);
            if (def.isEmpty()) {
                continue;
            }
            GameState laid = opened(variant, def.get().minPlayers());
            Set<Object> sides = new HashSet<>();
            for (NavigationRoute route : laid.routes().values()) {
                for (var end : switch (route) {
                    case NavigationRoute.NormalRoute normal -> List.of(normal.a(), normal.b());
                    case NavigationRoute.ZAxisRoute zAxis -> List.of(zAxis.majorEnd(), zAxis.minorEnd());
                }) {
                    assertTrue(sides.add(end), variant + ": two routes at " + end);
                    assertTrue(planet(end.planet()).connectorSides().contains(end.side()), variant + ": " + end);
                }
            }
            Map<PlanetId, GalaxyPlacementQuery.Placement> placements = GalaxyPlacementQuery.derivePlacements(laid);
            Map<GridCoordinate, PlanetId> at = new java.util.HashMap<>();
            placements.forEach((planet, placement) -> at.put(placement.position(), planet));
            assertEquals(def.get().planets().size(), at.size(), variant + ": a planet hangs loose or two overlap");
        }
    }

    /** {@code RuleId.SCEN_BW_020}/{@code RuleId.SCEN_BW_040}: only the scenario's factions, and its own seating. */
    @Test
    void playersChooseAmongTheScenariosFactionsAndSitInPlayOrder() {
        GameState fresh = Decider.opened(newGame(Variant.QUEST_FOR_URAJ_AND_KHALIS, 4), CATALOG);
        PlayerId chooser = fresh.flow().firstPlayer();
        assertEquals(new Rejection.FactionNotInScenario(Faction.RAYNOR, RuleId.SCEN_BW_020), assertInstanceOf(
                Decider.DecideOutcome.Refused.class, Decider.decide(
                        fresh, CATALOG, new Command.ChooseFaction(chooser, Faction.RAYNOR))).rejection());

        assertEquals(List.of(Faction.KERRIGAN, Faction.OVERMIND, Faction.TASSADAR, Faction.MENGSK),
                QUEST.flow().turnOrder().stream().map(id -> QUEST.players().get(id).faction()).toList());
        assertEquals(player(QUEST, Faction.KERRIGAN), QUEST.flow().firstPlayer());
        assertEquals(1, QUEST.flow().round(), "SCEN-BW-050");
    }

    /** {@code RuleId.SCEN_BW_070}: no Leadership card is ever chosen; only heroes' cards are handed out. */
    @Test
    void leadershipCardsAreNotUsed() {
        assertEquals(2, QUEST.players().values().stream().mapToInt(p -> p.chosenLeadershipCards().size()).sum());
        assertEquals(false, engine.query.LeadershipChoiceQuery.needsChoiceThisRegroupingPhase(QUEST, CATALOG));
    }

    // -- Items --

    /** {@code RuleId.SCEN_BW_080}: picked up during a Mobilize order, carried along, and left where the carrier dies. */
    @Test
    void anItemIsPickedUpCarriedAndDropped() {
        PlayerId overmind = player(QUEST, Faction.OVERMIND);
        ScenarioItemPlace.InArea start = (ScenarioItemPlace.InArea) QUEST.scenarioItems().get(ScenarioItem.KHALIS_CRYSTAL);
        OrderId order = new OrderId(overmind, OrderType.MOBILIZE, false, 0);
        UnitId carrier = ownUnits(QUEST, overmind).get(0);
        GameState mobilizing = Applier.apply(
                mobilizing(QUEST, order, TORUS), moved(carrier, TORUS, start.areaIndex()));
        Command pickUp = new Command.PickUpScenarioItem(overmind, order, ScenarioItem.KHALIS_CRYSTAL, carrier);
        assertTrue(ENGINE.legalCommands(mobilizing, overmind).contains(pickUp));

        UnitId elsewhere = ownUnits(QUEST, overmind).get(1);
        GameState apart = Applier.apply(mobilizing, moved(elsewhere, TORUS, (start.areaIndex() + 1) % 4));
        assertInstanceOf(Decider.DecideOutcome.Refused.class, Decider.decide(apart, CATALOG,
                new Command.PickUpScenarioItem(overmind, order, ScenarioItem.KHALIS_CRYSTAL, elsewhere)));

        GameState carried = reduced(mobilizing, pickUp);
        assertEquals(new ScenarioItemPlace.CarriedBy(carrier), carried.scenarioItems().get(ScenarioItem.KHALIS_CRYSTAL));
        assertEquals(carried, roundTrip(carried));
        assertInstanceOf(Decider.DecideOutcome.Refused.class, Decider.decide(carried, CATALOG, pickUp));

        GameState away = Applier.apply(carried, moved(carrier, TARSONIS, 2));
        assertEquals(Optional.of(new UnitLocation.InArea(TARSONIS, 2)),
                ScenarioQuery.areaOf(away, ScenarioItem.KHALIS_CRYSTAL));
        GameState dropped = reduced(away, new Command.DestroyUnit(overmind, carrier));
        assertEquals(new ScenarioItemPlace.InArea(TARSONIS, 2),
                dropped.scenarioItems().get(ScenarioItem.KHALIS_CRYSTAL));
    }

    // -- The Quest for Uraj & Khalis --

    /** {@code RuleId.SCEN_BW_200}/{@code RuleId.SCEN_BW_100}. */
    @Test
    void theQuestStartsWithItsPrintedForces() {
        PlayerId kerrigan = player(QUEST, Faction.KERRIGAN);
        PlayerId overmind = player(QUEST, Faction.OVERMIND);
        assertEquals(List.of(4, 6, 3, 4), QUEST.flow().turnOrder().stream()
                .map(id -> ownUnits(QUEST, id).size()).toList());
        assertEquals(List.of(7, 8, 7, 8), QUEST.flow().turnOrder().stream()
                .map(id -> QUEST.players().get(id).workerPool().available()).toList());
        assertEquals(4, QUEST.transports().size());
        assertEquals(ANTIGA_PRIME, QUEST.bases().get(new BaseId(kerrigan, 0)).planet());
        assertEquals(Set.of(CatalogFixtures.ZERG_INFESTED_TERRAN, CatalogFixtures.PROTOSS_DARK_TEMPLAR),
                heroes(QUEST).stream().map(unit -> unit.id().type()).collect(java.util.stream.Collectors.toSet()));
        assertEquals(TORUS, QUEST.installations()
                .get(new InstallationId(overmind, CatalogFixtures.INFESTED_COMMAND_CENTER, 0)).planet());
        assertEquals(TORUS, ScenarioQuery.areaOf(QUEST, ScenarioItem.KHALIS_CRYSTAL).orElseThrow().planet());
        assertEquals(DYLAR_IV,
                ScenarioQuery.areaOf(QUEST, ScenarioItem.URAJ_CRYSTAL).orElseThrow().planet());
    }

    /** {@code RuleId.SCEN_BW_210}. */
    @Test
    void theQuestsEventDeckIsTrimmed() {
        Map<Stage, Integer> left = new EnumMap<>(Stage.class);
        for (var id : QUEST.eventDeck()) {
            EventCardDef card = CATALOG.eventCards().get(id);
            left.merge(card.stage(), 1, Integer::sum);
            assertTrue(!Set.of("The End Draws Near", "Inspiring Leadership", "Subtle Planning").contains(card.printedName()));
        }
        assertEquals(Map.of(Stage.I, 17, Stage.II, 17, Stage.III, 17), left);
        assertTrue(Scenarios.of(Variant.QUEST_FOR_URAJ_AND_KHALIS).orElseThrow().rebuildsEventDeck());
    }

    /** {@code RuleId.SCEN_BW_060}. */
    @Test
    void theQuestsTeams() {
        assertEquals(List.of(player(QUEST, Faction.KERRIGAN), player(QUEST, Faction.TASSADAR)),
                VariantQuery.teamOf(QUEST, player(QUEST, Faction.TASSADAR)));
        assertEquals(List.of(player(QUEST, Faction.OVERMIND), player(QUEST, Faction.MENGSK)),
                VariantQuery.teamOf(QUEST, player(QUEST, Faction.OVERMIND)));
    }

    /** {@code RuleId.SCEN_BW_220}/{@code RuleId.SCEN_BW_030}: both crystals, in areas with bases of the team on the two planets. */
    @Test
    void teamOneWinsWithBothCrystalsHome() {
        ScenarioItemPlace antiga = baseArea(QUEST, Faction.KERRIGAN);
        ScenarioItemPlace tarsonis = baseArea(QUEST, Faction.TASSADAR);
        GameState one = Applier.apply(QUEST, new Event.ScenarioItemPlaced(ScenarioItem.URAJ_CRYSTAL, antiga));
        assertEquals(List.of(), ScenarioDecider.victory(one));
        GameState both = Applier.apply(one, new Event.ScenarioItemPlaced(ScenarioItem.KHALIS_CRYSTAL, tarsonis));
        assertWon(both, ScenarioGoal.BOTH_CRYSTALS_HOME, Faction.KERRIGAN, Faction.TASSADAR);

        int emptyArea = (((ScenarioItemPlace.InArea) tarsonis).areaIndex() + 1) % 3;
        assertEquals(List.of(), ScenarioDecider.victory(Applier.apply(one, new Event.ScenarioItemPlaced(
                ScenarioItem.KHALIS_CRYSTAL, new ScenarioItemPlace.InArea(TARSONIS, emptyArea)))));
    }

    /** {@code RuleId.SCEN_BW_230}: one hero alone keeps the team in the game; 20 points win too, and only this team gets any. */
    @Test
    void teamTwoWinsOverTheHeroesOrOnPoints() {
        GameState oneLeft = Applier.apply(QUEST, new Event.UnitDestroyed(
                heroes(QUEST).get(0).id().owner(), heroes(QUEST).get(0).id(), givenUp(false)));
        assertEquals(List.of(), ScenarioDecider.victory(oneLeft));
        Unit last = heroes(oneLeft).get(0);
        GameState none = Applier.apply(oneLeft, new Event.UnitDestroyed(last.id().owner(), last.id(), givenUp(false)));
        assertWon(none, ScenarioGoal.BOTH_HEROES_DESTROYED, Faction.OVERMIND, Faction.MENGSK);

        PlayerId overmind = player(QUEST, Faction.OVERMIND);
        assertEquals(List.of(), VariantDecider.conquestPoints(QUEST, player(QUEST, Faction.KERRIGAN), 3));
        GameState points = Applier.applyAll(QUEST, VariantDecider.conquestPoints(QUEST, overmind, 19));
        assertEquals(List.of(), ScenarioDecider.victory(points));
        points = Applier.applyAll(points, VariantDecider.conquestPoints(QUEST, player(QUEST, Faction.MENGSK), 1));
        assertWon(points, ScenarioGoal.CONQUEST_POINTS, Faction.OVERMIND, Faction.MENGSK);
    }

    /** {@code RuleId.SCEN_BW_120}: a teammate's units on a base neither destroy it nor cost its planet's cards; an enemy's do. */
    @Test
    void teammatesSpareEachOthersBases() {
        PlayerId kerrigan = player(QUEST, Faction.KERRIGAN);
        ScenarioItemPlace.InArea base = (ScenarioItemPlace.InArea) baseArea(QUEST, Faction.KERRIGAN);
        GameState emptied = QUEST;
        for (UnitId unit : ownUnits(QUEST, kerrigan)) {
            emptied = Applier.apply(emptied, moved(unit, BRAKEN, 0));
        }
        GameState friend = Applier.apply(emptied,
                moved(ownUnits(QUEST, player(QUEST, Faction.TASSADAR)).get(0), base.planet(), base.areaIndex()));
        GameState enemy = Applier.apply(emptied,
                moved(ownUnits(QUEST, player(QUEST, Faction.MENGSK)).get(0), base.planet(), base.areaIndex()));
        assertTrue(regroup(friend).stream().noneMatch(e -> e instanceof Event.BaseDestroyed
                || e instanceof Event.ResourceCardLost lost && lost.player().equals(kerrigan)));
        assertTrue(regroup(enemy).stream().anyMatch(Event.BaseDestroyed.class::isInstance));
    }

    // -- Eye of the Storm --

    /** {@code RuleId.SCEN_BW_300}: every faction's units and workers, in play order. */
    @Test
    void theEyeStartsWithItsPrintedForces() {
        List<PlayerId> order = EYE_WITH_SIX.flow().turnOrder();
        assertEquals(List.of(Faction.RAYNOR, Faction.MENGSK, Faction.KERRIGAN, Faction.OVERMIND, Faction.ALDARIS,
                Faction.TASSADAR), order.stream().map(id -> EYE_WITH_SIX.players().get(id).faction()).toList());
        assertEquals(List.of(4, 4, 6, 6, 3, 3), order.stream().map(id -> ownUnits(EYE_WITH_SIX, id).size()).toList());
        assertEquals(List.of(9, 8, 7, 7, 8, 7),
                order.stream().map(id -> EYE_WITH_SIX.players().get(id).workerPool().available()).toList());
        assertEquals(List.of(1L, 1L, 2L, 2L, 1L, 1L), order.stream().map(id -> EYE_WITH_SIX.bases().keySet().stream()
                .filter(base -> base.owner().equals(id)).count()).toList());
        assertEquals(8, EYE_WITH_SIX.transports().size());
        assertEquals(AVERNUS_STATION, ScenarioQuery.overmindArea(EYE_WITH_SIX).orElseThrow().planet());
        assertTrue(EYE_WITH_SIX.players().values().stream().allMatch(p -> p.chosenLeadershipCards().isEmpty()));
    }

    /** {@code RuleId.SCEN_BW_310}. */
    @Test
    void theEyesEventDeckIsTrimmed() {
        Set<String> removed = Set.of("The End Draws Near", "Inspiring Leadership", "Navigation Error",
                "Subtle Planning", "Heroic Strategy");
        assertTrue(EYE_WITH_SIX.eventDeck().stream()
                .noneMatch(id -> removed.contains(CATALOG.eventCards().get(id).printedName())));
        assertTrue(Scenarios.of(Variant.EYE_OF_THE_STORM).orElseThrow().rebuildsEventDeck());
    }

    /** {@code RuleId.SCEN_BW_320}: an enemy unit beside the Overmind, but only when a Regrouping Phase opens. */
    @Test
    void whoeverReachesTheOvermindWins() {
        UnitLocation.InArea overmind = ScenarioQuery.overmindArea(EYE_WITH_SIX).orElseThrow();
        Frame opening = new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS);
        UnitId marine = ownUnits(EYE_WITH_SIX, player(EYE_WITH_SIX, Faction.MENGSK)).get(0);
        GameState there = Applier.apply(EYE_WITH_SIX, moved(marine, overmind.planet(), overmind.areaIndex()));
        assertEquals(List.of(), ScenarioDecider.victory(there));
        assertWon(withStack(there, opening), ScenarioGoal.OVERMIND_REACHED, Faction.RAYNOR, Faction.MENGSK);

        UnitId zergling = ownUnits(EYE_WITH_SIX, player(EYE_WITH_SIX, Faction.KERRIGAN)).get(0);
        GameState friend = Applier.apply(EYE_WITH_SIX, moved(zergling, overmind.planet(), overmind.areaIndex()));
        assertEquals(List.of(), ScenarioDecider.victory(withStack(friend, opening)));
    }

    /** {@code RuleId.SCEN_BW_320}/{@code RuleId.SCEN_BW_050}. */
    @Test
    void theZergWinOnceTheSeventhRoundIsOver() {
        assertEquals(List.of(), ScenarioDecider.victory(inRound(EYE_WITH_SIX, 7)));
        assertWon(inRound(EYE_WITH_SIX, 8), ScenarioGoal.ROUNDS_SURVIVED, Faction.KERRIGAN, Faction.OVERMIND);
    }

    /** {@code RuleId.SCEN_BW_110}. */
    @Test
    void conquestPointsBecomeResourceTokens() {
        PlayerId raynor = player(EYE_WITH_SIX, Faction.RAYNOR);
        assertEquals(List.of(new Event.ResourceTokensOwed(raynor, 2)),
                VariantDecider.conquestPoints(EYE_WITH_SIX, raynor, 2));
    }

    /** {@code RuleId.SCEN_BW_330}: the Zerg only. */
    @Test
    void onlyTheZergHaveTheirPrintedResources() {
        for (var player : EYE_WITH_SIX.players().values()) {
            boolean has = printedResources(EYE_WITH_SIX, player.id()) > 0;
            assertEquals(player.faction().race() == engine.catalog.Race.ZERG, has, player.faction().toString());
        }
    }

    /** {@code RuleId.SCEN_BW_340}/{@code RuleId.SCEN_BW_350}. */
    @Test
    void aPlayerAloneOnHisTeamPlaysForTwoFactions() {
        PlayerId overmind = player(EYE_WITH_THREE, Faction.OVERMIND);
        assertEquals(12, ownUnits(EYE_WITH_THREE, overmind).size());
        assertEquals(4, EYE_WITH_THREE.bases().keySet().stream().filter(b -> b.owner().equals(overmind)).count());
        assertEquals(14, EYE_WITH_THREE.players().get(overmind).workerPool().available());
        assertEquals(2 * printedResources(EYE_WITH_SIX, player(EYE_WITH_SIX, Faction.OVERMIND)),
                printedResources(EYE_WITH_THREE, overmind));
        assertEquals(2 * ComponentLimitQuery.unitComponentLimit(EYE_WITH_SIX, CATALOG,
                        player(EYE_WITH_SIX, Faction.OVERMIND), CatalogFixtures.ZERG_ZERGLING),
                ComponentLimitQuery.unitComponentLimit(
                        EYE_WITH_THREE, CATALOG, overmind, CatalogFixtures.ZERG_ZERGLING));
        Frame.PlanningFrame planning = assertInstanceOf(
                Frame.PlanningFrame.class, EYE_WITH_THREE.flow().stack().get(0));
        assertEquals(24, planning.pending().size(), "eight orders each");
        assertEquals(4, OrderSupplyQuery.unusedByType(EYE_WITH_THREE, CATALOG, overmind, false).get(OrderType.BUILD));
    }

    // -- Desperate Alliance --

    /** {@code RuleId.SCEN_BW_400}. */
    @Test
    void desperateAllianceStartsWithItsPrintedForces() {
        PlayerId raynor = player(DESPERATE, Faction.RAYNOR);
        PlayerId overmind = player(DESPERATE, Faction.OVERMIND);
        assertEquals(raynor, DESPERATE.flow().firstPlayer());
        assertEquals(4, ownUnits(DESPERATE, raynor).size());
        assertEquals(9, ownUnits(DESPERATE, overmind).size());
        assertEquals(CatalogFixtures.TERRAN_VULTURE, heroes(DESPERATE).get(0).id().type());
        assertEquals(8, DESPERATE.players().get(raynor).workerPool().available());
        assertEquals(6, DESPERATE.players().get(overmind).workerPool().available());
        assertTrue(DESPERATE.transports().isEmpty());
        assertEquals(1, DESPERATE.players().get(raynor).moduleCounts().get(ModuleType.AIR_SUPPORT));
        var hand = DESPERATE.players().get(raynor).hand();
        assertEquals(8, hand.size());
        assertEquals(2, hand.stream().filter(card -> ScenarioQuery.isBunker(CATALOG, card)).count());
        assertTrue(DESPERATE.players().get(raynor).technologyDeck().stream()
                .noneMatch(card -> ScenarioQuery.isBunker(CATALOG, card)));
    }

    /** {@code RuleId.SCEN_BW_410}: four of six, unknown to the other player. */
    @Test
    void eachPlayerSecretlyTakesFourEventCards() {
        GameState choosing = afterSetup(Variant.DESPERATE_ALLIANCE, 2, SetupStep.CHOOSE_SCENARIO_EVENT_CARDS);
        PlayerId raynor = player(choosing, Faction.RAYNOR);
        PlayerId overmind = player(choosing, Faction.OVERMIND);
        assertEquals(15, ENGINE.legalCommands(choosing, overmind).size());
        List<EventCardId> six = ScenarioQuery.eventCardChoices(choosing, CATALOG, overmind);
        assertEquals(6, new HashSet<>(six).size());
        assertInstanceOf(Decider.DecideOutcome.Refused.class, Decider.decide(choosing, CATALOG,
                new Command.ChooseScenarioEventCards(overmind, new HashSet<>(six))));

        GameState chosen = reduced(choosing,
                new Command.ChooseScenarioEventCards(overmind, new HashSet<>(six.subList(0, 4))));
        assertEquals(chosen, roundTrip(chosen));
        assertEquals(List.of(), ENGINE.legalCommands(chosen, overmind));
        PlayerView own = ENGINE.viewFor(chosen, overmind);
        PlayerView others = ENGINE.viewFor(chosen, raynor);
        assertEquals(4, own.state().eventCards().size());
        assertEquals(0, others.state().eventCards().size());
        assertEquals(4, others.drawnEventCardCounts().get(overmind));
    }

    /** {@code RuleId.SCEN_BW_410}: one a round, lowest stage first, and the rest stay for later. */
    @Test
    void oneChosenEventCardIsPlayedEachRound() {
        PlayerId raynor = player(DESPERATE, Faction.RAYNOR);
        List<EventCardId> held = ScenarioQuery.setAside(DESPERATE, raynor);
        assertEquals(4, held.size());
        GameState playing = Applier.applyAll(withStack(DESPERATE, new Frame.RegroupingFrame(
                RegroupingStep.DESTROY_BASES_AND_TRANSPORTS)), regroup(DESPERATE));
        assertTrue(EventCardTurnQuery.heldRevealedCards(playing, raynor).stream()
                .allMatch(card -> CATALOG.eventCards().get(card).stage() == Stage.I));
        assertInstanceOf(Decider.DecideOutcome.Refused.class,
                Decider.decide(playing, CATALOG, new Command.DeclineEventCards(raynor)));
        Command play = ENGINE.legalCommands(playing, raynor).stream()
                .filter(Command.PlayEventCard.class::isInstance).findFirst().orElseThrow();
        GameState played = reduced(playing, play);
        assertEquals(3, ScenarioQuery.setAside(played, raynor).size());
        assertTrue(EventCardTurnQuery.heldRevealedCards(played, raynor).isEmpty());
    }

    /** {@code RuleId.SCEN_BW_420}. */
    @Test
    void anEventCardDrawIsTwoCombatCards() {
        PlayerId overmind = player(DESPERATE, Faction.OVERMIND);
        Event.CombatCardsDrawn drawn = assertInstanceOf(
                Event.CombatCardsDrawn.class, ScenarioDecider.drawEventCard(DESPERATE, overmind).get(0));
        assertEquals(DESPERATE.players().get(overmind).hand().size() + 2, drawn.hand().size());
    }

    /** {@code RuleId.SCEN_BW_430}. */
    @Test
    void onlyTheListedUnitsCanBeBuiltAndTwiceAsMany() {
        PlayerId raynor = player(DESPERATE, Faction.RAYNOR);
        PlayerId overmind = player(DESPERATE, Faction.OVERMIND);
        assertTrue(ScenarioQuery.mayBuild(DESPERATE, raynor, CatalogFixtures.TERRAN_MEDIC));
        assertTrue(!ScenarioQuery.mayBuild(DESPERATE, raynor, CatalogFixtures.TERRAN_WRAITH));
        assertTrue(!ScenarioQuery.mayBuild(DESPERATE, overmind, CatalogFixtures.ZERG_ULTRALISK));
        assertEquals(2 * CATALOG.units().get(CatalogFixtures.TERRAN_MARINE).componentCount(),
                ComponentLimitQuery.unitComponentLimit(
                        DESPERATE, CATALOG, raynor, CatalogFixtures.TERRAN_MARINE));
    }

    /** {@code RuleId.SCEN_BW_440}: a Bunker comes back for 1 gas, once per special Research order. */
    @Test
    void aSpecialResearchOrderRepairsABunker() {
        PlayerId raynor = player(DESPERATE, Faction.RAYNOR);
        CardId bunker = DESPERATE.players().get(raynor).hand().stream()
                .filter(card -> ScenarioQuery.isBunker(CATALOG, card)).findFirst().orElseThrow();
        GameState discarded = Applier.apply(DESPERATE,
                new Event.CombatCardsDiscarded(raynor, HashTreePSet.singleton(bunker)));
        assertTrue(!discarded.players().get(raynor).hand().contains(bunker));

        GameState ordinary = researching(discarded, new OrderId(raynor, OrderType.RESEARCH, false, 0));
        assertTrue(repairs(ordinary, raynor).isEmpty());
        GameState special = researching(discarded, new OrderId(raynor, OrderType.RESEARCH, true, 0));
        GameState repaired = reduced(special, repairs(special, raynor).get(0));
        assertTrue(repaired.players().get(raynor).hand().contains(bunker));
        assertTrue(!repaired.players().get(raynor).discardPile().contains(bunker));
        assertEquals(DESPERATE.players().get(raynor).workerPool().available() - 1,
                repaired.players().get(raynor).workerPool().available());
        assertEquals(repaired, roundTrip(repaired));
        assertTrue(repairs(repaired, raynor).isEmpty());
    }

    /** {@code RuleId.SCEN_BW_450}. */
    @Test
    void aGuardTokenIsAsGoodAsABaseForBunkers() {
        PlayerId raynor = player(DESPERATE, Faction.RAYNOR);
        GameState guarded = Applier.apply(withStack(DESPERATE, new Frame.DefendFrame(raynor, DYLAR_IV, 0),
                DESPERATE.flow().stack().get(0)),
                new Event.GuardTokenPlaced(raynor, new GuardTokenId(raynor, 0), DYLAR_IV, 0));
        assertTrue(ScenarioQuery.isEntrenched(guarded, raynor, DYLAR_IV, 0));
        assertTrue(!ScenarioQuery.isEntrenched(guarded, raynor, DYLAR_IV, 1));
        assertTrue(!ScenarioQuery.isEntrenched(guarded, player(DESPERATE, Faction.OVERMIND), DYLAR_IV, 0));
    }

    /** {@code RuleId.SCEN_BW_460}: into Dylar IV only by way of its conquest point area, where nobody can have a base. */
    @Test
    void theBridgeLeadsToDylarIv() {
        PlayerId overmind = player(DESPERATE, Faction.OVERMIND);
        int bridge = 0;
        assertTrue(planet(DYLAR_IV).areas().get(bridge).conquestPoints() > 0);
        assertTrue(ScenarioQuery.isBaseForbidden(DESPERATE, CATALOG, DYLAR_IV, bridge));
        assertTrue(((ScenarioItemPlace.InArea) baseArea(DESPERATE, Faction.RAYNOR)).areaIndex() != bridge);
        assertTrue(!ScenarioQuery.isBridgeClosed(DESPERATE, CATALOG, overmind, DYLAR_IV, bridge));
        assertTrue(ScenarioQuery.isBridgeClosed(DESPERATE, CATALOG, overmind, DYLAR_IV, 1));
        GameState held = Applier.apply(DESPERATE, moved(ownUnits(DESPERATE, overmind).get(0), DYLAR_IV, bridge));
        for (UnitId unit : ownUnits(DESPERATE, player(DESPERATE, Faction.RAYNOR))) {
            held = Applier.apply(held, moved(unit, DYLAR_IV, 1));
        }
        assertTrue(!ScenarioQuery.isBridgeClosed(held, CATALOG, overmind, DYLAR_IV, 2));
    }

    /** {@code RuleId.SCEN_BW_470}. */
    @Test
    void raynorHoldsOutOrIsDefeated() {
        PlayerId raynor = player(DESPERATE, Faction.RAYNOR);
        assertEquals(List.of(), ScenarioDecider.victory(inRound(DESPERATE, 5)));
        assertWon(inRound(DESPERATE, 6), ScenarioGoal.ROUNDS_SURVIVED, Faction.RAYNOR);
        assertWon(Applier.apply(DESPERATE, new Event.UnitDestroyed(raynor, heroes(DESPERATE).get(0).id(), givenUp(false))),
                ScenarioGoal.RAYNOR_DEFEATED, Faction.OVERMIND);
        assertWon(Applier.apply(DESPERATE, new Event.BaseDestroyed(raynor, new BaseId(raynor, 0))),
                ScenarioGoal.RAYNOR_DEFEATED, Faction.OVERMIND);
    }

    // -- Trump Card --

    /** {@code RuleId.SCEN_BW_500}. */
    @Test
    void trumpCardStartsWithItsPrintedForces() {
        assertEquals(List.of(Faction.MENGSK, Faction.RAYNOR, Faction.ALDARIS),
                TRUMP.flow().turnOrder().stream().map(id -> TRUMP.players().get(id).faction()).toList());
        assertEquals(List.of(5, 5, 4), TRUMP.flow().turnOrder().stream()
                .map(id -> ownUnits(TRUMP, id).size()).toList());
        assertEquals(List.of(7, 8, 8), TRUMP.flow().turnOrder().stream()
                .map(id -> TRUMP.players().get(id).workerPool().available()).toList());
        assertEquals(2, TRUMP.players().get(player(TRUMP, Faction.MENGSK)).buildingLevels().get(BuildingType.FIRST));
        assertEquals(Set.of(CatalogFixtures.TERRAN_VULTURE, CatalogFixtures.PROTOSS_DRAGOON),
                heroes(TRUMP).stream().map(unit -> unit.id().type()).collect(java.util.stream.Collectors.toSet()));

        Player zerg = TRUMP.players().get(ZERG);
        assertEquals(6, ownUnits(TRUMP, ZERG).size());
        assertEquals(Set.of(ANTIGA_PRIME, TARSONIS), TRUMP.bases().values().stream()
                .filter(base -> base.id().owner().equals(ZERG)).map(Base::planet)
                .collect(java.util.stream.Collectors.toSet()));
        assertEquals(6, zerg.workerPool().available());
        assertEquals(1, zerg.buildingLevels().get(BuildingType.THIRD));
        assertEquals("Endless Hunger", CATALOG.leadershipCards()
                .get(zerg.chosenLeadershipCards().iterator().next()).printedName());
        assertEquals(4, printedResources(TRUMP, ZERG));
        assertTrue(zerg.hand().isEmpty());
        assertEquals(Set.of(DYLAR_IV, TARSONIS, ANTIGA_PRIME), TRUMP.transports().values().stream()
                .map(transport -> ConstructionQuery.otherEndOfRoute(TRUMP, transport.route(), TORUS).orElseThrow())
                .collect(java.util.stream.Collectors.toSet()));
        assertEquals(3, TRUMP.transports().size());
    }

    /** {@code RuleId.SCEN_BW_510}. */
    @Test
    void trumpCardsEventDeckIsTrimmed() {
        Set<String> removed = Scenarios.of(Variant.TRUMP_CARD).orElseThrow().removedEventCards().keySet();
        List<String> names = CATALOG.eventCards().values().stream().map(EventCardDef::printedName).toList();
        assertTrue(names.containsAll(removed), "every name is a printed one");
        assertTrue(TRUMP.eventDeck().stream()
                .noneMatch(id -> removed.contains(CATALOG.eventCards().get(id).printedName())));
        assertEquals(3, TRUMP.eventDeck().stream().filter(id ->
                CATALOG.eventCards().get(id).printedName().equals("The End Draws Near")).count());
    }

    /** {@code RuleId.SCEN_BW_520}. */
    @Test
    void eachPlayerOfTrumpCardHasHisOwnGoal() {
        PlayerId mengsk = player(TRUMP, Faction.MENGSK);
        assertEquals(List.of(), ScenarioDecider.victory(
                Applier.apply(TRUMP, new Event.ConquestPointsGained(mengsk, 11))));
        assertWon(Applier.apply(TRUMP, new Event.ConquestPointsGained(mengsk, 12)),
                ScenarioGoal.CONQUEST_POINTS, Faction.MENGSK);
        assertWon(Applier.apply(TRUMP, new Event.BaseDestroyed(mengsk, new BaseId(mengsk, 0))),
                ScenarioGoal.DYLAR_IV_FALLEN, Faction.RAYNOR);
        assertWon(Applier.apply(TRUMP, moved(ownUnits(TRUMP, ZERG).get(0), DYLAR_IV, 0)),
                ScenarioGoal.DYLAR_IV_FALLEN, Faction.RAYNOR);
        GameState oneLeft = Applier.apply(TRUMP, new Event.BaseDestroyed(ZERG, new BaseId(ZERG, 0)));
        assertEquals(List.of(), ScenarioDecider.victory(oneLeft));
        assertWon(Applier.apply(oneLeft, new Event.BaseDestroyed(ZERG, new BaseId(ZERG, 1))),
                ScenarioGoal.ZERG_BASES_DESTROYED, Faction.ALDARIS);

        assertEquals(List.of(), VariantDecider.conquestPoints(TRUMP, player(TRUMP, Faction.RAYNOR), 1));
        assertEquals(List.of(), VariantDecider.conquestPoints(TRUMP, player(TRUMP, Faction.ALDARIS), 1));
    }

    /** {@code RuleId.SCEN_BW_520}: the second "The End Draws Near" wins it for Mengsk, not for whoever leads. */
    @Test
    void theEndDrawsNearForMengsk() {
        PlayerId aldaris = player(TRUMP, Faction.ALDARIS);
        List<EventCardId> ends = TRUMP.eventDeck().stream().filter(id ->
                CATALOG.eventCards().get(id).printedName().equals("The End Draws Near")).limit(2).toList();
        List<Event> drawn = new ArrayList<>();
        ends.forEach(id -> drawn.add(new Event.EventCardDrawn(aldaris, id)));
        drawn.add(new Event.EventCardsRevealedToOwner(aldaris, HashTreePSet.from(ends)));
        GameState state = Applier.applyAll(
                withStack(TRUMP, new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS)), drawn);
        state = reduced(state, ENGINE.legalCommands(state, aldaris).stream()
                .filter(Command.PlayEventCard.class::isInstance).findFirst().orElseThrow());
        Frame.GameOverFrame over = assertInstanceOf(Frame.GameOverFrame.class, state.flow().stack().get(0));
        assertEquals(new VictoryResolution.Scenario(ScenarioGoal.END_DRAWS_NEAR), over.resolution());
        assertEquals(Set.of(player(TRUMP, Faction.MENGSK)), Set.copyOf(over.winners()));
    }

    /** {@code RuleId.SCEN_BW_530}. */
    @Test
    void aldarisPlacesNoOrdersOnDylarIv() {
        PlayerId aldaris = player(TRUMP, Faction.ALDARIS);
        GameState there = Applier.apply(TRUMP, moved(ownUnits(TRUMP, aldaris).get(0), DYLAR_IV, 0));
        GameState planning = withStack(there, new Frame.PlanningFrame(TreePVector.singleton(aldaris)));
        assertEquals(new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_530), assertInstanceOf(
                Decider.DecideOutcome.Refused.class, Decider.decide(planning, CATALOG,
                        new Command.PlaceOrder(aldaris, OrderType.BUILD, DYLAR_IV, false))).rejection());
        assertEquals(new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_530), assertInstanceOf(
                Decider.DecideOutcome.Refused.class, Decider.decide(planning, CATALOG,
                        new Command.UseDefendOrder(aldaris, DYLAR_IV, 0))).rejection());
        assertTrue(ENGINE.legalCommands(planning, aldaris).stream().anyMatch(command ->
                command instanceof Command.PlaceOrder order && !order.planet().equals(DYLAR_IV)));
    }

    /** {@code RuleId.SCEN_BW_540}: on Dylar IV it stands by itself; anywhere else it is lost with him. */
    @Test
    void raynorCarriesThePsiEmitterToDylarIv() {
        PlayerId raynor = player(TRUMP, Faction.RAYNOR);
        UnitId hero = heroes(TRUMP).stream().map(Unit::id).filter(id -> id.owner().equals(raynor)).findFirst().orElseThrow();
        assertEquals(new ScenarioItemPlace.CarriedBy(hero), TRUMP.scenarioItems().get(ScenarioItem.PSI_EMITTER));
        assertEquals(List.of(), ScenarioDecider.deployPsiEmitter(TRUMP));
        assertEquals(List.of(new Event.ScenarioItemPlaced(
                        ScenarioItem.PSI_EMITTER, new ScenarioItemPlace.InArea(DYLAR_IV, 1))),
                ScenarioDecider.deployPsiEmitter(Applier.apply(TRUMP, moved(hero, DYLAR_IV, 1))));

        OrderId order = new OrderId(raynor, OrderType.MOBILIZE, false, 0);
        UnitId marine = ownUnits(TRUMP, raynor).stream().filter(id -> !id.equals(hero)).findFirst().orElseThrow();
        GameState lost = reduced(Applier.applyAll(mobilizing(TRUMP, order, BRAKEN),
                List.of(moved(hero, BRAKEN, 0), moved(marine, BRAKEN, 0))), new Command.DestroyUnit(raynor, hero));
        assertEquals(new ScenarioItemPlace.InArea(BRAKEN, 0), lost.scenarioItems().get(ScenarioItem.PSI_EMITTER));
        assertEquals(false, ScenarioQuery.isPsiEmitterDeployed(lost));
        assertTrue(ENGINE.legalCommands(lost, raynor).stream()
                .noneMatch(Command.PickUpScenarioItem.class::isInstance));
    }

    /** {@code RuleId.SCEN_BW_550}. */
    @Test
    void raynorStaysOutOfTheOvermindsAreas() {
        PlayerId raynor = player(TRUMP, Faction.RAYNOR);
        PlayerId aldaris = player(TRUMP, Faction.ALDARIS);
        Unit zergling = TRUMP.units().get(ownUnits(TRUMP, ZERG).get(5));
        UnitLocation.InArea held = zergling.inArea().orElseThrow();
        int elsewhere = java.util.stream.IntStream.range(0, planet(held.planet()).areaCount())
                .filter(area -> area != held.areaIndex()).findFirst().orElseThrow();
        for (PlayerId mover : List.of(raynor, aldaris)) {
            UnitId unit = ownUnits(TRUMP, mover).get(0);
            OrderId order = new OrderId(mover, OrderType.MOBILIZE, false, 0);
            GameState state = mobilizing(
                    Applier.apply(TRUMP, moved(unit, held.planet(), elsewhere)), order, held.planet());
            Decider.DecideOutcome outcome = Decider.decide(
                    state, CATALOG, new Command.MoveUnit(mover, order, unit, held.areaIndex()));
            if (mover.equals(raynor)) {
                assertEquals(new Decider.DecideOutcome.Refused(
                        new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_550)), outcome);
            } else {
                assertInstanceOf(Decider.DecideOutcome.Decided.class, outcome);
            }
        }
    }

    /** {@code RuleId.SCEN_BW_560}: no further transports, and nothing removes the three. */
    @Test
    void theOvermindsTransportsAreFixed() {
        GameState bare = TRUMP;
        for (BaseId base : List.of(new BaseId(ZERG, 0), new BaseId(ZERG, 1))) {
            bare = Applier.apply(bare, new Event.BaseDestroyed(ZERG, base));
        }
        assertTrue(regroup(bare).stream().noneMatch(Event.TransportDestroyed.class::isInstance));
        GameState building = reduced(revealed(TRUMP), new Command.ExecuteOrder(
                ZERG, TRUMP.orderStacks().get(ANTIGA_PRIME).get(0)));
        assertTrue(ENGINE.legalCommands(TRUMP, ZERG).stream()
                .noneMatch(command -> command instanceof Command.DestroyTransport
                        || command instanceof Command.DestroyBase));
        assertTrue(ENGINE.legalCommands(building, ZERG).stream().noneMatch(Command.BuildTransport.class::isInstance));
    }

    /** {@code RuleId.SCEN_BW_570}: before Planning, one Build order on each planet with a Zerg base, played by Raynor. */
    @Test
    void theOvermindBuildsBeforeEveryPlanningPhase() {
        PlayerId raynor = player(TRUMP, Faction.RAYNOR);
        assertEquals(ZERG, ENGINE.actingAs(TRUMP, raynor));
        assertEquals(player(TRUMP, Faction.MENGSK), ENGINE.actingAs(TRUMP, player(TRUMP, Faction.MENGSK)));
        assertEquals(Set.of(ANTIGA_PRIME, TARSONIS), TRUMP.orders().values().stream()
                .map(engine.state.Order::planet).collect(java.util.stream.Collectors.toSet()));
        assertTrue(TRUMP.orders().keySet().stream().allMatch(id -> id.type() == OrderType.BUILD));
        for (PlayerId other : TRUMP.flow().turnOrder()) {
            assertEquals(List.of(), ENGINE.legalCommands(TRUMP, other));
        }
        GameState revealed = revealed(TRUMP);
        assertTrue(ENGINE.legalCommands(revealed, ZERG).stream()
                .noneMatch(Command.TakeEventCardOption.class::isInstance));

        GameState state = TRUMP;
        int units = ownUnits(state, ZERG).size();
        int built = 0;
        while (ENGINE.actingAs(state, raynor).equals(ZERG)) {
            List<Command> legal = ENGINE.legalCommands(state, ZERG);
            Command next = legal.stream().filter(Command.BuildUnit.class::isInstance).findFirst()
                    .orElse(legal.stream().filter(command -> !(command instanceof Command.BuildWorkers)
                            && !(command instanceof Command.DestroyUnit)
                            && !(command instanceof Command.PurchaseBuildingOrModule)).findFirst().orElseThrow());
            built += next instanceof Command.BuildUnit ? 1 : 0;
            state = reduced(state, next);
            assertEquals(state, roundTrip(state));
        }
        assertTrue(built > 0);
        assertTrue(ownUnits(state, ZERG).size() > units);
        assertInstanceOf(Frame.PlanningFrame.class, state.flow().stack().get(0));
        assertTrue(state.orders().isEmpty());
        assertTrue(ENGINE.legalCommands(state, player(TRUMP, Faction.MENGSK)).stream()
                .anyMatch(Command.PlaceOrder.class::isInstance));
        assertEquals(99, ConstructionQuery.unitBuildLimit(TRUMP, CATALOG, TRUMP.players().get(ZERG), false));
    }

    /** {@code RuleId.SCEN_BW_570}: the Overmind has no Event cards, so an unused order draws none ({@code RuleId.EXEC_BG_055}). */
    @Test
    void theOvermindDrawsNoEventCardForAnUnusedOrder() {
        GameState state = TRUMP;
        while (ENGINE.actingAs(state, player(TRUMP, Faction.RAYNOR)).equals(ZERG)) {
            List<Command> legal = ENGINE.legalCommands(state, ZERG);
            state = reduced(state, legal.stream().filter(Command.PassBuildStep.class::isInstance).findFirst()
                    .orElse(legal.get(0)));
        }
        assertEquals(TRUMP.eventDeck(), state.eventDeck());
    }

    /**
     * {@code RuleId.SCEN_BW_570}: with the Psi Emitter on Dylar IV one Mobilize order comes first, on
     * either planet, and whoever is in the area the Zerg enter is destroyed without a battle.
     */
    @Test
    void thePsiEmitterSetsTheOvermindMoving() {
        PlayerId aldaris = player(TRUMP, Faction.ALDARIS);
        UnitId zealot = ownUnits(TRUMP, aldaris).get(0);
        GameState ready = Applier.applyAll(withStack(TRUMP, TRUMP.flow().stack().get(1)), List.of(
                moved(zealot, TORUS, 0),
                new Event.ScenarioItemPlaced(ScenarioItem.PSI_EMITTER, new ScenarioItemPlace.InArea(DYLAR_IV, 1))));
        GameState turn = Applier.applyAll(ready, ScenarioDecider.openOvermindTurn(ready));
        assertEquals(Set.of(new Command.RevealOrder(ZERG, TORUS), new Command.RevealOrder(ZERG, DYLAR_IV)),
                new HashSet<>(ENGINE.legalCommands(turn, ZERG).stream()
                        .filter(Command.RevealOrder.class::isInstance).toList()));

        GameState revealed = reduced(turn, new Command.RevealOrder(ZERG, TORUS));
        OrderId order = revealed.orderStacks().get(TORUS).get(0);
        GameState moving = reduced(revealed, new Command.ExecuteOrder(ZERG, order));
        List<Command> attacks = ENGINE.legalCommands(moving, ZERG).stream().filter(command ->
                command instanceof Command.TransportUnit move && move.destAreaIndex() == 0).toList();
        assertTrue(ENGINE.legalCommands(moving, ZERG).stream().noneMatch(command ->
                command instanceof Command.TransportUnit move && move.useOffensiveModule()));
        GameState after = reduced(reduced(moving, attacks.get(0)), new Command.PassMobilizeStep(ZERG, order));
        assertEquals(false, after.units().containsKey(zealot));
        assertEquals(6, ownUnits(after, ZERG).size());
        assertTrue(after.orders().keySet().stream().allMatch(id -> id.type() == OrderType.BUILD));
        assertEquals(2, after.orders().size());
    }

    /** {@code RuleId.SCEN_BW_580}. */
    @Test
    void aZergBaseStandsWhileAnOvermindUnitIsOnThePlanet() {
        PlayerId aldaris = player(TRUMP, Faction.ALDARIS);
        var base = TRUMP.bases().values().stream().filter(b -> b.planet().equals(TARSONIS)).findFirst().orElseThrow();
        int elsewhere = base.areaIndex() == 0 ? 1 : 0;
        List<Event> events = new ArrayList<>();
        List<UnitId> there = ownUnits(TRUMP, ZERG).stream()
                .filter(id -> TRUMP.units().get(id).inArea().orElseThrow().planet().equals(TARSONIS)).toList();
        events.add(moved(there.get(0), TARSONIS, elsewhere));
        there.subList(1, 3).forEach(id -> events.add(new Event.UnitDestroyed(ZERG, id, givenUp(false))));
        events.add(moved(ownUnits(TRUMP, aldaris).get(0), TARSONIS, base.areaIndex()));
        GameState occupied = Applier.applyAll(TRUMP, events);
        assertTrue(regroup(occupied).stream().noneMatch(Event.BaseDestroyed.class::isInstance));
        GameState alone = Applier.apply(occupied, new Event.UnitDestroyed(ZERG, there.get(0), givenUp(false)));
        assertTrue(regroup(alone).contains(new Event.BaseDestroyed(ZERG, base.id())));
    }

    /** {@code RuleId.SCEN_BW_590}: Raynor plays the defence with units + 2 cards, and nothing of it is left over. */
    @Test
    void raynorDefendsTheOvermind() {
        PlayerId aldaris = player(TRUMP, Faction.ALDARIS);
        PlayerId raynor = player(TRUMP, Faction.RAYNOR);
        UnitId defender = ownUnits(TRUMP, ZERG).get(5);
        UnitLocation.InArea area = TRUMP.units().get(defender).inArea().orElseThrow();
        long defenders = TRUMP.units().values().stream()
                .filter(unit -> unit.inArea().equals(Optional.of(area))).count();
        OrderId order = new OrderId(aldaris, OrderType.MOBILIZE, false, 0);
        GameState state = TRUMP;
        for (OrderId left : TRUMP.orders().keySet()) {
            state = Applier.apply(state, new Event.OrderReturned(left, TRUMP.orders().get(left).planet()));
        }
        state = withStack(state, new Frame.PlanningFrame(TreePVector.singleton(aldaris)));
        state = Applier.apply(state, new Event.OrderPlaced(order, area.planet()));
        state = Applier.applyAll(mobilizing(state, order, area.planet()), ownUnits(TRUMP, aldaris).stream()
                .limit(2).map(unit -> moved(unit, area.planet(), area.areaIndex())).toList());
        assertEquals(raynor, ENGINE.actingAs(state, raynor));
        state = reduced(state, new Command.PassMobilizeStep(aldaris, order));
        assertEquals(ZERG, ENGINE.actingAs(state, raynor));
        int most = 0;
        while (state.flow().stack().stream().anyMatch(Frame.BattleFrame.class::isInstance)) {
            most = Math.max(most, state.players().get(ZERG).hand().size());
            state = reduced(state, firstLegal(state));
            for (Unit unit : state.units().values()) {
                assertTrue(!unit.id().owner().equals(ZERG) || TRUMP.units().get(unit.id()).equals(unit), "nobody retreats");
            }
        }
        assertEquals(defenders + 2, most);
        assertTrue(state.players().get(ZERG).hand().isEmpty());
        assertTrue(ownUnits(state, ZERG).size() == 6 || state.units().values().stream()
                .noneMatch(unit -> unit.id().owner().equals(ZERG) && unit.inArea().equals(Optional.of(area)))
                || state.units().values().stream().noneMatch(unit -> unit.id().owner().equals(aldaris)
                        && unit.inArea().equals(Optional.of(area))));
    }

    /** The Overmind may draw eight cards a round with three players, and each places units on any of 45 areas. */
    @Test
    void aHandfulOfEventCardsOnTheLargeMapIsOfferedInGoodTime() {
        PlayerId overmind = player(EYE_WITH_THREE, Faction.OVERMIND);
        List<EventCardId> gifts = SetupQuery.eventCardsInGame(EYE_WITH_THREE, CATALOG).entrySet().stream()
                .filter(entry -> entry.getValue().effects().stream().anyMatch(EventCardEffect.GainUnits.class::isInstance))
                .map(Map.Entry::getKey).limit(8).toList();
        assertEquals(8, gifts.size());
        GameState playing = playingEventCards(overmind, gifts);
        List<Command> offered = assertTimeoutPreemptively(
                Duration.ofSeconds(1), () -> ENGINE.legalCommands(playing, overmind));
        assertTrue(offered.stream().anyMatch(Command.PlayEventCard.class::isInstance));
        for (PlayerId other : playing.flow().turnOrder()) {
            assertTrue(other.equals(overmind)
                    || ENGINE.legalCommands(playing, other).stream().noneMatch(Command.PlayEventCard.class::isInstance));
        }
    }

    /** RuleId.REGR_BG_160: each of the two may execute another card, and both together have thousands of combinations. */
    @Test
    void twoEndDrawsNearCardsOnTheLargeMapAreOfferedInGoodTime() {
        PlayerId overmind = player(EYE_WITH_THREE, Faction.OVERMIND);
        List<EventCardId> endDrawsNear = eventCards(def -> def.kind() == EventCardKind.END_DRAWS_NEAR, 2);
        List<EventCardId> gifts = eventCards(ScenarioRulesTest::givesUnits, 6);
        List<EventCardId> held = new ArrayList<>(endDrawsNear);
        held.addAll(gifts);
        GameState playing = playingEventCards(overmind, held);

        List<Command.PlayEventCard> plays = playsOffered(playing, overmind);

        assertTrue(plays.size() < 5_000, () -> plays.size() + " plays");
        EventCardResolution point = new EventCardResolution.GainConquestPointChoice();
        assertEquals(1, plays.stream().filter(play -> play.resolutions().values().stream().allMatch(point::equals)).count());
        for (EventCardId gift : gifts) {
            Set<EventCardResolution> alone = resolutionsOf(gift, playsOffered(playingEventCards(overmind, List.of(gift)), overmind));
            EventCardResolution execute = new EventCardResolution.ExecuteAnotherEventCardChoice(gift);
            for (int i = 0; i < 2; i++) {
                EventCardId executing = endDrawsNear.get(i);
                EventCardId other = endDrawsNear.get(1 - i);
                assertEquals(alone, resolutionsOf(gift, plays.stream()
                        .filter(play -> execute.equals(play.resolutions().get(executing))
                                && point.equals(play.resolutions().get(other))).toList()));
            }
            assertTrue(plays.stream().anyMatch(play -> execute.equals(play.resolutions().get(endDrawsNear.get(0)))
                    && !point.equals(play.resolutions().get(endDrawsNear.get(1)))));
        }
    }

    /** RuleId.REGR_BG_140: Versatile Strategy lets him execute two cards, each of which places units on any of 45 areas. */
    @Test
    void twoCardsAtOnceOnTheLargeMapAreOfferedInGoodTime() {
        PlayerId overmind = player(EYE_WITH_THREE, Faction.OVERMIND);
        EventCardId versatile = eventCards(def -> def.printedName().equals("Versatile Strategy"), 1).get(0);
        List<EventCardId> gifts = eventCards(ScenarioRulesTest::givesUnits, 8);
        GameState playing = Applier.apply(playingEventCards(overmind, gifts),
                new Event.EventCardExecuted(overmind, versatile, new EventCardLocation.InPlayArea(overmind)));

        List<Command.PlayEventCard> plays = playsOffered(playing, overmind);

        assertTrue(plays.size() < 5_000, () -> plays.size() + " plays");
        for (EventCardId gift : gifts) {
            Set<EventCardResolution> alone = resolutionsOf(gift, plays.stream().filter(play -> play.cards().size() == 1).toList());
            assertFalse(alone.isEmpty());
            assertEquals(alone, resolutionsOf(gift, plays.stream().filter(play -> play.cards().size() == 2).toList()));
        }
    }

    // -- Helpers --

    private static boolean givesUnits(EventCardDef def) {
        return def.effects().stream().anyMatch(EventCardEffect.GainUnits.class::isInstance);
    }

    private static List<EventCardId> eventCards(Predicate<EventCardDef> wanted, int count) {
        List<EventCardId> cards = CATALOG.eventCards().entrySet().stream()
                .filter(entry -> wanted.test(entry.getValue())).map(Map.Entry::getKey)
                .sorted(Comparator.comparingInt(EventCardId::index)).limit(count).toList();
        assertEquals(count, cards.size());
        return cards;
    }

    /** {@link #EYE_WITH_THREE} in Regrouping Step 8, with {@code cards} drawn by {@code player}. */
    private static GameState playingEventCards(PlayerId player, List<EventCardId> cards) {
        List<Event> drawn = new ArrayList<>();
        cards.forEach(card -> drawn.add(new Event.EventCardDrawn(player, card)));
        drawn.add(new Event.EventCardsRevealedToOwner(player, HashTreePSet.from(cards)));
        return Applier.applyAll(
                withStack(EYE_WITH_THREE, new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS)), drawn);
    }

    /** The full cross product takes minutes; the limit leaves room for a slow machine. */
    private static List<Command.PlayEventCard> playsOffered(GameState state, PlayerId player) {
        return assertTimeoutPreemptively(Duration.ofSeconds(10), () -> ENGINE.legalCommands(state, player)).stream()
                .filter(Command.PlayEventCard.class::isInstance).map(Command.PlayEventCard.class::cast).toList();
    }

    private static Set<EventCardResolution> resolutionsOf(EventCardId card, List<Command.PlayEventCard> plays) {
        return plays.stream().map(play -> play.resolutions().get(card)).filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    /** The Overmind's first order turned over. */
    private static GameState revealed(GameState state) {
        return reduced(state, new Command.RevealOrder(ZERG, ANTIGA_PRIME));
    }

    private static List<Command> repairs(GameState state, PlayerId player) {
        return ENGINE.legalCommands(state, player).stream()
                .filter(Command.RepairBunker.class::isInstance).toList();
    }

    private static GameState researching(GameState state, OrderId order) {
        return withStack(state, new Frame.ResearchFrame(order, DYLAR_IV),
                new Frame.ExecutionFrame(order.owner(), Optional.of(order)));
    }

    private static GameState inRound(GameState state, int round) {
        return Applier.apply(state, new Event.PlanningPhaseBegan(
                round, state.flow().firstPlayer(), TreePVector.from(state.flow().turnOrder())));
    }

    private static long printedResources(GameState state, PlayerId player) {
        return ResourcePaymentQuery.availableResourceCards(state, CATALOG, player).stream()
                .filter(ResourceCardId.PermanentResourceId.class::isInstance).count();
    }

    private static RuleId violation(boolean broodWar, int players, Variant... variants) {
        return new Ruleset(broodWar, HashTreePSet.from(List.of(variants))).violation(players).orElseThrow().rule();
    }

    private static GameState newGame(Variant scenario, int players) {
        List<PlayerId> seats = new ArrayList<>();
        for (int i = 1; i <= players; i++) {
            seats.add(new PlayerId("player" + i));
        }
        return GameState.newGame(TreePVector.from(seats), new Ruleset(true, HashTreePSet.singleton(scenario)), 3);
    }

    /** The galaxy laid out, everybody's forces still to place. */
    private static GameState opened(Variant scenario, int players) {
        GameState state = Decider.opened(newGame(scenario, players), CATALOG);
        while (state.flow().stack().get(0) instanceof Frame.SetupFrame frame
                && frame.step() != SetupStep.PLACE_STARTING_FORCES) {
            state = reduced(state, firstLegal(state));
        }
        return state;
    }

    private static GameState afterSetup(Variant scenario, int players) {
        return afterSetup(scenario, players, null);
    }

    /** Setup played up to the step {@code until}, or to its end. */
    private static GameState afterSetup(Variant scenario, int players, SetupStep until) {
        GameState state = opened(scenario, players);
        while (state.flow().stack().get(0) instanceof Frame.SetupFrame frame && frame.step() != until) {
            state = reduced(state, firstLegal(state));
            assertEquals(state, roundTrip(state));
        }
        return state;
    }

    private static Command firstLegal(GameState state) {
        return state.flow().turnOrder().stream()
                .flatMap(seat -> ENGINE.legalCommands(state, ENGINE.actingAs(state, seat)).stream())
                .filter(command -> !UNDOES.matcher(command.getClass().getSimpleName()).lookingAt())
                .findFirst().orElseThrow();
    }

    private static GameState reduced(GameState state, Command command) {
        return assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, command)).state();
    }

    private static PlanetDef planet(PlanetId id) {
        return CATALOG.planets().get(new PlanetDefId(id.name()));
    }

    private static PlayerId player(GameState state, Faction faction) {
        return ScenarioQuery.playerOf(state, faction).orElseThrow();
    }

    private static List<UnitId> ownUnits(GameState state, PlayerId player) {
        return state.units().keySet().stream().filter(id -> id.owner().equals(player))
                .sorted(java.util.Comparator.comparing(UnitId::toString)).toList();
    }

    private static List<Unit> heroes(GameState state) {
        return state.units().values().stream().filter(unit -> unit.heroFrom().isPresent()).toList();
    }

    private static ScenarioItemPlace baseArea(GameState state, Faction faction) {
        var base = state.bases().values().stream()
                .filter(b -> b.id().owner().equals(player(state, faction))).findFirst().orElseThrow();
        return new ScenarioItemPlace.InArea(base.planet(), base.areaIndex());
    }

    private static Event moved(UnitId unit, PlanetId planet, int area) {
        return new Event.UnitMoved(unit, planet, area, false, Optional.empty());
    }

    /** {@code state} with {@code order}'s owner in the middle of executing it on {@code planet}. */
    private static GameState mobilizing(GameState state, OrderId order, PlanetId planet) {
        GameState withOrder = state;
        return withStack(withOrder, new Frame.MobilizeFrame(order, planet),
                new Frame.ExecutionFrame(order.owner(), Optional.of(order)));
    }

    private static GameState withStack(GameState state, Frame... frames) {
        var flow = new engine.state.Flow(state.flow().round(), state.flow().firstPlayer(), state.flow().turnOrder(),
                TreePVector.from(List.of(frames)));
        return new GameState(flow, state.rng(), state.ruleset(), state.players(), state.planets(), state.routes(),
                state.units(), state.orders(), state.orderStacks(), state.bases(), state.installations(),
                state.transports(), state.resourceCards(), state.eventCards(), state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(),
                state.forfeited(), state.undoPoints());
    }

    private static List<Event> regroup(GameState state) {
        return RegroupingDecider.resolveSteps1Through7(withStack(state, new Frame.RegroupingFrame(
                RegroupingStep.DESTROY_BASES_AND_TRANSPORTS)), CATALOG);
    }

    private static void assertWon(GameState state, ScenarioGoal goal, Faction... winners) {
        Set<PlayerId> expected = new HashSet<>();
        for (Faction faction : winners) {
            expected.add(player(state, faction));
        }
        assertEquals(List.of(new Event.GameEnded(
                new VictoryResolution.Scenario(goal), HashTreePSet.from(expected))), ScenarioDecider.victory(state));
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
