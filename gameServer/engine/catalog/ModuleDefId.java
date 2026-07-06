package engine.catalog;

import engine.state.ModuleType;
import java.io.Serializable;

/**
 * Opaque catalog key for one faction's version of one module type ({@code MOD-BG-010}). Not every
 * pair exists: Zerg factions have no Supply module ({@code UNIT-BG-080}), so
 * {@code Catalog.modules()} simply has no {@code (ZERG, SUPPLY)} entry.
 */
public record ModuleDefId(Faction faction, ModuleType type) implements Serializable {
}
