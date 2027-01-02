package engine.reduce.decider;

import static engine.UnitLossFixtures.givenUp;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.EngineImpl;
import engine.catalog.CatalogFixtures;
import engine.catalog.Side;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ConstructionQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BuildingType;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * M11.3 (unit-gift cards): {@code Decider.decide} tests for {@code EventCardDecider.decidePlayEventCard}'s
 * new {@code EventCardEffect.GainUnits}/{@code GainUnitsOrTransports} resolution path (Scouting
 * Party, Air Support, Invasion Preparation, Reinforcements, Flagship), plus apply-fold tests for
 * the two new events it can emit — mirrors {@code RegroupingDeciderStrategyTest}'s house style:
 * real catalog Event-card data throughout, found by printed name.
 */
class EventCardDeciderUnitGiftTest {

    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final EventCardId SCOUTING_PARTY = eventCardNamed("Scouting Party");
    private static final EventCardId REINFORCEMENTS = eventCardNamed("Reinforcements");
    private static final EventCardId INVASION_PREPARATION = eventCardNamed("Invasion Preparation");

    // Zerg's printed physical Zergling figure count, read straight off the catalog rather than
    // restated — named here purely for readability at its call site below.
    private static final int ZERGLING_COMPONENT_LIMIT =
            CatalogFixtures.m1Stub().units().get(CatalogFixtures.ZERG_ZERGLING).componentCount();

    private static EventCardId eventCardNamed(String printedName) {
        for (var entry : CatalogFixtures.m1Stub().eventCards().entrySet()) {
            if (entry.getValue().printedName().equals(printedName)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("no such Event card in the catalog: " + printedName);
    }

    private static Player player(PlayerId id) {
        return new Player(
                id, GameStateFixtures.factionOf(id), 0, new WorkerPool(2, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static GameStateBuilder baseState(EventCardId revealedCard) {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(revealedCard, new EventCardLocation.Revealed(KERRIGAN));
    }

    // -- Scouting Party (single-unit-type options) --

    /** Kerrigan is Zerg, so her only legal branch is option 1 (Zerglings) — see {@code RuleId.REGR_BG_140}'s own-race note. */
    @Test
    void scoutingPartyGrantsTheChosenOptionsUnitsInTheChosenArea() {
        GameState state = baseState(SCOUTING_PARTY).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, SCOUTING_PARTY,
                        new EventCardResolution.GainUnitsChoice(1, GameStateFixtures.PRIDEWATER, 0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, SCOUTING_PARTY, new EventCardLocation.Discarded()),
                        new Event.UnitsGrantedByEventCard(
                                KERRIGAN, SCOUTING_PARTY,
                                HashTreePSet.from(List.of(
                                        new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0),
                                        new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1))),
                                GameStateFixtures.PRIDEWATER, 0)),
                decided.events());
    }

    /**
     * {@code RuleId.UNIT_BW_015} (BW4.2): Scouting Party's Zergling grant (Kerrigan's own-race
     * branch, all {@code UnitType.GROUND}) may not target Avernus Station's area 1, its one
     * {@code FLYING_ONLY} area.
     */
    @Test
    void scoutingPartyIntoAFlyingOnlyAreaWithGroundUnitsIsRefused() {
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .planet(avernus, 3)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(SCOUTING_PARTY, new EventCardLocation.Revealed(KERRIGAN))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, SCOUTING_PARTY,
                        new EventCardResolution.GainUnitsChoice(1, avernus, 1)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsUnitType(avernus, 1, RuleId.UNIT_BW_015), refused.rejection());
    }

    /** {@code RuleId.REGR_BG_140}: Kerrigan (Zerg) naming the Terran branch is refused before any destination check runs. */
    @Test
    void unitGiftRejectedWhenTheChosenOptionIsNotThePlayersOwnRace() {
        GameState state = baseState(SCOUTING_PARTY).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, SCOUTING_PARTY,
                        new EventCardResolution.GainUnitsChoice(0, GameStateFixtures.PRIDEWATER, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongRaceUpgrade(engine.catalog.Race.TERRAN, engine.catalog.Race.ZERG, RuleId.REGR_BG_140),
                refused.rejection());
    }

    @Test
    void unitGiftRejectedWhenNoResolutionIsGiven() {
        GameState state = baseState(SCOUTING_PARTY).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(
                state, CatalogFixtures.m1Stub(), new Command.PlayEventCard(KERRIGAN, SCOUTING_PARTY));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(SCOUTING_PARTY, RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void unitGiftRejectedWithAnOutOfRangeOptionIndex() {
        GameState state = baseState(SCOUTING_PARTY).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, SCOUTING_PARTY,
                        new EventCardResolution.GainUnitsChoice(3, GameStateFixtures.PRIDEWATER, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(SCOUTING_PARTY, RuleId.REGR_BG_140), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_010}/{@code CORE_BG_030}: an area holding an enemy unit is not friendly-or-empty. */
    @Test
    void unitGiftRejectedWhenTheDestinationAreaIsEnemyOccupied() {
        GameState state = baseState(SCOUTING_PARTY)
                .unit(new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 9), GameStateFixtures.PRIDEWATER, 1)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, SCOUTING_PARTY,
                        new EventCardResolution.GainUnitsChoice(1, GameStateFixtures.PRIDEWATER, 1)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.AreaOccupiedByEnemy(GameStateFixtures.PRIDEWATER, 1, RuleId.UNIT_BG_010),
                refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_010}: Pridewater area 0's printed limit is 4; a 2-Marine gift on top of 3 already there overflows it. */
    @Test
    void unitGiftRejectedWhenPastTheDestinationAreasUnitLimit() {
        GameState state = baseState(SCOUTING_PARTY)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), GameStateFixtures.PRIDEWATER, 0)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, SCOUTING_PARTY,
                        new EventCardResolution.GainUnitsChoice(1, GameStateFixtures.PRIDEWATER, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.AreaUnitLimitExceeded(GameStateFixtures.PRIDEWATER, 0, 4, RuleId.UNIT_BG_010),
                refused.rejection());
    }

    /**
     * {@code RuleId.MOD_BW_130}'s static clause: the exact fixture above, but one of the three
     * residents is a printed Assist unit ({@code ZERG_QUEEN}) and Kerrigan owns an Assist module —
     * {@code ConstructionQuery.effectiveUnitCountInArea} discounts it, so the 2-Zergling gift fits
     * within the printed limit of 4 after all.
     */
    @Test
    void unitGiftDiscountsAResidentAssistUnitWhenTheModuleIsOwned() {
        Player kerriganWithAssistModule = new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, new WorkerPool(2, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.<engine.state.ModuleType, Integer>empty().plus(engine.state.ModuleType.ASSIST, 1),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(kerriganWithAssistModule).player(player(RAYNOR))
                .planet(GameStateFixtures.PRIDEWATER, 3)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(SCOUTING_PARTY, new EventCardLocation.Revealed(KERRIGAN))
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_QUEEN, 0), GameStateFixtures.PRIDEWATER, 0)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, SCOUTING_PARTY,
                        new EventCardResolution.GainUnitsChoice(1, GameStateFixtures.PRIDEWATER, 0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, SCOUTING_PARTY, new EventCardLocation.Discarded()),
                        new Event.UnitsGrantedByEventCard(
                                KERRIGAN, SCOUTING_PARTY,
                                HashTreePSet.from(List.of(
                                        new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1),
                                        new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2))),
                                GameStateFixtures.PRIDEWATER, 0)),
                decided.events());
    }

    // -- Gap-fix (docs/plans/gap-fix-component-count-limits-plan.md) Step 2: UNIT-BG-050 --

    /**
     * {@code RuleId.UNIT_BG_050}: Kerrigan already has 8 Zerglings (Zerg's own component cap is 9)
     * spread across two friendly-or-empty areas — no {@code UNIT-BG-010} area-limit involvement —
     * so a 2-Zergling gift into a third, empty area is refused on the physical-supply limit alone.
     */
    @Test
    void unitGiftRejectedWhenPastTheComponentLimit() {
        GameState state = baseState(SCOUTING_PARTY)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 3), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 4), GameStateFixtures.PRIDEWATER, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 5), GameStateFixtures.PRIDEWATER, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 6), GameStateFixtures.PRIDEWATER, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 7), GameStateFixtures.PRIDEWATER, 1)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, SCOUTING_PARTY,
                        new EventCardResolution.GainUnitsChoice(1, GameStateFixtures.PRIDEWATER, 2)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitComponentLimitExceeded(CatalogFixtures.ZERG_ZERGLING, ZERGLING_COMPONENT_LIMIT, RuleId.UNIT_BG_050),
                refused.rejection());
    }

    /**
     * {@code RuleId.UNIT_BG_050}: Kerrigan has 7 Zerglings already; the 2-Zergling gift lands
     * exactly at Zerg's printed 9-figure component cap and succeeds.
     */
    @Test
    void unitGiftLandingExactlyAtTheComponentLimitSucceeds() {
        GameState state = baseState(SCOUTING_PARTY)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 3), GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 4), GameStateFixtures.PRIDEWATER, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 5), GameStateFixtures.PRIDEWATER, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 6), GameStateFixtures.PRIDEWATER, 1)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, SCOUTING_PARTY,
                        new EventCardResolution.GainUnitsChoice(1, GameStateFixtures.PRIDEWATER, 2)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, SCOUTING_PARTY, new EventCardLocation.Discarded()),
                        new Event.UnitsGrantedByEventCard(
                                KERRIGAN, SCOUTING_PARTY,
                                HashTreePSet.from(List.of(
                                        new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 7),
                                        new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 8))),
                                GameStateFixtures.PRIDEWATER, 2)),
                decided.events());
    }

    // -- Reinforcements (multi-unit-type options) --

    /** Both units of a multi-unit option land together, atomically, in the same event. */
    @Test
    void reinforcementsGrantsBothUnitsOfAMultiUnitOptionAtomically() {
        GameState state = baseState(REINFORCEMENTS).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, REINFORCEMENTS,
                        new EventCardResolution.GainUnitsChoice(1, GameStateFixtures.PRIDEWATER, 0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, REINFORCEMENTS, new EventCardLocation.Discarded()),
                        new Event.UnitsGrantedByEventCard(
                                KERRIGAN, REINFORCEMENTS,
                                HashTreePSet.from(List.of(
                                        new UnitId(KERRIGAN, CatalogFixtures.ZERG_HYDRALISK, 0),
                                        new UnitId(KERRIGAN, CatalogFixtures.ZERG_ULTRALISK, 0))),
                                GameStateFixtures.PRIDEWATER, 0)),
                decided.events());
    }

    // -- UNIT-BG-090: own units of the granted types may be destroyed so that the whole gift fits --

    private static UnitId zergling(int index) {
        return new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, index);
    }

    private static DecideOutcome play(GameState state, EventCardId card, int areaIndex, UnitId... destroyed) {
        return EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.GainUnitsChoice(
                        1, GameStateFixtures.PRIDEWATER, areaIndex, HashTreePSet.from(List.of(destroyed)))));
    }

    private static void assertDestructionRefused(EventCardId card, DecideOutcome outcome) {
        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.UNIT_BG_090), refused.rejection());
    }

    private static GameState eightZerglingsInAreas0And1() {
        GameStateBuilder builder = baseState(SCOUTING_PARTY);
        for (int i = 0; i < 8; i++) {
            builder.unit(zergling(i), GameStateFixtures.PRIDEWATER, i / 4);
        }
        return builder.build();
    }

    @Test
    void oneZerglingLeftInTheReserveAndOneDestroyedElsewherePlacesBoth() {
        GameState state = eightZerglingsInAreas0And1();

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                play(state, SCOUTING_PARTY, 2, zergling(5)));

        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, SCOUTING_PARTY, new EventCardLocation.Discarded()),
                        new Event.UnitDestroyed(KERRIGAN, zergling(5), givenUp(true)),
                        new Event.UnitsGrantedByEventCard(KERRIGAN, SCOUTING_PARTY,
                                HashTreePSet.from(List.of(zergling(8), zergling(9))), GameStateFixtures.PRIDEWATER, 2)),
                decided.events());
        assertEquals(ZERGLING_COMPONENT_LIMIT, Applier.applyAll(state, decided.events()).units().size());
    }

    @Test
    void destroyingMoreThanTheGiftNeedsIsRefused() {
        assertDestructionRefused(SCOUTING_PARTY,
                play(eightZerglingsInAreas0And1(), SCOUTING_PARTY, 2, zergling(5), zergling(6)));
        assertDestructionRefused(SCOUTING_PARTY, play(
                baseState(SCOUTING_PARTY).unit(zergling(0), GameStateFixtures.PRIDEWATER, 0).build(),
                SCOUTING_PARTY, 0, zergling(0)));
    }

    /** Pridewater area 0 holds 4: two Hydralisks and a Zergling leave room for one of the two Zerglings granted. */
    @Test
    void inAnAreaWithoutRoomOnlyAUnitOfTheGrantedTypeMakesWay() {
        UnitId hydralisk = new UnitId(KERRIGAN, CatalogFixtures.ZERG_HYDRALISK, 0);
        GameState state = baseState(SCOUTING_PARTY)
                .unit(hydralisk, GameStateFixtures.PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_HYDRALISK, 1), GameStateFixtures.PRIDEWATER, 0)
                .unit(zergling(0), GameStateFixtures.PRIDEWATER, 0)
                .unit(zergling(1), GameStateFixtures.PRIDEWATER, 1)
                .build();

        assertDestructionRefused(SCOUTING_PARTY, play(state, SCOUTING_PARTY, 0, hydralisk));
        DecideOutcome.Refused elsewhere = assertInstanceOf(DecideOutcome.Refused.class,
                play(state, SCOUTING_PARTY, 0, zergling(1)));
        assertEquals(new Rejection.AreaUnitLimitExceeded(GameStateFixtures.PRIDEWATER, 0, 4, RuleId.UNIT_BG_010),
                elsewhere.rejection());
        GameState next = Applier.applyAll(state, assertInstanceOf(DecideOutcome.Decided.class,
                play(state, SCOUTING_PARTY, 0, zergling(0))).events());
        assertEquals(4, ConstructionQuery.unitCountInArea(next, GameStateFixtures.PRIDEWATER, 0));
    }

    /** {@code legalCommands} offers the gift with each way to make it fit, and nothing that destroys without need. */
    @Test
    void legalCommandsOffersEachWayToMakeTheGiftFit() {
        GameState state = eightZerglingsInAreas0And1();

        Set<List<Object>> offered = new EngineImpl(CatalogFixtures.m1Stub()).legalCommands(state, KERRIGAN).stream()
                .filter(Command.PlayEventCard.class::isInstance).map(Command.PlayEventCard.class::cast)
                .map(play -> assertInstanceOf(EventCardResolution.GainUnitsChoice.class, play.resolutions().get(SCOUTING_PARTY)))
                .map(choice -> List.<Object>of(choice.areaIndex(), choice.destroyed()))
                .collect(Collectors.toSet());

        assertEquals(Set.of(
                List.of(0, HashTreePSet.from(List.of(zergling(0), zergling(1)))),
                List.of(1, HashTreePSet.from(List.of(zergling(4), zergling(5)))),
                List.of(2, HashTreePSet.singleton(zergling(0))),
                List.of(2, HashTreePSet.singleton(zergling(4)))), offered);
    }

    /** A mixed gift: a unit of either granted type makes way, both together would be one too many. */
    @Test
    void aMixedGiftTakesEitherOfItsTypes() {
        UnitId hydralisk = new UnitId(KERRIGAN, CatalogFixtures.ZERG_HYDRALISK, 0);
        UnitId ultralisk = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ULTRALISK, 0);
        GameState state = baseState(REINFORCEMENTS)
                .unit(hydralisk, GameStateFixtures.PRIDEWATER, 0)
                .unit(ultralisk, GameStateFixtures.PRIDEWATER, 0)
                .unit(zergling(0), GameStateFixtures.PRIDEWATER, 0)
                .build();

        assertInstanceOf(DecideOutcome.Decided.class, play(state, REINFORCEMENTS, 0, hydralisk));
        assertInstanceOf(DecideOutcome.Decided.class, play(state, REINFORCEMENTS, 0, ultralisk));
        assertDestructionRefused(REINFORCEMENTS, play(state, REINFORCEMENTS, 0, zergling(0)));
        assertDestructionRefused(REINFORCEMENTS, play(state, REINFORCEMENTS, 0, hydralisk, ultralisk));
    }

    // -- Invasion Preparation (GainUnitsOrTransports: unit branch and transport branch) --

    @Test
    void invasionPreparationsUnitBranchGrantsOneOfItsThreeChoices() {
        GameState state = baseState(INVASION_PREPARATION).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, INVASION_PREPARATION,
                        new EventCardResolution.GainUnitsChoice(2, GameStateFixtures.PRIDEWATER, 0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, INVASION_PREPARATION, new EventCardLocation.Discarded()),
                        new Event.UnitsGrantedByEventCard(
                                KERRIGAN, INVASION_PREPARATION,
                                HashTreePSet.singleton(new UnitId(KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 0)),
                                GameStateFixtures.PRIDEWATER, 0)),
                decided.events());
    }

    @Test
    void invasionPreparationsTransportBranchGrantsATransportOnEachChosenRoute() {
        RouteId routeA = new RouteId(0);
        RouteId routeB = new RouteId(1);
        GameState state = baseState(INVASION_PREPARATION)
                .planet(GameStateFixtures.TARSONIS, 2)
                .route(routeA, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.EAST),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.WEST))
                .route(routeB, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, INVASION_PREPARATION,
                        new EventCardResolution.GainTransportsChoice(HashTreePSet.from(List.of(routeA, routeB)))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(2, decided.events().size());
        assertEquals(
                new Event.EventCardExecuted(KERRIGAN, INVASION_PREPARATION, new EventCardLocation.Discarded()),
                decided.events().get(0));
        Event.TransportsGrantedByEventCard granted =
                assertInstanceOf(Event.TransportsGrantedByEventCard.class, decided.events().get(1));
        assertEquals(KERRIGAN, granted.player());
        assertEquals(2, granted.transportRoutes().size());
        assertEquals(java.util.Set.of(routeA, routeB), java.util.Set.copyOf(granted.transportRoutes().values()));
        granted.transportRoutes().keySet().forEach(id -> assertEquals(KERRIGAN, id.owner()));
    }

    @Test
    void invasionPreparationsTransportBranchRejectedWithTheWrongRouteCount() {
        RouteId routeA = new RouteId(0);
        GameState state = baseState(INVASION_PREPARATION)
                .planet(GameStateFixtures.TARSONIS, 2)
                .route(routeA, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.EAST),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.WEST))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, INVASION_PREPARATION,
                        new EventCardResolution.GainTransportsChoice(HashTreePSet.singleton(routeA))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalEventCardResolution(INVASION_PREPARATION, RuleId.REGR_BG_140),
                refused.rejection());
    }

    /** {@code RuleId.BLD_BG_100}: reused verbatim — a player may have at most one transport per route. */
    @Test
    void invasionPreparationsTransportBranchRejectedWhenAlreadyHoldingATransportOnARoute() {
        RouteId routeA = new RouteId(0);
        RouteId routeB = new RouteId(1);
        GameState state = baseState(INVASION_PREPARATION)
                .planet(GameStateFixtures.TARSONIS, 2)
                .route(routeA, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.EAST),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.WEST))
                .route(routeB, new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(GameStateFixtures.TARSONIS, Side.SOUTH))
                .transport(new TransportId(KERRIGAN, 0), routeA)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CatalogFixtures.m1Stub(),
                new Command.PlayEventCard(KERRIGAN, INVASION_PREPARATION,
                        new EventCardResolution.GainTransportsChoice(HashTreePSet.from(List.of(routeA, routeB)))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TransportAlreadyOnRoute(routeA, RuleId.BLD_BG_100), refused.rejection());
    }

    // -- Apply-fold: Applier installs exactly what the event carries, independent of decide --

    @Test
    void applyingUnitsGrantedByEventCardInstallsEveryUnitInTheNamedArea() {
        GameState state = baseState(SCOUTING_PARTY).build();
        UnitId marineA = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId marineB = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 1);

        GameState next = Applier.apply(state, new Event.UnitsGrantedByEventCard(
                KERRIGAN, SCOUTING_PARTY, HashTreePSet.from(List.of(marineA, marineB)),
                GameStateFixtures.PRIDEWATER, 2));

        assertEquals(new Unit(marineA, GameStateFixtures.PRIDEWATER, 2), next.units().get(marineA));
        assertEquals(new Unit(marineB, GameStateFixtures.PRIDEWATER, 2), next.units().get(marineB));
    }

    @Test
    void applyingTransportsGrantedByEventCardInstallsEachTransportOnItsPairedRoute() {
        GameState state = baseState(INVASION_PREPARATION).build();
        RouteId routeA = new RouteId(0);
        RouteId routeB = new RouteId(1);
        TransportId first = new TransportId(KERRIGAN, 0);
        TransportId second = new TransportId(KERRIGAN, 1);

        GameState next = Applier.apply(state, new Event.TransportsGrantedByEventCard(
                KERRIGAN, INVASION_PREPARATION, java.util.Map.of(first, routeA, second, routeB)));

        assertEquals(new Transport(first, routeA), next.transports().get(first));
        assertEquals(new Transport(second, routeB), next.transports().get(second));
    }
}
