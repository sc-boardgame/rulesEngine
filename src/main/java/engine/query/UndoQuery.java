package engine.query;

import engine.event.Event;
import engine.state.BattleSide;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.UndoPoint;
import java.util.List;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * Which moves a player may undo ({@code RuleId.VAR_BG_150}): his own of the turn he is in, back to the
 * last one that let somebody see something hidden.
 */
public final class UndoQuery {

    private UndoQuery() {
    }

    /** How many of his last moves {@code player} may undo, one after the other. */
    public static int undoableMoves(GameState state, PlayerId player) {
        PVector<UndoPoint> points = state.undoPoints();
        return !points.isEmpty() && points.get(0).player().equals(player) ? points.size() : 0;
    }

    /** Whether {@code player} may undo the move that led from {@code before} through {@code events} to {@code after}. */
    public static boolean canBeUndone(GameState before, GameState after, PlayerId player, List<Event> events) {
        return events.stream().noneMatch(event -> reveals(event) || endsForGood(event))
                && !endsTurn(before, after, player);
    }

    private static boolean endsTurn(GameState before, GameState after, PlayerId player) {
        Frame root = root(after);
        return root.getClass() != root(before).getClass()
                || (root instanceof Frame.PlanningFrame planning
                        && !planning.pending().equals(((Frame.PlanningFrame) root(before)).pending()))
                || onTurn(after).filter(next -> !next.equals(player)).isPresent();
    }

    private static Frame root(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        return stack.get(stack.size() - 1);
    }

    /** The next Execution turn can be the same player's. What a forfeit or the host does is nobody's move to undo. */
    private static boolean endsForGood(Event event) {
        return event instanceof Event.ExecutionTurnAdvanced || event instanceof Event.PlayerForfeited
                || event instanceof Event.FactionChoiceMoved;
    }

    /**
     * Whether somebody sees something hidden: an order, a card, or how a random choice came out. A technology
     * that is bought only shuffles cards nobody sees into a deck, and an Event card is drawn unread
     * ({@code RuleId.EXEC_BG_060}).
     */
    private static boolean reveals(Event event) {
        return switch (event) {
            case Event.TechnologyPurchased _, Event.TechnologyGrantedByEventCard _,
                 Event.TechnologyGrantedByHeroGain _ -> false;
            case Event.OrderRevealed _, Event.EventCardDrawnForImmediateExecution _, Event.EventCardsRevealedToOwner _,
                 Event.LeadershipCardsRevealed _, Event.CombatDeckSearchPending _, Event.CombatCardsFlipped _,
                 Event.SkirmishCardsRevealed _ -> true;
            default -> event.rngAfter().isPresent();
        };
    }

    /** The only player the game waits for, or empty where several may act in any order. */
    private static Optional<PlayerId> onTurn(GameState state) {
        for (Frame frame : state.flow().stack()) {
            switch (frame) {
                case Frame.SetupFrame setup -> {
                    return inSetup(state, setup);
                }
                case Frame.PlanningFrame planning -> {
                    return planning.pending().stream().findFirst();
                }
                case Frame.ExecutionFrame execution -> {
                    return Optional.of(execution.current());
                }
                case Frame.RegroupingFrame regrouping -> {
                    return regrouping.step() == RegroupingStep.PLAY_EVENT_CARDS
                            ? EventCardTurnQuery.currentPlayer(state) : Optional.empty();
                }
                case Frame.BattleFrame battle -> {
                    return inBattle(battle);
                }
                case Frame.HeroRetaliationFrame retaliation -> {
                    return Optional.of(retaliation.player());
                }
                default -> {
                    // A step of the turn below it.
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<PlayerId> inSetup(GameState state, Frame.SetupFrame setup) {
        return setup.pendingBaseDecision().map(Frame.PendingBaseDecision::player)
                .or(() -> setup.pendingInstallationDecision().map(Frame.PendingInstallationDecision::player))
                .or(() -> SetupQuery.currentFactionChooser(state))
                .or(() -> SetupQuery.currentPlanetPlacer(state))
                .or(() -> SetupQuery.currentZAxisRoutePlacer(state))
                .or(() -> SetupQuery.currentStartingForcesPlacer(state));
    }

    /** {@code awaiting} is only kept up to date in the steps that read it. */
    private static Optional<PlayerId> inBattle(Frame.BattleFrame battle) {
        return switch (battle.step()) {
            case START_OF_BATTLE_ABILITIES, ASSIGN_SUPPORT, PLACE_COMBAT_CARDS ->
                    battle.awaiting().map(side -> controller(battle, side));
            case ESTABLISH_SKIRMISHES -> Optional.of(battle.attacker());
            case RESOLVE_SKIRMISHES -> battle.resolvingSkirmish().isPresent()
                    ? Optional.empty() : Optional.of(battle.attacker());
            case RESOLVE_RETREATS -> battle.pendingRetreat().map(retreat -> controller(battle, retreat.side()))
                    .or(() -> battle.pendingExcessUnitLoss().map(loss -> controller(battle, loss.side())));
            case PLACE_ORDER_TOKEN, DRAW_COMBAT_CARDS, RESOLVE_SPLASH_DAMAGE -> Optional.empty();
        };
    }

    private static PlayerId controller(Frame.BattleFrame battle, BattleSide side) {
        return side == BattleSide.ATTACKER ? battle.attacker() : battle.defender();
    }
}
