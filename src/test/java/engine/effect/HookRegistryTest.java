package engine.effect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.CatalogFixtures;
import engine.catalog.Cost;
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
                "no COMPUTE_VALUES ability also fires at START_OF_BATTLE");
    }

    /** {@code BTL-BG-030} (M9.5): all three start-of-battle ability shapes fire at the same point. */
    @Test
    void startOfBattleAbilitiesFireAtStartOfBattle() {
        assertEquals(HookPoint.START_OF_BATTLE,
                HookRegistry.pointOf(new Ability.GrantsBattleWideDetectorForCost(new Cost(0, 1))));
        assertEquals(HookPoint.START_OF_BATTLE, HookRegistry.pointOf(new Ability.GrantsBattleWideDetectorForCardReturn()));
        assertEquals(HookPoint.START_OF_BATTLE,
                HookRegistry.pointOf(new Ability.DestroyForCombatCards(UnitIconSet.any(), 3)));
    }

    /** {@code RuleId.KEY_BG_120} (M9.5): Increased Carrier/Reaver Capacity, Nuke. */
    @Test
    void returnsToTechnologyDeckFiresAtOnCardDiscarded() {
        assertEquals(HookPoint.ON_CARD_DISCARDED, HookRegistry.pointOf(new Ability.ReturnsToTechnologyDeck()));
    }

    /** {@code KEY-BG-130} (M9.5, Cloaking Field/Parasite): both conditional keyword grants fire alongside the unconditional ones. */
    @Test
    void conditionalKeywordGrantsFireAtGrantKeywordToo() {
        assertEquals(HookPoint.GRANT_KEYWORD,
                HookRegistry.pointOf(new Ability.GrantsCloakingIfSupportingUnitPresent(
                        CatalogFixtures.PROTOSS_ARBITER, UnitIconSet.any())));
        assertEquals(HookPoint.GRANT_KEYWORD,
                HookRegistry.pointOf(new Ability.GrantsDetectorIfUnitPresent(UnitIconSet.any())));
    }

    /** {@code RuleId.MOD_BG_040} (M10.3, Air Support — Cloaking Detector): classified alongside the other keyword grants. */
    @Test
    void grantsDetectorIfOwnBaseInAreaFiresAtGrantKeyword() {
        assertEquals(HookPoint.GRANT_KEYWORD, HookRegistry.pointOf(new Ability.GrantsDetectorIfOwnBaseInArea()));
    }

    /** {@code KEY-BG-130} (M9.5, Recall): the one hook point this milestone proves is not battle-only. */
    @Test
    void recallsOneUnitFiresAtAfterMobilizeMove() {
        assertEquals(HookPoint.AFTER_MOBILIZE_MOVE,
                HookRegistry.pointOf(new Ability.RecallsOneUnit(CatalogFixtures.PROTOSS_ARBITER)));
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

    /** {@code RuleId.KEY_BG_290} (Terran Combat 17/18): classified alongside Scourge/Nuke. */
    @Test
    void movesWorkerToUnavailablePoolFiresAtEndOfDestroyUnits() {
        assertEquals(HookPoint.END_OF_DESTROY_UNITS, HookRegistry.pointOf(new Ability.MovesWorkerToUnavailablePool()));
    }

    /**
     * {@code RuleId.MOD_BG_050} (BW9.8, Air Support — Anti-aircraft Defenses/Disruptive Web): both
     * the module's own grant and Disruptive Web's suppression of it fire at the same point as
     * {@code Ability.Gain}, so the suppression check can run alongside the additive-bonus loop.
     */
    @Test
    void antiAircraftDefensesAndItsSuppressionFireAtComputeValues() {
        assertEquals(HookPoint.COMPUTE_VALUES, HookRegistry.pointOf(new Ability.GrantsAntiAircraftDefensesIfOwnBaseInArea()));
        assertEquals(HookPoint.COMPUTE_VALUES, HookRegistry.pointOf(new Ability.SuppressesOpposingAntiAircraftDefenses()));
    }

    /**
     * {@code HERO-BW-030} (BW10.3): both hero Combat-card-matching abilities are classified for
     * exhaustiveness but queried directly at their own consumption sites (BW10.4/BW10.6), not
     * dispatched through {@link HookRegistry#at} — matching must be known before a side's active
     * list even exists.
     */
    @Test
    void heroCombatCardMatchingAbilitiesAreClassifiedButQueriedDirectly() {
        assertEquals(HookPoint.MODIFIES_COMBAT_CARD_MATCHING,
                HookRegistry.pointOf(new Ability.ExtendsCombatCardMatching(UnitIconSet.any())));
        assertEquals(HookPoint.MODIFIES_COMBAT_CARD_MATCHING,
                HookRegistry.pointOf(new Ability.UsesMajorCombatCardValues()));
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor): classified for exhaustiveness, but read directly by
     * {@code engine.query.HeroRetaliationQuery} — the trigger fires wherever a unit dies, in and out
     * of battle alike, so there is no active-ability list to dispatch through via {@link
     * HookRegistry#at}.
     */
    @Test
    void heroOnDestructionRetaliationIsClassifiedButQueriedDirectly() {
        assertEquals(HookPoint.HERO_ON_DESTRUCTION,
                HookRegistry.pointOf(new Ability.OnDestructionDestroyEnemyOnPlanet()));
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
