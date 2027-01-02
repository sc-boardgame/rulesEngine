package engine.query;

import engine.catalog.Catalog;
import engine.catalog.PlanetDefId;
import engine.catalog.UnitDefId;
import engine.catalog.UnitGift;
import engine.catalog.UnitGiftOption;
import engine.state.GameState;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/** Whether the units an Event card grants fit, and which of his own the player may destroy for them ({@code UNIT-BG-090}). */
public final class UnitGiftQuery {

    private UnitGiftQuery() {
    }

    /** A unit type of {@code option} that lacks figures once {@code destroyed} is gone ({@code UNIT-BG-050}), if any. */
    public static Optional<UnitDefId> typeWithoutFigures(
            GameState state, Catalog catalog, PlayerId player, UnitGiftOption option, Set<UnitId> destroyed) {
        Map<UnitDefId, Integer> inPlay = new HashMap<>();
        for (UnitGift gift : option.units()) {
            int freed = (int) destroyed.stream().filter(id -> id.type().equals(gift.unit())).count();
            inPlay.putIfAbsent(gift.unit(), ComponentLimitQuery.unitsInPlay(state, player, gift.unit()) - freed);
            inPlay.merge(gift.unit(), gift.count(), Integer::sum);
        }
        return option.units().stream().map(UnitGift::unit)
                .filter(type -> inPlay.get(type) > ComponentLimitQuery.unitComponentLimit(state, catalog, player, type))
                .findFirst();
    }

    /** Whether the area has room for all of {@code option} once {@code destroyed} is gone ({@code UNIT-BG-010}). */
    public static boolean hasRoom(GameState state, Catalog catalog, PlayerId player, UnitGiftOption option,
                                  PlanetId planet, int areaIndex, Set<UnitId> destroyed) {
        int granted = option.units().stream().mapToInt(UnitGift::count).sum();
        return ConstructionQuery.effectiveUnitCountInAreaWithout(state, catalog, player, planet, areaIndex, destroyed) + granted
                <= catalog.planets().get(new PlanetDefId(planet.name())).unitLimitPerArea().get(areaIndex);
    }

    /** {@code UNIT-BG-090}: only his own units of the types granted, and none the gift would fit without. */
    public static boolean mayDestroy(GameState state, Catalog catalog, PlayerId player, UnitGiftOption option,
                                     PlanetId planet, int areaIndex, Set<UnitId> destroyed) {
        return destroyed.stream().allMatch(id -> isReplaceable(state, player, option, id)
                && !fits(state, catalog, player, option, planet, areaIndex, without(destroyed, id)));
    }

    /**
     * The sets of own units whose destruction makes the gift fit, or only the empty one if it fits as
     * it is. Units alike (same type and area, neither or both a hero) are offered once.
     */
    public static List<PSet<UnitId>> waysToFit(
            GameState state, Catalog catalog, PlayerId player, UnitGiftOption option, PlanetId planet, int areaIndex) {
        if (fits(state, catalog, player, option, planet, areaIndex, Set.of())) {
            return List.of(HashTreePSet.empty());
        }
        List<UnitId> candidates = state.units().keySet().stream()
                .filter(id -> isReplaceable(state, player, option, id))
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList();
        int granted = option.units().stream().mapToInt(UnitGift::count).sum();
        List<PSet<UnitId>> ways = new ArrayList<>();
        Set<Map<Object, Integer>> seen = new HashSet<>();
        List<PSet<UnitId>> open = List.of(HashTreePSet.empty());
        // Each unit granted calls for at most one figure and one place, so for two units destroyed.
        for (int size = 1; size <= 2 * granted && !open.isEmpty(); size++) {
            List<PSet<UnitId>> larger = new ArrayList<>();
            for (PSet<UnitId> set : open) {
                for (UnitId id : candidates) {
                    PSet<UnitId> next = set.plus(id);
                    if (set.contains(id) || !seen.add(kinds(state, next))) {
                        continue;
                    }
                    if (!fits(state, catalog, player, option, planet, areaIndex, next)) {
                        larger.add(next);
                    } else if (mayDestroy(state, catalog, player, option, planet, areaIndex, next)) {
                        ways.add(next);
                    }
                }
            }
            open = larger;
        }
        return ways;
    }

    private static boolean fits(GameState state, Catalog catalog, PlayerId player, UnitGiftOption option,
                                PlanetId planet, int areaIndex, Set<UnitId> destroyed) {
        return typeWithoutFigures(state, catalog, player, option, destroyed).isEmpty()
                && hasRoom(state, catalog, player, option, planet, areaIndex, destroyed);
    }

    private static boolean isReplaceable(GameState state, PlayerId player, UnitGiftOption option, UnitId id) {
        Unit unit = state.units().get(id);
        return unit != null && UnitQuery.isReplaceable(unit, player)
                && option.units().stream().anyMatch(gift -> gift.unit().equals(id.type()));
    }

    private static Set<UnitId> without(Set<UnitId> units, UnitId id) {
        Set<UnitId> rest = new HashSet<>(units);
        rest.remove(id);
        return rest;
    }

    private static Map<Object, Integer> kinds(GameState state, Set<UnitId> units) {
        Map<Object, Integer> out = new HashMap<>();
        for (UnitId id : units) {
            Unit unit = state.units().get(id);
            out.merge(List.of(id.type(), unit.location(), UnitQuery.isHero(unit)), 1, Integer::sum);
        }
        return out;
    }
}
