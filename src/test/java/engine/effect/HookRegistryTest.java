package engine.effect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import org.junit.jupiter.api.Test;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * M9.1: the classification switch that stands in for "handler registration"
 * (docs/plans/m9-combat-cards-keywords-plan.md's Decision 1 — {@link Ability} is data, not code,
 * so {@code engine.catalog} never depends on {@code engine.effect}; this registry is what decides
 * where each variant fires).
 */
class HookRegistryTest {

    @Test
    void gainFiresAtComputeValues() {
        assertEquals(HookPoint.COMPUTE_VALUES, HookRegistry.pointOf(new Ability.Gain(1, 1)));
    }

    @Test
    void atFiltersToOnlyTheAbilitiesRegisteredForThatPoint() {
        Ability gain = new Ability.Gain(2, 0);
        PVector<Ability> abilities = TreePVector.<Ability>empty().plus(gain);

        assertEquals(TreePVector.<Ability>empty().plus(gain), HookRegistry.at(HookPoint.COMPUTE_VALUES, abilities));
        assertTrue(HookRegistry.at(HookPoint.START_OF_BATTLE, abilities).isEmpty(),
                "no Ability variant fires at START_OF_BATTLE yet (M9.5)");
    }

    @Test
    void atPreservesOriginalOrder() {
        Ability first = new Ability.Gain(1, 0);
        Ability second = new Ability.Gain(2, 0);
        PVector<Ability> abilities = TreePVector.<Ability>empty().plus(first).plus(second);

        assertEquals(TreePVector.<Ability>empty().plus(first).plus(second),
                HookRegistry.at(HookPoint.COMPUTE_VALUES, abilities));
    }
}
