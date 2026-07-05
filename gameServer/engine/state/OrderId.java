package engine.state;

import java.io.Serializable;

/**
 * Opaque id for one physical order token: an {@link OrderType}, permanently owned by
 * {@code owner}, disambiguated from that owner's other tokens of the same type by {@code index}
 * (architecture.md §4 "Id & ownership conventions") — the same shape as {@link UnitId}'s
 * {@code (type, index)} pair. This is what makes {@code Order} itself carry no {@code type}
 * field: a non-owner's redacted view omits the id entirely rather than exposing-then-hiding a
 * type field (architecture.md §6).
 */
public record OrderId(PlayerId owner, OrderType type, int index) implements Serializable {
}
