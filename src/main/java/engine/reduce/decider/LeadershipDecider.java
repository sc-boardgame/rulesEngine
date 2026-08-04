package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.CatalogAvailabilityQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.RoundQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.Depletion;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.PendingLeadershipChoice;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * The "Choose Leadership Cards" mechanism ({@code LEAD-BW-020}, BW3, docs/brood-war-plan.md §3
 * Decision D3) — shared verbatim between {@code SET-BW-075} (Setup) and {@code REGR-BW-107}
 * (Regrouping), each of which only ever needs to fold {@link #openChoice}'s events alongside its
 * own step-advance event; every other command routes through {@link #decideChooseLeadershipCard}
 * directly, agnostic of which frame the pending choice sits on.
 */
final class LeadershipDecider {

    private LeadershipDecider() {
    }

    /**
     * {@code SET-BW-075}/{@code REGR-BW-107}: opens a fresh roster for {@code stage} — every
     * non-eliminated seated player.
     */
    static List<Event> openChoice(GameState state, Stage stage) {
        PSet<PlayerId> awaiting = HashTreePSet.from(
                state.players().values().stream().filter(p -> !p.eliminated()).map(Player::id).toList());
        return List.of(new Event.LeadershipChoiceOpened(stage, awaiting));
    }

    /**
     * {@code LEAD-BW-020}: {@code command.player()} commits {@code command.card()} — legal only
     * while a {@code PendingLeadershipChoice} is open and names him in its {@code awaiting}
     * roster, naming one of his own faction's Leadership cards matching the roster's stage whose
     * own effect is already offered ({@code LeadershipCardOfferingQuery.isOffered}), with {@code
     * command.resolution()} validated against that card's own effect ({@link #validateResolution}).
     * Once the last awaiting player commits, also reveals the whole roster and resolves every
     * chosen card in {@code LEAD-BW-040}'s clockwise-from-first-player order in the same command.
     */
    static Decider.DecideOutcome decideChooseLeadershipCard(
            GameState state, Catalog catalog, Command.ChooseLeadershipCard command) {
        var pending = LeadershipChoiceQuery.pendingChoice(state);
        if (pending.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoLeadershipChoicePending(RuleId.LEAD_BW_020));
        }
        PendingLeadershipChoice choice = pending.get();
        if (!choice.awaiting().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAwaitingLeadershipChoice(command.player(), RuleId.LEAD_BW_020));
        }
        LeadershipCardDef def = catalog.leadershipCards().get(command.card());
        Player player = state.players().get(command.player());
        if (def == null || def.faction() != player.faction() || command.card().stage() != choice.stage()) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongLeadershipCardFactionOrStage(
                    command.player(), command.card(), RuleId.LEAD_BW_020));
        }
        if (!LeadershipCardOfferingQuery.isOffered(def)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.LeadershipCardEffectNotYetAvailable(command.card(), RuleId.LEAD_BW_020));
        }
        if (!validResolution(state, catalog, def, command.resolution())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.IllegalLeadershipCardResolution(command.card(), RuleId.LEAD_BW_020));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.LeadershipCardCommitted(command.player(), command.card(), command.resolution()));
        PSet<PlayerId> stillAwaiting = choice.awaiting().minus(command.player());
        PMap<PlayerId, LeadershipCardResolution> resolutions = command.resolution()
                .map(r -> choice.resolutions().plus(command.player(), r))
                .orElse(choice.resolutions());
        if (!stillAwaiting.isEmpty()) {
            return new Decider.DecideOutcome.Decided(events);
        }

        PMap<PlayerId, LeadershipCardId> allChosen = choice.committed().plus(command.player(), command.card());
        PSet<PlayerId> keptInPlayArea = HashTreePSet.empty();
        for (Map.Entry<PlayerId, LeadershipCardId> entry : allChosen.entrySet()) {
            LeadershipCardDef chosenDef = catalog.leadershipCards().get(entry.getValue());
            if (chosenDef.keepInPlayArea()) {
                keptInPlayArea = keptInPlayArea.plus(entry.getKey());
            }
        }
        events.add(new Event.LeadershipCardsRevealed(choice.stage(), allChosen, keptInPlayArea));

        GameState working = Applier.applyAll(state, events);
        for (PlayerId seated : RoundQuery.seatingOrder(working)) {
            LeadershipCardId cardId = allChosen.get(seated);
            if (cardId == null) {
                continue;
            }
            LeadershipCardDef chosenDef = catalog.leadershipCards().get(cardId);
            List<Event> resolution =
                    resolveEffect(working, catalog, seated, chosenDef, Optional.ofNullable(resolutions.get(seated)));
            events.addAll(resolution);
            working = Applier.applyAll(working, resolution);
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code card} needs no {@code resolution} at all unless its own effect is Emperor Arcturus
     * I's or Storage Facilities' own — every other effect requires {@code resolution} to be empty.
     */
    private static boolean validResolution(
            GameState state, Catalog catalog, LeadershipCardDef def, Optional<LeadershipCardResolution> resolution) {
        LeadershipCardEffect effect = def.effects().isEmpty() ? null : def.effects().get(0);
        if (effect instanceof LeadershipCardEffect.SelectsOwnStartingPlanetsAndMayReassignFirstPlayer) {
            return validArcturusResolution(state, catalog, resolution);
        }
        if (effect instanceof LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase grant) {
            return validStorageFacilitiesGameStartResolution(grant, resolution);
        }
        return resolution.isEmpty();
    }

    /**
     * (Emperor Arcturus I, F15) both printed powers are independently optional, so an empty
     * {@code resolution} (declining both) is always valid; a present one must carry, for each
     * field that isn't empty, a genuinely legal choice: {@code chosenPlanets} names exactly two
     * distinct planets from the reachable pool ({@code CatalogAvailabilityQuery.reachable});
     * {@code newFirstPlayer} names a currently seated player.
     */
    private static boolean validArcturusResolution(
            GameState state, Catalog catalog, Optional<LeadershipCardResolution> resolution) {
        if (resolution.isEmpty()) {
            return true;
        }
        if (!(resolution.get()
                instanceof LeadershipCardResolution.SelectsStartingPlanetsAndReassignsFirstPlayer arcturus)) {
            return false;
        }
        if (arcturus.chosenPlanets().isPresent()) {
            PVector<PlanetDefId> chosen = arcturus.chosenPlanets().get();
            Map<PlanetDefId, PlanetDef> reachable = CatalogAvailabilityQuery.reachable(state, catalog.planets());
            if (chosen.size() != 2 || chosen.get(0).equals(chosen.get(1)) || !reachable.containsKey(chosen.get(0))
                    || !reachable.containsKey(chosen.get(1))) {
                return false;
            }
        }
        if (arcturus.newFirstPlayer().isPresent() && !state.players().containsKey(arcturus.newFirstPlayer().get())) {
            return false;
        }
        return true;
    }

    /**
     * (Storage Facilities) "at the start of the game, receive {@code atGameStart} resource tokens
     * of your choice" is mandatory (no "may"), so — unlike Emperor Arcturus I's own optional
     * powers — {@code resolution} must be present and carry a {@code GrantsResourceTokensChoice}
     * whose non-negative token counts sum to exactly {@code grant.atGameStart()}.
     */
    private static boolean validStorageFacilitiesGameStartResolution(
            LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase grant,
            Optional<LeadershipCardResolution> resolution) {
        if (resolution.isEmpty()
                || !(resolution.get() instanceof LeadershipCardResolution.GrantsResourceTokensChoice choice)) {
            return false;
        }
        int total = 0;
        for (int amount : choice.tokens().values()) {
            if (amount < 0) {
                return false;
            }
            total += amount;
        }
        return total == grant.atGameStart();
    }

    /**
     * {@code LEAD-BW-050}: a card with no {@link LeadershipCardEffect} (every Special-Victory-trait
     * card, plus any not-yet-authored card — structurally unreachable here, since {@link
     * LeadershipCardOfferingQuery#isOffered} already refused it at commit time) needs no further
     * resolution beyond {@link Event.LeadershipCardsRevealed}'s own bookkeeping fold. The switch's
     * {@code default} is exhaustive-in-practice, not exhaustive-in-syntax: extended with one real
     * case per sub-milestone as each {@link LeadershipCardEffect} variant is authored, always
     * staying in lockstep with {@link LeadershipCardOfferingQuery}'s own offering gate.
     */
    private static List<Event> resolveEffect(
            GameState state, Catalog catalog, PlayerId player, LeadershipCardDef def,
            Optional<LeadershipCardResolution> resolution) {
        if (def.effects().isEmpty()) {
            return List.of();
        }
        LeadershipCardEffect effect = def.effects().get(0);
        return switch (effect) {
            // BW3.8 (Endless Hunger, Orbital Platform): no trailing event at all — choosing the
            // card already recorded it in Player.chosenLeadershipCards (this same command's own
            // Event.LeadershipCardsRevealed fold, above), and every reader of a player's granted
            // permanent resources (ResourcePaymentQuery, WinQuery) derives them from that fact
            // directly via engine.query.LeadershipChoiceQuery#grantedPermanentResources.
            case LeadershipCardEffect.GrantsPermanentResources ignored -> List.of();
            // BW3.9 (Forward Planning, Glimpse Of The Future): also no trailing event — both are
            // standing modifiers to later Setup galaxy-placement steps, read directly off
            // Player.chosenLeadershipCards at those steps' own call sites
            // (LeadershipChoiceQuery.grantsSecondBasePerPlanet/zAxisRouteController), never
            // resolved here.
            case LeadershipCardEffect.GrantsSecondStartingBaseOnePerPlanet ignored -> List.of();
            case LeadershipCardEffect.ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute ignored ->
                    List.of();
            // BW3.9 (Emperor Arcturus I, F15): resolves both optional powers immediately, right
            // here — chosenPlanets reuses Event.PlanetsDrawn verbatim (SetupDecider.drawPlanets,
            // run later in the same Setup cascade, then deals only to players still without a
            // hand and excludes these two from its own shuffle pool); newFirstPlayer reassigns
            // Flow.firstPlayer directly. Neither ever fires for any other card.
            case LeadershipCardEffect.SelectsOwnStartingPlanetsAndMayReassignFirstPlayer ignored ->
                    resolveEmperorArcturusI(state, catalog, player, resolution);
            // BW3.10 (Storage Facilities): the mandatory one-time game-start grant resolves right
            // here, reusing the same Event.ResourceTokensGranted shape Command
            // .ChooseRegroupingResourceTokens later reuses for the card's own recurring per-
            // Regrouping-Phase grant. Riches Of Aiur needs no immediate resolution at all — both
            // its clauses (end-of-Regrouping undeplete, opponent-depletion immunity) are read/
            // triggered from elsewhere, never from choosing the card itself.
            case LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase ignored ->
                    resolveStorageFacilitiesGameStartGrant(player, resolution);
            case LeadershipCardEffect.UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion ignored ->
                    List.of();
            default -> throw new IllegalStateException(
                    "LeadershipCardEffect resolution not yet authored (unreachable via LeadershipCardOfferingQuery): "
                            + effect);
        };
    }

    private static List<Event> resolveEmperorArcturusI(
            GameState state, Catalog catalog, PlayerId player, Optional<LeadershipCardResolution> resolution) {
        if (resolution.isEmpty()) {
            return List.of();
        }
        var arcturus = (LeadershipCardResolution.SelectsStartingPlanetsAndReassignsFirstPlayer) resolution.get();
        List<Event> events = new ArrayList<>();
        if (arcturus.chosenPlanets().isPresent()) {
            PVector<PlanetDefId> chosen = arcturus.chosenPlanets().get();
            Map<PlanetDefId, Integer> areaCounts = new LinkedHashMap<>();
            for (PlanetDefId defId : chosen) {
                areaCounts.put(defId, catalog.planets().get(defId).areaCount());
            }
            events.add(new Event.PlanetsDrawn(Map.of(player, chosen), areaCounts, state.rng()));
        }
        if (arcturus.newFirstPlayer().isPresent()) {
            events.add(new Event.FirstPlayerReassigned(arcturus.newFirstPlayer().get()));
        }
        return events;
    }

    private static List<Event> resolveStorageFacilitiesGameStartGrant(
            PlayerId player, Optional<LeadershipCardResolution> resolution) {
        var choice = (LeadershipCardResolution.GrantsResourceTokensChoice) resolution.orElseThrow();
        return List.of(new Event.ResourceTokensGranted(player, choice.tokens()));
    }

    /**
     * (Storage Facilities, {@code RuleId.RES_BW_105}) {@code command.player()} — the card's own
     * holder, still on the open {@code Frame.RegroupingFrame.pendingResourceTokenChoices} roster
     * — claims this Regrouping Phase's own token grant. {@code command.tokens()}' non-negative
     * total must not exceed {@code min(Player.workerPool.available, maxPerRegroupingPhase)},
     * both read live (Step 4's retrieval can't have run yet while this roster is still open, so
     * this already reflects the "at the start of the Regrouping Phase" count the printed text
     * asks for).
     */
    static Decider.DecideOutcome decideChooseRegroupingResourceTokens(
            GameState state, Catalog catalog, Command.ChooseRegroupingResourceTokens command) {
        var stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingResourceTokenChoices().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoResourceTokenChoicePending(command.player(), RuleId.RES_BW_105));
        }
        var grant = LeadershipChoiceQuery.resourceTokenGrantEffect(state, catalog, command.player()).orElseThrow();
        Player player = state.players().get(command.player());
        int cap = Math.min(player.workerPool().available(), grant.maxPerRegroupingPhase());
        int total = 0;
        for (int amount : command.tokens().values()) {
            if (amount < 0) {
                return new Decider.DecideOutcome.Refused(new Rejection.InvalidResourceTokenChoice(RuleId.RES_BW_105));
            }
            total += amount;
        }
        if (total > cap) {
            return new Decider.DecideOutcome.Refused(new Rejection.InvalidResourceTokenChoice(RuleId.RES_BW_105));
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.ResourceTokensGranted(command.player(), command.tokens())));
    }

    /**
     * (Riches Of Aiur, cites {@code RuleId.REGR_BG_190} — no dedicated rule ID) {@code
     * command.player()} — the card's own holder, still on the open {@code Frame.RegroupingFrame
     * .pendingUndepleteChoices} roster — undepletes up to {@code maxCardsPerRegroupingPhase} of
     * his own currently-{@code PARTIALLY_DEPLETED} Resource cards. {@code command.cards()} may be
     * empty (the printed "you may" declined).
     */
    static Decider.DecideOutcome decideUndepleteResourceCards(
            GameState state, Catalog catalog, Command.UndepleteResourceCards command) {
        var stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingUndepleteChoices().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoUndepleteChoicePending(command.player(), RuleId.REGR_BG_190));
        }
        var effect = LeadershipChoiceQuery.undepleteEffect(state, catalog, command.player()).orElseThrow();
        if (command.cards().size() > effect.maxCardsPerRegroupingPhase()) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalUndepleteChoice(RuleId.REGR_BG_190));
        }
        for (ResourceCardId.AreaResourceCardId area : command.cards()) {
            ResourceCard resourceCard = state.resourceCards().get(area);
            if (resourceCard == null || !resourceCard.owner().equals(Optional.of(command.player()))) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalUndepleteChoice(RuleId.REGR_BG_190));
            }
            var planet = state.planets().get(area.planet());
            if (planet.depletion().get(area.areaIndex()) != Depletion.PARTIALLY_DEPLETED) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalUndepleteChoice(RuleId.REGR_BG_190));
            }
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.ResourceCardsUndepletedByLeadershipCard(command.player(), command.cards())));
    }
}
