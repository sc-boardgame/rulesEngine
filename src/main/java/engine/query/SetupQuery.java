package engine.query;

import engine.catalog.Faction;
import engine.state.GameState;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.Optional;

/**
 * Pure reads over {@link GameState} for {@code SetupStep.CHOOSE_FACTIONS} ({@code RuleId.SET_BG_020},
 * M6.3) — mirrors {@code EventCardTurnQuery}'s "derive, don't materialize" house style: whose turn
 * it is to choose is always recomputable from {@code state.players()} alone (docs/plans/
 * m6-setup-galaxy-plan.md's M6.2 bootstrap leaves every seat absent from that map until he
 * chooses — "never minted until real," the same discipline {@code GAL-BG-020}'s undrawn planets
 * follow), so {@code Frame.SetupFrame} needs no extra field at all to track it.
 */
public final class SetupQuery {

    private SetupQuery() {
    }

    /**
     * Whoever, in seating order from {@code Flow.firstPlayer}, has no {@code Player} entry yet —
     * empty once every seat in {@code Flow.turnOrder} has chosen (the step should already have
     * advanced past {@code CHOOSE_FACTIONS} by then).
     */
    public static Optional<PlayerId> currentFactionChooser(GameState state) {
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            if (!state.players().containsKey(player)) {
                return Optional.of(player);
            }
        }
        return Optional.empty();
    }

    /** Whether any seated player has already claimed {@code faction} this game. */
    public static boolean isFactionClaimed(GameState state, Faction faction) {
        for (Player player : state.players().values()) {
            if (player.faction() == faction) {
                return true;
            }
        }
        return false;
    }
}
