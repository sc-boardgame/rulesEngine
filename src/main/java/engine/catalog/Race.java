package engine.catalog;

/**
 * The three base-game races. Printed cost/unlock facts ({@link UnitDef}, {@link BuildingDef},
 * {@link WorkerDef}, {@link TransportDef}, {@link BaseDef}, {@link ModuleDef}) vary by race, so
 * this lives in the catalog. Not to be confused with {@link Faction} — the six individual
 * playable leaders (two per race), which is what {@code engine.state.Player.faction()} actually
 * carries.
 */
public enum Race {
    ZERG, TERRAN, PROTOSS
}
