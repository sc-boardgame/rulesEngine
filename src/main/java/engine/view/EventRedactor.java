package engine.view;

import engine.event.Event;
import engine.state.PlayerId;
import java.util.Optional;
import org.pcollections.HashTreePSet;

/**
 * Redacts an {@link Event} for {@code viewer} — same visibility mechanism as {@link PlayerView}
 * for bootstrap/reconnect. Most events are fully public (physical board acts and phase transitions);
 * hidden-info events (drawn hands, face-down cards) expose their identity only to the affected
 * player. See docs/architecture.md §6 for visibility design rationale; rule IDs cited in each
 * redaction case explain the relevant rules.
 */
public final class EventRedactor {

    private EventRedactor() {
    }

    public static RedactedEvent redact(Event event, PlayerId viewer) {
        return switch (event) {
            case Event.OrderPlaced placed -> new RedactedEvent.OrderPlaced(
                    placed.id().owner(), placed.planet());
            case Event.ExecutionPhaseBegan began -> new RedactedEvent.ExecutionPhaseBegan(
                    began.firstPlayer());
            case Event.OrderRevealed revealed -> new RedactedEvent.OrderRevealed(
                    revealed.order().owner(), revealed.order().type(), revealed.planet(), revealed.order().special());
            case Event.OrderRevealReactionsOpened opened -> new RedactedEvent.OrderRevealReactionsOpened(
                    opened.pending());
            case Event.OrderRevealReactionDeclined declined -> new RedactedEvent.OrderRevealReactionDeclined(
                    declined.player());
            case Event.MaelstromUsed used -> new RedactedEvent.MaelstromUsed(used.player());
            case Event.OrderReturned returned -> new RedactedEvent.OrderReturned(
                    returned.order().owner(), returned.planet(), returned.toSpecialOrderPool());
            case Event.ExecutionTurnAdvanced advanced -> new RedactedEvent.ExecutionTurnAdvanced(
                    advanced.next());
            case Event.StarOrderTreatedAsSpecial treated -> new RedactedEvent.StarOrderTreatedAsSpecial(
                    treated.order());
            case Event.EventCardDrawn drawn -> new RedactedEvent.EventCardDrawn(drawn.player());
            case Event.EventCardDrawnForImmediateExecution drawn -> new RedactedEvent.EventCardDrawnForImmediateExecution(
                    drawn.player(), drawn.player().equals(viewer) ? Optional.of(drawn.card()) : Optional.empty());
            case Event.BuildingStarted started -> new RedactedEvent.BuildingStarted(
                    started.order().owner(), started.planet(), started.step());
            case Event.BuildStepAdvanced advanced -> new RedactedEvent.BuildStepAdvanced(
                    advanced.order().owner(), advanced.step());
            case Event.WorkersBuilt built -> new RedactedEvent.WorkersBuilt(
                    built.order().owner(), built.count(), built.payments(), built.tokensSpent());
            case Event.FreeBuildClaimed claimed -> new RedactedEvent.FreeBuildClaimed(claimed.order().owner());
            case Event.TransportBuilt built -> new RedactedEvent.TransportBuilt(
                    built.order().owner(), built.transport(), built.route(), built.payments(), built.tokensSpent());
            case Event.UnitBuilt built -> new RedactedEvent.UnitBuilt(
                    built.order().owner(), built.unit(), built.planet(), built.areaIndex(),
                    built.unitsBuiltThisOrder(), built.payments(), built.tokensSpent());
            case Event.BaseBuilt built -> new RedactedEvent.BaseBuilt(
                    built.order().owner(), built.base(), built.planet(), built.areaIndex(), built.payments(),
                    built.tokensSpent());
            case Event.BuildingPurchased purchased -> new RedactedEvent.BuildingPurchased(
                    purchased.order().owner(), purchased.building(), purchased.track(), purchased.level(),
                    purchased.payments(), purchased.tokensSpent());
            case Event.ModulePurchased purchased -> new RedactedEvent.ModulePurchased(
                    purchased.order().owner(), purchased.module(), purchased.payments(), purchased.tokensSpent());
            case Event.ResearchStarted started -> new RedactedEvent.ResearchStarted(
                    started.order().owner(), started.planet());
            case Event.ResearchStepAdvanced advanced -> new RedactedEvent.ResearchStepAdvanced(
                    advanced.order().owner(), advanced.step());
            case Event.TechnologyPurchased purchased -> new RedactedEvent.TechnologyPurchased(
                    purchased.player(), purchased.techName(), purchased.cardsGained(), purchased.destination(),
                    purchased.technologyDeck(), purchased.combatCardDrawPile().size(),
                    purchased.discardPile(), purchased.playAreaTechnologies(), purchased.payments(),
                    purchased.tokensSpent());
            case Event.TechnologyCardMovedToHand moved -> new RedactedEvent.TechnologyCardMovedToHand(
                    moved.player(),
                    moved.player().equals(viewer) ? moved.hand() : HashTreePSet.empty(),
                    moved.combatCardDrawPile().size());
            case Event.UnitDestroyed destroyed -> new RedactedEvent.UnitDestroyed(
                    destroyed.player(), destroyed.unit(), destroyed.cause());
            case Event.BaseDestroyed destroyed -> new RedactedEvent.BaseDestroyed(
                    destroyed.player(), destroyed.base());
            case Event.InstallationDestroyed destroyed -> new RedactedEvent.InstallationDestroyed(
                    destroyed.player(), destroyed.installation());
            case Event.TransportDestroyed destroyed -> new RedactedEvent.TransportDestroyed(
                    destroyed.player(), destroyed.transport());
            case Event.RegroupingPhaseBegan began -> new RedactedEvent.RegroupingPhaseBegan(
                    began.pendingStrategyChoices(), began.pendingResourceTokenChoices());
            case Event.RegroupingStepAdvanced advanced -> new RedactedEvent.RegroupingStepAdvanced(
                    advanced.step());
            case Event.ResourceTokensGranted granted -> new RedactedEvent.ResourceTokensGranted(
                    granted.player(), granted.tokens());
            case Event.UndepleteChoiceOpened opened -> new RedactedEvent.UndepleteChoiceOpened(opened.pending());
            case Event.ResourceCardsUndepletedByLeadershipCard undepleted ->
                    new RedactedEvent.ResourceCardsUndepletedByLeadershipCard(undepleted.player(), undepleted.areas());
            case Event.WarpGateRelocationChoiceOpened opened ->
                    new RedactedEvent.WarpGateRelocationChoiceOpened(opened.pending());
            case Event.UnitsRelocatedByWarpGate relocated -> new RedactedEvent.UnitsRelocatedByWarpGate(
                    relocated.player(), relocated.units(), relocated.planet(), relocated.areaIndex());
            case Event.WarpGateRelocationDeclined declined ->
                    new RedactedEvent.WarpGateRelocationDeclined(declined.player());
            case Event.HeroRespawnChoiceOpened opened -> new RedactedEvent.HeroRespawnChoiceOpened(opened.pending());
            case Event.HeroRespawned respawned -> new RedactedEvent.HeroRespawned(
                    respawned.player(), respawned.unit(), respawned.card(), respawned.planet(), respawned.areaIndex(),
                    respawned.destroyedForFigure());
            case Event.HeroRespawnDeclined declined -> new RedactedEvent.HeroRespawnDeclined(declined.player());
            case Event.UnitsMintedOnLeadershipCard minted -> new RedactedEvent.UnitsMintedOnLeadershipCard(
                    minted.player(), minted.card(), minted.units());
            case Event.UnitsMovedFromLeadershipCard moved -> new RedactedEvent.UnitsMovedFromLeadershipCard(
                    moved.player(), moved.card(), moved.units(), moved.planet(), moved.areaIndex());
            case Event.UnitBuiltOntoLeadershipCard built -> new RedactedEvent.UnitBuiltOntoLeadershipCard(
                    built.order().owner(), built.unit(), built.card(), built.unitsBuiltThisOrder(),
                    built.payments(), built.tokensSpent());
            case Event.ConquestPointsLost conquestPointsLost -> new RedactedEvent.ConquestPointsLost(conquestPointsLost.player(), conquestPointsLost.amount());
            case Event.BuildingsGrantedByLeadershipCard buildingsGrantedByLeadershipCard -> new RedactedEvent.BuildingsGrantedByLeadershipCard(buildingsGrantedByLeadershipCard.player(), buildingsGrantedByLeadershipCard.card(), buildingsGrantedByLeadershipCard.buildingLevels());
            case Event.FreeUnitPlacementPending freeUnitPlacementPending -> new RedactedEvent.FreeUnitPlacementPending(freeUnitPlacementPending.player(), freeUnitPlacementPending.card(), freeUnitPlacementPending.remaining());
            case Event.FreeLeadershipUnitPlaced freeLeadershipUnitPlaced -> new RedactedEvent.FreeLeadershipUnitPlaced(freeLeadershipUnitPlaced.player(), freeLeadershipUnitPlaced.card(), freeLeadershipUnitPlaced.unit(), freeLeadershipUnitPlaced.planet(), freeLeadershipUnitPlaced.areaIndex());
            case Event.FreeUnitPlacementEnded freeUnitPlacementEnded -> new RedactedEvent.FreeUnitPlacementEnded(freeUnitPlacementEnded.player(), freeUnitPlacementEnded.card(), freeUnitPlacementEnded.unplaced());
            case Event.PsiDisruptorPlanetChoicePending psiDisruptorPlanetChoicePending -> new RedactedEvent.PsiDisruptorPlanetChoicePending(psiDisruptorPlanetChoicePending.player(), psiDisruptorPlanetChoicePending.card());
            case Event.PsiDisruptorImpossible psiDisruptorImpossible -> new RedactedEvent.PsiDisruptorImpossible(psiDisruptorImpossible.player(), psiDisruptorImpossible.card());
            case Event.PsiDisruptorPlanetChosen psiDisruptorPlanetChosen -> new RedactedEvent.PsiDisruptorPlanetChosen(psiDisruptorPlanetChosen.player(), psiDisruptorPlanetChosen.planet(), psiDisruptorPlanetChosen.retreatQueue());
            case Event.PsiDisruptorRetreatResolved psiDisruptorRetreatResolved -> new RedactedEvent.PsiDisruptorRetreatResolved(psiDisruptorRetreatResolved.player());
            case Event.PsiDisruptorResolved psiDisruptorResolved -> new RedactedEvent.PsiDisruptorResolved(psiDisruptorResolved.player());
            case Event.LeadershipCardDecisionLapsed lapsed ->
                    new RedactedEvent.LeadershipCardDecisionLapsed(lapsed.player(), lapsed.card());
            case Event.RegroupingDecisionsDropped dropped ->
                    new RedactedEvent.RegroupingDecisionsDropped(dropped.player());
            case Event.HeroPlacementPending pending ->
                    new RedactedEvent.HeroPlacementPending(pending.player(), pending.card());
            case Event.HeroPlacementImpossible impossible ->
                    new RedactedEvent.HeroPlacementImpossible(impossible.player(), impossible.card());
            case Event.HeroPlaced placed -> new RedactedEvent.HeroPlaced(
                    placed.player(), placed.unit(), placed.card(), placed.planet(), placed.areaIndex(),
                    placed.destroyedForFigure());
            case Event.FreeHeroResearchPending pending ->
                    new RedactedEvent.FreeHeroResearchPending(pending.player(), pending.card());
            case Event.TechnologyGrantedByHeroGain granted -> new RedactedEvent.TechnologyGrantedByHeroGain(
                    granted.player(), granted.card(), granted.techName(), granted.cardsGained(),
                    granted.destination(), granted.technologyDeck(), granted.combatCardDrawPile().size(),
                    granted.discardPile(), granted.playAreaTechnologies());
            case Event.FreeHeroResearchDeclined declined ->
                    new RedactedEvent.FreeHeroResearchDeclined(declined.player());
            case Event.CombatDeckSearchPending pending ->
                    new RedactedEvent.CombatDeckSearchPending(pending.player(), pending.card());
            case Event.ConquestPointTokenPlacementPending pending -> new RedactedEvent.ConquestPointTokenPlacementPending(
                    pending.player(), pending.card(), pending.tokens());
            case Event.ConquestPointTokenPlaced placed -> new RedactedEvent.ConquestPointTokenPlaced(
                    placed.player(), placed.token(), placed.planet(), placed.areaIndex());
            case Event.LeadershipCardResolutionPending pending ->
                    new RedactedEvent.LeadershipCardResolutionPending(pending.player(), pending.card());
            case Event.TransportImmunityGranted granted -> new RedactedEvent.TransportImmunityGranted(
                    granted.player(), granted.card(), granted.regroupingPhasesLeft());
            case Event.TransportImmunityCountedDown counted -> new RedactedEvent.TransportImmunityCountedDown(
                    counted.player(), counted.regroupingPhasesLeft());
            case Event.TransportsPlacedByLeadershipCard placed -> new RedactedEvent.TransportsPlacedByLeadershipCard(
                    placed.player(), placed.card(), placed.transportRoutes());
            case Event.UltimateSacrificeResolved resolved -> new RedactedEvent.UltimateSacrificeResolved(
                    resolved.player(), resolved.card(), resolved.sacrificed(), resolved.planet(), resolved.areaIndex());
            case Event.VictoryChecksSkippedByLeadershipCard skipped ->
                    new RedactedEvent.VictoryChecksSkippedByLeadershipCard(skipped.player(), skipped.card());
            case Event.DoubleOrderPlacementGranted granted ->
                    new RedactedEvent.DoubleOrderPlacementGranted(granted.player(), granted.card());
            case Event.BonusOrderPlacementDeclined declined ->
                    new RedactedEvent.BonusOrderPlacementDeclined(declined.player());
            case Event.CombatCardSearchedByHero searched -> new RedactedEvent.CombatCardSearchedByHero(
                    searched.player(), searched.card(),
                    searched.player().equals(viewer) ? Optional.of(searched.found()) : Optional.empty(),
                    searched.player().equals(viewer) ? searched.hand() : HashTreePSet.empty(),
                    searched.combatCardDrawPile().size());
            case Event.HeroRetaliationPending pending -> new RedactedEvent.HeroRetaliationPending(
                    pending.player(), pending.hero(), pending.planet());
            case Event.HeroRetaliationImpossible impossible -> new RedactedEvent.HeroRetaliationImpossible(
                    impossible.player(), impossible.hero(), impossible.planet());
            case Event.HeroRetaliationTargetDestroyed destroyed ->
                    new RedactedEvent.HeroRetaliationTargetDestroyed(destroyed.player(), destroyed.target());
            case Event.HeroRetaliationDeclined declined ->
                    new RedactedEvent.HeroRetaliationDeclined(declined.player());
            case Event.ResourceCardLost lost -> new RedactedEvent.ResourceCardLost(lost.player(), lost.card());
            case Event.ResourceCardGained gained -> new RedactedEvent.ResourceCardGained(gained.player(), gained.card());
            case Event.WorkersRetrieved retrieved -> new RedactedEvent.WorkersRetrieved(retrieved.player());
            case Event.SpecialOrdersRetrievedFromPool retrieved ->
                    new RedactedEvent.SpecialOrdersRetrievedFromPool(retrieved.player());
            case Event.ConquestPointsGained gained -> new RedactedEvent.ConquestPointsGained(
                    gained.player(), gained.amount());
            case Event.GameEnded ended -> new RedactedEvent.GameEnded(ended.resolution(), ended.winners());
            case Event.EventCardsRevealedToOwner revealed -> new RedactedEvent.EventCardsRevealedToOwner(
                    revealed.player(), revealed.player().equals(viewer) ? revealed.cards() : HashTreePSet.empty());
            case Event.EventCardExecuted executed -> new RedactedEvent.EventCardExecuted(
                    executed.player(), executed.card(), executed.resultLocation());
            case Event.UnitsGrantedByEventCard granted -> new RedactedEvent.UnitsGrantedByEventCard(
                    granted.player(), granted.card(), granted.units(), granted.planet(), granted.areaIndex());
            case Event.TransportsGrantedByEventCard granted -> new RedactedEvent.TransportsGrantedByEventCard(
                    granted.player(), granted.card(), granted.transportRoutes());
            case Event.ExtraEventCardExecutionChanged changed ->
                    new RedactedEvent.ExtraEventCardExecutionChanged(changed.player(), changed.available());
            case Event.StrategyCardSuperseded superseded -> new RedactedEvent.StrategyCardSuperseded(
                    superseded.player(), superseded.superseded());
            case Event.AreasDepletedByEventCard depleted -> new RedactedEvent.AreasDepletedByEventCard(
                    depleted.player(), depleted.card(), depleted.depletions());
            case Event.WorkersGrantedByEventCard granted -> new RedactedEvent.WorkersGrantedByEventCard(
                    granted.player(), granted.card(), granted.workers());
            case Event.AreaUndepletedByEventCard undepleted -> new RedactedEvent.AreaUndepletedByEventCard(
                    undepleted.player(), undepleted.card(), undepleted.area());
            case Event.TransportsRelocatedByEventCard relocated -> new RedactedEvent.TransportsRelocatedByEventCard(
                    relocated.player(), relocated.card(), relocated.newRoutes());
            case Event.NavigationRouteEndpointsSwapped swapped -> new RedactedEvent.NavigationRouteEndpointsSwapped(
                    swapped.player(), swapped.card(), swapped.routeA(), swapped.routeAMajorEnd(),
                    swapped.newRouteAEndpoint(), swapped.routeB(), swapped.routeBMajorEnd(), swapped.newRouteBEndpoint());
            case Event.IndustrialStrategyUsed used -> new RedactedEvent.IndustrialStrategyUsed(
                    used.player(), used.card(), used.payment(), used.tokensSpent());
            case Event.CombatCardsRecoveredByStrategy recovered -> new RedactedEvent.CombatCardsRecoveredByStrategy(
                    recovered.player(), recovered.card(), recovered.cards());
            case Event.BuildingGrantedByEventCard granted -> new RedactedEvent.BuildingGrantedByEventCard(
                    granted.player(), granted.card(), granted.building(), granted.track(), granted.level(),
                    granted.payments(), granted.tokensSpent());
            case Event.ModuleGrantedByEventCard granted -> new RedactedEvent.ModuleGrantedByEventCard(
                    granted.player(), granted.card(), granted.module(), granted.payments(), granted.tokensSpent());
            case Event.TechnologyGrantedByEventCard granted -> new RedactedEvent.TechnologyGrantedByEventCard(
                    granted.player(), granted.card(), granted.techName(), granted.cardsGained(), granted.destination(),
                    granted.technologyDeck(), granted.combatCardDrawPile().size(),
                    granted.discardPile(), granted.playAreaTechnologies(), granted.payments(), granted.tokensSpent());
            case Event.TechnologyCardMovedToHandByEventCard moved -> new RedactedEvent.TechnologyCardMovedToHandByEventCard(
                    moved.player(), moved.card(),
                    moved.player().equals(viewer) ? moved.hand() : HashTreePSet.empty(),
                    moved.combatCardDrawPile().size());
            case Event.StrategyChoiceResolved resolved -> new RedactedEvent.StrategyChoiceResolved(resolved.player());
            case Event.EventCardsDiscardedUnexecuted discarded -> new RedactedEvent.EventCardsDiscardedUnexecuted(
                    discarded.player(), discarded.cards());
            case Event.HandLimitExceeded exceeded -> new RedactedEvent.HandLimitExceeded(exceeded.player());
            case Event.CombatCardsDiscarded discarded -> new RedactedEvent.CombatCardsDiscarded(
                    discarded.player(), discarded.cards());
            case Event.HandLimitSatisfied satisfied -> new RedactedEvent.HandLimitSatisfied(satisfied.player());
            case Event.FirstPlayerPassed passed -> new RedactedEvent.FirstPlayerPassed(passed.next());
            case Event.PlanningPhaseBegan began -> new RedactedEvent.PlanningPhaseBegan(
                    began.round(), began.firstPlayer(), began.pending(), began.pendingPreemptiveActionChoices());
            case Event.PlanningPhaseCloseChoicesOpened opened -> new RedactedEvent.PlanningPhaseCloseChoicesOpened(
                    opened.pendingUnexpectedActionChoices());
            case Event.PreemptiveActionUsed used -> new RedactedEvent.PreemptiveActionUsed(
                    used.player(), used.card(), used.planet());
            case Event.PreemptiveActionDeclined declined ->
                    new RedactedEvent.PreemptiveActionDeclined(declined.player());
            case Event.UnexpectedActionUsed used -> new RedactedEvent.UnexpectedActionUsed(
                    used.player(), used.card(), used.planet());
            case Event.UnexpectedActionDeclined declined ->
                    new RedactedEvent.UnexpectedActionDeclined(declined.player());
            case Event.OrderStackRotationChoicesOpened opened -> new RedactedEvent.OrderStackRotationChoicesOpened(
                    opened.pendingOrderStackRotationChoices());
            case Event.OrderStackRotated rotated ->
                    new RedactedEvent.OrderStackRotated(rotated.player(), rotated.planet());
            case Event.OrderStackRotationDeclined declined ->
                    new RedactedEvent.OrderStackRotationDeclined(declined.player());
            case Event.DoubleTimeUsed used -> new RedactedEvent.DoubleTimeUsed(
                    used.player(), used.card(), used.order());
            case Event.DesperateMeasuresUsed used -> new RedactedEvent.DesperateMeasuresUsed(
                    used.player(), used.card(), used.order());
            case Event.EventCardDiscardedBySaboteur discarded -> new RedactedEvent.EventCardDiscardedBySaboteur(
                    discarded.actor(), discarded.targetOwner(), discarded.target());
            case Event.EventCardShuffledBackIntoDeck shuffled -> new RedactedEvent.EventCardShuffledBackIntoDeck(
                    shuffled.player(), shuffled.card(), shuffled.eventDeck().size());
            case Event.PlayerEliminated eliminated -> new RedactedEvent.PlayerEliminated(eliminated.player());
            case Event.SetupStepAdvanced advanced -> new RedactedEvent.SetupStepAdvanced(advanced.step());
            case Event.FirstPlayerDetermined determined -> new RedactedEvent.FirstPlayerDetermined(
                    determined.player());
            case Event.FirstPlayerReassigned reassigned -> new RedactedEvent.FirstPlayerReassigned(
                    reassigned.player());
            case Event.FactionChosen chosen -> new RedactedEvent.FactionChosen(chosen.player(), chosen.faction());
            case Event.LeadershipChoiceOpened opened -> new RedactedEvent.LeadershipChoiceOpened(
                    opened.stage(), opened.awaiting());
            case Event.LeadershipCardCommitted committed -> new RedactedEvent.LeadershipCardCommitted(
                    committed.player(),
                    committed.player().equals(viewer) ? Optional.of(committed.card()) : Optional.empty(),
                    committed.player().equals(viewer) ? committed.resolution() : Optional.empty());
            case Event.LeadershipCardsRevealed revealed -> new RedactedEvent.LeadershipCardsRevealed(
                    revealed.stage(), revealed.chosen(), revealed.keptInPlayArea());
            case Event.SubtlePlanningUsed used -> new RedactedEvent.SubtlePlanningUsed(used.player(), used.card());
            case Event.EventDeckAssembled assembled -> new RedactedEvent.EventDeckAssembled(
                    assembled.deckOrder().size());
            case Event.PlanetsDrawn drawn -> new RedactedEvent.PlanetsDrawn(drawn.hands());
            case Event.PlanetPlaced placed -> new RedactedEvent.PlanetPlaced(
                    placed.player(), placed.planet());
            case Event.NavigationRouteCreated created -> new RedactedEvent.NavigationRouteCreated(
                    created.route(), created.a(), created.b());
            case Event.BaseDecisionPending pending -> new RedactedEvent.BaseDecisionPending(
                    pending.player(), pending.planet());
            case Event.BasePlaced placed -> new RedactedEvent.BasePlaced(
                    placed.player(), placed.base(), placed.planet(), placed.areaIndex(), placed.claimedResourceCards());
            case Event.BasePlacementDeclined declined -> new RedactedEvent.BasePlacementDeclined(
                    declined.player(), declined.planet());
            case Event.InstallationDecisionPending pending -> new RedactedEvent.InstallationDecisionPending(
                    pending.player(), pending.installation());
            case Event.InstallationPlaced placed -> new RedactedEvent.InstallationPlaced(
                    placed.player(), placed.installation(), placed.planet(), placed.areaIndex());
            case Event.ZAxisRoutePlacementBegan began -> new RedactedEvent.ZAxisRoutePlacementBegan(began.pending());
            case Event.ZAxisRouteCreated created -> new RedactedEvent.ZAxisRouteCreated(
                    created.route(), created.majorEnd(), created.minorEnd(), created.player());
            case Event.ZAxisRouteUnplaceable unplaceable ->
                    new RedactedEvent.ZAxisRouteUnplaceable(unplaceable.player());
            case Event.StartingForcesPlaced placed -> new RedactedEvent.StartingForcesPlaced(
                    placed.player(), placed.planet(), placed.unitAreas(), placed.transports(),
                    placed.workersGranted(), placed.heroes());
            case Event.FactionDecksSplit split -> new RedactedEvent.FactionDecksSplit(
                    split.player(), split.technologyDeck(), split.combatCardDrawPile().size());
            case Event.StartingHandDrawn drawn -> new RedactedEvent.StartingHandDrawn(
                    drawn.player(),
                    drawn.player().equals(viewer) ? drawn.hand() : HashTreePSet.empty(),
                    drawn.combatCardDrawPile().size());
            case Event.MobilizationStarted started -> new RedactedEvent.MobilizationStarted(
                    started.order().owner(), started.planet());
            case Event.UnitMoved moved -> new RedactedEvent.UnitMoved(
                    moved.unit(), moved.planet(), moved.areaIndex(), moved.usedAssistModuleForAttack(),
                    moved.offensiveModuleTransportUsed());
            case Event.BaseMoved moved -> new RedactedEvent.BaseMoved(moved.base(), moved.planet(), moved.areaIndex());
            case Event.OrderTokenPlacedInBattle started -> new RedactedEvent.OrderTokenPlacedInBattle(
                    started.planet(), started.areaIndex(), started.attacker(), started.defender());
            case Event.BattleStepAdvanced advanced -> new RedactedEvent.BattleStepAdvanced(advanced.step());
            case Event.CombatCardsDrawn drawn -> new RedactedEvent.CombatCardsDrawn(
                    drawn.player(),
                    drawn.player().equals(viewer) ? drawn.hand() : HashTreePSet.empty(),
                    drawn.combatCardDrawPile().size(),
                    drawn.discardPile());
            case Event.BattleOutcomeDetermined determined ->
                    new RedactedEvent.BattleOutcomeDetermined(determined.outcome());
            case Event.RetreatPending pending -> new RedactedEvent.RetreatPending(
                    pending.side(), pending.requiredCount());
            case Event.ExcessUnitLossPending pending -> new RedactedEvent.ExcessUnitLossPending(
                    pending.side(), pending.requiredCount());
            case Event.BattleConcluded concluded -> new RedactedEvent.BattleConcluded(
                    concluded.planet(), concluded.areaIndex(), concluded.attacker(), concluded.defender());
            case Event.InstallationSwapOfferAwaited awaited ->
                    new RedactedEvent.InstallationSwapOfferAwaited(awaited.holder());
            case Event.InstallationSwapOfferResolved resolved ->
                    new RedactedEvent.InstallationSwapOfferResolved(resolved.holder());
            case Event.InstallationSwapUsed used -> new RedactedEvent.InstallationSwapUsed(
                    used.player(), used.installation(), used.planet(), used.areaIndex());
            case Event.SkirmishPaired paired -> new RedactedEvent.SkirmishPaired(
                    paired.attackerUnit(), paired.defenderUnit());
            case Event.SkirmishUnpaired unpaired -> new RedactedEvent.SkirmishUnpaired(unpaired.skirmishIndex());
            case Event.BattleSideAwaited awaited -> new RedactedEvent.BattleSideAwaited(awaited.side());
            case Event.BattleWideDetectorGranted granted -> new RedactedEvent.BattleWideDetectorGranted(
                    granted.side(), granted.payment(), granted.tokensSpent());
            case Event.EventCardDiscardedFromPlayArea discarded -> new RedactedEvent.EventCardDiscardedFromPlayArea(
                    discarded.player(), discarded.card());
            case Event.BattleWideBonusGranted granted -> new RedactedEvent.BattleWideBonusGranted(
                    granted.side(), granted.card(), granted.bonus());
            case Event.HeroBattleWideBonusGranted granted -> new RedactedEvent.HeroBattleWideBonusGranted(
                    granted.side(), granted.hero(), granted.bonus());
            case Event.CardPlayConstraintImposed imposed -> new RedactedEvent.CardPlayConstraintImposed(
                    imposed.constrainedSide(), imposed.card());
            case Event.PlayAreaTechnologyReturnedToDeck returned -> new RedactedEvent.PlayAreaTechnologyReturnedToDeck(
                    returned.player(), returned.card());
            case Event.WorkerDestroyed destroyed -> new RedactedEvent.WorkerDestroyed(destroyed.player());
            case Event.WorkerMovedToUnavailablePool moved -> new RedactedEvent.WorkerMovedToUnavailablePool(
                    moved.player(), moved.skirmishIndex());
            case Event.WorkersDestroyedOnResourceCard destroyed -> new RedactedEvent.WorkersDestroyedOnResourceCard(
                    destroyed.player(), destroyed.card());
            case Event.UnitMindControlled mindControlled -> new RedactedEvent.UnitMindControlled(
                    mindControlled.unit(), mindControlled.newController());
            case Event.RecallUsed used -> new RedactedEvent.RecallUsed();
            case Event.DefendOrderBegan began -> new RedactedEvent.DefendOrderBegan(
                    began.player(), began.planet(), began.areaIndex());
            case Event.GuardTokenPlaced placed -> new RedactedEvent.GuardTokenPlaced(
                    placed.player(), placed.token(), placed.planet(), placed.areaIndex());
            case Event.GuardTokenDiscardedForHealthBonus discarded -> new RedactedEvent.GuardTokenDiscardedForHealthBonus(
                    discarded.player(), discarded.side(), discarded.token(), discarded.bonus());
            case Event.GuardTokenDiscarded discarded -> new RedactedEvent.GuardTokenDiscarded(
                    discarded.owner(), discarded.token());
            case Event.SupportAssigned assigned -> new RedactedEvent.SupportAssigned(
                    assigned.supportingUnit(), assigned.skirmishIndex());
            case Event.SupportUnassigned unassigned -> new RedactedEvent.SupportUnassigned(
                    unassigned.supportingUnit(), unassigned.skirmishIndex());
            case Event.DefensiveModuleUnitsSwapped swapped -> new RedactedEvent.DefensiveModuleUnitsSwapped(
                    swapped.player(), swapped.unitA(), swapped.skirmishIndexA(), swapped.frontLineA(),
                    swapped.unitB(), swapped.skirmishIndexB(), swapped.frontLineB());
            case Event.StandardCardPlaced placed -> new RedactedEvent.StandardCardPlaced(
                    placed.player(), placed.side(), placed.skirmishIndex(),
                    placed.player().equals(viewer) || placed.faceUp() ? Optional.of(placed.card()) : Optional.empty(),
                    placed.faceUp());
            case Event.ReinforcementCardPlaced placed -> new RedactedEvent.ReinforcementCardPlaced(
                    placed.player(), placed.side(), placed.skirmishIndex(),
                    placed.player().equals(viewer) || placed.faceUp() ? Optional.of(placed.card()) : Optional.empty(),
                    placed.faceUp());
            case Event.CombatCardUnplaced unplaced -> new RedactedEvent.CombatCardUnplaced(
                    unplaced.player(), unplaced.side(), unplaced.skirmishIndex(), unplaced.slot(),
                    unplaced.player().equals(viewer) ? Optional.of(unplaced.card()) : Optional.empty());
            case Event.CombatCardReturnedToDeck returned -> new RedactedEvent.CombatCardReturnedToDeck(
                    returned.player(), returned.side(), returned.skirmishIndex());
            case Event.CombatCardPlacedFromDeck placed -> new RedactedEvent.CombatCardPlacedFromDeck(
                    placed.player(), placed.side(), placed.skirmishIndex(),
                    placed.faceUp() ? Optional.of(placed.standardCard()) : Optional.empty(),
                    placed.combatCardDrawPile().size(), placed.discardPile());
            case Event.AdaptiveStrategyCardsDrawn drawn -> new RedactedEvent.AdaptiveStrategyCardsDrawn(
                    drawn.player(), drawn.side(), drawn.skirmishIndex(), drawn.card(),
                    drawn.player().equals(viewer) ? Optional.of(drawn.candidateA()) : Optional.empty(),
                    drawn.player().equals(viewer) ? Optional.of(drawn.candidateB()) : Optional.empty(),
                    drawn.combatCardDrawPile().size(), drawn.discardPile());
            case Event.AdaptiveStrategyCardChosen chosen -> new RedactedEvent.AdaptiveStrategyCardChosen(
                    chosen.player(), chosen.side(), chosen.skirmishIndex(),
                    chosen.player().equals(viewer) || chosen.faceUp() ? Optional.of(chosen.chosen()) : Optional.empty(),
                    Optional.of(chosen.discarded()), chosen.faceUp());
            case Event.SkirmishCardsRevealed revealed -> new RedactedEvent.SkirmishCardsRevealed(
                    revealed.skirmishIndex(), toRedactedSideResult(revealed.attacker()),
                    toRedactedSideResult(revealed.defender()));
            case Event.CombatCardsFlipped flipped -> new RedactedEvent.CombatCardsFlipped(
                    flipped.skirmishIndex(), flipped.attackerStandard(), flipped.attackerReinforcement(),
                    flipped.defenderStandard(), flipped.defenderReinforcement());
            case Event.SkirmishTargetChoiceAwaited awaited -> new RedactedEvent.SkirmishTargetChoiceAwaited(
                    awaited.skirmishIndex(), awaited.awaiting());
            case Event.SkirmishResolved resolved -> new RedactedEvent.SkirmishResolved(
                    resolved.skirmishIndex(), resolved.returnedToTechnologyDeck(), resolved.triggeredSplash());
            case Event.CombatCardCanceled canceled -> new RedactedEvent.CombatCardCanceled(
                    canceled.skirmishIndex(), canceled.side(), canceled.slot(), canceled.card());
            case Event.CancelReplacementAwaited awaited -> new RedactedEvent.CancelReplacementAwaited(
                    awaited.skirmishIndex(), awaited.awaiting());
            case Event.CancelReplacementFulfilled fulfilled -> new RedactedEvent.CancelReplacementFulfilled(
                    fulfilled.skirmishIndex(), fulfilled.side());
            case Event.EndOfDestroyUnitsCasualtyAwaited awaited -> new RedactedEvent.EndOfDestroyUnitsCasualtyAwaited(
                    awaited.skirmishIndex(), awaited.abilityOwner());
            case Event.CollateralDamageTriggered triggered -> new RedactedEvent.CollateralDamageTriggered(
                    triggered.triggered().skirmishIndex(), triggered.triggered().side());
            case Event.CollateralDamageResolved resolved -> new RedactedEvent.CollateralDamageResolved(
                    resolved.resolved().skirmishIndex(), resolved.resolved().side());
            case Event.ForcedDestroyChoiceAwaited awaited -> new RedactedEvent.ForcedDestroyChoiceAwaited(
                    awaited.skirmishIndex(), awaited.abilityOwner());
            case Event.PreValueForcedDestroyChoiceAwaited awaited ->
                    new RedactedEvent.PreValueForcedDestroyChoiceAwaited(
                            awaited.skirmishIndex(), awaited.abilityOwner());
            case Event.StartOfBattleForcedDestroyChoiceAwaited awaited ->
                    new RedactedEvent.StartOfBattleForcedDestroyChoiceAwaited(awaited.abilityOwner(), awaited.heroSource());
            case Event.StartOfBattleForcedDestroyResolved resolved ->
                    new RedactedEvent.StartOfBattleForcedDestroyResolved();
            case Event.CloakWithdrawalAwaited awaited -> new RedactedEvent.CloakWithdrawalAwaited(
                    awaited.skirmishIndex(), awaited.side(), awaited.unit());
            case Event.CloakWithdrawalResolved resolved -> new RedactedEvent.CloakWithdrawalResolved(
                    resolved.skirmishIndex(), resolved.side());
            case Event.CloakWithdrawalImpossible impossible -> new RedactedEvent.CloakWithdrawalImpossible(
                    impossible.skirmishIndex(), impossible.side(), impossible.unit());
            case Event.SplashTriggerCredited credited -> new RedactedEvent.SplashTriggerCredited(
                    credited.skirmishIndex(), credited.side());
            case Event.ExtraCasualtiesScheduled scheduled -> new RedactedEvent.ExtraCasualtiesScheduled(
                    scheduled.side(), scheduled.count());
            case Event.SplashCasualtyResolved resolved -> new RedactedEvent.SplashCasualtyResolved(
                    resolved.resolved(), resolved.returnedToTechnologyDeck());
            case Event.RechargeChoiceAwaited awaited -> new RedactedEvent.RechargeChoiceAwaited(
                    awaited.skirmishIndex(), awaited.side(), awaited.slot(), awaited.card(), awaited.grantingTechnology());
            case Event.RechargeChoiceResolved resolved -> new RedactedEvent.RechargeChoiceResolved(
                    resolved.skirmishIndex(), resolved.side());
            case Event.CardRecharged recharged -> new RedactedEvent.CardRecharged(
                    recharged.skirmishIndex(), recharged.side(), recharged.slot(), recharged.card(),
                    recharged.grantingTechnology());
            case Event.LeadershipCardArmed armed -> new RedactedEvent.LeadershipCardArmed(
                    armed.player(), armed.card(), armed.effect());
            case Event.ArmedLeadershipCardsExpired expired -> new RedactedEvent.ArmedLeadershipCardsExpired(
                    expired.expired());
            case Event.OrderExecutedAsSpecialByLeadershipCard executed ->
                    new RedactedEvent.OrderExecutedAsSpecialByLeadershipCard(
                            executed.order(), executed.card(), executed.asType());
            case Event.LeadershipBuildOrderFinished finished -> new RedactedEvent.LeadershipBuildOrderFinished(
                    finished.order());
            case Event.PlayersSeated seated ->
                    new RedactedEvent.PlayersSeated(seated.turnOrder(), seated.firstPlayer());
            case Event.OvermindOrdersPlaced placed ->
                    new RedactedEvent.OvermindOrdersPlaced(placed.overmind(), placed.orders());
            case Event.OvermindTurnEnded ended -> new RedactedEvent.OvermindTurnEnded(ended.overmind());
            case Event.StartingForcesListed listed -> new RedactedEvent.StartingForcesListed(listed.forces());
            case Event.StartingUpgradesGranted granted -> new RedactedEvent.StartingUpgradesGranted(
                    granted.player(), granted.buildingLevels(), granted.moduleCounts());
            case Event.EventCardsSetAside aside -> new RedactedEvent.EventCardsSetAside(
                    aside.player(), aside.player().equals(viewer) ? aside.cards() : HashTreePSet.empty());
            case Event.BunkerRepaired repaired -> new RedactedEvent.BunkerRepaired(
                    repaired.order(), repaired.player(), repaired.card(), repaired.payments(),
                    repaired.tokensSpent());
            case Event.ScenarioItemPlaced placed ->
                    new RedactedEvent.ScenarioItemPlaced(placed.item(), placed.place());
            case Event.FactionDealt dealt -> new RedactedEvent.FactionDealt(dealt.player(), dealt.faction());
            case Event.UnplacedPlanetsReturned returned ->
                    new RedactedEvent.UnplacedPlanetsReturned(returned.planets());
            case Event.SpecialOrderTokenRemoved removed -> new RedactedEvent.SpecialOrderTokenRemoved(removed.order());
            case Event.EventDeckRebuilt rebuilt -> new RedactedEvent.EventDeckRebuilt(rebuilt.deck().size());
            case Event.ResourceTokensOwed owed -> new RedactedEvent.ResourceTokensOwed(owed.player(), owed.amount());
            case Event.OwedResourceTokensTaken taken ->
                    new RedactedEvent.OwedResourceTokensTaken(taken.player(), taken.tokens());
            case Event.EliminatedPlayerPiecesRemoved removed -> new RedactedEvent.EliminatedPlayerPiecesRemoved(
                    removed.player(), removed.units(), removed.installations(), removed.transports(),
                    removed.guardTokens(), removed.bases());
            case Event.PlayerForfeited forfeited -> new RedactedEvent.PlayerForfeited(forfeited.player());
            case Event.UndoPointSet set -> new RedactedEvent.UndoPointSet(set.player());
            case Event.UndoPointsCleared _ -> new RedactedEvent.UndoPointsCleared();
            case Event.MoveUndone undone -> new RedactedEvent.MoveUndone(undone.player());
            case Event.FactionChoiceMoved moved -> new RedactedEvent.FactionChoiceMoved(moved.player(), moved.last());
            case Event.PlanningTurnsDropped dropped -> new RedactedEvent.PlanningTurnsDropped(dropped.player());
            case Event.UnusedLeadershipCardExecuted executed -> new RedactedEvent.UnusedLeadershipCardExecuted(
                    executed.player(), executed.eventCard(), executed.card(), executed.keptInPlayArea());
        };
    }

    /** {@code BTL-BG-150}: {@code Event.SkirmishCardsRevealed.SideResult} is public to every viewer. */
    private static RedactedEvent.SkirmishCardsRevealed.SideResult toRedactedSideResult(
            Event.SkirmishCardsRevealed.SideResult result) {
        return new RedactedEvent.SkirmishCardsRevealed.SideResult(
                result.standard(), result.reinforcement(), result.reinforcementEligible(), result.majorUsed(),
                result.finalAttack(), result.finalHealth());
    }
}
