package engine.state;

import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.AreaDef;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.CatalogFixtures;
import engine.catalog.Cost;
import engine.catalog.Faction;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Race;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDef;
import engine.catalog.UnitDefId;
import engine.catalog.UnitType;
import engine.query.CombatCardQuery;
import engine.query.FactionSheetQuery;
import engine.query.UnitLocationQuery;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/** Sanity checks for {@link PlaytestFixtures}'s composable {@link Player} enrichers. */
class PlaytestFixturesTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");

    @Test
    void withAllCombatCardsFillsHandWithExactlyTheFactionsCombatCardsAndEmptiesTheDrawPile() {
        Player player = PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN);

        Player enriched = PlaytestFixtures.withAllCombatCards(player, CATALOG);

        long expectedCount = CATALOG.factionCardPool().get(Faction.KERRIGAN).stream()
                .filter(id -> CombatCardQuery.asStandard(CATALOG, id).isPresent()
                        || CombatCardQuery.asReinforcement(CATALOG, id).isPresent())
                .count();
        assertEquals(expectedCount, enriched.hand().size());
        assertTrue(enriched.hand().stream().allMatch(id -> CombatCardQuery.asStandard(CATALOG, id).isPresent()
                || CombatCardQuery.asReinforcement(CATALOG, id).isPresent()));

        // Moved, not copied: the draw pile ends up empty — fine, since a later draw finding
        // nothing left is expected to simply draw nothing rather than fail.
        assertTrue(enriched.combatCardDrawPile().isEmpty());
    }

    @Test
    void withMaxedBuildingsSetsEveryTrackToLevelThree() {
        Player player = PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN);

        Player enriched = PlaytestFixtures.withMaxedBuildings(player);

        for (BuildingType type : BuildingType.values()) {
            assertEquals(3, enriched.buildingLevels().get(type));
        }
    }

    @Test
    void withFullModulesGivesZergAtLeastOneOfEachModuleItCanBuildUpToItsSpaceLimit() {
        Player player = PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN);

        Player enriched = PlaytestFixtures.withFullModules(player, CATALOG);

        // Zerg has no Supply module (UNIT-BG-080): only Research and Air Support are ever offered.
        assertTrue(enriched.moduleCounts().getOrDefault(ModuleType.RESEARCH_AND_DEVELOPMENT, 0) >= 1);
        assertTrue(enriched.moduleCounts().getOrDefault(ModuleType.AIR_SUPPORT, 0) >= 1);
        assertEquals(0, enriched.moduleCounts().getOrDefault(ModuleType.SUPPLY, 0));
        int total = enriched.moduleCounts().values().stream().mapToInt(Integer::intValue).sum();
        assertEquals(FactionSheetQuery.of(CATALOG, Faction.KERRIGAN, false).moduleSpaceLimit(), total);
    }

    /**
     * Brood War's own three module types ({@code MOD-BW-110}…{@code 140}) carry no {@code
     * ModuleDef} yet (schema only as of BW1; content lands in BW7), so the base-game module types
     * are the only ones {@link ModuleType#values()} can be expected to be buildable at all.
     */
    @Test
    void withFullModulesGivesTerranAtLeastOneOfEachOfItsThreeModuleTypes() {
        Player player = PlaytestFixtures.minimalPlayer(new PlayerId("raynor"), Faction.RAYNOR);

        Player enriched = PlaytestFixtures.withFullModules(player, CATALOG);

        for (ModuleType type : Set.of(ModuleType.SUPPLY, ModuleType.RESEARCH_AND_DEVELOPMENT, ModuleType.AIR_SUPPORT)) {
            assertTrue(enriched.moduleCounts().getOrDefault(type, 0) >= 1);
        }
        int total = enriched.moduleCounts().values().stream().mapToInt(Integer::intValue).sum();
        assertEquals(FactionSheetQuery.of(CATALOG, Faction.RAYNOR, false).moduleSpaceLimit(), total);
    }

    @Test
    void withAllTechnologiesPopulatesOnlyPlayAreaEffectsAndLeavesCombatDeckJoinersToWithAllCombatCards() {
        List<CardId> allTechnologyIds = CATALOG.factionCardPool().get(Faction.KERRIGAN).stream()
                .filter(id -> CATALOG.cards().get(id) instanceof CardDef.TechnologyCard)
                .toList();
        Player player = withTechnologyDeck(
                PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), allTechnologyIds);

        Player enriched = PlaytestFixtures.withAllTechnologies(player, CATALOG);

        long expectedPlayArea = allTechnologyIds.stream()
                .filter(id -> CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect)
                .count();
        assertEquals(expectedPlayArea, enriched.playAreaTechnologies().size());
        assertTrue(enriched.playAreaTechnologies().stream()
                .allMatch(id -> CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect));
        assertTrue(allTechnologyIds.size() > expectedPlayArea, "sanity: some of this faction's tech cards do join the Combat deck");

        // Combat-deck-joining technology cards are withAllCombatCards's concern (it resolves them
        // via CombatCardQuery too), not this method's — left untouched here so the two enrichers
        // never fight over the same physical card.
        assertTrue(enriched.combatCardDrawPile().isEmpty());

        // Cleared out of technologyDeck either way (both categories), so Research reads all of
        // them as already owned rather than still purchasable.
        assertTrue(enriched.technologyDeck().isEmpty());
    }

    private static Player withTechnologyDeck(Player player, List<CardId> technologyDeck) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), org.pcollections.HashTreePSet.from(technologyDeck),
                player.playAreaTechnologies(), player.eliminated(), HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    @Test
    void withFullWorkerPoolGivesEveryPhysicalWorkerAvailable() {
        Player player = PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN);

        Player enriched = PlaytestFixtures.withFullWorkerPool(player, CATALOG);

        assertEquals(CATALOG.workers().get(Faction.KERRIGAN.race()).componentCount(), enriched.workerPool().available());
        assertEquals(0, enriched.workerPool().unavailable());
        assertTrue(enriched.workerPool().working().isEmpty());
    }

    @Test
    void smallConnectedGalaxyBuildsFourMutuallyReachablePlanetsWithBasesAndTransportsButNoUnits() {
        PlayerId raynor = new PlayerId("raynor");
        PlanetId dylarIv = new PlanetId(CatalogFixtures.DYLAR_IV.name());
        PlanetId helios = new PlanetId(CatalogFixtures.HELIOS.name());
        PlanetId abaddon = new PlanetId(CatalogFixtures.ABADDON.name());
        PlanetId braken = new PlanetId(CatalogFixtures.BRAKEN.name());

        GameState state = PlaytestFixtures.smallConnectedGalaxy(KERRIGAN, Faction.KERRIGAN, raynor, Faction.RAYNOR)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS))
                .build();

        assertEquals(Map.of(dylarIv, 4, helios, 4, abaddon, 2, braken, 3), state.planets().entrySet().stream()
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, e -> e.getValue().depletion().size())));

        // 3 ordinary routes + 2 z-axis routes: every planet reachable from every other in at most one hop.
        assertEquals(5, state.routes().size());
        long normalRoutes = state.routes().values().stream()
                .filter(r -> r instanceof NavigationRoute.NormalRoute).count();
        long zAxisRoutes = state.routes().values().stream()
                .filter(r -> r instanceof NavigationRoute.ZAxisRoute).count();
        assertEquals(3, normalRoutes);
        assertEquals(2, zAxisRoutes);
        Set<Set<PlanetId>> connections = state.routes().values().stream()
                .map(r -> switch (r) {
                    case NavigationRoute.NormalRoute normal -> Set.of(normal.a().planet(), normal.b().planet());
                    case NavigationRoute.ZAxisRoute z -> Set.of(z.majorEnd().planet(), z.minorEnd().planet());
                })
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of(
                Set.of(dylarIv, helios), Set.of(dylarIv, abaddon), Set.of(helios, braken),
                Set.of(dylarIv, braken), Set.of(abaddon, helios)), connections);

        // Player 1 (Kerrigan) on Dylar IV/Abaddon; Player 2 (Raynor) on Helios/Braken.
        Set<PlanetId> kerriganBasePlanets = state.bases().values().stream()
                .filter(b -> b.id().owner().equals(KERRIGAN)).map(Base::planet).collect(java.util.stream.Collectors.toSet());
        Set<PlanetId> raynorBasePlanets = state.bases().values().stream()
                .filter(b -> b.id().owner().equals(raynor)).map(Base::planet).collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of(dylarIv, abaddon), kerriganBasePlanets);
        assertEquals(Set.of(helios, braken), raynorBasePlanets);

        // A transport for both players on every one of the five routes.
        assertEquals(10, state.transports().size());
        Set<RouteId> kerriganTransportRoutes = state.transports().values().stream()
                .filter(t -> t.id().owner().equals(KERRIGAN)).map(Transport::route).collect(java.util.stream.Collectors.toSet());
        Set<RouteId> raynorTransportRoutes = state.transports().values().stream()
                .filter(t -> t.id().owner().equals(raynor)).map(Transport::route).collect(java.util.stream.Collectors.toSet());
        assertEquals(state.routes().keySet(), kerriganTransportRoutes);
        assertEquals(state.routes().keySet(), raynorTransportRoutes);

        assertTrue(state.units().isEmpty());
    }

    @Test
    void withOneOfEachUnitTypePicksTheAreaWithMostRoomWhenNoAreaFitsTheWholeRealZergRoster() {
        PlanetId dylarIv = new PlanetId(CatalogFixtures.DYLAR_IV.name());
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(dylarIv, 4);

        GameState state = PlaytestFixtures.withOneOfEachUnitType(
                        builder, PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), dylarIv, CATALOG)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS))
                .build();

        // Dylar IV's areas are [3, 3, 3, 2] (GalaxyFixtures) and the real Zerg roster has 8 designs,
        // so no area fits the whole roster: the first area achieving the largest limit (3, area 0)
        // wins, and only 3 of the 8 designs (alphabetically first by UnitDefId) get placed.
        assertEquals(3, state.units().size());
        assertTrue(state.units().values().stream().allMatch(u -> UnitLocationQuery.isInArea(u, dylarIv, 0)));
        Set<String> placedKeys = state.units().keySet().stream().map(id -> id.type().key()).collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("zerg_defiler", "zerg_guardian", "zerg_hydralisk"), placedKeys);
        assertTrue(state.units().keySet().stream().allMatch(id -> id.owner().equals(KERRIGAN) && id.index() == 0));
    }

    @Test
    void withOneOfEachUnitTypePlacesTheWholeRosterWhenAnAreaHasEnoughRoom() {
        UnitDefId unitA = new UnitDefId("test_a");
        UnitDefId unitB = new UnitDefId("test_b");
        UnitDefId unitC = new UnitDefId("test_c");
        Map<UnitDefId, UnitDef> units = Map.of(
                unitA, new UnitDef(unitA, Race.ZERG, "A", new Cost(0, 0), 9, UnitType.GROUND, true, false, false, 1),
                unitB, new UnitDef(unitB, Race.ZERG, "B", new Cost(0, 0), 9, UnitType.GROUND, true, false, false, 1),
                unitC, new UnitDef(unitC, Race.ZERG, "C", new Cost(0, 0), 9, UnitType.GROUND, true, false, false, 1));
        PlanetDefId planetDefId = new PlanetDefId("test_planet");
        PlanetDef planetDef = new PlanetDef(
                planetDefId, "Test Planet", List.of(new AreaDef(2, 0), new AreaDef(5, 0)),
                java.util.EnumSet.noneOf(engine.catalog.Side.class));
        Catalog syntheticCatalog = new Catalog(
                Map.of(), units, Map.of(planetDefId, planetDef), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                Map.of(), TreePVector.empty(), Map.of(), 4, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                Map.of(), Map.of(), Map.of(), 12);

        PlanetId planet = new PlanetId(planetDefId.name());
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(planet, 2);

        GameState state = PlaytestFixtures.withOneOfEachUnitType(
                        builder, PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN), planet, syntheticCatalog)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS))
                .build();

        // Area 0 has room for only 2; area 1 has room for 5, enough for the whole 3-design roster.
        assertEquals(3, state.units().size());
        assertTrue(state.units().values().stream().allMatch(u -> UnitLocationQuery.isInArea(u, planet, 1)));
        assertEquals(Set.of(unitA, unitB, unitC),
                state.units().keySet().stream().map(UnitId::type).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void fullyLoadedTwoPlayerPlanningPhaseBuildsOneFullyEnrichedGameForBothPlayers() {
        GameState state = PlaytestFixtures.fullyLoadedTwoPlayerPlanningPhase(CATALOG);
        Catalog catalog = CATALOG;

        PlayerId zerg = new PlayerId("kerrigan");
        PlayerId protoss = new PlayerId("tassadar");
        PlanetId dylarIv = new PlanetId(CatalogFixtures.DYLAR_IV.name());
        PlanetId helios = new PlanetId(CatalogFixtures.HELIOS.name());
        Player zergPlayer = state.players().get(zerg);
        Player protossPlayer = state.players().get(protoss);

        assertEquals(Faction.KERRIGAN, zergPlayer.faction());
        assertEquals(Faction.TASSADAR, protossPlayer.faction());

        // Buildings maxed and modules filled for both players.
        for (Player player : List.of(zergPlayer, protossPlayer)) {
            for (BuildingType type : BuildingType.values()) {
                assertEquals(3, player.buildingLevels().get(type));
            }
            int totalModules = player.moduleCounts().values().stream().mapToInt(Integer::intValue).sum();
            assertEquals(FactionSheetQuery.of(catalog, player.faction(), false).moduleSpaceLimit(), totalModules);
        }

        // All play-area technologies owned, technology decks fully drained, for both players.
        for (Player player : List.of(zergPlayer, protossPlayer)) {
            long expectedPlayArea = catalog.factionCardPool().get(player.faction()).stream()
                    .filter(id -> catalog.cards().get(id) instanceof CardDef.TechnologyCard tech
                            && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect)
                    .count();
            assertEquals(expectedPlayArea, player.playAreaTechnologies().size());
            assertTrue(player.technologyDeck().isEmpty());
        }

        // Every combat-effective card (native or tech-derived) for each faction is in hand, and
        // the draw pile is left empty (fine: a draw finding nothing left simply draws nothing).
        for (Player player : List.of(zergPlayer, protossPlayer)) {
            long expectedHand = catalog.factionCardPool().get(player.faction()).stream()
                    .filter(id -> CombatCardQuery.asStandard(catalog, id).isPresent()
                            || CombatCardQuery.asReinforcement(catalog, id).isPresent())
                    .count();
            assertEquals(expectedHand, player.hand().size());
            assertTrue(player.combatCardDrawPile().isEmpty());
        }

        // Each player's own big planet holds one of every unit type it can field, up to that
        // area's own capacity — same area-selection logic proven for withOneOfEachUnitType alone.
        assertEquals(3, state.units().values().stream().filter(u -> UnitLocationQuery.isOnPlanet(u, dylarIv)).count());
        assertTrue(state.units().values().stream().filter(u -> UnitLocationQuery.isOnPlanet(u, dylarIv)).allMatch(u -> UnitLocationQuery.isInArea(u, dylarIv, 0)));
        assertEquals(4, state.units().values().stream().filter(u -> UnitLocationQuery.isOnPlanet(u, helios)).count());
        assertTrue(state.units().values().stream().filter(u -> UnitLocationQuery.isOnPlanet(u, helios)).allMatch(u -> UnitLocationQuery.isInArea(u, helios, 0)));
        assertTrue(state.units().keySet().stream()
                .allMatch(id -> id.owner().equals(zerg) ? id.type().key().startsWith("zerg_") : id.type().key().startsWith("protoss_")));

        // At the very start of round 1's Planning Phase: the full round schedule still pending, no
        // order placed anywhere yet.
        Frame.PlanningFrame planningFrame = (Frame.PlanningFrame) state.flow().stack().get(0);
        assertEquals(CATALOG.ordersPerRound() * 2, planningFrame.pending().size());
        assertTrue(state.orders().isEmpty());

        // The Event deck matches a real 2-player Setup's own shape (SET-BG-060): Stage I/II each
        // lose eventDeckRemovalCounts.get(2) cards, Stage III is untouched, nothing drawn yet.
        int removalCount = catalog.eventDeckRemovalCounts().get(2);
        long stageISize = catalog.eventCards().values().stream().filter(d -> d.stage() == engine.catalog.Stage.I).count();
        long stageIISize = catalog.eventCards().values().stream().filter(d -> d.stage() == engine.catalog.Stage.II).count();
        long stageIIISize = catalog.eventCards().values().stream().filter(d -> d.stage() == engine.catalog.Stage.III).count();
        assertEquals((stageISize - removalCount) + (stageIISize - removalCount) + stageIIISize, state.eventDeck().size());
        assertTrue(state.eventCards().isEmpty(), "no Event card has been drawn yet");
    }
}
