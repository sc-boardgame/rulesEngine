package engine.catalog;

import static engine.catalog.AbilityFixtures.NO_ABILITIES;
import static engine.catalog.AbilityFixtures.abilities;
import static engine.catalog.AbilityFixtures.gain;
import static engine.catalog.AbilityFixtures.icons;
import static engine.catalog.AbilityFixtures.movesWorkerToUnavailablePool;
import static engine.catalog.AbilityFixtures.ownFrontLineIs;
import static engine.catalog.AbilityFixtures.ownSupportPresent;
import static engine.catalog.AbilityFixtures.scourge;
import static engine.catalog.AbilityFixtures.splash;
import static engine.catalog.AbilityFixtures.splashRestrictedIf;
import static engine.catalog.AbilityFixtures.vsOpposingType;
import static engine.catalog.CatalogFixtures.PROTOSS_ARCHON;
import static engine.catalog.CatalogFixtures.PROTOSS_CARRIER;
import static engine.catalog.CatalogFixtures.PROTOSS_CORSAIR;
import static engine.catalog.CatalogFixtures.PROTOSS_DARK_TEMPLAR;
import static engine.catalog.CatalogFixtures.PROTOSS_DRAGOON;
import static engine.catalog.CatalogFixtures.PROTOSS_REAVER;
import static engine.catalog.CatalogFixtures.PROTOSS_SCOUT;
import static engine.catalog.CatalogFixtures.PROTOSS_ZEALOT;
import static engine.catalog.CatalogFixtures.TERRAN_BATTLECRUISER;
import static engine.catalog.CatalogFixtures.TERRAN_FIREBAT;
import static engine.catalog.CatalogFixtures.TERRAN_GHOST;
import static engine.catalog.CatalogFixtures.TERRAN_GOLIATH;
import static engine.catalog.CatalogFixtures.TERRAN_MARINE;
import static engine.catalog.CatalogFixtures.TERRAN_SCIENCE_VESSEL;
import static engine.catalog.CatalogFixtures.TERRAN_SIEGE_TANK;
import static engine.catalog.CatalogFixtures.TERRAN_VALKYRIE;
import static engine.catalog.CatalogFixtures.TERRAN_VULTURE;
import static engine.catalog.CatalogFixtures.TERRAN_WRAITH;
import static engine.catalog.CatalogFixtures.ZERG_DEVOURER;
import static engine.catalog.CatalogFixtures.ZERG_GUARDIAN;
import static engine.catalog.CatalogFixtures.ZERG_HYDRALISK;
import static engine.catalog.CatalogFixtures.ZERG_INFESTED_TERRAN;
import static engine.catalog.CatalogFixtures.ZERG_LURKER;
import static engine.catalog.CatalogFixtures.ZERG_MUTALISK;
import static engine.catalog.CatalogFixtures.ZERG_SCOURGE;
import static engine.catalog.CatalogFixtures.ZERG_ULTRALISK;
import static engine.catalog.CatalogFixtures.ZERG_ZERGLING;

import engine.state.CardId;
import java.util.List;
import java.util.Set;
import org.pcollections.PVector;

/**
 * Every base-game race's real 18-card printed Combat deck ({@code
 * docs/data/*_combat_cards.ods}), {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}'s values and
 * {@code RuleId.BTL_BG_100}'s specialty support icon, transcribed from the user's own source
 * material.
 *
 * <p>Pulled out of {@link CatalogFixtures} (which used to hold combat-card printed text and
 * combat-card values as two separately-declared, index-aligned lists per race, joined only by
 * list position in a loop) — {@link CombatCardSpec} now carries a card's full printed content
 * (values, text, abilities) as one record per card, the same shape {@link TechCardFixtures}'s
 * {@code TechCardSpec} already used, so there is no second list a future edit can silently drift
 * out of alignment with.
 */
final class CombatCardFixtures {

    private CombatCardFixtures() {
    }

    /**
     * One printed Combat card's major/minor values, matching-unit icons, printed text, and
     * abilities, aligned index-for-index with printed card number — see {@link #toCombatCard}.
     * Split {@link Standard}/{@link Reinforcement} the same way {@link CardDef.CombatCard} itself
     * is, so a reinforcement's blank printed value columns never need a placeholder number.
     */
    sealed interface CombatCardSpec {
        record Standard(
                int majorAttack, int majorHealth, int minorAttack, int minorHealth, UnitIconSet matchingUnits,
                String cardText, PVector<Ability> abilities)
                implements CombatCardSpec {
        }

        record Reinforcement(
                UnitIconSet matchingUnits, boolean matchesSupportUnits, String cardText, PVector<Ability> abilities)
                implements CombatCardSpec {
        }
    }

    private static CombatCardSpec standard(
            int majorAttack, int majorHealth, int minorAttack, int minorHealth, String cardText,
            UnitDefId... matchingUnits) {
        return standard(majorAttack, majorHealth, minorAttack, minorHealth, cardText, NO_ABILITIES, matchingUnits);
    }

    private static CombatCardSpec standard(
            int majorAttack, int majorHealth, int minorAttack, int minorHealth, String cardText,
            PVector<Ability> abilities, UnitDefId... matchingUnits) {
        return new CombatCardSpec.Standard(
                majorAttack, majorHealth, minorAttack, minorHealth, icons(matchingUnits), cardText, abilities);
    }

    private static CombatCardSpec reinforcement(UnitIconSet matchingUnits, boolean matchesSupportUnits, String cardText) {
        return reinforcement(matchingUnits, matchesSupportUnits, cardText, NO_ABILITIES);
    }

    private static CombatCardSpec reinforcement(
            UnitIconSet matchingUnits, boolean matchesSupportUnits, String cardText, PVector<Ability> abilities) {
        return new CombatCardSpec.Reinforcement(matchingUnits, matchesSupportUnits, cardText, abilities);
    }

    private static CombatCardSpec reinforcement(
            String cardText, boolean matchesSupportUnits, PVector<Ability> abilities, UnitDefId... matchingUnits) {
        return reinforcement(icons(matchingUnits), matchesSupportUnits, cardText, abilities);
    }

    /** {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}, index 0 = printed card number 1. */
    private static final List<CombatCardSpec> PROTOSS_COMBAT_CARDS = List.of(
            standard(6, 7, 2, 5, "", PROTOSS_ZEALOT),
            standard(7, 5, 2, 5, "", PROTOSS_ZEALOT),
            standard(5, 6, 2, 5, "", PROTOSS_ZEALOT),
            standard(5, 7, 1, 6, "", PROTOSS_ZEALOT, PROTOSS_DRAGOON),
            standard(6, 6, 1, 6, "If your front-line unit is a Dragoon, gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, ownFrontLineIs(PROTOSS_DRAGOON), vsOpposingType(UnitType.FLYING))),
                    PROTOSS_ZEALOT, PROTOSS_DRAGOON),
            standard(8, 7, 3, 4, "", PROTOSS_SCOUT, PROTOSS_DRAGOON),
            standard(7, 7, 3, 4, "Gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), PROTOSS_SCOUT, PROTOSS_DRAGOON),
            standard(7, 8, 4, 3, "", PROTOSS_SCOUT),
            standard(7, 8, 4, 3, "Gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), PROTOSS_SCOUT),
            standard(7, 8, 3, 4, "", PROTOSS_CARRIER, PROTOSS_REAVER),
            standard(8, 8, 3, 4, "", PROTOSS_CARRIER, PROTOSS_REAVER),
            standard(8, 8, 2, 5, "Ground Splash Damage",
                    abilities(splash(SplashRestriction.GROUND)), PROTOSS_ARCHON, PROTOSS_REAVER),
            standard(9, 8, 5, 2, "Ground/Flying Splash Damage",
                    abilities(splash(SplashRestriction.GROUND_OR_FLYING)), PROTOSS_ARCHON),
            standard(9, 8, 5, 2, "If your front-line unit is an Archon, gain Ground/Flying Splash Damage.",
                    abilities(splash(SplashRestriction.GROUND_OR_FLYING, ownFrontLineIs(PROTOSS_ARCHON))),
                    PROTOSS_CARRIER, PROTOSS_ARCHON),
            standard(8, 9, 2, 5, "If your front-line unit is an Archon, gain Ground/Flying Splash Damage.",
                    abilities(splash(SplashRestriction.GROUND_OR_FLYING, ownFrontLineIs(PROTOSS_ARCHON))),
                    PROTOSS_CARRIER, PROTOSS_ARCHON),
            standard(7, 7, 3, 4, "Ground Splash Damage",
                    abilities(splash(SplashRestriction.GROUND)), PROTOSS_REAVER),
            reinforcement(UnitIconSet.any(), false, "Gain +1 health.", abilities(gain(0, 1))),
            reinforcement(UnitIconSet.any(), false, "Gain +1 health.", abilities(gain(0, 1)))
    );

    /** {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}, index 0 = printed card number 1. */
    private static final List<CombatCardSpec> TERRAN_COMBAT_CARDS = List.of(
            standard(6, 4, 2, 5, "", TERRAN_MARINE, TERRAN_GHOST, TERRAN_FIREBAT),
            standard(5, 4, 2, 5, "Gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), TERRAN_MARINE, TERRAN_GHOST),
            standard(5, 5, 2, 5, "Gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), TERRAN_MARINE, TERRAN_GHOST),
            standard(6, 6, 3, 4,
                    "Ground Splash Damage This splash damage can only destroy a Marine, Zealot, or Zergling unit.",
                    abilities(splash(SplashRestriction.GROUND, TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING)),
                    TERRAN_FIREBAT, TERRAN_MARINE),
            standard(5, 5, 3, 4, "", TERRAN_FIREBAT, TERRAN_MARINE),
            standard(6, 5, 4, 3,
                    "Ground Splash Damage This splash damage can only destroy a Marine, Zealot, or Zergling unit.",
                    abilities(splash(SplashRestriction.GROUND, TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING)),
                    TERRAN_VULTURE, TERRAN_FIREBAT),
            standard(6, 6, 4, 3, "", TERRAN_VULTURE, TERRAN_FIREBAT),
            standard(5, 6, 3, 4, "", TERRAN_VULTURE, TERRAN_GHOST),
            standard(6, 7, 3, 4, "If your front-line unit is a Goliath, gain +2 attack vs. a flying unit.",
                    abilities(gain(2, 0, ownFrontLineIs(TERRAN_GOLIATH), vsOpposingType(UnitType.FLYING))),
                    TERRAN_GOLIATH, TERRAN_WRAITH),
            standard(6, 7, 3, 4, "Gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), TERRAN_GOLIATH, TERRAN_WRAITH),
            standard(7, 7, 4, 3, "If your front-line unit is a Battlecruiser, gain +1 health.",
                    abilities(gain(0, 1, ownFrontLineIs(TERRAN_BATTLECRUISER))), TERRAN_BATTLECRUISER, TERRAN_WRAITH),
            standard(7, 8, 4, 3, "If your front-line unit is a Battlecruiser, gain +1 health and +1 attack.",
                    abilities(gain(1, 1, ownFrontLineIs(TERRAN_BATTLECRUISER))), TERRAN_BATTLECRUISER, TERRAN_WRAITH),
            standard(7, 8, 5, 2, "If your front-line unit is a Battlecruiser, gain +1 attack.",
                    abilities(gain(1, 0, ownFrontLineIs(TERRAN_BATTLECRUISER))), TERRAN_BATTLECRUISER, TERRAN_SIEGE_TANK),
            standard(8, 8, 5, 2, "If your front-line unit is a Battlecruiser, gain +1 attack.",
                    abilities(gain(1, 0, ownFrontLineIs(TERRAN_BATTLECRUISER))), TERRAN_BATTLECRUISER, TERRAN_SIEGE_TANK),
            standard(7, 7, 2, 5, "If your front-line unit is a Goliath, gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, ownFrontLineIs(TERRAN_GOLIATH), vsOpposingType(UnitType.FLYING))),
                    TERRAN_VULTURE, TERRAN_GOLIATH, TERRAN_SIEGE_TANK),
            standard(7, 8, 2, 5, "If your front-line unit is a Siege Tank, gain +1 attack.",
                    abilities(gain(1, 0, ownFrontLineIs(TERRAN_SIEGE_TANK))), TERRAN_GOLIATH, TERRAN_SIEGE_TANK),
            // RuleId.KEY_BG_290: "if able, move one worker from your Worker Pool to your Unavailable Pool."
            reinforcement("Gain +1 health and, if able, move one worker from your Worker Pool to your Unavailable Pool.",
                    false, abilities(gain(0, 1), movesWorkerToUnavailablePool()),
                    TERRAN_BATTLECRUISER, TERRAN_WRAITH, TERRAN_SCIENCE_VESSEL, TERRAN_VULTURE, TERRAN_SIEGE_TANK, TERRAN_GOLIATH),
            reinforcement("Gain +1 health and, if able, move one worker from your Worker Pool to your Unavailable Pool.",
                    false, abilities(gain(0, 1), movesWorkerToUnavailablePool()),
                    TERRAN_BATTLECRUISER, TERRAN_WRAITH, TERRAN_SCIENCE_VESSEL, TERRAN_VULTURE, TERRAN_SIEGE_TANK, TERRAN_GOLIATH)
    );

    /** {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}, index 0 = printed card number 1. */
    private static final List<CombatCardSpec> ZERG_COMBAT_CARDS = List.of(
            standard(4, 5, 4, 3, "", ZERG_ZERGLING),
            standard(5, 4, 4, 3, "", ZERG_ZERGLING),
            standard(6, 3, 4, 3, "", ZERG_ZERGLING),
            standard(5, 5, 1, 6, "", ZERG_ZERGLING, ZERG_HYDRALISK),
            standard(5, 6, 1, 6, "If your front-line unit is a Hydralisk, gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, ownFrontLineIs(ZERG_HYDRALISK), vsOpposingType(UnitType.FLYING))),
                    ZERG_ZERGLING, ZERG_HYDRALISK),
            standard(6, 6, 2, 5, "Gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), ZERG_HYDRALISK),
            standard(8, 7, 3, 4, "If your front-line unit is an Ultralisk, gain +1 health.",
                    abilities(gain(0, 1, ownFrontLineIs(ZERG_ULTRALISK))), ZERG_ULTRALISK, ZERG_GUARDIAN),
            standard(7, 8, 3, 4, "", ZERG_ULTRALISK, ZERG_GUARDIAN),
            standard(8, 8, 5, 2, "If your front-line unit is an Ultralisk, gain +1 health.",
                    abilities(gain(0, 1, ownFrontLineIs(ZERG_ULTRALISK))), ZERG_ULTRALISK, ZERG_GUARDIAN),
            standard(0, 8, 5, 2,
                    "End of the Destroy Units Step: If your front-line unit was not destroyed, destroy it. If this "
                            + "happens, and your opponent's front-line unit is flying, it is also destroyed. This does not "
                            + "trigger any Splash Damage abilities.",
                    abilities(scourge()), ZERG_SCOURGE),
            standard(0, 8, 5, 2,
                    "End of the Destroy Units Step: If your front-line unit was not destroyed, destroy it. If this "
                            + "happens, and your opponent's front-line unit is flying, it is also destroyed. This does not "
                            + "trigger any Splash Damage abilities.",
                    abilities(scourge()), ZERG_SCOURGE),
            standard(0, 9, 5, 2,
                    "End of the Destroy Units Step: If your front-line unit was not destroyed, destroy it. If this "
                            + "happens, and your opponent's front-line unit is flying, it is also destroyed. This does not "
                            + "trigger any Splash Damage abilities.",
                    abilities(scourge()), ZERG_SCOURGE),
            standard(7, 6, 2, 5, "", ZERG_MUTALISK, ZERG_HYDRALISK),
            standard(7, 8, 3, 4,
                    "Ground Splash Damage This splash damage can only destroy a Marine, Zealot, or Zergling unit.",
                    abilities(splash(SplashRestriction.GROUND, TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING)),
                    ZERG_MUTALISK),
            standard(7, 7, 3, 4,
                    "Ground Splash Damage This splash damage can only destroy a Marine, Zealot, or Zergling unit.",
                    abilities(splash(SplashRestriction.GROUND, TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING)),
                    ZERG_MUTALISK),
            standard(8, 7, 3, 4,
                    "Ground Splash Damage This splash damage can only destroy a Marine, Zealot, or Zergling unit.",
                    abilities(splash(SplashRestriction.GROUND, TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING)),
                    ZERG_MUTALISK),
            reinforcement(UnitIconSet.any(), false,
                    "Gain +1 attack if you have at least one supporting unit in this skirmish.",
                    abilities(gain(1, 0, ownSupportPresent()))),
            reinforcement(UnitIconSet.any(), false,
                    "Gain +1 attack if you have at least one supporting unit in this skirmish.",
                    abilities(gain(1, 0, ownSupportPresent())))
    );

    /** {@link #COMBAT_CARDS_PER_RACE}-long, index 0 = printed card number 1 — see {@link #toCombatCard}. */
    static List<CombatCardSpec> combatCardSpecs(Race race) {
        return switch (race) {
            case ZERG -> ZERG_COMBAT_CARDS;
            case TERRAN -> TERRAN_COMBAT_CARDS;
            case PROTOSS -> PROTOSS_COMBAT_CARDS;
        };
    }

    /**
     * A Brood War Combat card's own printed number, paired with its spec (`docs/brood-war-plan.md`
     * BW9.1). Unlike {@link #combatCardSpecs}'s base-game lists — where printed number is always
     * list position + 1 — Brood War's per-race replacement/addition set is non-contiguous within
     * {@code docs/data/bw_combat_cards.ods} (e.g. Zerg replaces printed 6/10/11/12/14 and adds new
     * 19/20), so the printed number can't be recovered from list position alone and must be carried
     * as data.
     */
    record BroodWarCombatCardEntry(int printedNumber, CombatCardSpec spec) {
    }

    private static BroodWarCombatCardEntry bw(int printedNumber, CombatCardSpec spec) {
        return new BroodWarCombatCardEntry(printedNumber, spec);
    }

    /**
     * {@code docs/data/bw_combat_cards.ods}, Zerg rows (`SET-BW-006`). Every one of the 19 Brood
     * War Combat card designs is expressible on the existing base-game {@link Ability}/{@link
     * GainCondition} vocabulary — no new mechanic (BW9 plan §1.1). Printed 10/11/12 carry no text:
     * their base-game replacements were the three {@code Ability.Scourge} carriers, and Brood War
     * moves that trait onto the Scourge <em>unit</em> itself as {@code KEY-BW-280} Sacrifice
     * (already an overlay entry in {@code CatalogFixtures#broodWarUnitOverlays}), so these three
     * print ordinary values and nothing else.
     */
    private static final List<BroodWarCombatCardEntry> BROOD_WAR_ZERG_COMBAT_CARDS = List.of(
            bw(6, standard(6, 6, 2, 5,
                    "Gain +1 attack vs. a flying unit. If your front-line unit is a Lurker, gain Ground Splash Damage.",
                    abilities(gain(1, 0, vsOpposingType(UnitType.FLYING)),
                            splash(SplashRestriction.GROUND, ownFrontLineIs(ZERG_LURKER))),
                    ZERG_HYDRALISK, ZERG_LURKER)),
            bw(10, standard(7, 5, 5, 2, "", ZERG_SCOURGE, ZERG_INFESTED_TERRAN)),
            bw(11, standard(8, 6, 5, 2, "", ZERG_SCOURGE, ZERG_INFESTED_TERRAN)),
            bw(12, standard(9, 6, 5, 2, "", ZERG_SCOURGE, ZERG_INFESTED_TERRAN)),
            bw(14, standard(7, 8, 3, 4,
                    "If your front-line unit is a Mutalisk, gain Ground Splash Damage. This splash damage can only "
                            + "destroy a Marine, Zealot, or Zergling unit. If your front-line unit is a Devourer, gain "
                            + "+1 attack.",
                    abilities(
                            splashRestrictedIf(SplashRestriction.GROUND, icons(TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING),
                                    ownFrontLineIs(ZERG_MUTALISK)),
                            gain(1, 0, ownFrontLineIs(ZERG_DEVOURER))),
                    ZERG_MUTALISK, ZERG_DEVOURER)),
            bw(19, standard(8, 7, 3, 4,
                    "If your front-line unit is a Lurker, gain Ground Splash Damage. If your front-line unit is a "
                            + "Devourer, gain +1 health.",
                    abilities(splash(SplashRestriction.GROUND, ownFrontLineIs(ZERG_LURKER)),
                            gain(0, 1, ownFrontLineIs(ZERG_DEVOURER))),
                    ZERG_LURKER, ZERG_DEVOURER)),
            bw(20, standard(7, 7, 3, 4,
                    "If your front-line unit is a Lurker, gain Ground Splash Damage. If your front-line unit is a "
                            + "Devourer, gain +2 health.",
                    abilities(splash(SplashRestriction.GROUND, ownFrontLineIs(ZERG_LURKER)),
                            gain(0, 2, ownFrontLineIs(ZERG_DEVOURER))),
                    ZERG_LURKER, ZERG_DEVOURER))
    );

    /** {@code docs/data/bw_combat_cards.ods}, Terran rows (`SET-BW-006`) — see {@link #BROOD_WAR_ZERG_COMBAT_CARDS}. */
    private static final List<BroodWarCombatCardEntry> BROOD_WAR_TERRAN_COMBAT_CARDS = List.of(
            bw(4, standard(6, 6, 3, 4,
                    "If your front-line unit is a Firebat, gain Ground Splash Damage. This splash damage can only "
                            + "destroy a Marine, Zealot, or Zergling unit.",
                    abilities(splashRestrictedIf(SplashRestriction.GROUND, icons(TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING),
                            ownFrontLineIs(TERRAN_FIREBAT))),
                    TERRAN_FIREBAT, TERRAN_MARINE)),
            bw(5, standard(5, 5, 3, 4,
                    "If your front-line unit is a Firebat, gain +1 attack and Ground Splash Damage. This splash "
                            + "damage can only destroy a Marine, Zealot, or Zergling unit.",
                    abilities(
                            gain(1, 0, ownFrontLineIs(TERRAN_FIREBAT)),
                            splashRestrictedIf(SplashRestriction.GROUND, icons(TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING),
                                    ownFrontLineIs(TERRAN_FIREBAT))),
                    TERRAN_FIREBAT, TERRAN_MARINE)),
            bw(15, standard(7, 7, 2, 5, "If your front-line unit is a Siege Tank, gain +1 health.",
                    abilities(gain(0, 1, ownFrontLineIs(TERRAN_SIEGE_TANK))),
                    TERRAN_VULTURE, TERRAN_VALKYRIE, TERRAN_SIEGE_TANK)),
            // RuleId.KEY_BG_290: "if able, move one worker from your Worker Pool to your Unavailable Pool."
            bw(17, reinforcement(
                    "Gain +1 health and, if able, move one worker from your Worker Pool to your Unavailable Pool.",
                    false, abilities(gain(0, 1), movesWorkerToUnavailablePool()),
                    TERRAN_BATTLECRUISER, TERRAN_WRAITH, TERRAN_VALKYRIE, TERRAN_VULTURE, TERRAN_SIEGE_TANK, TERRAN_GOLIATH)),
            bw(18, reinforcement(
                    "Gain +1 health and, if able, move one worker from your Worker Pool to your Unavailable Pool.",
                    false, abilities(gain(0, 1), movesWorkerToUnavailablePool()),
                    TERRAN_BATTLECRUISER, TERRAN_WRAITH, TERRAN_VALKYRIE, TERRAN_VULTURE, TERRAN_SIEGE_TANK, TERRAN_GOLIATH)),
            bw(19, standard(6, 7, 1, 6,
                    "Gain +2 attack vs. a flying unit. If your front-line unit is a Valkyrie, gain Flying Splash Damage.",
                    abilities(gain(2, 0, vsOpposingType(UnitType.FLYING)),
                            splash(SplashRestriction.FLYING, ownFrontLineIs(TERRAN_VALKYRIE))),
                    TERRAN_GOLIATH, TERRAN_VALKYRIE)),
            bw(20, standard(9, 6, 6, 1, "Flying Splash Damage",
                    abilities(splash(SplashRestriction.FLYING)), TERRAN_VALKYRIE))
    );

    /** {@code docs/data/bw_combat_cards.ods}, Protoss rows (`SET-BW-006`) — see {@link #BROOD_WAR_ZERG_COMBAT_CARDS}. */
    private static final List<BroodWarCombatCardEntry> BROOD_WAR_PROTOSS_COMBAT_CARDS = List.of(
            bw(1, standard(6, 7, 2, 5, "If your front-line unit is a Dark Templar, gain +1 attack.",
                    abilities(gain(1, 0, ownFrontLineIs(PROTOSS_DARK_TEMPLAR))),
                    PROTOSS_ZEALOT, PROTOSS_DARK_TEMPLAR)),
            bw(2, standard(7, 5, 2, 5,
                    "If your front-line unit is a Corsair, gain +2 health. If your front-line unit is a Dark "
                            + "Templar, gain +1 attack and +2 health.",
                    abilities(gain(0, 2, ownFrontLineIs(PROTOSS_CORSAIR)), gain(1, 2, ownFrontLineIs(PROTOSS_DARK_TEMPLAR))),
                    PROTOSS_ZEALOT, PROTOSS_CORSAIR, PROTOSS_DARK_TEMPLAR)),
            bw(9, standard(7, 8, 4, 3, "Gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))),
                    PROTOSS_SCOUT, PROTOSS_CORSAIR)),
            bw(19, reinforcement(UnitIconSet.any(), false, "Gain +1 health.", abilities(gain(0, 1)))),
            bw(20, standard(7, 6, 3, 4, "If your front-line unit is a Corsair, gain +1 attack vs. a flying unit.",
                    abilities(gain(1, 0, ownFrontLineIs(PROTOSS_CORSAIR), vsOpposingType(UnitType.FLYING))),
                    PROTOSS_CORSAIR, PROTOSS_DARK_TEMPLAR))
    );

    /**
     * {@link #BROOD_WAR_ZERG_COMBAT_CARDS}/{@link #BROOD_WAR_TERRAN_COMBAT_CARDS}/
     * {@link #BROOD_WAR_PROTOSS_COMBAT_CARDS}, in ascending printed-number order — mirrors {@link
     * #combatCardSpecs(Race)} but returns {@link BroodWarCombatCardEntry} rather than a bare {@link
     * CombatCardSpec} list since printed number isn't derivable from position (see that record's
     * own Javadoc). Not yet wired into any faction's deck — {@code SET-BW-006}'s ruleset-aware deck
     * assembly is `docs/plans/bw9-combat-technology-cards-plan.md` BW9.2's job.
     */
    static List<BroodWarCombatCardEntry> broodWarCombatCardSpecs(Race race) {
        return switch (race) {
            case ZERG -> BROOD_WAR_ZERG_COMBAT_CARDS;
            case TERRAN -> BROOD_WAR_TERRAN_COMBAT_CARDS;
            case PROTOSS -> BROOD_WAR_PROTOSS_COMBAT_CARDS;
        };
    }

    /**
     * {@code SET-BW-006}'s "18 cards" note confirms the real base-game printed Combat card count,
     * shared identically by both factions of a race — comfortably above Terran's eight-card
     * starting hand ({@code REGR-BG-180}), so every race's {@code SetupStep.DRAW_STARTING_HANDS}
     * draw leaves cards behind in the draw pile.
     */
    static final int COMBAT_CARDS_PER_RACE = 18;

    static String raceDisplayName(Race race) {
        return switch (race) {
            case ZERG -> "Zerg";
            case TERRAN -> "Terran";
            case PROTOSS -> "Protoss";
        };
    }

    static CardDef.CombatCard toCombatCard(CardId id, String printedName, CombatCardSpec spec) {
        return toCombatCard(id, printedName, spec, ComponentAvailability.BOTH);
    }

    static CardDef.CombatCard toCombatCard(
            CardId id, String printedName, CombatCardSpec spec, ComponentAvailability availability) {
        return switch (spec) {
            case CombatCardSpec.Standard s -> new CardDef.CombatCard.Standard(
                    id, printedName, s.majorAttack(), s.majorHealth(), s.minorAttack(), s.minorHealth(),
                    s.matchingUnits(), s.cardText(), s.abilities(), availability);
            case CombatCardSpec.Reinforcement r -> new CardDef.CombatCard.Reinforcement(
                    id, printedName, r.matchingUnits(), r.matchesSupportUnits(), r.cardText(), r.abilities(),
                    availability);
        };
    }

    /**
     * {@code SET-BW-006}'s revision list (component data, see {@code docs/rules.md}'s own note
     * under {@code SET-BW-065}): the 0-based {@link #combatCardSpecs} indices of every core Combat
     * card Brood War removes and replaces, per race (Terran Combat 4/5/15/17/18; Zerg Combat
     * 6/10/11/12/14; Protoss Combat 1/2/9) — an index-based lookup rather than a name-based one
     * since these cards, unlike Technology cards, print no name of their own beyond "Combat N".
     * Consulted by {@code CatalogFixtures#factionDecks} the same way {@code
     * TechCardFixtures#techNamesRemovedUnderBroodWar} is — see that method's own Javadoc for why
     * marking rather than removing the entry is correct.
     */
    static Set<Integer> combatCardIndexesRemovedUnderBroodWar(Race race) {
        return switch (race) {
            case ZERG -> Set.of(5, 9, 10, 11, 13);
            case TERRAN -> Set.of(3, 4, 14, 16, 17);
            case PROTOSS -> Set.of(0, 1, 8);
        };
    }
}
