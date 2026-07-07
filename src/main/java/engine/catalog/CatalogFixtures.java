package engine.catalog;

import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.ModuleType;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import java.util.List;
import java.util.Map;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The M1 stub catalog (docs/implementation-plan.md M1), grown incrementally as later milestones add
 * real data — as {@link #normalOrderTokenCounts}/{@link #specialOrderTokenCounts} already did, and
 * as M4.1 now does for every unit/building/worker/transport/base/module cost: real printed
 * StarCraft board game numbers, not placeholders (per {@code docs/plans/m4-build-order-plan.md}'s "Decisions
 * locked in" #1). Planet/card data is still illustrative stub content pending M6/M9.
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
    public static final BuildingDefId ZERG_SPAWNING_POOL_2 = new BuildingDefId("zerg_spawning_pool_2");
    public static final BuildingDefId ZERG_SPAWNING_POOL_3 = new BuildingDefId("zerg_spawning_pool_3");
    public static final BuildingDefId ZERG_QUEENS_NEST_1 = new BuildingDefId("zerg_queens_nest_1");
    public static final BuildingDefId ZERG_QUEENS_NEST_2 = new BuildingDefId("zerg_queens_nest_2");
    public static final BuildingDefId ZERG_SPIRE_1 = new BuildingDefId("zerg_spire_1");
    public static final BuildingDefId ZERG_SPIRE_2 = new BuildingDefId("zerg_spire_2");

    // -- Terran buildings --
    public static final BuildingDefId TERRAN_BARRACKS_2 = new BuildingDefId("terran_barracks_2");
    public static final BuildingDefId TERRAN_BARRACKS_3 = new BuildingDefId("terran_barracks_3");
    public static final BuildingDefId TERRAN_FACTORY_1 = new BuildingDefId("terran_factory_1");
    public static final BuildingDefId TERRAN_FACTORY_2 = new BuildingDefId("terran_factory_2");
    public static final BuildingDefId TERRAN_FACTORY_3 = new BuildingDefId("terran_factory_3");
    public static final BuildingDefId TERRAN_STARPORT_1 = new BuildingDefId("terran_starport_1");
    public static final BuildingDefId TERRAN_STARPORT_2 = new BuildingDefId("terran_starport_2");
    public static final BuildingDefId TERRAN_STARPORT_3 = new BuildingDefId("terran_starport_3");

    // -- Protoss buildings --
    public static final BuildingDefId PROTOSS_GATEWAY_2 = new BuildingDefId("protoss_gateway_2");
    public static final BuildingDefId PROTOSS_GATEWAY_3 = new BuildingDefId("protoss_gateway_3");
    public static final BuildingDefId PROTOSS_ROBOTICS_BAY_1 = new BuildingDefId("protoss_robotics_bay_1");
    public static final BuildingDefId PROTOSS_STARGATE_1 = new BuildingDefId("protoss_stargate_1");
    public static final BuildingDefId PROTOSS_STARGATE_2 = new BuildingDefId("protoss_stargate_2");
    public static final BuildingDefId PROTOSS_STARGATE_3 = new BuildingDefId("protoss_stargate_3");

    public static final PlanetDefId CHAR = new PlanetDefId("char");
    public static final PlanetDefId TARSONIS = new PlanetDefId("tarsonis");

    public static final CardId COMBAT_CARD_1 = new CardId(1);
    public static final CardId TECH_CARD_1 = new CardId(2);

    public static final EventCardId EVENT_CARD_NORMAL = new EventCardId(1);
    public static final EventCardId EVENT_CARD_END_IS_NEAR = new EventCardId(2);
    public static final EventCardId EVENT_CARD_END_DRAWS_NEAR = new EventCardId(3);

    private CatalogFixtures() {
    }

    /**
     * A catalog covering one card of each {@link CardDef} kind, two illustrative planets, plus the
     * real base-game unit/building/worker/transport/base/module cost tables (M4.1).
     */
    public static Catalog m1Stub() {
        return new Catalog(
                Map.of(
                        COMBAT_CARD_1, new CardDef.CombatCard(COMBAT_CARD_1, "Assault"),
                        TECH_CARD_1, new CardDef.TechnologyCard(
                                TECH_CARD_1, "Battlecruiser", "Battlecruiser", 4,
                                new TechnologyOutcome.JoinsCombatDeck())
                ),
                units(),
                Map.of(
                        CHAR, new PlanetDef(CHAR, "Char", 3, List.of(1, 0, 2)),
                        TARSONIS, new PlanetDef(TARSONIS, "Tarsonis", 4, List.of(0, 1, 1, 2))
                ),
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
                leaders(),
                eventCards(),
                combatCardHandLimit()
        );
    }

    private static Map<UnitDefId, UnitDef> units() {
        return Map.ofEntries(
                // Zerg
                Map.entry(ZERG_ZERGLING, new UnitDef(ZERG_ZERGLING, Faction.ZERG, "Zergling", new Cost(1, 0), 9)),
                Map.entry(ZERG_HYDRALISK, new UnitDef(ZERG_HYDRALISK, Faction.ZERG, "Hydralisk", new Cost(1, 1), 6)),
                Map.entry(ZERG_ULTRALISK, new UnitDef(ZERG_ULTRALISK, Faction.ZERG, "Ultralisk", new Cost(2, 2), 3)),
                Map.entry(ZERG_QUEEN, new UnitDef(ZERG_QUEEN, Faction.ZERG, "Queen", new Cost(0, 1), 3)),
                Map.entry(ZERG_DEFILER, new UnitDef(ZERG_DEFILER, Faction.ZERG, "Defiler", new Cost(0, 2), 3)),
                Map.entry(ZERG_SCOURGE, new UnitDef(ZERG_SCOURGE, Faction.ZERG, "Scourge", new Cost(0, 2), 3)),
                Map.entry(ZERG_MUTALISK, new UnitDef(ZERG_MUTALISK, Faction.ZERG, "Mutalisk", new Cost(2, 1), 3)),
                Map.entry(ZERG_GUARDIAN, new UnitDef(ZERG_GUARDIAN, Faction.ZERG, "Guardian", new Cost(0, 1), 3)),
                // Terran
                Map.entry(TERRAN_MARINE, new UnitDef(TERRAN_MARINE, Faction.TERRAN, "Marine", new Cost(1, 0), 6)),
                Map.entry(TERRAN_FIREBAT, new UnitDef(TERRAN_FIREBAT, Faction.TERRAN, "Firebat", new Cost(1, 1), 3)),
                Map.entry(TERRAN_GHOST, new UnitDef(TERRAN_GHOST, Faction.TERRAN, "Ghost", new Cost(0, 2), 3)),
                Map.entry(TERRAN_VULTURE, new UnitDef(TERRAN_VULTURE, Faction.TERRAN, "Vulture", new Cost(2, 0), 3)),
                Map.entry(TERRAN_GOLIATH, new UnitDef(TERRAN_GOLIATH, Faction.TERRAN, "Goliath", new Cost(2, 1), 3)),
                Map.entry(TERRAN_SIEGE_TANK, new UnitDef(TERRAN_SIEGE_TANK, Faction.TERRAN, "Siege Tank", new Cost(2, 2), 3)),
                Map.entry(TERRAN_WRAITH, new UnitDef(TERRAN_WRAITH, Faction.TERRAN, "Wraith", new Cost(2, 1), 3)),
                Map.entry(TERRAN_SCIENCE_VESSEL, new UnitDef(TERRAN_SCIENCE_VESSEL, Faction.TERRAN, "Science Vessel", new Cost(0, 2), 3)),
                Map.entry(TERRAN_BATTLECRUISER, new UnitDef(TERRAN_BATTLECRUISER, Faction.TERRAN, "Battlecruiser", new Cost(3, 2), 3)),
                // Protoss
                Map.entry(PROTOSS_ZEALOT, new UnitDef(PROTOSS_ZEALOT, Faction.PROTOSS, "Zealot", new Cost(2, 0), 6)),
                Map.entry(PROTOSS_DRAGOON, new UnitDef(PROTOSS_DRAGOON, Faction.PROTOSS, "Dragoon", new Cost(2, 1), 3)),
                Map.entry(PROTOSS_HIGH_TEMPLAR, new UnitDef(PROTOSS_HIGH_TEMPLAR, Faction.PROTOSS, "High Templar", new Cost(0, 1), 3)),
                Map.entry(PROTOSS_REAVER, new UnitDef(PROTOSS_REAVER, Faction.PROTOSS, "Reaver", new Cost(2, 2), 3)),
                Map.entry(PROTOSS_SCOUT, new UnitDef(PROTOSS_SCOUT, Faction.PROTOSS, "Scout", new Cost(2, 2), 3)),
                Map.entry(PROTOSS_ARBITER, new UnitDef(PROTOSS_ARBITER, Faction.PROTOSS, "Arbiter", new Cost(0, 2), 3)),
                Map.entry(PROTOSS_CARRIER, new UnitDef(PROTOSS_CARRIER, Faction.PROTOSS, "Carrier", new Cost(3, 2), 3))
        );
    }

    private static Map<BuildingDefId, BuildingDef> buildings() {
        return Map.ofEntries(
                // Zerg
                Map.entry(ZERG_SPAWNING_POOL_2, new BuildingDef(ZERG_SPAWNING_POOL_2, Faction.ZERG, "Spawning Pool", 2, new Cost(1, 0), ZERG_HYDRALISK, BuildingType.FIRST)),
                Map.entry(ZERG_SPAWNING_POOL_3, new BuildingDef(ZERG_SPAWNING_POOL_3, Faction.ZERG, "Spawning Pool", 3, new Cost(2, 0), ZERG_ULTRALISK, BuildingType.FIRST)),
                Map.entry(ZERG_QUEENS_NEST_1, new BuildingDef(ZERG_QUEENS_NEST_1, Faction.ZERG, "Queen's Nest", 1, new Cost(0, 1), ZERG_QUEEN, BuildingType.SECOND)),
                Map.entry(ZERG_QUEENS_NEST_2, new BuildingDef(ZERG_QUEENS_NEST_2, Faction.ZERG, "Queen's Nest", 2, new Cost(0, 2), ZERG_DEFILER, BuildingType.SECOND)),
                Map.entry(ZERG_SPIRE_1, new BuildingDef(ZERG_SPIRE_1, Faction.ZERG, "Spire", 1, new Cost(2, 0), ZERG_SCOURGE, BuildingType.THIRD)),
                Map.entry(ZERG_SPIRE_2, new BuildingDef(ZERG_SPIRE_2, Faction.ZERG, "Spire", 2, new Cost(1, 1), ZERG_MUTALISK, BuildingType.THIRD)),
                // Terran
                Map.entry(TERRAN_BARRACKS_2, new BuildingDef(TERRAN_BARRACKS_2, Faction.TERRAN, "Barracks", 2, new Cost(1, 1), TERRAN_FIREBAT, BuildingType.FIRST)),
                Map.entry(TERRAN_BARRACKS_3, new BuildingDef(TERRAN_BARRACKS_3, Faction.TERRAN, "Barracks", 3, new Cost(1, 0), TERRAN_GHOST, BuildingType.FIRST)),
                Map.entry(TERRAN_FACTORY_1, new BuildingDef(TERRAN_FACTORY_1, Faction.TERRAN, "Factory", 1, new Cost(2, 0), TERRAN_VULTURE, BuildingType.SECOND)),
                Map.entry(TERRAN_FACTORY_2, new BuildingDef(TERRAN_FACTORY_2, Faction.TERRAN, "Factory", 2, new Cost(1, 1), TERRAN_GOLIATH, BuildingType.SECOND)),
                Map.entry(TERRAN_FACTORY_3, new BuildingDef(TERRAN_FACTORY_3, Faction.TERRAN, "Factory", 3, new Cost(1, 1), TERRAN_SIEGE_TANK, BuildingType.SECOND)),
                Map.entry(TERRAN_STARPORT_1, new BuildingDef(TERRAN_STARPORT_1, Faction.TERRAN, "Starport", 1, new Cost(1, 1), TERRAN_WRAITH, BuildingType.THIRD)),
                Map.entry(TERRAN_STARPORT_2, new BuildingDef(TERRAN_STARPORT_2, Faction.TERRAN, "Starport", 2, new Cost(1, 1), TERRAN_SCIENCE_VESSEL, BuildingType.THIRD)),
                Map.entry(TERRAN_STARPORT_3, new BuildingDef(TERRAN_STARPORT_3, Faction.TERRAN, "Starport", 3, new Cost(1, 1), TERRAN_BATTLECRUISER, BuildingType.THIRD)),
                // Protoss
                Map.entry(PROTOSS_GATEWAY_2, new BuildingDef(PROTOSS_GATEWAY_2, Faction.PROTOSS, "Gateway", 2, new Cost(1, 0), PROTOSS_DRAGOON, BuildingType.FIRST)),
                Map.entry(PROTOSS_GATEWAY_3, new BuildingDef(PROTOSS_GATEWAY_3, Faction.PROTOSS, "Gateway", 3, new Cost(2, 0), PROTOSS_HIGH_TEMPLAR, BuildingType.FIRST)),
                Map.entry(PROTOSS_ROBOTICS_BAY_1, new BuildingDef(PROTOSS_ROBOTICS_BAY_1, Faction.PROTOSS, "Robotics Bay", 1, new Cost(1, 1), PROTOSS_REAVER, BuildingType.SECOND)),
                Map.entry(PROTOSS_STARGATE_1, new BuildingDef(PROTOSS_STARGATE_1, Faction.PROTOSS, "Stargate", 1, new Cost(1, 1), PROTOSS_SCOUT, BuildingType.THIRD)),
                Map.entry(PROTOSS_STARGATE_2, new BuildingDef(PROTOSS_STARGATE_2, Faction.PROTOSS, "Stargate", 2, new Cost(1, 1), PROTOSS_ARBITER, BuildingType.THIRD)),
                Map.entry(PROTOSS_STARGATE_3, new BuildingDef(PROTOSS_STARGATE_3, Faction.PROTOSS, "Stargate", 3, new Cost(1, 1), PROTOSS_CARRIER, BuildingType.THIRD))
        );
    }

    /**
     * {@code RuleId.BLD_BG_080}/{@code 090}/{@code 120}'s per-faction cost lookups need a
     * player's faction; the six base-game leaders, permanently tied to one faction each (a
     * printed fact, per {@link Catalog}'s own Javadoc).
     */
    private static Map<PlayerId, Faction> leaders() {
        return Map.of(
                new PlayerId("overmind"), Faction.ZERG,
                new PlayerId("kerrigan"), Faction.ZERG,
                new PlayerId("raynor"), Faction.TERRAN,
                new PlayerId("mengsk"), Faction.TERRAN,
                new PlayerId("tassadar"), Faction.PROTOSS,
                new PlayerId("aldaris"), Faction.PROTOSS
        );
    }

    /**
     * One illustrative card of each {@link EventCardKind}, real-shaped per M5.1's "Decisions
     * locked in" #2 (docs/plans/m5-regrouping-plan.md) even though the effect text itself stays unmodeled
     * until M8+. Stage is chosen so all three {@link Stage} values are exercised across the
     * catalog's cards taken together, not because any one card's real printed stage is known yet.
     */
    private static Map<EventCardId, EventCardDef> eventCards() {
        return Map.of(
                EVENT_CARD_NORMAL, new EventCardDef(EventCardKind.NORMAL, Stage.I, false),
                EVENT_CARD_END_IS_NEAR, new EventCardDef(EventCardKind.END_IS_NEAR, Stage.II, false),
                EVENT_CARD_END_DRAWS_NEAR, new EventCardDef(EventCardKind.END_DRAWS_NEAR, Stage.III, false)
        );
    }

    /** {@code REGR-BG-180} (M5.6): six for Zerg/Protoss, eight for Terran. */
    private static Map<Faction, Integer> combatCardHandLimit() {
        return Map.of(
                Faction.ZERG, 6,
                Faction.TERRAN, 8,
                Faction.PROTOSS, 6
        );
    }

    private static Map<Faction, WorkerDef> workers() {
        return Map.of(
                Faction.ZERG, new WorkerDef(Faction.ZERG, new Cost(1, 0), 15),
                Faction.TERRAN, new WorkerDef(Faction.TERRAN, new Cost(1, 0), 15),
                Faction.PROTOSS, new WorkerDef(Faction.PROTOSS, new Cost(1, 0), 15)
        );
    }

    private static Map<Faction, TransportDef> transports() {
        return Map.of(
                Faction.ZERG, new TransportDef(Faction.ZERG, new Cost(1, 0), 7),
                Faction.TERRAN, new TransportDef(Faction.TERRAN, new Cost(1, 0), 7),
                Faction.PROTOSS, new TransportDef(Faction.PROTOSS, new Cost(1, 0), 7)
        );
    }

    private static Map<Faction, BaseDef> bases() {
        return Map.of(
                Faction.ZERG, new BaseDef(Faction.ZERG, new Cost(1, 0), 6),
                Faction.TERRAN, new BaseDef(Faction.TERRAN, new Cost(2, 0), 6),
                Faction.PROTOSS, new BaseDef(Faction.PROTOSS, new Cost(2, 0), 6)
        );
    }

    private static Map<ModuleDefId, ModuleDef> modules() {
        ModuleDefId zergResearch = new ModuleDefId(Faction.ZERG, ModuleType.RESEARCH_AND_DEVELOPMENT);
        ModuleDefId terranResearch = new ModuleDefId(Faction.TERRAN, ModuleType.RESEARCH_AND_DEVELOPMENT);
        ModuleDefId protossResearch = new ModuleDefId(Faction.PROTOSS, ModuleType.RESEARCH_AND_DEVELOPMENT);
        ModuleDefId zergAirSupport = new ModuleDefId(Faction.ZERG, ModuleType.AIR_SUPPORT);
        ModuleDefId terranAirSupport = new ModuleDefId(Faction.TERRAN, ModuleType.AIR_SUPPORT);
        ModuleDefId protossAirSupport = new ModuleDefId(Faction.PROTOSS, ModuleType.AIR_SUPPORT);
        // No ModuleDefId(ZERG, SUPPLY): Zerg factions have no Supply module (UNIT-BG-080).
        ModuleDefId terranSupply = new ModuleDefId(Faction.TERRAN, ModuleType.SUPPLY);
        ModuleDefId protossSupply = new ModuleDefId(Faction.PROTOSS, ModuleType.SUPPLY);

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
     * Illustrative area Resource card defs for {@link #CHAR}/{@link #TARSONIS}'s area 0 — the
     * areas {@code GameStateFixtures} already builds Resource cards for. Capacities are chosen
     * {@code >=} those fixtures' existing {@code WorkerPool.working} counts (Kerrigan already has
     * 2 workers parked on Char's area-0 card, Raynor 1 on Tarsonis's) so existing fixtures stay
     * internally consistent. Real per-planet board capacities are M6 scope, same deferral as
     * {@link PlanetDef}'s own Javadoc for connector layout/resource types.
     */
    private static Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> resourceCards() {
        PlanetId charPlanet = new PlanetId(CHAR.name());
        PlanetId tarsonisPlanet = new PlanetId(TARSONIS.name());
        return Map.of(
                new ResourceCardId.AreaResourceCardId(charPlanet, 0), new ResourceCardDef(ResourceType.MINERAL, 3),
                new ResourceCardId.AreaResourceCardId(tarsonisPlanet, 0), new ResourceCardDef(ResourceType.GAS, 3)
        );
    }

    /**
     * The two permanent resources every faction has ({@code CORE-BG-150}), generic across
     * factions — see {@link Catalog}'s Javadoc for why this isn't {@code Map<Faction, ...>} yet.
     */
    private static PVector<ResourceCardDef> permanentResources() {
        return TreePVector.from(List.of(
                new ResourceCardDef(ResourceType.MINERAL, 2),
                new ResourceCardDef(ResourceType.GAS, 2)
        ));
    }
}
