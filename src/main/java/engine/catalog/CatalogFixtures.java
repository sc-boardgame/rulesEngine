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
                GalaxyFixtures.planets(),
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
                GalaxyFixtures.resourceCards(),
                GalaxyFixtures.permanentResources(),
                EventCardFixtures.eventCards(),
                combatCardHandLimit(),
                ORDERS_PER_ROUND,
                factionCardPool(),
                startingUnits(),
                startingWorkers(),
                startingTransports(),
                GalaxyFixtures.eventDeckRemovalCounts(),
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
     * Each {@link Faction}'s real Combat+Technology deck (M6.1's {@code factionCardPool}, {@code
     * SET-BG-090}), assembled from {@link CombatCardFixtures#combatCardSpecs}/{@link
     * TechCardFixtures#techCards} — supplied by the user (M6.10, per {@code
     * docs/plans/m6-setup-galaxy-plan.md}'s Decision 2), not researched from memory. The two
     * factions sharing a {@link Race} take identical card content ({@code SET-BW-006}'s "Terran
     * Combat 4" naming — not "Raynor Combat 4" — confirms the physical deck is printed per-race,
     * not per-faction), each getting its own globally unique {@link CardId} copies since {@code
     * CORE-BG-020} allows both factions of a race in the same game, each needing an independently
     * shufflable deck.
     */
    private static Map<Faction, PVector<CardDef>> factionDecks() {
        Map<Faction, PVector<CardDef>> decks = new LinkedHashMap<>();
        int nextId = 3;
        for (Faction faction : Faction.values()) {
            Race race = faction.race();
            List<CardDef> deck = new ArrayList<>();
            List<CombatCardFixtures.CombatCardSpec> combatSpecs = CombatCardFixtures.combatCardSpecs(race);
            for (int i = 0; i < combatSpecs.size(); i++) {
                CardId id = new CardId(nextId++);
                String name = CombatCardFixtures.raceDisplayName(race) + " Combat " + (i + 1);
                deck.add(CombatCardFixtures.toCombatCard(id, name, combatSpecs.get(i)));
            }
            for (TechCardFixtures.TechCardSpec spec : TechCardFixtures.techCards(race)) {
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
     * A convenience handle onto one real, ordinary Stage I card and one real "The End Draws Near"
     * card (M6.10) — computed off {@link EventCardFixtures#eventCards()}'s real content rather than
     * a hardcoded id, so fixtures/tests needing "some normal card" or "the mandatory/end-game card"
     * don't depend on exactly where in the real 70-card deck either one happens to land.
     */
    public static final EventCardId EVENT_CARD_NORMAL = EventCardFixtures.firstEventCardOfKind(EventCardKind.NORMAL);
    public static final EventCardId EVENT_CARD_END_DRAWS_NEAR = EventCardFixtures.firstEventCardOfKind(EventCardKind.END_DRAWS_NEAR);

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
}
