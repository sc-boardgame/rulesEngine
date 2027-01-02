package engine.query;

import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlayerId;
import org.pcollections.PVector;

/** Whether the open order has done anything yet ({@code RuleId.EXEC_BG_055}). */
public final class OrderUseQuery {

    private OrderUseQuery() {
    }

    /**
     * {@code RuleId.EXEC_BG_055}: whether {@code player}'s open Build or Mobilize order would end with an
     * Event card because nothing was built or no unit was moved. Never for a Leadership card's Build
     * order, which has no token.
     */
    public static boolean endingDrawsEventCard(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || ScenarioQuery.isUnplayedOvermind(state, player)) {
            return false;
        }
        return switch (stack.get(0)) {
            case Frame.BuildFrame build -> build.order().owner().equals(player) && !build.builtAnything()
                    && !LeadershipChoiceQuery.isLeadershipBuildOrder(build.order());
            case Frame.MobilizeFrame mobilize ->
                    mobilize.order().owner().equals(player) && mobilize.movedThisOrder().isEmpty();
            default -> false;
        };
    }
}
