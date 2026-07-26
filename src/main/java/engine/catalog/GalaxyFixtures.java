package engine.catalog;

import static engine.catalog.CatalogFixtures.ABADDON;
import static engine.catalog.CatalogFixtures.ANTIGA_PRIME;
import static engine.catalog.CatalogFixtures.BHEKAR_RO;
import static engine.catalog.CatalogFixtures.BRAKEN;
import static engine.catalog.CatalogFixtures.CHAU_SARA;
import static engine.catalog.CatalogFixtures.DYLAR_IV;
import static engine.catalog.CatalogFixtures.HALCYON;
import static engine.catalog.CatalogFixtures.HELIOS;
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
 * The real base-game galaxy (M6.1/M6.10, {@code docs/data/planets.csv}/{@code
 * docs/plans/m6-setup-galaxy-plan.md}'s Decision 2): every planet tile, its per-area resource
 * cards, the generic permanent resources, and {@code SET-BG-060}'s player-count removal table.
 * Pulled out of {@link CatalogFixtures} so the galaxy's own data lives together instead of
 * interleaved with card-family data.
 */
final class GalaxyFixtures {

    private GalaxyFixtures() {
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
     * separately ({@link #resourceCards()}) since they key off {@link ResourceCardId} rather than
     * living on {@link PlanetDef} itself.
     */
    static Map<PlanetDefId, PlanetDef> planets() {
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
     * Real per-area Resource card defs for every {@link #planets()} entry (M6.1/M6.10,
     * {@code RuleId.CORE_BG_100}): one entry per area whose printed mineral or gas value is
     * nonzero, omitted entirely for an area with neither (never both — the physical board's areas
     * are always exactly one of resource-bearing-mineral, resource-bearing-gas, or conquest/empty,
     * a real-data invariant confirmed against every planet supplied). {@code Pridewater}'s area 0
     * (mineral, capacity 3) and {@code Tarsonis}'s areas 1/2 are the ones
     * {@code engine.state.GameStateFixtures} builds test boards against.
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
     * rules text (not component data), so populated with the real printed numbers now rather than
     * left as a placeholder pending M6.10. Six-player games use the full deck (no removal).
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
}
