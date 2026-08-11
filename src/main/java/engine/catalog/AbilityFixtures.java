package engine.catalog;

import engine.state.BattleSide;
import engine.state.CombatCardSlot;
import engine.state.LeadershipCardId;
import java.util.List;
import java.util.Optional;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The shared {@link Ability}/{@link GainCondition} authoring DSL used to hand-transcribe printed
 * card text into typed abilities across every fixture that carries them — {@link
 * CombatCardFixtures}, {@link TechCardFixtures}, and {@link CatalogFixtures}'s own module data.
 */
final class AbilityFixtures {

    static final PVector<Ability> NO_ABILITIES = TreePVector.empty();

    private AbilityFixtures() {
    }

    /** A card's {@code abilities} list, hand-transcribed per card against {@code cardText}. */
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

    /** {@code RuleId.KEY_BG_050} **Cancel**: Hallucination/EMP Shockwave. */
    static Ability.Cancel cancel(CombatCardSlot target) {
        return new Ability.Cancel(target);
    }

    /** {@code BTL-BG-210}'s own timing card: the three Scourge standard cards. */
    static Ability.Scourge scourge() {
        return new Ability.Scourge();
    }

    /** {@code BTL-BG-210}'s own timing card: Spawn Broodling. */
    static Ability.SpawnBroodling spawnBroodling(UnitDefId... eligibleTargets) {
        return new Ability.SpawnBroodling(icons(eligibleTargets));
    }

    /** {@code RuleId.KEY_BG_020} **Cloaking**: Burrow, Cloaking Field. */
    static Ability.GrantsCloaking grantsCloaking(UnitDefId... targets) {
        return new Ability.GrantsCloaking(icons(targets));
    }

    /** {@code RuleId.KEY_BG_020} **Cloaking**, granted to a named hero (BW10.3): Psionic Storm and Cloaking. */
    static Ability.GrantsCloaking grantsCloaking(UnitIconSet targets) {
        return new Ability.GrantsCloaking(targets);
    }

    /** {@code RuleId.KEY_BG_040} **Detector**: Ensnare, Psionic Storm, Plague. */
    static Ability.GrantsDetector grantsDetector() {
        return new Ability.GrantsDetector();
    }

    /** {@code RuleId.GVF_BG_020} capability stripping: Lockdown. */
    static Ability.StripsOpposingCapability stripsOpposingCapability(boolean ground, boolean air, UnitDefId... targets) {
        return new Ability.StripsOpposingCapability(icons(targets), ground, air);
    }

    /** {@code RuleId.GVF_BG_020} capability stripping over a whole unit type (BW9.8, F5): Disruptive Web. */
    static Ability.StripsOpposingCapability stripsOpposingCapability(boolean ground, boolean air, UnitType targets) {
        return new Ability.StripsOpposingCapability(UnitIconSet.ofType(targets), ground, air);
    }

    /** {@code RuleId.GVF_BG_020} capability stripping: Dark Swarm. */
    static Ability.StripsGroundCapabilityExcept stripsGroundCapabilityExcept(UnitDefId... exempt) {
        return new Ability.StripsGroundCapabilityExcept(icons(exempt));
    }

    /** {@code RuleId.GVF_BG_060} support nullification: Ensnare. */
    static Ability.NullifiesOpposingSupport nullifiesOpposingSupport() {
        return new Ability.NullifiesOpposingSupport();
    }

    /** {@code RuleId.BTL_BG_160} absolute override: Stasis Field. */
    static Ability.SetsBothAttackToZero setsBothAttackToZero() {
        return new Ability.SetsBothAttackToZero();
    }

    /** {@code RuleId.BTL_BG_160} absolute override, opponent-only (BW9.7): Optic Flare. */
    static Ability.SetsOpposingAttackToZeroIfUnsupported setsOpposingAttackToZeroIfUnsupported() {
        return new Ability.SetsOpposingAttackToZeroIfUnsupported();
    }

    /** {@code RuleId.KEY_BG_110}: "if your front-line unit is a/an X [, Y, or Z]". */
    static GainCondition ownFrontLineIs(UnitDefId... units) {
        return new GainCondition.OwnFrontLineIs(icons(units));
    }

    /** {@code RuleId.KEY_BG_070} **vs.**: "vs. a ground/flying unit". */
    static GainCondition vsOpposingType(UnitType type) {
        return new GainCondition.OpposingFrontLineType(type);
    }

    /** {@code HERO-BW-030} (BW10.4, D4): "when this hero is a front-line unit" — every hero's own front-line Gain. */
    static GainCondition ownFrontLineIsHero(LeadershipCardId card) {
        return new GainCondition.OwnFrontLineIs(UnitIconSet.hero(card));
    }

    /** "if you have at least one supporting unit in this skirmish" (Zerg Combat 17/18). */
    static GainCondition ownSupportPresent() {
        return new GainCondition.OwnSupportingUnitPresent();
    }

    /** "if you have a base in the area of the battle" (Bunker, Shield Battery, Sunken Colony, Air Support). */
    static GainCondition ownBaseInArea() {
        return new GainCondition.OwnBaseInBattleArea();
    }

    /** {@code KEY-BG-130}: "if you have a [unit] supporting" (Defense Matrix). */
    static GainCondition ownSupportUnitIs(UnitDefId unit) {
        return new GainCondition.OwnSupportingUnitIs(unit);
    }

    /** {@code KEY-BG-130}: "when you are the attacker" (Metabolic Boost). */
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

    /** {@code BTL-BG-200} (BW9.6): "has sufficient strength [to destroy an opposing unit]" (Metabolic Boost). */
    static GainCondition hasSufficientStrength() {
        return new GainCondition.HasSufficientStrength();
    }

    /** {@code RuleId.KEY_BG_120}: Increased Carrier/Reaver Capacity, Nuke. */
    static Ability.ReturnsToTechnologyDeck returnsToTechnologyDeck() {
        return new Ability.ReturnsToTechnologyDeck();
    }

    /** {@code KEY-BG-140}…{@code 220} **Splash damage**: unconditional, no further icon restriction beyond {@code restriction}. */
    static Ability.Splash splash(SplashRestriction restriction) {
        return new Ability.Splash(restriction);
    }

    /** Splash damage, restricted to {@code eligibleTargets} — "this splash damage can only destroy a ..." cards. */
    static Ability.Splash splash(SplashRestriction restriction, UnitDefId... eligibleTargets) {
        return new Ability.Splash(restriction, icons(eligibleTargets));
    }

    /** Splash damage, gated by {@code conditions} — "if your front-line unit is an Archon, gain..." cards. */
    static Ability.Splash splash(SplashRestriction restriction, GainCondition... conditions) {
        return new Ability.Splash(restriction, UnitIconSet.any(), false, TreePVector.from(List.of(conditions)), false);
    }

    /**
     * Splash damage restricted to {@code eligibleTargets} <em>and</em> gated by {@code conditions}
     * together — Brood War Zerg Combat 14 / Terran Combat 4/5's "if your front-line unit is a
     * Mutalisk/Firebat, gain Ground Splash Damage. This splash damage can only destroy a Marine,
     * Zealot, or Zergling unit." Distinct from the two single-purpose {@code splash} overloads
     * above rather than a shared varargs overload with either, since {@code splash(restriction,
     * condition)} would otherwise be ambiguous between "restricted, no conditions" and
     * "unrestricted, one condition" in variable-arity resolution.
     */
    static Ability.Splash splashRestrictedIf(SplashRestriction restriction, UnitIconSet eligibleTargets, GainCondition... conditions) {
        return new Ability.Splash(restriction, eligibleTargets, false, TreePVector.from(List.of(conditions)), false);
    }

    /** {@code KEY-BG-150}'s own override (Plague): triggers regardless of whether a unit was destroyed this skirmish. */
    static Ability.Splash splashAlwaysTriggers(SplashRestriction restriction) {
        return new Ability.Splash(restriction, UnitIconSet.any(), true, TreePVector.empty(), false);
    }

    /**
     * Splash damage (Spider Mines): "if none of your opponent's units in this skirmish have the
     * Detector ability, gain Ground Splash Damage" — {@code Ability.Splash.
     * requiresOpposingLacksDetector}'s own dedicated gate, distinct from {@code conditions}.
     */
    static Ability.Splash splashIfOpposingLacksDetector(SplashRestriction restriction) {
        return new Ability.Splash(restriction, UnitIconSet.any(), false, TreePVector.empty(), true);
    }

    /** {@code BTL-BG-210}'s own timing card (Nuke): schedules two extra Step-8 casualties if the front line survived. */
    static Ability.NukeExtraCasualties nukeExtraCasualties() {
        return new Ability.NukeExtraCasualties();
    }

    /** {@code BTL-BG-030} (Observers): pay {@code cost} for whole-battle Detector. */
    static Ability.GrantsBattleWideDetectorForCost grantsBattleWideDetectorForCost(int mineralCost, int gasCost) {
        return new Ability.GrantsBattleWideDetectorForCost(new Cost(mineralCost, gasCost));
    }

    /** {@code BTL-BG-030} (Scanner Sweep): return this card for whole-battle Detector. */
    static Ability.GrantsBattleWideDetectorForCardReturn grantsBattleWideDetectorForCardReturn() {
        return new Ability.GrantsBattleWideDetectorForCardReturn();
    }

    /** {@code BTL-BG-030} (Consume): if {@code requiredUnit} is present, destroy to draw {@code cardsDrawn}. */
    static Ability.DestroyForCombatCards destroyForCombatCards(int cardsDrawn, UnitDefId requiredUnit) {
        return new Ability.DestroyForCombatCards(icons(requiredUnit), cardsDrawn);
    }

    /** {@code BTL-BG-030} (BW9.12, Restoration): if {@code requiredUnit} is present, draw {@code cardsDrawn} — no cost, no destruction. */
    static Ability.DrawsCombatCardsIfUnitPresent drawsCombatCardsIfUnitPresent(int cardsDrawn, UnitDefId requiredUnit) {
        return new Ability.DrawsCombatCardsIfUnitPresent(icons(requiredUnit), cardsDrawn);
    }

    /** {@code KEY-BG-130} (Cloaking Field — Protoss): conditioned on a supporting {@code requiredSupportingUnit}. */
    static Ability.GrantsCloakingIfSupportingUnitPresent grantsCloakingIfSupporting(
            UnitDefId requiredSupportingUnit, UnitDefId... targets) {
        return new Ability.GrantsCloakingIfSupportingUnitPresent(requiredSupportingUnit, icons(targets));
    }

    /** {@code KEY-BG-130} (Parasite): conditioned on {@code requiredUnit} present (front-line or supporting). */
    static Ability.GrantsDetectorIfUnitPresent grantsDetectorIfUnitPresent(UnitDefId requiredUnit) {
        return new Ability.GrantsDetectorIfUnitPresent(icons(requiredUnit));
    }

    /** (Parasite): forces the opponent to play faceup in skirmishes where {@code requiredUnit} is present. */
    static Ability.ForcesOpponentCardsFaceUpIfUnitPresent forcesOpponentCardsFaceUpIfUnitPresent(UnitDefId requiredUnit) {
        return new Ability.ForcesOpponentCardsFaceUpIfUnitPresent(icons(requiredUnit));
    }

    /** {@code KEY-BG-130} (Recall): {@code engine.effect.HookPoint#AFTER_MOBILIZE_MOVE}. */
    static Ability.RecallsOneUnit recallsOneUnit(UnitDefId destinationRequiresUnit) {
        return new Ability.RecallsOneUnit(destinationRequiresUnit);
    }

    /** {@code RuleId.KEY_BG_290} (Terran Combat 17/18): move a worker to the Unavailable Pool, if able. */
    static Ability.MovesWorkerToUnavailablePool movesWorkerToUnavailablePool() {
        return new Ability.MovesWorkerToUnavailablePool();
    }

    /** {@code RuleId.KEY_BW_240} Collateral Damage: Siege Mode, Increased Reaver Capacity. */
    static Ability.GrantsCollateralDamage grantsCollateralDamage() {
        return new Ability.GrantsCollateralDamage();
    }

    /** {@code RuleId.KEY_BW_240} Collateral Damage, gated by {@code conditions}: Improved Flyer attack (BW9.4). */
    static Ability.GrantsCollateralDamage grantsCollateralDamage(GainCondition... conditions) {
        return new Ability.GrantsCollateralDamage(TreePVector.from(List.of(conditions)));
    }

    /** {@code RuleId.KEY_BW_260} Mind Control. */
    static Ability.MindControlsOpponentFrontLine mindControlsOpponentFrontLine() {
        return new Ability.MindControlsOpponentFrontLine();
    }

    /** {@code RuleId.KEY_BW_270} Recharge: Gamete Meiosis, Improved Reactors, Khaydarin Core. */
    static Ability.GrantsRecharge grantsRecharge(CombatCardSlot cardType) {
        return new Ability.GrantsRecharge(cardType);
    }

    /** F12: Gamete Meiosis, Improved Reactors, Khaydarin Core — raises the printed Combat-card hand limit. */
    static Ability.IncreasesCombatCardHandLimit increasesCombatCardHandLimit(int amount) {
        return new Ability.IncreasesCombatCardHandLimit(amount);
    }

    /** {@code MOB-BG-090} (BW9.13, Zerg Pneumatic Carapace): raises the attacker unit-limit allowance to {@code amount} instead of the printed +2. */
    static Ability.IncreasesAttackerUnitLimitBonus increasesAttackerUnitLimitBonus(int amount) {
        return new Ability.IncreasesAttackerUnitLimitBonus(amount);
    }

    /** {@code RuleId.MOD_BG_050}/{@code GVF_BG_020} (BW9.8, Disruptive Web): suppresses the opposing side's Air Support Anti-aircraft Defenses for this skirmish. */
    static Ability.SuppressesOpposingAntiAircraftDefenses suppressesOpposingAntiAircraftDefenses() {
        return new Ability.SuppressesOpposingAntiAircraftDefenses();
    }

    /** {@code KEY-BG-120} (BW9.14, Protoss Maelstrom): blocks an opponent's Mobilize movement into an area containing the owner's own {@code requiredUnit} (Dark Archon). */
    static Ability.BlocksOpposingMobilizeIntoOwnUnitAreas blocksOpposingMobilizeIntoOwnUnitAreas(UnitDefId requiredUnit) {
        return new Ability.BlocksOpposingMobilizeIntoOwnUnitAreas(requiredUnit);
    }

    /** {@code RuleId.INST_BW_050} (BW9.15, Zerg Infest Command Center): offers an end-of-battle base→installation swap, gated on {@code requiredUnit} (Queen) and an opposing {@code targetBaseRace} (Terran) base. */
    static Ability.OffersEndOfBattleInstallationSwap offersEndOfBattleInstallationSwap(
            UnitDefId requiredUnit, Race targetBaseRace, InstallationDefId installation) {
        return new Ability.OffersEndOfBattleInstallationSwap(requiredUnit, targetBaseRace, installation);
    }

    /** F13/D2 (BW9.10): "his participating flying/ground units" — Charon Boosters, BW10's Zeratul. */
    static UnitPredicate matchingType(UnitType type) {
        return new UnitPredicate.OfType(type);
    }

    /** F13/D2 (BW9.10): "his assist units in the skirmish" — Feedback. */
    static UnitPredicate matchingAssistUnit() {
        return new UnitPredicate.AssistUnit();
    }

    /** F13/D2 (BW9.10): "his [type] units ... with cost ... less than the number of your [countedUnit]" — Leg Enhancements. */
    static UnitPredicate matchingCostBelowUnitCount(UnitType type, UnitDefId countedUnit) {
        return new UnitPredicate.CostBelowUnitCount(type, countedUnit);
    }

    /** F13 (BW9.9/BW9.10): no usability gate beyond {@code timing}/{@code scope} — Feedback. */
    static Ability.ForcesOpponentToDestroyMatchingUnit forcesOpponentToDestroyMatchingUnit(
            UnitPredicate predicate, AbilityTiming timing, CandidateScope scope) {
        return new Ability.ForcesOpponentToDestroyMatchingUnit(predicate, timing, scope);
    }

    /** F13 (BW9.11): gated on the ability owner's own battle side only — Leg Enhancements. */
    static Ability.ForcesOpponentToDestroyMatchingUnit forcesOpponentToDestroyMatchingUnit(
            UnitPredicate predicate, AbilityTiming timing, CandidateScope scope, BattleSide requiredSide) {
        return new Ability.ForcesOpponentToDestroyMatchingUnit(
                predicate, timing, scope, Optional.of(requiredSide), UnitIconSet.any());
    }

    /** F13 (BW9.11): gated on the ability owner's own battle side and a required own unit present — Charon Boosters. */
    static Ability.ForcesOpponentToDestroyMatchingUnit forcesOpponentToDestroyMatchingUnit(
            UnitPredicate predicate, AbilityTiming timing, CandidateScope scope,
            BattleSide requiredSide, UnitDefId requiredOwnUnitPresent) {
        return new Ability.ForcesOpponentToDestroyMatchingUnit(
                predicate, timing, scope, Optional.of(requiredSide), icons(requiredOwnUnitPresent));
    }

    /** F13/D4 (BW10.4): gated on a required own hero unit present, no battle-side restriction — Zeratul. */
    static Ability.ForcesOpponentToDestroyMatchingUnit forcesOpponentToDestroyMatchingUnit(
            UnitPredicate predicate, AbilityTiming timing, CandidateScope scope, LeadershipCardId requiredOwnHero) {
        return new Ability.ForcesOpponentToDestroyMatchingUnit(
                predicate, timing, scope, Optional.empty(), UnitIconSet.hero(requiredOwnHero));
    }

    /** (BW10.4, Jim Raynor): a hero's own Step-2 whole-battle Gain, used via {@code Command.UseHeroStartOfBattleAbility}. */
    static Ability.GrantsBattleWideBonus grantsBattleWideBonus(int attackBonus, int healthBonus) {
        return new Ability.GrantsBattleWideBonus(attackBonus, healthBonus);
    }

    /** {@code HERO-BW-030} (BW10.3/BW10.4, Fenix): additionally able to use Combat cards printed for {@code extra}. */
    static Ability.ExtendsCombatCardMatching extendsCombatCardMatching(UnitDefId... extra) {
        return new Ability.ExtendsCombatCardMatching(icons(extra));
    }

    /** {@code HERO-BW-030} (BW10.5, Gantrithor): "When this hero is destroyed, you may destroy 1 enemy unit, base, or installation on the same planet." */
    static Ability.OnDestructionDestroyEnemyOnPlanet onDestructionDestroyEnemyOnPlanet() {
        return new Ability.OnDestructionDestroyEnemyOnPlanet();
    }

    /**
     * {@code RuleId.KEY_BW_280} Sacrifice — named here only so {@code
     * LeadershipCardEffect.GrantsHero#suppressedTraits} can name it (BW10.6, Sarah Kerrigan "does
     * not have the Sacrifice ability"); every printed carrier of the trait itself still constructs
     * {@code new Ability.Sacrifice()} inline (see {@code CatalogFixtures}).
     */
    static Ability.Sacrifice sacrifice() {
        return new Ability.Sacrifice();
    }

    /** {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): always uses a standard Combat card's major values. */
    static Ability.UsesMajorCombatCardValues usesMajorCombatCardValues() {
        return new Ability.UsesMajorCombatCardValues();
    }
}
