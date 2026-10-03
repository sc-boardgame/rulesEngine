package engine.catalog;

import engine.state.OrderType;
import java.io.Serializable;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * A Leadership card's printed one-time or ongoing effect, expressed as typed data — {@link
 * LeadershipCardDef#effects} mirrors {@link EventCardDef#effects} exactly: hand-transcribed
 * against {@link LeadershipCardDef#cardText}, empty for a card not yet authored (the milestone
 * that owns its mechanic hasn't landed) or for a card whose only printed effect is a trait alone
 * ({@link LeadershipCardDef#specialVictoryTrait}/{@code heroTrait}, which need no {@code
 * LeadershipCardEffect} of their own — see that field's own Javadoc). Every variant is read
 * directly at the exact call site it needs, the same "no hook-system indirection for a numeric/
 * structural override" discipline {@link EventCardEffect}'s own Javadoc states.
 */
public sealed interface LeadershipCardEffect extends Serializable {

    /**
     * (Endless Hunger, Orbital Platform) "Place this card underneath your Faction Sheet and add
     * the following to your permanent resources" — one or more additional, player-specific
     * permanent Resource cards, on top of {@code Catalog.permanentResources()}'s own fixed two
     * ({@code RuleId.CORE_BG_150}). Resolved once, at the instant this card is chosen and
     * resolved ({@code LEAD-BW-050}), by appending {@code resources} onto {@code
     * Player.grantedPermanentResources}.
     */
    record GrantsPermanentResources(PVector<ResourceCardDef> resources) implements LeadershipCardEffect {
    }

    /**
     * (Forward Planning) "you receive 2 bases. During setup, place 1 of them on each planet that
     * you place (instead of 1 base on a single planet)" — overrides {@code GAL-BG-030}/{@code
     * GAL-BG-080}'s ordinary single-base placement for this card's owner only: a base decision is
     * offered (and, by round 2, mandatory) after <em>each</em> of his two planet placements,
     * rather than only until his first base lands.
     */
    record GrantsSecondStartingBaseOnePerPlanet() implements LeadershipCardEffect {
    }

    /**
     * (Glimpse Of The Future) "During setup, you choose where each player must place his z-axis
     * navigation routes (obeying the normal rules of placement). When placing starting units,
     * place 1 transport on each navigation route of the planet with your base" — this card's
     * owner, not each route's own placer, chooses every {@code Command.PlaceZAxisRoute} this
     * game's Setup resolves ({@code GAL-BG-100}'s ordinary "each player places his own route" is
     * overridden game-wide for as long as this card is in play); at his own starting-forces
     * placement, he receives one transport per navigation route already connected to his base
     * planet instead of {@code GAL-BW-145}'s ordinary single transport.
     */
    record ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute() implements LeadershipCardEffect {
    }

    /**
     * (Emperor Arcturus I) "Before players receive starting planet tokens, you may select which
     * starting planet tokens you receive (instead of drawing them randomly). You may then choose
     * to give the first player token to any player" — F15: this card's own choice resolves
     * <em>before</em> {@code SET-BW-075}'s own "Choose Stage I Leadership Cards" step even though
     * the card is chosen there, since {@code GAL-BG-010}'s planet draw it overrides comes earlier
     * in {@code SetupStep} order; the first-player reassignment retroactively overwrites {@code
     * SET-BG-010}'s already-determined value, read by every seating-order derivation from that
     * point on ({@code LEAD-BW-040}'s own clockwise resolution order included).
     */
    record SelectsOwnStartingPlanetsAndMayReassignFirstPlayer() implements LeadershipCardEffect {
    }

    /**
     * (Storage Facilities) "At the start of the game, receive {@code atGameStart} resource tokens
     * of your choice. At the start of each Regrouping Phase, gain 1 resource token of your choice
     * for each worker in your Worker Pool (maximum of {@code maxPerRegroupingPhase} per
     * Regrouping Phase)" — {@code RES-BW-105}'s tokens (BW2), granted at two distinct timings:
     * once, the instant this card resolves at Setup, and again automatically at the open of every
     * later Regrouping Phase.
     */
    record GrantsResourceTokensAtGameStartAndEachRegroupingPhase(int atGameStart, int maxPerRegroupingPhase)
            implements LeadershipCardEffect {
    }

    /**
     * (Riches Of Aiur) "At the end of each Regrouping Phase, you may 'undeplete' up to {@code
     * maxCardsPerRegroupingPhase} partially depleted Resource cards. In addition, your resources
     * may not be depleted by opponents' Event cards" — the first clause is a new end-of-Regrouping
     * trigger; the second is a read-site gate this card's owner's own {@code AreaResourceCardId}s
     * are exempted from wherever an opponent's Event card would otherwise deplete/partially
     * deplete them ({@code EventCardEffect.DepleteAreas}'s own resolution site).
     */
    record UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion(int maxCardsPerRegroupingPhase)
            implements LeadershipCardEffect {
    }

    /**
     * (Covert Operations) "Place {@code initialCount} {@code unitType}s on this card. When you
     * resolve a Mobilize order, you may move any [{@code unitType}s] from this card to the active
     * planet (as if they were on the planet). When you build a [{@code unitType}], you may place
     * it on this card (instead of on the active planet)" — {@code UnitLocation
     * .HeldOnLeadershipCard}'s (D11) first real minting site: {@code initialCount} units of {@code
     * unitType} start held on the card rather than on the board, movable to the active planet
     * during any of this player's own Mobilize orders, with a standing option to route a newly
     * built {@code unitType} back onto the card instead of the active planet.
     */
    record HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard(UnitDefId unitType, int initialCount)
            implements LeadershipCardEffect {
    }

    /**
     * (Conclave Fleet) "Whenever you build a unit, you may place it on this card rather than on a
     * planet. When any player's Mobilize order is revealed, you may move any units from this card
     * to a friendly area containing one of your bases (obeying unit limits)" — the second D11
     * off-board consumer, but unlike {@link HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard}
     * it accepts <em>any</em> built unit type (not one fixed type) and reacts to <em>any</em>
     * player's Mobilize-order reveal (D12's reaction window, not just this owner's own Mobilize
     * order) — the milestone's first real D12 consumer.
     */
    record HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal() implements LeadershipCardEffect {
    }

    /**
     * (The Overmind) "Place in your play area. After you place starting units, place your Overmind
     * token in any friendly area. While the token is in play, you receive 1 conquest point at the
     * start of each Regrouping Phase" — {@code installation} ({@code INST-BW-040}) is minted the
     * instant {@code Command.PlaceInstallation} resolves the {@code Frame.SetupFrame
     * .pendingInstallationDecision} this card's own reveal opens (mandatory, no decline branch);
     * the conquest-point bonus is read live, at the instant each Regrouping Phase opens (before
     * Step 1's own destruction can remove the token), off whether {@code installation} is still on
     * the board at all.
     */
    record PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay(InstallationDefId installation)
            implements LeadershipCardEffect {
    }

    /**
     * (Warp Gate) "Place in your play area. After you place starting units, place your Warp Gate
     * token in any friendly area. At the end of each Regrouping Phase, you may move any units from
     * this area to any one friendly or empty area on any planet" — the same post-starting-forces
     * {@code installation} placement as {@link
     * PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay}, plus a standing
     * optional end-of-Regrouping relocation for whatever units currently share the token's own
     * area (an ordinary on-board move, not a D11 off-board holding — unlike {@link
     * HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard}/{@link
     * HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal}, no unit is ever minted onto or held on
     * this card itself).
     */
    record PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd(InstallationDefId installation)
            implements LeadershipCardEffect {
    }

    /**
     * (The Sons Of Korhal, docs/brood-war-plan.md §3 Decision D13) "Place in your play area. You
     * may use the Star order token. When executing it, you may choose to use it as a Mobilize,
     * Research, or Build order. You may choose to treat it as a special order (following all
     * special order rules and restrictions)" — a marker effect only: its sole job is participating
     * in {@code LeadershipCardOfferingQuery#isOffered}'s "is this card's mechanic authored yet"
     * gate. The actual grant is {@code Player.leadershipCardsInPlayArea} membership itself (already
     * populated by the ordinary {@code keepInPlayArea = true} machinery), read directly by {@code
     * engine.query.LeadershipChoiceQuery#hasStarOrderTokenGranted} at {@code
     * PlanningDecider}'s own {@code OrderType.STAR} placement gate; the execution-time type/
     * special-treatment choice itself is {@code Command.ExecuteOrder}'s own trailing fields, never
     * resolved through this effect at all.
     */
    record GrantsStarOrderToken() implements LeadershipCardEffect {
    }

    /**
     * (Cerebrate Doggath, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.9) "Place in
     * your play area. Place your Cerebrate token in any friendly area. While the token is in play,
     * you may place 1 free order at the start of each Planning Phase. This order does not count
     * towards you limit of 4 orders per Planning Phase" — unlike {@link
     * PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay}'s Setup-time placement,
     * this card resolves mid-game, so there is nothing to wait for: {@code
     * engine.reduce.decider.LeadershipDecider#resolveEffect} opens the {@code installation}
     * placement decision the instant the card itself resolves, reusing {@code INST-BW-010}…{@code
     * 050}'s own {@code Event.InstallationDecisionPending}/{@code Command.PlaceInstallation}
     * machinery against {@code Frame.RegroupingFrame.pendingInstallationDecision} rather than {@code
     * Frame.SetupFrame}'s own field of the same shape. The free order is a schedule-construction
     * change, not a new frame roster (Decision D7): {@code RegroupingDecider}'s Step 10 prepends
     * this card's own holder to the fresh round's placement schedule, ahead of {@code
     * PLAN-BG-020}'s ordinary clockwise cycle, whenever {@code installation} still exists in {@code
     * GameState.installations()} at that instant — "while the token is in play" needs no separate
     * flag, since the token's own existence already carries the fact.
     */
    record PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay(InstallationDefId installation)
            implements LeadershipCardEffect {
    }

    /**
     * (Hasten The End, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.10) "Draw the
     * top 4 cards from the Event deck" — a one-time card ({@code LEAD-BW-050}), resolved entirely
     * at reveal: {@code engine.reduce.decider.LeadershipDecider#resolveEffect} emits one ordinary,
     * context-free {@code Event.EventCardDrawn} per card (Finding F6), capped at the deck's
     * remaining size, so each drawn card is filed {@code DrawnUnread} exactly as an Execution-Phase
     * Event-card draw would be ({@code EXEC-BG-060}) and is read and playable at the same
     * Regrouping Phase's own Step 9 ({@code REGR-BG-140}). No new event, command or roster.
     */
    record DrawsEventCards(int count) implements LeadershipCardEffect {
    }

    /**
     * (Khala Devotee, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.13, Decision D10)
     * "Place in your play area. At the end of each Planning Phase, you may choose an order stack.
     * Take the bottom order token from that stack and place it on the top." — no resolution at
     * reveal time; the card's holder is read off {@code Player.leadershipCardsInPlayArea} by {@code
     * engine.query.LeadershipChoiceQuery#orderStackRotationRoster} the instant each Planning Phase
     * closes, which opens {@code Frame.PlanningFrame.pendingOrderStackRotationChoices}. Any order
     * stack qualifies, whoever's tokens it holds (D10).
     */
    record MayRotateOrderStackAtPlanningPhaseEnd() implements LeadershipCardEffect {
    }

    /**
     * (Make Do With Little, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.11,
     * Decision D9) "Place in your play area. Each time you execute a Build order, you may build 1
     * free worker or transport. Each of your 'Research and Development' and 'Supply' modules are
     * treated as 2 modules of the same type" — a marker effect only, like {@link
     * GrantsStarOrderToken}: both halves are ongoing grants read straight off {@code
     * Player.leadershipCardsInPlayArea} membership at their own call sites ({@code
     * engine.query.LeadershipChoiceQuery#hasMakeDoWithLittle}, {@code
     * engine.query.ModuleQuery#effectiveModuleCount}), never resolved through {@code
     * LeadershipDecider#resolveEffect} at reveal.
     */
    record GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules() implements LeadershipCardEffect {
    }

    /**
     * (Tactical Mastery, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.12, Decision
     * D8) "Place in your play area. Take the 2 special conquest point tokens and place them in any 2
     * areas not already containing conquest points. An area containing 1 of these tokens is
     * considered to provide 1 conquest point in addition to any other resources or benefits" —
     * {@code tokens} is the printed count (2). Placement is owed the instant the card resolves and
     * blocks the Regrouping cascade before Step 6's conquest-point gain ({@code RuleId.REGR_BG_110}),
     * so the tokens already count that same phase; each is placed by its own {@code
     * Command.PlaceConquestPointToken}. "Not already containing conquest points" is the area's
     * printed value being {@code 0} and no such token already sitting there; any such area on the
     * board qualifies, controlled or not. Once placed, a token is owner-neutral and permanent — read
     * by {@code engine.query.RegroupingQuery#conquestPointValue}, which both Step 6's tally and the
     * "areas that provide conquest points" Special Victory objective count through.
     */
    record PlacesConquestPointTokensAtResolution(int tokens) implements LeadershipCardEffect {
    }

    /**
     * ({@code RuleId.LEAD_BW_080}, docs/plans/bw10-heroes-stage-two-leadership-plan.md Decisions
     * D1/D4) "Hero: Place a {@code figure} with a hero token underneath it in any friendly area" —
     * {@code RuleId.HERO_BW_010}'s own "a hero is a normal unit of a particular type with a hero
     * token underneath it" fact, and the shared shape all seven Stage II hero cards instantiate.
     * {@code abilities} are the hero's own
     * combat-time facts, pooled by {@code innateAbilitiesFor} whenever the hero is a player's
     * front-line unit ({@code GainCondition.OwnFrontLineIs(UnitIconSet.Hero(card))}, BW10.4/BW10.6)
     * — empty for a hero not yet authored. Each hero's own bespoke gain-time/
     * out-of-combat clauses (The Norad II's deck search, Fenix's alternate Conclave-Fleet
     * placement) ride as further fields added by the sub-milestone that authors them (BW10.8),
     * not here.
     *
     * <p>{@code suppressedTraits} ({@code HERO-BW-030}, BW10.6, Sarah Kerrigan): the printed traits
     * of {@code figure}'s own ordinary {@code UnitDef.abilities} this particular hero instance
     * <em>lacks</em> — "does not have the Sacrifice ability" — filtered out at {@code
     * innateAbilitiesFor}'s own unconditional pooling of a unit's printed abilities (the seam
     * {@code Ability.Sacrifice} being an {@code Ability.Innate} was built for, per {@code
     * Ability.Sacrifice}'s own javadoc). Empty for every hero whose figure carries no trait he
     * needs to lack.
     *
     * <p>{@code freeResearchTechName} ({@code HERO-BW-030}, BW10.6, Sarah Kerrigan): "You may then
     * research the [named] Technology cards for free" — the printed technology design name to offer
     * {@code Command.ResearchFreeHeroTechnology} for, the instant the hero is actually placed
     * ({@code Event.HeroPlaced}); empty for every hero with no such clause.
     *
     * <p>{@code respawnsAtEndOfRegrouping} ({@code HERO-BW-030}, BW10.7, Torrasque): "At the end of
     * each Regrouping Phase, if [this hero] is not in play, you may place him" — read by {@code
     * engine.query.LeadershipChoiceQuery#pendingHeroRespawnRoster} the instant Step 9 opens,
     * alongside {@code pendingWarpGateRelocationChoices}
     * (docs/plans/bw10-heroes-stage-two-leadership-plan.md Decision D6, Finding F5). {@code false}
     * for every hero without this clause — Torrasque is the only one printed with it.
     *
     * <p>{@code searchesCombatDeckForOneCard} ({@code HERO-BW-030}, BW10.8, The Norad II): "Then
     * search your deck for any one Combat card and place it in your hand. Then reshuffle your
     * deck." — opens {@code Frame.RegroupingFrame.pendingCombatDeckSearch} the instant the hero
     * actually takes the field ({@code Command.PlaceHero}'s own tail, mirroring
     * {@code freeResearchTechName}'s own trigger), drained by {@code Command.SearchCombatDeck}.
     * {@code true} only for The Norad II's own card.
     */
    record GrantsHero(
            UnitDefId figure, PVector<Ability> abilities, PVector<Ability> suppressedTraits,
            Optional<String> freeResearchTechName, boolean respawnsAtEndOfRegrouping,
            boolean searchesCombatDeckForOneCard)
            implements LeadershipCardEffect {
    }

    /**
     * (The Will Of The Conclave, BW11) "During the next Planning Phase, you may place 2 orders
     * each time you would normally place 1 order (for a maximum of 8 total orders)." Nothing
     * resolves at reveal; {@code RegroupingDecider}'s Step 10 doubles each of the holder's own
     * entries in the fresh round's placement schedule (the second of each pair optional, declined
     * via {@code Command.DeclineBonusOrderPlacement}) whenever this card was revealed during that
     * same Regrouping Phase ({@code Frame.RegroupingFrame.leadershipCardsRevealedThisPhase}). The
     * "maximum of 8" is {@code PLAN-BG-010}'s four turns, doubled — no separate cap.
     */
    record DoublesOrderPlacementNextPlanningPhase() implements LeadershipCardEffect {
    }

    /**
     * (Destiny, BW11) "The Check for Special Victory and Check for Normal Victory steps of this
     * Regrouping Phase are skipped." Nothing resolves at reveal; {@code RegroupingDecider}'s own
     * Steps 7 and 8 ({@code REGR-BW-015}) skip their checks whenever this card was revealed during
     * the same Regrouping Phase ({@code Frame.RegroupingFrame.leadershipCardsRevealedThisPhase}).
     */
    record SkipsThisRegroupingPhaseVictoryChecks() implements LeadershipCardEffect {
    }

    /**
     * (Return To Aiur, BW11) "Immediately place up to {@code maxTransports} transports on any
     * navigation route(s). If you cannot place all {@code maxTransports} you may first voluntarily
     * destroy any number of your transports. Your transports cannot be destroyed (except
     * voluntarily) during the next round." The protection starts the instant the card resolves
     * ({@code Event.TransportImmunityGranted}, through the round after this one); the placement
     * is a post-reveal choice ({@code Frame.RegroupingFrame.pendingLeadershipCardResolutions},
     * drained by {@code Command.UseReturnToAiur}).
     */
    record PlacesTransportsAndGrantsTransportImmunityNextRound(int maxTransports) implements LeadershipCardEffect {
    }

    /**
     * (Ultimate Sacrifice, BW11) "Destroy one friendly unit to choose any area on the same planet.
     * Destroy all units [in] the chosen area." A post-reveal choice ({@code
     * Frame.RegroupingFrame.pendingLeadershipCardResolutions}, drained by {@code
     * Command.UseUltimateSacrifice}), opened only when the holder has a friendly unit on the board
     * to pay with.
     */
    record SacrificesUnitToDestroyAllUnitsInAreaOnSamePlanet() implements LeadershipCardEffect {
    }

    /**
     * (The Swarm Flies, BW11) "Destroy up to 1 enemy transport on each navigation route" — the
     * holder names his targets on {@code Command.ChooseLeadershipCard#resolution} ({@code
     * LeadershipCardResolution.DestroysTransports}, the Emperor Arcturus I commit-time precedent):
     * any set of opposing transports, at most one per route, possibly empty. Re-checked when the
     * card actually resolves ({@code LEAD-BW-040}'s order can let an earlier card change the board
     * first): a named transport no longer on the board is simply skipped.
     */
    record DestroysUpToOneEnemyTransportPerRoute() implements LeadershipCardEffect {
    }

    /**
     * (Teeming Spawn, BW11) "Immediately execute a Build order on any planet. Then, take all of your
     * workers from resource cards and permanent resources and place them into your Worker Pool" —
     * the planet rides on {@code LeadershipCardResolution.ChoosesPlanet} (any planet on the board,
     * no order token and no placement rule involved). Resolution opens an ordinary {@code
     * Frame.BuildFrame} above the {@code Frame.RegroupingFrame} for a token-less Build order
     * ({@code engine.query.LeadershipChoiceQuery#leadershipBuildOrder}), driven by the same build
     * commands an Action-Phase Build order uses; its last {@code Command.PassBuildStep} closes with
     * {@code Event.LeadershipBuildOrderFinished} and {@code Event.WorkersRetrieved} instead of an
     * {@code Event.OrderReturned}.
     */
    record ExecutesBuildOrderOnAnyPlanetThenRetrievesWorkers() implements LeadershipCardEffect {
    }

    /**
     * (Subtle Influence, BW11) "Choose a planet on which you have more units than each individual
     * player. During the next Planning Phase, each opponent may not place more than {@code
     * maxOpponentOrders} order token on this planet" — the planet rides on {@code
     * LeadershipCardResolution.ChoosesPlanet}; resolution arms the card ({@code
     * Player.armedLeadershipCards}, {@code ArmedLeadershipEffect.Window.NEXT_PLANNING_PHASE}) and
     * {@code PlanningDecider.placementLegality} reads it.
     */
    record CapsOpponentOrdersOnChosenPlanetNextPlanningPhase(int maxOpponentOrders) implements LeadershipCardEffect {
    }

    /**
     * (Deathblow, BW11; Terran Civilization's order clause has the same shape with {@code BUILD})
     * "Each time you reveal an order during the next Action Phase, you may execute it as if it were
     * a special (gold) {@code asType} order. Then place it back in your pile of unused order tokens"
     * — resolution arms the card ({@code ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE}); the
     * per-order choice is {@code Command.ExecuteOrder}'s own trailing {@code starEffectiveType}/
     * {@code starTreatAsSpecial} pair, now also meaningful on a non-Star order while this grant is
     * armed ({@code engine.query.LeadershipChoiceQuery#revealedOrderOverrideType}).
     */
    record MayExecuteRevealedOrdersAsSpecialNextActionPhase(OrderType asType)
            implements LeadershipCardEffect {
    }

    /**
     * (Terran Civilization, BW11, docs/plans/bw11-terran-stage-three-leadership-plan.md) "Build a
     * free level 3 Barracks, Factory and Starport" — resolved at reveal: each of the holder's race's
     * three building tracks is raised to its highest printed level reachable under the ruleset
     * ({@code Event.BuildingsGrantedByLeadershipCard}). The card's order clause is a second effect,
     * {@link MayExecuteRevealedOrdersAsSpecialNextActionPhase} with {@code BUILD}, listed first.
     */
    record GrantsTopLevelBuildings() implements LeadershipCardEffect {
    }

    /**
     * (To The Bitter End, BW11) "Each opponent loses {@code amount} conquest points." — resolved
     * at reveal; a total never drops below zero.
     */
    record OpponentsLoseConquestPoints(int amount) implements LeadershipCardEffect {
    }

    /**
     * (Scorched Earth Policy, BW11) "Place {@code count} free [{@code eligibleUnits}, any mix] in any
     * friendly area(s). Place in your play area. [{@code playAreaAbilities}]" — the placement opens
     * {@code Frame.RegroupingFrame.pendingFreeUnitPlacement} at reveal; the card then stays in the
     * play area ({@code LEAD-BW-050}) and {@code playAreaAbilities} pool into its holder's battles
     * through {@code BattleQuery#playAreaAbilitiesFor}, exactly like a play-area Technology card's.
     */
    record PlacesFreeUnitsAndGrantsPlayAreaAbilities(
            PVector<UnitDefId> eligibleUnits, int count, PVector<Ability> playAreaAbilities)
            implements LeadershipCardEffect {
    }

    /**
     * (Psi-Disruptor, BW11) "Choose a planet with at least 1 friendly unit on it. All opposing units
     * on the planet must immediately retreat (starting with the first player) to adjacent
     * planet(s). Any units that are unable to retreat are destroyed." — opens {@code
     * Frame.RegroupingFrame.pendingPsiDisruptor} at reveal; each retreat follows {@code
     * BTL-BG-300}/{@code 310} minus the same-planet option (see {@code Command.RetreatFromPsiDisruptor}).
     */
    record ForcesOpponentsToRetreatFromChosenPlanet() implements LeadershipCardEffect {
    }
}
