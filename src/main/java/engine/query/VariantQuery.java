package engine.query;

import engine.catalog.ScenarioDef;
import engine.state.GameState;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Variant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * What the game's {@code Ruleset.variants} change ({@code VAR-*}), one question per rule, so that a
 * decider asks "are conquest points gained at all" rather than testing for a flag. Which
 * combinations are legal is {@code Ruleset#violation}'s job, checked before a game exists.
 */
public final class VariantQuery {

    /** {@code RuleId.VAR_BG_050}: "players are divided into teams of two". */
    private static final int TEAM_SIZE = 2;

    private VariantQuery() {
    }

    private static boolean has(GameState state, Variant variant) {
        return state.ruleset().variants().contains(variant);
    }

    /**
     * {@code RuleId.VAR_BW_160}/{@code RuleId.VAR_BG_060}: factions are dealt at random, not chosen,
     * unless teams choose theirs ({@code RuleId.VAR_BG_170}).
     */
    public static boolean dealsFactions(GameState state) {
        return has(state, Variant.RANDOMIZED_FACTIONS)
                || has(state, Variant.TEAM_PLAY) && !has(state, Variant.TEAMS_CHOOSE_FACTIONS);
    }

    /** {@code RuleId.VAR_BW_170}: a special order may be executed at the cost of its token. */
    public static boolean allowsDisposableSpecialOrders(GameState state) {
        return has(state, Variant.DISPOSABLE_SPECIAL_ORDERS);
    }

    /** {@code RuleId.VAR_BG_150}: players may undo their moves. */
    public static boolean allowsUndo(GameState state) {
        return has(state, Variant.UNDO);
    }

    /** {@code RuleId.VAR_BG_160}: AIs choose their factions after everybody else. */
    public static boolean letsAisChooseFactionsLast(GameState state) {
        return has(state, Variant.AI_FACTIONS_LAST);
    }

    /** {@code RuleId.GAL_BG_010}, or {@code RuleId.VAR_BW_180}/{@code RuleId.VAR_BW_185}'s three tokens. */
    public static int startingPlanetsDealt(GameState state) {
        return has(state, Variant.MORE_STARTING_PLANET_TOKENS) || placesThirdPlanet(state) ? 3 : 2;
    }

    /** How many of his starting planets each player places: every one of them under {@code RuleId.VAR_BW_185}, else two. */
    public static int startingPlanetsPlaced(GameState state) {
        return placesThirdPlanet(state) ? 3 : 2;
    }

    /** {@code RuleId.VAR_BW_185}: whether galaxy setup has a third round of planet placement. */
    public static boolean placesThirdPlanet(GameState state) {
        return has(state, Variant.LARGER_GALAXY);
    }

    /**
     * {@code RuleId.VAR_BW_185}: "players do not use their special-victory Leadership card", so it
     * may not be chosen, and it counts for nothing when {@code RuleId.VAR_BW_190} deals it anyway
     * for its starting units. Nobody can win a Special Victory then ({@code RuleId.WIN_BW_045}).
     */
    public static boolean specialVictoryCardsUnused(GameState state) {
        return has(state, Variant.LARGER_GALAXY);
    }

    /** {@code RuleId.VAR_BW_190}: nobody ever chooses a Leadership card. */
    public static boolean withoutLeadershipCards(GameState state) {
        return has(state, Variant.NO_LEADERSHIP_CARDS);
    }

    /**
     * {@code RuleId.VAR_BG_010}…{@code 030}: Galactic Conquest's rules apply. Survival follows all of
     * them ({@code RuleId.VAR_BW_200}).
     */
    public static boolean galacticConquest(GameState state) {
        return has(state, Variant.GALACTIC_CONQUEST) || survival(state);
    }

    /** {@code RuleId.VAR_BW_200}: base-less elimination, bases lost for good, resource tokens for conquest points. */
    public static boolean survival(GameState state) {
        return has(state, Variant.SURVIVAL);
    }

    /** {@code RuleId.VAR_BW_205}: every faction has only three bases for the entire game. */
    public static boolean fasterSurvival(GameState state) {
        return has(state, Variant.FASTER_SURVIVAL);
    }

    /**
     * {@code RuleId.VAR_BG_050}: whether the players are divided into teams, in a Galactic Conquest
     * game too ({@code RuleId.VAR_BG_040}). Teammates change who may be attacked and who wins, and
     * nothing else: a teammate's areas stay enemy areas ({@code RuleId.VAR_BG_090}) and count for no
     * objective but his own ({@code RuleId.VAR_BG_100}).
     */
    public static boolean teamPlay(GameState state) {
        return has(state, Variant.TEAM_PLAY);
    }

    /**
     * {@code RuleId.VAR_BG_070}: {@code player} and, under Team Play, his teammate, in seat order.
     * Teammates "sit as far apart as possible" (Team 1, 2, 1, 2, or 1, 2, 3, 1, 2, 3), which is every
     * seat the same distance modulo the number of teams. A scenario names its teams itself ({@code
     * RuleId.SCEN_BW_060}).
     */
    public static List<PlayerId> teamOf(GameState state, PlayerId player) {
        Optional<ScenarioDef> scenario = state.ruleset().scenario();
        if (scenario.isPresent()) {
            return ScenarioQuery.teamOf(state, scenario.get(), player);
        }
        PVector<PlayerId> seats = state.flow().turnOrder();
        int seat = seats.indexOf(player);
        if (!teamPlay(state) || seat < 0) {
            return List.of(player);
        }
        int teams = seats.size() / TEAM_SIZE;
        List<PlayerId> team = new ArrayList<>();
        for (int i = seat % teams; i < seats.size(); i += teams) {
            team.add(seats.get(i));
        }
        return team;
    }

    /** {@code RuleId.VAR_BG_050}: whether two different players are on one team. Always false without teams. */
    public static boolean areTeammates(GameState state, PlayerId player, PlayerId other) {
        return !player.equals(other) && teamOf(state, player).contains(other);
    }

    /**
     * {@code RuleId.VAR_BG_095}: whether {@code player}'s next base on {@code planet} would give his
     * team a base in every one of its {@code areaCount} areas. Only the base game forbids that.
     */
    public static boolean teamWouldHoldEveryArea(GameState state, PlayerId player, PlanetId planet, int areaCount) {
        if (!teamPlay(state) || state.ruleset().broodWar()) {
            return false;
        }
        List<PlayerId> team = teamOf(state, player);
        long held = state.bases().values().stream()
                .filter(base -> base.planet().equals(planet) && team.contains(base.id().owner()))
                .count();
        return held + 1 >= areaCount;
    }

    /** Every member of every team that {@code players} belong to, eliminated members included, but nobody who gave up. */
    public static PSet<PlayerId> withTeammates(GameState state, Iterable<PlayerId> players) {
        PSet<PlayerId> all = HashTreePSet.empty();
        for (PlayerId player : players) {
            all = all.plusAll(teamOf(state, player));
        }
        return all.minusAll(state.forfeited());
    }

    /**
     * {@code RuleId.VAR_BG_080}: whether entering this area would attack a teammate (he has units
     * there) or enter an area he controls. An opponent's units standing on a teammate's base are
     * neither, and may be attacked.
     */
    public static boolean isHeldByTeammate(
            GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        for (PlayerId teammate : teamOf(state, player)) {
            if (!teammate.equals(player)
                    && (ConstructionQuery.hasFriendlyUnitInArea(state, teammate, planet, areaIndex)
                            || RegroupingQuery.controlsArea(state, teammate, planet, areaIndex))) {
                return true;
            }
        }
        return false;
    }
}
