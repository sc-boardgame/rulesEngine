package engine.catalog;

import static engine.catalog.Side.EAST;
import static engine.catalog.Side.NORTH;
import static engine.catalog.Side.SOUTH;
import static engine.catalog.Side.WEST;
import static java.util.Map.entry;

import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.RouteEndpoint;
import engine.state.ScenarioItem;
import engine.state.Variant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The scenarios printed in the Brood War rulebook (pp. 13–16), with the corrections of the official
 * FAQ ({@code SCEN-BW-200}, {@code SCEN-BW-300}). The rulebook draws each map; {@code links} is that
 * drawing, side by printed side, so a planet drawn turned needs no orientation of its own.
 */
public final class Scenarios {

    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");
    private static final PlanetId AVERNUS_STATION = new PlanetId("avernus_station");
    private static final PlanetId BHEKAR_RO = new PlanetId("bhekar_ro");
    private static final PlanetId BRAKEN = new PlanetId("braken");
    private static final PlanetId CHAU_SARA = new PlanetId("chau_sara");
    private static final PlanetId DYLAR_IV = new PlanetId("dylar_iv");
    private static final PlanetId HELIOS = new PlanetId("helios");
    private static final PlanetId HYDRAX = new PlanetId("hydrax");
    private static final PlanetId MORIA = new PlanetId("moria");
    private static final PlanetId PALADINO_BELT = new PlanetId("paladino_belt");
    private static final PlanetId PRIDEWATER = new PlanetId("pridewater");
    private static final PlanetId TARSONIS = new PlanetId("tarsonis");
    private static final PlanetId TORUS = new PlanetId("torus");

    private static final UnitDefId ZERGLING = CatalogFixtures.ZERG_ZERGLING;
    private static final UnitDefId HYDRALISK = CatalogFixtures.ZERG_HYDRALISK;
    private static final UnitDefId MARINE = CatalogFixtures.TERRAN_MARINE;
    private static final UnitDefId FIREBAT = CatalogFixtures.TERRAN_FIREBAT;
    private static final UnitDefId VULTURE = CatalogFixtures.TERRAN_VULTURE;
    private static final UnitDefId ZEALOT = CatalogFixtures.PROTOSS_ZEALOT;

    private static final LeadershipCardId FENIX_HERO = new LeadershipCardId(Faction.ALDARIS, Stage.II, 1);
    private static final LeadershipCardId KERRIGAN_HERO = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);
    private static final LeadershipCardId RAYNOR_HERO = new LeadershipCardId(Faction.RAYNOR, Stage.II, 0);
    private static final LeadershipCardId ZERATUL_HERO = new LeadershipCardId(Faction.TASSADAR, Stage.II, 0);

    /** {@code RuleId.SCEN_BW_200}, Event deck {@code RuleId.SCEN_BW_210}. */
    private static final ScenarioDef QUEST_FOR_URAJ_AND_KHALIS = new ScenarioDef(
            Variant.QUEST_FOR_URAJ_AND_KHALIS, 4,
            List.of(Faction.KERRIGAN, Faction.OVERMIND, Faction.TASSADAR, Faction.MENGSK),
            List.of(),
            List.of(Set.of(Faction.KERRIGAN, Faction.TASSADAR), Set.of(Faction.OVERMIND, Faction.MENGSK)),
            List.of(TORUS, PALADINO_BELT, TARSONIS, BHEKAR_RO, ANTIGA_PRIME, BRAKEN, PRIDEWATER, DYLAR_IV),
            List.of(
                    link(TORUS, SOUTH, PALADINO_BELT, NORTH),
                    link(PALADINO_BELT, WEST, TARSONIS, SOUTH),
                    link(TARSONIS, NORTH, BHEKAR_RO, SOUTH),
                    link(TARSONIS, WEST, ANTIGA_PRIME, WEST),
                    link(ANTIGA_PRIME, SOUTH, BRAKEN, NORTH),
                    link(ANTIGA_PRIME, NORTH, PRIDEWATER, NORTH),
                    link(BRAKEN, EAST, DYLAR_IV, NORTH)),
            List.of(link(TORUS, NORTH, DYLAR_IV, WEST)),
            Map.of(
                    Faction.KERRIGAN, List.of(ScenarioForce.on(ANTIGA_PRIME, ZERGLING, ZERGLING, HYDRALISK)
                            .withBase().withHero(KERRIGAN_HERO, CatalogFixtures.ZERG_INFESTED_TERRAN).withTransport()),
                    Faction.TASSADAR, List.of(ScenarioForce.on(TARSONIS, ZEALOT, ZEALOT)
                            .withBase().withHero(ZERATUL_HERO, CatalogFixtures.PROTOSS_DARK_TEMPLAR).withTransport()),
                    Faction.OVERMIND, List.of(ScenarioForce.on(
                                    TORUS, HYDRALISK, HYDRALISK, ZERGLING, ZERGLING, ZERGLING, ZERGLING)
                            .withBase().withTransport().withInstallation(CatalogFixtures.INFESTED_COMMAND_CENTER)
                            .withItem(ScenarioItem.KHALIS_CRYSTAL)),
                    Faction.MENGSK, List.of(ScenarioForce.on(DYLAR_IV, VULTURE, MARINE, MARINE, FIREBAT)
                            .withBase().withTransport().withItem(ScenarioItem.URAJ_CRYSTAL))),
            Map.of(Faction.KERRIGAN, 7, Faction.TASSADAR, 7, Faction.OVERMIND, 8, Faction.MENGSK, 8),
            Map.of("The End Draws Near", 3, "Inspiring Leadership", 1, "Subtle Planning", 1),
            Map.of(Stage.I, 10, Stage.II, 11), true, Set.of(Faction.OVERMIND, Faction.MENGSK), false,
            Set.of(), 0);

    /** {@code RuleId.SCEN_BW_300}, Event deck {@code RuleId.SCEN_BW_310}. */
    private static final ScenarioDef EYE_OF_THE_STORM = new ScenarioDef(
            Variant.EYE_OF_THE_STORM, 3,
            List.of(Faction.RAYNOR, Faction.MENGSK, Faction.KERRIGAN, Faction.OVERMIND, Faction.ALDARIS,
                    Faction.TASSADAR),
            List.of(Faction.MENGSK, Faction.TASSADAR, Faction.KERRIGAN),
            List.of(Set.of(Faction.KERRIGAN, Faction.OVERMIND), Set.of(Faction.RAYNOR, Faction.MENGSK),
                    Set.of(Faction.TASSADAR, Faction.ALDARIS)),
            List.of(MORIA, HELIOS, PALADINO_BELT, TORUS, ANTIGA_PRIME, CHAU_SARA, DYLAR_IV, HYDRAX, TARSONIS,
                    BHEKAR_RO, AVERNUS_STATION, ABADDON, PRIDEWATER),
            List.of(
                    link(MORIA, EAST, HELIOS, NORTH),
                    link(HELIOS, EAST, PALADINO_BELT, WEST),
                    link(PALADINO_BELT, SOUTH, TORUS, NORTH),
                    link(DYLAR_IV, SOUTH, CHAU_SARA, WEST),
                    link(CHAU_SARA, NORTH, ANTIGA_PRIME, NORTH),
                    link(ANTIGA_PRIME, SOUTH, TORUS, WEST),
                    link(TORUS, EAST, HYDRAX, WEST),
                    link(HYDRAX, SOUTH, TARSONIS, SOUTH),
                    link(TARSONIS, NORTH, BHEKAR_RO, NORTH),
                    link(TORUS, SOUTH, AVERNUS_STATION, NORTH),
                    link(AVERNUS_STATION, WEST, ABADDON, EAST),
                    link(ABADDON, WEST, PRIDEWATER, WEST)),
            List.of(link(PALADINO_BELT, EAST, HYDRAX, NORTH), link(ANTIGA_PRIME, WEST, AVERNUS_STATION, EAST)),
            Map.of(
                    Faction.KERRIGAN, List.of(
                            ScenarioForce.on(PALADINO_BELT, ZERGLING, ZERGLING, ZERGLING).withBase(),
                            ScenarioForce.on(HYDRAX, ZERGLING, ZERGLING, CatalogFixtures.ZERG_ULTRALISK).withBase(),
                            ScenarioForce.on(TORUS).withTransport(),
                            ScenarioForce.on(TORUS).withTransport()),
                    Faction.OVERMIND, List.of(
                            ScenarioForce.on(AVERNUS_STATION, ZERGLING, ZERGLING, HYDRALISK).withBase()
                                    .withTransport().withInstallation(CatalogFixtures.OVERMIND_TOKEN),
                            ScenarioForce.on(AVERNUS_STATION).withTransport(),
                            ScenarioForce.on(ANTIGA_PRIME, ZERGLING, ZERGLING, CatalogFixtures.ZERG_LURKER)
                                    .withBase()),
                    Faction.RAYNOR, List.of(ScenarioForce.on(MORIA, VULTURE, MARINE, MARINE, MARINE)
                            .withBase().withTransport()),
                    Faction.MENGSK, List.of(ScenarioForce.on(DYLAR_IV, MARINE, MARINE, FIREBAT, FIREBAT)
                            .withBase().withTransport()),
                    Faction.TASSADAR, List.of(ScenarioForce.on(PRIDEWATER, ZEALOT, ZEALOT,
                            CatalogFixtures.PROTOSS_DRAGOON).withBase().withTransport()),
                    Faction.ALDARIS, List.of(ScenarioForce.on(BHEKAR_RO, ZEALOT, ZEALOT, ZEALOT)
                            .withBase().withTransport())),
            Map.of(Faction.KERRIGAN, 7, Faction.OVERMIND, 7, Faction.RAYNOR, 9, Faction.MENGSK, 8,
                    Faction.TASSADAR, 7, Faction.ALDARIS, 8),
            Map.of("The End Draws Near", 3, "Inspiring Leadership", 1, "Navigation Error", 2, "Subtle Planning", 1,
                    "Heroic Strategy", 1),
            Map.of(), true, Set.of(), true,
            Set.of(Faction.RAYNOR, Faction.MENGSK, Faction.TASSADAR, Faction.ALDARIS), 7);

    /** {@code SCEN-BW-400}…{@code 470}; the rest of its rules' data is in {@link DesperateAlliance}. */
    private static final ScenarioDef DESPERATE_ALLIANCE = new ScenarioDef(
            Variant.DESPERATE_ALLIANCE, 2, List.of(Faction.RAYNOR, Faction.OVERMIND), List.of(), List.of(),
            List.of(DYLAR_IV, ANTIGA_PRIME, PRIDEWATER, BHEKAR_RO),
            List.of(
                    link(DYLAR_IV, SOUTH, ANTIGA_PRIME, NORTH),
                    link(ANTIGA_PRIME, SOUTH, PRIDEWATER, NORTH),
                    link(PRIDEWATER, SOUTH, BHEKAR_RO, NORTH)),
            List.of(),
            Map.of(
                    Faction.RAYNOR, List.of(ScenarioForce.on(DYLAR_IV, MARINE, MARINE, MARINE)
                            .withBase().withHero(RAYNOR_HERO, VULTURE)),
                    Faction.OVERMIND, List.of(
                            ScenarioForce.on(PRIDEWATER, ZERGLING, ZERGLING, ZERGLING).withBase(),
                            ScenarioForce.on(BHEKAR_RO, ZERGLING, ZERGLING, ZERGLING, HYDRALISK, HYDRALISK, HYDRALISK))),
            Map.of(Faction.RAYNOR, 8, Faction.OVERMIND, 6),
            Map.of(), Map.of(), false, Set.of(), true, Set.of(), 5);

    /**
     * {@code RuleId.SCEN_BW_500}, Event deck {@code RuleId.SCEN_BW_510}. The Overmind has forces but no
     * place in the play order: nobody plays him. His transports start on the routes from Torus to his
     * two planets and to Dylar IV ({@code RuleId.SCEN_BW_560}).
     */
    private static final ScenarioDef TRUMP_CARD = new ScenarioDef(
            Variant.TRUMP_CARD, 3, List.of(Faction.MENGSK, Faction.RAYNOR, Faction.ALDARIS), List.of(), List.of(),
            List.of(BHEKAR_RO, BRAKEN, TORUS, ANTIGA_PRIME, TARSONIS, PRIDEWATER, DYLAR_IV),
            List.of(
                    link(BHEKAR_RO, SOUTH, BRAKEN, NORTH),
                    link(BRAKEN, EAST, TORUS, WEST),
                    link(ANTIGA_PRIME, SOUTH, TORUS, NORTH),
                    link(TORUS, EAST, TARSONIS, WEST),
                    link(TORUS, SOUTH, DYLAR_IV, NORTH),
                    link(PRIDEWATER, SOUTH, TARSONIS, NORTH)),
            List.of(),
            Map.of(
                    Faction.MENGSK, List.of(ScenarioForce.on(DYLAR_IV, MARINE, MARINE, FIREBAT, FIREBAT, VULTURE)
                            .withBase()),
                    Faction.RAYNOR, List.of(ScenarioForce.on(
                                    BHEKAR_RO, MARINE, MARINE, FIREBAT, CatalogFixtures.TERRAN_WRAITH)
                            .withBase().withHero(RAYNOR_HERO, VULTURE).withItem(ScenarioItem.PSI_EMITTER)),
                    Faction.ALDARIS, List.of(ScenarioForce.on(
                                    PRIDEWATER, ZEALOT, ZEALOT, CatalogFixtures.PROTOSS_SCOUT)
                            .withBase().withHero(FENIX_HERO, CatalogFixtures.PROTOSS_DRAGOON)),
                    Faction.OVERMIND, List.of(
                            ScenarioForce.on(ANTIGA_PRIME, ZERGLING, ZERGLING, HYDRALISK).withBase(),
                            ScenarioForce.on(TARSONIS, ZERGLING, ZERGLING, HYDRALISK).withBase())),
            Map.of(Faction.MENGSK, 7, Faction.RAYNOR, 8, Faction.ALDARIS, 8, Faction.OVERMIND, 6),
            Map.ofEntries(
                    entry("Navigation Error", 2), entry("Refinery Bombardement", 2),
                    entry("Advanced Reconnaissance", 2), entry("Versatile Strategy", 2),
                    entry("Subtle Planning", 1), entry("Encrypted Data Chip", 1),
                    entry("Industrial Strategy", 1), entry("Refinery Sabotage", 2), entry("Rich Vein", 2),
                    entry("Saboteur", 2), entry("Xel'Naga Artifact", 1), entry("Heroic Strategy", 1),
                    entry("Materials Shortage", 1), entry("Informant", 2), entry("Double Time", 2),
                    entry("Accelerated Progress", 2), entry("Inspiring Leadership", 1)),
            Map.of(), false, Set.of(Faction.MENGSK), false, Set.of(), 0);

    private static final Map<Variant, ScenarioDef> ALL = Map.of(
            Variant.QUEST_FOR_URAJ_AND_KHALIS, QUEST_FOR_URAJ_AND_KHALIS,
            Variant.EYE_OF_THE_STORM, EYE_OF_THE_STORM,
            Variant.DESPERATE_ALLIANCE, DESPERATE_ALLIANCE,
            Variant.TRUMP_CARD, TRUMP_CARD);

    private Scenarios() {
    }

    /** The scenario {@code variant} stands for, if it stands for one. */
    public static Optional<ScenarioDef> of(Variant variant) {
        return Optional.ofNullable(ALL.get(variant));
    }

    private static ScenarioDef.Link link(PlanetId a, Side aSide, PlanetId b, Side bSide) {
        return new ScenarioDef.Link(new RouteEndpoint(a, aSide), new RouteEndpoint(b, bSide));
    }
}
