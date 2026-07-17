package engine.catalog;

import engine.state.BuildingType;
import engine.state.CardId;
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
 * docs/rules.md}, unlike component data such as a faction's printed starting units/workers.
 * {@link #factionCardPool()}/{@link #startingUnits()}/{@link #startingWorkers()} and every
 * Combat/Technology/Event card's content remain illustrative stub content pending M9/M6.10's real
 * Faction Sheet and card data.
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

    public static final EventCardId EVENT_CARD_NORMAL = new EventCardId(1);
    public static final EventCardId EVENT_CARD_END_IS_NEAR = new EventCardId(2);
    public static final EventCardId EVENT_CARD_END_DRAWS_NEAR = new EventCardId(3);

    /** {@code RuleId.PLAN_BG_010}: four orders per player per round, constant across BG/BW. */
    public static final int ORDERS_PER_ROUND = 4;

    /** {@code RuleId.SET_BG_060} (M6.3): padding so Stage I/Stage II each total 25 cards — see {@link #eventCards()}. */
    private static final int STAGE_ONE_AND_TWO_PADDING_COUNT = 24;

    /** M6.3: padding so Stage III totals 10 cards — see {@link #eventCards()}. */
    private static final int STAGE_THREE_PADDING_COUNT = 9;

    /**
     * {@code SET-BG-100} (M6.8): each faction's illustrative Combat deck size — comfortably above
     * Terran's eight-card starting hand (see {@link #combatCardHandLimit()}), so every race's
     * {@code SetupStep.DRAW_STARTING_HANDS} draw leaves cards behind in the draw pile.
     */
    private static final int COMBAT_CARDS_PER_FACTION = 10;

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
                eventDeckRemovalCounts()
        );
    }

    /**
     * {@link #COMBAT_CARD_1}/{@link #TECH_CARD_1} plus every faction's own illustrative deck
     * ({@link #factionDecks()}) — the one master registry every {@code CardId} in the catalog
     * resolves against.
     */
    private static Map<CardId, CardDef> cards() {
        Map<CardId, CardDef> all = new LinkedHashMap<>();
        all.put(COMBAT_CARD_1, new CardDef.CombatCard(COMBAT_CARD_1, "Assault"));
        all.put(TECH_CARD_1, new CardDef.TechnologyCard(
                TECH_CARD_1, "Battlecruiser", "Battlecruiser", 4, new TechnologyOutcome.JoinsCombatDeck()));
        for (PVector<CardDef> deck : factionDecks().values()) {
            for (CardDef def : deck) {
                all.put(def.id(), def);
            }
        }
        return all;
    }

    private static Map<UnitDefId, UnitDef> units() {
        return Map.ofEntries(
                // Zerg
                Map.entry(ZERG_ZERGLING, new UnitDef(ZERG_ZERGLING, Race.ZERG, "Zergling", new Cost(1, 0), 9)),
                Map.entry(ZERG_HYDRALISK, new UnitDef(ZERG_HYDRALISK, Race.ZERG, "Hydralisk", new Cost(1, 1), 6)),
                Map.entry(ZERG_ULTRALISK, new UnitDef(ZERG_ULTRALISK, Race.ZERG, "Ultralisk", new Cost(2, 2), 3)),
                Map.entry(ZERG_QUEEN, new UnitDef(ZERG_QUEEN, Race.ZERG, "Queen", new Cost(0, 1), 3)),
                Map.entry(ZERG_DEFILER, new UnitDef(ZERG_DEFILER, Race.ZERG, "Defiler", new Cost(0, 2), 3)),
                Map.entry(ZERG_SCOURGE, new UnitDef(ZERG_SCOURGE, Race.ZERG, "Scourge", new Cost(0, 2), 3)),
                Map.entry(ZERG_MUTALISK, new UnitDef(ZERG_MUTALISK, Race.ZERG, "Mutalisk", new Cost(2, 1), 3)),
                Map.entry(ZERG_GUARDIAN, new UnitDef(ZERG_GUARDIAN, Race.ZERG, "Guardian", new Cost(0, 1), 3)),
                // Terran
                Map.entry(TERRAN_MARINE, new UnitDef(TERRAN_MARINE, Race.TERRAN, "Marine", new Cost(1, 0), 6)),
                Map.entry(TERRAN_FIREBAT, new UnitDef(TERRAN_FIREBAT, Race.TERRAN, "Firebat", new Cost(1, 1), 3)),
                Map.entry(TERRAN_GHOST, new UnitDef(TERRAN_GHOST, Race.TERRAN, "Ghost", new Cost(0, 2), 3)),
                Map.entry(TERRAN_VULTURE, new UnitDef(TERRAN_VULTURE, Race.TERRAN, "Vulture", new Cost(2, 0), 3)),
                Map.entry(TERRAN_GOLIATH, new UnitDef(TERRAN_GOLIATH, Race.TERRAN, "Goliath", new Cost(2, 1), 3)),
                Map.entry(TERRAN_SIEGE_TANK, new UnitDef(TERRAN_SIEGE_TANK, Race.TERRAN, "Siege Tank", new Cost(2, 2), 3)),
                Map.entry(TERRAN_WRAITH, new UnitDef(TERRAN_WRAITH, Race.TERRAN, "Wraith", new Cost(2, 1), 3)),
                Map.entry(TERRAN_SCIENCE_VESSEL, new UnitDef(TERRAN_SCIENCE_VESSEL, Race.TERRAN, "Science Vessel", new Cost(0, 2), 3)),
                Map.entry(TERRAN_BATTLECRUISER, new UnitDef(TERRAN_BATTLECRUISER, Race.TERRAN, "Battlecruiser", new Cost(3, 2), 3)),
                // Protoss
                Map.entry(PROTOSS_ZEALOT, new UnitDef(PROTOSS_ZEALOT, Race.PROTOSS, "Zealot", new Cost(2, 0), 6)),
                Map.entry(PROTOSS_DRAGOON, new UnitDef(PROTOSS_DRAGOON, Race.PROTOSS, "Dragoon", new Cost(2, 1), 3)),
                Map.entry(PROTOSS_HIGH_TEMPLAR, new UnitDef(PROTOSS_HIGH_TEMPLAR, Race.PROTOSS, "High Templar", new Cost(0, 1), 3)),
                Map.entry(PROTOSS_REAVER, new UnitDef(PROTOSS_REAVER, Race.PROTOSS, "Reaver", new Cost(2, 2), 3)),
                Map.entry(PROTOSS_SCOUT, new UnitDef(PROTOSS_SCOUT, Race.PROTOSS, "Scout", new Cost(2, 2), 3)),
                Map.entry(PROTOSS_ARBITER, new UnitDef(PROTOSS_ARBITER, Race.PROTOSS, "Arbiter", new Cost(0, 2), 3)),
                Map.entry(PROTOSS_CARRIER, new UnitDef(PROTOSS_CARRIER, Race.PROTOSS, "Carrier", new Cost(3, 2), 3))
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
     * Each {@link Faction}'s own illustrative Combat+Technology deck (M6.1's {@code
     * factionCardPool}, {@code SET-BG-090}) — {@link #COMBAT_CARDS_PER_FACTION} Combat cards and
     * one Technology card per faction, globally unique {@link CardId}s continuing after
     * {@link #COMBAT_CARD_1}/{@link #TECH_CARD_1}. Stub content pending M6.10's real per-faction
     * card lists; only the *shape* is load bearing here, not any specific card's name or cost —
     * {@code COMBAT_CARDS_PER_FACTION} is sized to exceed even Terran's eight-card {@code
     * SET-BG-100} starting hand (M6.8), with cards left over in the draw pile after dealing it, so
     * every race's hand draw is exercisable against real (if illustrative) content.
     */
    private static Map<Faction, PVector<CardDef>> factionDecks() {
        Map<Faction, PVector<CardDef>> decks = new LinkedHashMap<>();
        int nextId = 3;
        for (Faction faction : Faction.values()) {
            List<CardDef> deck = new ArrayList<>();
            for (int i = 1; i <= COMBAT_CARDS_PER_FACTION; i++) {
                CardId id = new CardId(nextId++);
                deck.add(new CardDef.CombatCard(id, faction.name() + " Combat " + i));
            }
            CardId techId = new CardId(nextId++);
            deck.add(new CardDef.TechnologyCard(
                    techId, faction.name() + " Tech", faction.name() + " Tech", 2,
                    new TechnologyOutcome.JoinsCombatDeck()));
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
     * {@code GAL-BG-140}'s per-faction starting-unit roster — real component data (each faction's
     * Faction Sheet), stub content (two illustrative race-appropriate units) pending M6.10.
     */
    private static Map<Faction, PVector<UnitDefId>> startingUnits() {
        return Map.of(
                Faction.OVERMIND, TreePVector.from(List.of(ZERG_ZERGLING, ZERG_ZERGLING)),
                Faction.KERRIGAN, TreePVector.from(List.of(ZERG_ZERGLING, ZERG_ZERGLING)),
                Faction.RAYNOR, TreePVector.from(List.of(TERRAN_MARINE, TERRAN_MARINE)),
                Faction.MENGSK, TreePVector.from(List.of(TERRAN_MARINE, TERRAN_MARINE)),
                Faction.TASSADAR, TreePVector.from(List.of(PROTOSS_ZEALOT, PROTOSS_ZEALOT)),
                Faction.ALDARIS, TreePVector.from(List.of(PROTOSS_ZEALOT, PROTOSS_ZEALOT))
        );
    }

    /**
     * {@code GAL-BG-150}'s per-race starting Worker Pool count — real component data (each
     * faction's Faction Sheet), stub content (a single placeholder count for every race) pending
     * M6.10 (which may reveal a genuine per-{@link Faction}, not just per-{@link Race}, split —
     * flagged in {@link Catalog}'s own Javadoc, not assumed here).
     */
    private static Map<Race, Integer> startingWorkers() {
        return Map.of(
                Race.ZERG, 5,
                Race.TERRAN, 5,
                Race.PROTOSS, 5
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
     * One illustrative card of each {@link EventCardKind} ({@link #EVENT_CARD_NORMAL}/{@link
     * #EVENT_CARD_END_IS_NEAR}/{@link #EVENT_CARD_END_DRAWS_NEAR}), real-shaped per M5.1's
     * "Decisions locked in" #2 (docs/plans/m5-regrouping-plan.md) even though the effect text
     * itself stays unmodeled until M8+, plus M6.3's own padding: {@code SET-BG-060}'s per-player-
     * count removal table takes up to 20 cards from the Stage I and Stage II groups each, so a
     * catalog with only one card per stage can never exercise it — {@link
     * #STAGE_ONE_AND_TWO_PADDING_COUNT} ordinary {@link EventCardKind#NORMAL} cards pad each of
     * Stage I/II to 25 total and Stage III to 10, interim stub content (not real printed counts)
     * sized only to make the removal math testable, pending M6.10's real per-stage composition.
     */
    private static Map<EventCardId, EventCardDef> eventCards() {
        Map<EventCardId, EventCardDef> cards = new LinkedHashMap<>();
        cards.put(EVENT_CARD_NORMAL, new EventCardDef("Normal Event", EventCardKind.NORMAL, Stage.I, false));
        cards.put(EVENT_CARD_END_IS_NEAR,
                new EventCardDef("The End is Near", EventCardKind.END_IS_NEAR, Stage.II, false));
        cards.put(EVENT_CARD_END_DRAWS_NEAR,
                new EventCardDef("The End Draws Near", EventCardKind.END_DRAWS_NEAR, Stage.III, false));
        int nextIndex = 4;
        nextIndex = addPaddingEventCards(cards, Stage.I, STAGE_ONE_AND_TWO_PADDING_COUNT, nextIndex);
        nextIndex = addPaddingEventCards(cards, Stage.II, STAGE_ONE_AND_TWO_PADDING_COUNT, nextIndex);
        addPaddingEventCards(cards, Stage.III, STAGE_THREE_PADDING_COUNT, nextIndex);
        return cards;
    }

    /** Adds {@code count} ordinary {@link EventCardKind#NORMAL} cards of {@code stage}, indices starting at {@code startIndex}. */
    private static int addPaddingEventCards(Map<EventCardId, EventCardDef> cards, Stage stage, int count, int startIndex) {
        for (int i = 0; i < count; i++) {
            EventCardId id = new EventCardId(startIndex + i);
            cards.put(id, new EventCardDef("Stage " + stage + " Event " + (i + 2), EventCardKind.NORMAL, stage, false));
        }
        return startIndex + count;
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

        return Map.ofEntries(
                Map.entry(zergResearch, new ModuleDef(zergResearch, new Cost(2, 0), 3)),
                Map.entry(terranResearch, new ModuleDef(terranResearch, new Cost(2, 0), 3)),
                Map.entry(protossResearch, new ModuleDef(protossResearch, new Cost(2, 0), 3)),
                Map.entry(zergAirSupport, new ModuleDef(zergAirSupport, new Cost(3, 0), 1)),
                Map.entry(terranAirSupport, new ModuleDef(terranAirSupport, new Cost(3, 0), 1)),
                Map.entry(protossAirSupport, new ModuleDef(protossAirSupport, new Cost(3, 0), 1)),
                Map.entry(terranSupply, new ModuleDef(terranSupply, new Cost(1, 0), 4)),
                Map.entry(protossSupply, new ModuleDef(protossSupply, new Cost(1, 0), 3))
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
                new ResourceCardDef(ResourceType.MINERAL, 2),
                new ResourceCardDef(ResourceType.GAS, 2)
        ));
    }
}
