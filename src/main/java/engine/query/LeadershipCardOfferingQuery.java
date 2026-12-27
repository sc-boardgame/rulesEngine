package engine.query;

import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.state.GameState;

/**
 * Which Leadership cards are legal to choose right now — narrower than "this card exists in the
 * catalog" (docs/brood-war-plan.md §6's own scheduling table: 15 of 18 Stage I cards are BW3-
 * scoped, the rest wait for BW4/BW5/BW10/BW11). A card with the {@code specialVictoryTrait} flag
 * needs no {@link LeadershipCardEffect} at all (F10: the objective lives in {@code
 * Catalog.specialVictoryObjectives}); a card with an effect is offered only once {@link
 * #isResolvable} recognizes that effect's own variant — extended by name, one line per sub-
 * milestone, as each is authored ({@code engine.reduce.decider.LeadershipDecider#resolveEffect}
 * is the corresponding exhaustive switch this must never outrun).
 */
public final class LeadershipCardOfferingQuery {

    private LeadershipCardOfferingQuery() {
    }

    /**
     * Whether {@code def} may be chosen in this game: {@link #isOffered(LeadershipCardDef)}, except
     * that nobody uses his special-victory card in a Larger Galaxy ({@code RuleId.VAR_BW_185}).
     */
    public static boolean isOffered(GameState state, LeadershipCardDef def) {
        return isOffered(def) && !(def.specialVictoryTrait() && VariantQuery.specialVictoryCardsUnused(state));
    }

    /** Whether {@code def} may legally be chosen via {@code Command.ChooseLeadershipCard}. */
    public static boolean isOffered(LeadershipCardDef def) {
        if (def.specialVictoryTrait()) {
            return true;
        }
        if (def.effects().isEmpty()) {
            return false;
        }
        return isResolvable(def.effects().get(0));
    }

    /**
     * Whether {@code LeadershipDecider#resolveEffect} has a real (non-placeholder) case for {@code
     * effect}'s own variant yet.
     */
    private static boolean isResolvable(LeadershipCardEffect effect) {
        return switch (effect) {
            // BW3.8 (Endless Hunger, Orbital Platform): fully derived from Player
            // .chosenLeadershipCards via LeadershipChoiceQuery.grantedPermanentResources — no
            // resolution event needed at all, see LeadershipDecider#resolveEffect.
            case LeadershipCardEffect.GrantsPermanentResources ignored -> true;
            // BW3.9 (Forward Planning, Glimpse Of The Future, Emperor Arcturus I): standing Setup-
            // flow modifiers read directly off Player.chosenLeadershipCards at their own later
            // call sites (SetupDecider), or resolved immediately as part of the same reveal
            // (Emperor Arcturus I) — none needs a resolution event of its own beyond what
            // LeadershipDecider#resolveEffect already emits.
            case LeadershipCardEffect.GrantsSecondStartingBaseOnePerPlanet ignored -> true;
            case LeadershipCardEffect.ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute ignored ->
                    true;
            case LeadershipCardEffect.SelectsOwnStartingPlanetsAndMayReassignFirstPlayer ignored -> true;
            // BW3.10 (Storage Facilities, Riches Of Aiur): the game-start half of each resolves
            // immediately here (LeadershipDecider#resolveEffect); the recurring/end-of-Regrouping
            // half is triggered from RegroupingDecider's own cascade via new dedicated commands,
            // never through this switch again.
            case LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase ignored -> true;
            case LeadershipCardEffect.UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion ignored ->
                    true;
            // BW3.11 (Covert Operations, Conclave Fleet — D11/D12): Covert Operations' initial
            // grant resolves immediately here (LeadershipDecider#resolveEffect); both cards' own
            // later off-board mechanics (Mobilize-time move-off-card, the D12 reaction, the build-
            // redirect) are triggered from dedicated commands, never through this switch again.
            case LeadershipCardEffect.HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard ignored -> true;
            case LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal ignored -> true;
            // BW4.4 (The Overmind, Warp Gate): neither needs a resolution event at reveal time —
            // the installation-placement decision opens later, once SetupDecider.decidePlaceStartingForces
            // resolves for this card's own holder (Event.InstallationDecisionPending); the ongoing
            // conquest-point/relocation halves are triggered from RegroupingDecider's own cascade,
            // never through this switch again.
            case LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay ignored ->
                    true;
            case LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd ignored ->
                    true;
            // BW5.3 (The Sons Of Korhal, D13): a marker effect only — no resolution event at reveal
            // time. The grant is Player.leadershipCardsInPlayArea membership itself; the Star
            // order's own execution-time choices are Command.ExecuteOrder's own trailing fields,
            // resolved by ExecutionDecider, never through this switch.
            case LeadershipCardEffect.GrantsStarOrderToken ignored -> true;
            // BW10.9 (Cerebrate Doggath): the installation-placement decision opens immediately at
            // reveal (LeadershipDecider#resolveEffect emits Event.InstallationDecisionPending); the
            // ongoing free-order grant is a RegroupingDecider Step 10 schedule-construction change,
            // never routed through this switch again.
            case LeadershipCardEffect.PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay ignored -> true;
            // BW10.10 (Hasten The End): a one-time draw resolved entirely at reveal
            // (LeadershipDecider#resolveEffect emits the Event.EventCardDrawn events); nothing is
            // ever routed through this switch again.
            case LeadershipCardEffect.DrawsEventCards ignored -> true;
            // BW10.13 (Khala Devotee): no resolution at reveal; the end-of-Planning rotation choice
            // opens from PlanningDecider's own phase-close tail, never through this switch again.
            case LeadershipCardEffect.MayRotateOrderStackAtPlanningPhaseEnd ignored -> true;
            // BW10.12 (Tactical Mastery): placement is owed from the instant the card resolves
            // (LeadershipDecider#resolveEffect emits Event.ConquestPointTokenPlacementPending) and
            // drained by Command.PlaceConquestPointToken; the ongoing conquest-point overlay is read
            // by RegroupingQuery#conquestPointValue, never through this switch again.
            case LeadershipCardEffect.PlacesConquestPointTokensAtResolution ignored -> true;
            // BW10.1 (the seven Hero-trait Stage II cards, HERO-BW-010/020/040/050): the shared
            // gain procedure resolves at reveal (LeadershipDecider#resolveEffect opens
            // Frame.RegroupingFrame.pendingHeroPlacements or emits Event.HeroPlacementImpossible);
            // each hero's own bespoke trailing clauses arrive with the later sub-milestone that
            // authors them, never widening this gate further.
            case LeadershipCardEffect.GrantsHero ignored -> true;
            // BW10.11 (Make Do With Little, D9): a marker effect only — both ongoing halves (the
            // free worker/transport per Build order, the doubled R&D/Supply modules) are read off
            // Player.leadershipCardsInPlayArea at their own call sites, never through this switch.
            case LeadershipCardEffect.GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules ignored ->
                    true;
            // BW11 (the Zerg Stage III cards: The Swarm Flies, Teeming Spawn, Subtle Influence,
            // Deathblow): targets ride on the commit-time resolution; resolution either acts at
            // once (transport destruction, the Build order) or arms the card for a later phase
            // (Player.armedLeadershipCards), read from PlanningDecider/ExecutionDecider.
            case LeadershipCardEffect.DestroysUpToOneEnemyTransportPerRoute ignored -> true;
            case LeadershipCardEffect.ExecutesBuildOrderOnAnyPlanetThenRetrievesWorkers ignored -> true;
            case LeadershipCardEffect.CapsOpponentOrdersOnChosenPlanetNextPlanningPhase ignored -> true;
            case LeadershipCardEffect.MayExecuteRevealedOrdersAsSpecialNextActionPhase ignored -> true;
            // BW11 (Terran Stage III): Terran Civilization, To The Bitter End, Scorched Earth
            // Policy, Psi-Disruptor — each resolves at reveal via TerranLeadershipDecider.
            case LeadershipCardEffect.GrantsTopLevelBuildings ignored -> true;
            case LeadershipCardEffect.OpponentsLoseConquestPoints ignored -> true;
            case LeadershipCardEffect.PlacesFreeUnitsAndGrantsPlayAreaAbilities ignored -> true;
            case LeadershipCardEffect.ForcesOpponentsToRetreatFromChosenPlanet ignored -> true;
            // BW11 (the four Protoss Stage III cards): Destiny and The Will Of The Conclave need
            // nothing at reveal (RegroupingDecider reads Frame.RegroupingFrame
            // .leadershipCardsRevealedThisPhase at Steps 7/8 and Step 10); Return To Aiur and
            // Ultimate Sacrifice open Frame.RegroupingFrame.pendingLeadershipCardResolutions,
            // drained by their own dedicated commands (StageThreeLeadershipDecider).
            case LeadershipCardEffect.DoublesOrderPlacementNextPlanningPhase ignored -> true;
            case LeadershipCardEffect.SkipsThisRegroupingPhaseVictoryChecks ignored -> true;
            case LeadershipCardEffect.PlacesTransportsAndGrantsTransportImmunityNextRound ignored -> true;
            case LeadershipCardEffect.SacrificesUnitToDestroyAllUnitsInAreaOnSamePlanet ignored -> true;
            default -> false;
        };
    }
}
