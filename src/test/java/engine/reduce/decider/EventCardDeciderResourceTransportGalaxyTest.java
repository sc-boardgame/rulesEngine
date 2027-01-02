package engine.reduce.decider;

import static engine.UnitLossFixtures.couldNotLeave;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.EngineImpl;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Race;
import engine.catalog.Side;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BuildingType;
import engine.state.Depletion;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.ModuleType;
import engine.state.NavigationRoute;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import engine.state.WorkerPool;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * M11.4 (resource/transport/galaxy cards): {@code Decider.decide} tests for {@code
 * EventCardDecider.decidePlayEventCard}'s new {@code EventCardEffect.DepleteAreas}/{@code
 * GrantsWorkersAndOptionallyUndepletesArea}/{@code RelocatesOrGrantsTransports}/{@code
 * DestroysTransportsOnChosenRoute}/{@code SwapsZAxisRouteEndpoints}/{@code
 * RelocatesUpToNUnitsToAnyPlanet} resolution paths (Refinery Bombardement/Sabotage, Materials
 * Shortage, Rich Vein, Emergency Rerouting, Stellar Maelstrom, Navigation Error, Surprise
 * Assault), plus apply-fold tests for the five new events they emit — mirrors {@code
 * EventCardDeciderUnitGiftTest}'s house style: real catalog Event-card data, found by printed
 * name.
 */
class EventCardDeciderResourceTransportGalaxyTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final PlanetId PRIDEWATER = GameStateFixtures.PRIDEWATER;
    private static final PlanetId TARSONIS = GameStateFixtures.TARSONIS;
    private static final PlanetId ABADDON = new PlanetId(CatalogFixtures.ABADDON.name());
    private static final PlanetId BHEKAR_RO = new PlanetId(CatalogFixtures.BHEKAR_RO.name());

    private static final ResourceCardId.AreaResourceCardId PRIDEWATER_AREA_0 =
            new ResourceCardId.AreaResourceCardId(PRIDEWATER, 0);
    private static final ResourceCardId.AreaResourceCardId TARSONIS_AREA_1 =
            new ResourceCardId.AreaResourceCardId(TARSONIS, 1);
    private static final ResourceCardId.AreaResourceCardId TARSONIS_AREA_2 =
            new ResourceCardId.AreaResourceCardId(TARSONIS, 2);

    // Printed physical component counts, read straight off the catalog rather than restated —
    // named here purely for readability at each call site below.
    private static final int WORKER_COMPONENT_LIMIT = CATALOG.workers().get(Race.ZERG).componentCount();
    private static final int TRANSPORT_COMPONENT_LIMIT = CATALOG.transports().get(Race.ZERG).componentCount();

    private static EventCardId eventCardNamed(String printedName) {
        for (var entry : CATALOG.eventCards().entrySet()) {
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
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(revealedCard, new EventCardLocation.Revealed(KERRIGAN));
    }

    // -- Refinery Bombardement (DepleteAreas, mandatory exactly one) --

    @Test
    void refineryBombardementPartiallyDepletesAnUndepletedArea() {
        EventCardId card = eventCardNamed("Refinery Bombardement");
        GameState state = baseState(card).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.DepleteAreasChoice(HashTreePSet.singleton(PRIDEWATER_AREA_0))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                        new Event.AreasDepletedByEventCard(
                                KERRIGAN, card, Map.of(PRIDEWATER_AREA_0, Depletion.PARTIALLY_DEPLETED))),
                decided.events());
    }

    @Test
    void refineryBombardementFullyDepletesAnAlreadyPartiallyDepletedArea() {
        EventCardId card = eventCardNamed("Refinery Bombardement");
        GameState state = baseState(card).depleteArea(PRIDEWATER, 0, Depletion.PARTIALLY_DEPLETED).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.DepleteAreasChoice(HashTreePSet.singleton(PRIDEWATER_AREA_0))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                new Event.AreasDepletedByEventCard(KERRIGAN, card, Map.of(PRIDEWATER_AREA_0, Depletion.FULLY_DEPLETED)),
                decided.events().get(1));
    }

    @Test
    void refineryBombardementRejectedNamingZeroAreas() {
        EventCardId card = eventCardNamed("Refinery Bombardement");
        GameState state = baseState(card).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.DepleteAreasChoice(HashTreePSet.empty())));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void refineryBombardementRejectedNamingAnAreaThatIsNotResourceProviding() {
        EventCardId card = eventCardNamed("Refinery Bombardement");
        GameState state = baseState(card).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.DepleteAreasChoice(
                        HashTreePSet.singleton(new ResourceCardId.AreaResourceCardId(TARSONIS, 0)))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void refineryBombardementRejectedNamingAnAlreadyFullyDepletedArea() {
        EventCardId card = eventCardNamed("Refinery Bombardement");
        GameState state = baseState(card).depleteArea(PRIDEWATER, 0, Depletion.FULLY_DEPLETED).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.DepleteAreasChoice(HashTreePSet.singleton(PRIDEWATER_AREA_0))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    // -- Refinery Sabotage / Materials Shortage (DepleteAreas, optional up to N) --

    @Test
    void refinerySabotageDepletesUpToTwoAreasIndependently() {
        EventCardId card = eventCardNamed("Refinery Sabotage");
        GameState state = baseState(card).depleteArea(TARSONIS, 1, Depletion.PARTIALLY_DEPLETED).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.DepleteAreasChoice(
                        HashTreePSet.from(List.of(PRIDEWATER_AREA_0, TARSONIS_AREA_1)))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                new Event.AreasDepletedByEventCard(KERRIGAN, card, Map.of(
                        PRIDEWATER_AREA_0, Depletion.PARTIALLY_DEPLETED,
                        TARSONIS_AREA_1, Depletion.FULLY_DEPLETED)),
                decided.events().get(1));
    }

    @Test
    void refinerySabotageAcceptsDecliningEntirely() {
        EventCardId card = eventCardNamed("Refinery Sabotage");
        GameState state = baseState(card).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.DepleteAreasChoice(HashTreePSet.empty())));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded())),
                decided.events());
    }

    @Test
    void refinerySabotageRejectedNamingThreeAreas() {
        EventCardId card = eventCardNamed("Refinery Sabotage");
        GameState state = baseState(card).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.DepleteAreasChoice(
                        HashTreePSet.from(List.of(PRIDEWATER_AREA_0, TARSONIS_AREA_1, TARSONIS_AREA_2)))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void materialsShortageAllowsUpToThreeAreas() {
        EventCardId card = eventCardNamed("Materials Shortage");
        GameState state = baseState(card).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.DepleteAreasChoice(
                        HashTreePSet.from(List.of(PRIDEWATER_AREA_0, TARSONIS_AREA_1, TARSONIS_AREA_2)))));

        assertInstanceOf(DecideOutcome.Decided.class, outcome);
    }

    // -- Rich Vein (GrantsWorkersAndOptionallyUndepletesArea) --

    @Test
    void richVeinGrantsTwoWorkersWithNoUndeplete() {
        EventCardId card = eventCardNamed("Rich Vein");
        GameState state = baseState(card).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.UndepleteAreaChoice(Optional.empty())));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                        new Event.WorkersGrantedByEventCard(KERRIGAN, card, 2)),
                decided.events());
    }

    @Test
    void richVeinGrantsWorkersAndUndepletesAChosenPartiallyDepletedArea() {
        EventCardId card = eventCardNamed("Rich Vein");
        GameState state = baseState(card).depleteArea(PRIDEWATER, 0, Depletion.PARTIALLY_DEPLETED).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.UndepleteAreaChoice(Optional.of(PRIDEWATER_AREA_0))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                        new Event.WorkersGrantedByEventCard(KERRIGAN, card, 2),
                        new Event.AreaUndepletedByEventCard(KERRIGAN, card, PRIDEWATER_AREA_0)),
                decided.events());
    }

    @Test
    void richVeinRejectedUndepletingAnAreaThatIsNotPartiallyDepleted() {
        EventCardId card = eventCardNamed("Rich Vein");
        GameState state = baseState(card).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.UndepleteAreaChoice(Optional.of(PRIDEWATER_AREA_0))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_050}: 13 of Zerg's 15 worker tokens are in play, so both gifted workers fit. */
    @Test
    void richVeinGrantsBothWorkersWhenExactlyTwoAreLeft() {
        assertRichVeinGrants(new WorkerPool(13, 0, HashTreePMap.empty()), 2);
    }

    /** {@code RuleId.UNIT_BG_050}: only one token is left, so only one worker is gained. */
    @Test
    void richVeinGrantsOnlyTheOneWorkerLeft() {
        assertRichVeinGrants(new WorkerPool(14, 0, HashTreePMap.empty()), 1);
    }

    /** Workers that are unavailable or out mining use up tokens as well. */
    @Test
    void richVeinCountsUnavailableAndWorkingWorkersAgainstTheLimit() {
        assertRichVeinGrants(new WorkerPool(3, 10, HashTreePMap.singleton(TARSONIS_AREA_1, 1)), 1);
    }

    @Test
    void richVeinGrantsNoWorkersWhenNoneAreLeft() {
        assertRichVeinGrants(new WorkerPool(WORKER_COMPONENT_LIMIT, 0, HashTreePMap.empty()), 0);
    }

    /**
     * Plays Rich Vein with {@code pool}, once declining and once naming a partially depleted area:
     * both are offered by {@code legalCommands} and accepted, {@code expectedWorkers} are gained,
     * and the named area is undepleted however few workers were left.
     */
    private static void assertRichVeinGrants(WorkerPool pool, int expectedWorkers) {
        EventCardId card = eventCardNamed("Rich Vein");
        Player kerrigan = new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, pool,
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameState state = baseState(card).player(kerrigan)
                .depleteArea(PRIDEWATER, 0, Depletion.PARTIALLY_DEPLETED).build();
        List<Command> offered = new EngineImpl(CATALOG).legalCommands(state, KERRIGAN);

        for (Optional<ResourceCardId.AreaResourceCardId> area
                : List.of(Optional.<ResourceCardId.AreaResourceCardId>empty(), Optional.of(PRIDEWATER_AREA_0))) {
            Command.PlayEventCard command = new Command.PlayEventCard(
                    KERRIGAN, card, new EventCardResolution.UndepleteAreaChoice(area));
            assertTrue(offered.contains(command), () -> "not offered: " + command);

            DecideOutcome.Decided decided = assertInstanceOf(
                    DecideOutcome.Decided.class, EventCardDecider.decidePlayEventCard(state, CATALOG, command));
            List<Event> expected = new ArrayList<>();
            expected.add(new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()));
            if (expectedWorkers > 0) {
                expected.add(new Event.WorkersGrantedByEventCard(KERRIGAN, card, expectedWorkers));
            }
            area.ifPresent(a -> expected.add(new Event.AreaUndepletedByEventCard(KERRIGAN, card, a)));
            assertEquals(expected, decided.events());

            GameState next = state;
            for (Event event : decided.events()) {
                next = Applier.apply(next, event);
            }
            assertEquals(pool.available() + expectedWorkers, next.players().get(KERRIGAN).workerPool().available());
            assertEquals(
                    area.isPresent() ? Depletion.NONE : Depletion.PARTIALLY_DEPLETED,
                    next.planets().get(PRIDEWATER).depletion().get(0));
        }
    }

    // -- Emergency Rerouting (RelocatesOrGrantsTransports) --

    @Test
    void emergencyReroutingGainBranchGrantsOneFreeTransport() {
        EventCardId card = eventCardNamed("Emergency Rerouting");
        RouteId routeA = new RouteId(0);
        GameState state = baseState(card)
                .route(routeA, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.GainTransportsChoice(HashTreePSet.singleton(routeA))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.TransportsGrantedByEventCard granted =
                assertInstanceOf(Event.TransportsGrantedByEventCard.class, decided.events().get(1));
        assertEquals(Set.of(routeA), Set.copyOf(granted.transportRoutes().values()));
    }

    /**
     * {@code RuleId.UNIT_BG_050} (gap-fix, docs/plans/gap-fix-component-count-limits-plan.md Step
     * 1): Kerrigan already has 7 transports (every race's printed component count); the gain
     * branch's one-transport gift is refused rather than minted.
     */
    @Test
    void emergencyReroutingGainBranchRejectedWhenTheTransportGiftWouldExceedTheComponentLimit() {
        EventCardId card = eventCardNamed("Emergency Rerouting");
        RouteId newRoute = new RouteId(0);
        GameStateBuilder builder = baseState(card)
                .route(newRoute, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST));
        for (int i = 1; i <= 7; i++) {
            builder.transport(new TransportId(KERRIGAN, i), new RouteId(i));
        }
        GameState state = builder.build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.GainTransportsChoice(HashTreePSet.singleton(newRoute))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TransportComponentLimitExceeded(TRANSPORT_COMPONENT_LIMIT, RuleId.UNIT_BG_050), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_050}: Kerrigan has 6 transports; the gain branch's gift lands exactly at the printed component count and succeeds. */
    @Test
    void emergencyReroutingGainBranchSucceedsWhenTheTransportGiftLandsExactlyAtTheComponentLimit() {
        EventCardId card = eventCardNamed("Emergency Rerouting");
        RouteId newRoute = new RouteId(0);
        GameStateBuilder builder = baseState(card)
                .route(newRoute, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST));
        for (int i = 1; i <= 6; i++) {
            builder.transport(new TransportId(KERRIGAN, i), new RouteId(i));
        }
        GameState state = builder.build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.GainTransportsChoice(HashTreePSet.singleton(newRoute))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.TransportsGrantedByEventCard granted =
                assertInstanceOf(Event.TransportsGrantedByEventCard.class, decided.events().get(1));
        assertEquals(Set.of(newRoute), Set.copyOf(granted.transportRoutes().values()));
    }

    @Test
    void emergencyReroutingRelocateBranchMovesATransportToAnotherRoute() {
        EventCardId card = eventCardNamed("Emergency Rerouting");
        RouteId routeA = new RouteId(0);
        RouteId routeB = new RouteId(1);
        TransportId transport = new TransportId(KERRIGAN, 0);
        GameState state = baseState(card)
                .route(routeA, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .route(routeB, new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .transport(transport, routeA)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.RelocateTransportsChoice(Map.of(transport, routeB))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                        new Event.TransportsRelocatedByEventCard(KERRIGAN, card, Map.of(transport, routeB))),
                decided.events());
    }

    /** Two transports swapping into each other's vacated routes within the same command is legal (final-state check, not sequential). */
    @Test
    void emergencyReroutingRelocateBranchAcceptsTwoTransportsSwappingRoutes() {
        EventCardId card = eventCardNamed("Emergency Rerouting");
        RouteId routeA = new RouteId(0);
        RouteId routeB = new RouteId(1);
        TransportId first = new TransportId(KERRIGAN, 0);
        TransportId second = new TransportId(KERRIGAN, 1);
        GameState state = baseState(card)
                .route(routeA, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .route(routeB, new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .transport(first, routeA)
                .transport(second, routeB)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.RelocateTransportsChoice(
                        Map.of(first, routeB, second, routeA))));

        assertInstanceOf(DecideOutcome.Decided.class, outcome);
    }

    @Test
    void emergencyReroutingRelocateBranchRejectedWhenBothTransportsWouldLandOnTheSameRoute() {
        EventCardId card = eventCardNamed("Emergency Rerouting");
        RouteId routeA = new RouteId(0);
        RouteId routeB = new RouteId(1);
        RouteId routeC = new RouteId(2);
        TransportId first = new TransportId(KERRIGAN, 0);
        TransportId second = new TransportId(KERRIGAN, 1);
        GameState state = baseState(card)
                .route(routeA, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .route(routeB, new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .route(routeC, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(BHEKAR_RO, Side.WEST))
                .transport(first, routeA)
                .transport(second, routeB)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.RelocateTransportsChoice(
                        Map.of(first, routeC, second, routeC))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TransportAlreadyOnRoute(routeC, RuleId.BLD_BG_100), refused.rejection());
    }

    // -- Stellar Maelstrom (DestroysTransportsOnChosenRoute) --

    @Test
    void stellarMaelstromDestroysEveryTransportOnTheChosenRouteRegardlessOfOwner() {
        EventCardId card = eventCardNamed("Stellar Maelstrom");
        RouteId route = new RouteId(0);
        TransportId kerriganTransport = new TransportId(KERRIGAN, 0);
        TransportId raynorTransport = new TransportId(RAYNOR, 0);
        GameState state = baseState(card)
                .route(route, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(kerriganTransport, route)
                .transport(raynorTransport, route)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.ChooseRouteChoice(route)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(3, decided.events().size());
        assertEquals(
                Set.of(
                        new Event.TransportDestroyed(KERRIGAN, kerriganTransport),
                        new Event.TransportDestroyed(RAYNOR, raynorTransport)),
                Set.copyOf(decided.events().subList(1, 3)));
    }

    /** (Return To Aiur, BW11, {@code RuleId.LEAD_BW_050}) a protected player's transports survive. */
    @Test
    void stellarMaelstromSparesTransportsUnderReturnToAiursProtection() {
        EventCardId card = eventCardNamed("Stellar Maelstrom");
        RouteId route = new RouteId(0);
        TransportId kerriganTransport = new TransportId(KERRIGAN, 0);
        TransportId raynorTransport = new TransportId(RAYNOR, 0);
        GameState state = baseState(card)
                .route(route, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(kerriganTransport, route)
                .transport(raynorTransport, route)
                .transportImmunity(RAYNOR, 1)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.ChooseRouteChoice(route)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(new Event.TransportDestroyed(KERRIGAN, kerriganTransport), decided.events().get(1));
        assertEquals(2, decided.events().size());
    }

    @Test
    void stellarMaelstromRejectedNamingANonexistentRoute() {
        EventCardId card = eventCardNamed("Stellar Maelstrom");
        GameState state = baseState(card).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.ChooseRouteChoice(new RouteId(99))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    // -- Navigation Error (SwapsZAxisRouteEndpoints) --

    @Test
    void navigationErrorSwapsOneEndOfEachRoute() {
        EventCardId card = eventCardNamed("Navigation Error");
        RouteId routeA = new RouteId(0);
        RouteId routeB = new RouteId(1);
        GameState state = baseState(card)
                .zAxisRoute(routeA, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .zAxisRoute(routeB, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(BHEKAR_RO, Side.WEST))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.SwapZAxisRouteEndpointsChoice(routeA, false, routeB, true)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                new Event.NavigationRouteEndpointsSwapped(
                        KERRIGAN, card,
                        routeA, false, new RouteEndpoint(ABADDON, Side.EAST),
                        routeB, true, new RouteEndpoint(TARSONIS, Side.WEST)),
                decided.events().get(1));

        GameState next = Applier.applyAll(state, decided.events());
        NavigationRoute.ZAxisRoute newRouteA = (NavigationRoute.ZAxisRoute) next.routes().get(routeA);
        NavigationRoute.ZAxisRoute newRouteB = (NavigationRoute.ZAxisRoute) next.routes().get(routeB);
        assertEquals(new RouteEndpoint(PRIDEWATER, Side.EAST), newRouteA.majorEnd());
        assertEquals(new RouteEndpoint(ABADDON, Side.EAST), newRouteA.minorEnd());
        assertEquals(new RouteEndpoint(TARSONIS, Side.WEST), newRouteB.majorEnd());
        assertEquals(new RouteEndpoint(BHEKAR_RO, Side.WEST), newRouteB.minorEnd());
    }

    /** {@code RuleId.GAL_BG_110}: the swap would leave routeA's two ends both on Pridewater. */
    @Test
    void navigationErrorRejectedWhenAResultingRouteWouldConnectTheSamePlanetTwice() {
        EventCardId card = eventCardNamed("Navigation Error");
        RouteId routeA = new RouteId(0);
        RouteId routeB = new RouteId(1);
        GameState state = baseState(card)
                .zAxisRoute(routeA, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .zAxisRoute(routeB, new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(ABADDON, Side.WEST))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.SwapZAxisRouteEndpointsChoice(routeA, false, routeB, true)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ZAxisEndpointsShareSamePlanet(PRIDEWATER, RuleId.GAL_BG_110), refused.rejection());
    }

    @Test
    void navigationErrorRejectedNamingTheSameRouteTwice() {
        EventCardId card = eventCardNamed("Navigation Error");
        RouteId routeA = new RouteId(0);
        GameState state = baseState(card)
                .zAxisRoute(routeA, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.SwapZAxisRouteEndpointsChoice(routeA, false, routeA, true)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    // -- Surprise Assault (RelocatesUpToNUnitsToAnyPlanet) --

    @Test
    void surpriseAssaultMovesUpToTwoUnitsToAnEmptyAreaOnAnotherPlanet() {
        EventCardId card = eventCardNamed("Surprise Assault");
        UnitId marine = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId zealot = new UnitId(KERRIGAN, CatalogFixtures.PROTOSS_ZEALOT, 0);
        GameState state = baseState(card)
                .unit(marine, PRIDEWATER, 0)
                .unit(zealot, PRIDEWATER, 0)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.RelocateUnitsChoice(
                        TreePVector.from(List.of(marine, zealot)), TARSONIS, 0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                        new Event.UnitMoved(marine, TARSONIS, 0),
                        new Event.UnitMoved(zealot, TARSONIS, 0)),
                decided.events());
    }

    /** Tarsonis area 1's printed limit is 4; three of the mover's own units already there plus two moved-in overflows by one. */
    @Test
    void surpriseAssaultDestroysUnitsInExcessOfTheDestinationsUnitLimit() {
        EventCardId card = eventCardNamed("Surprise Assault");
        UnitId marine = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId zealot = new UnitId(KERRIGAN, CatalogFixtures.PROTOSS_ZEALOT, 0);
        GameStateBuilder builder = baseState(card)
                .unit(marine, PRIDEWATER, 0)
                .unit(zealot, PRIDEWATER, 0);
        for (int i = 0; i < 3; i++) {
            builder.unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, i), TARSONIS, 1);
        }
        GameState state = builder.build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.RelocateUnitsChoice(
                        TreePVector.from(List.of(marine, zealot)), TARSONIS, 1)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                        new Event.UnitMoved(marine, TARSONIS, 1),
                        new Event.UnitDestroyed(KERRIGAN, zealot, couldNotLeave(UnitLossCause.Obstacle.AREA_FULL))),
                decided.events());
    }

    /**
     * {@code RuleId.MOD_BW_130}'s static clause: the exact fixture above, but one of the three
     * residents is a printed Assist unit ({@code ZERG_QUEEN}) and Kerrigan owns an Assist module —
     * {@code ConstructionQuery.effectiveUnitCountInArea} discounts it, so both incoming units fit
     * without either being destroyed.
     */
    @Test
    void surpriseAssaultDiscountsAResidentAssistUnitWhenTheModuleIsOwned() {
        EventCardId card = eventCardNamed("Surprise Assault");
        UnitId marine = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId zealot = new UnitId(KERRIGAN, CatalogFixtures.PROTOSS_ZEALOT, 0);
        Player kerriganWithAssistModule = new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, new WorkerPool(2, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1),
                HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.ASSIST, 1), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        GameStateBuilder builder = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(kerriganWithAssistModule).player(player(RAYNOR))
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(card, new EventCardLocation.Revealed(KERRIGAN))
                .unit(marine, PRIDEWATER, 0)
                .unit(zealot, PRIDEWATER, 0)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_QUEEN, 0), TARSONIS, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), TARSONIS, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), TARSONIS, 1);
        GameState state = builder.build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.RelocateUnitsChoice(
                        TreePVector.from(List.of(marine, zealot)), TARSONIS, 1)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded()),
                        new Event.UnitMoved(marine, TARSONIS, 1),
                        new Event.UnitMoved(zealot, TARSONIS, 1)),
                decided.events());
    }

    /** {@code RuleId.UNIT_BG_010}/{@code CORE_BG_030}: the destination area holds an enemy unit. */
    @Test
    void surpriseAssaultRejectedWhenTheDestinationAreaIsEnemyOccupied() {
        EventCardId card = eventCardNamed("Surprise Assault");
        UnitId marine = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = baseState(card)
                .unit(marine, PRIDEWATER, 0)
                .unit(new UnitId(RAYNOR, CatalogFixtures.ZERG_ZERGLING, 0), TARSONIS, 1)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.RelocateUnitsChoice(
                        TreePVector.singleton(marine), TARSONIS, 1)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaOccupiedByEnemy(TARSONIS, 1, RuleId.UNIT_BG_010), refused.rejection());
    }

    @Test
    void surpriseAssaultAcceptsMovingNoUnits() {
        EventCardId card = eventCardNamed("Surprise Assault");
        UnitId marine = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = baseState(card).unit(marine, PRIDEWATER, 0).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card,
                        new EventCardResolution.RelocateUnitsChoice(TreePVector.empty(), TARSONIS, 0)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.EventCardExecuted(KERRIGAN, card, new EventCardLocation.Discarded())),
                decided.events());
    }

    @Test
    void surpriseAssaultRejectedMovingAUnitNotOwnedByThePlayer() {
        EventCardId card = eventCardNamed("Surprise Assault");
        UnitId enemyUnit = new UnitId(RAYNOR, CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = baseState(card).unit(enemyUnit, PRIDEWATER, 0).build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.RelocateUnitsChoice(
                        TreePVector.singleton(enemyUnit), TARSONIS, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotOwnedByPlayer(enemyUnit, RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void surpriseAssaultRejectedWhenNamedUnitsDoNotShareAnArea() {
        EventCardId card = eventCardNamed("Surprise Assault");
        UnitId marine = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId zealot = new UnitId(KERRIGAN, CatalogFixtures.PROTOSS_ZEALOT, 0);
        GameState state = baseState(card)
                .unit(marine, PRIDEWATER, 0)
                .unit(zealot, PRIDEWATER, 1)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.RelocateUnitsChoice(
                        TreePVector.from(List.of(marine, zealot)), TARSONIS, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    @Test
    void surpriseAssaultRejectedNamingMoreThanTwoUnits() {
        EventCardId card = eventCardNamed("Surprise Assault");
        UnitId a = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 0);
        UnitId b = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 1);
        UnitId c = new UnitId(KERRIGAN, CatalogFixtures.TERRAN_MARINE, 2);
        GameState state = baseState(card)
                .unit(a, PRIDEWATER, 0)
                .unit(b, PRIDEWATER, 0)
                .unit(c, PRIDEWATER, 0)
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, card, new EventCardResolution.RelocateUnitsChoice(
                        TreePVector.from(List.of(a, b, c)), TARSONIS, 0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    // -- Apply-fold: Applier installs exactly what the event carries, independent of decide --

    @Test
    void applyingAreasDepletedByEventCardStepsUpDepletionAndDropsAFullyDepletedResourceCard() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .planet(PRIDEWATER, 3).planet(TARSONIS, 3)
                .resourceCard(TARSONIS_AREA_1, null)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();
        EventCardId card = eventCardNamed("Refinery Sabotage");

        GameState next = Applier.apply(state, new Event.AreasDepletedByEventCard(KERRIGAN, card, Map.of(
                PRIDEWATER_AREA_0, Depletion.PARTIALLY_DEPLETED,
                TARSONIS_AREA_1, Depletion.FULLY_DEPLETED)));

        assertEquals(Depletion.PARTIALLY_DEPLETED, next.planets().get(PRIDEWATER).depletion().get(0));
        assertEquals(Depletion.FULLY_DEPLETED, next.planets().get(TARSONIS).depletion().get(1));
        assertTrue(!next.resourceCards().containsKey(TARSONIS_AREA_1), "fully depleted area's ResourceCard must be removed");
    }

    @Test
    void applyingWorkersGrantedByEventCardAddsDirectlyToAvailableWorkers() {
        GameState state = baseState(eventCardNamed("Rich Vein")).build();
        EventCardId card = eventCardNamed("Rich Vein");

        GameState next = Applier.apply(state, new Event.WorkersGrantedByEventCard(KERRIGAN, card, 2));

        Player kerrigan = next.players().get(KERRIGAN);
        assertEquals(4, kerrigan.workerPool().available());
        assertEquals(0, kerrigan.workerPool().unavailable());
    }

    @Test
    void applyingAreaUndepletedByEventCardStepsDepletionDownToNone() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN).turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN)).player(player(RAYNOR))
                .planet(PRIDEWATER, 3).depleteArea(PRIDEWATER, 0, Depletion.PARTIALLY_DEPLETED)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();
        EventCardId card = eventCardNamed("Rich Vein");

        GameState next = Applier.apply(state, new Event.AreaUndepletedByEventCard(KERRIGAN, card, PRIDEWATER_AREA_0));

        assertEquals(Depletion.NONE, next.planets().get(PRIDEWATER).depletion().get(0));
    }

    @Test
    void applyingTransportsRelocatedByEventCardReassignsEachTransportsRoute() {
        RouteId routeA = new RouteId(0);
        RouteId routeB = new RouteId(1);
        TransportId transport = new TransportId(KERRIGAN, 0);
        GameState state = baseState(eventCardNamed("Emergency Rerouting"))
                .route(routeA, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .route(routeB, new RouteEndpoint(PRIDEWATER, Side.NORTH), new RouteEndpoint(TARSONIS, Side.SOUTH))
                .transport(transport, routeA)
                .build();

        GameState next = Applier.apply(state, new Event.TransportsRelocatedByEventCard(
                KERRIGAN, eventCardNamed("Emergency Rerouting"), Map.of(transport, routeB)));

        assertEquals(new Transport(transport, routeB), next.transports().get(transport));
    }

    @Test
    void applyingNavigationRouteEndpointsSwappedReplacesEachRoutesNamedEnd() {
        RouteId routeA = new RouteId(0);
        RouteId routeB = new RouteId(1);
        GameState state = baseState(eventCardNamed("Navigation Error"))
                .zAxisRoute(routeA, new RouteEndpoint(PRIDEWATER, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .zAxisRoute(routeB, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(BHEKAR_RO, Side.WEST))
                .build();

        GameState next = Applier.apply(state, new Event.NavigationRouteEndpointsSwapped(
                KERRIGAN, eventCardNamed("Navigation Error"),
                routeA, false, new RouteEndpoint(ABADDON, Side.EAST),
                routeB, true, new RouteEndpoint(TARSONIS, Side.WEST)));

        NavigationRoute.ZAxisRoute newRouteA = (NavigationRoute.ZAxisRoute) next.routes().get(routeA);
        NavigationRoute.ZAxisRoute newRouteB = (NavigationRoute.ZAxisRoute) next.routes().get(routeB);
        assertEquals(new RouteEndpoint(PRIDEWATER, Side.EAST), newRouteA.majorEnd());
        assertEquals(new RouteEndpoint(ABADDON, Side.EAST), newRouteA.minorEnd());
        assertEquals(new RouteEndpoint(TARSONIS, Side.WEST), newRouteB.majorEnd());
        assertEquals(new RouteEndpoint(BHEKAR_RO, Side.WEST), newRouteB.minorEnd());
    }
}
