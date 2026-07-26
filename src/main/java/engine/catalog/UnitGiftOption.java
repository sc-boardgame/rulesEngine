package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * One printed "OR" branch of a unit-gift Event card ({@link EventCardEffect.GainUnits}/{@link
 * EventCardEffect.GainUnitsOrTransports}, M11.3) — {@code units} bundles every unit type/count the
 * branch grants together (Reinforcements/Flagship's own two-unit branches), all landing in the
 * same chosen destination area atomically.
 */
public record UnitGiftOption(PVector<UnitGift> units) implements Serializable {

    /** The common single-unit-type-and-count branch (Scouting Party/Air Support's own three branches). */
    public UnitGiftOption(UnitDefId unit, int count) {
        this(TreePVector.singleton(new UnitGift(unit, count)));
    }
}
