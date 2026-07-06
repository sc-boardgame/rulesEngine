package engine.catalog;

/**
 * The three base-game factions. Printed cost/unlock facts ({@link UnitDef}, {@link BuildingDef},
 * {@link WorkerDef}, {@link TransportDef}, {@link BaseDef}, {@link ModuleDef}) vary by faction, so
 * this lives in the catalog even though {@code state.Player} has no {@code faction} field yet
 * (deferred to M6 real Setup, per that record's own Javadoc).
 */
public enum Faction {
    ZERG, TERRAN, PROTOSS
}
