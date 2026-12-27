package engine.catalog;

import engine.state.PlanetId;
import engine.state.RouteEndpoint;
import engine.state.Variant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One printed scenario ({@code SCEN-BW-020}…{@code 060}): who plays, on which map, with what.
 *
 * @param playOrder the factions, first player first ({@code SCEN-BW-040})
 * @param leftOutFirst the factions a game with fewer players goes without, in that order
 * @param teams who is on whose side; a faction in none of them plays for itself
 * @param links pairs of printed planet sides that touch
 * @param zAxisRoutes pairs of printed planet sides joined by a z-axis route
 * @param removedEventCards copies of an Event card to take out, by printed name
 * @param randomlyRemovedEventCards further random cards to take out, by stage
 * @param rebuildsEventDeck whether discarded Stage III cards become a new Event deck when it runs out
 * @param gainConquestPoints the factions that get the conquest points any rule gives them
 * @param tokensForConquestPoints whether the others get a resource token for each ({@code SCEN-BW-110})
 * @param withoutStartingResources the factions that may not use the resources printed on their Faction Sheet
 * @param rounds the scenario ends after this many game rounds; 0 for no limit ({@code SCEN-BW-050})
 */
public record ScenarioDef(
        Variant variant, int minPlayers, List<Faction> playOrder, List<Faction> leftOutFirst,
        List<Set<Faction>> teams, List<PlanetId> planets, List<Link> links, List<Link> zAxisRoutes,
        Map<Faction, List<ScenarioForce>> forces, Map<Faction, Integer> workers,
        Map<String, Integer> removedEventCards, Map<Stage, Integer> randomlyRemovedEventCards,
        boolean rebuildsEventDeck, Set<Faction> gainConquestPoints, boolean tokensForConquestPoints,
        Set<Faction> withoutStartingResources, int rounds) {

    /** Two sides that meet, both in their planet's own printed frame. */
    public record Link(RouteEndpoint a, RouteEndpoint b) {
    }

    public int maxPlayers() {
        return playOrder.size();
    }

    /** The factions a game with {@code playerCount} players has, in play order. */
    public List<Faction> factions(int playerCount) {
        List<Faction> factions = new ArrayList<>(playOrder);
        factions.removeAll(leftOutFirst.subList(0, playOrder.size() - playerCount));
        return List.copyOf(factions);
    }
}
