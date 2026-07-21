package engine.effect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.UnitType;
import engine.rules.CombatValueRules;
import engine.state.UnitId;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * M9.1 (docs/plans/m9-combat-cards-keywords-plan.md's Decision 6): {@link ValuePipeline} is {@code
 * RuleId.BTL_BG_160} sub-step (b) as an ordered pipeline. Its acceptance criterion is behavior
 * preservation — with no active abilities, it must compute exactly what {@link
 * CombatValueRules#finalValues} alone already computed (mirrored from {@code
 * engine.rules.CombatValueRulesTest}) — plus proof that the one real stage (additive bonuses) and
 * the pipeline's statelessness ({@code RuleId.KEY_BG_010}) actually work.
 */
class ValuePipelineTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final UnitId ZERGLING = new UnitId(CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId HYDRALISK = new UnitId(CatalogFixtures.ZERG_HYDRALISK, 0);

    // Faction card pool index 0: standard(4, 5, 4, 3, ZERG_ZERGLING) — major (4,5), minor (4,3).
    private static final CardDef.CombatCard.Standard ZERG_STANDARD_1 = (CardDef.CombatCard.Standard)
            CATALOG.cards().get(CATALOG.factionCardPool().get(Faction.OVERMIND).get(0));

    @Test
    void withNoActiveAbilitiesComputesExactlyWhatCombatValueRulesAlreadyDid() {
        CombatValueRules.SideValues expected =
                CombatValueRules.finalValues(CATALOG, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);

        CombatValueRules.SideValues actual = ValuePipeline.compute(
                CATALOG, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, TreePVector.empty());

        assertEquals(expected, actual);
    }

    @Test
    void minorValuesCasePassesThroughUnchangedToo() {
        CombatValueRules.SideValues expected =
                CombatValueRules.finalValues(CATALOG, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND);

        CombatValueRules.SideValues actual = ValuePipeline.compute(
                CATALOG, ZERG_STANDARD_1, HYDRALISK, Set.of(), UnitType.GROUND, TreePVector.empty());

        assertFalse(actual.majorUsed());
        assertEquals(expected, actual);
    }

    @Test
    void aGainAbilityAddsItsBonusOnTopOfTheBaseValues() {
        CombatValueRules.SideValues base =
                CombatValueRules.finalValues(CATALOG, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);

        CombatValueRules.SideValues withGain = ValuePipeline.compute(
                CATALOG, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND,
                TreePVector.<Ability>empty().plus(new Ability.Gain(2, 1)));

        assertEquals(base.finalAttack() + 2, withGain.finalAttack());
        assertEquals(base.finalHealth() + 1, withGain.finalHealth());
    }

    /**
     * {@code RuleId.KEY_BG_010}: an ability supplied for one call must never affect a later call —
     * there is no field or cache in {@link ValuePipeline}/{@link HookRegistry} an ability could
     * use to leak past the skirmish it was computed for.
     */
    @Test
    void anAbilitySuppliedForOneCallHasNoEffectOnANextCallThatOmitsIt() {
        ValuePipeline.compute(
                CATALOG, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND,
                TreePVector.<Ability>empty().plus(new Ability.Gain(99, 99)));

        CombatValueRules.SideValues expected =
                CombatValueRules.finalValues(CATALOG, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND);
        CombatValueRules.SideValues nextCall = ValuePipeline.compute(
                CATALOG, ZERG_STANDARD_1, ZERGLING, Set.of(), UnitType.GROUND, TreePVector.empty());

        assertEquals(expected, nextCall);
        assertTrue(nextCall.finalAttack() < 99, "the previous call's Gain must not have leaked forward");
    }
}
