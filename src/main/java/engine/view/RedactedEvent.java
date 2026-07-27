package engine.view;

import engine.catalog.Ability;
import engine.catalog.BuildingDefId;
import engine.catalog.Faction;
import engine.catalog.ModuleDefId;
import engine.catalog.PlanetDefId;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.state.BaseId;
import engine.state.BattleOutcome;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.Depletion;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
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
import engine.state.UnitId;
import engine.state.VictoryKind;
import java.util.Map;
import java.util.Optional;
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
     * ability"). {@code special} (M10.4, {@code SPO-BG-040}'s "a special order provides all the
     * capabilities of its standard counterpart plus additional capabilities") becomes public here
     * too — a special (gold) token is a physically distinct, visibly different piece the instant it
     * flips face-up, the same "public once revealed" treatment {@code type} already gets.
     */
    record OrderRevealed(PlayerId owner, OrderType type, PlanetId planet, boolean special) implements RedactedEvent {
    }

    /**
     * {@code EXEC-BG-030}/{@code EXEC-BG-050}: an order's token returns to its owner's play area —
     * {@code owner} and {@code planet} are public; the type was already made public by the
     * preceding {@code RedactedEvent.OrderRevealed}, so this doesn't restate it.
     */
    record OrderReturned(PlayerId owner, PlanetId planet) implements RedactedEvent {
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
    record WorkersBuilt(PlayerId owner, int count, Map<ResourceCardId, CardPayment> payments)
            implements RedactedEvent {
    }

    /** {@code BLD-BG-090}/{@code BLD-BG-100}: building a transport is fully public. */
    record TransportBuilt(
            PlayerId owner, TransportId transport, RouteId route, Map<ResourceCardId, CardPayment> payments)
            implements RedactedEvent {
    }

    /**
     * {@code BLD-BG-110}: building a unit is fully public — {@code unitsBuiltThisOrder} lets a
     * viewer track the order's running tally against {@code RuleId.UNIT_BG_030}'s build limit
     * without re-deriving it.
     */
    record UnitBuilt(
            PlayerId owner, UnitId unit, PlanetId planet, int areaIndex, int unitsBuiltThisOrder,
            Map<ResourceCardId, CardPayment> payments)
            implements RedactedEvent {
    }

    /** {@code BLD-BG-120}: building a base is fully public. */
    record BaseBuilt(PlayerId owner, BaseId base, PlanetId planet, int areaIndex, Map<ResourceCardId, CardPayment> payments)
            implements RedactedEvent {
    }

    /** {@code BLD-BG-150}/{@code BLD-BG-160}: purchasing a building is fully public. */
    record BuildingPurchased(
            PlayerId owner, BuildingDefId building, BuildingType track, int level,
            Map<ResourceCardId, CardPayment> payments)
            implements RedactedEvent {
    }

    /** {@code BLD-BG-150}: purchasing a module is fully public. */
    record ModulePurchased(PlayerId owner, ModuleDefId module, Map<ResourceCardId, CardPayment> payments)
            implements RedactedEvent {
    }

    /** {@code RCH-BG-010}/{@code RCH_BG-020} (M10.2): committing to a Research order is fully public, the same treatment {@code MobilizationStarted} gets. */
    record ResearchStarted(PlayerId owner, PlanetId planet) implements RedactedEvent {
    }

    /** {@code RCH-BG-020} (M10.2): the sub-step cursor is always public, the same treatment {@code BuildStepAdvanced} gets. */
    record ResearchStepAdvanced(PlayerId owner, ResearchStep step) implements RedactedEvent {
    }

    /**
     * {@code RCH-BG-050}/{@code RCH_BG-060}/{@code RCH_BG-070} (M10.2): {@code RCH-BG-060}'s own
     * "must be announced to the other players and its effects explained" makes {@code techName}/
     * {@code cardsGained}/{@code destination}/{@code payments} fully public, for every viewer,
     * unlike an ordinary hand draw — the one purchase event whose card identities are never hidden
     * even from opponents. {@code technologyDeckSize}/{@code combatCardDrawPileSize} still redact
     * to opaque counts (M6.8's post-M8.7 fix, {@code CombatCardsDrawn}'s own treatment) — the
     * remaining, unpurchased Technology deck and the reshuffled Combat draw pile stay hidden;
     * {@code discardPile}/{@code playAreaTechnologies} stay verbatim, both being face-up/physically
     * visible ({@code BTL-BG-230}; an owned play-area technology sits open on the table).
     */
    record TechnologyPurchased(
            PlayerId owner,
            String techName,
            PSet<CardId> cardsGained,
            TechnologyDestination destination,
            int technologyDeckSize,
            int combatCardDrawPileSize,
            PSet<CardId> discardPile,
            PSet<CardId> playAreaTechnologies,
            Map<ResourceCardId, CardPayment> payments)
            implements RedactedEvent {
    }

    /**
     * {@code SPO-BG-110} (M10.4): a special order's own {@code TECH_CARD_TO_HAND} choice moved one
     * already-publicly-{@code TechnologyPurchased}-announced card into {@code owner}'s hand — {@code
     * hand} nonetheless follows the ordinary hand-draw treatment ({@code CombatCardsDrawn}'s own:
     * the full post-move hand for {@code owner}, empty for every other viewer), the same "a card in
     * hand is redacted the same way regardless of how it arrived there" reasoning. {@code
     * combatCardDrawPileSize} stays an opaque count.
     */
    record TechnologyCardMovedToHand(PlayerId owner, PSet<CardId> hand, int combatCardDrawPileSize)
            implements RedactedEvent {
    }

    /** {@code UNIT-BG-070}: voluntarily destroying a unit is fully public. */
    record UnitDestroyed(PlayerId player, UnitId unit) implements RedactedEvent {
    }

    /** {@code UNIT-BG-070}: voluntarily destroying a base is fully public. */
    record BaseDestroyed(PlayerId player, BaseId base) implements RedactedEvent {
    }

    /** {@code UNIT-BG-070}: voluntarily destroying a transport is fully public. */
    record TransportDestroyed(PlayerId player, TransportId transport) implements RedactedEvent {
    }

    /**
     * {@code RND-BG-020}: the Execution Phase ending and the Regrouping Phase beginning is always
     * public. {@code pendingStrategyChoices} (M11.2) is likewise public — which players own a
     * start-of-Regrouping-Phase Strategy choice is as open as a card sitting in a play area.
     */
    record RegroupingPhaseBegan(PVector<PlayerId> pendingStrategyChoices) implements RedactedEvent {
    }

    /** {@code REGR-BG-010}: the Regrouping Phase's step cursor advancing is always public. */
    record RegroupingStepAdvanced(RegroupingStep step) implements RedactedEvent {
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

    /** {@code REGR-BG-110}: gaining conquest points is always public. */
    record ConquestPointsGained(PlayerId player, int amount) implements RedactedEvent {
    }

    /** {@code WIN-BG-010}: how and who a game ends is always public. */
    record GameEnded(VictoryKind kind, PSet<PlayerId> winners) implements RedactedEvent {
    }

    /**
     * {@code REGR-BG-140}: {@code cards} is full for {@code player} himself, empty for every other
     * viewer — the first {@code RedactedEvent} whose shape genuinely depends on who's asking.
     */
    record EventCardsRevealedToOwner(PlayerId player, PSet<EventCardId> cards) implements RedactedEvent {
    }

    /** {@code REGR-BG-140}/{@code 150}/{@code 160}/{@code 170}: executing an Event card is fully public. */
    record EventCardExecuted(PlayerId player, EventCardId card, EventCardLocation resultLocation)
            implements RedactedEvent {
    }

    /** (M11.3) A unit-gift Event card's own gain is fully public — a unit taking the field is always open. */
    record UnitsGrantedByEventCard(PlayerId player, EventCardId card, PSet<UnitId> units, PlanetId planet, int areaIndex)
            implements RedactedEvent {
    }

    /** (M11.3, Invasion Preparation) A transport-gift Event card's own gain is fully public. */
    record TransportsGrantedByEventCard(PlayerId player, EventCardId card, Map<TransportId, RouteId> transportRoutes)
            implements RedactedEvent {
    }

    /** {@code REGR-BG-145} (M11.2): a superseded Strategy card discarding is fully public. */
    record StrategyCardSuperseded(PlayerId player, EventCardId superseded) implements RedactedEvent {
    }

    /** (M11.4) A depletion token flipping is fully public — the same treatment every other resource fact gets. */
    record AreasDepletedByEventCard(
            PlayerId player, EventCardId card, Map<ResourceCardId.AreaResourceCardId, Depletion> depletions)
            implements RedactedEvent {
    }

    /** (Rich Vein, M11.4) Workers entering the pool are fully public. */
    record WorkersGrantedByEventCard(PlayerId player, EventCardId card, int workers) implements RedactedEvent {
    }

    /** (Rich Vein's own optional half, M11.4) A depletion token flipping back is fully public. */
    record AreaUndepletedByEventCard(PlayerId player, EventCardId card, ResourceCardId.AreaResourceCardId area)
            implements RedactedEvent {
    }

    /** (Emergency Rerouting's own relocate branch, M11.4) A transport relocating is fully public. */
    record TransportsRelocatedByEventCard(PlayerId player, EventCardId card, Map<TransportId, RouteId> newRoutes)
            implements RedactedEvent {
    }

    /** (Navigation Error, M11.4) A navigation route's layout is fully public, shared galaxy state. */
    record NavigationRouteEndpointsSwapped(
            PlayerId player, EventCardId card,
            RouteId routeA, boolean routeAMajorEnd, RouteEndpoint newRouteAEndpoint,
            RouteId routeB, boolean routeBMajorEnd, RouteEndpoint newRouteBEndpoint)
            implements RedactedEvent {
    }

    /** (M11.2, Industrial Strategy) A resource payment for a conquest point is fully public. */
    record IndustrialStrategyUsed(PlayerId player, EventCardId card, Map<ResourceCardId, CardPayment> payment)
            implements RedactedEvent {
    }

    /** (M11.2, Specialized Strategy) Which Combat cards moved to hand is fully public — a discard/draw pile move. */
    record CombatCardsRecoveredByStrategy(PlayerId player, EventCardId card, PSet<CardId> cards)
            implements RedactedEvent {
    }

    /** (Base Construction/Brilliant Engineering, M11.5) A card-funded building purchase is fully public, the same treatment {@code BuildingPurchased} gets. */
    record BuildingGrantedByEventCard(
            PlayerId player, EventCardId card, BuildingDefId building, BuildingType track, int level,
            Map<ResourceCardId, CardPayment> payments)
            implements RedactedEvent {
    }

    /** (Base Construction/Brilliant Engineering, M11.5) A card-funded module purchase is fully public, the same treatment {@code ModulePurchased} gets. */
    record ModuleGrantedByEventCard(PlayerId player, EventCardId card, ModuleDefId module, Map<ResourceCardId, CardPayment> payments)
            implements RedactedEvent {
    }

    /**
     * (Technological Advance/Technological Breakthrough, M11.5) A card-funded technology purchase
     * is fully public, the same {@code RCH-BG-060} "must be announced" treatment {@code
     * TechnologyPurchased} gets — {@code technologyDeckSize}/{@code combatCardDrawPileSize} still
     * redact to opaque counts.
     */
    record TechnologyGrantedByEventCard(
            PlayerId player,
            EventCardId card,
            String techName,
            PSet<CardId> cardsGained,
            TechnologyDestination destination,
            int technologyDeckSize,
            int combatCardDrawPileSize,
            PSet<CardId> discardPile,
            PSet<CardId> playAreaTechnologies,
            Map<ResourceCardId, CardPayment> payments)
            implements RedactedEvent {
    }

    /**
     * (Technological Advance/Technological Breakthrough, M11.5) The "add one to hand" option
     * follows {@code TechnologyCardMovedToHand}'s own per-viewer treatment: {@code hand} is full for
     * {@code player} himself, empty for every other viewer; {@code combatCardDrawPileSize} stays an
     * opaque count.
     */
    record TechnologyCardMovedToHandByEventCard(PlayerId player, EventCardId card, PSet<CardId> hand, int combatCardDrawPileSize)
            implements RedactedEvent {
    }

    /** (M11.2) A player's start-of-Regrouping-Phase Strategy choice resolving is fully public. */
    record StrategyChoiceResolved(PlayerId player) implements RedactedEvent {
    }

    /** {@code REGR-BG-140}: a player's leftover, unexecuted Event cards are revealed to everyone when discarded. */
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
     * {@code PLAN-BG-010}/{@code RND-BG-020}: a fresh round's Planning Phase beginning is always
     * public. {@code pendingPreemptiveActionChoices} (M11.6) is likewise public — which players own
     * a start-of-Planning-Phase Preemptive Action choice is as open as a card sitting in a play
     * area, the same treatment {@code RegroupingPhaseBegan#pendingStrategyChoices} gets.
     */
    record PlanningPhaseBegan(
            PlayerId firstPlayer, PVector<PlayerId> pending, PVector<PlayerId> pendingPreemptiveActionChoices)
            implements RedactedEvent {
    }

    /** (M11.6, Unexpected Action) Whose end-of-Planning-Phase choice the round is waiting on is always public. */
    record PlanningPhaseCloseChoicesOpened(PSet<PlayerId> pendingUnexpectedActionChoices) implements RedactedEvent {
    }

    /**
     * (M11.6, Preemptive Action) A bonus order placement is redacted exactly like an ordinary
     * {@link OrderPlaced} — {@code planet} only, the order's own type staying face-down ({@code
     * PLAN-BG-030}) even though it sits outside the round's ordinary four-order schedule. {@code
     * card} is fully public — an {@code InPlayArea} card's contents already are (Finding 5).
     */
    record PreemptiveActionUsed(PlayerId player, EventCardId card, PlanetId planet) implements RedactedEvent {
    }

    /** (M11.6) Declining a Preemptive Action choice is fully public. */
    record PreemptiveActionDeclined(PlayerId player) implements RedactedEvent {
    }

    /** (M11.6, Unexpected Action) Mirrors {@link PreemptiveActionUsed} for the end-of-phase grant. */
    record UnexpectedActionUsed(PlayerId player, EventCardId card, PlanetId planet) implements RedactedEvent {
    }

    /** (M11.6) Mirrors {@link PreemptiveActionDeclined} for the end-of-phase grant. */
    record UnexpectedActionDeclined(PlayerId player) implements RedactedEvent {
    }

    /**
     * (M11.6, Double Time) Fully public — {@code order} is already public knowledge by the time
     * this fires (it was revealed by an earlier {@code Command.RevealOrder}, {@code
     * RuleId.EXEC_BG_030}), and discarding an {@code InPlayArea} card is always visible.
     */
    record DoubleTimeUsed(PlayerId player, EventCardId card, OrderId order) implements RedactedEvent {
    }

    /** (Saboteur, M11.6) Discarding another player's play-area card is fully public. */
    record EventCardDiscardedBySaboteur(PlayerId actor, PlayerId targetOwner, EventCardId target)
            implements RedactedEvent {
    }

    /**
     * (Stalling Tactic, M11.6) A card physically returning to the Event deck is public, but its
     * post-shuffle position is not — {@code eventDeckSize} replaces {@code
     * Event.EventCardShuffledBackIntoDeck#eventDeck}'s full order, the same {@code
     * EventDeckAssembled} treatment (exposing the order would let a viewer predict every future
     * Event-card draw).
     */
    record EventCardShuffledBackIntoDeck(PlayerId player, EventCardId card, int eventDeckSize)
            implements RedactedEvent {
    }

    /** {@code WIN-BG-090}: a player having no bases or units left on the board is always public. */
    record PlayerEliminated(PlayerId player) implements RedactedEvent {
    }

    /** {@code SET-BG-*}/{@code GAL-BG-*}: the Setup Phase's step cursor advancing is always public. */
    record SetupStepAdvanced(SetupStep step) implements RedactedEvent {
    }

    /** {@code RuleId.SET_BG_010}: who was randomly determined first player is always public — the draw itself is not. */
    record FirstPlayerDetermined(PlayerId player) implements RedactedEvent {
    }

    /** {@code RuleId.SET_BG_020}/{@code RuleId.BLG_BG_060}: claiming a faction and its starting building is always public. */
    record FactionChosen(PlayerId player, Faction faction) implements RedactedEvent {
    }

    /**
     * {@code RuleId.SET_BG_050}/{@code RuleId.SET_BG_060}/{@code RuleId.SET_BG_070}: the Event deck
     * was assembled — {@code deckSize} (how many cards it holds) is public, its exact {@code
     * deckOrder} is not (docs/architecture.md §6: exposing it, or the {@code Rng} that produced it,
     * would let a viewer predict every future Event-card draw).
     */
    record EventDeckAssembled(int deckSize) implements RedactedEvent {
    }

    /**
     * {@code RuleId.GAL_BG_010}: each player's two drawn planets are always public — {@code
     * GAL-BG-010} has every player reveal his draw at the table. {@code areaCounts} (catalog data)
     * and {@code rng} are dropped, the same treatment {@link EventDeckAssembled} gives its own
     * shuffle draw.
     */
    record PlanetsDrawn(Map<PlayerId, PVector<PlanetDefId>> hands) implements RedactedEvent {
    }

    /**
     * {@code GAL-BG-030}/{@code 040}/{@code 070}: placing a planet tile on the table is always
     * public.
     */
    record PlanetPlaced(PlayerId player, PlanetId planet) implements RedactedEvent {
    }

    /** {@code GAL-BG-050}/{@code 060}: a navigation route appearing on the table is always public. */
    record NavigationRouteCreated(RouteId route, RouteEndpoint a, RouteEndpoint b) implements RedactedEvent {
    }

    /** {@code GAL-BG-030}/{@code 040}/{@code 080}: whose turn it is to decide on a base is always public. */
    record BaseDecisionPending(PlayerId player, PlanetId planet) implements RedactedEvent {
    }

    /** {@code GAL-BG-030}/{@code 040}/{@code 080}/{@code 130}: founding a base and claiming its Resource cards are always public. */
    record BasePlaced(
            PlayerId player, BaseId base, PlanetId planet, int areaIndex,
            PSet<ResourceCardId.AreaResourceCardId> claimedResourceCards)
            implements RedactedEvent {
    }

    /** {@code GAL-BG-030}/{@code 040}: declining to found a base is always public. */
    record BasePlacementDeclined(PlayerId player, PlanetId planet) implements RedactedEvent {
    }

    /** {@code GAL-BG-090}/{@code 100}: whose turn it is to place a z-axis route is always public. */
    record ZAxisRoutePlacementBegan(PVector<PlayerId> pending) implements RedactedEvent {
    }

    /** {@code GAL-BG-100}/{@code 110}: a z-axis route appearing on the table is always public. */
    record ZAxisRouteCreated(RouteId route, RouteEndpoint majorEnd, RouteEndpoint minorEnd, PlayerId player)
            implements RedactedEvent {
    }

    /** {@code GAL-BG-120}: an empty-handed z-axis-route turn is always public. */
    record ZAxisRouteUnplaceable(PlayerId player) implements RedactedEvent {
    }

    /**
     * {@code GAL-BG-140}/{@code 150}/{@code 160}: starting units and a transport taking the field,
     * and workers joining a pool, are always public.
     */
    record StartingForcesPlaced(
            PlayerId player, PlanetId planet, Map<UnitId, Integer> unitAreas, TransportId transport, RouteId route,
            int workersGranted)
            implements RedactedEvent {
    }

    /**
     * {@code RuleId.SET_BG_090} (M6.8): identity is never exposed for either pile, to any viewer
     * including {@code player} himself (see {@code PlayerView}'s own Javadoc for why a face-down
     * pile's composition is hidden even from its owner) — {@code technologyDeckSize}/{@code
     * combatCardDrawPileSize} carry the opaque count replacement, public to every viewer uniformly,
     * the same "count, not identity" shape {@code PlayerView.handSizes} gives a redacted hand.
     */
    record FactionDecksSplit(PlayerId player, int technologyDeckSize, int combatCardDrawPileSize)
            implements RedactedEvent {
    }

    /**
     * {@code RuleId.SET_BG_100} (M6.8): {@code hand} carries {@code player}'s real card identities
     * only for the viewer who is {@code player} himself — empty otherwise. {@code
     * combatCardDrawPileSize} is public to every viewer uniformly, same treatment as {@link
     * FactionDecksSplit}.
     */
    record StartingHandDrawn(PlayerId player, PSet<CardId> hand, int combatCardDrawPileSize)
            implements RedactedEvent {
    }

    /**
     * {@code MOB-BG-010}/{@code MOB-BG-020} (M7.1): committing to execute a Mobilize order and
     * opening its {@code Frame.MobilizeFrame} is a public act, the same treatment {@link
     * BuildingStarted} gets.
     */
    record MobilizationStarted(PlayerId owner, PlanetId planet) implements RedactedEvent {
    }

    /**
     * {@code CORE-BG-040}/{@code MOB-BG-030} (M7.1): a unit's new location is always public — a
     * physical token visibly relocating on the board, the same treatment every other
     * physically-visible event above gets.
     */
    record UnitMoved(UnitId unit, PlanetId planet, int areaIndex) implements RedactedEvent {
    }

    /**
     * {@code MOB-BG-130} (Terran Liftoff): a base's new location is always public, exactly like
     * {@link #UnitMoved}.
     */
    record BaseMoved(BaseId base, PlanetId planet, int areaIndex) implements RedactedEvent {
    }

    /**
     * {@code KEY-BG-130} (M9.5, Recall): a Mobilize order's own Recall use is spent — public, the
     * same treatment {@link #UnitMoved} (its own accompanying move) already gets. Drops {@code
     * order}, the same treatment {@link BattleSideAwaited} already gives its own — a client already
     * has the order from context.
     */
    record RecallUsed() implements RedactedEvent {
    }

    /**
     * {@code MOB-BG-010}/{@code MOB-BG-060}/{@code BTL-BG-020} (M8.2): a battle's order-token
     * placement in {@code areaIndex} of {@code planet}, between {@code attacker} and {@code
     * defender}, is always public — replaces {@code BattleStarted} (M7.3's stub, deleted at M8.2),
     * same shape.
     */
    record OrderTokenPlacedInBattle(PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender)
            implements RedactedEvent {
    }

    /** {@code BTL-BG-010} (M8.2): which battle step is now open is always public. */
    record BattleStepAdvanced(BattleStep step) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-040}/{@code BTL-BG-330}/{@code RCH-BG-080} (M8.2): {@code hand} carries {@code
     * player}'s real card identities only for the viewer who is {@code player} himself — empty
     * otherwise, same redaction as {@link engine.event.Event.StartingHandDrawn}. {@code
     * combatCardDrawPileSize} is public to every viewer uniformly, same treatment as {@link
     * FactionDecksSplit}. {@code discardPile} stays verbatim for every viewer, being face-up and
     * physically public ({@code BTL-BG-230}).
     */
    record CombatCardsDrawn(PlayerId player, PSet<CardId> hand, int combatCardDrawPileSize, PSet<CardId> discardPile)
            implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-260}…{@code 290} (M8.6, Step 9): a battle's classified outcome is always
     * public — replaces M8.2's placeholder {@code BattleShortCircuited}, deleted wholesale here.
     */
    record BattleOutcomeDetermined(BattleOutcome outcome) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-260}/{@code BTL-BG-290} (M8.6, Step 9): whose turn it is to retreat, and how
     * many units it covers, is always public, same treatment {@link BattleSideAwaited} gets.
     */
    record RetreatPending(BattleSide side, int requiredCount) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-320} (M8.6, Step 9 close-out): a battle concluding is always public, same
     * visibility {@link OrderTokenPlacedInBattle} gets.
     */
    record BattleConcluded(PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender)
            implements RedactedEvent {
    }

    /**
     * {@code CBT-BG-040} (M8.3, Step 4): a new front-line pairing is always public — units and
     * skirmish arrangements are physically visible on the board, same treatment {@link UnitMoved}
     * gets. {@code order} is dropped, same as every other battle event above: only one {@code
     * Frame.BattleFrame} is ever open at once.
     */
    record SkirmishPaired(UnitId attackerUnit, UnitId defenderUnit) implements RedactedEvent {
    }

    /** {@code CBT-BG-040} (M8.3, Step 4): undoing a pairing is just as public as making one. */
    record SkirmishUnpaired(int skirmishIndex) implements RedactedEvent {
    }

    /** {@code BTL-BG-060} (M8.3, Step 5): whose turn it is to assign support is always public. */
    record BattleSideAwaited(BattleSide side) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-030} (M9.5, Observers/Scanner Sweep): a whole-battle Detector grant is always
     * public — units visibly gaining a printed ability, the same treatment every other physically
     * visible battle event gets. {@code payments} is carried verbatim, same as every construction
     * event's own ({@link WorkersBuilt} et al.) — worker-to-Resource-card assignment is physically
     * visible too.
     */
    record BattleWideDetectorGranted(BattleSide side, Map<ResourceCardId, CardPayment> payment)
            implements RedactedEvent {
    }

    /**
     * {@code KEY-BG-130} (M9.5, Scanner Sweep): a play-area technology returning to its owner's
     * Technology deck is always public — {@code discardPile}/{@code playAreaTechnologies} are both
     * face-up per {@code engine.view.PlayerView}'s own Javadoc, so nothing here is hidden.
     */
    record PlayAreaTechnologyReturnedToDeck(PlayerId player, CardId card) implements RedactedEvent {
    }

    /**
     * (M11.1, Step 2): an Event card leaving a player's play area for the discard pile is always
     * public — {@code EventCardLocation.InPlayArea} cards already sit face-up on the table (same
     * reasoning {@code EventCardLocation}'s own Javadoc gives {@code EventCardsDiscardedUnexecuted}).
     */
    record EventCardDiscardedFromPlayArea(PlayerId player, EventCardId card) implements RedactedEvent {
    }

    /**
     * (M11.1, Step 2, Flawless Defense/Attack Plan): a whole-battle attack/health bonus grant is
     * always public, the same treatment {@link BattleWideDetectorGranted} already gets.
     */
    record BattleWideBonusGranted(BattleSide side, EventCardId card, Ability.GrantsBattleWideBonus bonus)
            implements RedactedEvent {
    }

    /**
     * (M11.1, Step 2, Advanced Reconnaissance): which side must place its own Combat cards first
     * and face-up for the rest of the battle is always public, the same treatment {@link
     * BattleSideAwaited} already gets.
     */
    record CardPlayConstraintImposed(BattleSide constrainedSide, EventCardId card) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-030} (M9.5, Consume): a worker's destruction is always public — a physical
     * token leaving the board, the same treatment {@link #UnitMoved} and its own kin get.
     */
    record WorkerDestroyed(PlayerId player) implements RedactedEvent {
    }

    /**
     * {@code RuleId.KEY_BG_290} (Terran Combat 17/18): moving a worker to the Unavailable Pool is
     * always public — the same treatment {@link #WorkerDestroyed} already gets.
     */
    record WorkerMovedToUnavailablePool(PlayerId player, int skirmishIndex) implements RedactedEvent {
    }

    /** {@code CBT-BG-080}/{@code CBT-BG-090} (M8.3, Step 5): a support assignment is a physical, public act. */
    record SupportAssigned(UnitId supportingUnit, int skirmishIndex) implements RedactedEvent {
    }

    /** {@code CBT-BG-090} (M8.3, Step 5): undoing a support assignment is just as public as making one. */
    record SupportUnassigned(UnitId supportingUnit, int skirmishIndex) implements RedactedEvent {
    }

    /**
     * {@code CBT-BG-120}/{@code BTL-BG-070} (M8.4, Step 6): {@code card} carries {@code
     * player}'s real card identity only for the viewer who is {@code player} himself — empty
     * otherwise, the same private-reveal redaction {@link CombatCardsDrawn}'s own {@code hand}
     * gets — until {@code BTL-BG-150} reveals it (M8.5). Step 6's first genuinely hidden battle
     * fact, per {@code Frame.BattleFrame}'s own M8.2 Javadoc. {@code faceUp} (post-M11.6 gap-fix):
     * carried through for every viewer, including {@code player} himself — unlike {@code card}'s
     * own owner-only default, this is the one fact the owner's own client needs and can't
     * otherwise recover: whether his own already-placed card is still secret or already known to
     * his opponent (Advanced Reconnaissance/Parasite), which `card` being populated can't tell you
     * on its own since the owner always sees his own choice regardless.
     */
    record StandardCardPlaced(
            PlayerId player, BattleSide side, int skirmishIndex, Optional<CardId> card, boolean faceUp)
            implements RedactedEvent {
    }

    /** {@code CBT-BG-130} (M8.4, Step 6): same hidden/{@code faceUp} treatment as {@link StandardCardPlaced}. */
    record ReinforcementCardPlaced(
            PlayerId player, BattleSide side, int skirmishIndex, Optional<CardId> card, boolean faceUp)
            implements RedactedEvent {
    }

    /** {@code BTL-BG-070} (M8.4, Step 6): same hidden treatment as {@link StandardCardPlaced} — a card returning to a private hand was never exposed to begin with. */
    record CombatCardUnplaced(
            PlayerId player, BattleSide side, int skirmishIndex, CombatCardSlot slot, Optional<CardId> card)
            implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-080}/{@code BTL-BG-120} (M8.4, Step 6): {@code standardCard} is hidden from
     * every viewer, including its own drawer, until the source event's {@code faceUp}/{@code
     * BTL-BG-150}'s reveal — unlike {@link StandardCardPlaced}, {@code BTL-BG-080}'s deck-play is a
     * blind draw ("face-down, unseen") the drawer never saw, not a card he knowingly chose from his
     * own hand. {@code combatCardDrawPileSize} is public to every viewer uniformly, same treatment
     * as {@link FactionDecksSplit}; {@code discardPile} stays verbatim for every viewer, being
     * face-up and physically public ({@code BTL-BG-230}) — any reinforcement {@code BTL-BG-120}'s
     * cascade discarded along the way lands there openly, the same treatment {@link
     * CombatCardsDrawn}'s own {@code discardPile} already gets. Unlike {@link StandardCardPlaced}/
     * {@link ReinforcementCardPlaced}/{@link AdaptiveStrategyCardChosen}, this record carries no
     * explicit {@code faceUp} field of its own (post-M11.6 gap-fix): the blind draw means
     * {@code standardCard}'s mere presence already <em>is</em> {@code faceUp}, for every viewer
     * including the drawer, so a duplicate field would say nothing a client couldn't already read
     * off {@code standardCard.isPresent()}.
     */
    record CombatCardPlacedFromDeck(
            PlayerId player, BattleSide side, int skirmishIndex, Optional<CardId> standardCard,
            int combatCardDrawPileSize, PSet<CardId> discardPile)
            implements RedactedEvent {
    }

    /**
     * (M11.2, Adaptive Strategy) Unlike {@link CombatCardPlacedFromDeck}'s own {@code
     * standardCard} (hidden even from its own drawer — a blind draw), both candidates here stay
     * visible to {@code player}: Adaptive Strategy's own printed text is "you may draw 2, **look
     * at them**, and choose 1" — an explicit, card-specific exception to the blind-draw default,
     * not the same rule. {@code combatCardDrawPileSize}/{@code discardPile} get the same public
     * treatment as {@link CombatCardPlacedFromDeck}'s own fields.
     */
    record AdaptiveStrategyCardsDrawn(
            PlayerId player, BattleSide side, int skirmishIndex, EventCardId card,
            Optional<CardId> candidateA, Optional<CardId> candidateB, int combatCardDrawPileSize, PSet<CardId> discardPile)
            implements RedactedEvent {
    }

    /**
     * (M11.2, Adaptive Strategy) {@code chosen} gets {@link StandardCardPlaced}'s own hidden/faceUp
     * treatment, not {@link CombatCardPlacedFromDeck}'s blind-draw one — {@code player} already saw
     * both candidates via {@link AdaptiveStrategyCardsDrawn}, so this is a knowing choice, same as
     * a hand-played card. {@code discarded} is always public — a discarded Combat card is face-up
     * on the table ({@code BTL-BG-230}), the same treatment {@link CombatCardPlacedFromDeck}'s own
     * {@code discardPile} already gets.
     */
    record AdaptiveStrategyCardChosen(
            PlayerId player, BattleSide side, int skirmishIndex, Optional<CardId> chosen, Optional<CardId> discarded,
            boolean faceUp)
            implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-150} (M8.5, Step 7 sub-steps a/b): both sides' cards and final values, public
     * to every viewer from this event forward — the mirror image of {@link StandardCardPlaced}'s
     * own hidden treatment, since {@code BTL-BG-150} is the "both players simultaneously flip...
     * face-up" moment. See {@link SideResult}.
     */
    record SkirmishCardsRevealed(int skirmishIndex, SideResult attacker, SideResult defender)
            implements RedactedEvent {

        /**
         * One side's own revealed cards and frozen final values — see {@code
         * Event.SkirmishCardsRevealed.SideResult}. Explicitly {@code public}: nested inside a
         * record (not an interface), it would otherwise be package-private, and the server's
         * reflection codec — in a different package — could not read its components (a runtime
         * 500 on the first real skirmish resolution). {@code WireManifestTest} now guards this
         * for every wire-reachable record.
         */
        public record SideResult(
                CardId standard, Optional<CardId> reinforcement, boolean reinforcementEligible, boolean majorUsed,
                int finalAttack, int finalHealth) {
        }
    }

    /** {@code GVF-BG-040} (M8.5, Step 7 sub-step c): which side(s) still owe a supporting-unit target choice is public. */
    record SkirmishTargetChoiceAwaited(int skirmishIndex, PSet<BattleSide> awaiting) implements RedactedEvent {
    }

    /**
     * {@code BTL-BG-130}/{@code BTL-BG-230} (M8.5, Step 7 sub-step c): a skirmish's resolution
     * finishing is public. {@code returnedToTechnologyDeck} (M9.5, {@code RuleId.KEY_BG_120}) and
     * {@code triggeredSplash} (M9.7, {@code KEY-BG-140}/{@code KEY-BG-170}) are carried verbatim too
     * — every card involved was already publicly revealed by {@code Event.SkirmishCardsRevealed},
     * so naming which ones return to the deck or trigger splash leaks nothing new.
     */
    record SkirmishResolved(int skirmishIndex, PSet<CardId> returnedToTechnologyDeck, PVector<TriggeredSplash> triggeredSplash)
            implements RedactedEvent {
    }

    /**
     * {@code KEY-BG-050}/{@code KEY-BG-060} (M9.3): a canceled card's identity is public — {@code
     * BTL-BG-150}'s reveal already made every card in the skirmish visible before Cancel resolves.
     */
    record CombatCardCanceled(int skirmishIndex, BattleSide side, CombatCardSlot slot, CardId card)
            implements RedactedEvent {
    }

    /** {@code KEY-BG-050} (M9.3): which side(s) still owe a Cancel replacement standard card is public. */
    record CancelReplacementAwaited(int skirmishIndex, PSet<BattleSide> awaiting) implements RedactedEvent {
    }

    /** {@code KEY-BG-050} (M9.3): a side's own Cancel replacement being fulfilled is public. */
    record CancelReplacementFulfilled(int skirmishIndex, BattleSide side) implements RedactedEvent {
    }

    /** {@code BTL-BG-210} (M9.3): whose end-of-Destroy-Units-step ability triggered a forced casualty is public. */
    record EndOfDestroyUnitsCasualtyAwaited(int skirmishIndex, BattleSide abilityOwner) implements RedactedEvent {
    }

    /** {@code KEY-BG-020} (M9.4): which unit is up for a Cloaking withdrawal decision is public — its identity was already revealed at {@code BTL-BG-150}. */
    record CloakWithdrawalAwaited(int skirmishIndex, BattleSide side, UnitId unit) implements RedactedEvent {
    }

    /** {@code KEY-BG-020} (M9.4): a side's own withdraw-or-stay decision resolving is public. */
    record CloakWithdrawalResolved(int skirmishIndex, BattleSide side) implements RedactedEvent {
    }

    /** {@code KEY-BG-150}/{@code KEY-BG-220} (M9.7): which side destroyed an opposing unit in a skirmish's Destroy Units step is public. */
    record SplashTriggerCredited(int skirmishIndex, BattleSide side) implements RedactedEvent {
    }

    /** {@code BTL-BG-210} (M9.7, Nuke): the extra Step-8 casualty obligation Nuke's own trigger schedules is public. */
    record ExtraCasualtiesScheduled(BattleSide side, int count) implements RedactedEvent {
    }

    /** {@code KEY-BG-190}/{@code KEY-BG-210}/{@code BTL-BG-240} (M9.7, Step 8): a triggered splash entry resolving is public. */
    record SplashCasualtyResolved(TriggeredSplash resolved, boolean returnedToTechnologyDeck) implements RedactedEvent {
    }
}
