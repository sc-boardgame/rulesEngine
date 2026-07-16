package engine.catalog;

import java.io.Serializable;

/**
 * Printed, per-race module facts: purchase cost ({@code RES-BG-010}) and the total number of
 * physical module tokens a faction of that race has ({@code MOD-BG-010}). The per-faction
 * Faction-Sheet space cap and each module's effect ({@code MOD-BG-020/030}) are later milestones'
 * concern (M4.5 purchase mechanic, M10 R&D effect) — this only carries the printed number.
 */
public record ModuleDef(ModuleDefId id, Cost cost, int componentCount) implements Serializable {
}
