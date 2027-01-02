package engine.reduce.applier;

import engine.event.Event;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.ConquestPointToken;
import engine.state.ConquestPointTokenId;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.Flow;
import engine.state.GameState;
import engine.state.GuardToken;
import engine.state.GuardTokenId;
import engine.state.Installation;
import engine.state.InstallationId;
import engine.state.ModuleType;
import engine.state.NavigationRoute;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.Rng;
import engine.state.RouteId;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.UndoPoint;
import engine.state.Unit;
import engine.state.ScenarioItem;
import engine.state.ScenarioItemPlace;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The deterministic fold: {@code state + event -> state'}, no rule evaluation, no I/O.
 * Owns the shared dispatch seam, the small voluntary-destruction folds, and the
 * {@link GameState}/{@link Player} copy-constructor helpers every sibling needs.
 * The {@code withXxx} helpers are package-private so siblings can install what
 * their event already carries without re-deriving it.
 */
public final class Applier {

    private Applier() {
    }

    public static GameState apply(GameState state, Event event) {
        GameState next = applyEvent(state, event);
        return event.rngAfter().map(rng -> withRng(next, rng)).orElse(next);
    }

    /**
     * Folds {@code events} onto {@code state} in order, one {@link #apply} call per event.
     * Used by deciders to preview state after events before deciding further.
     */
    public static GameState applyAll(GameState state, List<Event> events) {
        GameState result = state;
        for (Event event : events) {
            result = apply(result, event);
        }
        return result;
    }

    private static GameState applyEvent(GameState state, Event event) {
        return switch (event) {
            case Event.OrderPlaced placed -> PlanningApplier.applyOrderPlaced(state, placed);
            case Event.DefendOrderBegan began -> PlanningApplier.applyDefendOrderBegan(state, began);
            case Event.GuardTokenPlaced placed -> PlanningApplier.applyGuardTokenPlaced(state, placed);
            case Event.GuardTokenDiscardedForHealthBonus discarded ->
                    BattleApplier.applyGuardTokenDiscardedForHealthBonus(state, discarded);
            case Event.GuardTokenDiscarded discarded -> applyGuardTokenDiscarded(state, discarded);
            case Event.ExecutionPhaseBegan began -> PlanningApplier.applyExecutionPhaseBegan(state, began);
            case Event.OrderRevealed revealed -> ExecutionApplier.applyOrderRevealed(state, revealed);
            case Event.OrderRevealReactionsOpened opened ->
                    ExecutionApplier.applyOrderRevealReactionsOpened(state, opened);
            case Event.OrderRevealReactionDeclined declined ->
                    ExecutionApplier.applyOrderRevealReactionDeclined(state, declined);
            case Event.MaelstromUsed used -> ExecutionApplier.applyMaelstromUsed(state, used);
            case Event.OrderReturned returned -> ExecutionApplier.applyOrderReturned(state, returned);
            case Event.ExecutionTurnAdvanced advanced -> ExecutionApplier.applyExecutionTurnAdvanced(state, advanced);
            case Event.StarOrderTreatedAsSpecial treated ->
                    ExecutionApplier.applyStarOrderTreatedAsSpecial(state, treated);
            case Event.OrderExecutedAsSpecialByLeadershipCard executed ->
                    ExecutionApplier.applyOrderExecutedAsSpecialByLeadershipCard(state, executed);
            case Event.LeadershipCardArmed armed -> LeadershipApplier.applyLeadershipCardArmed(state, armed);
            case Event.ArmedLeadershipCardsExpired expired ->
                    LeadershipApplier.applyArmedLeadershipCardsExpired(state, expired);
            case Event.LeadershipBuildOrderFinished finished ->
                    BuildApplier.applyLeadershipBuildOrderFinished(state, finished);
            case Event.UnusedLeadershipCardExecuted executed ->
                    LeadershipApplier.applyUnusedLeadershipCardExecuted(state, executed);
            case Event.EventCardDrawn drawn -> ExecutionApplier.applyEventCardDrawn(state, drawn);
            case Event.BuildingStarted started -> BuildApplier.applyBuildingStarted(state, started);
            case Event.BuildStepAdvanced advanced -> BuildApplier.applyBuildStepAdvanced(state, advanced);
            case Event.WorkersBuilt built -> BuildApplier.applyWorkersBuilt(state, built);
            case Event.TransportBuilt built -> BuildApplier.applyTransportBuilt(state, built);
            case Event.FreeBuildClaimed claimed -> BuildApplier.applyFreeBuildClaimed(state, claimed);
            case Event.UnitBuilt built -> BuildApplier.applyUnitBuilt(state, built);
            case Event.BaseBuilt built -> BuildApplier.applyBaseBuilt(state, built);
            case Event.BuildingPurchased purchased -> BuildApplier.applyBuildingPurchased(state, purchased);
            case Event.ModulePurchased purchased -> BuildApplier.applyModulePurchased(state, purchased);
            case Event.ResearchStarted started -> ResearchApplier.applyResearchStarted(state, started);
            case Event.ResearchStepAdvanced advanced -> ResearchApplier.applyResearchStepAdvanced(state, advanced);
            case Event.TechnologyPurchased purchased -> ResearchApplier.applyTechnologyPurchased(state, purchased);
            case Event.TechnologyCardMovedToHand moved -> ResearchApplier.applyTechnologyCardMovedToHand(state, moved);
            case Event.MobilizationStarted started -> MobilizeApplier.applyMobilizationStarted(state, started);
            case Event.UnitMoved moved -> MobilizeApplier.applyUnitMoved(state, moved);
            case Event.BaseMoved moved -> MobilizeApplier.applyBaseMoved(state, moved);
            case Event.OrderTokenPlacedInBattle started -> BattleApplier.applyOrderTokenPlacedInBattle(state, started);
            case Event.BattleStepAdvanced advanced -> BattleApplier.applyBattleStepAdvanced(state, advanced);
            case Event.CombatCardsDrawn drawn -> BattleApplier.applyCombatCardsDrawn(state, drawn);
            case Event.BattleOutcomeDetermined determined ->
                    BattleApplier.applyBattleOutcomeDetermined(state, determined);
            case Event.RetreatPending pending -> BattleApplier.applyRetreatPending(state, pending);
            case Event.ExcessUnitLossPending pending -> BattleApplier.applyExcessUnitLossPending(state, pending);
            case Event.BattleConcluded concluded -> BattleApplier.applyBattleConcluded(state, concluded);
            case Event.InstallationSwapOfferAwaited awaited ->
                    BattleApplier.applyInstallationSwapOfferAwaited(state, awaited);
            case Event.InstallationSwapOfferResolved resolved ->
                    BattleApplier.applyInstallationSwapOfferResolved(state, resolved);
            case Event.InstallationSwapUsed used -> BattleApplier.applyInstallationSwapUsed(state, used);
            case Event.SkirmishPaired paired -> BattleApplier.applySkirmishPaired(state, paired);
            case Event.SkirmishUnpaired unpaired -> BattleApplier.applySkirmishUnpaired(state, unpaired);
            case Event.BattleSideAwaited awaited -> BattleApplier.applyBattleSideAwaited(state, awaited);
            case Event.SupportAssigned assigned -> BattleApplier.applySupportAssigned(state, assigned);
            case Event.SupportUnassigned unassigned -> BattleApplier.applySupportUnassigned(state, unassigned);
            case Event.DefensiveModuleUnitsSwapped swapped -> BattleApplier.applyDefensiveModuleUnitsSwapped(state, swapped);
            case Event.StandardCardPlaced placed -> BattleApplier.applyStandardCardPlaced(state, placed);
            case Event.ReinforcementCardPlaced placed -> BattleApplier.applyReinforcementCardPlaced(state, placed);
            case Event.CombatCardUnplaced unplaced -> BattleApplier.applyCombatCardUnplaced(state, unplaced);
            case Event.CombatCardReturnedToDeck returned -> BattleApplier.applyCombatCardReturnedToDeck(state, returned);
            case Event.CombatCardPlacedFromDeck placed -> BattleApplier.applyCombatCardPlacedFromDeck(state, placed);
            case Event.AdaptiveStrategyCardsDrawn drawn -> BattleApplier.applyAdaptiveStrategyCardsDrawn(state, drawn);
            case Event.AdaptiveStrategyCardChosen chosen -> BattleApplier.applyAdaptiveStrategyCardChosen(state, chosen);
            case Event.SkirmishCardsRevealed revealed -> BattleApplier.applySkirmishCardsRevealed(state, revealed);
            case Event.CombatCardsFlipped flipped -> BattleApplier.applyCombatCardsFlipped(state, flipped);
            case Event.SkirmishTargetChoiceAwaited awaited ->
                    BattleApplier.applySkirmishTargetChoiceAwaited(state, awaited);
            case Event.SkirmishResolved resolved -> BattleApplier.applySkirmishResolved(state, resolved);
            case Event.CombatCardCanceled canceled -> BattleApplier.applyCombatCardCanceled(state, canceled);
            case Event.CancelReplacementAwaited awaited ->
                    BattleApplier.applyCancelReplacementAwaited(state, awaited);
            case Event.CancelReplacementFulfilled fulfilled ->
                    BattleApplier.applyCancelReplacementFulfilled(state, fulfilled);
            case Event.EndOfDestroyUnitsCasualtyAwaited awaited ->
                    BattleApplier.applyEndOfDestroyUnitsCasualtyAwaited(state, awaited);
            case Event.CollateralDamageTriggered triggered ->
                    BattleApplier.applyCollateralDamageTriggered(state, triggered);
            case Event.CollateralDamageResolved resolved ->
                    BattleApplier.applyCollateralDamageResolved(state, resolved);
            case Event.ForcedDestroyChoiceAwaited awaited ->
                    BattleApplier.applyForcedDestroyChoiceAwaited(state, awaited);
            case Event.PreValueForcedDestroyChoiceAwaited awaited ->
                    BattleApplier.applyPreValueForcedDestroyChoiceAwaited(state, awaited);
            case Event.StartOfBattleForcedDestroyChoiceAwaited awaited ->
                    BattleApplier.applyStartOfBattleForcedDestroyChoiceAwaited(state, awaited);
            case Event.StartOfBattleForcedDestroyResolved resolved ->
                    BattleApplier.applyStartOfBattleForcedDestroyResolved(state, resolved);
            case Event.CloakWithdrawalAwaited awaited -> BattleApplier.applyCloakWithdrawalAwaited(state, awaited);
            case Event.CloakWithdrawalResolved resolved -> BattleApplier.applyCloakWithdrawalResolved(state, resolved);
            // The Event.UnitDestroyed right after it does the work.
            case Event.CloakWithdrawalImpossible impossible -> state;
            case Event.RechargeChoiceAwaited awaited -> BattleApplier.applyRechargeChoiceAwaited(state, awaited);
            case Event.RechargeChoiceResolved resolved -> BattleApplier.applyRechargeChoiceResolved(state, resolved);
            case Event.CardRecharged recharged -> BattleApplier.applyCardRecharged(state, recharged);
            case Event.BattleWideDetectorGranted granted -> BattleApplier.applyBattleWideDetectorGranted(state, granted);
            case Event.PlayAreaTechnologyReturnedToDeck returned ->
                    BattleApplier.applyPlayAreaTechnologyReturnedToDeck(state, returned);
            case Event.EventCardDiscardedFromPlayArea discarded ->
                    BattleApplier.applyEventCardDiscardedFromPlayArea(state, discarded);
            case Event.BattleWideBonusGranted granted -> BattleApplier.applyBattleWideBonusGranted(state, granted);
            case Event.HeroBattleWideBonusGranted granted -> BattleApplier.applyHeroBattleWideBonusGranted(state, granted);
            case Event.CardPlayConstraintImposed imposed -> BattleApplier.applyCardPlayConstraintImposed(state, imposed);
            case Event.WorkerDestroyed destroyed -> BattleApplier.applyWorkerDestroyed(state, destroyed);
            case Event.WorkerMovedToUnavailablePool moved ->
                    BattleApplier.applyWorkerMovedToUnavailablePool(state, moved);
            case Event.WorkersDestroyedOnResourceCard destroyed ->
                    BattleApplier.applyWorkersDestroyedOnResourceCard(state, destroyed);
            case Event.UnitMindControlled mindControlled ->
                    BattleApplier.applyUnitMindControlled(state, mindControlled);
            case Event.SplashTriggerCredited credited -> BattleApplier.applySplashTriggerCredited(state, credited);
            case Event.ExtraCasualtiesScheduled scheduled -> BattleApplier.applyExtraCasualtiesScheduled(state, scheduled);
            case Event.SplashCasualtyResolved resolved -> BattleApplier.applySplashCasualtyResolved(state, resolved);
            case Event.RecallUsed used -> MobilizeApplier.applyRecallUsed(state, used);
            case Event.UnitDestroyed destroyed -> applyUnitDestroyed(state, destroyed);
            case Event.BaseDestroyed destroyed -> applyBaseDestroyed(state, destroyed);
            case Event.InstallationDestroyed destroyed -> applyInstallationDestroyed(state, destroyed);
            case Event.TransportDestroyed destroyed -> applyTransportDestroyed(state, destroyed);
            case Event.RegroupingPhaseBegan began -> RegroupingApplier.applyRegroupingPhaseBegan(state, began);
            case Event.RegroupingStepAdvanced advanced -> RegroupingApplier.applyRegroupingStepAdvanced(state, advanced);
            case Event.ResourceCardLost lost -> RegroupingApplier.applyResourceCardLost(state, lost);
            case Event.ResourceCardGained gained -> RegroupingApplier.applyResourceCardGained(state, gained);
            case Event.WorkersRetrieved retrieved -> RegroupingApplier.applyWorkersRetrieved(state, retrieved);
            case Event.SpecialOrdersRetrievedFromPool retrieved ->
                    RegroupingApplier.applySpecialOrdersRetrievedFromPool(state, retrieved);
            case Event.ConquestPointsGained gained -> RegroupingApplier.applyConquestPointsGained(state, gained);
            case Event.GameEnded ended -> RegroupingApplier.applyGameEnded(state, ended);
            case Event.EventCardsRevealedToOwner revealed ->
                    RegroupingApplier.applyEventCardsRevealedToOwner(state, revealed);
            case Event.EventCardExecuted executed -> RegroupingApplier.applyEventCardExecuted(state, executed);
            case Event.EventCardDrawnForImmediateExecution drawn ->
                    RegroupingApplier.applyEventCardDrawnForImmediateExecution(state, drawn);
            case Event.UnitsGrantedByEventCard granted ->
                    RegroupingApplier.applyUnitsGrantedByEventCard(state, granted);
            case Event.TransportsGrantedByEventCard granted ->
                    RegroupingApplier.applyTransportsGrantedByEventCard(state, granted);
            case Event.ExtraEventCardExecutionChanged changed ->
                    RegroupingApplier.applyExtraEventCardExecutionChanged(state, changed);
            case Event.StrategyCardSuperseded superseded ->
                    RegroupingApplier.applyStrategyCardSuperseded(state, superseded);
            case Event.AreasDepletedByEventCard depleted ->
                    RegroupingApplier.applyAreasDepletedByEventCard(state, depleted);
            case Event.WorkersGrantedByEventCard granted ->
                    RegroupingApplier.applyWorkersGrantedByEventCard(state, granted);
            case Event.AreaUndepletedByEventCard undepleted ->
                    RegroupingApplier.applyAreaUndepletedByEventCard(state, undepleted);
            case Event.TransportsRelocatedByEventCard relocated ->
                    RegroupingApplier.applyTransportsRelocatedByEventCard(state, relocated);
            case Event.NavigationRouteEndpointsSwapped swapped ->
                    RegroupingApplier.applyNavigationRouteEndpointsSwapped(state, swapped);
            case Event.IndustrialStrategyUsed used -> RegroupingApplier.applyIndustrialStrategyUsed(state, used);
            case Event.CombatCardsRecoveredByStrategy recovered ->
                    RegroupingApplier.applyCombatCardsRecoveredByStrategy(state, recovered);
            case Event.BuildingGrantedByEventCard granted ->
                    RegroupingApplier.applyBuildingGrantedByEventCard(state, granted);
            case Event.ModuleGrantedByEventCard granted -> RegroupingApplier.applyModuleGrantedByEventCard(state, granted);
            case Event.TechnologyGrantedByEventCard granted ->
                    RegroupingApplier.applyTechnologyGrantedByEventCard(state, granted);
            case Event.TechnologyCardMovedToHandByEventCard moved ->
                    RegroupingApplier.applyTechnologyCardMovedToHandByEventCard(state, moved);
            case Event.StrategyChoiceResolved resolved -> RegroupingApplier.applyStrategyChoiceResolved(state, resolved);
            case Event.EventCardsDiscardedUnexecuted discarded ->
                    RegroupingApplier.applyEventCardsDiscardedUnexecuted(state, discarded);
            case Event.HandLimitExceeded exceeded -> RegroupingApplier.applyHandLimitExceeded(state, exceeded);
            case Event.CombatCardsDiscarded discarded -> RegroupingApplier.applyCombatCardsDiscarded(state, discarded);
            case Event.HandLimitSatisfied satisfied -> RegroupingApplier.applyHandLimitSatisfied(state, satisfied);
            case Event.FirstPlayerPassed passed -> RegroupingApplier.applyFirstPlayerPassed(state, passed);
            case Event.PlanningPhaseBegan began -> RegroupingApplier.applyPlanningPhaseBegan(state, began);
            case Event.EventCardDiscardedBySaboteur discarded ->
                    RegroupingApplier.applyEventCardDiscardedBySaboteur(state, discarded);
            case Event.EventCardShuffledBackIntoDeck shuffled ->
                    RegroupingApplier.applyEventCardShuffledBackIntoDeck(state, shuffled);
            case Event.DoubleTimeUsed used -> RegroupingApplier.applyDoubleTimeUsed(state, used);
            case Event.DesperateMeasuresUsed used -> ExecutionApplier.applyDesperateMeasuresUsed(state, used);
            case Event.PlanningPhaseCloseChoicesOpened opened ->
                    PlanningApplier.applyPlanningPhaseCloseChoicesOpened(state, opened);
            case Event.PreemptiveActionUsed used -> PlanningApplier.applyPreemptiveActionUsed(state, used);
            case Event.PreemptiveActionDeclined declined ->
                    PlanningApplier.applyPreemptiveActionDeclined(state, declined);
            case Event.UnexpectedActionUsed used -> PlanningApplier.applyUnexpectedActionUsed(state, used);
            case Event.UnexpectedActionDeclined declined ->
                    PlanningApplier.applyUnexpectedActionDeclined(state, declined);
            case Event.OrderStackRotationChoicesOpened opened ->
                    PlanningApplier.applyOrderStackRotationChoicesOpened(state, opened);
            case Event.OrderStackRotated rotated -> PlanningApplier.applyOrderStackRotated(state, rotated);
            case Event.OrderStackRotationDeclined declined ->
                    PlanningApplier.applyOrderStackRotationDeclined(state, declined);
            case Event.PlayerEliminated eliminated -> applyPlayerEliminated(state, eliminated);
            case Event.SetupStepAdvanced advanced -> SetupApplier.applySetupStepAdvanced(state, advanced);
            case Event.FirstPlayerDetermined determined ->
                    SetupApplier.applyFirstPlayerDetermined(state, determined);
            case Event.FirstPlayerReassigned reassigned ->
                    SetupApplier.applyFirstPlayerReassigned(state, reassigned);
            case Event.FactionChoiceMoved moved -> SetupApplier.applyFactionChoiceMoved(state, moved);
            case Event.FactionChosen chosen -> SetupApplier.applyFactionChosen(state, chosen);
            case Event.OvermindOrdersPlaced placed -> ScenarioApplier.applyOvermindOrdersPlaced(state, placed);
            case Event.OvermindTurnEnded ignored -> ScenarioApplier.applyOvermindTurnEnded(state);
            case Event.PlayersSeated seated -> ScenarioApplier.applyPlayersSeated(state, seated);
            case Event.StartingForcesListed listed -> ScenarioApplier.applyStartingForcesListed(state, listed);
            case Event.StartingUpgradesGranted granted ->
                    ScenarioApplier.applyStartingUpgradesGranted(state, granted);
            case Event.EventCardsSetAside aside -> ScenarioApplier.applyEventCardsSetAside(state, aside);
            case Event.BunkerRepaired repaired -> ScenarioApplier.applyBunkerRepaired(state, repaired);
            case Event.ScenarioItemPlaced placed -> Applier.withScenarioItems(
                    state, state.scenarioItems().plus(placed.item(), placed.place()));
            case Event.FactionDealt dealt -> VariantApplier.applyFactionDealt(state, dealt);
            case Event.UnplacedPlanetsReturned returned -> VariantApplier.applyUnplacedPlanetsReturned(state, returned);
            case Event.SpecialOrderTokenRemoved removed -> VariantApplier.applySpecialOrderTokenRemoved(state, removed);
            case Event.EventDeckRebuilt rebuilt -> VariantApplier.applyEventDeckRebuilt(state, rebuilt);
            case Event.ResourceTokensOwed owed -> VariantApplier.applyResourceTokensOwed(state, owed);
            case Event.OwedResourceTokensTaken taken -> VariantApplier.applyOwedResourceTokensTaken(state, taken);
            case Event.PlayerForfeited forfeited ->
                    withForfeited(state, state.forfeited().plus(forfeited.player()));
            case Event.UndoPointSet set -> UndoApplier.applyUndoPointSet(state, set);
            case Event.UndoPointsCleared _ -> withUndoPoints(state, TreePVector.empty());
            case Event.MoveUndone _ -> UndoApplier.applyMoveUndone(state);
            case Event.PlanningTurnsDropped dropped -> PlanningApplier.applyPlanningTurnsDropped(state, dropped);
            case Event.EliminatedPlayerPiecesRemoved removed ->
                    VariantApplier.applyEliminatedPlayerPiecesRemoved(state, removed);
            case Event.LeadershipChoiceOpened opened -> LeadershipApplier.applyLeadershipChoiceOpened(state, opened);
            case Event.LeadershipCardCommitted committed ->
                    LeadershipApplier.applyLeadershipCardCommitted(state, committed);
            case Event.LeadershipCardsRevealed revealed ->
                    LeadershipApplier.applyLeadershipCardsRevealed(state, revealed);
            case Event.SubtlePlanningUsed used -> LeadershipApplier.applySubtlePlanningUsed(state, used);
            case Event.ResourceTokensGranted granted -> LeadershipApplier.applyResourceTokensGranted(state, granted);
            case Event.UndepleteChoiceOpened opened -> LeadershipApplier.applyUndepleteChoiceOpened(state, opened);
            case Event.ResourceCardsUndepletedByLeadershipCard undepleted ->
                    RegroupingApplier.applyResourceCardsUndepletedByLeadershipCard(state, undepleted);
            case Event.WarpGateRelocationChoiceOpened opened ->
                    LeadershipApplier.applyWarpGateRelocationChoiceOpened(state, opened);
            case Event.HeroRespawnChoiceOpened opened -> LeadershipApplier.applyHeroRespawnChoiceOpened(state, opened);
            case Event.HeroRespawned respawned -> LeadershipApplier.applyHeroRespawned(state, respawned);
            case Event.HeroRespawnDeclined declined -> LeadershipApplier.applyHeroRespawnDeclined(state, declined);
            case Event.UnitsRelocatedByWarpGate relocated ->
                    LeadershipApplier.applyUnitsRelocatedByWarpGate(state, relocated);
            case Event.WarpGateRelocationDeclined declined ->
                    LeadershipApplier.applyWarpGateRelocationDeclined(state, declined);
            case Event.UnitsMintedOnLeadershipCard minted ->
                    LeadershipApplier.applyUnitsMintedOnLeadershipCard(state, minted);
            case Event.UnitsMovedFromLeadershipCard moved ->
                    LeadershipApplier.applyUnitsMovedFromLeadershipCard(state, moved);
            case Event.UnitBuiltOntoLeadershipCard built ->
                    LeadershipApplier.applyUnitBuiltOntoLeadershipCard(state, built);
            case Event.ConquestPointsLost conquestPointsLost -> TerranLeadershipApplier.applyConquestPointsLost(state, conquestPointsLost);
            case Event.BuildingsGrantedByLeadershipCard buildingsGrantedByLeadershipCard -> TerranLeadershipApplier.applyBuildingsGrantedByLeadershipCard(state, buildingsGrantedByLeadershipCard);
            case Event.FreeUnitPlacementPending freeUnitPlacementPending -> TerranLeadershipApplier.applyFreeUnitPlacementPending(state, freeUnitPlacementPending);
            case Event.FreeLeadershipUnitPlaced freeLeadershipUnitPlaced -> TerranLeadershipApplier.applyFreeLeadershipUnitPlaced(state, freeLeadershipUnitPlaced);
            case Event.FreeUnitPlacementEnded freeUnitPlacementEnded -> TerranLeadershipApplier.applyFreeUnitPlacementEnded(state, freeUnitPlacementEnded);
            case Event.PsiDisruptorPlanetChoicePending psiDisruptorPlanetChoicePending -> TerranLeadershipApplier.applyPsiDisruptorPlanetChoicePending(state, psiDisruptorPlanetChoicePending);
            case Event.PsiDisruptorImpossible psiDisruptorImpossible -> TerranLeadershipApplier.applyPsiDisruptorImpossible(state, psiDisruptorImpossible);
            case Event.PsiDisruptorPlanetChosen psiDisruptorPlanetChosen -> TerranLeadershipApplier.applyPsiDisruptorPlanetChosen(state, psiDisruptorPlanetChosen);
            case Event.PsiDisruptorRetreatResolved psiDisruptorRetreatResolved -> TerranLeadershipApplier.applyPsiDisruptorRetreatResolved(state, psiDisruptorRetreatResolved);
            case Event.PsiDisruptorResolved psiDisruptorResolved -> TerranLeadershipApplier.applyPsiDisruptorResolved(state, psiDisruptorResolved);
            case Event.LeadershipCardDecisionLapsed lapsed ->
                    StageThreeLeadershipApplier.applyLeadershipCardDecisionLapsed(state, lapsed);
            case Event.RegroupingDecisionsDropped dropped ->
                    RegroupingApplier.applyRegroupingDecisionsDropped(state, dropped);
            case Event.HeroPlacementPending pending -> LeadershipApplier.applyHeroPlacementPending(state, pending);
            case Event.HeroPlacementImpossible impossible ->
                    LeadershipApplier.applyHeroPlacementImpossible(state, impossible);
            case Event.HeroPlaced placed -> LeadershipApplier.applyHeroPlaced(state, placed);
            case Event.FreeHeroResearchPending pending ->
                    LeadershipApplier.applyFreeHeroResearchPending(state, pending);
            case Event.TechnologyGrantedByHeroGain granted ->
                    LeadershipApplier.applyTechnologyGrantedByHeroGain(state, granted);
            case Event.FreeHeroResearchDeclined declined ->
                    LeadershipApplier.applyFreeHeroResearchDeclined(state, declined);
            case Event.CombatDeckSearchPending pending ->
                    LeadershipApplier.applyCombatDeckSearchPending(state, pending);
            case Event.LeadershipCardResolutionPending pending ->
                    StageThreeLeadershipApplier.applyLeadershipCardResolutionPending(state, pending);
            case Event.TransportImmunityGranted granted ->
                    StageThreeLeadershipApplier.applyTransportImmunityGranted(state, granted);
            case Event.TransportImmunityCountedDown counted ->
                    StageThreeLeadershipApplier.applyTransportImmunityCountedDown(state, counted);
            case Event.TransportsPlacedByLeadershipCard placed ->
                    StageThreeLeadershipApplier.applyTransportsPlacedByLeadershipCard(state, placed);
            case Event.UltimateSacrificeResolved resolved ->
                    StageThreeLeadershipApplier.applyUltimateSacrificeResolved(state, resolved);
            case Event.VictoryChecksSkippedByLeadershipCard skipped ->
                    StageThreeLeadershipApplier.applyVictoryChecksSkippedByLeadershipCard(state, skipped);
            case Event.DoubleOrderPlacementGranted granted ->
                    StageThreeLeadershipApplier.applyDoubleOrderPlacementGranted(state, granted);
            case Event.BonusOrderPlacementDeclined declined ->
                    StageThreeLeadershipApplier.applyBonusOrderPlacementDeclined(state, declined);
            case Event.CombatCardSearchedByHero searched ->
                    LeadershipApplier.applyCombatCardSearchedByHero(state, searched);
            case Event.ConquestPointTokenPlacementPending pending ->
                    LeadershipApplier.applyConquestPointTokenPlacementPending(state, pending);
            case Event.ConquestPointTokenPlaced placed -> LeadershipApplier.applyConquestPointTokenPlaced(state, placed);
            case Event.HeroRetaliationPending pending ->
                    HeroRetaliationApplier.applyHeroRetaliationPending(state, pending);
            case Event.HeroRetaliationImpossible impossible ->
                    HeroRetaliationApplier.applyHeroRetaliationImpossible(state, impossible);
            case Event.HeroRetaliationTargetDestroyed destroyed ->
                    HeroRetaliationApplier.applyHeroRetaliationTargetDestroyed(state, destroyed);
            case Event.HeroRetaliationDeclined declined ->
                    HeroRetaliationApplier.applyHeroRetaliationDeclined(state, declined);
            case Event.EventDeckAssembled assembled -> SetupApplier.applyEventDeckAssembled(state, assembled);
            case Event.PlanetsDrawn drawn -> SetupApplier.applyPlanetsDrawn(state, drawn);
            case Event.PlanetPlaced placed -> SetupApplier.applyPlanetPlaced(state, placed);
            case Event.NavigationRouteCreated created -> SetupApplier.applyNavigationRouteCreated(state, created);
            case Event.BaseDecisionPending pending -> SetupApplier.applyBaseDecisionPending(state, pending);
            case Event.BasePlaced placed -> SetupApplier.applyBasePlaced(state, placed);
            case Event.BasePlacementDeclined declined -> SetupApplier.applyBasePlacementDeclined(state, declined);
            case Event.InstallationDecisionPending pending ->
                    SetupApplier.applyInstallationDecisionPending(state, pending);
            case Event.InstallationPlaced placed -> SetupApplier.applyInstallationPlaced(state, placed);
            case Event.ZAxisRoutePlacementBegan began -> SetupApplier.applyZAxisRoutePlacementBegan(state, began);
            case Event.ZAxisRouteCreated created -> SetupApplier.applyZAxisRouteCreated(state, created);
            case Event.ZAxisRouteUnplaceable unplaceable -> SetupApplier.applyZAxisRouteUnplaceable(state, unplaceable);
            case Event.StartingForcesPlaced placed -> SetupApplier.applyStartingForcesPlaced(state, placed);
            case Event.FactionDecksSplit split -> SetupApplier.applyFactionDecksSplit(state, split);
            case Event.StartingHandDrawn drawn -> SetupApplier.applyStartingHandDrawn(state, drawn);
        };
    }

    /**
     * {@code RuleId.WIN_BG_090}: sets {@code event.player()}'s {@code Player.eliminated} true.
     * Mechanical install only; legality already checked.
     */
    private static GameState applyPlayerEliminated(GameState state, Event.PlayerEliminated event) {
        Player player = state.players().get(event.player());
        return withPlayers(state, state.players().plus(event.player(), withEliminated(player, true)));
    }

    /**
     * {@code RuleId.CORE_BG_060}/{@code RuleId.UNIT_BG_070}: removes {@code event.unit()} from
     * {@code GameState.units()} — returned to its owner's unused-components pile — and files the
     * reason with the battle it was lost in, if one is open.
     */
    private static GameState applyUnitDestroyed(GameState state, Event.UnitDestroyed event) {
        return BattleApplier.withLoss(
                withUnits(state, state.units().minus(event.unit())), event.unit(), event.cause());
    }

    /**
     * {@code RuleId.CORE_BG_060}/{@code RuleId.UNIT_BG_070}: removes {@code event.base()} from
     * {@code GameState.bases()} — returned to its owner's unused-components pile.
     */
    private static GameState applyBaseDestroyed(GameState state, Event.BaseDestroyed event) {
        GameState without = withBases(state, state.bases().minus(event.base()));
        Player player = state.players().get(event.player());
        return player == null ? without : withPlayers(without, state.players().plus(
                event.player(), player.withLostComponents(player.lostComponents().withBaseLost())));
    }

    /** {@code RuleId.REGR_BW_025}: removes {@code event.installation()} from {@code GameState.installations()}. */
    private static GameState applyInstallationDestroyed(GameState state, Event.InstallationDestroyed event) {
        return withInstallations(state, state.installations().minus(event.installation()));
    }

    /**
     * {@code RuleId.CORE_BG_060}/{@code RuleId.UNIT_BG_070}: removes {@code event.transport()} from
     * {@code GameState.transports()} — returned to its owner's unused-components pile.
     */
    private static GameState applyTransportDestroyed(GameState state, Event.TransportDestroyed event) {
        return withTransports(state, state.transports().minus(event.transport()));
    }

    /** {@code RuleId.DEF_BW_070}: removes {@code event.token()} from {@code GameState.guardTokens()}. */
    private static GameState applyGuardTokenDiscarded(GameState state, Event.GuardTokenDiscarded event) {
        return withGuardTokens(state, state.guardTokens().minus(event.token()));
    }

    static GameState withFlow(GameState state, Flow flow) {
        return new GameState(
                flow,
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withOrders(GameState state, PMap<OrderId, Order> orders) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                orders,
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withOrderStacks(GameState state, PMap<PlanetId, PVector<OrderId>> orderStacks) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                orderStacks,
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withPlayers(GameState state, PMap<PlayerId, Player> players) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                players,
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withPlanets(GameState state, PMap<PlanetId, Planet> planets) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                planets,
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withRoutes(GameState state, PMap<RouteId, NavigationRoute> routes) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                routes,
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withUnits(GameState state, PMap<UnitId, Unit> units) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                units,
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withBases(GameState state, PMap<BaseId, Base> bases) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                bases,
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withGuardTokens(GameState state, PMap<GuardTokenId, GuardToken> guardTokens) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                guardTokens,
                state.conquestPointTokens(),
                state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withConquestPointTokens(
            GameState state, PMap<ConquestPointTokenId, ConquestPointToken> conquestPointTokens) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(),
                conquestPointTokens,
                state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    /** (Return To Aiur, BW11) {@code state} with {@code GameState.transportImmunity} replaced. */
    static GameState withTransportImmunity(GameState state, PMap<PlayerId, Integer> immunity) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(),
                state.conquestPointTokens(),
                immunity, state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    /** {@code state} with {@code GameState.scenarioItems} replaced. */
    static GameState withScenarioItems(
            GameState state, PMap<ScenarioItem, ScenarioItemPlace> items) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(),
                state.conquestPointTokens(),
                state.transportImmunity(), items, state.forfeited(), state.undoPoints());
    }

    /** {@code state} with {@code GameState.forfeited} replaced. */
    static GameState withForfeited(GameState state, PSet<PlayerId> forfeited) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(),
                forfeited, state.undoPoints());
    }

    /** {@code state} with {@code GameState.undoPoints} replaced. */
    static GameState withUndoPoints(GameState state, PVector<UndoPoint> undoPoints) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(),
                state.forfeited(), undoPoints);
    }

    static GameState withInstallations(GameState state, PMap<InstallationId, Installation> installations) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                installations,
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withTransports(GameState state, PMap<TransportId, Transport> transports) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                transports,
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withResourceCards(
            GameState state, PMap<ResourceCardId.AreaResourceCardId, ResourceCard> resourceCards) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                resourceCards,
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static Player withConquestPoints(Player player, int conquestPoints) {
        return new Player(
                player.id(),
                player.faction(),
                conquestPoints,
                player.workerPool(),
                player.buildingLevels(),
                player.moduleCounts(),
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    static Player withWorkerPool(Player player, WorkerPool pool) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                pool,
                player.buildingLevels(),
                player.moduleCounts(),
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    static Player withBuildingLevels(Player player, PMap<BuildingType, Integer> buildingLevels) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                buildingLevels,
                player.moduleCounts(),
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /** {@code RuleId.REGR_BG_180}: installs a new hand/discard-pile pair, e.g. after a Combat-card discard. */
    static Player withHandAndDiscardPile(Player player, PSet<CardId> hand, PSet<CardId> discardPile) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                player.moduleCounts(),
                player.combatCardDrawPile(),
                hand,
                discardPile,
                player.technologyDeck(),
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /**
     * {@code RuleId.KEY_BG_120}: installs a new discard-pile/Technology-deck pair.
     * Splits a skirmish's used cards between the two per {@code Event.SkirmishResolved.returnedToTechnologyDeck}.
     */
    static Player withDiscardPileAndTechnologyDeck(Player player, PSet<CardId> discardPile, PSet<CardId> technologyDeck) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                player.moduleCounts(),
                player.combatCardDrawPile(),
                player.hand(),
                discardPile,
                technologyDeck,
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}/{@code RuleId.BTL_BG_070}:
     * installs {@code hand} verbatim, leaving every other field untouched.
     * Pure hand mutation for card-placement/unplacement events.
     */
    static Player withHand(Player player, PSet<CardId> hand) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(), player.buildingLevels(),
                player.moduleCounts(), player.combatCardDrawPile(), hand, player.discardPile(),
                player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /**
     * {@code KEY-BG-130} (Scanner Sweep): installs a new Technology-deck/play-area-technology
     * pair. A card leaves the play area and returns to its purchase deck.
     */
    static Player withPlayAreaTechnologiesAndTechnologyDeck(
            Player player, PSet<CardId> playAreaTechnologies, PSet<CardId> technologyDeck) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                player.moduleCounts(),
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                technologyDeck,
                playAreaTechnologies,
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /**
     * {@code RuleId.RCH_BG_060}/{@code RCH_BG_070}: installs a purchased technology's
     * {@code TechnologyDestination.COMBAT_DECK} routing. Updates Technology deck and
     * reshuffled Combat draw pile/discard pile pair.
     */
    static Player withTechnologyDeckCombatCardDrawPileAndDiscardPile(
            Player player, PSet<CardId> technologyDeck, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                player.moduleCounts(),
                combatCardDrawPile,
                player.hand(),
                discardPile,
                technologyDeck,
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /** {@code RuleId.SET_BG_090}: installs the split technology deck/combat draw pile pair. */
    static Player withCombatAndTechnologyDecks(
            Player player, PSet<CardId> technologyDeck, PVector<CardId> combatCardDrawPile) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                player.moduleCounts(),
                combatCardDrawPile,
                player.hand(),
                player.discardPile(),
                technologyDeck,
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /** {@code RuleId.SET_BG_100}: installs the starting hand and draw pile's shuffled remainder. */
    static Player withHandAndCombatCardDrawPile(Player player, PSet<CardId> hand, PVector<CardId> combatCardDrawPile) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                player.moduleCounts(),
                combatCardDrawPile,
                hand,
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /**
     * {@code RuleId.BTL_BG_040}/{@code RuleId.RCH_BG_080}: installs a Combat-card draw's
     * full outcome — hand, draw pile, and discard pile together.
     * Needed when a mid-draw reshuffle moves cards between draw pile and discard pile.
     */
    static Player withHandDiscardAndCombatCardDrawPile(
            Player player, PSet<CardId> hand, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                player.moduleCounts(),
                combatCardDrawPile,
                hand,
                discardPile,
                player.technologyDeck(),
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    static Player withModuleCounts(Player player, PMap<ModuleType, Integer> moduleCounts) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                moduleCounts,
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /** {@code RuleId.WIN_BG_090}: sets {@code Player.eliminated}; {@code decide} already judged the fact. */
    static Player withEliminated(Player player, boolean eliminated) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                player.moduleCounts(),
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies(),
                eliminated, player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /**
     * {@code RuleId.SPO_BW_035}/{@code SPO_BW_037} (Brood War): installs a new {@code
     * Player.specialOrderPool} — {@code Event.OrderReturned}'s pool fold and {@code
     * Event.SpecialOrdersRetrievedFromPool}'s Regrouping Step 4 clear (both {@code decide}-judged;
     * this only ever installs the already-computed map).
     */
    static Player withSpecialOrderPool(Player player, PMap<OrderType, Integer> specialOrderPool) {
        return new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                player.workerPool(),
                player.buildingLevels(),
                player.moduleCounts(),
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(),
                player.leadershipCardsInPlayArea(), specialOrderPool, player.armedLeadershipCards(), player.lostComponents());
    }

    static GameState withEventCards(GameState state, PMap<EventCardId, EventCard> eventCards) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                eventCards,
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withEventDeck(GameState state, PVector<EventCardId> eventDeck) {
        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                eventDeck,
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    static GameState withRng(GameState state, Rng rng) {
        return new GameState(
                state.flow(),
                rng,
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.installations(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }
}
