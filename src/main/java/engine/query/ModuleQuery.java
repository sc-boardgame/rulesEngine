package engine.query;

import engine.catalog.Catalog;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.Player;
import engine.state.PlayerId;

/**
 * How many modules of a type a player's module <em>abilities</em> count as having
 * (docs/plans/bw10-heroes-stage-two-leadership-plan.md Decision D9) — distinct from {@code
 * Player.moduleCounts}' raw "physical module tokens built" count, which {@code
 * ComponentLimitQuery} and {@code RuleId.MOD_BG_010}'s module-space cap keep reading directly.
 */
public final class ModuleQuery {

    private ModuleQuery() {
    }

    /**
     * {@code player}'s built {@code type} modules as read by that module's own printed ability —
     * {@code RuleId.MOD_BG_020}'s Supply build-limit bump and {@code RuleId.MOD_BG_030}/{@code
     * RuleId.SPO_BW_035}'s R&D special-order allowance. Make Do With Little (BW10.11) doubles R&D
     * and Supply: "Each of your 'Research and Development' and 'Supply' modules are treated as 2
     * modules of the same type" ({@link LeadershipChoiceQuery#hasMakeDoWithLittle}). Every other
     * type, and every player without the card, reads the raw stored count unchanged.
     */
    public static int effectiveModuleCount(GameState state, Catalog catalog, PlayerId player, ModuleType type) {
        Player p = state.players().get(player);
        if (p == null) {
            return 0;
        }
        int built = p.moduleCounts().getOrDefault(type, 0);
        boolean doubled = type == ModuleType.SUPPLY || type == ModuleType.RESEARCH_AND_DEVELOPMENT;
        if (doubled && LeadershipChoiceQuery.hasMakeDoWithLittle(state, catalog, player)) {
            return 2 * built;
        }
        return built;
    }
}
