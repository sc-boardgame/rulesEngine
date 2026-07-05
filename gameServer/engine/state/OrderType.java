package engine.state;

/**
 * Which standard order category a placed {@link Order} token represents. Baked into {@link
 * OrderId} rather than a separate {@code Order.type} field — mirroring how {@link UnitId} bakes
 * in {@code UnitDefId} (architecture.md §4) — since a player's Build/Mobilize/Research order
 * tokens are distinct physical pieces, exactly like distinct unit types. Special orders
 * ({@code SPO-BG-*}) and the Brood War Defend order ({@code DEF-BW-*}) are out of scope until
 * M10/M12.
 */
public enum OrderType {
    BUILD,
    MOBILIZE,
    RESEARCH
}
