package engine.catalog;

import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.EventCardId;
import engine.state.ModuleType;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.ResourceCardId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The M1 stub catalog (docs/implementation-plan.md M1), grown incrementally as later milestones add
 * real data — as {@link #normalOrderTokenCounts}/{@link #specialOrderTokenCounts} already did, and
 * as M4.1 now does for every unit/building/worker/transport/base/module cost: real printed
 * StarCraft board game numbers, not placeholders (per {@code docs/plans/m4-build-order-plan.md}'s "Decisions
 * locked in" #1). {@link #planets()}/{@link #resourceCards()} are now real base-game galaxy data too
 * (M6.1/M6.10, {@code docs/plans/m6-setup-galaxy-plan.md}'s Decision 1/2) — every planet the
 * physical game's galaxy tiles supply, transcribed from the user's own source material.
 * {@link #eventDeckRemovalCounts()} (M6.1) is real rules text too ({@code SET-BG-060}'s printed
 * 2–5-player table), not placeholder content — it's already fully specified in {@code
 * docs/rules.md}. {@link #factionCardPool()}, {@link #startingUnits()}/{@link #startingWorkers()}/
 * {@link #startingTransports()} (M6.10, {@code docs/data/factions.ods}), and every Combat/
 * Technology/Event card's content are real component data too, transcribed from the user's own
 * source material rather than researched from memory.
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
    public static final BuildingDefId PROTOSS_ROBOTICS_BAY_1 = new BuildingDefId("protoss_robotics_bay_1");
    public static final BuildingDefId PROTOSS_STARGATE_1 = new BuildingDefId("protoss_stargate_1");
    public static final BuildingDefId PROTOSS_STARGATE_2 = new BuildingDefId("protoss_stargate_2");
    public static final BuildingDefId PROTOSS_STARGATE_3 = new BuildingDefId("protoss_stargate_3");

    // -- Planets (M6.1/M6.10: real base-game galaxy tiles, supplied by the user) --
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

    public static final CardId COMBAT_CARD_1 = new CardId(1);
    public static final CardId TECH_CARD_1 = new CardId(2);

    /** {@code RuleId.PLAN_BG_010}: four orders per player per round, constant across BG/BW. */
    public static final int ORDERS_PER_ROUND = 4;

    /**
     * {@code SET-BW-006}'s "18 cards" note confirms the real base-game printed Combat card count,
     * shared identically by both factions of a race (M6.10, {@code docs/data/*_combat_cards.ods}):
     * comfortably above Terran's eight-card starting hand (see {@link #combatCardHandLimit()}), so
     * every race's {@code SetupStep.DRAW_STARTING_HANDS} draw leaves cards behind in the draw pile.
     */
    private static final int COMBAT_CARDS_PER_RACE = 18;

    private CatalogFixtures() {
    }

    /**
     * A catalog covering one card of each {@link CardDef} kind, the real 12-planet base-game
     * galaxy (M6.1/M6.10), plus the real base-game unit/building/worker/transport/base/module cost
     * tables (M4.1).
     */
    public static Catalog m1Stub() {
        return new Catalog(
                cards(),
                units(),
                planets(),
                Map.of(
                        OrderType.BUILD, 2,
                        OrderType.MOBILIZE, 2,
                        OrderType.RESEARCH, 2
                ),
                Map.of(
                        OrderType.BUILD, 1,
                        OrderType.MOBILIZE, 1,
                        OrderType.RESEARCH, 1
                ),
                buildings(),
                workers(),
                transports(),
                bases(),
                modules(),
                resourceCards(),
                permanentResources(),
                eventCards(),
                combatCardHandLimit(),
                ORDERS_PER_ROUND,
                factionCardPool(),
                startingUnits(),
                startingWorkers(),
                startingTransports(),
                eventDeckRemovalCounts(),
                moduleSpaceLimit(),
                specialVictoryObjectives()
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
        return all;
    }

    /**
     * {@code RuleId.GVF_BG_010}'s ground/flying type, {@code RuleId.GVF_BG_020}'s target
     * capabilities, and {@code RuleId.CBT_BG_080}'s support value, transcribed from the user-
     * supplied {@code docs/data/units.csv} (M8.1, docs/plans/m8-combat-core-plan.md's Decision 1) —
     * every base-game unit, all 25 including the Archon. {@link #NO_SUPPORT} marks the five units
     * with nothing printed on the Faction Sheet, distinct from {@link #support}'s printed
     * {@code 0} (the Scourge).
     */
    private static Optional<Integer> support(int value) {
        return Optional.of(value);
    }

    private static final Optional<Integer> NO_SUPPORT = Optional.empty();

    private static Map<UnitDefId, UnitDef> units() {
        return Map.ofEntries(
                // Zerg
                Map.entry(ZERG_ZERGLING, new UnitDef(ZERG_ZERGLING, Race.ZERG, "Zergling", new Cost(1, 0), 9,
                        UnitType.GROUND, true, false, support(1))),
                Map.entry(ZERG_HYDRALISK, new UnitDef(ZERG_HYDRALISK, Race.ZERG, "Hydralisk", new Cost(1, 1), 6,
                        UnitType.GROUND, true, true, support(1))),
                Map.entry(ZERG_ULTRALISK, new UnitDef(ZERG_ULTRALISK, Race.ZERG, "Ultralisk", new Cost(2, 2), 3,
                        UnitType.GROUND, true, false, support(2))),
                Map.entry(ZERG_QUEEN, new UnitDef(ZERG_QUEEN, Race.ZERG, "Queen", new Cost(0, 1), 3,
                        UnitType.FLYING, false, false, NO_SUPPORT)),
                Map.entry(ZERG_DEFILER, new UnitDef(ZERG_DEFILER, Race.ZERG, "Defiler", new Cost(0, 2), 3,
                        UnitType.GROUND, false, false, NO_SUPPORT)),
                Map.entry(ZERG_SCOURGE, new UnitDef(ZERG_SCOURGE, Race.ZERG, "Scourge", new Cost(0, 2), 3,
                        UnitType.FLYING, false, true, support(0))),
                Map.entry(ZERG_MUTALISK, new UnitDef(ZERG_MUTALISK, Race.ZERG, "Mutalisk", new Cost(2, 1), 3,
                        UnitType.FLYING, true, true, support(1))),
                Map.entry(ZERG_GUARDIAN, new UnitDef(ZERG_GUARDIAN, Race.ZERG, "Guardian", new Cost(0, 1), 3,
                        UnitType.FLYING, true, false, support(2))),
                // Terran
                Map.entry(TERRAN_MARINE, new UnitDef(TERRAN_MARINE, Race.TERRAN, "Marine", new Cost(1, 0), 6,
                        UnitType.GROUND, true, true, support(1))),
                Map.entry(TERRAN_FIREBAT, new UnitDef(TERRAN_FIREBAT, Race.TERRAN, "Firebat", new Cost(1, 1), 3,
                        UnitType.GROUND, true, false, support(1))),
                Map.entry(TERRAN_GHOST, new UnitDef(TERRAN_GHOST, Race.TERRAN, "Ghost", new Cost(0, 2), 3,
                        UnitType.GROUND, true, true, support(1))),
                Map.entry(TERRAN_VULTURE, new UnitDef(TERRAN_VULTURE, Race.TERRAN, "Vulture", new Cost(2, 0), 3,
                        UnitType.GROUND, true, true, support(1))),
                Map.entry(TERRAN_GOLIATH, new UnitDef(TERRAN_GOLIATH, Race.TERRAN, "Goliath", new Cost(2, 1), 3,
                        UnitType.GROUND, true, true, support(1))),
                Map.entry(TERRAN_SIEGE_TANK, new UnitDef(TERRAN_SIEGE_TANK, Race.TERRAN, "Siege Tank", new Cost(2, 2), 3,
                        UnitType.GROUND, true, false, support(2))),
                Map.entry(TERRAN_WRAITH, new UnitDef(TERRAN_WRAITH, Race.TERRAN, "Wraith", new Cost(2, 1), 3,
                        UnitType.FLYING, true, true, support(1))),
                Map.entry(TERRAN_SCIENCE_VESSEL, new UnitDef(TERRAN_SCIENCE_VESSEL, Race.TERRAN, "Science Vessel", new Cost(0, 2), 3,
                        UnitType.FLYING, false, false, NO_SUPPORT)),
                Map.entry(TERRAN_BATTLECRUISER, new UnitDef(TERRAN_BATTLECRUISER, Race.TERRAN, "Battlecruiser", new Cost(3, 2), 3,
                        UnitType.FLYING, true, true, support(2))),
                // Protoss
                Map.entry(PROTOSS_ZEALOT, new UnitDef(PROTOSS_ZEALOT, Race.PROTOSS, "Zealot", new Cost(2, 0), 6,
                        UnitType.GROUND, true, false, support(1))),
                Map.entry(PROTOSS_DRAGOON, new UnitDef(PROTOSS_DRAGOON, Race.PROTOSS, "Dragoon", new Cost(2, 1), 3,
                        UnitType.GROUND, true, true, support(1))),
                Map.entry(PROTOSS_HIGH_TEMPLAR, new UnitDef(PROTOSS_HIGH_TEMPLAR, Race.PROTOSS, "High Templar", new Cost(0, 1), 3,
                        UnitType.GROUND, false, false, NO_SUPPORT)),
                Map.entry(PROTOSS_REAVER, new UnitDef(PROTOSS_REAVER, Race.PROTOSS, "Reaver", new Cost(2, 2), 3,
                        UnitType.GROUND, true, false, support(2))),
                Map.entry(PROTOSS_SCOUT, new UnitDef(PROTOSS_SCOUT, Race.PROTOSS, "Scout", new Cost(2, 2), 3,
                        UnitType.FLYING, true, true, support(1))),
                Map.entry(PROTOSS_ARBITER, new UnitDef(PROTOSS_ARBITER, Race.PROTOSS, "Arbiter", new Cost(0, 2), 3,
                        UnitType.FLYING, false, false, NO_SUPPORT)),
                Map.entry(PROTOSS_CARRIER, new UnitDef(PROTOSS_CARRIER, Race.PROTOSS, "Carrier", new Cost(3, 2), 3,
                        UnitType.FLYING, true, true, support(2))),
                Map.entry(PROTOSS_ARCHON, new UnitDef(PROTOSS_ARCHON, Race.PROTOSS, "Archon", new Cost(0, 1), 3,
                        UnitType.GROUND, true, true, support(2)))
        );
    }

    /**
     * The real base-game galaxy's 12 non-homeworld planet tiles (M6.1/M6.10, per-side connector
     * data corrected post-M6.5), transcribed from {@code docs/data/planets.csv} — supplied by the
     * user rather than reconstructed from memory (docs/plans/m6-setup-galaxy-plan.md's Decision
     * 2): printed name, area count, per-area conquest-point value, the printed set of connector
     * sides (the CSV's {@code north}/{@code east}/{@code south}/{@code west} boolean columns, kept
     * as a genuine per-side layout rather than summed into a bare count — {@code GAL-BG-050}'s
     * "any position/orientation" makes which specific sides are printed load-bearing, not just how
     * many), and per-area unit limit. Real per-area resource types/capacities are captured
     * separately ({@link #resourceCards()}) since they key off {@link engine.state.ResourceCardId}
     * rather than living on {@link PlanetDef} itself.
     */
    private static Map<PlanetDefId, PlanetDef> planets() {
        return Map.ofEntries(
                Map.entry(ABADDON, new PlanetDef(ABADDON, "Abaddon", 2, List.of(0, 1),
                        EnumSet.of(Side.EAST, Side.WEST), List.of(3, 4))),
                Map.entry(ANTIGA_PRIME, new PlanetDef(ANTIGA_PRIME, "Antiga Prime", 3, List.of(0, 1, 0),
                        EnumSet.of(Side.NORTH, Side.SOUTH, Side.WEST), List.of(3, 4, 3))),
                Map.entry(BHEKAR_RO, new PlanetDef(BHEKAR_RO, "Bhekar Ro", 3, List.of(0, 0, 0),
                        EnumSet.of(Side.NORTH, Side.SOUTH), List.of(3, 4, 3))),
                Map.entry(BRAKEN, new PlanetDef(BRAKEN, "Braken", 3, List.of(1, 0, 0),
                        EnumSet.of(Side.NORTH, Side.EAST), List.of(4, 3, 2))),
                Map.entry(CHAU_SARA, new PlanetDef(CHAU_SARA, "Chau Sara", 3, List.of(1, 0, 0),
                        EnumSet.of(Side.NORTH, Side.WEST), List.of(3, 4, 3))),
                Map.entry(DYLAR_IV, new PlanetDef(DYLAR_IV, "Dylar IV", 4, List.of(1, 0, 0, 0),
                        EnumSet.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST), List.of(3, 3, 3, 2))),
                Map.entry(HALCYON, new PlanetDef(HALCYON, "Halcyon", 3, List.of(1, 0, 0),
                        EnumSet.of(Side.NORTH, Side.SOUTH), List.of(3, 4, 3))),
                Map.entry(HELIOS, new PlanetDef(HELIOS, "Helios", 4, List.of(0, 1, 0, 1),
                        EnumSet.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST), List.of(4, 2, 3, 2))),
                Map.entry(PRIDEWATER, new PlanetDef(PRIDEWATER, "Pridewater", 3, List.of(0, 0, 0),
                        EnumSet.of(Side.NORTH, Side.SOUTH, Side.WEST), List.of(4, 4, 3))),
                Map.entry(TARSONIS, new PlanetDef(TARSONIS, "Tarsonis", 3, List.of(1, 0, 0),
                        EnumSet.of(Side.NORTH, Side.SOUTH, Side.WEST), List.of(3, 4, 3))),
                Map.entry(TORUS, new PlanetDef(TORUS, "Torus", 4, List.of(0, 0, 0, 2),
                        EnumSet.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST), List.of(2, 4, 2, 2))),
                Map.entry(VYCTOR_V, new PlanetDef(VYCTOR_V, "Vyctor V", 2, List.of(2, 0),
                        EnumSet.of(Side.EAST, Side.SOUTH, Side.WEST), List.of(3, 4)))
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
     * Javadoc already flags for {@code BLG-BG-030}/{@code 040}'s level-ordering (M10 scope) applies
     * here too, so this entry is technically offerable to purchase again like any other level is
     * today, not a new gap this milestone introduces.
     */
    private static Map<BuildingDefId, BuildingDef> buildings() {
        return Map.ofEntries(
                // Zerg
                Map.entry(ZERG_SPAWNING_POOL_1, new BuildingDef(ZERG_SPAWNING_POOL_1, Race.ZERG, "Spawning Pool", 1, new Cost(0, 0), ZERG_ZERGLING, BuildingType.FIRST)),
                Map.entry(ZERG_SPAWNING_POOL_2, new BuildingDef(ZERG_SPAWNING_POOL_2, Race.ZERG, "Spawning Pool", 2, new Cost(1, 0), ZERG_HYDRALISK, BuildingType.FIRST)),
                Map.entry(ZERG_SPAWNING_POOL_3, new BuildingDef(ZERG_SPAWNING_POOL_3, Race.ZERG, "Spawning Pool", 3, new Cost(2, 0), ZERG_ULTRALISK, BuildingType.FIRST)),
                Map.entry(ZERG_QUEENS_NEST_1, new BuildingDef(ZERG_QUEENS_NEST_1, Race.ZERG, "Queen's Nest", 1, new Cost(0, 1), ZERG_QUEEN, BuildingType.SECOND)),
                Map.entry(ZERG_QUEENS_NEST_2, new BuildingDef(ZERG_QUEENS_NEST_2, Race.ZERG, "Queen's Nest", 2, new Cost(0, 2), ZERG_DEFILER, BuildingType.SECOND)),
                Map.entry(ZERG_SPIRE_1, new BuildingDef(ZERG_SPIRE_1, Race.ZERG, "Spire", 1, new Cost(2, 0), ZERG_SCOURGE, BuildingType.THIRD)),
                Map.entry(ZERG_SPIRE_2, new BuildingDef(ZERG_SPIRE_2, Race.ZERG, "Spire", 2, new Cost(1, 1), ZERG_MUTALISK, BuildingType.THIRD)),
                // Terran
                Map.entry(TERRAN_BARRACKS_1, new BuildingDef(TERRAN_BARRACKS_1, Race.TERRAN, "Barracks", 1, new Cost(0, 0), TERRAN_MARINE, BuildingType.FIRST)),
                Map.entry(TERRAN_BARRACKS_2, new BuildingDef(TERRAN_BARRACKS_2, Race.TERRAN, "Barracks", 2, new Cost(1, 1), TERRAN_FIREBAT, BuildingType.FIRST)),
                Map.entry(TERRAN_BARRACKS_3, new BuildingDef(TERRAN_BARRACKS_3, Race.TERRAN, "Barracks", 3, new Cost(1, 0), TERRAN_GHOST, BuildingType.FIRST)),
                Map.entry(TERRAN_FACTORY_1, new BuildingDef(TERRAN_FACTORY_1, Race.TERRAN, "Factory", 1, new Cost(2, 0), TERRAN_VULTURE, BuildingType.SECOND)),
                Map.entry(TERRAN_FACTORY_2, new BuildingDef(TERRAN_FACTORY_2, Race.TERRAN, "Factory", 2, new Cost(1, 1), TERRAN_GOLIATH, BuildingType.SECOND)),
                Map.entry(TERRAN_FACTORY_3, new BuildingDef(TERRAN_FACTORY_3, Race.TERRAN, "Factory", 3, new Cost(1, 1), TERRAN_SIEGE_TANK, BuildingType.SECOND)),
                Map.entry(TERRAN_STARPORT_1, new BuildingDef(TERRAN_STARPORT_1, Race.TERRAN, "Starport", 1, new Cost(1, 1), TERRAN_WRAITH, BuildingType.THIRD)),
                Map.entry(TERRAN_STARPORT_2, new BuildingDef(TERRAN_STARPORT_2, Race.TERRAN, "Starport", 2, new Cost(1, 1), TERRAN_SCIENCE_VESSEL, BuildingType.THIRD)),
                Map.entry(TERRAN_STARPORT_3, new BuildingDef(TERRAN_STARPORT_3, Race.TERRAN, "Starport", 3, new Cost(1, 1), TERRAN_BATTLECRUISER, BuildingType.THIRD)),
                // Protoss
                Map.entry(PROTOSS_GATEWAY_1, new BuildingDef(PROTOSS_GATEWAY_1, Race.PROTOSS, "Gateway", 1, new Cost(0, 0), PROTOSS_ZEALOT, BuildingType.FIRST)),
                Map.entry(PROTOSS_GATEWAY_2, new BuildingDef(PROTOSS_GATEWAY_2, Race.PROTOSS, "Gateway", 2, new Cost(1, 0), PROTOSS_DRAGOON, BuildingType.FIRST)),
                Map.entry(PROTOSS_GATEWAY_3, new BuildingDef(PROTOSS_GATEWAY_3, Race.PROTOSS, "Gateway", 3, new Cost(2, 0), PROTOSS_HIGH_TEMPLAR, BuildingType.FIRST)),
                Map.entry(PROTOSS_ROBOTICS_BAY_1, new BuildingDef(PROTOSS_ROBOTICS_BAY_1, Race.PROTOSS, "Robotics Bay", 1, new Cost(1, 1), PROTOSS_REAVER, BuildingType.SECOND)),
                Map.entry(PROTOSS_STARGATE_1, new BuildingDef(PROTOSS_STARGATE_1, Race.PROTOSS, "Stargate", 1, new Cost(1, 1), PROTOSS_SCOUT, BuildingType.THIRD)),
                Map.entry(PROTOSS_STARGATE_2, new BuildingDef(PROTOSS_STARGATE_2, Race.PROTOSS, "Stargate", 2, new Cost(1, 1), PROTOSS_ARBITER, BuildingType.THIRD)),
                Map.entry(PROTOSS_STARGATE_3, new BuildingDef(PROTOSS_STARGATE_3, Race.PROTOSS, "Stargate", 3, new Cost(1, 1), PROTOSS_CARRIER, BuildingType.THIRD))
        );
    }

    /**
     * One printed Combat card's real text (M6.10, {@code docs/data/*_combat_cards.ods}), index
     * 0 = printed card number 1. Combat cards carry no printed name on the physical component (only
     * a race + number), so {@link #factionDecks()} synthesizes {@code printedName} from the race and
     * this list's index; {@code cardText} is verbatim, {@code ""} for cards with no printed ability.
     * Combat values ({@code RuleId.CBT_BG_110}…{@code RuleId.CBT_BG_130}) arrive alongside, in
     * {@link #combatCardValues(Race)} — a separate list rather than folded into this one, since M8.1
     * never reads {@code cardText} (docs/plans/m8-combat-core-plan.md's own M8/M9 seam) and this list
     * predates M8.1 by two milestones.
     */
    private static final List<String> PROTOSS_COMBAT_CARD_TEXT = List.of(
            "",
            "",
            "",
            "",
            "If your front-line unit is a Dragoon, gain +1 attack vs. a flying unit.",
            "",
            "Gain +1 attack vs. a flying unit.",
            "",
            "Gain +1 attack vs. a flying unit.",
            "",
            "",
            "Ground Splash Damage",
            "Ground/Flying Splash Damage",
            "If your front-line unit is an Archon, gain Ground/Flying Splash Damage.",
            "If your front-line unit is an Archon, gain Ground/Flying Splash Damage.",
            "Ground Splash Damage",
            "Gain +1 health.",
            "Gain +1 health."
    );

    private static final List<String> TERRAN_COMBAT_CARD_TEXT = List.of(
            "",
            "Gain +1 attack vs. a flying unit.",
            "Gain +1 attack vs. a flying unit.",
            "Ground Splash Damage This splash damage can only destroy a Marine, Zealot, or Zergling unit.",
            "",
            "Ground Splash Damage This splash damage can only destroy a Marine, Zealot, or Zergling unit.",
            "",
            "",
            "If your front-line unit is a Goliath, gain +2 attack vs. a flying unit.",
            "Gain +1 attack vs. a flying unit.",
            "If your front-line unit is a Battlecruiser, gain +1 health.",
            "If your front-line unit is a Battlecruiser, gain +1 health and +1 attack.",
            "If your front-line unit is a Battlecruiser, gain +1 attack.",
            "If your front-line unit is a Battlecruiser, gain +1 attack.",
            "If your front-line unit is a Goliath, gain +1 attack vs. a flying unit.",
            "If your front-line unit is a Siege Tank, gain +1 attack.",
            "Gain +1 health and, if able, move one worker from your Worker Pool to your Unavailable Pool.",
            "Gain +1 health and, if able, move one worker from your Worker Pool to your Unavailable Pool."
    );

    private static final List<String> ZERG_COMBAT_CARD_TEXT = List.of(
            "",
            "",
            "",
            "",
            "If your front-line unit is a Hydralisk, gain +1 attack vs. a flying unit.",
            "Gain +1 attack vs. a flying unit.",
            "If your front-line unit is an Ultralisk, gain +1 health.",
            "",
            "If your front-line unit is an Ultralisk, gain +1 health.",
            "End of the Destroy Units Step: If your front-line unit was not destroyed, destroy it. If this happens, and your opponent's front-line unit is flying, it is also destroyed. This does not trigger any Splash Damage abilities.",
            "End of the Destroy Units Step: If your front-line unit was not destroyed, destroy it. If this happens, and your opponent's front-line unit is flying, it is also destroyed. This does not trigger any Splash Damage abilities.",
            "End of the Destroy Units Step: If your front-line unit was not destroyed, destroy it. If this happens, and your opponent's front-line unit is flying, it is also destroyed. This does not trigger any Splash Damage abilities.",
            "",
            "Ground Splash Damage This splash damage can only destroy a Marine, Zealot, or Zergling unit.",
            "Ground Splash Damage This splash damage can only destroy a Marine, Zealot, or Zergling unit.",
            "Ground Splash Damage This splash damage can only destroy a Marine, Zealot, or Zergling unit.",
            "Gain +1 attack if you have at least one supporting unit in this skirmish.",
            "Gain +1 attack if you have at least one supporting unit in this skirmish."
    );

    /**
     * A printed Combat card's major/minor values and matching-unit icons (M8.1, {@code
     * docs/data/*_combat_cards.ods}), aligned index-for-index with {@link #combatCardText(Race)} —
     * see {@link #toCombatCard}. Split {@link Standard}/{@link Reinforcement} the same way {@link
     * CardDef.CombatCard} itself is (docs/plans/m8-combat-core-plan.md's Decision 4), so a
     * reinforcement's blank printed value columns never need a placeholder number.
     */
    private sealed interface CombatCardValues {
        record Standard(
                int majorAttack, int majorHealth, int minorAttack, int minorHealth, UnitIconSet matchingUnits,
                PVector<Ability> abilities)
                implements CombatCardValues {
        }

        record Reinforcement(UnitIconSet matchingUnits, boolean matchesSupportUnits, PVector<Ability> abilities)
                implements CombatCardValues {
        }
    }

    private static final PVector<Ability> NO_ABILITIES = TreePVector.empty();

    /** M9.2: {@code CardDef.CombatCard}'s {@code abilities} list, hand-transcribed per card against {@code cardText}. */
    private static PVector<Ability> abilities(Ability... a) {
        return TreePVector.from(List.of(a));
    }

    /** {@code RuleId.KEY_BG_110} **Gain**, gated by every one of {@code conditions} ({@code RuleId.KEY_BG_070} **vs.** among them). */
    private static Ability.Gain gain(int attackBonus, int healthBonus, GainCondition... conditions) {
        return new Ability.Gain(attackBonus, healthBonus, TreePVector.from(List.of(conditions)));
    }

    /** {@code RuleId.KEY_BG_050} **Cancel** (M9.3): Hallucination/EMP Shockwave. */
    private static Ability.Cancel cancel(CombatCardSlot target) {
        return new Ability.Cancel(target);
    }

    /** {@code BTL-BG-210}'s own timing card (M9.3): the three Scourge standard cards. */
    private static Ability.Scourge scourge() {
        return new Ability.Scourge();
    }

    /** {@code BTL-BG-210}'s own timing card (M9.3): Spawn Broodling. */
    private static Ability.SpawnBroodling spawnBroodling(UnitDefId... eligibleTargets) {
        return new Ability.SpawnBroodling(icons(eligibleTargets));
    }

    /** {@code RuleId.KEY_BG_020} **Cloaking** (M9.4): Burrow, Cloaking Field. */
    private static Ability.GrantsCloaking grantsCloaking(UnitDefId... targets) {
        return new Ability.GrantsCloaking(icons(targets));
    }

    /** {@code RuleId.KEY_BG_040} **Detector** (M9.4): Ensnare, Psionic Storm, Plague. */
    private static Ability.GrantsDetector grantsDetector() {
        return new Ability.GrantsDetector();
    }

    /** {@code RuleId.GVF_BG_020} capability stripping (M9.4): Lockdown. */
    private static Ability.StripsOpposingCapability stripsOpposingCapability(boolean ground, boolean air, UnitDefId... targets) {
        return new Ability.StripsOpposingCapability(icons(targets), ground, air);
    }

    /** {@code RuleId.GVF_BG_020} capability stripping (M9.4): Dark Swarm. */
    private static Ability.StripsGroundCapabilityExcept stripsGroundCapabilityExcept(UnitDefId... exempt) {
        return new Ability.StripsGroundCapabilityExcept(icons(exempt));
    }

    /** {@code RuleId.GVF_BG_060} support nullification (M9.4): Ensnare. */
    private static Ability.NullifiesOpposingSupport nullifiesOpposingSupport() {
        return new Ability.NullifiesOpposingSupport();
    }

    /** {@code RuleId.BTL_BG_160} absolute override (M9.4): Stasis Field. */
    private static Ability.SetsBothAttackToZero setsBothAttackToZero() {
        return new Ability.SetsBothAttackToZero();
    }

    /** {@code RuleId.KEY_BG_110}: "if your front-line unit is a/an X". */
    private static GainCondition ownFrontLineIs(UnitDefId unit) {
        return new GainCondition.OwnFrontLineIs(unit);
    }

    /** {@code RuleId.KEY_BG_070} **vs.**: "vs. a ground/flying unit". */
    private static GainCondition vsOpposingType(UnitType type) {
        return new GainCondition.OpposingFrontLineType(type);
    }

    /** "if you have at least one supporting unit in this skirmish" (Zerg Combat 17/18). */
    private static GainCondition ownSupportPresent() {
        return new GainCondition.OwnSupportingUnitPresent();
    }

    /** "if you have a base in the area of the battle" (Bunker, Shield Battery, Sunken Colony). */
    private static GainCondition ownBaseInArea() {
        return new GainCondition.OwnBaseInBattleArea();
    }

    /** {@code KEY-BG-130} (M9.5): "if you have a [unit] supporting" (Defense Matrix). */
    private static GainCondition ownSupportUnitIs(UnitDefId unit) {
        return new GainCondition.OwnSupportingUnitIs(unit);
    }

    /** {@code KEY-BG-130} (M9.5): "when you are the attacker" (Metabolic Boost). */
    private static GainCondition isAttacker() {
        return new GainCondition.IsAttacker();
    }

    /** {@code RuleId.KEY_BG_120} (M9.5): Increased Carrier/Reaver Capacity, Nuke. */
    private static Ability.ReturnsToTechnologyDeck returnsToTechnologyDeck() {
        return new Ability.ReturnsToTechnologyDeck();
    }

    /** {@code KEY-BG-140}…{@code 220} **Splash damage** (M9.7): unconditional, no further icon restriction beyond {@code restriction}. */
    private static Ability.Splash splash(SplashRestriction restriction) {
        return new Ability.Splash(restriction);
    }

    /** Splash damage (M9.7), restricted to {@code eligibleTargets} — "this splash damage can only destroy a ..." cards. */
    private static Ability.Splash splash(SplashRestriction restriction, UnitDefId... eligibleTargets) {
        return new Ability.Splash(restriction, icons(eligibleTargets));
    }

    /** Splash damage (M9.7), gated by {@code conditions} — "if your front-line unit is an Archon, gain..." cards. */
    private static Ability.Splash splash(SplashRestriction restriction, GainCondition... conditions) {
        return new Ability.Splash(restriction, UnitIconSet.any(), false, TreePVector.from(List.of(conditions)), false);
    }

    /** {@code KEY-BG-150}'s own override (M9.7, Plague): triggers regardless of whether a unit was destroyed this skirmish. */
    private static Ability.Splash splashAlwaysTriggers(SplashRestriction restriction) {
        return new Ability.Splash(restriction, UnitIconSet.any(), true, TreePVector.empty(), false);
    }

    /**
     * Splash damage (M9.8, Spider Mines): "if none of your opponent's units in this skirmish have
     * the Detector ability, gain Ground Splash Damage" — {@code Ability.Splash.
     * requiresOpposingLacksDetector}'s own dedicated gate, distinct from {@code conditions}.
     */
    private static Ability.Splash splashIfOpposingLacksDetector(SplashRestriction restriction) {
        return new Ability.Splash(restriction, UnitIconSet.any(), false, TreePVector.empty(), true);
    }

    /** {@code BTL-BG-210}'s own timing card (M9.7, Nuke): schedules two extra Step-8 casualties if the front line survived. */
    private static Ability.NukeExtraCasualties nukeExtraCasualties() {
        return new Ability.NukeExtraCasualties();
    }

    /** {@code BTL-BG-030} (M9.5, Observers): pay {@code cost} for whole-battle Detector. */
    private static Ability.GrantsBattleWideDetectorForCost grantsBattleWideDetectorForCost(int mineralCost, int gasCost) {
        return new Ability.GrantsBattleWideDetectorForCost(new Cost(mineralCost, gasCost));
    }

    /** {@code BTL-BG-030} (M9.5, Scanner Sweep): return this card for whole-battle Detector. */
    private static Ability.GrantsBattleWideDetectorForCardReturn grantsBattleWideDetectorForCardReturn() {
        return new Ability.GrantsBattleWideDetectorForCardReturn();
    }

    /** {@code BTL-BG-030} (M9.5, Consume): if {@code requiredUnit} is present, destroy to draw {@code cardsDrawn}. */
    private static Ability.DestroyForCombatCards destroyForCombatCards(int cardsDrawn, UnitDefId requiredUnit) {
        return new Ability.DestroyForCombatCards(icons(requiredUnit), cardsDrawn);
    }

    /** {@code KEY-BG-130} (M9.5, Cloaking Field — Protoss): conditioned on a supporting {@code requiredSupportingUnit}. */
    private static Ability.GrantsCloakingIfSupportingUnitPresent grantsCloakingIfSupporting(
            UnitDefId requiredSupportingUnit, UnitDefId... targets) {
        return new Ability.GrantsCloakingIfSupportingUnitPresent(requiredSupportingUnit, icons(targets));
    }

    /** {@code KEY-BG-130} (M9.5, Parasite): conditioned on {@code requiredUnit} present (front-line or supporting). */
    private static Ability.GrantsDetectorIfUnitPresent grantsDetectorIfUnitPresent(UnitDefId requiredUnit) {
        return new Ability.GrantsDetectorIfUnitPresent(icons(requiredUnit));
    }

    /** {@code KEY-BG-130} (M9.5, Recall): {@code engine.effect.HookPoint#AFTER_MOBILIZE_MOVE}. */
    private static Ability.RecallsOneUnit recallsOneUnit(UnitDefId destinationRequiresUnit) {
        return new Ability.RecallsOneUnit(destinationRequiresUnit);
    }

    private static CombatCardValues standard(
            int majorAttack, int majorHealth, int minorAttack, int minorHealth, UnitDefId... matchingUnits) {
        return standard(majorAttack, majorHealth, minorAttack, minorHealth, NO_ABILITIES, matchingUnits);
    }

    private static CombatCardValues standard(
            int majorAttack, int majorHealth, int minorAttack, int minorHealth, PVector<Ability> abilities,
            UnitDefId... matchingUnits) {
        return new CombatCardValues.Standard(
                majorAttack, majorHealth, minorAttack, minorHealth, icons(matchingUnits), abilities);
    }

    private static CombatCardValues reinforcement(UnitIconSet matchingUnits, boolean matchesSupportUnits) {
        return reinforcement(matchingUnits, matchesSupportUnits, NO_ABILITIES);
    }

    private static CombatCardValues reinforcement(
            UnitIconSet matchingUnits, boolean matchesSupportUnits, PVector<Ability> abilities) {
        return new CombatCardValues.Reinforcement(matchingUnits, matchesSupportUnits, abilities);
    }

    private static CombatCardValues reinforcement(boolean matchesSupportUnits, UnitDefId... matchingUnits) {
        return reinforcement(icons(matchingUnits), matchesSupportUnits, NO_ABILITIES);
    }

    private static CombatCardValues reinforcement(
            boolean matchesSupportUnits, PVector<Ability> abilities, UnitDefId... matchingUnits) {
        return reinforcement(icons(matchingUnits), matchesSupportUnits, abilities);
    }

    private static UnitIconSet icons(UnitDefId... units) {
        return UnitIconSet.of(units);
    }

    /** {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}, index 0 = printed card number 1 — see {@link #PROTOSS_COMBAT_CARD_TEXT}. */
    private static final List<CombatCardValues> PROTOSS_COMBAT_CARD_VALUES = List.of(
            standard(6, 7, 2, 5, PROTOSS_ZEALOT),
            standard(7, 5, 2, 5, PROTOSS_ZEALOT),
            standard(5, 6, 2, 5, PROTOSS_ZEALOT),
            standard(5, 7, 1, 6, PROTOSS_ZEALOT, PROTOSS_DRAGOON),
            standard(6, 6, 1, 6, abilities(gain(1, 0, ownFrontLineIs(PROTOSS_DRAGOON), vsOpposingType(UnitType.FLYING))),
                    PROTOSS_ZEALOT, PROTOSS_DRAGOON),
            standard(8, 7, 3, 4, PROTOSS_SCOUT, PROTOSS_DRAGOON),
            standard(7, 7, 3, 4, abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), PROTOSS_SCOUT, PROTOSS_DRAGOON),
            standard(7, 8, 4, 3, PROTOSS_SCOUT),
            standard(7, 8, 4, 3, abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), PROTOSS_SCOUT),
            standard(7, 8, 3, 4, PROTOSS_CARRIER, PROTOSS_REAVER),
            standard(8, 8, 3, 4, PROTOSS_CARRIER, PROTOSS_REAVER),
            standard(8, 8, 2, 5, abilities(splash(SplashRestriction.GROUND)), PROTOSS_ARCHON, PROTOSS_REAVER),
            standard(9, 8, 5, 2, abilities(splash(SplashRestriction.GROUND_OR_FLYING)), PROTOSS_ARCHON),
            standard(9, 8, 5, 2, abilities(splash(SplashRestriction.GROUND_OR_FLYING, ownFrontLineIs(PROTOSS_ARCHON))),
                    PROTOSS_CARRIER, PROTOSS_ARCHON),
            standard(8, 9, 2, 5, abilities(splash(SplashRestriction.GROUND_OR_FLYING, ownFrontLineIs(PROTOSS_ARCHON))),
                    PROTOSS_CARRIER, PROTOSS_ARCHON),
            standard(7, 7, 3, 4, abilities(splash(SplashRestriction.GROUND)), PROTOSS_REAVER),
            reinforcement(UnitIconSet.any(), false, abilities(gain(0, 1))),
            reinforcement(UnitIconSet.any(), false, abilities(gain(0, 1)))
    );

    /** {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}, index 0 = printed card number 1 — see {@link #TERRAN_COMBAT_CARD_TEXT}. */
    private static final List<CombatCardValues> TERRAN_COMBAT_CARD_VALUES = List.of(
            standard(6, 4, 2, 5, TERRAN_MARINE, TERRAN_GHOST, TERRAN_FIREBAT),
            standard(5, 4, 2, 5, abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), TERRAN_MARINE, TERRAN_GHOST),
            standard(5, 5, 2, 5, abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), TERRAN_MARINE, TERRAN_GHOST),
            standard(6, 6, 3, 4, abilities(splash(SplashRestriction.GROUND, TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING)),
                    TERRAN_FIREBAT, TERRAN_MARINE),
            standard(5, 5, 3, 4, TERRAN_FIREBAT, TERRAN_MARINE),
            standard(6, 5, 4, 3, abilities(splash(SplashRestriction.GROUND, TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING)),
                    TERRAN_VULTURE, TERRAN_FIREBAT),
            standard(6, 6, 4, 3, TERRAN_VULTURE, TERRAN_FIREBAT),
            standard(5, 6, 3, 4, TERRAN_VULTURE, TERRAN_GHOST),
            standard(6, 7, 3, 4, abilities(gain(2, 0, ownFrontLineIs(TERRAN_GOLIATH), vsOpposingType(UnitType.FLYING))),
                    TERRAN_GOLIATH, TERRAN_WRAITH),
            standard(6, 7, 3, 4, abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), TERRAN_GOLIATH, TERRAN_WRAITH),
            standard(7, 7, 4, 3, abilities(gain(0, 1, ownFrontLineIs(TERRAN_BATTLECRUISER))), TERRAN_BATTLECRUISER, TERRAN_WRAITH),
            standard(7, 8, 4, 3, abilities(gain(1, 1, ownFrontLineIs(TERRAN_BATTLECRUISER))), TERRAN_BATTLECRUISER, TERRAN_WRAITH),
            standard(7, 8, 5, 2, abilities(gain(1, 0, ownFrontLineIs(TERRAN_BATTLECRUISER))), TERRAN_BATTLECRUISER, TERRAN_SIEGE_TANK),
            standard(8, 8, 5, 2, abilities(gain(1, 0, ownFrontLineIs(TERRAN_BATTLECRUISER))), TERRAN_BATTLECRUISER, TERRAN_SIEGE_TANK),
            standard(7, 7, 2, 5, abilities(gain(1, 0, ownFrontLineIs(TERRAN_GOLIATH), vsOpposingType(UnitType.FLYING))),
                    TERRAN_VULTURE, TERRAN_GOLIATH, TERRAN_SIEGE_TANK),
            standard(7, 8, 2, 5, abilities(gain(1, 0, ownFrontLineIs(TERRAN_SIEGE_TANK))), TERRAN_GOLIATH, TERRAN_SIEGE_TANK),
            // "...and, if able, move one worker from your Worker Pool to your Unavailable Pool" has
            // no home in state yet (no rule ID names an "Unavailable Pool" — a genuine gap, distinct
            // from KEY-BG-120's Finding 3); only the Gain(0, 1) portion is authored here.
            reinforcement(false, abilities(gain(0, 1)),
                    TERRAN_BATTLECRUISER, TERRAN_WRAITH, TERRAN_SCIENCE_VESSEL, TERRAN_VULTURE, TERRAN_SIEGE_TANK, TERRAN_GOLIATH),
            reinforcement(false, abilities(gain(0, 1)),
                    TERRAN_BATTLECRUISER, TERRAN_WRAITH, TERRAN_SCIENCE_VESSEL, TERRAN_VULTURE, TERRAN_SIEGE_TANK, TERRAN_GOLIATH)
    );

    /** {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}, index 0 = printed card number 1 — see {@link #ZERG_COMBAT_CARD_TEXT}. */
    private static final List<CombatCardValues> ZERG_COMBAT_CARD_VALUES = List.of(
            standard(4, 5, 4, 3, ZERG_ZERGLING),
            standard(5, 4, 4, 3, ZERG_ZERGLING),
            standard(6, 3, 4, 3, ZERG_ZERGLING),
            standard(5, 5, 1, 6, ZERG_ZERGLING, ZERG_HYDRALISK),
            standard(5, 6, 1, 6, abilities(gain(1, 0, ownFrontLineIs(ZERG_HYDRALISK), vsOpposingType(UnitType.FLYING))),
                    ZERG_ZERGLING, ZERG_HYDRALISK),
            standard(6, 6, 2, 5, abilities(gain(1, 0, vsOpposingType(UnitType.FLYING))), ZERG_HYDRALISK),
            standard(8, 7, 3, 4, abilities(gain(0, 1, ownFrontLineIs(ZERG_ULTRALISK))), ZERG_ULTRALISK, ZERG_GUARDIAN),
            standard(7, 8, 3, 4, ZERG_ULTRALISK, ZERG_GUARDIAN),
            standard(8, 8, 5, 2, abilities(gain(0, 1, ownFrontLineIs(ZERG_ULTRALISK))), ZERG_ULTRALISK, ZERG_GUARDIAN),
            standard(0, 8, 5, 2, abilities(scourge()), ZERG_SCOURGE),
            standard(0, 8, 5, 2, abilities(scourge()), ZERG_SCOURGE),
            standard(0, 9, 5, 2, abilities(scourge()), ZERG_SCOURGE),
            standard(7, 6, 2, 5, ZERG_MUTALISK, ZERG_HYDRALISK),
            standard(7, 8, 3, 4, abilities(splash(SplashRestriction.GROUND, TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING)),
                    ZERG_MUTALISK),
            standard(7, 7, 3, 4, abilities(splash(SplashRestriction.GROUND, TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING)),
                    ZERG_MUTALISK),
            standard(8, 7, 3, 4, abilities(splash(SplashRestriction.GROUND, TERRAN_MARINE, PROTOSS_ZEALOT, ZERG_ZERGLING)),
                    ZERG_MUTALISK),
            reinforcement(UnitIconSet.any(), false, abilities(gain(1, 0, ownSupportPresent()))),
            reinforcement(UnitIconSet.any(), false, abilities(gain(1, 0, ownSupportPresent())))
    );

    private static List<CombatCardValues> combatCardValues(Race race) {
        return switch (race) {
            case ZERG -> ZERG_COMBAT_CARD_VALUES;
            case TERRAN -> TERRAN_COMBAT_CARD_VALUES;
            case PROTOSS -> PROTOSS_COMBAT_CARD_VALUES;
        };
    }

    private static CardDef.CombatCard toCombatCard(CardId id, String printedName, CombatCardValues values, String cardText) {
        return switch (values) {
            case CombatCardValues.Standard s -> new CardDef.CombatCard.Standard(
                    id, printedName, s.majorAttack(), s.majorHealth(), s.minorAttack(), s.minorHealth(),
                    s.matchingUnits(), cardText, s.abilities());
            case CombatCardValues.Reinforcement r -> new CardDef.CombatCard.Reinforcement(
                    id, printedName, r.matchingUnits(), r.matchesSupportUnits(), cardText, r.abilities());
        };
    }

    /**
     * One printed Technology card (M6.10, {@code docs/data/*_tech_cards.ods}): {@code name} is the
     * printed {@code techName}/{@code printedName} (shared across every copy); {@code outcome} is
     * derived from the source data's {@code type} column ({@code play_area} → {@link
     * TechnologyOutcome.PermanentPlayAreaEffect}; {@code standard}/{@code reinforcement} → {@link
     * TechnologyOutcome.JoinsCombatDeckAsStandard}/{@link TechnologyOutcome.JoinsCombatDeckAsReinforcement},
     * per {@code RCH-BG-060} — a Technology card in a Combat deck is a Combat card, so M8.1 carries
     * its printed combat values too). A named technology with multiple printed copies appears as
     * multiple {@code TechCardSpec} entries, mirroring the physical deck; some copies print distinct
     * values (e.g. Increased Carrier Capacity's three copies), so each is transcribed individually
     * rather than looped. A {@code play_area} row's {@code matching_units} column is never
     * transcribed: that card is never played into a skirmish, so the fact is structurally inert.
     */
    private record TechCardSpec(String name, int mineralCost, int gasCost, TechnologyOutcome outcome, String cardText) {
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
                new TechnologyOutcome.PermanentPlayAreaEffect(abilities, Optional.empty()), cardText);
    }

    /**
     * {@code RuleId.BLG_BG_070}…{@code 090}: a tech-required unit's Build-order unlock (Summon
     * Archon/Guardian Aspect) — the whole printed text is the unlock itself, so there are no
     * separate {@code Ability} instances to author here (M9.8's {@code
     * AbilityAuthoringAuditTest.DELIBERATELY_DEFERRED}).
     */
    private static TechCardSpec techPlayAreaUnlock(
            String name, int mineralCost, int gasCost, String cardText, TechRequiredUnitUnlock unlock) {
        return new TechCardSpec(
                name, mineralCost, gasCost,
                new TechnologyOutcome.PermanentPlayAreaEffect(NO_ABILITIES, Optional.of(unlock)), cardText);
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
            // authored below via techPlayAreaUnlock (M10.1) rather than an Ability: M9.8's own
            // authoring audit (engine.catalog.AbilityAuthoringAuditTest) confirms this card's whole
            // printed text gates Command.BuildUnit legality (engine.query.ConstructionQuery), not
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
            // "gain +3 attack vs. an Archon unit or +1 attack vs. any other Protoss unit" needs a
            // GainCondition this milestone's own vocabulary doesn't have (a specific-opposing-unit
            // or opposing-race gate, distinct from KEY-BG-070's ground/flying "vs."); only the
            // Cancel(REINFORCEMENT) portion is authored here, mirroring M9.2's own "author what the
            // vocabulary covers, leave the rest of cardText for later" treatment.
            techReinforcement("EMP Shockwave", 0, 2, icons(TERRAN_SCIENCE_VESSEL), true,
                    "Cancel your opponent's Reinforcement card. In addition, gain +3 attack vs. an Archon unit or +1 attack vs. any other Protoss unit.",
                    abilities(cancel(CombatCardSlot.REINFORCEMENT))),
            // "gain +3 attack vs. an Archon unit or +1 attack vs. any other Protoss unit" needs a
            // GainCondition this milestone's own vocabulary doesn't have (a specific-opposing-unit
            // or opposing-race gate, distinct from KEY-BG-070's ground/flying "vs."); only the
            // Cancel(REINFORCEMENT) portion is authored here, mirroring M9.2's own "author what the
            // vocabulary covers, leave the rest of cardText for later" treatment.
            techReinforcement("EMP Shockwave", 0, 2, icons(TERRAN_SCIENCE_VESSEL), true,
                    "Cancel your opponent's Reinforcement card. In addition, gain +3 attack vs. an Archon unit or +1 attack vs. any other Protoss unit.",
                    abilities(cancel(CombatCardSlot.REINFORCEMENT))),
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
            // M9.8: closed via Ability.Splash.requiresOpposingLacksDetector, a dedicated gate rather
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
            // authored below via techPlayAreaUnlock (M10.1) rather than an Ability: M9.8's own
            // authoring audit (engine.catalog.AbilityAuthoringAuditTest) confirms this card's whole
            // printed text gates Command.BuildUnit legality (engine.query.ConstructionQuery), not
            // battle/Mobilize-time behavior, so its abilities list stays deliberately empty.
            techPlayAreaUnlock("Guardian Aspect", 0, 1,
                    "After purchasing, place in your play area. You may now build Guardian units by paying 1 gas and destroying one friendly Mutalisk on the active planet.",
                    new TechRequiredUnitUnlock(ZERG_GUARDIAN, new Cost(0, 1), ZERG_MUTALISK, 1)),
            techReinforcement("Improved Carapace", 1, 1, UnitIconSet.any(), false, "Gain +1 health.", abilities(gain(0, 1))),
            techReinforcement("Improved Carapace", 1, 1, UnitIconSet.any(), false, "Gain +1 health.", abilities(gain(0, 1))),
            techStandard("Improved Flyer Attack", 1, 1, 9, 8, 5, 4, ZERG_GUARDIAN, ""),
            techStandard("Improved Flyer Attack", 1, 1, 10, 8, 5, 4, ZERG_GUARDIAN, ""),
            // "has sufficient strength vs. an enemy ground unit" reads as KEY-BG-070's own "vs."
            // gate (GainCondition.OpposingFrontLineType(GROUND)) — the same condition Sunken Colony
            // already uses for its own "vs. a ground unit" text — combined with "when you are the
            // attacker" (GainCondition.IsAttacker, new this milestone) and "your front-line Zergling"
            // (OwnFrontLineIs).
            techPlayArea("Metabolic Boost", 0, 2,
                    "After purchasing, place in your play area. When you are the attacker, gain +2 health in each skirmish that your front-line Zergling has sufficient strength vs. an enemy ground unit.",
                    abilities(gain(0, 2, isAttacker(), ownFrontLineIs(ZERG_ZERGLING), vsOpposingType(UnitType.GROUND)))),
            // The "opponent must play his Combat cards faceup" clause needs
            // HookPoint.CARD_PLAY_CONSTRAINTS, whose only other named consumer (Advanced
            // Reconnaissance) isn't in the shipped card data either — no real Step-6 command exists
            // yet to enforce "played face-up" at all. Only the Detector-grant portion is authored,
            // mirroring M9.2/M9.3's own "author what the vocabulary covers" treatment.
            techPlayArea("Parasite", 0, 2,
                    "After purchasing, place in your play area. Your Queen units gain Detector. In addition when you are the defender, your opponent must play his Combat cards faceup in skirmishes containing your Queen unit(s).",
                    abilities(grantsDetectorIfUnitPresent(ZERG_QUEEN))),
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

    private static String raceDisplayName(Race race) {
        return switch (race) {
            case ZERG -> "Zerg";
            case TERRAN -> "Terran";
            case PROTOSS -> "Protoss";
        };
    }

    private static List<String> combatCardText(Race race) {
        return switch (race) {
            case ZERG -> ZERG_COMBAT_CARD_TEXT;
            case TERRAN -> TERRAN_COMBAT_CARD_TEXT;
            case PROTOSS -> PROTOSS_COMBAT_CARD_TEXT;
        };
    }

    private static List<TechCardSpec> techCards(Race race) {
        return switch (race) {
            case ZERG -> ZERG_TECH_CARDS;
            case TERRAN -> TERRAN_TECH_CARDS;
            case PROTOSS -> PROTOSS_TECH_CARDS;
        };
    }

    /**
     * Each {@link Faction}'s real Combat+Technology deck (M6.1's {@code factionCardPool}, {@code
     * SET-BG-090}), transcribed from {@code docs/data/*_combat_cards.ods}/{@code
     * *_tech_cards.ods} — supplied by the user (M6.10, per {@code docs/plans/m6-setup-galaxy-plan.md}'s
     * Decision 2), not researched from memory. The two factions sharing a {@link Race} take
     * identical card content ({@code SET-BW-006}'s "Terran Combat 4" naming — not "Raynor Combat
     * 4" — confirms the physical deck is printed per-race, not per-faction), each getting its own
     * globally unique {@link CardId} copies since {@code CORE-BG-020} allows both factions of a
     * race in the same game, each needing an independently shufflable deck. Names, costs,
     * deck-composition counts, and printed text per {@code docs/plans/m6-setup-galaxy-plan.md}'s
     * Decision 1; combat values ({@code RuleId.CBT_BG_110}…{@code RuleId.CBT_BG_130}) arrived at M8.1 via
     * {@link #combatCardValues(Race)}/{@link #toCombatCard}.
     */
    private static Map<Faction, PVector<CardDef>> factionDecks() {
        Map<Faction, PVector<CardDef>> decks = new LinkedHashMap<>();
        int nextId = 3;
        for (Faction faction : Faction.values()) {
            Race race = faction.race();
            List<CardDef> deck = new ArrayList<>();
            List<String> combatText = combatCardText(race);
            List<CombatCardValues> combatValues = combatCardValues(race);
            for (int i = 1; i <= COMBAT_CARDS_PER_RACE; i++) {
                CardId id = new CardId(nextId++);
                String name = raceDisplayName(race) + " Combat " + i;
                deck.add(toCombatCard(id, name, combatValues.get(i - 1), combatText.get(i - 1)));
            }
            for (TechCardSpec spec : techCards(race)) {
                CardId id = new CardId(nextId++);
                deck.add(new CardDef.TechnologyCard(
                        id, spec.name(), spec.name(), new Cost(spec.mineralCost(), spec.gasCost()),
                        spec.outcome(), spec.cardText()));
            }
            decks.put(faction, TreePVector.from(deck));
        }
        return decks;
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
     * {@code GAL-BG-140}'s per-faction starting-unit roster — real component data (M6.10, {@code
     * docs/data/factions.ods}), transcribed from each faction's own Faction Sheet.
     */
    private static Map<Faction, PVector<UnitDefId>> startingUnits() {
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
     * {@code GAL-BG-150}'s starting Worker Pool count — real component data (M6.10, {@code
     * docs/data/factions.ods}), genuinely per-{@link Faction} (Aldaris 7 vs Tassadar 8, both
     * {@link Race#PROTOSS}; Overmind 8 vs Kerrigan 7, both {@link Race#ZERG}), per {@link Catalog}'s
     * own Javadoc.
     */
    private static Map<Faction, Integer> startingWorkers() {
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
     * {@code GAL-BG-140}/{@code GAL-BW-145}'s "single starting transport" — real per-faction Setup
     * data (M6.10, {@code docs/data/factions.ods}) even though every faction prints the same value:
     * {@code Command.PlaceStartingForces}'s single bare {@code transportRoute} field already
     * enforces "exactly one" structurally, so nothing reads this dynamically today, but it is still
     * real printed data worth capturing rather than an unrecorded assumption.
     */
    private static Map<Faction, Integer> startingTransports() {
        return Map.of(
                Faction.OVERMIND, 1,
                Faction.KERRIGAN, 1,
                Faction.RAYNOR, 1,
                Faction.MENGSK, 1,
                Faction.TASSADAR, 1,
                Faction.ALDARIS, 1
        );
    }

    /**
     * {@code SET-BG-060}'s printed player-count → cards-removed-per-Stage-I/II-group table — real
     * rules text (not component data), so populated with the real printed numbers now rather than
     * left as a placeholder pending M6.10. Six-player games use the full deck (no removal).
     */
    private static Map<Integer, Integer> eventDeckRemovalCounts() {
        return Map.of(
                2, 20,
                3, 15,
                4, 10,
                5, 5,
                6, 0
        );
    }

    /**
     * One printed Event card, real component data (M6.10, {@code docs/data/event_cards.ods}).
     * {@code count} is the number of physical copies (a named card with multiple copies appears
     * once here, expanded to {@code count} distinct {@link EventCardId}s in {@link #eventCards()},
     * mirroring {@link TechCardSpec}'s per-copy shape). {@code keepInPlayArea} is derived from the
     * printed text's own "Place in your play area" instruction ({@code RuleId.REGR_BG_150}) — cards
     * whose text describes some other post-resolution fate not yet mechanically modeled (Stalling
     * Tactic's "shuffle this card back into the Event card deck") default to {@code false}
     * (discarded), the same "real text captured, mechanics deferred to M8/M9" treatment already
     * given every {@code CardDef}'s inert {@code cardText}.
     */
    private record EventCardSpec(
            String name, int count, boolean keepInPlayArea, EventCardKind kind, String cardText,
            PVector<Ability> abilities) {
    }

    private static EventCardSpec event(String name, int count, boolean keepInPlayArea, String cardText, Ability... abilities) {
        return new EventCardSpec(name, count, keepInPlayArea, EventCardKind.NORMAL, cardText, TreePVector.from(List.of(abilities)));
    }

    private static EventCardSpec endDrawsNear(String name, int count, String cardText) {
        return new EventCardSpec(name, count, false, EventCardKind.END_DRAWS_NEAR, cardText, TreePVector.empty());
    }

    /** {@code SET-BG-050}'s Stage I group — real printed composition, 25 total physical cards. */
    private static final List<EventCardSpec> STAGE_I_EVENT_CARDS = List.of(
            event("Advanced Reconnaissance", 2, true,
                    "Place in your play area. Discard at the start of a battle: Your opponent must play his Combat cards first in the battle, and he must place them all faceup.",
                    new Ability.ForcesOpponentCardsFirstFaceUp()),
            event("Aggressive Strategy", 2, true,
                    "Strategy Place in your play area. Your Combat card hand limit is increased by 1. In addition, you may draw 1 additional Combat card each time you start a battle. You must discard this card if you execute another Strategy Event card."),
            event("Base Construction", 2, false, "Immediately purchase one building or module at a discount of 1 resource."),
            event("Defensive Strategy", 2, true,
                    "Strategy Place in your play area. Whenever an opponent starts a battle against you, you may draw 2 additional Combat cards. You must discard this card if you execute another Strategy Event card."),
            event("Emergency Rerouting", 2, false,
                    "Move up to 2 of your transports to any other navigation routes OR Gain 1 free transport on any navigation route."),
            event("Flawless Defense Plan", 2, true,
                    "Place in your play area. Discard at the start of a battle: In this battle, you gain +2 health in each skirmish.",
                    new Ability.GrantsBattleWideBonus(0, 2)),
            event("Navigation Error", 2, false,
                    "Choose either end of any z-axis navigation route. Switch its location with either end of any other z-axis navigation route. Transports on these routes move as well. Both ends of a z-axis navigation route may never connect to the same planet."),
            event("Preemptive Action", 1, true,
                    "Place in your play area. Discard at the start of the Planning Phase: Place one of your orders on any planet (according to normal placement rules). You will still place 4 more orders during this planning phase."),
            event("Refinery Bombardement", 2, false,
                    "Choose one resource-providing area. If the resource is partially depleted, deplete it. If the resource is undepleted, partially deplete it."),
            event("Retreat", 2, true,
                    "Place in your play area. Discard at the start of a battle: The battle is canceled and no cards are drawn. Move all of your units from the area into one friendly or empty area on the same planet. Units in excess of the unit limit are destroyed.",
                    new Ability.CancelsBattleBeforeCombatCardsDrawn()),
            event("Scouting Party", 2, false,
                    "Immediately gain the following units in one friendly or empty area. 2 free Marines OR 2 free Zerglings OR 1 free Zealot."),
            event("Technological Advance", 2, false,
                    "Immediately purchase the technology of your choice at a discount of 1 resource. You may choose to add one of the purchased cards directly to your hand. Then shuffle your discard pile into your Combat deck."),
            event("Versatile Strategy", 2, true,
                    "Strategy Place in your play area. You may execute 2 Event cards during each future Regrouping Phase (instead of 1). You must discard this card if you execute another Strategy event card.")
    );

    /** {@code SET-BG-050}'s Stage II group — real printed composition, 25 total physical cards. */
    private static final List<EventCardSpec> STAGE_II_EVENT_CARDS = List.of(
            event("Adaptive Strategy", 1, true,
                    "Strategy Place in your play area. When playing a Combat card directly from your deck, you may draw 2, look at them, and choose 1 to play and 1 to discard. You must discard this card if you execute another Strategy Event card."),
            event("Air Support", 2, false, "Immediately gain the following units in one friendly or empty area. 1 free Wraith OR 1 free Mutalisk OR 1 free Scout"),
            event("Brilliant Engineering", 1, false, "Immediately receive one free building or module."),
            event("Flawless Attack Plan", 2, true,
                    "Place in your play area. Discard at the start of a battle: In this battle, you gain +2 attack in each skirmish.",
                    new Ability.GrantsBattleWideBonus(2, 0)),
            event("Industrial Strategy", 1, true,
                    "Strategy Place in your play area. At the start of each Regrouping Phase: You may spend 1 mineral and 1 gas to gain 1 conquest point. You must discard this card if you execute another Strategy Event card."),
            event("Invasion Preparation", 2, false,
                    "Immediately gain 1 free transport in each of two different navigation routes OR Gain 1 free Wraith, Scout, or Mutalisk in one friendly area."),
            event("Progressive Strategy", 2, true,
                    "Strategy Place in your play area. At the start of each Regrouping Phase: You may draw the top card of the Event deck. You must discard this card if you execute another Strategy Event card."),
            event("Refinery Sabotage", 2, false,
                    "Choose up to two resource-providing areas. In each of the areas, if the resource is partially depleted, deplete it. If the resource is undepleted, partially deplete it."),
            event("Reinforcements", 2, false,
                    "Immediately gain the following units in one friendly or empty area. 1 free Marine and 1 free Siege Tank OR 1 free Hydralisk and 1 free Ultralisk OR 1 free Zealot and 1 free Reaver"),
            event("Retreat", 2, true,
                    "Place in your play area. Discard at the start of a battle: The battle is canceled and no cards are drawn. Move all of your units from the area into one friendly or empty area on the same planet. Units in excess of the unit limit are destroyed.",
                    new Ability.CancelsBattleBeforeCombatCardsDrawn()),
            event("Rich Vein", 2, false,
                    "Immediately gain 2 free workers and place them in your Worker Pool area. You may then remove a partially depleted token from one resource of your choice. (If you do, also flip the corresponding Resource card faceup.)"),
            event("Saboteur", 2, false, "Choose one Event card in an opponent's play area and discard it from play."),
            event("Specialized Strategy", 1, true,
                    "Strategy Place in your play area. At the start of each Regrouping Phase: Choose up to 2 Combat cards from your discard pile or deck and add them to your hand. You must discard this card if you execute another Strategy event card."),
            event("Stellar Maelstrom", 2, false, "Immediately choose one navigation route. Any transports in the navigation route are destroyed."),
            event("Unexpected Action", 1, true,
                    "Place in your play area. Discard at the end of the Planning Phase: Place one of your orders on any planet (according to normal placement rules). This will be the fifth order you place this phase.")
    );

    /** {@code SET-BG-050}'s Stage III group — real printed composition, 20 total physical cards. */
    private static final List<EventCardSpec> STAGE_III_EVENT_CARDS = List.of(
            event("Accelerated Progress", 2, false, "Draw the top card of the Event deck and immediately execute it."),
            event("Double Time", 2, true,
                    "Place in your play area. Immediately before executing one of your orders: You may discard this card to remove all of your workers from your Resource cards and place them in your Worker Pool area."),
            event("Flagship", 2, false,
                    "Immediately gain the following units in one friendly or empty area. 1 free Battlecruiser OR 1 free Guardian and 1 free Scourge OR 1 free Carrier"),
            event("Informant", 2, false,
                    "Immediately take one Event card that is in an opponent's play area and execute it (place it in your play area instead)."),
            event("Materials Shortage", 1, false,
                    "Choose up to three resource-providing areas. In each of the areas, if the resource is paprtially depleted, deplete it. If the resource is undepleted, partially deplete it."),
            event("Stalling Tactic", 3, false, "Gain 1 conquest point and shuffle this card back into the Event card deck."),
            event("Surprise Assault", 2, false,
                    "Immediately choose one area. You may move up to two of your units from the chose area to one empty or friendy area on any planet. Units in excess of the unit limit are destroyed."),
            event("Technological Breakthrough", 2, false,
                    "Immediately receive the technology of your choice for free. You may choose to add any of the newly gained Technology cards directly into your hand. Then shuffle your discard pile into your Combat deck."),
            endDrawsNear("The End Draws Near", 3,
                    "You must immediately execute this card and place it into the common play area. You may either gain 1 conquest point OR execute another Event card. If two or more The End Draws Near cards are in the common play area at the end of the Play Event Cards step, the game ends."),
            event("Unconventional Strategy", 1, true,
                    "Strategy Place in your play area. You may use each of your special orders each Planning Phase (no matter how many R&D modules you have). You must discard this card if you execute another Strategy Event card.")
    );

    /**
     * A convenience handle onto one real, ordinary Stage I card and one real "The End Draws Near"
     * card (M6.10) — computed off {@link #eventCards()}'s real content rather than a hardcoded id,
     * so fixtures/tests needing "some normal card" or "the mandatory/end-game card" don't depend
     * on exactly where in the real 70-card deck either one happens to land. Declared after the
     * {@code STAGE_*_EVENT_CARDS} lists above, since Java initializes static fields in textual
     * order and {@link #eventCards()} (called via {@link #firstEventCardOfKind}) reads them.
     */
    public static final EventCardId EVENT_CARD_NORMAL = firstEventCardOfKind(EventCardKind.NORMAL);
    public static final EventCardId EVENT_CARD_END_DRAWS_NEAR = firstEventCardOfKind(EventCardKind.END_DRAWS_NEAR);

    /**
     * The full 70-card real Event deck pool (M6.10, {@code docs/data/event_cards.ods}), transcribed
     * from the user's own source material rather than researched from memory (per {@code
     * docs/plans/m6-setup-galaxy-plan.md}'s Decision 2) — 25 Stage I, 25 Stage II, 20 Stage III,
     * matching {@code SET-BG-060}'s "up to 20 removed per stage" table exactly. {@code EventCardKind
     * .END_DRAWS_NEAR}'s merge (M6.10 standalone fix) reflects this real data: only one printed card
     * needs both {@code REGR-BG-160}'s "must be played" and {@code REGR-BG-170}'s "goes to the
     * common play area" behavior, so the illustrative {@code END_IS_NEAR} kind — never backed by any
     * real component — is retired rather than ingested.
     */
    private static Map<EventCardId, EventCardDef> eventCards() {
        Map<EventCardId, EventCardDef> cards = new LinkedHashMap<>();
        int nextId = 1;
        for (Stage stage : List.of(Stage.I, Stage.II, Stage.III)) {
            List<EventCardSpec> specs = switch (stage) {
                case I -> STAGE_I_EVENT_CARDS;
                case II -> STAGE_II_EVENT_CARDS;
                case III -> STAGE_III_EVENT_CARDS;
            };
            for (EventCardSpec spec : specs) {
                for (int i = 0; i < spec.count(); i++) {
                    EventCardId id = new EventCardId(nextId++);
                    cards.put(id, new EventCardDef(
                            spec.name(), spec.kind(), stage, spec.keepInPlayArea(), spec.cardText(), spec.abilities()));
                }
            }
        }
        return cards;
    }

    private static EventCardId firstEventCardOfKind(EventCardKind kind) {
        return eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().kind() == kind)
                .map(Map.Entry::getKey)
                .min(java.util.Comparator.comparingInt(EventCardId::index))
                .orElseThrow();
    }

    /** {@code REGR-BG-180} (M5.6): six for Zerg/Protoss, eight for Terran. */
    private static Map<Race, Integer> combatCardHandLimit() {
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
                Race.ZERG, new BaseDef(Race.ZERG, new Cost(1, 0), 6),
                Race.TERRAN, new BaseDef(Race.TERRAN, new Cost(2, 0), 6),
                Race.PROTOSS, new BaseDef(Race.PROTOSS, new Cost(2, 0), 6)
        );
    }

    /**
     * {@code RuleId.MOD_BG_050} Anti-aircraft Defenses: +1 attack in each skirmish where the
     * opposing front-line unit is flying, if the module's owner has a base in the battle's area —
     * {@link #ownBaseInArea()}'s own gate (Bunker/Shield Battery/Sunken Colony), paired with
     * {@code KEY-BG-070}'s **vs.** condition ({@link #vsOpposingType}) instead of those cards'
     * unconditional health bonus. {@code RuleId.MOD_BG_040} Cloaking Detector: the same base-in-area
     * gate, granting Detector outright instead of a value bonus.
     */
    private static final PVector<Ability> AIR_SUPPORT_ABILITIES = TreePVector.<Ability>empty()
            .plus(new Ability.Gain(1, 0, TreePVector.<GainCondition>empty()
                    .plus(ownBaseInArea())
                    .plus(vsOpposingType(UnitType.FLYING))))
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
        PVector<Ability> noAbilities = TreePVector.empty();

        return Map.ofEntries(
                Map.entry(zergResearch, new ModuleDef(zergResearch, new Cost(2, 0), 3, noAbilities)),
                Map.entry(terranResearch, new ModuleDef(terranResearch, new Cost(2, 0), 3, noAbilities)),
                Map.entry(protossResearch, new ModuleDef(protossResearch, new Cost(2, 0), 3, noAbilities)),
                Map.entry(zergAirSupport, new ModuleDef(zergAirSupport, new Cost(3, 0), 1, AIR_SUPPORT_ABILITIES)),
                Map.entry(terranAirSupport, new ModuleDef(terranAirSupport, new Cost(3, 0), 1, AIR_SUPPORT_ABILITIES)),
                Map.entry(protossAirSupport, new ModuleDef(protossAirSupport, new Cost(3, 0), 1, AIR_SUPPORT_ABILITIES)),
                Map.entry(terranSupply, new ModuleDef(terranSupply, new Cost(1, 0), 4, noAbilities)),
                Map.entry(protossSupply, new ModuleDef(protossSupply, new Cost(1, 0), 3, noAbilities))
        );
    }

    /**
     * {@code RuleId.MOD_BG_010}: each race's own combined Faction-Sheet module-space cap, supplied
     * by the user (docs/plans/m10-research-modules-buildings-plan.md's Finding 6/Decision 2) —
     * independent of {@link ModuleDef#componentCount}'s own, unrelated physical-piece-count meaning.
     */
    private static Map<Race, Integer> moduleSpaceLimit() {
        return Map.of(Race.PROTOSS, 5, Race.TERRAN, 5, Race.ZERG, 3);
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

    /**
     * Real per-area Resource card defs for every {@link #planets()} entry (M6.1/M6.10,
     * {@code RuleId.CORE_BG_100}): one entry per area whose printed mineral or gas value is
     * nonzero, omitted entirely for an area with neither (never both — the physical board's areas
     * are always exactly one of resource-bearing-mineral, resource-bearing-gas, or conquest/empty,
     * a real-data invariant confirmed against every planet supplied). {@link #PRIDEWATER}'s area 0
     * (mineral, capacity 3) and {@link #TARSONIS}'s areas 1/2 are the ones
     * {@code engine.state.GameStateFixtures} builds test boards against.
     */
    private static Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> resourceCards() {
        Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> cards = new java.util.LinkedHashMap<>();
        area(cards, ABADDON, 0, ResourceType.MINERAL, 3);
        area(cards, ANTIGA_PRIME, 0, ResourceType.GAS, 2);
        area(cards, ANTIGA_PRIME, 2, ResourceType.MINERAL, 2);
        area(cards, BHEKAR_RO, 0, ResourceType.MINERAL, 2);
        area(cards, BHEKAR_RO, 1, ResourceType.GAS, 3);
        area(cards, BHEKAR_RO, 2, ResourceType.MINERAL, 1);
        area(cards, BRAKEN, 1, ResourceType.GAS, 2);
        area(cards, BRAKEN, 2, ResourceType.MINERAL, 1);
        area(cards, CHAU_SARA, 1, ResourceType.GAS, 1);
        area(cards, CHAU_SARA, 2, ResourceType.MINERAL, 2);
        area(cards, DYLAR_IV, 1, ResourceType.MINERAL, 2);
        area(cards, DYLAR_IV, 2, ResourceType.GAS, 2);
        area(cards, DYLAR_IV, 3, ResourceType.MINERAL, 2);
        area(cards, HALCYON, 1, ResourceType.GAS, 1);
        area(cards, HALCYON, 2, ResourceType.MINERAL, 2);
        area(cards, HELIOS, 0, ResourceType.MINERAL, 2);
        area(cards, HELIOS, 2, ResourceType.GAS, 1);
        area(cards, PRIDEWATER, 0, ResourceType.MINERAL, 3);
        area(cards, PRIDEWATER, 1, ResourceType.GAS, 2);
        area(cards, PRIDEWATER, 2, ResourceType.MINERAL, 1);
        area(cards, TARSONIS, 1, ResourceType.GAS, 2);
        area(cards, TARSONIS, 2, ResourceType.MINERAL, 2);
        area(cards, TORUS, 0, ResourceType.MINERAL, 1);
        area(cards, TORUS, 1, ResourceType.GAS, 2);
        area(cards, TORUS, 2, ResourceType.MINERAL, 1);
        area(cards, VYCTOR_V, 1, ResourceType.GAS, 1);
        return cards;
    }

    private static void area(
            Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> cards,
            PlanetDefId planet, int areaIndex, ResourceType type, int capacity
    ) {
        cards.put(
                new ResourceCardId.AreaResourceCardId(new PlanetId(planet.name()), areaIndex),
                new ResourceCardDef(type, capacity));
    }

    /**
     * The two permanent resources every faction has ({@code CORE-BG-150}), generic across
     * races — see {@link Catalog}'s Javadoc for why this isn't {@code Map<Race, ...>} yet.
     */
    private static PVector<ResourceCardDef> permanentResources() {
        return TreePVector.from(List.of(
                new ResourceCardDef(ResourceType.MINERAL, 4),
                new ResourceCardDef(ResourceType.GAS, 2)
        ));
    }
}
