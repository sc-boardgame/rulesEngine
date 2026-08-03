package engine.catalog;

import engine.state.OrderType;
import java.io.Serializable;
import java.util.Map;
import org.pcollections.PVector;

/**
 * One faction's printed Faction Sheet numbers (docs/brood-war-plan.md §3 Decision D2b), consolidating
 * what used to be seven of {@link Catalog}'s own parallel {@code Map<Faction, ...>}/{@code
 * Map<Race, ...>} fields ({@code normalOrderTokenCounts}, {@code specialOrderTokenCounts}, {@code
 * combatCardHandLimit}, {@code startingUnits}, {@code startingWorkers}, {@code startingTransports},
 * {@code moduleSpaceLimit}) into one record per sheet.
 *
 * <p>{@code SET-BW-008}: the Brood War Faction Sheets <em>replace</em> the core sheets rather than
 * revising them in place, so {@link Catalog} carries two full maps — {@code factionSheets} (base
 * game) and {@code broodWarFactionSheets} — rather than a single map keyed by a
 * faction/ruleset tuple; {@code engine.query.FactionSheetQuery} resolves which one a call site
 * reads. This is a deliberate simplification of the plan's own "(Faction, RuleSource)" tuple-key
 * phrasing: {@code engine.catalog} may not depend on {@code engine.rules.RuleSource} at all
 * (docs/architecture.md §9: "catalog depends on nothing"), and two parallel {@code Map<Faction, ...>}
 * fields keep the same per-faction lookup ergonomics every other {@link Catalog} field already uses.
 *
 * <p>Under Brood War, {@code startingUnits}/{@code startingWorkers}/{@code startingTransports} are
 * structurally unused: {@code LEAD-BW-060} moves a faction's starting roster onto its chosen Stage I
 * Leadership card instead (data confirmed in {@code bw_leadership_cards.ods} — workers and
 * transports move with it too, even though {@code LEAD-BW-060} only names units). A Brood War sheet
 * therefore carries an empty roster and zero workers/transports here — not a placeholder pending
 * later data, but the genuine "this ruleset doesn't source this fact from here" state; the
 * Leadership subsystem (BW3) is what actually supplies these three once it lands.
 */
public record FactionSheetDef(
        Map<OrderType, Integer> normalOrderTokenCounts,
        Map<OrderType, Integer> specialOrderTokenCounts,
        int combatCardHandLimit,
        PVector<UnitDefId> startingUnits,
        int startingWorkers,
        int startingTransports,
        int moduleSpaceLimit
) implements Serializable {
}
