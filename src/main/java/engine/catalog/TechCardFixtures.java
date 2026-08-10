package engine.catalog;

import static engine.catalog.AbilityFixtures.NO_ABILITIES;
import static engine.catalog.AbilityFixtures.abilities;
import static engine.catalog.AbilityFixtures.blocksOpposingMobilizeIntoOwnUnitAreas;
import static engine.catalog.AbilityFixtures.cancel;
import static engine.catalog.AbilityFixtures.destroyForCombatCards;
import static engine.catalog.AbilityFixtures.drawsCombatCardsIfUnitPresent;
import static engine.catalog.AbilityFixtures.forcesOpponentCardsFaceUpIfUnitPresent;
import static engine.catalog.AbilityFixtures.forcesOpponentToDestroyMatchingUnit;
import static engine.catalog.AbilityFixtures.gain;
import static engine.catalog.AbilityFixtures.grantsBattleWideDetectorForCardReturn;
import static engine.catalog.AbilityFixtures.grantsBattleWideDetectorForCost;
import static engine.catalog.AbilityFixtures.grantsCloaking;
import static engine.catalog.AbilityFixtures.grantsCloakingIfSupporting;
import static engine.catalog.AbilityFixtures.grantsCollateralDamage;
import static engine.catalog.AbilityFixtures.grantsDetector;
import static engine.catalog.AbilityFixtures.grantsDetectorIfUnitPresent;
import static engine.catalog.AbilityFixtures.grantsRecharge;
import static engine.catalog.AbilityFixtures.hasSufficientStrength;
import static engine.catalog.AbilityFixtures.icons;
import static engine.catalog.AbilityFixtures.increasesAttackerUnitLimitBonus;
import static engine.catalog.AbilityFixtures.increasesCombatCardHandLimit;
import static engine.catalog.AbilityFixtures.isAttacker;
import static engine.catalog.AbilityFixtures.matchingAssistUnit;
import static engine.catalog.AbilityFixtures.matchingCostBelowUnitCount;
import static engine.catalog.AbilityFixtures.matchingType;
import static engine.catalog.AbilityFixtures.mindControlsOpponentFrontLine;
import static engine.catalog.AbilityFixtures.nukeExtraCasualties;
import static engine.catalog.AbilityFixtures.nullifiesOpposingSupport;
import static engine.catalog.AbilityFixtures.offersEndOfBattleInstallationSwap;
import static engine.catalog.AbilityFixtures.opposingFrontLineIs;
import static engine.catalog.AbilityFixtures.opposingFrontLineIsNot;
import static engine.catalog.AbilityFixtures.opposingFrontLineRace;
import static engine.catalog.AbilityFixtures.ownBaseInArea;
import static engine.catalog.AbilityFixtures.ownFrontLineIs;
import static engine.catalog.AbilityFixtures.ownSupportUnitIs;
import static engine.catalog.AbilityFixtures.recallsOneUnit;
import static engine.catalog.AbilityFixtures.returnsToTechnologyDeck;
import static engine.catalog.AbilityFixtures.setsBothAttackToZero;
import static engine.catalog.AbilityFixtures.setsOpposingAttackToZeroIfUnsupported;
import static engine.catalog.AbilityFixtures.spawnBroodling;
import static engine.catalog.AbilityFixtures.splash;
import static engine.catalog.AbilityFixtures.splashAlwaysTriggers;
import static engine.catalog.AbilityFixtures.splashIfOpposingLacksDetector;
import static engine.catalog.AbilityFixtures.stripsGroundCapabilityExcept;
import static engine.catalog.AbilityFixtures.stripsOpposingCapability;
import static engine.catalog.AbilityFixtures.suppressesOpposingAntiAircraftDefenses;
import static engine.catalog.AbilityFixtures.vsOpposingType;
import static engine.catalog.CatalogFixtures.INFESTED_COMMAND_CENTER;
import static engine.catalog.CatalogFixtures.PROTOSS_ARBITER;
import static engine.catalog.CatalogFixtures.PROTOSS_ARCHON;
import static engine.catalog.CatalogFixtures.PROTOSS_CARRIER;
import static engine.catalog.CatalogFixtures.PROTOSS_CORSAIR;
import static engine.catalog.CatalogFixtures.PROTOSS_DARK_ARCHON;
import static engine.catalog.CatalogFixtures.PROTOSS_DARK_TEMPLAR;
import static engine.catalog.CatalogFixtures.PROTOSS_DRAGOON;
import static engine.catalog.CatalogFixtures.PROTOSS_HIGH_TEMPLAR;
import static engine.catalog.CatalogFixtures.PROTOSS_REAVER;
import static engine.catalog.CatalogFixtures.PROTOSS_SCOUT;
import static engine.catalog.CatalogFixtures.PROTOSS_ZEALOT;
import static engine.catalog.CatalogFixtures.TERRAN_BATTLECRUISER;
import static engine.catalog.CatalogFixtures.TERRAN_FIREBAT;
import static engine.catalog.CatalogFixtures.TERRAN_GHOST;
import static engine.catalog.CatalogFixtures.TERRAN_GOLIATH;
import static engine.catalog.CatalogFixtures.TERRAN_MARINE;
import static engine.catalog.CatalogFixtures.TERRAN_MEDIC;
import static engine.catalog.CatalogFixtures.TERRAN_SCIENCE_VESSEL;
import static engine.catalog.CatalogFixtures.TERRAN_SIEGE_TANK;
import static engine.catalog.CatalogFixtures.TERRAN_VALKYRIE;
import static engine.catalog.CatalogFixtures.TERRAN_VULTURE;
import static engine.catalog.CatalogFixtures.TERRAN_WRAITH;
import static engine.catalog.CatalogFixtures.ZERG_DEFILER;
import static engine.catalog.CatalogFixtures.ZERG_DEVOURER;
import static engine.catalog.CatalogFixtures.ZERG_GUARDIAN;
import static engine.catalog.CatalogFixtures.ZERG_HYDRALISK;
import static engine.catalog.CatalogFixtures.ZERG_LURKER;
import static engine.catalog.CatalogFixtures.ZERG_MUTALISK;
import static engine.catalog.CatalogFixtures.ZERG_QUEEN;
import static engine.catalog.CatalogFixtures.ZERG_SCOURGE;
import static engine.catalog.CatalogFixtures.ZERG_ULTRALISK;
import static engine.catalog.CatalogFixtures.ZERG_ZERGLING;

import engine.state.BattleSide;
import engine.state.CombatCardSlot;
import engine.state.LeadershipCardId;
import java.util.List;
import java.util.Set;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Every base-game race's real Technology deck ({@code docs/data/*_tech_cards.ods}): printed cost,
 * {@code RCH-BG-060} outcome shape, printed text, and abilities, transcribed from the
 * user's own source material — pulled out of {@link CatalogFixtures} (which used to hold every
 * card family's data in one file) so a Technology card's full content lives with the rest of the
 * Technology deck instead of interleaved with Combat cards, Event cards, and the galaxy.
 */
final class TechCardFixtures {

    private TechCardFixtures() {
    }

    /**
     * One printed Technology card: {@code name} is the printed {@code techName}/{@code
     * printedName} (shared across every copy); {@code outcome} is derived from the source data's
     * {@code type} column ({@code play_area} → {@link TechnologyOutcome.PermanentPlayAreaEffect};
     * {@code standard}/{@code reinforcement} → {@link TechnologyOutcome.JoinsCombatDeckAsStandard}/
     * {@link TechnologyOutcome.JoinsCombatDeckAsReinforcement}, per {@code RCH-BG-060} — a
     * Technology card in a Combat deck is a Combat card, so it carries its printed combat values
     * too). A named technology with multiple printed copies appears as multiple {@code
     * TechCardSpec} entries, mirroring the physical deck; some copies print distinct values (e.g.
     * Increased Carrier Capacity's three copies), so each is transcribed individually rather than
     * looped. A {@code play_area} row's {@code matching_units} column is never transcribed: that
     * card is never played into a skirmish, so the fact is structurally inert.
     */
    record TechCardSpec(String name, int mineralCost, int gasCost, TechnologyOutcome outcome, String cardText) {
    }

    private static TechCardSpec techStandard(
            String name, int mineralCost, int gasCost,
            int majorAttack, int majorHealth, int minorAttack, int minorHealth,
            UnitIconSet matchingUnits, String cardText) {
        return techStandard(name, mineralCost, gasCost, majorAttack, majorHealth, minorAttack, minorHealth,
                matchingUnits, cardText, NO_ABILITIES);
    }

    private static TechCardSpec techStandard(
            String name, int mineralCost, int gasCost,
            int majorAttack, int majorHealth, int minorAttack, int minorHealth,
            UnitIconSet matchingUnits, String cardText, PVector<Ability> abilities) {
        return new TechCardSpec(name, mineralCost, gasCost,
                new TechnologyOutcome.JoinsCombatDeckAsStandard(
                        majorAttack, majorHealth, minorAttack, minorHealth, matchingUnits, abilities),
                cardText);
    }

    private static TechCardSpec techStandard(
            String name, int mineralCost, int gasCost,
            int majorAttack, int majorHealth, int minorAttack, int minorHealth,
            UnitDefId matchingUnit, String cardText) {
        return techStandard(name, mineralCost, gasCost, majorAttack, majorHealth, minorAttack, minorHealth,
                icons(matchingUnit), cardText);
    }

    private static TechCardSpec techReinforcement(
            String name, int mineralCost, int gasCost, UnitIconSet matchingUnits, boolean matchesSupportUnits, String cardText) {
        return techReinforcement(name, mineralCost, gasCost, matchingUnits, matchesSupportUnits, cardText, NO_ABILITIES);
    }

    private static TechCardSpec techReinforcement(
            String name, int mineralCost, int gasCost, UnitIconSet matchingUnits, boolean matchesSupportUnits,
            String cardText, PVector<Ability> abilities) {
        return new TechCardSpec(name, mineralCost, gasCost,
                new TechnologyOutcome.JoinsCombatDeckAsReinforcement(matchingUnits, matchesSupportUnits, abilities), cardText);
    }

    private static TechCardSpec techReinforcement(
            String name, int mineralCost, int gasCost, boolean matchesSupportUnits, String cardText, UnitDefId... matchingUnits) {
        return techReinforcement(name, mineralCost, gasCost, icons(matchingUnits), matchesSupportUnits, cardText, NO_ABILITIES);
    }

    private static TechCardSpec techReinforcement(
            String name, int mineralCost, int gasCost, boolean matchesSupportUnits, String cardText,
            PVector<Ability> abilities, UnitDefId... matchingUnits) {
        return techReinforcement(name, mineralCost, gasCost, icons(matchingUnits), matchesSupportUnits, cardText, abilities);
    }

    private static TechCardSpec techPlayArea(String name, int mineralCost, int gasCost, String cardText) {
        return techPlayArea(name, mineralCost, gasCost, cardText, NO_ABILITIES);
    }

    private static TechCardSpec techPlayArea(
            String name, int mineralCost, int gasCost, String cardText, PVector<Ability> abilities) {
        return new TechCardSpec(
                name, mineralCost, gasCost,
                new TechnologyOutcome.PermanentPlayAreaEffect(abilities), cardText);
    }

    /**
     * {@code RuleId.BLG_BG_070}…{@code 090}: a tech-required unit's Build-order unlock (Summon
     * Archon/Guardian Aspect) — the whole printed text is the unlock itself, so there are no
     * separate {@code Ability} instances to author here ({@code
     * AbilityAuthoringAuditTest.DELIBERATELY_DEFERRED} confirms this).
     */
    private static TechCardSpec techPlayAreaUnlock(
            String name, int mineralCost, int gasCost, String cardText, TechRequiredUnitUnlock unlock) {
        return new TechCardSpec(
                name, mineralCost, gasCost,
                new TechnologyOutcome.PermanentPlayAreaEffect(NO_ABILITIES, unlock), cardText);
    }

    /**
     * Brood War Finding F4's own reason {@code PermanentPlayAreaEffect.unlock} pluralized from
     * {@code Optional} to {@code PVector} in the first place: <em>Guardian And Devourer Aspect</em>
     * and <em>Summon Archon and Dark Archon</em> each unlock two units off one purchase, each with
     * its own cost/destroy-cost.
     */
    private static TechCardSpec techPlayAreaUnlocks(
            String name, int mineralCost, int gasCost, String cardText, TechRequiredUnitUnlock... unlocks) {
        return new TechCardSpec(
                name, mineralCost, gasCost,
                new TechnologyOutcome.PermanentPlayAreaEffect(NO_ABILITIES, TreePVector.from(List.of(unlocks))),
                cardText);
    }

    private static final List<TechCardSpec> PROTOSS_TECH_CARDS = List.of(
            techPlayArea("Cloaking Field", 0, 1,
                    "After purchasing, place in your play area. When you have an Arbiter supporting in a battle, all of your non-Arbiter units in the same skirmish gain cloaking.",
                    abilities(grantsCloakingIfSupporting(PROTOSS_ARBITER,
                            PROTOSS_ZEALOT, PROTOSS_DRAGOON, PROTOSS_HIGH_TEMPLAR, PROTOSS_REAVER, PROTOSS_SCOUT,
                            PROTOSS_CARRIER, PROTOSS_ARCHON))),
            techReinforcement("Hallucination", 0, 2, icons(PROTOSS_HIGH_TEMPLAR), true,
                    "Cancel your opponent's normal Combat card. He must play a new one (from his choice of his hand or the top of his deck).",
                    abilities(cancel(CombatCardSlot.STANDARD))),
            techReinforcement("Hallucination", 0, 2, icons(PROTOSS_HIGH_TEMPLAR), true,
                    "Cancel your opponent's normal Combat card. He must play a new one (from his choice of his hand or the top of his deck).",
                    abilities(cancel(CombatCardSlot.STANDARD))),
            techStandard("Increased Carrier Capacity", 1, 0, 9, 8, 5, 6, icons(PROTOSS_CARRIER),
                    "Return to your Technology deck after use.", abilities(returnsToTechnologyDeck())),
            techStandard("Increased Carrier Capacity", 1, 0, 9, 9, 5, 6, icons(PROTOSS_CARRIER),
                    "Return to your Technology deck after use.", abilities(returnsToTechnologyDeck())),
            techStandard("Increased Carrier Capacity", 1, 0, 10, 9, 5, 6, icons(PROTOSS_CARRIER),
                    "Return to your Technology deck after use.", abilities(returnsToTechnologyDeck())),
            techStandard("Increased Reaver Capacity", 1, 0, 9, 7, 6, 5, icons(PROTOSS_REAVER),
                    "Ground Splash Damage Return to your Technology deck after use.",
                    abilities(splash(SplashRestriction.GROUND), returnsToTechnologyDeck())),
            techStandard("Increased Reaver Capacity", 1, 0, 9, 8, 6, 5, icons(PROTOSS_REAVER),
                    "Ground Splash Damage Return to your Technology deck after use.",
                    abilities(splash(SplashRestriction.GROUND), returnsToTechnologyDeck())),
            techStandard("Increased Reaver Capacity", 1, 0, 10, 8, 6, 5, icons(PROTOSS_REAVER),
                    "Ground Splash Damage Return to your Technology deck after use.",
                    abilities(splash(SplashRestriction.GROUND), returnsToTechnologyDeck())),
            techPlayArea("Observers", 0, 1,
                    "After purchasing, place in your play area. At the start of the battle: You may pay 1 gas to have all your units in the battle gain Detector.",
                    abilities(grantsBattleWideDetectorForCost(0, 1))),
            techReinforcement("Psionic Storm", 1, 2, icons(PROTOSS_HIGH_TEMPLAR), true,
                    "Gain +2 attack, Detector, and Ground/Flying Splash Damage.",
                    abilities(gain(2, 0), grantsDetector(), splash(SplashRestriction.GROUND_OR_FLYING))),
            techReinforcement("Psionic Storm", 1, 2, icons(PROTOSS_HIGH_TEMPLAR), true,
                    "Gain +2 attack, Detector, and Ground/Flying Splash Damage.",
                    abilities(gain(2, 0), grantsDetector(), splash(SplashRestriction.GROUND_OR_FLYING))),
            techPlayArea("Recall", 0, 2,
                    "After purchasing, place in your play area. After moving units during a Mobilize order: You may move one of your units from any planet to any area on the active planet that contains one of your Arbiters.",
                    abilities(recallsOneUnit(PROTOSS_ARBITER))),
            techReinforcement("Shield Battery", 1, 0, UnitIconSet.any(), false,
                    "If you have a base in the area of the battle, gain +2 health.", abilities(gain(0, 2, ownBaseInArea()))),
            techReinforcement("Shield Battery", 1, 0, UnitIconSet.any(), false,
                    "If you have a base in the area of the battle, gain +2 health.", abilities(gain(0, 2, ownBaseInArea()))),
            techReinforcement("Singularity Charge", 0, 1, icons(PROTOSS_DRAGOON), true, "Gain +1 attack.", abilities(gain(1, 0))),
            techReinforcement("Singularity Charge", 0, 1, icons(PROTOSS_DRAGOON), true, "Gain +1 attack.", abilities(gain(1, 0))),
            techReinforcement("Stasis Field", 1, 2, icons(PROTOSS_ARBITER), true,
                    "Both you and your opponent have a final attack value of 0 in this skirmish.",
                    abilities(setsBothAttackToZero())),
            techReinforcement("Stasis Field", 1, 2, icons(PROTOSS_ARBITER), true,
                    "Both you and your opponent have a final attack value of 0 in this skirmish.",
                    abilities(setsBothAttackToZero())),
            // Not combat/Mobilize content at all — a Build-order unlock (BLG-BG-070/080/090),
            // authored below via techPlayAreaUnlock rather than an Ability: the authoring audit
            // (engine.catalog.AbilityAuthoringAuditTest) confirms this card's whole printed text
            // gates Command.BuildUnit legality (engine.query.ConstructionQuery), not
            // battle/Mobilize-time behavior, so its abilities list stays deliberately empty.
            techPlayAreaUnlock("Summon Archon", 0, 1,
                    "After purchasing, place in your play area. You may now build Archon units by paying 1 gas and destroying two friendly High Templar units on the active planet.",
                    new TechRequiredUnitUnlock(PROTOSS_ARCHON, new Cost(0, 1), PROTOSS_HIGH_TEMPLAR, 2))
    );

    private static final List<TechCardSpec> TERRAN_TECH_CARDS = List.of(
            techReinforcement("Bunker", 1, 0, false, "If you have a base in the area of the battle, gain +3 health.",
                    abilities(gain(0, 3, ownBaseInArea())), TERRAN_FIREBAT, TERRAN_MARINE, TERRAN_GHOST),
            techReinforcement("Bunker", 1, 0, false, "If you have a base in the area of the battle, gain +3 health.",
                    abilities(gain(0, 3, ownBaseInArea())), TERRAN_FIREBAT, TERRAN_MARINE, TERRAN_GHOST),
            techReinforcement("Cloaking Field", 0, 2, true, "Your Wraith and Ghost units in this skirmish gain Cloaking.",
                    abilities(grantsCloaking(TERRAN_WRAITH, TERRAN_GHOST)), TERRAN_WRAITH, TERRAN_GHOST),
            techReinforcement("Cloaking Field", 0, 2, true, "Your Wraith and Ghost units in this skirmish gain Cloaking.",
                    abilities(grantsCloaking(TERRAN_WRAITH, TERRAN_GHOST)), TERRAN_WRAITH, TERRAN_GHOST),
            // The +3-vs-Archon / +1-vs-any-other-Protoss-unit clause: two Gains rather than one
            // bespoke ability (GainCondition is a composable AND-list, never an OR — see its own
            // class javadoc). OpposingFrontLineIsNot(PROTOSS_ARCHON) keeps the +1 Gain from also
            // firing (wrongly stacking to +4) when the opponent is specifically the Archon the +3
            // Gain already covers.
            techReinforcement("EMP Shockwave", 0, 2, icons(TERRAN_SCIENCE_VESSEL), true,
                    "Cancel your opponent's Reinforcement card. In addition, gain +3 attack vs. an Archon unit or +1 attack vs. any other Protoss unit.",
                    abilities(
                            cancel(CombatCardSlot.REINFORCEMENT),
                            gain(3, 0, opposingFrontLineIs(PROTOSS_ARCHON)),
                            gain(1, 0, opposingFrontLineRace(Race.PROTOSS), opposingFrontLineIsNot(PROTOSS_ARCHON)))),
            techReinforcement("EMP Shockwave", 0, 2, icons(TERRAN_SCIENCE_VESSEL), true,
                    "Cancel your opponent's Reinforcement card. In addition, gain +3 attack vs. an Archon unit or +1 attack vs. any other Protoss unit.",
                    abilities(
                            cancel(CombatCardSlot.REINFORCEMENT),
                            gain(3, 0, opposingFrontLineIs(PROTOSS_ARCHON)),
                            gain(1, 0, opposingFrontLineRace(Race.PROTOSS), opposingFrontLineIsNot(PROTOSS_ARCHON)))),
            // "or Zerg unit" (no "ground" qualifier, unlike Spawn Broodling's own "or Zerg ground
            // units") resolves to every Zerg unit regardless of type — all eight.
            techReinforcement("Irradiate", 0, 1, icons(TERRAN_SCIENCE_VESSEL), true,
                    "Gain +1 attack and Ground/Flying Splash Damage. This splash damage can only destroy a Marine, Firebat, Ghost, Zealot, High Templar or Zerg unit.",
                    abilities(gain(1, 0), splash(SplashRestriction.GROUND_OR_FLYING,
                            TERRAN_MARINE, TERRAN_FIREBAT, TERRAN_GHOST, PROTOSS_ZEALOT, PROTOSS_HIGH_TEMPLAR,
                            ZERG_ZERGLING, ZERG_HYDRALISK, ZERG_ULTRALISK, ZERG_QUEEN, ZERG_DEFILER, ZERG_SCOURGE,
                            ZERG_MUTALISK, ZERG_GUARDIAN))),
            techReinforcement("Irradiate", 0, 1, icons(TERRAN_SCIENCE_VESSEL), true,
                    "Gain +1 attack and Ground/Flying Splash Damage. This splash damage can only destroy a Marine, Firebat, Ghost, Zealot, High Templar or Zerg unit.",
                    abilities(gain(1, 0), splash(SplashRestriction.GROUND_OR_FLYING,
                            TERRAN_MARINE, TERRAN_FIREBAT, TERRAN_GHOST, PROTOSS_ZEALOT, PROTOSS_HIGH_TEMPLAR,
                            ZERG_ZERGLING, ZERG_HYDRALISK, ZERG_ULTRALISK, ZERG_QUEEN, ZERG_DEFILER, ZERG_SCOURGE,
                            ZERG_MUTALISK, ZERG_GUARDIAN))),
            techReinforcement("Lockdown", 0, 1, icons(TERRAN_GHOST), true,
                    "Opposing Vultures, Goliaths, Siege Tanks, Wraiths, Science Vessels, Battlecruisers, Carriers, Scouts, Reavers, and Dragoons in this skirmish lose ground and air attack capabilities.",
                    abilities(stripsOpposingCapability(true, true,
                            TERRAN_VULTURE, TERRAN_GOLIATH, TERRAN_SIEGE_TANK, TERRAN_WRAITH, TERRAN_SCIENCE_VESSEL,
                            TERRAN_BATTLECRUISER, PROTOSS_CARRIER, PROTOSS_SCOUT, PROTOSS_REAVER, PROTOSS_DRAGOON))),
            techReinforcement("Lockdown", 0, 1, icons(TERRAN_GHOST), true,
                    "Opposing Vultures, Goliaths, Siege Tanks, Wraiths, Science Vessels, Battlecruisers, Carriers, Scouts, Reavers, and Dragoons in this skirmish lose ground and air attack capabilities.",
                    abilities(stripsOpposingCapability(true, true,
                            TERRAN_VULTURE, TERRAN_GOLIATH, TERRAN_SIEGE_TANK, TERRAN_WRAITH, TERRAN_SCIENCE_VESSEL,
                            TERRAN_BATTLECRUISER, PROTOSS_CARRIER, PROTOSS_SCOUT, PROTOSS_REAVER, PROTOSS_DRAGOON))),
            techStandard("Nuke", 1, 2, 0, 6, 7, 4, icons(TERRAN_GHOST),
                    "End of the Destroy Units Step: If your front-line unit was not destroyed, then your opponent must destroy two additional units at the end of the Splash Damage step. Return to your Technology deck after use.",
                    abilities(nukeExtraCasualties(), returnsToTechnologyDeck())),
            techStandard("Siege Mode", 1, 1, 8, 8, 6, 5, icons(TERRAN_SIEGE_TANK), "Ground Splash Damage",
                    abilities(splash(SplashRestriction.GROUND))),
            techStandard("Siege Mode", 1, 1, 9, 8, 6, 5, icons(TERRAN_SIEGE_TANK), "Ground Splash Damage",
                    abilities(splash(SplashRestriction.GROUND))),
            // Closed via Ability.Splash.requiresOpposingLacksDetector, a dedicated gate rather
            // than a GainCondition variant — see that field's own Javadoc for why.
            techStandard("Spider Mines", 0, 1, 7, 7, 5, 6, icons(TERRAN_VULTURE), "If none of your opponent's units in this skirmish have the Detector ability, gain Ground Splash Damage.",
                    abilities(splashIfOpposingLacksDetector(SplashRestriction.GROUND))),
            techStandard("Spider Mines", 0, 1, 8, 7, 5, 6, icons(TERRAN_VULTURE), "If none of your opponent's units in this skirmish have the Detector ability, gain Ground Splash Damage.",
                    abilities(splashIfOpposingLacksDetector(SplashRestriction.GROUND))),
            techStandard("Stim Packs", 1, 1, 7, 3, 6, 5, icons(TERRAN_MARINE, TERRAN_FIREBAT), ""),
            techStandard("Stim Packs", 1, 1, 7, 4, 6, 5, icons(TERRAN_MARINE, TERRAN_FIREBAT), ""),
            techStandard("Yamato Gun", 1, 1, 9, 9, 4, 7, TERRAN_BATTLECRUISER, ""),
            techStandard("Yamato Gun", 1, 1, 10, 9, 4, 7, TERRAN_BATTLECRUISER, ""),
            techPlayArea("Defense Matrix", 0, 1,
                    "After purchasing, place in your play area. Gain +1 health in each skirmish where you have a Science Vessel supporting.",
                    abilities(gain(0, 1, ownSupportUnitIs(TERRAN_SCIENCE_VESSEL)))),
            techPlayArea("Scanner Sweep", 0, 1,
                    "After purchasing, place in your play area. At the start of a battle: You may return this card to your Technology deck to have all your units in the battle gain Detector.",
                    abilities(grantsBattleWideDetectorForCardReturn()))
    );

    private static final List<TechCardSpec> ZERG_TECH_CARDS = List.of(
            techStandard("Burrow", 0, 1, 0, 5, 4, 6, icons(ZERG_ZERGLING, ZERG_HYDRALISK, ZERG_DEFILER),
                    "All of your Zergling, Hydralisk, and Defiler units in this skirmish gain Cloaking.",
                    abilities(grantsCloaking(ZERG_ZERGLING, ZERG_HYDRALISK, ZERG_DEFILER))),
            techStandard("Burrow", 0, 1, 0, 6, 4, 6, icons(ZERG_ZERGLING, ZERG_HYDRALISK, ZERG_DEFILER),
                    "All of your Zergling, Hydralisk, and Defiler units in this skirmish gain Cloaking.",
                    abilities(grantsCloaking(ZERG_ZERGLING, ZERG_HYDRALISK, ZERG_DEFILER))),
            techStandard("Chitinous Plating", 1, 1, 8, 10, 4, 5, ZERG_ULTRALISK, ""),
            techStandard("Chitinous Plating", 1, 1, 9, 9, 4, 5, ZERG_ULTRALISK, ""),
            techPlayArea("Consume", 0, 1,
                    "After purchasing, place in your play area. At the start of a battle: If you have a Defiler in the battle, you may destroy one of your units in the battle or a worker from your Worker Pool to draw 3 Combat cards.",
                    abilities(destroyForCombatCards(3, ZERG_DEFILER))),
            techReinforcement("Dark Swarm", 0, 2, icons(ZERG_DEFILER), true,
                    "All units in this skirmish except Firebats, Zerglings, Ultralisks and Zealots lose ground attack capability.",
                    abilities(stripsGroundCapabilityExcept(TERRAN_FIREBAT, ZERG_ZERGLING, ZERG_ULTRALISK, PROTOSS_ZEALOT))),
            techReinforcement("Dark Swarm", 0, 2, icons(ZERG_DEFILER), true,
                    "All units in this skirmish except Firebats, Zerglings, Ultralisks and Zealots lose ground attack capability.",
                    abilities(stripsGroundCapabilityExcept(TERRAN_FIREBAT, ZERG_ZERGLING, ZERG_ULTRALISK, PROTOSS_ZEALOT))),
            techReinforcement("Ensnare", 0, 1, icons(ZERG_QUEEN), true,
                    "Detector Gain +1 health. Opposing units in this skirmish have their support values reduced to 0.",
                    abilities(gain(0, 1), grantsDetector(), nullifiesOpposingSupport())),
            techReinforcement("Ensnare", 0, 1, icons(ZERG_QUEEN), true,
                    "Detector Gain +1 health. Opposing units in this skirmish have their support values reduced to 0.",
                    abilities(gain(0, 1), grantsDetector(), nullifiesOpposingSupport())),
            // Not combat/Mobilize content at all — a Build-order unlock (BLG-BG-070/080/090),
            // authored below via techPlayAreaUnlock rather than an Ability: the authoring audit
            // (engine.catalog.AbilityAuthoringAuditTest) confirms this card's whole printed text
            // gates Command.BuildUnit legality (engine.query.ConstructionQuery), not
            // battle/Mobilize-time behavior, so its abilities list stays deliberately empty.
            techPlayAreaUnlock("Guardian Aspect", 0, 1,
                    "After purchasing, place in your play area. You may now build Guardian units by paying 1 gas and destroying one friendly Mutalisk on the active planet.",
                    new TechRequiredUnitUnlock(ZERG_GUARDIAN, new Cost(0, 1), ZERG_MUTALISK, 1)),
            techReinforcement("Improved Carapace", 1, 1, UnitIconSet.any(), false, "Gain +1 health.", abilities(gain(0, 1))),
            techReinforcement("Improved Carapace", 1, 1, UnitIconSet.any(), false, "Gain +1 health.", abilities(gain(0, 1))),
            techStandard("Improved Flyer Attack", 1, 1, 9, 8, 5, 4, ZERG_GUARDIAN, ""),
            techStandard("Improved Flyer Attack", 1, 1, 10, 8, 5, 4, ZERG_GUARDIAN, ""),
            // "has sufficient strength vs. an enemy ground unit" is BTL-BG-200's own real
            // sufficiency test (GainCondition.HasSufficientStrength, BW9.6) — M9 originally
            // mis-transcribed it as merely GainCondition.OpposingFrontLineType(GROUND), which only
            // checked that the opponent was a ground unit and never compared strength; corrected
            // here alongside "vs. an enemy ground unit" (still needed: sufficient strength against
            // a flying front line shouldn't grant this bonus at all), "when you are the attacker"
            // (GainCondition.IsAttacker), and "your front-line Zergling" (OwnFrontLineIs).
            techPlayArea("Metabolic Boost", 0, 2,
                    "After purchasing, place in your play area. When you are the attacker, gain +2 health in each skirmish that your front-line Zergling has sufficient strength vs. an enemy ground unit.",
                    abilities(gain(0, 2, isAttacker(), ownFrontLineIs(ZERG_ZERGLING), vsOpposingType(UnitType.GROUND),
                            hasSufficientStrength()))),
            techPlayArea("Parasite", 0, 2,
                    "After purchasing, place in your play area. Your Queen units gain Detector. In addition when you are the defender, your opponent must play his Combat cards faceup in skirmishes containing your Queen unit(s).",
                    abilities(grantsDetectorIfUnitPresent(ZERG_QUEEN), forcesOpponentCardsFaceUpIfUnitPresent(ZERG_QUEEN))),
            techReinforcement("Plague", 1, 2, icons(ZERG_DEFILER), true,
                    "Detector Ground/Flying Splash Damage This card's splash damage is triggered regardless of whether or not you destroy a unit in this skirmish.",
                    abilities(grantsDetector(), splashAlwaysTriggers(SplashRestriction.GROUND_OR_FLYING))),
            techReinforcement("Plague", 1, 2, icons(ZERG_DEFILER), true,
                    "Detector Ground/Flying Splash Damage This card's splash damage is triggered regardless of whether or not you destroy a unit in this skirmish.",
                    abilities(grantsDetector(), splashAlwaysTriggers(SplashRestriction.GROUND_OR_FLYING))),
            // "or Zerg ground units" resolves (per this catalog's own UnitDef.type data) to every
            // Zerg unit actually typed UnitType.GROUND: Zergling, Hydralisk, Ultralisk, Defiler —
            // Queen and Scourge are both UnitType.FLYING here, so neither belongs in this list.
            techReinforcement("Spawn Broodling", 0, 2, icons(ZERG_QUEEN), true,
                    "End of the Destroy Units step: Your opponent must choose and destroy one of his Marine, Firebat, Ghost, Vulture, Goliath, Siege Tank, Zealot, Dragoon, High Templar, or Zerg ground units in this skirmish.",
                    abilities(spawnBroodling(
                            TERRAN_MARINE, TERRAN_FIREBAT, TERRAN_GHOST, TERRAN_VULTURE, TERRAN_GOLIATH, TERRAN_SIEGE_TANK,
                            PROTOSS_ZEALOT, PROTOSS_DRAGOON, PROTOSS_HIGH_TEMPLAR,
                            ZERG_ZERGLING, ZERG_HYDRALISK, ZERG_ULTRALISK, ZERG_DEFILER))),
            // "or Zerg ground units" resolves (per this catalog's own UnitDef.type data) to every
            // Zerg unit actually typed UnitType.GROUND: Zergling, Hydralisk, Ultralisk, Defiler —
            // Queen and Scourge are both UnitType.FLYING here, so neither belongs in this list.
            techReinforcement("Spawn Broodling", 0, 2, icons(ZERG_QUEEN), true,
                    "End of the Destroy Units step: Your opponent must choose and destroy one of his Marine, Firebat, Ghost, Vulture, Goliath, Siege Tank, Zealot, Dragoon, High Templar, or Zerg ground units in this skirmish.",
                    abilities(spawnBroodling(
                            TERRAN_MARINE, TERRAN_FIREBAT, TERRAN_GHOST, TERRAN_VULTURE, TERRAN_GOLIATH, TERRAN_SIEGE_TANK,
                            PROTOSS_ZEALOT, PROTOSS_DRAGOON, PROTOSS_HIGH_TEMPLAR,
                            ZERG_ZERGLING, ZERG_HYDRALISK, ZERG_ULTRALISK, ZERG_DEFILER))),
            techReinforcement("Sunken Colony", 1, 0, UnitIconSet.any(), false,
                    "If you have a base in the area of the battle, gain +2 attack vs. a ground unit.",
                    abilities(gain(2, 0, ownBaseInArea(), vsOpposingType(UnitType.GROUND)))),
            techReinforcement("Sunken Colony", 1, 0, UnitIconSet.any(), false,
                    "If you have a base in the area of the battle, gain +2 attack vs. a ground unit.",
                    abilities(gain(2, 0, ownBaseInArea(), vsOpposingType(UnitType.GROUND))))
    );

    static List<TechCardSpec> techCards(Race race) {
        return switch (race) {
            case ZERG -> ZERG_TECH_CARDS;
            case TERRAN -> TERRAN_TECH_CARDS;
            case PROTOSS -> PROTOSS_TECH_CARDS;
        };
    }

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.3: the eleven Brood War Technology
     * designs expressible on today's {@code Ability}/{@code GainCondition} vocabulary — no new
     * mechanic, unlike the thirteen designs BW9.4 onward still need. Two of the three F4 tech-
     * required-unit unlock carriers (`docs/data/bw_tech_cards.ods`) replace a same-race base-game
     * design under a new printed name (Guardian Aspect → Guardian And Devourer Aspect, Summon
     * Archon → Summon Archon and Dark Archon, both already marked {@code BASE_ONLY} by {@link
     * #techNamesRemovedUnderBroodWar}); Lurker Aspect is purely additive. All three were authored
     * at BW1 as one-off {@code CardDef}s outside any faction's deck (Finding F4) — the {@link
     * TechRequiredUnitUnlock} data is unchanged here, only its home (a per-race spec list feeding
     * the same {@code CatalogFixtures#factionDecks()} pass every other Brood War card goes through).
     *
     * <p>BW9.4 adds this list's one exception to "no new mechanic": both copies of <em>Improved
     * Flyer attack</em>, whose Guardian clause needs {@code Ability.GrantsCollateralDamage}'s new
     * conditional form (F6) — the two designs otherwise slot into this same per-race spec list.
     * BW9.6 adds <em>Metabolic Boost</em> (one copy, not two — {@code bw_tech_cards.ods}) the same
     * way, needing {@code GainCondition.HasSufficientStrength} (D3). BW9.15 adds <em>Infest Command
     * Center</em> (one copy, {@code RuleId.INST_BW_050}), needing {@code
     * Ability.OffersEndOfBattleInstallationSwap}.
     */
    private static final List<TechCardSpec> BROOD_WAR_ZERG_TECH_CARDS = List.of(
            techReinforcement("Dark Swarm", 0, 2, icons(ZERG_DEFILER), true,
                    "All units in this skirmish except Firebats, Zerglings, Ultralisks, Zealots, and Dark "
                            + "Templars lose ground attack capabilities.",
                    abilities(stripsGroundCapabilityExcept(
                            TERRAN_FIREBAT, ZERG_ZERGLING, ZERG_ULTRALISK, PROTOSS_ZEALOT, PROTOSS_DARK_TEMPLAR))),
            techReinforcement("Dark Swarm", 0, 2, icons(ZERG_DEFILER), true,
                    "All units in this skirmish except Firebats, Zerglings, Ultralisks, Zealots, and Dark "
                            + "Templars lose ground attack capabilities.",
                    abilities(stripsGroundCapabilityExcept(
                            TERRAN_FIREBAT, ZERG_ZERGLING, ZERG_ULTRALISK, PROTOSS_ZEALOT, PROTOSS_DARK_TEMPLAR))),
            techPlayArea("Gamete Meiosis", 0, 2,
                    "After purchasing, place in your play area. Your hand limit is increased by 1. Once per "
                            + "Action Phase you may Recharge a Reinforcement Technology card.",
                    abilities(increasesCombatCardHandLimit(1), grantsRecharge(CombatCardSlot.REINFORCEMENT))),
            techStandard("Improved Flyer attack", 1, 1, 9, 8, 5, 4, icons(ZERG_GUARDIAN, ZERG_DEVOURER),
                    "If your front-line unit is a Guardian, gain +1 attack and Collateral Damage. If your "
                            + "front-line unit is a Devourer, gain +1 health and Flying Splash Damage.",
                    abilities(
                            gain(1, 0, ownFrontLineIs(ZERG_GUARDIAN)),
                            grantsCollateralDamage(ownFrontLineIs(ZERG_GUARDIAN)),
                            gain(0, 1, ownFrontLineIs(ZERG_DEVOURER)),
                            splash(SplashRestriction.FLYING, ownFrontLineIs(ZERG_DEVOURER)))),
            techStandard("Improved Flyer attack", 1, 1, 9, 8, 5, 4, icons(ZERG_GUARDIAN, ZERG_DEVOURER),
                    "If your front-line unit is a Guardian, gain Collateral Damage. If your front-line unit "
                            + "is a Devourer, gain Flying Splash Damage.",
                    abilities(
                            grantsCollateralDamage(ownFrontLineIs(ZERG_GUARDIAN)),
                            splash(SplashRestriction.FLYING, ownFrontLineIs(ZERG_DEVOURER)))),
            techPlayAreaUnlocks("Guardian And Devourer Aspect", 0, 1,
                    "After purchasing, place in your play area. You may now build Guardian or Devourer units "
                            + "by paying their cost and destroying 1 friendly Mutalisk on the active planet.",
                    new TechRequiredUnitUnlock(ZERG_GUARDIAN, new Cost(0, 1), ZERG_MUTALISK, 1),
                    new TechRequiredUnitUnlock(ZERG_DEVOURER, new Cost(1, 0), ZERG_MUTALISK, 1)),
            techPlayArea("Infest Command Center", 0, 2,
                    "After purchasing, place in your play area. At the end of a battle, if you have a Queen "
                            + "present, you may destroy 1 Terran base in the area and replace it with 1 of your "
                            + "Infested Command Centers.",
                    abilities(offersEndOfBattleInstallationSwap(ZERG_QUEEN, Race.TERRAN, INFESTED_COMMAND_CENTER))),
            techPlayAreaUnlock("Lurker Aspect", 0, 1,
                    "After purchasing, place in your play area. You may now build Lurker units by paying 1 gas "
                            + "and 1 mineral and destroying 1 friendly Hydralisk on the active planet.",
                    new TechRequiredUnitUnlock(ZERG_LURKER, new Cost(1, 1), ZERG_HYDRALISK, 1)),
            // BW9.6 (D3): the same GainCondition.HasSufficientStrength correction as the base-game
            // printing (see that card's own comment) — one copy here, not two (bw_tech_cards.ods).
            techPlayArea("Metabolic Boost", 0, 2,
                    "After purchasing, place in your play area. When you are the attacker, gain +2 health if your "
                            + "front-line Zergling unit has sufficient strength to destroy an opposing ground unit.",
                    abilities(gain(0, 2, isAttacker(), ownFrontLineIs(ZERG_ZERGLING), vsOpposingType(UnitType.GROUND),
                            hasSufficientStrength()))),
            // BW9.13: MobilizeDecider's own limit check (ConstructionQuery.attackerUnitLimitBonus),
            // not a battle-time ability — a Mobilize-time consumer no other play-area grant in this
            // file needs.
            techPlayArea("Pneumatic Carapace", 0, 1,
                    "After purchasing, place in your play area. When attacking, you may exceed the area's unit "
                            + "limit by 3 (instead of 2).",
                    abilities(increasesAttackerUnitLimitBonus(3)))
    );

    /** {@code docs/data/bw_tech_cards.ods}, Terran rows — see {@link #BROOD_WAR_ZERG_TECH_CARDS}. */
    private static final List<TechCardSpec> BROOD_WAR_TERRAN_TECH_CARDS = List.of(
            techReinforcement("Lockdown", 0, 1, icons(TERRAN_GHOST), true,
                    "Opposing Vultures, Goliaths, Siege Tanks, Battlecruisers, Wraiths, Science Vessels, "
                            + "Valkyries, Dragoons, Corsairs, Scouts, Carriers, and Reavers lose ground and air "
                            + "attack capabilities.",
                    abilities(stripsOpposingCapability(true, true,
                            TERRAN_VULTURE, TERRAN_GOLIATH, TERRAN_SIEGE_TANK, TERRAN_BATTLECRUISER, TERRAN_WRAITH,
                            TERRAN_SCIENCE_VESSEL, TERRAN_VALKYRIE, PROTOSS_DRAGOON, PROTOSS_CORSAIR, PROTOSS_SCOUT,
                            PROTOSS_CARRIER, PROTOSS_REAVER))),
            techReinforcement("Lockdown", 0, 1, icons(TERRAN_GHOST), true,
                    "Opposing Vultures, Goliaths, Siege Tanks, Battlecruisers, Wraiths, Science Vessels, "
                            + "Valkyries, Dragoons, Corsairs, Scouts, Carriers, and Reavers lose ground and air "
                            + "attack capabilities.",
                    abilities(stripsOpposingCapability(true, true,
                            TERRAN_VULTURE, TERRAN_GOLIATH, TERRAN_SIEGE_TANK, TERRAN_BATTLECRUISER, TERRAN_WRAITH,
                            TERRAN_SCIENCE_VESSEL, TERRAN_VALKYRIE, PROTOSS_DRAGOON, PROTOSS_CORSAIR, PROTOSS_SCOUT,
                            PROTOSS_CARRIER, PROTOSS_REAVER))),
            techStandard("Siege Mode", 1, 1, 8, 9, 6, 5, icons(TERRAN_SIEGE_TANK),
                    "Ground Splash Damage Collateral Damage",
                    abilities(splash(SplashRestriction.GROUND), grantsCollateralDamage())),
            techStandard("Siege Mode", 1, 1, 9, 8, 6, 5, icons(TERRAN_SIEGE_TANK),
                    "Ground Splash Damage Collateral Damage",
                    abilities(splash(SplashRestriction.GROUND), grantsCollateralDamage())),
            techReinforcement("Heal", 0, 1, icons(TERRAN_MEDIC), true,
                    "If your Medic is supporting a front-line Marine, Firebat, or Ghost, gain +2 health.",
                    abilities(gain(0, 2, ownSupportUnitIs(TERRAN_MEDIC),
                            ownFrontLineIs(TERRAN_MARINE, TERRAN_FIREBAT, TERRAN_GHOST)))),
            techReinforcement("Heal", 0, 1, icons(TERRAN_MEDIC), true,
                    "If your Medic is supporting a front-line Marine, Firebat, or Ghost, gain +2 health.",
                    abilities(gain(0, 2, ownSupportUnitIs(TERRAN_MEDIC),
                            ownFrontLineIs(TERRAN_MARINE, TERRAN_FIREBAT, TERRAN_GHOST)))),
            // BW9.7 (F10): one copy, not two (bw_tech_cards.ods). The gate reads the OPPONENT's own
            // lack of a supporting unit, so it's the dedicated Ability.
            // SetsOpposingAttackToZeroIfUnsupported rather than a Gain/GainCondition.
            techReinforcement("Optic Flare", 1, 1, icons(TERRAN_MEDIC), true,
                    "If your opponent does not have a supporting unit in this skirmish, reduce his final attack "
                            + "value to 0.",
                    abilities(setsOpposingAttackToZeroIfUnsupported())),
            techPlayArea("Improved Reactors", 0, 2,
                    "After purchasing, place in your play area. Your hand limit is increased by 1. Once per "
                            + "Action Phase you may Recharge a Reinforcement Technology card.",
                    abilities(increasesCombatCardHandLimit(1), grantsRecharge(CombatCardSlot.REINFORCEMENT))),
            // F13/D1/D2 (BW9.11): "must destroy 1 of his participating flying units" needs
            // UnitPredicate.OfType(FLYING) (D2); the printed "if you are the defender and have a
            // Goliath in the battle" gate is the usability half of the same Ability
            // (requiredSide/requiredOwnUnitPresent), distinct from the predicate.
            techPlayArea("Charon Boosters", 1, 2,
                    "After purchasing, place in your play area. At the start of a battle: If you are the "
                            + "defender and have a Goliath in the battle, your opponent must destroy 1 of his "
                            + "participating flying units.",
                    abilities(forcesOpponentToDestroyMatchingUnit(
                            matchingType(UnitType.FLYING), AbilityTiming.START_OF_BATTLE, CandidateScope.BATTLE,
                            BattleSide.DEFENDER, TERRAN_GOLIATH))),
            // BW9.12 (D1): the printed "you may draw" optionality is ordinary Command
            // .UseStartOfBattleAbility/PassStartOfBattleAbilities choice, not a second layer —
            // using the ability at all still consumes BTL-BG-030's one-per-battle slot.
            techPlayArea("Restoration", 0, 1,
                    "After purchasing, place in your play area. At the start of a battle: If you have a Medic "
                            + "in the battle, you may draw 1 additional Combat card.",
                    abilities(drawsCombatCardsIfUnitPresent(1, TERRAN_MEDIC)))
    );

    /** {@code docs/data/bw_tech_cards.ods}, Protoss rows — see {@link #BROOD_WAR_ZERG_TECH_CARDS}. */
    private static final List<TechCardSpec> BROOD_WAR_PROTOSS_TECH_CARDS = List.of(
            // BW9.8 (F5): "All opposing ground units" needs UnitIconSet.OfType(GROUND), not an
            // enumerated unit list — the ground-strip half stays correct as new ground units are
            // added. The Anti-aircraft Defenses suppression is a dedicated Ability (Ability
            // .SuppressesOpposingAntiAircraftDefenses) rather than a GainCondition/capability
            // override, since it silences a specific granted ability, not a printed capability.
            techReinforcement("Disruptive Web", 0, 2, icons(PROTOSS_CORSAIR), true,
                    "All opposing ground units in this skirmish lose air attack capability. In "
                            + "addition, your opponent's Air Support modules lose the \"Anti-Aircraft "
                            + "Defense\" ability in this skirmish.",
                    abilities(stripsOpposingCapability(false, true, UnitType.GROUND),
                            suppressesOpposingAntiAircraftDefenses())),
            techReinforcement("Disruptive Web", 0, 2, icons(PROTOSS_CORSAIR), true,
                    "All opposing ground units in this skirmish lose air attack capability. In "
                            + "addition, your opponent's Air Support modules lose the \"Anti-Aircraft "
                            + "Defense\" ability in this skirmish.",
                    abilities(stripsOpposingCapability(false, true, UnitType.GROUND),
                            suppressesOpposingAntiAircraftDefenses())),
            techStandard("Increased Reaver Capacity", 1, 0, 9, 7, 6, 5, icons(PROTOSS_REAVER),
                    "Collateral Damage Ground Splash Damage Return to your Technology deck after use.",
                    abilities(grantsCollateralDamage(), splash(SplashRestriction.GROUND), returnsToTechnologyDeck())),
            techStandard("Increased Reaver Capacity", 1, 0, 9, 8, 6, 5, icons(PROTOSS_REAVER),
                    "Collateral Damage Ground Splash Damage Return to your Technology deck after use.",
                    abilities(grantsCollateralDamage(), splash(SplashRestriction.GROUND), returnsToTechnologyDeck())),
            techStandard("Increased Reaver Capacity", 1, 0, 10, 9, 6, 5, icons(PROTOSS_REAVER),
                    "Collateral Damage Ground Splash Damage Return to your Technology deck after use.",
                    abilities(grantsCollateralDamage(), splash(SplashRestriction.GROUND), returnsToTechnologyDeck())),
            techReinforcement("Mind Control", 2, 2, icons(PROTOSS_DARK_ARCHON), true,
                    "Mind Control your opponent's front-line unit.",
                    abilities(mindControlsOpponentFrontLine())),
            // F13/D2/D5 (BW9.11): the forced-destroy half is the only Ability authored (D5) — the
            // "then canceled if he does not have any matching units" clause is implied by live
            // reinforcement-eligibility recomputation (F3), not a second Ability; see this card's
            // own entry in AbilityAuthoringAuditTest.DELIBERATELY_DEFERRED.
            techReinforcement("Feedback", 0, 1, icons(PROTOSS_DARK_ARCHON), true,
                    "Your opponent must destroy 1 of his assist units in the skirmish. His Reinforcement "
                            + "card is then canceled if he does not have any matching units.",
                    abilities(forcesOpponentToDestroyMatchingUnit(
                            matchingAssistUnit(), AbilityTiming.ON_CARDS_REVEALED, CandidateScope.SKIRMISH))),
            techReinforcement("Feedback", 0, 1, icons(PROTOSS_DARK_ARCHON), true,
                    "Your opponent must destroy 1 of his assist units in the skirmish. His Reinforcement "
                            + "card is then canceled if he does not have any matching units.",
                    abilities(forcesOpponentToDestroyMatchingUnit(
                            matchingAssistUnit(), AbilityTiming.ON_CARDS_REVEALED, CandidateScope.SKIRMISH))),
            techPlayArea("Khaydarin Core", 0, 2,
                    "After purchasing, place in your play area. Your hand limit is increased by 1. Once per "
                            + "Action Phase you may Recharge a Reinforcement Technology card.",
                    abilities(increasesCombatCardHandLimit(1), grantsRecharge(CombatCardSlot.REINFORCEMENT))),
            // F13/D1/D2 (BW9.11): "with cost (gas + mineral) less than the number of your Zealots
            // in the battle" needs UnitPredicate.CostBelowUnitCount (D2); zero live Zealots makes
            // every candidate's cost-vs-count comparison false, so the printed "if you are the
            // attacker" gate (requiredSide) needs no separate own-unit-presence field alongside it.
            techPlayArea("Leg Enhancements", 1, 2,
                    "After purchasing, place in your play area. At the start of a battle: If you are the "
                            + "attacker, your opponent must destroy 1 of his ground units participating in the "
                            + "battle with cost (gas + mineral) less than the number of your Zealots in the "
                            + "battle.",
                    abilities(forcesOpponentToDestroyMatchingUnit(
                            matchingCostBelowUnitCount(UnitType.GROUND, PROTOSS_ZEALOT), AbilityTiming.START_OF_BATTLE,
                            CandidateScope.BATTLE, BattleSide.ATTACKER))),
            // BW9.14 (D8, D12): the "prevent him from moving units" half is Ability.
            // BlocksOpposingMobilizeIntoOwnUnitAreas, consumed by ExecutionDecider's order-reveal
            // reaction roster and MobilizeDecider's own live destination check — never a battle-time
            // ability, despite this card's own printed cost being paid at Mobilize-reveal time.
            techPlayArea("Maelstrom", 1, 0,
                    "After purchasing, place in your play area. You may return this card to your "
                            + "Technology deck when an opponent reveals a Mobilize order to prevent him "
                            + "from moving units into area(s) containing your Dark Archon unit(s).",
                    abilities(blocksOpposingMobilizeIntoOwnUnitAreas(PROTOSS_DARK_ARCHON))),
            techPlayAreaUnlocks("Summon Archon and Dark Archon", 0, 1,
                    "After purchasing, place in your play area. You may now build Archons and Dark Archons by "
                            + "paying their cost and destroying 2 High Templars (for an Archon) or 1 Dark Templar "
                            + "(for a Dark Archon) on the active planet.",
                    new TechRequiredUnitUnlock(PROTOSS_ARCHON, new Cost(0, 2), PROTOSS_HIGH_TEMPLAR, 2),
                    new TechRequiredUnitUnlock(PROTOSS_DARK_ARCHON, new Cost(0, 0), PROTOSS_DARK_TEMPLAR, 1))
    );

    /**
     * `docs/plans/bw9-combat-technology-cards-plan.md` BW9.16 (D6): {@code bw_tech_cards.ods}
     * keys <em>Psionic Storm and Cloaking</em> to the Kerrigan faction, not the Zerg race — the
     * one Technology design in the whole Brood War library scoped narrower than a race — so it
     * lives outside {@link #BROOD_WAR_ZERG_TECH_CARDS} and is reached through {@link
     * #perFactionTechCards} instead of {@link #broodWarTechCards}. Both printed copies reuse the
     * base game's own <em>Psionic Storm</em> triple ({@code gain(2, 0)} + {@code grantsDetector()}
     * + {@code splash(GROUND_OR_FLYING)}) verbatim.
     *
     * <p>{@code docs/plans/bw10-heroes-stage-two-leadership-plan.md} BW10.3 (D4) closes BW9.16's own
     * named hand-off: the printed {@code matching_units} column names the Sarah Kerrigan hero, now
     * expressible as {@code UnitIconSet.hero(SARAH_KERRIGAN)}, and the trailing "Your Sarah Kerrigan
     * hero gains Cloaking" clause becomes a real {@code Ability.GrantsCloaking} targeting the same
     * hero. {@code SARAH_KERRIGAN} is Kerrigan's first Stage II card ({@code
     * LeadershipCardFixtures}'s own per-faction Stage II ordering, index 0) — matched by identity
     * here rather than a shared constant, the same "own-file `new LeadershipCardId(...)`" precedent
     * every other card-identity test/fixture in this project already uses.
     */
    private static final LeadershipCardId SARAH_KERRIGAN = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);

    private static final List<TechCardSpec> KERRIGAN_TECH_CARDS = List.of(
            techReinforcement("Psionic Storm and Cloaking", 0, 0, UnitIconSet.hero(SARAH_KERRIGAN), true,
                    "Gain +2 attack Detector, and Ground/Flying Splash Damage. Your Sarah Kerrigan hero gains Cloaking.",
                    abilities(gain(2, 0), grantsDetector(), splash(SplashRestriction.GROUND_OR_FLYING),
                            grantsCloaking(UnitIconSet.hero(SARAH_KERRIGAN)))),
            techReinforcement("Psionic Storm and Cloaking", 0, 0, UnitIconSet.hero(SARAH_KERRIGAN), true,
                    "Gain +2 attack Detector, and Ground/Flying Splash Damage. Your Sarah Kerrigan hero gains Cloaking.",
                    abilities(gain(2, 0), grantsDetector(), splash(SplashRestriction.GROUND_OR_FLYING),
                            grantsCloaking(UnitIconSet.hero(SARAH_KERRIGAN))))
    );

    /**
     * {@code CatalogFixtures#factionDecks()}'s Decision D6 per-{@link Faction} hook (BW9.2): every
     * Brood War Technology design is race-scoped except Kerrigan's own <em>Psionic Storm and
     * Cloaking</em> (BW9.16), so every other faction still returns empty.
     */
    static List<TechCardSpec> perFactionTechCards(Faction faction) {
        return faction == Faction.KERRIGAN ? KERRIGAN_TECH_CARDS : List.of();
    }

    /**
     * {@link #BROOD_WAR_ZERG_TECH_CARDS}/{@link #BROOD_WAR_TERRAN_TECH_CARDS}/
     * {@link #BROOD_WAR_PROTOSS_TECH_CARDS} — mirrors {@link #techCards(Race)}. Unlike {@link
     * CombatCardFixtures#broodWarCombatCardSpecs}, no wrapper entry type is needed: a Technology
     * card's printed name is its own identity (never derived from list position), so a bare {@link
     * TechCardSpec} list suffices.
     */
    static List<TechCardSpec> broodWarTechCards(Race race) {
        return switch (race) {
            case ZERG -> BROOD_WAR_ZERG_TECH_CARDS;
            case TERRAN -> BROOD_WAR_TERRAN_TECH_CARDS;
            case PROTOSS -> BROOD_WAR_PROTOSS_TECH_CARDS;
        };
    }

    /**
     * {@code SET-BW-006}'s revision list (component data, see {@code docs/rules.md}'s own note
     * under {@code SET-BW-065}): the printed {@code techName}s of every core Technology card Brood
     * War removes and replaces, per race. Consulted by {@code CatalogFixtures#factionDecks} to mark
     * the matching generated {@code CardDef.TechnologyCard}'s {@link ComponentAvailability} as
     * {@code BASE_ONLY} rather than {@code BOTH} — the card stays a real, exported catalog entry
     * (Brood War plan §3 Decision D2a), it's simply not offered under a Brood War ruleset once a
     * later milestone's deck assembly filters by this field.
     */
    static Set<String> techNamesRemovedUnderBroodWar(Race race) {
        return switch (race) {
            case ZERG -> Set.of("Metabolic Boost", "Improved Flyer Attack", "Dark Swarm", "Guardian Aspect");
            case TERRAN -> Set.of("Siege Mode", "Lockdown");
            case PROTOSS -> Set.of("Increased Reaver Capacity", "Summon Archon");
        };
    }
}
