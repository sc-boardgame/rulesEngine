package engine.state;

import java.io.Serializable;

/**
 * Opaque id for one physical order token: an {@link OrderType}, permanently owned by
 * {@code owner}, disambiguated from that owner's other tokens of the same {@code (type,
 * special)} pile by {@code index} (docs/architecture.md §4 "Id & ownership conventions") — the same
 * shape as {@link UnitId}'s {@code (type, index)} pair. {@code special} is part of the token's
 * identity for the same reason {@code type} is: a special Build token is a physically distinct
 * piece from a normal Build token, not a mutable flag on a shared one ({@code SPO-BG-*}/
 * {@code SPO-BW-*}, out of scope until M10/M12). This is also what makes {@code Order} itself
 * carry neither a {@code type} nor a {@code special} field: a non-owner's redacted view omits the
 * id entirely rather than exposing-then-hiding either one (docs/architecture.md §6).
 */
public record OrderId(PlayerId owner, OrderType type, boolean special, int index) implements Serializable {
}
