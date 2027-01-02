package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.event.Event;
import engine.state.BaseId;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.HeroRetaliationTarget;
import engine.state.InstallationId;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.UnitId;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;

/**
 * {@code HERO-BW-030} (BW10.5, Gantrithor, Decision D12): {@code
 * HeroRetaliationQuery#retaliationTriggerEvent}'s own "did this destruction remove a hero with an
 * on-destruction ability" read, and {@link HeroRetaliationQuery#candidates}' own planet-wide enemy
 * scan.
 */
class HeroRetaliationQueryTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId OWNER = new PlayerId("owner");
    private static final PlayerId ENEMY = new PlayerId("enemy");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final PlanetId OTHER_PLANET = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
    private static final LeadershipCardId GANTRITHOR = new LeadershipCardId(Faction.TASSADAR, Stage.II, 1);
    private static final LeadershipCardId JIM_RAYNOR = new LeadershipCardId(Faction.RAYNOR, Stage.II, 0);

    private static Player withChosenCard(PlayerId id, Faction faction, LeadershipCardId card) {
        Player player = PlaytestFixtures.minimalPlayer(id, faction);
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), player.leadershipCardsInPlayArea(),
                player.specialOrderPool());
    }

    // -- retaliationTriggerEvent --

    @Test
    void ordinaryUnitDestructionTriggersNothing() {
        UnitId zergling = new UnitId(OWNER, CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER).planet(PLANET, 1)
                .unit(zergling, PLANET, 0)
                .build();

        assertEquals(Optional.empty(), HeroRetaliationQuery.retaliationTriggerEvent(state, CATALOG, zergling));
    }

    @Test
    void aHeroWithNoOnDestructionAbilityTriggersNothing() {
        UnitId raynor = new UnitId(OWNER, CatalogFixtures.TERRAN_VULTURE, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER).planet(PLANET, 1)
                .player(withChosenCard(OWNER, Faction.RAYNOR, JIM_RAYNOR))
                .heroUnit(raynor, PLANET, 0, JIM_RAYNOR)
                .build();

        assertEquals(Optional.empty(), HeroRetaliationQuery.retaliationTriggerEvent(state, CATALOG, raynor));
    }

    @Test
    void gantrithorWithAnEnemyOnHisPlanetOpensAPendingRetaliation() {
        UnitId gantrithor = new UnitId(OWNER, CatalogFixtures.PROTOSS_CARRIER, 0);
        UnitId enemyUnit = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER, ENEMY).planet(PLANET, 1)
                .player(withChosenCard(OWNER, Faction.TASSADAR, GANTRITHOR))
                .heroUnit(gantrithor, PLANET, 0, GANTRITHOR)
                .unit(enemyUnit, PLANET, 0)
                .build();

        Optional<Event> event = HeroRetaliationQuery.retaliationTriggerEvent(state, CATALOG, gantrithor);

        assertEquals(Optional.of(new Event.HeroRetaliationPending(OWNER, gantrithor, PLANET)), event);
    }

    @Test
    void gantrithorWithNoEnemyAnywhereOnHisPlanetIsImpossibleInstead() {
        UnitId gantrithor = new UnitId(OWNER, CatalogFixtures.PROTOSS_CARRIER, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER).planet(PLANET, 1)
                .player(withChosenCard(OWNER, Faction.TASSADAR, GANTRITHOR))
                .heroUnit(gantrithor, PLANET, 0, GANTRITHOR)
                .build();

        Optional<Event> event = HeroRetaliationQuery.retaliationTriggerEvent(state, CATALOG, gantrithor);

        assertEquals(Optional.of(new Event.HeroRetaliationImpossible(OWNER, gantrithor, PLANET)), event);
    }

    /** An enemy present only on a different planet doesn't count — {@code Ability.OnDestructionDestroyEnemyOnPlanet}'s own "on the same planet." */
    @Test
    void anEnemyOnAnotherPlanetDoesNotCount() {
        UnitId gantrithor = new UnitId(OWNER, CatalogFixtures.PROTOSS_CARRIER, 0);
        UnitId enemyElsewhere = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER, ENEMY)
                .planet(PLANET, 1).planet(OTHER_PLANET, 1)
                .player(withChosenCard(OWNER, Faction.TASSADAR, GANTRITHOR))
                .heroUnit(gantrithor, PLANET, 0, GANTRITHOR)
                .unit(enemyElsewhere, OTHER_PLANET, 0)
                .build();

        Optional<Event> event = HeroRetaliationQuery.retaliationTriggerEvent(state, CATALOG, gantrithor);

        assertEquals(Optional.of(new Event.HeroRetaliationImpossible(OWNER, gantrithor, PLANET)), event);
    }

    // -- candidates --

    @Test
    void candidatesExcludeTheOwnersOwnUnitsBasesAndInstallations() {
        UnitId ownUnit = new UnitId(OWNER, CatalogFixtures.TERRAN_MARINE, 0);
        BaseId ownBase = new BaseId(OWNER, 0);
        InstallationId ownInstallation = new InstallationId(OWNER, CatalogFixtures.OVERMIND_TOKEN, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER).planet(PLANET, 1)
                .unit(ownUnit, PLANET, 0)
                .base(ownBase, PLANET, 0)
                .installation(ownInstallation, PLANET, 0)
                .build();

        assertTrue(HeroRetaliationQuery.candidates(state, OWNER, PLANET).isEmpty());
    }

    @Test
    void candidatesIncludeEveryEnemyUnitBaseAndInstallationOnThePlanet() {
        UnitId enemyUnit = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        BaseId enemyBase = new BaseId(ENEMY, 0);
        InstallationId enemyInstallation = new InstallationId(ENEMY, CatalogFixtures.OVERMIND_TOKEN, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER, ENEMY).planet(PLANET, 1)
                .unit(enemyUnit, PLANET, 0)
                .base(enemyBase, PLANET, 0)
                .installation(enemyInstallation, PLANET, 0)
                .build();

        Set<HeroRetaliationTarget> candidates = HeroRetaliationQuery.candidates(state, OWNER, PLANET);

        assertEquals(
                Set.of(
                        new HeroRetaliationTarget.DestroyUnit(enemyUnit),
                        new HeroRetaliationTarget.DestroyBase(enemyBase),
                        new HeroRetaliationTarget.DestroyInstallation(enemyInstallation)),
                candidates);
    }

    /** {@code RuleId.HERO_BW_070}: no opponent's card text destroys a hero. */
    @Test
    void candidatesExcludeEnemyHeroes() {
        UnitId enemyHero = new UnitId(ENEMY, CatalogFixtures.TERRAN_VULTURE, 0);
        UnitId enemyUnit = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER, ENEMY).planet(PLANET, 1)
                .heroUnit(enemyHero, PLANET, 0, JIM_RAYNOR)
                .unit(enemyUnit, PLANET, 0)
                .build();

        assertEquals(
                Set.of(new HeroRetaliationTarget.DestroyUnit(enemyUnit)),
                HeroRetaliationQuery.candidates(state, OWNER, PLANET));
    }

    @Test
    void candidatesExcludeEntitiesOnOtherPlanets() {
        UnitId enemyElsewhere = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER, ENEMY)
                .planet(PLANET, 1).planet(OTHER_PLANET, 1)
                .unit(enemyElsewhere, OTHER_PLANET, 0)
                .build();

        assertTrue(HeroRetaliationQuery.candidates(state, OWNER, PLANET).isEmpty());
    }

    /** {@code RuleId.KEY_BW_260}: a unit's <em>controller</em>, not its permanent owner, decides "enemy." */
    @Test
    void aMindControlledOwnUnitCountsAsAnEnemyByController() {
        UnitId capturedUnit = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER, ENEMY).planet(PLANET, 1)
                .mindControlledUnit(capturedUnit, PLANET, 0, OWNER)
                .build();

        // Now controlled by OWNER, so no longer an enemy target despite being owned by ENEMY.
        assertTrue(HeroRetaliationQuery.candidates(state, OWNER, PLANET).isEmpty());
    }
}
