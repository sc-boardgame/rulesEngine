package engine.query;

import engine.catalog.Catalog;
import engine.catalog.EventCardDef;
import engine.catalog.Faction;
import engine.catalog.LeadershipCardDef;
import engine.catalog.PlanetDef;
import engine.catalog.ResourceCardDef;
import engine.catalog.SpecialVictoryObjective;
import engine.catalog.Stage;
import engine.state.Base;
import engine.state.EventCardId;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.Tiebreak;
import engine.state.Tiebreaker;
import engine.state.VictoryResolution;
import engine.state.VictoryStandings;
import engine.state.WorkerPool;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;

/**
 * Pure reads over {@link GameState} for {@code WIN-BG-*}'s victory thresholds, objectives and
 * tiebreaker chain. Refusal stays {@code Decider}'s job; this class only ever answers "what is the
 * fact", "who wins" or "why" ({@link VictoryOutcome}), never produces events.
 */
public final class WinQuery {

    /** {@code RuleId.WIN_BG_020}/{@code RuleId.WIN_BG_110}/{@code RuleId.VAR_BW_185}'s conquest-point totals. */
    private static final int NORMAL_THRESHOLD = 15;
    private static final int THRESHOLD_AGAINST_ALDARIS = 20;
    private static final int LARGER_GALAXY_THRESHOLD = 25;

    private WinQuery() {
    }

    /**
     * {@code RuleId.WIN_BG_090}: {@code player} has no bases and no units left anywhere on the
     * board — checked continuously ({@code Decider.resolveElimination}), not just during
     * Regrouping Step 1, since voluntary destruction commands (and Regrouping's own Step 1
     * cascade) can each zero a player out on their own.
     *
     * <p>F8 audit (BW4.3): deliberately reads only {@code bases()}/{@code units()}, never {@code
     * installations()} — {@code WIN-BG-090} counts bases and units alone, so a player holding an
     * installation but no base and no unit anywhere is <em>not</em> thereby saved from
     * elimination. Neither does a unit held on a Leadership card (Decision D11): it is not on the
     * board, and without a base or a unit there its owner may place no order ({@code
     * RuleId.PLAN_BG_040}), so he could never bring it back.
     *
     * <p>{@code RuleId.KEY_BW_260} (Mind Control, docs/brood-war-plan.md §3 Decision D5): the unit
     * filter reads {@link UnitQuery#controllerOf}, not {@code unit.id().owner()} — Mind Control
     * treats a stolen figure as the controller's own for every control-flavored purpose, so a
     * player who has lost every unit and base of his own but currently controls someone else's
     * mind-controlled figures is <em>not</em> eliminated, while the player those figures were taken
     * from is one step closer to elimination for having fewer of his own. {@link
     * ComponentLimitQuery#unitsInPlay}'s physical-component count is the one place that still
     * counts a mind-controlled unit for its <em>original</em> owner instead.
     */
    public static boolean isEliminated(GameState state, PlayerId player) {
        boolean hasBase = state.bases().keySet().stream().anyMatch(id -> id.owner().equals(player));
        // RuleId.VAR_BW_200: in Survival units alone keep nobody in the game.
        if (hasBase || VariantQuery.survival(state)) {
            return !hasBase;
        }
        return state.units().values().stream()
                .noneMatch(unit -> unit.inArea().isPresent() && UnitQuery.controllerOf(unit).equals(player));
    }

    /** {@code RuleId.WIN_BG_100}: whether {@code player} can't win any more, being eliminated or having given up. */
    public static boolean isOut(GameState state, PlayerId player) {
        Player seated = state.players().get(player);
        return state.forfeited().contains(player) || (seated != null && seated.eliminated());
    }

    /**
     * {@code RuleId.WIN_BG_080}: whenever a roster of at least two players has had all but one
     * eliminated, that lone survivor wins — checked by {@code Decider.resolveElimination}
     * immediately after folding every {@code Event.PlayerEliminated} a command's own events
     * produced, reading {@code Player.eliminated} directly rather than re-evaluating {@link
     * #isEliminated} a second time. The roster-size guard is load-bearing, not redundant: "all
     * players but one eliminated" presupposes at least two players to begin with — a single-player
     * fixture (common in tests exercising some other rule entirely) has exactly one non-eliminated
     * player trivially, with nobody ever actually eliminated, and must never read as an Elimination
     * Victory. Under Team Play ({@code RuleId.VAR_BG_130}) the game ends as soon as everybody left is
     * on one team; the survivor named is then its first in seating order.
     */
    public static Optional<PlayerId> eliminationVictoryWinner(GameState state) {
        if (state.players().size() < 2 && state.forfeited().isEmpty()) {
            return Optional.empty();
        }
        // Before everybody has a faction, a seat without a Player entry is in the game all the same.
        List<PlayerId> players = (state.forfeited().isEmpty() ? state.players().keySet() : state.flow().turnOrder())
                .stream()
                .filter(player -> !ScenarioQuery.isUnplayedOvermind(state, player)).toList();
        List<PlayerId> remaining = players.stream()
                .filter(player -> !isOut(state, player))
                .sorted(Comparator.comparingInt(state.flow().turnOrder()::indexOf))
                .toList();
        boolean anybodyEliminated = remaining.size() < players.size();
        return !remaining.isEmpty() && anybodyEliminated && onOneTeam(state, remaining)
                ? Optional.of(remaining.get(0)) : Optional.empty();
    }

    /**
     * {@code RuleId.WIN_BG_110}: the player of the Aldaris faction, if his own rule applies: he has
     * not been eliminated ({@code RuleId.WIN_BG_100}) and — under Brood War only, {@code
     * RuleId.WIN_BW_045} — has actually chosen his own Special-Victory-trait Stage I Leadership card
     * ("Predestined"), since his own special objective ({@code WIN-BG-110}/{@code 120}) <em>is</em> a
     * special victory objective in every sense but shape (a game-wide threshold/override rather than
     * a Regrouping Step 8 achievement check). Found by faction: a seat's {@link PlayerId} says
     * nothing about who sits there. Also feeds {@link #resolveEndGameVictory}'s {@code
     * RuleId.WIN_BG_120} override.
     */
    public static Optional<PlayerId> aldarisInPlay(GameState state, Catalog catalog) {
        return state.players().values().stream()
                .filter(player -> player.faction() == Faction.ALDARIS && !isOut(state, player.id()))
                .map(Player::id)
                .filter(player -> !state.ruleset().broodWar()
                        || hasSpecialVictoryTraitCardChosen(state, catalog, player))
                .findFirst();
    }

    /** {@code RuleId.VAR_BG_130}: whether nobody in {@code players} opposes another of them. */
    private static boolean onOneTeam(GameState state, List<PlayerId> players) {
        return players.isEmpty() || VariantQuery.teamOf(state, players.get(0)).containsAll(players);
    }

    /**
     * {@code RuleId.WIN_BW_045}: whether {@code player} holds, and may use ({@code
     * RuleId.VAR_BW_185}), a Leadership card carrying the
     * Special Victory trait ({@code LEAD-BW-070}) among {@code Player.chosenLeadershipCards} —
     * always {@code false} under the base game (the field is always empty there). Shared between
     * {@link #aldarisInPlay}'s own gate and {@link #meetsSpecialVictoryObjective}'s.
     */
    private static boolean hasSpecialVictoryTraitCardChosen(GameState state, Catalog catalog, PlayerId player) {
        Player p = state.players().get(player);
        if (p == null || VariantQuery.specialVictoryCardsUnused(state)) {
            return false;
        }
        for (LeadershipCardId cardId : p.chosenLeadershipCards()) {
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def != null && def.specialVictoryTrait()) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.WIN_BG_020}/{@code RuleId.WIN_BG_110}: the accumulated {@code
     * Player.conquestPoints} total {@code player} needs to trigger Normal Victory — 15, or 20 for
     * every player other than Aldaris while Aldaris is in play (Aldaris himself always needs 15), or
     * 25 in a Larger Galaxy ({@code RuleId.VAR_BW_185}), where Aldaris' special card is not used.
     * Twice that for a team's {@link #conquestPointsTowardVictory combined total} ({@code
     * RuleId.VAR_BG_140}), Aldaris' teammate counting as Aldaris.
     */
    public static int normalVictoryThreshold(GameState state, Catalog catalog, PlayerId player) {
        List<PlayerId> team = VariantQuery.teamOf(state, player);
        int each = NORMAL_THRESHOLD;
        if (VariantQuery.placesThirdPlanet(state)) {
            each = LARGER_GALAXY_THRESHOLD;
        } else if (aldarisInPlay(state, catalog).filter(aldaris -> !team.contains(aldaris)).isPresent()) {
            each = THRESHOLD_AGAINST_ALDARIS;
        }
        return each * team.size();
    }

    /** {@code RuleId.VAR_BG_140}: {@code player}'s conquest points, combined with his teammate's under Team Play. */
    public static int conquestPointsTowardVictory(GameState state, PlayerId player) {
        return VariantQuery.teamOf(state, player).stream()
                .mapToInt(member -> state.players().get(member).conquestPoints())
                .sum();
    }

    /**
     * {@code RuleId.WIN_BG_030}'s first tiebreaker: the total individual gas/mineral resources
     * {@code player} currently controls — {@code ResourceCardDef.capacity()} summed over every
     * area Resource card he owns, plus both of his always-available permanent resources ({@code
     * RuleId.CORE_BG_150} treats them as Resource cards too). Not a count of workers currently
     * mining: by the time {@code RuleId.WIN_BG_020} checks this (Step 6), Step 4 has already
     * retrieved every working worker back to the pool ({@code RuleId.REGR_BG_100}), so a card's
     * printed capacity — not any transient worker placement — is the only meaningful "how many
     * resources does this player have" quantity left to compare.
     */
    public static int totalResources(GameState state, Catalog catalog, PlayerId player) {
        int total = 0;
        for (ResourceCard card : state.resourceCards().values()) {
            if (card.owner().equals(Optional.of(player))) {
                ResourceCardDef def = catalog.resourceCards().get(card.id());
                total += def.capacity();
            }
        }
        if (ScenarioQuery.hasStartingResources(state, player)) {
            for (ResourceCardDef permanent : catalog.permanentResources()) {
                total += permanent.capacity();
            }
        }
        // RuleId.RES_BW_105: Endless Hunger/Orbital Platform's own further permanent resources.
        for (ResourceCardDef granted : LeadershipChoiceQuery.grantedPermanentResources(state, catalog, player)) {
            total += granted.capacity();
        }
        return total;
    }

    /** {@code RuleId.WIN_BG_030}'s third tiebreaker: the count of bases {@code player} has in play. */
    public static int basesInPlay(GameState state, PlayerId player) {
        int count = 0;
        for (Base base : state.bases().values()) {
            if (base.id().owner().equals(player)) {
                count++;
            }
        }
        return count;
    }

    /**
     * {@code RuleId.WIN_BG_030}'s fourth tiebreaker: every worker {@code player} currently has,
     * regardless of {@code WorkerPool} status (available, unavailable, or working a Resource
     * card) — "workers in the Worker Pool" counts the player's whole worker supply, not just the
     * idle ones.
     */
    public static int workersInPool(GameState state, PlayerId player) {
        WorkerPool pool = state.players().get(player).workerPool();
        int total = pool.available() + pool.unavailable();
        for (int working : pool.working().values()) {
            total += working;
        }
        return total;
    }

    /**
     * {@code RuleId.WIN_BG_020}/{@code RuleId.WIN_BG_030}: Normal Victory's winner(s) and the
     * reasoning behind them. {@code crossers} is whoever actually reached his own {@link
     * #normalVictoryThreshold} — carried onto the resolution untouched, never used to narrow the
     * candidate pool: {@code WIN-BG-020}'s "the player with the most conquest points wins" is
     * resolved over <em>every</em> non-eliminated player ({@code RuleId.WIN_BG_100}), so a player
     * below his own threshold can still out-point one who crossed his when {@code
     * RuleId.WIN_BG_110} has set the two different numbers.
     */
    public static VictoryOutcome resolveNormalVictory(GameState state, Catalog catalog, PSet<PlayerId> crossers) {
        List<PlayerId> pool = nonEliminated(state);
        TiebreakChain chain = runTiebreakChain(state, catalog, pool);
        PMap<PlayerId, Integer> thresholds = HashTreePMap.empty();
        for (PlayerId candidate : pool) {
            thresholds = thresholds.plus(candidate, normalVictoryThreshold(state, catalog, candidate));
        }
        return new VictoryOutcome(
                new VictoryResolution.Normal(thresholds, crossers, chain.tiebreak()), chain.winners());
    }

    /**
     * {@code RuleId.WIN_BG_050}: among {@code qualifiers} (every player who simultaneously achieved
     * his own Special Victory objective this same step), the winner is whoever {@link
     * #runTiebreakChain}'s chain narrows to — "most conquest points" first (WIN-BG-050's own
     * wording), then falling through to the identical {@code RuleId.WIN_BG_030} chain {@link
     * #resolveNormalVictory} uses, just starting from the qualifying set rather than every
     * non-eliminated player. Never reads either victory kind's own point threshold — the chain is
     * pure tiebreaking, safe to reuse verbatim for a different {@link VictoryResolution} variant.
     */
    public static VictoryOutcome resolveSpecialVictory(GameState state, Catalog catalog, PSet<PlayerId> qualifiers) {
        TiebreakChain chain = runTiebreakChain(state, catalog, new ArrayList<>(qualifiers));
        return new VictoryOutcome(new VictoryResolution.Special(qualifiers, chain.tiebreak()), chain.winners());
    }

    /**
     * {@code RuleId.WIN_BG_070}/{@code RuleId.WIN_BG_120}: End-game Victory's winner(s) — Aldaris
     * alone, if Aldaris is in play, regardless of conquest points ({@code RuleId.WIN_BG_120}'s
     * override, which short-circuits the chain entirely and so carries no {@link Tiebreak} at all), with
     * his teammate if he has one ({@code RuleId.VAR_BG_120});
     * otherwise {@link #resolveNormalVictory}'s same {@code RuleId.WIN_BG_030} chain over every
     * non-eliminated player, per {@code RuleId.WIN_BG_070}'s "Normal Victory tiebreakers apply".
     * {@code endDrawsNearCards} is the common-play-area count that tripped the condition, passed in
     * by the caller that already counted it rather than re-derived here.
     */
    public static VictoryOutcome resolveEndGameVictory(GameState state, Catalog catalog, int endDrawsNearCards) {
        Optional<PlayerId> aldaris = aldarisInPlay(state, catalog);
        if (aldaris.isPresent()) {
            return new VictoryOutcome(
                    new VictoryResolution.EndGame(endDrawsNearCards, true, Optional.empty()),
                    VariantQuery.withTeammates(state, List.of(aldaris.get())));
        }
        TiebreakChain chain = runTiebreakChain(state, catalog, nonEliminated(state));
        return new VictoryOutcome(
                new VictoryResolution.EndGame(endDrawsNearCards, false, Optional.of(chain.tiebreak())),
                chain.winners());
    }

    /** Every player {@code RuleId.WIN_BG_100} still lets qualify for a victory condition. */
    private static List<PlayerId> nonEliminated(GameState state) {
        return state.players().values().stream()
                .map(Player::id)
                .filter(player -> !isOut(state, player))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /** {@link #runTiebreakChain}'s two outputs: who survived the chain, and how it got there. */
    private record TiebreakChain(PSet<PlayerId> winners, Tiebreak tiebreak) {
    }

    /**
     * {@code RuleId.WIN_BG_030}: the full tiebreaker chain over {@code pool} — most conquest
     * points, then most total resources, then most areas controlled, then most bases in play, then
     * most workers in the Worker Pool, sharing the victory if still tied after all five.
     *
     * <p>Under Team Play teammates carry one combined standing and win together ({@code
     * RuleId.VAR_BG_110}/{@code RuleId.VAR_BG_120}), so a tie within one team is none.
     *
     * <p>Every metric is snapshotted for every candidate up front, and each rung then reads that
     * snapshot rather than re-querying state. Two reasons: the {@link Tiebreak#standings} a client
     * receives are then exactly the numbers the chain judged on, and the whole chain becomes a
     * single pass over {@link #standingsFor}'s five reads per candidate instead of a re-scan per
     * rung. {@link Tiebreak#decidedBy} names the rung that first left exactly one candidate, and
     * stays empty both when {@code pool} held one candidate to begin with and when the pool stayed
     * tied all the way through (see {@code Tiebreak}'s own Javadoc for how those are told apart).
     */
    private static TiebreakChain runTiebreakChain(GameState state, Catalog catalog, List<PlayerId> pool) {
        final PMap<PlayerId, VictoryStandings> standings = standingsFor(state, catalog, pool);
        List<PlayerId> candidates = pool;
        Optional<Tiebreaker> decidedBy = Optional.empty();
        for (Tiebreaker rung : Tiebreaker.values()) {
            if (onOneTeam(state, candidates)) {
                break;
            }
            candidates = narrowToMax(candidates, player -> metric(standings.get(player), rung));
            if (onOneTeam(state, candidates)) {
                decidedBy = Optional.of(rung);
                break;
            }
        }
        return new TiebreakChain(VariantQuery.withTeammates(state, candidates), new Tiebreak(decidedBy, standings));
    }

    /** {@link #standingsFor(GameState, Catalog, PlayerId)} over a whole candidate pool. */
    private static PMap<PlayerId, VictoryStandings> standingsFor(
            GameState state, Catalog catalog, List<PlayerId> pool) {
        PMap<PlayerId, VictoryStandings> standings = HashTreePMap.empty();
        for (PlayerId candidate : pool) {
            standings = standings.plus(candidate, standingsFor(state, catalog, candidate));
        }
        return standings;
    }

    /** All five of {@link Tiebreaker}'s metrics for one candidate, read once. */
    private static VictoryStandings standingsFor(GameState state, Catalog catalog, PlayerId player) {
        int resources = 0;
        int areas = 0;
        int bases = 0;
        int workers = 0;
        for (PlayerId member : VariantQuery.teamOf(state, player)) {
            resources += totalResources(state, catalog, member);
            areas += RegroupingQuery.controlledAreaCount(state, catalog, member);
            bases += basesInPlay(state, member);
            workers += workersInPool(state, member);
        }
        return new VictoryStandings(conquestPointsTowardVictory(state, player), resources, areas, bases, workers);
    }

    /** One {@link Tiebreaker} rung's reading off a candidate's {@link VictoryStandings}. */
    private static int metric(VictoryStandings standings, Tiebreaker rung) {
        return switch (rung) {
            case CONQUEST_POINTS -> standings.conquestPoints();
            case TOTAL_RESOURCES -> standings.totalResources();
            case AREAS_CONTROLLED -> standings.areasControlled();
            case BASES_IN_PLAY -> standings.basesInPlay();
            case WORKERS -> standings.workers();
        };
    }

    private static List<PlayerId> narrowToMax(List<PlayerId> candidates, ToIntFunction<PlayerId> metric) {
        int max = candidates.stream().mapToInt(metric).max().orElse(0);
        List<PlayerId> narrowed = new ArrayList<>();
        for (PlayerId candidate : candidates) {
            if (metric.applyAsInt(candidate) == max) {
                narrowed.add(candidate);
            }
        }
        return narrowed;
    }

    /**
     * {@code RuleId.WIN_BG_060}: whether the Event deck's top card is a Stage III card — Special
     * Victory's Stage III restriction, checked by {@code RegroupingDecider}'s Step 7 before ever
     * evaluating any faction's own {@link SpecialVictoryObjective}.
     */
    public static boolean isTopEventCardStageIII(GameState state, Catalog catalog) {
        if (state.eventDeck().isEmpty()) {
            return false;
        }
        EventCardId top = state.eventDeck().get(0);
        EventCardDef def = catalog.eventCards().get(top);
        return def != null && def.stage() == Stage.III;
    }

    /**
     * {@code RuleId.WIN_BG_040}: whether {@code player} has achieved his faction's own printed
     * {@link SpecialVictoryObjective}, if {@code catalog.specialVictoryObjectives} carries one for
     * {@code player.faction()} at all — false for a faction with no entry (Aldaris, see {@code
     * SpecialVictoryObjective}'s own Javadoc for why) or for an eliminated player ({@code
     * RuleId.WIN_BG_100}: may not qualify for any victory condition). Under Brood War ({@code
     * RuleId.WIN_BW_045}), also false unless {@code player} chose his faction's own Special-
     * Victory-trait Stage I Leadership card ({@code LEAD-BW-070}) — a player who didn't "can win
     * only by conquest points." Dispatches to one {@code meets*} method per variant kind, mirroring
     * {@code engine.effect}'s own exhaustive-{@code switch} treatment of {@code Ability}.
     */
    public static boolean meetsSpecialVictoryObjective(GameState state, Catalog catalog, PlayerId player) {
        Player p = state.players().get(player);
        if (isOut(state, player)) {
            return false;
        }
        if (state.ruleset().broodWar() && !hasSpecialVictoryTraitCardChosen(state, catalog, player)) {
            return false;
        }
        SpecialVictoryObjective objective = catalog.specialVictoryObjectives().get(p.faction());
        if (objective == null) {
            return false;
        }
        return switch (objective) {
            case SpecialVictoryObjective.AreasControlledAtLeast areas ->
                    meetsAreasControlledAtLeast(state, catalog, player, areas.count(), areas.areaKind());
            case SpecialVictoryObjective.BasesOnDistinctPlanetsAtLeast bases ->
                    meetsBasesOnDistinctPlanetsAtLeast(state, player, bases.count());
            case SpecialVictoryObjective.FullyControlsDistinctPlanetsAtLeast planets ->
                    meetsFullyControlsDistinctPlanetsAtLeast(state, catalog, player, planets.count());
            case SpecialVictoryObjective.ControlsMoreAreasThanEveryOpponent ignored ->
                    meetsControlsMoreAreasThanEveryOpponent(state, catalog, player);
        };
    }

    /**
     * Raynor/Kerrigan's shared shape: {@code player} controls ({@link
     * RegroupingQuery#controlsArea}) at least {@code count} areas over the whole galaxy whose
     * printed catalog facts match {@code kind} — {@code RESOURCE} (a catalog {@code
     * ResourceCardDef} keyed to that area, mineral or gas either counting) or {@code
     * CONQUEST_POINT} ({@link RegroupingQuery#conquestPointValue} for that area is greater than
     * zero — a Tactical Mastery token makes an otherwise-blank area count, Decision D8). With fewer
     * such areas on the board than {@code count}, every one of them is enough (the official FAQ).
     */
    private static boolean meetsAreasControlledAtLeast(
            GameState state, Catalog catalog, PlayerId player, int count, SpecialVictoryObjective.AreaKind kind) {
        int onTheBoard = 0;
        int controlled = 0;
        for (PlanetDef def : catalog.planets().values()) {
            PlanetId planet = new PlanetId(def.id().name());
            if (!state.planets().containsKey(planet)) {
                continue;
            }
            for (int areaIndex = 0; areaIndex < def.areaCount(); areaIndex++) {
                boolean matches = switch (kind) {
                    case RESOURCE -> catalog.resourceCards()
                            .containsKey(new ResourceCardId.AreaResourceCardId(planet, areaIndex));
                    case CONQUEST_POINT -> RegroupingQuery.conquestPointValue(state, def, planet, areaIndex) > 0;
                };
                if (matches) {
                    onTheBoard++;
                    controlled += RegroupingQuery.controlsArea(state, player, planet, areaIndex) ? 1 : 0;
                }
            }
        }
        return onTheBoard > 0 && controlled >= Math.min(count, onTheBoard);
    }

    /** Overmind: the count of distinct planets on which {@code player} owns at least one base is at least {@code count}. */
    private static boolean meetsBasesOnDistinctPlanetsAtLeast(GameState state, PlayerId player, int count) {
        long distinctPlanets = state.bases().values().stream()
                .filter(base -> base.id().owner().equals(player))
                .map(Base::planet)
                .distinct()
                .count();
        return distinctPlanets >= count;
    }

    /**
     * Mengsk: the count of distinct planets on which {@code player} controls ({@link
     * RegroupingQuery#controlsArea}) every one of that planet's areas is at least {@code count}.
     */
    private static boolean meetsFullyControlsDistinctPlanetsAtLeast(
            GameState state, Catalog catalog, PlayerId player, int count) {
        int fullyControlled = 0;
        for (PlanetDef def : catalog.planets().values()) {
            PlanetId planet = new PlanetId(def.id().name());
            boolean controlsEveryArea = true;
            for (int areaIndex = 0; areaIndex < def.areaCount(); areaIndex++) {
                if (!RegroupingQuery.controlsArea(state, player, planet, areaIndex)) {
                    controlsEveryArea = false;
                    break;
                }
            }
            if (controlsEveryArea) {
                fullyControlled++;
            }
        }
        return fullyControlled >= count;
    }

    /**
     * Tassadar: {@code player}'s own {@link RegroupingQuery#controlledAreaCount} is strictly
     * greater than every other non-eliminated player's own count ({@code RuleId.WIN_BG_100}: an
     * eliminated opponent never counts against him).
     */
    private static boolean meetsControlsMoreAreasThanEveryOpponent(GameState state, Catalog catalog, PlayerId player) {
        int own = RegroupingQuery.controlledAreaCount(state, catalog, player);
        for (Player other : state.players().values()) {
            if (VariantQuery.teamOf(state, player).contains(other.id()) || isOut(state, other.id())) {
                continue;
            }
            if (own <= RegroupingQuery.controlledAreaCount(state, catalog, other.id())) {
                return false;
            }
        }
        return true;
    }
}
