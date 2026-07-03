package engine.state;

/**
 * The order-token types a player may place during the Planning Phase and later execute
 * (PLAN-BG-010, EXEC-BG-*). The three base orders — Build (BLD-BG-*), Mobilize (MOB-BG-*),
 * Research (RCH-BG-*) — plus their special variants (SPO-BG-*), which are gated on R&D modules.
 * The Brood War Defend order (DEF-BW-*) is deliberately omitted until M12.
 */
public enum OrderType {
    BUILD,
    MOBILIZE,
    RESEARCH,
    SPECIAL_BUILD,
    SPECIAL_MOBILIZE,
    SPECIAL_RESEARCH
}
