package engine.command;

import engine.state.PlanetId;
import engine.state.RouteId;
import java.io.Serializable;
import org.pcollections.PSet;

/**
 * The extra player choice {@link Command.PlayEventCard} needs to execute a card whose {@code
 * engine.catalog.EventCardEffect} requires more than "which card" (M11.3): which printed
 * OR-branch, and where. Carried in {@code Command.PlayEventCard#resolutions}, keyed by the {@code
 * EventCardId} it resolves — present only for a card whose effect actually needs one; unread for
 * every other card named in the same command.
 */
public sealed interface EventCardResolution extends Serializable {

    /**
     * ({@code EventCardEffect.GainUnits}/{@code GainUnitsOrTransports}'s own unit branch) chooses
     * the {@code optionIndex}'th printed OR-branch, landing every unit it grants in {@code
     * areaIndex} of {@code planet} — {@code planet} names it directly since, unlike a Build order's
     * own unit construction, a card's gift isn't scoped to any already-open {@code Frame}.
     */
    record GainUnitsChoice(int optionIndex, PlanetId planet, int areaIndex) implements EventCardResolution {
    }

    /**
     * (Invasion Preparation's own transport branch) chooses {@code routes} — one free transport in
     * each; {@code routes.size()} must equal {@code EventCardEffect.GainUnitsOrTransports
     * #transportRouteCount()}, and every route must be a distinct navigation route.
     */
    record GainTransportsChoice(PSet<RouteId> routes) implements EventCardResolution {
    }
}
