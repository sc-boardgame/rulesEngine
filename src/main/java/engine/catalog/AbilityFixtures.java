package engine.catalog;

import engine.state.CombatCardSlot;
import java.util.List;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The shared {@link Ability}/{@link GainCondition} authoring DSL (M9.2 onward) used to hand-transcribe
 * printed card text into typed abilities across every fixture that carries them —
 * {@link CombatCardFixtures}, {@link TechCardFixtures}, and {@link CatalogFixtures}'s own module data.
 * Pulled out of the single M1-stub catalog class these fixtures used to all live in together, so the
 * DSL has one home instead of being redeclared per card family.
 */
final class AbilityFixtures {

    static final PVector<Ability> NO_ABILITIES = TreePVector.empty();

    private AbilityFixtures() {
    }

    /** M9.2: a card's {@code abilities} list, hand-transcribed per card against {@code cardText}. */
    static PVector<Ability> abilities(Ability... a) {
        return TreePVector.from(List.of(a));
    }

    static UnitIconSet icons(UnitDefId... units) {
        return UnitIconSet.of(units);
    }

    /** {@code RuleId.KEY_BG_110} **Gain**, gated by every one of {@code conditions} ({@code RuleId.KEY_BG_070} **vs.** among them). */
    static Ability.Gain gain(int attackBonus, int healthBonus, GainCondition... conditions) {
        return new Ability.Gain(attackBonus, healthBonus, TreePVector.from(List.of(conditions)));
    }

    /** {@code RuleId.KEY_BG_050} **Cancel** (M9.3): Hallucination/EMP Shockwave. */
    static Ability.Cancel cancel(CombatCardSlot target) {
        return new Ability.Cancel(target);
    }

    /** {@code BTL-BG-210}'s own timing card (M9.3): the three Scourge standard cards. */
    static Ability.Scourge scourge() {
        return new Ability.Scourge();
    }

    /** {@code BTL-BG-210}'s own timing card (M9.3): Spawn Broodling. */
    static Ability.SpawnBroodling spawnBroodling(UnitDefId... eligibleTargets) {
        return new Ability.SpawnBroodling(icons(eligibleTargets));
    }

    /** {@code RuleId.KEY_BG_020} **Cloaking** (M9.4): Burrow, Cloaking Field. */
    static Ability.GrantsCloaking grantsCloaking(UnitDefId... targets) {
        return new Ability.GrantsCloaking(icons(targets));
    }

    /** {@code RuleId.KEY_BG_040} **Detector** (M9.4): Ensnare, Psionic Storm, Plague. */
    static Ability.GrantsDetector grantsDetector() {
        return new Ability.GrantsDetector();
    }

    /** {@code RuleId.GVF_BG_020} capability stripping (M9.4): Lockdown. */
    static Ability.StripsOpposingCapability stripsOpposingCapability(boolean ground, boolean air, UnitDefId... targets) {
        return new Ability.StripsOpposingCapability(icons(targets), ground, air);
    }

    /** {@code RuleId.GVF_BG_020} capability stripping (M9.4): Dark Swarm. */
    static Ability.StripsGroundCapabilityExcept stripsGroundCapabilityExcept(UnitDefId... exempt) {
        return new Ability.StripsGroundCapabilityExcept(icons(exempt));
    }

    /** {@code RuleId.GVF_BG_060} support nullification (M9.4): Ensnare. */
    static Ability.NullifiesOpposingSupport nullifiesOpposingSupport() {
        return new Ability.NullifiesOpposingSupport();
    }

    /** {@code RuleId.BTL_BG_160} absolute override (M9.4): Stasis Field. */
    static Ability.SetsBothAttackToZero setsBothAttackToZero() {
        return new Ability.SetsBothAttackToZero();
    }

    /** {@code RuleId.KEY_BG_110}: "if your front-line unit is a/an X". */
    static GainCondition ownFrontLineIs(UnitDefId unit) {
        return new GainCondition.OwnFrontLineIs(unit);
    }

    /** {@code RuleId.KEY_BG_070} **vs.**: "vs. a ground/flying unit". */
    static GainCondition vsOpposingType(UnitType type) {
        return new GainCondition.OpposingFrontLineType(type);
    }

    /** "if you have at least one supporting unit in this skirmish" (Zerg Combat 17/18). */
    static GainCondition ownSupportPresent() {
        return new GainCondition.OwnSupportingUnitPresent();
    }

    /** "if you have a base in the area of the battle" (Bunker, Shield Battery, Sunken Colony, Air Support). */
    static GainCondition ownBaseInArea() {
        return new GainCondition.OwnBaseInBattleArea();
    }

    /** {@code KEY-BG-130} (M9.5): "if you have a [unit] supporting" (Defense Matrix). */
    static GainCondition ownSupportUnitIs(UnitDefId unit) {
        return new GainCondition.OwnSupportingUnitIs(unit);
    }

    /** {@code KEY-BG-130} (M9.5): "when you are the attacker" (Metabolic Boost). */
    static GainCondition isAttacker() {
        return new GainCondition.IsAttacker();
    }

    /** {@code RuleId.KEY_BG_070} **vs.**: "vs. a/an [specific unit]" (EMP Shockwave). */
    static GainCondition opposingFrontLineIs(UnitDefId unit) {
        return new GainCondition.OpposingFrontLineIs(unit);
    }

    /** {@code RuleId.KEY_BG_070} **vs.**: "vs. any [race] unit" (EMP Shockwave). */
    static GainCondition opposingFrontLineRace(Race race) {
        return new GainCondition.OpposingFrontLineRace(race);
    }

    /** {@code RuleId.KEY_BG_070} **vs.**: the "any OTHER [race] unit" exclusion (EMP Shockwave). */
    static GainCondition opposingFrontLineIsNot(UnitDefId unit) {
        return new GainCondition.OpposingFrontLineIsNot(unit);
    }

    /** {@code RuleId.KEY_BG_120} (M9.5): Increased Carrier/Reaver Capacity, Nuke. */
    static Ability.ReturnsToTechnologyDeck returnsToTechnologyDeck() {
        return new Ability.ReturnsToTechnologyDeck();
    }

    /** {@code KEY-BG-140}…{@code 220} **Splash damage** (M9.7): unconditional, no further icon restriction beyond {@code restriction}. */
    static Ability.Splash splash(SplashRestriction restriction) {
        return new Ability.Splash(restriction);
    }

    /** Splash damage (M9.7), restricted to {@code eligibleTargets} — "this splash damage can only destroy a ..." cards. */
    static Ability.Splash splash(SplashRestriction restriction, UnitDefId... eligibleTargets) {
        return new Ability.Splash(restriction, icons(eligibleTargets));
    }

    /** Splash damage (M9.7), gated by {@code conditions} — "if your front-line unit is an Archon, gain..." cards. */
    static Ability.Splash splash(SplashRestriction restriction, GainCondition... conditions) {
        return new Ability.Splash(restriction, UnitIconSet.any(), false, TreePVector.from(List.of(conditions)), false);
    }

    /** {@code KEY-BG-150}'s own override (M9.7, Plague): triggers regardless of whether a unit was destroyed this skirmish. */
    static Ability.Splash splashAlwaysTriggers(SplashRestriction restriction) {
        return new Ability.Splash(restriction, UnitIconSet.any(), true, TreePVector.empty(), false);
    }

    /**
     * Splash damage (M9.8, Spider Mines): "if none of your opponent's units in this skirmish have
     * the Detector ability, gain Ground Splash Damage" — {@code Ability.Splash.
     * requiresOpposingLacksDetector}'s own dedicated gate, distinct from {@code conditions}.
     */
    static Ability.Splash splashIfOpposingLacksDetector(SplashRestriction restriction) {
        return new Ability.Splash(restriction, UnitIconSet.any(), false, TreePVector.empty(), true);
    }

    /** {@code BTL-BG-210}'s own timing card (M9.7, Nuke): schedules two extra Step-8 casualties if the front line survived. */
    static Ability.NukeExtraCasualties nukeExtraCasualties() {
        return new Ability.NukeExtraCasualties();
    }

    /** {@code BTL-BG-030} (M9.5, Observers): pay {@code cost} for whole-battle Detector. */
    static Ability.GrantsBattleWideDetectorForCost grantsBattleWideDetectorForCost(int mineralCost, int gasCost) {
        return new Ability.GrantsBattleWideDetectorForCost(new Cost(mineralCost, gasCost));
    }

    /** {@code BTL-BG-030} (M9.5, Scanner Sweep): return this card for whole-battle Detector. */
    static Ability.GrantsBattleWideDetectorForCardReturn grantsBattleWideDetectorForCardReturn() {
        return new Ability.GrantsBattleWideDetectorForCardReturn();
    }

    /** {@code BTL-BG-030} (M9.5, Consume): if {@code requiredUnit} is present, destroy to draw {@code cardsDrawn}. */
    static Ability.DestroyForCombatCards destroyForCombatCards(int cardsDrawn, UnitDefId requiredUnit) {
        return new Ability.DestroyForCombatCards(icons(requiredUnit), cardsDrawn);
    }

    /** {@code KEY-BG-130} (M9.5, Cloaking Field — Protoss): conditioned on a supporting {@code requiredSupportingUnit}. */
    static Ability.GrantsCloakingIfSupportingUnitPresent grantsCloakingIfSupporting(
            UnitDefId requiredSupportingUnit, UnitDefId... targets) {
        return new Ability.GrantsCloakingIfSupportingUnitPresent(requiredSupportingUnit, icons(targets));
    }

    /** {@code KEY-BG-130} (M9.5, Parasite): conditioned on {@code requiredUnit} present (front-line or supporting). */
    static Ability.GrantsDetectorIfUnitPresent grantsDetectorIfUnitPresent(UnitDefId requiredUnit) {
        return new Ability.GrantsDetectorIfUnitPresent(icons(requiredUnit));
    }

    /** (Parasite): forces the opponent to play faceup in skirmishes where {@code requiredUnit} is present. */
    static Ability.ForcesOpponentCardsFaceUpIfUnitPresent forcesOpponentCardsFaceUpIfUnitPresent(UnitDefId requiredUnit) {
        return new Ability.ForcesOpponentCardsFaceUpIfUnitPresent(icons(requiredUnit));
    }

    /** {@code KEY-BG-130} (M9.5, Recall): {@code engine.effect.HookPoint#AFTER_MOBILIZE_MOVE}. */
    static Ability.RecallsOneUnit recallsOneUnit(UnitDefId destinationRequiresUnit) {
        return new Ability.RecallsOneUnit(destinationRequiresUnit);
    }

    /** {@code RuleId.KEY_BG_290} (Terran Combat 17/18): move a worker to the Unavailable Pool, if able. */
    static Ability.MovesWorkerToUnavailablePool movesWorkerToUnavailablePool() {
        return new Ability.MovesWorkerToUnavailablePool();
    }
}
