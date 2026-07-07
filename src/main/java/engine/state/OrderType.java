package engine.state;

/**
 * Which standard order category a placed {@link Order} token represents. Baked into {@link
 * OrderId} rather than a separate {@code Order.type} field — mirroring how {@link UnitId} bakes
 * in {@code UnitDefId} (docs/architecture.md §4) — since a player's Build/Mobilize/Research order
 * tokens are distinct physical pieces, exactly like distinct unit types. Whether a token of a
 * given type is special or normal is a separate dimension, {@link OrderId#special}; the
 * special-order mechanics themselves ({@code SPO-BG-*}/{@code SPO-BW-*}) and the Brood War Defend
 * order ({@code DEF-BW-*}) are out of scope until M10/M12.
 */
public enum OrderType {
    BUILD,
    MOBILIZE,
    RESEARCH
}
