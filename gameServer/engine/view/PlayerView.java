package engine.view;

import engine.state.Area;
import engine.state.AreaId;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.ConquestTrack;
import engine.state.Flow;
import engine.state.OrderId;
import engine.state.OrderStack;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.Route;
import engine.state.RouteId;
import engine.state.Ruleset;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.Objects;
import org.pcollections.PMap;

/**
 * A per-player, redacted projection of the game state (architecture.md §6): what one player is
 * allowed to see. All entity collections here are public at M3 — the only secret is order faces,
 * redacted into {@link OrderView} ({@code orders} maps to the redacted view, never the raw
 * {@code Order}). Hidden per-player collections (resource-card hands as counts, combat decks,
 * unread Event cards) are deliberately not surfaced yet; those arrive when M4/M6 make them real.
 *
 * <p>{@link ViewProjector} builds this fresh per viewer on the way out — the reducer always
 * operates on the full {@link engine.state.GameState}. Not {@code Serializable}: this is a
 * transient, per-viewer projection, never persisted state.
 */
public record PlayerView(
        PlayerId viewer,
        PMap<PlayerId, Player> players,
        PMap<PlanetId, Planet> planets,
        PMap<AreaId, Area> areas,
        PMap<RouteId, Route> routes,
        PMap<UnitId, Unit> units,
        PMap<BaseId, Base> bases,
        PMap<TransportId, Transport> transports,
        PMap<PlanetId, OrderStack> orderStacks,
        PMap<OrderId, OrderView> orders,
        PMap<ResourceCardId, ResourceCard> resourceCards,
        PMap<PlayerId, WorkerPool> workerPools,
        ConquestTrack conquest,
        Flow flow,
        Ruleset ruleset) {

    public PlayerView {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(players, "players");
        Objects.requireNonNull(planets, "planets");
        Objects.requireNonNull(areas, "areas");
        Objects.requireNonNull(routes, "routes");
        Objects.requireNonNull(units, "units");
        Objects.requireNonNull(bases, "bases");
        Objects.requireNonNull(transports, "transports");
        Objects.requireNonNull(orderStacks, "orderStacks");
        Objects.requireNonNull(orders, "orders");
        Objects.requireNonNull(resourceCards, "resourceCards");
        Objects.requireNonNull(workerPools, "workerPools");
        Objects.requireNonNull(conquest, "conquest");
        Objects.requireNonNull(flow, "flow");
        Objects.requireNonNull(ruleset, "ruleset");
    }
}
