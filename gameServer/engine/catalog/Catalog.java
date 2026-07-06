package engine.catalog;

import engine.state.CardId;
import engine.state.OrderType;
import engine.state.ResourceCardId;
import java.util.Map;
import org.pcollections.PVector;

/**
 * The explicit catalog aggregate root (architecture.md §11) — an ordinary, non-serialized data
 * value, not a static/global lookup table. {@code Engine} is constructed with one instance;
 * {@link CatalogExporter} exports that exact same instance, so there is never a second, parallel
 * copy of catalog data that could drift out of sync with what {@code Decider}/{@code rules}/
 * {@code view} actually resolve ids against.
 *
 * <p>Ruleset-independent by design (§11): grows as later milestones add faction/technology/
 * module definitions, but never shrinks or forks per {@code Ruleset}.
 *
 * <p>{@code resourceCards} is keyed directly by {@link ResourceCardId.AreaResourceCardId} — the
 * *state* id type, not a fresh catalog-only {@code *DefId} — since that id already names a fixed,
 * printed-per-copy-of-the-game planet+area (the same "no instance-specific data" identity
 * {@link PlanetDef} uses), so a duplicate-shape key would buy nothing ({@code RuleId.CORE_BG_100}/
 * {@code RuleId.CORE_BG_110}). {@code permanentResources} is generic across all factions
 * (index-aligned with {@link ResourceCardId.PermanentResourceId#index()}, size 2 per
 * {@code RuleId.CORE_BG_150}), not keyed by {@link Faction}: {@code engine.state.Player} has no
 * {@code faction} field yet (deferred to M6), so per-faction permanent-resource data can't be
 * looked up today — the same deferral category as the {@code UNIT-BG-030} faction-agnostic stub
 * formula.
 */
public record Catalog(
        Map<CardId, CardDef> cards,
        Map<UnitDefId, UnitDef> units,
        Map<PlanetDefId, PlanetDef> planets,
        Map<OrderType, Integer> normalOrderTokenCounts,
        Map<OrderType, Integer> specialOrderTokenCounts,
        Map<BuildingDefId, BuildingDef> buildings,
        Map<Faction, WorkerDef> workers,
        Map<Faction, TransportDef> transports,
        Map<Faction, BaseDef> bases,
        Map<ModuleDefId, ModuleDef> modules,
        Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> resourceCards,
        PVector<ResourceCardDef> permanentResources
) {
}
