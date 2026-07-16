package engine.catalog;

import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.OrderType;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import java.util.Map;
import org.pcollections.PVector;

/**
 * The explicit catalog aggregate root (docs/architecture.md §11) — an ordinary, non-serialized data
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
 * <p>{@code leaders} resolves a {@link PlayerId} to the {@link Faction} its leader is (e.g.
 * {@code kerrigan} → {@code Faction.KERRIGAN}) — {@code engine.state.Player} itself still has no
 * {@code faction} field (a leader's identity is a fixed printed fact, not per-game state,
 * principle 1), but {@code decide} needs a faction to resolve {@code workers}/{@code transports}/
 * {@code bases}' per-race cost via {@code Faction.race()} (M4.5, {@code RuleId.BLD_BG_080}/
 * {@code 090}/{@code 120}) — reusing {@link PlayerId} directly rather than minting a
 * duplicate-shape key, since a leader name already *is* the faction-determining fact (the same
 * "no duplicate-shape key" reasoning {@code resourceCards} already follows).
 *
 * <p>{@code eventCards} is keyed by {@link EventCardId} — the state id type, following the same
 * "no duplicate-shape key" reasoning as {@code resourceCards}/{@code leaders} above, since an
 * Event card's id already names one fixed, printed physical card. {@code combatCardHandLimit} is
 * {@code REGR-BG-180}'s (M5.6) per-race printed hand limit (six, eight for Terran) — the same
 * per-race-printed-number shape {@code normalOrderTokenCounts} already established.
 *
 * <p>{@code ordersPerRound} is {@code PLAN-BG-010}'s "each player places exactly four orders on
 * game turns" — a genuinely separate fact from {@code normalOrderTokenCounts}, which sums to a
 * different number (2 Build + 2 Mobilize + 2 Research = 6 per {@code PLAN-BG-015}'s token cap, not
 * 4) and is constant across BG/BW ({@code SPO-BW-025}'s "still no more than four orders total").
 * {@code RegroupingDecider}'s Step 10 reads it (via {@code RoundQuery.seatingOrder}) to build each
 * new round's full placement schedule — the fact {@code Applier} used to re-derive on its own
 * from a hardcoded constant before this field existed, a standing violation of "apply is a
 * mechanical fold" this milestone closes.
 */
public record Catalog(
        Map<CardId, CardDef> cards,
        Map<UnitDefId, UnitDef> units,
        Map<PlanetDefId, PlanetDef> planets,
        Map<OrderType, Integer> normalOrderTokenCounts,
        Map<OrderType, Integer> specialOrderTokenCounts,
        Map<BuildingDefId, BuildingDef> buildings,
        Map<Race, WorkerDef> workers,
        Map<Race, TransportDef> transports,
        Map<Race, BaseDef> bases,
        Map<ModuleDefId, ModuleDef> modules,
        Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> resourceCards,
        PVector<ResourceCardDef> permanentResources,
        Map<PlayerId, Faction> leaders,
        Map<EventCardId, EventCardDef> eventCards,
        Map<Race, Integer> combatCardHandLimit,
        int ordersPerRound
) {
}
