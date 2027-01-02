package engine.query;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.UnitDefId;
import engine.catalog.UnitPredicate;
import engine.catalog.UnitType;
import engine.state.BattleStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.UnitId;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * D2 (BW9.10, docs/plans/bw9-combat-technology-cards-plan.md): each {@link UnitPredicate} variant
 * proved against a synthetic fixture, independent of any real card (BW9.11 authors the real
 * carriers) — the same "infrastructure lands and is proved before its consumers" shape BW9.9 used
 * for {@code timing}/{@code scope}.
 */
class UnitPredicateQueryTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ABILITY_OWNER = GameStateFixtures.RAYNOR;
    private static final PlayerId OPPONENT = GameStateFixtures.KERRIGAN;
    private static final PlanetId PLANET = GameStateFixtures.PRIDEWATER;
    private static final OrderId ORDER = new OrderId(ABILITY_OWNER, OrderType.MOBILIZE, false, 0);

    // Protoss Zealot: GROUND, cost 2 (2 mineral, 0 gas), not an assist unit.
    private static final UnitId ZEALOT = new UnitId(OPPONENT, CatalogFixtures.PROTOSS_ZEALOT, 0);
    // Protoss Dragoon: GROUND, cost 3, not an assist unit.
    private static final UnitId DRAGOON = new UnitId(OPPONENT, CatalogFixtures.PROTOSS_DRAGOON, 0);
    // Protoss High Templar: GROUND, cost 1, an assist unit (support value 0).
    private static final UnitId HIGH_TEMPLAR = new UnitId(OPPONENT, CatalogFixtures.PROTOSS_HIGH_TEMPLAR, 0);
    // Protoss Scout: FLYING, cost 4, not an assist unit.
    private static final UnitId SCOUT = new UnitId(OPPONENT, CatalogFixtures.PROTOSS_SCOUT, 0);

    private static Frame.BattleFrame frame() {
        return new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ABILITY_OWNER, OPPONENT);
    }

    private static GameStateBuilder baseState() {
        // Every UnitPredicateQuery.matches candidate must be a live unit (BW10.2: it looks up
        // Unit.heroFrom off state.units()), so every synthetic candidate id above is minted here.
        return new GameStateBuilder().firstPlayer(ABILITY_OWNER).turnOrder(ABILITY_OWNER, OPPONENT).planet(PLANET, 1)
                .unit(ZEALOT, PLANET, 0).unit(DRAGOON, PLANET, 0).unit(HIGH_TEMPLAR, PLANET, 0).unit(SCOUT, PLANET, 0);
    }

    // -- UnitPredicate.OfType (Charon Boosters: "his participating flying units") --

    @Test
    void ofTypeMatchesOnlyThatPrintedTypeClass() {
        GameState state = baseState().build();
        UnitPredicate flying = new UnitPredicate.OfType(UnitType.FLYING);

        assertTrue(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, SCOUT, flying));
        assertFalse(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, ZEALOT, flying));
    }

    @Test
    void ofTypeGroundMatchesGroundNotFlying() {
        GameState state = baseState().build();
        UnitPredicate ground = new UnitPredicate.OfType(UnitType.GROUND);

        assertTrue(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, ZEALOT, ground));
        assertFalse(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, SCOUT, ground));
    }

    // -- UnitPredicate.AssistUnit (Feedback: "his assist units in the skirmish") --

    @Test
    void assistUnitMatchesOnlyPrintedAssistUnits() {
        GameState state = baseState().build();
        UnitPredicate assist = new UnitPredicate.AssistUnit();

        assertTrue(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, HIGH_TEMPLAR, assist));
        assertFalse(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, ZEALOT, assist));
    }

    // -- UnitPredicate.CostBelowUnitCount (Leg Enhancements: "his ground units ... with cost ...
    // less than the number of your Zealots in the battle") --

    @Test
    void costBelowUnitCountNeverMatchesTheWrongType() {
        GameState state = baseState()
                .unit(new UnitId(ABILITY_OWNER, CatalogFixtures.PROTOSS_ZEALOT, 0), PLANET, 0)
                .unit(new UnitId(ABILITY_OWNER, CatalogFixtures.PROTOSS_ZEALOT, 1), PLANET, 0)
                .build();
        UnitPredicate predicate = new UnitPredicate.CostBelowUnitCount(UnitType.GROUND, CatalogFixtures.PROTOSS_ZEALOT);

        // SCOUT is FLYING (cost 4) and would never satisfy "< 2" anyway, but the type gate alone
        // is enough to exclude it.
        assertFalse(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, SCOUT, predicate));
    }

    @Test
    void costBelowUnitCountMatchesStrictlyBelowTheLiveCount() {
        GameState state = baseState()
                .unit(new UnitId(ABILITY_OWNER, CatalogFixtures.PROTOSS_ZEALOT, 0), PLANET, 0)
                .unit(new UnitId(ABILITY_OWNER, CatalogFixtures.PROTOSS_ZEALOT, 1), PLANET, 0)
                .build();
        UnitPredicate predicate = new UnitPredicate.CostBelowUnitCount(UnitType.GROUND, CatalogFixtures.PROTOSS_ZEALOT);

        // Two live Zealots: High Templar's cost 1 < 2 matches; Dragoon's cost 3 does not.
        assertTrue(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, HIGH_TEMPLAR, predicate));
        assertFalse(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, DRAGOON, predicate));
    }

    @Test
    void costBelowUnitCountRefusesAnEqualCostAtTheBoundary() {
        GameState state = baseState()
                .unit(new UnitId(ABILITY_OWNER, CatalogFixtures.PROTOSS_ZEALOT, 0), PLANET, 0)
                .unit(new UnitId(ABILITY_OWNER, CatalogFixtures.PROTOSS_ZEALOT, 1), PLANET, 0)
                .build();
        UnitPredicate predicate = new UnitPredicate.CostBelowUnitCount(UnitType.GROUND, CatalogFixtures.PROTOSS_ZEALOT);

        // Zealot's own cost, 2, equals the live count of 2 — "less than" excludes the boundary.
        assertFalse(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, ZEALOT, predicate));
    }

    @Test
    void costBelowUnitCountCountsOnlyTheAbilityOwnersOwnUnits() {
        // The opponent, not the ability owner, holds two Zealots — the ability owner's own live
        // count is 0, so nothing can ever satisfy "cost < 0".
        GameState state = baseState()
                .unit(new UnitId(OPPONENT, CatalogFixtures.PROTOSS_ZEALOT, 0), PLANET, 0)
                .unit(new UnitId(OPPONENT, CatalogFixtures.PROTOSS_ZEALOT, 1), PLANET, 0)
                .build();
        UnitPredicate predicate = new UnitPredicate.CostBelowUnitCount(UnitType.GROUND, CatalogFixtures.PROTOSS_ZEALOT);

        assertFalse(UnitPredicateQuery.matches(state, CATALOG, frame(), ABILITY_OWNER, HIGH_TEMPLAR, predicate));
    }

    /** The official FAQ: an Archon's cost includes its two High Templars (4 in Brood War), a Lurker's its Hydralisk (4). */
    @Test
    void costBelowUnitCountIncludesTheUnitsDestroyedToBuildIt() {
        UnitPredicate predicate = new UnitPredicate.CostBelowUnitCount(UnitType.GROUND, CatalogFixtures.PROTOSS_ZEALOT);
        for (UnitDefId type : List.of(CatalogFixtures.PROTOSS_ARCHON, CatalogFixtures.ZERG_LURKER)) {
            UnitId unit = new UnitId(OPPONENT, type, 0);
            GameStateBuilder builder = baseState().broodWar(true).unit(unit, PLANET, 0);
            for (int i = 0; i < 4; i++) {
                builder.unit(new UnitId(ABILITY_OWNER, CatalogFixtures.PROTOSS_ZEALOT, i), PLANET, 0);
            }
            GameState fourZealots = builder.build();
            GameState fiveZealots = builder
                    .unit(new UnitId(ABILITY_OWNER, CatalogFixtures.PROTOSS_ZEALOT, 4), PLANET, 0).build();

            assertFalse(UnitPredicateQuery.matches(fourZealots, CATALOG, frame(), ABILITY_OWNER, unit, predicate), type::toString);
            assertTrue(UnitPredicateQuery.matches(fiveZealots, CATALOG, frame(), ABILITY_OWNER, unit, predicate), type::toString);
        }
    }
}
