package engine.query;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.TriggeredSplash;
import engine.state.UnitId;
import org.junit.jupiter.api.Test;
import org.pcollections.PSet;

/**
 * {@code RuleId.HERO_BW_060} (BW10.2, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5's
 * "immunity sweep"): {@link BattleQuery#splashCasualtyCandidates} never offers a hero as a
 * casualty — mirrors {@code engine.query.UnitPredicateQueryTest}'s own direct-query-test style,
 * proving the exclusion at the one shared reading rather than through the full decider cascade
 * ({@code BattleDeciderTest} already proves the pool-empties-then-auto-skips consumer behavior
 * for the structurally identical Spawn Broodling/forced-destroy pools).
 */
class BattleQueryHeroTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ATTACKER = GameStateFixtures.RAYNOR;
    private static final PlayerId DEFENDER = GameStateFixtures.KERRIGAN;
    private static final PlanetId PLANET = GameStateFixtures.PRIDEWATER;
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);
    private static final LeadershipCardId SOME_HERO_CARD = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);

    // Splash triggered by the attacker's own card affects the defender's surviving units.
    private static final TriggeredSplash.ExtraCasualty ENTRY = new TriggeredSplash.ExtraCasualty(BattleSide.ATTACKER);

    private static Frame.BattleFrame frame() {
        return new Frame.BattleFrame(BattleStep.RESOLVE_SPLASH_DAMAGE, ORDER, PLANET, 0, ATTACKER, DEFENDER);
    }

    @Test
    void aHeroIsNeverOfferedAsASplashCasualty() {
        UnitId hero = new UnitId(DEFENDER, CatalogFixtures.ZERG_INFESTED_TERRAN, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER).turnOrder(ATTACKER, DEFENDER).planet(PLANET, 1)
                .heroUnit(hero, PLANET, 0, SOME_HERO_CARD)
                .build();

        PSet<UnitId> candidates = BattleQuery.splashCasualtyCandidates(state, CATALOG, frame(), ENTRY);

        assertTrue(candidates.isEmpty());
    }

    @Test
    void anOrdinaryUnitOfTheSameTypeIsOfferedAsASplashCasualty() {
        UnitId ordinary = new UnitId(DEFENDER, CatalogFixtures.ZERG_INFESTED_TERRAN, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER).turnOrder(ATTACKER, DEFENDER).planet(PLANET, 1)
                .unit(ordinary, PLANET, 0)
                .build();

        PSet<UnitId> candidates = BattleQuery.splashCasualtyCandidates(state, CATALOG, frame(), ENTRY);

        assertFalse(candidates.isEmpty());
        assertTrue(candidates.contains(ordinary));
    }
}
