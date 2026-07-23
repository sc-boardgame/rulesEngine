package engine.effect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.UnitIconSet;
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

    /** {@code RuleId.KEY_BG_020}/{@code KEY_BG_040} (M9.4): both keyword-granting abilities fire at the same point. */
    @Test
    void cloakingAndDetectorFireAtGrantKeyword() {
        assertEquals(HookPoint.GRANT_KEYWORD, HookRegistry.pointOf(new Ability.GrantsCloaking(UnitIconSet.any())));
        assertEquals(HookPoint.GRANT_KEYWORD, HookRegistry.pointOf(new Ability.GrantsDetector()));
    }

    /** {@code RuleId.GVF_BG_020} (M9.4, Lockdown/Dark Swarm): both capability-stripping shapes fire at the same point. */
    @Test
    void capabilityStrippingFiresAtModifyCapabilities() {
        assertEquals(HookPoint.MODIFY_CAPABILITIES,
                HookRegistry.pointOf(new Ability.StripsOpposingCapability(UnitIconSet.any(), true, true)));
        assertEquals(HookPoint.MODIFY_CAPABILITIES,
                HookRegistry.pointOf(new Ability.StripsGroundCapabilityExcept(UnitIconSet.any())));
    }

    @Test
    void nullifiesOpposingSupportFiresAtModifySupport() {
        assertEquals(HookPoint.MODIFY_SUPPORT, HookRegistry.pointOf(new Ability.NullifiesOpposingSupport()));
    }

    @Test
    void setsBothAttackToZeroFiresAtComputeValuesAlongsideGain() {
        assertEquals(HookPoint.COMPUTE_VALUES, HookRegistry.pointOf(new Ability.SetsBothAttackToZero()));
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
