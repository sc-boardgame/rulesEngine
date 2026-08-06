package engine.query;

import engine.catalog.Catalog;
import engine.catalog.EventCardDef;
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
import engine.state.WorkerPool;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/**
 * Pure reads over {@link GameState} for {@code WIN-BG-*}'s Normal Victory threshold/tiebreaker
 * chain. Refusal stays {@code Decider}'s job; this class only ever answers "what is the fact" or
 * "who wins," never produces events.
 */
public final class WinQuery {

    private static final PlayerId ALDARIS = new PlayerId("aldaris");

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
     * elimination, the mirror image of Decision D11's off-board-unit table (an off-board unit
     * held on a Leadership card still counts here, via the plain {@code units()} filter below,
     * since {@code UnitLocation} never gates this method at all — only area-scoped queries like
     * {@link ConstructionQuery#isEnemyArea} care where a unit sits).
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
        if (hasBase) {
            return false;
        }
        return state.units().values().stream().noneMatch(unit -> UnitQuery.controllerOf(unit).equals(player));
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
     * Victory.
     */
    public static Optional<PlayerId> eliminationVictoryWinner(GameState state) {
        if (state.players().size() < 2) {
            return Optional.empty();
        }
        List<PlayerId> remaining = state.players().values().stream()
                .filter(player -> !player.eliminated())
                .map(Player::id)
                .toList();
        return remaining.size() == 1 ? Optional.of(remaining.get(0)) : Optional.empty();
    }

    /**
     * {@code RuleId.WIN_BG_110}: whether Aldaris is in this game and — under Brood War only,
     * {@code RuleId.WIN_BW_045} — has actually chosen his own Special-Victory-trait Stage I
     * Leadership card ("Predestined"), since his own special objective ({@code WIN-BG-110}/{@code
     * 120}) *is* a special victory objective in every sense but shape (a game-wide threshold/
     * override rather than a Regrouping Step 8 achievement check), so {@code WIN-BW-045}'s "may
     * achieve his Special Victory only if he chose his faction's Special Victory Leadership card"
     * governs it exactly like any other faction's. Base game: a bare {@link PlayerId} lookup, since
     * a leader's name already is the seat identity. Also feeds {@link #resolveEndGameVictoryWinners}'s
     * {@code RuleId.WIN_BG_120} override.
     */
    public static boolean isAldarisInPlay(GameState state, Catalog catalog) {
        if (!state.players().containsKey(ALDARIS)) {
            return false;
        }
        if (!state.ruleset().broodWar()) {
            return true;
        }
        return hasSpecialVictoryTraitCardChosen(state, catalog, ALDARIS);
    }

    /**
     * {@code RuleId.WIN_BW_045}: whether {@code player} has chosen a Leadership card carrying the
     * Special Victory trait ({@code LEAD-BW-070}) among {@code Player.chosenLeadershipCards} —
     * always {@code false} under the base game (the field is always empty there). Shared between
     * {@link #isAldarisInPlay}'s own gate and {@link #meetsSpecialVictoryObjective}'s.
     */
    private static boolean hasSpecialVictoryTraitCardChosen(GameState state, Catalog catalog, PlayerId player) {
        Player p = state.players().get(player);
        if (p == null) {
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
     * every player other than Aldaris while Aldaris is in play (Aldaris himself always needs 15).
     */
    public static int normalVictoryThreshold(GameState state, Catalog catalog, PlayerId player) {
        return isAldarisInPlay(state, catalog) && !player.equals(ALDARIS) ? 20 : 15;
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
        for (ResourceCardDef permanent : catalog.permanentResources()) {
            total += permanent.capacity();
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
     * {@code RuleId.WIN_BG_030}: Normal Victory's full tiebreaker chain, applied over every
     * non-eliminated player in the game ({@code RuleId.WIN_BG_100}: an eliminated player may not
     * qualify for any victory condition) — most conquest points, then most total resources, then
     * most areas controlled, then most bases in play, then most workers in the Worker Pool,
     * sharing the victory if still tied after all four.
     */
    public static PSet<PlayerId> resolveNormalVictoryWinners(GameState state, Catalog catalog) {
        List<PlayerId> candidates = state.players().values().stream()
                .filter(player -> !player.eliminated())
                .map(Player::id)
                .collect(Collectors.toCollection(ArrayList::new));
        return applyTiebreakChain(state, catalog, candidates);
    }

    /**
     * {@code RuleId.WIN_BG_050}: among {@code qualifiers} (every player who simultaneously
     * achieved his own Special Victory objective this Step 7), the winner is whoever {@link
     * #applyTiebreakChain}'s chain narrows to — "most conquest points" first (WIN-BG-050's own
     * wording), then falling through to the identical {@code RuleId.WIN_BG_030} chain {@link
     * #resolveNormalVictoryWinners} uses, just starting from the qualifying set rather than every
     * non-eliminated player. Never reads either victory kind's own point threshold — the chain is
     * pure tiebreaking, safe to reuse verbatim for a different {@code VictoryKind}.
     */
    public static PSet<PlayerId> resolveSpecialVictoryWinners(GameState state, Catalog catalog, PSet<PlayerId> qualifiers) {
        return applyTiebreakChain(state, catalog, new ArrayList<>(qualifiers));
    }

    private static PSet<PlayerId> applyTiebreakChain(GameState state, Catalog catalog, List<PlayerId> initialCandidates) {
        List<PlayerId> candidates = narrowToMax(initialCandidates, player -> state.players().get(player).conquestPoints());
        if (candidates.size() > 1) {
            candidates = narrowToMax(candidates, player -> totalResources(state, catalog, player));
        }
        if (candidates.size() > 1) {
            candidates = narrowToMax(candidates, player -> RegroupingQuery.controlledAreaCount(state, catalog, player));
        }
        if (candidates.size() > 1) {
            candidates = narrowToMax(candidates, player -> basesInPlay(state, player));
        }
        if (candidates.size() > 1) {
            candidates = narrowToMax(candidates, player -> workersInPool(state, player));
        }
        return HashTreePSet.from(candidates);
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
        if (p.eliminated()) {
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
     * CONQUEST_POINT} ({@code PlanetDef.conquestPointValues} for that area is greater than zero).
     */
    private static boolean meetsAreasControlledAtLeast(
            GameState state, Catalog catalog, PlayerId player, int count, SpecialVictoryObjective.AreaKind kind) {
        int matching = 0;
        for (PlanetDef def : catalog.planets().values()) {
            PlanetId planet = new PlanetId(def.id().name());
            for (int areaIndex = 0; areaIndex < def.areaCount(); areaIndex++) {
                boolean matches = switch (kind) {
                    case RESOURCE -> catalog.resourceCards()
                            .containsKey(new ResourceCardId.AreaResourceCardId(planet, areaIndex));
                    case CONQUEST_POINT -> def.conquestPointValues().get(areaIndex) > 0;
                };
                if (matches && RegroupingQuery.controlsArea(state, player, planet, areaIndex)) {
                    matching++;
                }
            }
        }
        return matching >= count;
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
            if (other.id().equals(player) || other.eliminated()) {
                continue;
            }
            if (own <= RegroupingQuery.controlledAreaCount(state, catalog, other.id())) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code RuleId.WIN_BG_070}/{@code RuleId.WIN_BG_120}: End-game Victory's winner(s) — Aldaris
     * alone, if Aldaris is in play, regardless of conquest points ({@code RuleId.WIN_BG_120}'s
     * override); otherwise {@link #resolveNormalVictoryWinners}'s same {@code RuleId.WIN_BG_030}
     * tiebreaker chain, per {@code RuleId.WIN_BG_070}'s "Normal Victory tiebreakers apply".
     */
    public static PSet<PlayerId> resolveEndGameVictoryWinners(GameState state, Catalog catalog) {
        if (isAldarisInPlay(state, catalog)) {
            return HashTreePSet.singleton(ALDARIS);
        }
        return resolveNormalVictoryWinners(state, catalog);
    }
}
