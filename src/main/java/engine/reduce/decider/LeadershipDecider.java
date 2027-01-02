package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.Cost;
import engine.catalog.EventCardEffect;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Stage;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDefId;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.AreaRestrictionQuery;
import engine.query.BuildOrderQuery;
import engine.query.GalaxyPlacementQuery;
import engine.query.CatalogAvailabilityQuery;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.OrderPlacementQuery;
import engine.query.RoundQuery;
import engine.query.SpecialOrderQuery;
import engine.query.UnitDefQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitQuery;
import engine.query.VariantQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.ArmedLeadershipEffect;
import engine.state.Base;
import engine.state.BuildStep;
import engine.state.CardId;
import engine.state.ConquestPointTokenId;
import engine.state.Depletion;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Installation;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.RouteId;
import engine.state.TechnologyDestination;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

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
     * {@code SET-BW-075}/{@code REGR-BW-107}: opens a fresh roster for {@code stage} — every seat
     * that can actually answer it ({@code LeadershipChoiceQuery.awaitingChoiceFor}: not eliminated,
     * not already holding a card for the stage, and holding a faction whose {@code stage} cards the
     * engine already offers). Callers must not call this with an empty roster; both gate on the
     * same query first, because a {@code PendingLeadershipChoice} awaiting nobody would sit on the
     * frame forever with no command able to drain it.
     */
    static List<Event> openChoice(GameState state, Catalog catalog, Stage stage) {
        PSet<PlayerId> awaiting = LeadershipChoiceQuery.awaitingChoiceFor(state, catalog, stage);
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
        if (!LeadershipCardOfferingQuery.isOffered(state, def)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.LeadershipCardEffectNotYetAvailable(command.card(), RuleId.LEAD_BW_020));
        }
        if (!validResolution(state, catalog, command.player(), def, command.resolution())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.IllegalLeadershipCardResolution(command.card(), RuleId.LEAD_BW_020));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.LeadershipCardCommitted(command.player(), command.card(), command.resolution()));
        if (!choice.awaiting().minus(command.player()).isEmpty()) {
            return new Decider.DecideOutcome.Decided(events);
        }
        events.addAll(closeRoster(Applier.applyAll(state, events), catalog));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (Subtle Planning, BW11, {@code RuleId.LEAD_BW_020}) {@code command.player()} discards {@code
     * command.card()} — his own play-area Subtle Planning card — to step out of the open roster
     * and choose after everyone else has revealed. Legal only while the roster sits on a {@code
     * Frame.RegroupingFrame} ({@code RuleId.REGR_BW_107}: the card names the Regrouping Phase's
     * step, never Setup's) and he is still in {@code awaiting}, i.e. has not committed yet. If he
     * was the last one {@code awaiting}, the roster closes in this same command ({@link
     * #closeRoster}).
     */
    static Decider.DecideOutcome decideUseSubtlePlanning(
            GameState state, Catalog catalog, Command.UseSubtlePlanning command) {
        var pending = LeadershipChoiceQuery.pendingChoice(state);
        if (pending.isEmpty() || !(state.flow().stack().get(0) instanceof Frame.RegroupingFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoLeadershipChoicePending(RuleId.REGR_BW_107));
        }
        if (!pending.get().awaiting().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAwaitingLeadershipChoice(command.player(), RuleId.LEAD_BW_020));
        }
        if (EventCardDecider.inPlayAreaEffectOfType(state, catalog, command.player(), command.card(),
                EventCardEffect.DefersOwnLeadershipChoiceUntilOthersReveal.class).isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongEventCardEffectCommand(command.card(), RuleId.LEAD_BW_020));
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.SubtlePlanningUsed(command.player(), command.card()));
        if (pending.get().awaiting().minus(command.player()).isEmpty()) {
            events.addAll(closeRoster(Applier.applyAll(state, events), catalog));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code LEAD-BW-020}/{@code LEAD-BW-040}: the open roster's {@code awaiting} has just emptied
     * in {@code state} — reveals every committed card and resolves each in clockwise-from-first-
     * player order. If anyone deferred (Subtle Planning), the roster then re-opens for the
     * deferred players alone ({@code Event.LeadershipChoiceOpened}), after every revealed card has
     * resolved but before any Teeming Spawn Build order opens its {@code Frame.BuildFrame}, so
     * the deferred choice waits until that Build order finishes too. With nobody committed (every
     * remaining player deferred) there is nothing to reveal, and only the re-open fires.
     */
    static List<Event> closeRoster(GameState state, Catalog catalog) {
        PendingLeadershipChoice choice = LeadershipChoiceQuery.pendingChoice(state).orElseThrow();
        PMap<PlayerId, LeadershipCardId> allChosen = choice.committed();
        PMap<PlayerId, LeadershipCardResolution> resolutions = choice.resolutions();
        List<Event> events = new ArrayList<>();
        GameState working = state;
        List<PlayerId> deferredBuildOrders = new ArrayList<>();
        if (!allChosen.isEmpty()) {
            events.addAll(revealAndResolve(working, catalog, choice, deferredBuildOrders));
            working = Applier.applyAll(working, events);
        }
        if (!choice.deferred().isEmpty()) {
            Event reopened = new Event.LeadershipChoiceOpened(choice.stage(), choice.deferred());
            events.add(reopened);
            working = Applier.apply(working, reopened);
        }
        for (PlayerId holder : deferredBuildOrders) {
            List<Event> resolution = resolveTeemingSpawn(working, catalog, holder, resolutions.get(holder));
            events.addAll(resolution);
            working = Applier.applyAll(working, resolution);
        }
        return events;
    }

    /**
     * Reveals {@code choice.committed()} and resolves each card but Teeming Spawn, whose holders
     * are appended to {@code deferredBuildOrders} for {@link #closeRoster} to open last.
     */
    private static List<Event> revealAndResolve(
            GameState state, Catalog catalog, PendingLeadershipChoice choice, List<PlayerId> deferredBuildOrders) {
        PMap<PlayerId, LeadershipCardId> allChosen = choice.committed();
        PMap<PlayerId, LeadershipCardResolution> resolutions = choice.resolutions();
        List<Event> events = new ArrayList<>();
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
            Optional<LeadershipCardResolution> chosenResolution = Optional.ofNullable(resolutions.get(seated));
            // BW11 (Teeming Spawn): its Build order pushes a Frame.BuildFrame above the
            // RegroupingFrame, so it opens only once every other card in this reveal has resolved
            // — a later card's own fold may still expect the RegroupingFrame on top.
            if (!chosenDef.effects().isEmpty() && chosenDef.effects().get(0)
                    instanceof LeadershipCardEffect.ExecutesBuildOrderOnAnyPlanetThenRetrievesWorkers) {
                deferredBuildOrders.add(seated);
                continue;
            }
            List<Event> resolution = resolveEffect(working, catalog, seated, cardId, chosenDef, chosenResolution);
            events.addAll(resolution);
            working = Applier.applyAll(working, resolution);
        }
        return events;
    }

    /**
     * {@code card} needs no {@code resolution} at all unless its own effect is Emperor Arcturus
     * I's or Storage Facilities' own — every other effect requires {@code resolution} to be empty.
     */
    private static boolean validResolution(
            GameState state, Catalog catalog, PlayerId player, LeadershipCardDef def,
            Optional<LeadershipCardResolution> resolution) {
        LeadershipCardEffect effect = def.effects().isEmpty() ? null : def.effects().get(0);
        if (effect instanceof LeadershipCardEffect.SelectsOwnStartingPlanetsAndMayReassignFirstPlayer) {
            return validArcturusResolution(state, catalog, resolution);
        }
        if (effect instanceof LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase grant) {
            return validStorageFacilitiesGameStartResolution(grant, resolution);
        }
        if (effect instanceof LeadershipCardEffect.DestroysUpToOneEnemyTransportPerRoute) {
            return validSwarmFliesResolution(state, player, resolution);
        }
        if (effect instanceof LeadershipCardEffect.ExecutesBuildOrderOnAnyPlanetThenRetrievesWorkers) {
            return resolution.isPresent()
                    && resolution.get() instanceof LeadershipCardResolution.ChoosesPlanet chosen
                    && GalaxyPlacementQuery.placedPlanets(state).contains(chosen.planet());
        }
        if (effect instanceof LeadershipCardEffect.CapsOpponentOrdersOnChosenPlanetNextPlanningPhase) {
            return resolution.isPresent()
                    && resolution.get() instanceof LeadershipCardResolution.ChoosesPlanet chosen
                    && GalaxyPlacementQuery.placedPlanets(state).contains(chosen.planet())
                    && LeadershipChoiceQuery.hasMoreUnitsThanEachOtherPlayer(state, player, chosen.planet());
        }
        return resolution.isEmpty();
    }

    /**
     * (The Swarm Flies, BW11) "up to" — an empty {@code resolution} destroys nothing and is always
     * valid; a present one must be {@code DestroysTransports} naming only transports currently on
     * the board, none of them the holder's own, and at most one per navigation route.
     */
    private static boolean validSwarmFliesResolution(
            GameState state, PlayerId player, Optional<LeadershipCardResolution> resolution) {
        if (resolution.isEmpty()) {
            return true;
        }
        if (!(resolution.get() instanceof LeadershipCardResolution.DestroysTransports destroys)) {
            return false;
        }
        Set<RouteId> routes = new HashSet<>();
        for (TransportId id : destroys.transports()) {
            Transport transport = state.transports().get(id);
            if (transport == null || id.owner().equals(player) || !routes.add(transport.route())) {
                return false;
            }
        }
        return true;
    }


    /**
     * (Emperor Arcturus I, F15) both printed powers are independently optional, so an empty
     * {@code resolution} (declining both) is always valid; a present one must carry, for each
     * field that isn't empty, a genuinely legal choice: {@code chosenPlanets} names as many
     * distinct planets as a player is dealt ({@code VariantQuery.startingPlanetsDealt}) from the reachable pool ({@code CatalogAvailabilityQuery.reachable});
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
            if (chosen.size() != VariantQuery.startingPlanetsDealt(state)
                    || new HashSet<>(chosen).size() != chosen.size()
                    || !reachable.keySet().containsAll(chosen)) {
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
            GameState state, Catalog catalog, PlayerId player, LeadershipCardId cardId, LeadershipCardDef def,
            Optional<LeadershipCardResolution> resolution) {
        // BW11 (Terran Civilization): a card printing two independent clauses lists one effect per
        // clause, resolved in printed-list order, each against the board the earlier one left.
        List<Event> events = new ArrayList<>();
        GameState working = state;
        for (LeadershipCardEffect effect : def.effects()) {
            List<Event> resolved = resolveSingleEffect(working, catalog, player, cardId, effect, resolution);
            events.addAll(resolved);
            working = Applier.applyAll(working, resolved);
        }
        return events;
    }

    /** One {@link LeadershipCardEffect} of {@code cardId}'s, resolved — see {@link #resolveEffect}. */
    private static List<Event> resolveSingleEffect(
            GameState state, Catalog catalog, PlayerId player, LeadershipCardId cardId, LeadershipCardEffect effect,
            Optional<LeadershipCardResolution> resolution) {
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
            // BW3.11 (Covert Operations, D11): "place 3 Ghosts on this card" is mandatory, no
            // player choice, so it mints them right here, eagerly, alongside every other card's
            // own reveal-time resolution.
            case LeadershipCardEffect.HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard grant ->
                    resolveCovertOperationsInitialGrant(state, player, cardId, grant);
            // BW3.11 (Conclave Fleet, D12): the card starts empty — no immediate resolution at
            // all. Units only ever reach it via Command.BuildUnitOntoLeadershipCard, and only ever
            // leave it via Command.UseConclaveFleetReaction (D12's reaction window, wired in BW3.6
            // ahead of this card actually landing).
            case LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal ignored -> List.of();
            // BW4.4 (The Overmind, Warp Gate): no resolution event at reveal time either — the
            // installation-placement decision only opens later, once SetupDecider
            // .decidePlaceStartingForces resolves for this card's own holder (LeadershipChoiceQuery
            // .installationToPlaceAfterStartingForces), and the ongoing conquest-point/relocation
            // halves are read/triggered from RegroupingDecider's own cascade.
            case LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay ignored ->
                    List.of();
            case LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd ignored ->
                    List.of();
            // BW5.3 (The Sons Of Korhal, D13): no resolution event at reveal time either — the
            // grant is Player.leadershipCardsInPlayArea membership itself (already recorded by the
            // same reveal's own Event.LeadershipCardsRevealed fold, above), read directly by
            // PlanningDecider's own Star-order placement gate.
            case LeadershipCardEffect.GrantsStarOrderToken ignored -> List.of();
            // BW10.9 (Cerebrate Doggath): unlike The Overmind/Warp Gate's Setup-time placement,
            // this card resolves mid-game, so there is nothing to wait for — the installation-
            // placement decision opens right here, at reveal, reusing INST-BW-010...050's own
            // Event.InstallationDecisionPending against Frame.RegroupingFrame
            // .pendingInstallationDecision. The ongoing free-order grant is read/triggered from
            // RegroupingDecider's own Step 10 schedule construction, never through this switch again.
            // Opened only when a legal area exists, as Setup's own placement gates it: a decision
            // with no area to answer it would park the Regrouping Phase for good (INST-BW-010).
            case LeadershipCardEffect.PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay grant ->
                    LeadershipChoiceQuery.hasLegalInstallationArea(state, catalog, player, grant.installation())
                            ? List.of(new Event.InstallationDecisionPending(player, grant.installation()))
                            : List.of();
            // BW10.10 (Hasten The End, LEAD-BW-050): a one-time draw, resolved right here.
            case LeadershipCardEffect.DrawsEventCards draw -> resolveDrawsEventCards(state, player, draw);
            // BW10.13 (Khala Devotee): no resolution event at reveal — the card sits in the play
            // area (LEAD-BW-050) and its holder is read off Player.leadershipCardsInPlayArea by
            // PlanningDecider's own end-of-Planning tail (LeadershipChoiceQuery
            // .orderStackRotationRoster), never through this switch again.
            case LeadershipCardEffect.MayRotateOrderStackAtPlanningPhaseEnd ignored -> List.of();
            // BW10.1 (the seven Hero-trait Stage II cards, HERO-BW-020/040): opens Frame
            // .RegroupingFrame.pendingHeroPlacements for player if he has a legal area to place the
            // granted figure right now (LeadershipChoiceQuery.hasLegalHeroPlacement), else the hero
            // is spent, not refused (D2) — Event.HeroPlacementImpossible, no roster entry. Command
            // .PlaceHero (decidePlaceHero, below) resolves the roster entry once opened.
            case LeadershipCardEffect.GrantsHero grant -> resolveGrantsHero(state, catalog, player, cardId, grant);
            // BW10.11 (Make Do With Little, D9): a marker effect only — the grant is Player
            // .leadershipCardsInPlayArea membership itself, read by BuildDecider's free-build
            // commands and ModuleQuery.effectiveModuleCount, never through this switch again.
            case LeadershipCardEffect.GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules ignored ->
                    List.of();
            // BW10.12 (Tactical Mastery, Decision D8): announces the placement debt — the printed
            // count, capped by how many areas could still take a token (an unplaceable token is
            // spent, D2's reading). Nothing is stored: LeadershipChoiceQuery
            // .conquestPointTokensOwed derives the debt live, RegroupingDecider holds Step 5 open
            // until it reads zero, and Command.PlaceConquestPointToken pays it down one token at a time.
            case LeadershipCardEffect.PlacesConquestPointTokensAtResolution ignored -> {
                int owed = LeadershipChoiceQuery.conquestPointTokensOwed(state, catalog, player);
                yield owed == 0
                        ? List.of()
                        : List.of(new Event.ConquestPointTokenPlacementPending(player, cardId, owed));
            }
            // BW11 (The Swarm Flies): the commit-time targets, re-read against the board as it
            // stands at this card's own turn in LEAD-BW-040's order — a target an earlier card
            // already removed is skipped. Reuses Event.TransportDestroyed verbatim, the same event
            // the Event card DestroysTransportsOnChosenRoute already emits for a forced destruction.
            case LeadershipCardEffect.DestroysUpToOneEnemyTransportPerRoute ignored ->
                    resolveSwarmFlies(state, player, resolution);
            // BW11 (Teeming Spawn): resolved after every other card in the reveal instead, by
            // decideChooseLeadershipCard itself (resolveTeemingSpawn) — never reaches this switch.
            case LeadershipCardEffect.ExecutesBuildOrderOnAnyPlanetThenRetrievesWorkers ignored ->
                    throw new IllegalStateException("Teeming Spawn resolves via resolveTeemingSpawn");
            // BW11 (Subtle Influence): re-checks the "more units than each individual player"
            // condition on the board as it stands now; if an earlier card in this reveal broke it,
            // the card resolves with no effect. Otherwise arms it for the next Planning Phase,
            // where PlanningDecider.placementLegality reads the cap.
            case LeadershipCardEffect.CapsOpponentOrdersOnChosenPlanetNextPlanningPhase ignored ->
                    resolveSubtleInfluence(state, player, cardId, resolution);
            // BW11 (Deathblow): arms the card for the next Action Phase, where
            // ExecutionDecider.decideExecuteOrder reads it per revealed order.
            case LeadershipCardEffect.MayExecuteRevealedOrdersAsSpecialNextActionPhase ignored -> List.of(
                    new Event.LeadershipCardArmed(player, cardId, new ArmedLeadershipEffect(
                            ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE, HashTreePSet.empty())));
            // BW11 (Terran Stage III: Terran Civilization, To The Bitter End, Scorched Earth Policy,
            // Psi-Disruptor) — docs/plans/bw11-terran-stage-three-leadership-plan.md.
            case LeadershipCardEffect.GrantsTopLevelBuildings ignored ->
                    TerranLeadershipDecider.resolveGrantsTopLevelBuildings(state, catalog, player, cardId);
            case LeadershipCardEffect.OpponentsLoseConquestPoints loss ->
                    TerranLeadershipDecider.resolveOpponentsLoseConquestPoints(state, player, loss);
            case LeadershipCardEffect.PlacesFreeUnitsAndGrantsPlayAreaAbilities grant ->
                    TerranLeadershipDecider.resolvePlacesFreeUnits(state, catalog, player, cardId, grant);
            case LeadershipCardEffect.ForcesOpponentsToRetreatFromChosenPlanet ignored ->
                    TerranLeadershipDecider.resolveForcesOpponentsToRetreat(state, player, cardId);
            // BW11 (the four Protoss Stage III cards): see StageThreeLeadershipDecider#resolveEffect.
            case LeadershipCardEffect.DoublesOrderPlacementNextPlanningPhase ignored ->
                    StageThreeLeadershipDecider.resolveEffect(state, player, cardId, effect);
            case LeadershipCardEffect.SkipsThisRegroupingPhaseVictoryChecks ignored ->
                    StageThreeLeadershipDecider.resolveEffect(state, player, cardId, effect);
            case LeadershipCardEffect.PlacesTransportsAndGrantsTransportImmunityNextRound ignored ->
                    StageThreeLeadershipDecider.resolveEffect(state, player, cardId, effect);
            case LeadershipCardEffect.SacrificesUnitToDestroyAllUnitsInAreaOnSamePlanet ignored ->
                    StageThreeLeadershipDecider.resolveEffect(state, player, cardId, effect);
            default -> throw new IllegalStateException(
                    "LeadershipCardEffect resolution not yet authored (unreachable via LeadershipCardOfferingQuery): "
                            + effect);
        };
    }

    /**
     * (Hasten The End) "Draw the top {@code count} cards from the Event deck": one context-free
     * {@link Event.EventCardDrawn} per card, top first, each filed {@code DrawnUnread} for {@code
     * player} ({@code RuleId.EXEC_BG_060}) — the same shape the Execution Phase's Event-card option
     * and every other draw already use (Finding F6), so the cards are read and playable at this
     * same Regrouping Phase's own Step 9 ({@code RuleId.REGR_BG_140}). The Event deck is never
     * reshuffled ({@code RuleId.SET_BG_070}), so a deck holding fewer than {@code count} cards
     * yields only what it holds. Whatever card the draws leave on top decides {@code
     * LeadershipChoiceQuery.currentStage} from then on, but only for a later Regrouping Phase: this
     * one's own Step 5 is already open and closes the way it always does.
     */
    private static List<Event> resolveDrawsEventCards(
            GameState state, PlayerId player, LeadershipCardEffect.DrawsEventCards draw) {
        int drawn = Math.min(draw.count(), state.eventDeck().size());
        List<Event> events = new ArrayList<>(drawn);
        for (int i = 0; i < drawn; i++) {
            events.add(new Event.EventCardDrawn(player, state.eventDeck().get(i)));
        }
        return events;
    }

    /**
     * (The Swarm Flies, BW11) one {@code Event.TransportDestroyed} per named target still on the
     * board, skipping any owner Return To Aiur currently protects.
     */
    private static List<Event> resolveSwarmFlies(
            GameState state, PlayerId player, Optional<LeadershipCardResolution> resolution) {
        if (resolution.isEmpty()) {
            return List.of();
        }
        var destroys = (LeadershipCardResolution.DestroysTransports) resolution.get();
        List<Event> events = new ArrayList<>();
        destroys.transports().stream()
                .filter(id -> state.transports().containsKey(id) && !id.owner().equals(player))
                // (Return To Aiur) a protected player's transports survive involuntary destruction.
                .filter(id -> StageThreeLeadershipDecider.isInvoluntarilyDestructible(state, state.transports().get(id)))
                .sorted(Comparator.comparing((TransportId id) -> id.owner().leader())
                        .thenComparingInt(TransportId::index))
                .forEach(id -> events.add(new Event.TransportDestroyed(id.owner(), id)));
        return events;
    }

    /** (Subtle Influence, BW11) arms the card on its chosen planet, if the unit-majority condition still holds. */
    private static List<Event> resolveSubtleInfluence(
            GameState state, PlayerId player, LeadershipCardId cardId, Optional<LeadershipCardResolution> resolution) {
        PlanetId planet = ((LeadershipCardResolution.ChoosesPlanet) resolution.orElseThrow()).planet();
        if (!LeadershipChoiceQuery.hasMoreUnitsThanEachOtherPlayer(state, player, planet)) {
            return List.of();
        }
        return List.of(new Event.LeadershipCardArmed(player, cardId, new ArmedLeadershipEffect(
                ArmedLeadershipEffect.Window.NEXT_PLANNING_PHASE, HashTreePSet.singleton(planet))));
    }

    /**
     * (Teeming Spawn, BW11) "Immediately execute a Build order on any planet": opens a {@code
     * Frame.BuildFrame} on the chosen planet for {@code player}'s token-less Build order ({@code
     * LeadershipChoiceQuery#leadershipBuildOrder}) at its first reachable sub-step, exactly as an
     * Action-Phase Build order would ({@code BLD-BG-020}); its last {@code Command.PassBuildStep}
     * then retrieves the workers ({@code BuildDecider#decidePassBuildStep}). With no reachable
     * sub-step at all ({@code BLD-BG-070}'s shape: nothing of his on the planet), the Build order
     * does nothing and the workers are retrieved straight away.
     */
    private static List<Event> resolveTeemingSpawn(
            GameState state, Catalog catalog, PlayerId player, LeadershipCardResolution resolution) {
        PlanetId planet = ((LeadershipCardResolution.ChoosesPlanet) resolution).planet();
        Optional<BuildStep> firstStep = BuildOrderQuery.firstReachableStep(state, catalog, player, planet);
        if (firstStep.isPresent()) {
            return List.of(new Event.BuildingStarted(
                    LeadershipChoiceQuery.leadershipBuildOrder(player), planet, firstStep.get()));
        }
        return List.of(new Event.WorkersRetrieved(player));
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

    /** (Covert Operations, D11) mints {@code grant.initialCount()} fresh units of {@code grant.unitType()}, held on {@code cardId}. */
    private static List<Event> resolveCovertOperationsInitialGrant(
            GameState state, PlayerId player, LeadershipCardId cardId,
            LeadershipCardEffect.HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard grant) {
        PSet<UnitId> units = HashTreePSet.empty();
        int nextIndex = BuildDecider.nextUnitIndex(state, player, grant.unitType());
        for (int i = 0; i < grant.initialCount(); i++) {
            units = units.plus(new UnitId(player, grant.unitType(), nextIndex++));
        }
        return List.of(new Event.UnitsMintedOnLeadershipCard(player, cardId, units));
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

    /**
     * (Covert Operations, D11) {@code command.player()} — resolving his own {@code command.order()},
     * a {@code Frame.MobilizeFrame} for it genuinely open — moves {@code command.units()}, all
     * currently held on the same Covert-Operations-style card of his own, onto {@code
     * command.areaIndex()} of the frame's active planet. The card moves them "as if they were on the
     * planet", so the destination follows ordinary Move Units rules ({@link
     * #covertOperationsDestinationRejection}): {@code UNIT-BW-015}'s area restriction, a Maelstrom
     * block, {@code MOB-BG-060}'s one-enemy-area cap, and — for an area holding an enemy unit —
     * {@code MOB-BG-090}'s attacker limit; otherwise the ordinary area unit limit.
     */
    static Decider.DecideOutcome decideMoveUnitsFromLeadershipCard(
            GameState state, Catalog catalog, Command.MoveUnitsFromLeadershipCard command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.MobilizeFrame frame)
                || !frame.order().equals(command.order())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoMobilizeInProgress(command.order(), RuleId.MOB_BG_010));
        }
        Frame.ExecutionFrame executionFrame = (Frame.ExecutionFrame) stack.get(1);
        if (!executionFrame.current().equals(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), command.player(), RuleId.EXEC_BG_010));
        }
        Optional<LeadershipCardId> card = coveringCard(state, catalog, command.player(), command.units(),
                LeadershipCardEffect.HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard.class);
        if (card.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitNotHeldOnLeadershipCard(RuleId.MOB_BG_030));
        }
        Optional<Rejection> destinationRejection = covertOperationsDestinationRejection(
                state, catalog, command.player(), frame.planet(), frame.movedThisOrder(), command.areaIndex(),
                command.units());
        if (destinationRejection.isPresent()) {
            return new Decider.DecideOutcome.Refused(destinationRejection.get());
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.UnitsMovedFromLeadershipCard(
                command.player(), card.get(), command.units(), frame.planet(), command.areaIndex())));
    }

    /**
     * (Conclave Fleet, Decision D12) {@code command.player()} — still on the open {@code
     * Frame.ExecutionFrame.pendingOrderRevealReactions} roster — moves {@code command.units()}, all
     * currently held on his own Conclave Fleet card, into {@code command.areaIndex()} of {@code
     * command.planet()}, which must hold one of his own bases, obeying the ordinary area unit limit.
     */
    static Decider.DecideOutcome decideUseConclaveFleetReaction(
            GameState state, Catalog catalog, Command.UseConclaveFleetReaction command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame frame)
                || !frame.pendingOrderRevealReactions().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoOrderRevealReactionPending(command.player(), RuleId.EXEC_BG_030));
        }
        Optional<LeadershipCardId> card = coveringCard(state, catalog, command.player(), command.units(),
                LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal.class);
        if (card.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitNotHeldOnLeadershipCard(RuleId.EXEC_BG_030));
        }
        if (!hasOwnBaseInArea(state, command.player(), command.planet(), command.areaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoFriendlyBase(command.planet(), RuleId.EXEC_BG_030));
        }
        Optional<Rejection> limitRejection = areaUnitLimitRejection(
                state, catalog, command.player(), command.planet(), command.areaIndex(), command.units().size());
        if (limitRejection.isPresent()) {
            return new Decider.DecideOutcome.Refused(limitRejection.get());
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.UnitsMovedFromLeadershipCard(
                command.player(), card.get(), command.units(), command.planet(), command.areaIndex())));
    }

    /**
     * (Warp Gate, cites {@code RuleId.REGR_BG_190} — no dedicated rule ID) {@code command.player()}
     * — still on the open {@code Frame.RegroupingFrame.pendingWarpGateRelocationChoices} roster —
     * moves {@code command.units()}, all currently sharing his own Warp Gate installation's own
     * area, into {@code command.areaIndex()} of {@code command.planet()}, any friendly or empty
     * area, obeying {@code UNIT-BW-015}'s ground/flying restriction and the ordinary area unit
     * limit — an ordinary on-board relocation, unlike {@link #decideUseConclaveFleetReaction}'s own
     * off-board card holding.
     */
    static Decider.DecideOutcome decideUseWarpGateRelocation(
            GameState state, Catalog catalog, Command.UseWarpGateRelocation command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingWarpGateRelocationChoices().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoWarpGateRelocationChoicePending(command.player(), RuleId.REGR_BG_190));
        }
        var effect = LeadershipChoiceQuery.warpGateRelocationEffect(state, catalog, command.player()).orElseThrow();
        Installation installation =
                LeadershipChoiceQuery.installationOf(state, command.player(), effect.installation()).orElseThrow();
        Set<UnitId> inWarpGateArea = state.units().values().stream()
                .filter(unit -> UnitQuery.controllerOf(unit).equals(command.player())
                        && UnitLocationQuery.isInArea(unit, installation.planet(), installation.areaIndex()))
                .map(Unit::id)
                .collect(Collectors.toSet());
        if (command.units().isEmpty() || !inWarpGateArea.containsAll(command.units())) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitsNotInWarpGateArea(RuleId.REGR_BG_190));
        }
        PlanetDef destDef = catalog.planets().get(new PlanetDefId(command.planet().name()));
        if (command.areaIndex() < 0 || command.areaIndex() >= destDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(command.planet(), command.areaIndex(), RuleId.REGR_BG_190));
        }
        for (UnitId unit : command.units()) {
            // UnitType never differs between a unit's base and broodWarUnitOverlays() entry
            // (SET-BW-008, docs/plans/bw9-combat-technology-cards-plan.md D2b).
            UnitType type = catalog.units().get(unit.type()).type();
            if (!AreaRestrictionQuery.permitsUnit(destDef.areas().get(command.areaIndex()), type)) {
                return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsUnitType(
                        command.planet(), command.areaIndex(), RuleId.UNIT_BW_015));
            }
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, command.player(), command.planet(), command.areaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaOccupiedByEnemy(
                    command.planet(), command.areaIndex(), RuleId.REGR_BG_190));
        }
        Optional<Rejection> limitRejection = areaUnitLimitRejection(
                state, catalog, command.player(), command.planet(), command.areaIndex(), command.units().size());
        if (limitRejection.isPresent()) {
            return new Decider.DecideOutcome.Refused(limitRejection.get());
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.UnitsRelocatedByWarpGate(
                command.player(), command.units(), command.planet(), command.areaIndex())));
    }

    /**
     * (Warp Gate, cites {@code RuleId.REGR_BG_190} — no dedicated rule ID) {@code command.player()}
     * — still on the open roster — declines this Regrouping Phase's own relocation option.
     */
    static Decider.DecideOutcome decideDeclineWarpGateRelocation(
            GameState state, Command.DeclineWarpGateRelocation command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingWarpGateRelocationChoices().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoWarpGateRelocationChoicePending(command.player(), RuleId.REGR_BG_190));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.WarpGateRelocationDeclined(command.player())));
    }

    /**
     * (BW10.1, {@code HERO-BW-020}/{@code 040}, Decision D2) {@code player}'s own {@code cardId}
     * just resolved: opens {@code Frame.RegroupingFrame.pendingHeroPlacements} for him if {@link
     * LeadershipChoiceQuery#hasLegalHeroPlacement} finds at least one legal area right now, else
     * the hero is spent, not refused — {@code Event.HeroPlacementImpossible}, no roster entry.
     */
    private static List<Event> resolveGrantsHero(
            GameState state, Catalog catalog, PlayerId player, LeadershipCardId cardId,
            LeadershipCardEffect.GrantsHero grant) {
        if (LeadershipChoiceQuery.hasLegalHeroPlacement(state, catalog, player, grant.figure())) {
            return List.of(new Event.HeroPlacementPending(player, cardId));
        }
        return List.of(new Event.HeroPlacementImpossible(player, cardId));
    }

    /**
     * ({@code HERO-BW-020}/{@code 040}/{@code 050}, Decision D1) {@code command.player()} — still
     * on the open {@code Frame.RegroupingFrame.pendingHeroPlacements} roster — places a figure of
     * {@code command.card()}'s own {@code LeadershipCardEffect.GrantsHero#figure} in {@code
     * command.areaIndex()} of {@code command.planet()}, any friendly area, obeying {@code
     * UNIT-BW-015}'s ground/flying restriction and the ordinary area unit limit. {@code
     * command.destroyedForFigure()} must be present exactly when {@code player} has no unbuilt
     * figure of that type left ({@code HERO-BW-050}), and must then name one of his own
     * already-in-play units of that exact type.
     */
    static Decider.DecideOutcome decidePlaceHero(GameState state, Catalog catalog, Command.PlaceHero command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingHeroPlacements().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoHeroPlacementPending(command.player(), RuleId.HERO_BW_020));
        }
        Player player = state.players().get(command.player());
        if (!player.chosenLeadershipCards().contains(command.card())) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongLeadershipCardFactionOrStage(
                    command.player(), command.card(), RuleId.HERO_BW_020));
        }
        LeadershipCardDef def = catalog.leadershipCards().get(command.card());
        if (def == null || def.effects().isEmpty()
                || !(def.effects().get(0) instanceof LeadershipCardEffect.GrantsHero grant)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.IllegalLeadershipCardResolution(command.card(), RuleId.HERO_BW_020));
        }

        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(command.planet().name()));
        if (command.areaIndex() < 0 || command.areaIndex() >= planetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(command.planet(), command.areaIndex(), RuleId.HERO_BW_020));
        }
        if (!ConstructionQuery.isFriendlyArea(state, command.player(), command.planet(), command.areaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaNotFriendly(command.planet(), command.areaIndex(), RuleId.HERO_BW_020));
        }
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType type = catalog.units().get(grant.figure()).type();
        if (!AreaRestrictionQuery.permitsUnit(planetDef.areas().get(command.areaIndex()), type)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaRestrictsUnitType(command.planet(), command.areaIndex(), RuleId.UNIT_BW_015));
        }
        Optional<Rejection> fitRejection = heroGainRejection(state, catalog, command.player(), grant.figure(),
                command.planet(), command.areaIndex(), command.destroyedForFigure(), command.card());
        if (fitRejection.isPresent()) {
            return new Decider.DecideOutcome.Refused(fitRejection.get());
        }

        UnitId heroId = new UnitId(
                command.player(), grant.figure(), BuildDecider.nextUnitIndex(state, command.player(), grant.figure()));
        List<Event> events = new ArrayList<>();
        events.add(new Event.HeroPlaced(
                command.player(), heroId, command.card(), command.planet(), command.areaIndex(),
                command.destroyedForFigure()));
        // HERO-BW-030 (BW10.6, Sarah Kerrigan): "You may then research ... for free" only ever
        // offers something once the hero himself actually took the field — never on the D2
        // "spent, not refused" path, since decidePlaceHero is unreachable there — and only when at
        // least one copy of the named design still remains, mirroring D2's own "nothing to offer,
        // nothing opens" reasoning.
        if (grant.freeResearchTechName().isPresent()
                && ResearchDecider.classifyTechnologyPurchase(catalog, player, grant.freeResearchTechName().get())
                        instanceof ResearchDecider.TechnologyPurchaseLegality.Ok) {
            events.add(new Event.FreeHeroResearchPending(command.player(), command.card()));
        }
        // HERO-BW-030 (BW10.8, The Norad II): "Then search your deck for any one Combat card ...
        // Then reshuffle your deck" opens the instant the hero actually takes the field — same
        // "nothing to offer, nothing opens" reasoning as the free-research offer above, gated on
        // the draw pile actually holding a card to find.
        if (grant.searchesCombatDeckForOneCard() && !player.combatCardDrawPile().isEmpty()) {
            events.add(new Event.CombatDeckSearchPending(command.player(), command.card()));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * ({@code HERO-BW-030}, BW10.7, Torrasque, Decision D6) {@code command.player()} — still on the
     * open {@code Frame.RegroupingFrame.pendingHeroRespawn} roster — places a figure of his own
     * hero's {@code LeadershipCardEffect.GrantsHero#figure} in {@code command.areaIndex()} of
     * {@code command.planet()}, an area containing 1 of his own bases or Overmind installations
     * ({@code LeadershipChoiceQuery#isBaseOrOvermindInstallationArea}, D6's own narrower area set).
     * {@code command.destroyedForFigure()} must be present exactly when {@code player} has no
     * unbuilt figure of that type left ({@code HERO-BW-050}), and must then name one of his own
     * already-in-play units of that exact type — the same {@code HERO-BW-020}/{@code 050} gain
     * procedure {@link #decidePlaceHero} uses, with a narrower area predicate and no {@code card}
     * argument to validate (derived from {@code Player.chosenLeadershipCards} instead).
     */
    static Decider.DecideOutcome decideRespawnHero(GameState state, Catalog catalog, Command.RespawnHero command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingHeroRespawn().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoHeroRespawnPending(command.player(), RuleId.HERO_BW_020));
        }
        LeadershipCardId card = LeadershipChoiceQuery.heroCardWhere(
                state, catalog, command.player(), LeadershipCardEffect.GrantsHero::respawnsAtEndOfRegrouping)
                .orElseThrow();
        LeadershipCardEffect.GrantsHero grant = LeadershipChoiceQuery.heroGrant(catalog, card).orElseThrow();

        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(command.planet().name()));
        if (command.areaIndex() < 0 || command.areaIndex() >= planetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(command.planet(), command.areaIndex(), RuleId.HERO_BW_020));
        }
        if (!LeadershipChoiceQuery.isBaseOrOvermindInstallationArea(
                state, catalog, command.player(), command.planet(), command.areaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaLacksBaseOrOvermindInstallation(
                    command.planet(), command.areaIndex(), RuleId.HERO_BW_020));
        }
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType type = catalog.units().get(grant.figure()).type();
        if (!AreaRestrictionQuery.permitsUnit(planetDef.areas().get(command.areaIndex()), type)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaRestrictsUnitType(command.planet(), command.areaIndex(), RuleId.UNIT_BW_015));
        }
        Optional<Rejection> fitRejection = heroGainRejection(state, catalog, command.player(), grant.figure(),
                command.planet(), command.areaIndex(), command.destroyedForFigure(), card);
        if (fitRejection.isPresent()) {
            return new Decider.DecideOutcome.Refused(fitRejection.get());
        }

        UnitId heroId = new UnitId(
                command.player(), grant.figure(), BuildDecider.nextUnitIndex(state, command.player(), grant.figure()));
        return new Decider.DecideOutcome.Decided(List.of(new Event.HeroRespawned(
                command.player(), heroId, card, command.planet(), command.areaIndex(),
                command.destroyedForFigure())));
    }

    /**
     * ({@code HERO-BW-030}, BW10.7, Torrasque) {@code command.player()} — still on the open {@code
     * Frame.RegroupingFrame.pendingHeroRespawn} roster — declines the respawn.
     */
    static Decider.DecideOutcome decideDeclineHeroRespawn(GameState state, Command.DeclineHeroRespawn command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingHeroRespawn().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoHeroRespawnPending(command.player(), RuleId.HERO_BW_020));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.HeroRespawnDeclined(command.player())));
    }

    /**
     * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): {@code command.player()} — still on the open
     * {@code Frame.RegroupingFrame.pendingFreeHeroResearch} roster — gains every remaining copy of
     * his own hero's {@code LeadershipCardEffect.GrantsHero#freeResearchTechName} design for free,
     * reusing {@code ResearchDecider}'s own {@code RCH-BG-060} routing ({@link
     * #buildFreeResearchEvent}) with no payment.
     */
    static Decider.DecideOutcome decideResearchFreeHeroTechnology(
            GameState state, Catalog catalog, Command.ResearchFreeHeroTechnology command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingFreeHeroResearch().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFreeHeroResearchPending(command.player(), RuleId.HERO_BW_030));
        }
        Optional<LeadershipCardId> researching = LeadershipChoiceQuery.heroCardWhere(
                state, catalog, command.player(), grant -> grant.freeResearchTechName().isPresent());
        if (researching.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFreeHeroResearchPending(command.player(), RuleId.HERO_BW_030));
        }
        LeadershipCardId card = researching.get();
        Optional<LeadershipCardEffect.GrantsHero> grant = LeadershipChoiceQuery.heroGrant(catalog, card);
        String techName = grant.get().freeResearchTechName().get();
        Player player = state.players().get(command.player());
        ResearchDecider.TechnologyPurchaseLegality legality =
                ResearchDecider.classifyTechnologyPurchase(catalog, player, techName);
        if (legality instanceof ResearchDecider.TechnologyPurchaseLegality.Failed failed) {
            return new Decider.DecideOutcome.Refused(failed.rejection());
        }
        ResearchDecider.TechnologyPurchaseLegality.Ok ok = (ResearchDecider.TechnologyPurchaseLegality.Ok) legality;
        PSet<CardId> gained = HashTreePSet.from(ok.matching());
        PSet<CardId> newTechnologyDeck = player.technologyDeck().minusAll(ok.matching());
        return new Decider.DecideOutcome.Decided(List.of(buildFreeResearchEvent(
                state, player, command.player(), card, techName, gained, newTechnologyDeck, ok.outcome())));
    }

    /**
     * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): {@code command.player()} — still on the open
     * roster — declines the free-research offer.
     */
    static Decider.DecideOutcome decideDeclineFreeHeroTechnology(
            GameState state, Command.DeclineFreeHeroTechnology command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingFreeHeroResearch().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFreeHeroResearchPending(command.player(), RuleId.HERO_BW_030));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.FreeHeroResearchDeclined(command.player())));
    }

    /** See {@code ResearchDecider#buildPurchaseEvent}/{@code EventCardDecider#buildTechnologyGrantedEvent} — identical routing, minus any payment (this grant is never anything but free). */
    private static Event.TechnologyGrantedByHeroGain buildFreeResearchEvent(
            GameState state, Player player, PlayerId playerId, LeadershipCardId card, String techName,
            PSet<CardId> gained, PSet<CardId> newTechnologyDeck, TechnologyOutcome outcome) {
        if (outcome instanceof TechnologyOutcome.PermanentPlayAreaEffect) {
            PSet<CardId> newPlayArea = player.playAreaTechnologies().plusAll(gained);
            return new Event.TechnologyGrantedByHeroGain(
                    playerId, card, techName, gained, TechnologyDestination.PLAY_AREA, newTechnologyDeck,
                    player.combatCardDrawPile(), player.discardPile(), newPlayArea, state.rng());
        }
        List<CardId> combined = new ArrayList<>(player.combatCardDrawPile());
        combined.addAll(player.discardPile());
        combined.addAll(gained);
        BattleDecider.Shuffled<CardId> shuffled = BattleDecider.shuffle(state.rng(), combined);
        return new Event.TechnologyGrantedByHeroGain(
                playerId, card, techName, gained, TechnologyDestination.COMBAT_DECK, newTechnologyDeck,
                TreePVector.from(shuffled.items()), HashTreePSet.empty(), player.playAreaTechnologies(),
                shuffled.next());
    }

    /**
     * {@code HERO-BW-030} (BW10.8, The Norad II): {@code command.player()} — still on the open
     * {@code Frame.RegroupingFrame.pendingCombatDeckSearch} roster — searches his own {@code
     * Player.combatCardDrawPile} for {@code command.card()}, places it in his hand, then reshuffles
     * the remainder (never the discard pile — "your deck" names the draw pile alone, unlike a
     * technology grant reshuffled into the Combat deck).
     */
    static Decider.DecideOutcome decideSearchCombatDeck(
            GameState state, Catalog catalog, Command.SearchCombatDeck command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingCombatDeckSearch().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoCombatDeckSearchPending(command.player(), RuleId.HERO_BW_030));
        }
        Player player = state.players().get(command.player());
        if (!player.combatCardDrawPile().contains(command.card())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.CardNotInCombatDeckDrawPile(command.card(), RuleId.HERO_BW_030));
        }
        // The open roster alone governs legality; the card only names the event's source. Prefer
        // the hero card printing the search (a player can hold two, BW11 Inspiring Leadership).
        LeadershipCardId card = LeadershipChoiceQuery.heroCardWhere(
                state, catalog, command.player(), LeadershipCardEffect.GrantsHero::searchesCombatDeckForOneCard)
                .or(() -> LeadershipChoiceQuery.heroCardWhere(state, catalog, command.player(), grant -> true))
                .orElseThrow();

        List<CardId> remaining = new ArrayList<>(player.combatCardDrawPile());
        remaining.remove(command.card());
        BattleDecider.Shuffled<CardId> shuffled = BattleDecider.shuffle(state.rng(), remaining);
        PSet<CardId> newHand = player.hand().plus(command.card());
        return new Decider.DecideOutcome.Decided(List.of(new Event.CombatCardSearchedByHero(
                command.player(), card, command.card(), newHand, TreePVector.from(shuffled.items()),
                shuffled.next())));
    }

    /**
     * {@code RuleId.LEAD_BW_050} (Tactical Mastery, docs/plans/bw10-heroes-stage-two-leadership-plan.md
     * §5 BW10.12): {@code command.player()} places one of his owed special conquest-point tokens.
     * Legal only while the Regrouping Phase sits at its Choose Leadership Cards step with the
     * reveal already resolved — the window in which {@code RegroupingDecider} holds the cascade
     * open for exactly this debt, so the tokens count toward Step 6's gain ({@code
     * RuleId.REGR_BG_110}) — and only into an area that doesn't already provide conquest points
     * (Decision D8: printed value {@code 0}, no token there yet; controlled or not).
     */
    static Decider.DecideOutcome decidePlaceConquestPointToken(
            GameState state, Catalog catalog, Command.PlaceConquestPointToken command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || frame.step() != RegroupingStep.CHOOSE_LEADERSHIP_CARDS
                || frame.pendingLeadershipChoice().isPresent()
                || LeadershipChoiceQuery.conquestPointTokensOwed(state, catalog, command.player()) == 0) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoConquestPointTokenPlacementPending(command.player(), RuleId.LEAD_BW_050));
        }
        return placeConquestPointToken(state, catalog, command.player(), command.planet(), command.areaIndex());
    }

    /**
     * (Tactical Mastery, Decision D8) one token placement into {@code areaIndex} of {@code planet},
     * once the caller has established that {@code player} owes one: the area must not already
     * provide conquest points. Shared by {@link #decidePlaceConquestPointToken} and Inspiring
     * Leadership's own up-front placements ({@link #resolveUnusedStageIICard}).
     */
    private static Decider.DecideOutcome placeConquestPointToken(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int areaIndex) {
        if (!LeadershipChoiceQuery.isEligibleConquestPointTokenArea(state, catalog, planet, areaIndex)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.IllegalConquestPointTokenArea(planet, areaIndex, RuleId.REGR_BG_110));
        }
        int index = (int) state.conquestPointTokens().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .count();
        return new Decider.DecideOutcome.Decided(List.of(new Event.ConquestPointTokenPlaced(
                player, new ConquestPointTokenId(player, index), planet, areaIndex)));
    }

    /**
     * (Inspiring Leadership, BW11) "Immediately select and execute one of your unused Stage II
     * Leadership cards": {@code resolution} must be an {@code ExecuteLeadershipCardChoice} naming a
     * Stage II card of {@code player}'s own faction that he has not chosen ({@code LEAD-BW-010}) and
     * that the engine offers ({@code LeadershipCardOfferingQuery.isOffered}). The card is recorded
     * as his ({@code Event.UnusedLeadershipCardExecuted}) and then resolves exactly as it would
     * have at a Choose Leadership Cards reveal ({@link #resolveEffect}), with one difference: an
     * Event card commits all of its choices up front, so the board placement a reveal would leave
     * to a later command — the hero ({@code HERO-BW-020}), Cerebrate Doggath's token ({@code
     * INST-BW-010}), Tactical Mastery's tokens — rides on {@code resolution.placements()} and is
     * validated here by the very same rules those commands apply ({@link #decidePlaceHero}, {@code
     * SetupDecider#decidePlaceInstallation}, {@link #placeConquestPointToken}). A hero or token
     * with nowhere legal to go is spent, not refused (D2), and then takes no placement.
     */
    static Decider.DecideOutcome resolveUnusedStageIICard(
            GameState state, Catalog catalog, PlayerId player, EventCardId eventCard,
            EventCardResolution resolution) {
        Decider.DecideOutcome illegal = new Decider.DecideOutcome.Refused(
                new Rejection.IllegalEventCardResolution(eventCard, RuleId.REGR_BG_140));
        if (!(resolution instanceof EventCardResolution.ExecuteLeadershipCardChoice choice)) {
            return illegal;
        }
        LeadershipCardId cardId = choice.card();
        LeadershipCardDef def = catalog.leadershipCards().get(cardId);
        Player holder = state.players().get(player);
        if (def == null || cardId.stage() != Stage.II || def.faction() != holder.faction()
                || holder.chosenLeadershipCards().contains(cardId) || !LeadershipCardOfferingQuery.isOffered(state, def)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongLeadershipCardFactionOrStage(
                    player, cardId, RuleId.LEAD_BW_010));
        }

        List<Event> events = new ArrayList<>();
        Event executed = new Event.UnusedLeadershipCardExecuted(player, eventCard, cardId, def.keepInPlayArea());
        events.add(executed);
        GameState working = Applier.apply(state, executed);
        PVector<EventCardResolution.ExecuteLeadershipCardChoice.Placement> placements = choice.placements();
        LeadershipCardEffect effect = def.effects().get(0);

        if (effect instanceof LeadershipCardEffect.GrantsHero grant) {
            List<Event> opened = resolveGrantsHero(working, catalog, player, cardId, grant);
            events.addAll(opened);
            if (opened.get(0) instanceof Event.HeroPlacementImpossible) {
                return placements.isEmpty() ? new Decider.DecideOutcome.Decided(events) : illegal;
            }
            if (placements.size() != 1) {
                return illegal;
            }
            var placement = placements.get(0);
            return withFollowUp(events, decidePlaceHero(Applier.applyAll(working, opened), catalog, new Command.PlaceHero(
                    player, cardId, placement.planet(), placement.areaIndex(), placement.destroyedForFigure())));
        }
        if (effect instanceof LeadershipCardEffect.PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay grant) {
            if (!LeadershipChoiceQuery.hasLegalInstallationArea(working, catalog, player, grant.installation())) {
                return placements.isEmpty() ? new Decider.DecideOutcome.Decided(events) : illegal;
            }
            if (placements.size() != 1 || placements.get(0).destroyedForFigure().isPresent()) {
                return illegal;
            }
            Event pending = new Event.InstallationDecisionPending(player, grant.installation());
            events.add(pending);
            var placement = placements.get(0);
            return withFollowUp(events, SetupDecider.decidePlaceInstallation(Applier.apply(working, pending), catalog,
                    new Command.PlaceInstallation(player, placement.planet(), placement.areaIndex())));
        }
        if (effect instanceof LeadershipCardEffect.PlacesConquestPointTokensAtResolution) {
            int owed = LeadershipChoiceQuery.conquestPointTokensOwed(working, catalog, player);
            if (placements.size() != owed) {
                return illegal;
            }
            if (owed == 0) {
                return new Decider.DecideOutcome.Decided(events);
            }
            Event pending = new Event.ConquestPointTokenPlacementPending(player, cardId, owed);
            events.add(pending);
            working = Applier.apply(working, pending);
            for (var placement : placements) {
                if (placement.destroyedForFigure().isPresent()) {
                    return illegal;
                }
                Decider.DecideOutcome placed =
                        placeConquestPointToken(working, catalog, player, placement.planet(), placement.areaIndex());
                if (placed instanceof Decider.DecideOutcome.Refused) {
                    return placed;
                }
                List<Event> placedEvents = ((Decider.DecideOutcome.Decided) placed).events();
                events.addAll(placedEvents);
                working = Applier.applyAll(working, placedEvents);
            }
            return new Decider.DecideOutcome.Decided(events);
        }
        if (!placements.isEmpty()) {
            return illegal;
        }
        events.addAll(resolveEffect(working, catalog, player, cardId, def, Optional.empty()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /** {@code events} followed by {@code followUp}'s own, or {@code followUp}'s refusal unchanged. */
    private static Decider.DecideOutcome withFollowUp(List<Event> events, Decider.DecideOutcome followUp) {
        if (followUp instanceof Decider.DecideOutcome.Decided decided) {
            List<Event> all = new ArrayList<>(events);
            all.addAll(decided.events());
            return new Decider.DecideOutcome.Decided(all);
        }
        return followUp;
    }

    /**
     * (Covert Operations, Conclave Fleet — D11) {@code command.player()} builds {@code
     * command.unit()} — the same {@code Frame.BuildFrame}/{@code BuildStep.UNITS}/build-limit/
     * friendly-base/payment preconditions {@code BuildDecider.decideBuildUnit}'s own ordinary
     * (non-tech-required) path uses — routed onto {@code command.card()} instead of an area,
     * skipping {@code BLD-BG-110}'s area-unit-limit check entirely (there's no area).
     */
    static Decider.DecideOutcome decideBuildUnitOntoLeadershipCard(
            GameState state, Catalog catalog, Command.BuildUnitOntoLeadershipCard command) {
        Optional<Rejection> precondition =
                BuildDecider.buildFramePrecondition(state, command.player(), command.order(), BuildStep.UNITS);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        Optional<Rejection> discountPrecondition = BuildDecider.discountPrecondition(state, catalog, frame, command.useSpecialDiscount());
        if (discountPrecondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(discountPrecondition.get());
        }
        if (!ConstructionQuery.unitTypeUnlocked(state, catalog, command.player(), command.unit())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitTypeNotUnlocked(command.unit(), RuleId.UNIT_BG_040));
        }
        Player player = state.players().get(command.player());
        int limit = ConstructionQuery.unitBuildLimit(state, catalog, player, SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet()));
        if (frame.unitsBuilt() + 1 > limit) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitBuildLimitExceeded(limit, RuleId.UNIT_BG_030));
        }
        if (!OrderPlacementQuery.hasFriendlyBase(state, command.player(), frame.planet())) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoFriendlyBase(frame.planet(), RuleId.BLD_BG_040));
        }
        if (!acceptsBuildRedirect(catalog, player, command.card(), command.unit())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.IllegalLeadershipCardBuildDestination(command.card(), RuleId.BLD_BG_110));
        }
        int unitComponentLimit = ComponentLimitQuery.unitComponentLimit(state, catalog, command.player(), command.unit());
        if (ComponentLimitQuery.unitsInPlay(state, command.player(), command.unit()) + 1 > unitComponentLimit) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitComponentLimitExceeded(
                    command.unit(), unitComponentLimit, RuleId.UNIT_BG_050));
        }
        Cost cost = UnitDefQuery.of(catalog, state.ruleset().broodWar(), command.unit()).cost();
        return switch (BuildDecider.classifyPayment(
                state, catalog, command.player(), command.payment(), cost, command.useSpecialDiscount())) {
            case BuildDecider.PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
            case BuildDecider.PaymentResult.Ok ok -> new Decider.DecideOutcome.Decided(List.of(
                    new Event.UnitBuiltOntoLeadershipCard(
                            command.order(),
                            new UnitId(command.player(), command.unit(),
                                    BuildDecider.nextUnitIndex(state, command.player(), command.unit())),
                            command.card(), frame.unitsBuilt() + 1, ok.payments(), command.useSpecialDiscount(),
                            ok.tokensSpent())));
        };
    }

    private static boolean acceptsBuildRedirect(
            Catalog catalog, Player player, LeadershipCardId card, UnitDefId unit) {
        if (!player.chosenLeadershipCards().contains(card) || !player.leadershipCardsInPlayArea().contains(card)) {
            return false;
        }
        LeadershipCardDef def = catalog.leadershipCards().get(card);
        if (def == null || def.effects().isEmpty()) {
            return false;
        }
        return switch (def.effects().get(0)) {
            case LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal ignored -> true;
            case LeadershipCardEffect.HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard grant ->
                    grant.unitType().equals(unit);
            default -> false;
        };
    }

    private static Optional<LeadershipCardId> coveringCard(
            GameState state, Catalog catalog, PlayerId player, PSet<UnitId> units,
            Class<? extends LeadershipCardEffect> effectType) {
        if (units.isEmpty()) {
            return Optional.empty();
        }
        Player p = state.players().get(player);
        if (p == null) {
            return Optional.empty();
        }
        for (LeadershipCardId cardId : p.chosenLeadershipCards()) {
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def == null || def.effects().isEmpty() || !effectType.isInstance(def.effects().get(0))) {
                continue;
            }
            Set<UnitId> held = UnitLocationQuery.unitsHeldOnCard(state, player, cardId);
            if (held.containsAll(units)) {
                return Optional.of(cardId);
            }
        }
        return Optional.empty();
    }

    private static boolean hasOwnBaseInArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        for (Base base : state.bases().values()) {
            if (base.id().owner().equals(player) && base.planet().equals(planet) && base.areaIndex() == areaIndex) {
                return true;
            }
        }
        return false;
    }



    /**
     * ({@code HERO-BW-020}/{@code 050}, Timo's ruling of 2026-10-03) the supply-and-room half of
     * gaining a hero, shared by {@link #decidePlaceHero} and {@link #decideRespawnHero}: {@code
     * LeadershipChoiceQuery#heroGainFit}'s verdict, as the rejection each failure has always had.
     */
    private static Optional<Rejection> heroGainRejection(
            GameState state, Catalog catalog, PlayerId player, UnitDefId figure, PlanetId planet, int areaIndex,
            Optional<UnitId> destroyed, LeadershipCardId card) {
        return switch (LeadershipChoiceQuery.heroGainFit(state, catalog, player, figure, planet, areaIndex, destroyed)) {
            case FITS -> Optional.empty();
            case AREA_FULL -> areaUnitLimitRejection(state, catalog, player, planet, areaIndex, 1)
                    .or(() -> Optional.of(new Rejection.AreaUnitLimitExceeded(planet, areaIndex,
                            catalog.planets().get(new PlanetDefId(planet.name())).unitLimitPerArea().get(areaIndex),
                            RuleId.MOB_BG_030)));
            case NO_UNBUILT_FIGURE -> Optional.of(new Rejection.UnitComponentLimitExceeded(
                    figure, ComponentLimitQuery.unitComponentLimit(state, catalog, player, figure), RuleId.HERO_BW_050));
            case ILLEGAL_DESTROY -> Optional.of(new Rejection.IllegalLeadershipCardResolution(card, RuleId.HERO_BW_050));
        };
    }
    /**
     * The destination legality {@link #decideMoveUnitsFromLeadershipCard} shares with {@code
     * MobilizeDecider.decideDestination}, applied to the whole held set at once: every unit must be
     * permitted by the area's {@code UNIT-BW-015} restriction and the area must not be Maelstrom
     * blocked. An enemy area is legal only if {@code player} has not entered a different one this
     * order ({@code MOB-BG-060}). One holding an enemy unit is an attack, legal only if his own units
     * there plus the arrivals stay within the printed limit plus {@code
     * ConstructionQuery.attackerUnitLimitBonus} ({@code MOB-BG-090}); any other area takes the
     * ordinary per-area limit.
     */
    private static Optional<Rejection> covertOperationsDestinationRejection(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, PSet<UnitId> movedThisOrder,
            int areaIndex, Set<UnitId> units) {
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
        if (areaIndex < 0 || areaIndex >= planetDef.areaCount()) {
            return Optional.of(new Rejection.AreaIndexOutOfRange(planet, areaIndex, RuleId.MOB_BG_030));
        }
        for (UnitId unit : units) {
            UnitType unitType = catalog.units().get(unit.type()).type();
            if (!AreaRestrictionQuery.permitsUnit(planetDef.areas().get(areaIndex), unitType)) {
                return Optional.of(new Rejection.AreaRestrictsUnitType(planet, areaIndex, RuleId.UNIT_BW_015));
            }
        }
        if (VariantQuery.isHeldByTeammate(state, player, planet, areaIndex)) {
            return Optional.of(new Rejection.AreaHeldByTeammate(planet, areaIndex, RuleId.VAR_BG_080));
        }
        Optional<Rejection> blocked = MobilizeDecider.maelstromRejection(
                state, catalog, MobilizeDecider.maelstromBlockers(state), planet, areaIndex, RuleId.MOB_BG_030);
        if (blocked.isPresent()) {
            return blocked;
        }
        if (ConstructionQuery.isSecondEnemyArea(state, player, planet, movedThisOrder, areaIndex)) {
            return Optional.of(new Rejection.SecondEnemyAreaThisOrder(planet, areaIndex, RuleId.MOB_BG_060));
        }
        if (!ConstructionQuery.hasEnemyUnitInArea(state, player, planet, areaIndex)) {
            return areaUnitLimitRejection(state, catalog, player, planet, areaIndex, units.size());
        }
        int limit = planetDef.unitLimitPerArea().get(areaIndex)
                + ConstructionQuery.attackerUnitLimitBonus(state, catalog, player);
        // The held units are off the board, so excluding any one of them excludes nothing.
        int projected = ConstructionQuery.effectiveOwnUnitCountInAreaExcluding(
                state, catalog, player, planet, areaIndex, units.iterator().next()) + units.size();
        if (projected > limit) {
            return Optional.of(new Rejection.AreaUnitLimitExceeded(planet, areaIndex, limit, RuleId.MOB_BG_090));
        }
        return Optional.empty();
    }

    private static Optional<Rejection> areaUnitLimitRejection(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int areaIndex, int incoming) {
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
        if (areaIndex < 0 || areaIndex >= planetDef.areaCount()) {
            return Optional.of(new Rejection.AreaIndexOutOfRange(planet, areaIndex, RuleId.MOB_BG_030));
        }
        int limit = planetDef.unitLimitPerArea().get(areaIndex);
        int projected = ConstructionQuery.effectiveUnitCountInArea(state, catalog, player, planet, areaIndex) + incoming;
        if (projected > limit) {
            return Optional.of(new Rejection.AreaUnitLimitExceeded(planet, areaIndex, limit, RuleId.MOB_BG_030));
        }
        return Optional.empty();
    }
}
