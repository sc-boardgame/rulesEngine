package engine.query;

import engine.catalog.Catalog;
import engine.catalog.Faction;
import engine.catalog.FactionSheetDef;
import engine.state.GameState;
import engine.state.Player;
import engine.state.PlayerId;

/**
 * Resolves which of {@link Catalog#factionSheets()}/{@link Catalog#broodWarFactionSheets()} a call
 * site should read ({@code SET-BW-008}, docs/brood-war-plan.md §3 Decision D2b) — the one place
 * that branches on {@code Ruleset.broodWar()} for faction-sheet data, so every consumer (Planning's
 * order-token cap, Setup's starting hand/roster, Build's module-space cap, …) reads through this
 * rather than re-deriving the branch itself.
 */
public final class FactionSheetQuery {

    private FactionSheetQuery() {
    }

    /** {@code faction}'s own sheet under {@code broodWar}. */
    public static FactionSheetDef of(Catalog catalog, Faction faction, boolean broodWar) {
        return broodWar ? catalog.broodWarFactionSheets().get(faction) : catalog.factionSheets().get(faction);
    }

    /** Convenience overload: resolves {@code player}'s own faction and the current game's ruleset. */
    public static FactionSheetDef forPlayer(GameState state, Catalog catalog, PlayerId player) {
        Player p = state.players().get(player);
        return of(catalog, p.faction(), state.ruleset().broodWar());
    }
}
