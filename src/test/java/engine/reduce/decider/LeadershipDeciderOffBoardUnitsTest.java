package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Cost;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.ResourceCardId;
import engine.state.UnitId;
import engine.state.UnitLocation;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;

/**
 * BW3.11's two off-board (D11) Stage I cards: Covert Operations ({@code LeadershipCardEffect
 * .HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard}) and Conclave Fleet ({@code
 * HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal}, Decision D12's first real consumer).
 */
class LeadershipDeciderOffBoardUnitsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlayerId ALDARIS = new PlayerId("aldaris");
    private static final PlanetId TARSONIS = new PlanetId("tarsonis");
    private static final LeadershipCardId COVERT_OPERATIONS = new LeadershipCardId(Faction.RAYNOR, Stage.I, 0);
    private static final LeadershipCardId CONCLAVE_FLEET = new LeadershipCardId(Faction.ALDARIS, Stage.I, 0);
    private static final engine.catalog.UnitDefId GHOST = new engine.catalog.UnitDefId("terran_ghost");
    private static final engine.catalog.UnitDefId DRAGOON = new engine.catalog.UnitDefId("protoss_dragoon");

    private static Player withChosenCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card), HashTreePMap.empty());
    }

    // -- Covert Operations: the mandatory initial grant --

    @Test
    void choosingCovertOperationsMintsThreeGhostsHeldOnTheCard() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .stack(new Frame.SetupFrame(
                        engine.state.SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, Optional.empty(),
                        org.pcollections.TreePVector.empty(),
                        Optional.of(new engine.state.PendingLeadershipChoice(Stage.I, HashTreePSet.singleton(RAYNOR)))))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(RAYNOR, COVERT_OPERATIONS));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.UnitsMintedOnLeadershipCard minted = decided.events().stream()
                .filter(e -> e instanceof Event.UnitsMintedOnLeadershipCard)
                .map(e -> (Event.UnitsMintedOnLeadershipCard) e)
                .findFirst()
                .orElseThrow();
        assertEquals(3, minted.units().size());
        GameState next = Applier.applyAll(state, decided.events());
        for (UnitId id : minted.units()) {
            assertEquals(GHOST, id.type());
            assertEquals(
                    new UnitLocation.HeldOnLeadershipCard(COVERT_OPERATIONS), next.units().get(id).location());
        }
    }

    // -- Covert Operations: Mobilize-time move-off-card --

    private static GameState mobilizeStateWithGhostsHeld() {
        UnitId ghost0 = new UnitId(RAYNOR, GHOST, 0);
        UnitId ghost1 = new UnitId(RAYNOR, GHOST, 1);
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), COVERT_OPERATIONS))
                .planet(TARSONIS, 3)
                .base(new BaseId(RAYNOR, 0), TARSONIS, 0)
                .stack(new Frame.MobilizeFrame(order, TARSONIS), new Frame.ExecutionFrame(RAYNOR, Optional.of(order)))
                .order(order, TARSONIS)
                .build();
        return Applier.apply(state, new Event.UnitsMintedOnLeadershipCard(
                RAYNOR, COVERT_OPERATIONS, HashTreePSet.from(List.of(ghost0, ghost1))));
    }

    @Test
    void movingHeldGhostsOntoTheActivePlanetIsAccepted() {
        GameState state = mobilizeStateWithGhostsHeld();
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        UnitId ghost0 = new UnitId(RAYNOR, GHOST, 0);
        UnitId ghost1 = new UnitId(RAYNOR, GHOST, 1);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnitsFromLeadershipCard(
                RAYNOR, order, HashTreePSet.from(List.of(ghost0, ghost1)), 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.units().get(ghost0).inArea().isPresent());
        assertEquals(TARSONIS, next.units().get(ghost0).inArea().get().planet());
        Frame.MobilizeFrame frame = assertInstanceOf(Frame.MobilizeFrame.class, next.flow().stack().get(0));
        assertTrue(frame.movedThisOrder().containsAll(List.of(ghost0, ghost1)));
    }

    @Test
    void movingUnitsNotHeldOnTheCardIsRefused() {
        GameState state = mobilizeStateWithGhostsHeld();
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        UnitId notHeld = new UnitId(RAYNOR, GHOST, 99);

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.MoveUnitsFromLeadershipCard(RAYNOR, order, HashTreePSet.singleton(notHeld), 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotHeldOnLeadershipCard(RuleId.MOB_BG_030), refused.rejection());
    }

    /**
     * {@code RuleId.MOD_BW_130}'s static clause: Tarsonis area 0's printed limit is 3; one Zergling
     * and one printed Assist unit ({@code TERRAN_SCIENCE_VESSEL}, Raynor's own race's Assist unit)
     * already occupy it, so moving both held Ghosts off the card would ordinarily overflow it by
     * one — but Raynor owns an Assist module, and {@code ConstructionQuery
     * .effectiveOwnUnitCountInAreaExcluding} discounts the resident Science Vessel, so the move fits.
     */
    @Test
    void movingHeldGhostsDiscountsAResidentAssistUnitWhenTheModuleIsOwned() {
        UnitId ghost0 = new UnitId(RAYNOR, GHOST, 0);
        UnitId ghost1 = new UnitId(RAYNOR, GHOST, 1);
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        engine.catalog.UnitDefId scienceVessel = new engine.catalog.UnitDefId("terran_science_vessel");
        Player raynor = PlaytestFixtures.withModule(
                withChosenCard(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), COVERT_OPERATIONS),
                ModuleType.ASSIST);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(raynor)
                .planet(TARSONIS, 3)
                .base(new BaseId(RAYNOR, 0), TARSONIS, 0)
                .unit(new UnitId(RAYNOR, GHOST, 2), TARSONIS, 0)
                .unit(new UnitId(RAYNOR, scienceVessel, 0), TARSONIS, 0)
                .stack(new Frame.MobilizeFrame(order, TARSONIS), new Frame.ExecutionFrame(RAYNOR, Optional.of(order)))
                .order(order, TARSONIS)
                .build();
        state = Applier.apply(state, new Event.UnitsMintedOnLeadershipCard(
                RAYNOR, COVERT_OPERATIONS, HashTreePSet.from(List.of(ghost0, ghost1))));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnitsFromLeadershipCard(
                RAYNOR, order, HashTreePSet.from(List.of(ghost0, ghost1)), 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitsMovedFromLeadershipCard(
                        RAYNOR, COVERT_OPERATIONS, HashTreePSet.from(List.of(ghost0, ghost1)), TARSONIS, 0)),
                decided.events());
    }

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");

    /**
     * Raynor holding both Ghosts on Covert Operations mid-Mobilize on Tarsonis, with Kerrigan's
     * Zerglings in area 2 and, when {@code alreadyAttackingArea1}, a Raynor Marine already moved in
     * against a Zergling in area 1.
     */
    private static GameState covertOperationsAgainstKerrigan(boolean alreadyAttackingArea1) {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        engine.catalog.UnitDefId zergling = new engine.catalog.UnitDefId("zerg_zergling");
        GameStateBuilder builder = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, KERRIGAN)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), COVERT_OPERATIONS))
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(TARSONIS, 3)
                .base(new BaseId(RAYNOR, 0), TARSONIS, 0)
                .unit(new UnitId(KERRIGAN, zergling, 0), TARSONIS, 2)
                .stack(new Frame.MobilizeFrame(order, TARSONIS), new Frame.ExecutionFrame(RAYNOR, Optional.of(order)))
                .order(order, TARSONIS);
        if (alreadyAttackingArea1) {
            builder = builder
                    .unit(new UnitId(KERRIGAN, zergling, 1), TARSONIS, 1)
                    .unit(new UnitId(RAYNOR, new engine.catalog.UnitDefId("terran_marine"), 0), TARSONIS, 1);
        }
        return Applier.apply(builder.build(), new Event.UnitsMintedOnLeadershipCard(RAYNOR, COVERT_OPERATIONS,
                HashTreePSet.from(List.of(new UnitId(RAYNOR, GHOST, 0), new UnitId(RAYNOR, GHOST, 1)))));
    }

    /** {@code MOB-BG-060}: the held Ghosts may be the attack itself, into an enemy area. */
    @Test
    void movingHeldGhostsIntoAnEnemyAreaAsTheAttackIsAccepted() {
        GameState state = covertOperationsAgainstKerrigan(false);
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        var ghosts = HashTreePSet.from(List.of(new UnitId(RAYNOR, GHOST, 0), new UnitId(RAYNOR, GHOST, 1)));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.MoveUnitsFromLeadershipCard(RAYNOR, order, ghosts, 2));

        assertInstanceOf(DecideOutcome.Decided.class, outcome);
    }

    /**
     * rulesEngine#51, {@code MOB-BG-060}: once Raynor attacks area 1, the Ghosts may not land in a
     * second enemy area (area 2) — they move "as if they were on the planet".
     */
    @Test
    void movingHeldGhostsIntoASecondEnemyAreaIsRefused() {
        GameState state = covertOperationsAgainstKerrigan(true);
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        var ghosts = HashTreePSet.from(List.of(new UnitId(RAYNOR, GHOST, 0), new UnitId(RAYNOR, GHOST, 1)));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.MoveUnitsFromLeadershipCard(RAYNOR, order, ghosts, 2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SecondEnemyAreaThisOrder(TARSONIS, 2, RuleId.MOB_BG_060), refused.rejection());
    }

    /** {@code MOB-BG-060}: an undefended enemy base is an enemy area too, entered first or second. */
    @Test
    void heldGhostsAndAnUndefendedBaseShareTheOneEnemyArea() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        UnitId marine = new UnitId(RAYNOR, new engine.catalog.UnitDefId("terran_marine"), 0);
        UnitId ghost0 = new UnitId(RAYNOR, GHOST, 0);
        GameState start = Applier.apply(new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, KERRIGAN)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), COVERT_OPERATIONS))
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(TARSONIS, 3)
                .unit(marine, TARSONIS, 0)
                .base(new BaseId(KERRIGAN, 0), TARSONIS, 1)
                .base(new BaseId(KERRIGAN, 1), TARSONIS, 2)
                .stack(new Frame.MobilizeFrame(order, TARSONIS), new Frame.ExecutionFrame(RAYNOR, Optional.of(order)))
                .order(order, TARSONIS)
                .build(), new Event.UnitsMintedOnLeadershipCard(RAYNOR, COVERT_OPERATIONS, HashTreePSet.singleton(ghost0)));
        Command moveMarine = new Command.MoveUnit(RAYNOR, order, marine, 1);
        Command moveGhost = new Command.MoveUnitsFromLeadershipCard(RAYNOR, order, HashTreePSet.singleton(ghost0), 2);

        DecideOutcome.Decided marineFirst =
                assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(start, CATALOG, moveMarine));
        assertEquals(new Rejection.SecondEnemyAreaThisOrder(TARSONIS, 2, RuleId.MOB_BG_060),
                assertInstanceOf(DecideOutcome.Refused.class,
                        Decider.decide(Applier.applyAll(start, marineFirst.events()), CATALOG, moveGhost)).rejection());

        DecideOutcome.Decided ghostFirst =
                assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(start, CATALOG, moveGhost));
        assertEquals(new Rejection.SecondEnemyAreaThisOrder(TARSONIS, 1, RuleId.MOB_BG_060),
                assertInstanceOf(DecideOutcome.Refused.class,
                        Decider.decide(Applier.applyAll(start, ghostFirst.events()), CATALOG, moveMarine)).rejection());
    }

    /** {@code MOB-BG-090}: joining the one attacked area uses the attacker's own count against the expanded limit. */
    @Test
    void movingHeldGhostsIntoTheAttackedAreaIsAccepted() {
        GameState state = covertOperationsAgainstKerrigan(true);
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        var ghosts = HashTreePSet.from(List.of(new UnitId(RAYNOR, GHOST, 0), new UnitId(RAYNOR, GHOST, 1)));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.MoveUnitsFromLeadershipCard(RAYNOR, order, ghosts, 1));

        assertInstanceOf(DecideOutcome.Decided.class, outcome);
    }

    /** {@code UNIT-BW-015}: the (ground) Ghosts may not land in Moria's flying-only area 4. */
    @Test
    void movingHeldGhostsIntoAFlyingOnlyAreaIsRefused() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        PlanetId moria = new PlanetId(CatalogFixtures.MORIA.name());
        UnitId ghost0 = new UnitId(RAYNOR, GHOST, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), COVERT_OPERATIONS))
                .planet(moria, 5)
                .base(new BaseId(RAYNOR, 0), moria, 0)
                .stack(new Frame.MobilizeFrame(order, moria), new Frame.ExecutionFrame(RAYNOR, Optional.of(order)))
                .order(order, moria)
                .build();
        state = Applier.apply(state, new Event.UnitsMintedOnLeadershipCard(
                RAYNOR, COVERT_OPERATIONS, HashTreePSet.singleton(ghost0)));

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.MoveUnitsFromLeadershipCard(RAYNOR, order, HashTreePSet.singleton(ghost0), 4));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsUnitType(moria, 4, RuleId.UNIT_BW_015), refused.rejection());
    }

    // -- Conclave Fleet: D12 reaction --

    private static GameState reactionStateWithUnitsHeld() {
        UnitId dragoon0 = new UnitId(ALDARIS, DRAGOON, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), CONCLAVE_FLEET))
                .planet(TARSONIS, 3)
                .base(new BaseId(ALDARIS, 0), TARSONIS, 0)
                .stack(new Frame.ExecutionFrame(ALDARIS, Optional.empty(), HashTreePSet.singleton(ALDARIS)))
                .build();
        return Applier.apply(state, new Event.UnitsMintedOnLeadershipCard(
                ALDARIS, CONCLAVE_FLEET, HashTreePSet.singleton(dragoon0)));
    }

    @Test
    void usingTheReactionMovesUnitsIntoAFriendlyBaseAreaAndDrainsTheRoster() {
        GameState state = reactionStateWithUnitsHeld();
        UnitId dragoon0 = new UnitId(ALDARIS, DRAGOON, 0);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseConclaveFleetReaction(
                ALDARIS, HashTreePSet.singleton(dragoon0), TARSONIS, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.units().get(dragoon0).inArea().isPresent());
        Frame.ExecutionFrame frame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertTrue(frame.pendingOrderRevealReactions().isEmpty());
    }

    @Test
    void usingTheReactionForAnAreaWithNoOwnBaseIsRefused() {
        GameState state = reactionStateWithUnitsHeld();
        UnitId dragoon0 = new UnitId(ALDARIS, DRAGOON, 0);

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.UseConclaveFleetReaction(ALDARIS, HashTreePSet.singleton(dragoon0), TARSONIS, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoFriendlyBase(TARSONIS, RuleId.EXEC_BG_030), refused.rejection());
    }

    @Test
    void usingTheReactionWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), CONCLAVE_FLEET))
                .stack(new Frame.ExecutionFrame(ALDARIS, Optional.empty()))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseConclaveFleetReaction(
                ALDARIS, HashTreePSet.empty(), TARSONIS, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoOrderRevealReactionPending(ALDARIS, RuleId.EXEC_BG_030), refused.rejection());
    }

    // -- Build-redirect: Command.BuildUnitOntoLeadershipCard --

    @Test
    void buildingOntoConclaveFleetAcceptsAnyUnitType() {
        OrderId order = new OrderId(ALDARIS, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), CONCLAVE_FLEET))
                .planet(TARSONIS, 3)
                .base(new BaseId(ALDARIS, 0), TARSONIS, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, TARSONIS, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(ALDARIS, Optional.of(order)))
                .order(order, TARSONIS)
                .build();
        Payment payment = new Payment(Map.of(), Map.of());

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.BuildUnitOntoLeadershipCard(ALDARIS, order, DRAGOON, CONCLAVE_FLEET, payment, false));

        // Unlocked-ness / payment aside, the card itself must accept the type: assert we reach a
        // real outcome (not the destination-specific rejection) either way.
        if (outcome instanceof DecideOutcome.Refused refused) {
            assertTrue(!(refused.rejection() instanceof Rejection.IllegalLeadershipCardBuildDestination));
        }
    }

    @Test
    void buildingOntoCovertOperationsRefusesTheWrongUnitType() {
        OrderId order = new OrderId(RAYNOR, OrderType.BUILD, false, 0);
        Player raynorWithBarracks = withChosenCard(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), COVERT_OPERATIONS);
        raynorWithBarracks = new Player(
                raynorWithBarracks.id(), raynorWithBarracks.faction(), raynorWithBarracks.conquestPoints(),
                raynorWithBarracks.workerPool(),
                org.pcollections.HashTreePMap.<engine.state.BuildingType, Integer>empty()
                        .plus(engine.state.BuildingType.FIRST, 1),
                raynorWithBarracks.moduleCounts(), raynorWithBarracks.combatCardDrawPile(), raynorWithBarracks.hand(),
                raynorWithBarracks.discardPile(), raynorWithBarracks.technologyDeck(),
                raynorWithBarracks.playAreaTechnologies(), raynorWithBarracks.eliminated(),
                raynorWithBarracks.resourceTokens(), raynorWithBarracks.chosenLeadershipCards(),
                raynorWithBarracks.leadershipCardsInPlayArea(), raynorWithBarracks.specialOrderPool());
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(raynorWithBarracks)
                .planet(TARSONIS, 3)
                .base(new BaseId(RAYNOR, 0), TARSONIS, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, TARSONIS, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(RAYNOR, Optional.of(order)))
                .order(order, TARSONIS)
                .build();
        Payment payment = new Payment(Map.of(), Map.of());
        engine.catalog.UnitDefId marine = new engine.catalog.UnitDefId("terran_marine");

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.BuildUnitOntoLeadershipCard(RAYNOR, order, marine, COVERT_OPERATIONS, payment, false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardBuildDestination(COVERT_OPERATIONS, RuleId.BLD_BG_110),
                refused.rejection());
    }

    /**
     * {@code SET-BW-008} (BW9.17, the {@code broodWarUnitOverlays()} full sweep): Conclave Fleet's
     * own build-onto-card path — unlike an ordinary {@code Command.BuildUnit}, which for a
     * tech-required unit like Archon always pays the owning Technology card's own printed cost
     * (D11's own Javadoc) — pays {@code catalog.units()}'s flat cost instead, so this is the one
     * reachable path where Protoss Archon's own {@code broodWarUnitOverlays()} cost (2 gas,
     * against the base game's printed 1 gas) actually governs a real payment.
     */
    @Test
    void buildingArchonOntoConclaveFleetPaysItsCostForTheGoverningRuleset() {
        OrderId order = new OrderId(ALDARIS, OrderType.BUILD, false, 0);
        engine.catalog.UnitDefId archon = CatalogFixtures.PROTOSS_ARCHON;
        ResourceCardId gas = new ResourceCardId.PermanentResourceId(ALDARIS, 1);
        CardId summonArchon = techCardNamed("Summon Archon");
        CardId summonArchonAndDarkArchon = techCardNamed("Summon Archon and Dark Archon");

        GameState baseGameState = archonBuilderState(order, summonArchon, false);
        DecideOutcome baseGameOutcome = Decider.decide(baseGameState, CATALOG, new Command.BuildUnitOntoLeadershipCard(
                ALDARIS, order, archon, CONCLAVE_FLEET, new Payment(Map.of(gas, 1)), false));
        assertInstanceOf(DecideOutcome.Decided.class, baseGameOutcome, "1 gas is the Archon's own printed base-game cost");

        GameState broodWarState = archonBuilderState(order, summonArchonAndDarkArchon, true);
        DecideOutcome underpaidOutcome = Decider.decide(broodWarState, CATALOG, new Command.BuildUnitOntoLeadershipCard(
                ALDARIS, order, archon, CONCLAVE_FLEET, new Payment(Map.of(gas, 1)), false));
        DecideOutcome.Refused refusedForOneGas = assertInstanceOf(DecideOutcome.Refused.class, underpaidOutcome);
        assertEquals(new Rejection.IncorrectResourcePayment(new Cost(0, 2), RuleId.RES_BG_020), refusedForOneGas.rejection(),
                "the overlay's own 2-gas cost, not the base game's 1-gas cost, is what payment is checked against");
        DecideOutcome broodWarOutcome = Decider.decide(broodWarState, CATALOG, new Command.BuildUnitOntoLeadershipCard(
                ALDARIS, order, archon, CONCLAVE_FLEET, new Payment(Map.of(gas, 2)), false));
        assertInstanceOf(DecideOutcome.Decided.class, broodWarOutcome, "2 gas is the Archon's own broodWarUnitOverlays() cost");
    }

    private static GameState archonBuilderState(OrderId order, CardId archonUnlockTech, boolean broodWar) {
        Player aldaris = new Player(
                ALDARIS, Faction.ALDARIS, 0, new WorkerPool(3, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), org.pcollections.TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.singleton(archonUnlockTech), false, HashTreePMap.empty(),
                HashTreePSet.singleton(CONCLAVE_FLEET), HashTreePSet.singleton(CONCLAVE_FLEET), HashTreePMap.empty());
        return new GameStateBuilder()
                .broodWar(broodWar)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS)
                .player(aldaris)
                .planet(TARSONIS, 3)
                .base(new BaseId(ALDARIS, 0), TARSONIS, 0)
                .stack(new Frame.BuildFrame(BuildStep.UNITS, order, TARSONIS, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(ALDARIS, Optional.of(order)))
                .order(order, TARSONIS)
                .build();
    }

    private static CardId techCardNamed(String techName) {
        for (CardDef card : CATALOG.cards().values()) {
            if (card instanceof CardDef.TechnologyCard tech && tech.techName().equals(techName)) {
                return tech.id();
            }
        }
        throw new IllegalStateException("no such tech card: " + techName);
    }
}
