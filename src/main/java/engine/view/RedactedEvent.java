package engine.view;

import engine.catalog.Ability;
import engine.catalog.BuildingDefId;
import engine.catalog.Faction;
import engine.catalog.InstallationDefId;
import engine.catalog.ModuleDefId;
import engine.catalog.PlanetDefId;
import engine.catalog.ResourceType;
import engine.catalog.Stage;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.state.ArmedLeadershipEffect;
import engine.state.BaseId;
import engine.state.BattleOutcome;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.ConquestPointTokenId;
import engine.state.Depletion;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.GuardTokenId;
import engine.state.HeroRetaliationTarget;
import engine.state.Frame;
import engine.state.InstallationId;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResearchStep;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.SetupStep;
import engine.state.TechnologyDestination;
import engine.state.TransportId;
import engine.state.TriggeredSplash;
import engine.state.ScenarioItem;
import engine.state.ScenarioItemPlace;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import engine.state.VictoryResolution;
import java.util.Map;
import java.util.Optional;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * The redacted, client-facing shape of an {@link engine.event.Event} — what a specific viewer is
 * allowed to see, produced by {@link EventRedactor} (docs/architecture.md §6). Distinct from
 * {@code Event} itself so the domain event stays a genuine, full-fidelity fact (replayable,
 * usable by {@code Applier}) while the wire representation carries only what the current viewer
 * may know.
 */
public sealed interface RedactedEvent {

    /**
     * {@code PLAN-BG-060}: only the owner is public, for every viewer; stack position is public
     * too but implicit in list order (see {@code PlayerView.orderStacks}), not a field here.
     */
    record OrderPlaced(PlayerId owner, PlanetId planet) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-030}: revealing an order makes {@code owner}, {@code type}, and
     * {@code planet} all public for every viewer, unlike a face-down {@code OrderPlaced} — even
     * when the order goes on to be discarded via the voluntary Event-card option rather than
     * genuinely executed ({@code EXEC-BG-050}'s "instead of executing a <em>revealed</em> order's
     * ability"). {@code special} ({@code SPO-BG-040}'s "a special order provides all the
     * capabilities of its standard counterpart plus additional capabilities") becomes public here
     * too — a special (gold) token is a physically distinct, visibly different piece the instant it
     * flips face-up, the same "public once revealed" treatment {@code type} already gets.
     */
    record OrderRevealed(PlayerId owner, OrderType type, PlanetId planet, boolean special) implements RedactedEvent {
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D12) the roster of players with a live reaction to the
     * just-revealed Mobilize order (e.g. Conclave Fleet) — fully public, since it's derived from
     * public game state (who has which Leadership card in his play area).
     */
    record OrderRevealReactionsOpened(PSet<PlayerId> pending) implements RedactedEvent {
    }

    /**
     * (Decision D12) {@code player} declined his own live reveal reaction — fully public.
     */
    record OrderRevealReactionDeclined(PlayerId player) implements RedactedEvent {
    }

    /**
     * (Decisions D8/D12, BW9.14 Maelstrom) {@code player} used his own live reveal reaction instead
     * of declining — fully public, mirroring {@link OrderRevealReactionDeclined}. The card's own
     * {@code KEY-BG-120} return-to-deck cost is carried separately by {@code
     * RedactedEvent.PlayAreaTechnologyReturnedToDeck}, already public.
     */
    record MaelstromUsed(PlayerId player) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-030}/{@code EXEC-BG-050}: an order's token returns to its owner's play area —
     * {@code owner} and {@code planet} are public; the type was already made public by the
     * preceding {@code RedactedEvent.OrderRevealed}, so this doesn't restate it.
     * {@code toSpecialOrderPool} ({@code RuleId.SPO_BW_035}, Brood War): whether the token
     * installed into the owner's Special Order Pool rather than his unused supply — a fully public
     * board-state fact, same as the return itself.
     */
    record OrderReturned(PlayerId owner, PlanetId planet, boolean toSpecialOrderPool) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-010}: whose turn it is to execute first is always public for every viewer.
     */
    record ExecutionPhaseBegan(PlayerId firstPlayer) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-010}/{@code EXEC-BG-080}: the Execution Phase's turn cursor moving to
     * {@code next} is always public for every viewer — shared by every way an order's turn
     * concludes.
     */
    record ExecutionTurnAdvanced(PlayerId next) implements RedactedEvent {
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D13, BW5.3) {@code order}'s owner chose to treat his
     * Star order as special for this execution — fully public, the same treatment {@code
     * OrderId#special} itself already gets once an order is revealed.
     */
    record StarOrderTreatedAsSpecial(OrderId order) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-060}: a drawn Event card is opaque to every viewer, including {@code player}
     * himself — the second structurally distinct kind of hidden information after the face-down
     * {@code OrderPlaced}. Only which card was drawn is hidden here; whether an order was
     * forfeited to draw it is a separate, already-public fact carried by
     * {@code RedactedEvent.OrderRevealed}/{@code OrderReturned} when present.
     */
    record EventCardDrawn(PlayerId player) implements RedactedEvent {
    }

    /**
     * {@code BLD-BG-020}: committing to execute a Build order and opening its {@code
     * Frame.BuildFrame} is a public act, always at {@code step}'s first reachable sub-step —
     * {@code owner} and {@code planet} were already made public by the preceding
     * {@code RedactedEvent.OrderRevealed}.
     */
    record BuildingStarted(PlayerId owner, PlanetId planet, BuildStep step) implements RedactedEvent {
    }

    /** {@code BLD-BG-030}: the open Build order's sub-step cursor advancing is always public. */
    record BuildStepAdvanced(PlayerId owner, BuildStep step) implements RedactedEvent {
    }

    /**
     * {@code BLD-BG-080}: building workers is fully public, including {@code payments} — worker-
     * to-Resource-card assignment has no hidden component ({@code RES-BG-*}), so a viewer needs
     * the per-card outcome to correctly update its own copy of {@code WorkerPool}/{@code Planet}
     * depletion without re-deriving the payment rule itself (docs/architecture.md §6: a client "stays
     * current by consuming redacted event deltas," not by re-polling {@code viewFor}).
     */
    record WorkersBuilt(
            PlayerId owner, int count, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /** Make Do With Little (BW10.11): {@code owner} claimed his Build order's one free worker or transport. */
    record FreeBuildClaimed(PlayerId owner) implements RedactedEvent {
    }

    /** {@code BLD-BG-090}/{@code BLD-BG-100}: building a transport is fully public. */
    record TransportBuilt(
            PlayerId owner, TransportId transport, RouteId route, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /**
     * {@code BLD-BG-110}: building a unit is fully public — {@code unitsBuiltThisOrder} lets a
     * viewer track the order's running tally against {@code RuleId.UNIT_BG_030}'s build limit
     * without re-deriving it.
     */
    record UnitBuilt(
            PlayerId owner, UnitId unit, PlanetId planet, int areaIndex, int unitsBuiltThisOrder,
            Map<ResourceCardId, CardPayment> payments, Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /** {@code BLD-BG-120}: building a base is fully public. */
    record BaseBuilt(
            PlayerId owner, BaseId base, PlanetId planet, int areaIndex, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /** {@code BLD-BG-150}/{@code BLD-BG-160}: purchasing a building is fully public. */
    record BuildingPurchased(
            PlayerId owner, BuildingDefId building, BuildingType track, int level,
            Map<ResourceCardId, CardPayment> payments, Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /** {@code BLD-BG-150}: purchasing a module is fully public. */
    record ModulePurchased(
            PlayerId owner, ModuleDefId module, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /** {@code RCH-BG-010}/{@code RCH_BG-020}: committing to a Research order is fully public. */
    record ResearchStarted(PlayerId owner, PlanetId planet) implements RedactedEvent {
    }

    /** {@code RCH-BG-020}: the sub-step cursor is always public. */
    record ResearchStepAdvanced(PlayerId owner, ResearchStep step) implements RedactedEvent {
    }

    /**
     * {@code RCH-BG-050}/{@code RCH_BG-060}/{@code RCH_BG-070}: {@code techName}/
     * {@code cardsGained}/{@code destination}/{@code payments} are fully public (announcement rule).
     * {@code technologyDeck} is shown verbatim to every viewer, per maintainer decision — no
     * player's technology deck is ever secret, the same treatment {@code PlayerView} already gives
     * {@code Player.technologyDeck}. {@code combatCardDrawPileSize} stays an opaque count
     * (draw-order secrecy, a different concern this decision doesn't touch).
     * {@code discardPile}/{@code playAreaTechnologies} shown verbatim (public/face-up).
     */
    record TechnologyPurchased(
            PlayerId owner,
            String techName,
            PSet<CardId> cardsGained,
            TechnologyDestination destination,
            PSet<CardId> technologyDeck,
            int combatCardDrawPileSize,
            PSet<CardId> discardPile,
            PSet<CardId> playAreaTechnologies,
            Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /**
     * {@code SPO-BG-110}: a special order's {@code TECH_CARD_TO_HAND} choice moved a card into
     * {@code owner}'s hand. {@code hand} follows ordinary hand-draw treatment (full for {@code
     * owner}, empty for others). {@code combatCardDrawPileSize} is opaque count.
     */
    record TechnologyCardMovedToHand(PlayerId owner, PSet<CardId> hand, int combatCardDrawPileSize)
            implements RedactedEvent {
    }

    /** {@code UNIT-BG-070}: voluntarily destroying a unit is fully public. */
    record UnitDestroyed(PlayerId player, UnitId unit, UnitLossCause cause) implements RedactedEvent {
    }

    /** {@code UNIT-BG-070}: voluntarily destroying a base is fully public. */
    record BaseDestroyed(PlayerId player, BaseId base) implements RedactedEvent {
    }

    /** {@code REGR-BW-025}: a base's own parallel — an installation leaving the board is fully public too. */
    record InstallationDestroyed(PlayerId player, InstallationId installation) implements RedactedEvent {
    }

    /** {@code UNIT-BG-070}: voluntarily destroying a transport is fully public. */
    record TransportDestroyed(PlayerId player, TransportId transport) implements RedactedEvent {
    }

    /**
     * {@code RND-BG-020}: Regrouping Phase beginning is always public. {@code pendingStrategyChoices}/
     * {@code pendingResourceTokenChoices} (which players own a start-of-phase choice) are likewise public.
     */
    record RegroupingPhaseBegan(
            PVector<PlayerId> pendingStrategyChoices, PVector<PlayerId> pendingResourceTokenChoices)
            implements RedactedEvent {
    }

    /** {@code REGR-BG-010}: the Regrouping Phase's step cursor advancing is always public. */
    record RegroupingStepAdvanced(RegroupingStep step) implements RedactedEvent {
    }

    /** {@code RuleId.RES_BW_105} (Storage Facilities): resource tokens changing hands is always public. */
    record ResourceTokensGranted(PlayerId player, Map<ResourceType, Integer> tokens) implements RedactedEvent {
    }

    /** (Riches Of Aiur) a freshly opened end-of-Regrouping undeplete roster is always public. */
    record UndepleteChoiceOpened(PSet<PlayerId> pending) implements RedactedEvent {
    }

    /** (Riches Of Aiur) a Resource card's depletion state changing is always public. */
    record ResourceCardsUndepletedByLeadershipCard(PlayerId player, PSet<ResourceCardId.AreaResourceCardId> areas)
            implements RedactedEvent {
    }

    /** (Warp Gate) whose turn to relocate units at end of Regrouping is always public. */
    record WarpGateRelocationChoiceOpened(PSet<PlayerId> pending) implements RedactedEvent {
    }

    /** (BW10.7, Torrasque) whose turn to respawn a hero at end of Regrouping is always public. */
    record HeroRespawnChoiceOpened(PSet<PlayerId> pending) implements RedactedEvent {
    }

    /** (Warp Gate) a unit's own board position changing is always public. */
    record UnitsRelocatedByWarpGate(PlayerId player, PSet<UnitId> units, PlanetId planet, int areaIndex)
            implements RedactedEvent {
    }

    /** (Warp Gate) declining the end-of-Regrouping relocation option is always public. */
    record WarpGateRelocationDeclined(PlayerId player) implements RedactedEvent {
    }

    /** (Covert Operations, D11) minting units onto a Leadership card is always public. */
    record UnitsMintedOnLeadershipCard(PlayerId player, LeadershipCardId card, PSet<UnitId> units)
            implements RedactedEvent {
    }

    /** (Covert Operations, Conclave Fleet — D11/D12) moving units off a Leadership card is always public. */
    record UnitsMovedFromLeadershipCard(
            PlayerId player, LeadershipCardId card, PSet<UnitId> units, PlanetId planet, int areaIndex)
            implements RedactedEvent {
    }

    /** {@code BLD-BG-110} (Covert Operations, Conclave Fleet — D11): building a unit onto a Leadership card is always public. */
    record UnitBuiltOntoLeadershipCard(
            PlayerId owner, UnitId unit, LeadershipCardId card, int unitsBuiltThisOrder,
            Map<ResourceCardId, CardPayment> payments, Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    // ---- BW11: Terran Stage III Leadership cards ----

    /** (BW11) conquest points are always public. */
    record ConquestPointsLost(PlayerId player, int amount) implements RedactedEvent {
    }

    /** (BW11) a player's buildings are public. */
    record BuildingsGrantedByLeadershipCard(PlayerId player, LeadershipCardId card, PMap<BuildingType, Integer> buildingLevels) implements RedactedEvent {
    }

    /** (BW11) whose turn it is to place free units is public. */
    record FreeUnitPlacementPending(PlayerId player, LeadershipCardId card, int remaining) implements RedactedEvent {
    }

    /** (BW11) a unit entering the board is public. */
    record FreeLeadershipUnitPlaced(PlayerId player, LeadershipCardId card, UnitId unit, PlanetId planet, int areaIndex) implements RedactedEvent {
    }

    /** (BW11) the end of a free unit placement is public. */
    record FreeUnitPlacementEnded(PlayerId player, LeadershipCardId card, int unplaced) implements RedactedEvent {
    }

    /** (BW11) a pending Psi-Disruptor planet choice is public. */
    record PsiDisruptorPlanetChoicePending(PlayerId player, LeadershipCardId card) implements RedactedEvent {
    }

    /** (BW11) a Psi-Disruptor with no legal planet is public. */
    record PsiDisruptorImpossible(PlayerId player, LeadershipCardId card) implements RedactedEvent {
    }

    /** (BW11) the Psi-Disruptor's planet and retreat order are public. */
    record PsiDisruptorPlanetChosen(PlayerId player, PlanetId planet, PVector<PlayerId> retreatQueue) implements RedactedEvent {
    }

    /** (BW11) a finished Psi-Disruptor retreat is public. */
    record PsiDisruptorRetreatResolved(PlayerId player) implements RedactedEvent {
    }

    /** (BW11) the Psi-Disruptor finishing is public. */
    record PsiDisruptorResolved(PlayerId player) implements RedactedEvent {
    }

    /** (BW10.1, {@code HERO-BW-020}/{@code 040}) whose turn to place a hero is always public. */
    record HeroPlacementPending(PlayerId player, LeadershipCardId card) implements RedactedEvent {
    }

    /** A Leadership card decision nobody can make any more is always public. */
    record LeadershipCardDecisionLapsed(PlayerId player, LeadershipCardId card) implements RedactedEvent {
    }

    /** ({@code WIN-BG-100}) an eliminated player being asked nothing more is always public. */
    record RegroupingDecisionsDropped(PlayerId player) implements RedactedEvent {
    }

    /** (BW10.1, {@code HERO-BW-040}) a player gaining no hero is always public. */
    record HeroPlacementImpossible(PlayerId player, LeadershipCardId card) implements RedactedEvent {
    }

    /** (BW10.1, {@code HERO-BW-020}/{@code 050}) a hero taking the field is always public. */
    record HeroPlaced(
            PlayerId player, UnitId unit, LeadershipCardId card, PlanetId planet, int areaIndex,
            Optional<UnitId> destroyedForFigure) implements RedactedEvent {
    }

    /** (BW10.7, Torrasque) a hero respawning at end of Regrouping is always public. */
    record HeroRespawned(
            PlayerId player, UnitId unit, LeadershipCardId card, PlanetId planet, int areaIndex,
            Optional<UnitId> destroyedForFigure) implements RedactedEvent {
    }

    /** (BW10.7, Torrasque) declining the end-of-Regrouping respawn option is always public. */
    record HeroRespawnDeclined(PlayerId player) implements RedactedEvent {
    }

    /** (BW10.6, {@code HERO-BW-030}) whose turn it is to accept/decline a hero's own free-research offer is always public. */
    record FreeHeroResearchPending(PlayerId player, LeadershipCardId card) implements RedactedEvent {
    }

    /**
     * (BW10.6, {@code HERO-BW-030}) a hero-gained technology purchase is fully public (announcement
     * rule), the same {@link TechnologyGrantedByEventCard} treatment — no payment fields, since this
     * grant is never anything but free.
     */
    record TechnologyGrantedByHeroGain(
            PlayerId player,
            LeadershipCardId card,
            String techName,
            PSet<CardId> cardsGained,
            TechnologyDestination destination,
            PSet<CardId> technologyDeck,
            int combatCardDrawPileSize,
            PSet<CardId> discardPile,
            PSet<CardId> playAreaTechnologies)
            implements RedactedEvent {
    }

    /** (BW10.6, {@code HERO-BW-030}) declining a hero's own free-research offer is always public. */
    record FreeHeroResearchDeclined(PlayerId player) implements RedactedEvent {
    }

    /** (BW10.8, {@code HERO-BW-030}, The Norad II) whose turn it is to search his own Combat deck is always public. */
    record CombatDeckSearchPending(PlayerId player, LeadershipCardId card) implements RedactedEvent {
    }

    /** (BW10.12, Tactical Mastery) who owes placing special conquest-point tokens, and how many, is always public. */
    record ConquestPointTokenPlacementPending(PlayerId player, LeadershipCardId card, int tokens)
            implements RedactedEvent {
    }

    /** (BW10.12, Tactical Mastery) a placed special conquest-point token sits on the board in plain sight. */
    record ConquestPointTokenPlaced(PlayerId player, ConquestPointTokenId token, PlanetId planet, int areaIndex)
            implements RedactedEvent {
    }

    /** (BW11) a Leadership card's own post-reveal resolution opening is always public. */
    record LeadershipCardResolutionPending(PlayerId player, LeadershipCardId card) implements RedactedEvent {
    }

    /** (Return To Aiur, BW11) transport immunity is always public. */
    record TransportImmunityGranted(PlayerId player, LeadershipCardId card, int regroupingPhasesLeft)
            implements RedactedEvent {
    }

    /** (Return To Aiur, BW11) the protection counting down or expiring is always public. */
    record TransportImmunityCountedDown(PlayerId player, int regroupingPhasesLeft) implements RedactedEvent {
    }

    /** (Return To Aiur, BW11) transports taking the board are always public. */
    record TransportsPlacedByLeadershipCard(
            PlayerId player, LeadershipCardId card, Map<TransportId, RouteId> transportRoutes)
            implements RedactedEvent {
    }

    /** (Ultimate Sacrifice, BW11) the sacrifice and the chosen area are always public. */
    record UltimateSacrificeResolved(
            PlayerId player, LeadershipCardId card, UnitId sacrificed, PlanetId planet, int areaIndex)
            implements RedactedEvent {
    }

    /** (Destiny, BW11) skipping this Regrouping Phase's victory checks is always public. */
    record VictoryChecksSkippedByLeadershipCard(PlayerId player, LeadershipCardId card) implements RedactedEvent {
    }

    /** (The Will Of The Conclave, BW11) the doubled placement grant is always public. */
    record DoubleOrderPlacementGranted(PlayerId player, LeadershipCardId card) implements RedactedEvent {
    }

    /** (The Will Of The Conclave, BW11) declining a bonus placement is always public. */
    record BonusOrderPlacementDeclined(PlayerId player) implements RedactedEvent {
    }

    /**
     * (BW10.8, {@code HERO-BW-030}, The Norad II, Decision D11) {@code found} and {@code hand} are
     * owner-only, the same treatment {@link CombatCardsDrawn} gives its own drawn card — an ordinary
     * Combat-card hand fact, unlike a technology grant's public "announcement rule". {@code
     * combatCardDrawPileSize} stays an opaque count for every viewer.
     */
    record CombatCardSearchedByHero(
            PlayerId player, LeadershipCardId card, Optional<CardId> found, PSet<CardId> hand,
            int combatCardDrawPileSize)
            implements RedactedEvent {
    }

    /** (BW10.5, {@code HERO-BW-030}) a hero being destroyed, and whose turn it is to retaliate, is always public. */
    record HeroRetaliationPending(PlayerId player, UnitId hero, PlanetId planet) implements RedactedEvent {
    }

    /** (BW10.5, {@code HERO-BW-030}) a retaliation with no legal target is always public. */
    record HeroRetaliationImpossible(PlayerId player, UnitId hero, PlanetId planet) implements RedactedEvent {
    }

    /** (BW10.5, {@code HERO-BW-030}) a hero's own retaliation destruction is always public. */
    record HeroRetaliationTargetDestroyed(PlayerId player, HeroRetaliationTarget target) implements RedactedEvent {
    }

    /** (BW10.5, {@code HERO-BW-030}) declining a retaliation is always public. */
    record HeroRetaliationDeclined(PlayerId player) implements RedactedEvent {
    }

    /** {@code REGR-BG-040}/{@code REGR-BG-050}: losing a Resource card is always public. */
    record ResourceCardLost(PlayerId player, ResourceCardId.AreaResourceCardId card) implements RedactedEvent {
    }

    /** {@code REGR-BG-070}/{@code REGR-BG-080}: gaining a Resource card is always public. */
    record ResourceCardGained(PlayerId player, ResourceCardId.AreaResourceCardId card) implements RedactedEvent {
    }

    /** {@code REGR-BG-100}: retrieving workers to the Worker Pool is always public. */
    record WorkersRetrieved(PlayerId player) implements RedactedEvent {
    }

    /** {@code RuleId.REGR_BW_105} (Brood War): retrieving Special Order Pool tokens is always public. */
    record SpecialOrdersRetrievedFromPool(PlayerId player) implements RedactedEvent {
    }

    /** {@code REGR-BG-110}: gaining conquest points is always public. */
    record ConquestPointsGained(PlayerId player, int amount) implements RedactedEvent {
    }

    /**
     * {@code WIN-BG-010}: how, who <em>and why</em> a game ends is always public — every fact
     * {@code resolution} carries (conquest points, Resource-card ownership, area control, bases,
     * workers) is open information, so this is an identity mapping of {@code Event.GameEnded}.
     */
    record GameEnded(VictoryResolution resolution, PSet<PlayerId> winners) implements RedactedEvent {
    }

    /**
     * {@code REGR-BG-140}: {@code cards} is full for {@code player} himself, empty for every other
     * viewer — the first {@code RedactedEvent} whose shape genuinely depends on who's asking.
     */
    record EventCardsRevealedToOwner(PlayerId player, PSet<EventCardId> cards) implements RedactedEvent {
    }

    /**
     * {@code REGR-BG-140} (Accelerated Progress): {@code card} present only for {@code player}
     * himself, empty for every other viewer — the same asymmetric shape {@link
     * EventCardsRevealedToOwner} already uses. This private half ends the moment the follow-up
     * {@link EventCardExecuted} publicly reveals it.
     */
    record EventCardDrawnForImmediateExecution(PlayerId player, Optional<EventCardId> card)
            implements RedactedEvent {
    }

    /** {@code REGR-BG-140}/{@code 150}/{@code 160}/{@code 170}: executing an Event card is fully public. */
    record EventCardExecuted(PlayerId player, EventCardId card, EventCardLocation resultLocation)
            implements RedactedEvent {
    }

    /** A unit-gift Event card's gain is fully public — a unit taking the field is always open. */
    record UnitsGrantedByEventCard(PlayerId player, EventCardId card, PSet<UnitId> units, PlanetId planet, int areaIndex)
            implements RedactedEvent {
    }

    /** A transport-gift Event card's gain is fully public. */
    record TransportsGrantedByEventCard(PlayerId player, EventCardId card, Map<TransportId, RouteId> transportRoutes)
            implements RedactedEvent {
    }

    /** {@code REGR-BG-145}: a superseded Strategy card discarding is fully public. */
    record StrategyCardSuperseded(PlayerId player, EventCardId superseded) implements RedactedEvent {
    }

    /** See {@link Event.ExtraEventCardExecutionChanged}. */
    record ExtraEventCardExecutionChanged(PlayerId player, boolean available) implements RedactedEvent {
    }

    /** A depletion token flipping is fully public. */
    record AreasDepletedByEventCard(
            PlayerId player, EventCardId card, Map<ResourceCardId.AreaResourceCardId, Depletion> depletions)
            implements RedactedEvent {
    }

    /** Workers entering the pool are fully public. */
    record WorkersGrantedByEventCard(PlayerId player, EventCardId card, int workers) implements RedactedEvent {
    }

    /** A depletion token flipping back is fully public. */
    record AreaUndepletedByEventCard(PlayerId player, EventCardId card, ResourceCardId.AreaResourceCardId area)
            implements RedactedEvent {
    }

    /** A transport relocating is fully public. */
    record TransportsRelocatedByEventCard(PlayerId player, EventCardId card, Map<TransportId, RouteId> newRoutes)
            implements RedactedEvent {
    }

    /** A navigation route's layout is fully public, shared galaxy state. */
    record NavigationRouteEndpointsSwapped(
            PlayerId player, EventCardId card,
            RouteId routeA, boolean routeAMajorEnd, RouteEndpoint newRouteAEndpoint,
            RouteId routeB, boolean routeBMajorEnd, RouteEndpoint newRouteBEndpoint)
            implements RedactedEvent {
    }

    /** A resource payment for a conquest point is fully public. */
    record IndustrialStrategyUsed(
            PlayerId player, EventCardId card, Map<ResourceCardId, CardPayment> payment,
            Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /** Which Combat cards moved to hand is fully public. */
    record CombatCardsRecoveredByStrategy(PlayerId player, EventCardId card, PSet<CardId> cards)
            implements RedactedEvent {
    }

    /** A card-funded building purchase is fully public. */
    record BuildingGrantedByEventCard(
            PlayerId player, EventCardId card, BuildingDefId building, BuildingType track, int level,
            Map<ResourceCardId, CardPayment> payments, Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /** A card-funded module purchase is fully public. */
    record ModuleGrantedByEventCard(
            PlayerId player, EventCardId card, ModuleDefId module, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /**
     * A card-funded technology purchase is fully public (announcement rule). {@code technologyDeck}
     * is shown verbatim to every viewer, the same {@link TechnologyPurchased} treatment.
     * {@code combatCardDrawPileSize} stays an opaque count (draw-order secrecy).
     */
    record TechnologyGrantedByEventCard(
            PlayerId player,
            EventCardId card,
            String techName,
            PSet<CardId> cardsGained,
            TechnologyDestination destination,
            PSet<CardId> technologyDeck,
            int combatCardDrawPileSize,
            PSet<CardId> discardPile,
            PSet<CardId> playAreaTechnologies,
            Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /**
     * The "add one to hand" option: {@code hand} full for {@code player}, empty for others.
     * {@code combatCardDrawPileSize} is opaque count.
     */
    record TechnologyCardMovedToHandByEventCard(PlayerId player, EventCardId card, PSet<CardId> hand, int combatCardDrawPileSize)
            implements RedactedEvent {
    }

    /** A player's start-of-Regrouping-Phase Strategy choice resolving is fully public. */
    record StrategyChoiceResolved(PlayerId player) implements RedactedEvent {
    }

    /** {@code REGR-BG-140}: leftover unexecuted Event cards revealed to all when discarded. */
    record EventCardsDiscardedUnexecuted(PlayerId player, PSet<EventCardId> cards) implements RedactedEvent {
    }

    /** {@code REGR-BG-180}: a hand exceeding the printed limit is always public. */
    record HandLimitExceeded(PlayerId player) implements RedactedEvent {
    }

    /** {@code REGR-BG-180}: discarding Combat cards to a discard pile is always public. */
    record CombatCardsDiscarded(PlayerId player, PSet<CardId> cards) implements RedactedEvent {
    }

    /** {@code REGR-BG-180}: a hand returning to at or under the limit is always public. */
    record HandLimitSatisfied(PlayerId player) implements RedactedEvent {
    }

    /** {@code REGR-BG-190}: passing the first player token is always public. */
    record FirstPlayerPassed(PlayerId next) implements RedactedEvent {
    }

    /**
     * {@code PLAN-BG-010}/{@code RND-BG-020}: fresh round's Planning Phase beginning is always
     * public. {@code pendingPreemptiveActionChoices} likewise public.
     */
    record PlanningPhaseBegan(
            int round, PlayerId firstPlayer, PVector<PlayerId> pending,
            PVector<PlayerId> pendingPreemptiveActionChoices) implements RedactedEvent {
    }

    /** End-of-Planning-Phase choice whose turn it is is always public. */
    record PlanningPhaseCloseChoicesOpened(PSet<PlayerId> pendingUnexpectedActionChoices) implements RedactedEvent {
    }

    /**
     * A bonus order placement is redacted like {@link OrderPlaced} — {@code planet} only, order
     * type stays face-down ({@code PLAN-BG-030}). {@code card} fully public (InPlayArea).
     */
    record PreemptiveActionUsed(PlayerId player, EventCardId card, PlanetId planet) implements RedactedEvent {
    }

    /** Declining a Preemptive Action choice is fully public. */
    record PreemptiveActionDeclined(PlayerId player) implements RedactedEvent {
    }

    /** End-of-phase grant for Unexpected Action is like PreemptiveActionUsed. */
    record UnexpectedActionUsed(PlayerId player, EventCardId card, PlanetId planet) implements RedactedEvent {
    }

    /** End-of-phase decline for Unexpected Action is like PreemptiveActionDeclined. */
    record UnexpectedActionDeclined(PlayerId player) implements RedactedEvent {
    }

    /** (Khala Devotee) whose end-of-Planning rotation choice the phase waits on is always public. */
    record OrderStackRotationChoicesOpened(PSet<PlayerId> pendingOrderStackRotationChoices) implements RedactedEvent {
    }

    /**
     * (Khala Devotee) a stack's bottom token moved to its top — fully public: token backs and
     * stack order are visible to everyone ({@code PLAN-BG-060}), no face is revealed.
     */
    record OrderStackRotated(PlayerId player, PlanetId planet) implements RedactedEvent {
    }

    /** (Khala Devotee) declining the rotation is fully public. */
    record OrderStackRotationDeclined(PlayerId player) implements RedactedEvent {
    }

    /**
     * Double Time is fully public — {@code order} already public knowledge, and discarding an
     * InPlayArea card is always visible.
     */
    record DoubleTimeUsed(PlayerId player, EventCardId card, OrderId order) implements RedactedEvent {
    }

    /** {@link engine.event.Event.DesperateMeasuresUsed}, verbatim: fully public. */
    record DesperateMeasuresUsed(PlayerId player, EventCardId card, OrderId order) implements RedactedEvent {
    }

    /** Discarding another player's play-area card is fully public. */
    record EventCardDiscardedBySaboteur(PlayerId actor, PlayerId targetOwner, EventCardId target)
            implements RedactedEvent {
    }

    /**
     * A card physically returning to the Event deck is public, but post-shuffle position is not —
     * {@code eventDeckSize} replaces full order (same as {@code EventDeckAssembled}).
     */
    record EventCardShuffledBackIntoDeck(PlayerId player, EventCardId card, int eventDeckSize)
            implements RedactedEvent {
    }

    /** {@code WIN-BG-090}: a player having no bases or units left on the board is always public. */
    record PlayerEliminated(PlayerId player) implements RedactedEvent {
    }

    /** {@code SET-BG-*}/{@code GAL-BG-*}: Setup Phase step cursor advancing is always public. */
    record SetupStepAdvanced(SetupStep step) implements RedactedEvent {
    }

    /** {@code RuleId.SET_BG_010}: who was determined first player is always public. */
    record FirstPlayerDetermined(PlayerId player) implements RedactedEvent {
    }

    /** (Emperor Arcturus I, F15) who first player was reassigned to is always public. */
    record FirstPlayerReassigned(PlayerId player) implements RedactedEvent {
    }

    /** {@code RuleId.SET_BG_020}/{@code RuleId.BLG_BG_060}: claiming faction is always public. */
    record FactionChosen(PlayerId player, Faction faction) implements RedactedEvent {
    }

    /** {@code RuleId.LEAD_BW_020}: a freshly opened Leadership-card roster — who's still awaiting is public. */
    record LeadershipChoiceOpened(Stage stage, PSet<PlayerId> awaiting) implements RedactedEvent {
    }

    /**
     * {@code RuleId.LEAD_BW_020}: {@code player} committed a Leadership card (and, if his own
     * effect needs one, its resolution — Emperor Arcturus I) — both hidden from every other viewer
     * until the roster is fully revealed ({@link LeadershipCardsRevealed}).
     */
    record LeadershipCardCommitted(
            PlayerId player, Optional<LeadershipCardId> card, Optional<LeadershipCardResolution> resolution)
            implements RedactedEvent {
    }

    /** {@code RuleId.LEAD_BW_020} ({@code LEAD-BW-040}'s resolution order): the full roster, revealed to everyone at once. */
    record LeadershipCardsRevealed(Stage stage, PMap<PlayerId, LeadershipCardId> chosen, PSet<PlayerId> keptInPlayArea)
            implements RedactedEvent {
    }

    /**
     * (Subtle Planning, BW11) fully public — discarding a play-area card and stepping out of the
     * roster reveal nothing about anyone's committed choice.
     */
    record SubtlePlanningUsed(PlayerId player, EventCardId card) implements RedactedEvent {
    }

    /**
     * {@code RuleId.SET_BG_050}/{@code RuleId.SET_BG_060}/{@code RuleId.SET_BG_070}: Event deck
     * assembled. {@code deckSize} is public; deck order never exposed.
     */
    record EventDeckAssembled(int deckSize) implements RedactedEvent {
    }

    /**
     * {@code RuleId.GAL_BG_010}: each player's drawn planets are always public.
     */
    record PlanetsDrawn(Map<PlayerId, PVector<PlanetDefId>> hands) implements RedactedEvent {
    }

    /**
     * {@code GAL-BG-030}/{@code 040}/{@code 070}: placing a planet tile is always public.
     */
    record PlanetPlaced(PlayerId player, PlanetId planet) implements RedactedEvent {
    }

    /** {@code GAL-BG-050}/{@code 060}: a navigation route appearing is always public. */
    record NavigationRouteCreated(RouteId route, RouteEndpoint a, RouteEndpoint b) implements RedactedEvent {
    }

    /** {@code GAL-BG-030}/{@code 040}/{@code 080}: whose turn to decide on a base is always public. */
    record BaseDecisionPending(PlayerId player, PlanetId planet) implements RedactedEvent {
    }

    /** {@code GAL-BG-030}/{@code 040}/{@code 080}/{@code 130}: founding a base is always public. */
    record BasePlaced(
            PlayerId player, BaseId base, PlanetId planet, int areaIndex,
            PSet<ResourceCardId.AreaResourceCardId> claimedResourceCards)
            implements RedactedEvent {
    }

    /** {@code GAL-BG-030}/{@code 040}: declining a base is always public. */
    record BasePlacementDeclined(PlayerId player, PlanetId planet) implements RedactedEvent {
    }

    /** (The Overmind, Warp Gate) whose turn to place an installation token is always public. */
    record InstallationDecisionPending(PlayerId player, InstallationDefId installation) implements RedactedEvent {
    }

    /** {@code INST-BW-010}…{@code 050}: placing an installation token is always public. */
    record InstallationPlaced(PlayerId player, InstallationId installation, PlanetId planet, int areaIndex)
            implements RedactedEvent {
    }

    /** {@code GAL-BG-090}/{@code 100}: whose turn to place a z-axis route is always public. */
    record ZAxisRoutePlacementBegan(PVector<PlayerId> pending) implements RedactedEvent {
    }

    /** {@code GAL-BG-100}/{@code 110}: a z-axis route appearing is always public. */
    record ZAxisRouteCreated(RouteId route, RouteEndpoint majorEnd, RouteEndpoint minorEnd, PlayerId player)
            implements RedactedEvent {
    }

    /** {@code GAL-BG-120}: an empty-handed z-axis-route turn is always public. */
    record ZAxisRouteUnplaceable(PlayerId player) implements RedactedEvent {
    }

    /**
     * {@code GAL-BG-140}/{@code 150}/{@code 160}: starting units/transports and workers are
     * always public. {@code transports} holds more than one entry only for Glimpse Of The
     * Future's own holder.
     */
    record StartingForcesPlaced(
            PlayerId player, PlanetId planet, Map<UnitId, Integer> unitAreas, Map<TransportId, RouteId> transports,
            int workersGranted, Map<UnitId, LeadershipCardId> heroes)
            implements RedactedEvent {
    }

    /**
     * {@code RuleId.SET_BG_090}: {@code technologyDeck} is shown verbatim to every viewer, per
     * maintainer decision — no player's technology deck is ever secret, the same treatment
     * {@code PlayerView} already gives {@code Player.technologyDeck}. {@code combatCardDrawPileSize}
     * stays an opaque count (draw-order secrecy, a different concern this decision doesn't touch).
     */
    record FactionDecksSplit(PlayerId player, PSet<CardId> technologyDeck, int combatCardDrawPileSize)
            implements RedactedEvent {
    }

    /**
     * {@code RuleId.SET_BG_100}: {@code hand} full for {@code player}, empty for others.
     * {@code combatCardDrawPileSize} is opaque count.
     */
    record StartingHandDrawn(PlayerId player, PSet<CardId> hand, int combatCardDrawPileSize)
            implements RedactedEvent {
    }

    /**
     * {@code MOB-BG-010}/{@code MOB-BG-020}: committing to Mobilize order is a public act.
     */
    record MobilizationStarted(PlayerId owner, PlanetId planet) implements RedactedEvent {
    }

    /**
     * {@code CORE-BG-040}/{@code MOB-BG-030}: a unit's new location is always public.
     * {@code usedAssistModuleForAttack} ({@code RuleId.MOD_BW_130}, BW7.2) and {@code
     * offensiveModuleTransportUsed} ({@code RuleId.MOD_BW_140}, BW7.3) are both public capability
     * facts, passed through verbatim.
     */
    record UnitMoved(
            UnitId unit, PlanetId planet, int areaIndex, boolean usedAssistModuleForAttack,
            Optional<TransportId> offensiveModuleTransportUsed) implements RedactedEvent {
    }

    /**
     * {@code MOB-BG-130}: a base's new location is always public.
     */
    record BaseMoved(BaseId base, PlanetId planet, int areaIndex) implements RedactedEvent {
    }

    /**
     * {@code KEY-BG-130}: a Mobilize order's Recall use is spent — public.
     */
    record RecallUsed() implements RedactedEvent {
    }

    /**
     * {@code DEF-BW-010}/{@code 020} (BW6): a Defend order's chosen area is always public — the
     * token itself is placed face-up, unlike an ordinary order.
     */
    record DefendOrderBegan(PlayerId player, PlanetId planet, int areaIndex) implements RedactedEvent {
    }

    /**
     * {@code DEF-BW-040}/{@code 050} (BW6): a guard token's placement is always public.
     */
    record GuardTokenPlaced(PlayerId player, GuardTokenId token, PlanetId planet, int areaIndex)
            implements RedactedEvent {
    }

    /**
     * {@code BTL-BW-035}/{@code DEF-BW-060} (BW6): discarding a guard token for its +2 health bonus
     * is always public — the board token and its start-of-battle effect are both visible to every
     * viewer.
     */
    record GuardTokenDiscardedForHealthBonus(
            PlayerId player, BattleSide side, GuardTokenId token, Ability.GrantsBattleWideBonus bonus)
            implements RedactedEvent {
    }

    /**
     * {@code DEF-BW-070} (BW6): a guard token's loss-of-control discard is always public.
     */
    record GuardTokenDiscarded(PlayerId owner, GuardTokenId token) implements RedactedEvent {
    }

    /**
     * {@code MOB-BG-010}/{@code MOB-BG-060}/{@code BTL-BG-020}: battle's order-token placement is always public.
     */
    record OrderTokenPlacedInBattle(PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender)
            implements RedactedEvent {
    }

    /** {@code BTL-BG-010}: which battle step is open is always public. */
    record BattleStepAdvanced(BattleStep step) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-040}/{@code BTL-BG-330}/{@code RCH-BG-080}: {@code hand} full for
     * {@code player}, empty for others. {@code combatCardDrawPileSize} is opaque count.
     * {@code discardPile} shown verbatim (face-up).
     */
    record CombatCardsDrawn(PlayerId player, PSet<CardId> hand, int combatCardDrawPileSize, PSet<CardId> discardPile)
            implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-260}…{@code 290}: a battle's classified outcome is always public.
     */
    record BattleOutcomeDetermined(BattleOutcome outcome) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-260}/{@code BTL-BG-290}: whose turn to retreat is always public.
     */
    record RetreatPending(BattleSide side, int requiredCount) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-260}/{@code BTL-BG-310}: who must destroy excess units is always public.
     */
    record ExcessUnitLossPending(BattleSide side, int requiredCount) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-320}: a battle concluding is always public.
     */
    record BattleConcluded(PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender)
            implements RedactedEvent {
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15): whose turn to accept/decline the installation-swap
     * offer is always public.
     */
    record InstallationSwapOfferAwaited(BattleSide holder) implements RedactedEvent {
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15): the installation-swap offer's own resolution is always
     * public — a bare event means declined, mirroring {@code Event.InstallationSwapOfferResolved}'s
     * own shape.
     */
    record InstallationSwapOfferResolved(BattleSide holder) implements RedactedEvent {
    }

    /**
     * {@code RuleId.INST_BW_050}/{@code RuleId.UNIT_BG_050} (BW9.15): a new installation token
     * entering play is always public, exactly like {@code RedactedEvent.InstallationPlaced}.
     */
    record InstallationSwapUsed(PlayerId player, InstallationId installation, PlanetId planet, int areaIndex)
            implements RedactedEvent {
    }

    /**
     * {@code CBT-BG-040}: a new front-line pairing is always public.
     */
    record SkirmishPaired(UnitId attackerUnit, UnitId defenderUnit) implements RedactedEvent {
    }

    /** {@code CBT-BG-040}: undoing a pairing is just as public as making one. */
    record SkirmishUnpaired(int skirmishIndex) implements RedactedEvent {
    }

    /** {@code BTL-BG-060}: whose turn to assign support is always public. */
    record BattleSideAwaited(BattleSide side) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-030}: a whole-battle Detector grant is always public.
     * {@code payments} is carried verbatim.
     */
    record BattleWideDetectorGranted(
            BattleSide side, Map<ResourceCardId, CardPayment> payment, Map<ResourceType, Integer> tokensSpent)
            implements RedactedEvent {
    }

    /**
     * {@code KEY-BG-130}: a play-area technology returning to owner's deck is always public.
     */
    record PlayAreaTechnologyReturnedToDeck(PlayerId player, CardId card) implements RedactedEvent {
    }

    /**
     * An Event card leaving play area for discard pile is always public (InPlayArea cards are face-up).
     */
    record EventCardDiscardedFromPlayArea(PlayerId player, EventCardId card) implements RedactedEvent {
    }

    /**
     * A whole-battle attack/health bonus grant is always public.
     */
    record BattleWideBonusGranted(BattleSide side, EventCardId card, Ability.GrantsBattleWideBonus bonus)
            implements RedactedEvent {
    }

    /**
     * {@code HERO-BW-030} (BW10.4, Jim Raynor): a hero's own whole-battle attack/health bonus grant
     * is always public — the hero token is a visible board piece, like a guard token's own health
     * bonus.
     */
    record HeroBattleWideBonusGranted(BattleSide side, UnitId hero, Ability.GrantsBattleWideBonus bonus)
            implements RedactedEvent {
    }

    /**
     * Which side must place its own Combat cards first and face-up is always public.
     */
    record CardPlayConstraintImposed(BattleSide constrainedSide, EventCardId card) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-030}: a worker's destruction is always public.
     */
    record WorkerDestroyed(PlayerId player) implements RedactedEvent {
    }

    /**
     * {@code RuleId.KEY_BG_290}: moving a worker to Unavailable Pool is always public.
     */
    record WorkerMovedToUnavailablePool(PlayerId player, int skirmishIndex) implements RedactedEvent {
    }

    /**
     * {@code RuleId.KEY_BW_240} (Collateral Damage): destroying every worker on a Resource card is
     * always public, the same visibility {@link ResourceCardLost} already gives that card's own
     * ownership changes.
     */
    record WorkersDestroyedOnResourceCard(PlayerId player, ResourceCardId.AreaResourceCardId card)
            implements RedactedEvent {
    }

    /**
     * {@code RuleId.KEY_BW_260} (Mind Control): stealing a plastic figure and placing a mind
     * control token beneath it is a physical, public act — always public, the same visibility
     * {@link UnitDestroyed} already gives a unit's removal.
     */
    record UnitMindControlled(UnitId unit, PlayerId newController) implements RedactedEvent {
    }

    /** {@code CBT-BG-080}/{@code CBT-BG-090}: a support assignment is a physical, public act. */
    record SupportAssigned(UnitId supportingUnit, int skirmishIndex) implements RedactedEvent {
    }

    /** {@code CBT-BG-090}: undoing a support assignment is just as public as making one. */
    record SupportUnassigned(UnitId supportingUnit, int skirmishIndex) implements RedactedEvent {
    }

    /**
     * {@code MOD-BW-120}/{@code BTL-BW-065}: a Defensive-module unit switch is just as public as an
     * ordinary support assignment — carried through verbatim.
     */
    record DefensiveModuleUnitsSwapped(
            PlayerId player, UnitId unitA, int skirmishIndexA, boolean frontLineA, UnitId unitB, int skirmishIndexB,
            boolean frontLineB) implements RedactedEvent {
    }

    /**
     * {@code CBT-BG-120}/{@code BTL-BG-070}: {@code card} shown for {@code player} only, empty
     * for others, until reveal. {@code faceUp} carried for all viewers — whether a placed card is
     * still secret or already known (Advanced Reconnaissance/Parasite).
     */
    record StandardCardPlaced(
            PlayerId player, BattleSide side, int skirmishIndex, Optional<CardId> card, boolean faceUp)
            implements RedactedEvent {
    }

    /** {@code CBT-BG-130}: same hidden/{@code faceUp} treatment as StandardCardPlaced. */
    record ReinforcementCardPlaced(
            PlayerId player, BattleSide side, int skirmishIndex, Optional<CardId> card, boolean faceUp)
            implements RedactedEvent {
    }

    /** {@code BTL-BG-070}: same hidden treatment as StandardCardPlaced. */
    record CombatCardUnplaced(
            PlayerId player, BattleSide side, int skirmishIndex, CombatCardSlot slot, Optional<CardId> card)
            implements RedactedEvent {
    }

    /** {@code BTL-BG-080}: the deck-played card goes back on top of {@code player}'s deck, seen by nobody. */
    record CombatCardReturnedToDeck(PlayerId player, BattleSide side, int skirmishIndex) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-080}/{@code BTL-BG-120}: {@code standardCard} is hidden from all until reveal
     * (blind draw, never seen by drawer). {@code combatCardDrawPileSize} is opaque count.
     * {@code discardPile} shown verbatim (face-up). No explicit {@code faceUp} field:
     * {@code standardCard} presence already indicates visibility.
     */
    record CombatCardPlacedFromDeck(
            PlayerId player, BattleSide side, int skirmishIndex, Optional<CardId> standardCard,
            int combatCardDrawPileSize, PSet<CardId> discardPile)
            implements RedactedEvent {
    }

    /**
     * Adaptive Strategy's draw-two-look-and-choose: both candidates shown to {@code player}
     * (card-specific exception to blind draw). {@code combatCardDrawPileSize}/{@code discardPile}
     * public to all.
     */
    record AdaptiveStrategyCardsDrawn(
            PlayerId player, BattleSide side, int skirmishIndex, EventCardId card,
            Optional<CardId> candidateA, Optional<CardId> candidateB, int combatCardDrawPileSize, PSet<CardId> discardPile)
            implements RedactedEvent {
    }

    /**
     * Adaptive Strategy's chosen card gets StandardCardPlaced treatment (shown for {@code player},
     * empty for others, with {@code faceUp} flag). {@code discarded} always public (face-up discard).
     */
    record AdaptiveStrategyCardChosen(
            PlayerId player, BattleSide side, int skirmishIndex, Optional<CardId> chosen, Optional<CardId> discarded,
            boolean faceUp)
            implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-150} (D4/F4, BW9.9): both sides' placed card identities are public — sub-step
     * (a) alone, ahead of {@link SkirmishCardsRevealed}'s own sub-step (a)+(b) bundle, emitted only
     * when an {@code ON_CARDS_REVEALED}-timed forced-destroy trigger is about to pause the skirmish
     * before final values are computed.
     */
    record CombatCardsFlipped(
            int skirmishIndex, CardId attackerStandard, Optional<CardId> attackerReinforcement,
            CardId defenderStandard, Optional<CardId> defenderReinforcement) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-150}: both sides' cards and final values are public from this point forward.
     */
    record SkirmishCardsRevealed(int skirmishIndex, SideResult attacker, SideResult defender)
            implements RedactedEvent {

        /**
         * One side's revealed cards and final values. Must be explicitly {@code public} for
         * wire codec access.
         */
        public record SideResult(
                CardId standard, Optional<CardId> reinforcement, boolean reinforcementEligible, boolean majorUsed,
                int finalAttack, int finalHealth) {
        }
    }

    /** {@code GVF-BG-040}: which side(s) still owe a target choice is public. */
    record SkirmishTargetChoiceAwaited(int skirmishIndex, PSet<BattleSide> awaiting) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-130}/{@code BTL-BG-230}: a skirmish's resolution finishing is public.
     * {@code returnedToTechnologyDeck} and {@code triggeredSplash} shown (already revealed).
     */
    record SkirmishResolved(int skirmishIndex, PSet<CardId> returnedToTechnologyDeck, PVector<TriggeredSplash> triggeredSplash)
            implements RedactedEvent {
    }

    /**
     * {@code KEY-BG-050}/{@code KEY-BG-060}: a canceled card's identity is public (already revealed).
     */
    record CombatCardCanceled(int skirmishIndex, BattleSide side, CombatCardSlot slot, CardId card)
            implements RedactedEvent {
    }

    /** {@code RuleId.KEY_BW_270} (BW8.5): a Recharge choice awaiting its owner — fully public (the card is already revealed). */
    record RechargeChoiceAwaited(
            int skirmishIndex, BattleSide side, CombatCardSlot slot, CardId card, CardId grantingTechnology)
            implements RedactedEvent {
    }

    /** {@code RuleId.KEY_BW_270} (BW8.5): a Recharge choice is settled — a bare event means declined. */
    record RechargeChoiceResolved(int skirmishIndex, BattleSide side) implements RedactedEvent {
    }

    /** {@code RuleId.KEY_BW_270} (BW8.5): a card recharging to its owner's hand — fully public, the same as an ordinary discard. */
    record CardRecharged(
            int skirmishIndex, BattleSide side, CombatCardSlot slot, CardId card, CardId grantingTechnology)
            implements RedactedEvent {
    }

    /** {@code KEY-BG-050}: which side(s) owe a Cancel replacement is public. */
    record CancelReplacementAwaited(int skirmishIndex, PSet<BattleSide> awaiting) implements RedactedEvent {
    }

    /** {@code KEY-BG-050}: a side's Cancel replacement being fulfilled is public. */
    record CancelReplacementFulfilled(int skirmishIndex, BattleSide side) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-210}: whose ability triggered a forced casualty is public.
     *
     * <p>The source event's own {@code abilityIndex} is deliberately <em>dropped</em> rather than
     * redacted or passed through. It hides nothing — it is a position in {@code
     * engine.effect.HookRegistry}'s own filtered ability list, which reveals no card, unit or
     * choice — but it also means nothing off-engine: the client never sees that list, and the
     * event's own type already tells it which keyword paused. It exists solely as {@code
     * engine.reduce.decider.SkirmishPipeline.Cursor}'s resume position, so putting it on the wire
     * would oblige every client to carry a field it can only ignore. The same reasoning applies to
     * {@link ForcedDestroyChoiceAwaited} and {@link PreValueForcedDestroyChoiceAwaited}.
     */
    record EndOfDestroyUnitsCasualtyAwaited(int skirmishIndex, BattleSide abilityOwner) implements RedactedEvent {
    }

    /**
     * {@code RuleId.KEY_BW_240}: whose Collateral Damage grant triggered, in which skirmish, is
     * public. The owner's choice is deferred until every skirmish has resolved.
     */
    record CollateralDamageTriggered(int skirmishIndex, BattleSide side) implements RedactedEvent {
    }

    /**
     * {@code RuleId.KEY_BW_240}: a triggered Collateral Damage entry being settled (chosen, or
     * fizzled) at the end of the Resolve Skirmishes step is public.
     */
    record CollateralDamageResolved(int skirmishIndex, BattleSide side) implements RedactedEvent {
    }

    /** F13 (BW8.6): whose end-of-Destroy-Units forced-destroy grant triggered a choice is public; {@code abilityIndex} is dropped, see {@link EndOfDestroyUnitsCasualtyAwaited}. */
    record ForcedDestroyChoiceAwaited(int skirmishIndex, BattleSide abilityOwner) implements RedactedEvent {
    }

    /**
     * D4 (Step 7 refactor, Part 2): whose pre-value forced-destroy grant triggered a choice is
     * public. A distinct wire variant from {@link ForcedDestroyChoiceAwaited} because the two arrive
     * at different points in a skirmish — this one right after {@link CombatCardsFlipped} and before
     * {@link SkirmishCardsRevealed}, that one after the destruction sub-step — which a client
     * animating the skirmish has to tell apart. {@code abilityIndex} is dropped, see {@link
     * EndOfDestroyUnitsCasualtyAwaited}.
     */
    record PreValueForcedDestroyChoiceAwaited(int skirmishIndex, BattleSide abilityOwner) implements RedactedEvent {
    }

    /** D4 (BW9.9; BW10.4's {@code heroSource}): whose Step-2 forced-destroy grant triggered a choice, and which hero granted it (if any), are both public. */
    record StartOfBattleForcedDestroyChoiceAwaited(BattleSide abilityOwner, Optional<UnitId> heroSource)
            implements RedactedEvent {
    }

    /** D4 (BW9.9): a Step-2 forced-destroy choice resolving is public. */
    record StartOfBattleForcedDestroyResolved() implements RedactedEvent {
    }

    /** {@code KEY-BG-020}: which unit is up for a Cloaking withdrawal is public. */
    record CloakWithdrawalAwaited(int skirmishIndex, BattleSide side, UnitId unit) implements RedactedEvent {
    }

    /** {@code KEY-BG-020}: a side's withdraw-or-stay decision resolving is public. */
    record CloakWithdrawalResolved(int skirmishIndex, BattleSide side) implements RedactedEvent {
    }

    /** {@code KEY-BG-030}: a cloaked unit having nowhere to withdraw to is public. */
    record CloakWithdrawalImpossible(int skirmishIndex, BattleSide side, UnitId unit) implements RedactedEvent {
    }

    /** {@code KEY-BG-150}/{@code KEY-BG-220}: which side destroyed opposing units is public. */
    record SplashTriggerCredited(int skirmishIndex, BattleSide side) implements RedactedEvent {
    }

    /** {@code BTL-BG-210}: the extra casualty obligation from Nuke is public. */
    record ExtraCasualtiesScheduled(BattleSide side, int count) implements RedactedEvent {
    }

    /** {@code KEY-BG-190}/{@code KEY-BG-210}/{@code BTL-BG-240}: a triggered splash entry resolving is public. */
    record SplashCasualtyResolved(TriggeredSplash resolved, boolean returnedToTechnologyDeck) implements RedactedEvent {
    }

    /** ({@code LEAD-BW-050}, BW11) a resolved Stage III card arming for a later phase is public. */
    record LeadershipCardArmed(PlayerId player, LeadershipCardId card, ArmedLeadershipEffect effect)
            implements RedactedEvent {
    }

    /** ({@code LEAD-BW-050}, BW11) armed Stage III cards whose phase just ended — public. */
    record ArmedLeadershipCardsExpired(PMap<PlayerId, PSet<LeadershipCardId>> expired) implements RedactedEvent {
    }

    /** ({@code LEAD-BW-050}, BW11: Deathblow) an execution-time "as a special {@code asType} order" choice is public. */
    record OrderExecutedAsSpecialByLeadershipCard(OrderId order, LeadershipCardId card, OrderType asType)
            implements RedactedEvent {
    }

    /** ({@code LEAD-BW-050}, BW11: Teeming Spawn) a Leadership card's token-less Build order closing is public. */
    record LeadershipBuildOrderFinished(OrderId order) implements RedactedEvent {
    }

    /** (Inspiring Leadership, BW11) executing an unused Stage II Leadership card is public. */
    record UnusedLeadershipCardExecuted(
            PlayerId player, EventCardId eventCard, LeadershipCardId card, boolean keptInPlayArea)
            implements RedactedEvent {
    }

    /** ({@code VAR-BW-160}/{@code VAR-BG-060}) a randomly dealt faction is public; the {@code Rng} is stripped. */
    record FactionDealt(PlayerId player, Faction faction) implements RedactedEvent {
    }

    /** ({@code VAR-BW-180}) planets returned to the box are public. */
    record UnplacedPlanetsReturned(PSet<PlanetId> planets) implements RedactedEvent {
    }

    /** ({@code VAR-BW-170}) giving up a special order token is public, like executing the order. */
    record SpecialOrderTokenRemoved(OrderId order) implements RedactedEvent {
    }

    /** ({@code VAR-BG-030}) only the new deck's size is public, never its order. */
    record EventDeckRebuilt(int eventDeckSize) implements RedactedEvent {
    }

    /** ({@code VAR-BW-200}) resource tokens owed in place of conquest points are public. */
    record ResourceTokensOwed(PlayerId player, int amount) implements RedactedEvent {
    }

    /** ({@code VAR-BW-200}) resource tokens changing hands are always public. */
    record OwedResourceTokensTaken(PlayerId player, Map<ResourceType, Integer> tokens) implements RedactedEvent {
    }

    /** ({@code WIN-BG-100}) an eliminated player's pieces leaving the board are public. */
    record EliminatedPlayerPiecesRemoved(
            PlayerId player, PSet<UnitId> units, PSet<InstallationId> installations, PSet<TransportId> transports,
            PSet<GuardTokenId> guardTokens, PSet<BaseId> bases) implements RedactedEvent {
    }

    /** Giving up is public. */
    record PlayerForfeited(PlayerId player) implements RedactedEvent {
    }

    /** ({@code VAR-BG-150}) that a move can still be undone is public. */
    record UndoPointSet(PlayerId player) implements RedactedEvent {
    }

    /** ({@code VAR-BG-150}) that no move can be undone any more is public. */
    record UndoPointsCleared() implements RedactedEvent {
    }

    /** ({@code VAR-BG-150}) undoing a move is public. */
    record MoveUndone(PlayerId player) implements RedactedEvent {
    }

    /** ({@code VAR-BG-160}) who chooses a faction when is public. */
    record FactionChoiceMoved(PlayerId player, boolean last) implements RedactedEvent {
    }

    /** ({@code WIN-BG-100}) who still has orders to place is public. */
    record PlanningTurnsDropped(PlayerId player) implements RedactedEvent {
    }

    /** Who sits where is always public. */
    record PlayersSeated(PVector<PlayerId> turnOrder, PlayerId firstPlayer) implements RedactedEvent {
    }

    /** What the Overmind of Trump Card has to do is no secret: the rules say it. */
    record OvermindOrdersPlaced(PlayerId overmind, PMap<PlanetId, OrderId> orders) implements RedactedEvent {
    }

    /** Always public. */
    record OvermindTurnEnded(PlayerId overmind) implements RedactedEvent {
    }

    /** A scenario's starting forces are printed in the rulebook. */
    record StartingForcesListed(PVector<Frame.PendingStartingForce> forces) implements RedactedEvent {
    }

    /** Scenario items lie face up. */
    record ScenarioItemPlaced(ScenarioItem item, ScenarioItemPlace place) implements RedactedEvent {
    }

    /** A scenario's starting forces are printed in the rulebook. */
    record StartingUpgradesGranted(
            PlayerId player, PMap<BuildingType, Integer> buildingLevels, PMap<ModuleType, Integer> moduleCounts)
            implements RedactedEvent {
    }

    /** {@code SCEN-BW-410}: {@code cards} is full for {@code player} himself, empty for every other viewer. */
    record EventCardsSetAside(PlayerId player, PSet<EventCardId> cards) implements RedactedEvent {
    }

    /** The order of the draw pile stays hidden from everybody. */
    record BunkerRepaired(
            OrderId order, PlayerId player, CardId card, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent) implements RedactedEvent {
    }
}
