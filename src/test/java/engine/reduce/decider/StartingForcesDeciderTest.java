package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Side;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BuildingType;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.SetupStep;
import engine.state.TransportId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code GAL-BG-140}/{@code GAL-BG-150}/{@code GAL-BG-160}, {@code UNIT-BG-010}/{@code UNIT-BG-020}
 * (M6.7, docs/plans/m6-setup-galaxy-plan.md): {@code Command.PlaceStartingForces}'s legality, and
 * {@code SetupDecider#resolveAutoSteps}'s own step conclusion. Fixtures are built directly with
 * {@link GameStateBuilder}, the same "hand-placed geometry" convention {@code
 * ZAxisRouteDeciderTest}/{@code GalaxyPlacementDeciderTest} already use.
 */
class StartingForcesDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final PlayerId PLAYER_1 = new PlayerId("player1");
    private static final PlayerId PLAYER_2 = new PlayerId("player2");

    // Abaddon: areaCount 2, connectorSides {EAST, WEST}, unitLimitPerArea [3, 4].
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    // Torus: areaCount 4, connectorSides {NORTH, EAST, SOUTH, WEST}, unitLimitPerArea [2, 4, 2, 2].
    private static final PlanetId TORUS = new PlanetId("torus");
    // Vyctor V: areaCount 2, connectorSides {EAST, SOUTH, WEST} — used only as an unconnected planet.
    private static final PlanetId VYCTOR_V = new PlanetId("vyctor_v");

    private static Player player(PlayerId id, Faction faction) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    // -- GAL-BG-140/150/160: Command.PlaceStartingForces legality --

    @Test
    void aLegalPlacementFoldsAStartingForcesPlacedEvent() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0, 0, 1, 1), new RouteId(0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.StartingForcesPlaced(
                        PLAYER_1, ABADDON,
                        Map.of(
                                new UnitId(PLAYER_1, CatalogFixtures.ZERG_ZERGLING, 0), 0,
                                new UnitId(PLAYER_1, CatalogFixtures.ZERG_ZERGLING, 1), 0,
                                new UnitId(PLAYER_1, CatalogFixtures.ZERG_ZERGLING, 2), 0,
                                new UnitId(PLAYER_1, CatalogFixtures.ZERG_ZERGLING, 3), 1,
                                new UnitId(PLAYER_1, CatalogFixtures.ZERG_HYDRALISK, 0), 1),
                        Map.of(new TransportId(PLAYER_1, 0), new RouteId(0)), 8)),
                decided.events());
    }

    /**
     * {@code RuleId.UNIT_BW_015} (BW4.2): a ground-only starting roster (every base-game Overmind
     * unit is {@code UnitType.GROUND}) may not place a unit in Avernus Station's area 1, its one
     * {@code FLYING_ONLY} area. Still a refusal: Avernus Station's two ground areas hold 7 between
     * them, so the five-unit roster fits and stranding one is the player's error, not the board's
     * — see {@link #aRosterThatCannotFitOnItsBasePlanetStillPlacesWhatItCan} for the case where it
     * genuinely cannot fit.
     */
    @Test
    void placingAGroundUnitInAFlyingOnlyAreaIsRefused() {
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .planet(avernus, 3)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_1, 0), avernus, 0)
                .route(new RouteId(0), new RouteEndpoint(avernus, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0, 0, 1, 0), new RouteId(0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsUnitType(avernus, 1, RuleId.UNIT_BW_015), refused.rejection());
    }

    /**
     * {@code RuleId.GAL_BW_145} x {@code RuleId.GAL_BG_160} x {@code RuleId.UNIT_BW_015}
     * (rulesEngine#27 deadlock 2): the regression this reading exists to prevent.
     *
     * <p>Erebus Station is one 3-capacity flying-only area and one 4-capacity ground-only area, and
     * every printed Stage I roster is all-ground — The Overmind's is five units. {@code GAL-BW-145}
     * places the roster on the ONE planet holding the player's base and nowhere else, so when
     * refusing, EVERY assignment of those five units was refused: no seat had a legal command and
     * Setup could not be driven past this step. Now the four that fit are placed and the fifth is
     * reported unplaced, whichever area the player assigned it to.
     */
    @Test
    void aRosterThatCannotFitOnItsBasePlanetStillPlacesWhatItCan() {
        PlanetId erebus = new PlanetId(CatalogFixtures.EREBUS_STATION.name());
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .planet(erebus, 2)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_1, 0), erebus, 1)
                .route(new RouteId(0), new RouteEndpoint(erebus, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();

        // Every unit into area 1, the only ground area: four fit, the fifth does not.
        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(1, 1, 1, 1, 1), new RouteId(0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.StartingForcesPlaced placed =
                assertInstanceOf(Event.StartingForcesPlaced.class, decided.events().get(0));
        assertEquals(4, placed.unitAreas().size());
        assertEquals(1, placed.unplaced().size());
        // The transport and the workers are unaffected by the units that could not be placed.
        assertEquals(1, placed.transports().size());
        assertEquals(8, placed.workersGranted());
    }

    /**
     * The other half of the same rule: even on a planet that cannot hold the whole roster, an
     * assignment that strands MORE units than it has to is refused. Erebus Station's area 0 is
     * flying-only, so sending the roster there places nothing at all when four units could have
     * been placed in area 1.
     */
    @Test
    void aRosterThatCannotFitStillMayNotStrandMoreUnitsThanNecessary() {
        PlanetId erebus = new PlanetId(CatalogFixtures.EREBUS_STATION.name());
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .planet(erebus, 2)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_1, 0), erebus, 1)
                .route(new RouteId(0), new RouteEndpoint(erebus, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0, 0, 0, 0), new RouteId(0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsUnitType(erebus, 0, RuleId.UNIT_BW_015), refused.rejection());
    }

    /**
     * {@code RuleId.GAL_BW_145}: under Brood War, the roster/worker grant comes from {@code
     * player}'s own chosen Stage I Leadership card instead of his (structurally empty)
     * {@code FactionSheetDef} — Overmind's "The Swarm" (index 2) prints "4 zergling;1 hydralisk",
     * 8 workers, matching {@link #aLegalPlacementFoldsAStartingForcesPlacedEvent}'s own base-game
     * fixture in shape but not roster, proving the source genuinely switched.
     */
    @Test
    void aBroodWarPlacementSourcesTheRosterFromTheChosenStageOneCard() {
        engine.state.LeadershipCardId theSwarm = new engine.state.LeadershipCardId(Faction.OVERMIND, engine.catalog.Stage.I, 2);
        Player overmindPlayer = new Player(
                PLAYER_1, Faction.OVERMIND, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.singleton(theSwarm),
                HashTreePSet.singleton(theSwarm), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(overmindPlayer)
                .player(player(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0, 0, 1, 1), new RouteId(0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.StartingForcesPlaced(
                        PLAYER_1, ABADDON,
                        Map.of(
                                new UnitId(PLAYER_1, CatalogFixtures.ZERG_ZERGLING, 0), 0,
                                new UnitId(PLAYER_1, CatalogFixtures.ZERG_ZERGLING, 1), 0,
                                new UnitId(PLAYER_1, CatalogFixtures.ZERG_ZERGLING, 2), 0,
                                new UnitId(PLAYER_1, CatalogFixtures.ZERG_ZERGLING, 3), 1,
                                new UnitId(PLAYER_1, CatalogFixtures.ZERG_HYDRALISK, 0), 1),
                        Map.of(new TransportId(PLAYER_1, 0), new RouteId(0)), 8)),
                decided.events());
    }

    @Test
    void onlyTheCurrentPlacerMayPlaceStartingForces() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_2, 0), TORUS, 0)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_2, List.of(0, 0), new RouteId(0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(PLAYER_1, PLAYER_2, RuleId.GAL_BG_140), refused.rejection());
    }

    @Test
    void wrongSetupStepIsRefused() {
        // PLACE_PLANETS_ROUND_1, not PLACE_Z_AXIS_ROUTES: an empty pendingZAxisRoutePlacement
        // would itself look "concluded" to decide's pre-dispatch cascade (see SetupDecider's
        // Javadoc) and auto-advance straight past the step under test before dispatch ever runs.
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_PLANETS_ROUND_1))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0), new RouteId(0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongSetupStep(SetupStep.PLACE_PLANETS_ROUND_1, RuleId.GAL_BG_140), refused.rejection());
    }

    @Test
    void wrongPhaseIsRefusedOutsideSetup() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.PlanningFrame(TreePVector.empty()))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0), new RouteId(0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongPhase(RuleId.GAL_BG_140), refused.rejection());
    }

    @Test
    void aRosterCountMismatchIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(0), new RouteId(0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.StartingUnitCountMismatch(5, 1, RuleId.GAL_BG_140), refused.rejection());
    }

    @Test
    void anOutOfRangeAreaIndexIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0, 0, 0, 5), new RouteId(0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaIndexOutOfRange(ABADDON, 5, RuleId.GAL_BG_160), refused.rejection());
    }

    /**
     * {@code RuleId.UNIT_BG_010}/{@code RuleId.UNIT_BG_020}: an already-present unit (never a base)
     * counts toward the area's printed limit alongside this command's own assignments. Still a
     * refusal — Torus's other three areas have room, so piling the whole roster into area 0 strands
     * units the board could have held.
     */
    @Test
    void exceedingTheAreaUnitLimitIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_1, 0), TORUS, 0) // Torus area 0's limit is 2
                .unit(new UnitId(PLAYER_2, CatalogFixtures.TERRAN_MARINE, 0), TORUS, 0)
                .route(new RouteId(0), new RouteEndpoint(TORUS, Side.NORTH), new RouteEndpoint(ABADDON, Side.EAST))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0, 0, 0, 0), new RouteId(0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(TORUS, 0, 2, RuleId.GAL_BG_160), refused.rejection());
    }

    @Test
    void aRouteNotConnectedToTheBasePlanetIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .planet(VYCTOR_V, 2)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .route(new RouteId(0), new RouteEndpoint(TORUS, Side.NORTH), new RouteEndpoint(VYCTOR_V, Side.EAST))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0, 0, 1, 1), new RouteId(0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RouteNotConnected(new RouteId(0), RuleId.GAL_BG_140), refused.rejection());
    }

    // -- GAL-BG-140: resolveAutoSteps concludes the step once everyone has placed --

    @Test
    void resolveAutoStepsDoesNothingWhileAPlayerStillOwesStartingForces() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(List.of(), events);
    }

    /**
     * {@code SetupStep.SPLIT_DECKS}/{@code DRAW_STARTING_HANDS} (M6.8) are both zero-agency with no
     * interactive step after either, so {@code resolveAutoSteps} never rests at {@code
     * SetupStepAdvanced(SPLIT_DECKS)} alone once every seat has placed his starting forces — it
     * cascades straight through both steps into the game's first-ever {@code Frame.PlanningFrame}
     * in this same call, the exact gap {@code SetupDeciderStartingHandsTest} covers in full; this
     * test only re-confirms the trigger ("everyone has placed") still concludes {@code
     * PLACE_STARTING_FORCES} correctly now that the cascade continues past it.
     */
    @Test
    void resolveAutoStepsCascadesPastSplitDecksIntoTheFirstPlanningFrameOnceEverySeatHasPlaced() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(player(PLAYER_1, Faction.OVERMIND))
                .player(player(PLAYER_2, Faction.RAYNOR))
                .transport(new TransportId(PLAYER_1, 0), new RouteId(0))
                .transport(new TransportId(PLAYER_2, 0), new RouteId(0))
                .build();

        List<Event> events = SetupDecider.resolveAutoSteps(state, CATALOG);

        assertEquals(new Event.SetupStepAdvanced(SetupStep.SPLIT_DECKS), events.get(0));
        GameState next = Applier.applyAll(state, events);
        assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(0));
    }
}
