package engine.catalog;

import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.ModuleType;
import engine.state.OrderType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The fixture catalog used throughout the engine: real printed StarCraft board game numbers, not
 * placeholders, for every unit/building/worker/transport/base/module cost. {@link #planets()}/
 * {@link #resourceCards()} are the real base-game galaxy data — every planet the physical game's
 * galaxy tiles supply, transcribed from the user's own source material. {@link
 * #eventDeckRemovalCounts()} is real rules text too ({@code SET-BG-060}'s printed 2–5-player
 * table), already fully specified in {@code docs/rules.md}. {@link #factionCardPool()}, {@link
 * #startingUnits()}/{@link #startingWorkers()}/{@link #startingTransports()} ({@code
 * docs/data/factions.ods}), and every Combat/Technology/Event card's content are real component
 * data too, transcribed from the user's own source material rather than researched from memory.
 *
 * <p>This class is the {@link Catalog}'s public ID vocabulary (every {@code UnitDefId}/
 * {@code BuildingDefId}/{@code PlanetDefId} constant callers reference by name) plus the
 * orchestrator that assembles {@link #m1Stub()} out of one fixture class per card/data family:
 * {@link CombatCardFixtures} (Combat decks), {@link TechCardFixtures} (Technology decks),
 * {@link EventCardFixtures} (the Event deck), {@link GalaxyFixtures} (planets/resources), and
 * {@link AbilityFixtures} (the shared {@link Ability}/{@link GainCondition} authoring DSL those
 * three card families and {@link #modules()} all draw on). Splitting it this way replaced an
 * earlier design where a race's Combat card printed text and its Combat card values lived in two
 * separately-declared lists, joined only by matching list index in a loop — a card's full content
 * (values, text, abilities) now lives in exactly one record, in exactly one file per family,
 * instead of needing two lists in two places to stay in sync by hand.
 */
public final class CatalogFixtures {

    // -- Zerg units --
    public static final UnitDefId ZERG_ZERGLING = new UnitDefId("zerg_zergling");
    public static final UnitDefId ZERG_HYDRALISK = new UnitDefId("zerg_hydralisk");
    public static final UnitDefId ZERG_ULTRALISK = new UnitDefId("zerg_ultralisk");
    public static final UnitDefId ZERG_QUEEN = new UnitDefId("zerg_queen");
    public static final UnitDefId ZERG_DEFILER = new UnitDefId("zerg_defiler");
    public static final UnitDefId ZERG_SCOURGE = new UnitDefId("zerg_scourge");
    public static final UnitDefId ZERG_MUTALISK = new UnitDefId("zerg_mutalisk");
    public static final UnitDefId ZERG_GUARDIAN = new UnitDefId("zerg_guardian");

    // -- Terran units --
    public static final UnitDefId TERRAN_MARINE = new UnitDefId("terran_marine");
    public static final UnitDefId TERRAN_FIREBAT = new UnitDefId("terran_firebat");
    public static final UnitDefId TERRAN_GHOST = new UnitDefId("terran_ghost");
    public static final UnitDefId TERRAN_VULTURE = new UnitDefId("terran_vulture");
    public static final UnitDefId TERRAN_GOLIATH = new UnitDefId("terran_goliath");
    public static final UnitDefId TERRAN_SIEGE_TANK = new UnitDefId("terran_siege_tank");
    public static final UnitDefId TERRAN_WRAITH = new UnitDefId("terran_wraith");
    public static final UnitDefId TERRAN_SCIENCE_VESSEL = new UnitDefId("terran_science_vessel");
    public static final UnitDefId TERRAN_BATTLECRUISER = new UnitDefId("terran_battlecruiser");

    // -- Protoss units --
    public static final UnitDefId PROTOSS_ZEALOT = new UnitDefId("protoss_zealot");
    public static final UnitDefId PROTOSS_DRAGOON = new UnitDefId("protoss_dragoon");
    public static final UnitDefId PROTOSS_HIGH_TEMPLAR = new UnitDefId("protoss_high_templar");
    public static final UnitDefId PROTOSS_REAVER = new UnitDefId("protoss_reaver");
    public static final UnitDefId PROTOSS_SCOUT = new UnitDefId("protoss_scout");
    public static final UnitDefId PROTOSS_ARBITER = new UnitDefId("protoss_arbiter");
    public static final UnitDefId PROTOSS_CARRIER = new UnitDefId("protoss_carrier");
    public static final UnitDefId PROTOSS_ARCHON = new UnitDefId("protoss_archon");

    // -- Brood War units (docs/data/bw_units.csv) --
    public static final UnitDefId ZERG_LURKER = new UnitDefId("zerg_lurker");
    public static final UnitDefId ZERG_INFESTED_TERRAN = new UnitDefId("zerg_infested_terran");
    public static final UnitDefId ZERG_DEVOURER = new UnitDefId("zerg_devourer");
    public static final UnitDefId TERRAN_MEDIC = new UnitDefId("terran_medic");
    public static final UnitDefId TERRAN_VALKYRIE = new UnitDefId("terran_valkyrie");
    public static final UnitDefId PROTOSS_DARK_TEMPLAR = new UnitDefId("protoss_dark_templar");
    public static final UnitDefId PROTOSS_CORSAIR = new UnitDefId("protoss_corsair");
    public static final UnitDefId PROTOSS_DARK_ARCHON = new UnitDefId("protoss_dark_archon");

    // -- Zerg buildings --
    public static final BuildingDefId ZERG_SPAWNING_POOL_1 = new BuildingDefId("zerg_spawning_pool_1");
    public static final BuildingDefId ZERG_SPAWNING_POOL_2 = new BuildingDefId("zerg_spawning_pool_2");
    public static final BuildingDefId ZERG_SPAWNING_POOL_3 = new BuildingDefId("zerg_spawning_pool_3");
    public static final BuildingDefId ZERG_QUEENS_NEST_1 = new BuildingDefId("zerg_queens_nest_1");
    public static final BuildingDefId ZERG_QUEENS_NEST_2 = new BuildingDefId("zerg_queens_nest_2");
    public static final BuildingDefId ZERG_SPIRE_1 = new BuildingDefId("zerg_spire_1");
    public static final BuildingDefId ZERG_SPIRE_2 = new BuildingDefId("zerg_spire_2");

    // -- Terran buildings --
    public static final BuildingDefId TERRAN_BARRACKS_1 = new BuildingDefId("terran_barracks_1");
    public static final BuildingDefId TERRAN_BARRACKS_2 = new BuildingDefId("terran_barracks_2");
    public static final BuildingDefId TERRAN_BARRACKS_3 = new BuildingDefId("terran_barracks_3");
    public static final BuildingDefId TERRAN_FACTORY_1 = new BuildingDefId("terran_factory_1");
    public static final BuildingDefId TERRAN_FACTORY_2 = new BuildingDefId("terran_factory_2");
    public static final BuildingDefId TERRAN_FACTORY_3 = new BuildingDefId("terran_factory_3");
    public static final BuildingDefId TERRAN_STARPORT_1 = new BuildingDefId("terran_starport_1");
    public static final BuildingDefId TERRAN_STARPORT_2 = new BuildingDefId("terran_starport_2");
    public static final BuildingDefId TERRAN_STARPORT_3 = new BuildingDefId("terran_starport_3");

    // -- Protoss buildings --
    public static final BuildingDefId PROTOSS_GATEWAY_1 = new BuildingDefId("protoss_gateway_1");
    public static final BuildingDefId PROTOSS_GATEWAY_2 = new BuildingDefId("protoss_gateway_2");
    public static final BuildingDefId PROTOSS_GATEWAY_3 = new BuildingDefId("protoss_gateway_3");
    // Renamed from the base game's own mistranscribed "Robotics Bay" (docs/rules.md's base-game
    // reference table prints "Robotics Facility") once Brood War's own, genuinely different,
    // two-level "Robotics Bay" (BLG-BW-097) needed the real name for its own building family on
    // the same track.
    public static final BuildingDefId PROTOSS_ROBOTICS_FACILITY_1 = new BuildingDefId("protoss_robotics_facility_1");
    public static final BuildingDefId PROTOSS_STARGATE_1 = new BuildingDefId("protoss_stargate_1");
    public static final BuildingDefId PROTOSS_STARGATE_2 = new BuildingDefId("protoss_stargate_2");
    public static final BuildingDefId PROTOSS_STARGATE_3 = new BuildingDefId("protoss_stargate_3");

    // -- Brood War buildings (docs/data/bw_buildings.ods): replacement levels for building
    // families Brood War's own revision list removes (SET-BW-007) and one wholly new family
    // (Protoss Robotics Bay, BLG-BW-097) --
    public static final BuildingDefId TERRAN_BARRACKS_2_BW = new BuildingDefId("terran_barracks_2_bw");
    public static final BuildingDefId TERRAN_BARRACKS_3_BW = new BuildingDefId("terran_barracks_3_bw");
    public static final BuildingDefId TERRAN_STARPORT_2_BW = new BuildingDefId("terran_starport_2_bw");
    public static final BuildingDefId TERRAN_STARPORT_3_BW = new BuildingDefId("terran_starport_3_bw");
    public static final BuildingDefId PROTOSS_GATEWAY_2_BW = new BuildingDefId("protoss_gateway_2_bw");
    public static final BuildingDefId PROTOSS_GATEWAY_3_BW = new BuildingDefId("protoss_gateway_3_bw");
    public static final BuildingDefId PROTOSS_ROBOTICS_BAY_1 = new BuildingDefId("protoss_robotics_bay_1");
    public static final BuildingDefId PROTOSS_ROBOTICS_BAY_2 = new BuildingDefId("protoss_robotics_bay_2");

    // -- Planets (real base-game galaxy tiles, supplied by the user) --
    public static final PlanetDefId ABADDON = new PlanetDefId("abaddon");
    public static final PlanetDefId ANTIGA_PRIME = new PlanetDefId("antiga_prime");
    public static final PlanetDefId BHEKAR_RO = new PlanetDefId("bhekar_ro");
    public static final PlanetDefId BRAKEN = new PlanetDefId("braken");
    public static final PlanetDefId CHAU_SARA = new PlanetDefId("chau_sara");
    public static final PlanetDefId DYLAR_IV = new PlanetDefId("dylar_iv");
    public static final PlanetDefId HALCYON = new PlanetDefId("halcyon");
    public static final PlanetDefId HELIOS = new PlanetDefId("helios");
    public static final PlanetDefId PRIDEWATER = new PlanetDefId("pridewater");
    public static final PlanetDefId TARSONIS = new PlanetDefId("tarsonis");
    public static final PlanetDefId TORUS = new PlanetDefId("torus");
    public static final PlanetDefId VYCTOR_V = new PlanetDefId("vyctor_v");

    // -- Brood War planets (docs/data/bw_planets.csv) --
    public static final PlanetDefId AVERNUS_STATION = new PlanetDefId("avernus_station");
    public static final PlanetDefId EREBUS_STATION = new PlanetDefId("erebus_station");
    public static final PlanetDefId GEHENNA_STATION = new PlanetDefId("gehenna_station");
    public static final PlanetDefId HYDRAX = new PlanetDefId("hydrax");
    public static final PlanetDefId MORIA = new PlanetDefId("moria");
    public static final PlanetDefId PALADINO_BELT = new PlanetDefId("paladino_belt");

    /** {@code INST-BW-050}: the Infested Command Center — a real physical component independent of any card. */
    public static final InstallationDefId INFESTED_COMMAND_CENTER = new InstallationDefId("infested_command_center");
    /** {@code INST-BW-040} (BW4.4): The Overmind's own installation — one-per-card by construction. */
    public static final InstallationDefId OVERMIND_TOKEN = new InstallationDefId("overmind_token");
    /** {@code INST-BW-040} (BW4.4): Warp Gate's own installation — one-per-card by construction. */
    public static final InstallationDefId WARP_GATE_TOKEN = new InstallationDefId("warp_gate_token");

    public static final CardId COMBAT_CARD_1 = new CardId(1);
    public static final CardId TECH_CARD_1 = new CardId(2);

    // -- Brood War Finding F4's three tech-required-unit unlock carriers (docs/data/bw_tech_cards.ods)
    // — catalog data only in this milestone (BW1); not wired into any faction's playable pool yet
    // (SET-BW-006's deck assembly is BW3's job), so given ids well outside the generated range
    // rather than folded into factionDecks(), mirroring BattleDeciderTest's own out-of-band test
    // card id convention. --
    public static final CardId BW_TECH_LURKER_ASPECT = new CardId(9101);
    public static final CardId BW_TECH_GUARDIAN_AND_DEVOURER_ASPECT = new CardId(9102);
    public static final CardId BW_TECH_SUMMON_ARCHON_AND_DARK_ARCHON = new CardId(9103);

    /** {@code RuleId.PLAN_BG_010}: four orders per player per round, constant across BG/BW. */
    public static final int ORDERS_PER_ROUND = 4;

    /** {@code DEF-BW-040}: the printed physical guard-token supply, shared across every player. */
    public static final int GUARD_TOKEN_COMPONENT_LIMIT = 12;

    private CatalogFixtures() {
    }

    /**
     * A catalog covering one card of each {@link CardDef} kind, the real 12-planet base-game
     * galaxy, plus the real base-game unit/building/worker/transport/base/module cost tables.
     */
    public static Catalog m1Stub() {
        return new Catalog(
                cards(),
                units(),
                GalaxyFixtures.planets(),
                buildings(),
                workers(),
                transports(),
                bases(),
                modules(),
                GalaxyFixtures.resourceCards(),
                GalaxyFixtures.permanentResources(),
                EventCardFixtures.eventCards(),
                ORDERS_PER_ROUND,
                factionCardPool(),
                GalaxyFixtures.eventDeckRemovalCounts(),
                specialVictoryObjectives(),
                factionSheets(),
                broodWarFactionSheets(),
                broodWarUnitOverlays(),
                installations(),
                LeadershipCardFixtures.leadershipCards(),
                GUARD_TOKEN_COMPONENT_LIMIT
        );
    }

    /**
     * {@link #COMBAT_CARD_1}/{@link #TECH_CARD_1} plus every faction's own real deck
     * ({@link #factionDecks()}) — the one master registry every {@code CardId} in the catalog
     * resolves against.
     */
    private static Map<CardId, CardDef> cards() {
        Map<CardId, CardDef> all = new LinkedHashMap<>();
        all.put(COMBAT_CARD_1, new CardDef.CombatCard.Standard(
                COMBAT_CARD_1, "Assault", 1, 1, 1, 1, UnitIconSet.any(), ""));
        all.put(TECH_CARD_1, new CardDef.TechnologyCard(
                TECH_CARD_1, "Battlecruiser", "Battlecruiser", new Cost(2, 2),
                new TechnologyOutcome.JoinsCombatDeckAsStandard(1, 1, 1, 1, UnitIconSet.any()), ""));
        for (PVector<CardDef> deck : factionDecks().values()) {
            for (CardDef def : deck) {
                all.put(def.id(), def);
            }
        }
        for (CardDef def : broodWarTechRequiredUnitUnlockCards()) {
            all.put(def.id(), def);
        }
        return all;
    }

    /**
     * Brood War Finding F4's three replacement tech-required-unit unlock carriers — the
     * {@code BLG-BG-070}…{@code 090} carriers Summon Archon/Guardian Aspect leave behind once
     * {@code SET-BW-006} removes them. {@code TechnologyOutcome.PermanentPlayAreaEffect.unlock}'s
     * own BW1 pluralization (Finding F4) is what lets two of these three unlock <em>two</em> units
     * off one card, each with its own cost/destroy-cost. {@code BROOD_WAR_ONLY}: real catalog data,
     * but deliberately not wired into any faction's {@link #factionDecks()}/{@link
     * #factionCardPool()} yet — {@code SET-BW-006}'s actual ruleset-aware deck assembly is BW3's
     * job, and Brood War's other 16 Combat/16 remaining Technology card designs are BW9's (the
     * milestone that authors their {@link Ability} content) — so adding these three into a
     * playable pool now, alone, would misrepresent both a Zerg's and a Protoss's real 20-card Brood
     * War deck.
     */
    private static PVector<CardDef> broodWarTechRequiredUnitUnlockCards() {
        return TreePVector.<CardDef>empty()
                .plus(new CardDef.TechnologyCard(
                        BW_TECH_LURKER_ASPECT, "Lurker Aspect", "Lurker Aspect", new Cost(0, 1),
                        new TechnologyOutcome.PermanentPlayAreaEffect(
                                TreePVector.empty(),
                                // Lurker's own printed build cost (bw_units.csv: 1 mineral, 1 gas) — the
                                // card's own text spells out the number rather than saying "its cost".
                                new TechRequiredUnitUnlock(ZERG_LURKER, new Cost(1, 1), ZERG_HYDRALISK, 1)),
                        "After purchasing, place in your play area. You may now build Lurker units by paying "
                                + "1 gas and 1 mineral and destroying 1 friendly Hydralisk on the active planet.",
                        ComponentAvailability.BROOD_WAR_ONLY))
                .plus(new CardDef.TechnologyCard(
                        BW_TECH_GUARDIAN_AND_DEVOURER_ASPECT, "Guardian And Devourer Aspect",
                        "Guardian And Devourer Aspect", new Cost(0, 1),
                        new TechnologyOutcome.PermanentPlayAreaEffect(
                                TreePVector.empty(),
                                // "paying their cost": each unlocked unit's own printed build cost (Guardian
                                // 0m/1g unchanged from the base game; Devourer 1m/0g, bw_units.csv).
                                TreePVector.<TechRequiredUnitUnlock>empty()
                                        .plus(new TechRequiredUnitUnlock(ZERG_GUARDIAN, new Cost(0, 1), ZERG_MUTALISK, 1))
                                        .plus(new TechRequiredUnitUnlock(ZERG_DEVOURER, new Cost(1, 0), ZERG_MUTALISK, 1))),
                        "After purchasing, place in your play area. You may now build Guardian or Devourer units "
                                + "by paying their cost and destroying 1 friendly Mutalisk on the active planet.",
                        ComponentAvailability.BROOD_WAR_ONLY))
                .plus(new CardDef.TechnologyCard(
                        BW_TECH_SUMMON_ARCHON_AND_DARK_ARCHON, "Summon Archon and Dark Archon",
                        "Summon Archon and Dark Archon", new Cost(0, 1),
                        new TechnologyOutcome.PermanentPlayAreaEffect(
                                TreePVector.empty(),
                                // "paying their cost": Archon's own restatted BW cost (0m/2g,
                                // bw_replaced_units.csv — not the base game's 0m/1g) and Dark Archon's own
                                // printed cost (0m/0g, bw_units.csv).
                                TreePVector.<TechRequiredUnitUnlock>empty()
                                        .plus(new TechRequiredUnitUnlock(PROTOSS_ARCHON, new Cost(0, 2), PROTOSS_HIGH_TEMPLAR, 2))
                                        .plus(new TechRequiredUnitUnlock(PROTOSS_DARK_ARCHON, new Cost(0, 0), PROTOSS_DARK_TEMPLAR, 1))),
                        "After purchasing, place in your play area. You may now build Archons and Dark Archons by "
                                + "paying their cost and destroying 2 High Templars (for an Archon) or 1 Dark "
                                + "Templar (for a Dark Archon) on the active planet.",
                        ComponentAvailability.BROOD_WAR_ONLY));
    }

    /**
     * {@code RuleId.GVF_BG_010}'s ground/flying type, {@code RuleId.GVF_BG_020}'s target
     * capabilities, {@code RuleId.KEY_BG_080}'s printed Assist keyword, and {@code RuleId
     * .CBT_BG_080}'s support value, transcribed from the user-supplied {@code docs/data/units.csv}
     * — every base-game unit, all 25 including the Archon. The five assist units (Queen, Defiler,
     * Science Vessel, High Templar,
     * Arbiter) print a support value of {@code 0}; {@code assist}, not an absent support value, is
     * the real discriminator for those five.
     */
    private static Map<UnitDefId, UnitDef> units() {
        return Map.ofEntries(
                // Zerg
                Map.entry(ZERG_ZERGLING, new UnitDef(ZERG_ZERGLING, Race.ZERG, "Zergling", new Cost(1, 0), 9,
                        UnitType.GROUND, true, false, false, 1)),
                Map.entry(ZERG_HYDRALISK, new UnitDef(ZERG_HYDRALISK, Race.ZERG, "Hydralisk", new Cost(1, 1), 6,
                        UnitType.GROUND, true, true, false, 1)),
                Map.entry(ZERG_ULTRALISK, new UnitDef(ZERG_ULTRALISK, Race.ZERG, "Ultralisk", new Cost(2, 2), 3,
                        UnitType.GROUND, true, false, false, 2)),
                Map.entry(ZERG_QUEEN, new UnitDef(ZERG_QUEEN, Race.ZERG, "Queen", new Cost(0, 1), 3,
                        UnitType.FLYING, false, false, true, 0)),
                Map.entry(ZERG_DEFILER, new UnitDef(ZERG_DEFILER, Race.ZERG, "Defiler", new Cost(0, 2), 3,
                        UnitType.GROUND, false, false, true, 0)),
                Map.entry(ZERG_SCOURGE, new UnitDef(ZERG_SCOURGE, Race.ZERG, "Scourge", new Cost(0, 2), 3,
                        UnitType.FLYING, false, true, false, 0)),
                Map.entry(ZERG_MUTALISK, new UnitDef(ZERG_MUTALISK, Race.ZERG, "Mutalisk", new Cost(2, 1), 3,
                        UnitType.FLYING, true, true, false, 1)),
                Map.entry(ZERG_GUARDIAN, new UnitDef(ZERG_GUARDIAN, Race.ZERG, "Guardian", new Cost(0, 1), 3,
                        UnitType.FLYING, true, false, false, 2)),
                // Terran
                Map.entry(TERRAN_MARINE, new UnitDef(TERRAN_MARINE, Race.TERRAN, "Marine", new Cost(1, 0), 6,
                        UnitType.GROUND, true, true, false, 1)),
                Map.entry(TERRAN_FIREBAT, new UnitDef(TERRAN_FIREBAT, Race.TERRAN, "Firebat", new Cost(1, 1), 3,
                        UnitType.GROUND, true, false, false, 1)),
                Map.entry(TERRAN_GHOST, new UnitDef(TERRAN_GHOST, Race.TERRAN, "Ghost", new Cost(0, 2), 3,
                        UnitType.GROUND, true, true, false, 1)),
                Map.entry(TERRAN_VULTURE, new UnitDef(TERRAN_VULTURE, Race.TERRAN, "Vulture", new Cost(2, 0), 3,
                        UnitType.GROUND, true, true, false, 1)),
                Map.entry(TERRAN_GOLIATH, new UnitDef(TERRAN_GOLIATH, Race.TERRAN, "Goliath", new Cost(2, 1), 3,
                        UnitType.GROUND, true, true, false, 1)),
                Map.entry(TERRAN_SIEGE_TANK, new UnitDef(TERRAN_SIEGE_TANK, Race.TERRAN, "Siege Tank", new Cost(2, 2), 3,
                        UnitType.GROUND, true, false, false, 2)),
                Map.entry(TERRAN_WRAITH, new UnitDef(TERRAN_WRAITH, Race.TERRAN, "Wraith", new Cost(2, 1), 3,
                        UnitType.FLYING, true, true, false, 1)),
                Map.entry(TERRAN_SCIENCE_VESSEL, new UnitDef(TERRAN_SCIENCE_VESSEL, Race.TERRAN, "Science Vessel", new Cost(0, 2), 3,
                        UnitType.FLYING, false, false, true, 0, TreePVector.from(List.of(new Ability.GrantsDetector())))),
                Map.entry(TERRAN_BATTLECRUISER, new UnitDef(TERRAN_BATTLECRUISER, Race.TERRAN, "Battlecruiser", new Cost(3, 2), 3,
                        UnitType.FLYING, true, true, false, 2)),
                // Protoss
                Map.entry(PROTOSS_ZEALOT, new UnitDef(PROTOSS_ZEALOT, Race.PROTOSS, "Zealot", new Cost(2, 0), 6,
                        UnitType.GROUND, true, false, false, 1)),
                Map.entry(PROTOSS_DRAGOON, new UnitDef(PROTOSS_DRAGOON, Race.PROTOSS, "Dragoon", new Cost(2, 1), 3,
                        UnitType.GROUND, true, true, false, 1)),
                Map.entry(PROTOSS_HIGH_TEMPLAR, new UnitDef(PROTOSS_HIGH_TEMPLAR, Race.PROTOSS, "High Templar", new Cost(0, 1), 3,
                        UnitType.GROUND, false, false, true, 0)),
                Map.entry(PROTOSS_REAVER, new UnitDef(PROTOSS_REAVER, Race.PROTOSS, "Reaver", new Cost(2, 2), 3,
                        UnitType.GROUND, true, false, false, 2)),
                Map.entry(PROTOSS_SCOUT, new UnitDef(PROTOSS_SCOUT, Race.PROTOSS, "Scout", new Cost(2, 2), 3,
                        UnitType.FLYING, true, true, false, 1)),
                Map.entry(PROTOSS_ARBITER, new UnitDef(PROTOSS_ARBITER, Race.PROTOSS, "Arbiter", new Cost(0, 2), 3,
                        UnitType.FLYING, false, false, true, 0)),
                Map.entry(PROTOSS_CARRIER, new UnitDef(PROTOSS_CARRIER, Race.PROTOSS, "Carrier", new Cost(3, 2), 3,
                        UnitType.FLYING, true, true, false, 2)),
                Map.entry(PROTOSS_ARCHON, new UnitDef(PROTOSS_ARCHON, Race.PROTOSS, "Archon", new Cost(0, 1), 3,
                        UnitType.GROUND, true, true, false, 2)),
                // Brood War units (docs/data/bw_units.csv) — availability BROOD_WAR_ONLY.
                // Cloaking (KEY-BW-250) and Sacrifice (KEY-BW-280, Infested Terran only — Zerg
                // Scourge's own Sacrifice trait is a broodWarUnitOverlays() entry instead, see
                // below) both ride Ability.Innate's existing vehicle (Decision D4).
                Map.entry(ZERG_LURKER, new UnitDef(ZERG_LURKER, Race.ZERG, "Lurker", new Cost(1, 1), 3,
                        UnitType.GROUND, true, false, false, 1,
                        TreePVector.from(List.of(new Ability.GrantsCloaking(UnitIconSet.of(ZERG_LURKER)))),
                        ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(ZERG_INFESTED_TERRAN, new UnitDef(ZERG_INFESTED_TERRAN, Race.ZERG, "Infested Terran",
                        new Cost(1, 0), 3, UnitType.GROUND, true, false, false, 0,
                        TreePVector.from(List.of(new Ability.Sacrifice())), ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(ZERG_DEVOURER, new UnitDef(ZERG_DEVOURER, Race.ZERG, "Devourer", new Cost(1, 0), 3,
                        UnitType.FLYING, false, true, false, 2,
                        TreePVector.empty(), ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(TERRAN_MEDIC, new UnitDef(TERRAN_MEDIC, Race.TERRAN, "Medic", new Cost(0, 1), 3,
                        UnitType.GROUND, false, false, true, 0,
                        TreePVector.empty(), ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(TERRAN_VALKYRIE, new UnitDef(TERRAN_VALKYRIE, Race.TERRAN, "Valkyrie", new Cost(1, 2), 3,
                        UnitType.FLYING, false, true, false, 2,
                        TreePVector.empty(), ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(PROTOSS_DARK_TEMPLAR, new UnitDef(PROTOSS_DARK_TEMPLAR, Race.PROTOSS, "Dark Templar",
                        new Cost(1, 2), 3, UnitType.GROUND, true, false, false, 1,
                        TreePVector.from(List.of(new Ability.GrantsCloaking(UnitIconSet.of(PROTOSS_DARK_TEMPLAR)))),
                        ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(PROTOSS_CORSAIR, new UnitDef(PROTOSS_CORSAIR, Race.PROTOSS, "Corsair", new Cost(2, 1), 3,
                        UnitType.FLYING, false, true, false, 1,
                        TreePVector.empty(), ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(PROTOSS_DARK_ARCHON, new UnitDef(PROTOSS_DARK_ARCHON, Race.PROTOSS, "Dark Archon",
                        new Cost(0, 0), 3, UnitType.GROUND, false, false, true, 0,
                        TreePVector.empty(), ComponentAvailability.BROOD_WAR_ONLY))
        );
    }

    /**
     * {@code SET-BW-008}/Decision D2b: the small number of existing base-game unit types Brood War
     * re-stats wholesale ({@code docs/data/bw_replaced_units.csv}) — a Brood War stat overlay on top
     * of {@link #units()}, resolved by {@code engine.query.UnitDefQuery#of} (BW8.2's own narrow
     * rollout — see that class's own Javadoc for why only one call site reads it so far). Zerg
     * Scourge's only printed delta is gaining the Sacrifice keyword ({@code KEY-BW-280}) — every
     * other stat column {@code bw_replaced_units.csv} prints for Scourge is identical to its
     * base-game {@link #units()} entry, so {@code abilities} is the only field this overlay changes.
     */
    private static Map<UnitDefId, UnitDef> broodWarUnitOverlays() {
        return Map.of(
                PROTOSS_ARCHON, new UnitDef(PROTOSS_ARCHON, Race.PROTOSS, "Archon", new Cost(0, 2), 3,
                        UnitType.GROUND, true, true, false, 1),
                ZERG_SCOURGE, new UnitDef(ZERG_SCOURGE, Race.ZERG, "Scourge", new Cost(0, 2), 3,
                        UnitType.FLYING, false, true, false, 0,
                        TreePVector.from(List.of(new Ability.Sacrifice())))
        );
    }

    /**
     * {@code RuleId.BLG_BG_060}/{@code RuleId.UNIT_BG_040}: every race's {@code BuildingType.FIRST}
     * level-one entry ({@code *_1}) is the building pre-printed on the Faction Sheet at game start
     * ({@code SetupApplier.applyFactionChosen} already installs {@code FIRST: 1} for every new
     * {@code Player}) — its {@code unlocksUnit} is real rules text straight out of {@code
     * docs/rules.md}'s "Building reference" table (Barracks/Gateway/Spawning Pool's first-listed
     * unit), not stub content. Its {@code cost} is nominal ({@code Cost(0, 0)}): the physical game
     * never has a player pay for it, since it is never actually purchased via {@code
     * Command.PurchaseBuildingOrModule} — the same not-yet-enforced gap {@link BuildingDef}'s own
     * Javadoc already flags for {@code BLG-BG-030}/{@code 040}'s level-ordering applies here too,
     * so this entry is technically offerable to purchase again like any other level is.
     */
    private static Map<BuildingDefId, BuildingDef> buildings() {
        return Map.ofEntries(
                // Zerg — unchanged under Brood War (BLG-BW-095's own note: all three new Zerg units
                // arrive via Technology cards or an installation, not a building).
                Map.entry(ZERG_SPAWNING_POOL_1, new BuildingDef(ZERG_SPAWNING_POOL_1, Race.ZERG, "Spawning Pool", 1, new Cost(0, 0), ZERG_ZERGLING, BuildingType.FIRST)),
                Map.entry(ZERG_SPAWNING_POOL_2, new BuildingDef(ZERG_SPAWNING_POOL_2, Race.ZERG, "Spawning Pool", 2, new Cost(1, 0), ZERG_HYDRALISK, BuildingType.FIRST)),
                Map.entry(ZERG_SPAWNING_POOL_3, new BuildingDef(ZERG_SPAWNING_POOL_3, Race.ZERG, "Spawning Pool", 3, new Cost(2, 0), ZERG_ULTRALISK, BuildingType.FIRST)),
                Map.entry(ZERG_QUEENS_NEST_1, new BuildingDef(ZERG_QUEENS_NEST_1, Race.ZERG, "Queen's Nest", 1, new Cost(0, 1), ZERG_QUEEN, BuildingType.SECOND)),
                Map.entry(ZERG_QUEENS_NEST_2, new BuildingDef(ZERG_QUEENS_NEST_2, Race.ZERG, "Queen's Nest", 2, new Cost(1, 1), ZERG_DEFILER, BuildingType.SECOND)),
                Map.entry(ZERG_SPIRE_1, new BuildingDef(ZERG_SPIRE_1, Race.ZERG, "Spire", 1, new Cost(2, 0), ZERG_SCOURGE, BuildingType.THIRD)),
                Map.entry(ZERG_SPIRE_2, new BuildingDef(ZERG_SPIRE_2, Race.ZERG, "Spire", 2, new Cost(1, 1), ZERG_MUTALISK, BuildingType.THIRD)),
                // Terran — level 1 of each track is unchanged under Brood War; levels 2-3 of
                // Barracks/Starport are SET-BW-007's own revision list, replaced below.
                Map.entry(TERRAN_BARRACKS_1, new BuildingDef(TERRAN_BARRACKS_1, Race.TERRAN, "Barracks", 1, new Cost(0, 0), TERRAN_MARINE, BuildingType.FIRST)),
                Map.entry(TERRAN_BARRACKS_2, new BuildingDef(TERRAN_BARRACKS_2, Race.TERRAN, "Barracks", 2, new Cost(1, 1), TERRAN_FIREBAT, BuildingType.FIRST,
                        ComponentAvailability.BASE_ONLY)),
                Map.entry(TERRAN_BARRACKS_3, new BuildingDef(TERRAN_BARRACKS_3, Race.TERRAN, "Barracks", 3, new Cost(1, 0), TERRAN_GHOST, BuildingType.FIRST,
                        ComponentAvailability.BASE_ONLY)),
                Map.entry(TERRAN_FACTORY_1, new BuildingDef(TERRAN_FACTORY_1, Race.TERRAN, "Factory", 1, new Cost(2, 0), TERRAN_VULTURE, BuildingType.SECOND)),
                Map.entry(TERRAN_FACTORY_2, new BuildingDef(TERRAN_FACTORY_2, Race.TERRAN, "Factory", 2, new Cost(1, 1), TERRAN_GOLIATH, BuildingType.SECOND)),
                Map.entry(TERRAN_FACTORY_3, new BuildingDef(TERRAN_FACTORY_3, Race.TERRAN, "Factory", 3, new Cost(1, 1), TERRAN_SIEGE_TANK, BuildingType.SECOND)),
                // Starport I's own token is physically larger under Brood War but its content is
                // unchanged (owner-confirmed, docs/brood-war-plan.md §5 item 4) — BOTH, not BASE_ONLY.
                Map.entry(TERRAN_STARPORT_1, new BuildingDef(TERRAN_STARPORT_1, Race.TERRAN, "Starport", 1, new Cost(1, 1), TERRAN_WRAITH, BuildingType.THIRD)),
                Map.entry(TERRAN_STARPORT_2, new BuildingDef(TERRAN_STARPORT_2, Race.TERRAN, "Starport", 2, new Cost(1, 1), TERRAN_SCIENCE_VESSEL, BuildingType.THIRD,
                        ComponentAvailability.BASE_ONLY)),
                Map.entry(TERRAN_STARPORT_3, new BuildingDef(TERRAN_STARPORT_3, Race.TERRAN, "Starport", 3, new Cost(1, 1), TERRAN_BATTLECRUISER, BuildingType.THIRD,
                        ComponentAvailability.BASE_ONLY)),
                // Protoss — Gateway I unchanged; Gateway II-III and Robotics Facility I (renamed
                // from the base game's own mistranscribed "Robotics Bay") are SET-BW-007's revision
                // list, replaced below; Stargate is untouched by Brood War.
                Map.entry(PROTOSS_GATEWAY_1, new BuildingDef(PROTOSS_GATEWAY_1, Race.PROTOSS, "Gateway", 1, new Cost(0, 0), PROTOSS_ZEALOT, BuildingType.FIRST)),
                Map.entry(PROTOSS_GATEWAY_2, new BuildingDef(PROTOSS_GATEWAY_2, Race.PROTOSS, "Gateway", 2, new Cost(2, 0), PROTOSS_DRAGOON, BuildingType.FIRST,
                        ComponentAvailability.BASE_ONLY)),
                Map.entry(PROTOSS_GATEWAY_3, new BuildingDef(PROTOSS_GATEWAY_3, Race.PROTOSS, "Gateway", 3, new Cost(2, 0), PROTOSS_HIGH_TEMPLAR, BuildingType.FIRST,
                        ComponentAvailability.BASE_ONLY)),
                Map.entry(PROTOSS_ROBOTICS_FACILITY_1, new BuildingDef(PROTOSS_ROBOTICS_FACILITY_1, Race.PROTOSS, "Robotics Facility", 1, new Cost(1, 1), PROTOSS_REAVER, BuildingType.SECOND,
                        ComponentAvailability.BASE_ONLY)),
                Map.entry(PROTOSS_STARGATE_1, new BuildingDef(PROTOSS_STARGATE_1, Race.PROTOSS, "Stargate", 1, new Cost(1, 1), PROTOSS_SCOUT, BuildingType.THIRD)),
                Map.entry(PROTOSS_STARGATE_2, new BuildingDef(PROTOSS_STARGATE_2, Race.PROTOSS, "Stargate", 2, new Cost(1, 1), PROTOSS_ARBITER, BuildingType.THIRD)),
                Map.entry(PROTOSS_STARGATE_3, new BuildingDef(PROTOSS_STARGATE_3, Race.PROTOSS, "Stargate", 3, new Cost(1, 1), PROTOSS_CARRIER, BuildingType.THIRD)),
                // Brood War replacement/new buildings (docs/data/bw_buildings.ods, F3/BLG-BW-095/097).
                Map.entry(TERRAN_BARRACKS_2_BW, new BuildingDef(TERRAN_BARRACKS_2_BW, Race.TERRAN, "Barracks", 2, new Cost(1, 1),
                        TreePVector.from(List.of(TERRAN_MARINE, TERRAN_FIREBAT, TERRAN_MEDIC)), BuildingType.FIRST,
                        ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(TERRAN_BARRACKS_3_BW, new BuildingDef(TERRAN_BARRACKS_3_BW, Race.TERRAN, "Barracks", 3, new Cost(1, 0),
                        TreePVector.from(List.of(TERRAN_MARINE, TERRAN_FIREBAT, TERRAN_MEDIC, TERRAN_GHOST)), BuildingType.FIRST,
                        ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(TERRAN_STARPORT_2_BW, new BuildingDef(TERRAN_STARPORT_2_BW, Race.TERRAN, "Starport", 2, new Cost(1, 1),
                        TreePVector.from(List.of(TERRAN_WRAITH, TERRAN_SCIENCE_VESSEL, TERRAN_VALKYRIE)), BuildingType.THIRD,
                        ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(TERRAN_STARPORT_3_BW, new BuildingDef(TERRAN_STARPORT_3_BW, Race.TERRAN, "Starport", 3, new Cost(1, 1),
                        TreePVector.from(List.of(TERRAN_WRAITH, TERRAN_SCIENCE_VESSEL, TERRAN_VALKYRIE, TERRAN_BATTLECRUISER)), BuildingType.THIRD,
                        ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(PROTOSS_GATEWAY_2_BW, new BuildingDef(PROTOSS_GATEWAY_2_BW, Race.PROTOSS, "Gateway", 2, new Cost(1, 0),
                        TreePVector.from(List.of(PROTOSS_ZEALOT, PROTOSS_DRAGOON)), BuildingType.FIRST,
                        ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(PROTOSS_GATEWAY_3_BW, new BuildingDef(PROTOSS_GATEWAY_3_BW, Race.PROTOSS, "Gateway", 3, new Cost(2, 0),
                        TreePVector.from(List.of(PROTOSS_ZEALOT, PROTOSS_DRAGOON, PROTOSS_DARK_TEMPLAR, PROTOSS_HIGH_TEMPLAR)), BuildingType.FIRST,
                        ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(PROTOSS_ROBOTICS_BAY_1, new BuildingDef(PROTOSS_ROBOTICS_BAY_1, Race.PROTOSS, "Robotics Bay", 1, new Cost(0, 1),
                        TreePVector.from(List.of(PROTOSS_CORSAIR)), BuildingType.SECOND,
                        ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(PROTOSS_ROBOTICS_BAY_2, new BuildingDef(PROTOSS_ROBOTICS_BAY_2, Race.PROTOSS, "Robotics Bay", 2, new Cost(1, 1),
                        TreePVector.from(List.of(PROTOSS_CORSAIR, PROTOSS_REAVER)), BuildingType.SECOND,
                        ComponentAvailability.BROOD_WAR_ONLY))
        );
    }

    /**
     * Each {@link Faction}'s real Combat+Technology deck ({@code factionCardPool}, {@code
     * SET-BG-090}), assembled from {@link CombatCardFixtures#combatCardSpecs}/{@link
     * TechCardFixtures#techCards} — supplied by the user, not researched from memory. The two
     * factions sharing a {@link Race} take identical card content ({@code SET-BW-006}'s "Terran
     * Combat 4" naming — not "Raynor Combat 4" — confirms the physical deck is printed per-race,
     * not per-faction), each getting its own globally unique {@link CardId} copies since {@code
     * CORE-BG-020} allows both factions of a race in the same game, each needing an independently
     * shufflable deck.
     *
     * <p>{@code SET-BW-006}'s "add" half (`docs/plans/bw9-combat-technology-cards-plan.md` BW9.2,
     * Finding F1) appends each race's Brood War replacement/addition Combat cards in a
     * <em>second</em> pass over every faction, run only once every faction's base-game cards have
     * already claimed their ids — Finding F2's reserved-block allocation, so no existing base-game
     * {@link CardId} ever moves. {@link #perFactionBroodWarTechCards} is the same pass's hook for a
     * Technology card scoped to one {@link Faction} rather than a whole {@link Race} (Decision D6)
     * — empty until BW9.16's <em>Psionic Storm and Cloaking</em> lands, but given one shape here
     * rather than reopening deck assembly later.
     */
    private static Map<Faction, PVector<CardDef>> factionDecks() {
        Map<Faction, List<CardDef>> decks = new LinkedHashMap<>();
        int nextId = 3;
        for (Faction faction : Faction.values()) {
            Race race = faction.race();
            List<CardDef> deck = new ArrayList<>();
            List<CombatCardFixtures.CombatCardSpec> combatSpecs = CombatCardFixtures.combatCardSpecs(race);
            Set<Integer> removedCombatIndexes = CombatCardFixtures.combatCardIndexesRemovedUnderBroodWar(race);
            for (int i = 0; i < combatSpecs.size(); i++) {
                CardId id = new CardId(nextId++);
                String name = CombatCardFixtures.raceDisplayName(race) + " Combat " + (i + 1);
                ComponentAvailability availability =
                        removedCombatIndexes.contains(i) ? ComponentAvailability.BASE_ONLY : ComponentAvailability.BOTH;
                deck.add(CombatCardFixtures.toCombatCard(id, name, combatSpecs.get(i), availability));
            }
            Set<String> removedTechNames = TechCardFixtures.techNamesRemovedUnderBroodWar(race);
            for (TechCardFixtures.TechCardSpec spec : TechCardFixtures.techCards(race)) {
                CardId id = new CardId(nextId++);
                ComponentAvailability availability =
                        removedTechNames.contains(spec.name()) ? ComponentAvailability.BASE_ONLY : ComponentAvailability.BOTH;
                deck.add(new CardDef.TechnologyCard(
                        id, spec.name(), spec.name(), new Cost(spec.mineralCost(), spec.gasCost()),
                        spec.outcome(), spec.cardText(), availability));
            }
            decks.put(faction, deck);
        }
        for (Faction faction : Faction.values()) {
            Race race = faction.race();
            List<CardDef> deck = decks.get(faction);
            for (CombatCardFixtures.BroodWarCombatCardEntry entry : CombatCardFixtures.broodWarCombatCardSpecs(race)) {
                CardId id = new CardId(nextId++);
                String name = CombatCardFixtures.raceDisplayName(race) + " Combat " + entry.printedNumber();
                deck.add(CombatCardFixtures.toCombatCard(id, name, entry.spec(), ComponentAvailability.BROOD_WAR_ONLY));
            }
            for (TechCardFixtures.TechCardSpec spec : perFactionBroodWarTechCards(faction)) {
                CardId id = new CardId(nextId++);
                deck.add(new CardDef.TechnologyCard(
                        id, spec.name(), spec.name(), new Cost(spec.mineralCost(), spec.gasCost()),
                        spec.outcome(), spec.cardText(), ComponentAvailability.BROOD_WAR_ONLY));
            }
        }
        Map<Faction, PVector<CardDef>> result = new LinkedHashMap<>();
        for (Map.Entry<Faction, List<CardDef>> entry : decks.entrySet()) {
            result.put(entry.getKey(), TreePVector.from(entry.getValue()));
        }
        return result;
    }

    /**
     * Decision D6's per-{@link Faction} (rather than per-{@link Race}) Brood War Technology-card
     * hook — every Brood War Technology design authored so far is race-scoped, so this returns
     * empty for every faction until `docs/plans/bw9-combat-technology-cards-plan.md` BW9.16 wires
     * in Kerrigan's own <em>Psionic Storm and Cloaking</em>.
     */
    private static List<TechCardFixtures.TechCardSpec> perFactionBroodWarTechCards(Faction faction) {
        return List.of();
    }

    private static Map<Faction, PVector<CardId>> factionCardPool() {
        Map<Faction, PVector<CardId>> pool = new LinkedHashMap<>();
        for (Map.Entry<Faction, PVector<CardDef>> entry : factionDecks().entrySet()) {
            List<CardId> ids = entry.getValue().stream().map(CardDef::id).toList();
            pool.put(entry.getKey(), TreePVector.from(ids));
        }
        return pool;
    }

    /**
     * {@code GAL-BG-140}'s per-faction starting-unit roster — real component data ({@code
     * docs/data/factions.ods}), transcribed from each faction's own Faction Sheet. Base-game only:
     * under Brood War this moves onto the player's chosen Stage I Leadership card ({@code
     * LEAD-BW-060}), see {@link #broodWarFactionSheets()}.
     */
    private static Map<Faction, PVector<UnitDefId>> baseStartingUnits() {
        return Map.of(
                Faction.OVERMIND, TreePVector.from(List.of(
                        ZERG_ZERGLING, ZERG_ZERGLING, ZERG_ZERGLING, ZERG_ZERGLING, ZERG_HYDRALISK)),
                Faction.KERRIGAN, TreePVector.from(List.of(
                        ZERG_ZERGLING, ZERG_ZERGLING, ZERG_ZERGLING, ZERG_HYDRALISK, ZERG_HYDRALISK)),
                Faction.RAYNOR, TreePVector.from(List.of(
                        TERRAN_MARINE, TERRAN_MARINE, TERRAN_FIREBAT, TERRAN_VULTURE)),
                Faction.MENGSK, TreePVector.from(List.of(
                        TERRAN_MARINE, TERRAN_MARINE, TERRAN_FIREBAT, TERRAN_GHOST)),
                Faction.TASSADAR, TreePVector.from(List.of(
                        PROTOSS_ZEALOT, PROTOSS_ZEALOT, PROTOSS_ZEALOT)),
                Faction.ALDARIS, TreePVector.from(List.of(
                        PROTOSS_ZEALOT, PROTOSS_ZEALOT, PROTOSS_DRAGOON))
        );
    }

    /**
     * {@code GAL-BG-150}'s starting Worker Pool count — real component data ({@code
     * docs/data/factions.ods}), genuinely per-{@link Faction} (Aldaris 7 vs Tassadar 8, both
     * {@link Race#PROTOSS}; Overmind 8 vs Kerrigan 7, both {@link Race#ZERG}). Base-game only —
     * see {@link #baseStartingUnits()}'s own note.
     */
    private static Map<Faction, Integer> baseStartingWorkers() {
        return Map.of(
                Faction.OVERMIND, 8,
                Faction.KERRIGAN, 7,
                Faction.RAYNOR, 8,
                Faction.MENGSK, 8,
                Faction.TASSADAR, 8,
                Faction.ALDARIS, 7
        );
    }

    /**
     * A convenience handle onto one real, ordinary Stage I card and one real "The End Draws Near"
     * card — computed off {@link EventCardFixtures#eventCards()}'s real content rather than
     * a hardcoded id, so fixtures/tests needing "some normal card" or "the mandatory/end-game card"
     * don't depend on exactly where in the real 70-card deck either one happens to land.
     */
    public static final EventCardId EVENT_CARD_NORMAL = EventCardFixtures.firstEventCardOfKind(EventCardKind.NORMAL);
    public static final EventCardId EVENT_CARD_END_DRAWS_NEAR = EventCardFixtures.firstEventCardOfKind(EventCardKind.END_DRAWS_NEAR);

    /**
     * {@code REGR-BG-180}: six for Zerg/Protoss, eight for Terran — unchanged under Brood War
     * (docs/brood-war-plan.md §5 item 3: "no other order-count or hand-limit change under BW").
     */
    private static Map<Race, Integer> combatCardHandLimitByRace() {
        return Map.of(
                Race.ZERG, 6,
                Race.TERRAN, 8,
                Race.PROTOSS, 6
        );
    }

    private static Map<Race, WorkerDef> workers() {
        return Map.of(
                Race.ZERG, new WorkerDef(Race.ZERG, new Cost(1, 0), 15),
                Race.TERRAN, new WorkerDef(Race.TERRAN, new Cost(1, 0), 15),
                Race.PROTOSS, new WorkerDef(Race.PROTOSS, new Cost(1, 0), 15)
        );
    }

    private static Map<Race, TransportDef> transports() {
        return Map.of(
                Race.ZERG, new TransportDef(Race.ZERG, new Cost(1, 0), 7),
                Race.TERRAN, new TransportDef(Race.TERRAN, new Cost(1, 0), 7),
                Race.PROTOSS, new TransportDef(Race.PROTOSS, new Cost(1, 0), 7)
        );
    }

    private static Map<Race, BaseDef> bases() {
        return Map.of(
                Race.ZERG, new BaseDef(Race.ZERG, new Cost(2, 0), 6),
                Race.TERRAN, new BaseDef(Race.TERRAN, new Cost(2, 0), 6),
                Race.PROTOSS, new BaseDef(Race.PROTOSS, new Cost(2, 0), 6)
        );
    }

    /**
     * {@code RuleId.MOD_BG_050} Anti-aircraft Defenses: +1 attack in each skirmish where the
     * opposing front-line unit is flying, if the module's owner has a base in the battle's area —
     * {@link AbilityFixtures#ownBaseInArea()}'s own gate (Bunker/Shield Battery/Sunken Colony),
     * paired with {@code KEY-BG-070}'s **vs.** condition ({@link AbilityFixtures#vsOpposingType})
     * instead of those cards' unconditional health bonus. {@code RuleId.MOD_BG_040} Cloaking
     * Detector: the same base-in-area gate, granting Detector outright instead of a value bonus.
     */
    private static final PVector<Ability> AIR_SUPPORT_ABILITIES = TreePVector.<Ability>empty()
            .plus(new Ability.Gain(1, 0, TreePVector.<GainCondition>empty()
                    .plus(AbilityFixtures.ownBaseInArea())
                    .plus(AbilityFixtures.vsOpposingType(UnitType.FLYING))))
            .plus(new Ability.GrantsDetectorIfOwnBaseInArea());

    private static Map<ModuleDefId, ModuleDef> modules() {
        ModuleDefId zergResearch = new ModuleDefId(Race.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT);
        ModuleDefId terranResearch = new ModuleDefId(Race.TERRAN, ModuleType.RESEARCH_AND_DEVELOPMENT);
        ModuleDefId protossResearch = new ModuleDefId(Race.PROTOSS, ModuleType.RESEARCH_AND_DEVELOPMENT);
        ModuleDefId zergAirSupport = new ModuleDefId(Race.ZERG, ModuleType.AIR_SUPPORT);
        ModuleDefId terranAirSupport = new ModuleDefId(Race.TERRAN, ModuleType.AIR_SUPPORT);
        ModuleDefId protossAirSupport = new ModuleDefId(Race.PROTOSS, ModuleType.AIR_SUPPORT);
        // No ModuleDefId(ZERG, SUPPLY): Zerg factions have no Supply module (UNIT-BG-080).
        ModuleDefId terranSupply = new ModuleDefId(Race.TERRAN, ModuleType.SUPPLY);
        ModuleDefId protossSupply = new ModuleDefId(Race.PROTOSS, ModuleType.SUPPLY);
        ModuleDefId zergDefensive = new ModuleDefId(Race.ZERG, ModuleType.DEFENSIVE);
        ModuleDefId terranDefensive = new ModuleDefId(Race.TERRAN, ModuleType.DEFENSIVE);
        ModuleDefId protossDefensive = new ModuleDefId(Race.PROTOSS, ModuleType.DEFENSIVE);
        ModuleDefId zergAssist = new ModuleDefId(Race.ZERG, ModuleType.ASSIST);
        ModuleDefId terranAssist = new ModuleDefId(Race.TERRAN, ModuleType.ASSIST);
        ModuleDefId protossAssist = new ModuleDefId(Race.PROTOSS, ModuleType.ASSIST);
        ModuleDefId zergOffensive = new ModuleDefId(Race.ZERG, ModuleType.OFFENSIVE);
        ModuleDefId terranOffensive = new ModuleDefId(Race.TERRAN, ModuleType.OFFENSIVE);
        ModuleDefId protossOffensive = new ModuleDefId(Race.PROTOSS, ModuleType.OFFENSIVE);
        PVector<Ability> noAbilities = TreePVector.empty();

        return Map.ofEntries(
                Map.entry(zergResearch, new ModuleDef(zergResearch, new Cost(2, 0), 3, noAbilities)),
                Map.entry(terranResearch, new ModuleDef(terranResearch, new Cost(2, 0), 3, noAbilities)),
                Map.entry(protossResearch, new ModuleDef(protossResearch, new Cost(2, 0), 3, noAbilities)),
                Map.entry(zergAirSupport, new ModuleDef(zergAirSupport, new Cost(3, 0), 1, AIR_SUPPORT_ABILITIES)),
                Map.entry(terranAirSupport, new ModuleDef(terranAirSupport, new Cost(3, 0), 1, AIR_SUPPORT_ABILITIES)),
                Map.entry(protossAirSupport, new ModuleDef(protossAirSupport, new Cost(3, 0), 1, AIR_SUPPORT_ABILITIES)),
                Map.entry(terranSupply, new ModuleDef(terranSupply, new Cost(1, 0), 4, noAbilities)),
                Map.entry(protossSupply, new ModuleDef(protossSupply, new Cost(1, 0), 3, noAbilities)),
                // MOD-BW-120 Defensive module (gas cost per race, one physical copy per faction).
                Map.entry(zergDefensive, new ModuleDef(
                        zergDefensive, new Cost(0, 2), 1, noAbilities, ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(terranDefensive, new ModuleDef(
                        terranDefensive, new Cost(0, 2), 1, noAbilities, ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(protossDefensive, new ModuleDef(
                        protossDefensive, new Cost(0, 1), 1, noAbilities, ComponentAvailability.BROOD_WAR_ONLY)),
                // MOD-BW-130 Assist module (gas cost per race, one physical copy per faction).
                Map.entry(zergAssist, new ModuleDef(
                        zergAssist, new Cost(0, 2), 1, noAbilities, ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(terranAssist, new ModuleDef(
                        terranAssist, new Cost(0, 1), 1, noAbilities, ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(protossAssist, new ModuleDef(
                        protossAssist, new Cost(0, 2), 1, noAbilities, ComponentAvailability.BROOD_WAR_ONLY)),
                // MOD-BW-140 Offensive module (gas cost per race, one physical copy per faction).
                Map.entry(zergOffensive, new ModuleDef(
                        zergOffensive, new Cost(0, 1), 1, noAbilities, ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(terranOffensive, new ModuleDef(
                        terranOffensive, new Cost(0, 2), 1, noAbilities, ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(protossOffensive, new ModuleDef(
                        protossOffensive, new Cost(0, 2), 1, noAbilities, ComponentAvailability.BROOD_WAR_ONLY))
        );
    }

    /**
     * {@code RuleId.MOD_BG_010}: each race's own combined Faction-Sheet module-space cap, supplied
     * by the user — independent of {@link ModuleDef#componentCount}'s own, unrelated
     * physical-piece-count meaning.
     */
    private static Map<Race, Integer> moduleSpaceLimitByRace() {
        return Map.of(Race.PROTOSS, 5, Race.TERRAN, 5, Race.ZERG, 3);
    }

    /**
     * {@code SET-BW-008}: each race's own Brood War Faction-Sheet module-space cap ({@code
     * docs/data/bw_modules_spaces.ods}) — Zerg 5, Terran 6, Protoss 6, each strictly larger than its
     * base-game counterpart (three new module types, {@code MOD-BW-110}…{@code 140}).
     */
    private static Map<Race, Integer> broodWarModuleSpaceLimitByRace() {
        return Map.of(Race.ZERG, 5, Race.TERRAN, 6, Race.PROTOSS, 6);
    }

    /**
     * {@code PLAN-BG-015}'s printed per-type order-token counts — identical across every faction
     * (unlike the rest of {@link FactionSheetDef}), so a bare per-{@link OrderType} map suffices
     * without a {@code Faction} dimension. {@code starToken} is {@code 1} only for Mengsk's own
     * Brood War sheet, once Decision D13's Star order exists at all ({@code 0} for a base-game
     * sheet, which never places an {@code OrderType.STAR} token) — the count and the {@code
     * The Sons Of Korhal} Leadership card's own component gate are the same fact by construction
     * (docs/brood-war-plan.md §3 Decision D13).
     */
    private static Map<OrderType, Integer> normalOrderTokenCounts(int starToken) {
        return Map.of(OrderType.BUILD, 2, OrderType.MOBILIZE, 2, OrderType.RESEARCH, 2, OrderType.STAR, starToken);
    }

    /** No special/gold token exists for {@code OrderType.STAR} — see {@link #normalOrderTokenCounts}. */
    private static Map<OrderType, Integer> specialOrderTokenCounts() {
        return Map.of(OrderType.BUILD, 1, OrderType.MOBILIZE, 1, OrderType.RESEARCH, 1, OrderType.STAR, 0);
    }

    /**
     * Every faction's base-game Faction Sheet ({@code SET-BG-*}), consolidated per Decision D2b.
     */
    private static Map<Faction, FactionSheetDef> factionSheets() {
        Map<Faction, FactionSheetDef> sheets = new LinkedHashMap<>();
        Map<Faction, PVector<UnitDefId>> startingUnits = baseStartingUnits();
        Map<Faction, Integer> startingWorkers = baseStartingWorkers();
        Map<Race, Integer> handLimit = combatCardHandLimitByRace();
        Map<Race, Integer> moduleSpaceLimit = moduleSpaceLimitByRace();
        for (Faction faction : Faction.values()) {
            sheets.put(faction, new FactionSheetDef(
                    normalOrderTokenCounts(0),
                    specialOrderTokenCounts(),
                    handLimit.get(faction.race()),
                    startingUnits.get(faction),
                    startingWorkers.get(faction),
                    1,
                    moduleSpaceLimit.get(faction.race()),
                    0));
        }
        return sheets;
    }

    /**
     * Every faction's Brood War Faction Sheet ({@code SET-BW-008}), replacing the core sheet
     * wholesale rather than revising it in place. {@code startingUnits}/{@code startingWorkers}/
     * {@code startingTransports} are structurally unused here — see {@link FactionSheetDef}'s own
     * Javadoc for why (Decision D2b: they move onto the player's chosen Stage I Leadership card,
     * {@code LEAD-BW-060}, a subsystem this milestone doesn't build yet).
     */
    private static Map<Faction, FactionSheetDef> broodWarFactionSheets() {
        Map<Faction, FactionSheetDef> sheets = new LinkedHashMap<>();
        Map<Race, Integer> handLimit = combatCardHandLimitByRace();
        Map<Race, Integer> moduleSpaceLimit = broodWarModuleSpaceLimitByRace();
        for (Faction faction : Faction.values()) {
            sheets.put(faction, new FactionSheetDef(
                    normalOrderTokenCounts(faction == Faction.MENGSK ? 1 : 0),
                    specialOrderTokenCounts(),
                    handLimit.get(faction.race()),
                    TreePVector.empty(),
                    0,
                    0,
                    moduleSpaceLimit.get(faction.race()),
                    1));
        }
        return sheets;
    }

    /**
     * {@code INST-BW-050}: the Infested Command Center — the only installation with a real physical
     * component count independent of any card (BW1). {@code INST-BW-040}'s other two installations
     * authored so far (BW4.4) are each minted only once their own granting Stage I Leadership card
     * resolves (The Overmind, Warp Gate — see {@link InstallationDef}'s own Javadoc), so each gets a
     * {@code componentCount} of 1; the Cerebrate (BW10) still has no entry at all.
     */
    private static Map<InstallationDefId, InstallationDef> installations() {
        Map<InstallationDefId, InstallationDef> installations = new LinkedHashMap<>();
        installations.put(INFESTED_COMMAND_CENTER,
                new InstallationDef(INFESTED_COMMAND_CENTER, Race.ZERG, "Infested Command Center", 2));
        installations.put(OVERMIND_TOKEN, new InstallationDef(OVERMIND_TOKEN, Race.ZERG, "Overmind", 1));
        installations.put(WARP_GATE_TOKEN, new InstallationDef(WARP_GATE_TOKEN, Race.PROTOSS, "Warp Gate", 1));
        return installations;
    }

    /**
     * The five non-Aldaris {@link Faction}s' printed Special Victory objectives ({@code
     * WIN-BG-040}), hand-transcribed from {@code docs/data/special_victory_conditions.json} — see
     * {@link SpecialVictoryObjective}'s own Javadoc for why Aldaris has no entry.
     */
    private static Map<Faction, SpecialVictoryObjective> specialVictoryObjectives() {
        return Map.of(
                Faction.TASSADAR, new SpecialVictoryObjective.ControlsMoreAreasThanEveryOpponent(),
                Faction.RAYNOR, new SpecialVictoryObjective.AreasControlledAtLeast(
                        6, SpecialVictoryObjective.AreaKind.RESOURCE),
                Faction.MENGSK, new SpecialVictoryObjective.FullyControlsDistinctPlanetsAtLeast(2),
                Faction.OVERMIND, new SpecialVictoryObjective.BasesOnDistinctPlanetsAtLeast(3),
                Faction.KERRIGAN, new SpecialVictoryObjective.AreasControlledAtLeast(
                        3, SpecialVictoryObjective.AreaKind.CONQUEST_POINT)
        );
    }
}
