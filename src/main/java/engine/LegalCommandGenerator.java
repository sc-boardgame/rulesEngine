package engine;

import engine.catalog.Ability;
import engine.catalog.AbilityTiming;
import engine.catalog.BuildingDefId;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.Cost;
import engine.catalog.DesperateAlliance;
import engine.catalog.ResourceCardDef;
import engine.catalog.EventCardDef;
import engine.catalog.EventCardEffect;
import engine.catalog.Faction;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.ModuleDefId;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.ResourceType;
import engine.catalog.Stage;
import engine.catalog.TechRequiredUnitUnlock;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDefId;
import engine.catalog.UnitGiftOption;
import engine.command.CollateralDamageChoice;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.query.CombatCardQuery;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.EventCardTurnQuery;
import engine.query.GalaxyPlacementQuery;
import engine.query.HeroRetaliationQuery;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.ResourcePaymentQuery;
import engine.query.ResourcePaymentQuery.PaymentOutcome;
import engine.query.ScenarioQuery;
import engine.query.SetupQuery;
import engine.query.SpecialOrderQuery;
import engine.query.TerranLeadershipQuery;
import engine.query.UnitDefQuery;
import engine.query.UnitGiftQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.state.AdaptiveStrategyDraw;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildStep;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.Depletion;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GuardTokenId;
import engine.state.HeroRetaliationTarget;
import engine.state.NavigationRoute;
import engine.state.Planet;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingBattleDecision;
import engine.state.PlanetId;
import engine.state.ResearchStep;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Skirmish;
import engine.state.SpecialResearchCapability;
import engine.state.TriggeredCollateralDamage;
import engine.state.TriggeredSplash;
import engine.catalog.Side;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.Unit;
import engine.state.ScenarioItem;
import engine.state.UnitId;
import engine.state.UnitLocation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code Engine.legalCommands}'s implementation (docs/architecture.md §3). Enumerates every
 * candidate command shape and offers only those {@code decide} would accept—same predicates,
 * so the two never drift apart.
 *
 * <p>Construction commands ({@code BuildWorkers}, etc.) are an exception: each carries a
 * {@code payment} map (unbounded resource-card assignment). Rather than enumerate that space,
 * this offers one canonical payment per candidate via {@link #canonicalPayment} (permanent
 * resources first). Clients compose other payments directly and submit them to {@code
 * Engine.reduce}, which validates independently.
 *
 * <p>Force mining ({@code RES-BG-070}…{@code RES-BG-100}) is treated as a last-resort fallback
 * to {@link #canonicalPayment}—offered only when no normal payment is available. See the
 * relevant method comments for implementation details.
 */
final class LegalCommandGenerator {

    private final Catalog catalog;

    LegalCommandGenerator(Catalog catalog) {
        this.catalog = catalog;
    }

    List<Command> generate(GameState state, PlayerId player) {
        List<Command> legal = new ArrayList<>();
        legal.addAll(legalChooseFactions(state, player));
        legal.addAll(legalChooseLeadershipCards(state, player));
        legal.addAll(legalUseSubtlePlanning(state, player));
        legal.addAll(legalPlacePlanets(state, player));
        legal.addAll(legalPlaceBases(state, player));
        legal.addAll(legalDeclineBasePlacements(state, player));
        legal.addAll(legalPlaceZAxisRoutes(state, player));
        legal.addAll(legalPlaceStartingForces(state, player));
        legal.addAll(legalPlaceInstallations(state, player));
        legal.addAll(legalPlaceOrders(state, player));
        legal.addAll(legalUseDefendOrder(state, player));
        legal.addAll(legalMoveUnitsForDefend(state, player));
        legal.addAll(legalTransportUnitsForDefend(state, player));
        legal.addAll(legalPassDefendMoveUnits(state, player));
        legal.addAll(legalUseGuardToken(state, player));
        legal.addAll(legalUseHeroStartOfBattleAbility(state, player));
        legal.addAll(legalRevealOrders(state, player));
        legal.addAll(legalDeclineOrderRevealReactions(state, player));
        legal.addAll(legalUseMaelstromReaction(state, player));
        legal.addAll(legalExecuteOrders(state, player));
        legal.addAll(legalTakeEventCardOptions(state, player));
        legal.addAll(legalPassBuildSteps(state, player));
        legal.addAll(legalBuildWorkers(state, player));
        legal.addAll(legalBuildTransport(state, player));
        legal.addAll(legalBuildFreeWorker(state, player));
        legal.addAll(legalBuildFreeTransport(state, player));
        legal.addAll(legalBuildUnit(state, player));
        legal.addAll(legalBuildBase(state, player));
        legal.addAll(legalPurchaseBuildingOrModule(state, player));
        legal.addAll(legalPassResearchSteps(state, player));
        legal.addAll(legalDrawResearchCombatCards(state, player));
        legal.addAll(legalPurchaseTechnology(state, player));
        legal.addAll(legalChooseSpecialResearchCapability(state, player));
        legal.addAll(legalMoveUnits(state, player));
        legal.addAll(legalTransportUnits(state, player));
        legal.addAll(legalLiftBases(state, player));
        legal.addAll(legalUseRecall(state, player));
        legal.addAll(legalPickUpScenarioItems(state, player));
        legal.addAll(legalChooseScenarioEventCards(state, player));
        legal.addAll(legalRepairBunkers(state, player));
        legal.addAll(legalPassMobilizeSteps(state, player));
        legal.addAll(legalUseStartOfBattleAbilities(state, player));
        legal.addAll(legalChooseStartOfBattleForcedDestroyTargets(state, player));
        legal.addAll(legalUseConsume(state, player));
        legal.addAll(legalUseEventCardStartOfBattleAbility(state, player));
        legal.addAll(legalUseRetreatEventCard(state, player));
        legal.addAll(legalPassStartOfBattleAbilities(state, player));
        legal.addAll(legalPairSkirmishes(state, player));
        legal.addAll(legalUnpairSkirmishes(state, player));
        legal.addAll(legalConfirmArrangements(state, player));
        legal.addAll(legalAssignSupport(state, player));
        legal.addAll(legalUnassignSupport(state, player));
        legal.addAll(legalConfirmSupport(state, player));
        legal.addAll(legalUseDefensiveModule(state, player));
        legal.addAll(legalPlaceStandardCards(state, player));
        legal.addAll(legalPlaceReinforcementCards(state, player));
        legal.addAll(legalPlaceCombatCardFromDeck(state, player));
        legal.addAll(legalUseAdaptiveStrategy(state, player));
        legal.addAll(legalChooseAdaptiveStrategyCard(state, player));
        legal.addAll(legalUnplaceCombatCards(state, player));
        legal.addAll(legalConfirmCardPlacement(state, player));
        legal.addAll(legalResolveSkirmishes(state, player));
        legal.addAll(legalChooseSkirmishTargets(state, player));
        legal.addAll(legalChooseEndOfDestroyUnitsCasualties(state, player));
        legal.addAll(legalChooseCollateralDamageTargets(state, player));
        legal.addAll(legalChooseForcedDestroyTargets(state, player));
        legal.addAll(legalWithdrawCloakedUnits(state, player));
        legal.addAll(legalDeclineCloakWithdrawals(state, player));
        legal.addAll(legalUseRecharges(state, player));
        legal.addAll(legalDeclineRecharges(state, player));
        legal.addAll(legalRetreats(state, player));
        legal.addAll(legalDestroyExcessUnits(state, player));
        legal.addAll(legalUseInfestCommandCenterSwaps(state, player));
        legal.addAll(legalDeclineInfestCommandCenterSwaps(state, player));
        legal.addAll(legalChooseSplashCasualties(state, player));
        legal.addAll(legalDestroyUnits(state, player));
        legal.addAll(legalDestroyBases(state, player));
        legal.addAll(legalDestroyTransports(state, player));
        legal.addAll(legalPlayEventCards(state, player));
        legal.addAll(legalDeclineEventCards(state, player));
        legal.addAll(legalResolveDrawnEventCard(state, player));
        legal.addAll(legalDiscardCombatCards(state, player));
        legal.addAll(legalChooseRegroupingResourceTokens(state, player));
        legal.addAll(legalUndepleteResourceCards(state, player));
        legal.addAll(legalUseWarpGateRelocation(state, player));
        legal.addAll(legalDeclineWarpGateRelocation(state, player));
        legal.addAll(legalPlaceHero(state, player));
        legal.addAll(legalPlaceFreeLeadershipUnits(state, player));
        legal.addAll(legalChoosePsiDisruptorPlanets(state, player));
        legal.addAll(legalRetreatsFromPsiDisruptor(state, player));
        legal.addAll(legalRespawnHero(state, player));
        legal.addAll(legalDeclineHeroRespawn(state, player));
        legal.addAll(legalResearchFreeHeroTechnology(state, player));
        legal.addAll(legalDeclineFreeHeroTechnology(state, player));
        legal.addAll(legalSearchCombatDeck(state, player));
        legal.addAll(legalPlaceConquestPointTokens(state, player));
        legal.addAll(legalUseReturnToAiur(state, player));
        legal.addAll(legalUseUltimateSacrifice(state, player));
        legal.addAll(legalDeclineBonusOrderPlacement(state, player));
        legal.addAll(legalChooseHeroRetaliationTargets(state, player));
        legal.addAll(legalDeclineHeroRetaliation(state, player));
        legal.addAll(legalMoveUnitsFromLeadershipCard(state, player));
        legal.addAll(legalUseConclaveFleetReaction(state, player));
        legal.addAll(legalBuildUnitOntoLeadershipCard(state, player));
        legal.addAll(legalUseIndustrialStrategy(state, player));
        legal.addAll(legalUseProgressiveStrategy(state, player));
        legal.addAll(legalUseSpecializedStrategy(state, player));
        legal.addAll(legalDeclineStrategyChoice(state, player));
        legal.addAll(legalUsePreemptiveAction(state, player));
        legal.addAll(legalDeclinePreemptiveAction(state, player));
        legal.addAll(legalUseUnexpectedAction(state, player));
        legal.addAll(legalDeclineUnexpectedAction(state, player));
        legal.addAll(legalRotateOrderStack(state, player));
        legal.addAll(legalDeclineOrderStackRotation(state, player));
        legal.addAll(legalUseDoubleTime(state, player));
        legal.addAll(legalUseDesperateMeasures(state, player));
        legal.addAll(legalExecuteOrdersRemovingToken(state, player));
        legal.addAll(legalTakeOwedResourceTokens(state, player));
        return legal;
    }

    /** {@code RuleId.SCEN_BW_410}: every way to take four of the six. */
    private List<Command> legalChooseScenarioEventCards(GameState state, PlayerId player) {
        if (!ScenarioQuery.owesEventCardChoice(state, player)) {
            return List.of();
        }
        return combinations(ScenarioQuery.eventCardChoices(state, catalog, player), DesperateAlliance.EVENT_CARDS_TAKEN)
                .stream()
                .<Command>map(cards -> new Command.ChooseScenarioEventCards(player, new LinkedHashSet<>(cards)))
                .toList();
    }

    /** {@code RuleId.SCEN_BW_440}: every Bunker, with every way to pay for it. */
    private List<Command> legalRepairBunkers(GameState state, PlayerId player) {
        if (state.flow().stack().isEmpty()
                || !(state.flow().stack().get(0) instanceof Frame.ResearchFrame frame)
                || !frame.order().owner().equals(player)) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (CardId card : ScenarioQuery.repairableBunkers(state, catalog, player)) {
            for (Payment payment : paymentOptions(state, player, DesperateAlliance.BUNKER_REPAIR_COST)) {
                Command candidate = new Command.RepairBunker(player, frame.order(), card, payment);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    private List<Command> legalChooseFactions(GameState state, PlayerId player) {
        List<Command> legal = new ArrayList<>();
        for (Faction faction : Faction.values()) {
            Command candidate = new Command.ChooseFaction(player, faction);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * (Subtle Planning) Tried only for {@code player}'s own active Subtle Planning card; {@code
     * Decider.decide} checks the open Regrouping roster and that he hasn't committed yet.
     */
    private List<Command> legalUseSubtlePlanning(GameState state, PlayerId player) {
        Optional<EventCardId> active = EventCardTurnQuery.heldInPlayAreaCardWithEffect(
                state, catalog, player, EventCardEffect.DefersOwnLeadershipChoiceUntilOthersReveal.class);
        if (active.isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.UseSubtlePlanning(player, active.get());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * {@code RuleId.LEAD_BW_020}: tries every catalog {@code LeadershipCardId} against {@code
     * player} — a real {@code Decider.decide} call already narrows this to his own faction, the
     * roster's current stage, and {@code LeadershipCardOfferingQuery.isOffered}, so no separate
     * pre-filter is needed here.
     */
    private List<Command> legalChooseLeadershipCards(GameState state, PlayerId player) {
        List<Command> legal = new ArrayList<>();
        for (Map.Entry<LeadershipCardId, LeadershipCardDef> entry : catalog.leadershipCards().entrySet()) {
            LeadershipCardId cardId = entry.getKey();
            List<Command> candidates = new ArrayList<>();
            candidates.add(new Command.ChooseLeadershipCard(player, cardId));
            for (LeadershipCardResolution resolution : leadershipResolutionCandidates(state, player, entry.getValue())) {
                candidates.add(new Command.ChooseLeadershipCard(player, cardId, Optional.of(resolution)));
            }
            for (Command candidate : candidates) {
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * (BW11, the Zerg Stage III cards) representative commit-time resolutions for a card whose
     * printed text asks its holder to choose a target — one per placed planet for a planet choice
     * (Subtle Influence, Teeming Spawn), and for The Swarm Flies the "destroy as many as allowed"
     * set (the first opposing transport on each route, in id order) beside the bare no-resolution
     * command that destroys nothing. Not every legal target set is enumerated, exactly as {@link
     * #canonicalPayment} offers one payment rather than every assignment; {@code decide} still
     * filters each candidate. (Storage Facilities, {@code RuleId.RES_BW_105}) every split of the
     * mandatory game-start tokens between the two types. Empty for every other card.
     */
    private List<LeadershipCardResolution> leadershipResolutionCandidates(
            GameState state, PlayerId player, LeadershipCardDef def) {
        if (def.effects().isEmpty()) {
            return List.of();
        }
        return switch (def.effects().get(0)) {
            case LeadershipCardEffect.ExecutesBuildOrderOnAnyPlanetThenRetrievesWorkers ignored ->
                    planetChoices(state);
            case LeadershipCardEffect.CapsOpponentOrdersOnChosenPlanetNextPlanningPhase ignored ->
                    planetChoices(state);
            case LeadershipCardEffect.DestroysUpToOneEnemyTransportPerRoute ignored -> {
                Map<RouteId, TransportId> firstPerRoute = new LinkedHashMap<>();
                state.transports().values().stream()
                        .filter(transport -> !transport.id().owner().equals(player))
                        .sorted(Comparator.comparing((Transport transport) -> transport.id().owner().leader())
                                .thenComparingInt(transport -> transport.id().index()))
                        .forEach(transport -> firstPerRoute.putIfAbsent(transport.route(), transport.id()));
                yield firstPerRoute.isEmpty()
                        ? List.of()
                        : List.of(new LeadershipCardResolution.DestroysTransports(
                                HashTreePSet.from(firstPerRoute.values())));
            }
            case LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase grant ->
                    resourceTokenSplits(grant.atGameStart());
            default -> List.of();
        };
    }

    /** Every way to take exactly {@code total} resource tokens, from all mineral to all gas. */
    private static List<LeadershipCardResolution> resourceTokenSplits(int total) {
        return tokenSplits(total).stream()
                .<LeadershipCardResolution>map(LeadershipCardResolution.GrantsResourceTokensChoice::new)
                .toList();
    }

    /** Every way to divide {@code total} resource tokens between minerals and gas. */
    private static List<Map<ResourceType, Integer>> tokenSplits(int total) {
        List<Map<ResourceType, Integer>> splits = new ArrayList<>();
        for (int gas = 0; gas <= total; gas++) {
            Map<ResourceType, Integer> tokens = new EnumMap<>(ResourceType.class);
            if (gas < total) {
                tokens.put(ResourceType.MINERAL, total - gas);
            }
            if (gas > 0) {
                tokens.put(ResourceType.GAS, gas);
            }
            splits.add(Collections.unmodifiableMap(tokens));
        }
        return splits;
    }

    private static List<LeadershipCardResolution> planetChoices(GameState state) {
        return GalaxyPlacementQuery.placedPlanets(state).stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .<LeadershipCardResolution>map(LeadershipCardResolution.ChoosesPlanet::new)
                .toList();
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code 040}/{@code 050}/{@code 070}: tries every planet in hand
     * when {@code player} is currently the placer. First placement uses no-attachment shape;
     * later placements try all attachment combinations.
     */
    private List<Command> legalPlacePlanets(GameState state, PlayerId player) {
        if (SetupQuery.currentPlanetPlacer(state).filter(player::equals).isEmpty()) {
            return List.of();
        }
        List<PlanetId> hand = state.planets().values().stream()
                .filter(p -> p.inPlayerHand().equals(Optional.of(player)))
                .map(Planet::id)
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();
        List<PlanetId> placed = GalaxyPlacementQuery.placedPlanets(state).stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (PlanetId candidate : hand) {
            if (placed.isEmpty()) {
                Command command = new Command.PlacePlanet(player, candidate, Optional.empty());
                if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                    legal.add(command);
                }
                continue;
            }
            for (PlanetId existing : placed) {
                for (Side existingPlanetPrintedSide : Side.values()) {
                    for (Side newPlanetPrintedSide : Side.values()) {
                        Command command = new Command.PlacePlanet(player, candidate, Optional.of(
                                new Command.PlacePlanet.Attachment(existing, existingPlanetPrintedSide, newPlanetPrintedSide)));
                        if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                            legal.add(command);
                        }
                    }
                }
            }
        }
        return legal;
    }

    /** {@code RuleId.GAL_BG_030}/{@code 040}/{@code 080}: every area of the pending planet is tried, when {@code player} currently owes a base decision. */
    private List<Command> legalPlaceBases(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)
                || setupFrame.pendingBaseDecision().isEmpty()
                || !setupFrame.pendingBaseDecision().get().player().equals(player)) {
            return List.of();
        }
        PlanetId planet = setupFrame.pendingBaseDecision().get().planet();
        PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
        List<Command> legal = new ArrayList<>();
        for (int area = 0; area < def.areaCount(); area++) {
            Command command = new Command.PlaceBase(player, planet, area);
            if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                legal.add(command);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.INST_BW_010}…{@code 050} (The Overmind, Warp Gate, BW4.4): while {@code player}
     * currently owes a {@code pendingInstallationDecision} — on the {@code Frame.SetupFrame}, or on
     * the {@code Frame.RegroupingFrame} for a card resolved mid-game (Cerebrate Doggath, BW10.9) —
     * tries every area of every placed planet. Unlike {@link #legalPlaceBases}, "any friendly area"
     * isn't scoped to one particular planet.
     */
    private List<Command> legalPlaceInstallations(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        Optional<Frame.PendingInstallationDecision> pending = stack.isEmpty() ? Optional.empty()
                : switch (stack.get(0)) {
                    case Frame.SetupFrame setupFrame -> setupFrame.pendingInstallationDecision();
                    case Frame.RegroupingFrame regroupingFrame -> regroupingFrame.pendingInstallationDecision();
                    default -> Optional.empty();
                };
        if (pending.isEmpty() || !pending.get().player().equals(player)) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (PlanetId planet : GalaxyPlacementQuery.placedPlanets(state)) {
            PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
            for (int area = 0; area < def.areaCount(); area++) {
                Command candidate = new Command.PlaceInstallation(player, planet, area);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /** {@code RuleId.GAL_BG_030}/{@code 040}: tried unconditionally; {@code decide} refuses it outside round 1 or with nothing pending. */
    private List<Command> legalDeclineBasePlacements(GameState state, PlayerId player) {
        Command command = new Command.DeclineBasePlacement(player);
        return Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided ? List.of(command) : List.of();
    }

    /**
     * {@code RuleId.GAL_BG_100}/{@code 110}: only tried when {@code player} is currently {@code
     * SetupQuery.currentZAxisRoutePlacer}. Every ordered pair of distinct placed planets, crossed
     * with every printed side of each, is tried — a small, fully enumerable space (like {@code
     * legalPlacePlanets}), unlike a construction command's own payment fields.
     */
    private List<Command> legalPlaceZAxisRoutes(GameState state, PlayerId player) {
        if (SetupQuery.currentZAxisRoutePlacer(state).filter(player::equals).isEmpty()) {
            return List.of();
        }
        List<PlanetId> placed = GalaxyPlacementQuery.placedPlanets(state).stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (PlanetId majorPlanet : placed) {
            for (Side majorSide : Side.values()) {
                for (PlanetId minorPlanet : placed) {
                    if (minorPlanet.equals(majorPlanet)) {
                        continue;
                    }
                    for (Side minorSide : Side.values()) {
                        Command command = new Command.PlaceZAxisRoute(
                                player,
                                new RouteEndpoint(majorPlanet, majorSide),
                                new RouteEndpoint(minorPlanet, minorSide));
                        if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                            legal.add(command);
                        }
                    }
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.GAL_BG_140}/{@code 160}: only tried when {@code player} is currently {@code
     * SetupQuery.currentStartingForcesPlacer}. Every navigation route connected to the planet
     * holding his base, crossed with every area-index assignment for his faction's starting-unit
     * roster (a small, fully enumerable cross product, like {@code legalPlacePlanets}/{@code
     * legalPlaceZAxisRoutes}'s own small enumerable spaces, unlike a construction command's own
     * payment fields), is tried.
     */
    private List<Command> legalPlaceStartingForces(GameState state, PlayerId player) {
        if (SetupQuery.currentStartingForcesPlacer(state).filter(player::equals).isEmpty()) {
            return List.of();
        }
        Player p = state.players().get(player);
        // GAL_BW_145: NOT `FactionSheetQuery...startingUnits()`. Under Brood War that is
        // structurally empty (the roster moved onto the chosen Stage I Leadership card), so
        // reading it here enumerated placements for a zero-unit roster and offered nothing —
        // the reported "no player has any legal commands" dead end in PLACE_STARTING_FORCES.
        // `SetupQuery.startingRosterFor` is the same resolver `SetupDecider` rules with.
        Optional<SetupQuery.StartingRoster> startingRoster = SetupQuery.startingRosterFor(state, catalog, p);
        if (startingRoster.isEmpty()) {
            return List.of();
        }
        PVector<UnitDefId> roster = startingRoster.get().units();
        Optional<PlanetId> basePlanet = SetupQuery.startingForcesPlanet(state, player);
        if (basePlanet.isEmpty()) {
            return List.of();
        }
        PlanetDef def = catalog.planets().get(new PlanetDefId(basePlanet.get().name()));
        List<Optional<RouteId>> connectedRoutes = !SetupQuery.startingForcesHaveTransport(state)
                ? List.of(Optional.empty())
                : state.routes().keySet().stream()
                        .filter(route -> ConstructionQuery.routeConnectsToPlanet(state, route, basePlanet.get()))
                        .sorted(Comparator.comparingInt(RouteId::index))
                        .map(Optional::of)
                        .toList();

        List<Command> legal = new ArrayList<>();
        for (Optional<RouteId> route : connectedRoutes) {
            for (List<Integer> areaIndexes : areaIndexCombinations(roster.size(), def.areaCount())) {
                Command command = new Command.PlaceStartingForces(player, areaIndexes, route);
                if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                    legal.add(command);
                }
            }
        }
        return legal;
    }

    /** Every length-{@code size} list whose entries each range over {@code [0, areaCount)} — a small, fully enumerable space. */
    private static List<List<Integer>> areaIndexCombinations(int size, int areaCount) {
        List<List<Integer>> combinations = new ArrayList<>();
        combinations.add(List.of());
        for (int i = 0; i < size; i++) {
            List<List<Integer>> next = new ArrayList<>();
            for (List<Integer> partial : combinations) {
                for (int area = 0; area < areaCount; area++) {
                    List<Integer> extended = new ArrayList<>(partial);
                    extended.add(area);
                    next.add(extended);
                }
            }
            combinations = next;
        }
        return combinations;
    }

    private List<Command> legalPlaceOrders(GameState state, PlayerId player) {
        List<PlanetId> planets = state.planets().keySet().stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (OrderType type : OrderType.values()) {
            for (PlanetId planet : planets) {
                for (boolean special : List.of(false, true)) {
                    Command candidate = new Command.PlaceOrder(player, type, planet, special);
                    if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                        legal.add(candidate);
                    }
                }
            }
        }
        return legal;
    }

    /**
     * {@code DEF-BW-010}…{@code 040} (BW6): every {@code (planet, areaIndex)} combination is
     * tried — {@code decide} keeps only genuinely friendly destinations, mirroring {@link
     * #legalPlaceOrders}'s own "let decide filter" shape.
     */
    private List<Command> legalUseDefendOrder(GameState state, PlayerId player) {
        List<PlanetId> planets = state.planets().keySet().stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (PlanetId planet : planets) {
            PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
            for (int area = 0; area < planetDef.areaCount(); area++) {
                Command candidate = new Command.UseDefendOrder(player, planet, area);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * The open {@code Frame.DefendFrame}, if any, owned by {@code player} — {@code decide}'s own
     * {@code DefendDecider.currentDefendFrame} still vets the frame beneath it (a Planning turn or
     * Regrouping Step 8's Fortified Position, BW11) for every candidate built from it.
     */
    private Optional<Frame.DefendFrame> openDefendFrame(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.DefendFrame defendFrame)
                || !defendFrame.player().equals(player)) {
            return Optional.empty();
        }
        return Optional.of(defendFrame);
    }

    /**
     * {@code RuleId.DEF_BW_030}: every own unit on the open {@code Frame.DefendFrame}'s planet is
     * tried — mirrors {@link #legalMoveUnits}, minus a destination cross-product since the
     * destination is always the frame's own {@code areaIndex}.
     */
    private List<Command> legalMoveUnitsForDefend(GameState state, PlayerId player) {
        Optional<Frame.DefendFrame> frameOpt = openDefendFrame(state, player);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.DefendFrame frame = frameOpt.get();
        List<UnitId> ownUnitsOnPlanet = state.units().values().stream()
                .filter(unit -> UnitQuery.controllerOf(unit).equals(player) && UnitLocationQuery.isOnPlanet(unit, frame.planet()))
                .map(Unit::id)
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (UnitId unitId : ownUnitsOnPlanet) {
            Command candidate = new Command.MoveUnitForDefend(player, unitId);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.DEF_BW_030}: every connected route crossed with every own unit elsewhere is
     * tried — mirrors {@link #legalTransportUnits}, minus a destination cross-product.
     */
    private List<Command> legalTransportUnitsForDefend(GameState state, PlayerId player) {
        Optional<Frame.DefendFrame> frameOpt = openDefendFrame(state, player);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.DefendFrame frame = frameOpt.get();
        List<RouteId> candidateRoutes = state.routes().keySet().stream()
                .filter(routeId -> ConstructionQuery.routeConnectsToPlanet(state, routeId, frame.planet()))
                .sorted(Comparator.comparingInt(RouteId::index))
                .toList();
        List<UnitId> ownUnitsElsewhere = state.units().values().stream()
                .filter(unit -> UnitQuery.controllerOf(unit).equals(player)
                        && unit.inArea().filter(loc -> !loc.planet().equals(frame.planet())).isPresent())
                .map(Unit::id)
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (RouteId route : candidateRoutes) {
            for (UnitId unitId : ownUnitsElsewhere) {
                Command candidate = new Command.TransportUnitForDefend(player, unitId, route);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /** {@code RuleId.DEF_BW_040}: {@code player}'s own close-out, tried whenever a {@code Frame.DefendFrame} is open for him. */
    private List<Command> legalPassDefendMoveUnits(GameState state, PlayerId player) {
        if (openDefendFrame(state, player).isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.PassDefendMoveUnits(player);
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * {@code BTL-BW-035} (gap-fix — see {@code
     * docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md}): every guard token {@code
     * player} owns is tried — {@code decide} keeps only the one, if any, sitting in the open {@code
     * Frame.BattleFrame}'s own contested area, with {@code player} as its defender. Gated on {@code
     * Step 2 is still open} alone, via {@link #openBattleFrameAtStep} rather than {@link
     * #openAwaitedBattleFrame}: unlike every other Step-2 generator below, a guard token isn't one
     * of {@code BTL-BG-030}'s shared-slot abilities, so it's offered independent of whose turn
     * {@code frame.awaiting()} currently names.
     */
    private List<Command> legalUseGuardToken(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrameAtStep(state, BattleStep.START_OF_BATTLE_ABILITIES);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        List<GuardTokenId> owned = state.guardTokens().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparingInt(GuardTokenId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (GuardTokenId token : owned) {
            Command candidate = new Command.UseGuardToken(player, frame.order(), token);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code HERO-BW-030} (BW10.4): every hero unit {@code player} owns is tried — {@code decide}
     * keeps only the one, if any, currently in the open {@code Frame.BattleFrame}'s own contested
     * area whose own hero-granted abilities carry a Step-2 clause. Mirrors {@link
     * #legalUseGuardToken}'s own shape.
     */
    private List<Command> legalUseHeroStartOfBattleAbility(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openAwaitedBattleFrame(state, player, BattleStep.START_OF_BATTLE_ABILITIES);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        List<UnitId> heroes = state.units().values().stream()
                .filter(unit -> unit.id().owner().equals(player) && unit.heroFrom().isPresent())
                .map(Unit::id)
                .sorted(Comparator.comparingInt(UnitId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (UnitId hero : heroes) {
            Command candidate = new Command.UseHeroStartOfBattleAbility(player, frame.order(), hero);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    private List<Command> legalRevealOrders(GameState state, PlayerId player) {
        List<PlanetId> planets = state.planets().keySet().stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (PlanetId planet : planets) {
            Command candidate = new Command.RevealOrder(player, planet);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * (Decision D12) offers {@code Command.DeclineOrderRevealReaction} for {@code player} whenever
     * he's currently on the open {@code Frame.ExecutionFrame.pendingOrderRevealReactions} roster.
     */
    private List<Command> legalDeclineOrderRevealReactions(GameState state, PlayerId player) {
        Command candidate = new Command.DeclineOrderRevealReaction(player);
        if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
            return List.of(candidate);
        }
        return List.of();
    }

    /**
     * (Decisions D8/D12, BW9.14 Maelstrom) for {@code player}, still on the open {@code
     * Frame.ExecutionFrame.pendingOrderRevealReactions} roster, tries every {@code CardId} in his
     * own {@code Player.playAreaTechnologies} (deterministic index order) whose own ability is
     * {@code Ability.BlocksOpposingMobilizeIntoOwnUnitAreas} — a small, fully enumerable space, the
     * same shape {@link #legalUseConclaveFleetReaction} already uses for D12's other reaction.
     */
    private List<Command> legalUseMaelstromReaction(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame frame)
                || !frame.pendingOrderRevealReactions().contains(player)) {
            return List.of();
        }
        Player owner = state.players().get(player);
        List<CardId> owned = owner.playAreaTechnologies().stream().sorted(Comparator.comparingInt(CardId::index)).toList();

        List<Command> legal = new ArrayList<>();
        for (CardId card : owned) {
            if (!(catalog.cards().get(card) instanceof CardDef.TechnologyCard tech)
                    || !(tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect)
                    || effect.abilities().stream().noneMatch(a -> a instanceof Ability.BlocksOpposingMobilizeIntoOwnUnitAreas)) {
                continue;
            }
            Command candidate = new Command.UseMaelstromReaction(player, card);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D13, BW5.4) an {@code OrderType.STAR} candidate is tried
     * as the cross product of {@code starEffectiveType ∈ {BUILD, MOBILIZE, RESEARCH}} × {@code
     * starTreatAsSpecial ∈ {false, true}} (six candidates) instead of the single two-arg command
     * every other order type uses — same brute-force-and-filter house style as every other
     * enumerator in this file.
     */
    private static final List<OrderType> STAR_EFFECTIVE_TYPES =
            List.of(OrderType.BUILD, OrderType.MOBILIZE, OrderType.RESEARCH);

    private List<Command> legalExecuteOrders(GameState state, PlayerId player) {
        List<OrderId> candidateIds = state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparing(OrderId::type)
                        .thenComparing(OrderId::special)
                        .thenComparingInt(OrderId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (OrderId id : candidateIds) {
            if (id.type() == OrderType.STAR) {
                for (OrderType effectiveType : STAR_EFFECTIVE_TYPES) {
                    for (boolean treatAsSpecial : List.of(false, true)) {
                        Command candidate = new Command.ExecuteOrder(
                                player, id, Optional.of(effectiveType), treatAsSpecial);
                        if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                            legal.add(candidate);
                        }
                    }
                }
            } else {
                Command candidate = new Command.ExecuteOrder(player, id);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
                // BW11 (Deathblow): the armed "as if it were a special (gold) <type> order" option.
                Optional<OrderType> overrideType = LeadershipChoiceQuery.revealedOrderOverride(state, catalog, player)
                        .map(Map.Entry::getValue);
                if (overrideType.isPresent()) {
                    Command override = new Command.ExecuteOrder(player, id, overrideType, true);
                    if (Decider.decide(state, catalog, override) instanceof DecideOutcome.Decided) {
                        legal.add(override);
                    }
                }
            }
        }
        return legal;
    }

    /**
     * Every one of {@code player}'s own orders is tried as the Event-card option's named order
     * (deterministic {@code (type, special, index)} order, matching {@link #legalExecuteOrders});
     * {@code decide} accepts only the one currently revealed for {@code player}, if any.
     */
    private List<Command> legalTakeEventCardOptions(GameState state, PlayerId player) {
        List<OrderId> candidateIds = state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparing(OrderId::type)
                        .thenComparing(OrderId::special)
                        .thenComparingInt(OrderId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (OrderId id : candidateIds) {
            Command candidate = new Command.TakeEventCardOption(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * Every one of {@code player}'s own orders is tried as {@code PassBuildStep}'s named order
     * (same deterministic order as {@link #legalExecuteOrders}); {@code decide} accepts only the
     * one whose {@code Frame.BuildFrame} is currently open for {@code player}.
     */
    private List<Command> legalPassBuildSteps(GameState state, PlayerId player) {
        List<OrderId> candidateIds = new ArrayList<>(state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparing(OrderId::type)
                        .thenComparing(OrderId::special)
                        .thenComparingInt(OrderId::index))
                .toList());
        // BW11 (Teeming Spawn): a Leadership card's token-less Build order has no entry in
        // state.orders() at all.
        candidateIds.add(LeadershipChoiceQuery.leadershipBuildOrder(player));

        List<Command> legal = new ArrayList<>();
        for (OrderId id : candidateIds) {
            Command candidate = new Command.PassBuildStep(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code count = 1} is the one representative quantity offered ({@code BLD-BG-080} allows any
     * number — see this class's {@code generate} javadoc for why the whole space isn't tried), at
     * each of {@link #pricings}' one or two prices.
     */
    private List<Command> legalBuildWorkers(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.UNITS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BuildFrame frame = frameOpt.get();
        Faction faction = state.players().get(player).faction();
        Cost cost = catalog.workers().get(faction.race()).cost();

        List<Command> legal = new ArrayList<>();
        for (Pricing pricing : pricings(state, player, frame, cost)) {
            Command candidate = new Command.BuildWorkers(
                    player, frame.order(), 1, pricing.payment(), pricing.useSpecialDiscount());
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** Every navigation route in the galaxy is tried, in index order; {@code decide} keeps only the reachable ones. */
    private List<Command> legalBuildTransport(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.UNITS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BuildFrame frame = frameOpt.get();
        Faction faction = state.players().get(player).faction();
        Cost cost = catalog.transports().get(faction.race()).cost();
        List<Pricing> pricings = pricings(state, player, frame, cost);
        if (pricings.isEmpty()) {
            return List.of();
        }
        List<RouteId> routes = state.routes().keySet().stream()
                .sorted(Comparator.comparingInt(RouteId::index))
                .toList();
        List<Command> legal = new ArrayList<>();
        for (RouteId route : routes) {
            for (Pricing pricing : pricings) {
                Command candidate = new Command.BuildTransport(
                        player, frame.order(), route, pricing.payment(), pricing.useSpecialDiscount());
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /** Make Do With Little (BW10.11): the one free worker, if {@code decide} accepts it. */
    private List<Command> legalBuildFreeWorker(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.UNITS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.BuildFreeWorker(player, frameOpt.get().order());
        if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
            return List.of(candidate);
        }
        return List.of();
    }

    /** Make Do With Little (BW10.11): the one free transport, on every route {@code decide} accepts, in index order. */
    private List<Command> legalBuildFreeTransport(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.UNITS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BuildFrame frame = frameOpt.get();
        List<RouteId> routes = state.routes().keySet().stream()
                .sorted(Comparator.comparingInt(RouteId::index))
                .toList();
        List<Command> legal = new ArrayList<>();
        for (RouteId route : routes) {
            Command candidate = new Command.BuildFreeTransport(player, frame.order(), route);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** Every catalog unit type (deterministic key order) at every area of the order's active planet is tried. */
    private List<Command> legalBuildUnit(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.UNITS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BuildFrame frame = frameOpt.get();
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        List<UnitDefId> unitTypes = catalog.units().keySet().stream()
                .sorted(Comparator.comparing(UnitDefId::key))
                .toList();

        boolean broodWar = state.ruleset().broodWar();
        List<Command> legal = new ArrayList<>();
        for (UnitDefId unitType : unitTypes) {
            Cost cost = UnitDefQuery.of(catalog, broodWar, unitType).cost();
            List<Pricing> pricings = pricings(state, player, frame, cost);
            for (int area = 0; area < planetDef.areaCount(); area++) {
                for (Pricing pricing : pricings) {
                    Command candidate = new Command.BuildUnit(player, frame.order(), unitType, area, pricing.payment(), Set.of(), pricing.useSpecialDiscount());
                    if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                        legal.add(candidate);
                    }
                }
            }
        }
        legal.addAll(legalTechRequiredBuildUnit(state, player, frame, planetDef));
        return legal;
    }

    /**
     * {@code RuleId.BLG_BG_090}: for each {@code TechRequiredUnitUnlock} {@code player}
     * owns (deterministic {@code Player.playAreaTechnologies} index order, mirroring {@link
     * #legalUseStartOfBattleAbilities}'s own scan), tries one canonical destroy-set per area — the
     * lowest-index {@code destroyCount} friendly units of the required type present there — the
     * same "one representative combination" treatment this class's own {@code generate} Javadoc
     * gives {@code BLD-BG-080}'s "any number" build commands. Candidates already in {@code
     * frame.builtThisOrder()} are excluded: they were built by an earlier {@code
     * Command.BuildUnit} within this same order, so {@code BuildDecider.validateDestroyCost}
     * would refuse them under {@code RuleId.BLG_BG_090}'s "existing" requirement — offering one
     * would violate {@code legalCommands}' own "every offered command is accepted" contract.
     */
    private List<Command> legalTechRequiredBuildUnit(
            GameState state, PlayerId player, Frame.BuildFrame frame, PlanetDef planetDef) {
        List<Command> legal = new ArrayList<>();
        Player owner = state.players().get(player);
        List<CardId> owned =
                owner.playAreaTechnologies().stream().sorted(Comparator.comparingInt(CardId::index)).toList();
        for (CardId card : owned) {
            if (!(catalog.cards().get(card) instanceof CardDef.TechnologyCard tech
                    && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect)) {
                continue;
            }
            for (TechRequiredUnitUnlock unlock : effect.unlock()) {
                List<Pricing> pricings = pricings(state, player, frame, unlock.cost());
                if (pricings.isEmpty()) {
                    continue;
                }
                for (int area = 0; area < planetDef.areaCount(); area++) {
                    int areaIndex = area;
                    List<UnitId> candidates = state.units().values().stream()
                            .filter(u -> UnitQuery.controllerOf(u).equals(player)
                                    && UnitLocationQuery.isInArea(u, frame.planet(), areaIndex)
                                    && u.id().type().equals(unlock.destroys())
                                    && !frame.builtThisOrder().contains(u.id()))
                            .map(Unit::id)
                            .sorted(Comparator.comparingInt(UnitId::index))
                            .toList();
                    if (candidates.size() < unlock.destroyCount()) {
                        continue;
                    }
                    Set<UnitId> destroys = new LinkedHashSet<>(candidates.subList(0, unlock.destroyCount()));
                    for (Pricing pricing : pricings) {
                        Command candidate = new Command.BuildUnit(player, frame.order(), unlock.unit(), area, pricing.payment(), destroys, pricing.useSpecialDiscount());
                        if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                            legal.add(candidate);
                        }
                    }
                }
            }
        }
        return legal;
    }

    /** Every area of the order's active planet is tried as the new base's location. */
    private List<Command> legalBuildBase(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.BASE);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BuildFrame frame = frameOpt.get();
        Faction faction = state.players().get(player).faction();
        Cost cost = catalog.bases().get(faction.race()).cost();
        List<Pricing> pricings = pricings(state, player, frame, cost);
        if (pricings.isEmpty()) {
            return List.of();
        }
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));

        List<Command> legal = new ArrayList<>();
        for (int area = 0; area < planetDef.areaCount(); area++) {
            for (Pricing pricing : pricings) {
                Command candidate = new Command.BuildBase(
                        player, frame.order(), area, pricing.payment(), pricing.useSpecialDiscount());
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /** Every catalog building, then every catalog module (deterministic order), is tried as the named upgrade. */
    private List<Command> legalPurchaseBuildingOrModule(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.UPGRADES);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BuildFrame frame = frameOpt.get();

        List<Command> legal = new ArrayList<>();
        List<BuildingDefId> buildingIds = catalog.buildings().keySet().stream()
                .sorted(Comparator.comparing(BuildingDefId::key))
                .toList();
        for (BuildingDefId id : buildingIds) {
            for (Pricing pricing : pricings(state, player, frame, catalog.buildings().get(id).cost())) {
                Command candidate = new Command.PurchaseBuildingOrModule(player, frame.order(),
                        new Command.PurchaseBuildingOrModule.Upgrade.Building(id), pricing.payment(), pricing.useSpecialDiscount());
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }

        List<ModuleDefId> moduleIds = catalog.modules().keySet().stream()
                .sorted(Comparator.comparing(ModuleDefId::race).thenComparing(ModuleDefId::type))
                .toList();
        for (ModuleDefId id : moduleIds) {
            for (Pricing pricing : pricings(state, player, frame, catalog.modules().get(id).cost())) {
                Command candidate = new Command.PurchaseBuildingOrModule(player, frame.order(),
                        new Command.PurchaseBuildingOrModule.Upgrade.Module(id), pricing.payment(), pricing.useSpecialDiscount());
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.RCH_BG_020}: tries every order in deterministic (type, special, index) order.
     * Only the one with an open {@code Frame.ResearchFrame} is legal.
     */
    private List<Command> legalPassResearchSteps(GameState state, PlayerId player) {
        List<OrderId> candidateIds = state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparing(OrderId::type)
                        .thenComparing(OrderId::special)
                        .thenComparingInt(OrderId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (OrderId id : candidateIds) {
            Command candidate = new Command.PassResearchStep(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.RCH_BG_040}: tried when {@link ResearchStep#COMBAT_CARDS} is open.
     */
    private List<Command> legalDrawResearchCombatCards(GameState state, PlayerId player) {
        Optional<Frame.ResearchFrame> frameOpt = openResearchFrame(state, player, ResearchStep.COMBAT_CARDS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.DrawResearchCombatCards(player, frameOpt.get().order());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * {@code RuleId.RCH_BG_050}: tries every distinct tech name in deck at TECHNOLOGY step,
     * with canonical payment.
     */
    private List<Command> legalPurchaseTechnology(GameState state, PlayerId player) {
        Optional<Frame.ResearchFrame> frameOpt = openResearchFrame(state, player, ResearchStep.TECHNOLOGY);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.ResearchFrame frame = frameOpt.get();
        Player p = state.players().get(player);
        List<CardDef.TechnologyCard> owned = p.technologyDeck().stream()
                .map(id -> (CardDef.TechnologyCard) catalog.cards().get(id))
                .toList();
        List<String> techNames = owned.stream().map(CardDef.TechnologyCard::techName).distinct().sorted().toList();

        List<Command> legal = new ArrayList<>();
        for (String techName : techNames) {
            Cost cost = owned.stream()
                    .filter(tech -> tech.techName().equals(techName))
                    .findFirst().orElseThrow().cost();
            for (Payment payment : paymentOptions(state, player, cost)) {
                Command candidate = new Command.PurchaseTechnology(player, frame.order(), techName, payment);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.SPO_BG_090}: tries {@code DRAW_EVENT_CARD} (no card named) and, per {@code
     * RuleId.SPO_BG_110}, one {@code TECH_CARD_TO_HAND} candidate per member of {@code
     * Frame.ResearchFrame.purchasedCombatDeckCards} — a purchased design's several physical copies
     * can carry different stats, so each is offered as its own distinct choice. Only valid
     * candidates survive.
     */
    private List<Command> legalChooseSpecialResearchCapability(GameState state, PlayerId player) {
        Optional<Frame.ResearchFrame> frameOpt = openResearchFrame(state, player, ResearchStep.SPECIAL_CAPABILITY);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.ResearchFrame frame = frameOpt.get();
        OrderId order = frame.order();
        List<Command> legal = new ArrayList<>();
        Command drawEventCard = new Command.ChooseSpecialResearchCapability(
                player, order, SpecialResearchCapability.DRAW_EVENT_CARD, Optional.empty());
        if (Decider.decide(state, catalog, drawEventCard) instanceof DecideOutcome.Decided) {
            legal.add(drawEventCard);
        }
        for (CardId card : frame.purchasedCombatDeckCards()) {
            Command candidate = new Command.ChooseSpecialResearchCapability(
                    player, order, SpecialResearchCapability.TECH_CARD_TO_HAND, Optional.of(card));
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.MOB_BG_030}/{@code RuleId.CORE_BG_040}: tries every unit on active planet
     * against every area. Only friendly-or-empty destinations within limits survive.
     */
    private List<Command> legalMoveUnits(GameState state, PlayerId player) {
        Optional<Frame.MobilizeFrame> frameOpt = openMobilizeFrame(state, player);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.MobilizeFrame frame = frameOpt.get();
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        List<UnitId> ownUnitsOnPlanet = state.units().values().stream()
                .filter(unit -> UnitQuery.controllerOf(unit).equals(player) && UnitLocationQuery.isOnPlanet(unit, frame.planet()))
                .map(Unit::id)
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (UnitId unitId : ownUnitsOnPlanet) {
            for (int area = 0; area < planetDef.areaCount(); area++) {
                Command candidate = new Command.MoveUnit(player, frame.order(), unitId, area);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.MOB_BG_040}/{@code RuleId.MOB_BG_070}: tries every connected route against
     * every unit on other planets, against every area. Only legal combinations survive.
     *
     * <p>{@code RuleId.MOD_BW_140} (BW7.3): each candidate is additionally tried with {@code
     * useOffensiveModule} both {@code false} and {@code true} — the same boolean cross product
     * {@code legalExecuteOrders}' own Star-order enumeration already uses — letting {@code decide}
     * keep only the combinations where the flag is actually legal to claim.
     */
    private List<Command> legalTransportUnits(GameState state, PlayerId player) {
        Optional<Frame.MobilizeFrame> frameOpt = openMobilizeFrame(state, player);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.MobilizeFrame frame = frameOpt.get();
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        List<RouteId> candidateRoutes = state.routes().keySet().stream()
                .filter(routeId -> ConstructionQuery.routeConnectsToPlanet(state, routeId, frame.planet()))
                .sorted(Comparator.comparingInt(RouteId::index))
                .toList();
        List<UnitId> ownUnitsElsewhere = state.units().values().stream()
                .filter(unit -> UnitQuery.controllerOf(unit).equals(player)
                        && unit.inArea().filter(loc -> !loc.planet().equals(frame.planet())).isPresent())
                .map(Unit::id)
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (RouteId route : candidateRoutes) {
            for (UnitId unitId : ownUnitsElsewhere) {
                for (int area = 0; area < planetDef.areaCount(); area++) {
                    for (boolean useOffensiveModule : List.of(false, true)) {
                        Command candidate = new Command.TransportUnit(
                                player, frame.order(), unitId, route, area, useOffensiveModule);
                        if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                            legal.add(candidate);
                        }
                    }
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.MOB_BG_130} (Terran Liftoff): every base {@code player} owns on the open
     * {@code Frame.MobilizeFrame}'s active planet is tried against every area of that planet —
     * a small, fully enumerable space like {@link #legalMoveUnits}'s own. {@code decide} keeps
     * only the genuinely-friendly destinations ({@code ConstructionQuery.isFriendlyArea}) for a
     * {@code Race.TERRAN} faction.
     */
    private List<Command> legalLiftBases(GameState state, PlayerId player) {
        Optional<Frame.MobilizeFrame> frameOpt = openMobilizeFrame(state, player);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.MobilizeFrame frame = frameOpt.get();
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        List<BaseId> ownBasesOnPlanet = state.bases().values().stream()
                .filter(base -> base.id().owner().equals(player) && base.planet().equals(frame.planet()))
                .map(Base::id)
                .sorted(Comparator.comparingInt(BaseId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (BaseId baseId : ownBasesOnPlanet) {
            for (int area = 0; area < planetDef.areaCount(); area++) {
                Command candidate = new Command.LiftBase(player, frame.order(), baseId, area);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /** {@code RuleId.SCEN_BW_080}: every unit of {@code player}'s crossed with every item lying in its area. */
    private List<Command> legalPickUpScenarioItems(GameState state, PlayerId player) {
        if (state.scenarioItems().isEmpty() || state.flow().stack().isEmpty()
                || !(state.flow().stack().get(0) instanceof Frame.MobilizeFrame frame)) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (ScenarioItem item : ScenarioItem.values()) {
            for (UnitId unit : state.units().keySet().stream()
                    .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                    .toList()) {
                Command candidate = new Command.PickUpScenarioItem(player, frame.order(), item, unit);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.MOB_BG_020}: every one of {@code player}'s own orders is tried as {@code
     * PassMobilizeStep}'s named order (same deterministic order as {@link #legalExecuteOrders});
     * {@code decide} accepts only the one whose {@code Frame.MobilizeFrame} is currently open for
     * {@code player}.
     */
    private List<Command> legalPassMobilizeSteps(GameState state, PlayerId player) {
        List<OrderId> candidateIds = state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparing(OrderId::type)
                        .thenComparing(OrderId::special)
                        .thenComparingInt(OrderId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (OrderId id : candidateIds) {
            Command candidate = new Command.PassMobilizeStep(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2): every {@code CardId} in {@code player}'s own {@code
     * Player.playAreaTechnologies} (deterministic index order) is tried — {@code decide} keeps only
     * the ones whose own ability is {@code Ability.GrantsBattleWideDetectorForCost}/{@code
     * GrantsBattleWideDetectorForCardReturn} (Observers/Scanner Sweep), at {@code
     * AbilityTiming#START_OF_BATTLE}, {@code Ability.ForcesOpponentToDestroyMatchingUnit} (D4,
     * BW9.9 — Charon Boosters/Leg Enhancements), or {@code Ability.DrawsCombatCardsIfUnitPresent}
     * (BW9.12 — Restoration). A resource-costed ability's payment follows the same
     * canonical-payment convention {@code generate}'s own Javadoc documents for the five
     * construction commands; every free one (Scanner Sweep, the forced-destroy pair, Restoration)
     * tries an empty payment directly.
     */
    private List<Command> legalUseStartOfBattleAbilities(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openAwaitedBattleFrame(state, player, BattleStep.START_OF_BATTLE_ABILITIES);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        Player owner = state.players().get(player);
        List<CardId> owned = owner.playAreaTechnologies().stream().sorted(Comparator.comparingInt(CardId::index)).toList();

        List<Command> legal = new ArrayList<>();
        for (CardId card : owned) {
            if (!(catalog.cards().get(card) instanceof CardDef.TechnologyCard tech)
                    || !(tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect)) {
                continue;
            }
            for (Ability ability : effect.abilities()) {
                List<Payment> payments;
                if (ability instanceof Ability.GrantsBattleWideDetectorForCost cost) {
                    payments = paymentOptions(state, player, cost.cost());
                } else if (ability instanceof Ability.GrantsBattleWideDetectorForCardReturn) {
                    payments = List.of(new Payment(Map.of()));
                } else if (ability instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy
                        && forcesDestroy.timing() == AbilityTiming.START_OF_BATTLE) {
                    payments = List.of(new Payment(Map.of()));
                } else if (ability instanceof Ability.DrawsCombatCardsIfUnitPresent) {
                    payments = List.of(new Payment(Map.of()));
                } else {
                    continue;
                }
                for (Payment payment : payments) {
                    Command candidate = new Command.UseStartOfBattleAbility(player, frame.order(), card, payment);
                    if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                        legal.add(candidate);
                    }
                }
            }
        }
        return legal;
    }

    /**
     * D4 (BW9.9): {@code player}'s opponent's own units currently in the contested area are tried
     * as candidates — over-inclusive (predicate filtering is {@code decide}'s job), the same
     * "small enumerable pool, let decide filter" shape {@link #legalChooseForcedDestroyTargets}
     * already uses for its own Step-7 instance, for {@code player} named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code PendingBattleDecision.StartOfBattleForcedDestroy}.
     */
    private List<Command> legalChooseStartOfBattleForcedDestroyTargets(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.pendingStartOfBattleForcedDestroy().isEmpty()) {
            return List.of();
        }
        BattleSide abilityOwner = frame.pendingStartOfBattleForcedDestroy().get().abilityOwner();
        BattleSide opponentSide = abilityOwner == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        PlayerId expected = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!player.equals(expected)) {
            return List.of();
        }

        List<Command> legal = new ArrayList<>();
        for (UnitId candidate : BattleQuery.unitsInContestedArea(state, frame, expected)) {
            Command command = new Command.ChooseStartOfBattleForcedDestroyTarget(player, frame.order(), candidate);
            if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                legal.add(command);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2, Consume): every {@code CardId} in {@code player}'s
     * own {@code Player.playAreaTechnologies} whose own ability is {@code Ability.
     * DestroyForCombatCards} is tried against an empty {@code unitToDestroy} (a worker) and every
     * unit {@code player} currently controls in the contested area ({@code
     * BattleQuery.unitsInContestedArea}) — a small, fully enumerable space.
     */
    private List<Command> legalUseConsume(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openAwaitedBattleFrame(state, player, BattleStep.START_OF_BATTLE_ABILITIES);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        Player owner = state.players().get(player);
        List<CardId> owned = owner.playAreaTechnologies().stream().sorted(Comparator.comparingInt(CardId::index)).toList();

        List<Command> legal = new ArrayList<>();
        for (CardId card : owned) {
            if (!(catalog.cards().get(card) instanceof CardDef.TechnologyCard tech)
                    || !(tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect)) {
                continue;
            }
            for (Ability ability : effect.abilities()) {
                if (!(ability instanceof Ability.DestroyForCombatCards)) {
                    continue;
                }
                Command destroyWorker = new Command.UseConsume(player, frame.order(), card, Optional.empty());
                if (Decider.decide(state, catalog, destroyWorker) instanceof DecideOutcome.Decided) {
                    legal.add(destroyWorker);
                }
                for (UnitId unit : BattleQuery.unitsInContestedArea(state, frame, player)) {
                    Command candidate = new Command.UseConsume(player, frame.order(), card, Optional.of(unit));
                    if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                        legal.add(candidate);
                    }
                }
            }
        }
        return legal;
    }

    /**
     * (Step 2, Advanced Reconnaissance/Flawless Defense Plan/Flawless Attack Plan): every
     * {@code EventCardId} in {@code player}'s own {@code EventCardLocation.InPlayArea} pool ({@code
     * EventCardTurnQuery.heldInPlayAreaCards}) whose own printed ability matches either design is
     * tried — a small, fully enumerable space, the same "let decide filter" shape {@link
     * #legalUseStartOfBattleAbilities} already uses for Technology cards.
     */
    private List<Command> legalUseEventCardStartOfBattleAbility(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openAwaitedBattleFrame(state, player, BattleStep.START_OF_BATTLE_ABILITIES);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();

        List<Command> legal = new ArrayList<>();
        for (EventCardId card : EventCardTurnQuery.heldInPlayAreaCards(state, player)) {
            EventCardDef def = catalog.eventCards().get(card);
            boolean matches = def.abilities().stream().anyMatch(ability ->
                    ability instanceof Ability.GrantsBattleWideBonus || ability instanceof Ability.ForcesOpponentCardsFirstFaceUp);
            if (!matches) {
                continue;
            }
            Command candidate = new Command.UseEventCardStartOfBattleAbility(player, frame.order(), card);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * (Step 2, Retreat): every Retreat card in {@code player}'s own {@code
     * EventCardLocation.InPlayArea} pool, crossed with every same-planet area index other than the
     * contested one — a small, fully enumerable space, the same shape {@link #legalRetreats} uses
     * for the unrelated Step 9 mechanic (no route option here: the card's own text is "on the same
     * planet" only).
     */
    private List<Command> legalUseRetreatEventCard(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openAwaitedBattleFrame(state, player, BattleStep.START_OF_BATTLE_ABILITIES);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        // Offered with the units spelled out in the engine's default priority order, so a client
        // has the exact list to reorder (ui-browser#97) without deriving it; any reordering is legal.
        List<UnitId> units = BattleQuery.unitsInContestedArea(state, frame, player);

        List<Command> legal = new ArrayList<>();
        for (EventCardId card : EventCardTurnQuery.heldInPlayAreaCards(state, player)) {
            EventCardDef def = catalog.eventCards().get(card);
            if (def.abilities().stream().noneMatch(ability -> ability instanceof Ability.CancelsBattleBeforeCombatCardsDrawn)) {
                continue;
            }
            for (int area = 0; area < planetDef.areaCount(); area++) {
                if (area == frame.areaIndex()) {
                    continue;
                }
                Command candidate = new Command.UseRetreatEventCard(player, frame.order(), card, area, units);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /** {@code RuleId.BTL_BG_030} (Step 2): {@code player}'s own decline, tried whenever Step 2 currently awaits him. */
    private List<Command> legalPassStartOfBattleAbilities(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openAwaitedBattleFrame(state, player, BattleStep.START_OF_BATTLE_ABILITIES);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.PassStartOfBattleAbilities(player, frameOpt.get().order());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * {@code KEY-BG-130} (Recall): every one of {@code player}'s own units, on any planet
     * (deterministic {@code (type, index)} order), is tried against every area of the open {@code
     * Frame.MobilizeFrame}'s active planet — {@code decide} keeps only the ones landing in an area
     * containing one of {@code player}'s own Arbiters, per {@code Ability.RecallsOneUnit}'s own
     * printed destination condition.
     */
    private List<Command> legalUseRecall(GameState state, PlayerId player) {
        Optional<Frame.MobilizeFrame> frameOpt = openMobilizeFrame(state, player);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.MobilizeFrame frame = frameOpt.get();
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        List<UnitId> ownUnits = state.units().values().stream()
                .filter(unit -> UnitQuery.controllerOf(unit).equals(player))
                .map(Unit::id)
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (UnitId unit : ownUnits) {
            for (int area = 0; area < planetDef.areaCount(); area++) {
                Command candidate = new Command.UseRecall(player, frame.order(), unit, area);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.CBT_BG_040} (Step 4): every unpaired unit of {@code player}'s own (the
     * open {@code Frame.BattleFrame}'s {@code attacker}, the only side who arranges front-line
     * pairings) is tried against every unpaired unit of the defender's own — {@code BattleQuery.
     * unpairedUnits} keeps this space at O(N×M), not the factorial full-arrangement space, and
     * shrinks it further as pairs are made.
     */
    private List<Command> legalPairSkirmishes(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty() || !player.equals(frameOpt.get().attacker())) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        List<UnitId> unpairedAttacker = BattleQuery.unpairedUnits(state, catalog, frame, frame.attacker());
        List<UnitId> unpairedDefender = BattleQuery.unpairedUnits(state, catalog, frame, frame.defender());

        List<Command> legal = new ArrayList<>();
        for (UnitId attackerUnit : unpairedAttacker) {
            for (UnitId defenderUnit : unpairedDefender) {
                Command candidate = new Command.PairSkirmish(player, frame.order(), attackerUnit, defenderUnit);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.CBT_BG_040} (Step 4): every current skirmish index of the open {@code
     * Frame.BattleFrame} is tried, for {@code player} the attacker only.
     */
    private List<Command> legalUnpairSkirmishes(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty() || !player.equals(frameOpt.get().attacker())) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();

        List<Command> legal = new ArrayList<>();
        for (int index = 0; index < frame.skirmishes().size(); index++) {
            Command candidate = new Command.UnpairSkirmish(player, frame.order(), index);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** {@code RuleId.CBT_BG_050} (Step 4): at most one candidate, tried for {@code player} the attacker only. */
    private List<Command> legalConfirmArrangements(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty() || !player.equals(frameOpt.get().attacker())) {
            return List.of();
        }
        Command candidate = new Command.ConfirmArrangement(player, frameOpt.get().order());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided
                ? List.of(candidate) : List.of();
    }

    /**
     * {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_090} (Step 5): every one of {@code
     * player}'s own unassigned units in the contested area ({@code
     * BattleQuery.unassignedSupportCandidates}) is tried against every current skirmish index —
     * {@code decide} itself keeps only the combinations where {@code player} is whichever side the
     * open {@code Frame.BattleFrame.awaiting} currently names.
     */
    private List<Command> legalAssignSupport(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (!player.equals(frame.attacker()) && !player.equals(frame.defender())) {
            return List.of();
        }
        List<UnitId> candidates = BattleQuery.unassignedSupportCandidates(state, frame, player);

        List<Command> legal = new ArrayList<>();
        for (UnitId unit : candidates) {
            for (int index = 0; index < frame.skirmishes().size(); index++) {
                Command candidate = new Command.AssignSupport(player, frame.order(), unit, index);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.CBT_BG_090} (Step 5): every one of {@code player}'s own currently
     * supporting-assigned units is tried, in deterministic {@code (type, index)} order — {@code
     * BattleQuery.supportingUnits} returns both sides' units, so this filters to {@code player}'s
     * own before trying.
     */
    private List<Command> legalUnassignSupport(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (!player.equals(frame.attacker()) && !player.equals(frame.defender())) {
            return List.of();
        }
        List<UnitId> ownSupporting = BattleQuery.supportingUnits(frame).stream()
                .filter(id -> {
                    Unit unit = state.units().get(id);
                    return unit != null && UnitQuery.controllerOf(unit).equals(player);
                })
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (UnitId unit : ownSupporting) {
            Command candidate = new Command.UnassignSupport(player, frame.order(), unit);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.BTL_BG_060}/{@code RuleId.CBT_BG_070} (Step 5): at most one candidate,
     * tried for {@code player} as either side — {@code decide} keeps only whichever side {@code
     * Frame.BattleFrame.awaiting} currently names.
     */
    private List<Command> legalConfirmSupport(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()
                || (!player.equals(frameOpt.get().attacker()) && !player.equals(frameOpt.get().defender()))) {
            return List.of();
        }
        Command candidate = new Command.ConfirmSupport(player, frameOpt.get().order());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided
                ? List.of(candidate) : List.of();
    }

    /**
     * {@code RuleId.MOD_BW_120}/{@code RuleId.BTL_BW_065} (Step 5, Brood War): every unordered
     * pair of {@code player}'s own non-Assist units currently front-line or supporting in a
     * different skirmish ({@code BattleQuery#positionOf}) is tried — {@code decide} keeps only the
     * pairs that are genuinely legal (defender-only, module owned, unused this battle, the
     * front-line targeting restriction).
     */
    private List<Command> legalUseDefensiveModule(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openAwaitedBattleFrame(state, player, BattleStep.ASSIGN_SUPPORT);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        List<UnitId> candidates = BattleQuery.unitsInContestedArea(state, frame, player).stream()
                .filter(id -> !BattleQuery.hasAssist(catalog, id) && BattleQuery.positionOf(frame, id).isPresent())
                .toList();

        List<Command> legal = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            for (int j = i + 1; j < candidates.size(); j++) {
                Command candidate = new Command.UseDefensiveModule(player, frame.order(), candidates.get(i), candidates.get(j));
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.BTL_BG_070} (Step 6), plus {@code
     * RuleId.KEY_BG_050} (a Cancel replacement): every {@code CardDef.CombatCard.Standard} in
     * {@code player}'s own hand is tried against every current skirmish index in the ordinary Step 6
     * context, and again against just the pending skirmish index in a Cancel-replacement context —
     * a small, fully enumerable space like every other Step 4–6 cross-product this class tries
     * unconditionally.
     */
    private List<Command> legalPlaceStandardCards(GameState state, PlayerId player) {
        List<Command> legal = new ArrayList<>();
        Optional<Frame.BattleFrame> stepFrame = openAwaitedBattleFrame(state, player, BattleStep.PLACE_COMBAT_CARDS);
        if (stepFrame.isPresent()) {
            addLegalStandardCardPlacements(state, player, stepFrame.get(), allSkirmishIndices(stepFrame.get()), legal);
        }
        Optional<CancelReplacementCandidate> replacement = openCancelReplacementFor(state, player);
        if (replacement.isPresent()) {
            addLegalStandardCardPlacements(
                    state, player, replacement.get().frame(), List.of(replacement.get().skirmishIndex()), legal);
        }
        return legal;
    }

    private void addLegalStandardCardPlacements(
            GameState state, PlayerId player, Frame.BattleFrame frame, List<Integer> skirmishIndices,
            List<Command> legal) {
        Player p = state.players().get(player);
        for (CardId card : sortedHand(p)) {
            if (CombatCardQuery.asStandard(catalog, card).isEmpty()) {
                continue;
            }
            for (int index : skirmishIndices) {
                Command candidate = new Command.PlaceStandardCard(player, frame.order(), index, card);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
    }

    /**
     * {@code RuleId.CBT_BG_130} (Step 6): every {@code CardDef.CombatCard.Reinforcement} in
     * {@code player}'s own hand is tried against every current skirmish index.
     */
    private List<Command> legalPlaceReinforcementCards(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openAwaitedBattleFrame(state, player, BattleStep.PLACE_COMBAT_CARDS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        Player p = state.players().get(player);

        List<Command> legal = new ArrayList<>();
        for (CardId card : sortedHand(p)) {
            if (CombatCardQuery.asReinforcement(catalog, card).isEmpty()) {
                continue;
            }
            for (int index = 0; index < frame.skirmishes().size(); index++) {
                Command candidate = new Command.PlaceReinforcementCard(player, frame.order(), index, card);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120} (Step 6), plus {@code
     * RuleId.KEY_BG_050} (a Cancel replacement): every current skirmish index is tried in the
     * ordinary Step 6 context, and again against just the pending skirmish index in a
     * Cancel-replacement context — no card choice either way, the deck's own top card is unseen and
     * unchosen.
     */
    private List<Command> legalPlaceCombatCardFromDeck(GameState state, PlayerId player) {
        List<Command> legal = new ArrayList<>();
        Optional<Frame.BattleFrame> stepFrame = openAwaitedBattleFrame(state, player, BattleStep.PLACE_COMBAT_CARDS);
        if (stepFrame.isPresent()) {
            addLegalPlaceCombatCardFromDeck(state, player, stepFrame.get(), allSkirmishIndices(stepFrame.get()), legal);
        }
        Optional<CancelReplacementCandidate> replacement = openCancelReplacementFor(state, player);
        if (replacement.isPresent()) {
            addLegalPlaceCombatCardFromDeck(
                    state, player, replacement.get().frame(), List.of(replacement.get().skirmishIndex()), legal);
        }
        return legal;
    }

    private void addLegalPlaceCombatCardFromDeck(
            GameState state, PlayerId player, Frame.BattleFrame frame, List<Integer> skirmishIndices,
            List<Command> legal) {
        for (int index : skirmishIndices) {
            Command candidate = new Command.PlaceCombatCardFromDeck(player, frame.order(), index);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
    }

    /** One candidate {@code (frame, skirmishIndex)} pair a Cancel replacement is pending for — see {@link #openCancelReplacementFor}. */
    private record CancelReplacementCandidate(Frame.BattleFrame frame, int skirmishIndex) {
    }

    /**
     * {@code RuleId.KEY_BG_050}: the open {@code Frame.BattleFrame}, if any, currently at
     * {@code BattleStep.RESOLVE_SKIRMISHES} with a {@code resolvingSkirmish} whose own {@code
     * awaitingCancelReplacement} both exists and still awaits {@code player}'s own side.
     */
    private Optional<CancelReplacementCandidate> openCancelReplacementFor(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return Optional.empty();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.step() != BattleStep.RESOLVE_SKIRMISHES || frame.resolvingSkirmish().isEmpty()) {
            return Optional.empty();
        }
        PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().get();
        BattleSide side;
        if (player.equals(frame.attacker())) {
            side = BattleSide.ATTACKER;
        } else if (player.equals(frame.defender())) {
            side = BattleSide.DEFENDER;
        } else {
            return Optional.empty();
        }
        if (!pending.awaitingCancelReplacement().contains(side)) {
            return Optional.empty();
        }
        return Optional.of(new CancelReplacementCandidate(frame, pending.skirmishIndex()));
    }

    /** Every index of {@code frame.skirmishes()}, in order — the ordinary Step 6 candidate range. */
    private static List<Integer> allSkirmishIndices(Frame.BattleFrame frame) {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < frame.skirmishes().size(); i++) {
            indices.add(i);
        }
        return indices;
    }

    /**
     * {@code BTL-BG-210} (Spawn Broodling): every unit in the opposing side's own front-line
     * plus supporting-unit pool is tried as a candidate casualty — over-inclusive (type/ownership
     * restrictions and "already destroyed" are {@code decide}'s job), the same "small enumerable
     * pool, let decide filter" shape {@link #legalChooseSkirmishTargets} already uses.
     */
    private List<Command> legalChooseEndOfDestroyUnitsCasualties(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        Optional<PendingBattleDecision.AbilityPause> pauseOpt =
                abilityPause(frame, PendingBattleDecision.AbilityPause.Kind.SPAWN_BROODLING);
        if (pauseOpt.isEmpty()) {
            return List.of();
        }
        PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().get();
        BattleSide abilityOwner = pauseOpt.get().side();
        BattleSide opponentSide = abilityOwner == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        PlayerId expected = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!player.equals(expected)) {
            return List.of();
        }
        Skirmish skirmish = frame.skirmishes().get(pending.skirmishIndex());
        UnitId opponentFrontLine = opponentSide == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();

        Set<UnitId> pool = new LinkedHashSet<>();
        pool.add(opponentFrontLine);
        pool.addAll(skirmish.supportingUnits());

        List<Command> legal = new ArrayList<>();
        for (UnitId candidate : pool.stream()
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList()) {
            Command command = new Command.ChooseEndOfDestroyUnitsCasualty(
                    player, frame.order(), pending.skirmishIndex(), candidate);
            if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                legal.add(command);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.KEY_BW_240} (Collateral Damage): once every skirmish has resolved, all three
     * {@code CollateralDamageChoice} variants are tried as candidates for the next due {@code
     * Frame.BattleFrame.triggeredCollateralDamage} entry ({@code
     * BattleQuery.nextCollateralDamageEntry}), for {@code player} only when he controls that
     * entry's own side — the same "small enumerable pool, let decide filter" shape {@link
     * #legalChooseEndOfDestroyUnitsCasualties} already uses.
     */
    private List<Command> legalChooseCollateralDamageTargets(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        Optional<TriggeredCollateralDamage> next = BattleQuery.nextCollateralDamageEntry(frame);
        if (next.isEmpty()) {
            return List.of();
        }
        BattleSide side = next.get().side();
        PlayerId expected = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!player.equals(expected)) {
            return List.of();
        }

        List<Command> legal = new ArrayList<>();
        for (CollateralDamageChoice choice : List.of(
                new CollateralDamageChoice.DestroyBase(), new CollateralDamageChoice.DestroyInstallation(),
                new CollateralDamageChoice.DestroyAllWorkers())) {
            Command command = new Command.ChooseCollateralDamageTarget(
                    player, frame.order(), next.get().skirmishIndex(), choice);
            if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                legal.add(command);
            }
        }
        return legal;
    }

    /**
     * F13 (BW8.6): {@code player}'s own units currently in the contested area are tried as
     * candidates — over-inclusive (predicate/"already destroyed" filtering is {@code decide}'s job),
     * the same "small enumerable pool, let decide filter" shape {@link
     * #legalChooseEndOfDestroyUnitsCasualties} already uses, scoped to the whole battle rather than
     * one skirmish.
     */
    private List<Command> legalChooseForcedDestroyTargets(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        Optional<PendingBattleDecision.AbilityPause> pauseOpt =
                abilityPause(frame, PendingBattleDecision.AbilityPause.Kind.FORCED_DESTROY)
                        .or(() -> abilityPause(
                                frame, PendingBattleDecision.AbilityPause.Kind.PRE_VALUE_FORCED_DESTROY));
        if (pauseOpt.isEmpty()) {
            return List.of();
        }
        PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().get();
        BattleSide abilityOwner = pauseOpt.get().side();
        BattleSide opponentSide = abilityOwner == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        PlayerId expected = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!player.equals(expected)) {
            return List.of();
        }

        List<Command> legal = new ArrayList<>();
        for (UnitId candidate : BattleQuery.unitsInContestedArea(state, frame, expected)) {
            Command command = new Command.ChooseForcedDestroyTarget(
                    player, frame.order(), pending.skirmishIndex(), candidate);
            if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                legal.add(command);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.KEY_BG_020}: every area index of the active planet is tried as a
     * candidate withdrawal destination, for {@code player} named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} — {@code decide}
     * keeps only the friendly-or-empty ones within their own unit limit, the same "small enumerable
     * pool, let decide filter" shape {@link #legalRetreats} already uses for its own destination
     * search.
     */
    private List<Command> legalWithdrawCloakedUnits(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.resolvingSkirmish().isEmpty()) {
            return List.of();
        }
        PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().get();
        Optional<BattleSide> side = player.equals(frame.attacker()) ? Optional.of(BattleSide.ATTACKER)
                : player.equals(frame.defender()) ? Optional.of(BattleSide.DEFENDER) : Optional.empty();
        if (side.isEmpty() || !pending.awaitingCloakWithdrawal().containsKey(side.get())) {
            return List.of();
        }
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));

        List<Command> legal = new ArrayList<>();
        for (int area = 0; area < planetDef.areaCount(); area++) {
            Command candidate = new Command.WithdrawCloakedUnit(player, frame.order(), pending.skirmishIndex(), area);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.KEY_BG_020}: at most one candidate, for {@code player} named by the
     * open {@code Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal}.
     */
    private List<Command> legalDeclineCloakWithdrawals(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.resolvingSkirmish().isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.DeclineCloakWithdrawal(player, frame.order(), frame.resolvingSkirmish().get().skirmishIndex());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * {@code RuleId.KEY_BW_270} (Recharge, BW8.5): at most one candidate, for {@code player} named
     * by the open {@code Frame.BattleFrame.pending}'s own {@code awaitingRechargeChoice}.
     */
    private List<Command> legalUseRecharges(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.resolvingSkirmish().isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.UseRecharge(player, frame.order(), frame.resolvingSkirmish().get().skirmishIndex());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * {@code RuleId.KEY_BW_270} (Recharge, BW8.5): at most one candidate, for {@code player} named
     * by the open {@code Frame.BattleFrame.pending}'s own {@code awaitingRechargeChoice}.
     */
    private List<Command> legalDeclineRecharges(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.resolvingSkirmish().isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.DeclineRecharge(player, frame.order(), frame.resolvingSkirmish().get().skirmishIndex());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15): at most one candidate — the one opposing base {@code
     * ConstructionQuery.enemyBaseInArea} names in the contested area — for {@code player} named by
     * the open {@code Frame.BattleFrame.pendingInstallationSwapOffer}'s own {@code holder}.
     */
    private List<Command> legalUseInfestCommandCenterSwaps(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.pendingInstallationSwapOffer().isEmpty()) {
            return List.of();
        }
        Optional<Base> targetBase = ConstructionQuery.enemyBaseInArea(state, player, frame.planet(), frame.areaIndex());
        if (targetBase.isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.UseInfestCommandCenterSwap(player, frame.order(), targetBase.get().id());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15): at most one candidate, for {@code player} named by the
     * open {@code Frame.BattleFrame.pendingInstallationSwapOffer}'s own {@code holder}.
     */
    private List<Command> legalDeclineInfestCommandCenterSwaps(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.pendingInstallationSwapOffer().isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.DeclineInfestCommandCenterSwap(player, frame.order());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * {@code RuleId.BTL_BG_070} (Step 6): every current skirmish index is tried against both
     * {@link CombatCardSlot} values — {@code decide} keeps only the ones {@code player}'s own side
     * can take a card back out of.
     */
    private List<Command> legalUnplaceCombatCards(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openAwaitedBattleFrame(state, player, BattleStep.PLACE_COMBAT_CARDS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();

        List<Command> legal = new ArrayList<>();
        for (int index = 0; index < frame.skirmishes().size(); index++) {
            for (CombatCardSlot slot : CombatCardSlot.values()) {
                Command candidate = new Command.UnplaceCombatCard(player, frame.order(), index, slot);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.BTL_BG_070}/{@code RuleId.CBT_BG_120} (Step 6): at most one candidate,
     * tried for {@code player} as either side — {@code decide} keeps only whichever side {@code
     * Frame.BattleFrame.awaiting} currently names, mirroring {@link #legalConfirmSupport}.
     */
    private List<Command> legalConfirmCardPlacement(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()
                || (!player.equals(frameOpt.get().attacker()) && !player.equals(frameOpt.get().defender()))) {
            return List.of();
        }
        Command candidate = new Command.ConfirmCardPlacement(player, frameOpt.get().order());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided
                ? List.of(candidate) : List.of();
    }

    /**
     * {@code RuleId.BTL_BG_130} (Step 7): every not-yet-resolved skirmish index ({@code
     * BattleQuery.unresolvedSkirmishIndices}) is tried, for {@code player} the attacker only, and
     * only while no other skirmish is already mid-resolution.
     */
    private List<Command> legalResolveSkirmishes(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty() || !player.equals(frameOpt.get().attacker())) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.step() != BattleStep.RESOLVE_SKIRMISHES || frame.resolvingSkirmish().isPresent()) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (int index : BattleQuery.unresolvedSkirmishIndices(frame)) {
            Command candidate = new Command.ResolveSkirmish(player, frame.order(), index);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.GVF_BG_040} (Step 7 sub-step c): every unit in the pending skirmish's own
     * {@code Skirmish.supportingUnits()} is tried as a candidate target, for {@code player} as
     * either side — {@code decide} keeps only the ones actually named by the pending skirmish's own
     * {@code awaitingTargetChoice} and actually targetable, the same "small enumerable pool, let decide
     * filter" shape {@link #legalAssignSupport} already uses.
     */
    private List<Command> legalChooseSkirmishTargets(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.resolvingSkirmish().isEmpty()
                || (!player.equals(frame.attacker()) && !player.equals(frame.defender()))) {
            return List.of();
        }
        int skirmishIndex = frame.resolvingSkirmish().get().skirmishIndex();
        Skirmish skirmish = frame.skirmishes().get(skirmishIndex);

        List<Command> legal = new ArrayList<>();
        for (UnitId candidate : skirmish.supportingUnits().stream()
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList()) {
            Command command = new Command.ChooseSkirmishTarget(player, frame.order(), skirmishIndex, candidate);
            if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                legal.add(command);
            }
        }
        return legal;
    }

    /** {@code player}'s own hand, in deterministic {@code CardId} order — the small enumerable pool Step 6's hand-placement commands try. */
    private static List<CardId> sortedHand(Player player) {
        return player.hand().stream().sorted(Comparator.comparingInt(CardId::index)).toList();
    }

    /**
     * {@code RuleId.BTL_BG_300}/{@code RuleId.BTL_BG_310} (Step 9): every {@code
     * pending.requiredCount()}-sized subset of the retreat-owing side's own units in the
     * contested area ({@code BattleQuery.unitsInContestedArea}, deterministically ordered) is
     * tried against every candidate destination — every other area of the active planet, or every
     * area of a planet reached via a route connected to it that {@code player} has his own
     * transport on (the same cross-product {@link #legalTransportUnits} already uses for its own
     * destination search). The unit-subset space is small by construction: {@code
     * requiredCount} is bounded by the area's own printed unit limit (plus at most {@code
     * MOB-BG-090}'s attacker allowance — printed +2, or +3 with BW9.13's Pneumatic Carapace, {@code
     * ConstructionQuery.attackerUnitLimitBonus}), never large enough to need Finding 8's "don't
     * enumerate a factorial space" treatment.
     */
    private List<Command> legalRetreats(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.step() != BattleStep.RESOLVE_RETREATS || frame.pendingRetreat().isEmpty()) {
            return List.of();
        }
        PendingBattleDecision.Retreat pending = frame.pendingRetreat().get();
        PlayerId expected = pending.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!player.equals(expected)) {
            return List.of();
        }

        List<UnitId> ownUnits = BattleQuery.unitsInContestedArea(state, frame, player);
        List<List<UnitId>> unitCombinations = combinations(ownUnits, pending.requiredCount());

        List<RetreatDestination> destinations = new ArrayList<>();
        PlanetDef activePlanetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        for (int area = 0; area < activePlanetDef.areaCount(); area++) {
            if (area != frame.areaIndex()) {
                destinations.add(new RetreatDestination(Optional.empty(), area));
            }
        }
        for (RouteId route : state.routes().keySet()) {
            if (!ConstructionQuery.routeConnectsToPlanet(state, route, frame.planet())
                    || !ConstructionQuery.hasOwnTransportOnRoute(state, player, route)) {
                continue;
            }
            Optional<PlanetId> other = ConstructionQuery.otherEndOfRoute(state, route, frame.planet());
            if (other.isEmpty()) {
                continue;
            }
            PlanetDef otherDef = catalog.planets().get(new PlanetDefId(other.get().name()));
            for (int area = 0; area < otherDef.areaCount(); area++) {
                destinations.add(new RetreatDestination(Optional.of(route), area));
            }
        }

        List<Command> legal = new ArrayList<>();
        for (List<UnitId> units : unitCombinations) {
            for (RetreatDestination destination : destinations) {
                Command candidate =
                        new Command.Retreat(player, frame.order(), units, destination.route(), destination.areaIndex());
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310} (Step 9): every {@code
     * pending.requiredCount()}-sized subset of the owing side's own units in the contested area,
     * small for the same reason {@link #legalRetreats}'s is.
     */
    private List<Command> legalDestroyExcessUnits(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty() || frameOpt.get().pendingExcessUnitLoss().isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        List<Command> legal = new ArrayList<>();
        for (List<UnitId> units : combinations(
                BattleQuery.unitsInContestedArea(state, frame, player),
                frame.pendingExcessUnitLoss().get().requiredCount())) {
            Command candidate = new Command.DestroyExcessUnits(player, frame.order(), units);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.KEY_BG_190} (Step 8): every candidate {@code
     * BattleQuery.splashCasualtyCandidates} offers for the open {@code
     * Frame.BattleFrame.triggeredSplash}'s own current head ({@code BattleQuery.nextSplashEntry}),
     * for the affected player only — mirrors {@link #legalChooseSkirmishTargets}'s own "small
     * enumerable pool, let decide filter" shape. Never offers anything for an entry with no eligible
     * candidate at all: {@code BattleDecider}'s own auto-transition resolves that one automatically.
     */
    private List<Command> legalChooseSplashCasualties(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.step() != BattleStep.RESOLVE_SPLASH_DAMAGE) {
            return List.of();
        }
        Optional<TriggeredSplash> next = BattleQuery.nextSplashEntry(catalog, frame);
        if (next.isEmpty() || !player.equals(BattleQuery.affectedPlayer(frame, next.get()))) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (UnitId candidate : BattleQuery.splashCasualtyCandidates(state, catalog, frame, next.get()).stream()
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList()) {
            Command command = new Command.ChooseSplashCasualty(player, frame.order(), candidate);
            if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                legal.add(command);
            }
        }
        return legal;
    }

    /** One candidate {@code Command.Retreat} destination — see {@link #legalRetreats}. */
    private record RetreatDestination(Optional<RouteId> route, int areaIndex) {
    }

    /** Every {@code k}-sized subset of {@code items}, in deterministic order — small by construction (see {@link #legalRetreats}). */
    private static <T> List<List<T>> combinations(List<T> items, int k) {
        List<List<T>> result = new ArrayList<>();
        combinationsHelper(items, k, 0, new ArrayList<>(), result);
        return result;
    }

    private static <T> void combinationsHelper(
            List<T> items, int k, int start, List<T> current, List<List<T>> result) {
        if (current.size() == k) {
            result.add(List.copyOf(current));
            return;
        }
        for (int i = start; i < items.size(); i++) {
            current.add(items.get(i));
            combinationsHelper(items, k, i + 1, current, result);
            current.remove(current.size() - 1);
        }
    }

    /**
     * The open {@code Frame.BattleFrame}, if any, currently at {@code step} and awaiting {@code
     * player}'s own side specifically — unlike {@link #openBattleFrame}, which either
     * combatant may act on regardless of whose turn {@code awaiting} names ({@code
     * AssignSupport}/{@code UnassignSupport} accept either side at any point in Step 5; the
     * hand/deck card-placement commands only ever accept the currently-awaited side).
     */
    private Optional<Frame.BattleFrame> openAwaitedBattleFrame(GameState state, PlayerId player, BattleStep step) {
        Optional<Frame.BattleFrame> frameOpt = openBattleFrame(state);
        if (frameOpt.isEmpty()) {
            return Optional.empty();
        }
        Frame.BattleFrame frame = frameOpt.get();
        if (frame.step() != step || frame.awaiting().isEmpty()) {
            return Optional.empty();
        }
        PlayerId awaited = frame.awaiting().get() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        return awaited.equals(player) ? Optional.of(frame) : Optional.empty();
    }

    /**
     * The open {@code Frame.BattleFrame}, if any, currently at {@code step} — independent of both
     * {@code player} and {@code awaiting}, unlike {@link #openAwaitedBattleFrame}: {@code Command
     * .UseGuardToken} (BTL-BW-035, gap-fix) is a genuinely independent Step-2 action, not gated to
     * whichever side {@code awaiting} currently names.
     */
    private Optional<Frame.BattleFrame> openBattleFrameAtStep(GameState state, BattleStep step) {
        return openBattleFrame(state).filter(frame -> frame.step() == step);
    }

    /** The open {@code Frame.BattleFrame}, if any — independent of {@code player}, since either combatant may act on it. */
    private Optional<Frame.BattleFrame> openBattleFrame(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BattleFrame battleFrame)) {
            return Optional.empty();
        }
        return Optional.of(battleFrame);
    }

    /**
     * {@code frame}'s own open skirmish resolution's {@link PendingBattleDecision.AbilityPause}, if
     * it was opened by {@code kind} — the gate the three ability-settling commands below share.
     *
     * <p>Matching on {@code kind}, not merely on a facet being non-empty, is what keeps an
     * already-answered ability off the offer list. {@code PendingBattleDecision.SkirmishResolution}
     * used to carry one {@code Optional<BattleSide>} per keyword and no applier branch ever cleared
     * one, so a discharged Spawn Broodling stayed "pending" while the next ability's own facet was
     * set alongside it, and this generator offered a {@code Command.ChooseEndOfDestroyUnitsCasualty}
     * that {@code Decider.decide} would then refuse — breaking the "every offered command is
     * accepted" property test. One slot, matched by kind, makes that unrepresentable.
     */
    private Optional<PendingBattleDecision.AbilityPause> abilityPause(
            Frame.BattleFrame frame, PendingBattleDecision.AbilityPause.Kind kind) {
        return frame.resolvingSkirmish()
                .flatMap(PendingBattleDecision.SkirmishResolution::awaitingAbilityChoice)
                .filter(pause -> pause.kind() == kind);
    }

    /** The open {@code Frame.MobilizeFrame} belonging to {@code player}, if any. */
    private Optional<Frame.MobilizeFrame> openMobilizeFrame(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.MobilizeFrame mobilizeFrame)) {
            return Optional.empty();
        }
        if (!mobilizeFrame.order().owner().equals(player)) {
            return Optional.empty();
        }
        return Optional.of(mobilizeFrame);
    }

    /**
     * {@code RuleId.UNIT_BG_070}: every unit {@code player} controls is tried, in deterministic
     * {@code (type, index)} order — legal any time he's {@code Frame.ExecutionFrame.current},
     * independent of any open {@code Frame.BuildFrame}, unlike every other Execution-Phase
     * command tried here.
     */
    private List<Command> legalDestroyUnits(GameState state, PlayerId player) {
        List<UnitId> candidateIds = state.units().values().stream()
                .filter(unit -> UnitQuery.controllerOf(unit).equals(player))
                .map(Unit::id)
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (UnitId id : candidateIds) {
            Command candidate = new Command.DestroyUnit(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** {@code RuleId.UNIT_BG_070}: every base {@code player} owns is tried, in {@code index} order. */
    private List<Command> legalDestroyBases(GameState state, PlayerId player) {
        List<BaseId> candidateIds = state.bases().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparingInt(BaseId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (BaseId id : candidateIds) {
            Command candidate = new Command.DestroyBase(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** {@code RuleId.UNIT_BG_070}: every transport {@code player} owns is tried, in {@code index} order. */
    private List<Command> legalDestroyTransports(GameState state, PlayerId player) {
        List<TransportId> candidateIds = state.transports().keySet().stream()
                .filter(id -> id.owner().equals(player))
                .sorted(Comparator.comparingInt(TransportId::index))
                .toList();

        List<Command> legal = new ArrayList<>();
        for (TransportId id : candidateIds) {
            Command candidate = new Command.DestroyTransport(player, id);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.REGR_BG_140}: every one of {@code player}'s own currently-{@code Revealed}
     * cards alone, in deterministic id order, and every two of them while his execution limit is 2
     * (Versatile Strategy) — each with every candidate {@code EventCardResolution} it may need
     * ({@link #recursiveEventCardResolutions}). Two cards that each have many resolutions are not
     * crossed in full, see {@link #playsOfTwo}. While he holds "The End Draws Near" cards, only
     * those can be played ({@link #endDrawsNearPlays}).
     */
    private List<Command> legalPlayEventCards(GameState state, PlayerId player) {
        if (!EventCardTurnQuery.currentPlayer(state).equals(Optional.of(player))) {
            return List.of();
        }
        List<EventCardId> mandatory = EventCardTurnQuery.mandatoryCards(state, catalog, player);
        List<EventCardId> others = EventCardTurnQuery.heldRevealedCards(state, player).stream()
                .filter(id -> !mandatory.contains(id)).toList();
        Map<EventCardId, List<Map<EventCardId, EventCardResolution>>> resolutionsByCard = new LinkedHashMap<>();
        for (EventCardId id : others) {
            resolutionsByCard.put(id, recursiveEventCardResolutions(state, player, id));
        }
        if (!mandatory.isEmpty()) {
            return endDrawsNearPlays(state, player, mandatory, resolutionsByCard);
        }
        List<Command> legal = new ArrayList<>();
        Map<EventCardId, List<Map<EventCardId, EventCardResolution>>> legalAlone = new LinkedHashMap<>();
        for (EventCardId id : others) {
            for (Map<EventCardId, EventCardResolution> resolutions : resolutionsByCard.get(id)) {
                legalPlay(state, player, List.of(id), resolutions).ifPresent(play -> {
                    legal.add(play);
                    legalAlone.computeIfAbsent(id, card -> new ArrayList<>()).add(resolutions);
                });
            }
        }
        if (EventCardTurnQuery.eventCardExecutionLimit(state, catalog, player) > 1) {
            List<TwoCards> pairs = new ArrayList<>();
            for (int i = 0; i < others.size(); i++) {
                for (int j = i + 1; j < others.size(); j++) {
                    EventCardId first = others.get(i);
                    EventCardId second = others.get(j);
                    pairs.add(new TwoCards(resolutionsByCard.get(first), resolutionsByCard.get(second),
                            partners(legalAlone, first), partners(legalAlone, second), (a, b) -> {
                        Map<EventCardId, EventCardResolution> merged = new LinkedHashMap<>(a);
                        merged.putAll(b);
                        return legalPlay(state, player, List.of(first, second), merged);
                    }));
                }
            }
            legal.addAll(playsOfTwo(pairs));
        }
        return legal;
    }

    /**
     * {@code RuleId.REGR_BG_160}: a player holding "The End Draws Near" cards must name exactly that
     * set. Offered are the conquest point for every one of them, one of them executing another held
     * card (with each of its resolutions) while the rest take the point, and two of them each
     * executing another card. One of them executing another of them is left out, because it only
     * wastes the other one. Three or more each executing a card can still be composed and submitted.
     */
    private List<Command> endDrawsNearPlays(
            GameState state, PlayerId player, List<EventCardId> mandatory,
            Map<EventCardId, List<Map<EventCardId, EventCardResolution>>> resolutionsByCard) {
        Map<EventCardId, EventCardResolution> allPoints = new LinkedHashMap<>();
        for (EventCardId id : mandatory) {
            allPoints.put(id, new EventCardResolution.GainConquestPointChoice());
        }
        List<Command> legal = new ArrayList<>();
        legalPlay(state, player, mandatory, allPoints).ifPresent(legal::add);
        Map<EventCardId, List<Map<EventCardId, EventCardResolution>>> legalAlone = new LinkedHashMap<>();
        for (EventCardId id : mandatory) {
            resolutionsByCard.forEach((other, candidates) -> {
                for (Map<EventCardId, EventCardResolution> nested : candidates) {
                    legalPlay(state, player, mandatory, executing(allPoints, id, other, nested)).ifPresent(play -> {
                        legal.add(play);
                        legalAlone.computeIfAbsent(other, card -> new ArrayList<>()).add(nested);
                    });
                }
            });
        }
        List<TwoCards> pairs = new ArrayList<>();
        for (int i = 0; i < mandatory.size(); i++) {
            for (int j = i + 1; j < mandatory.size(); j++) {
                EventCardId first = mandatory.get(i);
                EventCardId second = mandatory.get(j);
                resolutionsByCard.forEach((x, ofX) -> resolutionsByCard.forEach((y, ofY) -> {
                    if (!x.equals(y)) {
                        pairs.add(new TwoCards(ofX, ofY, partners(legalAlone, x), partners(legalAlone, y),
                                (a, b) -> legalPlay(state, player, mandatory,
                                        executing(executing(allPoints, first, x, a), second, y, b))));
                    }
                }));
            }
        }
        legal.addAll(playsOfTwo(pairs));
        return legal;
    }

    /** {@code resolutions} with {@code endDrawsNear} executing {@code other}, itself resolved by {@code nested}. */
    private static Map<EventCardId, EventCardResolution> executing(
            Map<EventCardId, EventCardResolution> resolutions, EventCardId endDrawsNear, EventCardId other,
            Map<EventCardId, EventCardResolution> nested) {
        Map<EventCardId, EventCardResolution> merged = new LinkedHashMap<>(resolutions);
        merged.putAll(nested);
        merged.put(endDrawsNear, new EventCardResolution.ExecuteAnotherEventCardChoice(other));
        return merged;
    }

    /**
     * {@code cards} executed with {@code resolutions}, if legal. A card that stops for another
     * command (Fortified Position, Accelerated Progress) must be the last one named, so when only
     * the order is wrong, each other card is tried last.
     */
    private Optional<Command> legalPlay(
            GameState state, PlayerId player, List<EventCardId> cards,
            Map<EventCardId, EventCardResolution> resolutions) {
        PVector<EventCardId> inOrder = TreePVector.from(cards);
        Command candidate = new Command.PlayEventCard(player, inOrder, resolutions);
        DecideOutcome outcome = Decider.decide(state, catalog, candidate);
        for (int i = 0; i < cards.size() - 1 && outcome instanceof DecideOutcome.Refused refused
                && refused.rejection() instanceof Rejection.IllegalEventCardSelection; i++) {
            candidate = new Command.PlayEventCard(player, inOrder.minus(i).plus(cards.get(i)), resolutions);
            outcome = Decider.decide(state, catalog, candidate);
        }
        return outcome instanceof DecideOutcome.Decided ? Optional.of(candidate) : Optional.empty();
    }

    /**
     * Two cards executed by one command: each one's candidate resolutions, the few of them to try
     * with every resolution of the other card, and the legal play for one of each.
     */
    private record TwoCards(
            List<Map<EventCardId, EventCardResolution>> first, List<Map<EventCardId, EventCardResolution>> second,
            List<Map<EventCardId, EventCardResolution>> firstPartners,
            List<Map<EventCardId, EventCardResolution>> secondPartners,
            BiFunction<Map<EventCardId, EventCardResolution>, Map<EventCardId, EventCardResolution>, Optional<Command>> play) {
    }

    /** How many combinations of two cards' resolutions are offered in full. */
    private static final long EVERY_COMBINATION_UP_TO = 1_000;

    /** How many resolutions of the other card are tried to find one that goes with a given resolution. */
    private static final int PARTNERS_TRIED = 4;

    /**
     * Every combination of the two cards' resolutions while there are few. Two cards that each
     * place units anywhere on a large map have tens of thousands, which takes minutes to list. Then,
     * like the construction commands' canonical payments, this offers a subset: each resolution of
     * either card with one of the other's. Any other combination can still be composed and submitted.
     */
    private static List<Command> playsOfTwo(List<TwoCards> pairs) {
        long combinations = pairs.stream().mapToLong(p -> (long) p.first().size() * p.second().size()).sum();
        Set<Command> legal = new LinkedHashSet<>();
        for (TwoCards pair : pairs) {
            if (combinations <= EVERY_COMBINATION_UP_TO) {
                pair.first().forEach(a -> pair.second().forEach(b -> pair.play().apply(a, b).ifPresent(legal::add)));
                continue;
            }
            for (Map<EventCardId, EventCardResolution> a : pair.first()) {
                pair.secondPartners().stream().flatMap(b -> pair.play().apply(a, b).stream()).findFirst().ifPresent(legal::add);
            }
            for (Map<EventCardId, EventCardResolution> b : pair.second()) {
                pair.firstPartners().stream().flatMap(a -> pair.play().apply(a, b).stream()).findFirst().ifPresent(legal::add);
            }
        }
        return List.copyOf(legal);
    }

    /** A few of the resolutions {@code card} is legal with on its own, evenly spread over all of them. */
    private static List<Map<EventCardId, EventCardResolution>> partners(
            Map<EventCardId, List<Map<EventCardId, EventCardResolution>>> legalAlone, EventCardId card) {
        List<Map<EventCardId, EventCardResolution>> all = legalAlone.getOrDefault(card, List.of());
        int tried = Math.min(all.size(), PARTNERS_TRIED);
        return IntStream.range(0, tried).mapToObj(i -> all.get(i * all.size() / tried)).toList();
    }

    /**
     * Every candidate {@code resolutions} submap that could legally resolve {@code id} for
     * {@code player}, including whatever a recursive effect reaches into <em>and is safe to reveal
     * to {@code player} up front</em>. {@code EventCardDecider.resolveCard} threads the whole
     * {@code Command.PlayEventCard#resolutions} map through every recursive call (Informant's
     * stolen card, The End Draws Near's "execute another"), keyed by whichever concrete card is
     * being resolved at that instant — so a legal command must carry that nested card's own entry
     * up front, not just {@code id}'s. Both of those two targets are already visible to
     * {@code player} before he plays anything (Informant's target sits face-up in an opponent's
     * {@code InPlayArea} — {@code EventCardLocation}'s own Javadoc calls that "fully public"; The
     * End Draws Near's target is one of {@code player}'s own other held cards), so recursing into
     * them adds no new information to what {@code legalCommands(state, player)} hands back.
     * Accelerated Progress's own recursive target — {@code state.eventDeck()}'s top card — is the
     * one case deliberately <em>not</em> handled this way; see the comment at its call site below.
     * A card needing no resolution at all (including every recursive target that itself needs
     * none) yields a single empty-map candidate, the same "empty candidate list contributes
     * nothing" shape the non-recursive designs already relied on.
     *
     * <p>Mirrors {@code resolveCard}'s own event order exactly — {@code id} is first "executed"
     * ({@code Event.EventCardExecuted}, folded via {@code Applier.apply}) before its effect is
     * examined, and each recursive branch's own nested {@code resolveCard} call supplies the
     * target's own {@code EventCardExecuted} — before recursing on the evolved state. This isn't
     * just cosmetic fidelity: it's what makes the recursion provably terminate. Every recursive
     * target is drawn from a pool (whichever cards are currently {@code Revealed}/
     * {@code InPlayArea}) that this same fold immediately shrinks the same way the real engine's
     * own state evolution would, so a card already "used" earlier in the chain can never be
     * reoffered as a later target — without this, a mutual The-End-Draws-Near pair (each offering
     * to execute the other) would recurse forever against a state that never stopped presenting the
     * same candidate.
     */
    private List<Map<EventCardId, EventCardResolution>> recursiveEventCardResolutions(
            GameState state, PlayerId player, EventCardId id) {
        EventCardDef def = catalog.eventCards().get(id);
        EventCardLocation resultLocation = EventCardTurnQuery.resultLocationForExecution(def, player);
        GameState afterExecuted = Applier.apply(state, new Event.EventCardExecuted(player, id, resultLocation));
        for (EventCardEffect effect : def.effects()) {
            // DrawsAndExecutesTopEventCard (Accelerated Progress) is deliberately NOT recursed into
            // here, unlike the two cases below: its target is state.eventDeck()'s top card, which is
            // genuinely hidden from every player (PlayerView blanks eventDeck order) — baking that
            // card's real id, or even just the shape of its resolution, into a Command this method
            // hands back to legalCommands(state, player) would leak it to the querying player before
            // he's actually drawn it. It falls through to the generic no-recursion handling below,
            // which offers it with an empty resolutions map (legal only when the drawn card turns
            // out to need none) — the same one-bit "does the top card need a resolution" exposure
            // this design already had before any recursion was added, not a new leak.
            if (effect instanceof EventCardEffect.StealsAndExecutesOpponentsEventCard) {
                List<EventCardResolution> targets = opponentsEventCardChoices(afterExecuted, player);
                if (targets.isEmpty()) {
                    // Nothing to steal: it executes without effect, taking no resolution.
                    return List.of(Map.of());
                }
                List<Map<EventCardId, EventCardResolution>> combos = new ArrayList<>();
                for (EventCardResolution choice : targets) {
                    EventCardId target = ((EventCardResolution.ChooseOpponentsEventCardChoice) choice).card();
                    for (Map<EventCardId, EventCardResolution> nested :
                            recursiveEventCardResolutions(afterExecuted, player, target)) {
                        Map<EventCardId, EventCardResolution> merged = new LinkedHashMap<>(nested);
                        merged.put(id, choice);
                        combos.add(merged);
                    }
                }
                return combos;
            }
            if (effect instanceof EventCardEffect.OffersConquestPointOrExecutesAnotherEventCard) {
                List<Map<EventCardId, EventCardResolution>> combos = new ArrayList<>();
                for (EventCardResolution choice : endDrawsNearChoices(afterExecuted, player, id)) {
                    if (choice instanceof EventCardResolution.ExecuteAnotherEventCardChoice another) {
                        for (Map<EventCardId, EventCardResolution> nested :
                                recursiveEventCardResolutions(afterExecuted, player, another.card())) {
                            Map<EventCardId, EventCardResolution> merged = new LinkedHashMap<>(nested);
                            merged.put(id, choice);
                            combos.add(merged);
                        }
                    } else {
                        combos.add(Map.of(id, choice));
                    }
                }
                return combos;
            }
        }
        List<EventCardResolution> immediate = candidateEventCardResolutions(afterExecuted, player, id, def);
        if (immediate.isEmpty()) {
            return List.of(Map.of());
        }
        List<Map<EventCardId, EventCardResolution>> combos = new ArrayList<>();
        for (EventCardResolution choice : immediate) {
            combos.add(Map.of(id, choice));
        }
        return combos;
    }

    /**
     * Every {@code EventCardResolution} {@code def} could possibly need, or {@code List.of()}
     * for a card whose effect needs none (the Strategy family's own read-only modifiers, the
     * battle-modifier designs). {@code GainUnits}/{@code GainUnitsOrTransports}: every printed
     * option crossed with every friendly-or-empty area in the galaxy ({@code
     * EventCardDecider.grantUnits}'s own destination legality; over-limit destinations are left for
     * {@code decide} itself to reject, the same "try, then let decide filter" shape {@code
     * legalPlaceOrders} already uses), plus (Invasion Preparation) every distinct-route combination
     * of the printed size for its own transport branch.
     */
    private List<EventCardResolution> candidateEventCardResolutions(
            GameState state, PlayerId player, EventCardId id, EventCardDef def) {
        for (EventCardEffect effect : def.effects()) {
            if (effect instanceof EventCardEffect.GainUnits gainUnits) {
                return gainUnitsChoices(state, player, gainUnits.options());
            }
            if (effect instanceof EventCardEffect.GainUnitsOrTransports gainUnitsOrTransports) {
                List<EventCardResolution> candidates =
                        new ArrayList<>(gainUnitsChoices(state, player, gainUnitsOrTransports.unitOptions()));
                List<RouteId> routes = state.routes().keySet().stream()
                        .sorted(Comparator.comparingInt(RouteId::index))
                        .toList();
                for (Set<RouteId> routeSet : routeCombinations(routes, gainUnitsOrTransports.transportRouteCount())) {
                    candidates.add(new EventCardResolution.GainTransportsChoice(HashTreePSet.from(routeSet)));
                }
                return candidates;
            }
            if (effect instanceof EventCardEffect.DepleteAreas depleteAreas) {
                return depleteAreasChoices(state, depleteAreas);
            }
            if (effect instanceof EventCardEffect.GrantsWorkersAndOptionallyUndepletesArea) {
                return undepleteAreaChoices(state);
            }
            if (effect instanceof EventCardEffect.RelocatesOrGrantsTransports relocatesOrGrants) {
                return relocatesOrGrantsTransportsChoices(state, player, relocatesOrGrants);
            }
            if (effect instanceof EventCardEffect.DestroysTransportsOnChosenRoute) {
                return state.routes().keySet().stream()
                        .sorted(Comparator.comparingInt(RouteId::index))
                        .<EventCardResolution>map(EventCardResolution.ChooseRouteChoice::new)
                        .toList();
            }
            if (effect instanceof EventCardEffect.SwapsZAxisRouteEndpoints) {
                return swapZAxisRouteEndpointsChoices(state);
            }
            if (effect instanceof EventCardEffect.RelocatesUpToNUnitsToAnyPlanet relocatesUnits) {
                return relocateUnitsChoices(state, player, relocatesUnits.maxUnits());
            }
            if (effect instanceof EventCardEffect.GrantsBuildingOrModule grant) {
                return grantsBuildingOrModuleChoices(state, player, grant);
            }
            if (effect instanceof EventCardEffect.GrantsTechnology grant) {
                return grantsTechnologyChoices(state, player, grant);
            }
            if (effect instanceof EventCardEffect.GrantsResourceTokensThenOffersFreeRaceTechnology grant) {
                return resourceTokensAndFreeTechnologyChoices(state, player, grant);
            }
            if (effect instanceof EventCardEffect.DiscardsOpponentsEventCard) {
                return opponentsEventCardChoices(state, player);
            }
            if (effect instanceof EventCardEffect.ExecutesDefendOrder) {
                return defendOrderChoices(state, player);
            }
            if (effect instanceof EventCardEffect.ExecutesUnusedStageIILeadershipCard) {
                return unusedLeadershipCardChoices(state, player, id);
            }
            // StealsAndExecutesOpponentsEventCard and OffersConquestPointOrExecutesAnotherEventCard
            // are recursive (may reach into a nested card's own resolution) and are handled by
            // recursiveEventCardResolutions before it ever falls through to this method.
        }
        return List.of();
    }

    /**
     * (Fortified Position, BW11) every genuinely friendly area in the galaxy, while the shared
     * guard-token supply still has a token — the areas {@code DefendDecider.placementLegality}
     * accepts. Empty when none qualifies, which falls back to the empty-resolution candidate: the
     * card then resolves with no effect.
     */
    private List<EventCardResolution> defendOrderChoices(GameState state, PlayerId player) {
        if (ComponentLimitQuery.guardTokensInPlay(state) >= catalog.guardTokenComponentLimit()) {
            return List.of();
        }
        List<EventCardResolution> candidates = new ArrayList<>();
        for (PlanetId planet : state.planets().keySet().stream().sorted(Comparator.comparing(PlanetId::name)).toList()) {
            PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
            for (int area = 0; area < planetDef.areaCount(); area++) {
                if (ConstructionQuery.isFriendlyArea(state, player, planet, area)) {
                    candidates.add(new EventCardResolution.DefendOrderChoice(planet, area));
                }
            }
        }
        return candidates;
    }

    /**
     * (Saboteur/Informant) Every Event card currently sitting in some other player's own
     * {@code InPlayArea}, in deterministic id order — both designs' identically-shaped target
     * choice.
     */
    private List<EventCardResolution> opponentsEventCardChoices(GameState state, PlayerId player) {
        return state.eventCards().values().stream()
                .filter(card -> card.location() instanceof EventCardLocation.InPlayArea inPlayArea
                        && !inPlayArea.player().equals(player))
                .map(EventCard::id)
                .sorted(Comparator.comparingInt(EventCardId::index))
                .<EventCardResolution>map(EventCardResolution.ChooseOpponentsEventCardChoice::new)
                .toList();
    }

    /**
     * (The End Draws Near) The conquest-point branch, plus one execute-another choice per
     * other card {@code player} currently holds {@code Revealed} this Step 8 turn (excluding {@code
     * self}) — over-broad relative to {@code decide}'s own "must still be Revealed when resolved"
     * check, the same "enumerate broadly, let decide filter" shape every other candidate generator
     * here uses.
     */
    private List<EventCardResolution> endDrawsNearChoices(GameState state, PlayerId player, EventCardId self) {
        List<EventCardResolution> candidates = new ArrayList<>();
        candidates.add(new EventCardResolution.GainConquestPointChoice());
        for (EventCardId other : EventCardTurnQuery.heldRevealedCards(state, player)) {
            if (!other.equals(self)) {
                candidates.add(new EventCardResolution.ExecuteAnotherEventCardChoice(other));
            }
        }
        return candidates;
    }

    /**
     * (Base Construction/Brilliant Engineering) Every catalog building, then every catalog
     * module (the same deterministic order {@link #legalPurchaseBuildingOrModule} uses), each
     * against one canonical payment — the full cost, or ({@code effect.free()}) an empty payment,
     * or (otherwise) one canonical-discounted payment — a no-op skip when none of those is
     * affordable. {@code decide} rejects a race/level/space-illegal building or module the same
     * "try, then let decide filter" way every other candidate generator here does.
     */
    private List<EventCardResolution> grantsBuildingOrModuleChoices(
            GameState state, PlayerId player, EventCardEffect.GrantsBuildingOrModule effect) {
        List<EventCardResolution> candidates = new ArrayList<>();
        for (BuildingDefId id : catalog.buildings().keySet().stream()
                .sorted(Comparator.comparing(BuildingDefId::key)).toList()) {
            Optional<Map<ResourceCardId, Integer>> payment = effect.free()
                    ? Optional.of(Map.of())
                    : canonicalDiscountedPayment(state, player, catalog.buildings().get(id).cost());
            if (payment.isEmpty()) {
                continue;
            }
            candidates.add(new EventCardResolution.PurchaseBuildingOrModuleChoice(
                    new Command.PurchaseBuildingOrModule.Upgrade.Building(id), new Payment(payment.get())));
        }
        for (ModuleDefId id : catalog.modules().keySet().stream()
                .sorted(Comparator.comparing(ModuleDefId::race).thenComparing(ModuleDefId::type)).toList()) {
            Optional<Map<ResourceCardId, Integer>> payment = effect.free()
                    ? Optional.of(Map.of())
                    : canonicalDiscountedPayment(state, player, catalog.modules().get(id).cost());
            if (payment.isEmpty()) {
                continue;
            }
            candidates.add(new EventCardResolution.PurchaseBuildingOrModuleChoice(
                    new Command.PurchaseBuildingOrModule.Upgrade.Module(id), new Payment(payment.get())));
        }
        return candidates;
    }

    /**
     * (Technological Advance/Technological Breakthrough) Every distinct technology design
     * still in {@code player}'s own {@code Player.technologyDeck} (the same deterministic name
     * order {@link #legalPurchaseTechnology} uses), each against one canonical payment, crossed with
     * both values of {@code addOneToHand} — {@code decide} rejects the {@code true} branch outright
     * for a {@code TechnologyOutcome.PermanentPlayAreaEffect} design.
     */
    private List<EventCardResolution> grantsTechnologyChoices(
            GameState state, PlayerId player, EventCardEffect.GrantsTechnology effect) {
        Player p = state.players().get(player);
        List<CardDef.TechnologyCard> owned = p.technologyDeck().stream()
                .map(id -> (CardDef.TechnologyCard) catalog.cards().get(id))
                .toList();
        List<String> techNames = owned.stream().map(CardDef.TechnologyCard::techName).distinct().sorted().toList();

        List<EventCardResolution> candidates = new ArrayList<>();
        for (String techName : techNames) {
            Cost cost = owned.stream()
                    .filter(tech -> tech.techName().equals(techName))
                    .findFirst().orElseThrow().cost();
            Optional<Map<ResourceCardId, Integer>> payment =
                    effect.free() ? Optional.of(Map.of()) : canonicalDiscountedPayment(state, player, cost);
            if (payment.isEmpty()) {
                continue;
            }
            candidates.add(new EventCardResolution.PurchaseTechnologyChoice(techName, new Payment(payment.get()), false));
            candidates.add(new EventCardResolution.PurchaseTechnologyChoice(techName, new Payment(payment.get()), true));
        }
        return candidates;
    }

    /**
     * (Encrypted Data Chip/Xel'Naga Artifact) Each legal chosen-token type (or none, when the card
     * grants no chosen tokens), crossed with declining the free technology and — only while
     * {@code player}'s own race's named technology is still in his Technology deck — taking it.
     */
    private List<EventCardResolution> resourceTokensAndFreeTechnologyChoices(
            GameState state, PlayerId player, EventCardEffect.GrantsResourceTokensThenOffersFreeRaceTechnology effect) {
        Player p = state.players().get(player);
        String techName = effect.technologyByRace().get(p.faction().race());
        boolean technologyAvailable = techName != null && p.technologyDeck().stream()
                .anyMatch(id -> catalog.cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals(techName));
        List<Optional<ResourceType>> tokenTypes = effect.tokensOfChosenType() > 0
                ? List.of(Optional.of(ResourceType.MINERAL), Optional.of(ResourceType.GAS))
                : List.of(Optional.empty());
        List<EventCardResolution> candidates = new ArrayList<>();
        for (Optional<ResourceType> tokenType : tokenTypes) {
            candidates.add(new EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice(tokenType, false));
            if (technologyAvailable) {
                candidates.add(new EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice(tokenType, true));
            }
        }
        return candidates;
    }

    /**
     * (Card-funded one-resource discount) One canonical payment for {@code cost} reduced by exactly
     * one resource — mineral preferred, then gas — falling back to the full {@code cost} when
     * nothing is discountable (a zero-cost item) or the discounted price somehow isn't payable.
     * {@link Optional#empty()} if {@code player} can't afford any of them. Mirrors {@code
     * BuildDecider#paysCost}'s own "full cost, or one mineral or one gas less, never both" shape.
     *
     * <p><b>The DISCOUNTED price is tried first — sc-boardgame/ui-browser#21</b>
     * (<i>"the suggested payments in the console were 1 gas even though I had 1 discount"</i>,
     * buying Cloaking Field via Technological Advance). This used to try the full price first and
     * fall back to the discounted one only when the full price was unaffordable, on the reasoning
     * that "the discount is optional — never a requirement to use it". That ordering is right for
     * {@code SPO-BG-060}'s special-BUILD-order discount, where claiming it burns {@code
     * Frame.BuildFrame.specialDiscountUsed} — one per order, genuinely worth saving for a pricier
     * item ({@link #pricings} offers both prices there, precisely so the client can choose).
     *
     * <p>A CARD-funded grant has no such scarcity. Technological Advance / Base Construction are
     * spent the moment they are executed, whether or not the discount is used, so there is nothing
     * to save it for and the full price is strictly worse for the player — it costs a worker for
     * nothing. Every caller of this method is one of those three card-funded grants (the two
     * {@code GrantsBuildingOrModule} branches and {@code GrantsTechnology}); the special-order path
     * uses {@link #strictlyDiscountedPayment} instead and is untouched by this ordering.
     *
     * <p>Force mining is this whole chain's last resort, not each branch's own: BOTH prices are
     * tried without force mining anything before EITHER is tried with it, so a payment that
     * deplete-flips no card always wins over one that does, even when the depleting one is the
     * cheaper of the two. Within each force-mining tier the discounted price still comes first, for
     * the same reason it does in the first tier.
     */
    private Optional<Map<ResourceCardId, Integer>> canonicalDiscountedPayment(GameState state, PlayerId player, Cost cost) {
        return discountedPayment(state, player, cost, false)
                .or(() -> payment(state, player, cost, false))
                .or(() -> discountedPayment(state, player, cost, true))
                .or(() -> payment(state, player, cost, true));
    }

    /**
     * ({@code SPO-BG-060}) One canonical payment for {@code cost} reduced by exactly one resource —
     * mineral preferred, then gas, matching {@code BuildDecider#paysCost}'s own "one mineral or one
     * gas less, never both". Unlike {@link #canonicalDiscountedPayment} this never falls back to the
     * full price: it answers "what does claiming the discount actually buy", so a caller can pair it
     * with {@code useSpecialDiscount = true} without burning the order's one discount on a payment
     * that didn't need it. {@link Optional#empty()} when nothing is discountable ({@code cost} is
     * already free in both resources) or when even the discounted amount is unaffordable. A cost of
     * one mineral discounts to nothing at all — an empty payment map, which is a legal payment, not
     * a missing one.
     *
     * <p>Both discount branches are tried without force mining before either is tried with it: the
     * gas-discounted price paid out of ordinary capacity is a better offer than the mineral-
     * discounted one that has to deplete a card for it, and the two branches are the player's own
     * implicit choice anyway, never a field of the command.
     */
    private Optional<Map<ResourceCardId, Integer>> strictlyDiscountedPayment(
            GameState state, PlayerId player, Cost cost) {
        return discountedPayment(state, player, cost, false)
                .or(() -> discountedPayment(state, player, cost, true));
    }

    /** {@link #strictlyDiscountedPayment}'s two branches — one mineral off, then one gas off — at one force-mine depth. */
    private Optional<Map<ResourceCardId, Integer>> discountedPayment(
            GameState state, PlayerId player, Cost cost, boolean forceMining) {
        if (cost.mineral() > 0) {
            Optional<Map<ResourceCardId, Integer>> payment =
                    payment(state, player, new Cost(cost.mineral() - 1, cost.gas()), forceMining);
            if (payment.isPresent()) {
                return payment;
            }
        }
        if (cost.gas() > 0) {
            return payment(state, player, new Cost(cost.mineral(), cost.gas() - 1), forceMining);
        }
        return Optional.empty();
    }

    /**
     * ({@code SPO-BG-060}) The one or two ways a construction candidate costing {@code cost} may be
     * priced under the currently-open {@code frame}: the full price (never claiming the discount),
     * and — only while {@code frame} belongs to a special order that hasn't already claimed its one
     * discount, exactly {@code BuildDecider#discountPrecondition}'s own gate — one strictly
     * discounted price claiming it. Either may be absent when {@code player} can't afford it; both
     * are offered when both are legal, since a client groups the two by {@code useSpecialDiscount}
     * and shows them as distinct choices. This is the same "try every small enumerable degree of
     * freedom" shape {@link #legalPlaceOrders} gives {@code PlaceOrder}'s own {@code special} flag —
     * bounded here to at most two pricings per candidate by the same one-canonical-payment
     * convention this class's {@code generate} javadoc documents.
     *
     * <p>Each price falls back to force mining on its own ({@link #canonicalPayment} for the full
     * price, {@link #strictlyDiscountedPayment} for the discounted one), so the two are independent:
     * a candidate may be offered force-mined at its full price and not force-mined at its discounted
     * price, which is exactly the choice worth showing — deplete a card, or spend the order's one
     * discount. Neither ever force mines while the other price's own assignment could have paid it
     * without depleting anything, because neither substitutes for the other: both are offered.
     */
    private List<Pricing> pricings(GameState state, PlayerId player, Frame.BuildFrame frame, Cost cost) {
        List<Pricing> pricings = new ArrayList<>();
        canonicalPayment(state, player, cost)
                .ifPresent(workers -> pricings.add(new Pricing(new Payment(workers), false)));
        tokenAssistedPayment(state, player, cost, this::canonicalPayment)
                .ifPresent(payment -> pricings.add(new Pricing(payment, false)));
        if (SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet()) && !frame.specialDiscountUsed()) {
            strictlyDiscountedPayment(state, player, cost)
                    .ifPresent(workers -> pricings.add(new Pricing(new Payment(workers), true)));
            tokenAssistedPayment(state, player, cost, this::strictlyDiscountedPayment)
                    .ifPresent(payment -> pricings.add(new Pricing(payment, true)));
        }
        return pricings;
    }

    /** One {@code (payment, useSpecialDiscount)} pairing a construction command is offered at. See {@link #pricings}. */
    private record Pricing(Payment payment, boolean useSpecialDiscount) {
    }

    /**
     * Every resource-providing, not-yet-{@code FULLY_DEPLETED} area alone, plus (only when
     * {@code effect.optional()}) the empty selection and one full-size combination — a
     * representative sample rather than every subset, the same "try, then let decide filter"
     * non-exhaustive shape {@link #gainUnitsChoices} already accepts for a unit-gift's own bundles.
     */
    private List<EventCardResolution> depleteAreasChoices(GameState state, EventCardEffect.DepleteAreas effect) {
        List<ResourceCardId.AreaResourceCardId> eligible = catalog.resourceCards().keySet().stream()
                .filter(area -> state.planets().containsKey(area.planet()))
                .filter(area -> depletionOf(state, area) != Depletion.FULLY_DEPLETED)
                .sorted(Comparator.comparing((ResourceCardId.AreaResourceCardId a) -> a.planet().name())
                        .thenComparingInt(ResourceCardId.AreaResourceCardId::areaIndex))
                .toList();
        List<EventCardResolution> candidates = new ArrayList<>();
        if (effect.optional()) {
            candidates.add(new EventCardResolution.DepleteAreasChoice(HashTreePSet.empty()));
        }
        for (ResourceCardId.AreaResourceCardId area : eligible) {
            candidates.add(new EventCardResolution.DepleteAreasChoice(HashTreePSet.singleton(area)));
        }
        if (effect.maxAreas() > 1 && eligible.size() >= effect.maxAreas()) {
            candidates.add(new EventCardResolution.DepleteAreasChoice(
                    HashTreePSet.from(eligible.subList(0, effect.maxAreas()))));
        }
        return candidates;
    }

    private static Depletion depletionOf(GameState state, ResourceCardId.AreaResourceCardId area) {
        return state.planets().get(area.planet()).depletion().get(area.areaIndex());
    }

    /**
     * (Inspiring Leadership, BW11) one candidate per unused, offered Stage II card of {@code
     * player}'s own faction, crossed with every placement its effect could need — every area of
     * every placed planet (and, for a hero with no unbuilt figure left, every own figure of that
     * type to destroy for it) for a hero or Cerebrate Doggath's token, every set of eligible areas of
     * the owed size for Tactical Mastery's tokens — or a placement-free candidate when the card
     * needs none or has nowhere legal to put it. {@code decide} filters the illegal placements out,
     * the same "try, then let decide filter" shape {@link #gainUnitsChoices} uses.
     */
    private List<EventCardResolution> unusedLeadershipCardChoices(GameState state, PlayerId player, EventCardId id) {
        Player p = state.players().get(player);
        List<EventCardResolution> candidates = new ArrayList<>();
        List<LeadershipCardId> unused = catalog.leadershipCards().keySet().stream()
                .filter(card -> card.faction() == p.faction() && card.stage() == Stage.II
                        && !p.chosenLeadershipCards().contains(card))
                .sorted(Comparator.comparingInt(LeadershipCardId::index))
                .toList();
        for (LeadershipCardId card : unused) {
            LeadershipCardDef def = catalog.leadershipCards().get(card);
            if (!LeadershipCardOfferingQuery.isOffered(state, def)) {
                continue;
            }
            GameState executed = Applier.apply(
                    state, new Event.UnusedLeadershipCardExecuted(player, id, card, def.keepInPlayArea()));
            List<PVector<EventCardResolution.ExecuteLeadershipCardChoice.Placement>> placementSets = new ArrayList<>();
            LeadershipCardEffect effect = def.effects().get(0);
            if (effect instanceof LeadershipCardEffect.GrantsHero grant
                    && LeadershipChoiceQuery.hasLegalHeroPlacement(executed, catalog, player, grant.figure())) {
                List<Optional<UnitId>> destroyOptions = new ArrayList<>();
                if (ComponentLimitQuery.unitsInPlay(executed, player, grant.figure())
                        < ComponentLimitQuery.unitComponentLimit(state, catalog, player, grant.figure())) {
                    destroyOptions.add(Optional.empty());
                } else {
                    executed.units().values().stream()
                            .filter(unit -> unit.id().owner().equals(player)
                                    && unit.id().type().equals(grant.figure()) && unit.inArea().isPresent())
                            .map(unit -> Optional.of(unit.id()))
                            .forEach(destroyOptions::add);
                }
                for (var area : everyArea(executed)) {
                    for (Optional<UnitId> destroy : destroyOptions) {
                        placementSets.add(TreePVector.singleton(new EventCardResolution.ExecuteLeadershipCardChoice
                                .Placement(area.planet(), area.areaIndex(), destroy)));
                    }
                }
            } else if (effect instanceof LeadershipCardEffect.PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay grant
                    && LeadershipChoiceQuery.hasLegalInstallationArea(executed, catalog, player, grant.installation())) {
                for (var area : everyArea(executed)) {
                    placementSets.add(TreePVector.singleton(area));
                }
            } else if (effect instanceof LeadershipCardEffect.PlacesConquestPointTokensAtResolution) {
                int owed = LeadershipChoiceQuery.conquestPointTokensOwed(executed, catalog, player);
                List<EventCardResolution.ExecuteLeadershipCardChoice.Placement> eligible = everyArea(executed).stream()
                        .filter(area -> LeadershipChoiceQuery.isEligibleConquestPointTokenArea(
                                executed, catalog, area.planet(), area.areaIndex()))
                        .toList();
                placementSets.addAll(placementCombinations(eligible, owed));
            } else {
                placementSets.add(TreePVector.empty());
            }
            for (var placements : placementSets) {
                candidates.add(new EventCardResolution.ExecuteLeadershipCardChoice(card, placements));
            }
        }
        return candidates;
    }

    /** Every area of every placed planet, in planet-then-area order, as a placement with no destroy target. */
    private List<EventCardResolution.ExecuteLeadershipCardChoice.Placement> everyArea(GameState state) {
        List<EventCardResolution.ExecuteLeadershipCardChoice.Placement> areas = new ArrayList<>();
        for (PlanetId planet : GalaxyPlacementQuery.placedPlanets(state)) {
            int areaCount = catalog.planets().get(new PlanetDefId(planet.name())).areaCount();
            for (int area = 0; area < areaCount; area++) {
                areas.add(new EventCardResolution.ExecuteLeadershipCardChoice.Placement(planet, area, Optional.empty()));
            }
        }
        return areas;
    }

    /** Every {@code size}-element subset of {@code areas}, each in {@code areas}' own order. */
    private static List<PVector<EventCardResolution.ExecuteLeadershipCardChoice.Placement>> placementCombinations(
            List<EventCardResolution.ExecuteLeadershipCardChoice.Placement> areas, int size) {
        List<PVector<EventCardResolution.ExecuteLeadershipCardChoice.Placement>> combos = new ArrayList<>();
        if (size == 0) {
            combos.add(TreePVector.empty());
            return combos;
        }
        for (int i = 0; i <= areas.size() - size; i++) {
            for (var rest : placementCombinations(areas.subList(i + 1, areas.size()), size - 1)) {
                combos.add(rest.plus(0, areas.get(i)));
            }
        }
        return combos;
    }

    /** (Rich Vein) Declining the optional undeplete, plus one choice per currently-{@code PARTIALLY_DEPLETED} area. */
    private List<EventCardResolution> undepleteAreaChoices(GameState state) {
        List<EventCardResolution> candidates = new ArrayList<>();
        candidates.add(new EventCardResolution.UndepleteAreaChoice(Optional.empty()));
        for (ResourceCardId.AreaResourceCardId area : catalog.resourceCards().keySet().stream()
                .filter(a -> state.planets().containsKey(a.planet()))
                .sorted(Comparator.comparing((ResourceCardId.AreaResourceCardId a) -> a.planet().name())
                        .thenComparingInt(ResourceCardId.AreaResourceCardId::areaIndex))
                .toList()) {
            if (depletionOf(state, area) == Depletion.PARTIALLY_DEPLETED) {
                candidates.add(new EventCardResolution.UndepleteAreaChoice(Optional.of(area)));
            }
        }
        return candidates;
    }

    /**
     * (Emergency Rerouting) Every {@code effect.grantedTransportCount()}-route combination
     * for the "gain" branch (exactly {@link #gainUnitsOrTransports}'s own transport-branch reuse),
     * plus the "relocate" branch's own "move none" and every single-transport relocation of one of
     * {@code player}'s own transports to one other route — a representative, non-exhaustive sample
     * of the relocate branch's own multi-transport space, the same reasoning {@link
     * #depleteAreasChoices} documents.
     */
    private List<EventCardResolution> relocatesOrGrantsTransportsChoices(
            GameState state, PlayerId player, EventCardEffect.RelocatesOrGrantsTransports effect) {
        List<RouteId> routes = state.routes().keySet().stream()
                .sorted(Comparator.comparingInt(RouteId::index))
                .toList();
        List<EventCardResolution> candidates = new ArrayList<>();
        for (Set<RouteId> routeSet : routeCombinations(routes, effect.grantedTransportCount())) {
            candidates.add(new EventCardResolution.GainTransportsChoice(HashTreePSet.from(routeSet)));
        }
        candidates.add(new EventCardResolution.RelocateTransportsChoice(Map.of()));
        List<TransportId> owned = state.transports().values().stream()
                .filter(t -> t.id().owner().equals(player))
                .map(Transport::id)
                .sorted(Comparator.comparingInt(TransportId::index))
                .toList();
        for (TransportId transportId : owned) {
            RouteId currentRoute = state.transports().get(transportId).route();
            for (RouteId route : routes) {
                if (!route.equals(currentRoute)) {
                    candidates.add(new EventCardResolution.RelocateTransportsChoice(Map.of(transportId, route)));
                }
            }
        }
        return candidates;
    }

    /**
     * (Navigation Error) Every distinct pair of z-axis routes, crossed with all four
     * major/minor end combinations.
     */
    private List<EventCardResolution> swapZAxisRouteEndpointsChoices(GameState state) {
        List<RouteId> zAxisRoutes = state.routes().entrySet().stream()
                .filter(entry -> entry.getValue() instanceof NavigationRoute.ZAxisRoute)
                .map(Map.Entry::getKey)
                .sorted(Comparator.comparingInt(RouteId::index))
                .toList();
        List<EventCardResolution> candidates = new ArrayList<>();
        for (int i = 0; i < zAxisRoutes.size(); i++) {
            for (int j = 0; j < zAxisRoutes.size(); j++) {
                if (i == j) {
                    continue;
                }
                RouteId routeA = zAxisRoutes.get(i);
                RouteId routeB = zAxisRoutes.get(j);
                for (boolean majorA : List.of(true, false)) {
                    for (boolean majorB : List.of(true, false)) {
                        candidates.add(new EventCardResolution.SwapZAxisRouteEndpointsChoice(routeA, majorA, routeB, majorB));
                    }
                }
            }
        }
        return candidates;
    }

    /**
     * (Surprise Assault) The "move none" choice, plus every subset of size 1..{@code
     * maxUnits} of a single source area's own units belonging to {@code player}, crossed with
     * every friendly-or-empty destination area of the galaxy — {@link #gainUnitsChoices}'s own
     * "cross every option with every destination" shape, generalized to unit subsets instead of
     * printed OR-branches.
     */
    private List<EventCardResolution> relocateUnitsChoices(GameState state, PlayerId player, int maxUnits) {
        List<PlanetId> destinationPlanets = state.planets().keySet().stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();
        List<EventCardResolution> candidates = new ArrayList<>();
        if (!destinationPlanets.isEmpty()) {
            candidates.add(new EventCardResolution.RelocateUnitsChoice(TreePVector.empty(), destinationPlanets.get(0), 0));
        }
        Map<List<Object>, List<UnitId>> byArea = new LinkedHashMap<>();
        for (Unit unit : state.units().values()) {
            if (UnitQuery.controllerOf(unit).equals(player) && unit.inArea().isPresent()) {
                UnitLocation.InArea location = unit.inArea().get();
                byArea.computeIfAbsent(List.of(location.planet(), location.areaIndex()), k -> new ArrayList<>()).add(unit.id());
            }
        }
        for (List<UnitId> unitsInArea : byArea.values()) {
            unitsInArea.sort(Comparator.comparing(UnitId::toString));
            for (Set<UnitId> subset : subsetsUpToSize(unitsInArea, maxUnits)) {
                if (subset.isEmpty()) {
                    continue;
                }
                PVector<UnitId> unitVector = TreePVector.from(subset.stream()
                        .sorted(Comparator.comparing(UnitId::toString)).toList());
                for (PlanetId destPlanet : destinationPlanets) {
                    PlanetDef planetDef = catalog.planets().get(new PlanetDefId(destPlanet.name()));
                    for (int area = 0; area < planetDef.unitLimitPerArea().size(); area++) {
                        if (ConstructionQuery.isFriendlyOrEmptyArea(state, player, destPlanet, area)) {
                            candidates.add(new EventCardResolution.RelocateUnitsChoice(unitVector, destPlanet, area));
                        }
                    }
                }
            }
        }
        return candidates;
    }

    /** Every non-empty subset of {@code items} up to {@code maxSize} elements, plus the empty subset. */
    private static <T> List<Set<T>> subsetsUpToSize(List<T> items, int maxSize) {
        List<Set<T>> subsets = new ArrayList<>();
        subsets.add(Set.of());
        for (int size = 1; size <= Math.min(maxSize, items.size()); size++) {
            subsets.addAll(routeCombinations(items, size));
        }
        return subsets;
    }

    /**
     * Every printed option of {@code options}, crossed with every friendly-or-empty area of the galaxy
     * and every way to destroy own units for it where it does not fit otherwise ({@code UNIT-BG-090}).
     */
    private List<EventCardResolution> gainUnitsChoices(GameState state, PlayerId player, PVector<UnitGiftOption> options) {
        List<EventCardResolution> candidates = new ArrayList<>();
        List<PlanetId> planets = state.planets().keySet().stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();
        for (int optionIndex = 0; optionIndex < options.size(); optionIndex++) {
            for (PlanetId planet : planets) {
                PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
                for (int area = 0; area < planetDef.unitLimitPerArea().size(); area++) {
                    if (ConstructionQuery.isFriendlyOrEmptyArea(state, player, planet, area)) {
                        for (PSet<UnitId> destroyed : UnitGiftQuery.waysToFit(
                                state, catalog, player, options.get(optionIndex), planet, area)) {
                            candidates.add(new EventCardResolution.GainUnitsChoice(optionIndex, planet, area, destroyed));
                        }
                    }
                }
            }
        }
        return candidates;
    }

    /** Every {@code size}-element subset of {@code items}, no repeats — the space Invasion Preparation's own "two different routes" ranges over. */
    private static <T> List<Set<T>> routeCombinations(List<T> items, int size) {
        List<Set<T>> combos = new ArrayList<>();
        routeCombinationsInto(items, size, 0, new LinkedHashSet<>(), combos);
        return combos;
    }

    private static <T> void routeCombinationsInto(
            List<T> items, int size, int start, Set<T> partial, List<Set<T>> out) {
        if (partial.size() == size) {
            out.add(new LinkedHashSet<>(partial));
            return;
        }
        for (int i = start; i < items.size(); i++) {
            partial.add(items.get(i));
            routeCombinationsInto(items, size, i + 1, partial, out);
            partial.remove(items.get(i));
        }
    }

    /** {@code RuleId.REGR_BG_140}: tried unconditionally; {@code decide} refuses it if {@code player} holds a mandatory card. */
    private List<Command> legalDeclineEventCards(GameState state, PlayerId player) {
        Command candidate = new Command.DeclineEventCards(player);
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided
                ? List.of(candidate) : List.of();
    }

    /**
     * (Accelerated Progress) Offered only while {@code EventCardTurnQuery#pendingRecursiveResolution}
     * names a card for {@code player} — the follow-up to a {@code Command.PlayEventCard} whose own
     * recursive effect already drew and revealed it. Unlike Accelerated Progress's own top-level
     * draw (deliberately never enumerated with a resolution — see {@code
     * recursiveEventCardResolutions}'s own Javadoc), the pending card here is safe to recurse into:
     * {@code Event.EventCardDrawnForImmediateExecution} already revealed its identity to
     * {@code player} before {@code legalCommands} was ever asked, so this is exactly the same
     * "target already known to the querying player" shape Informant/The End Draws Near's own
     * recursion relies on.
     */
    private List<Command> legalResolveDrawnEventCard(GameState state, PlayerId player) {
        Optional<EventCardId> pending = EventCardTurnQuery.pendingRecursiveResolution(state, player);
        if (pending.isEmpty()) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (Map<EventCardId, EventCardResolution> resolutions :
                recursiveEventCardResolutions(state, player, pending.get())) {
            Command candidate = new Command.ResolveDrawnEventCard(player, pending.get(), resolutions);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * {@code RuleId.REGR_BG_180}: like the five construction commands (see this class's {@code
     * generate} javadoc), {@code Command.DiscardCombatCards}' own {@code cards} field is an
     * unbounded choice — any subset of a player's hand — so only one canonical, non-exhaustive
     * discard is offered per player still on the open {@code Frame.RegroupingFrame.owesDiscard}
     * roster: his lowest-{@code CardId} cards, exactly as many as needed to reach his hand limit,
     * never more.
     */
    private List<Command> legalDiscardCombatCards(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.owesDiscard().contains(player)) {
            return List.of();
        }
        Player p = state.players().get(player);
        int limit = EventCardTurnQuery.combatCardHandLimit(state, catalog, player);
        int toDiscard = p.hand().size() - limit;
        if (toDiscard <= 0) {
            return List.of();
        }
        List<CardId> sortedHand = p.hand().stream().sorted(Comparator.comparingInt(CardId::index)).toList();
        Set<CardId> cards = new LinkedHashSet<>(sortedHand.subList(0, toDiscard));
        Command candidate = new Command.DiscardCombatCards(player, cards);
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided
                ? List.of(candidate) : List.of();
    }

    /**
     * (Storage Facilities, {@code RuleId.RES_BW_105}) like the five construction commands, {@code
     * Command.ChooseRegroupingResourceTokens.tokens}' own type split is an unbounded choice, so
     * only two canonical, non-exhaustive candidates are offered per player still on the open
     * {@code Frame.RegroupingFrame.pendingResourceTokenChoices} roster: the full legal amount as
     * all mineral, or all gas.
     */
    private List<Command> legalChooseRegroupingResourceTokens(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingResourceTokenChoices().contains(player)) {
            return List.of();
        }
        var grant = LeadershipChoiceQuery.resourceTokenGrantEffect(state, catalog, player);
        if (grant.isEmpty()) {
            return List.of();
        }
        Player p = state.players().get(player);
        int cap = Math.min(p.workerPool().available(), grant.get().maxPerRegroupingPhase());
        List<Command> legal = new ArrayList<>();
        for (ResourceType type : ResourceType.values()) {
            Command candidate = new Command.ChooseRegroupingResourceTokens(player, Map.of(type, cap));
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * (Riches Of Aiur) offers two canonical candidates per player still on the open {@code
     * Frame.RegroupingFrame.pendingUndepleteChoices} roster: declining (an empty set) and
     * undepleting every one of his own {@code Depletion.PARTIALLY_DEPLETED} Resource cards, up to
     * the card's own printed cap.
     */
    private List<Command> legalUndepleteResourceCards(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingUndepleteChoices().contains(player)) {
            return List.of();
        }
        var effect = LeadershipChoiceQuery.undepleteEffect(state, catalog, player);
        if (effect.isEmpty()) {
            return List.of();
        }
        List<ResourceCardId.AreaResourceCardId> eligible = new ArrayList<>();
        for (var entry : state.resourceCards().entrySet()) {
            ResourceCardId.AreaResourceCardId area = entry.getKey();
            if (!entry.getValue().owner().equals(Optional.of(player))) {
                continue;
            }
            var planet = state.planets().get(area.planet());
            if (planet != null && planet.depletion().get(area.areaIndex()) == Depletion.PARTIALLY_DEPLETED) {
                eligible.add(area);
            }
            if (eligible.size() >= effect.get().maxCardsPerRegroupingPhase()) {
                break;
            }
        }
        List<Command> legal = new ArrayList<>();
        legal.add(new Command.UndepleteResourceCards(player, HashTreePSet.empty()));
        if (!eligible.isEmpty()) {
            legal.add(new Command.UndepleteResourceCards(player, HashTreePSet.from(eligible)));
        }
        return legal;
    }

    /**
     * (Warp Gate) for the card's own holder, still on the open {@code Frame.RegroupingFrame
     * .pendingWarpGateRelocationChoices} roster, tries moving every unit currently sharing his Warp
     * Gate installation's own area into each area of every placed planet — one canonical "move them
     * all together" candidate per destination area, not every subset.
     */
    private List<Command> legalUseWarpGateRelocation(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingWarpGateRelocationChoices().contains(player)) {
            return List.of();
        }
        var effect = LeadershipChoiceQuery.warpGateRelocationEffect(state, catalog, player);
        if (effect.isEmpty()) {
            return List.of();
        }
        var installation = LeadershipChoiceQuery.installationOf(state, player, effect.get().installation());
        if (installation.isEmpty()) {
            return List.of();
        }
        Set<UnitId> held = new LinkedHashSet<>();
        for (Unit unit : state.units().values()) {
            if (UnitQuery.controllerOf(unit).equals(player)
                    && UnitLocationQuery.isInArea(unit, installation.get().planet(), installation.get().areaIndex())) {
                held.add(unit.id());
            }
        }
        if (held.isEmpty()) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (PlanetId planet : GalaxyPlacementQuery.placedPlanets(state)) {
            PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
            for (int area = 0; area < def.areaCount(); area++) {
                Command candidate = new Command.UseWarpGateRelocation(player, HashTreePSet.from(held), planet, area);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /** (Warp Gate) tried unconditionally for every player on the open roster; {@code decide} refuses it otherwise. */
    private List<Command> legalDeclineWarpGateRelocation(GameState state, PlayerId player) {
        Command command = new Command.DeclineWarpGateRelocation(player);
        return Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided ? List.of(command) : List.of();
    }

    /**
     * (BW11, Scorched Earth Policy) every eligible unit type × placed planet × area, filtered by
     * {@code decide}, while {@code player} owes a free placement.
     */
    private List<Command> legalPlaceFreeLeadershipUnits(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || frame.pendingFreeUnitPlacement().isEmpty()
                || !frame.pendingFreeUnitPlacement().get().player().equals(player)) {
            return List.of();
        }
        var effect = TerranLeadershipQuery.freeUnitEffect(catalog, frame.pendingFreeUnitPlacement().get().card());
        List<PlanetId> planets = GalaxyPlacementQuery.placedPlanets(state).stream()
                .sorted(Comparator.comparing(PlanetId::name)).toList();
        List<Command> legal = new ArrayList<>();
        for (UnitDefId unit : effect.eligibleUnits()) {
            for (PlanetId planet : planets) {
                PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
                for (int area = 0; area < def.areaCount(); area++) {
                    Command candidate = new Command.PlaceFreeLeadershipUnit(player, unit, planet, area);
                    if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                        legal.add(candidate);
                    }
                }
            }
        }
        return legal;
    }

    /** (BW11, Psi-Disruptor) every planet holding a unit {@code player} controls, while he owes the planet choice. */
    private List<Command> legalChoosePsiDisruptorPlanets(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !(frame.pendingPsiDisruptor().orElse(null) instanceof Frame.PendingPsiDisruptor.ChoosingPlanet choosing)
                || !choosing.player().equals(player)) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (PlanetId planet : TerranLeadershipQuery.planetsWithControlledUnits(state, player)) {
            Command candidate = new Command.ChoosePsiDisruptorPlanet(player, planet);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * (BW11, Psi-Disruptor, {@code BTL-BG-300}) one candidate per legal destination, naming every
     * unit {@code player} controls on the chosen planet in id order — the same "one canonical
     * ordering" {@link #legalRetreats} offers rather than every permutation.
     */
    private List<Command> legalRetreatsFromPsiDisruptor(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !(frame.pendingPsiDisruptor().orElse(null) instanceof Frame.PendingPsiDisruptor.Retreating retreating)
                || retreating.retreatQueue().isEmpty() || !retreating.retreatQueue().get(0).equals(player)) {
            return List.of();
        }
        List<UnitId> units = TerranLeadershipQuery.unitsControlledOnPlanet(state, player, retreating.planet());
        List<Command> legal = new ArrayList<>();
        for (TerranLeadershipQuery.RetreatDestination destination
                : TerranLeadershipQuery.psiDisruptorRetreatDestinations(state, catalog, player, retreating.planet())) {
            Command candidate =
                    new Command.RetreatFromPsiDisruptor(player, units, destination.route(), destination.areaIndex());
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * (BW10.1, {@code HERO-BW-020}/{@code 040}/{@code 050}) for {@code player} still on the open
     * {@code Frame.RegroupingFrame.pendingHeroPlacements} roster, tries placing his own granted
     * figure in every area of every placed planet, with each unit {@code
     * LeadershipChoiceQuery#heroDestroyCandidates} names to destroy ({@code HERO-BW-050}) — one canonical candidate per legal (area, destroyed) combination.
     */
    private List<Command> legalPlaceHero(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingHeroPlacements().contains(player)) {
            return List.of();
        }
        Optional<LeadershipCardId> heroCard = LeadershipChoiceQuery.heroCardWhere(state, catalog, player, grant -> true);
        if (heroCard.isEmpty()) {
            return List.of();
        }
        LeadershipCardId card = heroCard.get();
        UnitDefId figure = LeadershipChoiceQuery.heroGrant(catalog, card).orElseThrow().figure();
        List<Command> legal = new ArrayList<>();
        for (PlanetId planet : GalaxyPlacementQuery.placedPlanets(state)) {
            PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
            for (int area = 0; area < def.areaCount(); area++) {
                for (Optional<UnitId> destroy : LeadershipChoiceQuery.heroDestroyCandidates(state, player, figure)) {
                    Command candidate = new Command.PlaceHero(player, card, planet, area, destroy);
                    if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                        legal.add(candidate);
                    }
                }
            }
        }
        return legal;
    }

    /**
     * (BW10.7, Torrasque) for {@code player} still on the open {@code Frame.RegroupingFrame
     * .pendingHeroRespawn} roster, tries respawning his own hero in every area of every placed
     * planet — the same "one candidate per legal (area, fallback) combination" shape {@link
     * #legalPlaceHero} uses.
     */
    private List<Command> legalRespawnHero(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingHeroRespawn().contains(player)) {
            return List.of();
        }
        var grant = LeadershipChoiceQuery.heroCardWhere(
                state, catalog, player, LeadershipCardEffect.GrantsHero::respawnsAtEndOfRegrouping)
                .flatMap(card -> LeadershipChoiceQuery.heroGrant(catalog, card));
        if (grant.isEmpty()) {
            return List.of();
        }
        UnitDefId figure = grant.get().figure();
        List<Command> legal = new ArrayList<>();
        for (PlanetId planet : GalaxyPlacementQuery.placedPlanets(state)) {
            PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
            for (int area = 0; area < def.areaCount(); area++) {
                for (Optional<UnitId> destroy : LeadershipChoiceQuery.heroDestroyCandidates(state, player, figure)) {
                    Command candidate = new Command.RespawnHero(player, planet, area, destroy);
                    if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                        legal.add(candidate);
                    }
                }
            }
        }
        return legal;
    }

    /** (BW10.7, Torrasque) tried unconditionally for every player on the open roster; {@code decide} refuses it otherwise. */
    private List<Command> legalDeclineHeroRespawn(GameState state, PlayerId player) {
        Command command = new Command.DeclineHeroRespawn(player);
        return Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided ? List.of(command) : List.of();
    }

    /**
     * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): tried unconditionally for {@code player} while
     * he's on the open {@code Frame.RegroupingFrame.pendingFreeHeroResearch} roster; {@code decide}
     * refuses it otherwise (no copy of the design actually remained, etc.).
     */
    private List<Command> legalResearchFreeHeroTechnology(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingFreeHeroResearch().contains(player)) {
            return List.of();
        }
        Command command = new Command.ResearchFreeHeroTechnology(player);
        return Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided ? List.of(command) : List.of();
    }

    /** {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): tried unconditionally for every player on the open roster; {@code decide} refuses it otherwise. */
    private List<Command> legalDeclineFreeHeroTechnology(GameState state, PlayerId player) {
        Command command = new Command.DeclineFreeHeroTechnology(player);
        return Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided ? List.of(command) : List.of();
    }

    /**
     * {@code HERO-BW-030} (BW10.8, The Norad II): while {@code player} is on the open {@code
     * Frame.RegroupingFrame.pendingCombatDeckSearch} roster, every card in his own {@code
     * Player.combatCardDrawPile} is tried as a {@code Command.SearchCombatDeck} — the same
     * enumerate-the-real-pile shape {@link #addLegalStandardCardPlacements} already uses for a
     * hand, here scoped to the searching player's own draw pile (D11: only he can ever see it).
     */
    private List<Command> legalSearchCombatDeck(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingCombatDeckSearch().contains(player)) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        Player p = state.players().get(player);
        for (CardId card : sortedCombatCardDrawPile(p)) {
            Command candidate = new Command.SearchCombatDeck(player, card);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * (Tactical Mastery, BW10.12) while {@code player} still owes special conquest-point tokens,
     * every area of every placed planet is tried as a {@code Command.PlaceConquestPointToken}, in
     * deterministic planet-name/area order — {@code Decider.decide} narrows it to the open window
     * and Decision D8's "no conquest points yet" areas.
     */
    private List<Command> legalPlaceConquestPointTokens(GameState state, PlayerId player) {
        if (LeadershipChoiceQuery.conquestPointTokensOwed(state, catalog, player) == 0) {
            return List.of();
        }
        List<PlanetId> planets = GalaxyPlacementQuery.placedPlanets(state).stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();
        List<Command> legal = new ArrayList<>();
        for (PlanetId planet : planets) {
            PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
            if (def == null) {
                continue;
            }
            for (int areaIndex = 0; areaIndex < def.areaCount(); areaIndex++) {
                Command candidate = new Command.PlaceConquestPointToken(player, planet, areaIndex);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * (Return To Aiur, BW11) the placement space ("up to 8" routes, plus any subset of his own
     * transports to destroy first) is far too large to enumerate, so — like {@link
     * #canonicalPayment} — this offers canonical candidates only: place nothing; place on every
     * free route (lowest route index first) his unbuilt transports allow; and, when that falls
     * short of the card's maximum, destroy every own transport first and place again from scratch.
     * Clients compose any other legal choice directly.
     */
    private List<Command> legalUseReturnToAiur(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingLeadershipCardResolutions().contains(player)) {
            return List.of();
        }
        var effect = engine.query.StageThreeLeadershipQuery.stageThreeEffect(state, catalog, player,
                LeadershipCardEffect.PlacesTransportsAndGrantsTransportImmunityNextRound.class);
        if (effect.isEmpty()) {
            return List.of();
        }
        int max = effect.get().maxTransports();
        int limit = ComponentLimitQuery.transportComponentLimit(state, catalog, state.players().get(player));
        List<RouteId> sortedRoutes = state.routes().keySet().stream()
                .sorted(Comparator.comparingInt(RouteId::index)).toList();
        Set<TransportId> own = new java.util.TreeSet<>(Comparator.comparingInt(TransportId::index));
        state.transports().keySet().stream().filter(id -> id.owner().equals(player)).forEach(own::add);

        List<Command> candidates = new ArrayList<>();
        candidates.add(new Command.UseReturnToAiur(player, Set.of(), Set.of()));
        int unbuilt = limit - own.size();
        Set<RouteId> greedy = new java.util.LinkedHashSet<>();
        for (RouteId route : sortedRoutes) {
            if (greedy.size() >= Math.min(max, unbuilt)) {
                break;
            }
            if (!ConstructionQuery.hasOwnTransportOnRoute(state, player, route)) {
                greedy.add(route);
            }
        }
        if (!greedy.isEmpty()) {
            candidates.add(new Command.UseReturnToAiur(player, Set.of(), Set.copyOf(greedy)));
        }
        if (greedy.size() < max && !own.isEmpty()) {
            Set<RouteId> recycled = new java.util.LinkedHashSet<>(
                    sortedRoutes.subList(0, Math.min(Math.min(max, limit), sortedRoutes.size())));
            candidates.add(new Command.UseReturnToAiur(player, Set.copyOf(own), Set.copyOf(recycled)));
        }
        List<Command> legal = new ArrayList<>();
        for (Command candidate : candidates) {
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /**
     * (Ultimate Sacrifice, BW11) every on-board unit {@code player} controls, paired with every
     * area of its own planet.
     */
    private List<Command> legalUseUltimateSacrifice(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingLeadershipCardResolutions().contains(player)) {
            return List.of();
        }
        List<Unit> own = state.units().values().stream()
                .filter(unit -> unit.inArea().isPresent() && UnitQuery.controllerOf(unit).equals(player))
                .sorted(Comparator.comparing((Unit unit) -> unit.id().owner().leader())
                        .thenComparing(unit -> unit.id().type().key())
                        .thenComparingInt(unit -> unit.id().index()))
                .toList();
        List<Command> legal = new ArrayList<>();
        for (Unit unit : own) {
            PlanetId planet = unit.inArea().get().planet();
            PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
            for (int area = 0; area < def.areaCount(); area++) {
                Command candidate = new Command.UseUltimateSacrifice(player, unit.id(), area);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /** (The Will Of The Conclave, BW11) skipping the optional second placement of a doubled turn. */
    private List<Command> legalDeclineBonusOrderPlacement(GameState state, PlayerId player) {
        Command candidate = new Command.DeclineBonusOrderPlacement(player);
        if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
            return List.of(candidate);
        }
        return List.of();
    }

    /** {@code player}'s own draw pile, in deterministic {@code CardId} order — mirrors {@link #sortedHand}. */
    private static List<CardId> sortedCombatCardDrawPile(Player player) {
        return player.combatCardDrawPile().stream().sorted(Comparator.comparingInt(CardId::index)).toList();
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor): every candidate {@code
     * engine.query.HeroRetaliationQuery#candidates} finds for the open {@code
     * Frame.HeroRetaliationFrame}, tried as a {@code Command.ChooseHeroRetaliationTarget}.
     */
    private List<Command> legalChooseHeroRetaliationTargets(GameState state, PlayerId player) {
        Optional<Frame.HeroRetaliationFrame> frameOpt = openHeroRetaliationFrame(state, player);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.HeroRetaliationFrame frame = frameOpt.get();
        List<Command> legal = new ArrayList<>();
        for (HeroRetaliationTarget target : HeroRetaliationQuery.candidates(state, frame.player(), frame.planet())) {
            Command candidate = new Command.ChooseHeroRetaliationTarget(player, target);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** {@code HERO-BW-030} (BW10.5, Gantrithor): declining is always legal while {@code Frame.HeroRetaliationFrame} is open for {@code player}. */
    private List<Command> legalDeclineHeroRetaliation(GameState state, PlayerId player) {
        if (openHeroRetaliationFrame(state, player).isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.DeclineHeroRetaliation(player);
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided
                ? List.of(candidate) : List.of();
    }

    /** {@code Frame.HeroRetaliationFrame} on top of the flow stack, if any, naming {@code player}. */
    private Optional<Frame.HeroRetaliationFrame> openHeroRetaliationFrame(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.HeroRetaliationFrame frame)
                || !frame.player().equals(player)) {
            return Optional.empty();
        }
        return Optional.of(frame);
    }

    /**
     * (Covert Operations, D11) for each of {@code player}'s own Covert-Operations-style cards
     * holding at least one unit, tries moving the whole held set to each area of the open {@code
     * Frame.MobilizeFrame}'s active planet — one canonical "move them all together" candidate per
     * area, not every subset.
     */
    private List<Command> legalMoveUnitsFromLeadershipCard(GameState state, PlayerId player) {
        Optional<Frame.MobilizeFrame> frameOpt = openMobilizeFrame(state, player);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.MobilizeFrame frame = frameOpt.get();
        Player p = state.players().get(player);
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        List<Command> legal = new ArrayList<>();
        for (LeadershipCardId cardId : p.chosenLeadershipCards()) {
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def == null || def.effects().isEmpty() || !(def.effects().get(0)
                    instanceof LeadershipCardEffect.HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard)) {
                continue;
            }
            Set<UnitId> held = UnitLocationQuery.unitsHeldOnCard(state, player, cardId);
            if (held.isEmpty()) {
                continue;
            }
            for (int area = 0; area < planetDef.areaCount(); area++) {
                Command candidate =
                        new Command.MoveUnitsFromLeadershipCard(player, frame.order(), HashTreePSet.from(held), area);
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * (Conclave Fleet, Decision D12) for the card's own holder, still on the open {@code
     * Frame.ExecutionFrame.pendingOrderRevealReactions} roster, tries moving every unit held on his
     * Conclave Fleet card into each of his own base areas — one canonical candidate per base.
     */
    private List<Command> legalUseConclaveFleetReaction(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame frame)
                || !frame.pendingOrderRevealReactions().contains(player)) {
            return List.of();
        }
        Player p = state.players().get(player);
        List<Command> legal = new ArrayList<>();
        for (LeadershipCardId cardId : p.chosenLeadershipCards()) {
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def == null || def.effects().isEmpty() || !(def.effects().get(0)
                    instanceof LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal)) {
                continue;
            }
            Set<UnitId> held = UnitLocationQuery.unitsHeldOnCard(state, player, cardId);
            if (held.isEmpty()) {
                continue;
            }
            for (Base base : state.bases().values()) {
                if (!base.id().owner().equals(player)) {
                    continue;
                }
                Command candidate = new Command.UseConclaveFleetReaction(
                        player, HashTreePSet.from(held), base.planet(), base.areaIndex());
                if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                    legal.add(candidate);
                }
            }
        }
        return legal;
    }

    /**
     * (Covert Operations, Conclave Fleet — D11) for each of {@code player}'s own eligible in-play
     * Leadership cards, tries building each unit type its own printed grant covers onto it, at
     * every canonical price {@link #pricings} offers — mirrors {@link #legalBuildUnit}'s own shape,
     * minus the per-area loop (there's no area).
     */
    private List<Command> legalBuildUnitOntoLeadershipCard(GameState state, PlayerId player) {
        Optional<Frame.BuildFrame> frameOpt = openBuildFrame(state, player, BuildStep.UNITS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BuildFrame frame = frameOpt.get();
        Player p = state.players().get(player);
        boolean broodWar = state.ruleset().broodWar();
        List<Command> legal = new ArrayList<>();
        for (LeadershipCardId cardId : p.chosenLeadershipCards()) {
            if (!p.leadershipCardsInPlayArea().contains(cardId)) {
                continue;
            }
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def == null || def.effects().isEmpty()) {
                continue;
            }
            List<UnitDefId> unitTypes = switch (def.effects().get(0)) {
                case LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal ignored ->
                        catalog.units().keySet().stream().sorted(Comparator.comparing(UnitDefId::key)).toList();
                case LeadershipCardEffect.HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard grant ->
                        List.of(grant.unitType());
                default -> List.<UnitDefId>of();
            };
            for (UnitDefId unitType : unitTypes) {
                Cost cost = UnitDefQuery.of(catalog, broodWar, unitType).cost();
                for (Pricing pricing : pricings(state, player, frame, cost)) {
                    Command candidate = new Command.BuildUnitOntoLeadershipCard(
                            player, frame.order(), unitType, cardId, pricing.payment(), pricing.useSpecialDiscount());
                    if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                        legal.add(candidate);
                    }
                }
            }
        }
        return legal;
    }

    /**
     * (Industrial Strategy) Offers the printed 1 mineral + 1 gas payment, tried against
     * {@code player}'s own available Resource cards the same canonical way the five construction
     * commands do (see {@code generate}'s own javadoc): the fewest-workers combination that pays
     * exactly the cost, or nothing if {@code player} isn't currently on the {@code
     * pendingStrategyChoices} roster for this reason.
     */
    private List<Command> legalUseIndustrialStrategy(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingStrategyChoices().contains(player)) {
            return List.of();
        }
        Optional<EventCardId> active = EventCardTurnQuery.activeStrategyCard(state, catalog, player);
        if (active.isEmpty()) {
            return List.of();
        }
        Optional<EventCardEffect.OffersConquestPointForResourceCostAtRegroupingOpen> effect =
                catalog.eventCards().get(active.get()).effects().stream()
                        .filter(e -> e instanceof EventCardEffect.OffersConquestPointForResourceCostAtRegroupingOpen)
                        .map(e -> (EventCardEffect.OffersConquestPointForResourceCostAtRegroupingOpen) e)
                        .findFirst();
        if (effect.isEmpty()) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (Payment payment : paymentOptions(state, player, effect.get().cost())) {
            Command candidate = new Command.UseIndustrialStrategy(player, active.get(), payment);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** (Progressive Strategy) Offered whenever {@code player} is on the roster for this reason. */
    private List<Command> legalUseProgressiveStrategy(GameState state, PlayerId player) {
        return legalStrategyChoiceOfType(
                state, player, EventCardEffect.OffersEventCardDrawAtRegroupingOpen.class,
                card -> new Command.UseProgressiveStrategy(player, card));
    }

    /** (Specialized Strategy) Offers recovering the printed maximum of his lowest-{@code CardId} eligible cards. */
    private List<Command> legalUseSpecializedStrategy(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingStrategyChoices().contains(player)) {
            return List.of();
        }
        Optional<EventCardId> active = EventCardTurnQuery.activeStrategyCard(state, catalog, player);
        if (active.isEmpty()) {
            return List.of();
        }
        Optional<EventCardEffect.OffersCombatCardRecoveryAtRegroupingOpen> effect =
                catalog.eventCards().get(active.get()).effects().stream()
                        .filter(e -> e instanceof EventCardEffect.OffersCombatCardRecoveryAtRegroupingOpen)
                        .map(e -> (EventCardEffect.OffersCombatCardRecoveryAtRegroupingOpen) e)
                        .findFirst();
        if (effect.isEmpty()) {
            return List.of();
        }
        Player p = state.players().get(player);
        List<CardId> eligible = new ArrayList<>();
        eligible.addAll(p.discardPile());
        eligible.addAll(p.combatCardDrawPile());
        eligible.sort(Comparator.comparingInt(CardId::index));
        Set<CardId> chosen = new LinkedHashSet<>(
                eligible.subList(0, Math.min(effect.get().maxCards(), eligible.size())));
        Command candidate = new Command.UseSpecializedStrategy(player, active.get(), HashTreePSet.from(chosen));
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided
                ? List.of(candidate) : List.of();
    }

    /** Offered whenever {@code player} is currently on the {@code pendingStrategyChoices} roster at all. */
    private List<Command> legalDeclineStrategyChoice(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingStrategyChoices().contains(player)) {
            return List.of();
        }
        Optional<EventCardId> active = EventCardTurnQuery.activeStrategyCard(state, catalog, player);
        if (active.isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.DeclineStrategyChoice(player, active.get());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided
                ? List.of(candidate) : List.of();
    }

    /** Shared shape for {@link #legalUseProgressiveStrategy} — every other {@code UseXStrategy} needs its own extra data. */
    private List<Command> legalStrategyChoiceOfType(
            GameState state, PlayerId player, Class<? extends EventCardEffect> effectType,
            Function<EventCardId, Command> factory) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingStrategyChoices().contains(player)) {
            return List.of();
        }
        Optional<EventCardId> active = EventCardTurnQuery.activeStrategyCard(state, catalog, player);
        if (active.isEmpty()
                || catalog.eventCards().get(active.get()).effects().stream().noneMatch(effectType::isInstance)) {
            return List.of();
        }
        Command candidate = factory.apply(active.get());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided
                ? List.of(candidate) : List.of();
    }

    /** A {@code (OrderType, special, PlanetId)} triple's own {@code Command} — {@link #orderPlacementCandidates}'s factory shape. */
    @FunctionalInterface
    private interface OrderPlacementCommandFactory {
        Command create(OrderType type, boolean special, PlanetId planet);
    }

    /**
     * The same {@code (OrderType, planet, special)} enumeration {@link #legalPlaceOrders}
     * uses, shared by {@link #legalUsePreemptiveAction}/{@link #legalUseUnexpectedAction} — both
     * bonus-order grants try the identical placement space, differing only in which command shape
     * (and which held card) wraps the winning triple.
     */
    private List<Command> orderPlacementCandidates(GameState state, OrderPlacementCommandFactory factory) {
        List<PlanetId> planets = state.planets().keySet().stream()
                .sorted(Comparator.comparing(PlanetId::name))
                .toList();
        List<Command> legal = new ArrayList<>();
        for (OrderType type : OrderType.values()) {
            for (PlanetId planet : planets) {
                for (boolean special : List.of(false, true)) {
                    Command candidate = factory.create(type, special, planet);
                    if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                        legal.add(candidate);
                    }
                }
            }
        }
        return legal;
    }

    /**
     * (Preemptive Action) Tried only while {@code player} is on the open {@code
     * Frame.PlanningFrame.pendingPreemptiveActionChoices} roster and holds an active granting card.
     */
    private List<Command> legalUsePreemptiveAction(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame frame)
                || !frame.pendingPreemptiveActionChoices().contains(player)) {
            return List.of();
        }
        Optional<EventCardId> active = EventCardTurnQuery.heldInPlayAreaCardWithEffect(
                state, catalog, player, EventCardEffect.GrantsBonusOrderAtPlanningPhaseOpen.class);
        if (active.isEmpty()) {
            return List.of();
        }
        return orderPlacementCandidates(state,
                (type, special, planet) -> new Command.UsePreemptiveAction(player, active.get(), type, special, planet));
    }

    /** Offered whenever {@code player} is on the {@code pendingPreemptiveActionChoices} roster at all. */
    private List<Command> legalDeclinePreemptiveAction(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame frame)
                || !frame.pendingPreemptiveActionChoices().contains(player)) {
            return List.of();
        }
        Command candidate = new Command.DeclinePreemptiveAction(player);
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /** (Unexpected Action) Mirrors {@link #legalUsePreemptiveAction} for the close-of-phase roster. */
    private List<Command> legalUseUnexpectedAction(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame frame)
                || !frame.pendingUnexpectedActionChoices().contains(player)) {
            return List.of();
        }
        Optional<EventCardId> active = EventCardTurnQuery.heldInPlayAreaCardWithEffect(
                state, catalog, player, EventCardEffect.GrantsBonusOrderAtPlanningPhaseClose.class);
        if (active.isEmpty()) {
            return List.of();
        }
        return orderPlacementCandidates(state,
                (type, special, planet) -> new Command.UseUnexpectedAction(player, active.get(), type, special, planet));
    }

    /** Mirrors {@link #legalDeclinePreemptiveAction} for the close-of-phase roster. */
    private List<Command> legalDeclineUnexpectedAction(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame frame)
                || !frame.pendingUnexpectedActionChoices().contains(player)) {
            return List.of();
        }
        Command candidate = new Command.DeclineUnexpectedAction(player);
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * (Khala Devotee, BW10.13) One candidate per planet currently carrying an order stack, tried
     * only while {@code player} is on the open rotation roster — any stack qualifies (Decision D10).
     */
    private List<Command> legalRotateOrderStack(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame frame)
                || !frame.pendingOrderStackRotationChoices().contains(player)) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        List<PlanetId> planets = new ArrayList<>(state.orderStacks().keySet());
        planets.sort(Comparator.comparing(PlanetId::name));
        for (PlanetId planet : planets) {
            Command candidate = new Command.RotateOrderStack(player, planet);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** (Khala Devotee) Mirrors {@link #legalDeclineUnexpectedAction} for the rotation roster. */
    private List<Command> legalDeclineOrderStackRotation(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame frame)
                || !frame.pendingOrderStackRotationChoices().contains(player)) {
            return List.of();
        }
        Command candidate = new Command.DeclineOrderStackRotation(player);
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * (Double Time) Tried only while {@code player} is {@code Frame.ExecutionFrame.current}
     * with an order currently revealed for him and an active Double Time card.
     */
    private List<Command> legalUseDoubleTime(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame frame)
                || !frame.current().equals(player) || frame.revealed().isEmpty()) {
            return List.of();
        }
        Optional<EventCardId> active = EventCardTurnQuery.heldInPlayAreaCardWithEffect(
                state, catalog, player, EventCardEffect.AllowsWorkersRecalledBeforeOrderExecution.class);
        if (active.isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.UseDoubleTime(player, frame.revealed().get(), active.get());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * (Desperate Measures, BW11) Tried only while {@code player} is {@code Frame.ExecutionFrame
     * .current} with one of his gold order tokens revealed and a Desperate Measures card in his
     * play area.
     */
    private List<Command> legalUseDesperateMeasures(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame frame)
                || !frame.current().equals(player) || frame.revealed().isEmpty() || !frame.revealed().get().special()) {
            return List.of();
        }
        Optional<EventCardId> active = EventCardTurnQuery.heldInPlayAreaCardWithEffect(
                state, catalog, player, EventCardEffect.ExecutesRevealedSpecialOrderOutsidePool.class);
        if (active.isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.UseDesperateMeasures(player, frame.revealed().get(), active.get());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /**
     * (Adaptive Strategy) Offered for each open Step 6 skirmish index where {@code player}
     * holds an active Adaptive Strategy card and hasn't already placed a standard card there.
     */
    private List<Command> legalUseAdaptiveStrategy(GameState state, PlayerId player) {
        Optional<Frame.BattleFrame> frameOpt = openAwaitedBattleFrame(state, player, BattleStep.PLACE_COMBAT_CARDS);
        if (frameOpt.isEmpty()) {
            return List.of();
        }
        Frame.BattleFrame frame = frameOpt.get();
        Optional<EventCardId> active = EventCardTurnQuery.activeStrategyCard(state, catalog, player);
        if (active.isEmpty() || catalog.eventCards().get(active.get()).effects().stream()
                .noneMatch(e -> e instanceof EventCardEffect.OffersDrawTwoChooseOneFromDeck)) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (int index : allSkirmishIndices(frame)) {
            Command candidate = new Command.UseAdaptiveStrategy(player, frame.order(), index, active.get());
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }

    /** (Adaptive Strategy) Offered for each of the two pending candidates once {@code Command.UseAdaptiveStrategy} has drawn them. */
    private List<Command> legalChooseAdaptiveStrategyCard(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BattleFrame frame)
                || frame.pendingAdaptiveDraw().isEmpty()) {
            return List.of();
        }
        AdaptiveStrategyDraw pending = frame.pendingAdaptiveDraw().get();
        List<Command> legal = new ArrayList<>();
        for (CardId candidate : List.of(pending.candidateA(), pending.candidateB())) {
            Command command = new Command.ChooseAdaptiveStrategyCard(player, frame.order(), pending.skirmishIndex(), candidate);
            if (Decider.decide(state, catalog, command) instanceof DecideOutcome.Decided) {
                legal.add(command);
            }
        }
        return legal;
    }

    /** The open {@code Frame.ResearchFrame} belonging to {@code player}, if any, currently at {@code step}. */
    private Optional<Frame.ResearchFrame> openResearchFrame(GameState state, PlayerId player, ResearchStep step) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ResearchFrame researchFrame)) {
            return Optional.empty();
        }
        if (!researchFrame.order().owner().equals(player) || researchFrame.step() != step) {
            return Optional.empty();
        }
        return Optional.of(researchFrame);
    }

    /** The open {@code Frame.BuildFrame} belonging to {@code player}, if any, currently at {@code step}. */
    private Optional<Frame.BuildFrame> openBuildFrame(GameState state, PlayerId player, BuildStep step) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BuildFrame buildFrame)) {
            return Optional.empty();
        }
        if (!buildFrame.order().owner().equals(player) || buildFrame.step() != step) {
            return Optional.empty();
        }
        return Optional.of(buildFrame);
    }

    /**
     * See this class's {@code generate} javadoc: the one payment for {@code cost} this class
     * offers — {@link #normalPayment} whenever any assignment covers {@code cost} without force
     * mining anything, else {@link #forceMinedPayment}'s least-destructive force mine, else empty.
     * Never the only valid payment, just one reachable one when any exists.
     */
    private Optional<Map<ResourceCardId, Integer>> canonicalPayment(GameState state, PlayerId player, Cost cost) {
        return payment(state, player, cost, false).or(() -> payment(state, player, cost, true));
    }

    /**
     * {@code RuleId.RES_BW_105}: {@link #canonicalPayment}, plus — only while {@code player} holds
     * at least one resource token of a type {@code cost} actually charges for — a second candidate
     * spending as many of them as {@code cost} can use (never more than the printed amount of that
     * type, since a token only ever shaves an existing charge) and covering the remainder the
     * canonical way. Always empty under the base-game ruleset, since {@code Player.resourceTokens}
     * has no producer there. The worker-only candidate always comes first, matching every other
     * "canonical, then the richer alternative" ordering in this class.
     */
    private List<Payment> paymentOptions(GameState state, PlayerId player, Cost cost) {
        List<Payment> options = new ArrayList<>();
        canonicalPayment(state, player, cost).ifPresent(workers -> options.add(new Payment(workers)));
        tokenAssistedPayment(state, player, cost, this::canonicalPayment).ifPresent(options::add);
        return options;
    }

    /**
     * {@link #paymentOptions}'s token-assisted candidate, generalized over which worker-payment
     * function covers the token-reduced remainder — {@link #canonicalPayment} for an ordinary
     * candidate, {@link #strictlyDiscountedPayment} for one already claiming {@code SPO-BG-060}'s
     * discount ({@link #pricings}' own use). Empty whenever {@code player} holds no token of a type
     * {@code cost} charges for.
     */
    private Optional<Payment> tokenAssistedPayment(
            GameState state, PlayerId player, Cost cost, WorkerPaymentFn workerPayment) {
        TokenSpend spend = tokenSpend(state, player, cost);
        if (spend.isEmpty()) {
            return Optional.empty();
        }
        return workerPayment.apply(state, player, spend.reduce(cost)).map(workers -> new Payment(workers, spend.toMap()));
    }

    /** See {@link #tokenAssistedPayment}. */
    @FunctionalInterface
    private interface WorkerPaymentFn {
        Optional<Map<ResourceCardId, Integer>> apply(GameState state, PlayerId player, Cost cost);
    }

    /** How many of {@code player}'s own resource tokens {@code cost} can actually use, per type. */
    private TokenSpend tokenSpend(GameState state, PlayerId player, Cost cost) {
        Player p = state.players().get(player);
        int mineral = Math.min(tokenCountOf(p, ResourceType.MINERAL), cost.mineral());
        int gas = Math.min(tokenCountOf(p, ResourceType.GAS), cost.gas());
        return new TokenSpend(mineral, gas);
    }

    private static int tokenCountOf(Player player, ResourceType type) {
        Integer count = player.resourceTokens().get(type);
        return count == null ? 0 : count;
    }

    /** {@code mineral}/{@code gas} resource tokens to spend against a cost; see {@link #tokenSpend}. */
    private record TokenSpend(int mineral, int gas) {
        boolean isEmpty() {
            return mineral == 0 && gas == 0;
        }

        Cost reduce(Cost cost) {
            return new Cost(cost.mineral() - mineral, cost.gas() - gas);
        }

        Map<ResourceType, Integer> toMap() {
            Map<ResourceType, Integer> map = new LinkedHashMap<>();
            if (mineral > 0) {
                map.put(ResourceType.MINERAL, mineral);
            }
            if (gas > 0) {
                map.put(ResourceType.GAS, gas);
            }
            return map;
        }
    }

    /** {@link #normalPayment} or {@link #forceMinedPayment}, so a caller can order the two itself. */
    private Optional<Map<ResourceCardId, Integer>> payment(
            GameState state, PlayerId player, Cost cost, boolean forceMining) {
        return forceMining ? forceMinedPayment(state, player, cost) : normalPayment(state, player, cost);
    }

    /**
     * One deterministic, non-force-mining assignment covering {@code cost} exactly — permanent
     * resources first (fixed index order), then owned area cards (planet name, then area index),
     * each filled only to its printed capacity ({@code RES-BG-050}) — or empty if no such
     * assignment exists.
     */
    private Optional<Map<ResourceCardId, Integer>> normalPayment(GameState state, PlayerId player, Cost cost) {
        return assign(state, player, cost, List.of(PaymentOutcome.NORMAL));
    }

    /**
     * ({@code RES-BG-070}…{@code RES-BG-100}) The one force-mining assignment covering {@code cost}
     * exactly, or empty if even force mining can't cover it. Same card order as {@link
     * #normalPayment}, but filled in three passes of increasing damage: every card's ordinary
     * capacity first, then one force mine per eligible card ({@code RES-BG-080}: the card flips to
     * its partially-depleted side and survives), then a second one per card ({@code
     * RES-BG-090}/{@code RES-BG-100}: the card is removed from the game and its workers go to the
     * unavailable pool). The passes are what make this the least destructive force mine available:
     * no card is fully depleted while any card can still be force mined without being destroyed,
     * and no card is force mined at all while ordinary capacity is left anywhere.
     *
     * <p>Only ever reached once {@link #normalPayment} came up empty for the same {@code cost} —
     * this class's {@code generate} javadoc explains why force mining is a last resort rather than
     * a second candidate. It stays correct if called anyway: its first pass is exactly {@link
     * #normalPayment}, so a payable cost still comes back force-mining nothing.
     */
    private Optional<Map<ResourceCardId, Integer>> forceMinedPayment(GameState state, PlayerId player, Cost cost) {
        return assign(state, player, cost, List.of(
                PaymentOutcome.NORMAL, PaymentOutcome.SINGLE_FORCE_MINE,
                PaymentOutcome.DOUBLE_FORCE_MINE_FULL_DEPLETE));
    }

    /**
     * The shared fill: one pass per entry in {@code depths}, each pass topping every candidate card
     * up to the most workers {@code player} may add to it without classifying deeper than that
     * pass's {@link PaymentOutcome}. Empty unless both resources are covered exactly.
     */
    private Optional<Map<ResourceCardId, Integer>> assign(
            GameState state, PlayerId player, Cost cost, List<PaymentOutcome> depths) {
        Player p = state.players().get(player);
        if (cost.mineral() + cost.gas() > p.workerPool().available()) {
            return Optional.empty();
        }
        Map<ResourceCardId, Integer> payment = new LinkedHashMap<>();
        int mineralShortfall = cost.mineral();
        int gasShortfall = cost.gas();
        for (PaymentOutcome depth : depths) {
            mineralShortfall = assignFromCards(state, player, ResourceType.MINERAL, mineralShortfall, payment, depth);
            gasShortfall = assignFromCards(state, player, ResourceType.GAS, gasShortfall, payment, depth);
        }
        if (mineralShortfall > 0 || gasShortfall > 0) {
            return Optional.empty();
        }
        return Optional.of(payment);
    }

    /**
     * Greedily fills {@code needed} units of {@code type} from {@link #candidateCardsOfType}, no
     * card taken past {@link #headroom}{@code (…, deepest)} net of whatever {@code payment} already
     * assigns it; returns any shortfall.
     */
    private int assignFromCards(
            GameState state, PlayerId player, ResourceType type, int needed, Map<ResourceCardId, Integer> payment,
            PaymentOutcome deepest) {
        if (needed <= 0) {
            return 0;
        }
        for (ResourceCardId card : candidateCardsOfType(state, player, type)) {
            if (needed <= 0) {
                break;
            }
            int room = headroom(state, player, card, deepest) - payment.getOrDefault(card, 0);
            if (room <= 0) {
                continue;
            }
            int assign = Math.min(room, needed);
            payment.merge(card, assign, Integer::sum);
            needed -= assign;
        }
        return needed;
    }

    /**
     * The most additional workers {@code player} may assign to {@code card} without {@code
     * ResourcePaymentQuery.classify} classifying the result deeper than {@code deepest} — 0 for a
     * card that can't take even one. Read off {@code classify} itself rather than recomputed from
     * capacity and depletion, so the payments offered here can't drift from the ones {@code
     * BuildDecider.classifyPayment} accepts: a permanent resource ({@code RES-BG-060}) and an
     * already fully-depleted area ({@code CORE-BG-130}) cap themselves out with no special case
     * here at all. {@code classify}'s outcome is monotone in the worker count, so the first
     * too-deep count ends the scan.
     */
    private int headroom(GameState state, PlayerId player, ResourceCardId card, PaymentOutcome deepest) {
        int capacity = ResourcePaymentQuery.capacityOf(state, catalog, card).orElse(0);
        int most = 0;
        for (int workers = 1; workers <= capacity + 2; workers++) {
            PaymentOutcome outcome = ResourcePaymentQuery.classify(state, catalog, player, card, workers);
            if (outcome == PaymentOutcome.ILLEGAL || depth(outcome) > depth(deepest)) {
                break;
            }
            most = workers;
        }
        return most;
    }

    /** How destructive a {@link PaymentOutcome} is, so {@link #headroom} can compare two of them. */
    private static int depth(PaymentOutcome outcome) {
        return switch (outcome) {
            case NORMAL -> 0;
            case SINGLE_FORCE_MINE -> 1;
            case DOUBLE_FORCE_MINE_FULL_DEPLETE -> 2;
            case ILLEGAL -> 3;
        };
    }

    /**
     * {@code player}'s permanent resources of {@code type} first (the catalog's fixed base two,
     * then — under Brood War — any his own chosen Leadership cards granted him, {@code
     * RES-BW-105}), then his owned area cards of {@code type}.
     */
    private List<ResourceCardId> candidateCardsOfType(GameState state, PlayerId player, ResourceType type) {
        List<ResourceCardId> candidates = new ArrayList<>();
        for (int i = 0; ScenarioQuery.hasStartingResources(state, player)
                && i < catalog.permanentResources().size(); i++) {
            if (catalog.permanentResources().get(i).type() == type) {
                candidates.add(new ResourceCardId.PermanentResourceId(player, i));
            }
        }
        List<ResourceCardDef> granted = LeadershipChoiceQuery.grantedPermanentResources(state, catalog, player);
        for (int i = 0; i < granted.size(); i++) {
            if (granted.get(i).type() == type) {
                candidates.add(new ResourceCardId.PermanentResourceId(player, catalog.permanentResources().size() + i));
            }
        }
        state.resourceCards().values().stream()
                .filter(card -> card.owner().equals(Optional.of(player)))
                .filter(card -> ResourcePaymentQuery.typeOf(state, catalog, card.id()).equals(Optional.of(type)))
                .sorted(Comparator.<ResourceCard, String>comparing(c -> c.id().planet().name())
                        .thenComparingInt(c -> c.id().areaIndex()))
                .forEach(card -> candidates.add(card.id()));
        return candidates;
    }

    /** {@code RuleId.VAR_BW_170}: executing the revealed gold order at the cost of its token. */
    private List<Command> legalExecuteOrdersRemovingToken(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame frame) || frame.revealed().isEmpty()) {
            return List.of();
        }
        Command candidate = new Command.ExecuteOrderRemovingToken(player, frame.revealed().get());
        return Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided ? List.of(candidate) : List.of();
    }

    /** {@code RuleId.VAR_BW_200}: every way to split the resource tokens {@code player} is owed. */
    private List<Command> legalTakeOwedResourceTokens(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)) {
            return List.of();
        }
        List<Command> legal = new ArrayList<>();
        for (Map<ResourceType, Integer> tokens : tokenSplits(frame.owedResourceTokens().getOrDefault(player, 0))) {
            Command candidate = new Command.TakeOwedResourceTokens(player, tokens);
            if (Decider.decide(state, catalog, candidate) instanceof DecideOutcome.Decided) {
                legal.add(candidate);
            }
        }
        return legal;
    }
}
