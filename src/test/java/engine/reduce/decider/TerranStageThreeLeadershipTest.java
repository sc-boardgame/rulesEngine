package engine.reduce.decider;

import static engine.UnitLossFixtures.couldNotLeave;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.LeadershipCardDef;
import engine.catalog.Side;
import engine.catalog.Stage;
import engine.catalog.UnitDefId;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.SpecialOrderQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.ArmedLeadershipEffect;
import engine.state.BaseId;
import engine.state.BuildingType;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * BW11's four Terran Stage III Leadership cards ({@code RuleId.LEAD_BW_050}) —
 * docs/plans/bw11-terran-stage-three-leadership-plan.md: Psi-Disruptor and To The Bitter End
 * (Raynor), Scorched Earth Policy and Terran Civilization (Mengsk), plus the shared "armed until
 * the next Regrouping Phase" bookkeeping Terran Civilization's timed clause rides on.
 */
class TerranStageThreeLeadershipTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlayerId MENGSK = new PlayerId("mengsk");
    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");

    private static final LeadershipCardId PSI_DISRUPTOR = new LeadershipCardId(Faction.RAYNOR, Stage.III, 0);
    private static final LeadershipCardId TO_THE_BITTER_END = new LeadershipCardId(Faction.RAYNOR, Stage.III, 1);
    private static final LeadershipCardId SCORCHED_EARTH = new LeadershipCardId(Faction.MENGSK, Stage.III, 0);
    private static final LeadershipCardId TERRAN_CIVILIZATION = new LeadershipCardId(Faction.MENGSK, Stage.III, 1);

    private static final UnitDefId MARINE = new UnitDefId("terran_marine");
    private static final UnitDefId BATTLECRUISER = new UnitDefId("terran_battlecruiser");
    private static final UnitDefId SIEGE_TANK = new UnitDefId("terran_siege_tank");
    private static final UnitDefId ZERGLING = new UnitDefId("zerg_zergling");

    // Abaddon: unit limits [3, 4], connectors EAST/WEST. Antiga Prime: unit limits [3, 4, 3].
    private static final ArmedLeadershipEffect NEXT_ACTION_PHASE =
            new ArmedLeadershipEffect(ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE, HashTreePSet.empty());

    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");
    private static final RouteId ROUTE = new RouteId(0);

    // -- offering --

    /** {@code RuleId.LEAD_BW_050}: all four Terran Stage III cards are authored and offered, with the expected printed traits. */
    @Test
    void everyTerranStageIIICardIsOffered() {
        for (LeadershipCardId card : List.of(PSI_DISRUPTOR, TO_THE_BITTER_END, SCORCHED_EARTH, TERRAN_CIVILIZATION)) {
            LeadershipCardDef def = CATALOG.leadershipCards().get(card);
            assertTrue(LeadershipCardOfferingQuery.isOffered(def), def.printedName() + " should be offered by BW11");
        }
        // LEAD-BW-050: only "Place in your play area" keeps a card in play.
        assertTrue(CATALOG.leadershipCards().get(SCORCHED_EARTH).keepInPlayArea());
        assertFalse(CATALOG.leadershipCards().get(TERRAN_CIVILIZATION).keepInPlayArea());
        assertFalse(CATALOG.leadershipCards().get(PSI_DISRUPTOR).keepInPlayArea());
        assertFalse(CATALOG.leadershipCards().get(TO_THE_BITTER_END).keepInPlayArea());
    }

    // -- To The Bitter End --

    /** {@code RuleId.LEAD_BW_050}: each opponent loses 2 conquest points, never going below zero; the holder keeps his. */
    @Test
    void toTheBitterEndCostsEachOpponentTwoConquestPointsCappedAtZero() {
        GameState state = choosing(Stage.III, RAYNOR)
                .player(withConquestPoints(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), 5))
                .player(withConquestPoints(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), 7))
                .player(withConquestPoints(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK), 1))
                .turnOrder(RAYNOR, KERRIGAN, MENGSK)
                .build();

        DecideOutcome.Decided decided = decided(state, new Command.ChooseLeadershipCard(RAYNOR, TO_THE_BITTER_END));

        assertTrue(decided.events().contains(new Event.ConquestPointsLost(KERRIGAN, 2)));
        assertTrue(decided.events().contains(new Event.ConquestPointsLost(MENGSK, 1)));
        assertFalse(decided.events().stream().anyMatch(
                e -> e instanceof Event.ConquestPointsLost lost && lost.player().equals(RAYNOR)));
    }

    /** Apply-fold: {@code ConquestPointsLost} subtracts exactly its amount. */
    @Test
    void conquestPointsLostSubtractsItsAmount() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(withConquestPoints(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), 7))
                .build();

        GameState next = Applier.apply(state, new Event.ConquestPointsLost(KERRIGAN, 2));

        assertEquals(5, next.players().get(KERRIGAN).conquestPoints());
    }

    // -- Terran Civilization --

    /**
     * {@code RuleId.LEAD_BW_050}: the reveal builds level 3 of all three Terran building tracks for
     * free and arms the card for the next Action Phase.
     */
    @Test
    void terranCivilizationBuildsFreeLevelThreeBuildingsAndArmsTheCard() {
        GameState state = choosing(Stage.III, MENGSK)
                .player(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK))
                .turnOrder(MENGSK)
                .build();

        DecideOutcome.Decided decided = decided(state, new Command.ChooseLeadershipCard(MENGSK, TERRAN_CIVILIZATION));

        var levels = HashTreePMap.<BuildingType, Integer>empty()
                .plus(BuildingType.FIRST, 3).plus(BuildingType.SECOND, 3).plus(BuildingType.THIRD, 3);
        assertTrue(decided.events().contains(
                new Event.BuildingsGrantedByLeadershipCard(MENGSK, TERRAN_CIVILIZATION, levels)));
        assertTrue(decided.events().contains(new Event.LeadershipCardArmed(MENGSK, TERRAN_CIVILIZATION, NEXT_ACTION_PHASE)));
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(levels, next.players().get(MENGSK).buildingLevels());
        assertEquals(HashTreePMap.singleton(TERRAN_CIVILIZATION, NEXT_ACTION_PHASE),
                next.players().get(MENGSK).armedLeadershipCards());
    }

    /**
     * {@code RuleId.LEAD_BW_050}/{@code RuleId.SPO_BW_035}: with the card armed, a revealed
     * Mobilize order executes as a special Build order — treated as special for its whole
     * execution, its token headed back to unused rather than the pool.
     */
    @Test
    void anArmedTerranCivilizationExecutesARevealedOrderAsASpecialBuildOrder() {
        OrderId mobilize = new OrderId(MENGSK, OrderType.MOBILIZE, false, 0);
        GameState state = executing(mobilize, armed(MENGSK, TERRAN_CIVILIZATION));

        DecideOutcome.Decided decided =
                decided(state, new Command.ExecuteOrder(MENGSK, mobilize, Optional.of(OrderType.BUILD), true));

        assertEquals(new Event.OrderExecutedAsSpecialByLeadershipCard(mobilize, TERRAN_CIVILIZATION, OrderType.BUILD),
                decided.events().get(0));
        assertTrue(decided.events().stream().anyMatch(e -> e instanceof Event.BuildingStarted));
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(SpecialOrderQuery.executesAsSpecial(next, CATALOG, mobilize, ABADDON));
    }

    /**
     * {@code RuleId.SPO_BW_035}: a genuinely gold order executed through the card skips the
     * Special Order Pool gate even with the pool full, and its token returns to unused.
     */
    @Test
    void aGoldOrderExecutedThroughTheCardBypassesTheSpecialOrderPool() {
        OrderId goldResearch = new OrderId(MENGSK, OrderType.RESEARCH, true, 0);
        GameState state = executing(goldResearch, armed(MENGSK, TERRAN_CIVILIZATION));

        assertInstanceOf(Rejection.SpecialOrderPoolExhausted.class,
                refused(state, new Command.ExecuteOrder(MENGSK, goldResearch)));
        DecideOutcome.Decided decided =
                decided(state, new Command.ExecuteOrder(MENGSK, goldResearch, Optional.of(OrderType.BUILD), true));

        GameState next = Applier.applyAll(state, decided.events().subList(0, 1));
        assertFalse(SpecialOrderQuery.returnsToSpecialOrderPool(next, CATALOG, goldResearch, ABADDON));
    }

    /**
     * {@code RuleId.LEAD_BW_050}: without the armed card, or naming a type other than Build, or not
     * treating the order as special, the override is refused — the card grants exactly "a special
     * (gold) Build order".
     */
    @Test
    void theOverrideIsRefusedWithoutTheArmedCardOrForAnyOtherShape() {
        OrderId mobilize = new OrderId(MENGSK, OrderType.MOBILIZE, false, 0);
        GameState unarmed = executing(mobilize, PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK));
        GameState armedState = executing(mobilize, armed(MENGSK, TERRAN_CIVILIZATION));
        Rejection expected = new Rejection.OrderTypeOverrideNotGranted(mobilize, RuleId.LEAD_BW_050);

        assertEquals(expected,
                refused(unarmed, new Command.ExecuteOrder(MENGSK, mobilize, Optional.of(OrderType.BUILD), true)));
        assertEquals(expected,
                refused(armedState, new Command.ExecuteOrder(MENGSK, mobilize, Optional.of(OrderType.RESEARCH), true)));
        assertEquals(expected,
                refused(armedState, new Command.ExecuteOrder(MENGSK, mobilize, Optional.of(OrderType.BUILD), false)));
    }

    // -- Scorched Earth Policy --

    /**
     * {@code RuleId.LEAD_BW_050}: the reveal opens two free placements and holds the Regrouping
     * Phase at Step 5 until they are made; the card stays in the play area.
     */
    @Test
    void scorchedEarthPolicyOpensTwoFreePlacementsAndHoldsStepFive() {
        GameState state = choosing(Stage.III, MENGSK)
                .player(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK))
                .turnOrder(MENGSK)
                .planet(ABADDON, 2)
                .base(new BaseId(MENGSK, 0), ABADDON, 0)
                .build();

        DecideOutcome.Decided decided = decided(state, new Command.ChooseLeadershipCard(MENGSK, SCORCHED_EARTH));

        assertTrue(decided.events().contains(new Event.FreeUnitPlacementPending(MENGSK, SCORCHED_EARTH, 2)));
        assertFalse(decided.events().contains(new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS)));
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.players().get(MENGSK).leadershipCardsInPlayArea().contains(SCORCHED_EARTH));
    }

    /** {@code RuleId.LEAD_BW_050}: with no friendly area anywhere, both placements are forfeited at once. */
    @Test
    void scorchedEarthPolicyWithNoFriendlyAreaForfeitsItsPlacements() {
        GameState state = choosing(Stage.III, MENGSK)
                .player(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK))
                .turnOrder(MENGSK)
                .build();

        DecideOutcome.Decided decided = decided(state, new Command.ChooseLeadershipCard(MENGSK, SCORCHED_EARTH));

        assertTrue(decided.events().contains(new Event.FreeUnitPlacementEnded(MENGSK, SCORCHED_EARTH, 2)));
    }

    /**
     * {@code RuleId.LEAD_BW_050}: one unit per command, any mix of the two types; the second
     * placement closes the decision and lets the Regrouping Phase continue to Step 6.
     */
    @Test
    void placingBothFreeUnitsClosesTheDecisionAndResumesTheRegroupingPhase() {
        GameState state = pendingFreeUnits(2);

        DecideOutcome.Decided first =
                decided(state, new Command.PlaceFreeLeadershipUnit(MENGSK, BATTLECRUISER, ABADDON, 0));
        UnitId battlecruiser = new UnitId(MENGSK, BATTLECRUISER, 0);
        assertEquals(List.of(new Event.FreeLeadershipUnitPlaced(MENGSK, SCORCHED_EARTH, battlecruiser, ABADDON, 0)),
                first.events());
        GameState afterFirst = Applier.applyAll(state, first.events());
        assertEquals(1, frame(afterFirst).pendingFreeUnitPlacement().orElseThrow().remaining());

        DecideOutcome.Decided second =
                decided(afterFirst, new Command.PlaceFreeLeadershipUnit(MENGSK, SIEGE_TANK, ABADDON, 1));
        assertTrue(second.events().contains(new Event.FreeUnitPlacementEnded(MENGSK, SCORCHED_EARTH, 0)));
        assertTrue(second.events().contains(new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS)));
        GameState afterSecond = Applier.applyAll(afterFirst, second.events());
        assertTrue(afterSecond.units().containsKey(new UnitId(MENGSK, SIEGE_TANK, 0)));
    }

    /** {@code RuleId.LEAD_BW_050}/{@code RuleId.UNIT_BW_015}: only the printed unit types, only in a friendly area. */
    @Test
    void freePlacementRefusesOtherUnitTypesAndUnfriendlyAreas() {
        GameState state = pendingFreeUnits(2);

        assertEquals(new Rejection.IllegalFreeUnitType(MARINE, RuleId.LEAD_BW_050),
                refused(state, new Command.PlaceFreeLeadershipUnit(MENGSK, MARINE, ABADDON, 0)));
        assertEquals(new Rejection.AreaNotFriendly(ANTIGA_PRIME, 0, RuleId.LEAD_BW_050),
                refused(state, new Command.PlaceFreeLeadershipUnit(MENGSK, BATTLECRUISER, ANTIGA_PRIME, 0)));
        assertEquals(new Rejection.NoFreeUnitPlacementPending(RAYNOR, RuleId.LEAD_BW_050),
                refused(state, new Command.PlaceFreeLeadershipUnit(RAYNOR, BATTLECRUISER, ABADDON, 0)));
    }

    /** {@code RuleId.LEAD_BW_050}: in the play area, the card gives its holder Collateral Damage behind a front-line Battlecruiser. */
    @Test
    void scorchedEarthPolicyInThePlayAreaGrantsCollateralDamageBehindABattlecruiser() {
        Player mengsk = PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK);
        Player withCard = new Player(mengsk.id(), mengsk.faction(), mengsk.conquestPoints(), mengsk.workerPool(),
                mengsk.buildingLevels(), mengsk.moduleCounts(), mengsk.combatCardDrawPile(), mengsk.hand(),
                mengsk.discardPile(), mengsk.technologyDeck(), mengsk.playAreaTechnologies(), false,
                mengsk.resourceTokens(), HashTreePSet.singleton(SCORCHED_EARTH), HashTreePSet.singleton(SCORCHED_EARTH),
                mengsk.specialOrderPool());
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK)
                .player(withCard)
                .build();

        var abilities = BattleQuery.playAreaAbilitiesFor(state, CATALOG, MENGSK);

        assertTrue(abilities.stream().anyMatch(ability -> ability instanceof Ability.GrantsCollateralDamage grant
                && !grant.conditions().isEmpty()));
    }

    // -- Psi-Disruptor --

    /** {@code RuleId.LEAD_BW_050}: the reveal opens the planet choice if the holder controls a unit anywhere, else it is spent. */
    @Test
    void psiDisruptorOpensThePlanetChoiceOnlyWithAUnitOnTheBoard() {
        GameState withUnit = choosing(Stage.III, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .turnOrder(RAYNOR)
                .planet(ABADDON, 2)
                .unit(new UnitId(RAYNOR, MARINE, 0), ABADDON, 0)
                .build();
        GameState withoutUnit = choosing(Stage.III, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .turnOrder(RAYNOR)
                .build();

        assertTrue(decided(withUnit, new Command.ChooseLeadershipCard(RAYNOR, PSI_DISRUPTOR)).events()
                .contains(new Event.PsiDisruptorPlanetChoicePending(RAYNOR, PSI_DISRUPTOR)));
        assertTrue(decided(withoutUnit, new Command.ChooseLeadershipCard(RAYNOR, PSI_DISRUPTOR)).events()
                .contains(new Event.PsiDisruptorImpossible(RAYNOR, PSI_DISRUPTOR)));
    }

    /** {@code RuleId.LEAD_BW_050}: the chosen planet must hold one of the holder's own units. */
    @Test
    void psiDisruptorRefusesAPlanetWithoutAFriendlyUnit() {
        GameState state = psiDisruptorBoard(true).build();

        assertEquals(new Rejection.NoFriendlyUnitOnPlanet(ANTIGA_PRIME, RuleId.LEAD_BW_050),
                refused(state, new Command.ChoosePsiDisruptorPlanet(RAYNOR, ANTIGA_PRIME)));
    }

    /**
     * {@code RuleId.BTL_BG_310}: an opponent with no transport on a route off the planet has no
     * retreat destination, so his units there are destroyed at once and the card resolves.
     */
    @Test
    void anOpponentWithNoRetreatDestinationLosesHisUnitsAtOnce() {
        GameState state = psiDisruptorBoard(false).build();

        DecideOutcome.Decided decided = decided(state, new Command.ChoosePsiDisruptorPlanet(RAYNOR, ABADDON));

        assertTrue(decided.events().contains(
                new Event.PsiDisruptorPlanetChosen(RAYNOR, ABADDON, TreePVector.singleton(KERRIGAN))));
        for (int i = 0; i < 3; i++) {
            assertTrue(decided.events().contains(new Event.UnitDestroyed(KERRIGAN, new UnitId(KERRIGAN, ZERGLING, i), couldNotLeave(UnitLossCause.Obstacle.NO_AREA))));
        }
        assertTrue(decided.events().contains(new Event.PsiDisruptorResolved(RAYNOR)));
        assertTrue(decided.events().contains(new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS)));
    }

    /**
     * {@code RuleId.BTL_BG_300}/{@code RuleId.BTL_BG_310}: an opponent with a transport on the
     * route retreats across it; units beyond the destination's unit limit are destroyed.
     */
    @Test
    void anOpponentWithATransportRetreatsAcrossTheRouteAndLosesTheOverflow() {
        GameState state = psiDisruptorBoard(true)
                .unit(new UnitId(KERRIGAN, ZERGLING, 3), ABADDON, 1)
                .build();

        DecideOutcome.Decided chosen = decided(state, new Command.ChoosePsiDisruptorPlanet(RAYNOR, ABADDON));
        assertFalse(chosen.events().contains(new Event.PsiDisruptorResolved(RAYNOR)));
        GameState awaiting = Applier.applyAll(state, chosen.events());
        assertEquals(new Rejection.NoPsiDisruptorDecisionPending(RAYNOR, RuleId.BTL_BG_300),
                refused(awaiting, new Command.RetreatFromPsiDisruptor(RAYNOR, List.of(), ROUTE, 0)));

        List<UnitId> zerglings = List.of(new UnitId(KERRIGAN, ZERGLING, 3), new UnitId(KERRIGAN, ZERGLING, 2),
                new UnitId(KERRIGAN, ZERGLING, 1), new UnitId(KERRIGAN, ZERGLING, 0));
        DecideOutcome.Decided retreated =
                decided(awaiting, new Command.RetreatFromPsiDisruptor(KERRIGAN, zerglings, ROUTE, 0));

        assertTrue(retreated.events().contains(new Event.UnitMoved(zerglings.get(0), ANTIGA_PRIME, 0)));
        assertTrue(retreated.events().contains(new Event.UnitMoved(zerglings.get(2), ANTIGA_PRIME, 0)));
        assertTrue(retreated.events().contains(new Event.UnitDestroyed(KERRIGAN, zerglings.get(3), couldNotLeave(UnitLossCause.Obstacle.AREA_FULL))));
        assertTrue(retreated.events().contains(new Event.PsiDisruptorResolved(RAYNOR)));
    }

    /** {@code RuleId.BTL_BG_300}: the retreat must name exactly the retreating player's units on the planet. */
    @Test
    void aRetreatNamingTheWrongUnitsIsRefused() {
        GameState state = psiDisruptorBoard(true).build();
        GameState awaiting = Applier.applyAll(state,
                decided(state, new Command.ChoosePsiDisruptorPlanet(RAYNOR, ABADDON)).events());

        assertEquals(new Rejection.PsiDisruptorRetreatUnitsMismatch(ABADDON, RuleId.BTL_BG_300),
                refused(awaiting, new Command.RetreatFromPsiDisruptor(
                        KERRIGAN, List.of(new UnitId(KERRIGAN, ZERGLING, 0)), ROUTE, 0)));
    }

    // -- fixtures --

    private static GameStateBuilder choosing(Stage stage, PlayerId chooser) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(chooser)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new PendingLeadershipChoice(stage, HashTreePSet.singleton(chooser)))));
    }

    private static GameState executing(OrderId order, Player owner) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK)
                .player(owner)
                .planet(ABADDON, 2)
                .base(new BaseId(MENGSK, 0), ABADDON, 0)
                .unit(new UnitId(MENGSK, MARINE, 0), ABADDON, 0)
                .order(order, ABADDON)
                .stack(new Frame.ExecutionFrame(MENGSK, Optional.of(order)))
                .build();
    }

    private static GameState pendingFreeUnits(int remaining) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .base(new BaseId(MENGSK, 0), ABADDON, 0)
                .unit(new UnitId(MENGSK, MARINE, 0), ABADDON, 1)
                .stack(new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS)
                        .withPendingFreeUnitPlacement(Optional.of(
                                new Frame.PendingFreeUnitPlacement(MENGSK, SCORCHED_EARTH, remaining))))
                .build();
    }

    /** Raynor (one Marine) and Kerrigan (three Zerglings) share Abaddon; Antiga Prime sits across the route. */
    private static GameStateBuilder psiDisruptorBoard(boolean kerriganHasTransport) {
        GameStateBuilder builder = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(ANTIGA_PRIME, Side.WEST))
                .unit(new UnitId(RAYNOR, MARINE, 0), ABADDON, 0)
                .unit(new UnitId(KERRIGAN, ZERGLING, 0), ABADDON, 1)
                .unit(new UnitId(KERRIGAN, ZERGLING, 1), ABADDON, 1)
                .unit(new UnitId(KERRIGAN, ZERGLING, 2), ABADDON, 1)
                // Keeps Kerrigan in the game when every unit on Abaddon is lost (WIN-BG-090).
                .unit(new UnitId(KERRIGAN, ZERGLING, 5), ANTIGA_PRIME, 2)
                .stack(new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS)
                        .withPendingPsiDisruptor(Optional.of(
                                new Frame.PendingPsiDisruptor.ChoosingPlanet(RAYNOR, PSI_DISRUPTOR))));
        if (kerriganHasTransport) {
            builder.transport(new TransportId(KERRIGAN, 0), ROUTE);
        }
        return builder;
    }

    private static Player armed(PlayerId id, LeadershipCardId card) {
        Faction faction = card.faction();
        return PlaytestFixtures.minimalPlayer(id, faction)
                .withArmedLeadershipCards(HashTreePMap.singleton(card, NEXT_ACTION_PHASE));
    }

    private static Player withConquestPoints(Player player, int conquestPoints) {
        return new Player(player.id(), player.faction(), conquestPoints, player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(),
                player.specialOrderPool());
    }

    private static Frame.RegroupingFrame frame(GameState state) {
        return (Frame.RegroupingFrame) state.flow().stack().get(0);
    }

    private static DecideOutcome.Decided decided(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command));
    }

    private static Rejection refused(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG, command)).rejection();
    }
}
