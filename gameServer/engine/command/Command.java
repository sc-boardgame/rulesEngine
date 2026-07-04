package engine.command;

import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.io.Serializable;
import java.util.Objects;

/**
 * A player's input to the engine — the only way the game state changes (architecture.md §3). Each
 * command must satisfy an open {@link engine.state.InputRequest} and pass the relevant rule
 * predicates; otherwise the reducer returns a typed {@link Rejection}.
 *
 * <p>{@code Command} is {@code Serializable} because the durable source of truth is the command log
 * (architecture.md §7): the sequence of player commands (plus resolved RNG outcomes) is what makes
 * a game re-foldable and replayable.
 *
 * <p>Sealed so the reducer's {@code switch} over commands is exhaustive (architecture.md §2). At M3
 * the only command is {@link PlaceOrder} — a player placing one face-down order during the Planning
 * Phase (PLAN-BG-010, PLAN-BG-020). Real execution / combat commands arrive with their milestones.
 */
public sealed interface Command extends Serializable permits Command.PlaceOrder {

    /** The player issuing this command. */
    PlayerId player();

    /**
     * The active player places one face-down order token on {@code planet} during the Planning
     * Phase (PLAN-BG-010). Legality requires friendly presence on {@code planet} or an adjacent
     * planet (PLAN-BG-040); the order stacks on top of any existing orders on that planet
     * (PLAN-BG-050, PLAN-BG-080).
     */
    record PlaceOrder(PlayerId player, PlanetId planet, OrderType type) implements Command {
        public PlaceOrder {
            Objects.requireNonNull(player, "player");
            Objects.requireNonNull(planet, "planet");
            Objects.requireNonNull(type, "type");
        }
    }
}
