package engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import engine.catalog.CatalogFixtures;
import engine.state.GameStateFixtures;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * {@code RuleId.KEY_BW_260} (Mind Control, docs/brood-war-plan.md §3 Decision D5): direct unit
 * tests of {@link UnitQuery#controllerOf}/{@link UnitQuery#isHero}, the two primitives every
 * control-flavored rule audited in BW8.4 reads through.
 */
class UnitQueryTest {

    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final UnitId MARINE = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);

    /** {@code RuleId.CORE_BG_020}: with no mind-controller present, the controller is the permanent owner. */
    @Test
    void controllerOfIsTheOwnerWhenNeverMindControlled() {
        Unit unit = new Unit(MARINE, new UnitLocation.InArea(GameStateFixtures.PRIDEWATER, 0), Optional.empty());

        assertEquals(RAYNOR, UnitQuery.controllerOf(unit));
    }

    @Test
    void controllerOfIsTheMindControllerWhenPresent() {
        Unit unit = new Unit(
                MARINE, new UnitLocation.InArea(GameStateFixtures.PRIDEWATER, 0), Optional.of(KERRIGAN));

        assertEquals(KERRIGAN, UnitQuery.controllerOf(unit));
    }

    /**
     * HERO-BW-070: no unit can be a hero yet (BW10's own job) — unconditionally
     * {@code false} until {@link Unit} gains a hero marker.
     */
    @Test
    void isHeroIsUnconditionallyFalseBeforeBw10() {
        Unit unit = new Unit(MARINE, new UnitLocation.InArea(GameStateFixtures.PRIDEWATER, 0), Optional.empty());

        assertFalse(UnitQuery.isHero(unit));
    }
}
