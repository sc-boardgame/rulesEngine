package engine.command;

import engine.catalog.ResourceType;
import engine.state.EventCardId;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.ResourceCardId;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import java.io.Serializable;
import java.util.Map;
import java.util.Optional;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * The extra player choice {@link Command.PlayEventCard} needs to execute a card whose {@code
 * engine.catalog.EventCardEffect} requires more than "which card": where to place units, which
 * transport routes, etc. Carried in {@code Command.PlayEventCard#resolutions}, keyed by the {@code
 * EventCardId} it resolves — present only for a card whose effect actually needs one; unread for
 * every other card named in the same command.
 */
public sealed interface EventCardResolution extends Serializable {

    /**
     * Unit-gift choice: chooses the {@code optionIndex}'th printed OR-branch, landing every unit
     * it grants in {@code areaIndex} of {@code planet}. {@code destroyed} names the player's own
     * units of the granted types destroyed first, where figures or room are short ({@code UNIT-BG-090}).
     */
    record GainUnitsChoice(int optionIndex, PlanetId planet, int areaIndex, PSet<UnitId> destroyed)
            implements EventCardResolution {

        /** Nothing has to be destroyed. */
        public GainUnitsChoice(int optionIndex, PlanetId planet, int areaIndex) {
            this(optionIndex, planet, areaIndex, HashTreePSet.empty());
        }
    }

    /**
     * Transport-gift choice: chooses {@code routes} — one free transport in each; {@code
     * routes.size()} must equal {@code EventCardEffect.GainUnitsOrTransports#transportRouteCount()},
     * and every route must be a distinct navigation route.
     */
    record GainTransportsChoice(PSet<RouteId> routes) implements EventCardResolution {
    }

    /**
     * Resource depletion choice: names every resource-providing area to step up one {@code
     * Depletion} level.
     */
    record DepleteAreasChoice(PSet<ResourceCardId.AreaResourceCardId> areas) implements EventCardResolution {
    }

    /**
     * Resource recovery choice: names the one currently-{@code PARTIALLY_DEPLETED} area to step
     * back down to {@code NONE}, or {@link Optional#empty()} to decline it.
     */
    record UndepleteAreaChoice(Optional<ResourceCardId.AreaResourceCardId> area) implements EventCardResolution {
    }

    /**
     * Transport relocation choice: reassigns each named {@code TransportId} — one of the player's
     * own — to the paired {@code RouteId}, up to {@code EventCardEffect.RelocatesOrGrantsTransports
     * #maxTransportsToRelocate}}; an empty map is the legal "move none" case.
     */
    record RelocateTransportsChoice(Map<TransportId, RouteId> moves) implements EventCardResolution {
    }

    /** Route choice for transport destruction: the one navigation route whose transports (any owner) are destroyed. */
    record ChooseRouteChoice(RouteId route) implements EventCardResolution {
    }

    /**
     * Z-axis route endpoint swap: swaps {@code routeA}'s {@code routeAMajorEnd ? majorEnd : minorEnd}
     * with {@code routeB}'s {@code routeBMajorEnd ? majorEnd : minorEnd} — both must be distinct
     * {@code NavigationRoute.ZAxisRoute}s.
     */
    record SwapZAxisRouteEndpointsChoice(RouteId routeA, boolean routeAMajorEnd, RouteId routeB, boolean routeBMajorEnd)
            implements EventCardResolution {
    }

    /**
     * Unit relocation choice: moves {@code units} — up to {@code EventCardEffect
     * .RelocatesUpToNUnitsToAnyPlanet#maxUnits}} of the player's own — to {@code areaIndex} of
     * {@code planet}}; units beyond its capacity are destroyed instead, in list order. An empty
     * {@code units} list is the legal "move none" case.
     */
    record RelocateUnitsChoice(PVector<UnitId> units, PlanetId planet, int areaIndex) implements EventCardResolution {
    }

    /**
     * Building/module grant choice: names the building or module to receive via {@code
     * engine.catalog.EventCardEffect.GrantsBuildingOrModule}} and the payment funding it.
     */
    record PurchaseBuildingOrModuleChoice(Command.PurchaseBuildingOrModule.Upgrade upgrade, Payment payment)
            implements EventCardResolution {
    }

    /**
     * Technology grant choice: names the technology design and its funding payment via {@code
     * engine.catalog.EventCardEffect.GrantsTechnology}}, plus whether to exercise the printed
     * "add one purchased card directly to hand" option.
     */
    record PurchaseTechnologyChoice(String techName, Payment payment, boolean addOneToHand)
            implements EventCardResolution {
    }

    /**
     * Opponent event card choice: names {@code card} — currently sitting in some other player's own
     * {@code engine.state.EventCardLocation.InPlayArea}} — to discard or steal-and-execute.
     */
    record ChooseOpponentsEventCardChoice(EventCardId card) implements EventCardResolution {
    }

    /**
     * The End Draws Near's first branch: takes the printed conquest point instead of executing
     * another card.
     */
    record GainConquestPointChoice() implements EventCardResolution {
    }

    /**
     * The End Draws Near's second branch: names {@code card} — one of the player's own other
     * currently-{@code Revealed} cards — to execute right now instead of gaining the conquest
     * point, recursing into {@code engine.reduce.decider.EventCardDecider#resolveCard}}.
     */
    record ExecuteAnotherEventCardChoice(EventCardId card) implements EventCardResolution {
    }

    /**
     * (Encrypted Data Chip/Xel'Naga Artifact, BW11) {@code chosenTokenType} is the type of the
     * card's own chosen tokens — present exactly when {@code engine.catalog.EventCardEffect
     * .GrantsResourceTokensThenOffersFreeRaceTechnology#tokensOfChosenType} is positive; {@code
     * takeTechnology} exercises the printed optional free purchase of the holder's own race's named
     * technology.
     */
    record ReceiveResourceTokensAndFreeTechnologyChoice(Optional<ResourceType> chosenTokenType, boolean takeTechnology)
            implements EventCardResolution {
    }

    /**
     * (Fortified Position, BW11) the friendly area {@code engine.catalog.EventCardEffect
     * .ExecutesDefendOrder} places its Defend order in: {@code areaIndex} of {@code planet}, held
     * to the same {@code RuleId.DEF_BW_020}/{@code 040} checks as {@code Command.UseDefendOrder}.
     */
    record DefendOrderChoice(PlanetId planet, int areaIndex) implements EventCardResolution {
    }

    /**
     * (Inspiring Leadership, BW11) names {@code card} — one of the player's own faction's Stage II
     * Leadership cards he has not chosen — to execute right now. {@code placements} carries the
     * board placements the card's own effect makes as it resolves, committed up front the way every
     * other Event card commits its choices: one entry for a Hero-trait card (where the hero goes,
     * {@code destroyedForFigure} as on {@code Command.PlaceHero}) and for Cerebrate Doggath (where
     * its token goes), one per owed token for Tactical Mastery, none for every other card — and none
     * for a hero or token that has nowhere legal to go (spent, not refused).
     */
    record ExecuteLeadershipCardChoice(LeadershipCardId card, PVector<Placement> placements)
            implements EventCardResolution {

        /** One placement: {@code areaIndex} of {@code planet}, plus a hero's {@code HERO-BW-050} fallback. */
        public record Placement(PlanetId planet, int areaIndex, Optional<UnitId> destroyedForFigure)
                implements Serializable {
        }
    }
}
