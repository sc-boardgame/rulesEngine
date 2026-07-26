package engine.command;

import engine.state.EventCardId;
import engine.state.PlanetId;
import engine.state.ResourceCardId;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import java.io.Serializable;
import java.util.Map;
import java.util.Optional;
import org.pcollections.PSet;
import org.pcollections.PVector;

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

    /**
     * ({@code EventCardEffect.DepleteAreas}, M11.4) names every resource-providing area to step
     * up one {@code Depletion} level (Refinery Bombardement's own "choose one" is exactly one
     * element; Refinery Sabotage/Materials Shortage's own "choose up to two/three" allow fewer).
     */
    record DepleteAreasChoice(PSet<ResourceCardId.AreaResourceCardId> areas) implements EventCardResolution {
    }

    /**
     * (Rich Vein's own optional half, M11.4) names the one currently-{@code PARTIALLY_DEPLETED}
     * area to step back down to {@code NONE}, or {@link Optional#empty()} to decline it — the
     * mandatory worker gift itself needs no resolution of its own.
     */
    record UndepleteAreaChoice(Optional<ResourceCardId.AreaResourceCardId> area) implements EventCardResolution {
    }

    /**
     * (Emergency Rerouting's own relocate branch, M11.4) reassigns each named {@code TransportId} —
     * one of the player's own — to the paired {@code RouteId}, up to {@code EventCardEffect
     * .RelocatesOrGrantsTransports#maxTransportsToRelocate}; an empty map is the legal "move none"
     * case ("up to").
     */
    record RelocateTransportsChoice(Map<TransportId, RouteId> moves) implements EventCardResolution {
    }

    /** (Stellar Maelstrom, M11.4) the one navigation route whose transports (any owner) are destroyed. */
    record ChooseRouteChoice(RouteId route) implements EventCardResolution {
    }

    /**
     * (Navigation Error, M11.4) swaps {@code routeA}'s {@code routeAMajorEnd ? majorEnd : minorEnd}
     * with {@code routeB}'s {@code routeBMajorEnd ? majorEnd : minorEnd} — both must be distinct
     * {@code NavigationRoute.ZAxisRoute}s.
     */
    record SwapZAxisRouteEndpointsChoice(RouteId routeA, boolean routeAMajorEnd, RouteId routeB, boolean routeBMajorEnd)
            implements EventCardResolution {
    }

    /**
     * (Surprise Assault, M11.4) moves {@code units} — up to {@code EventCardEffect
     * .RelocatesUpToNUnitsToAnyPlanet#maxUnits} of the player's own, all currently sharing one area
     * (the card's own "chosen area," derived rather than separately named — Decision 8: no state to
     * track for a choice with no consequence beyond the units actually moved) — to {@code
     * areaIndex} of {@code planet}; units beyond its capacity are destroyed instead, in list order,
     * exactly {@code BattleDecider.decideUseRetreatEventCard}'s own capacity-vs-destroy shape. An
     * empty {@code units} list is the legal "move none" case ("you may").
     */
    record RelocateUnitsChoice(PVector<UnitId> units, PlanetId planet, int areaIndex) implements EventCardResolution {
    }

    /**
     * (Base Construction/Brilliant Engineering, M11.5) names the building or module to receive via
     * {@code engine.catalog.EventCardEffect.GrantsBuildingOrModule} and the payment funding it — an
     * empty {@code payment} is the only legal shape when the effect is free, since the cost
     * classifies as zero either way ({@code engine.reduce.decider.BuildDecider#classifyPayment}'s
     * ordinary exact-match path already refuses anything else against a zero cost).
     */
    record PurchaseBuildingOrModuleChoice(Command.PurchaseBuildingOrModule.Upgrade upgrade, Map<ResourceCardId, Integer> payment)
            implements EventCardResolution {
    }

    /**
     * (Technological Advance/Technological Breakthrough, M11.5) names the technology design and
     * its funding payment via {@code engine.catalog.EventCardEffect.GrantsTechnology}, plus whether
     * to exercise the printed "add one purchased card directly to hand" option — legal only when
     * the gained technology actually joins the Combat deck, never a {@code
     * engine.catalog.TechnologyOutcome.PermanentPlayAreaEffect} design ({@code RuleId.SPO_BG_110}'s
     * own precedent).
     */
    record PurchaseTechnologyChoice(String techName, Map<ResourceCardId, Integer> payment, boolean addOneToHand)
            implements EventCardResolution {
    }

    /**
     * (Saboteur/Informant, M11.6) names {@code card} — currently sitting in some other player's own
     * {@code engine.state.EventCardLocation.InPlayArea} — to discard ({@code
     * engine.catalog.EventCardEffect.DiscardsOpponentsEventCard}) or steal-and-execute ({@code
     * StealsAndExecutesOpponentsEventCard}); shared by both since the target choice itself is
     * identically shaped.
     */
    record ChooseOpponentsEventCardChoice(EventCardId card) implements EventCardResolution {
    }

    /**
     * (The End Draws Near, M11.6) the first branch of {@code engine.catalog.EventCardEffect
     * .OffersConquestPointOrExecutesAnotherEventCard}: takes the printed conquest point instead of
     * executing another card.
     */
    record GainConquestPointChoice() implements EventCardResolution {
    }

    /**
     * (The End Draws Near, M11.6) the second branch of {@code engine.catalog.EventCardEffect
     * .OffersConquestPointOrExecutesAnotherEventCard}: names {@code card} — one of the player's own
     * other currently-{@code Revealed} cards — to execute right now instead of gaining the
     * conquest point, recursing into {@code engine.reduce.decider.EventCardDecider#resolveCard}.
     */
    record ExecuteAnotherEventCardChoice(EventCardId card) implements EventCardResolution {
    }
}
