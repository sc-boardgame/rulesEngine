package engine.catalog;

import java.io.Serializable;

/**
 * {@code count} free copies of {@code unit} — one printed unit-type line inside a {@link
 * UnitGiftOption} (M11.3, e.g. Reinforcements' "1 free Marine and 1 free Siege Tank" branch is two
 * of these).
 */
public record UnitGift(UnitDefId unit, int count) implements Serializable {
}
