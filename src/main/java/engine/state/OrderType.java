package engine.state;

/**
 * Which standard order category a placed {@link Order} token represents. Baked into {@link
 * OrderId} rather than a separate {@code Order.type} field — mirroring how {@link UnitId} bakes
 * in {@code UnitDefId} (docs/architecture.md §4) — since a player's Build/Mobilize/Research order
 * tokens are distinct physical pieces, exactly like distinct unit types. Whether a token of a
 * given type is special or normal is a separate dimension, {@link OrderId#special}.
 *
 * <p>{@link #STAR} is Mengsk's own Brood War Star order (docs/brood-war-plan.md §3 Decision D13,
 * granted only by the Stage I Leadership card <em>The Sons Of Korhal</em>): unlike Build/Mobilize/
 * Research its concrete effect is chosen at execution time, not fixed by the token itself — see
 * {@code Command.ExecuteOrder}'s own trailing field once that milestone (BW5) lands it. The Brood
 * War Defend order ({@code DEF-BW-*}) is deliberately <em>not</em> a fifth value here — it never
 * sits in an order stack or gets revealed at all (Decision D7), so it is never an {@code OrderId}.
 */
public enum OrderType {
    BUILD,
    MOBILIZE,
    RESEARCH,
    STAR
}
