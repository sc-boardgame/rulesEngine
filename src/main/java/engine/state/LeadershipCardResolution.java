package engine.state;

import engine.catalog.PlanetDefId;
import engine.catalog.ResourceType;
import java.io.Serializable;
import java.util.Map;
import java.util.Optional;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * The extra player choice {@code Command.ChooseLeadershipCard} needs to resolve a card whose
 * {@code engine.catalog.LeadershipCardEffect} requires more than "which card" — mirrors {@code
 * engine.command.EventCardResolution}'s identical role for {@code Command.PlayEventCard}, but
 * lives in {@code engine.state} (not {@code engine.command}) because it must be persisted on
 * {@link PendingLeadershipChoice} from the moment its owner commits until the moment the whole
 * roster reveals and resolves — a later command, possibly submitted by a different player
 * entirely (whoever is last to commit) — rather than read-and-discarded within one command's own
 * {@code decide} call the way an {@code EventCardResolution} always is.
 */
public sealed interface LeadershipCardResolution extends Serializable {

    /**
     * (Emperor Arcturus I, F15) both printed powers are independently optional: {@code
     * chosenPlanets}, if present, must name exactly two distinct planets from the still-undrawn
     * pool — this player receives them directly instead of drawing at random ({@code
     * SetupDecider.drawPlanets}'s shuffle then excludes them and deals to every other seat as
     * normal); {@code newFirstPlayer}, if present, reassigns {@code Flow.firstPlayer} to any
     * seated player (himself included, a legal no-op).
     */
    record SelectsStartingPlanetsAndReassignsFirstPlayer(
            Optional<PVector<PlanetDefId>> chosenPlanets, Optional<PlayerId> newFirstPlayer)
            implements LeadershipCardResolution {
    }

    /**
     * (Storage Facilities) "At the start of the game, receive {@code atGameStart} resource tokens
     * of your choice" — unlike Emperor Arcturus I's own two powers, this grant is mandatory, so
     * {@code tokens} must sum to exactly {@code LeadershipCardEffect
     * .GrantsResourceTokensAtGameStartAndEachRegroupingPhase#atGameStart}; the identical shape also
     * backs the card's own separate recurring per-Regrouping-Phase grant ({@code
     * Command.ChooseRegroupingResourceTokens}, which carries {@code tokens} directly rather than
     * wrapping it here, since that choice is never bundled with a Leadership-card commit).
     */
    record GrantsResourceTokensChoice(Map<ResourceType, Integer> tokens) implements LeadershipCardResolution {
    }

    /**
     * (The Swarm Flies, BW11) the opposing transports to destroy — at most one per navigation
     * route, possibly none ("up to").
     */
    record DestroysTransports(PSet<TransportId> transports) implements LeadershipCardResolution {
    }

    /** (Subtle Influence, Teeming Spawn, BW11) the one planet the card's printed text asks its holder to choose. */
    record ChoosesPlanet(PlanetId planet) implements LeadershipCardResolution {
    }
}
