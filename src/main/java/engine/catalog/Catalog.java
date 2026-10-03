package engine.catalog;

import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.LeadershipCardId;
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
 * <p>Ruleset-independent by design (§11): grows as faction/technology/module definitions are
 * added, but never shrinks or forks per {@code Ruleset}.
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
 * <p>{@code eventCards} is keyed by {@link EventCardId} — the state id type, following the same
 * "no duplicate-shape key" reasoning {@code resourceCards} already follows, since an Event card's
 * id already names one fixed, printed physical card.
 *
 * <p>{@code ordersPerRound} is {@code PLAN-BG-010}'s "each player places exactly four orders on
 * game turns" — a genuinely separate fact from {@code FactionSheetDef.normalOrderTokenCounts}, which
 * sums to a different number (2 Build + 2 Mobilize + 2 Research = 6 per {@code PLAN-BG-015}'s token
 * cap, not 4) and is constant across BG/BW ({@code SPO-BW-025}'s "still no more than four orders
 * total"). {@code RegroupingDecider}'s Step 10 reads it (via {@code RoundQuery.seatingOrder}) to
 * build each new round's full placement schedule.
 *
 * <p>{@code factionCardPool} is each {@link Faction}'s full Combat+Technology card pool ({@code
 * SET-BG-090} partitions this by {@link CardDef}'s sealed type at split time); {@code
 * eventDeckRemovalCounts} is {@code SET-BG-060}'s player-count → cards-removed-per-stage table;
 * {@code broodWarEventDeckRemovalCounts} is {@code SET-BW-065}'s table, which supersedes it under a
 * Brood War ruleset (BW11 — the Brood War Event cards it assumes are now in {@code eventCards}). A
 * {@code PlayerId} resolves to its {@link Faction} via {@code engine.state.Player#faction()}.
 *
 * <p>{@code factionSheets}/{@code broodWarFactionSheets} ({@code SET-BW-008}, docs/brood-war-plan.md
 * §3 Decision D2b) consolidate what used to be seven separate per-faction/per-race {@code Catalog}
 * fields (order token counts, hand limit, starting units/workers/transports, module-space cap) into
 * one {@link FactionSheetDef} per faction, kept as two parallel maps — one per {@link
 * engine.rules.RuleSource} — rather than a single map keyed by a faction/ruleset tuple, since {@code
 * engine.catalog} may not depend on {@code engine.rules} at all (§9: "catalog depends on nothing").
 * {@code engine.query.FactionSheetQuery} resolves which map a call site reads. Every faction has an
 * entry in both maps: the two Brood War Faction Sheets are a wholesale replacement of the core
 * sheets ({@code SET-BW-008}), not a per-field overlay on top of them.
 *
 * <p>{@code broodWarUnitOverlays} ({@code SET-BW-008}, Decision D2b): the small number of existing
 * unit types Brood War re-stats wholesale (Zerg Scourge, Protoss Archon, per {@code
 * docs/data/bw_replaced_units.csv}) — a {@link UnitDefId} present here overrides that unit's own
 * {@link #units()} entry under a Brood War ruleset; absent for every unit Brood War leaves
 * unchanged (the vast majority). {@code UnitDefId} keeps one id per physical figure regardless —
 * this is a stat overlay, not a second unit type.
 *
 * <p>{@code installations} ({@code INST-BW-010}…{@code 050}): the installation component library.
 * Only the Infested Command Center has a real entry as of this milestone (BW1) — the other three
 * named installations (Cerebrate, Overmind, Warp Gate) are minted only once their own granting
 * Stage I Leadership card is authored (BW3/BW4), per {@link InstallationDef}'s own Javadoc.
 *
 * <p>{@code specialVictoryObjectives} ({@code WIN-BG-040}): each of the five non-Aldaris {@link
 * Faction}'s own printed Special Victory objective, hand-transcribed from {@code
 * docs/data/special_victory_conditions.json} — see {@link SpecialVictoryObjective}'s own Javadoc
 * for why Aldaris carries no entry here.
 *
 * <p>{@code leadershipCards} ({@code LEAD-BW-010}, BW3): the full 42-card Leadership library — see
 * {@link LeadershipCardDef}'s own Javadoc for why every card is transcribed regardless of whether
 * its own {@code effects} has landed yet.
 *
 * <p>{@code guardTokenComponentLimit} ({@code DEF-BW-040}, BW6): the printed physical supply of 12
 * guard tokens, shared across every player rather than tracked per faction/race — the same
 * "genuinely separate fact, not derivable from any per-faction table" reasoning {@code
 * ordersPerRound} already follows for its own single ruleset-scoped scalar.
 */
public record Catalog(
        Map<CardId, CardDef> cards,
        Map<UnitDefId, UnitDef> units,
        Map<PlanetDefId, PlanetDef> planets,
        Map<BuildingDefId, BuildingDef> buildings,
        Map<Race, WorkerDef> workers,
        Map<Race, TransportDef> transports,
        Map<Race, BaseDef> bases,
        Map<ModuleDefId, ModuleDef> modules,
        Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> resourceCards,
        PVector<ResourceCardDef> permanentResources,
        Map<EventCardId, EventCardDef> eventCards,
        int ordersPerRound,
        Map<Faction, PVector<CardId>> factionCardPool,
        Map<Integer, Integer> eventDeckRemovalCounts,
        Map<Faction, SpecialVictoryObjective> specialVictoryObjectives,
        Map<Faction, FactionSheetDef> factionSheets,
        Map<Faction, FactionSheetDef> broodWarFactionSheets,
        Map<UnitDefId, UnitDef> broodWarUnitOverlays,
        Map<InstallationDefId, InstallationDef> installations,
        Map<LeadershipCardId, LeadershipCardDef> leadershipCards,
        int guardTokenComponentLimit,
        Map<Integer, Integer> broodWarEventDeckRemovalCounts
) {

    /**
     * The pre-BW11 shape: {@code broodWarEventDeckRemovalCounts} defaults to {@code SET-BW-065}'s
     * printed table, which is rules text rather than component data and so never varies between
     * catalogs.
     */
    public Catalog(
            Map<CardId, CardDef> cards,
            Map<UnitDefId, UnitDef> units,
            Map<PlanetDefId, PlanetDef> planets,
            Map<BuildingDefId, BuildingDef> buildings,
            Map<Race, WorkerDef> workers,
            Map<Race, TransportDef> transports,
            Map<Race, BaseDef> bases,
            Map<ModuleDefId, ModuleDef> modules,
            Map<ResourceCardId.AreaResourceCardId, ResourceCardDef> resourceCards,
            PVector<ResourceCardDef> permanentResources,
            Map<EventCardId, EventCardDef> eventCards,
            int ordersPerRound,
            Map<Faction, PVector<CardId>> factionCardPool,
            Map<Integer, Integer> eventDeckRemovalCounts,
            Map<Faction, SpecialVictoryObjective> specialVictoryObjectives,
            Map<Faction, FactionSheetDef> factionSheets,
            Map<Faction, FactionSheetDef> broodWarFactionSheets,
            Map<UnitDefId, UnitDef> broodWarUnitOverlays,
            Map<InstallationDefId, InstallationDef> installations,
            Map<LeadershipCardId, LeadershipCardDef> leadershipCards,
            int guardTokenComponentLimit) {
        this(cards, units, planets, buildings, workers, transports, bases, modules, resourceCards,
                permanentResources, eventCards, ordersPerRound, factionCardPool, eventDeckRemovalCounts,
                specialVictoryObjectives, factionSheets, broodWarFactionSheets, broodWarUnitOverlays, installations,
                leadershipCards, guardTokenComponentLimit, GalaxyFixtures.broodWarEventDeckRemovalCounts());
    }
}
