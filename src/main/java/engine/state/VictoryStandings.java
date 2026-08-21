package engine.state;

import java.io.Serializable;

/**
 * One victory candidate's reading on all five of {@link Tiebreaker}'s metrics ({@code
 * RuleId.WIN_BG_030}), snapshotted at the moment the game ended and carried on {@link
 * Tiebreak#standings}.
 *
 * <p>Every metric is filled for every candidate even when the chain exited on the first rung.
 * That is deliberate: two of the five — {@code totalResources} ({@code
 * engine.query.WinQuery#totalResources}, a catalog capacity sum over owned Resource cards plus
 * permanents) and {@code areasControlled} ({@code engine.query.RegroupingQuery#controlledAreaCount},
 * a galaxy-wide control scan) — are not derivable by a client from a {@code
 * engine.view.PlayerView} without re-running engine logic, so carrying only the deciding rung
 * would leave {@code Event.GameEnded} short of docs/architecture.md §3.1's bar that a client can
 * render the outcome from the event alone. Filling all five costs one pure pass and makes this a
 * complete final scoreboard rather than a partial trace.
 */
public record VictoryStandings(
        int conquestPoints,
        int totalResources,
        int areasControlled,
        int basesInPlay,
        int workers
) implements Serializable {
}
