package engine.query;

import engine.catalog.Catalog;
import engine.catalog.FactionSheetDef;
import engine.state.GameState;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.Map;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;

/**
 * {@code RuleId.PLAN_BG_015}: how many of a player's own order tokens are still in his pile of
 * unused tokens. The normal and special (gold) tokens of one type are separate supplies.
 */
public final class OrderSupplyQuery {

    private OrderSupplyQuery() {
    }

    /**
     * {@code RuleId.PLAN_BG_015}/{@code SPO_BW_035}/{@code VAR_BW_170}: the tokens {@code player}'s
     * Faction Sheet gives him, less those on the board, those in his Special Order Pool and those
     * given up for good. Counts tokens only: whether he may place one is {@code
     * PlanningDecider.placementLegality}'s question.
     */
    public static int unused(GameState state, Catalog catalog, PlayerId player, OrderType type, boolean special) {
        int left = owned(state, catalog, player, type, special) - placed(state, player, type, special);
        if (special) {
            Player self = state.players().get(player);
            left -= self.specialOrderPool().getOrDefault(type, 0);
            left -= self.lostComponents().specialOrders().getOrDefault(type, 0);
        }
        return Math.max(0, left);
    }

    /**
     * {@link #unused} for every type {@code player} owns tokens of, used-up types included as
     * {@code 0}. The Star order is absent unless a Leadership card grants it. Empty for an id that
     * is no player.
     */
    public static PMap<OrderType, Integer> unusedByType(
            GameState state, Catalog catalog, PlayerId player, boolean special) {
        PMap<OrderType, Integer> result = HashTreePMap.empty();
        if (!state.players().containsKey(player)) {
            return result;
        }
        for (OrderType type : OrderType.values()) {
            boolean granted = type != OrderType.STAR
                    || LeadershipChoiceQuery.hasStarOrderTokenGranted(state, catalog, player);
            if (granted && owned(state, catalog, player, type, special) > 0) {
                result = result.plus(type, unused(state, catalog, player, type, special));
            }
        }
        return result;
    }

    /** How many of {@code player}'s tokens of {@code (type, special)} are on the board, being executed included. */
    public static int placed(GameState state, PlayerId player, OrderType type, boolean special) {
        return (int) state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player) && id.type() == type && id.special() == special)
                .count();
    }

    /** {@code RuleId.PLAN_BG_015}/{@code SCEN_BW_340}: the printed count, once per set of pieces he plays with. */
    private static int owned(GameState state, Catalog catalog, PlayerId player, OrderType type, boolean special) {
        FactionSheetDef sheet = FactionSheetQuery.forPlayer(state, catalog, player);
        Map<OrderType, Integer> printed = special ? sheet.specialOrderTokenCounts() : sheet.normalOrderTokenCounts();
        return printed.getOrDefault(type, 0) * ScenarioQuery.pieceSets(state, player);
    }
}
