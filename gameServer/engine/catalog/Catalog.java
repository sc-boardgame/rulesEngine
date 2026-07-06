package engine.catalog;

import engine.state.CardId;
import engine.state.OrderType;
import engine.state.PlayerId;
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
 * {@code RuleId.CORE_BG_150}) — the printed amount happens to be faction-independent, unlike
 * {@code workers}/{@code transports}/{@code bases} below.
 *
 * <p>{@code leaders} resolves a {@link PlayerId} to the {@link Faction} its leader belongs to
 * (e.g. {@code kerrigan}/{@code overmind} → {@code ZERG}) — {@code engine.state.Player} itself
 * still has no {@code faction} field (a leader's identity is a fixed printed fact, not per-game
 * state, principle 1), but {@code decide} needs a faction to resolve {@code workers}/
 * {@code transports}/{@code bases}' per-faction cost (M4.5, {@code RuleId.BLD_BG_080}/{@code 090}/
 * {@code 120}) — reusing {@link PlayerId} directly rather than minting a duplicate-shape key,
 * since a leader name already *is* the faction-determining fact (the same "no duplicate-shape
 * key" reasoning {@code resourceCards} already follows).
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
        PVector<ResourceCardDef> permanentResources,
        Map<PlayerId, Faction> leaders
) {
}
