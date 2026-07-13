package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.event.Event;
import engine.query.ConstructionQuery;
import engine.query.RegroupingQuery;
import engine.query.RegroupingQuery.RoutePlanets;
import engine.query.RoundQuery;
import engine.query.WinQuery;
import engine.reduce.applier.Applier;
import engine.state.Base;
import engine.state.GameState;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.Transport;
import engine.state.VictoryKind;
import engine.state.WorkerPool;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.pcollections.PSet;

/**
 * Regrouping-Phase rule evaluation ({@code REGR-BG-*}): Steps 1–4's automatic destroy/lose/gain/
 * retrieve cascade (M5.3) plus Steps 5–7's conquest-point/Normal-Victory/Special-Victory-stub
 * cascade (M5.4) — the first real use of docs/architecture.md §3.1's predicted cascade seam
 * applied to a fixed step *sequence* rather than {@code Decider.resolveObstruction}'s own
 * repeated single check. See {@code engine.reduce.applier.RegroupingApplier} for the mechanical
 * fold these events install.
 */
final class RegroupingDecider {

    private RegroupingDecider() {
    }

    /**
     * Folds Steps 1–7 ({@code RuleId.REGR_BG_020}…{@code RuleId.REGR_BG_130}, {@code
     * RuleId.WIN_BG_010}…{@code RuleId.WIN_BG_110}) against a local scratch copy of {@code opened}
     * — the state the instant {@code Frame.RegroupingFrame} opens at its first step — the same
     * local-fold-and-recheck shape {@code Decider.resolveObstruction} (M4.7) established, applied
     * to a fixed sequence of steps instead of a repeated check. Each step's predicates are
     * evaluated against whatever state the step before it left (Step 1's transport check needs
     * post-base-destruction state; Step 6's victory check needs the post-Step-5 conquest-point
     * total). Returns every event in order, including the {@code Event.RegroupingStepAdvanced}
     * markers between steps. If Step 6 fires Normal Victory, the returned list ends with {@code
     * Event.GameEnded} and stops there — there is no longer a {@code Frame.RegroupingFrame} left
     * to advance. Otherwise it lands the frame on {@code RegroupingStep.PLAY_EVENT_CARDS} — Step 8
     * onward is M5.5+ scope.
     */
    static List<Event> resolveSteps1Through7(GameState opened, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        GameState state = opened;

        List<Event> step1 = destroyBasesAndTransports(state);
        events.addAll(step1);
        state = Applier.applyAll(state, step1);

        Event advanceToStep2 = new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS);
        events.add(advanceToStep2);
        state = Applier.apply(state, advanceToStep2);

        List<Event> step2 = loseResourceCards(state);
        events.addAll(step2);
        state = Applier.applyAll(state, step2);

        Event advanceToStep3 = new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS);
        events.add(advanceToStep3);
        state = Applier.apply(state, advanceToStep3);

        List<Event> step3 = gainResourceCards(state, catalog);
        events.addAll(step3);
        state = Applier.applyAll(state, step3);

        Event advanceToStep4 = new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS);
        events.add(advanceToStep4);
        state = Applier.apply(state, advanceToStep4);

        List<Event> step4 = retrieveWorkers(state);
        events.addAll(step4);
        state = Applier.applyAll(state, step4);

        Event advanceToStep5 = new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS);
        events.add(advanceToStep5);
        state = Applier.apply(state, advanceToStep5);

        List<Event> step5 = gainConquestPoints(state, catalog);
        events.addAll(step5);
        state = Applier.applyAll(state, step5);

        Event advanceToStep6 = new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY);
        events.add(advanceToStep6);
        state = Applier.apply(state, advanceToStep6);

        Optional<Event.GameEnded> normalVictory = checkNormalVictory(state, catalog);
        if (normalVictory.isPresent()) {
            events.add(normalVictory.get());
            return events;
        }

        // Step 7 (RuleId.REGR_BG_130/RuleId.WIN_BG_040): a documented no-op — no catalog data
        // models any faction's special-victory objective yet (docs/plans/m5-regrouping-plan.md's
        // confirmed scope boundary), so this step can never fire. RuleId.WIN_BG_060's Stage III
        // gate is still implemented for real, see WinQuery#isTopEventCardStageIII — just not
        // called from here, since there is nothing yet for it to gate.
        events.add(new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY));
        events.add(new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS));

        return events;
    }

    /**
     * Step 5 ({@code RuleId.REGR_BG_110}): every player gains the conquest points his controlled
     * areas are worth this round ({@code RegroupingQuery#conquestPointsControlled}) — skipped for
     * a player whose contribution is zero, matching {@link #retrieveWorkers}'s no-op skip.
     */
    private static List<Event> gainConquestPoints(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            int amount = RegroupingQuery.conquestPointsControlled(state, catalog, playerId);
            if (amount > 0) {
                events.add(new Event.ConquestPointsGained(playerId, amount));
            }
        }
        return events;
    }

    /**
     * Step 6 ({@code RuleId.REGR_BG_120}, {@code RuleId.WIN_BG_020}/{@code RuleId.WIN_BG_030}/
     * {@code RuleId.WIN_BG_110}): whether any player's accumulated {@code Player.conquestPoints}
     * meets his own threshold (15, or 20 for every non-Aldaris player while Aldaris is in play) —
     * if so, the game ends and {@code RuleId.WIN_BG_030}'s tiebreaker chain decides the winner(s)
     * from every player's conquest-point total, not just those who met their own threshold (the
     * threshold only gates *whether* the game ends, per {@code RuleId.WIN_BG_020}'s plain "the
     * player with the most conquest points wins").
     */
    private static Optional<Event.GameEnded> checkNormalVictory(GameState state, Catalog catalog) {
        boolean anyMeetsThreshold = false;
        for (PlayerId playerId : state.players().keySet()) {
            int threshold = WinQuery.normalVictoryThreshold(state, playerId);
            if (state.players().get(playerId).conquestPoints() >= threshold) {
                anyMeetsThreshold = true;
                break;
            }
        }
        if (!anyMeetsThreshold) {
            return Optional.empty();
        }
        PSet<PlayerId> winners = WinQuery.resolveNormalVictoryWinners(state, catalog);
        return Optional.of(new Event.GameEnded(VictoryKind.NORMAL, winners));
    }

    /**
     * Step 1 ({@code RuleId.REGR_BG_020}/{@code RuleId.REGR_BG_030}): every base sharing an area
     * with an enemy unit is destroyed simultaneously (judged against {@code state}, before any of
     * this step's own destructions); only then, against the post-destruction state, is any
     * transport left without a friendly base on either connected planet destroyed.
     */
    private static List<Event> destroyBasesAndTransports(GameState state) {
        List<Event> events = new ArrayList<>();
        for (Base base : state.bases().values()) {
            if (RegroupingQuery.hasEnemyUnitInArea(state, base.id().owner(), base.planet(), base.areaIndex())) {
                events.add(new Event.BaseDestroyed(base.id().owner(), base.id()));
            }
        }
        GameState postBases = Applier.applyAll(state, events);
        for (Transport transport : postBases.transports().values()) {
            RoutePlanets planets = RegroupingQuery.routePlanets(postBases.routes().get(transport.route()));
            PlayerId owner = transport.id().owner();
            boolean supported = RegroupingQuery.hasFriendlyBaseOnPlanet(postBases, owner, planets.a())
                    || RegroupingQuery.hasFriendlyBaseOnPlanet(postBases, owner, planets.b());
            if (!supported) {
                events.add(new Event.TransportDestroyed(owner, transport.id()));
            }
        }
        return events;
    }

    /**
     * Step 2 ({@code RuleId.REGR_BG_040}/{@code RuleId.REGR_BG_050}): for every Resource card
     * currently held, its owner keeps it only if he still has a base on its planet and no enemy
     * shares its area ({@code RuleId.CORE_BG_030}); otherwise he loses it. A player losing every
     * card for a planet ({@code REGR-BG-050}) is exactly this same per-card check repeated over
     * every one of his cards there — no separate branch needed.
     */
    private static List<Event> loseResourceCards(GameState state) {
        List<Event> events = new ArrayList<>();
        for (ResourceCardId.AreaResourceCardId id : sorted(state.resourceCards().keySet())) {
            ResourceCard card = state.resourceCards().get(id);
            Optional<PlayerId> owner = card.owner();
            if (owner.isEmpty()) {
                continue;
            }
            PlayerId player = owner.get();
            boolean keeps = RegroupingQuery.hasFriendlyBaseOnPlanet(state, player, id.planet())
                    && !ConstructionQuery.isEnemyArea(state, player, id.planet(), id.areaIndex());
            if (!keeps) {
                events.add(new Event.ResourceCardLost(player, id));
            }
        }
        return events;
    }

    /**
     * Step 3 ({@code RuleId.REGR_BG_070}/{@code RuleId.REGR_BG_080}): for every catalog-defined
     * Resource card not already held, whichever player has a base on its planet and either controls
     * its area ({@code REGR-BG-070}) or is the planet's sole base holder and the area is empty
     * ({@code REGR-BG-080}) gains it. Iterates catalog-defined cards, not every area 0..areaCount —
     * {@code RuleId.CORE_BG_100} means not every area has a Resource card at all.
     */
    private static List<Event> gainResourceCards(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        for (ResourceCardId.AreaResourceCardId id : sorted(catalog.resourceCards().keySet())) {
            ResourceCard existing = state.resourceCards().get(id);
            if (existing != null && existing.owner().isPresent()) {
                continue;
            }
            PlanetId planet = id.planet();
            int areaIndex = id.areaIndex();
            for (PlayerId player : RoundQuery.seatingOrder(state)) {
                if (!RegroupingQuery.hasFriendlyBaseOnPlanet(state, player, planet)) {
                    continue;
                }
                boolean controls = RegroupingQuery.controlsArea(state, player, planet, areaIndex);
                boolean soleEmpty = RegroupingQuery.isEmptyArea(state, planet, areaIndex)
                        && RegroupingQuery.isSoleBaseHolderOnPlanet(state, player, planet);
                if (controls || soleEmpty) {
                    events.add(new Event.ResourceCardGained(player, id));
                    break;
                }
            }
        }
        return events;
    }

    /**
     * Step 4 ({@code RuleId.REGR_BG_100}): every player with at least one unavailable worker or one
     * still working a Resource card retrieves them all — skipped entirely for a player with
     * nothing to retrieve, rather than emitting a no-op event.
     */
    private static List<Event> retrieveWorkers(GameState state) {
        List<Event> events = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            Player player = state.players().get(playerId);
            WorkerPool pool = player.workerPool();
            if (pool.unavailable() > 0 || !pool.working().isEmpty()) {
                events.add(new Event.WorkersRetrieved(playerId));
            }
        }
        return events;
    }

    private static List<ResourceCardId.AreaResourceCardId> sorted(Set<ResourceCardId.AreaResourceCardId> ids) {
        return ids.stream()
                .sorted(Comparator.comparing((ResourceCardId.AreaResourceCardId id) -> id.planet().name())
                        .thenComparingInt(ResourceCardId.AreaResourceCardId::areaIndex))
                .toList();
    }
}
