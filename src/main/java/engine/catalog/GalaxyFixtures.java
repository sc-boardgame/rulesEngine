package engine.catalog;

import static engine.catalog.CatalogFixtures.ABADDON;
import static engine.catalog.CatalogFixtures.ANTIGA_PRIME;
import static engine.catalog.CatalogFixtures.AVERNUS_STATION;
import static engine.catalog.CatalogFixtures.BHEKAR_RO;
import static engine.catalog.CatalogFixtures.BRAKEN;
import static engine.catalog.CatalogFixtures.CHAU_SARA;
import static engine.catalog.CatalogFixtures.DYLAR_IV;
import static engine.catalog.CatalogFixtures.EREBUS_STATION;
import static engine.catalog.CatalogFixtures.GEHENNA_STATION;
import static engine.catalog.CatalogFixtures.HALCYON;
import static engine.catalog.CatalogFixtures.HELIOS;
import static engine.catalog.CatalogFixtures.HYDRAX;
import static engine.catalog.CatalogFixtures.MORIA;
import static engine.catalog.CatalogFixtures.PALADINO_BELT;
import static engine.catalog.CatalogFixtures.PRIDEWATER;
import static engine.catalog.CatalogFixtures.TARSONIS;
import static engine.catalog.CatalogFixtures.TORUS;
import static engine.catalog.CatalogFixtures.VYCTOR_V;

import engine.state.PlanetId;
import engine.state.ResourceCardId;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The real base-game galaxy ({@code docs/data/planets.csv}): every planet tile, its per-area
 * resource cards, the generic permanent resources, and {@code SET-BG-060}'s player-count removal
 * table. Pulled out of {@link CatalogFixtures} so the galaxy's own data lives together instead of
 * interleaved with card-family data.
 */
final class GalaxyFixtures {

    private GalaxyFixtures() {
    }

    /**
     * The real base-game galaxy's 12 non-homeworld planet tiles, transcribed from {@code
     * docs/data/planets.csv} — supplied by the user rather than reconstructed from memory: printed
     * name, area count, per-area conquest-point value, the printed set of connector
     * sides (the CSV's {@code north}/{@code east}/{@code south}/{@code west} boolean columns, kept
     * as a genuine per-side layout rather than summed into a bare count — {@code GAL-BG-050}'s
     * "any position/orientation" makes which specific sides are printed load-bearing, not just how
     * many), and per-area unit limit. Real per-area resource types/capacities are captured
     * separately ({@link #resourceCards()}) since they key off {@link ResourceCardId} rather than
     * living on {@link PlanetDef} itself.
     */
    static Map<PlanetDefId, PlanetDef> planets() {
        Map<PlanetDefId, PlanetDef> all = new LinkedHashMap<>();
        all.putAll(baseGamePlanets());
        all.putAll(broodWarPlanets());
        return all;
    }

    private static Map<PlanetDefId, PlanetDef> baseGamePlanets() {
        return Map.ofEntries(
                Map.entry(ABADDON, new PlanetDef(ABADDON, "Abaddon",
                        List.of(new AreaDef(3, 0), new AreaDef(4, 1)),
                        EnumSet.of(Side.EAST, Side.WEST))),
                Map.entry(ANTIGA_PRIME, new PlanetDef(ANTIGA_PRIME, "Antiga Prime",
                        List.of(new AreaDef(3, 0), new AreaDef(4, 1), new AreaDef(3, 0)),
                        EnumSet.of(Side.NORTH, Side.SOUTH, Side.WEST))),
                Map.entry(BHEKAR_RO, new PlanetDef(BHEKAR_RO, "Bhekar Ro",
                        List.of(new AreaDef(3, 0), new AreaDef(4, 0), new AreaDef(3, 0)),
                        EnumSet.of(Side.NORTH, Side.SOUTH))),
                Map.entry(BRAKEN, new PlanetDef(BRAKEN, "Braken",
                        List.of(new AreaDef(4, 1), new AreaDef(3, 0), new AreaDef(2, 0)),
                        EnumSet.of(Side.NORTH, Side.EAST))),
                Map.entry(CHAU_SARA, new PlanetDef(CHAU_SARA, "Chau Sara",
                        List.of(new AreaDef(3, 1), new AreaDef(4, 0), new AreaDef(3, 0)),
                        EnumSet.of(Side.NORTH, Side.WEST))),
                Map.entry(DYLAR_IV, new PlanetDef(DYLAR_IV, "Dylar IV",
                        List.of(new AreaDef(3, 1), new AreaDef(3, 0), new AreaDef(3, 0), new AreaDef(2, 0)),
                        EnumSet.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST))),
                Map.entry(HALCYON, new PlanetDef(HALCYON, "Halcyon",
                        List.of(new AreaDef(3, 1), new AreaDef(4, 0), new AreaDef(3, 0)),
                        EnumSet.of(Side.NORTH, Side.SOUTH))),
                Map.entry(HELIOS, new PlanetDef(HELIOS, "Helios",
                        List.of(new AreaDef(4, 0), new AreaDef(2, 1), new AreaDef(3, 0), new AreaDef(2, 1)),
                        EnumSet.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST))),
                Map.entry(PRIDEWATER, new PlanetDef(PRIDEWATER, "Pridewater",
                        List.of(new AreaDef(4, 0), new AreaDef(4, 0), new AreaDef(3, 0)),
                        EnumSet.of(Side.NORTH, Side.SOUTH, Side.WEST))),
                Map.entry(TARSONIS, new PlanetDef(TARSONIS, "Tarsonis",
                        List.of(new AreaDef(3, 1), new AreaDef(4, 0), new AreaDef(3, 0)),
                        EnumSet.of(Side.NORTH, Side.SOUTH, Side.WEST))),
                Map.entry(TORUS, new PlanetDef(TORUS, "Torus",
                        List.of(new AreaDef(2, 0), new AreaDef(4, 0), new AreaDef(2, 0), new AreaDef(2, 2)),
                        EnumSet.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST))),
                Map.entry(VYCTOR_V, new PlanetDef(VYCTOR_V, "Vyctor V",
                        List.of(new AreaDef(3, 2), new AreaDef(4, 0)),
                        EnumSet.of(Side.EAST, Side.SOUTH, Side.WEST)))
        );
    }

    /**
     * The six Brood War planets ({@code docs/data/bw_planets.csv}), confirming Decision D9 exactly:
     * three areas carry a strategic-area flag (Erebus Station area 1, Gehenna Station area 0, Hydrax
     * area 3), three don't (Avernus Station, Moria, Paladino Belt) — so {@code AreaDef.strategic} is
     * a real per-area fact, not a per-planet one.
     */
    private static Map<PlanetDefId, PlanetDef> broodWarPlanets() {
        return Map.ofEntries(
                Map.entry(AVERNUS_STATION, new PlanetDef(AVERNUS_STATION, "Avernus Station",
                        List.of(
                                new AreaDef(4, AreaRestriction.GROUND_ONLY, false, 0),
                                new AreaDef(2, AreaRestriction.FLYING_ONLY, false, 1),
                                new AreaDef(3, AreaRestriction.GROUND_ONLY, false, 0)),
                        EnumSet.of(Side.NORTH, Side.EAST, Side.WEST), ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(EREBUS_STATION, new PlanetDef(EREBUS_STATION, "Erebus Station",
                        List.of(
                                new AreaDef(3, AreaRestriction.FLYING_ONLY, false, 2),
                                new AreaDef(4, AreaRestriction.GROUND_ONLY, true, 0)),
                        EnumSet.of(Side.EAST, Side.WEST), ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(GEHENNA_STATION, new PlanetDef(GEHENNA_STATION, "Gehenna Station",
                        List.of(
                                new AreaDef(2, AreaRestriction.FLYING_ONLY, true, 0),
                                new AreaDef(3, AreaRestriction.GROUND_ONLY, false, 0),
                                new AreaDef(3, AreaRestriction.GROUND_ONLY, false, 0)),
                        EnumSet.of(Side.NORTH, Side.SOUTH), ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(HYDRAX, new PlanetDef(HYDRAX, "Hydrax",
                        List.of(
                                new AreaDef(3, AreaRestriction.ANY, false, 0),
                                new AreaDef(2, AreaRestriction.FLYING_ONLY, false, 1),
                                new AreaDef(2, AreaRestriction.ANY, false, 0),
                                new AreaDef(3, AreaRestriction.FLYING_ONLY, true, 0)),
                        EnumSet.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST), ComponentAvailability.BROOD_WAR_ONLY)),
                // RuleId.MOB_BW_125: Moria's five areas need no special movement rule — the
                // existing Mobilize machinery already treats "move to any area of the active
                // planet" generically off PlanetDef.areaCount()/unitLimitPerArea(), with no
                // adjacency assumption baked in anywhere, so a "large" planet with more areas than
                // usual is already handled by construction (proven by MobilizeDeciderTest's own
                // Moria-based movement test, added alongside this milestone).
                Map.entry(MORIA, new PlanetDef(MORIA, "Moria",
                        List.of(
                                new AreaDef(3, AreaRestriction.ANY, false, 0),
                                new AreaDef(3, AreaRestriction.ANY, false, 0),
                                new AreaDef(2, AreaRestriction.ANY, false, 0),
                                new AreaDef(2, AreaRestriction.ANY, false, 0),
                                new AreaDef(2, AreaRestriction.FLYING_ONLY, false, 1)),
                        EnumSet.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST), ComponentAvailability.BROOD_WAR_ONLY)),
                Map.entry(PALADINO_BELT, new PlanetDef(PALADINO_BELT, "Paladino Belt",
                        List.of(
                                new AreaDef(3, AreaRestriction.ANY, false, 0),
                                new AreaDef(2, AreaRestriction.FLYING_ONLY, false, 1),
                                new AreaDef(2, AreaRestriction.ANY, false, 0),
                                new AreaDef(3, AreaRestriction.FLYING_ONLY, false, 1)),
                        EnumSet.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST), ComponentAvailability.BROOD_WAR_ONLY))
        );
    }

    /**
     * Real per-area Resource card defs for every {@link #planets()} entry ({@code
     * RuleId.CORE_BG_100}): one entry per area whose printed mineral or gas value is
     * nonzero, omitted entirely for an area with neither (never both — the physical board's areas
     * are always exactly one of resource-bearing-mineral, resource-bearing-gas, or conquest/empty,
     * a real-data invariant confirmed against every planet supplied). {@code Pridewater}'s area 0
     * (mineral, capacity 3) and {@code Tarsonis}'s areas 1/2 are the ones
     * {@code engine.state.GameStateFixtures} builds test boards against.
     *
     * <p>{@code RuleId.SET_BW_009}'s own Resource-card half: the six Brood War planets' own areas
     * (below) reuse this exact same {@link ResourceCardDef}/{@link ResourceCardId.AreaResourceCardId}
     * mechanism unchanged — a Brood War Resource card "functions exactly like [a] core
     * counterpart," so it needed no new catalog shape of its own, only more data.
     */
    static Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> resourceCards() {
        Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> cards = new LinkedHashMap<>();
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
        // Brood War planets (docs/data/bw_planets.csv).
        area(cards, AVERNUS_STATION, 0, ResourceType.GAS, 3);
        area(cards, AVERNUS_STATION, 2, ResourceType.MINERAL, 1);
        area(cards, GEHENNA_STATION, 1, ResourceType.GAS, 2);
        area(cards, GEHENNA_STATION, 2, ResourceType.MINERAL, 2);
        area(cards, HYDRAX, 0, ResourceType.MINERAL, 2);
        area(cards, HYDRAX, 2, ResourceType.GAS, 3);
        area(cards, MORIA, 0, ResourceType.GAS, 1);
        area(cards, MORIA, 1, ResourceType.MINERAL, 1);
        area(cards, MORIA, 2, ResourceType.GAS, 2);
        area(cards, MORIA, 3, ResourceType.MINERAL, 2);
        area(cards, PALADINO_BELT, 0, ResourceType.MINERAL, 1);
        area(cards, PALADINO_BELT, 2, ResourceType.MINERAL, 2);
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
    static PVector<ResourceCardDef> permanentResources() {
        return TreePVector.from(List.of(
                new ResourceCardDef(ResourceType.MINERAL, 4),
                new ResourceCardDef(ResourceType.GAS, 2)
        ));
    }

    /**
     * {@code SET-BG-060}'s printed player-count → cards-removed-per-Stage-I/II-group table — real
     * rules text (not component data). Six-player games use the full deck (no removal).
     */
    static Map<Integer, Integer> eventDeckRemovalCounts() {
        return Map.of(
                2, 20,
                3, 15,
                4, 10,
                5, 5,
                6, 0
        );
    }

    /**
     * {@code SET-BW-065}'s printed player-count → cards-removed-per-Stage-I/II-group table, which
     * supersedes {@link #eventDeckRemovalCounts()} under a Brood War ruleset — real rules text. Six
     * players remove 3 from each group, exactly the three Brood War designs each of those groups gains.
     */
    static Map<Integer, Integer> broodWarEventDeckRemovalCounts() {
        return Map.of(
                2, 19,
                3, 15,
                4, 11,
                5, 7,
                6, 3
        );
    }
}
