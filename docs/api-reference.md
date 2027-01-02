# Rules Engine — API Reference

> **Audience:** client / UI developers building against the engine (directly, or through the
> [server](../../server) that wraps it over HTTP/SSE — see that repo's
> [`docs/api-reference.md`](../../server/docs/api-reference.md) for the network layer).
>
> **What this document is:** the exact, field-by-field contract of everything a client sends to and
> receives from the engine — the `Engine` facade, every `Command` (input) with its typed
> `Rejection`s, every `Event` (delta) and its redacted wire form, the per-player `PlayerView`
> snapshot, the full `GameState` model, and the static `Catalog`. It is a *reference*, not a
> tutorial; for the narrative design see [`architecture.md`](architecture.md) and the rule catalogue
> [`rules.md`](rules.md).
>
> **Scope / status:** the engine implements StarCraft: The Board Game (base game) through
> milestone **M10** (Setup, Planning, Execution incl. Build/Mobilize/Research, full Combat —
> including the M9 combat-card/technology ability & keyword layer: Gain/vs., Cancel,
> Cloaking/Detector, capability/support modifiers, start-of-battle & play-area technologies,
> Splash damage — Regrouping, win conditions, M10.1's building level progression /
> tech-required units, M10.2's Research order, M10.3's module space cap & Air Support
> abilities, and M10.4's special (gold) orders — R&D-module-gated placement, the special Build
> limit bump / one-resource discount, the special Mobilize extra draw / +1 attack, and special
> Research's either/or capability choice) plus M11.1's battle-modifier Event cards (Advanced
> Reconnaissance, Flawless Defense/Attack Plan, Retreat — `EventCardDef.abilities`, `Command.
> UseEventCardStartOfBattleAbility`/`UseRetreatEventCard`) and M11.2's Strategy-card family
> (Aggressive/Defensive/Versatile/Adaptive/Industrial/Progressive/Specialized/Unconventional
> Strategy — `EventCardDef.strategy`/`effects`, the new `EventCardEffect` hierarchy, `REGR-BG-145`'s
> mutual-exclusion discard, `Command.PlayEventCard`'s multi-card `cards` field, `Command.
> UseIndustrialStrategy`/`UseProgressiveStrategy`/`UseSpecializedStrategy`/`DeclineStrategyChoice`/
> `UseAdaptiveStrategy`/`ChooseAdaptiveStrategyCard`) and M11.3's unit-gift Event-card family
> (Scouting Party, Air Support, Invasion Preparation, Reinforcements, Flagship — the new
> `EventCardEffect.GainUnits`/`GainUnitsOrTransports`, `Command.PlayEventCard`'s new `resolutions`
> field and the new `EventCardResolution` hierarchy, `Event.UnitsGrantedByEventCard`/
> `TransportsGrantedByEventCard`) and M11.4's resource/transport/galaxy Event-card family
> (Refinery Bombardement/Sabotage, Materials Shortage, Rich Vein, Emergency Rerouting, Stellar
> Maelstrom, Navigation Error, Surprise Assault — the new `EventCardEffect.DepleteAreas`/
> `GrantsWorkersAndOptionallyUndepletesArea`/`RelocatesOrGrantsTransports`/
> `DestroysTransportsOnChosenRoute`/`SwapsZAxisRouteEndpoints`/`RelocatesUpToNUnitsToAnyPlanet`,
> six new `EventCardResolution` variants, and five new trailing events — `Event
> .AreasDepletedByEventCard`/`WorkersGrantedByEventCard`/`AreaUndepletedByEventCard`/
> `TransportsRelocatedByEventCard`/`NavigationRouteEndpointsSwapped`) and M11.5's purchase Event-card
> family (Base Construction, Brilliant Engineering, Technological Advance, Technological
> Breakthrough — the new `EventCardEffect.GrantsBuildingOrModule`/`GrantsTechnology`, reusing every
> ordinary Build-/Research-order purchase legality check via new package-private `BuildDecider
> .classifyBuildingPurchase`/`classifyModulePurchase`/`ResearchDecider.classifyTechnologyPurchase`
> helpers rather than a second implementation, two new `EventCardResolution` variants
> (`PurchaseBuildingOrModuleChoice`/`PurchaseTechnologyChoice`), and four new trailing events —
> `Event.BuildingGrantedByEventCard`/`ModuleGrantedByEventCard`/`TechnologyGrantedByEventCard`/
> `TechnologyCardMovedToHandByEventCard`, none carrying an `OrderId` since a card-funded purchase is
> never tied to an open Build/Research order), plus the gap-fixes plan's
> Part A/B — `BLD-BG-110`'s area-unit-limit clause on ordinary Build-order unit construction, and
> Special Victory (`WIN-BG-040`/`050`/`060`/`130`, `VictoryKind.SPECIAL`, `Catalog.
> specialVictoryObjectives`), and M11.6's Planning-phase/meta/cross-player/recursive Event-card
> family (Preemptive Action, Unexpected Action, Double Time, Saboteur, Informant, Accelerated
> Progress, Stalling Tactic, The End Draws Near — two new `Frame.PlanningFrame` rosters,
> `pendingPreemptiveActionChoices`/`pendingUnexpectedActionChoices`, and five new commands,
> `Command.UsePreemptiveAction`/`DeclinePreemptiveAction`/`UseUnexpectedAction`/
> `DeclineUnexpectedAction`/`UseDoubleTime`; the reentrant `EventCardDecider.resolveCard` helper
> that every recursive design — Accelerated Progress, Informant, The End Draws Near's "execute
> another card" branch — shares; eight new `EventCardEffect` variants and three new
> `EventCardResolution` variants; nine new events, `Event.PlanningPhaseCloseChoicesOpened`/
> `PreemptiveActionUsed`/`PreemptiveActionDeclined`/`UnexpectedActionUsed`/
> `UnexpectedActionDeclined`/`DoubleTimeUsed`/`EventCardDiscardedBySaboteur`/
> `EventCardShuffledBackIntoDeck`, plus `PlanningPhaseBegan`'s own new roster field). **M11 (Event-
> card effects) is complete — the base game is genuinely feature-complete.** A standalone
> post-M11 fix closed the M9 finding on Terran Combat 17/18's worker-move clause: `Ability
> .MovesWorkerToUnavailablePool` (`KEY-BG-290`), classified at `HookPoint.END_OF_DESTROY_UNITS`
> alongside Scourge/Nuke, and a new trailing event `Event.WorkerMovedToUnavailablePool`. The
> Brood War expansion (`docs/brood-war-plan.md`, BW1…BW14) has begun: **BW1** ("Component data &
> catalog schema") landed the Brood War component library and catalog schema —
> `ComponentAvailability` on every component family, `AreaDef`/`AreaRestriction` replacing
> `PlanetDef`'s old parallel lists, `BuildingDef.unlocksUnits` pluralized, `FactionSheetDef`
> consolidating seven old per-faction/per-race `Catalog` fields, `InstallationDef`, and real Brood
> War unit/planet/building/Faction-Sheet data — with zero behavioral `Decider`/`Command`/`Event`
> change (`Ruleset.broodWar()` still isn't reachable via any real Setup path). §9 below reflects the
> new `Catalog` shape; no other section changed. **BW2** ("Resource tokens & the payment refactor")
> landed the expansion's one wire-contract break: every payment-carrying `Command`/
> `EventCardResolution` field (`BuildWorkers`/`BuildTransport`/`BuildUnit`/`BuildBase`/
> `PurchaseBuildingOrModule`/`PurchaseTechnology`/`UseIndustrialStrategy`/`UseStartOfBattleAbility`,
> `PurchaseBuildingOrModuleChoice`/`PurchaseTechnologyChoice`) changed from a bare
> `Map<ResourceCardId,Integer>` to one `engine.command.Payment(Map<ResourceCardId,Integer> workers,
> Map<ResourceType,Integer> tokens)` record — the raw worker-to-Resource-card assignment plus how
> many mineral/gas resource tokens (`RES-BW-105`) to discard alongside it, each shaving one resource
> of the matching type off the cost before the remainder is paid by `workers`. Every event that used
> to carry a payment's `Map<ResourceCardId,CardPayment>` outcome gained a new trailing
> `Map<ResourceType,Integer> tokensSpent` field alongside it (unchanged position for `TechnologyPurchased`/
> `TechnologyGrantedByEventCard`, inserted just ahead of their own trailing `rng`) — twelve `Event`
> shapes and their `RedactedEvent` mirrors in all: `WorkersBuilt`/`TransportBuilt`/`UnitBuilt`/
> `BaseBuilt`/`BuildingPurchased`/`ModulePurchased`/`TechnologyPurchased`/`IndustrialStrategyUsed`/
> `BattleWideDetectorGranted`/`BuildingGrantedByEventCard`/`ModuleGrantedByEventCard`/
> `TechnologyGrantedByEventCard`. `Player` gained a new trailing `PMap<ResourceType,Integer>
> resourceTokens` field (empty for every base-game player — nothing in the base game ever grants
> one), and a new `Rejection.InsufficientResourceTokens(ResourceType type, RuleId rule)` covers a
> `Payment.tokens()` claim exceeding what `Player.resourceTokens` actually holds. `legalCommands`
> now offers a token-assisted payment alongside the worker-only one for every construction/purchase
> command whenever the acting player holds a useful token — deliberately **not** yet extended to the
> two card-funded-grant `EventCardResolution` choices (`PurchaseBuildingOrModuleChoice`/
> `PurchaseTechnologyChoice`), since no producer of resource tokens exists until BW3/BW9/BW11's
> Leadership/Event cards, making that gap presently unreachable in practice.
>
> **BW3** ("Leadership framework, the Brood War Setup path & 15 Stage I cards") is complete. The
> Leadership framework: `engine.state.LeadershipCardId` + `engine.catalog.LeadershipCardDef`/
> `LeadershipCardEffect` (a new per-faction, sealed-hierarchy catalog family mirroring
> `EventCardDef`/`EventCardEffect`, all 42 real cards transcribed), `Player` gains
> `PSet<LeadershipCardId> chosenLeadershipCards`/
> `leadershipCardsInPlayArea`, and a new `engine.state.PendingLeadershipChoice` (stored-and-redacted
> simultaneous secret choice, Decision D3) sits on a new trailing `Optional<PendingLeadershipChoice>`
> field on both `Frame.SetupFrame` and `Frame.RegroupingFrame`. `Command.ChooseLeadershipCard(player,
> card, resolution)` is the one command driving it — `resolution` (`Optional<engine.state
> .LeadershipCardResolution>`, a second sealed hierarchy living in `engine.state` rather than
> `engine.command` since it must outlive the committing player's own command until the roster
> reveals) carries the extra choice a card whose effect needs one requires: `SelectsStartingPlanetsAndReassignsFirstPlayer`
> (Emperor Arcturus I, F15, both fields optional) or `GrantsResourceTokensChoice` (Storage
> Facilities' mandatory game-start grant). Three new events drive the mechanism —
> `Event.LeadershipChoiceOpened(stage, awaiting)`, `LeadershipCardCommitted(player, card,
> resolution)` (both `card` and `resolution` hidden from every other viewer until reveal), and
> `LeadershipCardsRevealed(stage, chosen, keptInPlayArea)` — inserted into Setup as a new step,
> `SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS` (`SET-BW-075`, between `ASSEMBLE_EVENT_DECK` and
> `DRAW_PLANETS`, Brood War only), and into Regrouping as `RegroupingStep.CHOOSE_LEADERSHIP_CARDS`
> (`REGR-BW-107`, a new Step 5 between Retrieve Workers and Gain Conquest Points, skipped once
> already chosen for the reached stage). `WIN-BW-045` gates Special Victory (and, for Aldaris,
> `WIN-BG-110`/`120`'s own override) on holding the chosen SV-trait Leadership card.
>
> Decision D11 (off-board units): `Unit`'s shape changed from `(id, planet, areaIndex)` to `(id,
> location: engine.state.UnitLocation)`, a new sealed type — `InArea(planet, areaIndex)` (the old
> shape, a 3-arg convenience constructor on `Unit` still accepts it directly) or
> `HeldOnLeadershipCard(card)`. Decision D12 (order-reveal reactions): `Frame.ExecutionFrame` gains
> a trailing `PSet<PlayerId> pendingOrderRevealReactions`, opened by a new
> `Event.OrderRevealReactionsOpened(pending)` immediately after `Event.OrderRevealed` whenever a
> revealed Mobilize order gives some other seated player a live reaction (Conclave Fleet, or, BW9.14,
> Maelstrom); `Command.DeclineOrderRevealReaction(player)` drains it (`Event
> .OrderRevealReactionDeclined`), and `Command.ExecuteOrder`/`TakeEventCardOption` both refuse
> `Rejection.OrderRevealReactionPending` while it's non-empty. BW9.14 also gives `Frame.ExecutionFrame`
> a second trailing `PSet<PlayerId> maelstromBlockers` — see that milestone's own status paragraph.
>
> 15 of the 18 Stage I cards are implemented as of BW3 (the other three — The Overmind, Warp Gate,
> The Sons Of Korhal — waited on BW4's installations and BW5's Special Order Pool; BW4.4 below
> closes out the first two, leaving only The Sons Of Korhal deferred). The six Special-Victory-
> trait cards and the two permanent-resource cards (Endless Hunger, Orbital Platform — granted
> capacity read through a widened `ResourcePaymentQuery`/`WinQuery`, `ResourceCardId
> .PermanentResourceId`'s index space extended past `Catalog.permanentResources()`'s fixed two) need
> no new commands. Three Setup-flow cards needed real `SetupDecider` integration: Forward Planning
> (`LeadershipCardEffect.GrantsSecondStartingBaseOnePerPlanet` — a friendly holder's `Command
> .PlacePlanet` re-offers `Event.BaseDecisionPending` on every planet he places, and `Command
> .DeclineBasePlacement` is refused outright with a new `Rejection.ForwardPlanningBaseIsMandatory`);
> Glimpse The Future (`ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute` — its
> holder may submit `Command.PlaceZAxisRoute` on any other player's behalf, though `Event
> .ZAxisRouteCreated`'s own owner field always names the real nominal placer; `Event
> .StartingForcesPlaced`'s `transport`/`route` pair widened to a `Map<TransportId, RouteId>
> transports` field — one entry for an ordinary player, one per route connected to the holder's own
> base planet for him); and Emperor Arcturus I (`SelectsOwnStartingPlanetsAndMayReassignFirstPlayer`,
> resolved eagerly within the same `ChooseLeadershipCard` command that closes the Stage I roster —
> a hand-picked-planets choice reuses `Event.PlanetsDrawn` verbatim for just that one player, and
> `SetupDecider.drawPlanets` (run later in the same cascade) excludes his two planets from its own
> shuffle pool and skips him in the deal; a first-player reassignment emits a new `Event
> .FirstPlayerReassigned(player)`). Two cards needed a genuinely new recurring-choice mechanism —
> `Frame.RegroupingFrame` gained two more trailing `PSet<PlayerId>` rosters,
> `pendingResourceTokenChoices`/`pendingUndepleteChoices`, gating the automatic Steps 1–7/Step 10
> cascade the same way `pendingStrategyChoices` already does (`Event.RegroupingPhaseBegan` gained a
> second trailing `PVector<PlayerId> pendingResourceTokenChoices` field alongside its existing
> `pendingStrategyChoices`) — Storage Facilities (`GrantsResourceTokensAtGameStartAndEachRegroupingPhase`:
> `Command.ChooseRegroupingResourceTokens(player, tokens)` claims the recurring grant, capped at
> `min(Player.workerPool.available, maxPerRegroupingPhase)`; both timings share `Event
> .ResourceTokensGranted(player, tokens)`) and Riches Of Aiur
> (`UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion`: a new
> `Event.UndepleteChoiceOpened(pending)` fires the instant Regrouping Step 9 opens; `Command
> .UndepleteResourceCards(player, cards)` (`cards` may be empty, the printed "you may" declined)
> resolves it via `Event.ResourceCardsUndepletedByLeadershipCard`; the card's own immunity clause is
> a read-site gate in `EventCardEffect.DepleteAreas`'s resolution, refusing an opponent's `Command
> .PlayEventCard` from naming an area the holder currently owns). The two off-board (D11) cards —
> Covert Operations (`HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard`) and Conclave Fleet
> (`HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal`, D12's first real consumer) — mint or move
> units via three more new commands: `Command.MoveUnitsFromLeadershipCard(player, order, units,
> areaIndex)` (Covert Operations, during the holder's own open `Frame.MobilizeFrame`, folding into
> `movedThisOrder` exactly like `MoveUnit`); `Command.UseConclaveFleetReaction(player, units, planet,
> areaIndex)` (the "use" counterpart to `DeclineOrderRevealReaction`, legal only into an area holding
> one of the holder's own bases); and `Command.BuildUnitOntoLeadershipCard(player, order, unit, card,
> payment, useSpecialDiscount)` (both cards' own "build a unit, place it on this card instead"
> clause — `Command.BuildUnit` with `areaIndex` replaced by `card`, deliberately excluding the tech-
> required-unit destroy-cost path). Covert Operations' mandatory initial "place 3 Ghosts on this
> card" mints them via a new `Event.UnitsMintedOnLeadershipCard(player, card, units)`; both move
> commands share `Event.UnitsMovedFromLeadershipCard(player, card, units, planet, areaIndex)`; the
> build-redirect emits `Event.UnitBuiltOntoLeadershipCard`, mirroring `Event.UnitBuilt`'s own
> payment/discount/token fields minus the planet/area a card-held unit doesn't have. A new
> `engine.query.UnitLocationQuery.unitsHeldOnCard` is the one place any of this reads what's
> currently on a card.
>
> **BW4** ("The Brood War board: unit-limit areas & installations") is complete. `UNIT-BW-015`/`017`
> (ground/flying area restriction) is enforced at every unit-minting/-moving entry point via a new
> `engine.query.AreaRestrictionQuery` (`permitsUnit`/`permitsBaseOrInstallation`) —
> `MoveUnit`/`TransportUnit`/`UseRecall`/`LiftBase` (`MobilizeDecider`), `BuildUnit`/`BuildBase`
> (`BuildDecider`), `PlaceStartingForces`/`PlaceBase` (`SetupDecider`), retreat/withdrawal
> destinations (`BattleOutcomeDecider`/`BattleAbilityDecider`), and Event-card unit gifts
> (`EventCardDecider.grantUnits`) — each
> refusing with a new `Rejection.AreaRestrictsUnitType`/`AreaRestrictsBaseOrInstallation`. A new
> `Installation` state entity (`id, planet, areaIndex`, mirroring `Base`) lives on a new
> `GameState.installations` map (§8.1/§8.3); `INST-BW-010`'s one-base-or-one-installation-per-area
> cap is `ConstructionQuery.hasBaseOrInstallationInArea`. F8's audit widened every "controls an
> area"/"enemy present" query to recognize an installation alongside a base —
> `ConstructionQuery.isEnemyArea`/`otherControllerInArea`,
> `RegroupingQuery.hasFriendlyPresenceInArea`/`isEmptyArea` — while deliberately keeping
> `RegroupingQuery.hasFriendlyBaseOnPlanet` (Resource-card gain/loss) and `WinQuery.isEliminated`
> (`WIN-BG-090`) base-only, per `INST-BW-020`'s "doesn't function as a base." `REGR-BW-025` destroys
> an installation at Regrouping Step 1 exactly like `REGR-BG-020` destroys a base (new
> `Event.InstallationDestroyed`).
>
> BW4.4 authored the milestone's last two Stage I Leadership cards, both installation-placing: The
> Overmind (`LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay`
> — a new `Event.InstallationDecisionPending`/`Frame.SetupFrame.pendingInstallationDecision` pauses
> Setup's `PLACE_STARTING_FORCES` step until `Command.PlaceInstallation(player, planet, areaIndex)`
> resolves it (`Event.InstallationPlaced`); while the token stays on the board, its holder gains 1
> conquest point in each Gain Conquest Points step) and Warp Gate (`PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd` —
> the same post-starting-forces placement, plus a new
> `Frame.RegroupingFrame.pendingWarpGateRelocationChoices` roster opened alongside
> `pendingUndepleteChoices` the instant Step 9 opens, resolved by `Command.UseWarpGateRelocation
> (player, units, planet, areaIndex)`/`DeclineWarpGateRelocation(player)` — an ordinary on-board
> relocation for whatever units currently share the installation's own area, unlike Covert
> Operations/Conclave Fleet's own D11 off-board card holding). Every one of the 18 Stage I
> Leadership cards is now authored except The Sons Of Korhal (BW5). Two new `InstallationDefId`
> catalog entries (`OVERMIND_TOKEN`/`WARP_GATE_TOKEN`, one-per-card, §9.1/§9.2;
> `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 38→39).
>
> **BW5.1/BW5.2** ("Special orders reworked: the pool & its execution-time gate") landed the Special
> Order Pool, replacing `SPO-BG-020`'s R&D-module placement gate under Brood War (`SPO-BW-025`) with
> a pool the active player draws down at execution time instead (`SPO-BW-035`/`SPO-BW-037`,
> `EXEC-BW-055`, `REGR-BW-105`). `Player` gained a new trailing `PMap<OrderType,Integer>
> specialOrderPool` (§8.3); `PlaceOrder`'s per-type supply check now also counts pooled tokens under
> Brood War (§3.2). A new `engine.query.SpecialOrderQuery` centralizes every fact this needs —
> `poolSize`/`poolCapacity`, `controlsStrategicAreaOn` (`AreaDef.strategic`, BW1), and D6's
> `executesAsSpecial` (a genuinely gold order, or any order — gold or not — executed on a planet
> where its owner controls a strategic area); every `SPO-BG-050`…`110` capability call site now reads
> `executesAsSpecial` instead of the raw `OrderId.special` flag. `ExecuteOrder` gained the
> `EXEC-BW-055` gate ahead of every existing branch (new `Rejection.SpecialOrderPoolExhausted`, §4);
> `Event.OrderReturned` gained a trailing `boolean toSpecialOrderPool` (§5.2, a 2-arg convenience
> overload keeps every non-pooling call site unchanged); Regrouping Step 4 gained a sibling fold, new
> `Event.SpecialOrdersRetrievedFromPool` (§5.6). See §3.10 for the full picture.
>
> **BW5.3** ("D13's Star order & The Sons Of Korhal") gave Mengsk's `OrderType.STAR` its first real
> behavior, closing the Stage I Leadership set (all 18 cards now authored). Finding G1 (a real,
> currently-reachable gap, not new scope): `PlanningDecider.placementLegality` now refuses placing a
> Star order at all (new `Rejection.NoStarOrderTokenGranted`) unless the player's own kept-in-play-
> area Leadership cards grant it — `FactionSheetDef.specialOrderTokenCounts`'s `STAR` entry of `1`
> was always a printed-component fact ("this token exists in the box for Mengsk"), not "this player
> currently has access to it," so before this fix any Mengsk player could place (and silently no-op
> execute) a Star order regardless of which Stage I card he'd actually chosen. `ExecuteOrder` gained
> two trailing fields, both meaningful only for a Star order and no-op otherwise: `Optional<OrderType>
> starEffectiveType` (mandatory for a Star order — which of `BUILD`/`MOBILIZE`/`RESEARCH` it resolves
> as this execution, refused via new `Rejection.StarOrderTypeChoiceRequired` if absent) and `boolean
> starTreatAsSpecial` (an independent execution-time choice of whether to additionally treat it as
> special, orthogonal to `OrderId.special` itself — always `false` for a Star order, since no
> physical gold Star token exists, so this never touches `EXEC-BW-055`'s pool bookkeeping at all).
> Once `starEffectiveType` is chosen, dispatch reuses the exact same `BuildingStarted`/
> `MobilizationStarted`/`ResearchStarted` branches an ordinary order of that type would hit. When
> `starTreatAsSpecial` is set, a new leading `Event.StarOrderTreatedAsSpecial(order)` fires first,
> folding `true` onto a new trailing `boolean starTreatedAsSpecial` field on `Frame.ExecutionFrame`
> (§8.3) — found by `SpecialOrderQuery.executesAsSpecial`'s new third disjunct via a plain stack
> scan, so it stays correct however deep a frame the Star order's own effective type ends up pushing
> (a Star-as-Mobilize order's own `Frame.BattleFrame` included), with no change needed to
> `executesAsSpecial`'s seven existing capability call sites. The Sons Of Korhal's own catalog entry
> gained a new marker `LeadershipCardEffect.GrantsStarOrderToken` (§9.2) — its only job is
> participating in `LeadershipCardOfferingQuery.isOffered`'s "is this card's mechanic authored yet"
> gate; the actual grant is `Player.leadershipCardsInPlayArea` membership itself, read by a new
> `LeadershipChoiceQuery.hasStarOrderTokenGranted` at the placement gate above.
> `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 39→40 (the new `LeadershipCardEffect` variant).
>
> **BW5.4** widened `legalCommands`' `ExecuteOrder` enumeration (§3.3) for a revealed `OrderType
> .STAR` order: instead of the single two-arg candidate every other order type gets, it now tries
> the cross product of `starEffectiveType ∈ {BUILD, MOBILIZE, RESEARCH}` × `starTreatAsSpecial ∈
> {false, true}` (six candidates) through `Decider.decide`, offering only the ones actually
> accepted — the same brute-force-and-filter style every other enumerator in
> `LegalCommandGenerator` already uses. No `Command`/`Event`/`Rejection` shape changed; this closed
> the one piece of BW5.3's own contract that wasn't yet reachable through `legalCommands`.
>
> **BW6** ("The Defend order & guard tokens") is complete. Five new commands cover the Defend
> order's own Planning-Phase resolution, none of them an ordinary order placement:
> `Command.UseDefendOrder(player, planet, areaIndex)` resolves the one-per-Planning-Phase Defend
> token immediately into a genuinely friendly area (`Rejection.NoDefendOrderTokenAvailable` under
> the base game or any faction with no printed token; `DefendOrderAlreadyUsedThisPhase`;
> `GuardTokenComponentLimitExceeded` against the shared 12-token box supply) — pushing a new `Frame
> .DefendFrame` directly above the open `Frame.PlanningFrame` *without* advancing its `pending`
> schedule (Decision D7's own "spends a placement turn but is never an `Order` entity": the acting
> player stays at `pending.get(0)` for the whole sequence, resuming exactly where `Command
> .PlaceOrder`'s own turn-advance tail would). `Command.MoveUnitForDefend(player, unit)`/
> `TransportUnitForDefend(player, unit, route)` are the Defend order's own narrower Move Units
> sibling (F6) — no destination parameter, since every move lands in exactly the chosen area, never
> any other area of the planet — reusing the exact legality `Command.MoveUnit`/`TransportUnit`
> already enforce (`MobilizeDecider.decideDestination`, now parameterized over a plain `planet`/
> `movedThisOrder` pair instead of a concrete `Frame.MobilizeFrame`, so both frame shapes share one
> implementation). `Command.PassDefendMoveUnits(player)` closes the sub-step: mints a new
> `GuardToken`/`GuardTokenId` (mirroring `Base`/`BaseId`'s own shape) in the chosen area, pops the
> `Frame.DefendFrame`, marks a new `Frame.PlanningFrame.usedDefendOrderThisPhase` roster, and only
> then runs the shared turn-advance-or-phase-end tail (`PlanningDecider.planningTurnTail`, extracted
> from `Command.PlaceOrder`'s own last-placement-this-round case so both share it). A sixth command,
> `Command.UseGuardToken(player, order, token)`, is a new Step-2 start-of-battle option
> (`BTL-BW-035`/`DEF-BW-060`) alongside `UseStartOfBattleAbility`/`UseEventCardStartOfBattleAbility`:
> the contested area's defender may discard his own guard token there for a fixed `+2` health bonus.
> **Corrected post-launch** (gap-fix, see `docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md`):
> the paragraph as originally written here claimed the bonus rode `Frame.BattleFrame.battleWideBonus`
> and that `BTL-BG-030`'s shared one-Step-2-action-per-side cap made `DEF-BW-060`'s "may not combine
> with any other health-bonus ability" hold with no extra check — both wrong, since a guard token is
> not actually one of `BTL-BG-030`'s shared-slot abilities at all (it neither requires `awaiting` to
> name the defender nor consumes it). The bonus now installs onto its own dedicated `Frame
> .BattleFrame.guardTokenHealthBonus: PSet<BattleSide>` field, deliberately kept disjoint from
> `battleWideBonus` so an attack-only shared-slot grant (Raynor, Flawless Attack Plan) can still
> combine with it additively, while `DEF-BW-060`'s no-combine rule is enforced by an explicit check
> (`Rejection.HealthBonusAlreadyGranted`) against both fields together. Health bonuses that
> only show in the skirmish (a Combat card, a hero) don't add to it either: the higher one counts. `DEF-BW-070`'s own
> loss-of-control cleanup rides Regrouping Step 1 (`RegroupingDecider.destroyBasesAndTransports`,
> now also emitting `Event.GuardTokenDiscarded` for a token whose area still holds an enemy unit
> once this round's battles have settled), the same trigger and timing `REGR-BG-020`/`REGR-BW-025`
> already use for an unguarded base/installation — an adopted-interpretation note in `rules.md`
> records the choice. `GameState` gained one new entity map, `guardTokens: Map<GuardTokenId,
> GuardToken>` (§8.2); `Catalog` gained `guardTokenComponentLimit: int` (the printed 12) and
> `FactionSheetDef` gained `defendOrderTokenCount: int` (§9) — `CatalogExporter
> .CATALOG_SCHEMA_VERSION` bumped 40→41. Four new events (`DefendOrderBegan`, `GuardTokenPlaced`,
> `GuardTokenDiscardedForHealthBonus`, `GuardTokenDiscarded`) and their `RedactedEvent` counterparts
> are all fully public — a Defend order's token is placed face-up (`DEF-BW-010`) and a guard token
> sits openly on the board, so none of the four carry any owner-only field.
>
> **BW7.1 — the Defensive module.** The first of Brood War's three new module types (`MOD-BW-110`),
> and the schema work every one of the three needs: `ModuleDef` gained an `availability:
> ComponentAvailability` field (now implementing `HasAvailability`, mirroring `BuildingDef`/
> `UnitDef`), and `BuildDecider.classifyModulePurchase` now checks `CatalogAvailabilityQuery
> .isReachable` the same way `classifyBuildingPurchase` already did — a base-game ruleset game can
> never build any of the nine new `(race, DEFENSIVE|ASSIST|OFFENSIVE)` catalog entries this
> milestone adds (`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 41→42). `Command
> .UseDefensiveModule(player, order, unitA, unitB)` (`MOD-BW-120`/`BTL-BW-065`) is a new Step-5
> option, legal only for the battle's own defender, only while genuinely defending, while a built
> Defensive module hasn't yet been spent this battle (`Frame.BattleFrame.defensiveModuleUsed`, a
> new boolean field — the module's own `componentCount == 1` means "owns it" and "owns exactly
> one" are the same fact, so no count is needed): it switches two of the defender's own non-Assist
> units, each currently front-line or supporting in a *different* skirmish, into each other's
> position. A unit switched into a front-line is refused unless that skirmish's own opposing
> front-line unit has the printed capability to target it (`CombatValueRules.canTarget`, reused
> verbatim). `Event.DefensiveModuleUnitsSwapped` carries both units' full before-state (skirmish
> index and front-line/support role) so `Applier` only ever installs positions `decide` already
> located — no target-eligibility or role lookup of its own — and so a client can redraw both
> skirmishes' rosters directly from the event. Fully public, like an ordinary support assignment.
> The Assist and Offensive modules (`MOD-BW-130`/`140`, `MOB-BW-135`) are covered below, BW7.2/BW7.3's own work.
>
> **BW7.2 — the Assist module.** `MOD-BW-130`'s two clauses, both read through a new shared query,
> `ConstructionQuery.assistModuleDiscount`/`effectiveUnitCountInArea`/
> `effectiveOwnUnitCountInAreaExcluding` — no `Command`/`Rejection` shape changed for this
> milestone, only which raw count every existing area-unit-limit check compares against a printed
> limit. The static clause (one already-*present* Assist unit never counts toward an area's own
> unit limit) is unconditional and reaches every site that reads it: `BuildDecider` (`BLD-BG-110`),
> `MobilizeDecider.decideDestination`'s ordinary branch and `decideUseRecall` (`UNIT-BG-010`),
> `EventCardDecider`'s unit-gift and Surprise-Assault-relocate resolvers, `LeadershipDecider
> .areaUnitLimitRejection` (off-board-card returns), and `BattleOutcomeDecider`'s Retreat/
> `WithdrawCloakedUnit` and `BattleAbilityDecider`'s `UseRetreatEventCard` destination checks, plus
> `BattleOutcomeDecider.requiredRetreatCount`'s own `ATTACKER_WINS` excess
> calculation. The narrower attacking clause — a single *arriving* Assist unit also exempted from
> `MOB-BG-090`'s attacker allowance, but only once per Mobilize order — lives entirely in
> `MobilizeDecider.decideDestination`'s own enemy-area branch: a new `Frame.MobilizeFrame
> .assistModuleUsedThisOrder` boolean (5th field; 2-/3-arg convenience constructors still default it
> `false`) tracks the spend, folded from a new trailing `Event.UnitMoved.usedAssistModuleForAttack`
> field (4th field; the 3-arg convenience constructor defaults it `false`, mirroring `Skirmish
> .CardPlacement.faceUp`'s own precedent) — the event *is* the used-fact, so `MobilizeApplier
> .applyUnitMoved` only ever folds what `decide` already judged. Fully public, passed through
> verbatim by both `RedactedEvent.UnitMoved` and `EventRedactor`. `DefendDecider`'s two calls into
> `decideDestination` always pass `assistModuleUsedThisOrder = false` — `DEF-BW-020` confines a
> Defend order's destination to a friendly area, so the attacking-clause branch is structurally
> unreachable there, the same reasoning `MOD-BG-070`'s Limited Orbital Defense check already gets.
>
> **BW7.3 — the Offensive module, closing out BW7.** `Command.TransportUnit` gained a trailing
> `useOffensiveModule: boolean` field (6th field; the 5-arg convenience constructor defaults it
> `false`) — legal only when the mover owns an Offensive module (`ConstructionQuery
> .offensiveModuleOwned`, else `Rejection.ModuleNotOwned(OFFENSIVE, MOD_BW_140)`, checked regardless
> of the destination). Whenever `destAreaIndex` genuinely contains an enemy base (`ConstructionQuery
> .hasEnemyBaseInArea` — the printed trigger, independent of whether the base's owner actually built
> Air Support), the flag unconditionally skips `MOD-BG-060`'s Limited Orbital Defense check and names
> the specific fungible transport used (`ConstructionQuery.ownTransportOnRoute`, a deterministic
> lowest-index pick among several of the mover's own transports on the same route — never a player
> choice, since nothing distinguishes them) for mandatory destruction; a destination with no enemy
> base leaves the flag inert (nothing there could have blocked the move, so nothing is named). The
> named transport rides `Event.UnitMoved`'s new trailing `offensiveModuleTransportUsed:
> Optional<TransportId>` field (5th field; the existing 3-/4-arg convenience constructors both
> default it empty), folded by `MobilizeApplier.applyUnitMoved` onto a new `Frame.MobilizeFrame
> .offensiveModuleTransportsUsedThisOrder: PSet<TransportId>` (6th field; the 2-/3-arg convenience
> constructors default it empty) — a set, not a count, so reusing the same physical transport twice
> in one order still only destroys it once. `Command.PassMobilizeStep` emits one `Event
> .TransportDestroyed` per accumulated transport ahead of its own `OrderReturned`/battle-init
> events — a mandatory, order-scoped consequence of the whole maneuver (`MOB-BW-135`), not of each
> individual `TransportUnit`. Both fields are fully public, passed through verbatim by
> `RedactedEvent.UnitMoved`/`EventRedactor`. No new `Command`/`Rejection` shape beyond the two field
> additions above and the reused `Rejection.ModuleNotOwned`. **BW7 is complete: all three new module
> types (`MOD-BW-110`…`140`) have a real, tested effect.**
>
> **BW8.1/BW8.2 — Cloaking closed the loop; Sacrifice landed.** BW8.1 added no new shape at all: the
> existing `UnitDef.abilities`/`SkirmishResolutionDecider.activeAbilitiesFor` pooling already reached
> `KEY-BW-250` Cloaking with no card in play, so it was a proof, not a change. BW8.2 (`KEY-BW-280`
> Sacrifice) adds one new `Ability` variant, `Sacrifice()` (also `Ability.Innate`) — no new
> `Command`/`Event`/`Rejection`/`PlayerView` field, since it reuses the existing `Event.UnitDestroyed`
> and resolves inline in `SkirmishPipeline`'s `END_OF_DESTROY_UNITS` stage alongside `Scourge`.
> Zerg Infested Terran carries it on its own `units()` entry; Zerg Scourge gets Brood War's second
> `broodWarUnitOverlays()` entry (Protoss Archon was the first), resolved by the new
> `engine.query.UnitDefQuery.of(catalog, broodWar, id)` — wired into exactly one call site for now
> (`innateAbilitiesFor`'s ability pooling), not yet swept across every `catalog.units().get(...)`
> read (Protoss Archon's own stat overlay stays unconsumed elsewhere until BW9.17's own full sweep).
> New `Ability` variant + two catalog entries changing shape bumped
> `CatalogExporter.CATALOG_SCHEMA_VERSION` 42→43.
>
> **BW8.3 — Collateral Damage.** `KEY-BW-240` adds one new card-granted `Ability` variant,
> `GrantsCollateralDamage()` (never `Innate` — Decision D4, no printed unit carries it), plus one
> new pending-decision facet (`PendingBattleDecision.SkirmishResolution.awaitingCollateralDamageChoice:
> Optional<BattleSide>`, kept separate from `awaitingEndOfDestroyChoice` since Spawn Broodling's
> opponent-chooses shape and Collateral Damage's own-side-chooses shape have genuinely different
> deciding players), one new `Command` (`ChooseCollateralDamageTarget(player, order, skirmishIndex,
> choice: CollateralDamageChoice)`, `engine.command.CollateralDamageChoice` a new three-variant
> sealed type — `DestroyBase`/`DestroyInstallation`/`DestroyAllWorkers`, no fields on any variant
> since an area holds at most one enemy base and one enemy installation and names exactly one
> Resource card), two new `Rejection`s (`NoCollateralDamageChoicePending`,
> `CollateralDamageChoiceNotEligible`), and two new `Event`s: `CollateralDamageChoiceAwaited(order,
> skirmishIndex, side)` (the pause) and `WorkersDestroyedOnResourceCard(player, card)` (the "destroy
> all enemy workers" branch — removes the named player's own `WorkerPool.working()` entry for
> `card` outright, mirroring `RuleId.REGR_BG_060`'s `ResourceCardLost` worker-removal shape but
> without touching the card's own ownership). The other two choices reuse the existing
> `Event.BaseDestroyed`/`InstallationDestroyed`. All new events/rejections are fully public,
> passed through by `RedactedEvent`/`EventRedactor` verbatim. Two new `engine.query.ConstructionQuery`
> reads, `enemyBaseInArea`/`enemyInstallationInArea` (`Optional<Base>`/`Optional<Installation>`),
> resolve the concrete target for each of the first two choices. No `Catalog`/`CatalogExporter`
> schema change: no real card wires `GrantsCollateralDamage` in yet (BW9's own job).
>
> **BW8.4 — Mind Control.** `KEY-BW-260` is the milestone's one state-invariant change (Decision
> D5): `Unit` gains a trailing `Optional<PlayerId> mindControlledBy` field (empty for every
> ordinary unit; both existing constructors keep defaulting it to empty, so no other call site
> needed a change), plus a `withLocation` wither that carries it over verbatim across a relocation.
> A new `engine.query.UnitQuery.controllerOf(Unit)` (`mindControlledBy` if present, else
> `id().owner()`) is now the one read every control-flavored rule uses instead of `id().owner()`
> directly — every "is this the player's own unit" check in the ruleset, engine-wide:
> `ConstructionQuery`/`RegroupingQuery`'s area-control reads, `OrderPlacementQuery.hasFriendlyUnit`
> (`PLAN-BG-040`), `WinQuery.isEliminated`, `BattleQuery.unitsInContestedArea` (the read that
> actually makes a mind-controlled unit fight for its new side), `MobilizeDecider`/`DefendDecider`'s
> move/transport ownership gates, `LeadershipDecider`'s Warp Gate relocation gate and
> `LeadershipChoiceQuery`'s own upstream roster-eligibility precomputation for it,
> `EventCardDecider`'s Event-card unit relocation, `BuildDecider`'s tech-required-unit destroy-cost,
> `Decider.decideDestroyUnit` (`UNIT-BG-070` voluntary destruction — the printed rule's own *sole
> stated way* to free Mind Control capacity, "it may voluntarily destroy units under its control"),
> and the whole in-battle skirmish-arrangement layer: `SkirmishArrangementDecider`'s front-line
> pairing (`checkUnpaired`), support assignment, and Defensive Module swap eligibility (`MOD-BW-120`),
> `SkirmishResolutionDecider.ownSupportingUnits` (the shared read every `GainCondition
> .OwnSupportingUnitPresent`/Parasite-face-up/Spawn-Broodling-candidate check funnels through), and
> `BattleAbilityDecider`'s Consume destroy-cost gate. `LegalCommandGenerator` — the `legalCommands`
> brute-force enumerator — mirrors ten of these gates one-for-one and switched alongside them, so
> `legalCommands` and `decide` stay in agreement per this project's own "every offered command is
> accepted and every accepted command was offered" property. The two exceptions the printed rules
> themselves carve out stayed on `id().owner()`: `ComponentLimitQuery.unitsInPlay`'s
> physical-component count (a new `mindControlledUnitsInPlay(state, controller)` sibling, plus the
> printed `MIND_CONTROL_TOKEN_LIMIT = 2` cap, count the *controller's* side of the same fact), and
> the Combat-deck draw below. One new card-granted `Ability` variant, `MindControlsOpponentFrontLine()`
> (never `Innate` — no printed unit carries it), classified at `HookPoint.END_OF_DESTROY_UNITS`
> alongside `Sacrifice`/`GrantsCollateralDamage`; unlike Collateral Damage's own "if not destroyed"
> gate on the *caster's* front line, Mind Control's printed text names no such condition — it
> fizzles silently (no event) only if the *opposing* front-line unit is already destroyed this same
> call, if the ability owner already controls `MIND_CONTROL_TOKEN_LIMIT` mind-controlled units, or
> if the opposing front-line unit is a hero (`HERO-BW-070`, asserted via a new
> `UnitQuery.isHero(Unit)` that is unconditionally `false` until BW10 gives `Unit` a hero marker —
> no player-facing effect changes here, just a named seam for BW10 to fill in). One new `Event`:
> `UnitMindControlled(UnitId unit, PlayerId newController)`, fully public (`RedactedEvent
> .UnitMindControlled` passes both fields through verbatim — stealing a plastic figure is a physical,
> public act) — `Applier` sets `Unit.mindControlledBy` to `newController`, leaving `location`
> untouched. No new `Command`/`Rejection`. `KEY-BW-260`'s own printed exception — "in battle a
> mind-controlled unit uses the top card of its **original** owner's Combat deck" — is a narrow
> change inside `Command.PlaceCombatCardFromDeck`'s existing decider: when the placing side's own
> front-line unit is mind-controlled, the deck actually drawn from (and redealt into) belongs to
> that unit's `id().owner()`, not the issuing `player()`; the issuing player is still the one whose
> turn it is to act, so `Event.CombatCardPlacedFromDeck.player()` now names *the deck owner* — the
> one player whose `combatCardDrawPile`/`discardPile` this event's own `Applier` fold updates —
> which in every other (non-mind-controlled) case is still the same player who issued the command,
> so no existing behavior changes. No `Catalog`/`CatalogExporter` schema change: no real card wires
> `MindControlsOpponentFrontLine` in yet (BW9's own job).
>
> **BW8.5 — Recharge.** `KEY-BW-270` adds one new play-area-only `Ability` variant,
> `GrantsRecharge(cardType: CombatCardSlot)` (never `Innate`, like Collateral Damage/Mind Control —
> no printed unit carries it). Unlike every other BW8 keyword, the printed "may instead return it to
> his hand" is a genuine player choice, not automatic: Recharge is usable only once per Action
> Phase, so recharging one card forecloses recharging a possibly more valuable one discarded later
> the same phase. So the mechanism is a real pause, mirroring `WithdrawCloakedUnit`/
> `DeclineCloakWithdrawal`'s own accept/decline shape rather than Collateral Damage/Mind Control's
> inline resolution: three new `Event`s — `RechargeChoiceAwaited(order, skirmishIndex, side, slot,
> card, grantingTechnology)` (the pause, found by the new `engine.query.BattleQuery
> .activeRechargeGrant`), `RechargeChoiceResolved(order, skirmishIndex, side)` (a bare event means
> declined), and `CardRecharged(order,
> skirmishIndex, side, slot, card, grantingTechnology)` (accepted — `Applier` removes `card` from the
> skirmish's own `Skirmish.CardPlacement` before `Event.SkirmishResolved` ever fires, so that event's
> own discard fold never sees it, adds it to hand, and marks `grantingTechnology`'s depletion token).
> Two new `Command`s, `UseRecharge`/`DeclineRecharge(player, order, skirmishIndex)`, and one new
> `Rejection`, `NoRechargeChoicePending` (`NotYourTurn` covers the wrong-player case, reused from
> Collateral Damage's own precedent). New pending facet, `PendingBattleDecision.SkirmishResolution
> .awaitingRechargeChoice: Optional<BattleSide>`, checked one side at a time strictly after
> `awaitingCollateralDamageChoice`/`awaitingEndOfDestroyChoice` settle. `Frame.ExecutionFrame` gains
> a new trailing field, `PSet<CardId> rechargeDepletedThisPhase` — the play-area Technology cards
> that have already recharged a card once this Action (Execution) Phase. This field is **not**
> reset by either existing producer that reconstructs the frame for an unrelated reason (a fresh
> order reveal, a turn advancing to the next player) — both now thread it through verbatim via a new
> `withRechargeDepletedThisPhase` wither, the same "must preserve across an unrelated reconstruction"
> trap `Unit.mindControlledBy` hit at its own relocation call sites (BW8.4); it only actually starts
> empty when `Event.ExecutionPhaseBegan` mints a brand-new frame for the next round — and, since
> declining spends no depletion token, a decline leaves the grant available for a later discard the
> same phase. No `Catalog`/`CatalogExporter` schema change: no real card wires `GrantsRecharge` in
> yet (BW9's own job).
>
> **BW8.6 — supporting `Ability` infrastructure for BW9/BW10 (F12, F13).** Cites no rule ID of its
> own (BW9/BW10's own cards will, once authored) — this sub-milestone proves two mechanisms against
> synthetic catalog fixtures only. **F13**: `Ability.ForcesOpponentToDestroyMatchingUnit(UnitPredicate
> predicate)` (card-granted only, never `Innate` — four future cards: Protoss Leg Enhancements/
> Feedback, Terran Charon Boosters, Tassadar's Zeratul hero), classified at
> `HookPoint.END_OF_DESTROY_UNITS`, reusing Spawn Broodling/Collateral Damage's own
> pause-and-`Command`-resolve shape — but its own candidate set is **battle-wide**
> (`engine.query.BattleQuery.unitsInContestedArea`), not skirmish-scoped like Spawn Broodling's, so
> it gets its own pending facet rather than sharing one. New `engine.catalog.UnitPredicate` sealed
> interface — one shipped variant, `Any` (matches every unit type), a deliberate placeholder until
> BW9/BW10's real cards pin down what the hierarchy must express (a cost comparison, "flying units
> participating", "assist units in the skirmish", a bare ground-unit restriction). New pending facet,
> `PendingBattleDecision.SkirmishResolution.awaitingForcedDestroyChoice: Optional<BattleSide>` (the
> ability owner's side; the *opposing* side owes the command, mirroring
> `ChooseEndOfDestroyUnitsCasualty`'s opponent-chooses shape). New `Command
> .ChooseForcedDestroyTarget(player, order, skirmishIndex, target: UnitId)`. New `Event
> .ForcedDestroyChoiceAwaited(order, skirmishIndex, abilityOwner: BattleSide)`. New `Rejection
> .NoForcedDestroyChoicePending`; the ineligible-target case reuses `UnitNotAnEligibleCasualty`
> (same `(UnitId target, RuleId rule)` shape `ChooseEndOfDestroyUnitsCasualty` already uses). **F12**:
> `Ability.IncreasesCombatCardHandLimit(int amount)` (play-area-only, never `Innate` — the same three
> future cards `GrantsRecharge` names, Gamete Meiosis/Improved Reactors/Khaydarin Core) — a
> Technology-card analogue of the existing Strategy-card `EventCardEffect
> .IncreasesCombatCardHandLimit`; `EventCardTurnQuery.combatCardHandLimit` now sums both bonuses
> alongside the printed base. New `HookPoint.MODIFIES_COMBAT_CARD_HAND_LIMIT` — classified for the
> exhaustive-switch requirement only, read directly by `combatCardHandLimit`
> (`engine.query.BattleQuery.playAreaAbilitiesFor`) rather than dispatched through `HookRegistry.at`,
> the same treatment `GrantsRecharge`'s own `ON_CARD_DISCARDED` classification already gets. No
> `Catalog`/`CatalogExporter` schema change: no real card wires either new `Ability` in yet (BW9's own
> job).
>
> **BW8 is complete: `KEY-BW-240`…`280` and `BTL-BW-205` all have a real, tested effect**, plus the
> `Ability` infrastructure (F12/F13) BW9/BW10's own cards will consume. None of BW8's five new
> card-granted `Ability` variants (`GrantsCollateralDamage`, `MindControlsOpponentFrontLine`,
> `GrantsRecharge`, `ForcesOpponentToDestroyMatchingUnit`, `IncreasesCombatCardHandLimit`) is wired
> to a real catalog card yet — every one is proven only against synthetic test fixtures, authoring
> the real cards is explicitly BW9/BW10's job — so `Unit.mindControlledBy` in particular stays
> `Optional.empty()` in every game reachable today, base game or Brood War alike; this is by
> construction (no producer exists yet), not a `Ruleset` gate.
>
> **BW9.1 — the 19 Brood War Combat cards.** Zero new shape: all 19 designs (`SET-BW-006`) ride the
> existing `Ability`/`GainCondition` vocabulary, authored only as `CombatCardFixtures`-internal spec
> lists (`broodWarCombatCardSpecs(Race)`) — not yet wired into any faction's deck, so no
> `Catalog`/`CatalogExporter` change.
>
> **BW9.2 — Ruleset-aware deck assembly (`SET-BW-006`'s "add" half).** `CatalogFixtures
> .factionDecks()` now appends BW9.1's 19 designs into every faction's real Combat deck, one
> `CardId` block per race allocated strictly after every base-game faction's own ids (so no existing
> id moves), each marked `ComponentAvailability.BROOD_WAR_ONLY`. `SetupDecider.splitFactionDecks`
> (`SET-BG-090`) now gates `catalog.factionCardPool()` through `CatalogAvailabilityQuery
> .isReachable` before partitioning it into the technology deck/combat draw pile — previously
> unfiltered, which was harmless only because no `BROOD_WAR_ONLY` card existed in the pool yet. A
> Brood War game's Combat draw pile is now the real 20 cards per race (`SET-BW-006`); a base-game
> game's stays the printed 18. New `Catalog` content (not shape) bumped `CatalogExporter
> .CATALOG_SCHEMA_VERSION` 43→44. No new `Command`/`Event`/`Rejection`/`PlayerView` field —
> `Event.FactionDecksSplit`'s own shape is unchanged, only which `CardId`s it can now carry.
>
> **BW9.3 — the eleven zero-new-vocabulary Technology designs.** Zero new shape here either: all 11
> designs (16 copies) ride `Ability` variants BW8 already shipped (`GrantsCollateralDamage`,
> `MindControlsOpponentFrontLine`, `GrantsRecharge`, `IncreasesCombatCardHandLimit`) or BW1's own
> `TechRequiredUnitUnlock`. `CatalogFixtures.factionDecks()`'s BW9.2 second pass now also appends a
> `TechCardFixtures.broodWarTechCards(Race)` list per race, from the same reserved id block, each
> marked `ComponentAvailability.BROOD_WAR_ONLY`. BW1's three F4 unlock carriers (*Lurker Aspect*,
> *Guardian And Devourer Aspect*, *Summon Archon and Dark Archon*) moved out of their old standalone
> `cards()`-only treatment (fixed `9101`–`9103` ids, no faction pool membership) into this same
> per-race list, so they're real per-faction deck entries — two copies each — for the first time.
> New `Catalog` content (not shape) bumped `CatalogExporter.CATALOG_SCHEMA_VERSION` 44→45. No new
> `Command`/`Event`/`Rejection`/`PlayerView` field. One behavioral note: `GrantsCollateralDamage`,
> `MindControlsOpponentFrontLine`, `GrantsRecharge`, and `IncreasesCombatCardHandLimit` are no
> longer synthetic-fixture-only — a real purchased/played Technology card can now trigger each of
> them in an actual game, Brood War or (for the hand-limit/Recharge trio, which are ordinary
> `Ability` grants with no `Ruleset` gate of their own) even a base-game one that somehow owns the
> card, though `RCH-BG-060` purchase never offers a `BROOD_WAR_ONLY` card outside Brood War.
>
> **BW9.4 — Conditional Collateral Damage (`Improved Flyer attack` ×2).** One shape change: `Ability
> .GrantsCollateralDamage` gains a `PVector<GainCondition> conditions` field (F6), gated by the same
> `ValuePipeline.conditionsHold` evaluator `Splash`'s own `conditions` already use — empty (and so
> unconditional) for every printed carrier before this card (`Siege Mode`, `Increased Reaver
> Capacity`), whose old fieldless-constructor call sites are unchanged. Two more Technology copies
> land in `TechCardFixtures.BROOD_WAR_ZERG_TECH_CARDS`, bumping `CatalogExporter
> .CATALOG_SCHEMA_VERSION` 45→46; inserting them into that list also shifted every `CardId`
> `CatalogFixtures#factionDecks()`'s second pass allocates afterward (67 ids in the golden catalog),
> harmless since no production or test code names a Brood War `CardId` by raw number. No new
> `Command`/`Event`/`Rejection`/`PlayerView` field.
>
> **BW9.5 — `GainCondition.OwnFrontLineIs` generalized to a set (`Heal` ×2).** One shape change:
> `OwnFrontLineIs`'s single `UnitDefId unit` field became `UnitIconSet units` (F7), so the condition
> can express "if your front-line unit is a Marine, Firebat, or Ghost" — several eligible front
> lines at once — not just one; `ValuePipeline.conditionsHold`'s matching switch arm now reads
> `c.units().matches(frontLine.type())` instead of an equality check, and every existing call site
> (all single-unit) is unaffected in behavior. Two new Technology copies land in `TechCardFixtures
> .BROOD_WAR_TERRAN_TECH_CARDS`, bumping `CatalogExporter.CATALOG_SCHEMA_VERSION` 46→47. No new
> `Command`/`Event`/`Rejection`/`PlayerView` field.
>
> **BW9.6 — real "sufficient strength" (`Metabolic Boost`, both printings).** One new `GainCondition`
> variant: fieldless `HasSufficientStrength`, `BTL-BG-200`'s own "final attack ≥ opposing final
> health" test — replacing M9's mis-transcription of this same base-game card as a plain
> `OpposingFrontLineType(GROUND)`, which only checked the opponent's unit type and never actually
> compared strength; both the base-game and the new Brood War printing carry the correction.
> `ValuePipeline.compute`/`applyAdditiveBonuses`/`conditionsHold` each gain a trailing `int`
> parameter or two to carry the values this condition reads (a side's own running attack total, and
> the opposing side's already-fully-resolved final health) — an internal signature change only, no
> `Command`/`Event`/`Rejection`/`PlayerView` field. One new Technology copy (not two) lands in
> `TechCardFixtures.BROOD_WAR_ZERG_TECH_CARDS`, bumping `CatalogExporter.CATALOG_SCHEMA_VERSION`
> 47→48.
>
> **BW9.7 — one-sided conditional attack override (`Optic Flare`).** One new `Ability` variant:
> fieldless `SetsOpposingAttackToZeroIfUnsupported`, resolved at `ValuePipeline`'s Stage 4 absolute-
> override step alongside `SetsBothAttackToZero` but, unlike that symmetric grant, one-sided — only
> the *opposing* side's own active copy can zero this side's final attack, and only when this side
> itself has no supporting unit in the skirmish (`BTL-BG-160`, F10). `ValuePipeline.applyOverrides`
> gains a trailing `Set<UnitId> ownSupportingUnits` parameter to read that fact — an internal
> signature change only, no `Command`/`Event`/`Rejection`/`PlayerView` field. One new Technology
> copy (not two) lands in `TechCardFixtures.BROOD_WAR_TERRAN_TECH_CARDS`, bumping `CatalogExporter
> .CATALOG_SCHEMA_VERSION` 48→49.
>
> **BW9.8 — `UnitIconSet.OfType` + the `matches` sweep, and Anti-aircraft Defenses suppression
> (`Disruptive Web` ×2).** One new `UnitIconSet` variant: `OfType(UnitType)`, "every unit of a
> printed type" (F5) — a printed "all opposing ground units" clause no longer needs an enumerated
> unit list that would silently go stale as new units are added. `UnitIconSet.matches` changes
> signature from `matches(UnitDefId)` to `matches(UnitDef)` (17 production call sites resolve the
> `UnitDef` first, typically `catalog.units().get(id)`) — an internal signature change only, no
> `Command`/`Event`/`Rejection`/`PlayerView` field, though every exported `UnitIconSet.Specific`/
> `Any` value keeps its existing JSON shape and gains a third possible `"kind": "OfType"` sibling.
> Two new `Ability` variants: fieldless `GrantsAntiAircraftDefensesIfOwnBaseInArea` (replacing the
> Air Support module's own `MOD-BG-050` grant, previously a generic `Gain` — the same "dedicated
> variant, condition baked into its own identity" treatment `GrantsDetectorIfOwnBaseInArea` already
> has) and fieldless `SuppressesOpposingAntiAircraftDefenses` (`Disruptive Web`'s own suppression of
> it, read at `ValuePipeline.applyAdditiveBonuses` alongside the ability it suppresses).
> `ValuePipeline.activeAbilities`/`capabilityOverrides` gain a leading `Catalog` parameter and
> `applyAdditiveBonuses` gains a trailing `PVector<Ability> opposingActiveAbilities` parameter —
> internal signature changes only. `CombatValueRules.reinforcementEligible` gains a leading
> `Catalog` parameter for the same reason. Two new Technology copies land in `TechCardFixtures
> .BROOD_WAR_PROTOSS_TECH_CARDS`, bumping `CatalogExporter.CATALOG_SCHEMA_VERSION` 49→50.
>
> **BW9.9 — forced-destroy timing/scope fields and the post-reveal, pre-value pause point
> (infrastructure).** No card content — proved against synthetic fixtures, exactly as BW8.6 did.
> `Ability.ForcesOpponentToDestroyMatchingUnit` gains two fields: `timing:
> engine.catalog.AbilityTiming` (`START_OF_BATTLE`/`ON_CARDS_REVEALED`/`END_OF_DESTROY_UNITS`) and
> `scope: engine.catalog.CandidateScope` (`BATTLE`/`SKIRMISH`) — both new top-level catalog enums.
> `AbilityTiming`, not a direct `engine.effect.HookPoint` field, because `catalog` depends on
> nothing (`docs/architecture.md §9`); `HookRegistry.pointOf` translates it to the real `HookPoint`
> via a nested `switch`. `CandidateScope.SKIRMISH` reads the opposing side's own front-line unit
> plus its supporting units *in that skirmish only*; `BATTLE` is BW8.6's own original
> `engine.query.BattleQuery.unitsInContestedArea` read. A new pause point in `SkirmishResolutionDecider
> .decideResolveSkirmish`/`fulfillCancelReplacement`, between Cancel resolution and value
> computation, resolves any `ON_CARDS_REVEALED`-timed trigger (Feedback's own timing). Per
> `BTL-BG-210`, a card with no printed (italicized) timing resolves during sub-step (b) — i.e.
> *after* sub-step (a)'s reveal, not before it — and Feedback's own printed text carries no such
> timing, so this pause fires *after* cards are shown but *before* `Event.SkirmishCardsRevealed`'s
> own final-value computation, never before the reveal itself (an earlier design that placed it
> fully pre-reveal was corrected during BW9.9 for exactly this reason). New `Event
> .CombatCardsFlipped(order, skirmishIndex, attackerStandard: CardId, attackerReinforcement:
> Optional<CardId>, defenderStandard: CardId, defenderReinforcement: Optional<CardId>)` — sub-step
> (a) alone (`BTL-BG-150`), fully public like `SkirmishCardsRevealed` itself, emitted immediately
> before the first forced-destroy pause opens for a skirmish; every other skirmish still gets
> sub-steps (a)/(b) bundled into one `SkirmishCardsRevealed`, unchanged, since nothing downstream
> needs the bare identity fact on its own. This reuses `PendingBattleDecision
> .SkirmishResolution.awaitingForcedDestroyChoice`/`Command.ChooseForcedDestroyTarget`/`Event
> .ForcedDestroyChoiceAwaited`/`Rejection.UnitNotAnEligibleCasualty` unchanged; only the *decider*
> now branches on the triggering ability's own `timing()` to know whether to resume into
> `SkirmishCardsRevealed`'s own value computation or into `END_OF_DESTROY_UNITS`'s existing
> post-reveal-and-post-destruction path (which stays, for BW10's Zeratul).
> `START_OF_BATTLE` timing is new Step-2 (`BTL-BG-030`) surface, routed through `Command
> .UseStartOfBattleAbility` (D1) rather than the Step-7 facet — Step 2 precedes Step 5's skirmish
> arrangement, so there's no skirmish to scope a pause to. New top-level `PendingBattleDecision
> .StartOfBattleForcedDestroy(abilityOwner: BattleSide)` variant (the same reasoning that already
> keeps `Retreat` its own disjoint variant), a new `Frame.BattleFrame.pendingStartOfBattleForcedDestroy()`
> accessor, and a dedicated Command/Event pair rather than reusing the Step-7 shapes (which carry a
> `skirmishIndex` Step 2 has none of): `Command.ChooseStartOfBattleForcedDestroyTarget(player, order,
> target: UnitId)`, `Event.StartOfBattleForcedDestroyChoiceAwaited(order, abilityOwner: BattleSide)`
> (the pause), `Event.StartOfBattleForcedDestroyResolved(order)` (closes it — unlike `Event
> .RechargeChoiceResolved`'s own no-op sibling, this one's `Applier` fold must actually clear
> `pending` itself, since Step 2 has no later terminal event that would otherwise do it), and new
> `Rejection.NoStartOfBattleForcedDestroyChoicePending`; the ineligible-target case again reuses
> `UnitNotAnEligibleCasualty`. No `Catalog`/`CatalogExporter` schema change: neither new field is
> ever populated by a real exported card yet (BW9.11's job).
>
> **BW9.10 — `UnitPredicate` as inert data + its query evaluator (infrastructure).** No card content
> — proved against synthetic fixtures, exactly as BW9.9 did. `UnitPredicate` loses its `Any`
> placeholder and its `matches` method entirely (D2): the sealed hierarchy is now `OfType
> (engine.catalog.UnitType)` (Charon Boosters/BW10's Zeratul), `AssistUnit()` (Feedback), and
> `CostBelowUnitCount(type: UnitType, countedUnit: UnitDefId)` (Leg Enhancements) — pure,
> exportable, `switch`-able data, no behavior. New `engine.query.UnitPredicateQuery.matches(state,
> catalog, frame: Frame.BattleFrame, abilityOwner: PlayerId, candidate: UnitId, predicate:
> UnitPredicate)` is the one evaluator every forced-destroy candidate set now reads: `candidate`'s
> own `UnitDef` resolves via `UnitDefQuery.of`; `CostBelowUnitCount` alone reads `abilityOwner`,
> recomputing its live count of `countedUnit` in the contested area
> (`engine.query.BattleQuery.unitsInContestedArea`) fresh on every call. Internal signature changes
> only in `BattleAbilityDecider`/`SkirmishResolutionDecider` (both now thread an
> `abilityOwnerController: PlayerId` to the evaluator); no `Command`/`Event`/`Rejection`/
> `PlayerView` field changed. No `Catalog`/`CatalogExporter` schema change: `CatalogExporter`'s
> reflection-based serializer needs no per-variant code (the same reason BW9.8's `UnitIconSet
> .OfType` needed none), and no real card wires any of the three new variants in yet (BW9.11's own
> job).
>
> **BW9.11 — the F13 trio: Feedback ×2, Charon Boosters, Leg Enhancements.** Authoring onto BW9.9/
> BW9.10's infrastructure, plus one new usability gate. `Ability.ForcesOpponentToDestroyMatchingUnit`
> gains two trailing fields: `requiredSide: Optional<engine.state.BattleSide>` and
> `requiredOwnUnitPresent: UnitIconSet` — distinct from `predicate`, which gates only which of the
> *opponent's* units are legal targets, these gate whether the ability's own *owner* may use it at
> all (Charon Boosters: "if you are the defender and have a Goliath in the battle" needs both; Leg
> Enhancements: "if you are the attacker" needs only `requiredSide`, since its own `predicate:
> CostBelowUnitCount` clause already fizzles with zero live Zealots, needing no separate presence
> gate). A three-argument constructor overload defaults both to "always satisfied"
> (`Optional.empty()`/`UnitIconSet.any()`) for Feedback, which prints neither restriction. Both
> fields are consulted only by `Command.UseStartOfBattleAbility` (`AbilityTiming.START_OF_BATTLE`):
> two new rejections, `Rejection.ForcedDestroyAbilityWrongBattleSide`/
> `ForcedDestroyAbilityRequiredUnitAbsent`, fire before any candidate is computed, consuming no
> `BTL-BG-030` slot. Feedback (`AbilityTiming.ON_CARDS_REVEALED`/`CandidateScope.SKIRMISH`,
> `UnitPredicate.AssistUnit`) needs no new mechanism at all — its printed "then canceled if he does
> not have any matching units" clause is *implied* by `CombatValueRules.reinforcementEligible`'s own
> live recomputation (Decision D5), not a second `Ability`. Three real Technology cards land:
> `TechCardFixtures.BROOD_WAR_TERRAN_TECH_CARDS` gains Charon Boosters (1 copy); `BROOD_WAR_PROTOSS_TECH_CARDS`
> gains Feedback (2 identical copies) and Leg Enhancements (1 copy) — bumping
> `CatalogExporter.CATALOG_SCHEMA_VERSION` 50→51, since this is the first milestone that populates
> `ForcesOpponentToDestroyMatchingUnit`'s two new fields on a real exported card (BW9.9/BW9.10 both
> left them/`UnitPredicate`'s three variants unpopulated).
>
> **BW9.11 bugfix — Step 2's own pending forced-destroy choice didn't block a second Step-2
> action.** Charon Boosters/Leg Enhancements were the first *real* cards to reach the
> `START_OF_BATTLE` pause BW9.9 built (only a synthetic fixture had exercised it before), and doing
> so surfaced a genuine hole: that pause leaves `Frame.BattleFrame.awaiting` pointed at the
> ability's own owner (by design — the turn only really closes once the opponent resolves
> `Command.ChooseStartOfBattleForcedDestroyTarget`), but nothing checked `frame.pending()` before
> then, so the owner could submit a second Step-2 command (another `UseStartOfBattleAbility`, or
> simply `PassStartOfBattleAbilities`) and have it accepted, silently granting a second
> start-of-battle action. Fixed in `BattleDecider.currentAwaitedStep` — the one shared choke point
> every Step-2/5/6 command already ran through — with a new `Rejection
> .StartOfBattleForcedDestroyChoicePending`. `Command.ChooseStartOfBattleForcedDestroyTarget` itself
> is unaffected, since it resolves via `BattleDecider.battleFrameTurn` instead. No `Command`/`Event`/
> `PlayerView` shape changed beyond the one new `Rejection` variant.
>
> **BW9.12 — *Restoration*.** One new `Ability` variant: `DrawsCombatCardsIfUnitPresent
> (requiredUnitPresent: UnitIconSet, cardsDrawn: int)` — a start-of-battle ability usable only with a
> unit matching `requiredUnitPresent` (a Medic) present in the contested area, that then draws
> `cardsDrawn` Combat cards with no cost and no destruction. The card's own printed "you may draw" is
> read as ordinary `Command.UseStartOfBattleAbility`/`PassStartOfBattleAbilities` choice rather than a
> second, narrower field — using the ability at all already consumes `BTL-BG-030`'s one-per-battle
> slot, exactly like Consume's own mandatory-once-used draw. Wired onto `Command
> .UseStartOfBattleAbility` alongside the existing `GrantsBattleWideDetectorForCost`/
> `GrantsBattleWideDetectorForCardReturn`/`ForcesOpponentToDestroyMatchingUnit` branches in both
> `BattleAbilityDecider.decideUseStartOfBattleAbility` and `LegalCommandGenerator
> .legalUseStartOfBattleAbilities`; a new `Rejection.RestorationRequiresUnitPresent` fires when no
> matching unit is present. The draw itself reuses `BattleDecider.drawCombatCards`, folded locally
> before `closeStartOfBattleTurn` — the same "don't lose the bonus draw to a stale pre-draw pile"
> shape `Command.UseConsume`'s own tail already established, needed here for the identical reason: a
> defender closing Step 2 with this ability must have Step 3's own draw read his post-Restoration
> hand/pile. One new Technology card: `TechCardFixtures.BROOD_WAR_TERRAN_TECH_CARDS` gains
> Restoration (1 copy, 0 mineral/1 gas) — bumping `CatalogExporter.CATALOG_SCHEMA_VERSION` 51→52.
>
> **BW9.13 — *Pneumatic Carapace*.** One new `Ability` variant: `IncreasesAttackerUnitLimitBonus
> (amount: int)` — while active among a player's own `Player.playAreaTechnologies`, `MOB-BG-090`'s
> printed attacker unit-limit allowance (+2) reads as `amount` (3) instead. Unlike every other
> play-area `Ability` in the catalog, this one is never consumed through a battle-time `HookPoint`:
> it's read directly by `engine.query.ConstructionQuery.attackerUnitLimitBonus(state, catalog,
> player)`, called from `MobilizeDecider.decideDestination`'s own `MOB-BG-090` branch — the same
> "classified for exhaustiveness at `HookPoint.MODIFIES_ATTACKER_UNIT_LIMIT`, queried directly"
> treatment `IncreasesCombatCardHandLimit`'s `MODIFIES_COMBAT_CARD_HAND_LIMIT` already gets. Not
> additive with the printed +2 the way `IncreasesCombatCardHandLimit` sums with its own baseline —
> the card's own text reads "instead of 2", so the query takes `Math.max` of the printed allowance
> and every held grant's `amount`. No new `Command`/`Event`/`Rejection`/`PlayerView` field: the
> existing `Rejection.AreaUnitLimitExceeded(planet, areaIndex, limit, RuleId.MOB_BG_090)` now simply
> carries a `limit` of 5 instead of 4 for a holder. One new Technology card: `TechCardFixtures
> .BROOD_WAR_ZERG_TECH_CARDS` gains Pneumatic Carapace (1 copy, 0 mineral/1 gas) — bumping
> `CatalogExporter.CATALOG_SCHEMA_VERSION` 52→53.
>
> **BW9.14 — *Maelstrom*.** One new `Ability` variant: `BlocksOpposingMobilizeIntoOwnUnitAreas
> (requiredUnit: UnitDefId)` — classified at the new `HookPoint.ORDER_REVEAL_REACTION` (queried
> directly, never dispatched through `HookRegistry.at`, the same treatment
> `MODIFIES_ATTACKER_UNIT_LIMIT` already gets). Rides Decision D12's order-reveal reaction window
> (`Frame.ExecutionFrame.pendingOrderRevealReactions`, built in BW3.6 for Conclave Fleet) as its
> second consumer: `ExecutionDecider.orderRevealReactionRoster` now also enrolls every opponent
> whose `BattleQuery.playAreaAbilitiesFor` carries this ability whenever a Mobilize order is
> revealed. A new `Command.UseMaelstromReaction(player, card)` is the "use" counterpart to
> `Command.DeclineOrderRevealReaction`: `card` must be one of the player's own owned
> `Player.playAreaTechnologies` (else `Rejection.PlayAreaTechnologyNotOwned`) carrying this ability
> (else the new `Rejection.NotAMaelstromCard`). It emits the existing `Event
> .PlayAreaTechnologyReturnedToDeck` (`KEY-BG-120` — the card's own printed cost, reused verbatim
> from Scanner Sweep) followed by a new `Event.MaelstromUsed(player)`, whose fold drains the pending
> roster exactly like `Event.OrderRevealReactionDeclined` and additionally adds `player` to a new
> `Frame.ExecutionFrame` field, `maelstromBlockers: PSet<PlayerId>` (Decision D8) — scoped to the
> one order's resolution exactly like `pendingOrderRevealReactions`, always empty otherwise.
> `MobilizeDecider.decideDestination` gained a trailing `maelstromBlockers` parameter (`DefendDecider`
> 's own two callers always pass empty, since Decision D12's window is Execution-Phase-only): a
> destination currently holding a `maelstromBlockers` member's own Dark Archon is refused with a new
> `Rejection.BlockedByMaelstrom(planet, areaIndex, rule)` — recomputed live against the real board on
> every call rather than snapshotted (D8), so a Dark Archon arriving or leaving mid-order changes the
> answer on the very next move. The blocked unit type is read from the catalog directly (a
> `MobilizeDecider.maelstromBlockedUnitType` scan), not from the blocker's own `playAreaTechnologies`,
> since by check time the card that granted the block has already left play area. One new Technology
> card: `TechCardFixtures.BROOD_WAR_PROTOSS_TECH_CARDS` gains Maelstrom (1 copy, 1 mineral/0 gas) —
> bumping `CatalogExporter.CATALOG_SCHEMA_VERSION` 53→54.
>
> **BW9.15 — *Infest Command Center*.** One new `Ability` variant: `OffersEndOfBattleInstallationSwap
> (requiredUnit: UnitDefId, targetBaseRace: Race, installation: InstallationDefId)` — classified at
> the new `HookPoint.INSTALLATION_SWAP_OFFER` (queried directly, never dispatched through
> `HookRegistry.at`, the same treatment `ORDER_REVEAL_REACTION` already gets). Read by
> `BattleOutcomeDecider.concludeBattle` once Step 9's own outcome/retreat has settled: `concludeBattle`
> is now a gate-checking wrapper (the old body moved to a new private `finalizeBattle`) that, whenever
> either battle side holds this grant and its own Queen survives in the contested area alongside an
> opposing Terran base and an unspent Infested Command Center component slot (`ComponentLimitQuery`),
> pauses with a new `Event.InstallationSwapOfferAwaited(order, holder: BattleSide)` instead of
> finalizing — a new fourth `PendingBattleDecision.InstallationSwapOffer(holder)` variant, disjoint
> from `Retreat` (`Frame.BattleFrame.pendingInstallationSwapOffer()` narrows it, mirroring
> `pendingRetreat()`). Two new commands resolve it: `Command.UseInfestCommandCenterSwap(player, order,
> target: BaseId)` — `target` must be the one opposing base `ConstructionQuery.enemyBaseInArea` names
> (else the new `Rejection.BaseNotAnEligibleInstallationSwapTarget`) — destroys it (`Event
> .BaseDestroyed`, reused verbatim) and places a fresh installation of the granting ability's own
> printed type (a new `Event.InstallationSwapUsed(player, installation: InstallationId, planet,
> areaIndex)`, deliberately not a reuse of `Event.InstallationPlaced` since that event's own fold is
> Setup-specific); and `Command.DeclineInfestCommandCenterSwap(player, order)`. Both emit a new bare
> `Event.InstallationSwapOfferResolved(order, holder)` that clears the pending decision itself (no
> later terminal event does it for Step 9, the same reasoning `Event
> .StartOfBattleForcedDestroyResolved`'s own Step-2 fold already documents), and both then finalize
> the battle exactly as it would have closed without the offer. A new `Rejection
> .NoInstallationSwapOfferPending` covers either command submitted with nothing pending. One new
> Technology card: `TechCardFixtures.BROOD_WAR_ZERG_TECH_CARDS` gains Infest Command Center (1 copy,
> 0 mineral/2 gas) — bumping `CatalogExporter.CATALOG_SCHEMA_VERSION` 54→55. **Gap-fix, found while
> closing out this sub-milestone:** `INST-BW-050`'s other clause — "a Zerg player must have an
> Infested Command Center on a planet to build Infested Terran units there, but he does not need a
> base on that planet" — turned out never to have been implemented at all: Infested Terran carries
> no `BuildingDef`-level or `TechRequiredUnitUnlock` unlock of its own, so `BuildDecider
> .decideBuildUnit` refused it outright as `UnitTypeNotUnlocked`, before its separate friendly-base
> requirement was ever reached. `InstallationDef` gains a trailing `unlocksUnits: PVector<UnitDefId>`
> field (mirrors `BuildingDef.unlocksUnits`'s own shape — a bare `Optional` can't round-trip through
> this record's plain, proxy-less `Serializable`), set to Infested Terran on Infested Command
> Center's own catalog entry and empty on Overmind/Warp Gate. A new `ConstructionQuery
> .hasFriendlyInstallationUnlocking(state, catalog, player, planet, unit)` (planet-wide, mirroring
> `OrderPlacementQuery.hasFriendlyBase`'s own scope) is now checked as an alternative to both the
> ordinary unlock test and the friendly-base requirement in `decideBuildUnit` — bumping
> `CatalogExporter.CATALOG_SCHEMA_VERSION` 55→56.
>
> **BW9.16 — *Psionic Storm and Cloaking* ×2 (Kerrigan's per-faction deck entry).** No new
> `Command`/`Event`/`Rejection`/`Ability` — both copies reuse the base game's own Psionic Storm
> triple (`Ability.Gain(2, 0)` + `GrantsDetector` + `Splash(GROUND_OR_FLYING)`) verbatim. The one
> new thing is where the card lives: `CatalogFixtures.factionDecks()`'s Decision-D6 per-`Faction`
> hook (built at BW9.2, empty until now) is wired to `TechCardFixtures.perFactionTechCards`, which
> returns the two copies for `Faction.KERRIGAN` only — every other faction still gets `List.of()`.
> The printed `matching_units` column names the Sarah Kerrigan hero, which doesn't exist until
> BW10, so the card's `matchingUnits` is `UnitIconSet.of()` (matches no real unit today) — legal to
> purchase, mechanically inert until BW10 gives it a hero to attach to. The printed "Your Sarah
> Kerrigan hero gains Cloaking" clause itself is BW10's own job. Bumping
> `CatalogExporter.CATALOG_SCHEMA_VERSION` 56→57.
>
> **BW9.17 — the `broodWarUnitOverlays()` full sweep.** No new `Command`/`Event`/`Rejection`/
> `Ability`/`Catalog` shape and no `CatalogExporter.CATALOG_SCHEMA_VERSION` bump — a pure
> call-site audit (`SET-BW-008`) of every `catalog.units().get(...)` read across the engine. Each
> site now either reads through `engine.query.UnitDefQuery.of(catalog, broodWar, id)` (a `cost` or
> `supportValue` read — the two fields Protoss Archon's own overlay entry actually changes) or is
> left as a plain `catalog.units().get(...)` read with a comment recording why (every other field
> — `type`, `race`, `assist`, `canTargetGround`/`canTargetFlying`, `componentCount`, and every
> `UnitIconSet`/`UnitPredicate` match — never differs between a unit's base and overlay entry, for
> both of Brood War's two overlaid units). `engine.rules.CombatValueRules.finalValues` and
> `engine.effect.ValuePipeline.compute` each gain a leading `boolean broodWar` parameter so a
> supporting Protoss Archon's `BTL-BG-160` support contribution (2 base, 1 Brood War) is correct —
> `rules` cannot depend on `query` (`architecture.md §9`), so `finalValues` resolves the overlay
> inline rather than calling `UnitDefQuery.of`. `BuildDecider.decideBuildUnit`/
> `LeadershipDecider.decideBuildUnitOntoLeadershipCard` and both of `LegalCommandGenerator`'s own
> pricing scans now read a unit's cost the same Ruleset-aware way; Archon is normally tech-gated
> (`BuildDecider`'s `TechRequiredUnitUnlock` branch prices from the owning Technology card, not
> `catalog.units()`, so this fix is unreachable there for Archon specifically today) but is
> directly reachable — and tested — via `Command.BuildUnitOntoLeadershipCard` (Conclave Fleet).
>
> **BW9.18 — close-out.** No new `Command`/`Event`/`Rejection`/`Ability`/`Catalog` shape and no
> `CatalogExporter.CATALOG_SCHEMA_VERSION` bump — the milestone's own completeness audit rather than
> new card content. `AbilityAuthoringAuditTest` already proved (unchanged) that every card in
> `CatalogFixtures.m1Stub()`, Brood War included, has typed effect data or a `DELIBERATELY_DEFERRED`
> justification; a new `Bw9CloseOutTest` restates the milestone's own exit-criterion counts as
> assertions — 19 Combat + 24 Technology designs (34 physical copies, corrected from the original
> plan's 35 — `docs/brood-war-plan.md §1.3` item 1) = 43, and `SET-BW-006`'s 18 − removed + added =
> 20-per-race Combat deck arithmetic — alongside `SetupDeciderBroodWarDeckAssemblyTest`'s own
> pre-existing end-to-end proof of the latter. A new `EngineTest` golden replay
> (`aBroodWarBattleWhereARealCombatCardOnEachSideMateriallyChangesTheOutcome`) seeds a Brood
> War-ruleset battle directly at `Frame.BattleFrame` and proves two real Brood War Combat cards —
> one per side — each materially change who survives: Zerg Combat 6's own Splash grant off a Lurker
> front line produces a casualty ordinary combat alone never would, and Terran Combat 15's own
> `Gain(0, 1, OwnFrontLineIs(SIEGE_TANK))` is the exact margin between the Siege Tank's own
> destruction and survival. `docs/rules.md` gained two interpretation notes: `INST-BW-050`'s own
> "present"/"Terran base" reading for *Infest Command Center*'s end-of-battle swap (D7), and a
> correction under `GVF-BG-030`'s "sufficient strength" note recording that *Metabolic Boost* (both
> printings) uses the real comparison, not the weaker reading M9 originally transcribed (D3,
> already fixed in code at BW9.6 — this is the rules-reference catch-up). `docs/brood-war-plan.md`
> corrected per its own §1.3: the Technology-card physical-copy count (35→34, grand total 103→102)
> and the stale claim that *Psionic Storm and Cloaking* needs a new per-faction `Catalog` field
> (D6 resolved that with no schema change at all, BW9.16).
>
> **BW10.1/BW10.2 — Heroes: the shared gain procedure and the immunity sweep.** New
> `LeadershipCardEffect.GrantsHero(UnitDefId figure, PVector<Ability> abilities)`, authored (empty
> `abilities`, filled in by later BW10 sub-milestones) on all seven Hero-trait Stage II cards —
> `LeadershipCardOfferingQuery`/`LeadershipDecider#resolveEffect` extended in lockstep, so every
> hero card is now offered. `Unit` gains a trailing `Optional<LeadershipCardId> heroFrom` (see
> §8.3); `UnitQuery.isHero` reads it for real. New `Frame.RegroupingFrame.pendingHeroPlacements`
> roster (see §8.2), opened by a hero card's own reveal only when a legal area exists right then
> (`Event.HeroPlacementPending`) — otherwise the hero is spent, not refused
> (`Event.HeroPlacementImpossible`) — and drained by `Command.PlaceHero`/`Event.HeroPlaced` (§3.10/
> §5.10). BW10.2's immunity sweep needed no new shapes at all: `BattleQuery
> .splashCasualtyCandidates` and `SkirmishResolutionDecider.spawnBroodlingCandidates` each gained a
> hero-exclusion filter in their own per-unit loop, `engine.query.UnitPredicateQuery.matches` gained
> one uniform hero-exclusion check that both `Ability.ForcesOpponentToDestroyMatchingUnit` candidate
> sites inherit automatically, and Mind Control's own `UnitQuery.isHero` gate (BW8.4) simply went
> live. A standalone fix rides along: `RegroupingApplier.applyRegroupingStepAdvanced` previously
> reset every `Frame.RegroupingFrame` pending-choice roster to empty on *every* step transition —
> harmless so far only because every earlier roster happened to open and drain within a single
> step; a hero placement opened at Step 5 and drained no earlier than Step 9/10 exposed it. Now
> only `owesDiscard` resets; every other pending-* roster carries over.
> `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 57→58.
>
> **BW10.3 — Hero-aware Combat-card matching, and BW9.16's backfill.** `UnitIconSet.matches`
> widened to `matches(UnitDef unit, Unit instance)` (§9.2) — a unit's own printed type can't tell a
> hero apart from an ordinary unit of the same type; only the live instance's `heroFrom` can. Every
> non-`Hero` variant ignores `instance` (callers with no live unit in scope pass `null`, which is
> safe everywhere no `UnitIconSet.Hero` value is constructed yet). New `UnitIconSet.Hero(
> LeadershipCardId card)` variant (§9.2/§9.4). Two new `Ability` variants, both unconsumed data
> until BW10.4 (`ExtendsCombatCardMatching`)/BW10.6 (`UsesMajorCombatCardValues`) wire them into
> `CombatValueRules`/`ValuePipeline`'s own `matchingUnits()`/`majorUsed` reads — a new `HookPoint
> .MODIFIES_COMBAT_CARD_MATCHING` classifies both for `HookRegistry` exhaustiveness, queried
> directly rather than dispatched through `HookRegistry.at` (§9.2). `CombatValueRules.finalValues`/
> `reinforcementEligible` and `ValuePipeline.compute`/`activeAbilities` each gained a leading
> `PMap<UnitId, Unit> units` parameter (the caller's own `GameState.units()`, threaded straight
> through — `rules`/`effect` still depend on nothing beyond `state`/`catalog`) to resolve the live
> instance at the four sites that actually read `matchingUnits()`. BW9.16's own named hand-off
> closes: both copies of *Psionic Storm and Cloaking* now carry `matchingUnits = UnitIconSet.hero(
> SARAH_KERRIGAN)` and a real `Ability.GrantsCloaking(UnitIconSet.hero(SARAH_KERRIGAN))`.
> `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 58→59.
>
> **BW10.4 — The five hero combat profiles.** Jim Raynor, The Norad II, Fenix, Zeratul, and
> Gantrithor's front-line `Ability.Gain`s (§5's own `GrantsHero.abilities`, no new `Ability`/
> `GainCondition` variant — each reuses `GainCondition.OwnFrontLineIs(UnitIconSet.hero(card))`).
> `ValuePipeline.conditionsHold`/`applyAdditiveBonuses` gained a leading `Unit frontLineInstance`
> parameter so that condition can finally read the live front-line unit (BW10.3 flagged this as its
> own unconsumed gap) — the two `SkirmishResolutionDecider` call sites (splash/Collateral Damage
> conditions) now pass `state.units().get(frontLine)` instead of `null`.
> `SkirmishResolutionDecider.innateAbilitiesFor` pools a present hero's own trailing-clause
> abilities the same ungated way it already pools a unit's printed `UnitDef.abilities`, **except**
> whichever one is that hero's own Step-2 clause (Raynor's `GrantsBattleWideBonus`, Zeratul's
> `ForcesOpponentToDestroyMatchingUnit`) — those take effect only through the new command below, and
> pooling them here too would double-count them every skirmish the hero is in.
> `CombatValueRules.reinforcementEligible` consumes BW10.3's own `ExtendsCombatCardMatching`
> (Fenix): a hero instance is also eligible for a Reinforcement card whose `matchingUnits` overlaps
> the grant's own `extra` set — the only shipped carriers (Hallucination, Psionic Storm) are both
> Reinforcement, so `finalValues`' own `majorUsed` read needs no equivalent. New
> `Command.UseHeroStartOfBattleAbility(player, order, hero)` (§3.11) mirrors `UseGuardToken`'s own
> non-card Step-2 shape (naming a `UnitId` instead of a `GuardTokenId`) — but, unlike `UseGuardToken`
> since its own post-launch gap-fix, this one genuinely does share `BTL-BG-030`'s shared-slot cap and
> turn-handoff: both Raynor's and Zeratul's clauses print "At the start of a battle," the same
> phrasing a Technology card's own `BTL-BG-030` ability uses. Raynor installs his bonus directly
> (`Event.HeroBattleWideBonusGranted`,
> §5.9); Zeratul shares the Technology-card forced-destroy path (`BattleAbilityDecider
> .forcedDestroyStartOfBattle`), naming himself as `Event.StartOfBattleForcedDestroyChoiceAwaited`'s
> new `heroSource` field (also on `PendingBattleDecision.StartOfBattleForcedDestroy`, §8.2) so the
> later `ChooseStartOfBattleForcedDestroyTarget` recomputes the right ability even for a Tassadar
> player who also owns Leg Enhancements — a bare `abilityOwner` side can't disambiguate the two.
> Fenix/The Norad II/Gantrithor have no Step-2 clause at all (`Rejection
> .NotAHeroStartOfBattleAbility` if tried).
>
> **Corrected post-launch** (gap-fix, see `docs/plans/gap-fix-raynor-automatic-bonus-plan.md`): the
> claim above that "both Raynor's and Zeratul's clauses print 'At the start of a battle'" was wrong
> — only Zeratul's does. Raynor's own printed text reads "When it is present at the start of a
> battle, receive +1 attack in each skirmish," with no "At the start of a battle:" imperative and no
> "may." Reported by the user against the shipped code: Raynor's clause carries no optionality, so
> it is not one of `BTL-BG-030`'s Step-2 abilities at all and is not reachable through `Command
> .UseHeroStartOfBattleAbility` (naming him refuses with `NotAHeroStartOfBattleAbility`, the same as
> Fenix/The Norad II/Gantrithor). It's granted automatically instead, computed once by
> `BattleDecider#battleInitEvents` the instant the battle opens and installed onto its own dedicated
> `Frame.BattleFrame.heroBattleWideBonus` field (kept disjoint from `battleWideBonus` so it combines
> additively with whatever `BTL-BG-030`'s shared slot separately grants the same side). Zeratul is
> unaffected by this correction — everything above about his own clause is still accurate. No new
> `Ability`/`GainCondition`/`LeadershipCardEffect`
> shape — every variant used here already existed as of BW10.3 — but real `Catalog` content changed
> (five heroes' `GrantsHero.abilities` go from empty to populated), so
> `CatalogExporter.CATALOG_SCHEMA_VERSION` still bumps 59→60 per this doc's own "new content, not
> just new shape" convention (§9.4's history list, e.g. BW9.2/9.3's card-content bumps); `catalog
> .golden.json` regenerated (`m1Stub()` embeds the real Leadership card library, so its own hero
> entries changed too).
>
> **BW10.5 — Gantrithor's on-destruction trigger.** New `Ability.OnDestructionDestroyEnemyOnPlanet()`
> (§9.2, Gantrithor's own `GrantsHero.abilities` entry — real `Catalog` content, bumping
> `CatalogExporter.CATALOG_SCHEMA_VERSION` 60→61) and a new `HeroRetaliationTarget` sealed interface
> (`engine.state`, not `engine.command` — needed by both `Command` and `Event`, which
> `docs/architecture.md §9` keeps from depending on each other, unlike `CollateralDamageChoice`'s own
> `Command`-only three-way choice). New `Frame.HeroRetaliationFrame` (§8.2) — genuinely unlike every
> other frame this doc lists: it isn't scoped to one enclosing frame type, since the trigger ("when
> this hero is destroyed") can fire from combat, Consume, a Retreat/Event-card unit-limit overflow, a
> voluntary destroy, or a Build order's tech-required destroy cost — it's pushed directly above
> whatever frame was on top at the moment of destruction. Two new commands (§3.13)
> `ChooseHeroRetaliationTarget`/`DeclineHeroRetaliation`, two new rejections (§4)
> `NoHeroRetaliationPending`/`HeroRetaliationTargetNotEligible`, four new events (§5.10)
> `HeroRetaliationPending`/`HeroRetaliationImpossible`/`HeroRetaliationTargetDestroyed`/
> `HeroRetaliationDeclined`. New `HookPoint.HERO_ON_DESTRUCTION` (§9.2), classified for
> `HookRegistry` exhaustiveness only, read directly by the new `engine.query.HeroRetaliationQuery`.
>
> The trigger detection itself is **not** threaded into each individual unit-destruction site (there
> are over a dozen across `BattleAbilityDecider`/`BattleOutcomeDecider`/`SkirmishResolutionDecider`/
> `BuildDecider`/`EventCardDecider`/`Decider`) — instead, `Decider` gained one shared
> `appendHeroRetaliationTriggers` post-processing step, run once against the finished event batch at
> both of its own cascade seams (`decide`'s own dispatch result, and `runAutoTransitions`'s own each-
> iteration `step`): it scans the batch for any `Event.UnitDestroyed` naming a hero carrying
> `OnDestructionDestroyEnemyOnPlanet`, and appends the resulting `HeroRetaliationPending`/
> `HeroRetaliationImpossible` at the very end, after every other event that batch produced. Appending
> anywhere earlier would risk pushing `Frame.HeroRetaliationFrame` out from under a later event in
> the same batch that still assumes the previous top frame (`BattleApplier.replaceBattleFrame`, for
> one) — proved directly by `BattleDeciderTest
> .useConsumeDestroyingGantrithorTriggersHisOwnRetaliation`. Two sites structurally can never trigger
> it regardless: splash (`HERO-BW-060` already excludes heroes from `splashCasualtyCandidates`) and
> every `ForcesOpponentToDestroyMatchingUnit`/`SpawnBroodling` candidate site (`HERO-BW-070`/D3's own
> uniform hero-exclusion filter, `UnitPredicateQuery.matches`). `HERO-BW-050`'s own destroy-a-
> friendly-figure fallback (`Event.HeroPlaced.destroyedForFigure`) bundles its destruction into a
> non-`UnitDestroyed` event and so isn't scanned either — a real gap in principle, but Gantrithor (a
> Carrier) can never be that fallback's own target: the only `GrantsHero` card printing a Carrier
> figure is Gantrithor's own, so the fallback can only ever fire while placing Gantrithor himself,
> before he exists to be destroyed for.
>
> **BW10.6 — Sarah Kerrigan.** `LeadershipCardEffect.GrantsHero` (§9.2) grows two trailing fields:
> `suppressedTraits` (a `PVector<Ability>` of printed traits this hero instance lacks — Kerrigan's
> own Infested Terran figure prints `Ability.Sacrifice`, but her granting card lists it as absent,
> filtered out at `SkirmishResolutionDecider#innateAbilitiesFor` alongside the ordinary printed-
> ability pool, F3's seam) and `freeResearchTechName` (an `Optional<String>` naming the Technology
> design her own "you may then research ... for free" clause offers). `Ability
> .UsesMajorCombatCardValues` (data-only since BW10.3) is wired into `CombatValueRules
> .finalValues`'s own `majorUsed` computation — standard cards only, per D4, since a Reinforcement
> card's own eligibility already comes from `UnitIconSet.Hero` matching. `CatalogExporter
> .CATALOG_SCHEMA_VERSION` 61→62 (Kerrigan's own `GrantsHero` entry gaining real content in all
> three new fields).
>
> The free-research offer is a genuinely new gain-time pending decision, opened only once the hero
> actually takes the field (`Command.PlaceHero`'s own tail, never on the D2 "spent, not refused"
> path) and only when at least one copy of the named design still remains in `Player
> .technologyDeck` (mirroring D2's own "nothing to offer, nothing opens" reasoning): new
> `Frame.RegroupingFrame.pendingFreeHeroResearch` (§8.2, a ninth pending-choice roster, the same
> "legacy constructor defaults it to empty" compatibility shape every earlier one already
> established), two new commands (§3.14) `ResearchFreeHeroTechnology`/`DeclineFreeHeroTechnology`,
> one new rejection (§4) `NoFreeHeroResearchPending`, three new events (§5.10)
> `FreeHeroResearchPending`/`TechnologyGrantedByHeroGain`/`FreeHeroResearchDeclined` —
> `TechnologyGrantedByHeroGain` reuses `ResearchDecider`'s own `RCH-BG-060` routing (`Technology
> Purchased`/`TechnologyGrantedByEventCard`'s shared shape) but carries no payment fields at all,
> since this grant is never anything but free. Gates Step 10 the same way `pendingHeroPlacements`
> already does, for the same reason (the offer opens well before Step 9).
>
> **BW10.7 — Torrasque.** `LeadershipCardEffect.GrantsHero` (§9.2) grows a fifth field,
> `respawnsAtEndOfRegrouping` (a `boolean`, `true` only for Torrasque's own card) — "at the end of
> each Regrouping Phase, if Torrasque is not in play, you may place him in an area containing 1 of
> your bases or Overmind tokens." Reuses `HERO-BW-020`/`050`'s own gain procedure (any unbuilt
> figure, or `HERO-BW-050`'s destroy-a-friendly fallback) with a narrower area predicate
> (`LeadershipChoiceQuery.isBaseOrOvermindInstallationArea`, a friendly base or the player's own
> Overmind installation, in place of `Command.PlaceHero`'s "any friendly area"). Rides the same
> end-of-Regrouping roster shape `pendingWarpGateRelocationChoices`/`pendingUndepleteChoices` already
> use, opened the instant Step 9 begins and gating Step 10: new `Frame.RegroupingFrame
> .pendingHeroRespawn` (§8.2, a tenth pending-choice roster, the same "legacy constructor defaults it
> to empty" shape every earlier one established), two new commands (§3.10) `RespawnHero`/
> `DeclineHeroRespawn`, two new rejections (§4) `NoHeroRespawnPending`/
> `AreaLacksBaseOrOvermindInstallation`, three new events (§5.10) `HeroRespawnChoiceOpened`/
> `HeroRespawned`/`HeroRespawnDeclined` — `HeroRespawned` is not a reused `HeroPlaced`, since it
> drains a different roster (a genuine fold-behavior difference, the same reasoning
> `HeroBattleWideBonusGranted`'s own split from `BattleWideBonusGranted` already gives).
> `CatalogExporter.CATALOG_SCHEMA_VERSION` 62→63 (the new field, plus real content — `true` — on
> Torrasque's own entry).
>
> **BW10.8 — The Norad II's own Combat-deck search.** `LeadershipCardEffect.GrantsHero` (§9.2)
> grows a sixth field, `searchesCombatDeckForOneCard` (a `boolean`, `true` only for The Norad II's
> own card) — "Then search your deck for any one Combat card and place it in your hand. Then
> reshuffle your deck." Opened by `Command.PlaceHero`'s own tail the instant he actually takes the
> field, the same juncture `pendingFreeHeroResearch` opens at (BW10.6), and only when at least one
> card remains in `Player.combatCardDrawPile` — never emitted when the pile is empty, D2's own
> "nothing to offer, nothing opens" reasoning. Mandatory once opened, unlike the free-research
> offer — the printed text carries no "may" — so there is no decline command. New `Frame
> .RegroupingFrame.pendingCombatDeckSearch` (§8.2, an eleventh pending-choice roster, the same
> "legacy constructor defaults it to empty" shape every earlier one established), one new command
> (§3.15) `SearchCombatDeck(player, card)`, two new rejections (§4) `NoCombatDeckSearchPending`/
> `CardNotInCombatDeckDrawPile`, two new events (§5.10) `CombatDeckSearchPending`/
> `CombatCardSearchedByHero` — the latter is not a reused `TechnologyGrantedByHeroGain`, since
> "your deck" names the draw pile alone and never merges in the discard pile the way a technology
> grant's `COMBAT_DECK` routing does. Decision D11: unlike an ordinary hand/draw-pile fact, this one
> hero can see his own otherwise-always-blanked `combatCardDrawPile` while his own search is
> pending — `PlayerView`/`EventRedactor` (§7/§6) unredact it for him alone, re-redacting the moment
> the search resolves; `LegalCommandGenerator` enumerates the real pile only for that same viewer,
> so the reveal happens in exactly one place rather than leaking implicitly through the legal-move
> list too. `CatalogExporter.CATALOG_SCHEMA_VERSION` 63→64 (the new field, plus real content —
> `true` — on The Norad II's own entry).
>
> **BW10.9 — Cerebrate Doggath.** One new `LeadershipCardEffect` variant,
> `PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay(InstallationDefId installation)`
> (§9.2) — "Place your Cerebrate token in any friendly area. While the token is in play, you may
> place 1 free order at the start of each Planning Phase, not counted against your limit of 4."
> Unlike The Overmind/Warp Gate's Setup-time placement (BW4.4), this card resolves mid-game, so the
> installation-placement decision opens right at reveal, reusing `INST-BW-010`…`050`'s own
> `Event.InstallationDecisionPending`/`Command.PlaceInstallation` machinery — but against a new
> `Frame.RegroupingFrame.pendingInstallationDecision` (§8.2) rather than `Frame.SetupFrame`'s field
> of the same shape, so both `PlaceInstallation` (§3.10) and the `InstallationDecisionPending`/
> `InstallationPlaced` events (§5.10) now resolve against whichever frame is at the stack head.
> Step 10 gates on this roster draining, the same "opened well before Step 9, must still survive
> every step-advance" shape `pendingHeroPlacements` (BW10.1) established — including a gap-fix to
> `RegroupingApplier.applyRegroupingStepAdvanced`, which threaded every other pending-choice roster
> through a step advance already but was still silently dropping this one before the fix. The free
> order itself is no new roster: `RegroupingDecider`'s Step 10 schedule construction (`decide`,
> never `Applier`) prepends the card's own holder to the fresh round's placement schedule ahead of
> the ordinary clockwise cycle, read live off `Player.chosenLeadershipCards` and whether the
> installation is still on the board (`LeadershipChoiceQuery.cerebrateFreeOrderGrantHolder`) —
> "while the token is in play" needs no separate flag. New `Catalog` content
> (`installations()` gains a fourth entry, `CatalogFixtures.CEREBRATE_TOKEN`) bumps
> `CatalogExporter.CATALOG_SCHEMA_VERSION` 64→65.
>
> **BW10.10 — Hasten The End.** One new `LeadershipCardEffect` variant, `DrawsEventCards(int count)`
> (§9.2) — "Draw the top 4 cards from the Event deck." Resolved entirely at reveal: no new command,
> event, rejection or frame field. `ChooseLeadershipCard`'s reveal emits one ordinary
> `EventCardDrawn` per card (§5), top of the deck first, capped at the deck's remaining size (the
> Event deck is never reshuffled, `SET-BG-070`). The cards are filed `DrawnUnread` exactly like an
> Execution-Phase Event-card draw, so they are read (`EventCardsRevealedToOwner`) and playable at
> the same Regrouping Phase's own Step 9. A draw that reaches a new stage's cards changes
> `LeadershipChoiceQuery.currentStage` for later Regrouping Phases only; the Step 5 in progress
> closes normally. `CatalogExporter.CATALOG_SCHEMA_VERSION` 65→66 (the new variant, plus Hasten
> The End's own catalog entry populating its `effects` field).
>
> **BW10.12 — Tactical Mastery.** One new `LeadershipCardEffect` variant,
> `PlacesConquestPointTokensAtResolution(int tokens)` (§9.2) — "Take the 2 special conquest point
> tokens and place them in any 2 areas not already containing conquest points. An area containing 1
> of these tokens is considered to provide 1 conquest point." `GameState` gains a 17th field,
> `conquestPointTokens: PMap<ConquestPointTokenId, ConquestPointToken>` (§8.1, §8.3, §8.6), shaped
> after `guardTokens`. At reveal the card emits `ConquestPointTokenPlacementPending(player, card,
> tokens)` (§5.10; the printed 2, capped by how many areas could still take one) and the Regrouping
> cascade **holds at Step 5** until the debt is paid with one `PlaceConquestPointToken(player,
> planet, areaIndex)` per token (§3.16), so the tokens already count toward that same phase's Step 6
> gain. No new frame field: the debt is derived live from the chosen card and the tokens already
> placed (`LeadershipChoiceQuery.conquestPointTokensOwed`), so `ConquestPointTokenPlacementPending`
> folds nothing. Two new rejections (§4): `NoConquestPointTokenPlacementPending`,
> `IllegalConquestPointTokenArea`. Every "provides conquest points" reader goes through one overlay,
> `RegroupingQuery.conquestPointValue` (printed value + tokens): Step 6's tally (`REGR-BG-110`) and
> the `CONQUEST_POINT` Special Victory filter (Kerrigan's *A New Power Rising*). `WIN-BG-030`'s
> "most areas controlled" tiebreaker counts areas, not points, so it is unaffected. Catalog content
> bumps `CatalogExporter.CATALOG_SCHEMA_VERSION` 68→69.
>
> **Step 7 skirmish-pipeline refactor, Part 2** (standalone, between BW10.9 and BW11 —
> `docs/plans/refactor-skirmish-pipeline-plan.md`). The only contract change since BW10.9, and the
> one place where the per-milestone notes above are now out of date: `PendingBattleDecision
> .SkirmishResolution`'s three per-keyword `Optional<BattleSide>` pause facets
> (`awaitingEndOfDestroyChoice`, `awaitingCollateralDamageChoice`, `awaitingForcedDestroyChoice`,
> introduced by M9.3/BW8.3/BW8.6 respectively) are replaced by one
> `Optional<AbilityPause>` slot carrying a `Kind`, a `BattleSide` and an `abilityIndex` (§8.2). The
> three `*Awaited` events each gained a trailing `abilityIndex`, and `ForcedDestroyChoiceAwaited`'s
> `ON_CARDS_REVEALED` half split out into a new `PreValueForcedDestroyChoiceAwaited` (§5.9);
> `RechargeChoiceResolved`'s `Applier` fold, previously a no-op, now clears
> `awaitingRechargeChoice`. Where the notes above describe those facets or that no-op, §5.9 and
> §8.2 are authoritative.
>
> **BW10.13 — Khala Devotee** (`docs/plans/bw10-heroes-stage-two-leadership-plan.md` §5 BW10.13,
> Decision D10) — "At the end of each Planning Phase, you may choose an order stack. Take the
> bottom order token from that stack and place it on the top." A new marker effect,
> `LeadershipCardEffect.MayRotateOrderStackAtPlanningPhaseEnd`, on the card's own catalog entry
> (`CATALOG_SCHEMA_VERSION` 66→67). The Planning Phase gains a last end-of-phase step: once every
> ordinary placement *and* every Unexpected Action choice is done, `decide` opens
> `Event.OrderStackRotationChoicesOpened` (a new `Frame.PlanningFrame.pendingOrderStackRotationChoices`
> roster, §8.2) instead of `ExecutionPhaseBegan` whenever a player keeps the card in his play area.
> Two new commands, `Command.RotateOrderStack`/`DeclineOrderStackRotation` (§3.2), two new events,
> `Event.OrderStackRotated`/`OrderStackRotationDeclined` (§5.2), and one new rejection,
> `Rejection.NoOrderStackOnPlanet`. All fully public: a stack's token backs and order are visible
> to everyone (`PLAN-BG-060`) and no token's face is revealed.
>
> **BW10.11 — Make Do With Little.** One new marker `LeadershipCardEffect` variant,
> `GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules()` (§9.2) — "Each time you
> execute a Build order, you may build 1 free worker or transport. Each of your R&D and Supply
> modules are treated as 2 modules of the same type." Both halves are read live off
> `Player.leadershipCardsInPlayArea` (`LeadershipChoiceQuery.hasMakeDoWithLittle`). The free build
> is two new commands (§3.4) `BuildFreeWorker(player, order)`/`BuildFreeTransport(player, order,
> route)` — `BuildWorkers`/`BuildTransport`'s own `UNITS`-step, friendly-base, route and
> component-limit checks at no cost — two new rejections (§4) `NoFreeBuildGranted`/
> `FreeBuildAlreadyUsed`, one new event (§5.3) `FreeBuildClaimed(order)` (redacted to
> `FreeBuildClaimed(owner)`) always followed by an unpaid `WorkersBuilt`/`TransportBuilt`, and one new
> trailing `Frame.BuildFrame.freeBuildUsed` (§8.2; the 9-arg legacy constructor defaults it to
> `false`). The module doubling (Decision D9) is a new derived read,
> `ModuleQuery.effectiveModuleCount`, at the two sites a module's *ability* is read — the Supply
> unit-build-limit bump (`MOD-BG-020`; `ConstructionQuery.unitBuildLimit` now takes `state`/`catalog`)
> and the R&D special-order allowance (`MOD-BG-030`/`SPO-BW-035`'s `SpecialOrderQuery.poolCapacity`)
> — while `Player.moduleCounts`, `MOD-BG-010`'s module-space cap and the component limits keep the
> raw count. Citation-only gap-fix alongside: a Brood War `ModuleSpaceExhausted` now cites
> `MOD-BW-110` (the Brood War sheets' larger module-space cap every module type shares) instead of
> `MOD-BG-010`. Catalog content bumps `CatalogExporter.CATALOG_SCHEMA_VERSION` 67→68.
>
> **BW11 (Zerg Stage III Leadership cards)** (`docs/plans/bw11-zerg-stage-three-leadership-plan.md`,
> `LEAD-BW-050`) — The Overmind's The Swarm Flies/Teeming Spawn and Kerrigan's Subtle
> Influence/Deathblow. Four new `LeadershipCardEffect` variants (§9.2,
> `CATALOG_SCHEMA_VERSION` 69→70); two new `LeadershipCardResolution` variants,
> `DestroysTransports`/`ChoosesPlanet` (§8.2), chosen at commit time like Emperor Arcturus I's own
> targets and re-checked at reveal; a new public `Player.armedLeadershipCards` map (§8.3) holding a
> card's "next Planning/Action Phase" effect until `decide` expires it; four new events (§5.10)
> and two new rejections (§4). `ExecuteOrder`'s existing `starEffectiveType`/`starTreatAsSpecial`
> fields gain a second legal use (Deathblow, §3.17), and Teeming Spawn runs a token-less Build
> order whose `PassBuildStep`s address a synthetic `OrderId` (§3.17). Terran and Protoss
> Stage III are separate work.
>
> **BW11 (Terran Stage III Leadership cards)** (`docs/plans/bw11-terran-stage-three-leadership-plan.md`,
> `LEAD-BW-050`) — Raynor's Psi-Disruptor/To The Bitter End and Mengsk's Scorched Earth
> Policy/Terran Civilization. Four new `LeadershipCardEffect` variants (§9.2). Terran Civilization
> lists two effects, the Zerg slice's `MayExecuteRevealedOrdersAsSpecialNextActionPhase(BUILD)` and
> the new `GrantsTopLevelBuildings()`; `LeadershipDecider` now resolves every effect a card lists,
> in order, rather than only the first. `Frame.RegroupingFrame` gains `pendingFreeUnitPlacement`
> and `pendingPsiDisruptor` (§8.2), drained by three new commands (§3.18)
> `PlaceFreeLeadershipUnit`/`ChoosePsiDisruptorPlanet`/`RetreatFromPsiDisruptor`; five new
> rejections (§4) and ten new events (§5.10), all public. Scorched Earth Policy's Collateral Damage
> clause pools into its holder's battles through `BattleQuery.playAreaAbilitiesFor`. `CatalogExporter.CATALOG_SCHEMA_VERSION`
> 70→71.
>
> **BW11 (partial) — the four Protoss Stage III Leadership cards**
> (`docs/plans/bw11-protoss-stage-three-leadership-plan.md`). Four new `LeadershipCardEffect`
> variants (§9.2) for The Will Of The Conclave, Destiny, Return To Aiur and Ultimate Sacrifice; all
> four are one-time abilities (`LEAD-BW-010`) that take effect the instant they are revealed
> (`LEAD-BW-050`). Two shared Stage III seams the other races' cards can reuse:
> `Frame.RegroupingFrame.leadershipCardsRevealedThisPhase` (every card revealed at this Regrouping
> Phase's Step 5, installed by `LeadershipCardsRevealed`'s own fold) and
> `Frame.RegroupingFrame.pendingLeadershipCardResolutions` (a generic post-reveal choice roster,
> opened by `Event.LeadershipCardResolutionPending`; Step 5 does not advance until it drains). New
> `Frame.PlanningFrame.doubleOrderPlacers` and `GameState.transportImmunity` (§8.1/§8.2), three new
> commands (§3.19), two new rejections (§4) and eight new events (§5.10), all fully public.
> `RegroupingStepAdvanced`'s fold now carries every pending roster over through the new
> `RegroupingFrame.withStep`. `CatalogExporter.CATALOG_SCHEMA_VERSION` 71→72 (real `effects`
> content on the four cards).
>
> **BW11 (Brood War Event cards — shared seam)** (`docs/plans/bw11-brood-war-event-cards-plan.md`,
> `SET-BW-009`/`SET-BW-065`) — the seven Brood War Event cards join the catalog (ids 71–77, every
> base-game card keeps its id) with `EventCardDef` gaining a trailing `availability:
> ComponentAvailability` (`BOTH` for every base-game design, `BROOD_WAR_ONLY` for the seven), and
> `Catalog` gaining a trailing 22nd component, `broodWarEventDeckRemovalCounts` (§9.1). Under Brood
> War the Event deck now holds them and removes `SET-BW-065`'s counts instead of `SET-BG-060`'s, so
> `RedactedEvent.EventDeckAssembled.deckSize` grows accordingly. Their effects land card by card;
> until a card's own effect is authored, executing it resolves with no immediate effect (its
> `effects` list is empty). `CATALOG_SCHEMA_VERSION` 72→73.
>
> **BW11 (Encrypted Data Chip, Xel'Naga Artifact)** — one new `EventCardEffect` variant,
> `GrantsResourceTokensThenOffersFreeRaceTechnology` (§9.2), and one new `EventCardResolution`,
> `ReceiveResourceTokensAndFreeTechnologyChoice` (§3.8.1); both cards reuse `Event.ResourceTokensGranted`
> and `Event.TechnologyGrantedByEventCard` unchanged. `CATALOG_SCHEMA_VERSION` 73→74.
>
> **BW11 (Desperate Measures)** (`docs/plans/bw11-brood-war-event-cards-plan.md` §4) — new
> `Command.UseDesperateMeasures` and `Event.DesperateMeasuresUsed`: with one of your gold orders
> revealed, discard your play-area Desperate Measures card to execute it past the Special Order
> Pool gate (`SPO-BW-035`), its token returning to your unused orders. New
> `EventCardEffect.ExecutesRevealedSpecialOrderOutsidePool()` on the card's catalog entry.
> `CATALOG_SCHEMA_VERSION` 74→75.
>
> **BW11 (Subtle Planning)** (`docs/plans/bw11-brood-war-event-cards-plan.md` §4) — new
> `EventCardEffect.DefersOwnLeadershipChoiceUntilOthersReveal()` (§9), `Command.UseSubtlePlanning`
> (§3.10) and `Event.SubtlePlanningUsed` (§5.10, fully public). It fills
> `PendingLeadershipChoice.deferred` (§8.2): the holder steps out of a Regrouping roster, the others
> reveal and resolve, then a second `LeadershipChoiceOpened` re-opens the roster for him alone.
> `CATALOG_SCHEMA_VERSION` 75→76.
>
> **BW11 (Heroic Strategy)** — the Stage II Strategy card's effect is
> `EventCardEffect.GrantsBattleAbilities(PVector<Ability> abilities)`: while it is its holder's
> active Strategy card, its `Ability.GrantsCollateralDamage` pools into every skirmish he fights,
> gated by three new `GainCondition` variants (`AnyOf`, `ExceedsOpposingHealthBy`,
> `OwnFrontLineIsAnyHero`, §9.2). `Skirmish` gains a trailing `revealedFinalHealth` (§8.4), folded
> from `Event.SkirmishCardsRevealed`. No new `Command`/`Event`/`Rejection`: a triggered grant reuses
> `Event.CollateralDamageChoiceAwaited`/`Command.ChooseCollateralDamageTarget` (since replaced, see the
> next paragraph). `CATALOG_SCHEMA_VERSION` 76→77.
>
> **Gap-fix (Collateral Damage timing, `KEY-BW-240`)** — per Timo's rules reference
> (`docs/reference/Ambiguous_rules_HQ_revised.pdf`, "Collateral Damage Timing"), Collateral Damage is
> checked for and triggered after **all** skirmishes are resolved, not after each one. A skirmish now
> only records the trigger: `Event.CollateralDamageChoiceAwaited` is gone, replaced by
> `CollateralDamageTriggered(order, triggered)` (appends to the new trailing
> `Frame.BattleFrame.triggeredCollateralDamage: PVector<TriggeredCollateralDamage>`, §8.4) and
> `CollateralDamageResolved(order, resolved)` (removes one entry, after the chosen destruction or on
> its own when the trigger fizzles). Once every skirmish has resolved, the queue is settled before
> Step 8 opens — the attacker's entries before the defender's (`BTL-BG-220`) — each one re-checking
> that its front line was not destroyed at any point during the step and that a target is still
> there. `PendingBattleDecision.AbilityPause.Kind.COLLATERAL_DAMAGE` is removed: Collateral Damage
> never parks a skirmish. `Command.ChooseCollateralDamageTarget`'s shape is unchanged. No catalog
> change.
>
> **BW11 (Fortified Position)** (`docs/plans/bw11-brood-war-event-cards-plan.md` §4) — the card's
> "immediately execute a Defend order" runs from Regrouping Step 8. New `EventCardEffect
> .ExecutesDefendOrder()` and `EventCardResolution.DefendOrderChoice(PlanetId planet, int
> areaIndex)` (§3.8.1): `PlayEventCard` emits the ordinary `Event.DefendOrderBegan`, which now opens
> `Frame.DefendFrame` above the `Frame.RegroupingFrame` too, and the holder finishes with the
> unchanged `MoveUnitForDefend`/`TransportUnitForDefend`/`PassDefendMoveUnits` (§3.11). Wire
> change: `Frame.DefendFrame` gains a leading `PlayerId player` field (§8.2), since the Event card
> leaves no other trace of whose Defend order it is. `GuardTokenPlaced` marks `Frame.PlanningFrame
> .usedDefendOrderThisPhase` only when it pops back to a Planning frame. `CATALOG_SCHEMA_VERSION`
> 77→78.
>
> **BW11 (Inspiring Leadership)** (`docs/plans/bw11-brood-war-event-cards-plan.md` §4) — the Stage
> III Event card gets `EventCardEffect.ExecutesUnusedStageIILeadershipCard()`. `PlayEventCard`
> carries a new `EventCardResolution.ExecuteLeadershipCardChoice(card, placements)` (§3.8.1) naming
> one of your own unused Stage II Leadership cards plus any board placement its effect makes, and
> emits the new `Event.UnusedLeadershipCardExecuted` (§5.10) before the card's ordinary Stage II
> resolution events. The executed card joins `Player.chosenLeadershipCards` (and
> `leadershipCardsInPlayArea` when it stays in play), so a player can now hold two Stage II cards;
> `Command.RespawnHero`, `ResearchFreeHeroTechnology` and `SearchCombatDeck` find their card by the
> hero clause they serve. `CATALOG_SCHEMA_VERSION` 78→79.
>
> **BW12/BW13 — the optional rules and game modes** (`docs/plans/bw12-optional-rules-plan.md`,
> [§3.20](#320-the-optional-rules-and-game-modes-bw12bw13)). Every option now
> does what the rulebook says; before, all of them were accepted and ignored. New commands
> `ExecuteOrderRemovingToken` and `TakeOwedResourceTokens`; rejections `AreaHeldByTeammate` and
> `SpecialOrderTokenNotRemovable`; events `FactionDealt`, `UnplacedPlanetsReturned`,
> `SpecialOrderTokenRemoved`, `EventDeckRebuilt`, `ResourceTokensOwed`, `OwedResourceTokensTaken`,
> `EliminatedPlayerPiecesRemoved` (§5.11); `SetupStep.PLACE_PLANETS_ROUND_3`; trailing fields
> `Player.lostComponents` and `Frame.RegroupingFrame.owedResourceTokens`. `GameState.newGame` throws
> for a `Ruleset` whose `violation(playerCount)` is present. `viewFor`/`legalCommands` on a brand-new
> game now answer as if Setup's automatic opening steps had already run (§2). `Aldaris` is recognised
> by faction, not by a seat called "aldaris", so `WIN-BG-110`/`120` apply in real games.
> `DeclineEventCards` may pass up a card drawn by Accelerated Progress. No catalog change.
>
> **BW14 — scenarios** (`docs/plans/bw14-scenarios-plan.md`, [§3.21](#321-scenarios-bw14)): The Quest
> for Uraj & Khalis, Eye of the Storm, Desperate Alliance and Trump Card, which needs the new `Engine`
> method `actingAs` (§2) and adds a player without a seat to `GameState.players`. The
> placeholder `Variant.SCENARIO` is gone, each scenario is a `Variant` of its own. New commands
> `PickUpScenarioItem`, `ChooseScenarioEventCards`, `RepairBunker`; rejections in §4; events in §5.12;
> `GameState.scenarioItems`; `SetupFrame.pendingStartingForces`; `ResearchFrame.bunkerRepaired`;
> `EventCardLocation.SetAside`; `VictoryResolution.Scenario`. Changed for every game:
> `PlanningPhaseBegan` leads with `round` and `Flow.round` now counts up;
> `PlaceStartingForces.transportRoute` is an `Optional`; `StartingForcesPlaced` ends with `heroes`.
> No catalog change.
>
> **Giving up** ([§3.22](#322-giving-up)): command `Forfeit`; rejection `NotInTheGame`; events
> `PlayerForfeited` and `PlanningTurnsDropped`; `EliminatedPlayerPiecesRemoved` ends with `bases`;
> `GameState.forfeited`. `GameOverFrame` is now always the only frame on the stack. No catalog change.
>
> **Own unused orders:** `PlayerView` ends with `unusedOrders` and `unusedSpecialOrders` (§7), the
> viewer's own order tokens left per type. No catalog change.
>
> **Undo** ([§3.23](#323-undo)): `Variant.UNDO`, which goes with every other variant; command `Undo`;
> rejection `NothingToUndo`; events `UndoPointSet`, `UndoPointsCleared` and `MoveUndone`;
> `PlayerView.undoableMoves`; `GameState.undoPoints`. No catalog change.
>
> **Excess units:** the attacker now chooses which units he loses when they cannot retreat; the
> engine used to pick. Command `DestroyExcessUnits`; rejection `NoExcessUnitLossPending`; event
> `ExcessUnitLossPending`; `PendingBattleDecision.ExcessUnitLoss`. No catalog change.
>
> **Unused orders** (`EXEC-BG-055`): a Build or Mobilize order that did nothing ends with
> `EventCardDrawn` before its `OrderReturned`, whose `toSpecialOrderPool` is `false`. `PassResearchStep`
> is refused at `COMBAT_CARDS`. `BuildFrame` ends with `workersAndTransportsBuilt`, and `PlayerView` with
> `endingOrderDrawsEventCard`. `LiftBase` needs a moved unit first; rejection `NoUnitMovedYet`. No catalog
> change.
>
> **AIs choose last** ([§3.24](#324-ais-choose-last)): `Variant.AI_FACTIONS_LAST`, which goes with every
> other variant; command `MoveFactionChoice`; rejection `FactionChoiceNotMovable`; event
> `FactionChoiceMoved`; `SetupFrame.choosingFactionLast`. No catalog change.
>
> **Teams choose factions** (§3.20): `Variant.TEAMS_CHOOSE_FACTIONS`. No new command or event, no catalog change.
>
> **Faster Survival** (§3.20): `Variant.FASTER_SURVIVAL`. No new command or event, no catalog change.
> **Ambiguous rules and official FAQ:** new event `ExtraEventCardExecutionChanged`; rejections
> `MindControlledUnitUsesOwnersDeck` and `TeamWouldHoldEveryArea`; `RegroupingFrame.extraEventCardExecution`,
> `Skirmish.eligibleReinforcements`, `SkirmishResolution.withdrawalAbility`, `TriggeredSplash.CardTriggered.owner`, `TriggeredSplash.CardTriggered.skirmishIndex`.
> Changed rules: several End Draws Near cards carry one resolution between them; `UseDefensiveModule`
> also within one skirmish; `PlaceReinforcementCard` on a mind-controlled unit's deck card; the defender
> withdraws first. No catalog change.
>
> Rule IDs like `PLAN-BG-040` reference [`rules.md`](rules.md).
>
> **Keeping this current:** this document has no build-time check keeping it honest — nothing
> fails if it drifts from the actual `Command`/`Event`/`Rejection`/`PlayerView`/`GameState`/
> `Catalog` shapes. Updating it is a required step of closing out any milestone that changes the
> contract, not optional cleanup — see `CLAUDE.md`'s "Conventions" and "Closing out a milestone".

---

## 1. Core concepts (read this first)

The engine is a **pure, deterministic, serializable reducer**. There is no networking and no
session concept — those belong to the [server](../../server). Everything is
immutable Java `record`s and `sealed interface`s; all cross-entity references are **IDs, never
object pointers**.

```
            ┌─────────────────────────────────────────────────────────┐
  Command ─▶│  Engine.reduce(state, command)                          │─▶ ReduceResult
            │     = Decider.decide(...)   → events | Rejection         │    ( Reduced{state,events}
            │       then fold each event through Applier.apply(...)    │      | Refused{rejection} )
            └─────────────────────────────────────────────────────────┘
                         │ full GameState (authoritative, unredacted)
                         ▼
            ┌─────────────────────────────────────────────────────────┐
  PlayerId ─▶│  Engine.viewFor(state, player)      → PlayerView        │  (bootstrap / reconnect)
  PlayerId ─▶│  Engine.legalCommands(state, player) → List<Command>    │  (what a seat may do now)
  Event    ─▶│  EventRedactor.redact(event, player) → RedactedEvent    │  (steady-state deltas)
            └─────────────────────────────────────────────────────────┘
```

The five **non-negotiable properties** that shape the whole contract:

1. **Deterministic** — `reduce` is a pure function of `(state, command)`. All randomness flows
   through a seeded `Rng` carried *inside* state; an event that consumed randomness carries the
   advanced generator on `Event.rngAfter()`.
2. **Serializable** — state is normalized, ID-keyed records; relationships are IDs. Any state can be
   serialized, stored, and reloaded to an `equals` copy.
3. **Replayable** — folding the command log back through `reduce` regenerates state exactly.
4. **Per-player visibility** — hidden information (face-down orders, secret cards, deck order, the
   RNG) is **stripped on the way out** by the view projector, never in the reducer. The reducer
   always operates on full state. A UI must render from the **redacted** channel (`PlayerView` +
   `RedactedEvent`), never the raw `GameState`.
5. **Events are self-sufficient** — every `Event` carries enough that a client *could* update its UI
   from the event alone, without re-running game logic.

### How a client stays current

- **Bootstrap / reconnect:** call `viewFor(state, me)` → a `PlayerView` snapshot (redacted). Render
  the whole board from it.
- **Steady state:** consume the stream of `RedactedEvent` deltas (each the redacted form of one
  `Event` the reducer emitted) and animate/patch your local model. The redacted view and the
  redacted event stream are produced by the **same** redaction mechanism, so they never disagree.
- **Deciding what's actionable:** call `legalCommands(state, me)` → the exact list of `Command`
  objects this seat may submit right now. This drives buttons/affordances, bots, and validation.

Setup's opening steps (first player, a random faction deal) need no command. On a brand-new game
`viewFor` and `legalCommands` already show their outcome, while their events still lead the first
accepted command's event list, so a client must tolerate events its bootstrap view already contains.

---

## 2. The `Engine` facade

`interface engine.Engine` — the single entry point. One implementation, `EngineImpl`, constructed
with the one `Catalog` instance (see [§9](#9-catalog--static-game-data)).

| Method | Signature | Returns | Notes |
|---|---|---|---|
| `reduce` | `ReduceResult reduce(GameState state, Command command)` | `ReduceResult` | Pure. Applies one command. Never mutates `state`. |
| `viewFor` | `PlayerView viewFor(GameState state, PlayerId player)` | `PlayerView` | Redacted snapshot for bootstrap/reconnect. |
| `legalCommands` | `List<Command> legalCommands(GameState state, PlayerId player)` | `List<Command>` | Every command `player` may legally submit now, except `Forfeit` (§3.22), which is always open to them, `Undo` (§3.23), which `PlayerView.undoableMoves` announces, and `MoveFactionChoice` (§3.24), which is not a player's move. |
| `actingAs` | `PlayerId actingAs(GameState state, PlayerId seat)` | `PlayerId` | Whose decisions the player at `seat` makes now: his own, except in Trump Card (§3.21). Ask `viewFor` and `legalCommands` for this player, and accept his commands from `seat`. |

### `ReduceResult` (`sealed interface engine.ReduceResult`)

The outcome of `reduce`. Exactly one of:

| Variant | Components | Meaning |
|---|---|---|
| `Reduced` | `(GameState state, List<Event> events)` | Command accepted. `state` is the next authoritative state; `events` are the ordered deltas that produced it (redact each per-viewer before sending to a client). |
| `Refused` | `(Rejection rejection)` | Command rejected. `state` is unchanged. `rejection` is the typed reason (see [§4](#4-rejections-why-a-command-was-refused)). |

`reduce` internally runs `Decider.decide` (all rule evaluation) and, if accepted, folds each
returned event through `Applier.apply` (a mechanical state fold) in order. `ReduceResult`
deliberately carries **no** "what's legal next" field — that is always a separate `legalCommands`
call.

### `legalCommands` contract

Returns a `List<Command>` of fully-formed, ready-to-submit command objects (with concrete IDs /
indices / payment stubs filled in). The property the test suite enforces: **every command offered
is accepted by `reduce`, and every command `reduce` would accept was offered.** Note it does *not*
enumerate the combinatorial payment space for construction commands — those are offered as
representative shapes; the client fills in the exact `payment` map. Their `useSpecialDiscount` flag
*is* enumerated, though, so a special Build order's construction candidates appear at both prices
(see §3.4). The one canonical payment per price does force mine (`RES-BG-070`…`100`) when, and only
when, nothing else can cover that price — so an item affordable only by depleting a card is still
offered rather than silently missing (see §3.4). Empty list ⇒ this seat has nothing to do right now
(it is someone else's turn, or the game is over).

---

## 3. Commands (client → engine input)

`sealed interface engine.command.Command`. Every command names the acting `PlayerId` as its first
component. The engine — not the client — assigns derived facts (an order's stack index, a minted
`UnitId`, etc.); those are never client-chosen. Below, commands are grouped by the phase/step they
belong to. "Rejections" lists the typed reasons `reduce` may return `Refused` with (all rejection
shapes are detailed in [§4](#4-rejections-why-a-command-was-refused)).

A structural guard applies to **all** commands: once the game is over (`GameOverFrame` on top of the
flow stack) every command is refused with `Rejection.GameOver`.

### 3.1 Setup phase — factions & the galaxy (`SET-BG-*`, `GAL-BG-*`)

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `ChooseFaction` | `(PlayerId player, Faction faction)` | Claims `faction` on `player`'s Setup turn; **creates** the `Player` entity (seats are absent until they choose) and installs the level-1 starting building. | `WrongSetupStep`, `FactionAlreadyClaimed`, `NotYourTurn` |
| `PlacePlanet` | `(PlayerId player, PlanetId planet, Optional<Attachment> attachment)` | Places one of `player`'s two in-hand planets. `attachment` is empty **only** for the game's first (center) planet; every later one must name one. Forced extra routes (`GAL-BG-060`) are auto-detected. | `PlanetNotInHand`, `AttachmentRequired`, `PlanetNotYetPlaced`, `ConnectorSideOccupied`, `ConnectorSideNotPrinted`, `TargetPositionOccupied` |
| ↳ `Attachment` | `(PlanetId existingPlanet, Side existingPlanetPrintedSide, Side newPlanetPrintedSide)` | Nested. Anchors the new planet to `existingPlanetPrintedSide` (a printed connector of the *existing* planet's own tile, pre-rotation — symmetric with `newPlanetPrintedSide`); `decide` rotates it into the compass frame internally using that planet's own already-derived orientation. | — |
| `PlaceBase` | `(PlayerId player, PlanetId planet, int areaIndex)` | Founds `player`'s base in `areaIndex`; automatically claims every Resource card printed on `planet` (`GAL-BG-130`). Legal only while `SetupFrame.pendingBaseDecision` names this `(player, planet)`. | `NoBaseDecisionPending`, `AreaIndexOutOfRange` |
| `DeclineBasePlacement` | `(PlayerId player)` | Declines the base on the just-placed planet. Round 1 only (mandatory in round 2). | `NoBaseDecisionPending` |
| `PlaceZAxisRoute` | `(PlayerId player, RouteEndpoint majorEnd, RouteEndpoint minorEnd)` | Places `player`'s one z-axis route between open connector slots of two different planets. Both endpoints are in each planet's *printed* frame (no rotation). | `ZAxisEndpointsShareSamePlanet`, `ConnectorSideOccupied`, `ConnectorSideNotPrinted`, `NotYourTurn` |
| `PlaceStartingForces` | `(PlayerId player, List<Integer> unitAreaIndexes, Optional<RouteId> transportRoute)` | Bundled: places `player`'s whole starting-unit roster (`unitAreaIndexes` index-aligned to the catalog roster's fixed order), the starting transport on `transportRoute`, and the automatic worker grant. **A unit whose assigned area cannot take it — `GAL-BG-160`'s unit limit or `UNIT-BW-015`'s ground-only/flying-only icon — is left unplaced rather than refusing the command, but ONLY when no assignment could have placed it.** `GAL-BW-145` puts the roster on the one planet holding the base with no alternative, and a Brood War board does not always have room (every printed Stage I roster is all-ground; Erebus Station has a single 4-capacity ground area), so refusing left Setup with no legal command at all. An assignment that strands a unit some other assignment could have placed is still refused, so both rules stay real prohibitions wherever they can be satisfied and the base game is unaffected. Which units are dropped is the player's own choice of areas — the engine never re-packs the roster for him. | `StartingUnitCountMismatch`, `AreaIndexOutOfRange`, `AreaRestrictsUnitType`, `AreaUnitLimitExceeded`, `RouteNotConnected` |

> Setup auto-steps (first-player determination, event-deck assembly, planet draw, deck split,
> starting-hand draw, and `GAL-BG-120`'s forced z-axis bounce) require **no** command — the engine
> folds them automatically and emits the corresponding events. See [§5](#5-events-engine--client-deltas).

### 3.2 Planning phase (`PLAN-BG-*`)

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `PlaceOrder` | `(PlayerId player, OrderType type, PlanetId planet, boolean special)` | Places one face-down order token of `type` on `planet` — a special (gold) token when `special` is `true`. The engine assigns the resulting `OrderId` and stack position. Refused with `PreemptiveActionChoicePending` while any player still owes a start-of-phase Preemptive Action choice (below). Brood War, `type == OrderType.STAR` only (Finding G1, BW5.3): refused `NoStarOrderTokenGranted` unless the player's own kept-in-play-area Leadership cards grant access (The Sons Of Korhal) — checked ahead of every other placement check, since `FactionSheetDef.specialOrderTokenCounts`'s `STAR` entry of `1` is a printed-component fact for every Mengsk player regardless of which Stage I card he actually chose. | `NotYourTurn`, `NoFriendlyPresence`, `OrderTypeExhausted`, `InsufficientResearchModules`, `WrongPhase`, `PreemptiveActionChoicePending`, `NoStarOrderTokenGranted` |
| `UsePreemptiveAction` | `(PlayerId player, EventCardId card, OrderType type, boolean special, PlanetId planet)` | (M11.6) Start-of-Planning-Phase: discards your own play-area Preemptive Action `card` to place a bonus order of `type` on `planet`, outside `Frame.PlanningFrame.pending`'s own four-order schedule entirely — subject to the same placement legality `PlaceOrder` checks. Legal only while you're on `Frame.PlanningFrame.pendingPreemptiveActionChoices` (`Event.PlanningPhaseBegan`'s own new roster, populated at phase-open). | `NoPlanningPhaseChoiceOwed`, `WrongEventCardEffectCommand`, `NoFriendlyPresence`, `OrderTypeExhausted`, `InsufficientResearchModules` |
| `DeclinePreemptiveAction` | `(PlayerId player)` | (M11.6) Declines the above — only closes your own roster entry; the card itself is untouched (available again next Planning Phase). | `NoPlanningPhaseChoiceOwed` |
| `UseUnexpectedAction` | `(PlayerId player, EventCardId card, OrderType type, boolean special, PlanetId planet)` | (M11.6) End-of-Planning-Phase: mirrors `UsePreemptiveAction` for Unexpected Action, checked instead against `Frame.PlanningFrame.pendingUnexpectedActionChoices` (populated the instant `pending` empties, pausing `Event.ExecutionPhaseBegan` until the roster clears). Opens `Event.ExecutionPhaseBegan` in the same command if this closes the roster's last entry. | `NoPlanningPhaseChoiceOwed`, `WrongEventCardEffectCommand`, `NoFriendlyPresence`, `OrderTypeExhausted`, `InsufficientResearchModules` |
| `DeclineUnexpectedAction` | `(PlayerId player)` | (M11.6) Declines the above; likewise may open `Event.ExecutionPhaseBegan` if this was the roster's last entry. | `NoPlanningPhaseChoiceOwed` |
| `RotateOrderStack` | `(PlayerId player, PlanetId planet)` | (Brood War, BW10.13, Khala Devotee) End-of-Planning-Phase, after every Unexpected Action choice: moves `planet`'s bottom order token to the top (`PLAN-BG-080`). Any stack qualifies, whoever's tokens it holds; a one-token stack is a legal no-op. Legal only while you're on `Frame.PlanningFrame.pendingOrderStackRotationChoices`. Opens `Event.ExecutionPhaseBegan` in the same command if this closes the roster's last entry. | `WrongPhase`, `NoPlanningPhaseChoiceOwed`, `NoOrderStackOnPlanet` |
| `DeclineOrderStackRotation` | `(PlayerId player)` | (Brood War, BW10.13) Declines the above; likewise may open `Event.ExecutionPhaseBegan`. | `WrongPhase`, `NoPlanningPhaseChoiceOwed` |

**Special orders (`SPO-BG-*`, M10.4; Brood War's Special Order Pool, `SPO-BW-*`, BW5.1/5.2):**
`special = true` claims one of `player`'s special-token pool for `type`
(`FactionSheetDef.specialOrderTokenCounts`, tracked independently of the normal pool —
`OrderId.special` is part of the token's identity, the same "physically distinct piece" reasoning
`type` already gets). Under the base game, placing a special order also needs `SPO-BG-020`'s own
gate: the number of special orders `player` already has placed this round (any `type` combined)
must be strictly less than his built R&D module count (`Player.moduleCounts.get(RESEARCH_AND_DEVELOPMENT)`)
— refused with `InsufficientResearchModules(int owned)` otherwise. `SPO-BG-030`'s "none placeable
round 1" falls out of this for free (zero R&D modules ⇒ zero placeable). **Under Brood War
(`SPO-BW-025`), this whole R&D-module gate is skipped entirely** — a gold order places freely up to
its own physical per-type token supply, which now also counts any of `player`'s tokens currently
sitting in his `Player.specialOrderPool` (`SPO-BW-035`, the Special Order Pool — a token there is
exactly as unavailable for re-placement as one still on the stack; §3.10 below covers when a token
lands there instead of returning to unused). A special order's own extra capability is layered onto
the *same* `ExecuteOrder`/sub-step commands every ordinary order uses — there is no separate
"special execute" command — see the per-order-type notes below (§3.4/§3.5/§3.6). Under Brood War,
those same capabilities also extend to an ordinary order executed on a planet where its owner
controls a strategic area (`SPO-BW-037`, `SpecialOrderQuery.executesAsSpecial`) — see §3.10.

### 3.3 Execution phase — reveal & resolve (`EXEC-BG-*`)

Each turn a player **must** first `RevealOrder`, then choose exactly one follow-up (`ExecuteOrder`
or `TakeEventCardOption`). There is deliberately no "pass" command (`EXEC-BG-040`).

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `RevealOrder` | `(PlayerId player, PlanetId planet)` | Mandatory first act: reveals the top-of-stack order at `planet`, making its type public. The engine, not the caller, resolves `planet` to the exact `OrderId` on top — its index is an engine-assigned fact, never something a client names directly. | `OrderNotRevealable`, `OrderAlreadyRevealed`, `NotYourTurn`, `WrongPhase` |
| `ExecuteOrder` | `(PlayerId player, OrderId order, Optional<OrderType> starEffectiveType, boolean starTreatAsSpecial)` — 2-arg convenience constructor defaults the last two (`Optional.empty()`/`false`) | Commits to executing the revealed `order`. For a Build order pushes `BuildFrame`; for a Mobilize order pushes `MobilizeFrame`; for a Research order, refused with `NoFriendlyBase` if the player lacks a friendly base on the order's own planet (§3.6 below), otherwise pushes `ResearchFrame` and draws Step 1's mandatory Event card in the same event list (`ResearchStarted` + `EventCardDrawn`); otherwise (a Build order with no friendly base or unit on its planet) the player draws an Event card (`EXEC-BG-055`), the token returns and the turn advances. Brood War (`EXEC-BW-055`, BW5.2): ahead of every branch above, a genuinely gold `order` executed off a planet where its owner doesn't control a strategic area is refused `SpecialOrderPoolExhausted` unless his Special Order Pool currently holds fewer tokens than its capacity (built R&D modules plus controlled strategic areas) — his only legal follow-up is then `TakeEventCardOption`. Brood War, `OrderType.STAR` only (Decision D13, BW5.3): `starEffectiveType`/`starTreatAsSpecial` are meaningful only when `order.type() == STAR` and no-op otherwise. `starEffectiveType` is mandatory for a Star order — refused `StarOrderTypeChoiceRequired` if absent — and picks which of the three branches above it dispatches through, exactly as an ordinary order of that type would. `starTreatAsSpecial`, when set, emits a leading `Event.StarOrderTreatedAsSpecial(order)` ahead of the dispatched branch's own event(s), independent of `order.special()` (always `false` for a Star order — no physical gold Star token exists) and never gated by `EXEC-BW-055`'s pool. | `OrderNotRevealed`, `NoFriendlyBase`, `SpecialOrderPoolExhausted`, `StarOrderTypeChoiceRequired` |
| `TakeEventCardOption` | `(PlayerId player, OrderId order)` | Declines to execute; draws an Event card instead (`EXEC-BG-050`). The token returns, ability unused. Only before `ExecuteOrder` has committed. | `OrderNotRevealed` |
| `UseDesperateMeasures` | `(PlayerId player, OrderId order, EventCardId card)` | (BW11) With your gold (special) `order` revealed: discards your own play-area Desperate Measures `card` and executes `order` exactly as `ExecuteOrder(player, order)` would, except that `EXEC-BW-055`'s Special Order Pool gate is skipped and the token returns to your unused orders, never the pool. Emits a leading `DesperateMeasuresUsed`, then whatever `ExecuteOrder` would have emitted. Legal whether or not the pool has room. | `NotASpecialOrder` (an ordinary token), `WrongEventCardEffectCommand`, then every `ExecuteOrder` rejection except `SpecialOrderPoolExhausted` |
| `UseDoubleTime` | `(PlayerId player, OrderId order, EventCardId card)` | (M11.6) Immediately before executing `order` (any time between `RevealOrder` and whichever of `ExecuteOrder`/`TakeEventCardOption` follows): discards your own play-area Double Time `card` — every worker on your Resource cards returns to your Worker Pool's available count. Doesn't otherwise affect `ExecuteOrder`/`TakeEventCardOption`. | `OrderNotRevealed`, `NotYourTurn`, `WrongEventCardEffectCommand`, `WrongPhase` |

### 3.4 Build order sub-steps (`BLD-BG-*`) — while a `BuildFrame` is open

A `BuildFrame` walks a fixed sub-step cursor: `UNITS` → `BASE` → `UPGRADES`. All construction
commands pay via one `engine.command.Payment(Map<ResourceCardId,Integer> workers,
Map<ResourceType,Integer> tokens)` record, atomic with the build: `workers` is the ordinary
worker→resource-card assignment; `tokens` (`RES-BW-105`, Brood War) is how many mineral/gas
resource tokens to discard alongside it, each shaving one resource of the matching type off the
cost before the remainder is paid by `workers` — refused with `InsufficientResourceTokens` if it
claims more of a type than `Player.resourceTokens` currently holds (always empty for a base-game
player, so `tokens` is always legally empty there). A single-arg `new Payment(workers)` constructor
covers the base-game shape. `PassBuildStep` advances the cursor (and, at the last step, closes the
order out).

Every construction/purchase command also carries `boolean useSpecialDiscount` (M10.4,
`SPO-BG-060`): legal only on a special order (`OrderId.special`, else `NotASpecialOrder`) that
hasn't already claimed its own one-resource discount this order (`Frame.BuildFrame.
specialDiscountUsed`, else `SpecialDiscountAlreadyUsed`) — when claimed, `payment` may total
exactly one mineral **or** one gas less than the printed cost (the player's own implicit choice of
which; a resource whose printed cost is already 0 has nothing to discount, so that side is simply
never satisfiable). `BuildUnit`'s own unit build limit (`RuleId.UNIT_BG_030`/`080`) is raised by one
on a special order (`SPO-BG-050`), independent of `useSpecialDiscount`.

`legalCommands` enumerates that flag rather than assuming it: while the open `BuildFrame` belongs to
a special order that hasn't spent its discount, each construction candidate is offered **twice** —
once at its printed price with `useSpecialDiscount = false`, once at a strictly cheaper price with
`useSpecialDiscount = true` — and either may be the only one affordable, so a client must group the
offered list by the flag rather than assume one price per item. A one-mineral item discounts to a
`Payment` with an **empty** `workers` map, which is a real, submittable payment (it is what "one
less resource" means when there was only one), not a missing one.

**Force mining in offered payments (`RES-BG-070`…`100`, `CORE-BG-130`/`140`).** A `Payment.workers`
may assign a card *more* workers than its printed capacity: one beyond capacity partially depletes
the card (`RES-BG-080`), two beyond it — in one command or across two — removes it from the game and
moves every worker on it to the unavailable pool (`RES-BG-090`/`100`, `CORE-BG-130`). A permanent
resource can never be force mined (`RES-BG-060`), nor can an already fully-depleted area. `decide`
has always accepted such a payment; `legalCommands` now *offers* one, under a deliberately narrow
rule, so a client that submits offered candidates verbatim can force mine at all:

- A price is offered force-mined **only when no assignment can cover it without force mining** —
  force mining is never an advantage at a price that is already payable, since it spends the same
  workers and additionally depletes a card.
- The **candidate count does not grow**: still at most one `Payment` per price, at most two prices
  per item (BW2 adds, at most, one further token-assisted `Payment` per price — see below). Neither
  the force-mine depth nor the choice of cards is enumerated.
- The **two prices fall back independently**, so an item can appear force-mined at its full price
  and un-force-mined at its `useSpecialDiscount` price in the same list — that is the choice
  ("deplete a card" vs. "spend the order's one discount"), and a client should render it as one.
- The offered force mine is the **least destructive** one: ordinary capacity everywhere first, then
  one force mine per card, and only then a second on any card. No card is fully depleted while
  another could still take a first force mine.

A client wanting a different split — depleting an area it expects to lose, say — edits `Payment`
itself, exactly as for any other non-canonical payment; the offered one is not the only legal one.

**Token-assisted payments (`RES-BW-105`, Brood War, BW2).** Whenever the acting player holds at
least one resource token of a type the price actually charges for, `legalCommands` offers a second
`Payment` per price alongside the worker-only one: as many of those tokens as the price can use
(never more than its printed amount of that type), covering the remainder the canonical worker way.
Always absent under the base game, since `Player.resourceTokens` has no producer there. Combines
freely with `useSpecialDiscount` — a token spend and the discount reduce the same shared total
independently, so both may appear on the same offered candidate.

| Command | Components | Step | What it does | Key rejections |
|---|---|---|---|---|
| `PassBuildStep` | `(PlayerId player, OrderId order)` | any | Advance past the current sub-step (or close the order if last). Closing an order that built nothing draws an Event card (`EXEC-BG-055`). | `NoBuildInProgress` |
| `BuildWorkers` | `(PlayerId player, OrderId order, int count, Payment payment, boolean useSpecialDiscount)` | `UNITS` | Build `count` workers (arrive already-spent, in `unavailable`). Refused with `NoFriendlyBase` if the player has no friendly base on the order's own planet (`BLD-BG-040`) — `UNITS` can also be reached with no base at all when a tech-required-unit unlock is owned (`BLG-BG-080`), an exception `BuildUnit`'s own tech-required-unit path carries but `BuildWorkers` never does, gap-fix. | `WrongBuildStep`, `NoFriendlyBase`, `IllegalResourcePayment`, `InsufficientWorkers`, `IncorrectResourcePayment`, `InsufficientResourceTokens`, `NotASpecialOrder`, `SpecialDiscountAlreadyUsed`, `WorkerComponentLimitExceeded` |
| `BuildTransport` | `(PlayerId player, OrderId order, RouteId route, Payment payment, boolean useSpecialDiscount)` | `UNITS` | Build one transport on `route`. Refused with `NoFriendlyBase` under the same `BLD-BG-040` condition as `BuildWorkers` above; under Survival, controlling an area of the active planet is enough (`VAR-BW-200`). | `WrongBuildStep`, `NoFriendlyBase`, `RouteNotConnected`, `TransportAlreadyOnRoute`, `TransportComponentLimitExceeded`, payment rejections |
| `BuildUnit` | `(PlayerId player, OrderId order, UnitDefId unit, int areaIndex, Payment payment, Set<UnitId> destroys, boolean useSpecialDiscount)` | `UNITS` | Build one `unit` in `areaIndex`. One per command; bounded by the unit build limit (+1 on a special order, `SPO-BG-050`), `areaIndex`'s own printed unit limit (`BLD-BG-110`, read net of this same command's own `destroys`, if any), and `unit`'s own printed physical figure count (`UNIT-BG-050`, gap-fix — a second, independent supply cap read net of nothing, since a tech-required unit's `destroys` is always a different `UnitDefId` than the type being built). `destroys` is empty for an ordinary unit; for a tech-required unit (Zerg Guardian / Protoss Archon, `BLG-BG-070`/`090`) it names exactly the friendly units of the required type in `areaIndex` destroyed as the build's additional cost, atomic with construction, and is buildable with no friendly base at all (`BLG-BG-080`). A named unit must predate this Build order (`BLG-BG-090`'s own "existing" — gap-fix): one built earlier by another `BuildUnit` within this same order is refused even though it's currently on the planet, tracked via `Frame.BuildFrame.builtThisOrder`. An *ordinary* `unit` (no unlock of its own) still requires a friendly base (`BLD-BG-040`) even when `UNITS` is only reachable via another unit type's tech-required-unit unlock — refused with `NoFriendlyBase` otherwise (gap-fix). `legalCommands` pre-fills a canonical `destroys` set, so a client can submit the offered command verbatim. | `WrongBuildStep`, `NoFriendlyBase`, `UnitBuildLimitExceeded`, `UnitTypeNotUnlocked`, `AreaOccupiedByEnemy`, `AreaUnitLimitExceeded`, `UnitComponentLimitExceeded`, `InvalidTechRequiredUnitDestroyCost`, payment rejections |
| `BuildBase` | `(PlayerId player, OrderId order, int areaIndex, Payment payment, boolean useSpecialDiscount)` | `BASE` | Build one base (area must hold a friendly unit; ≤1 base per planet; once per order). | `WrongBuildStep`, `NoFriendlyUnitInArea`, `BaseAlreadyOnPlanet`, `BaseAlreadyBuiltThisOrder`, `AreaOccupiedByEnemy`, `BaseComponentLimitExceeded`, `TeamWouldHoldEveryArea`, payment rejections |
| `BuildFreeWorker` | `(PlayerId player, OrderId order)` | `UNITS` | Brood War, Make Do With Little (BW10.11): build one worker **for free** — "each time you execute a Build order, you may build 1 free worker or transport." Once per Build order across both free-build commands (`Frame.BuildFrame.freeBuildUsed`); otherwise `BuildWorkers`' own friendly-base and component-limit checks with `count = 1`. Emits `FreeBuildClaimed` then an unpaid `WorkersBuilt`. | `WrongBuildStep`, `NoFreeBuildGranted`, `FreeBuildAlreadyUsed`, `NoFriendlyBase`, `WorkerComponentLimitExceeded` |
| `BuildFreeTransport` | `(PlayerId player, OrderId order, RouteId route)` | `UNITS` | Brood War, Make Do With Little (BW10.11): the transport half of `BuildFreeWorker`'s "1 free worker or transport" — `BuildTransport`'s own checks, at no cost. Emits `FreeBuildClaimed` then an unpaid `TransportBuilt`. | `WrongBuildStep`, `NoFreeBuildGranted`, `FreeBuildAlreadyUsed`, `NoFriendlyBase`, `RouteNotConnected`, `TransportAlreadyOnRoute`, `TransportComponentLimitExceeded` |
| `PurchaseBuildingOrModule` | `(PlayerId player, OrderId order, Upgrade upgrade, Payment payment, boolean useSpecialDiscount)` | `UPGRADES` | Purchase one building level **or** one module (≤1 of each per order). Applies to all of `player`'s bases. | `WrongBuildStep`, `BuildingAlreadyPurchasedThisOrder`, `ModuleAlreadyPurchasedThisOrder`, `BuildingLevelSkipped`, `ModuleSpaceExhausted`, `ModuleComponentLimitExceeded`, `WrongRaceUpgrade`, `ComponentNotAvailableUnderRuleset`, payment rejections |
| ↳ `Upgrade.Building` | `(BuildingDefId id)` | | Names a building level. Must belong to `player`'s own race (`BLG-BG-010`) — else `WrongRaceUpgrade` — be reachable under the game's own `Ruleset` (BW1) — else `ComponentNotAvailableUnderRuleset` — and be exactly one level above the player's current level on that track (`BLG-BG-030`/`040`) — skipping a level is refused with `BuildingLevelSkipped`. | — |
| ↳ `Upgrade.Module` | `(ModuleDefId id)` | | Names a module. Must belong to `player`'s own race (`MOD-BG-010`) — else `WrongRaceUpgrade`, including a same-race key the catalog has no entry for at all (e.g. Zerg naming a Supply module, `MOD-BG-020`). Combined module count (every type) must stay under the player's own `FactionSheetQuery.of(catalog, faction, ruleset.broodWar()).moduleSpaceLimit()` (`MOD-BG-010`, M10.3; BW1 moved this off `Catalog` onto `FactionSheetDef`) — else `ModuleSpaceExhausted`, citing `MOD-BW-110` under Brood War (whose larger sheets every module type, new or core, shares). That specific module type's own printed physical component count is a second, narrower cap (`UNIT-BG-050`, gap-fix) — else `ModuleComponentLimitExceeded`. | — |

### 3.5 Mobilize order — Move Units (`MOB-BG-*`) — while a `MobilizeFrame` is open

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `MoveUnit` | `(PlayerId player, OrderId order, UnitId unit, int destAreaIndex)` | Move one of `player`'s units within the active planet to `destAreaIndex` (friendly-or-empty within the area limit, or the order's one enemy area — up to limit+2 if enemy units are there). Refused if `unit` already relocated once this order (gap-fix, below), or if `destAreaIndex` is the area it already stands in. | `NoMobilizeInProgress`, `UnitNotOnActivePlanet`, `UnitAlreadyInArea`, `UnitAlreadyMovedThisOrder`, `AreaUnitLimitExceeded`, `SecondEnemyAreaThisOrder`, `AreaOccupiedByEnemy` |
| `TransportUnit` | `(PlayerId player, OrderId order, UnitId unit, RouteId route, int destAreaIndex, boolean useOffensiveModule)` — 5-arg convenience constructor defaults the last to `false` | Bring a unit in from an adjacent planet across a friendly transport on `route` to `destAreaIndex`. Same destination legality as `MoveUnit`, plus `MOD-BG-060`'s Limited Orbital Defense block (M10.3). `useOffensiveModule` (Brood War, `MOD-BW-140`/`MOB-BW-135`, BW7.3): legal only when the mover owns an Offensive module; whenever `destAreaIndex` genuinely contains an enemy base (regardless of whether Air Support is actually built there), unconditionally overrides the Limited Orbital Defense block and names the specific transport used (`Event.UnitMoved.offensiveModuleTransportUsed`) for `PassMobilizeStep`'s own mandatory destruction — inert (no override, no transport named) when the destination has no enemy base at all. | `NoMobilizeInProgress`, `UnitAlreadyOnActivePlanet`, `UnitAlreadyMovedThisOrder`, `NoFriendlyTransportOnRoute`, `RouteNotConnected`, `SecondEnemyAreaThisOrder`, `ModuleNotOwned`, `BlockedByLimitedOrbitalDefense` |
| `LiftBase` | `(PlayerId player, OrderId order, BaseId base, int destAreaIndex)` | **Terran only** (Liftoff): relocate a base to a genuinely *friendly* area of the active planet, once a unit has moved in this order (`EXEC-BG-055`). | `RaceLacksAbility`, `BaseNotOnActivePlanet`, `NoUnitMovedYet`, `AreaNotFriendly` |
| `UseRecall` | `(PlayerId player, OrderId order, UnitId unit, int destAreaIndex)` | **Play-area technology Recall** (`KEY-BG-130`, M9.5): after Move Units closes, relocate any of `player`'s own units (any planet, not just the active one) to `destAreaIndex` of the active planet — an area that must hold one of `player`'s own Arbiters. At most once per Mobilize order; requires owning Recall in `Player.playAreaTechnologies`. Refused if `unit` already relocated once this order (gap-fix, below), and vice versa, or if the area would be the order's second enemy area (`MOB-BG-060`). Proves the hook system isn't battle-only (`HookPoint.AFTER_MOBILIZE_MOVE`). | `RecallAlreadyUsed`, `RecallNotOwned`, `NoFriendlyArbiterInArea`, `UnitAlreadyMovedThisOrder`, `SecondEnemyAreaThisOrder` |
| `PassMobilizeStep` | `(PlayerId player, OrderId order)` | Close Move Units. If units now share an area with an enemy, opens a `BattleFrame` (combat); otherwise returns the order and advances the turn, drawing an Event card first if no unit was moved (`EXEC-BG-055`). | `NoMobilizeInProgress` |

**Special Mobilize (`SPO-BG-070`/`080`, M10.4):** if the Mobilize order that opened the battle was
special (`OrderId.special`), Step 3 draws the attacker five Combat cards instead of three
(`BattleSideAwaited`/`CombatCardsDrawn`, no separate command), and every skirmish's own
`SkirmishCardsRevealed.SideResult.finalAttack` for the **attacker**'s side carries a flat +1 on top
of its ordinary computed value. Both read `OrderId.special` directly off the triggering order —
there is no separate `BattleFrame` field for it.

### 3.6 Research order (`RCH-BG-*`) — while a `ResearchFrame` is open

`RCH-BG-010`'s friendly-base requirement is an **execution** precondition, not a placement one:
`PlaceOrder` for `OrderType.RESEARCH` places under the same `PLAN-BG-040` presence-or-adjacency
rule as every other order type (no base needed to place it). `ExecuteOrder` is where the base is
actually required — refused with `NoFriendlyBase` if the acting player has no friendly base on the
order's own planet at reveal time (it may have been lost, or never existed, since placement); the
only legal follow-up left for that revealed order is then `TakeEventCardOption` (`EXEC-BG-050`),
discarding it for an Event card. With a base present, `ExecuteOrder` commits (mirroring Mobilize),
pushing a `ResearchFrame` and drawing Step 1's mandatory Event card (`EventCardDrawn`) in the same
event list as `ResearchStarted`. `ResearchStep` names which of the two remaining sub-steps
(`COMBAT_CARDS`, `TECHNOLOGY`) is open; unlike `BuildStep`, neither allows repeated action —
each is a single, all-or-nothing move. The Combat cards must be drawn (`RCH-BG-040`). At
`TECHNOLOGY`, acting *or* declining via `PassResearchStep` closes an **ordinary** order; a **special** order (`OrderId.special`, M10.4) instead advances to a third step,
`SPECIAL_CAPABILITY` (`SPO-BG-090`'s own mandatory either/or choice), which *is* that order's true
last sub-step. `PassResearchStep` is refused at `COMBAT_CARDS` and `SPECIAL_CAPABILITY`
(`WrongResearchStep`) — they're mandatory, not declinable.

| Command | Components | Step | What it does | Key rejections |
|---|---|---|---|---|
| `DrawResearchCombatCards` | `(PlayerId player, OrderId order)` | `COMBAT_CARDS` | Draw three Combat cards into hand (`RCH-BG-040`; `RCH-BG-080` reshuffle-on-exhaustion applies, same shared helper Battle's own Step 3 draw uses). Always followed by advancing to `TECHNOLOGY`. | `NoResearchInProgress`, `WrongResearchStep` |
| `PassResearchStep` | `(PlayerId player, OrderId order)` | `TECHNOLOGY` | Decline the purchase: closes an ordinary order, or advances a special order to `SPECIAL_CAPABILITY`. | `NoResearchInProgress`, `WrongResearchStep` |
| `PurchaseTechnology` | `(PlayerId player, OrderId order, String techName, Payment payment)` | `TECHNOLOGY` | Purchase **every** Technology card named `techName` from `player`'s own `Player.technologyDeck`, paying `payment` once for all of them (`RCH-BG-050`). Routes the gained cards per `RCH-BG-060`: a `JoinsCombatDeckAsStandard`/`AsReinforcement` outcome joins the Combat deck and triggers `RCH-BG-070`'s whole-deck reshuffle; a `PermanentPlayAreaEffect` outcome joins `Player.playAreaTechnologies` untouched, no reshuffle. Being the order's last sub-step for an ordinary order, a successful purchase closes it in the same event list; on a special order it advances to `SPECIAL_CAPABILITY` instead, and (for a Combat-deck-bound purchase) tracks the gained cards onto `Frame.ResearchFrame.purchasedCombatDeckCards` for `ChooseSpecialResearchCapability` below. | `NoResearchInProgress`, `WrongResearchStep`, `TechnologyNotInDeck`, payment rejections |
| `ChooseSpecialResearchCapability` | `(PlayerId player, OrderId order, SpecialResearchCapability choice, Optional<CardId> card)` | `SPECIAL_CAPABILITY` | Special order only (`SPO-BG-090`). `choice = DRAW_EVENT_CARD` (option A, `SPO-BG-100`): always legal, draws one Event card; `card` must be `Optional.empty()`. `choice = TECH_CARD_TO_HAND` (option B, `SPO-BG-110`): legal only when `Frame.ResearchFrame.purchasedCombatDeckCards` is non-empty and `card` names one of its members — a purchased design's physical copies are not fungible (e.g. Yamato Gun's two copies carry different attack values), so which one moves from `Player.combatCardDrawPile` to `Player.hand` is the player's own choice. Either branch closes the order in the same event list. | `NoResearchInProgress`, `WrongResearchStep`, `NoTechnologyPurchasedThisOrder`, `InvalidTechCardChoice` |

### 3.7 Combat — while a `BattleFrame` is open (`BTL-BG-*`, `CBT-BG-*`, `GVF-BG-*`, `KEY-BG-*`)

Combat is a nine-step cursor (`BattleStep`). As of M9, Step 2 (start-of-battle abilities) and
Step 8 (splash damage) are no longer auto-skipped stubs — each opens a real player decision when
the shipped card/technology data gives a side something to do there, and otherwise closes with no
command at all, the same "offer a command only when a genuine choice exists" shape Step 9's
retreat already established. The **attacker** arranges skirmishes; both sides assign support and
place cards; skirmishes resolve one at a time, now subject to M9's keyword abilities (Gain/vs.,
Cancel, Cloaking/Detector, capability/support modifiers, Splash) threaded through
`engine.effect.ValuePipeline`/`HookRegistry` — Assist (`KEY-BG-080`) is a printed `UnitDef` fact
read directly at formation time, not a hook-dispatched ability. Note: while *any* `BattleFrame` is
on the stack, the
voluntary destroy commands ([§3.9](#39-voluntary-destruction-unit-bg-070)) are refused
(`CannotDestroyDuringBattle`).

| Command | Components | Step | What it does | Key rejections |
|---|---|---|---|---|
| `UseStartOfBattleAbility` | `(PlayerId player, OrderId order, CardId ability, Payment payment)` | 2 Start-of-battle abilities | The awaited side uses an owned play-area technology's start-of-battle ability (e.g. Observers' whole-battle Detector grant), paying `payment` if it has a resource cost. Hands `awaiting` to the other side, or opens Step 3 if the defender just acted. An `Ability.ForcesOpponentToDestroyMatchingUnit` at `AbilityTiming.START_OF_BATTLE` (Brood War, D4, BW9.9; real cards Charon Boosters/Leg Enhancements, BW9.11) is first checked against its own `requiredSide`/`requiredOwnUnitPresent` — refused outright, consuming no slot, if unmet — then, if satisfied, pauses on `Event.StartOfBattleForcedDestroyChoiceAwaited` when the opponent has a live candidate, or fizzles straight into the ordinary tail with no destroy when he doesn't — either way the slot is consumed. Every Step-2 command (this one included) is refused with `StartOfBattleForcedDestroyChoicePending` while such a pause is still open — see that rejection's own row for why. An `Ability.DrawsCombatCardsIfUnitPresent` (Brood War, BW9.12, Restoration) is checked against its own `requiredUnitPresent` (a Medic) — refused with `RestorationRequiresUnitPresent` if absent — then draws `cardsDrawn` Combat cards (free, no `Payment`), folded locally before the ordinary tail so a defender's own bonus draw is never lost to Step 3's own draw. | `WrongBattleStep`, `PlayAreaTechnologyNotOwned`, `NotAStartOfBattleAbility`, `ForcedDestroyAbilityWrongBattleSide`, `ForcedDestroyAbilityRequiredUnitAbsent`, `RestorationRequiresUnitPresent`, `StartOfBattleForcedDestroyChoicePending`, payment rejections |
| `ChooseStartOfBattleForcedDestroyTarget` | `(PlayerId player, OrderId order, UnitId target)` | 2 | (Brood War, D4, BW9.9) The side opposing a triggered Step-2 `Ability.ForcesOpponentToDestroyMatchingUnit` grant destroys his own `target` — mirrors `ChooseForcedDestroyTarget`'s opponent-chooses shape, but needs no `skirmishIndex`: Step 2 precedes Step 5's skirmish arrangement, so the candidate pool is always battle-wide by construction. Resolving hands `awaiting` onward exactly as `UseStartOfBattleAbility`'s own tail does. Unlike every other Step-2 command, this one resolves via the pause itself (`BattleDecider.battleFrameTurn`, not `currentAwaitedStep`), so it is never blocked by its own pending facet. | `NoStartOfBattleForcedDestroyChoicePending`, `UnitNotAnEligibleCasualty` |
| `UseConsume` | `(PlayerId player, OrderId order, CardId ability, Optional<UnitId> unitToDestroy)` | 2 | Zerg-only Consume (requires a Defiler present): destroys `unitToDestroy` — one of `player`'s own units there — or, if empty, a worker from his pool, to draw three Combat cards. | `WrongBattleStep`, `PlayAreaTechnologyNotOwned`, `NotAStartOfBattleAbility`, `ConsumeRequiresUnitPresent`, `NoWorkersAvailable`, `StartOfBattleForcedDestroyChoicePending` |
| `UseEventCardStartOfBattleAbility` | `(PlayerId player, OrderId order, EventCardId card)` | 2 | (M11.1) The awaited side discards an own play-area Event card (Advanced Reconnaissance/Flawless Defense Plan/Flawless Attack Plan) to use its printed start-of-battle ability — a whole-battle attack/health bonus, or forcing the opponent to place Combat cards first and face-up in Step 6. Same turn-handoff as `UseStartOfBattleAbility`; counts toward the same one-ability-per-player cap. A nonzero-health grant (Flawless Defense Plan) is refused with `HealthBonusAlreadyGranted` if the acting side already carries an active health bonus — a guard token discarded earlier this battle (`DEF-BW-060`, gap-fix). Flawless Attack Plan is unaffected, since it carries no health component. | `WrongBattleStep`, `EventCardNotInPlayArea`, `NotAStartOfBattleEventCardAbility`, `StartOfBattleForcedDestroyChoicePending`, `HealthBonusAlreadyGranted` |
| `UseRetreatEventCard` | `(PlayerId player, OrderId order, EventCardId card, int destAreaIndex, List<UnitId> units)` | 2 | (M11.1) The awaited side discards an own play-area Retreat card to cancel the battle before Step 3's Combat-card draw; all of his own units in the contested area move to `destAreaIndex` of the same planet (friendly-or-empty; excess destroyed). `units` (ui-browser#97) is his survivor priority order: empty for the engine's default (contested-area order), else every one of his units there exactly once, in the order he wants them kept — `legalCommands` offers each destination with the default order spelled out, and any reordering of it is accepted. A JSON command without `units` reads as empty; a 4-arg convenience constructor does the same. Brood War (`UNIT-BW-015`): a unit the destination's area restriction excludes (ground into flying-only, or vice versa) is destroyed without using capacity, and a destination admitting none of his units is refused. When the **defender** plays it, the attacker loses his own units beyond the contested area's unit limit too (`BTL-BG-260`; he skips Step 9's retreat) and chooses which with `DestroyExcessUnits`. Otherwise closes the battle directly rather than handing off Step 2's turn. | `WrongBattleStep`, `EventCardNotInPlayArea`, `NotAStartOfBattleEventCardAbility`, `RetreatDestinationSameArea`, `AreaOccupiedByEnemy`, `AreaRestrictsUnitType`, `RetreatUnitCountMismatch`, `UnitNotInContestedArea`, `StartOfBattleForcedDestroyChoicePending` |
| `PassStartOfBattleAbilities` | `(PlayerId player, OrderId order)` | 2 | The awaited side declines every start-of-battle ability this battle (Step 2 is entirely optional). Hands `awaiting` to the other side, or opens Step 3 if the defender just passed. | `WrongBattleStep`, `StartOfBattleForcedDestroyChoicePending` |
| `PairSkirmish` | `(PlayerId player, OrderId order, UnitId attackerUnit, UnitId defenderUnit)` | 4 Establish skirmishes | Attacker pairs one of his units against a defender unit. | `NoBattleInProgress`, `WrongBattleStep`, `UnitNotInContestedArea`, `UnitAlreadyFrontLine`, `UnitHasAssist` |
| `UnpairSkirmish` | `(PlayerId player, OrderId order, int skirmishIndex)` | 4 | Undo a pairing (later indices shift down). | `SkirmishIndexOutOfRange` |
| `ConfirmArrangement` | `(PlayerId player, OrderId order)` | 4 | Attacker closes arrangement (must be maximal — `KEY-BG-080`/`100`'s Assist exclusion narrows what "maximal" means). Opens support with attacker awaited. | `ArrangementIncomplete` |
| `AssignSupport` | `(PlayerId player, OrderId order, UnitId supportingUnit, int skirmishIndex)` | 5 Assign support | The awaited side assigns an unpaired unit to a skirmish. | `NotABattleParticipant`, `UnitNotInContestedArea`, `UnitAlreadyFrontLine`, `UnitAlreadyAssignedAsSupport`, `SkirmishIndexOutOfRange` |
| `UnassignSupport` | `(PlayerId player, OrderId order, UnitId supportingUnit)` | 5 | Undo a support assignment. | `SupportNotAssigned` |
| `ConfirmSupport` | `(PlayerId player, OrderId order)` | 5 | The awaited side confirms (every non-front-line unit assigned; nothing is owed in a battle with no skirmish). Attacker→defender→open cards. | `SupportAssignmentIncomplete` |
| `UseDefensiveModule` | `(PlayerId player, OrderId order, UnitId unitA, UnitId unitB)` | 5 | (`MOD-BW-120`/`BTL-BW-065`, Brood War, BW7.1) The battle's own defender, while genuinely defending and owning a built Defensive module not yet spent this battle, switches two of his own non-Assist units — each currently front-line or supporting, in different skirmishes or the front line and support of one — into each other's position. Entering a front-line is refused unless that skirmish's own opposing front-line unit can target the entering unit's type (`CombatValueRules.canTarget`). Doesn't advance `awaiting`/`step` — usable, once, alongside `AssignSupport`/`UnassignSupport` for as long as Step 5 still awaits the defender. | `DefensiveModuleDefenderOnly`, `ModuleNotOwned`, `DefensiveModuleAlreadyUsed`, `UnitNotInContestedArea`, `UnitHasAssist`, `UnitNotFrontLineOrSupport`, `DefensiveModuleUnitsMustDifferSkirmishes`, `DefensiveModuleTargetIneligible` |
| `PlaceStandardCard` | `(PlayerId player, OrderId order, int skirmishIndex, CardId card)` | 6 Place cards | Place a Standard combat card (from hand) as a skirmish's mandatory base card. Also reused outside Step 6 to fulfill a Cancel replacement (`KEY-BG-050`, see below). | `CardNotInHand`, `CardNotStandardCard`, `SkirmishAlreadyHasStandardCard`, `MindControlledUnitUsesOwnersDeck`, `NoCancelReplacementPending`, `NotAwaitingCancelReplacement` |
| `PlaceReinforcementCard` | `(PlayerId player, OrderId order, int skirmishIndex, CardId card)` | 6 | Add a Reinforcement card (from hand) alongside a standard card. A card from the deck takes one only if the front-line unit is mind-controlled (`KEY-BW-260`). | `CardNotInHand`, `CardNotReinforcementCard`, `SkirmishStandardCardMissing`, `SkirmishStandardCardFromDeck`, `SkirmishAlreadyHasReinforcementCard` |
| `PlaceCombatCardFromDeck` | `(PlayerId player, OrderId order, int skirmishIndex)` | 6 | Play the top of your Combat deck face-down as a skirmish's standard card (auto-redraws through reinforcements). A reinforcement card of yours still lying there returns to your hand first (`CombatCardUnplaced`, `BTL-BG-080`), unless the front-line unit is mind-controlled; `UseAdaptiveStrategy` does the same. Also reused for a Cancel replacement, same as `PlaceStandardCard`. (Brood War, BW8.4, `KEY-BW-260`) if your own front-line unit in this skirmish is mind-controlled, the deck actually drawn from is that unit's original owner's, not yours (and the only way to get a standard card, as long as he has one in his piles or hand) — see `Event.CombatCardPlacedFromDeck`'s own row, §5.9. | `SkirmishAlreadyHasStandardCard`, `NoCancelReplacementPending`, `NotAwaitingCancelReplacement`, `NoStandardCombatCardRemaining` |
| `UseAdaptiveStrategy` | `(PlayerId player, OrderId order, int skirmishIndex, EventCardId card)` | 6 | (M11.2) In place of `PlaceCombatCardFromDeck`: `player`, holding an active Adaptive Strategy `card`, draws two standard cards (same reinforcement-skip cascade, run twice) into `Frame.BattleFrame.pendingAdaptiveDraw`, awaiting `ChooseAdaptiveStrategyCard`. Until then the skirmish's standard slot is taken: placing another standard card there is refused with `SkirmishAlreadyHasStandardCard`, and `ConfirmCardPlacement` with `CardPlacementIncomplete`. Not usable for a Cancel replacement. | `SkirmishAlreadyHasStandardCard`, `MindControlledUnitUsesOwnersDeck`, `EventCardNotHeld`, `NoAdaptiveStrategyChoicePending`, `NoStandardCombatCardRemaining` |
| `ChooseAdaptiveStrategyCard` | `(PlayerId player, OrderId order, int skirmishIndex, CardId chosen)` | 6 | (M11.2) Names one of `pendingAdaptiveDraw`'s two candidates to place; the other moves to `player`'s discard pile. | `NoAdaptiveStrategyChoicePending` |
| `UnplaceCombatCard` | `(PlayerId player, OrderId order, int skirmishIndex, CombatCardSlot slot)` | 6 | Take a placed card back: a hand-placed card returns to the hand, a deck-played standard unseen to the top of its deck. A deck-played standard someone has seen (played face-up, or its player holds Adaptive Strategy) is committed. | `CombatCardSlotEmpty`, `CannotUnplaceCardPlayedFromDeck` |
| `ConfirmCardPlacement` | `(PlayerId player, OrderId order)` | 6 | The awaited side confirms (every own skirmish has a standard card). Attacker→defender→resolve. | `CardPlacementIncomplete` |
| `ResolveSkirmish` | `(PlayerId player, OrderId order, int skirmishIndex)` | 7 Resolve | Attacker chooses the next skirmish to resolve: reveal cards (resolving any Cancel first, attacker-then-defender), compute values, destroy/discard. Refused while another skirmish still owes a Cancel replacement, target choice, cloak withdrawal, or end-of-Destroy-Units choice. | `SkirmishResolutionPending`, `SkirmishAlreadyResolved`, `SkirmishIndexOutOfRange` |
| `ChooseSkirmishTarget` | `(PlayerId player, OrderId order, int skirmishIndex, UnitId target)` | 7 | Choose which own supporting unit is destroyed when the front-line unit can't be targeted (`GVF-BG-040`). | `NoSkirmishTargetChoicePending`, `NotAwaitingTargetChoice`, `UnitNotAValidTarget` |
| `WithdrawCloakedUnit` | `(PlayerId player, OrderId order, int skirmishIndex, int destAreaIndex)` | 7 | Withdraws `player`'s own cloaked-and-undetected unit that would otherwise be destroyed (`KEY-BG-020`), to a friendly-or-empty area of the active planet other than the contested one. Same for a unit that Spawn Broodling, Feedback or a Scourge card would destroy. If both sides owe a withdrawal, the defender answers first. | `NotYourTurn`, `NoCloakWithdrawalPending`, `AreaOccupiedByEnemy`, `AreaUnitLimitExceeded` |
| `DeclineCloakWithdrawal` | `(PlayerId player, OrderId order, int skirmishIndex)` | 7 | Declines to withdraw; the cloaked unit is destroyed. | `NotYourTurn`, `NoCloakWithdrawalPending` |
| `ChooseEndOfDestroyUnitsCasualty` | `(PlayerId player, OrderId order, int skirmishIndex, UnitId target)` | 7 | The side opposing a triggered Spawn Broodling-style ability destroys his own `target` (`BTL-BG-210`). | `NoEndOfDestroyUnitsChoicePending`, `UnitNotAnEligibleCasualty` |
| `ChooseCollateralDamageTarget` | `(PlayerId player, OrderId order, int skirmishIndex, CollateralDamageChoice choice)` | 7 (end) | (Brood War, BW8.3, `KEY-BW-240`) Only once every skirmish of the battle has resolved (timing gap-fix), for the next due `triggeredCollateralDamage` entry — `skirmishIndex` names that entry's skirmish; the attacker's entries come due before the defender's (`BTL-BG-220`). The Collateral Damage grant's own owner — his surviving front-line unit's card, unlike `ChooseEndOfDestroyUnitsCasualty`'s opponent-chooses shape — resolves `choice` (`DestroyBase`/`DestroyInstallation`/`DestroyAllWorkers`, no fields on any variant) against the recomputed candidate set: an enemy base/installation present in the area, or the opposing side currently having a worker assigned to the area's own Resource card. | `NoCollateralDamageChoicePending`, `CollateralDamageChoiceNotEligible` |
| `ChooseForcedDestroyTarget` | `(PlayerId player, OrderId order, int skirmishIndex, UnitId target)` | 7 | (Brood War, BW8.6, F13) The side opposing a triggered `Ability.ForcesOpponentToDestroyMatchingUnit` grant destroys his own `target` — mirrors `ChooseEndOfDestroyUnitsCasualty`'s opponent-chooses shape, but the recomputed candidate set is battle-wide (every one of his own units currently in the contested area matching the grant's own `UnitPredicate`), not limited to this skirmish. | `NoForcedDestroyChoicePending`, `UnitNotAnEligibleCasualty` |
| `UseRecharge` | `(PlayerId player, OrderId order, int skirmishIndex)` | 7 | (Brood War, BW8.5, `KEY-BW-270`) The Recharge grant's own owner accepts the `RechargeChoiceAwaited` named: the about-to-be-discarded card returns to hand instead, and the granting Technology's depletion token is spent for the rest of the Action Phase. | `NoRechargeChoicePending` |
| `DeclineRecharge` | `(PlayerId player, OrderId order, int skirmishIndex)` | 7 | (Brood War, BW8.5) Declines the recharge; the card discards normally once `SkirmishResolved` folds, and the granting Technology's depletion token is left unspent — free to trigger again later the same Action Phase. Mirrors `DeclineCloakWithdrawal`. | `NoRechargeChoicePending` |
| `ChooseSplashCasualty` | `(PlayerId player, OrderId order, UnitId target)` | 8 Resolve splash damage | Destroys `target` for whichever `triggeredSplash` entry is next in `KEY-BG-190`/`200`'s own priority order (attacker-triggered before defender-triggered; type-restricted before unrestricted). Never offered for an entry with no eligible candidate — `BattleDecider` auto-resolves that one instead. | `NoSplashCasualtyPending`, `UnitNotAnEligibleCasualty` |
| `Retreat` | `(PlayerId player, OrderId order, List<UnitId> units, Optional<RouteId> route, int destAreaIndex)` | 9 Retreat | Move exactly the retreat-owing `units` together to a friendly-or-empty destination (same planet, or across `route`). `BTL-BG-310`: a unit that cannot make the move is **destroyed, not refused** — both when the destination's remaining capacity is used up and when its `UNIT-BW-015` ground-only/flying-only icon excludes that unit's type. `BTL-BG-300` sends the whole stack to ONE area, so a mixed ground/flying stack on a Brood War board routinely has no destination that admits all of it; the player picks the area and thereby which half survives. `BTL-BG-290`'s exception: if every remaining defender has Assist, the *attacker* wins and it's the **defender** who retreats — `pending`'s own `side` names whichever side genuinely owes it, and the attacker then owes `BTL-BG-260`'s excess retreat if he is over the area's unit limit. | `NoRetreatPending`, `RetreatUnitCountMismatch`, `RetreatDestinationSameArea` |
| `DestroyExcessUnits` | `(PlayerId player, OrderId order, List<UnitId> units)` | 9 | Answers a pending `ExcessUnitLoss`: destroys exactly `requiredCount` of the player's own units in the contested area, his choice of which (`BTL-BG-260`/`310`), then the battle closes. Refused if what stays is still over the unit limit, which only giving up the one Assist unit `MOD-BW-130` doesn't count can do. | `NoExcessUnitLossPending`, `RetreatUnitCountMismatch`, `UnitNotInContestedArea`, `AreaUnitLimitExceeded` |
| `UseInfestCommandCenterSwap` | `(PlayerId player, OrderId order, BaseId target)` | 9 Close-out | (Brood War, BW9.15, `INST-BW-050`) Accepts a pending `InstallationSwapOffer`: `target` — the one opposing base `ConstructionQuery.enemyBaseInArea` names — is destroyed and replaced with a fresh Infested Command Center installation of `player`'s own. The offer only ever opens (see `Event.InstallationSwapOfferAwaited`, §5.9) once `player`'s own live Queen and an opposing Terran base both sit in the contested area and his own component count isn't exhausted. | `NoInstallationSwapOfferPending`, `NotYourTurn`, `BaseNotAnEligibleInstallationSwapTarget` |
| `DeclineInfestCommandCenterSwap` | `(PlayerId player, OrderId order)` | 9 | (Brood War, BW9.15) Declines the pending offer; nothing changes and the battle closes as usual. | `NoInstallationSwapOfferPending`, `NotYourTurn` |

### 3.8 Regrouping phase — Steps 8 & 9 (`REGR-BG-*`)

Regrouping Steps 1–7 are automatic (no command) **except** M11.2's new pre-Step-1 pause: if any
player holds an active Industrial/Progressive/Specialized Strategy card, `Event.
RegroupingPhaseBegan.pendingStrategyChoices` names him and Steps 1–7 wait for his own choice
command below before running (the common case — nobody holds one — leaves this list empty and
Steps 1–7 run immediately, unchanged from pre-M11.2). Steps 8 (play Event cards) and 9 (hand-limit
discard) are interactive.

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `UseIndustrialStrategy` | `(PlayerId player, EventCardId card, Payment payment)` | (M11.2) Pre-Step-1: pays the printed 1 mineral + 1 gas to gain 1 conquest point. | `NoStrategyChoiceOwed`, `WrongStrategyChoiceCommand`, payment rejections |
| `UseProgressiveStrategy` | `(PlayerId player, EventCardId card)` | (M11.2) Pre-Step-1: draws the top card of the Event deck (`Event.EventCardDrawn`). | `NoStrategyChoiceOwed`, `WrongStrategyChoiceCommand` |
| `UseSpecializedStrategy` | `(PlayerId player, EventCardId card, Set<CardId> cards)` | (M11.2) Pre-Step-1: recovers up to 2 Combat cards from your discard pile or draw pile into hand. | `NoStrategyChoiceOwed`, `WrongStrategyChoiceCommand`, `IllegalCombatCardRecoverySelection` |
| `DeclineStrategyChoice` | `(PlayerId player, EventCardId card)` | (M11.2) Pre-Step-1: declines the above; only closes your own roster entry. | `NoStrategyChoiceOwed` |
| `PlayEventCard` | `(PlayerId player, PVector<EventCardId> cards, Map<EventCardId,EventCardResolution> resolutions)` | Step 8: execute one or more of your revealed Event cards, in order (mandatory "The End Draws Near" cards must resolve together as exactly `cards`, and with more than one exactly one of them carries a resolution, as they give their bonus once (`REGR-BG-160`); otherwise `cards` is 1 card, or up to `EventCardTurnQuery.eventCardExecutionLimit` — 2 under an active Versatile Strategy, M11.2). Leftover cards are force-discarded, turn ends, unless a Versatile Strategy taken with Informant allows one more (`Event.ExtraEventCardExecutionChanged`): then the leftover cards stay, and `player` sends another `PlayEventCard` or `DeclineEventCards`. `legalCommands` lists every combination of two cards' resolutions only up to 1,000 in total; beyond that it lists each resolution of either card with one of the other's, and any other legal combination can still be submitted. Executing a Strategy card while a different one is already in your play area discards the older one (`REGR-BG-145`, `Event.StrategyCardSuperseded`). `resolutions` (M11.3) carries the extra choice a card whose `EventCardEffect` needs one — keyed by the `EventCardId` it resolves, e.g. a unit-gift card's own `EventCardResolution.GainUnitsChoice`/`GainTransportsChoice` (§3.8.1) — empty/unread for every card that needs none. A recursive design (Informant's stolen card, The End Draws Near's "execute another") can carry a nested entry too, keyed by whichever further card its own resolution reaches into — but only when that target is already visible to the acting player before he plays anything (an opponent's public `InPlayArea` card, or one of his own other held cards); see `ResolveDrawnEventCard` below for the one recursive design (Accelerated Progress) this never covers. Refused outright while `EventCardTurnQuery.pendingRecursiveResolution` names a card for you — resolve that first. Convenience constructors `(PlayerId, EventCardId)`, `(PlayerId, PVector<EventCardId>)`, and `(PlayerId, EventCardId, EventCardResolution)` still exist, each defaulting `resolutions` as appropriate. | `NoEventCardTurnPending`, `RecursiveEventCardResolutionMustBeResolvedFirst`, `EventCardNotHeld`, `EndDrawsNearCardMustBePlayedFirst`, `IllegalEventCardSelection`, `IllegalEventCardResolution`, `WrongRaceUpgrade` |
| `DeclineEventCards` | `(PlayerId player)` | Step 8: execute none; all held cards force-discarded. Refused if you hold a mandatory card. While `EventCardTurnQuery.pendingRecursiveResolution` names a card for you, discards that card without effect instead (refused if it is "The End Draws Near"), since not every drawn card can be executed. | `NoEventCardTurnPending`, `RecursiveEventCardResolutionMustBeResolvedFirst`, `EndDrawsNearCardMustBePlayedFirst` |
| `ResolveDrawnEventCard` | `(PlayerId player, EventCardId card, Map<EventCardId,EventCardResolution> resolutions)` | (Gap-fix, GitHub issue #23) Step 8 continuation: finishes executing `card` — the one card `EventCardTurnQuery.pendingRecursiveResolution` currently names for you, drawn by an earlier `PlayEventCard`'s own Accelerated Progress effect (`Event.EventCardDrawnForImmediateExecution`) but not yet resolved. Split into its own command specifically because `card`'s identity is genuinely unknowable to any caller before the draw already happened — unlike Informant/The End Draws Near's own recursive targets (always already visible), so folding this into the same atomic `PlayEventCard` that drew it would force `legalCommands` to either leak `GameState.eventDeck()`'s hidden order or guess. `resolutions` is the same shape `PlayEventCard.resolutions` uses; if `card`'s own resolution turns out to be another Accelerated Progress or an unresolved "The End Draws Near," this pauses again the same way, awaiting a further `ResolveDrawnEventCard`. Convenience constructor `(PlayerId, EventCardId)` defaults `resolutions` to empty. Accelerated Progress with the Event deck empty draws nothing and has no effect (`SET-BG-070`: the deck is never reshuffled), so it no longer answers `EventDeckExhausted`; every other draw (Research, the Event-card option, an obstructed order, Progressive Strategy, the Special Research capability) likewise draws nothing from an empty deck and the rest of the action still happens. | `NoEventCardTurnPending`, `NoRecursiveEventCardResolutionPending` |
| `DiscardCombatCards` | `(PlayerId player, Set<CardId> cards)` | Step 9: discard `cards` from your hand toward your limit (`EventCardTurnQuery.combatCardHandLimit` — +1 under an active Aggressive Strategy, M11.2). May take several commands; `cards` may be empty. | `NoDiscardOwed`, `CardNotInHand` |

#### 3.8.1 `EventCardResolution` (M11.3–M11.5)

`sealed interface engine.command.EventCardResolution` — the extra player choice `PlayEventCard`
needs to execute a card whose `EventCardEffect` requires more than "which card": which printed
OR-branch, and where. Carried on `PlayEventCard.resolutions`, keyed by the `EventCardId` it
resolves.

| Variant | Components | Resolves |
|---|---|---|
| `GainUnitsChoice` | `(int optionIndex, PlanetId planet, int areaIndex, PSet<UnitId> destroyed)` | `EventCardEffect.GainUnits`/`GainUnitsOrTransports`'s own unit branch — the `optionIndex`'th printed OR-branch, all landing in `areaIndex` of `planet`. Each branch names one race's own units (each design prints one branch per race, disambiguating the same effect rather than offering a strategic choice); `optionIndex` must name the branch matching your own race, else `WrongRaceUpgrade` (`REGR-BG-140`). `destroyed` (usually empty) names your own units of the granted types destroyed first when too few unbuilt figures are left (from anywhere) or the area is too full (from that area); any other unit, or one the gift fits without, is `IllegalEventCardResolution` (`UNIT-BG-090`). |
| `GainTransportsChoice` | `(PSet<RouteId> routes)` | `EventCardEffect.GainUnitsOrTransports`'s own transport branch (Invasion Preparation), or `RelocatesOrGrantsTransports`'s own "gain" branch (Emergency Rerouting) — one free transport on each of `routes`, which must number exactly the effect's own printed route count and each be a distinct, real route. |
| `DepleteAreasChoice` | `(PSet<ResourceCardId.AreaResourceCardId> areas)` | (M11.4) `EventCardEffect.DepleteAreas` (Refinery Bombardement/Sabotage, Materials Shortage) — every named area, still resource-providing and not yet `FULLY_DEPLETED`, steps up one `Depletion` level. |
| `UndepleteAreaChoice` | `(Optional<ResourceCardId.AreaResourceCardId> area)` | (M11.4, Rich Vein) `EventCardEffect.GrantsWorkersAndOptionallyUndepletesArea`'s own optional half — `area`, if named, must be `PARTIALLY_DEPLETED` and steps back down to `NONE`. |
| `RelocateTransportsChoice` | `(Map<TransportId,RouteId> moves)` | (M11.4, Emergency Rerouting) `EventCardEffect.RelocatesOrGrantsTransports`'s own "relocate" branch — reassigns up to `maxTransportsToRelocate` of your own transports to another route each; the *final* per-player route configuration (moved and unmoved transports alike) must stay distinct, so two transports may legally swap into each other's vacated routes in the same command. |
| `ChooseRouteChoice` | `(RouteId route)` | (M11.4, Stellar Maelstrom) `EventCardEffect.DestroysTransportsOnChosenRoute` — every transport on `route`, any owner, is destroyed. |
| `SwapZAxisRouteEndpointsChoice` | `(RouteId routeA, boolean routeAMajorEnd, RouteId routeB, boolean routeBMajorEnd)` | (M11.4, Navigation Error) `EventCardEffect.SwapsZAxisRouteEndpoints` — swaps `routeA`'s named end with `routeB`'s named end; `routeA`/`routeB` must be distinct `NavigationRoute.ZAxisRoute`s and neither may connect the same planet on both ends post-swap (`GAL-BG-110`). |
| `RelocateUnitsChoice` | `(PVector<UnitId> units, PlanetId planet, int areaIndex)` | (M11.4, Surprise Assault) `EventCardEffect.RelocatesUpToNUnitsToAnyPlanet` — moves up to `maxUnits` of your own units (all sharing one source area, derived from `units` itself) to `areaIndex` of `planet`, any planet in the galaxy; units beyond its capacity are destroyed instead, in list order. An empty `units` list is the legal "move none" case. |
| `PurchaseBuildingOrModuleChoice` | `(Command.PurchaseBuildingOrModule.Upgrade upgrade, Payment payment)` | (M11.5, Base Construction/Brilliant Engineering) `EventCardEffect.GrantsBuildingOrModule` — names the building/module (reusing `Command.PurchaseBuildingOrModule.Upgrade`'s own `Building`/`Module` shape) and its funding payment. `payment` must be empty when the effect is free (`Cost(0,0)`); otherwise it must match the printed cost exactly or the standing one-resource discount (`SPO-BG-060`'s own arithmetic, reused verbatim); `payment.tokens()` (`RES-BW-105`) is accepted the same way an ordinary purchase's is, though `legalCommands` doesn't yet suggest a token-assisted candidate here (BW2, deliberately deferred — no producer of resource tokens exists until BW3/BW9/BW11). Every ordinary purchase legality check applies unchanged (`BLG-BG-010`/`040`, `MOD-BG-010`). |
| `PurchaseTechnologyChoice` | `(String techName, Payment payment, boolean addOneToHand)` | (M11.5, Technological Advance/Technological Breakthrough) `EventCardEffect.GrantsTechnology` — names the technology design still in your `Player.technologyDeck` (`RCH-BG-050`) and its funding payment, exactly `PurchaseBuildingOrModuleChoice`'s own free/discount shape (including its own not-yet-suggested token-assisted candidate). `addOneToHand` exercises the printed "add one purchased card directly to your hand" option — legal only when the gained technology actually joins the Combat deck (never a `TechnologyOutcome.PermanentPlayAreaEffect` design); the lowest-index gained copy moves deterministically (`SPO-BG-110`'s "no player choice among fungible copies" precedent). |
| `ChooseOpponentsEventCardChoice` | `(EventCardId card)` | (M11.6, Saboteur/Informant) Names `card` — currently sitting in some *other* player's own `EventCardLocation.InPlayArea` — to discard (`EventCardEffect.DiscardsOpponentsEventCard`) or steal-and-execute (`StealsAndExecutesOpponentsEventCard`); identically shaped for both. When no card sits in any other player's play area, the card takes no resolution at all and executes without effect (gap-fix, random playouts), so one drawn by Accelerated Progress can still be resolved. |
| `GainConquestPointChoice` | `()` | (M11.6, The End Draws Near) The first branch of `EventCardEffect.OffersConquestPointOrExecutesAnotherEventCard` — the printed conquest point instead of executing another card. |
| `DefendOrderChoice` | `(PlanetId planet, int areaIndex)` | (BW11, Fortified Position) `EventCardEffect.ExecutesDefendOrder` — the friendly area the Defend order goes in, held to `UseDefendOrder`'s own checks (`NoDefendOrderTokenAvailable`, `AreaIndexOutOfRange`, `AreaNotFriendly`, `GuardTokenComponentLimitExceeded`) but not to `DEF-BW-050`'s once-per-Planning-Phase cap. Opens `Frame.DefendFrame` above the `RegroupingFrame`; finish it with `MoveUnitForDefend`/`TransportUnitForDefend`/`PassDefendMoveUnits`, which closes your Step 8 turn. Omit it only when no Defend order can be placed anywhere (no friendly area, or no guard token left): the card then resolves with no effect. With two cards in one `PlayEventCard` (Versatile Strategy), Fortified Position must be the last one, else `IllegalEventCardSelection`. |
| `ExecuteLeadershipCardChoice` | `(LeadershipCardId card, PVector<Placement> placements)`, `Placement(PlanetId planet, int areaIndex, Optional<UnitId> destroyedForFigure)` | (BW11, Inspiring Leadership) `EventCardEffect.ExecutesUnusedStageIILeadershipCard` — `card` must be a Stage II Leadership card of your own faction that you have not chosen (`LEAD-BW-010`), else `WrongLeadershipCardFactionOrStage`. It resolves as at a Choose Leadership Cards reveal, but its board placements are committed here: exactly one `Placement` for a Hero-trait card (validated exactly as `PlaceHero`, `destroyedForFigure` included) and for Cerebrate Doggath (as `PlaceInstallation`; `destroyedForFigure` empty), exactly `LeadershipChoiceQuery.conquestPointTokensOwed` for Tactical Mastery (each as `PlaceConquestPointToken`, in order), and none for every other card. A hero or token with no legal area is spent and takes no placement. A wrong placement count is `IllegalEventCardResolution`; an illegal placement is refused with that command's own rejection. |
| `ExecuteAnotherEventCardChoice` | `(EventCardId card)` | (M11.6, The End Draws Near) The second branch — names `card`, one of your own other currently-`Revealed` cards this turn, to execute right now instead (recurses into the same reentrant resolution helper Accelerated Progress/Informant use, below). Refused (`IllegalEventCardResolution`) if `card` names itself or isn't currently `Revealed` for you (already resolved earlier in the same command doesn't count twice). |
| `ReceiveResourceTokensAndFreeTechnologyChoice` | `(Optional<ResourceType> chosenTokenType, boolean takeTechnology)` | (BW11, Encrypted Data Chip/Xel'Naga Artifact) `EventCardEffect.GrantsResourceTokensThenOffersFreeRaceTechnology` — `chosenTokenType` must be present exactly when the card grants chosen tokens (Encrypted Data Chip's "1 mineral or 1 gas"; Xel'Naga Artifact's tokens are fixed). The tokens always arrive (`Event.ResourceTokensGranted`). `takeTechnology` takes the printed free technology for **your own race only** (Zerg/Terran/Protoss: Parasite/Restoration/Cloaking Field, or Consume/Defense Matrix/Maelstrom) via `Event.TechnologyGrantedByEventCard` with no payment; refused with `TechnologyNotInDeck` (`RCH-BG-050`) once it is no longer in your Technology deck. |

Unit/transport gifts emit `Event.UnitsGrantedByEventCard(PlayerId player, EventCardId card,
PSet<UnitId> units, PlanetId planet, int areaIndex)` (unit branch) or
`Event.TransportsGrantedByEventCard(PlayerId player, EventCardId card,
Map<TransportId,RouteId> transportRoutes)` (transport branch) — both always immediately follow the
triggering `Event.EventCardExecuted` and redact fully public (a gifted unit/transport taking the
field is always an open, physical act). Both events install a gift already minted by `decide`
(docs/architecture.md §4 principle 2), the same "decide mints, apply installs" split every other
construction event follows; `AreaOccupiedByEnemy`/`AreaUnitLimitExceeded` (`RuleId.UNIT_BG_010`)
reuse `BuildDecider`'s own destination-legality checks verbatim — a gifted unit is not exempt from
the ordinary area cap — and `TransportAlreadyOnRoute` (`RuleId.BLD_BG_100`) does the same for the
transport branch. A gift is likewise not exempt from `RuleId.UNIT_BG_050`'s physical component-count
limit (gap-fix): the transport branch (`grantTransports`, backing both `RelocatesOrGrantsTransports`'
own gain branch and `GainUnitsOrTransports`' own transport branch) refuses with
`TransportComponentLimitExceeded` if the gift would push your total transport count past your
race's printed component count, and the unit branch (`grantUnits`, backing both `GainUnits` and
`GainUnitsOrTransports`' own unit branch) refuses with `UnitComponentLimitExceeded` per distinct
`UnitDefId` in the gift, the same per-unit-type cap `BuildUnit` itself enforces. Rich Vein's own
worker gift (`GrantsWorkersAndOptionallyUndepletesArea`) is capped instead: you gain as many workers
as you have tokens left, possibly none, and the undeplete happens either way.

Purchase cards (M11.5) emit `Event.BuildingGrantedByEventCard(PlayerId player, EventCardId card,
BuildingDefId building, BuildingType track, int level, Map<ResourceCardId,CardPayment> payments,
Map<ResourceType,Integer> tokensSpent)` or
`Event.ModuleGrantedByEventCard(PlayerId player, EventCardId card, ModuleDefId module,
Map<ResourceCardId,CardPayment> payments, Map<ResourceType,Integer> tokensSpent)`
(`PurchaseBuildingOrModuleChoice`'s two branches) and
`Event.TechnologyGrantedByEventCard(PlayerId player, EventCardId card, String techName,
PSet<CardId> cardsGained, TechnologyDestination destination, PSet<CardId> technologyDeck,
PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, PSet<CardId> playAreaTechnologies,
Map<ResourceCardId,CardPayment> payments, Map<ResourceType,Integer> tokensSpent, Rng rng)`
(`PurchaseTechnologyChoice`) — all four fully
public, mirroring `BuildingPurchased`/`ModulePurchased`/`TechnologyPurchased`'s own established
treatment exactly, minus the `OrderId` those carry: a card-funded purchase is never tied to an open
Build/Research order, so `Applier` never touches any `Frame.BuildFrame`/`Frame.ResearchFrame` field
folding these (unlike the ordinary-purchase events, which also mark `buildingPurchased`/
`modulePurchased`/`purchasedCombatDeckCards` on the open frame). `addOneToHand` trails
`TechnologyGrantedByEventCard` with `Event.TechnologyCardMovedToHandByEventCard(PlayerId player,
EventCardId card, CardId movedCard, PVector<CardId> combatCardDrawPile, PSet<CardId> hand)` when
named, mirroring `TechnologyCardMovedToHand`'s own fold. The race/level/module-space legality
(`WrongRaceUpgrade`/`BuildingLevelSkipped`/`ModuleSpaceExhausted`) and technology-deck-membership
legality (`TechnologyNotInDeck`) reuse new package-private `BuildDecider.classifyBuildingPurchase`/
`classifyModulePurchase`/`ResearchDecider.classifyTechnologyPurchase` helpers, factored out of the
ordinary `PurchaseBuildingOrModule`/`PurchaseTechnology` deciders themselves so both call sites stay
a single source of truth.

M11.4's own five new events — `Event.AreasDepletedByEventCard(PlayerId player, EventCardId card,
Map<ResourceCardId.AreaResourceCardId,Depletion> depletions)`, `Event
.WorkersGrantedByEventCard(PlayerId player, EventCardId card, int workers)`, `Event
.AreaUndepletedByEventCard(PlayerId player, EventCardId card,
ResourceCardId.AreaResourceCardId area)`, `Event.TransportsRelocatedByEventCard(PlayerId player,
EventCardId card, Map<TransportId,RouteId> newRoutes)`, and `Event
.NavigationRouteEndpointsSwapped(PlayerId player, EventCardId card, RouteId routeA, boolean
routeAMajorEnd, RouteEndpoint newRouteAEndpoint, RouteId routeB, boolean routeBMajorEnd,
RouteEndpoint newRouteBEndpoint)` — all likewise trail `EventCardExecuted` and redact fully public.
`WorkersGrantedByEventCard` lands its workers directly in `WorkerPool.available` (unlike an
ordinary Build order's own `unavailable` destination, `BLD-BG-080`) since Rich Vein's own printed
text places them "in your Worker Pool area" rather than the unavailable-workers area. Stellar
Maelstrom's own destruction instead reuses `Event.TransportDestroyed` verbatim (one per transport
found on the chosen route), and Surprise Assault's own relocation reuses `Event.UnitMoved`/
`UnitDestroyed` verbatim (`BattleAbilityDecider.decideUseRetreatEventCard`'s own capacity-vs-destroy
shape) — neither needed a new event of its own.

**M11.6 — Planning-phase, meta/cross-player/recursive cards, and close-out.** Accelerated
Progress ("draw the top card of the Event deck and immediately execute it"), Informant ("take an
opponent's card and execute it"), and The End Draws Near's own `ExecuteAnotherEventCardChoice`
branch all bottom out in one shared reentrant helper, `EventCardDecider.resolveCard(state, catalog,
player, card, resolutions)` — resolves exactly one concrete card right now (its own
`EventCardExecuted` plus whatever its `EventCardEffect` needs, including a further nested
`resolveCard` call), called both by `PlayEventCard`'s own per-card turn-cycle loop and by every
recursive trigger, so nesting is a property of the call graph, not a hand-rolled special case per
card. Informant needs no separate "stolen" event — re-executing the target under the acting player
is itself the whole ownership transfer, since `InPlayArea` cards are already fully public either
way (Finding 5). Saboteur emits
`Event.EventCardDiscardedBySaboteur(PlayerId actor, PlayerId targetOwner, EventCardId target)`,
trailing the triggering `EventCardExecuted`, fully public. Stalling Tactic emits `Event
.ConquestPointsGained` plus `Event.EventCardShuffledBackIntoDeck(PlayerId player, EventCardId
card, PVector<EventCardId> eventDeck, Rng rng)` — the card's own `GameState.eventCards` entry is
removed entirely (a card back in the deck carries none, docs/architecture.md §4) and `eventDeck`
installs the freshly `Rng`-shuffled order; redacted to `eventDeckSize` only (never the full order,
the same `EventDeckAssembled` treatment — exposing it would let a viewer predict every future
Event-card draw). `decidePlayEventCard`'s own end-of-turn "discard leftover held cards" pass now
filters against the *post-loop* state, not just `toExecute`, so a held card The End Draws Near's
own recursion already swept out of `Revealed` is never also force-discarded as though untouched —
and a card named twice (once directly in `toExecute`, once via a nested `ExecuteAnotherEventCardChoice`)
is refused with `EventCardNotHeld` on its second, already-resolved attempt, rather than silently
double-executed.

**Gap-fix (post-M11.6, GitHub issue #23) — Accelerated Progress split into two commands.**
Accelerated Progress's own recursive target — `state.eventDeck()`'s top card — is the one case
`resolveCard`'s shared reentrant helper never actually reaches into: unlike Informant's target
(already public) or The End Draws Near's (the player's own other held card), nobody — including a
`legalCommands(state, player)` caller — can know that card's identity before the draw genuinely
happens, so bundling its resolution into the same atomic `PlayEventCard` that draws it would force
`legalCommands` to either leak `eventDeck`'s hidden order into an offered `Command` or guess.
`resolveDrawsAndExecutesTopEventCard` now draws and stops there, emitting `Event
.EventCardDrawnForImmediateExecution(PlayerId player, EventCardId card)` — `card` present only for
`player` (the same asymmetric redaction `EventCardsRevealedToOwner` already gets), installed at the
new `EventCardLocation.DrawnForImmediateExecution(player)` rather than `Revealed` (never an ordinary
`PlayEventCard` target). `Command.ResolveDrawnEventCard`
(above) executes it, offered by `legalCommands` only once that reveal has
already happened — by which point the card is exactly as safe to recurse into as an Informant/The
End Draws Near target, so `LegalCommandGenerator` reuses the very same recursive-candidate logic.
If the resolved card turns out to be itself another Accelerated Progress (or an unresolved "The End
Draws Near"), this pauses again the same way, so a chain plays out over as many `ResolveDrawnEventCard`
commands deep as it recurses. `EventCardTurnQuery.pendingRecursiveResolution(state, player)` is the
new derived query naming the pending card, if any; `currentPlayer` now also treats it as keeping
`player` on the clock even while he holds no ordinary `Revealed` card. An ordinary `PlayEventCard`
is refused (`RecursiveEventCardResolutionMustBeResolvedFirst`) the whole time a resolution is
pending; `DeclineEventCards` passes the drawn card up, except "The End Draws Near".

Preemptive Action/Unexpected Action/Double Time (§3.2/§3.3) are the three M11.6 designs that don't
route through `PlayEventCard`/`resolveCard` at all — each is a genuinely different trigger point
(Planning-phase-open, Planning-phase-close, immediately-before-order-execution), so "executing"
one of these cards at Step 8 only ever places it in your play area (exactly M11.1's own battle-
modifier precedent); their new events (`Event.PreemptiveActionUsed`/`PreemptiveActionDeclined`/
`UnexpectedActionUsed`/`UnexpectedActionDeclined`/`PlanningPhaseCloseChoicesOpened`/
`DoubleTimeUsed`, all fully public) are documented in full at their own command rows above.

### 3.9 Voluntary destruction (`UNIT-BG-070`)

Legal only while `player` is executing an order (a `BuildFrame`, `MobilizeFrame` or `ResearchFrame` is
open, else `WrongPhase`), and **refused while any `BattleFrame` is on the stack**.

| Command | Components | Key rejections |
|---|---|---|
| `DestroyUnit` | `(PlayerId player, UnitId unit)` | `UnitNotOwnedByPlayer`, `CannotDestroyDuringBattle`, `WrongPhase` |
| `DestroyBase` | `(PlayerId player, BaseId base)` | `BaseNotOwnedByPlayer`, `CannotDestroyDuringBattle`, `WrongPhase` |
| `DestroyTransport` | `(PlayerId player, TransportId transport)` | `TransportNotOwnedByPlayer`, `CannotDestroyDuringBattle`, `WrongPhase` |

### 3.10 Brood War — Leadership cards, off-board units, Regrouping-Phase choices & the Special Order Pool (BW3–BW5)

Brood War only (`Ruleset.broodWar()`). See §8.2/§8.3/§8.6 for the new `Frame`/`Player`/`Unit`/
`LeadershipCardId` shapes these read and write.

**The Special Order Pool (BW5.1/5.2, `SPO-BW-*`/`EXEC-BW-055`/`REGR-BW-105`)** adds no new command
shape of its own — it widens `PlaceOrder`'s own supply check (§3.2 above) and `ExecuteOrder`'s own
gate (§3.3 above). When a genuinely gold order genuinely executes off a strategic-area planet, its
token installs into `Player.specialOrderPool` instead of returning to unused supply — `OrderReturned`
carries this as `toSpecialOrderPool` (§5.2); Step 4 of Regrouping (§3.8) returns every pooled token
to unused via `Event.SpecialOrdersRetrievedFromPool` (§5.10). While a player controls a strategic
area (`AreaDef.strategic`, §9.2), *every* order he executes there — gold or not — gets every
`SPO-BG-050`…`110` capability an actually-gold order would (`SpecialOrderQuery.executesAsSpecial`),
exempt from the pool entirely: it always returns straight to unused.

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `ChooseLeadershipCard` | `(PlayerId player, LeadershipCardId card, Optional<LeadershipCardResolution> resolution)` | Secretly commits `card` to the open `PendingLeadershipChoice` (Setup's `SET-BW-075` or Regrouping's `REGR-BW-107`); `resolution` carries the extra choice a card whose effect needs one requires — see §8.2 for the `LeadershipCardResolution` variants. Once the whole roster has committed, the same command reveals and resolves every chosen card in clockwise-from-first-player order (`LEAD-BW-040`), possibly emitting many trailing events at once (see §5.10). A 2-arg overload omits `resolution`. `legalCommands` offers Storage Facilities once per way to split its mandatory game-start tokens between minerals and gas. | `NoLeadershipChoicePending`, `NotAwaitingLeadershipChoice`, `WrongLeadershipCardFactionOrStage`, `LeadershipCardEffectNotYetAvailable`, `IllegalLeadershipCardResolution` |
| `UseSubtlePlanning` | `(PlayerId player, EventCardId card)` | (BW11, Subtle Planning) Discards your own play-area Subtle Planning `card` to choose your Leadership card after everyone else reveals. Legal only at a **Regrouping** roster (`REGR-BW-107`, never Setup's) while you are still in `awaiting` (not yet committed). Moves you to `PendingLeadershipChoice.deferred`; once `awaiting` empties (possibly in this same command) the others' cards reveal and resolve (`LeadershipCardsRevealed`, omitted if nobody committed) and `LeadershipChoiceOpened(stage, deferred)` re-opens the roster for the deferred players, answered with ordinary `ChooseLeadershipCard`s. If a revealed Teeming Spawn opens its Build order, the re-opened roster waits beneath that `BuildFrame` until it closes. | `NoLeadershipChoicePending`, `NotAwaitingLeadershipChoice`, `WrongEventCardEffectCommand` |
| `DeclineOrderRevealReaction` | `(PlayerId player)` | Decision D12: declines your own live reaction to the order just revealed by `Event.OrderRevealReactionsOpened` — draining `Frame.ExecutionFrame.pendingOrderRevealReactions` is the only effect. | `NoOrderRevealReactionPending` |
| `ChooseRegroupingResourceTokens` | `(PlayerId player, Map<ResourceType, Integer> tokens)` | Storage Facilities' own recurring per-Regrouping-Phase token grant: `tokens`' total must not exceed `min(Player.workerPool.available, maxPerRegroupingPhase)`, both read live off the still-open roster (Step 4's own worker retrieval can't have run yet). Legal only while `player` is on `Frame.RegroupingFrame.pendingResourceTokenChoices`. | `NoResourceTokenChoicePending`, `InvalidResourceTokenChoice` |
| `UndepleteResourceCards` | `(PlayerId player, PSet<ResourceCardId.AreaResourceCardId> cards)` | Riches Of Aiur's own end-of-Regrouping-Phase choice: steps up to two of your own `PARTIALLY_DEPLETED` Resource cards back to `NONE`. `cards` may be empty (the printed "you may" declined). Legal only while `player` is on `Frame.RegroupingFrame.pendingUndepleteChoices`. | `NoUndepleteChoicePending`, `IllegalUndepleteChoice` |
| `MoveUnitsFromLeadershipCard` | `(PlayerId player, OrderId order, PSet<UnitId> units, int areaIndex)` | Covert Operations: moves `units`, currently held on your own Covert-Operations-style card, onto `areaIndex` of the active planet — legal only while a `Frame.MobilizeFrame` for your own `order` is open. Follows ordinary Move Units destination rules: the area restriction, a Maelstrom block, only the order's one enemy area, and, into an area holding an enemy unit, the attacker's expanded limit; otherwise the ordinary area unit limit. Folds into `Frame.MobilizeFrame.movedThisOrder` exactly like `MoveUnit`. | `NoMobilizeInProgress`, `NotYourTurn`, `UnitNotHeldOnLeadershipCard`, `AreaIndexOutOfRange`, `AreaRestrictsUnitType`, `BlockedByMaelstrom`, `SecondEnemyAreaThisOrder`, `AreaUnitLimitExceeded` |
| `UseConclaveFleetReaction` | `(PlayerId player, PSet<UnitId> units, PlanetId planet, int areaIndex)` | Conclave Fleet, Decision D12's "use" counterpart to `DeclineOrderRevealReaction`: moves `units`, held on your Conclave Fleet card, into `areaIndex` of `planet`, which must hold one of your own bases. Legal only while `player` is on `Frame.ExecutionFrame.pendingOrderRevealReactions` (opened for *any* player's revealed Mobilize order, not just your own). | `NoOrderRevealReactionPending`, `UnitNotHeldOnLeadershipCard`, `NoFriendlyBase`, `AreaIndexOutOfRange`, `AreaUnitLimitExceeded` |
| `UseMaelstromReaction` | `(PlayerId player, CardId card)` | (BW9.14, Decisions D8/D12) Maelstrom's own "use" counterpart to `DeclineOrderRevealReaction`: `card`, one of your own owned `Player.playAreaTechnologies` carrying `Ability.BlocksOpposingMobilizeIntoOwnUnitAreas`, returns to your Technology deck (`KEY-BG-120`) and you're recorded on `Frame.ExecutionFrame.maelstromBlockers` for the rest of the revealed order's own Move Units step — `MobilizeDecider` then refuses that order's own moves into any area holding your Dark Archon. Legal only while `player` is on `Frame.ExecutionFrame.pendingOrderRevealReactions`. | `NoOrderRevealReactionPending`, `PlayAreaTechnologyNotOwned`, `NotAMaelstromCard` |
| `BuildUnitOntoLeadershipCard` | `(PlayerId player, OrderId order, UnitDefId unit, LeadershipCardId card, Payment payment, boolean useSpecialDiscount)` | Covert Operations' or Conclave Fleet's own "whenever you build a unit, you may place it on this card instead" — `BuildUnit` with `areaIndex` replaced by `card`; same `Frame.BuildFrame`/`BuildStep.UNITS`/unlock/build-limit/friendly-base/payment preconditions as `BuildUnit`'s own ordinary (non-tech-required) path, deliberately with **no** tech-required-unit destroy-cost option. `card` must be one of `player`'s own chosen, in-play-area cards whose grant covers `unit`'s type (Conclave Fleet: any type; Covert Operations: Ghost only). | `WrongBuildStep`, `UnitTypeNotUnlocked`, `UnitBuildLimitExceeded`, `NoFriendlyBase`, `IllegalLeadershipCardBuildDestination`, `UnitComponentLimitExceeded` |
| `PlaceInstallation` | `(PlayerId player, PlanetId planet, int areaIndex)` | (BW4.4) The Overmind's or Warp Gate's own post-starting-forces token placement, or (BW10.9) Cerebrate Doggath's own reveal-time placement: `areaIndex` of `planet` must be any friendly area (`ConstructionQuery.isFriendlyArea`), not `UNIT-BW-017`-flying-restricted, and not already holding any base/installation. Legal only while `player` is named by whichever frame is at the stack head's own `pendingInstallationDecision` — `Frame.SetupFrame` for a card resolved at Setup, `Frame.RegroupingFrame` for one resolved mid-game — the installation type comes from that pending decision, not the command. Mandatory; no decline command exists. | `NoInstallationDecisionPending`, `AreaIndexOutOfRange`, `AreaRestrictsBaseOrInstallation`, `AreaAlreadyHasBaseOrInstallation`, `AreaNotFriendly`, `InstallationComponentLimitExceeded` |
| `UseWarpGateRelocation` | `(PlayerId player, PSet<UnitId> units, PlanetId planet, int areaIndex)` | (BW4.4) Warp Gate's own end-of-Regrouping-Phase relocation: moves `units`, all currently sharing your Warp Gate installation's own area, into `areaIndex` of `planet`, any friendly or empty area (`UNIT-BW-015`/area-unit-limit obeyed). Legal only while `player` is on `Frame.RegroupingFrame.pendingWarpGateRelocationChoices`. | `NoWarpGateRelocationChoicePending`, `UnitsNotInWarpGateArea`, `AreaIndexOutOfRange`, `AreaRestrictsUnitType`, `AreaOccupiedByEnemy`, `AreaUnitLimitExceeded` |
| `DeclineWarpGateRelocation` | `(PlayerId player)` | (BW4.4) Declines this Regrouping Phase's own relocation option — draining the roster is the only effect. Its own command, not an empty-`units` variant of `UseWarpGateRelocation`, since a genuine relocation always needs a real destination. | `NoWarpGateRelocationChoicePending` |
| `PlaceHero` | `(PlayerId player, LeadershipCardId card, PlanetId planet, int areaIndex, Optional<UnitId> destroyedForFigure)` | (BW10.1, `HERO-BW-020`/`040`/`050`) Places `card`'s own granted hero figure (`LeadershipCardEffect.GrantsHero#figure`) in `areaIndex` of `planet`, any friendly area (`UNIT-BW-015`/area-unit-limit obeyed). `destroyedForFigure` names one of your own units of the hero's type destroyed to free its figure (`HERO-BW-050`, `LeadershipChoiceQuery.heroGainFit`): it must be present when no unbuilt figure of that type remains, and is refused otherwise, also in a full area. Legal only while `player` is on `Frame.RegroupingFrame.pendingHeroPlacements` — opened by the card's own reveal (`LeadershipDecider#resolveGrantsHero`) only when a legal area exists at that moment; otherwise the hero is spent, not refused (`Event.HeroPlacementImpossible`, §5.10). If other Regrouping choices later leave no legal area, the open placement lapses the same way. | `NoHeroPlacementPending`, `WrongLeadershipCardFactionOrStage`, `IllegalLeadershipCardResolution`, `AreaIndexOutOfRange`, `AreaNotFriendly`, `AreaRestrictsUnitType`, `AreaUnitLimitExceeded`, `UnitComponentLimitExceeded` |
| `RespawnHero` | `(PlayerId player, PlanetId planet, int areaIndex, Optional<UnitId> destroyedForFigure)` | (BW10.7, Torrasque, `HERO-BW-020`/`050`) The same gain procedure as `PlaceHero` (`destroyedForFigure` included, for a figure or for room), with a narrower area predicate — `areaIndex` of `planet` must contain 1 of your own bases or your own Overmind installation (`LeadershipChoiceQuery.isBaseOrOvermindInstallationArea`), not merely any friendly area. Carries no `card` field — derived from `Player.chosenLeadershipCards` as the card granting a respawning hero (`LeadershipChoiceQuery.heroCardWhere`; since BW11's Inspiring Leadership a player can hold two Stage II cards). Legal only while `player` is on `Frame.RegroupingFrame.pendingHeroRespawn` — opened the instant Step 9 begins, alongside `pendingWarpGateRelocationChoices`, only when the hero is currently absent, is not still awaiting its first `PlaceHero`, and a legal area exists. | `NoHeroRespawnPending`, `IllegalLeadershipCardResolution`, `AreaIndexOutOfRange`, `AreaLacksBaseOrOvermindInstallation`, `AreaRestrictsUnitType`, `AreaUnitLimitExceeded`, `UnitComponentLimitExceeded` |
| `DeclineHeroRespawn` | `(PlayerId player)` | (BW10.7, Torrasque) Declines this Regrouping Phase's own respawn option — draining `pendingHeroRespawn` is the only effect. Its own command, not an empty-destination variant of `RespawnHero`, the same reasoning `DeclineWarpGateRelocation` already gives. | `NoHeroRespawnPending` |

### 3.11 Brood War — the Defend order & guard tokens (BW6)

Brood War only (`Ruleset.broodWar()` — gated via `FactionSheetDef.defendOrderTokenCount`, `0` on
every base-game sheet). See §8.2 for `Frame.DefendFrame`/`Frame.PlanningFrame
.usedDefendOrderThisPhase`, §8.6 for `GuardToken`/`GuardTokenId`.

`UseDefendOrder` is a genuine alternative to `PlaceOrder` for the same Planning-Phase turn — it
never creates an `Order`/`OrderId` at all (Decision D7), and doesn't touch `Frame.PlanningFrame
.pending` itself; the turn only advances once `PassDefendMoveUnits` closes the sequence out, via
the same `PlanningDecider.planningTurnTail` helper `PlaceOrder`'s own last-placement-this-round case
uses. `MoveUnitForDefend`/`TransportUnitForDefend` are `MoveUnit`/`TransportUnit`'s own narrower
Defend-order siblings — no destination parameter, since every move lands in the Defend order's own
chosen area. `UseGuardToken` is a new Step-2 (start-of-battle) option, alongside
`UseStartOfBattleAbility`/`UseEventCardStartOfBattleAbility` (§3.9).

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `UseDefendOrder` | `(PlayerId player, PlanetId planet, int areaIndex)` | Resolves your one-per-Planning-Phase Defend order immediately: `areaIndex` of `planet` must already be genuinely friendly (`ConstructionQuery.isFriendlyArea` — friendly-**or-empty** doesn't qualify, unlike `MoveUnit`'s own destination). Pushes `Frame.DefendFrame` above the open `Frame.PlanningFrame`. | `WrongPhase`, `PreemptiveActionChoicePending`, `PlanningScheduleExhausted`, `NotYourTurn`, `NoDefendOrderTokenAvailable`, `DefendOrderAlreadyUsedThisPhase`, `AreaIndexOutOfRange`, `AreaNotFriendly`, `GuardTokenComponentLimitExceeded` |
| `MoveUnitForDefend` | `(PlayerId player, UnitId unit)` | Relocates your own `unit`, already on the open `Frame.DefendFrame`'s planet, into that frame's own `areaIndex` — the intra-planet half of `DEF-BW-030`. Subject to the same once-per-order relocation rule `MoveUnit` obeys; a unit already in that area is refused. | `NoDefendOrderInProgress`, `UnitNotOwnedByPlayer`, `UnitNotOnActivePlanet`, `UnitAlreadyInArea`, `UnitAlreadyMovedThisOrder`, `AreaRestrictsUnitType`, `AreaUnitLimitExceeded` |
| `TransportUnitForDefend` | `(PlayerId player, UnitId unit, RouteId route)` | The cross-planet half: transports `unit`, currently on some other planet, across `route` directly into the open `Frame.DefendFrame`'s own `areaIndex` — same route-connection/friendly-transport-on-route checks as `TransportUnit`. | `NoDefendOrderInProgress`, `UnitNotOwnedByPlayer`, `UnitAlreadyOnActivePlanet`, `UnitHeldOnLeadershipCard`, `RouteNotConnected`, `NoFriendlyTransportOnRoute`, `BlockedByLimitedOrbitalDefense`, `UnitAlreadyMovedThisOrder` |
| `PassDefendMoveUnits` | `(PlayerId player)` | Closes out the open `Frame.DefendFrame`: mints a new `GuardToken` in its own area and pops the frame. Over a `PlanningFrame` it marks `Frame.PlanningFrame.usedDefendOrderThisPhase`, then runs the shared turn-advance-or-phase-end tail; over a `RegroupingFrame` (Fortified Position, BW11) it closes your Step 8 turn instead. | `NoDefendOrderInProgress` |
| `UseGuardToken` | `(PlayerId player, OrderId order, GuardTokenId token)` | Step 2: the contested area's **defender** discards his own `token`, sitting in that exact area, for a fixed `+2` health bonus in every skirmish this battle, installed onto its own `Frame.BattleFrame.guardTokenHealthBonus` (gap-fix — see `docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md`). **Not** one of `BTL-BG-030`'s shared-slot start-of-battle abilities: legal for the defender at any point while Step 2 is still open, independent of `Frame.BattleFrame.awaiting`, and doesn't advance it — usable in addition to the defender's own ordinary Step-2 action. Since the guard-token window closes with Step 2 itself, a defender who wants both must discard the token *before* using/passing their own normal slot. `DEF-BW-060`'s "may not combine with any other health-bonus ability" (a second guard token, or Flawless Defense Plan) is enforced by an explicit check against both `guardTokenHealthBonus` and `battleWideBonus`, symmetric regardless of which source acts first. | `WrongBattleStep`, `NotABattleParticipant`, `GuardTokenNotInContestedArea`, `HealthBonusAlreadyGranted` |

### 3.12 Brood War — heroes' own start-of-battle clauses (BW10.4)

`Command.UseHeroStartOfBattleAbility` is a third Step-2 option alongside `UseStartOfBattleAbility`
(a Technology card, §3.7) and `UseGuardToken` (§3.11) — a non-card action naming a `UnitId` instead
of a `CardId`, the same shape `UseGuardToken` already established. Only Jim Raynor and Zeratul print
a Step-2 clause; Fenix, The Norad II, and Gantrithor's own hero grants are front-line-only (§5.9's
`SkirmishCardsRevealed`, no command of their own).

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `UseHeroStartOfBattleAbility` | `(PlayerId player, OrderId order, UnitId hero)` | Step 2: the awaited side uses `hero`'s own printed start-of-battle clause — one of his own units, currently in the contested area, carrying a hero token whose granting card's `GrantsHero.abilities` include a `ForcesOpponentToDestroyMatchingUnit` at `AbilityTiming.START_OF_BATTLE` (Zeratul: shares `UseStartOfBattleAbility`'s own forced-destroy path — `requiredSide`/`requiredOwnUnitPresent` gates, `Event.StartOfBattleForcedDestroyChoiceAwaited` with `heroSource = Some(hero)`, §5.9). Always free — no hero clause reachable here prints a cost. **Jim Raynor's own `GrantsBattleWideBonus` clause is not reachable through this command** (gap-fix — see `docs/plans/gap-fix-raynor-automatic-bonus-plan.md`): unlike Zeratul's "At the start of a battle:" clause, Raynor's own printed text carries no optionality, so it's granted automatically instead (see the `HeroBattleWideBonusGranted` event row); naming him refuses with `NotAHeroStartOfBattleAbility`. | `WrongBattleStep`, `NotABattleParticipant`, `NotYourTurn`, `UnitNotInContestedArea`, `NotAHeroStartOfBattleAbility`, `ForcedDestroyAbilityWrongBattleSide`, `ForcedDestroyAbilityRequiredUnitAbsent`, `StartOfBattleForcedDestroyChoicePending` |

### 3.13 Brood War — Gantrithor's own on-destruction retaliation (BW10.5)

`HERO-BW-030`, Decision D12. Unlike every other Brood War command above, `Frame
.HeroRetaliationFrame` isn't scoped to one phase or pushed above one particular frame type — it's
pushed directly above whatever frame was on top the instant Gantrithor (the one hero carrying
`Ability.OnDestructionDestroyEnemyOnPlanet`) died, wherever that happened: combat, Consume, a
Retreat/Event-card unit-limit overflow, a voluntary destroy, a Build order's tech-required destroy
cost. `engine.query.HeroRetaliationQuery.retaliationTriggerEvent` is the shared read every one of
those sites' own `decide` call implicitly triggers through `Decider`'s own trailing cascade — see
§5.10's `HeroRetaliationPending`/`HeroRetaliationImpossible` rows for exactly when each fires. Both
commands below are legal only while `player` is `Frame.HeroRetaliationFrame.player` for the frame
currently on top of the stack.

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `ChooseHeroRetaliationTarget` | `(PlayerId player, HeroRetaliationTarget target)` | Destroys `target` — one of `HeroRetaliationQuery.candidates`' own recomputed pool: every enemy unit, base, or installation currently anywhere on the hero's own planet (not just the contested area). `HeroRetaliationTarget` is a 3-variant sealed interface (`DestroyUnit`/`DestroyBase`/`DestroyInstallation`), each naming the concrete id, since a planet can hold many of each at once (unlike `CollateralDamageChoice`'s own field-less 3-way choice, §3.7). Pops `Frame.HeroRetaliationFrame`. | `NoHeroRetaliationPending`, `HeroRetaliationTargetNotEligible` |
| `DeclineHeroRetaliation` | `(PlayerId player)` | Declines the retaliation — the "may destroy" not exercised. Pops `Frame.HeroRetaliationFrame`, nothing else. | `NoHeroRetaliationPending` |

### 3.14 Brood War — Sarah Kerrigan's own free-research offer (BW10.6)

`HERO-BW-030`. Opened by `Command.PlaceHero` itself, the instant her own hero actually takes the
field (never on the D2 "spent, not refused" path) and only when at least one copy of her granting
card's own `GrantsHero.freeResearchTechName` design ("Psionic Storm and Cloaking") still remains in
`Player.technologyDeck`. Both commands below are legal only while `player` is still on the open
`Frame.RegroupingFrame.pendingFreeHeroResearch` roster.

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `ResearchFreeHeroTechnology` | `(PlayerId player)` | Gains every remaining copy of the named design for free — `ResearchDecider`'s own `RCH-BG-050`/`RCH-BG-060` legality/routing (`ResearchDecider.classifyTechnologyPurchase`), with no payment at all. Drains `player` from `pendingFreeHeroResearch`. | `NoFreeHeroResearchPending`, `TechnologyNotInDeck` |
| `DeclineFreeHeroTechnology` | `(PlayerId player)` | Declines the offer — the "may then research" not exercised. Drains `player` from `pendingFreeHeroResearch`, nothing else. | `NoFreeHeroResearchPending` |

### 3.15 Brood War — The Norad II's own Combat-deck search (BW10.8)

`HERO-BW-030`. Opened by `Command.PlaceHero` itself, the instant The Norad II actually takes the
field (never on the D2 "spent, not refused" path) and only when his own `Player.combatCardDrawPile`
holds at least one card. Mandatory once opened (the printed text
carries no "may"), unlike §3.14's free-research offer, so there is no decline counterpart. Legal
only while `player` is still on the open `Frame.RegroupingFrame.pendingCombatDeckSearch` roster.
Decision D11: while this roster names `player`, `PlayerView`/`EventRedactor` unredact his own draw
pile/the searched card to him alone (§7, §6) — the legality check itself always reads real state,
regardless of what any one viewer currently sees.

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `SearchCombatDeck` | `(PlayerId player, CardId card)` | Searches `player`'s own `Player.combatCardDrawPile` for `card`, places it in his hand, then reshuffles the remainder (never merging in the discard pile — "your deck" names the draw pile alone). Drains `player` from `pendingCombatDeckSearch`. | `NoCombatDeckSearchPending`, `CardNotInCombatDeckDrawPile` |

### 3.16 Brood War — Tactical Mastery's special conquest-point tokens (BW10.12)

Owed from the instant Tactical Mastery resolves (`ConquestPointTokenPlacementPending`, §5.10) until
both tokens are on the board, or no area could take another. Legal only while the Regrouping Phase
sits at `CHOOSE_LEADERSHIP_CARDS` with the reveal already resolved (no `pendingLeadershipChoice`
left); the cascade holds there for exactly this debt, so the tokens count toward Step 6. Mandatory,
no decline. The debt is not stored on any frame — read it from `legalCommands` or
`LeadershipChoiceQuery.conquestPointTokensOwed`.

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `PlaceConquestPointToken` | `(PlayerId player, PlanetId planet, int areaIndex)` | Places one of `player`'s owed tokens in `areaIndex` of `planet`: any area of a placed planet whose printed conquest-point value is `0` and that holds no such token yet — controlled by anyone or no one (Decision D8). Once placed, the token is owner-neutral and permanent: whoever controls the area gains 1 extra conquest point. | `NoConquestPointTokenPlacementPending`, `IllegalConquestPointTokenArea` |

### 3.17 Brood War — Zerg Stage III Leadership cards (BW11)

`LEAD-BW-050`. No new command shape: the four cards reuse three existing commands.

- **`ChooseLeadershipCard`'s `resolution`** (§3.10) carries each card's target, chosen at commit
  time and re-validated at reveal. The Swarm Flies takes `DestroysTransports` (empty = destroy
  nothing; otherwise only enemy transports, at most one per route), Teeming Spawn and Subtle
  Influence take `ChoosesPlanet` (any placed planet; Subtle Influence additionally needs `player`
  to have more units there than each other player at commit time). Deathblow takes none. A
  mismatch is `IllegalLeadershipCardResolution`. At reveal a target that no longer qualifies
  (transport gone, majority lost) simply resolves to nothing.
- **`ExecuteOrder(player, order, Optional.of(asType), true)`** (§3.3), Deathblow: while `player`
  holds an armed `MayExecuteRevealedOrdersAsSpecialNextActionPhase` (§9.2), any revealed non-Star
  order of his may execute as a special order of `asType` (Mobilize). The override is skipped by
  the Special Order Pool gate and the token always returns to unused supply. Supplying
  `starEffectiveType` on a non-Star order without that grant, or with a different type or
  `starTreatAsSpecial=false`, is refused with `OrderTypeOverrideNotGranted`.
- **`PassBuildStep(player, order)`** (§3.4), Teeming Spawn: its Build order has no token, so its
  `Frame.BuildFrame` names the synthetic `OrderId(player, BUILD, false, -1)`
  (`LeadershipChoiceQuery.leadershipBuildOrder`), pushed above the open `RegroupingFrame` after
  every other revealed card has resolved. Every Build sub-step command works against it as
  usual; the last `PassBuildStep` emits `LeadershipBuildOrderFinished` and `WorkersRetrieved`.

Subtle Influence's cap is enforced by `PlaceOrder` (§3.2): while armed, an opponent placing on
the chosen planet when it already holds `maxOpponentOrders` of his orders is refused with
`OpponentOrderCapReached`.

### 3.18 Brood War — Terran Stage III Leadership cards (BW11)

`LEAD-BW-050`. Opened by a Terran Stage III card's own reveal at Regrouping Step 5; Step 6 waits
until both decisions drain. Terran Civilization's order clause needs no command of its own: it is
§3.17's `ExecuteOrder(player, order, Optional.of(BUILD), true)` while the card is armed. To The
Bitter End resolves outright. See `docs/plans/bw11-terran-stage-three-leadership-plan.md` D4–D6.

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `PlaceFreeLeadershipUnit` | `(PlayerId player, UnitDefId unit, PlanetId planet, int areaIndex)` | (Scorched Earth Policy) Places one free `unit` (Battlecruiser or Siege Tank) in `areaIndex` of `planet`, any friendly area (`UNIT-BW-015`/area-unit-limit/`UNIT-BG-050` obeyed). Legal only while `Frame.RegroupingFrame.pendingFreeUnitPlacement` names `player`. One unit per command; the decision closes after the last one, or as soon as no legal placement remains (the rest is forfeited). | `NoFreeUnitPlacementPending`, `IllegalFreeUnitType`, `AreaIndexOutOfRange`, `AreaNotFriendly`, `AreaRestrictsUnitType`, `AreaUnitLimitExceeded`, `UnitComponentLimitExceeded` |
| `ChoosePsiDisruptorPlanet` | `(PlayerId player, PlanetId planet)` | (Psi-Disruptor) The holder picks a planet where he controls at least one unit. Every opponent controlling units there joins a retreat queue in seating order from the first player; an opponent with no legal destination loses those units at once. Legal only while `pendingPsiDisruptor` is at `ChoosingPlanet` for `player`. | `NoPsiDisruptorDecisionPending`, `NoFriendlyUnitOnPlanet` |
| `RetreatFromPsiDisruptor` | `(PlayerId player, List<UnitId> units, RouteId route, int destAreaIndex)` | (Psi-Disruptor, `BTL-BG-300`/`310`) The opponent at the head of the retreat queue moves every unit he controls on the chosen planet (`units` must be exactly those) across `route`, which must touch the planet and carry one of his own transports, into `destAreaIndex` of the far planet, a friendly-or-empty area. Units beyond that area's unit limit are destroyed, in `units` order. | `NoPsiDisruptorDecisionPending`, `PsiDisruptorRetreatUnitsMismatch`, `RouteNotConnected`, `NoFriendlyTransportOnRoute`, `AreaIndexOutOfRange`, `AreaOccupiedByEnemy` |

### 3.19 Brood War — the Protoss Stage III Leadership cards (BW11)

`LEAD-BW-010`/`LEAD-BW-050`. Return To Aiur and Ultimate Sacrifice open a post-reveal choice on
`Frame.RegroupingFrame.pendingLeadershipCardResolutions` the instant they are revealed at Step 5;
Step 5 does not advance until every entry drains. Both are mandatory once opened (no decline).
Ultimate Sacrifice opens nothing when its holder controls no unit on the board. Destiny and The
Will Of The Conclave need no command: their effects are applied by `decide` later in the same
Regrouping Phase. The Will Of The Conclave's bonus placement is optional, hence
`DeclineBonusOrderPlacement`.

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `UseReturnToAiur` | `(PlayerId player, Set<TransportId> destroyedFirst, Set<RouteId> routes)` | (Return To Aiur) voluntarily destroys `destroyedFirst` (his own transports — only legal when he cannot place all 8 as things stand), then places one free transport on each of `routes` (at most 8). Each route obeys `BLD-BG-100` (one own transport per route, measured after the destruction) and the transport component limit (`UNIT-BG-050`). Drains `pendingLeadershipCardResolutions`. | `NoLeadershipCardResolutionPending`, `IllegalLeadershipCardResolution`, `TransportNotOwnedByPlayer`, `TransportAlreadyOnRoute`, `TransportComponentLimitExceeded` |
| `UseUltimateSacrifice` | `(PlayerId player, UnitId sacrificed, int areaIndex)` | (Ultimate Sacrifice) destroys `sacrificed` (a unit `player` controls on the board), then every non-hero unit, friendly or enemy, in `areaIndex` of that unit's planet (heroes never die to the wipe; a hero may still be `sacrificed`). Drains `pendingLeadershipCardResolutions`. | `NoLeadershipCardResolutionPending`, `IllegalLeadershipCardResolution`, `AreaIndexOutOfRange` |
| `DeclineBonusOrderPlacement` | `(PlayerId player)` | (The Will Of The Conclave) skips the optional second placement of one of `player`'s doubled Planning turns (`Frame.PlanningFrame.doubleOrderPlacers`). If it was the schedule's last entry, the Planning Phase ends exactly as a last `PlaceOrder` would. | `NoBonusOrderPlacementPending` |

### 3.20 The optional rules and game modes (BW12/BW13)

`Ruleset.variants` turns them on. Ask `Ruleset.violation(playerCount)` first: it names the broken
rule and a readable reason, and `GameState.newGame` throws for a ruleset that has one. Any optional
rules combine; Survival takes none of them; Team Play needs four or six players; everything but
Galactic Conquest and Team Play needs Brood War. Scenarios are in §3.21.

| `Variant` | What a client sees |
|---|---|
| `RANDOMIZED_FACTIONS` | No `ChooseFaction`: the factions are already dealt in the first view. |
| `MORE_STARTING_PLANET_TOKENS` | Three planets in hand, two placed. |
| `LARGER_GALAXY` | Three planets placed (`SetupStep.PLACE_PLANETS_ROUND_3`, in turn order), one base, 25 points to win, no special-victory Leadership card and no Special Victory. |
| `NO_LEADERSHIP_CARDS` | Everybody holds his special-victory card from the start; nobody ever chooses one. |
| `DISPOSABLE_SPECIAL_ORDERS` | `ExecuteOrderRemovingToken` next to `ExecuteOrder`. |
| `TEAM_PLAY` | Factions are dealt, unless `TEAMS_CHOOSE_FACTIONS` is on. With `n` seats there are `n / 2` teams, and seat `i` of `Flow.turnOrder` is in team `i % (n / 2)`. Teammates win together with 30 combined points (40 against Aldaris' team, 50 in a Larger Galaxy); `VictoryStandings` hold the team's combined numbers and `GameEnded.winners` the whole team. |
| `TEAMS_CHOOSE_FACTIONS` | (`VAR-BG-170`) `ChooseFaction` in Team Play, as in a normal game. Needs `TEAM_PLAY`; not with `RANDOMIZED_FACTIONS`. |
| `GALACTIC_CONQUEST` | No conquest points and no "The End Draws Near": last player or team standing. The Event deck is rebuilt when it runs out. |
| `SURVIVAL` | Galactic Conquest, plus: no base means eliminated, destroyed bases can't be rebuilt, conquest points become resource tokens. |
| `FASTER_SURVIVAL` | (`VAR-BW-205`) Three bases each for the entire game, the starting base included: `BaseComponentLimitExceeded` counts against 3 less `LostComponents.bases`, not against the catalog's `componentCount`. Needs `SURVIVAL`. |

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `ExecuteOrderRemovingToken` | `(PlayerId player, OrderId order)` | (`VAR-BW-170`) Executes your revealed gold `order` as `ExecuteOrder` would, whether or not your Special Order Pool has room, and loses its token for the rest of the game. | `SpecialOrderTokenNotRemovable`, then every `ExecuteOrder` rejection except `SpecialOrderPoolExhausted` |
| `TakeOwedResourceTokens` | `(PlayerId player, Map<ResourceType, Integer> tokens)` | (`VAR-BW-200`) Takes everything `Frame.RegroupingFrame.owedResourceTokens` owes you, split between minerals and gas as you like. Legal any time in the Regrouping Phase, which can't end before. | `NoResourceTokenChoicePending`, `InvalidResourceTokenChoice` |

### 3.21 Scenarios (BW14)

A `Ruleset` holds at most one scenario and nothing else with it. `Ruleset.scenario()` is its
`ScenarioDef`, which the `Catalog` export does not have.

| `Variant` | Players | How it is won (`ScenarioGoal`) |
|---|---|---|
| `QUEST_FOR_URAJ_AND_KHALIS` | 4 | Kerrigan and Tassadar: `BOTH_CRYSTALS_HOME`. Overmind and Mengsk: `BOTH_HEROES_DESTROYED`, or `CONQUEST_POINTS` (20 together). |
| `EYE_OF_THE_STORM` | 3–6 | Terran or Protoss: `OVERMIND_REACHED`. Zerg: `ROUNDS_SURVIVED` (7). |
| `DESPERATE_ALLIANCE` | 2 | Raynor: `ROUNDS_SURVIVED` (5). Overmind: `RAYNOR_DEFEATED`. |
| `TRUMP_CARD` | 3 | Mengsk: `CONQUEST_POINTS` (12) or `END_DRAWS_NEAR`. Raynor: `DYLAR_IV_FALLEN`. Aldaris: `ZERG_BASES_DESTROYED`. |

- Setup: `ChooseFaction` offers the scenario's factions only. Then the players sit down in play order
  (`Flow.turnOrder` changes), the galaxy lies there, and `SetupFrame.pendingStartingForces` lists what
  everybody has to place, the first entry now: `PlaceBase` if its `force` has a base, then
  `PlaceStartingForces` with one area per unit of `force.units` (the last of them the hero) and a
  route only if `force.transport`. `PlaceInstallation` follows if it has an `installation`.
- Teams go by faction: in the Quest as above, in Eye of the Storm by race. A teammate's base is never
  destroyed and his Resource cards are never taken.
- Eye of the Storm with fewer than six players: a player alone on his team has the pieces of both
  factions of his race, twice every component limit but bases, and `PlanningFrame.pending` names him
  twice in a row for each of his turns.
- No Leadership card is ever chosen. Conquest points become `ResourceTokensOwed` in Eye of the Storm
  and Desperate Alliance; in the Quest only the Overmind and Mengsk get any.
- Desperate Alliance: every Event card draw is a `CombatCardsDrawn` of two. The four chosen cards are
  at `EventCardLocation.SetAside`; at Step 8 those of the lowest stage left are `Revealed`, one has to
  be played (`DeclineEventCards` is refused) and the others go back.
- Trump Card: `GameState.players` has a fourth entry, `unplayed_overmind`, who is not in `Flow.turnOrder`. The
  Jim Raynor player decides for him: `Engine.actingAs` names `unplayed_overmind` for Raynor's seat while his
  forces are placed, while an `ExecutionFrame` of his is on the stack and while he defends in a battle.
  That `ExecutionFrame` lies on top of the `PlanningFrame` of every round: `OvermindOrdersPlaced` puts
  real orders of his on the board, which he reveals and executes with the ordinary commands. With
  the Psi Emitter on Dylar IV there are first two Mobilize orders, one on Torus and one on Dylar IV,
  and executing one takes the other away; then comes a Build order on each planet with a base of his.
  `OvermindTurnEnded` uncovers the `PlanningFrame`. His Mobilize order starts no battle: `PassMobilizeStep`
  destroys everybody else in the area he has entered. Conquest points go to Mengsk only.

| Command | Components | What it does | Key rejections |
|---|---|---|---|
| `PickUpScenarioItem` | `(PlayerId player, OrderId order, ScenarioItem item, UnitId unit)` | (`SCEN-BW-080`) During Move Units of your Mobilize `order`, your `unit` picks up `item` lying in its area, which you must control. It goes where the unit goes, and lies where the unit dies. One item per unit. | `ScenarioItemOutOfReach`, `UnitNotOwnedByPlayer` |
| `ChooseScenarioEventCards` | `(PlayerId player, Set<EventCardId> cards)` | (`SCEN-BW-410`) At `SetupStep.CHOOSE_SCENARIO_EVENT_CARDS`, both players in any order take four of their six. | `IllegalEventCardSelection` |
| `RepairBunker` | `(PlayerId player, OrderId order, CardId card, Payment payment)` | (`SCEN-BW-440`) Once during a special Research `order`, at any of its steps, Raynor pays 1 gas and takes a Bunker from his draw or discard pile. | `BunkerNotRepairable`, payment rejections |

### 3.22 Giving up

| Command | Components | Notes |
|---|---|---|
| `Forfeit` | `(PlayerId player)` | (`WIN-BG-100`) `player` gives up, at any time and whoever's turn it is. Can't be undone. |

- The side left alone wins at once: `PlayerForfeited`, `GameEnded` with `VictoryResolution.Elimination`.
  Whoever gave up is not among the winners, even if his team wins.
- Otherwise he is in `GameState.forfeited` from then on, and eliminated with all his pieces once no order,
  battle, Setup or Regrouping Phase is open. **Until then the game can still wait for a decision of his**, so
  whoever hosts the game has to answer with something from his `legalCommands`. In Trump Card that goes
  on for the seat that decides for the Overmind (§2, `actingAs`).
- `legalCommands` never offers it.

### 3.23 Undo

| Command | Components | Notes |
|---|---|---|
| `Undo` | `(PlayerId player)` | (`VAR-BG-150`) Takes back `player`'s last move. Only with `Variant.UNDO`. |

- `PlayerView.undoableMoves` says how many moves in a row the viewer may undo now; at 0 it is refused with
  `NothingToUndo`. `legalCommands` never offers it.
- A move can't be undone once the turn is over (in a battle: once the opponent has to decide), once another
  player has moved, or if it let anybody see something hidden, such as a revealed order. That ends the undoing of everything before it, too.
- With the variant on, `UndoPointSet` leads the events of every move that can be undone, and
  `UndoPointsCleared` those of the first one that can't.
- **`MoveUndone` stands alone and doesn't say what changed.** A client that keeps its own state from events has
  to ask for `viewFor` again. Units, orders and everything else can come back or vanish with it.

### 3.24 AIs choose last

| Command | Components | Notes |
|---|---|---|
| `MoveFactionChoice` | `(PlayerId player, boolean last)` | (`VAR-BG-160`) `player` chooses his faction after everybody else, or (`last` false) in seating order again. Only with `Variant.AI_FACTIONS_LAST`. |

- The engine doesn't know which players are AIs. Whoever hosts the game sends this for every AI, and again
  with `last` false if a person takes the seat; an AI can also send it for itself.
- Legal at `SetupStep.CHOOSE_FACTIONS`, whoever's turn it is, until `player` has a faction. `legalCommands`
  never offers it.
- Where factions are dealt (`RANDOMIZED_FACTIONS`, `TEAM_PLAY` without `TEAMS_CHOOSE_FACTIONS`) the variant changes nothing.

---

## 4. Rejections (why a command was refused)

`sealed interface engine.command.Rejection`. Returned inside `ReduceResult.Refused`. **Never a bare
boolean** — every rejection carries the typed data a client needs to explain the failure, plus the
`RuleId rule` that governs it (the last component of every variant; omitted from the tables above
for brevity). Group by theme:

**Turn / phase structure**

| Variant | Components (excl. `RuleId rule`) | Meaning |
|---|---|---|
| `NotYourTurn` | `(PlayerId expected, PlayerId actual)` | Acted out of turn; `expected` is whose turn it is. |
| `WrongPhase` | `()` | Command doesn't belong to the active phase. |
| `GameOver` | `()` | Game already ended; `rule` names the winning condition. |

**Planning**

| Variant | Components | Meaning |
|---|---|---|
| `NoFriendlyPresence` | `(PlanetId planet)` | No friendly presence on/adjacent to `planet` (`PLAN-BG-040`). |
| `OrderTypeExhausted` | `(OrderType type)` | No unused `type` tokens left this round (`PLAN-BG-015`). |
| `NoFriendlyBase` | `(PlanetId planet)` | Executing a revealed Research order needs a friendly **base** (not just presence) on `planet` (`RCH-BG-010`) — an execution precondition, not a placement one. Reused for `BuildWorkers`/`BuildTransport`/an ordinary `BuildUnit` (`BLD-BG-040`, gap-fix): `Frame.BuildFrame` can reach `BuildStep.UNITS` with no base at all when a tech-required-unit unlock is owned (`BLG-BG-080`), but that base-less exception only ever covers building the specific unlocked unit itself. |
| `InsufficientResearchModules` | `(int owned)` | Placing a special order (M10.4): the number of special orders already placed this round (any type) isn't strictly less than `owned` R&D modules (`SPO-BG-020`). |
| `PreemptiveActionChoicePending` | `()` | (M11.6) `PlaceOrder` while `Frame.PlanningFrame.pendingPreemptiveActionChoices` is still nonempty — ordinary placement is paused until every holder resolves his own choice first. |
| `NoPlanningPhaseChoiceOwed` | `()` | (M11.6) `UsePreemptiveAction`/`DeclinePreemptiveAction`/`UseUnexpectedAction`/`DeclineUnexpectedAction` (and, BW10.13, `RotateOrderStack`/`DeclineOrderStackRotation`) submitted by a player not currently on the relevant `Frame.PlanningFrame` roster. |
| `OpponentOrderCapReached` | `(PlanetId planet, int cap, RuleId rule)` | (Brood War, BW11, `LEAD-BW-050`) Subtle Influence is armed against `planet` this Planning Phase and the placer already has `cap` of his own orders there. |
| `OrderTypeOverrideNotGranted` | `(OrderId order, RuleId rule)` | (Brood War, BW11, `LEAD-BW-050`) `ExecuteOrder` set `starEffectiveType` on a non-Star `order` without an armed Deathblow-style grant matching that type with `starTreatAsSpecial=true`. |
| `NoOrderStackOnPlanet` | `(PlanetId planet)` | (Brood War, BW10.13) `RotateOrderStack` named a `planet` with no order stack — there's no bottom token to move. |
| `WrongEventCardEffectCommand` | `(EventCardId card)` | (M11.6) The named `card` isn't currently one of your own `InPlayArea` cards carrying the effect the command expects (`UsePreemptiveAction`/`UseUnexpectedAction`/`UseDoubleTime`; BW11 `UseDesperateMeasures`/`UseSubtlePlanning`). |

**Execution reveal/resolve**

| Variant | Components | Meaning |
|---|---|---|
| `OrderNotRevealable` | `(PlanetId planet)` | No revealable order at `planet` for you — either its stack is empty, or its top-of-stack token belongs to someone else. |
| `OrderNotRevealed` | `(OrderId order)` | Named order isn't the one currently revealed for you. |
| `OrderAlreadyRevealed` | `(OrderId revealed)` | You already have an order revealed and pending. |

**Build / construction**

| Variant | Components | Meaning |
|---|---|---|
| `NoBuildInProgress` | `(OrderId order)` | No `BuildFrame` open for that order. |
| `WrongBuildStep` | `(BuildStep actual)` | Command belongs to a different sub-step. |
| `IllegalResourcePayment` | `(ResourceCardId card)` | A payment card is illegal (`RES-BG-*`). |
| `InsufficientWorkers` | `()` | Payment would spend more workers than available. |
| `IncorrectResourcePayment` | `(Cost cost)` | Payment split doesn't match the printed `cost`. |
| `InsufficientResourceTokens` | `(ResourceType type)` | (Brood War, `RES-BW-105`, BW2) `Payment.tokens()` claims more resource tokens of `type` than `Player.resourceTokens` currently holds — always empty under the base game, so this is the refusal a base-game client sees for even a single claimed token. |
| `UnitBuildLimitExceeded` | `(int limit)` | Build order past its unit build limit. |
| `UnitTypeNotUnlocked` | `(UnitDefId unit)` | No constructed building unlocks that unit type. |
| `AreaOccupiedByEnemy` | `(PlanetId planet, int areaIndex)` | Target area holds an enemy. |
| `AreaRestrictsUnitType` | `(PlanetId planet, int areaIndex, rule)` | _(Brood War, BW4.2)_ `UNIT-BW-015`: a unit's own printed ground/flying type doesn't match `areaIndex`'s printed ground-only/flying-only icon — refused at every entry point a unit can reach an area through (`MoveUnit`/`TransportUnit`/`UseRecall`, `BuildUnit`, withdrawal, Event-card unit gifts, `UseWarpGateRelocation`). **Two exceptions, both where the board leaves no alternative**: `Command.Retreat` destroys the unit under `BTL-BG-310` instead, and `Command.PlaceStartingForces` leaves it unplaced when no assignment could have placed it — see each command's own row. Structurally unreachable on a base-game board, where every area is unrestricted. |
| `AreaRestrictsBaseOrInstallation` | `(PlanetId planet, int areaIndex, rule)` | _(Brood War, BW4.2)_ `UNIT-BW-017`: a base or installation may never be constructed in, move into, or be present in a flying unit-limit area (`BuildBase`, `LiftBase`, `PlaceBase`, `PlaceInstallation`). Structurally unreachable on a base-game board. |
| `NoFriendlyUnitInArea` | `(PlanetId planet, int areaIndex)` | Base needs a friendly unit present. |
| `BaseAlreadyOnPlanet` | `(PlanetId planet)` | Already a base on that planet. |
| `TeamWouldHoldEveryArea` | `(PlanetId planet, RuleId rule)` | (Team Play without Brood War, `VAR-BG-095`) The team would have a base in every area of `planet`. |
| `BaseAlreadyBuiltThisOrder` | `()` | ≤1 base per order. |
| `RouteNotConnected` | `(RouteId route)` | Route doesn't connect to the active planet. |
| `TransportAlreadyOnRoute` | `(RouteId route)` | You already have a transport there. |
| `BuildingAlreadyPurchasedThisOrder` | `()` | ≤1 building per order. |
| `ModuleAlreadyPurchasedThisOrder` | `()` | ≤1 module per order. |
| `BuildingLevelSkipped` | `(BuildingType track, int currentLevel, int attemptedLevel, rule)` | Building purchase skipped a level — must be exactly one above the current level on that track (`BLG-BG-030`/`040`, M10.1). |
| `InvalidTechRequiredUnitDestroyCost` | `(UnitDefId requiredType, int requiredCount, rule)` | A tech-required unit build's `destroys` set didn't name exactly `requiredCount` friendly units of `requiredType` in the area (`BLG-BG-090`, M10.1) — including naming one built earlier in this same Build order (gap-fix: `BLG-BG-090`'s "existing" excludes it, even though it's currently on the planet). |
| `ModuleSpaceExhausted` | `(int limit, rule)` | Module purchase would exceed your race's combined Faction-Sheet module-space cap (`MOD-BG-010`, M10.3; `MOD-BW-110` under Brood War). |
| `WrongRaceUpgrade` | `(Race attempted, Race playerRace, rule)` | `PurchaseBuildingOrModule` named a building/module belonging to a race other than your own — each race's buildings/modules occupy that race's own Faction Sheet (`BLG-BG-010`/`MOD-BG-010`). Also `PlayEventCard`'s `GainUnitsChoice` naming a unit-gift branch belonging to a race other than your own — the branch disambiguates the printed effect per race, it isn't a choice among races (`REGR-BG-140`). |
| `ComponentNotAvailableUnderRuleset` | `(rule)` | (BW1) `PurchaseBuildingOrModule` named a building not reachable under the game's own `Ruleset` — a base game naming a Brood-War-only building, or a Brood War game naming a base-game-only one (`SET-BW-006`/`007`'s revision lists; `ComponentAvailability.reachableUnder`). |
| `WorkerComponentLimitExceeded` | `(int limit, rule)` | `BuildWorkers` would push your total worker count past your race's printed physical component count (`UNIT-BG-050`, gap-fix). |
| `BaseComponentLimitExceeded` | `(int limit, rule)` | `BuildBase` would push your total base count past your race's printed physical component count (`UNIT-BG-050`, gap-fix). |
| `TransportComponentLimitExceeded` | `(int limit, rule)` | `BuildTransport` (or an Event card's transport gift) would push your total transport count past your race's printed physical component count (`UNIT-BG-050`, gap-fix). |
| `ModuleComponentLimitExceeded` | `(ModuleDefId module, int limit, rule)` | Module purchase would push your count of that specific module type past its own printed physical component count — distinct from `ModuleSpaceExhausted`'s combined Faction-Sheet cap (`UNIT-BG-050`, gap-fix). |
| `UnitComponentLimitExceeded` | `(UnitDefId unit, int limit, rule)` | `BuildUnit` (or an Event card's unit gift) would push your count of that specific unit type past its own printed physical figure count — printed per unit type, not race-wide (`UNIT-BG-050`, gap-fix). |
| `NotASpecialOrder` | `()` | `useSpecialDiscount = true` on a construction/purchase command whose order's capability resolution doesn't count as special (`SPO-BG-060`, M10.4; widened BW5.1 to `SpecialOrderQuery.executesAsSpecial` — a strategic-area-promoted ordinary order qualifies too). Also (BW11) `UseDesperateMeasures` naming an ordinary, non-gold order token (`EXEC-BW-055`). |
| `SpecialDiscountAlreadyUsed` | `()` | This special order's own one-resource discount was already claimed by an earlier command this order (`SPO-BG-060`, M10.4). |
| `SpecialOrderPoolExhausted` | `(int poolSize, int poolCapacity, rule)` | Brood War (`EXEC-BW-055`/`SPO-BW-035`, BW5.2): `ExecuteOrder` named a genuinely gold order executed off a planet where its owner doesn't control a strategic area, but his Special Order Pool already holds `poolSize` tokens against a capacity of only `poolCapacity` (built R&D modules; a strategic area adds nothing to it). His only legal follow-up is `TakeEventCardOption`. |
| `NoFreeBuildGranted` | `(rule)` | Brood War, Make Do With Little (BW10.11): `BuildFreeWorker`/`BuildFreeTransport` from a player whose play area holds no Make Do With Little (`LEAD-BW-050`). |
| `FreeBuildAlreadyUsed` | `(rule)` | Brood War, Make Do With Little (BW10.11): this Build order's one free worker or transport was already claimed (`Frame.BuildFrame.freeBuildUsed`, `LEAD-BW-050`). |
| `NoStarOrderTokenGranted` | `(rule)` | Brood War, Decision D13 (BW5.3, Finding G1): `PlaceOrder` named `OrderType.STAR`, but the player's own kept-in-play-area Leadership cards don't include The Sons Of Korhal. |
| `StarOrderTypeChoiceRequired` | `(rule)` | Brood War, Decision D13 (BW5.3): `ExecuteOrder` named a `STAR` order but left `starEffectiveType` empty — mandatory, since a Star order's effective type is never fixed by the token itself. |

**Research (M10.2; special orders M10.4)**

| Variant | Components | Meaning |
|---|---|---|
| `NoResearchInProgress` | `(OrderId order)` | No `ResearchFrame` open for that order. |
| `WrongResearchStep` | `(ResearchStep actual)` | Command belongs to a different sub-step. |
| `TechnologyNotInDeck` | `(String techName)` | Your `Player.technologyDeck` holds no card named `techName`. |
| `NoTechnologyPurchasedThisOrder` | `()` | `ChooseSpecialResearchCapability(TECH_CARD_TO_HAND)` with `Frame.ResearchFrame.purchasedCombatDeckCards` empty — no Combat-deck-bound purchase this order to move (`SPO-BG-110`, M10.4). |
| `InvalidTechCardChoice` | `()` | `ChooseSpecialResearchCapability`'s `card` doesn't fit its `choice`: `TECH_CARD_TO_HAND` named no card or one not among `purchasedCombatDeckCards`; `DRAW_EVENT_CARD` named a card at all (`SPO-BG-110`, gap-fix). |

**Voluntary destruction**

| Variant | Components | Meaning |
|---|---|---|
| `UnitNotOwnedByPlayer` | `(UnitId unit)` | Not your unit / doesn't exist. |
| `BaseNotOwnedByPlayer` | `(BaseId base)` | Not your base / doesn't exist. |
| `TransportNotOwnedByPlayer` | `(TransportId transport)` | Not your transport / doesn't exist. |
| `CannotDestroyDuringBattle` | `()` | A `BattleFrame` is on the stack. |

**Regrouping Steps 8–9**

| Variant | Components | Meaning |
|---|---|---|
| `NoEventCardTurnPending` | `()` | Nobody owes a Step 8 turn. |
| `EventCardNotHeld` | `(EventCardId card)` | Card isn't currently revealed for you (also reused by `UseAdaptiveStrategy` for "not your active Adaptive Strategy card"). |
| `EndDrawsNearCardMustBePlayedFirst` | `()` | A mandatory card must be played, not skipped/declined. |
| `RecursiveEventCardResolutionMustBeResolvedFirst` | `()` | (Gap-fix, GitHub issue #23) `PlayEventCard` submitted while `EventCardTurnQuery.pendingRecursiveResolution` names a card for you, or `DeclineEventCards` while that card is "The End Draws Near". Submit `ResolveDrawnEventCard` naming that exact card. |
| `NoRecursiveEventCardResolutionPending` | `(EventCardId card)` | (Gap-fix, GitHub issue #23) `ResolveDrawnEventCard` submitted while you owe no pending resolution at all, or naming a `card` other than the one you actually do. |
| `EventDeckExhausted` | `()` | (Gap-fix, GitHub issue #23) No longer produced. Accelerated Progress refused with it when `GameState.eventDeck()` was empty; random playouts showed the deck does run dry, and a refusal there left a chained Accelerated Progress with no legal resolution, so it now draws nothing instead (`SET-BG-070`). Kept in the hierarchy so the wire contract does not move. |
| `IllegalEventCardSelection` | `()` | (M11.2) `PlayEventCard.cards` was empty, named a duplicate, exceeded your execution limit, or (holding a mandatory card) wasn't exactly the mandatory set; or a card that stops for another command (Accelerated Progress, Fortified Position) wasn't the last one named. |
| `NoDiscardOwed` | `()` | You aren't on the discard roster. |
| `CardNotInHand` | `(CardId card)` | Card not in your hand (reused by combat card placement). |
| `NoStrategyChoiceOwed` | `()` | (M11.2) You aren't on the pre-Step-1 `pendingStrategyChoices` roster. |
| `WrongStrategyChoiceCommand` | `(EventCardId card)` | (M11.2) `card` isn't your active Strategy card, or its effect doesn't match the command (e.g. `UseIndustrialStrategy` while holding Progressive Strategy). |
| `IllegalCombatCardRecoverySelection` | `()` | (M11.2, Specialized Strategy) More than the printed maximum named, or a card not in your discard/draw pile. |
| `NoAdaptiveStrategyChoicePending` | `()` | (M11.2, Adaptive Strategy) No matching `pendingAdaptiveDraw` open, or `chosen` isn't one of its two candidates. |
| `IllegalEventCardResolution` | `(EventCardId card)` | (M11.3–M11.5) `card`'s own `EventCardEffect` needs a resolution but `PlayEventCard.resolutions` named no matching entry for it, or the entry given doesn't fit — the generic catch-all for every malformed resolution (out-of-range option index, wrong transport-route/area count, a route/area/unit that doesn't exist or no longer qualifies, the wrong `EventCardResolution` variant for the effect, or M11.5's `addOneToHand` claimed against a `TechnologyOutcome.PermanentPlayAreaEffect` design) with no dedicated `RuleId` of its own to cite, citing `REGR-BG-140` instead. |

**Setup / galaxy**

| Variant | Components | Meaning |
|---|---|---|
| `WrongSetupStep` | `(SetupStep actual)` | Right phase (Setup), wrong step. |
| `FactionAlreadyClaimed` | `(Faction faction)` | Someone already claimed it. |
| `PlanetNotInHand` | `(PlanetId planet)` | Not one of your in-hand planets. |
| `AttachmentRequired` | `()` | Attachment present/absent wrongly for this placement. |
| `PlanetNotYetPlaced` | `(PlanetId planet)` | Attachment names an unplaced planet. |
| `ConnectorSideOccupied` | `(PlanetId planet, Side side)` | That connector already carries a route. |
| `TargetPositionOccupied` | `()` | Derived grid position already holds a planet. |
| `ConnectorSideNotPrinted` | `(PlanetId planet, Side side)` | No printed connector on that side. |
| `NoBaseDecisionPending` | `()` | No pending base decision for you. |
| `AreaIndexOutOfRange` | `(PlanetId planet, int areaIndex)` | Area index outside the planet's area count. |
| `ZAxisEndpointsShareSamePlanet` | `(PlanetId planet)` | Both z-axis ends on one planet. |
| `StartingUnitCountMismatch` | `(int expected, int actual)` | Wrong number of starting-unit area indexes. |
| `AreaUnitLimitExceeded` | `(PlanetId planet, int areaIndex, int limit)` | Would exceed the area's unit limit. |
| `NoInstallationDecisionPending` | `(rule)` | _(Brood War, BW4.4/BW10.9)_ `PlaceInstallation` submitted by a player (or naming an area) that doesn't match the acting player's own currently-pending `pendingInstallationDecision` on whichever frame is at the stack head (`Frame.SetupFrame` or `Frame.RegroupingFrame`), or there is none at all. |
| `AreaAlreadyHasBaseOrInstallation` | `(PlanetId planet, int areaIndex, rule)` | _(Brood War, BW4.4)_ `PlaceInstallation` named an area that already holds a base or an installation — any owner (`INST-BW-010`'s per-area, not per-player, cap); unlike `AreaOccupiedByEnemy`, fires regardless of who owns the existing occupant. |
| `InstallationComponentLimitExceeded` | `(InstallationDefId installation, int limit, rule)` | _(Brood War, BW4.4)_ `PlaceInstallation` would push your count of that installation type past its printed physical component count (`UNIT-BG-050`) — structurally unreachable for The Overmind/Warp Gate (one-per-card), checked in full generality regardless. |

**Mobilize**

| Variant | Components | Meaning |
|---|---|---|
| `NoMobilizeInProgress` | `(OrderId order)` | No `MobilizeFrame` open for that order. |
| `UnitNotOnActivePlanet` | `(UnitId unit, PlanetId activePlanet)` | `MoveUnit` unit isn't on the active planet. |
| `UnitAlreadyOnActivePlanet` | `(UnitId unit, PlanetId activePlanet)` | `TransportUnit` unit is already there. |
| `UnitAlreadyInArea` | `(UnitId unit, PlanetId planet, int areaIndex)` | `MoveUnit`/`MoveUnitForDefend` named the area the unit already stands in (`MOB-BG-030` moves to an *other* area; `DEF-BW-030`). Staying put is not a move. |
| `NoFriendlyTransportOnRoute` | `(RouteId route)` | No friendly transport on the route. |
| `SecondEnemyAreaThisOrder` | `(PlanetId planet, int areaIndex)` | A Mobilize order may enter ≤1 enemy area; an enemy base or installation without units counts. |
| `UnitAlreadyMovedThisOrder` | `(UnitId unit, rule)` | Gap-fix: the unit already relocated once this Mobilize order — `MoveUnit`, `TransportUnit`, and `UseRecall` each allow a unit at most one relocation per order, closing a transport-then-move bypass of `MOD-BG-060`'s Limited Orbital Defense. |
| `RaceLacksAbility` | `(Race race)` | Liftoff is Terran-only. |
| `BaseNotOnActivePlanet` | `(BaseId base, PlanetId activePlanet)` | `LiftBase` base isn't on the active planet. |
| `NoUnitMovedYet` | `(OrderId order)` | `LiftBase` before this Mobilize order has moved a unit (`MOB-BG-130`). |
| `AreaNotFriendly` | `(PlanetId planet, int areaIndex)` | Liftoff destination must be genuinely friendly. |
| `BlockedByLimitedOrbitalDefense` | `(PlanetId planet, int areaIndex, rule)` | `TransportUnit` destination holds an enemy base whose owner has built Air Support (`MOD-BG-060`, M10.3) — cross-planet transport into that exact area only; same-planet `MoveUnit` and other areas are unaffected (`MOD-BG-070`). |
| `BlockedByMaelstrom` | `(PlanetId planet, int areaIndex, rule)` | (BW9.14, Decisions D8/D12) `MoveUnit`/`TransportUnit` destination currently holds a Dark Archon belonging to a player on `Frame.ExecutionFrame.maelstromBlockers` — recomputed live on every move, so this can start or stop applying mid-order. |

**Combat**

| Variant | Components | Meaning |
|---|---|---|
| `NoBattleInProgress` | `(OrderId order)` | No `BattleFrame` for that order on top of the stack. |
| `WrongBattleStep` | `(BattleStep actual)` | Command only legal during a different battle step. |
| `UnitNotInContestedArea` | `(UnitId unit, PlanetId planet, int areaIndex)` | Unit not yours / not in the contested area. |
| `UnitAlreadyFrontLine` | `(UnitId unit)` | Already a front-line unit (or front-line vs support conflict). |
| `SkirmishIndexOutOfRange` | `(int skirmishIndex)` | Index outside the skirmish list. |
| `ArrangementIncomplete` | `()` | Pairing not yet maximal. |
| `NotABattleParticipant` | `(PlayerId player)` | Player is neither attacker nor defender. |
| `StartOfBattleForcedDestroyChoicePending` | `()` | (Brood War, BW9.11 bugfix) A Step-2 command was submitted while `Frame.BattleFrame.pending` is still a `PendingBattleDecision.StartOfBattleForcedDestroy` — the ability owner still reads as `awaiting` for the whole pause window (nothing advances it until `ChooseStartOfBattleForcedDestroyTarget` resolves), so every other Step-2 command is refused until then rather than silently granting a second start-of-battle action. |
| `UnitAlreadyAssignedAsSupport` | `(UnitId unit)` | Unit already supporting a skirmish. |
| `SupportNotAssigned` | `(UnitId unit)` | Unit isn't assigned as support. |
| `SupportAssignmentIncomplete` | `()` | Some unit still unassigned. |
| `CardNotStandardCard` | `(CardId card)` | Not a Standard combat card. |
| `CardNotReinforcementCard` | `(CardId card)` | Not a Reinforcement card. |
| `SkirmishAlreadyHasStandardCard` | `(int skirmishIndex)` | Side already placed a standard there. |
| `SkirmishStandardCardMissing` | `(int skirmishIndex)` | Reinforcement needs a standard first. |
| `SkirmishStandardCardFromDeck` | `(int skirmishIndex)` | Can't add a hand reinforcement to a deck-played standard, unless the front-line unit is mind-controlled. |
| `MindControlledUnitUsesOwnersDeck` | `(int skirmishIndex, RuleId rule)` | (Brood War, `KEY-BW-260`) The front-line unit is mind-controlled, so its standard card comes from its owner's deck: use `PlaceCombatCardFromDeck`. |
| `SkirmishAlreadyHasReinforcementCard` | `(int skirmishIndex)` | ≤1 reinforcement. |
| `CombatCardSlotEmpty` | `(int skirmishIndex, CombatCardSlot slot)` | Nothing placed in that slot. |
| `NoStandardCombatCardRemaining` | `()` | (`RCH-BG-080` gap-fix) No standard Combat card reachable in either the draw pile or discard pile to draw/place. |
| `CannotUnplaceCardPlayedFromDeck` | `(int skirmishIndex)` | A deck-played standard is committed once a player has seen it: played face-up, or its player holds Adaptive Strategy. |
| `CardPlacementIncomplete` | `()` | Not every own skirmish has a standard. |
| `SkirmishResolutionPending` | `(int skirmishIndex)` | Another skirmish is mid-resolution. |
| `SkirmishAlreadyResolved` | `(int skirmishIndex)` | Already resolved. |
| `NoSkirmishTargetChoicePending` | `()` | No pending target choice / wrong skirmish. |
| `NotAwaitingTargetChoice` | `(PlayerId player)` | Your side isn't owed a choice. |
| `UnitNotAValidTarget` | `(UnitId target)` | Target outside the valid candidate set. |
| `NoRetreatPending` | `()` | Nobody owes a retreat. |
| `NoExcessUnitLossPending` | `()` | `DestroyExcessUnits`: nobody has excess units to destroy. |
| `RetreatUnitCountMismatch` | `(int expected, int actual)` | Wrong number of retreating units. |
| `RetreatDestinationSameArea` | `()` | Destination is the units' current area. |
| `NoInstallationSwapOfferPending` | `()` | (Brood War, BW9.15, `INST-BW-050`) `UseInfestCommandCenterSwap`/`DeclineInfestCommandCenterSwap`: the open `Frame.BattleFrame.pending` isn't currently an `InstallationSwapOffer`. |
| `BaseNotAnEligibleInstallationSwapTarget` | `(BaseId target)` | (Brood War, BW9.15) `target` isn't the one opposing base `ConstructionQuery.enemyBaseInArea` names in the contested area. |

**Combat — abilities & keywords (M9)**

| Variant | Components | Meaning |
|---|---|---|
| `UnitHasAssist` | `(UnitId unit)` | `unit` has Assist (`KEY-BG-080`) and is excluded from front-line matchups while its controller still has a non-Assist unit available, or its own `KEY-BG-100` one-exception front-liner is already fielded. |
| `NoCancelReplacementPending` | `()` | `PlaceStandardCard`/`PlaceCombatCardFromDeck` submitted outside Step 6 with no Cancel replacement owed for that skirmish. |
| `NotAwaitingCancelReplacement` | `(PlayerId player)` | `player`'s own side doesn't owe the pending Cancel replacement (the other side does, or neither ever did). |
| `NoEndOfDestroyUnitsChoicePending` | `()` | No Spawn Broodling-style forced casualty owed for that skirmish. |
| `UnitNotAnEligibleCasualty` | `(UnitId target)` | `target` outside the recomputed eligible-casualty pool (reused by `ChooseEndOfDestroyUnitsCasualty`, `ChooseSplashCasualty`, and `ChooseForcedDestroyTarget` (BW8.6) alike). |
| `NoCloakWithdrawalPending` | `()` | No cloak withdraw-or-decline decision owed to `player` right now. |
| `PlayAreaTechnologyNotOwned` | `(CardId card)` | `card` isn't currently in the acting player's own `Player.playAreaTechnologies`. |
| `NotAStartOfBattleAbility` | `(CardId card)` | `card` carries no `HookPoint.START_OF_BATTLE` ability at all, or none matching the specific command submitted (e.g. `UseConsume` naming Observers). |
| `NotAHeroStartOfBattleAbility` | `(UnitId hero)` | `UseHeroStartOfBattleAbility` named `hero`, but he carries no command-reachable start-of-battle clause: no `ForcesOpponentToDestroyMatchingUnit` clause at all (Fenix, The Norad II, Gantrithor — front-line-only), or `hero` is Jim Raynor, whose own `GrantsBattleWideBonus` clause is granted automatically instead (gap-fix, see `docs/plans/gap-fix-raynor-automatic-bonus-plan.md`) — mirrors `NotAStartOfBattleAbility` for a hero source instead of a `CardId`. |
| `NotAMaelstromCard` | `(CardId card)` | (BW9.14) `UseMaelstromReaction` named `card`, but it carries no `Ability.BlocksOpposingMobilizeIntoOwnUnitAreas` — mirrors `NotAStartOfBattleAbility` for this reaction-window ability instead. |
| `ConsumeRequiresUnitPresent` | `()` | Consume needs a Defiler present in the contested area. |
| `ForcedDestroyAbilityWrongBattleSide` | `()` | (Brood War, BW9.11) `UseStartOfBattleAbility` named a `Ability.ForcesOpponentToDestroyMatchingUnit` whose own `requiredSide` names the acting player's opposite battle role (Charon Boosters requires the defender, Leg Enhancements the attacker). |
| `ForcedDestroyAbilityRequiredUnitAbsent` | `()` | (Brood War, BW9.11, Charon Boosters) `UseStartOfBattleAbility` named a `Ability.ForcesOpponentToDestroyMatchingUnit` whose own `requiredOwnUnitPresent` (a Goliath) matches none of the acting player's own units in the contested area. |
| `RestorationRequiresUnitPresent` | `()` | (Brood War, BW9.12, Restoration) `UseStartOfBattleAbility` named a `Ability.DrawsCombatCardsIfUnitPresent` whose own `requiredUnitPresent` (a Medic) matches none of the acting player's own units in the contested area. |
| `NoWorkersAvailable` | `()` | `UseConsume` named no unit to destroy (a worker instead), but none is currently `WorkerPool.available`. |
| `RecallAlreadyUsed` | `()` | `Frame.MobilizeFrame.recallUsed` is already `true` — Recall is usable at most once per Mobilize order. |
| `RecallNotOwned` | `()` | The acting player owns no play-area technology carrying Recall. |
| `NoFriendlyArbiterInArea` | `(PlanetId planet, int areaIndex)` | Recall's named destination area holds none of the acting player's own Arbiters. |
| `NoSplashCasualtyPending` | `()` | `Frame.BattleFrame.triggeredSplash` is currently empty — nothing left to resolve. |
| `EventCardNotInPlayArea` | `(EventCardId card)` | (M11.1) `card` isn't currently `EventCardLocation.InPlayArea` for the acting player. |
| `NotAStartOfBattleEventCardAbility` | `(EventCardId card)` | (M11.1) `card`'s own printed `EventCardDef.abilities` doesn't match the command variant submitted (e.g. `UseRetreatEventCard` naming Flawless Defense Plan). |

**Brood War — Leadership cards & off-board units (BW3)**

| Variant | Components | Meaning |
|---|---|---|
| `NoLeadershipChoicePending` | `()` | `ChooseLeadershipCard` submitted with no `PendingLeadershipChoice` open at all; or `UseSubtlePlanning` with no roster open on a `RegroupingFrame` (cites `REGR-BW-107`). |
| `NotAwaitingLeadershipChoice` | `(PlayerId player)` | `player` isn't (or is no longer) on the open roster's `awaiting` set. |
| `WrongLeadershipCardFactionOrStage` | `(PlayerId player, LeadershipCardId card)` | `card` isn't one of `player`'s own faction's cards, or its stage doesn't match the roster currently resolving. |
| `LeadershipCardEffectNotYetAvailable` | `(LeadershipCardId card)` | `card`'s own mechanic isn't authored yet (`LeadershipCardOfferingQuery.isOffered`) — every Stage I card returns `true` as of BW5.3, every Hero-trait Stage II card as of BW10.1, Cerebrate Doggath as of BW10.9, Hasten The End as of BW10.10, Make Do With Little as of BW10.11, Tactical Mastery as of BW10.12 and Khala Devotee as of BW10.13; every Stage III card (BW11) doesn't yet. |
| `IllegalLeadershipCardResolution` | `(LeadershipCardId card)` | `resolution` was present for a card whose effect needs none, or didn't fit the one that does (wrong planet count/duplicate/unreachable planet, an unseated `newFirstPlayer`, a token total not summing to Storage Facilities' own `atGameStart`). |
| `OrderRevealReactionPending` | `()` | `ExecuteOrder`/`TakeEventCardOption` while `Frame.ExecutionFrame.pendingOrderRevealReactions` is still nonempty. |
| `NoOrderRevealReactionPending` | `(PlayerId player)` | `DeclineOrderRevealReaction`/`UseConclaveFleetReaction`/`UseMaelstromReaction` submitted by a player not currently on that roster. |
| `NoResourceTokenChoicePending` | `(PlayerId player)` | `ChooseRegroupingResourceTokens` submitted by a player not currently on `Frame.RegroupingFrame.pendingResourceTokenChoices`. |
| `InvalidResourceTokenChoice` | `()` | A negative amount, or a total exceeding `min(Player.workerPool.available, maxPerRegroupingPhase)`. |
| `NoUndepleteChoicePending` | `(PlayerId player)` | `UndepleteResourceCards` submitted by a player not currently on `Frame.RegroupingFrame.pendingUndepleteChoices`. |
| `IllegalUndepleteChoice` | `()` | More than `maxCardsPerRegroupingPhase` named, or one that isn't currently the player's own `PARTIALLY_DEPLETED` card. |
| `NoWarpGateRelocationChoicePending` | `(PlayerId player, rule)` | _(Brood War, BW4.4)_ `UseWarpGateRelocation`/`DeclineWarpGateRelocation` submitted by a player not currently on `Frame.RegroupingFrame.pendingWarpGateRelocationChoices`. |
| `UnitsNotInWarpGateArea` | `(rule)` | _(Brood War, BW4.4)_ `UseWarpGateRelocation.units` was empty, or named a unit not currently sharing the card holder's own Warp Gate installation's area. |
| `ForwardPlanningBaseIsMandatory` | `()` | `DeclineBasePlacement` submitted by Forward Planning's own holder — his base decision is mandatory on every planet he places, in either round. |
| `UnitNotHeldOnLeadershipCard` | `()` | A named `UnitId` isn't currently held on the relevant Leadership card, or the acting player has no card of the right kind in his own play area. |
| `IllegalLeadershipCardBuildDestination` | `(LeadershipCardId card)` | `BuildUnitOntoLeadershipCard` named a `card` that isn't the player's own, isn't in his play area, or whose grant doesn't cover the unit type being built. |
| `NoHeroPlacementPending` | `(PlayerId player, rule)` | _(Brood War, BW10.1)_ `PlaceHero` submitted by a player not currently on `Frame.RegroupingFrame.pendingHeroPlacements` — either he holds no Hero-trait card, its own reveal already found him no legal area, he already placed his hero, or the roster isn't open at all right now. |
| `NoHeroRetaliationPending` | `(PlayerId player, rule)` | _(Brood War, BW10.5)_ `ChooseHeroRetaliationTarget`/`DeclineHeroRetaliation` submitted by a player who isn't `Frame.HeroRetaliationFrame.player` for the frame currently on top of the stack — either no such frame is open at all, or it names someone else. |
| `HeroRetaliationTargetNotEligible` | `(HeroRetaliationTarget target, rule)` | _(Brood War, BW10.5)_ `ChooseHeroRetaliationTarget` named `target`, but it isn't among `HeroRetaliationQuery.candidates`' own recomputed pool — not an enemy, not on the hero's own planet, or no longer there. |
| `NoFreeHeroResearchPending` | `(PlayerId player, rule)` | _(Brood War, BW10.6)_ `ResearchFreeHeroTechnology`/`DeclineFreeHeroTechnology` submitted by a player not currently on `Frame.RegroupingFrame.pendingFreeHeroResearch` — either his hero grants no such clause, no copy remained in his `Player.technologyDeck` when he was placed, he already resolved it, or the roster isn't open at all right now. |
| `NoHeroRespawnPending` | `(PlayerId player, rule)` | _(Brood War, BW10.7)_ `RespawnHero`/`DeclineHeroRespawn` submitted by a player not currently on `Frame.RegroupingFrame.pendingHeroRespawn` — either his hero grants no respawn clause, his hero is still in play, no legal area exists, he already resolved it this Regrouping Phase, or the roster isn't open at all right now. |
| `AreaLacksBaseOrOvermindInstallation` | `(PlanetId planet, int areaIndex, rule)` | _(Brood War, BW10.7, Torrasque)_ `RespawnHero` named an area containing neither one of the player's own bases nor his own Overmind installation — the narrower area set Torrasque's own respawn clause names, in place of `PlaceHero`'s ordinary "any friendly area." |
| `NoLeadershipCardResolutionPending` | `(PlayerId player, rule)` | _(Brood War, BW11)_ `UseReturnToAiur`/`UseUltimateSacrifice` submitted by a player not currently on `Frame.RegroupingFrame.pendingLeadershipCardResolutions`, or whose own Stage III card is not the one the command resolves. |
| `NoBonusOrderPlacementPending` | `(PlayerId player, rule)` | _(Brood War, BW11, The Will Of The Conclave)_ `DeclineBonusOrderPlacement` submitted when the head of `Frame.PlanningFrame.pending` is not the optional second entry of one of `player`'s doubled turns (or no Planning Phase is open). |
| `NoCombatDeckSearchPending` | `(PlayerId player, rule)` | _(Brood War, BW10.8, The Norad II)_ `SearchCombatDeck` submitted by a player not currently on `Frame.RegroupingFrame.pendingCombatDeckSearch` — either his hero grants no such clause, his own draw pile was empty when he was placed, he already resolved it, or the roster isn't open at all right now. |
| `CardNotInCombatDeckDrawPile` | `(CardId card, rule)` | _(Brood War, BW10.8, The Norad II)_ `SearchCombatDeck` named a card not currently in the player's own `Player.combatCardDrawPile`. |
| `NoConquestPointTokenPlacementPending` | `(PlayerId player, rule)` | _(Brood War, BW10.12, Tactical Mastery, `LEAD-BW-050`)_ `PlaceConquestPointToken` submitted by a player who owes no token right now — he didn't choose the card, already placed both, or the Regrouping Phase isn't at Step 5 with the reveal resolved. |
| `IllegalConquestPointTokenArea` | `(PlanetId planet, int areaIndex, rule)` | _(Brood War, BW10.12, Tactical Mastery, `REGR-BG-110`)_ `PlaceConquestPointToken` named an area not on the board (out of range, or a planet not placed), or one that already provides conquest points (a printed value, or a token already there). |

**Brood War — Terran Stage III Leadership cards (BW11)**

| Variant | Components | Meaning |
|---|---|---|
| `NoFreeUnitPlacementPending` | `(PlayerId player, rule)` | `PlaceFreeLeadershipUnit` while `Frame.RegroupingFrame.pendingFreeUnitPlacement` doesn't name `player`. |
| `IllegalFreeUnitType` | `(UnitDefId unit, rule)` | `PlaceFreeLeadershipUnit` named a unit type the card doesn't grant (Scorched Earth Policy: Battlecruiser or Siege Tank only). |
| `NoPsiDisruptorDecisionPending` | `(PlayerId player, rule)` | `ChoosePsiDisruptorPlanet` while `pendingPsiDisruptor` isn't at `ChoosingPlanet` for `player`, or `RetreatFromPsiDisruptor` while `player` isn't at the head of the retreat queue. |
| `NoFriendlyUnitOnPlanet` | `(PlanetId planet, rule)` | `ChoosePsiDisruptorPlanet` named a planet where the holder controls no unit. |
| `PsiDisruptorRetreatUnitsMismatch` | `(PlanetId planet, rule)` | `RetreatFromPsiDisruptor`'s `units` aren't exactly the units the player controls on the chosen planet. |

**Brood War — the Defend order & guard tokens (BW6)**

| Variant | Components | Meaning |
|---|---|---|
| `NoDefendOrderTokenAvailable` | `()` | `UseDefendOrder` under a ruleset/faction with `FactionSheetDef.defendOrderTokenCount == 0` (always true under the base game). Deliberately not `ComponentNotAvailableUnderRuleset`: that one is documented specifically against `ComponentAvailability`'s `HasAvailability` catalog marker, which the Defend order — a Faction Sheet scalar — never carries. |
| `DefendOrderAlreadyUsedThisPhase` | `()` | `player` already resolved his one Defend order this Planning Phase (`DEF-BW-050`). |
| `GuardTokenComponentLimitExceeded` | `(int limit)` | `UseDefendOrder` would place a 13th guard token — the shared box supply of 12 is already fully in play across every player, checked before any unit moves. |
| `NoDefendOrderInProgress` | `()` | `MoveUnitForDefend`/`TransportUnitForDefend`/`PassDefendMoveUnits` submitted with no `Frame.DefendFrame` open for the acting player (mirrors `NoMobilizeInProgress`, minus an `OrderId` — a Defend order never has one). |
| `GuardTokenNotInContestedArea` | `(GuardTokenId token)` | `UseGuardToken` named a `token` that either isn't owned by the acting player, isn't sitting in the open `Frame.BattleFrame`'s own contested area, or was used by the attacker (only the defender may discard one). |

**Brood War — the new modules (BW7: Defensive/Assist/Offensive)**

| Variant | Components | Meaning |
|---|---|---|
| `ModuleNotOwned` | `(ModuleType type)` | A module-gated command (`UseDefensiveModule`, or `TransportUnit.useOffensiveModule`, BW7.3) submitted by a player who hasn't built `type` at all. |
| `DefensiveModuleDefenderOnly` | `()` | `UseDefensiveModule` submitted while the acting player's own side, at the open battle's currently awaited turn, is the attacker — the module only ever triggers "when defending". |
| `DefensiveModuleAlreadyUsed` | `()` | A second `UseDefensiveModule` in the same battle — the module has only one physical copy, so this battle's own one switch is already spent. |
| `HealthBonusAlreadyGranted` | `()` | (`DEF-BW-060`, gap-fix) `UseGuardToken`/`UseEventCardStartOfBattleAbility` (Flawless Defense Plan) would grant the acting side a second nonzero health bonus this battle — a guard token combined with a second guard token or with Flawless Defense Plan, in either order. |
| `UnitNotFrontLineOrSupport` | `(UnitId unit)` | `UseDefensiveModule` named a `unit` present in the contested area but currently neither front-line nor an assigned supporting one. |
| `DefensiveModuleUnitsMustDifferSkirmishes` | `()` | `UseDefensiveModule` named two units supporting the same skirmish (or the same unit twice). |
| `DefensiveModuleTargetIneligible` | `(UnitId unit)` | `UseDefensiveModule` would switch `unit` into a skirmish's front-line, but that skirmish's own opposing front-line unit lacks the printed capability to target it (`BTL-BW-065`). |

**Brood War — Collateral Damage (BW8.3)**

| Variant | Components | Meaning |
|---|---|---|
| `NoCollateralDamageChoicePending` | `()` | `ChooseCollateralDamageTarget` was sent while a skirmish of the battle is still unresolved, with no `Frame.BattleFrame.triggeredCollateralDamage` entry due, or naming a `skirmishIndex` other than the next due entry's (`BattleQuery.nextCollateralDamageEntry`: attacker's before defender's). |
| `CollateralDamageChoiceNotEligible` | `(CollateralDamageChoice choice)` | `choice` isn't among the recomputed candidate set — no enemy base/installation present, or the opposing side has no worker currently assigned to the area's own Resource card. |

**Brood War — Recharge (BW8.5)**

| Variant | Components | Meaning |
|---|---|---|
| `NoRechargeChoicePending` | `()` | `UseRecharge`/`DeclineRecharge` named a `skirmishIndex` with no pending Recharge choice at all, or one whose `Frame.BattleFrame.resolvingSkirmish`'s own `awaitingRechargeChoice` names a different skirmish index. |

**Brood War — Forced Destroy (BW8.6, F13)**

| Variant | Components | Meaning |
|---|---|---|
| `NoForcedDestroyChoicePending` | `()` | `ChooseForcedDestroyTarget` named a `skirmishIndex` with no pending forced-destroy choice at all, or one whose `Frame.BattleFrame.resolvingSkirmish` is parked on a different skirmish index or on an `AbilityPause` that is neither `FORCED_DESTROY` nor `PRE_VALUE_FORCED_DESTROY`. |
| `NoStartOfBattleForcedDestroyChoicePending` | `()` | (Brood War, D4, BW9.9) `ChooseStartOfBattleForcedDestroyTarget`: the open `Frame.BattleFrame.pending` isn't currently a `PendingBattleDecision.StartOfBattleForcedDestroy`. |

`ChooseForcedDestroyTarget`/`ChooseStartOfBattleForcedDestroyTarget`'s ineligible-target case reuses `UnitNotAnEligibleCasualty` (above, under `ChooseEndOfDestroyUnitsCasualty`) rather than a dedicated variant — same `(UnitId target, RuleId rule)` shape, just recomputed against F13's own candidate set (battle- or skirmish-scoped per D4/BW9.9) instead of Spawn Broodling's skirmish-scoped one.

**Optional rules and game modes (BW12/BW13)**

| Variant | Components | Meaning |
|---|---|---|
| `AreaHeldByTeammate` | `(PlanetId planet, int areaIndex)` | (`VAR-BG-080`) `MoveUnit`, `TransportUnit` or Covert Operations into an area a teammate controls or has units in. |
| `SpecialOrderTokenNotRemovable` | `(OrderId order)` | (`VAR-BW-170`) `ExecuteOrderRemovingToken` without the option, or for a token that would not go to the Special Order Pool anyway. |

`TakeOwedResourceTokens` reuses `NoResourceTokenChoicePending` and `InvalidResourceTokenChoice`.

**Scenarios (BW14)**

| Variant | Components | Meaning |
|---|---|---|
| `FactionNotInScenario` | `(Faction faction)` | (`SCEN-BW-020`) `ChooseFaction`. |
| `StartingTransportMismatch` | `(boolean expected)` | `PlaceStartingForces` names a route for forces without a transport, or none for forces with one. |
| `ScenarioItemOutOfReach` | `(ScenarioItem item, UnitId unit)` | (`SCEN-BW-080`) It is carried, lies elsewhere or in an area you do not control, or `unit` carries another. |
| `ForbiddenInScenario` | `(RuleId rule)` | (Trump Card) `SCEN-BW-530`: Aldaris orders on Dylar IV. `550`: Raynor moves into an area with something of the Overmind's. `560`/`580`: the Overmind builds, risks or gives up a transport, or gives up a base. `570`: the Overmind takes an Event card for an order. |
| `BridgeClosed` | `(PlanetId planet, int areaIndex)` | (`SCEN-BW-460`) `TransportUnit` or `Retreat` from Antiga Prime to Dylar IV past the conquest point area you do not control. |
| `NotInTheGame` | `(PlayerId player)` | (`WIN-BG-100`) `Forfeit` for somebody who gave up before, was eliminated, or has no seat. |
| `NothingToUndo` | `(PlayerId player)` | (`VAR-BG-150`) `Undo` without a move that can be undone. |
| `FactionChoiceNotMovable` | `(PlayerId player)` | (`VAR-BG-160`) `MoveFactionChoice` without the variant, for somebody who has a faction or no seat, or that changes nothing. |
| `BunkerNotRepairable` | `(CardId card)` | (`SCEN-BW-440`) Not a special Research order, already done in this one, or no Bunker in either pile. |

`AreaRestrictsBaseOrInstallation` and `UnitTypeNotUnlocked` also carry `SCEN-BW-460`/`430`.

---

## 5. Events (engine → client deltas)

`sealed interface engine.event.Event`. `reduce` returns these on `ReduceResult.Reduced.events`, in
order. They are the **full-fidelity** domain deltas — replayable and used by `Applier`. Before
reaching a client, each is redacted per-viewer into a `RedactedEvent` ([§6](#6-redaction--the-wire-form-redactedevent)).

Every event exposes `default Optional<Rng> rngAfter()` — non-empty **only** on events whose `decide`
consumed randomness (they carry the advanced generator so replay stays deterministic; the RNG is
never sent to clients). Events that override it are flagged **[rng]** below.

### 5.1 Planning & round flow

| Event | Components | Meaning |
|---|---|---|
| `OrderPlaced` | `(OrderId id, PlanetId planet)` | A face-down order placed; appended to `planet`'s stack. |
| `ExecutionPhaseBegan` | `(PlayerId firstPlayer)` | Planning ended; Execution begins. `firstPlayer` is who takes the first turn: the round's first player, or, if he has no orders at all, the next player clockwise who does (`EXEC-BG-080`; gap-fix, random playouts). |
| `PlanningPhaseBegan` | `(int round, PlayerId firstPlayer, PVector<PlayerId> pending, PVector<PlayerId> pendingPreemptiveActionChoices)` | A fresh round's Planning phase; `pending` is the full placement schedule. `pendingPreemptiveActionChoices` (M11.6) names every player who owes a start-of-phase Preemptive Action choice — empty in the common case. A 2-arg convenience constructor still exists (empty roster). |
| `PlanningPhaseCloseChoicesOpened` | `(PSet<PlayerId> pendingUnexpectedActionChoices)` | (M11.6) `Frame.PlanningFrame.pending` just emptied and at least one player holds Unexpected Action — pauses before `ExecutionPhaseBegan` until the roster clears. Never emitted when the roster would be empty (`ExecutionPhaseBegan` fires directly instead). |
| `PreemptiveActionUsed` | `(PlayerId player, EventCardId card, OrderId order, PlanetId planet)` | (M11.6) `player` discarded `card` to place bonus `order` on `planet`, outside `pending`. |
| `PreemptiveActionDeclined` | `(PlayerId player)` | (M11.6) `player` declined; only his roster entry closes. |
| `UnexpectedActionUsed` | `(PlayerId player, EventCardId card, OrderId order, PlanetId planet)` | (M11.6) Mirrors `PreemptiveActionUsed` for the close-of-phase grant. |
| `UnexpectedActionDeclined` | `(PlayerId player)` | (M11.6) Mirrors `PreemptiveActionDeclined`. |
| `OrderStackRotationChoicesOpened` | `(PSet<PlayerId> pendingOrderStackRotationChoices)` | (Brood War, BW10.13, Khala Devotee) Every ordinary placement and Unexpected Action choice is done and at least one player keeps Khala Devotee in his play area — pauses before `ExecutionPhaseBegan` until the roster clears. Never emitted with an empty roster. Fully public. |
| `OrderStackRotated` | `(PlayerId player, PlanetId planet)` | (Brood War, BW10.13, `PLAN-BG-080`) `planet`'s bottom order token moved to the top of its stack; `player` leaves the roster. Fully public. |
| `OrderStackRotationDeclined` | `(PlayerId player)` | (Brood War, BW10.13) `player` declined the rotation; only his roster entry closes. |
| `RegroupingPhaseBegan` | `(PVector<PlayerId> pendingStrategyChoices, PVector<PlayerId> pendingResourceTokenChoices)` | Execution ended; Regrouping begins. `pendingStrategyChoices` (M11.2) names every player who owes a pre-Step-1 Industrial/Progressive/Specialized Strategy choice — empty in the common case, in which Steps 1–7 run immediately. `pendingResourceTokenChoices` (Brood War, BW3.10, Storage Facilities): its own holder, if he'd be granted at least one resource token this Regrouping Phase (read live, before Step 4 retrieves workers) — resolved via `Command.ChooseRegroupingResourceTokens`. No-arg/1-arg convenience constructors still exist (empty roster(s)). |

### 5.2 Execution — reveal / resolve / turn

| Event | Components | Meaning |
|---|---|---|
| `OrderRevealed` | `(OrderId order, PlanetId planet)` | Order revealed (type — and `OrderId.special`, M10.4 — now public). |
| `OrderReturned` | `(OrderId order, PlanetId planet, boolean toSpecialOrderPool)` | Token returns to the play area. `toSpecialOrderPool` (Brood War, `SPO-BW-035`/`SPO-BW-037`, BW5.2): `true` when this return installs the token into `Player.specialOrderPool` instead — a genuinely gold order, genuinely executed, off a planet where its owner doesn't control a strategic area. A 2-arg convenience constructor defaults `false` for every call site that can never route to the pool (the Event-card option, an eliminated player's forced return). |
| `ExecutionTurnAdvanced` | `(PlayerId next)` | Execution cursor moves to `next`. |
| `StarOrderTreatedAsSpecial` | `(OrderId order)` | Brood War, Decision D13 (BW5.3): `order`'s owner chose, via `ExecuteOrder.starTreatAsSpecial`, to treat his Star order as special for this execution — folds onto `Frame.ExecutionFrame.starTreatedAsSpecial`, read back by `SpecialOrderQuery.executesAsSpecial`'s third disjunct. Emitted only ahead of the dispatched effective-type event(s), never on its own. Fully public. |
| `EventCardDrawn` | `(PlayerId player, EventCardId card)` | `player` drew `card` (opaque even to `player` — see redaction). Emitted by the Execution Phase's Event-card option, by Event-card effects, and (BW10.10) four at a time by Hasten The End's reveal. |
| `DesperateMeasuresUsed` | `(PlayerId player, EventCardId card, OrderId order)` | (BW11) `player` discarded his play-area Desperate Measures `card` to execute his revealed gold `order` outside his Special Order Pool; the token returns to unused when the order closes. Folds onto `ExecutionFrame.starTreatedAsSpecial`. Fully public. |
| `DoubleTimeUsed` | `(PlayerId player, EventCardId card, OrderId order)` | (M11.6) `player` discarded his play-area Double Time `card` immediately before resolving `order` — every worker on his Resource cards returns to his Worker Pool. |

### 5.3 Build construction

| Event | Components | Meaning |
|---|---|---|
| `BuildingStarted` | `(OrderId order, PlanetId planet, BuildStep step)` | `BuildFrame` opened at its first reachable step. |
| `BuildStepAdvanced` | `(OrderId order, BuildStep step)` | Build sub-step cursor advanced. |
| `WorkersBuilt` | `(OrderId order, int count, Map<ResourceCardId,CardPayment> payments, boolean discountUsed, Map<ResourceType,Integer> tokensSpent)` | Built `count` workers. |
| `TransportBuilt` | `(OrderId order, TransportId transport, RouteId route, Map<ResourceCardId,CardPayment> payments, boolean discountUsed, Map<ResourceType,Integer> tokensSpent)` | Built a transport. |
| `FreeBuildClaimed` | `(OrderId order)` | Brood War, Make Do With Little (BW10.11): this Build order's one free worker or transport was claimed — sets `BuildFrame.freeBuildUsed`; always followed by the unpaid `WorkersBuilt` (count 1) or `TransportBuilt` it pays for. Redacted to `FreeBuildClaimed(PlayerId owner)`. |
| `UnitBuilt` | `(OrderId order, UnitId unit, PlanetId planet, int areaIndex, int unitsBuiltThisOrder, Map<ResourceCardId,CardPayment> payments, boolean discountUsed, Map<ResourceType,Integer> tokensSpent)` | Built a unit; `unitsBuiltThisOrder` is the running tally. |
| `BaseBuilt` | `(OrderId order, BaseId base, PlanetId planet, int areaIndex, Map<ResourceCardId,CardPayment> payments, boolean discountUsed, Map<ResourceType,Integer> tokensSpent)` | Built a base. |
| `BuildingPurchased` | `(OrderId order, BuildingDefId building, BuildingType track, int level, Map<ResourceCardId,CardPayment> payments, boolean discountUsed, Map<ResourceType,Integer> tokensSpent)` | Purchased a building level. |
| `ModulePurchased` | `(OrderId order, ModuleDefId module, Map<ResourceCardId,CardPayment> payments, boolean discountUsed, Map<ResourceType,Integer> tokensSpent)` | Purchased a module. |

> `CardPayment` is a value from `engine.query.ResourcePaymentQuery` describing one resource card's
> role in a payment (see [§9](#9-catalog--static-game-data) / the `engine.query` package).
> `discountUsed` (M10.4, `SPO-BG-060`): whether this construction/purchase claimed the special
> order's own one-resource discount — already validated by `decide`; `Applier` only ever marks
> `Frame.BuildFrame.specialDiscountUsed` from it.

### 5.4 Research (M10.2; special orders M10.4)

| Event | Components | Meaning |
|---|---|---|
| `ResearchStarted` | `(OrderId order, PlanetId planet)` | `ResearchFrame` opened (Step 1's mandatory draw is a separate, immediately-following `EventCardDrawn`). |
| `ResearchStepAdvanced` | `(OrderId order, ResearchStep step)` | Research sub-step cursor advanced — including, for a special order, into `SPECIAL_CAPABILITY`. |
| `TechnologyPurchased` | `(OrderId order, PlayerId player, String techName, PSet<CardId> cardsGained, TechnologyDestination destination, PSet<CardId> technologyDeck, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, PSet<CardId> playAreaTechnologies, Map<ResourceCardId,CardPayment> payments, Map<ResourceType,Integer> tokensSpent, Rng rng)` **[rng]** | Purchased every card named `techName`; `technologyDeck`/`combatCardDrawPile`/`discardPile`/`playAreaTechnologies` are the full post-purchase piles (`RCH-BG-070`'s reshuffle only actually changes `combatCardDrawPile`/`discardPile` when `destination` is `COMBAT_DECK` — otherwise they pass through unchanged, same as a no-op `CombatCardsDrawn` reshuffle). `RCH-BG-060`'s "must be announced" makes this event's card identities public for every viewer, unlike an ordinary hand draw — see [§6](#6-redaction--the-wire-form-redactedevent). On a special order with `destination = COMBAT_DECK`, `Applier` also stores `cardsGained` onto `Frame.ResearchFrame.purchasedCombatDeckCards` for `ChooseSpecialResearchCapability`'s own `TECH_CARD_TO_HAND` option. |
| `TechnologyCardMovedToHand` | `(OrderId order, PlayerId player, CardId card, PVector<CardId> combatCardDrawPile, PSet<CardId> hand)` | `SPO-BG-110`: `player`'s special order moved `card` from `combatCardDrawPile` into `hand` (both the full post-move piles). |

### 5.5 Mobilize & voluntary destruction

| Event | Components | Meaning |
|---|---|---|
| `MobilizationStarted` | `(OrderId order, PlanetId planet)` | `MobilizeFrame` opened. |
| `UnitMoved` | `(UnitId unit, PlanetId planet, int areaIndex, boolean usedAssistModuleForAttack, Optional<TransportId> offensiveModuleTransportUsed)` — 3-arg/4-arg convenience constructors default the trailing field(s) to `false`/empty | Unit relocated (intra-planet move, transport-in, a Recall, a retreat/cloak withdrawal, or an Event-/Leadership-card grant). `usedAssistModuleForAttack` (Brood War, `MOD-BW-130`, BW7.2): `true` only when this exact arrival spent `MOB-BG-090`'s attacker allowance's own once-per-order Assist exemption (`Frame.MobilizeFrame.assistModuleUsedThisOrder`) — `false` for every other producer. `offensiveModuleTransportUsed` (Brood War, `MOD-BW-140`, BW7.3): present only for `MobilizeDecider.decideTransportUnit`'s own Offensive-module override branch, naming the specific transport (`ConstructionQuery.ownTransportOnRoute`) `Command.PassMobilizeStep` must destroy — empty for every other producer. |
| `RecallUsed` | `(OrderId order)` | `KEY-BG-130` (M9.5): `Frame.MobilizeFrame.recallUsed` becomes `true` — the order's one Recall use is spent. Paired with a separate `UnitMoved` for the relocation itself. |
| `BaseMoved` | `(BaseId base, PlanetId planet, int areaIndex)` | Terran Liftoff relocation. |
| `UnitDestroyed` | `(PlayerId player, UnitId unit, UnitLossCause cause)` | `unit` left the board because of `cause` (§8.4). Every destroyed unit has one, in battle or not; only `HeroRetaliationTargetDestroyed`, `HeroPlaced` and `HeroRespawned` take a unit off the board without this event. |
| `BaseDestroyed` | `(PlayerId player, BaseId base)` | A base left the board. |
| `InstallationDestroyed` | `(PlayerId player, InstallationId installation)` | (Brood War, BW4.1/BW4.3) An installation left the board — `INST-BW-020`'s parallel to `BaseDestroyed`; only Regrouping Step 1's automatic cascade produces this (`REGR-BW-025`), no voluntary-destruction command exists for it. |
| `TransportDestroyed` | `(PlayerId player, TransportId transport)` | A transport left the board. |
| `DefendOrderBegan` | `(PlayerId player, PlanetId planet, int areaIndex)` | (Brood War, `DEF-BW-010`/`020`, BW6) `player` resolved his Defend order at `areaIndex` of `planet` — pushes `Frame.DefendFrame(player, …)` above the open `Frame.PlanningFrame`, leaving `pending` untouched (`PLAN-BW-055`) — or, for Fortified Position (BW11), above the `Frame.RegroupingFrame` at Step 8, right after that card's `EventCardExecuted`. Fully public — the token is placed face-up. |
| `GuardTokenPlaced` | `(PlayerId player, GuardTokenId token, PlanetId planet, int areaIndex)` | (Brood War, `DEF-BW-040`/`050`, BW6) `player` closed out his `Frame.DefendFrame`'s Move Units sub-step — one bundled fact: mints `token` at `areaIndex` of `planet`, pops the frame, and — only when that reveals a `Frame.PlanningFrame` — marks `player` on its `usedDefendOrderThisPhase` roster and consumes his turn at the head of its `pending` schedule, as `OrderPlaced` does (`PLAN-BW-055`: the Defend order is one of his four placements) (a Fortified Position Defend order, BW11, pops back to the `RegroupingFrame` with nothing to mark). The turn-advance tail (if this was the round's last placement) is a separate, later event in the same list. |
| `GuardTokenDiscarded` | `(PlayerId owner, GuardTokenId token)` | (Brood War, `DEF-BW-070`, BW6) `owner` no longer controls `token`'s own area (judged at Regrouping Step 1, the same moment/way an unguarded base is) — removed from `GameState.guardTokens()`, no other effect. |

### 5.6 Regrouping steps

| Event | Components | Meaning |
|---|---|---|
| `RegroupingStepAdvanced` | `(RegroupingStep step)` | Regrouping cursor advanced. |
| `ResourceCardLost` | `(PlayerId player, ResourceCardId.AreaResourceCardId card)` | Lost a Resource card (Step 2). |
| `ResourceCardGained` | `(PlayerId player, ResourceCardId.AreaResourceCardId card)` | Gained a Resource card (Step 3). |
| `WorkersRetrieved` | `(PlayerId player)` | Workers returned to the pool (Step 4). |
| `SpecialOrdersRetrievedFromPool` | `(PlayerId player)` | (Brood War, `REGR-BW-105`, BW5.2) Step 4's own sibling: `player`'s pooled gold order tokens (`Player.specialOrderPool`) return to his unused supply. Only emitted for a player with something to retrieve; structurally unreachable under the base game. |
| `ConquestPointsGained` | `(PlayerId player, int amount)` | Gained `amount` conquest points (Step 5's area tally, and a separate 1 point in the same step for The Overmind's installation). |
| `EventCardsRevealedToOwner` | `(PlayerId player, PSet<EventCardId> cards)` | Step 8: `player` privately reads his drawn cards. |
| `EventCardDrawnForImmediateExecution` | `(PlayerId player, EventCardId card)` | (Gap-fix, GitHub issue #23, Accelerated Progress) `player` drew `card` mid-resolution and it's already known to him — see redaction below — but not yet executed; only `Command.ResolveDrawnEventCard` can finish it. |
| `EventCardExecuted` | `(PlayerId player, EventCardId card, EventCardLocation resultLocation)` | Step 8: executed a card; `resultLocation` is where it lands. |
| `UnitsGrantedByEventCard` | `(PlayerId player, EventCardId card, PSet<UnitId> units, PlanetId planet, int areaIndex)` | (M11.3) Trails `EventCardExecuted` for a unit-gift card's own `GainUnitsChoice` — `units` (already-minted) land together in `areaIndex` of `planet`. Units named in `GainUnitsChoice.destroyed` come before it, one `UnitDestroyed` each. |
| `TransportsGrantedByEventCard` | `(PlayerId player, EventCardId card, Map<TransportId,RouteId> transportRoutes)` | (M11.3, Invasion Preparation) Trails `EventCardExecuted` for the transport branch's own `GainTransportsChoice` — each already-minted `TransportId` paired with the route it lands on. |
| `AreasDepletedByEventCard` | `(PlayerId player, EventCardId card, Map<ResourceCardId.AreaResourceCardId,Depletion> depletions)` | (M11.4, Refinery Bombardement/Sabotage, Materials Shortage) Trails `EventCardExecuted` — each named area's already-decided new `Depletion` level (`CORE-BG-120`/`140`); a `FULLY_DEPLETED` entry also drops any live `GameState.resourceCards` entry (`CORE-BG-130`). |
| `WorkersGrantedByEventCard` | `(PlayerId player, EventCardId card, int workers)` | (M11.4, Rich Vein) Trails `EventCardExecuted` — `workers` land directly in `WorkerPool.available` (unlike `BLD-BG-080`'s ordinary `unavailable` destination). Capped at the worker tokens left (`UNIT-BG-050`); not sent when none are left. |
| `AreaUndepletedByEventCard` | `(PlayerId player, EventCardId card, ResourceCardId.AreaResourceCardId area)` | (M11.4, Rich Vein's own optional half) Trails `WorkersGrantedByEventCard` (or `EventCardExecuted`, when no workers were left to gain) when named — steps `area` from `PARTIALLY_DEPLETED` back down to `NONE`. |
| `TransportsRelocatedByEventCard` | `(PlayerId player, EventCardId card, Map<TransportId,RouteId> newRoutes)` | (M11.4, Emergency Rerouting's own relocate branch) Trails `EventCardExecuted` — reassigns each of `player`'s own named transports to its paired route. |
| `NavigationRouteEndpointsSwapped` | `(PlayerId player, EventCardId card, RouteId routeA, boolean routeAMajorEnd, RouteEndpoint newRouteAEndpoint, RouteId routeB, boolean routeBMajorEnd, RouteEndpoint newRouteBEndpoint)` | (M11.4, Navigation Error) Trails `EventCardExecuted` — swaps `routeA`'s/`routeB`'s named end for the other's old value; any transport on either route is unaffected (it names only the unchanged `RouteId`). |
| `BuildingGrantedByEventCard` | `(PlayerId player, EventCardId card, BuildingDefId building, BuildingType track, int level, Map<ResourceCardId,CardPayment> payments, Map<ResourceType,Integer> tokensSpent)` | (M11.5, Base Construction/Brilliant Engineering) Trails `EventCardExecuted` for `PurchaseBuildingOrModuleChoice`'s building branch — mirrors `BuildingPurchased` exactly, minus its `OrderId`/`Frame.BuildFrame.buildingPurchased` mark. |
| `ModuleGrantedByEventCard` | `(PlayerId player, EventCardId card, ModuleDefId module, Map<ResourceCardId,CardPayment> payments, Map<ResourceType,Integer> tokensSpent)` | (M11.5, Base Construction/Brilliant Engineering) Trails `EventCardExecuted` for `PurchaseBuildingOrModuleChoice`'s module branch — mirrors `ModulePurchased` exactly, minus its `OrderId`/`Frame.BuildFrame.modulePurchased` mark. |
| `TechnologyGrantedByEventCard` | `(PlayerId player, EventCardId card, String techName, PSet<CardId> cardsGained, TechnologyDestination destination, PSet<CardId> technologyDeck, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, PSet<CardId> playAreaTechnologies, Map<ResourceCardId,CardPayment> payments, Map<ResourceType,Integer> tokensSpent, Rng rng)` | (M11.5, Technological Advance/Technological Breakthrough) Trails `EventCardExecuted` for `PurchaseTechnologyChoice` — mirrors `TechnologyPurchased` exactly, minus its `OrderId`/special-order `Frame.ResearchFrame.purchasedCombatDeckCards` store. |
| `TechnologyCardMovedToHandByEventCard` | `(PlayerId player, EventCardId card, CardId movedCard, PVector<CardId> combatCardDrawPile, PSet<CardId> hand)` | (M11.5) Trails `TechnologyGrantedByEventCard` when `addOneToHand` was named and the grant joined the Combat deck — mirrors `TechnologyCardMovedToHand` exactly, minus its `OrderId`. |
| `EventCardDiscardedBySaboteur` | `(PlayerId actor, PlayerId targetOwner, EventCardId target)` | (M11.6, Saboteur) Trails `EventCardExecuted` — `target`, sitting in `targetOwner`'s own play area, moves to `Discarded`. |
| `EventCardShuffledBackIntoDeck` **[rng]** | `(PlayerId player, EventCardId card, PVector<EventCardId> eventDeck, Rng rng)` | (M11.6, Stalling Tactic) Trails `EventCardExecuted`/`ConquestPointsGained` — `card`'s own `eventCards` entry is removed entirely and `eventDeck` installs the freshly shuffled order (redacted to `eventDeckSize` only, never the full order). |
| `StrategyCardSuperseded` | `(PlayerId player, EventCardId superseded)` | (M11.2, `REGR-BG-145`) Trails `EventCardExecuted` when a second Strategy card lands in `player`'s play area; `superseded` moves to `Discarded`. |
| `IndustrialStrategyUsed` | `(PlayerId player, EventCardId card, Map<ResourceCardId,CardPayment> payment, Map<ResourceType,Integer> tokensSpent)` | (M11.2, pre-Step-1) Folds `payment` (same shape as any construction payment); always followed by `ConquestPointsGained` and `StrategyChoiceResolved`. |
| `CombatCardsRecoveredByStrategy` | `(PlayerId player, EventCardId card, PSet<CardId> cards)` | (M11.2, Specialized Strategy, pre-Step-1) `cards` move from discard/draw pile into hand. |
| `StrategyChoiceResolved` | `(PlayerId player)` | (M11.2, pre-Step-1) Removes `player` from `pendingStrategyChoices` — emitted alone by `DeclineStrategyChoice`, or trailing whichever specific event above already fired. |
| `EventCardsDiscardedUnexecuted` | `(PlayerId player, PSet<EventCardId> cards)` | Step 8: leftover cards revealed & discarded. |
| `ExtraEventCardExecutionChanged` | `(PlayerId player, boolean available)` | Step 8 (`REGR-BG-140`): `true` when `player` took Versatile Strategy with Informant and may execute one more card, `false` when that chance is used or passed up. Fully public. |
| `HandLimitExceeded` | `(PlayerId player)` | Step 9: `player` is over hand limit. |
| `CombatCardsDiscarded` | `(PlayerId player, PSet<CardId> cards)` | Step 9: discarded to the pile. |
| `HandLimitSatisfied` | `(PlayerId player)` | Step 9: `player` now at/under limit. |
| `FirstPlayerPassed` | `(PlayerId next)` | Step 10: first-player token passes. |

### 5.7 Win conditions & elimination

| Event | Components | Meaning |
|---|---|---|
| `GameEnded` | `(VictoryResolution resolution, PSet<PlayerId> winners)` | Game over. `resolution` is the sealed per-ending explanation (see §8.7); `winners` may be several (shared victory, `WIN-BG-030`). Redacted identically for every viewer. |
| `PlayerEliminated` | `(PlayerId player)` | `player` has no bases or units left (in Survival: no bases). From then on `legalCommands` offers him nothing: his open order ends (`OrderReturned`), the battle he is in passes for him, and his open Regrouping decisions are dropped (`RegroupingDecisionsDropped`). |

### 5.8 Setup & galaxy (mostly auto-cascaded)

| Event | Components | Meaning |
|---|---|---|
| `SetupStepAdvanced` | `(SetupStep step)` | Setup cursor advanced. |
| `FirstPlayerDetermined` **[rng]** | `(PlayerId player, Rng rng)` | Randomly-determined first player (`SET-BG-010`). |
| `FactionChosen` | `(PlayerId player, Faction faction)` | Claimed a faction + starting building. |
| `FactionDealt` **[rng]** | `(PlayerId player, Faction faction, Rng rng)` | (`VAR-BW-160`/`VAR-BG-060`) Was dealt a faction at random instead; otherwise the same as `FactionChosen`. |
| `EventDeckAssembled` **[rng]** | `(PVector<EventCardId> deckOrder, Rng rng)` | Event deck shuffled/stacked; `deckOrder` never sent to clients. |
| `PlanetsDrawn` **[rng]** | `(Map<PlayerId,PVector<PlanetDefId>> hands, Map<PlanetDefId,Integer> areaCounts, Rng rng)` | Each player drew two planets, three with More Starting Planet Tokens or a Larger Galaxy. |
| `PlanetPlaced` | `(PlayerId player, PlanetId planet)` | Placed a planet tile. |
| `UnplacedPlanetsReturned` | `(PSet<PlanetId> planets)` | (`VAR-BW-180`) Everybody has placed two planets; the third tiles leave the hands and the game. |
| `NavigationRouteCreated` | `(RouteId route, RouteEndpoint a, RouteEndpoint b)` | A normal route appeared. |
| `BaseDecisionPending` | `(PlayerId player, PlanetId planet)` | Whose turn to decide a base. |
| `BasePlaced` | `(PlayerId player, BaseId base, PlanetId planet, int areaIndex, PSet<ResourceCardId.AreaResourceCardId> claimedResourceCards)` | Founded a base + claimed cards. |
| `BasePlacementDeclined` | `(PlayerId player, PlanetId planet)` | Declined a base. |
| `ZAxisRoutePlacementBegan` | `(PVector<PlayerId> pending)` | Z-axis placement turn cycle begins. |
| `ZAxisRouteCreated` | `(RouteId route, RouteEndpoint majorEnd, RouteEndpoint minorEnd, PlayerId player)` | A z-axis route appeared. |
| `ZAxisRouteUnplaceable` | `(PlayerId player)` | Forced bounce — no legal slots. |
| `StartingForcesPlaced` | `(PlayerId player, PlanetId planet, Map<UnitId,Integer> unitAreas, Map<TransportId,RouteId> transports, int workersGranted, PVector<UnitDefId> unplaced, Map<UnitId,LeadershipCardId> heroes)` | Placed starting roster + transport(s) + worker grant. `transports` holds one entry for an ordinary player, one per connected route for Glimpse The Future's own holder (BW3.9). `unplaced` names the roster units that could NOT be placed, by type in roster order — always empty in a base game and on an unrestricted board; see `Command.PlaceStartingForces`. |
| `InstallationDecisionPending` | `(PlayerId player, InstallationDefId installation)` | (Brood War, BW4.4/BW10.9) `player` owes placement of his `installation` token — either he just placed his starting forces (The Overmind, Warp Gate; pauses `PLACE_STARTING_FORCES` for everyone else on `Frame.SetupFrame.pendingInstallationDecision`), or his Leadership card just resolved mid-game (Cerebrate Doggath; opens `Frame.RegroupingFrame.pendingInstallationDecision` instead, since there's nothing to wait for). Either way, resolved by `InstallationPlaced`. **Only emitted when a legal area exists** (`LeadershipChoiceQuery.hasLegalInstallationArea` — `UNIT-BW-017`'s flying exclusion, `INST-BW-010`'s one-base-or-installation-per-area cap, a friendly area, the component limit); a holder with nowhere to put it simply does not place it, mirroring `HeroPlacementImpossible` and for the same reason — a Zerg base on Erebus Station leaves the token no legal area at all, and a decision nobody can answer stops the game. |
| `InstallationPlaced` | `(PlayerId player, InstallationId installation, PlanetId planet, int areaIndex)` | (Brood War, BW4.4/BW10.9) Placed `installation` in `areaIndex` of `planet` — any friendly area. Unlike `BasePlaced`, no Resource-card claim rides along (`INST-BW-020`: an installation yields no resources). |
| `FactionDecksSplit` | `(PlayerId player, PSet<CardId> technologyDeck, PVector<CardId> combatCardDrawPile)` | Split faction card pool (private to owner). |
| `StartingHandDrawn` **[rng]** | `(PlayerId player, PSet<CardId> hand, PVector<CardId> combatCardDrawPile, Rng rng)` | Shuffled & drew starting hand (private to owner). |

### 5.9 Combat

`RecallUsed` — the one M9 combat-adjacent event that fires **outside** a battle (during Move
Units) — is documented in [§5.5](#55-mobilize--voluntary-destruction) instead.

| Event | Components | Meaning |
|---|---|---|
| `OrderTokenPlacedInBattle` | `(OrderId order, PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender)` | Step 1: `BattleFrame` pushed. |
| `BattleStepAdvanced` | `(BattleStep step)` | Battle cursor advanced. |
| `BattleWideDetectorGranted` | `(OrderId order, BattleSide side, Map<ResourceCardId,CardPayment> payment, Map<ResourceType,Integer> tokensSpent)` | Step 2 (M9.5): `side`'s controller grants whole-battle Detector to all his own units (Observers/Scanner Sweep), paying `payment` (empty if the ability is free). |
| `PlayAreaTechnologyReturnedToDeck` | `(PlayerId player, CardId card)` | Step 2 (M9.5): `player`'s owned play-area technology `card` returns to his Technology deck — Scanner Sweep's own printed cost, distinct from `KEY-BG-120`'s Combat-card return via `SkirmishResolved`. |
| `WorkerDestroyed` | `(PlayerId player)` | Step 2 (M9.5): `player` destroys a worker from his Worker Pool — Consume's worker-cost option. |
| `EventCardDiscardedFromPlayArea` | `(PlayerId player, EventCardId card)` | Step 2 (M11.1): `player`'s own play-area Event card `card` moves to the discard pile — the printed cost of using a battle-modifier Event card's start-of-battle ability. |
| `BattleWideBonusGranted` | `(OrderId order, BattleSide side, EventCardId card, Ability.GrantsBattleWideBonus bonus)` | Step 2 (M11.1, Flawless Defense/Attack Plan): `side`'s controller gains `bonus`'s flat attack/health in every skirmish for the rest of the battle. |
| `GuardTokenDiscardedForHealthBonus` | `(PlayerId player, BattleSide side, GuardTokenId token, Ability.GrantsBattleWideBonus bonus)` | Step 2 (Brood War, `BTL-BW-035`/`DEF-BW-060`, BW6): `player` (always the defender) discards his own `token` for a fixed `new Ability.GrantsBattleWideBonus(0, 2)`. `bonus` is carried for client expressiveness — it still tells a client which grant, exactly — but as of the gap-fix (`docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md`) `apply` installs `side` into its own dedicated `Frame.BattleFrame.guardTokenHealthBonus: PSet<BattleSide>` instead of `battleWideBonus`, since a guard token is not one of `BTL-BG-030`'s shared-slot abilities. |
| `HeroBattleWideBonusGranted` | `(OrderId order, BattleSide side, UnitId hero, Ability.GrantsBattleWideBonus bonus)` | Brood War, `HERO-BW-030`, Jim Raynor: `hero`'s own printed start-of-battle clause grants `side` a whole-battle bonus. Emitted automatically as part of the battle-init event sequence (`Engine.reduce`'s response to whichever command's own Move Units closes into a battle) rather than by a player command — gap-fix, see `docs/plans/gap-fix-raynor-automatic-bonus-plan.md`. Installs `bonus` onto its own dedicated `Frame.BattleFrame.heroBattleWideBonus`, kept disjoint from `BattleWideBonusGranted`'s own `battleWideBonus` (and `GuardTokenDiscardedForHealthBonus`'s own `guardTokenHealthBonus`) so all three combine additively rather than overwriting one another — a distinct event for the same reason those two are already distinct: a hero carries no `EventCardId`/`GuardTokenId` to reuse either one's own identity field for. |
| `CardPlayConstraintImposed` | `(OrderId order, BattleSide constrainedSide, EventCardId card)` | Step 2 (M11.1, Advanced Reconnaissance): `constrainedSide`'s controller — the card user's own opponent — must place Combat cards first and face-up in Step 6 for the rest of the battle. |
| `CombatCardsDrawn` **[rng]** | `(PlayerId player, PSet<CardId> hand, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, Rng rng)` | Step 3: drew combat cards (hand private to owner). |
| `SkirmishPaired` | `(OrderId order, UnitId attackerUnit, UnitId defenderUnit)` | Step 4: new pairing appended. |
| `SkirmishUnpaired` | `(OrderId order, int skirmishIndex)` | Step 4: pairing removed. |
| `BattleSideAwaited` | `(OrderId order, BattleSide side)` | Steps 2/5: which side is awaited (start-of-battle abilities, or support assignment). |
| `SupportAssigned` | `(OrderId order, UnitId supportingUnit, int skirmishIndex)` | Step 5: support assigned. |
| `SupportUnassigned` | `(OrderId order, UnitId supportingUnit, int skirmishIndex)` | Step 5: support removed. |
| `DefensiveModuleUnitsSwapped` | `(OrderId order, PlayerId player, UnitId unitA, int skirmishIndexA, boolean frontLineA, UnitId unitB, int skirmishIndexB, boolean frontLineB)` | Step 5 (Brood War, `MOD-BW-120`/`BTL-BW-065`, BW7.1): the defender's own `unitA` (found by `decide` at `skirmishIndexA`, front-line if `frontLineA` else supporting) and `unitB` (symmetric) trade positions — `unitB` takes over `unitA`'s old skirmish/role and vice versa. Fully public, like an ordinary support assignment. |
| `StandardCardPlaced` | `(OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId card, boolean faceUp)` | Step 6 (or a Cancel replacement, M9.3): standard card placed (hidden until reveal, unless `faceUp` — M11.1's Advanced Reconnaissance forces `side` to place face-up for the whole battle, or Parasite forces it for just this one skirmish where the opposing defender has a Queen). |
| `ReinforcementCardPlaced` | `(OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId card, boolean faceUp)` | Step 6: reinforcement placed (hidden unless `faceUp`, same as `StandardCardPlaced`). |
| `CombatCardUnplaced` | `(OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CombatCardSlot slot, CardId card)` | Step 6: card pulled back to hand. |
| `CombatCardReturnedToDeck` | `(OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId card)` | Step 6: `side`'s deck-played standard goes back on top of `player`'s Combat deck. `player` is the deck owner, as in `CombatCardPlacedFromDeck`. |
| `CombatCardPlacedFromDeck` **[rng]** | `(OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId standardCard, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, Rng rng, boolean faceUp, boolean fromHand)` | Step 6 (or a Cancel replacement): standard played off the deck — a blind draw (`BTL-BG-080`, "face-down, unseen"), so `standardCard` is hidden from every viewer, including `player` himself, unless `faceUp` (same two sources as `StandardCardPlaced`), until reveal. `player` names **the deck this card is drawn from and dealt back into** — ordinarily the command's own issuer, but (Brood War, BW8.4, `KEY-BW-260`) when `side`'s own front-line unit is mind-controlled, `player` is that unit's *original* owner instead, per Mind Control's own printed "uses the top card of its original owner's Combat deck" clause; the issuing controller is unchanged (still whoever's turn it is to act), only whose deck the draw/reshuffle updates. `fromHand`: neither pile of that owner had a standard card, so a random one left his hand instead. |
| `AdaptiveStrategyCardsDrawn` **[rng]** | `(OrderId order, PlayerId player, BattleSide side, int skirmishIndex, EventCardId card, CardId candidateA, CardId candidateB, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, Rng rng)` | (M11.2) `Command.UseAdaptiveStrategy`'s own draw; both candidates visible to `player` (Adaptive Strategy's own printed "look at them" text is a deliberate exception to `CombatCardPlacedFromDeck`'s blind-draw default), hidden from everyone else until `AdaptiveStrategyCardChosen`/reveal. |
| `AdaptiveStrategyCardChosen` | `(OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId chosen, CardId discarded, boolean faceUp)` | (M11.2) `chosen` placed (hidden unless `faceUp`); `discarded` always public (face-up discard pile). |
| `SkirmishCardsRevealed` | `(OrderId order, int skirmishIndex, SideResult attacker, SideResult defender)` | Step 7: cards flipped, final values frozen (public). |
| `CombatCardsFlipped` | `(OrderId order, int skirmishIndex, CardId attackerStandard, Optional<CardId> attackerReinforcement, CardId defenderStandard, Optional<CardId> defenderReinforcement)` | Step 7 sub-step (a) alone (Brood War, D4, BW9.9): both sides' placed cards become known, public, ahead of `SkirmishCardsRevealed`'s own sub-step (a)+(b) bundle. Emitted only when an `AbilityTiming.ON_CARDS_REVEALED` forced-destroy trigger (Feedback) is about to pause the skirmish before final values are computed — every other skirmish keeps the single bundled `SkirmishCardsRevealed`. |
| ↳ `SideResult` | `(CardId standard, Optional<CardId> reinforcement, boolean reinforcementEligible, boolean majorUsed, int finalAttack, int finalHealth)` | One side's revealed cards + final values (now reflecting M9's `ValuePipeline`, not just terms (1)/(4)). |
| `CombatCardCanceled` | `(OrderId order, int skirmishIndex, BattleSide side, CombatCardSlot slot, CardId card)` | Step 7 (M9.3, `KEY-BG-050`/`060`): `side`'s own `card` in `slot` is canceled by the opposing side's Cancel ability; discarded, effect ignored. Not redacted (fires after the reveal). |
| `CancelReplacementAwaited` | `(OrderId order, int skirmishIndex, PSet<BattleSide> awaiting)` | Step 7 (M9.3): a canceled mandatory standard card needs replacing; `awaiting` names the side(s) still owing one. |
| `CancelReplacementFulfilled` | `(OrderId order, int skirmishIndex, BattleSide side)` | Step 7 (M9.3): `side`'s replacement standard card is in (paired with `StandardCardPlaced`/`CombatCardPlacedFromDeck`). |
| `SkirmishTargetChoiceAwaited` | `(OrderId order, int skirmishIndex, PSet<BattleSide> awaiting)` | Step 7: sides owing a `GVF-BG-040` target choice; re-emitted after a `ChooseSkirmishTarget` that leaves a side owing one, or with an empty set when the last choice is in but the skirmish parks on something else (e.g. a cloak withdrawal). |
| `CloakWithdrawalAwaited` | `(OrderId order, int skirmishIndex, BattleSide side, UnitId unit, Optional<AbilityPause> ability)` | Step 7 (M9.4, `KEY-BG-020`): `side`'s `unit` would be destroyed but is cloaked-and-undetected; its controller now owes `WithdrawCloakedUnit`/`DeclineCloakWithdrawal`. `ability`: the card ability that would destroy it during the skirmish, empty for the Destroy Units step itself; not sent to clients. |
| `CloakWithdrawalResolved` | `(OrderId order, int skirmishIndex, BattleSide side)` | Step 7 (M9.4): `side`'s withdraw-or-stay decision is resolved — a withdrawal also emits `UnitMoved`, a decline `UnitDestroyed`. |
| `CloakWithdrawalImpossible` | `(OrderId order, int skirmishIndex, BattleSide side, UnitId unit)` | Step 7 (`KEY-BG-030`): `side`'s cloaked-and-undetected `unit` has no area to withdraw to, so no choice is offered; the `UnitDestroyed` that follows destroys it. Folds nothing. |
| `EndOfDestroyUnitsCasualtyAwaited` | `(OrderId order, int skirmishIndex, BattleSide abilityOwner, int abilityIndex)` | Step 7 (M9.3, `BTL-BG-210`): `abilityOwner`'s placed card triggered a forced casualty (Spawn Broodling); the opposing side owes `ChooseEndOfDestroyUnitsCasualty`. `abilityIndex` (Step 7 refactor Part 2, D3) is the triggering ability's position in `abilityOwner`'s own end-of-Destroy-Units list, so resolution resumes at the ability *after* it rather than handing straight to the other side — engine-internal, dropped in the redacted form (§6). |
| `CollateralDamageTriggered` | `(OrderId order, TriggeredCollateralDamage triggered)` | Step 7 (Brood War, `KEY-BW-240`, timing gap-fix): `triggered.side()`'s front line in skirmish `triggered.skirmishIndex()` survived that skirmish's Destroy Units step with an active Collateral Damage grant whose conditions hold; appended to `Frame.BattleFrame.triggeredCollateralDamage`. Nothing is chosen yet — the choice waits until every skirmish has resolved. Redacted form flattens it to `(int skirmishIndex, BattleSide side)`. |
| `CollateralDamageResolved` | `(OrderId order, TriggeredCollateralDamage resolved)` | End of Step 7 (Brood War, `KEY-BW-240`): the next due `triggeredCollateralDamage` entry (attacker's before defender's, `BTL-BG-220`) is settled and removed. Preceded by `BaseDestroyed`/`InstallationDestroyed`/`WorkersDestroyedOnResourceCard` when its owner chose via `ChooseCollateralDamageTarget`; a bare event means it fizzled (its front line was destroyed during the step, or nothing is left in the area to destroy). Redacted form flattens it to `(int skirmishIndex, BattleSide side)`. |
| `ForcedDestroyChoiceAwaited` | `(OrderId order, int skirmishIndex, BattleSide abilityOwner, int abilityIndex)` | Step 7 (Brood War, BW8.6, F13): `abilityOwner`'s placed card triggered `Ability.ForcesOpponentToDestroyMatchingUnit` at `AbilityTiming.END_OF_DESTROY_UNITS`; the opposing side owes `ChooseForcedDestroyTarget`. Fired post-destruction, mirroring `EndOfDestroyUnitsCasualtyAwaited`'s own shape including `abilityIndex`; its own candidate set is battle- or skirmish-scoped per the ability's own `scope()`. The keyword's `ON_CARDS_REVEALED` timing has its own `PreValueForcedDestroyChoiceAwaited` (next row) — one event carried both until the Step 7 refactor's Part 2 (D4), which forced the decider to re-derive which timing it was resuming, and it answered for the wrong ability whenever a side held one of each. |
| `PreValueForcedDestroyChoiceAwaited` | `(OrderId order, int skirmishIndex, BattleSide abilityOwner, int abilityIndex)` | Step 7 (Brood War, BW9.9/D4; split out from `ForcedDestroyChoiceAwaited` by the Step 7 refactor's Part 2): as the row above, but for `AbilityTiming.ON_CARDS_REVEALED` (Feedback) — fired right after `CombatCardsFlipped` and before `SkirmishCardsRevealed`, i.e. after cards are shown but before final values are computed, per `BTL-BG-210`'s "no printed timing resolves during sub-step (b)" default. `abilityIndex` here is a position in `abilityOwner`'s own *unfiltered* active-ability list, not the end-of-Destroy-Units subsequence. |
| `StartOfBattleForcedDestroyChoiceAwaited` | `(OrderId order, BattleSide abilityOwner, Optional<UnitId> heroSource)` | Step 2 (Brood War, D4, BW9.9; `heroSource` BW10.4): `abilityOwner`'s used play-area technology (`heroSource` empty) or hero (`heroSource` present, Zeratul) triggered `Ability.ForcesOpponentToDestroyMatchingUnit` at `AbilityTiming.START_OF_BATTLE`; the opposing side owes `ChooseStartOfBattleForcedDestroyTarget`. Mirrors `ForcedDestroyChoiceAwaited`'s own shape, minus `skirmishIndex`. `heroSource` exists so a Tassadar player who owns both Zeratul and a matching Technology card (Leg Enhancements) resolves against the right one. |
| `StartOfBattleForcedDestroyResolved` | `(OrderId order)` | Step 2 (Brood War, D4, BW9.9): closes `StartOfBattleForcedDestroyChoiceAwaited`'s own pause — fired alongside the actual `UnitDestroyed` casualty. This one's `Applier` fold clears the whole of `Frame.BattleFrame.pending`, rather than one facet of it as `RechargeChoiceResolved`'s does, since Step 2 has no open skirmish resolution to preserve and no later terminal event that would otherwise do it. |
| `WorkersDestroyedOnResourceCard` | `(PlayerId player, ResourceCardId.AreaResourceCardId card)` | (Brood War, BW8.3, `KEY-BW-240`) Collateral Damage's "destroy all enemy workers" branch: every one of `player`'s own workers assigned to `card` is destroyed — removed from `WorkerPool.working()` without moving anywhere (mirrors `ResourceCardLost`'s own worker-removal shape); `card`'s own ownership is untouched. |
| `UnitMindControlled` | `(UnitId unit, PlayerId newController)` | Step 7 (Brood War, BW8.4, `KEY-BW-260`): `unit` — the opposing front-line unit relative to the Mind Control card's own owner — is stolen by `newController`. `Applier` sets `Unit.mindControlledBy` to `newController`; `unit`'s permanent `id().owner()` and its location are unchanged. Fully public (stealing a plastic figure and placing a mind control token beneath it is a physical, public act). |
| `SplashTriggerCredited` | `(OrderId order, int skirmishIndex, BattleSide side)` | Step 7 (M9.7, `KEY-BG-150`/`220`): `side` destroyed — or cloak-withdrew — at least one opposing unit, crediting the splash trigger condition independent of `UnitDestroyed`/`CloakWithdrawalAwaited`. |
| `ExtraCasualtiesScheduled` | `(OrderId order, BattleSide side, int count)` | Step 7 (M9.7, Nuke, `BTL-BG-210`): `side`'s front line survived, so his opponent owes `count` extra unrestricted casualties at Step 8. |
| `WorkerMovedToUnavailablePool` | `(PlayerId player, OrderId order, int skirmishIndex)` | Step 7 (Terran Combat 17/18, `KEY-BG-290`): `player` moves one worker from his Worker Pool to his Unavailable Pool, resolved once at the end of Destroy Units alongside Scourge/Nuke — only emitted when `decide` already confirmed a worker was available ("if able"). |
| `SkirmishResolved` | `(OrderId order, int skirmishIndex, PSet<CardId> returnedToTechnologyDeck, PVector<TriggeredSplash> triggeredSplash)` | Step 7: skirmish fully resolved; both sides' cards discarded except `returnedToTechnologyDeck` (M9.5, `KEY-BG-120` — files to the owner's Technology deck instead) and `triggeredSplash` (M9.7 — held aside near the battle for Step 8, `BTL-BG-230`'s exception to the ordinary discard). A card recharged by Brood War's Recharge keyword (BW8.5, `KEY-BW-270`) is never among the cards this event discards at all — `Event.CardRecharged` already removed it from the skirmish's own placement earlier; see that event's own row. |
| `RechargeChoiceAwaited` | `(OrderId order, int skirmishIndex, BattleSide side, CombatCardSlot slot, CardId card, CardId grantingTechnology)` | Step 7, or Step 8 for a triggered splash card once its damage is resolved (`KEY-BG-210`; `SplashCasualtyResolved` then follows the answer) (Brood War, BW8.5, `KEY-BW-270`): `side`'s own about-to-be-discarded `card` (in `slot`) matches an active, not-yet-depleted Recharge grant (`grantingTechnology`); his controller owes `UseRecharge`/`DeclineRecharge`. The printed "may" is a genuine choice — Recharge is usable once per Action Phase, so this pauses instead of resolving automatically. |
| `RechargeChoiceResolved` | `(OrderId order, int skirmishIndex, BattleSide side)` | Step 7 (Brood War, BW8.5): `side`'s Recharge choice is settled — a bare event means declined (the card discards normally once `SkirmishResolved` folds); an accepted choice also emits `CardRecharged`. Its `Applier` fold clears `awaitingRechargeChoice` (Step 7 refactor Part 2, D2); it used to be a no-op, leaving the answered choice readable — and so offerable by `legalCommands` — between this fold and whichever later event overwrote the facet. |
| `CardRecharged` | `(OrderId order, int skirmishIndex, BattleSide side, CombatCardSlot slot, CardId card, CardId grantingTechnology)` | Step 7 (Brood War, BW8.5, `KEY-BW-270`): `card` returns to its owner's hand instead of his discard pile. `Applier` adds it to the owner's hand, and marks `grantingTechnology`'s own depletion token on `Frame.ExecutionFrame.rechargeDepletedThisPhase` for the rest of the Action Phase. |
| `SplashCasualtyResolved` | `(OrderId order, TriggeredSplash resolved, boolean returnedToTechnologyDeck)` | Step 8 (M9.7, `KEY-BG-190`/`200`/`210`, `BTL-BG-240`): the next queued `triggeredSplash` entry is resolved and removed. A preceding `UnitDestroyed` fires unless no eligible unit remained (`KEY-BG-200`'s "as many as possible" — the entry is still consumed either way). |
| `BattleOutcomeDetermined` | `(OrderId order, BattleOutcome outcome)` | Step 9: classified outcome — now including `ATTACKER_WINS_BY_DEFENDER_ASSIST` (M9.6, `BTL-BG-290`'s exception). |
| `RetreatPending` | `(OrderId order, BattleSide side, int requiredCount)` | Step 9: `side` owes a retreat of `requiredCount` — `side` may now be the **defender** under Assist's `BTL-BG-290` exception; once the defender's retreat resolves, a second `RetreatPending` for the **attacker** follows when he is over the area's unit limit (`BTL-BG-260`'s excess retreat). |
| `ExcessUnitLossPending` | `(OrderId order, BattleSide side, int requiredCount)` | Step 9: `side` has `requiredCount` units over the area's limit that cannot retreat, and owes `DestroyExcessUnits`. Follows the defender's Retreat Event card (after a `BattleStepAdvanced` to `RESOLVE_RETREATS`) or an excess retreat with no eligible area. Not fired when his units there are all alike: the excess is then destroyed directly. |
| `InstallationSwapOfferAwaited` | `(OrderId order, BattleSide holder)` | Step 9 close-out (Brood War, BW9.15, `INST-BW-050`): `holder`'s own `Ability.OffersEndOfBattleInstallationSwap` grant fired (a surviving Queen, an opposing Terran base, and an unspent component slot all held true) — fires instead of `BattleConcluded`; the battle stays open until `UseInfestCommandCenterSwap`/`DeclineInfestCommandCenterSwap` resolves it. |
| `InstallationSwapOfferResolved` | `(OrderId order, BattleSide holder)` | Step 9 close-out (Brood War, BW9.15): `holder`'s offer is settled — a bare event means declined, mirroring `RechargeChoiceResolved`; an accepted offer also emits `BaseDestroyed` and `InstallationSwapUsed`. Unlike those two siblings, which each clear one facet, this fold clears the whole of `Frame.BattleFrame.pending` (no later terminal event does it for Step 9), the same reasoning `StartOfBattleForcedDestroyResolved` documents for Step 2. |
| `InstallationSwapUsed` | `(PlayerId player, InstallationId installation, PlanetId planet, int areaIndex)` | Step 9 close-out (Brood War, BW9.15, `UNIT-BG-050`): `player`'s new Infested Command Center `installation` is placed — fired alongside `BaseDestroyed` and `InstallationSwapOfferResolved` only when the offer is accepted. Deliberately its own event rather than a reuse of `InstallationPlaced`, whose fold is Setup-specific. |
| `BattleConcluded` | `(OrderId order, PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender)` | Step 9: battle over, `BattleFrame` popped. |

### 5.10 Brood War — Leadership cards & off-board units (BW3–BW4)

| Event | Components | Meaning |
|---|---|---|
| `LeadershipChoiceOpened` | `(Stage stage, PSet<PlayerId> awaiting)` | A fresh "Choose Leadership Cards" roster opens (`SET-BW-075`/`REGR-BW-107`) — who's still awaiting is public. `awaiting` holds the seats that can genuinely answer: not eliminated, not already holding a card for `stage`, and whose faction has at least one `stage` card `LeadershipCardOfferingQuery.isOffered` accepts. A stage no seat can answer opens no roster at all — the step is skipped instead (`LeadershipChoiceQuery.awaitingChoiceFor`). |
| `LeadershipCardCommitted` | `(PlayerId player, LeadershipCardId card, Optional<LeadershipCardResolution> resolution)` | `player` committed — hidden (`card`/`resolution` both) from every other viewer until the whole roster reveals. |
| `LeadershipCardsRevealed` | `(Stage stage, PMap<PlayerId,LeadershipCardId> chosen, PSet<PlayerId> keptInPlayArea)` | The full roster, revealed to everyone at once in `LEAD-BW-040`'s clockwise order. During a Regrouping Phase (BW11) the fold also records every revealed card on `Frame.RegroupingFrame.leadershipCardsRevealedThisPhase`. With a Subtle Planning deferral it fires twice per step: once for everyone who committed, then once for the deferred players' own re-opened roster. |
| `SubtlePlanningUsed` | `(PlayerId player, EventCardId card)` | (BW11) `player` discarded his play-area Subtle Planning `card` and moved from the open roster's `awaiting` to `deferred`. Fully public. |
| `FirstPlayerReassigned` | `(PlayerId player)` | Emperor Arcturus I (F15): retroactively overwrites `Flow.firstPlayer`. |
| `OrderRevealReactionsOpened` | `(PSet<PlayerId> pending)` | Decision D12: who has a live reaction to the Mobilize order just revealed (Conclave Fleet or, BW9.14, Maelstrom). |
| `OrderRevealReactionDeclined` | `(PlayerId player)` | `player` declined his own reaction. |
| `MaelstromUsed` | `(PlayerId player)` | (BW9.14, Decisions D8/D12) `player` used his own live Maelstrom reaction instead of declining — drains the roster like `OrderRevealReactionDeclined` and additionally records `player` on `Frame.ExecutionFrame.maelstromBlockers`. The card's own `KEY-BG-120` return-to-deck cost is carried separately by `PlayAreaTechnologyReturnedToDeck`. |
| `ResourceTokensGranted` | `(PlayerId player, Map<ResourceType,Integer> tokens)` | Storage Facilities: `player` gains `tokens` — shared by the one-time game-start grant and the recurring per-Regrouping-Phase grant. |
| `UndepleteChoiceOpened` | `(PSet<PlayerId> pending)` | Riches Of Aiur: opens the end-of-Regrouping-Phase undeplete roster the instant Step 9 opens. |
| `ResourceCardsUndepletedByLeadershipCard` | `(PlayerId player, PSet<ResourceCardId.AreaResourceCardId> areas)` | Riches Of Aiur: steps each of `areas` back to `Depletion.NONE`; `areas` may be empty (declined). |
| `UnitsMintedOnLeadershipCard` | `(PlayerId player, LeadershipCardId card, PSet<UnitId> units)` | Covert Operations' mandatory initial grant — mints `units` held directly on `card`. |
| `UnitsMovedFromLeadershipCard` | `(PlayerId player, LeadershipCardId card, PSet<UnitId> units, PlanetId planet, int areaIndex)` | Shared by `Command.MoveUnitsFromLeadershipCard` (Covert Operations) and `UseConclaveFleetReaction` (Conclave Fleet): `units` rewritten onto `InArea(planet, areaIndex)`. |
| `UnitBuiltOntoLeadershipCard` | `(OrderId order, UnitId unit, LeadershipCardId card, int unitsBuiltThisOrder, Map<ResourceCardId,CardPayment> payments, boolean discountUsed, Map<ResourceType,Integer> tokensSpent)` | Covert Operations'/Conclave Fleet's own build-redirect — mirrors `UnitBuilt` minus `planet`/`areaIndex` (an off-board unit has neither). |
| `WarpGateRelocationChoiceOpened` | `(PSet<PlayerId> pending)` | (BW4.4) Warp Gate: opens the end-of-Regrouping-Phase relocation roster the instant Step 9 opens — mirrors `UndepleteChoiceOpened`. |
| `UnitsRelocatedByWarpGate` | `(PlayerId player, PSet<UnitId> units, PlanetId planet, int areaIndex)` | (BW4.4) Warp Gate: `units` — all previously sharing the holder's own installation's area — rewritten onto `InArea(planet, areaIndex)`, an ordinary on-board move (unlike `UnitsMovedFromLeadershipCard`, no unit is ever held on the card itself). |
| `WarpGateRelocationDeclined` | `(PlayerId player)` | (BW4.4) Warp Gate: `player` declined this Regrouping Phase's own relocation option — folds only the roster drain. |
| `HeroRespawnChoiceOpened` | `(PSet<PlayerId> pending)` | (BW10.7, Torrasque) Opens `Frame.RegroupingFrame.pendingHeroRespawn` — at most one entry, Torrasque's own owner, and only when a legal respawn area exists right now. Folded alongside `WarpGateRelocationChoiceOpened`/`UndepleteChoiceOpened` at the same juncture. |
| `HeroRespawned` | `(PlayerId player, UnitId unit, LeadershipCardId card, PlanetId planet, int areaIndex, Optional<UnitId> destroyedForFigure)` | (BW10.7, Torrasque) `player` respawns hero figure `unit` (`Unit.heroFrom` set to `card`) at `InArea(planet, areaIndex)` — the same fold `HeroPlaced` performs, but drains `Frame.RegroupingFrame.pendingHeroRespawn` instead of `pendingHeroPlacements`. |
| `HeroRespawnDeclined` | `(PlayerId player)` | (BW10.7, Torrasque) `player` declined this Regrouping Phase's own respawn option — folds only the roster drain. |
| `HeroPlacementPending` | `(PlayerId player, LeadershipCardId card)` | (BW10.1) `card`'s own reveal found `player` a legal area — opens `Frame.RegroupingFrame.pendingHeroPlacements` for him, drained by `HeroPlaced`. |
| `HeroPlacementImpossible` | `(PlayerId player, LeadershipCardId card)` | (BW10.1, `HERO-BW-040`) `card`'s own reveal found `player` no legal area — no roster entry opens; `player` gains no hero this game. Also emitted when an open placement loses its last legal area before it is made (other Regrouping choices moved units); then it drains `player` from `Frame.RegroupingFrame.pendingHeroPlacements`. |
| `HeroPlaced` | `(PlayerId player, UnitId unit, LeadershipCardId card, PlanetId planet, int areaIndex, Optional<UnitId> destroyedForFigure)` | (BW10.1) `player` places hero figure `unit` (`Unit.heroFrom` set to `card`) at `InArea(planet, areaIndex)`. `destroyedForFigure`, when present, names the player's own unit of that type destroyed to free the figure (`HERO-BW-050`) — folded before the hero is minted. Drains `Frame.RegroupingFrame.pendingHeroPlacements`. |
| `FreeHeroResearchPending` | `(PlayerId player, LeadershipCardId card)` | (BW10.6, Sarah Kerrigan) `player`'s hero `card` was just placed (`HeroPlaced`) and at least one copy of its own `GrantsHero.freeResearchTechName` design still remained in `Player.technologyDeck` — opens `Frame.RegroupingFrame.pendingFreeHeroResearch`, drained by `TechnologyGrantedByHeroGain`/`FreeHeroResearchDeclined`. Never emitted when no copy remains. |
| `TechnologyGrantedByHeroGain` | `(PlayerId player, LeadershipCardId card, String techName, PSet<CardId> cardsGained, TechnologyDestination destination, PSet<CardId> technologyDeck, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, PSet<CardId> playAreaTechnologies, Rng rng)` | (BW10.6) `RCH-BG-060` routing for `player`'s own free research — the same `TechnologyPurchased`/`TechnologyGrantedByEventCard` shape, minus any payment field (never anything but free). `COMBAT_DECK` triggers a whole-deck reshuffle (`RCH-BG-070`); `PLAY_AREA` joins `playAreaTechnologies` untouched. Drains `pendingFreeHeroResearch`. |
| `FreeHeroResearchDeclined` | `(PlayerId player)` | (BW10.6) `player` declines the free-research offer. Drains `pendingFreeHeroResearch`, nothing else. |
| `CombatDeckSearchPending` | `(PlayerId player, LeadershipCardId card)` | (BW10.8, The Norad II) `player`'s hero `card` was just placed (`HeroPlaced`) and at least one card remained in his own `Player.combatCardDrawPile` — opens `Frame.RegroupingFrame.pendingCombatDeckSearch`, drained by `CombatCardSearchedByHero`. Never emitted when the draw pile is empty. |
| `CombatCardSearchedByHero` | `(PlayerId player, LeadershipCardId card, CardId found, PSet<CardId> hand, PVector<CardId> combatCardDrawPile, Rng rng)` | (BW10.8, The Norad II) `player` searches his own draw pile for `found`, places it in `hand`, then reshuffles the remainder into `combatCardDrawPile` — never merging the discard pile in (unlike `TechnologyGrantedByHeroGain`'s own `COMBAT_DECK` routing). Drains `pendingCombatDeckSearch`. |
| `ConquestPointTokenPlacementPending` | `(PlayerId player, LeadershipCardId card, int tokens)` | (BW10.12, Tactical Mastery, `LEAD-BW-050`) `player`'s `card` just resolved and he now owes placing `tokens` special conquest-point tokens (the printed 2, capped by how many areas could still take one; not emitted at all when that is 0). Informational: the fold changes nothing, since the debt is derived live. The Regrouping cascade holds at Step 5 until it is paid. |
| `ConquestPointTokenPlaced` | `(PlayerId player, ConquestPointTokenId token, PlanetId planet, int areaIndex)` | (BW10.12, Tactical Mastery) Adds `token` to `GameState.conquestPointTokens` in `areaIndex` of `planet`; from then on that area provides 1 extra conquest point to whoever controls it. The last owed token releases the cascade into Step 6. |
| `HeroRetaliationPending` | `(PlayerId player, UnitId hero, PlanetId planet)` | (BW10.5, `HERO-BW-030`) `hero`, owned by `player`, was just destroyed on `planet`, and `HeroRetaliationQuery.candidates` found at least one legal enemy target there — pushes `Frame.HeroRetaliationFrame`, drained by `HeroRetaliationTargetDestroyed`/`HeroRetaliationDeclined`. Appended by `Decider`'s own shared post-processing step after every `decide`/auto-transition batch containing a `UnitDestroyed` naming a hero with `Ability.OnDestructionDestroyEnemyOnPlanet` — not threaded into each individual unit-destruction site. |
| `HeroRetaliationImpossible` | `(PlayerId player, UnitId hero, PlanetId planet)` | (BW10.5) `hero` died on `planet` with no legal enemy unit/base/installation anywhere there — no frame opens. Purely informational, `Applier` folds nothing, mirrors `HeroPlacementImpossible`. |
| `HeroRetaliationTargetDestroyed` | `(PlayerId player, HeroRetaliationTarget target)` | (BW10.5) `player` destroys `target` — removes the named unit/base/installation from its own `GameState` map and pops `Frame.HeroRetaliationFrame` in one fold, the same "one rule, two co-produced facts" bundling `HeroPlaced` already uses. |
| `HeroRetaliationDeclined` | `(PlayerId player)` | (BW10.5) `player` declines the retaliation — pops `Frame.HeroRetaliationFrame`, nothing else. |
| `ConquestPointsLost` | `(PlayerId player, int amount)` | (BW11, To The Bitter End) `player` loses `amount` conquest points, already capped at his current total. One per non-eliminated opponent, in seating order. |
| `BuildingsGrantedByLeadershipCard` | `(PlayerId player, LeadershipCardId card, PMap<BuildingType,Integer> buildingLevels)` | (BW11, Terran Civilization) Installs `buildingLevels` verbatim — each Terran track raised to its top reachable level. Followed by the card's `LeadershipCardArmed`. |
| `FreeUnitPlacementPending` | `(PlayerId player, LeadershipCardId card, int remaining)` | (BW11, Scorched Earth Policy) Opens `Frame.RegroupingFrame.pendingFreeUnitPlacement`. Emitted only when at least one legal placement exists. |
| `FreeLeadershipUnitPlaced` | `(PlayerId player, LeadershipCardId card, UnitId unit, PlanetId planet, int areaIndex)` | (BW11) Mints `unit` at `InArea(planet, areaIndex)` and counts one placement off the open decision. |
| `FreeUnitPlacementEnded` | `(PlayerId player, LeadershipCardId card, int unplaced)` | (BW11) Closes the decision; `unplaced` placements were forfeited because no legal one remained (0 when all were made). |
| `PsiDisruptorPlanetChoicePending` | `(PlayerId player, LeadershipCardId card)` | (BW11, Psi-Disruptor) Opens `Frame.RegroupingFrame.pendingPsiDisruptor` at `ChoosingPlanet`. |
| `PsiDisruptorImpossible` | `(PlayerId player, LeadershipCardId card)` | (BW11) The holder has no unit on any planet — nothing opens. Purely informational, `Applier` folds nothing. |
| `PsiDisruptorPlanetChosen` | `(PlayerId player, PlanetId planet, PVector<PlayerId> retreatQueue)` | (BW11) Moves the decision to `Retreating`; `retreatQueue` lists the opponents with units on `planet`, in seating order from the first player. Followed in the same batch by the automatic losses (`UnitDestroyed`) of opponents with no legal destination. |
| `PsiDisruptorRetreatResolved` | `(PlayerId player)` | (BW11) `player`'s retreat (or automatic loss) is done — pops him off the queue. Follows his `UnitMoved`/`UnitDestroyed` events. |
| `PsiDisruptorResolved` | `(PlayerId player)` | (BW11) The queue is empty — clears `pendingPsiDisruptor`. |
| `LeadershipCardArmed` | `(PlayerId player, LeadershipCardId card, ArmedLeadershipEffect effect)` | (BW11, `LEAD-BW-050`) `card`'s reveal arms its effect for a later phase — puts `effect` under `card` in `Player.armedLeadershipCards`. Subtle Influence (`NEXT_PLANNING_PHASE`, its planet) and Deathblow (`NEXT_ACTION_PHASE`). Fully public. |
| `ArmedLeadershipCardsExpired` | `(PMap<PlayerId,PSet<LeadershipCardId>> expired)` | (BW11) The armed window closed: appended by `Decider` after any batch containing `ExecutionPhaseBegan` (expires `NEXT_PLANNING_PHASE` entries) or `RegroupingPhaseBegan` (expires `NEXT_ACTION_PHASE` entries). Removes exactly the listed cards. |
| `OrderExecutedAsSpecialByLeadershipCard` | `(OrderId order, LeadershipCardId card, OrderType asType)` | (BW11, Deathblow) `order` is executing as a special `asType` order under `card`'s grant — sets the open `ExecutionFrame.starTreatedAsSpecial`, the same flag a Star order executed as special uses. Precedes the ordinary execution events. |
| `LeadershipBuildOrderFinished` | `(OrderId order)` | (BW11, Teeming Spawn) The token-less Build order's last sub-step passed — pops its `Frame.BuildFrame`, returning to the `RegroupingFrame`. Always followed by `WorkersRetrieved`. Teeming Spawn's start is an ordinary `BuildingStarted` naming the synthetic order. |
| `LeadershipCardResolutionPending` | `(PlayerId player, LeadershipCardId card)` | (BW11) `card`'s reveal opened a post-reveal choice for `player` — adds him to `Frame.RegroupingFrame.pendingLeadershipCardResolutions`. Return To Aiur always; Ultimate Sacrifice only when `player` controls a unit on the board. |
| `LeadershipCardDecisionLapsed` | `(PlayerId player, LeadershipCardId card)` | `card` still owed `player` a choice (Ultimate Sacrifice's unit, or Doggath's token) that nothing on the board allows any more. Closes that decision without effect. |
| `RegroupingDecisionsDropped` | `(PlayerId player)` | (`WIN-BG-100`) `player` was eliminated during Regrouping: takes him off every roster of `Frame.RegroupingFrame` and closes the decisions only he could make. |
| `TransportImmunityGranted` | `(PlayerId player, LeadershipCardId card, int regroupingPhasesLeft)` | (BW11, Return To Aiur) records `regroupingPhasesLeft` (2: this Regrouping Phase and the next round's) on `GameState.transportImmunity`. Emitted at reveal, before the placement. |
| `TransportImmunityCountedDown` | `(PlayerId player, int regroupingPhasesLeft)` | (BW11, Return To Aiur) emitted at each Step 10 for every protected player; installs the new count, removing the entry at 0. |
| `TransportsPlacedByLeadershipCard` | `(PlayerId player, LeadershipCardId card, Map<TransportId,RouteId> transportRoutes)` | (BW11, Return To Aiur) installs one new transport per entry (possibly none), after any voluntary `TransportDestroyed` events the same command produced. Drains `pendingLeadershipCardResolutions`. |
| `UltimateSacrificeResolved` | `(PlayerId player, LeadershipCardId card, UnitId sacrificed, PlanetId planet, int areaIndex)` | (BW11, Ultimate Sacrifice) the choice made; the destruction itself is the `UnitDestroyed` events around it (the sacrificed unit's just before, every non-hero unit in the area's just after, sorted by owner, unit type, index). Drains `pendingLeadershipCardResolutions`. |
| `VictoryChecksSkippedByLeadershipCard` | `(PlayerId player, LeadershipCardId card)` | (BW11, Destiny) emitted after `RegroupingStepAdvanced(CHECK_NORMAL_VICTORY)` in place of both victory checks. Purely informational, `Applier` folds nothing. |
| `DoubleOrderPlacementGranted` | `(PlayerId player, LeadershipCardId card)` | (BW11, The Will Of The Conclave) follows `PlanningPhaseBegan`, whose `pending` already lists each of `player`'s entries twice (adjacent pairs); adds `player` to `Frame.PlanningFrame.doubleOrderPlacers`. |
| `BonusOrderPlacementDeclined` | `(PlayerId player)` | (BW11, The Will Of The Conclave) pops the head of `Frame.PlanningFrame.pending`. The turn-advance tail, if this was the last entry, is a separate later event. |
| `UnusedLeadershipCardExecuted` | `(PlayerId player, EventCardId eventCard, LeadershipCardId card, boolean keptInPlayArea)` | (BW11, Inspiring Leadership, `LEAD-BW-050`) `player` played `eventCard` to execute his unused Stage II `card` — adds it to `Player.chosenLeadershipCards`, and to `leadershipCardsInPlayArea` when `keptInPlayArea`. Followed by the card's own resolution events, exactly those its reveal would emit (`HeroPlacementPending` then `HeroPlaced`, `InstallationDecisionPending` then `InstallationPlaced`, `ConquestPointTokenPlacementPending` then one `ConquestPointTokenPlaced` per token, `EventCardDrawn`, `HeroPlacementImpossible`, or nothing). Fully public. |

### 5.11 Optional rules and game modes (BW12/BW13)

Setup's `FactionDealt` and `UnplacedPlanetsReturned` are in §5.8.

| Event | Components | Meaning |
|---|---|---|
| `SpecialOrderTokenRemoved` | `(OrderId order)` | (`VAR-BW-170`) Leads the events of `ExecuteOrderRemovingToken`: the gold token leaves the game (`Player.lostComponents.specialOrders`), and the order's `OrderReturned` later has `toSpecialOrderPool: false`. |
| `EventDeckRebuilt` **[rng]** | `(PVector<EventCardId> deck, Rng rng)` | (`VAR-BG-030`) The Event deck ran out: the discarded Stage III cards are the new deck. |
| `ResourceTokensOwed` | `(PlayerId player, int amount)` | (`VAR-BW-200`) In place of `ConquestPointsGained`: adds to `Frame.RegroupingFrame.owedResourceTokens`. |
| `OwedResourceTokensTaken` | `(PlayerId player, Map<ResourceType, Integer> tokens)` | (`VAR-BW-200`) Took them all; `tokens` go into `Player.resourceTokens`. |
| `EliminatedPlayerPiecesRemoved` | `(PlayerId player, PSet<UnitId> units, PSet<InstallationId> installations, PSet<TransportId> transports, PSet<GuardTokenId> guardTokens, PSet<BaseId> bases)` | (`WIN-BG-100`) What an eliminated player still had on the board leaves it: in Survival with his last base, because he gave up, or as units held on his Leadership cards. |
| `PlayerForfeited` | `(PlayerId player)` | (§3.22) Gave up: joins `GameState.forfeited`. `PlayerEliminated` follows at once or later, unless the game ends. |
| `UndoPointSet` | `(PlayerId player)` | (§3.23) The move this leads can be undone: joins `GameState.undoPoints`. |
| `UndoPointsCleared` | `()` | (§3.23) The move this leads can't be undone, and nothing before it any more. |
| `MoveUndone` | `(PlayerId player)` | (§3.23) The game is as it was before the player's last move. |
| `FactionChoiceMoved` | `(PlayerId player, boolean last)` | (§3.24) Joins `SetupFrame.choosingFactionLast`, or leaves it. |
| `PlanningTurnsDropped` | `(PlayerId player)` | (`WIN-BG-100`) Eliminated during a Planning Phase: he leaves every roster of the open `PlanningFrame`. |

### 5.12 Scenarios (BW14)

| Event | Components | Meaning |
|---|---|---|
| `PlayersSeated` | `(PVector<PlayerId> turnOrder, PlayerId firstPlayer)` | The play order of the scenario. |
| `OvermindOrdersPlaced` | `(PlayerId overmind, PMap<PlanetId, OrderId> orders)` | (`SCEN-BW-570`) Replaces every order of his by these and puts a fresh `ExecutionFrame` of his on the stack, in place of an open one. Public. |
| `OvermindTurnEnded` | `(PlayerId overmind)` | (`SCEN-BW-570`) Pops that frame. Public. |
| `StartingForcesListed` | `(PVector<PendingStartingForce> forces)` | Installs `SetupFrame.pendingStartingForces`. |
| `StartingUpgradesGranted` | `(PlayerId player, PMap<BuildingType,Integer> buildingLevels, PMap<ModuleType,Integer> moduleCounts)` | (`SCEN-BW-400`) The player's whole new maps. |
| `ScenarioItemPlaced` | `(ScenarioItem item, ScenarioItemPlace place)` | An item is laid out, picked up or dropped. |
| `EventCardsSetAside` | `(PlayerId player, PSet<EventCardId> cards)` | (`SCEN-BW-410`) Chosen, or shown at Step 8 and not played. Redacted: `cards` is empty for everybody but `player`. |
| `BunkerRepaired` **[rng]** | `(OrderId order, PlayerId player, CardId card, Map<ResourceCardId,CardPayment> payments, Map<ResourceType,Integer> tokensSpent, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, Rng rng)` | (`SCEN-BW-440`) Redacted: without the piles and `rng`. |

---

## 6. Redaction — the wire form (`RedactedEvent`)

Clients never receive raw `Event`s. `engine.view.EventRedactor.redact(event, viewer)` produces a
`RedactedEvent` (`sealed interface engine.view.RedactedEvent`) — the same event with anything
`viewer` may not see stripped out. **`viewFor` and `EventRedactor` use the same redaction rules**, so
a bootstrap snapshot and the live event stream never disagree, including for a forced-face-up
Combat card: both channels reveal that card's own *identity* to a non-owner (and, for a deck-drawn
standard, to its own drawer) once `faceUp` is set, per `faceUp`'s own gate below.

**The overwhelming majority of events are fully public** and their `RedactedEvent` is a near-identical
copy (often dropping only internal fields like `rng`, catalog data the client already has, the
`order` id on battle events since only one battle is ever open, or the `abilityIndex` the four
Step-7 ability-pause events carry — a resume position in an ability list the client never receives,
which hides nothing but means nothing off-engine either). The handful of genuinely-redacted events:

| Raw event | Redacted form / what's hidden |
|---|---|
| `OrderPlaced` | `RedactedEvent.OrderPlaced(PlayerId owner, PlanetId planet)` — only the owner is public; the **type is hidden from everyone**, including the owner (face-down, `PLAN-BG-060`). Stack position is implicit in list order. |
| `EventCardDrawn` | `RedactedEvent.EventCardDrawn(PlayerId player)` — **which card is hidden from everyone**, including `player`. |
| `EventCardsRevealedToOwner` | `(PlayerId player, PSet<EventCardId> cards)` — `cards` is full **only for `player`**, empty for everyone else. |
| `EventCardDrawnForImmediateExecution` | `(PlayerId player, Optional<EventCardId> card)` — (Gap-fix, GitHub issue #23) `card` present **only for `player`**, empty for everyone else — the same asymmetric shape as `EventCardsRevealedToOwner`. |
| `EventDeckRebuilt` | `(int eventDeckSize)` — only the size, like `EventDeckAssembled`. |
| `EventDeckAssembled` | `(int deckSize)` — only the size; `deckOrder`/`rng` never sent (would leak all future draws). |
| `PlanetsDrawn` | `(Map<PlayerId,PVector<PlanetDefId>> hands)` — hands are public; `areaCounts`/`rng` dropped. |
| `FactionDecksSplit` | `(PlayerId player, PSet<CardId> technologyDeck, int combatCardDrawPileSize)` — `technologyDeck` is **public to every viewer** including non-owners (no player's technology deck is ever secret); `combatCardDrawPileSize` is an opaque count (draw-order secrecy), `rng` dropped. |
| `StartingHandDrawn` | `(PlayerId player, PSet<CardId> hand, PVector<CardId> combatCardDrawPile)` — **only for `player`**; `rng` dropped. |
| `CombatCardsDrawn` | `(PlayerId player, PSet<CardId> hand, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile)` — `hand`/`drawPile` **only for `player`**; `discardPile` public; `rng` dropped. |
| `TechnologyPurchased` | `(PlayerId owner, String techName, PSet<CardId> cardsGained, TechnologyDestination destination, PSet<CardId> technologyDeck, int combatCardDrawPileSize, PSet<CardId> discardPile, PSet<CardId> playAreaTechnologies, Map<ResourceCardId,CardPayment> payments, Map<ResourceType,Integer> tokensSpent)` — the one M10.2 exception to "hand-shaped fields are owner-only": `RCH-BG-060`'s own "must be announced to the other players" makes `techName`/`cardsGained`/`destination`/`payments`/`tokensSpent` fully **public**, for every viewer; `technologyDeck` is likewise public to every viewer (no player's technology deck is ever secret, the same `PlayerView` treatment); only `combatCardDrawPile` still redacts to an opaque size (`rng` dropped), the same `CombatCardsDrawn` treatment. |
| `TechnologyCardMovedToHand` | `(PlayerId owner, PSet<CardId> hand, int combatCardDrawPileSize)` — unlike `TechnologyPurchased`, follows the ordinary `CombatCardsDrawn` hand treatment: `hand` **only for `owner`**, empty otherwise; `combatCardDrawPileSize` an opaque count for everyone (a card in hand redacts the same way regardless of how it arrived there). |
| `CombatCardSearchedByHero` (BW10.8, The Norad II) | `(PlayerId player, LeadershipCardId card, Optional<CardId> found, PSet<CardId> hand, int combatCardDrawPileSize)` — the same `CombatCardsDrawn` hand treatment: `found`/`hand` **only for `player`**, empty/absent otherwise (an ordinary Combat-card hand fact, unlike a technology grant's public "announcement rule"); `combatCardDrawPileSize` an opaque count for everyone. |
| `StandardCardPlaced` / `ReinforcementCardPlaced` | `(..., Optional<CardId> card, boolean faceUp)` — `card` is **present only for its owner** until `BTL-BG-150` reveal, **or for every viewer once `faceUp` is `true`** (M11.1's Advanced Reconnaissance, or Parasite). `faceUp` itself (post-M11.6 gap-fix) is carried through **for every viewer, including the owner** — unlike `card`, it is never itself a hidden fact, and is the one signal the owner's own client needs to tell "still secret" from "already known to my opponent" (`card` being populated can't tell you that on its own, since the owner always sees his own choice regardless). |
| `CombatCardUnplaced` | `card` is `Optional<CardId>` — present only for its owner (a card returning to a private hand was never exposed to begin with; no `faceUp` field). |
| `CombatCardReturnedToDeck` | `(PlayerId player, BattleSide side, int skirmishIndex)` — the card is hidden from every viewer: nobody has seen it. |
| `CombatCardPlacedFromDeck` | `(PlayerId player, BattleSide side, int skirmishIndex, Optional<CardId> standardCard, PSet<CardId> discardPile)` — `standardCard` hidden from **every** viewer, including `player` himself (`BTL-BG-080`'s deck-play is a blind draw he never saw), unless the raw event's `faceUp` is `true`; `discardPile` public. No separate `faceUp` field: presence already *is* `faceUp` for every viewer here, so one would be pure redundancy. `player` is the deck owner (see the raw event's own row, §5.9 — usually the issuing controller, but the mind-controlled unit's original owner under `KEY-BW-260`), passed through verbatim. |
| `AdaptiveStrategyCardsDrawn` (M11.2) | `(PlayerId player, BattleSide side, int skirmishIndex, EventCardId card, Optional<CardId> candidateA, Optional<CardId> candidateB, int combatCardDrawPileSize, PSet<CardId> discardPile)` — both candidates owner-only (Adaptive Strategy's own printed "look at them" text is a deliberate exception to `CombatCardPlacedFromDeck`'s blind-draw hiding); `discardPile` public. |
| `AdaptiveStrategyCardChosen` (M11.2) | `(..., Optional<CardId> chosen, Optional<CardId> discarded, boolean faceUp)` — `chosen` gets `StandardCardPlaced`'s own owner-only/`faceUp` treatment (a knowing choice between two already-seen candidates), not `CombatCardPlacedFromDeck`'s blind one; `discarded` always public (a discarded card is face-up). |
| `SkirmishCardsRevealed` | public to everyone (this *is* the reveal) — `SideResult(CardId standard, Optional<CardId> reinforcement, boolean reinforcementEligible, boolean majorUsed, int finalAttack, int finalHealth)`. |
| `EventCardShuffledBackIntoDeck` (M11.6, Stalling Tactic) | `(PlayerId player, EventCardId card, int eventDeckSize)` — only the post-reshuffle deck **size**; the full `eventDeck` order (and `rng`) never sent, the same `EventDeckAssembled` reasoning (exposing it would let a viewer predict every future Event-card draw). |
| `LeadershipCardCommitted` (BW3, Decision D3) | `(PlayerId player, Optional<LeadershipCardId> card, Optional<LeadershipCardResolution> resolution)` — both `card` and `resolution` present **only for `player`**, empty for every other viewer, until the whole roster reveals (`LeadershipCardsRevealed`, fully public). |

`RedactedOrder` (used in `PlayerView.orderStacks`): `record RedactedOrder(PlayerId owner)` — all a
face-down order exposes is its owner. Its type and `OrderId` are never included, for any viewer.

Every other `RedactedEvent` variant mirrors its raw event's public fields; see
[`RedactedEvent.java`](../src/main/java/engine/view/RedactedEvent.java) for the exact per-variant
component lists (they match the raw events in [§5](#5-events-engine--client-deltas) minus the hidden
fields noted above).

---

## 7. `PlayerView` — the bootstrap / reconnect snapshot

`record engine.view.PlayerView(...)` — a redacted projection of `GameState` for one player, for
bootstrap and reconnection (not the steady-state channel, which is `RedactedEvent`s).

| Component | Type | Meaning |
|---|---|---|
| `player` | `PlayerId` | The viewer this snapshot is for. |
| `state` | `GameState` | A **redacted** copy of the full state (see below). |
| `orderStacks` | `PMap<PlanetId, PVector<RedactedOrder>>` | Each planet's order stack, bottom-to-top, as owner-only `RedactedOrder`s (the raw `state.orders`/`orderStacks` are blanked). |
| `drawnEventCardCounts` | `PMap<PlayerId, Integer>` | Opaque count of face-down/unread Event cards each *other* player holds. |
| `handSizes` | `PMap<PlayerId, Integer>` | Opaque Combat-card hand size of each *other* player. |
| `eventDeckSize` | `int` | Remaining Event-deck size (the deck order itself is blanked to empty). |
| `eventDeckTopStage` | `Stage` (nullable) | (ui-browser#139) The printed stage (`I`/`II`/`III`) of the Event deck's top card — public, because it is printed on the card's back (`SET-BG-050`). It is how a player sees that a new stage has been reached, so the Leadership choice for it is due at the next Regrouping Phase (`REGR-BW-107`), and whether `WIN-BG-060`'s Stage III restriction is lifted. `null` when the deck is empty. |
| `unusedOrders` | `PMap<OrderType, Integer>` | The viewer's **own** normal order tokens still unused, per type (`PLAN-BG-015`); `0` for a used-up type. `STAR` only while a Leadership card grants it. Never sent for another player, since it would tell which types he placed (`PLAN-BG-060`). |
| `unusedSpecialOrders` | `PMap<OrderType, Integer>` | The same for the viewer's own special (gold) tokens: those on the board, in his Special Order Pool (`SPO-BW-035`) or given up (`VAR-BW-170`) are not counted. A token left here may still be unplaceable for another reason (`SPO-BG-020`). |
| `undoableMoves` | `int` | How many of the viewer's last moves `Undo` still takes back (§3.23). 0 without `Variant.UNDO`. |
| `endingOrderDrawsEventCard` | `boolean` | The viewer has a Build or Mobilize order open that has done nothing yet, so ending it now draws an Event card (`EXEC-BG-055`). |

What the embedded `state` has stripped, per `PlayerView.of`:

- **Orders:** `state.orders` and `state.orderStacks` are emptied; the redacted stacks live on
  `PlayerView.orderStacks`.
- **Hidden Event cards:** `DrawnUnread` cards, and `Revealed` cards belonging to *other* players,
  are removed from `state.eventCards`; counts move to `drawnEventCardCounts`. Your own `Revealed`
  cards stay in full.
- **Hidden hands/decks:** every *other* player's `hand` is zeroed (sizes move to `handSizes`);
  `combatCardDrawPile` is zeroed for *every* player including its own owner (draw-order secrecy;
  sizes move to `combatCardDrawPileSizes`) — **except** `viewer`'s own pile while his own
  `Frame.RegroupingFrame.pendingCombatDeckSearch` search is pending (`HERO-BW-030`, BW10.8, The
  Norad II, Decision D11: "you fan your own deck" to pick a card, unredacted for him alone,
  re-redacted the instant the search resolves — never for any other viewer). `technologyDeck` is
  **not** redacted — per maintainer decision, no player's technology deck is ever secret, so it is
  passed through verbatim for every viewer including non-owners (`technologyDeckSizes` still exists
  but is now redundant, kept only for compatibility). `discardPile` / `playAreaTechnologies` stay
  (face-up).
- **Face-down combat cards:** in an open `BattleFrame`, each skirmish's `CardPlacement` for the side
  you don't control has its card identities blanked (unless already revealed). `faceUp` itself
  (post-M11.6 gap-fix) is never blanked, for either side — see §8.4.
- **Hidden Leadership-card choices (BW3, Decision D3):** an open `PendingLeadershipChoice`'s own
  `committed`/`resolutions` maps keep only your own entry; every other player's committed card and
  resolution stay hidden until the whole roster reveals (`stage`/`awaiting`/`deferred` are public).
- **RNG & deck order:** `state.rng` is blanked to a fixed placeholder; `state.eventDeck` is emptied
  (size is on `eventDeckSize`). Neither may ever reach a client (they'd leak future randomness).

Everything else on `state` — the flow stack, planets, routes, units, bases, installations,
transports, resource cards, your own player record in full — is present verbatim.

---
## 8. State model (`GameState`)

`record engine.state.GameState` and everything it holds. This is the **full, authoritative,
un-redacted** state (what the reducer operates on). A UI never renders from it directly — render
from the redacted `PlayerView.state` and `RedactedEvent`s. It is documented here because those
redacted forms are the *same records* with hidden fields blanked, so this is the shape your client
model mirrors.

**Package-wide conventions:**

- Every type implements `java.io.Serializable`.
- **All cross-entity relationships are IDs**, never object references. A field typed `*Id` is a
  lookup key into one of `GameState`'s maps (or into the static `Catalog`).
- Collections are PCollections: `PMap` (persistent map), `PVector` (persistent list, order-
  significant), `PSet` (persistent set).
- Records wrapping an `Optional<...>` carry a private serialization proxy (invisible to callers —
  the accessor still returns `Optional`). Affected: `Planet`, `ResourceCard`, `SetupFrame`,
  `ExecutionFrame`, `BattleFrame`, `Skirmish.CardPlacement`.

### 8.1 Root — `GameState`

```java
public record GameState(
        Flow flow, Rng rng, Ruleset ruleset,
        PMap<PlayerId, Player> players,
        PMap<PlanetId, Planet> planets,
        PMap<RouteId, NavigationRoute> routes,
        PMap<UnitId, Unit> units,
        PMap<OrderId, Order> orders,
        PMap<PlanetId, PVector<OrderId>> orderStacks,
        PMap<BaseId, Base> bases,
        PMap<InstallationId, Installation> installations,
        PMap<TransportId, Transport> transports,
        PMap<ResourceCardId.AreaResourceCardId, ResourceCard> resourceCards,
        PMap<EventCardId, EventCard> eventCards,
        PVector<EventCardId> eventDeck,
        PMap<GuardTokenId, GuardToken> guardTokens,
        PMap<ConquestPointTokenId, ConquestPointToken> conquestPointTokens,
        PMap<PlayerId, Integer> transportImmunity,
        PMap<ScenarioItem, ScenarioItemPlace> scenarioItems,
        PSet<PlayerId> forfeited,
        PVector<UndoPoint> undoPoints
) implements Serializable
```

| # | Field | Type | Holds |
|---|---|---|---|
| 1 | `flow` | `Flow` | Round, first player, turn order, and the frame stack (the phase/turn machine). |
| 2 | `rng` | `Rng` | Seeded in-state PRNG; all randomness flows through it (**blanked in redacted views**). |
| 3 | `ruleset` | `Ruleset` | BG/BW toggle + active variants; fixed at creation. |
| 4 | `players` | `PMap<PlayerId, Player>` | Per-player state. |
| 5 | `planets` | `PMap<PlanetId, Planet>` | Placed/held planets. |
| 6 | `routes` | `PMap<RouteId, NavigationRoute>` | Navigation routes (normal + z-axis). |
| 7 | `units` | `PMap<UnitId, Unit>` | Every unit token on the board. |
| 8 | `orders` | `PMap<OrderId, Order>` | Placed order tokens (**emptied in redacted views**). |
| 9 | `orderStacks` | `PMap<PlanetId, PVector<OrderId>>` | Per-planet order stacks; list order **is** stack order, bottom→top (**emptied in redacted views**; see `PlayerView.orderStacks`). |
| 10 | `bases` | `PMap<BaseId, Base>` | Base tokens. |
| 11 | `installations` | `PMap<InstallationId, Installation>` | Installation tokens (Brood War, BW4.1) — public, never redacted, like `bases`. |
| 12 | `transports` | `PMap<TransportId, Transport>` | Transport tokens. |
| 13 | `resourceCards` | `PMap<ResourceCardId.AreaResourceCardId, ResourceCard>` | Area-tied Resource cards only (permanent resources have no entry). |
| 14 | `eventCards` | `PMap<EventCardId, EventCard>` | Event cards **not** in the deck, with their location. |
| 15 | `eventDeck` | `PVector<EventCardId>` | Face-down Event draw deck, in draw order (**emptied in redacted views**). |
| 16 | `guardTokens` | `PMap<GuardTokenId, GuardToken>` | Guard tokens on the board (Brood War, `DEF-BW-040`, BW6) — public, never redacted, like `bases`/`installations`. |
| 17 | `conquestPointTokens` | `PMap<ConquestPointTokenId, ConquestPointToken>` | Tactical Mastery's special conquest-point tokens on the board (Brood War, BW10.12) — public, never redacted, permanent once placed. |
| 18 | `transportImmunity` | `PMap<PlayerId, Integer>` | (Brood War, BW11, Return To Aiur) players whose transports cannot be destroyed except voluntarily, with the number of Regrouping Phases the protection still lasts (counted down at each Step 10, removed at 0). Public. Empty in the common case. |
| 19 | `scenarioItems` | `PMap<ScenarioItem, ScenarioItemPlace>` | (BW14) Where each scenario item is: `CarriedBy(UnitId unit)` or `InArea(PlanetId planet, int areaIndex)`. Public. Empty outside scenarios. |
| 20 | `forfeited` | `PSet<PlayerId>` | Who gave up (§3.22), eliminated or about to be. Public. |
| 21 | `undoPoints` | `PVector<UndoPoint(PlayerId player, GameState before)>` | The game before each move that can still be undone (§3.23), the oldest first. **Never leaves the server:** always empty in a `PlayerView`. |

There is deliberately **no** `activePlayer` field (it's whatever the top of `flow.stack()` names)
and **no** `phase` field (the bottom-most phase frame in the stack is the phase). New games are
minted by `GameState.newGame(PVector<PlayerId> players, Ruleset ruleset, long seed)`.

### 8.2 Flow & Frames

```java
public record Flow(int round, PlayerId firstPlayer, PVector<PlayerId> turnOrder, PVector<Frame> stack)
```

`stack`'s head is the frame currently being resolved. `firstPlayer` rotates each round and can skip
eliminated seats, so it is stored, not recomputed.

`sealed interface Frame extends Serializable` — permitted: `SetupFrame`, `PlanningFrame`,
`ExecutionFrame`, `BuildFrame`, `RegroupingFrame`, `MobilizeFrame`, `DefendFrame`, `ResearchFrame`,
`BattleFrame`, `HeroRetaliationFrame`, `GameOverFrame`. (The nested cursor records `PendingBaseDecision`/`PendingInstallationDecision` and
`engine.state.PendingBattleDecision`'s own five variants below implement `Serializable`, **not**
`Frame` — they are fields of other frames, never stack entries; so does `GameOverFrame`'s own
`VictoryResolution`, §8.7.)

| Frame | Components | Role |
|---|---|---|
| `SetupFrame` | `(SetupStep step, Optional<PendingBaseDecision> pendingBaseDecision, PVector<PlayerId> pendingZAxisRoutePlacement, Optional<PendingLeadershipChoice> pendingLeadershipChoice, Optional<PendingInstallationDecision> pendingInstallationDecision, PVector<PendingStartingForce> pendingStartingForces, PSet<PlayerId> choosingFactionLast)` | Setup's 11-step cursor (Brood War); first frame any game holds. `pendingLeadershipChoice` (BW3, `SET-BW-075`): the open "Choose Stage I Leadership Cards" roster, if any — see §8.2's own `PendingLeadershipChoice` entry below. `pendingInstallationDecision` (BW4.4, The Overmind/Warp Gate): the one player, if any, who must place his installation token before Setup can proceed to the next seat's own `PlaceStartingForces` turn. Extra fields empty outside their step. `choosingFactionLast` (`VAR-BG-160`, §3.24): who chooses his faction after everybody else; empty without `Variant.AI_FACTIONS_LAST`. |
| ↳ `PendingStartingForce` | `(PlayerId player, ScenarioForce force, int workers)` | (BW14) What `player` places next in a scenario. `ScenarioForce(PlanetId planet, boolean base, PVector<UnitDefId> units, Optional<LeadershipCardId> hero, boolean transport, Optional<InstallationDefId> installation, Optional<ScenarioItem> item)`. |
| ↳ `PendingBaseDecision` | `(PlayerId player, PlanetId planet)` | `player` placed `planet`, owes a base decision. |
| ↳ `PendingInstallationDecision` | `(PlayerId player, InstallationDefId installation)` | (BW4.4/BW10.9) `player` owes placement of his `installation` token (`INST-BW-010`…`050`) — mandatory, no decline branch. Shared field shape between `SetupFrame` (The Overmind/Warp Gate, opened once starting forces are placed) and `RegroupingFrame` (Cerebrate Doggath, BW10.9, opened at reveal — see that frame's own row below). |
| `PlanningFrame` | `(PVector<PlayerId> pending, PSet<PlayerId> pendingPreemptiveActionChoices, PSet<PlayerId> pendingUnexpectedActionChoices, PSet<PlayerId> usedDefendOrderThisPhase, PSet<PlayerId> pendingOrderStackRotationChoices, PSet<PlayerId> doubleOrderPlacers)` | Flat repeating cycle of whose turn to place an order. `pendingPreemptiveActionChoices` (M11.6, populated at phase-open): players still owing a Preemptive Action choice — ordinary `PlaceOrder` is paused until empty. `pendingUnexpectedActionChoices` (M11.6, populated the instant `pending` empties): players still owing an Unexpected Action choice — `ExecutionPhaseBegan` is paused until empty. `usedDefendOrderThisPhase` (Brood War, `DEF-BW-050`, BW6): players who have already resolved their one Defend order this Planning Phase — a Defend order never becomes a `state.orders()` entry, so this is its own per-phase tally, cleared implicitly every round (a fresh `PlanningFrame` is always constructed via the shorter constructors). `pendingOrderStackRotationChoices` (Brood War, BW10.13, Khala Devotee, populated once `pendingUnexpectedActionChoices` has drained): players still owing the optional end-of-Planning stack rotation — `ExecutionPhaseBegan` is paused until empty. `doubleOrderPlacers` (Brood War, BW11, The Will Of The Conclave): players whose entries in `pending` were doubled into adjacent pairs; the second entry of each pair may be skipped with `DeclineBonusOrderPlacement`. All empty in the common case. |
| `ExecutionFrame` | `(PlayerId current, Optional<OrderId> revealed, PSet<PlayerId> pendingOrderRevealReactions, boolean starTreatedAsSpecial, PSet<CardId> rechargeDepletedThisPhase, PSet<PlayerId> maelstromBlockers)` | `current`'s turn; `revealed` = the order awaiting resolution (empty ⇒ must `RevealOrder`). `pendingOrderRevealReactions` (BW3, Decision D12): players with a live reaction to the just-revealed order (Conclave Fleet or, BW9.14, Maelstrom; Mobilize reveals only) — `ExecuteOrder`/`TakeEventCardOption` are paused until it drains. Empty in the common case. `starTreatedAsSpecial` (Decision D13, BW5.3): whether the Star order named by `revealed` was executed with `starTreatAsSpecial` — read by `SpecialOrderQuery.executesAsSpecial`'s third disjunct; always `false` except for the whole duration of such an execution. `rechargeDepletedThisPhase` (Brood War, BW8.5, `KEY-BW-270`): the play-area Technology cards whose `Ability.GrantsRecharge` has already returned a matching discarded card to hand once this Action (Execution) Phase. Unlike the two fields before it, this one spans the *whole* phase, not just the order currently mid-execution — every producer that reconstructs this frame for an unrelated reason (a fresh reveal, a turn advance) threads it through unchanged; it only starts empty when `ExecutionPhaseBegan` mints a fresh frame for the next round. `maelstromBlockers` (BW9.14, Decision D8): players who've played Maelstrom against the order named by `revealed` — `MobilizeDecider` refuses that order's own moves into any area holding a listed player's Dark Archon, recomputed live. Scoped to one order's resolution exactly like `pendingOrderRevealReactions`; empty in the common case. |
| `BuildFrame` | `(BuildStep step, OrderId order, PlanetId planet, int unitsBuilt, boolean baseBuilt, boolean buildingPurchased, boolean modulePurchased, boolean specialDiscountUsed, PSet<UnitId> builtThisOrder, boolean freeBuildUsed, int workersAndTransportsBuilt)` | Build order sub-step cursor + per-order tallies. `workersAndTransportsBuilt`: how many of them this order built. `freeBuildUsed` (BW10.11, Make Do With Little): whether this order's one free worker or transport was already claimed; the 9-arg legacy constructor defaults it to `false`. `specialDiscountUsed` (M10.4, `SPO-BG-060`): whether this special order's one-resource discount has already been claimed — always `false` for an ordinary order. `builtThisOrder` (`BLG-BG-090`, gap-fix): the `UnitId`s of every unit built so far this order — a tech-required unit's destroy-cost may only name a unit that predates the order, and `state.units()` alone can't tell a unit built earlier in this same order from one that was already there. Always empty for an ordinary build. |
| `RegroupingFrame` | `(RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices, Optional<PendingLeadershipChoice> pendingLeadershipChoice, PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices, PSet<PlayerId> pendingWarpGateRelocationChoices, PSet<PlayerId> pendingHeroPlacements, PSet<PlayerId> pendingFreeHeroResearch, PSet<PlayerId> pendingHeroRespawn, PSet<PlayerId> pendingCombatDeckSearch, Optional<PendingInstallationDecision> pendingInstallationDecision, Optional<PendingFreeUnitPlacement> pendingFreeUnitPlacement, Optional<PendingPsiDisruptor> pendingPsiDisruptor, PSet<LeadershipCardId> leadershipCardsRevealedThisPhase, PSet<PlayerId> pendingLeadershipCardResolutions, PMap<PlayerId, Integer> owedResourceTokens, Optional<PlayerId> extraEventCardExecution)` | Regrouping's 11-step cursor (Brood War). `owesDiscard` (Step 9, `REGR-BG-180`): players still over their hand limit — the one field reset to empty on every `RegroupingStepAdvanced` (repopulated from scratch at Step 9); every other pending-* field below carries over verbatim across step transitions (BW10.1 fix, extended to `pendingInstallationDecision` by a BW10.9 gap-fix to the same step-advance fold). `pendingStrategyChoices` (M11.2, pre-Step-1): players still owing an Industrial/Progressive/Specialized Strategy choice. `pendingLeadershipChoice` (BW3, `REGR-BW-107`, a new Step 5): the open "Choose Leadership Cards" roster for the current stage, if any — see below. `pendingResourceTokenChoices` (BW3, Storage Facilities, opened at phase-begin): the card's own holder, if he'd be granted at least one token this Regrouping Phase. `pendingUndepleteChoices` (BW3, Riches Of Aiur, opened the instant Step 9 opens): the card's own holder, if he owns an eligible `PARTIALLY_DEPLETED` card. `pendingWarpGateRelocationChoices` (BW4.4, Warp Gate, opened alongside `pendingUndepleteChoices`): the card's own holder, if his installation is still on the board with at least one unit sharing its area. `pendingHeroPlacements` (BW10.1, `HERO-BW-020`/`040`, opened by a Hero-trait card's own reveal at Step 5, well before Step 9): every player whose hero-granting card's reveal found him at least one legal area — drained by `Command.PlaceHero` (§3.10). `pendingFreeHeroResearch` (BW10.6, `HERO-BW-030`, Sarah Kerrigan, opened by `Command.PlaceHero`'s own tail the instant her hero actually takes the field): drained by `Command.ResearchFreeHeroTechnology`/`DeclineFreeHeroTechnology` (§3.14). `pendingHeroRespawn` (BW10.7, `HERO-BW-030`, Torrasque, opened alongside `pendingWarpGateRelocationChoices`): every player whose hero grants a respawn clause, whose hero is currently absent, and who has a legal respawn area right now — drained by `Command.RespawnHero`/`DeclineHeroRespawn` (§3.10). `pendingCombatDeckSearch` (BW10.8, `HERO-BW-030`, The Norad II, opened by `Command.PlaceHero`'s own tail the instant he actually takes the field, same juncture as `pendingFreeHeroResearch`): drained by `Command.SearchCombatDeck` (§3.15). `pendingInstallationDecision` (BW10.9, Cerebrate Doggath, opened by the card's own reveal at Step 5, well before Step 9, same juncture as `pendingHeroPlacements`): drained by `Command.PlaceInstallation` (§3.10) — the same `Frame.PendingInstallationDecision` shape `Frame.SetupFrame` already carries for The Overmind/Warp Gate. Like `pendingLeadershipCardResolutions`, it holds Step 5: Step 6 (and so Step 9's Event cards) waits until the token is placed. Step 10 gates on `pendingHeroPlacements`, `pendingFreeHeroResearch`, `pendingHeroRespawn`, `pendingCombatDeckSearch`, and `pendingInstallationDecision` all draining, exactly like `pendingUndepleteChoices`/`pendingWarpGateRelocationChoices` already do. All eleven empty outside their own step/reason. `pendingFreeUnitPlacement` (BW11, Scorched Earth Policy): `PendingFreeUnitPlacement(player, card, remaining)`, drained by `Command.PlaceFreeLeadershipUnit` (§3.18). `pendingPsiDisruptor` (BW11, Psi-Disruptor): sealed `PendingPsiDisruptor` — `ChoosingPlanet(player, card)`, then `Retreating(player, card, planet, PVector<PlayerId> retreatQueue)` — drained by `ChoosePsiDisruptorPlanet`/`RetreatFromPsiDisruptor` (§3.18). Both open at Step 5 and gate Step 6; a 12-arg legacy constructor defaults both to empty. `leadershipCardsRevealedThisPhase` (BW11): every Leadership card revealed at this phase's Step 5 — Destiny and The Will Of The Conclave act only when revealed during the same Regrouping Phase. `pendingLeadershipCardResolutions` (BW11, `LEAD-BW-050`): players owing a post-reveal Stage III choice (`UseReturnToAiur`/`UseUltimateSacrifice`, §3.19); Step 5 does not advance to Step 6 until it drains. The 12- and 14-arg legacy constructors default both to empty. `owedResourceTokens` (BW13, Survival, `VAR-BW-200`): how many resource tokens each player still has to take in place of conquest points, drained by `Command.TakeOwedResourceTokens` (§3.20); Step 10 waits for it. `extraEventCardExecution` (`REGR-BG-140`): the player whose Event card turn stays open for one more card, after Informant took Versatile Strategy. |
| ↳ `PendingLeadershipChoice` | `(Stage stage, PMap<PlayerId,LeadershipCardId> committed, PSet<PlayerId> awaiting, PSet<PlayerId> deferred, PMap<PlayerId,LeadershipCardResolution> resolutions)` | (BW3, Decision D3) The "Choose Leadership Cards" mechanism, shared verbatim between `SetupFrame`/`RegroupingFrame`. `committed`/`resolutions` are stored-and-redacted — see §7's own bullet. `deferred` (BW11, Subtle Planning): players who used `Command.UseSubtlePlanning` and will choose in a second roster once `awaiting` empties. |
| ↳ `LeadershipCardResolution` | sealed: `SelectsStartingPlanetsAndReassignsFirstPlayer(Optional<PVector<PlanetDefId>> chosenPlanets, Optional<PlayerId> newFirstPlayer)` \| `GrantsResourceTokensChoice(Map<ResourceType,Integer> tokens)` \| `DestroysTransports(PSet<TransportId> transports)` \| `ChoosesPlanet(PlanetId planet)` | (BW3, `engine.state`; the last two BW11, §3.17, not `engine.command`) The extra choice `Command.ChooseLeadershipCard` needs for a card whose effect requires one — Emperor Arcturus I (both fields optional) or Storage Facilities' mandatory game-start grant. Lives in `engine.state` rather than alongside `EventCardResolution` because it must persist on `PendingLeadershipChoice` from commit until reveal, possibly a different player's later command. |
| `MobilizeFrame` | `(OrderId order, PlanetId planet, boolean recallUsed, PSet<UnitId> movedThisOrder, boolean assistModuleUsedThisOrder, PSet<TransportId> offensiveModuleTransportsUsedThisOrder)` — 2-arg/3-arg convenience constructors default the trailing field(s) to `false`/empty | Mobilize order's Move Units step. `recallUsed` (M9.5, `KEY-BG-130`): whether `Command.UseRecall` has already fired this order — usable at most once. `movedThisOrder` (gap-fix): units already relocated (`MoveUnit`/`TransportUnit`/`UseRecall`) this order — each unit may be relocated at most once per order. `assistModuleUsedThisOrder` (Brood War, `MOD-BW-130`, BW7.2): whether `MOB-BG-090`'s attacker allowance has already exempted one arriving Assist unit from the destination's unit limit this order — usable at most once per order. `offensiveModuleTransportsUsedThisOrder` (Brood War, `MOD-BW-140`, BW7.3): the transports the Offensive module's override has spent so far this order — a set, not a count, so reusing the same physical transport twice still only destroys it once; `Command.PassMobilizeStep` destroys every member before closing the order. |
| `DefendFrame` | `(PlayerId player, PlanetId planet, int areaIndex, PSet<UnitId> movedThisOrder)` | (Brood War, `DEF-BW-020`…`040`, BW6) The Defend order's own narrower Move Units sibling — pushed by `DefendOrderBegan` directly above the open `PlanningFrame` (not an `ExecutionFrame`), or above the `RegroupingFrame` at Step 8 for Fortified Position (BW11), and popped back by `GuardTokenPlaced`. No `order` field: it never has an `OrderId` (Decision D7). `player` (BW11) names whose Defend order it is; on the Planning path it always equals `PlanningFrame.pending().get(0)`, since `PLAN-BW-055` keeps that player there for the whole sequence. Every move/transport is confined to landing in exactly `areaIndex`, never any other area of `planet`. `movedThisOrder` mirrors `MobilizeFrame`'s own field. |
| `ResearchFrame` | `(OrderId order, PlanetId planet, ResearchStep step, PSet<CardId> purchasedCombatDeckCards, boolean bunkerRepaired)` | Research order's cursor (M10.2; M10.4 for special orders). `step` names which remaining sub-step is open (`COMBAT_CARDS`, `TECHNOLOGY`, or — special orders only — `SPECIAL_CAPABILITY`); Step 1's mandatory Event draw has already happened by the time this frame exists. `purchasedCombatDeckCards` (M10.4, `SPO-BG-110`): the `CardId`s a Combat-deck-bound technology purchase this order gained — populated only for a special order, read by `ChooseSpecialResearchCapability`'s own `TECH_CARD_TO_HAND` option. |
| `BattleFrame` | `(BattleStep step, Optional<BattleSide> awaiting, OrderId order, PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender, PVector<Skirmish> skirmishes, Optional<PendingBattleDecision> pending, PSet<BattleSide> battleWideDetector, PVector<TriggeredSplash> triggeredSplash, PMap<BattleSide,Ability.GrantsBattleWideBonus> battleWideBonus, PSet<BattleSide> guardTokenHealthBonus, PMap<BattleSide,Ability.GrantsBattleWideBonus> heroBattleWideBonus, Optional<BattleSide> mustPlayCardsFirstFaceUp, Optional<AdaptiveStrategyDraw> pendingAdaptiveDraw, boolean defensiveModuleUsed, PVector<TriggeredCollateralDamage> triggeredCollateralDamage, PMap<UnitId,UnitLossCause> losses)` | 9-step battle cursor. `awaiting` = whose input; `skirmishes` = the engagements; `pending` = the one player decision this battle is genuinely paused on, if any (M9's consolidated cursor — see below); `battleWideDetector` (M9.5) = sides that triggered Observers'/Scanner Sweep's whole-battle Detector grant; `triggeredSplash` (M9.7) = accumulated splash-damage casualty obligations, from trigger (Steps 4–7) through Step 8 resolution; `battleWideBonus` (M11.1, Flawless Defense/Attack Plan) = per-side whole-battle attack/health grants from `BTL-BG-030`'s shared Step-2 slot; `guardTokenHealthBonus` (`BTL-BW-035`/`DEF-BW-060`, gap-fix — see `docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md`) = sides that discarded a guard token for its fixed `+2` health, kept deliberately disjoint from `battleWideBonus` since a guard token isn't one of `BTL-BG-030`'s shared-slot abilities (so it must combine additively with an attack-only shared-slot grant, while still being collision-checked against a second health-bonus source); `heroBattleWideBonus` (`HERO-BW-030`, gap-fix — see `docs/plans/gap-fix-raynor-automatic-bonus-plan.md`) = Jim Raynor's own automatic whole-battle grant per side, computed once at battle-init time (not a player command, unlike `battleWideBonus`'s own sources) and kept disjoint from it for the identical additive-combination reason `guardTokenHealthBonus` is; `mustPlayCardsFirstFaceUp` (M11.1, Advanced Reconnaissance) = which side, if any, must place Combat cards first and face-up in Step 6; `pendingAdaptiveDraw` (M11.2, Adaptive Strategy) = the two drawn candidates awaiting `ChooseAdaptiveStrategyCard`, if any; `defensiveModuleUsed` (Brood War, `MOD-BW-120`, BW7.1) = whether the defender has already spent this battle's own one Defensive-module unit switch; `triggeredCollateralDamage` (Brood War, `KEY-BW-240`, timing gap-fix) = Collateral Damage triggers recorded as skirmishes resolve, settled in order (attacker's first) once every skirmish has resolved and before Step 8 opens; `losses` = every unit destroyed so far this battle with the reason, as `UnitDestroyed.cause` gave it (§8.4) — public, and what tells a client that joins mid-battle why a unit `skirmishes` still names is gone. A 17-argument constructor without the last two (defaulting empty) is kept for existing callers. |
| ↳ `AdaptiveStrategyDraw` | `(BattleSide side, int skirmishIndex, CardId candidateA, CardId candidateB)` | (M11.2) `Command.UseAdaptiveStrategy`'s own two candidates, awaiting `ChooseAdaptiveStrategyCard`. |
| `HeroRetaliationFrame` | `(PlayerId player, UnitId hero, PlanetId planet)` | (BW10.5, `HERO-BW-030`, Decision D12) `hero`, owned by `player`, was just destroyed on `planet` and has a legal enemy retaliation target there — pushed directly above whatever frame was on top when the destruction happened (not scoped to any one frame type, unlike every other frame above), popped by `Command.ChooseHeroRetaliationTarget`/`DeclineHeroRetaliation` (§3.13). `hero` is carried rather than re-derived since the unit is already gone from `GameState.units()` by the time this frame exists. |
| `GameOverFrame` | `(VictoryResolution resolution, PSet<PlayerId> winners)` | Terminal; every command refused with `Rejection.GameOver` (whose `rule` comes from `resolution.kind()`). Carries the full explanation so a reconnecting client reads it from `viewFor`, not only from the event stream. |

`BattleFrame.pending` (`Optional<engine.state.PendingBattleDecision>`) consolidates what M8.5
through M9.4 each shipped as their own separate `Optional<...>` field directly on `BattleFrame`
(`pendingResolution`, `pendingRetreat`, `pendingCancelReplacement`, `pendingEndOfDestroyUnitsChoice`,
`pendingCloakWithdrawal`) into one sealed type with two variants, closing off a
telescoping-constructor bug class that had already dropped newly-added pending cursors from
redacted views twice (see `docs/plans/m9-combat-cards-keywords-plan.md`'s "Standalone fixes"):

| Variant | Components | Role |
|---|---|---|
| `PendingBattleDecision.SkirmishResolution` | `(int skirmishIndex, PSet<BattleSide> awaitingCancelReplacement, PSet<BattleSide> awaitingTargetChoice, PMap<BattleSide,UnitId> awaitingCloakWithdrawal, Optional<AbilityPause> awaitingAbilityChoice, Optional<BattleSide> awaitingRechargeChoice, Optional<AbilityPause> withdrawalAbility)` | Step 7: the one skirmish at `skirmishIndex` mid-resolution and its pending sub-facets. The first three are genuinely concurrent — several can be outstanding at once (e.g. a Cancel replacement on one side and a target choice on the other, within the same skirmish). The last two are the mutually exclusive single-pause slots: each `with...` setter clears the other, because the pipeline can only ever be parked on one of them. `awaitingAbilityChoice` (Step 7 refactor Part 2) replaced three separate `Optional<BattleSide>` facets — one each for Spawn Broodling, Collateral Damage and the forced destroys — which no applier branch ever cleared, so a discharged one could linger while the next was set and `legalCommands` would offer an already-answered command. `awaitingRechargeChoice` (Brood War, BW8.5, `KEY-BW-270`) is checked strictly after the ability pause settles, one side at a time — at most one Recharge grant exists per player, so at most one card per side is ever a candidate — and is kept out of `AbilityPause` because it is a card choice, not an ability trigger, and carries no ability index. `withdrawalAbility`: the card ability a pending cloak withdrawal interrupts, where the skirmish resumes. `hasOutstanding()` is `false` once every facet clears. |
| `PendingBattleDecision.AbilityPause` | `(Kind kind, BattleSide side, int abilityIndex)`, `Kind` ∈ `{PRE_VALUE_FORCED_DESTROY, SPAWN_BROODLING, FORCED_DESTROY, SCOURGE}` | Step 7 (refactor Part 2): which keyword parked the skirmish, whose it is, and where to resume. `kind` says which `Command` settles the pause, which player owes it, and — for the two forced-destroy timings, which used to share one facet — which stage the pipeline re-enters (D4). `side` is the ability's own owner, not necessarily the chooser: Spawn Broodling and the forced destroys are answered by the *opposing* side. (Collateral Damage had a `Kind` until its timing gap-fix; it no longer pauses a skirmish — see `BattleFrame.triggeredCollateralDamage`.) `abilityIndex` is the position of the paused ability within `side`'s own ability list for that hook point, so resolution resumes at the next one — resuming by side alone silently skipped every ability after the one that paused (D3). `SCOURGE` is only used for a withdrawal, never as a choice of its own. |
| `PendingBattleDecision.Retreat` | `(BattleSide side, int requiredCount)` | Step 9: `side` owes a retreat of `requiredCount`. Never coexists with a `SkirmishResolution` — by the time any retreat is owed, Step 7 has already closed every skirmish out. |
| `PendingBattleDecision.ExcessUnitLoss` | `(BattleSide side, int requiredCount)` | Step 9: `side` owes `Command.DestroyExcessUnits` for `requiredCount` units that are over the area's limit and cannot retreat. Never coexists with `Retreat`. |
| `PendingBattleDecision.StartOfBattleForcedDestroy` | `(BattleSide abilityOwner, Optional<UnitId> heroSource)` | Step 2 (Brood War, D4, BW9.9; `heroSource` BW10.4): `abilityOwner`'s just-used `Ability.ForcesOpponentToDestroyMatchingUnit` start-of-battle activation still owes its opponent `Command.ChooseStartOfBattleForcedDestroyTarget`. Its own disjoint top-level variant — Step 2 precedes Step 5's skirmish arrangement entirely, so there's no skirmish to fold this pause into as one more `SkirmishResolution` facet, the same reasoning that already keeps `Retreat` separate. `heroSource` names the granting hero (Zeratul) rather than an owned Technology card, when that's the trigger — needed to disambiguate a Tassadar player who owns both. Read back via `Frame.BattleFrame.pendingStartOfBattleForcedDestroy()`. |
| `PendingBattleDecision.InstallationSwapOffer` | `(BattleSide holder)` | Step 9 close-out (Brood War, BW9.15, `INST-BW-050`): `holder`'s own `Ability.OffersEndOfBattleInstallationSwap` grant fired and still owes `Command.UseInfestCommandCenterSwap`/`DeclineInfestCommandCenterSwap` before the battle can finally close. Never coexists with `Retreat` — `BattleOutcomeDecider.concludeBattle` only ever opens this once any retreat this same Step 9 owed has already resolved (or none was owed at all). Read back via `Frame.BattleFrame.pendingInstallationSwapOffer()`. |

`BattleFrame.resolvingSkirmish()` / `pendingRetreat()` / `pendingExcessUnitLoss()` /
`pendingInstallationSwapOffer()` narrow
`pending` to each variant (empty if the wrong variant, or none, is currently present).

### 8.3 Entities

All are thin id + mutable-fact records; owner/type resolve from the id unless a field overrides.

```java
public record Player(
        PlayerId id, Faction faction, int conquestPoints, WorkerPool workerPool,
        PMap<BuildingType, Integer> buildingLevels, PMap<ModuleType, Integer> moduleCounts,
        PVector<CardId> combatCardDrawPile,   // hidden: owner-only
        PSet<CardId> hand,                     // hidden: owner-only
        PSet<CardId> discardPile,              // public (face-up)
        PSet<CardId> technologyDeck,           // public — never redacted, for any viewer
        PSet<CardId> playAreaTechnologies,     // public (face-up)
        boolean eliminated,
        PMap<ResourceType, Integer> resourceTokens,  // public; empty for every base-game player
        PSet<LeadershipCardId> chosenLeadershipCards,       // public (BW3); every card ever chosen
        PSet<LeadershipCardId> leadershipCardsInPlayArea,   // public (BW3); the subset kept in play
        PMap<OrderType, Integer> specialOrderPool,  // public (BW5.1); per-type pooled gold tokens
        PMap<LeadershipCardId, ArmedLeadershipEffect> armedLeadershipCards,  // public (BW11)
        LostComponents lostComponents)  // public (BW12)
```
`lostComponents` is `LostComponents(PMap<OrderType, Integer> specialOrders, int bases)`: gold order
tokens given up for good (`VAR-BW-170`), which he can no longer place, and how many of his bases were
destroyed so far. The latter is counted in every game but only lowers his base limit in Survival
(`VAR-BW-200`). Convenience constructors default it to `LostComponents.NONE`.
`armedLeadershipCards` (BW11, `LEAD-BW-050`) holds a revealed card's effect that applies in a
later phase: `ArmedLeadershipEffect(Window window, PSet<PlanetId> planets)`, `Window` one of
`NEXT_PLANNING_PHASE`/`NEXT_ACTION_PHASE`. Installed by `Event.LeadershipCardArmed`, removed by
`Event.ArmedLeadershipCardsExpired` (§5.10); never redacted, and empty for every base-game player.
A 16-arg convenience constructor defaults it to empty.
`player.faction().race()` resolves the race. `combatCardDrawPile`/`hand` are redacted in views
(others see sizes via `PlayerView.combatCardDrawPileSizes`/`handSizes`); `technologyDeck` is not —
per maintainer decision, no player's technology deck is ever secret, so it is exposed verbatim to
every viewer including non-owners. `resourceTokens` (`RES-BW-105`, Brood War, BW2) is likewise never
redacted — a resource token is an open, physical component in a player's play area — and stays
empty for every base-game player, since nothing in the base game ever grants one.
`chosenLeadershipCards`/`leadershipCardsInPlayArea` (Brood War, BW3) are likewise never redacted
(a card's own identity, once revealed via `LeadershipCardsRevealed`, is public forever after — only
the *pending, unrevealed* commit is ever secret, on `PendingLeadershipChoice` itself, §7/§8.2) and
stay empty for every base-game player. `specialOrderPool` (`SPO-BW-035`, Brood War, BW5.1) is also
never redacted — how many gold tokens of each type sit in a player's Special Order Pool is public
board state, the same treatment `resourceTokens` gets — and stays empty for every base-game player
and for a Brood War player who hasn't yet executed a special order off a non-strategic-area planet.

```java
public record Unit(UnitId id, UnitLocation location, Optional<PlayerId> mindControlledBy, Optional<LeadershipCardId> heroFrom)
public record Order(OrderId id, PlanetId planet)              // no type field — redacted structurally
public record Base(BaseId id, PlanetId planet, int areaIndex)
public record Installation(InstallationId id, PlanetId planet, int areaIndex)  // (BW4.1) mirrors Base's own shape
public record GuardToken(GuardTokenId id, PlanetId planet, int areaIndex)      // (BW6) mirrors Base's own shape
public record Transport(TransportId id, RouteId route)        // located by the route it sits on
public record Planet(PlanetId id, Optional<PlayerId> inPlayerHand, PVector<Depletion> depletion)
public record RouteEndpoint(PlanetId planet, Side side)       // side = printed connector side (catalog Side)
public record ResourceCard(ResourceCardId.AreaResourceCardId id, Optional<PlayerId> owner)
public record EventCard(EventCardId id, EventCardLocation location)
public record WorkerPool(int available, int unavailable, PMap<ResourceCardId, Integer> working)
```

`Unit.id().owner()` is a permanent, mint-time fact that never changes. `Unit.mindControlledBy`
(Brood War, BW8.4, `KEY-BW-260`, Decision D5) is the mutable-controller field: empty for every
ordinary unit, set to a player other than `id().owner()` once that player's Mind Control ability
steals the unit. Both existing constructors (2-arg `Unit(id, location)` and the 3-arg convenience
one below) keep defaulting it to empty, so no other call site needed a change; `Unit.withLocation`
(new) is the one wither every relocation-folding `Applier` method uses instead of reconstructing a
`Unit` directly, so a mind-controlled unit doesn't silently lose its captor the next time it moves.
`engine.query.UnitQuery.controllerOf(Unit)` — `mindControlledBy` if present, else `id().owner()` —
is the one read every control-flavored rule (area control, movement/build ownership gates, win
elimination, which side a unit fights for) uses; `id().owner()` stays the read for the two things
the printed rules keep tied to the *original* owner: `ComponentLimitQuery.unitsInPlay`'s
physical-component count, and Mind Control's own "draws from its original owner's Combat deck"
clause (`Command.PlaceCombatCardFromDeck`, §3.7 below). `Unit.location` (Brood War, BW3, Decision
D11) is a sealed type — `InArea(PlanetId
planet, int areaIndex)` (the old shape; `Unit`'s own 3-arg convenience constructor `Unit(UnitId,
PlanetId, int)` still builds this directly) or `HeldOnLeadershipCard(LeadershipCardId card)` (Covert
Operations/Conclave Fleet). Every ordinary (on-planet-only) rule reads it through
`engine.query.UnitLocationQuery` (`isOnPlanet`/`isInArea`/`unitsHeldOnCard`), which treats an
off-board unit as absent everywhere except component-limit counting. A player whose only units are
off-board and who has no base is eliminated (`WIN-BG-090`), and those units are removed. A face-down `Order` is omitted wholesale from a non-owner's view (its `OrderId` carries
owner/type/special, so there is no type field to hide — it's hidden structurally). `Planet
.inPlayerHand` is present only for a drawn-but-unplaced planet during Setup.

`Unit.heroFrom` (Brood War, BW10.1, `HERO-BW-020`, Decision D1) mirrors `mindControlledBy`'s own
compatibility treatment field-for-field: empty for every ordinary unit, set to the granting
`LeadershipCardId` once `Command.PlaceHero` mints this unit as a hero — "the token stays under the
unit and moves with it," so relocating a hero carries its hero-ness along for free. Every existing
constructor (2-/3-arg `Unit(id, location[, mindControlledBy])`) keeps defaulting it to empty;
`Unit.withHeroFrom` is the new wither. `engine.query.UnitQuery.isHero(Unit)` (`HERO-BW-070`) —
`heroFrom.isPresent()` — is the one read every hero-flavored rule uses: immune to Mind Control
(`KEY-BW-260`'s gate), to `Ability.ForcesOpponentToDestroyMatchingUnit`/`SpawnBroodling` (via the
single shared `engine.query.UnitPredicateQuery.matches` and `SkirmishResolutionDecider
.spawnBroodlingCandidates` filters — one uniform rule, not a table of per-source exceptions), and
to `BattleQuery.splashCasualtyCandidates` (`HERO-BW-060`).

`Installation` (Brood War, BW4.1) mirrors `Base`'s shape field-for-field — `INST-BW-020`'s "destroyed
the same way as a base, but doesn't function as one" is expressed entirely in which queries read it
(area-control/destruction-trigger/component-limit: yes; resource yield: no), not in its stored shape.
Lives in `GameState.installations` (§8.1), a sibling map to `GameState.bases`. Two designs mint one so
far (BW4.4): The Overmind (grants 1 conquest point in each Gain Conquest Points step while the token is on the
board) and Warp Gate (grants an end-of-Regrouping-Phase relocation option for units sharing its
area) — see §3.10/§5.10.

`GuardToken` (Brood War, BW6) also mirrors `Base`'s shape field-for-field, in its own sibling map
`GameState.guardTokens` (§8.1). Placed by `Event.GuardTokenPlaced` (§5.5), discarded either for
`BTL-BW-035`'s +2 health start-of-battle bonus (`Event.GuardTokenDiscardedForHealthBonus`, §5.9) or
by `DEF-BW-070`'s loss-of-control cleanup at Regrouping Step 1 (`Event.GuardTokenDiscarded`, §5.5)
— see §3.11.

`ConquestPointToken(ConquestPointTokenId id, PlanetId planet, int areaIndex)` (Brood War, BW10.12)
mirrors `GuardToken`, in its own sibling map `GameState.conquestPointTokens` (§8.1). Placed by
`Event.ConquestPointTokenPlaced` (§5.10), never removed. Its area provides 1 conquest point on top
of the printed value (`RegroupingQuery.conquestPointValue`) to whoever controls it — the id's owner
is bookkeeping only. See §3.16.

`sealed interface NavigationRoute extends Serializable` (`RouteId id()`):
```java
record NormalRoute(RouteId id, RouteEndpoint a, RouteEndpoint b)
record ZAxisRoute(RouteId id, RouteEndpoint majorEnd, RouteEndpoint minorEnd)
```

`sealed interface EventCardLocation extends Serializable` — where an Event card is:
| Variant | Components | Visibility |
|---|---|---|
| `DrawnUnread` | `(PlayerId player)` | Hidden from **everyone**, including the owner, until Step 8. |
| `Revealed` | `(PlayerId player)` | Visible to `player` only (the one asymmetric case). |
| `DrawnForImmediateExecution` | `(PlayerId player)` | (Gap-fix, GitHub issue #23) Visible to `player` only, same as `Revealed` — but drawn mid-resolution of Accelerated Progress rather than held ordinarily: never independently playable via `PlayEventCard`. The holder either executes it (`Command.ResolveDrawnEventCard`) or passes it up (`Command.DeclineEventCards`). |
| `SetAside` | `(PlayerId player)` | (BW14, Desperate Alliance) Visible to `player` only. Chosen in Setup, not played yet. |
| `InPlayArea` | `(PlayerId player)` | Public (kept card, `REGR-BG-150`). |
| `InCommonPlayArea` | `()` | Public, ownerless ("The End Draws Near"). |
| `Discarded` | `()` | Public. |

### 8.4 Combat state

```java
public record Skirmish(
        UnitId attackerUnit, UnitId defenderUnit, PSet<UnitId> supportingUnits,
        CardPlacement attackerCards, CardPlacement defenderCards,
        PSet<BattleSide> splashTriggeredBy, boolean cardsRevealed,
        PMap<BattleSide, Integer> revealedFinalHealth,
        PMap<BattleSide, Integer> revealedFinalAttack,
        PSet<BattleSide> eligibleReinforcements)
```
Held in `BattleFrame.skirmishes`, **addressed by index, no id of its own**. `supportingUnits` is one
flat set of both sides' supporting units (side inferred by controller) — unsplit-by-side because
Assist (M9.6, `KEY-BG-*`) can leave both sides supporting the same skirmish at once. Helper
`cardsOf(BattleSide)`. `splashTriggeredBy` (M9.7, `KEY-BG-150`/`220`): which sides destroyed — or
cloak-withdraw-attempted — at least one opposing unit during this skirmish's own Destroy Units
step; a genuine stored fact (a cloak-withdrawn victim leaves no other footprint
distinguishing "targeted" from "never targeted"), read once at end-of-Destroy-Units-step evaluation
and stale afterward. `cardsRevealed` (`BTL-BG-150`, D5 gap-fix, `docs/plans/refactor-skirmish-pipeline-plan.md`):
whether this skirmish's cards have flipped face-up, folded `true` by `Event.SkirmishCardsRevealed`/
`Event.CombatCardsFlipped` and never cleared once set. `PlayerView.withoutHiddenBattleCards` reads
it directly to decide whether to redact a skirmish's cards, rather than inferring "cards are
public" from `awaitingTargetChoice` being non-empty — that proxy under-revealed a skirmish that
flipped face-up and then parked on a different Step-7 barrier (a cloak withdrawal, an ability
pause). Helper `withCardsRevealed(boolean)`. A 6-arg constructor overload (the field's old
canonical position) defaults it `false` for every caller that only ever builds/updates a skirmish
before `SkirmishPipeline.Stage.REVEAL` runs.
`revealedFinalHealth` (BW11, Heroic Strategy, `BTL-BG-180`): each side's front-line final health as
revealed, folded verbatim from `Event.SkirmishCardsRevealed`'s two `SideResult.finalHealth` values;
empty before the reveal. Stored because a Collateral Damage check can resume in a later command, by
which point a destroyed front line can't be revalued. Public once cards are revealed, so
`PlayerView` carries it untouched. `revealedFinalAttack` (`BTL-BG-160`) is its counterpart, kept so a
unit destroyed in a later command still names the values that decided it. `eligibleReinforcements`
(`BTL-BG-110`): the sides whose reinforcement card passed its check at the reveal; it stays in effect
even if the unit it matched is gone. Helper `withRevealedValues(PMap, PMap, PSet)`; a 7-arg constructor
overload defaults all three empty.

```java
public record CardPlacement(
        Optional<CardId> standard, Optional<CardId> reinforcement, boolean standardFromDeck, boolean faceUp)
```
One side's Step 6 face-down cards. `standardFromDeck` marks a deck-played standard (committed — can't
be pulled back, blocks a reinforcement). A hand-played card's identity is redacted to its owner until
the `BTL-BG-150` reveal; a `standardFromDeck` card is redacted from **every** viewer, including its
own drawer — `BTL-BG-080`'s deck-play is a blind draw ("face-down, unseen") the drawer never saw
either, unlike a card he knowingly chose from hand. `faceUp` (post-M11.6 gap-fix) is whether this
side must place face-up in this skirmish (Advanced Reconnaissance's whole-battle grant, or
Parasite's own per-skirmish one) — a genuine persisted fact (not recomputable from state alone once
a battle has moved on), carried through redaction untouched for every viewer: unlike the card
identity, face-up-ness is never itself a hidden fact. A 3-arg constructor overload defaults it to
`false`, the ordinary/ not-forced-face-up shape almost every `CardPlacement` is.

```java
public sealed interface TriggeredSplash extends Serializable {
    BattleSide side();
    record CardTriggered(BattleSide side, CardId card, PlayerId owner, int skirmishIndex) implements TriggeredSplash;
    record ExtraCasualty(BattleSide side) implements TriggeredSplash;
}
```
One splash-damage casualty obligation (M9.7, `KEY-BG-140`/`170`), held in `BattleFrame.
triggeredSplash` from the moment it triggers (some skirmish, Step 7) until `BTL-BG-240` resolves it
at Step 8. `side` is always the side whose own ability is responsible; `KEY-BG-190`'s "affected
opponent" is derived as the opposing side, never stored redundantly. `CardTriggered.card` is looked
up fresh against the catalog at resolution time (its own restriction/icon data and `KEY-BG-210`'s
discard-vs.-Technology-deck fate), and goes back to `owner`, the original owner for a mind-controlled
unit's card; `ExtraCasualty` is Nuke's own unrestricted, cardless casualty
obligation (two scheduled per trigger) — entries are otherwise resolved identically, one casualty
at a time, regardless of variant.

```java
public record TriggeredCollateralDamage(int skirmishIndex, BattleSide side) implements Serializable;
```
One triggered Collateral Damage grant (Brood War, `KEY-BW-240`), held in `BattleFrame.
triggeredCollateralDamage` from the skirmish that triggered it until it is settled at the end of the
Resolve Skirmishes step. `side` is the front line's own side, whose controller chooses. One front line
holding two grants records two equal entries.

`UnitLossCause` — why a unit was destroyed (`UnitDestroyed.cause`, `BattleFrame.losses`), a sealed
interface with an `@kind` per variant:

| Variant | Fields | Meaning |
|---|---|---|
| `SkirmishHit` | `(int skirmishIndex, UnitId by, int attack, int health, Optional<UnitId> insteadOf)` | `by`, the opposing front-line unit, had final `attack` ≥ the victim's side's final `health`. `insteadOf` names the front-line unit `by` couldn't attack when a supporting unit died in its place (`GVF-BG-040`). Also the cause when a cloaked unit isn't withdrawn. |
| `SplashDamage` | `(PlayerId by, Optional<CardId> card)` | Splash damage of `by`'s `card`; empty for Nuke's extra casualties. |
| `CardEffect` | `(PlayerId by, Optional<CardId> card, Optional<UnitId> unit)` | The text of `by`'s Combat or Technology `card`, else what is printed for the hero or unit `unit`, else (both empty) another card (Ultimate Sacrifice) or scenario rule in play. `by` is the victim's own controller when it cost him the unit (Scourge, Sacrifice, Consume). |
| `CouldNotLeave` | `(Obstacle obstacle)` | The unit had to leave its area and couldn't (`BTL-BG-310`): `NO_AREA`, `AREA_FULL` or `AREA_RESTRICTED` (ground-only/flying-only, `UNIT-BW-015`). |
| `OverUnitLimit` | `()` | One unit too many for the area once the battle was won (`BTL-BG-260`). |
| `GivenUp` | `(boolean forNewUnits)` | Its owner's own choice (`UNIT-BG-070`), or given up for units he gains (`UNIT-BG-090`, a unit whose cost is another unit). |

### 8.5 Enums

| Enum | Constants |
|---|---|
| `OrderType` | `BUILD`, `MOBILIZE`, `RESEARCH`, `STAR` (BW1 schema; Decision D13 — Mengsk's own Brood War Star order, execution-time-typed, no behavior until BW5) |
| `BuildStep` | `UNITS`, `UPGRADES`, `BASE` |
| `ResearchStep` | `COMBAT_CARDS`, `TECHNOLOGY` |
| `TechnologyDestination` | `COMBAT_DECK`, `PLAY_AREA` |
| `BattleStep` | `PLACE_ORDER_TOKEN`, `START_OF_BATTLE_ABILITIES`, `DRAW_COMBAT_CARDS`, `ESTABLISH_SKIRMISHES`, `ASSIGN_SUPPORT`, `PLACE_COMBAT_CARDS`, `RESOLVE_SKIRMISHES`, `RESOLVE_SPLASH_DAMAGE`, `RESOLVE_RETREATS` |
| `BattleSide` | `ATTACKER`, `DEFENDER` |
| `BattleOutcome` | `ATTACKER_WINS`, `DEFENDER_WINS_BY_SURVIVAL`, `MUTUAL_DESTRUCTION`, `BOTH_SURVIVE`, `ATTACKER_WINS_BY_DEFENDER_ASSIST` |
| `RegroupingStep` | `DESTROY_BASES_AND_TRANSPORTS`, `LOSE_RESOURCE_CARDS`, `GAIN_RESOURCE_CARDS`, `RETRIEVE_WORKERS`, `CHOOSE_LEADERSHIP_CARDS` (BW3, `REGR-BW-107` — Brood War only, skipped once already chosen for the reached stage), `GAIN_CONQUEST_POINTS`, `CHECK_NORMAL_VICTORY`, `CHECK_SPECIAL_VICTORY`, `PLAY_EVENT_CARDS`, `DISCARD_COMBAT_CARDS`, `PASS_FIRST_PLAYER_TOKEN` |
| `SetupStep` | `DETERMINE_FIRST_PLAYER`, `CHOOSE_FACTIONS`, `ASSEMBLE_EVENT_DECK`, `CHOOSE_STAGE_I_LEADERSHIP_CARDS` (BW3, `SET-BW-075` — Brood War only, between `ASSEMBLE_EVENT_DECK` and `DRAW_PLANETS`), `DRAW_PLANETS`, `PLACE_PLANETS_ROUND_1`, `PLACE_PLANETS_ROUND_2`, `PLACE_PLANETS_ROUND_3` (`VAR-BW-185`, only in a Larger Galaxy), `PLACE_Z_AXIS_ROUTES`, `PLACE_STARTING_FORCES`, `SPLIT_DECKS`, `DRAW_STARTING_HANDS`, `CHOOSE_SCENARIO_EVENT_CARDS` (BW14, Desperate Alliance only) |
| `VictoryKind` | `NORMAL`, `SPECIAL`, `END_GAME`, `ELIMINATION`, `SCENARIO` (the bare tag; `VictoryResolution.kind()` projects it — see §8.7) |
| `Tiebreaker` | `CONQUEST_POINTS`, `TOTAL_RESOURCES`, `AREAS_CONTROLLED`, `BASES_IN_PLAY`, `WORKERS` (`WIN-BG-030`'s chain, in order) |
| `BuildingType` | `FIRST`, `SECOND`, `THIRD` |
| `ModuleType` | `SUPPLY`, `RESEARCH_AND_DEVELOPMENT`, `AIR_SUPPORT`, `DEFENSIVE`, `ASSIST`, `OFFENSIVE` (`MOD-BW-110`…`140`; `DEFENSIVE`'s own effect landed BW7.1, `ASSIST`'s BW7.2, `OFFENSIVE`'s BW7.3 — all three command/query-gated, none folded into `abilities`) |
| `CombatCardSlot` | `STANDARD`, `REINFORCEMENT` |
| `Depletion` | `NONE`, `PARTIALLY_DEPLETED`, `FULLY_DEPLETED` |
| `Variant` | `GALACTIC_CONQUEST`, `TEAM_PLAY`, `RANDOMIZED_FACTIONS`, `DISPOSABLE_SPECIAL_ORDERS`, `MORE_STARTING_PLANET_TOKENS`, `LARGER_GALAXY`, `NO_LEADERSHIP_CARDS`, `SURVIVAL`, `QUEST_FOR_URAJ_AND_KHALIS`, `EYE_OF_THE_STORM`, `DESPERATE_ALLIANCE`, `TRUMP_CARD`, `UNDO`, `AI_FACTIONS_LAST`, `TEAMS_CHOOSE_FACTIONS`, `FASTER_SURVIVAL` |
| `ScenarioItem` | `URAJ_CRYSTAL`, `KHALIS_CRYSTAL`, `PSI_EMITTER` |
| `ScenarioGoal` | `BOTH_CRYSTALS_HOME`, `BOTH_HEROES_DESTROYED`, `CONQUEST_POINTS`, `OVERMIND_REACHED`, `RAYNOR_DEFEATED`, `DYLAR_IV_FALLEN`, `ZERG_BASES_DESTROYED`, `END_DRAWS_NEAR`, `ROUNDS_SURVIVED` |

`Ruleset` pairs the BG/BW toggle with a set of `Variant`s (encoded on the wire as
`{"broodWar":<bool>,"variants":[...]}`).

### 8.6 Identifiers

All are `record ... implements Serializable`, opaque keys. Ownership/type is baked in where noted (so
entities need not store separate owner/type fields).

| Id | Declaration | Notes |
|---|---|---|
| `PlayerId` | `(String leader)` | A player = the leader they play, e.g. `"kerrigan"`. |
| `PlanetId` | `(String name)` | Printed planet name, e.g. `"char"`. |
| `UnitId` | `(PlayerId owner, UnitDefId type, int index)` | Owner (permanent, mint-time fact) + catalog type + disambiguating index, scoped per-owner-and-type. |
| `OrderId` | `(PlayerId owner, OrderType type, boolean special, int index)` | Owner/type/special are part of identity. |
| `BaseId` | `(PlayerId owner, int index)` | |
| `InstallationId` | `(PlayerId owner, InstallationDefId type, int index)` | (Brood War, BW4.1) Mirrors `UnitId`, not `BaseId`: `INST-BW-040` names four distinct installation types, and a player can hold more than one type at once, so `type` is tracked per token. |
| `GuardTokenId` | `(PlayerId owner, int index)` | (Brood War, BW6) Mirrors `BaseId`: only one kind of guard token exists, unlike `InstallationId`'s extra `type` dimension. The printed physical supply (`Catalog.guardTokenComponentLimit`, 12) is a single shared pool across every player, not a per-owner count. |
| `ConquestPointTokenId` | `(PlayerId owner, int index)` | (Brood War, BW10.12) Mirrors `GuardTokenId`. `owner` is the player whose Tactical Mastery placed it; the token itself is owner-neutral once on the board. |
| `TransportId` | `(PlayerId owner, int index)` | |
| `RouteId` | `(int index)` | Neutral (no owner). |
| `CardId` | `(int index)` | Combat/Technology card; direct catalog key. |
| `EventCardId` | `(int index)` | Neutral shared deck. |
| `ResourceCardId` | *sealed* | `AreaResourceCardId(PlanetId planet, int areaIndex)` \| `PermanentResourceId(PlayerId owner, int index)`. |
| `LeadershipCardId` | `(Faction faction, Stage stage, int index)` | (Brood War, BW3) Per-faction, never randomized — `index` names a printed position within that faction's own stage list, the same "physical copy" role `CardId` plays for Combat/Technology cards. |

> **Wire note:** single-scalar ids serialize as the **bare scalar** (`PlayerId("raynor")` → `"raynor"`,
> `CardId(47)` → `47`); composite ids serialize as objects; sealed ids get a `@kind` tag. See the
> [server codec](../../server/docs/api-reference.md#3-serialization--wire-format).

### 8.7 Victory resolution

```java
public sealed interface VictoryResolution extends Serializable {
    VictoryKind kind();                       // projection, not a component — absent from the wire manifest
    record Normal(PMap<PlayerId,Integer> thresholds, PSet<PlayerId> crossers, Tiebreak tiebreak);
    record Special(PSet<PlayerId> qualifiers, Tiebreak tiebreak);
    record EndGame(int endDrawsNearCards, boolean aldarisOverride, Optional<Tiebreak> tiebreak);
    record Elimination(PlayerId survivor);
    record Scenario(ScenarioGoal goal);
}

public record Tiebreak(Optional<Tiebreaker> decidedBy, PMap<PlayerId,VictoryStandings> standings)
public record VictoryStandings(int conquestPoints, int totalResources,
                               int areasControlled, int basesInPlay, int workers)
```

Why the game ended, carried on `Event.GameEnded` and installed verbatim onto `Frame.GameOverFrame`
(`WIN-BG-010`). One variant per ending, so no field is ever vacuous: an Elimination Victory has no
tiebreak chain (`WIN-BG-080`), an End-game Victory has no player-side trigger, and `WIN-BG-120`'s
Aldaris override skips the chain outright.

- **`Normal`** (`WIN-BG-020`) — `crossers` is who reached his own threshold; `thresholds` gives each
  candidate's number (15, or 20 while Aldaris is in play, `WIN-BG-110`). `crossers` is **not**
  necessarily a superset of `winners`: `WIN-BG-020`'s "the player with the most conquest points
  wins" resolves over every non-eliminated player, so a player below his own raised threshold can
  out-point one who crossed his.
- **`Special`** (`WIN-BG-040`) — `qualifiers` is everyone who achieved his own objective in the same
  check; `WIN-BG-050`'s tiebreak among them is `tiebreak`. Which objective each met is not repeated
  here — resolve it from the player's faction via `Catalog.specialVictoryObjectives` (§9.2).
- **`EndGame`** (`WIN-BG-070`) — `endDrawsNearCards` is the common-play-area count that tripped it.
  `tiebreak` is empty **exactly when** `aldarisOverride` is `true` (`WIN-BG-120`).
- **`Elimination`** (`WIN-BG-080`) — `survivor` restates the singleton `winners` so the variant reads
  on its own terms.
- **`Scenario`** (`SCEN-BW-030`) — `goal` is what the winners' scenario asked of them (§3.21). No
  tiebreak.

`Tiebreak` (`WIN-BG-030`) records how the candidate pool narrowed. `standings` is keyed by the pool
the chain actually ran over — every non-eliminated player for `Normal`/`EndGame` (`WIN-BG-100`), the
qualifier set alone for `Special` — and all five metrics are filled for every candidate even when the
chain exits on the first rung, because `totalResources` and `areasControlled` are **not derivable by
a client** without re-running engine logic over the catalog. `decidedBy` names the rung that first
left exactly one candidate, and is empty in two cases told apart by the winner count:

| `decidedBy` | `winners.size()` | Meaning |
|---|---|---|
| present | 1 | that rung narrowed the pool to one |
| empty | 1 | the pool held a single candidate; no rung ever ran |
| empty | > 1 | tied through all five rungs — `WIN-BG-030`'s shared victory |

Nothing here is redacted: conquest points, Resource-card ownership, area control, bases and workers
are all public, so `RedactedEvent.GameEnded` is an identity mapping of the event.

---

## 9. Catalog — static game data

`record engine.catalog.Catalog` — the game's static, owner-neutral, **printed** definitions (units,
cards, planets, factions, costs). It is a plain data value constructed once and handed to the
`Engine`; the same instance is what `CatalogExporter` serializes, so exported reference data can
never drift from what the rules resolve against. State references it by id; no game state lives here.
A client typically fetches it **once** as JSON ([server `GET /api/catalog`](../../server/docs/api-reference.md#1-endpoint-table))
and uses it to render names, costs, icons, and limits.

### 9.1 `Catalog` root (21 components, declaration order)

**Changed by BW1** (docs/brood-war-plan.md §3 Decision D2b): the seven old per-faction/per-race
fields `normalOrderTokenCounts`/`specialOrderTokenCounts`/`combatCardHandLimit`/`startingUnits`/
`startingWorkers`/`startingTransports`/`moduleSpaceLimit` are gone, consolidated into
`factionSheets`/`broodWarFactionSheets` (two `FactionSheetDef` maps — one per `Ruleset`, since
`engine.catalog` may not depend on `engine.rules.RuleSource`); `engine.query.FactionSheetQuery`
resolves which map a call site reads. `broodWarUnitOverlays` and `installations` are new.
`engine.query.UnitDefQuery.of(catalog, broodWar, id)` (BW8.2) is the same one-place-branches-on-
`Ruleset.broodWar()` shape for `units`/`broodWarUnitOverlays`. BW9.17 swept every
`catalog.units().get(...)` read in the engine: each now either reads through `UnitDefQuery.of`
(a `cost`/`supportValue` read — the only two fields Protoss Archon's overlay entry changes) or is
a plain read with a comment recording why the base entry is correct there (every other field
never differs between a unit's base and overlay entry). `engine.rules.CombatValueRules
.finalValues` resolves the overlay inline instead of calling `UnitDefQuery.of`, since `rules`
cannot depend on `query` (§9's own dependency direction) — see its own Javadoc.

| # | Component | Type | Holds |
|---|---|---|---|
| 1 | `cards` | `Map<CardId, CardDef>` | Every Combat/Technology card design, each now carrying a printed `ComponentAvailability`. |
| 2 | `units` | `Map<UnitDefId, UnitDef>` | Every printed unit type (25 base-game + 8 Brood War), incl. combat stats, the Assist keyword (`KEY-BG-080`), and (Brood War) the printed Cloaking trait (`KEY-BW-250`) and Zerg Infested Terran's own printed Sacrifice trait (`KEY-BW-280`, BW8.2) via `Ability.Innate`. |
| 3 | `planets` | `Map<PlanetDefId, PlanetDef>` | Each planet's printed layout (12 base-game + 6 Brood War), now via `areas: List<AreaDef>`. |
| 4 | `buildings` | `Map<BuildingDefId, BuildingDef>` | Each race's building at each level, `unlocksUnits` now a list (Finding F3, `BLG-BW-095`). |
| 5 | `workers` | `Map<Race, WorkerDef>` | Per-race worker facts. |
| 6 | `transports` | `Map<Race, TransportDef>` | Per-race transport facts. |
| 7 | `bases` | `Map<Race, BaseDef>` | Per-race base facts. |
| 8 | `modules` | `Map<ModuleDefId, ModuleDef>` | Per-(race, module-type); not every pair exists (Zerg have no Supply). `ModuleDef` now carries `ComponentAvailability` (BW7.1) — Brood War's `DEFENSIVE`/`ASSIST`/`OFFENSIVE` types are `BROOD_WAR_ONLY`; the Defensive module's own effect (`MOD-BW-120`, BW7.1) is command-gated, the Assist module's (`MOD-BW-130`, BW7.2) and the Offensive module's (`MOD-BW-140`, BW7.3) are both query-gated — none folded into `abilities`. |
| 9 | `resourceCards` | `Map<ResourceCardId.AreaResourceCardId, ResourceCardDef>` | Planet+area Resource card defs, now including the 6 Brood War planets' own areas (`SET-BW-009`). |
| 10 | `permanentResources` | `PVector<ResourceCardDef>` | The 2 per-player permanent resources (index-aligned to `PermanentResourceId.index`). |
| 11 | `eventCards` | `Map<EventCardId, EventCardDef>` | Every Event card: the 70 base-game designs (ids 1–70, `availability` `BOTH`) plus the 7 Brood War designs (ids 71–77, `BROOD_WAR_ONLY`, `SET-BW-009`). |
| 12 | `ordersPerRound` | `int` | Orders each player places per round (= 4). |
| 13 | `factionCardPool` | `Map<Faction, PVector<CardId>>` | Each faction's full Combat+Technology pool. |
| 14 | `eventDeckRemovalCounts` | `Map<Integer, Integer>` | Player-count → cards removed from each of Stage I/II (`SET-BG-060`, base game). |
| 15 | `specialVictoryObjectives` | `Map<Faction, SpecialVictoryObjective>` | Each of the 5 non-Aldaris factions' printed Special Victory objective (`WIN-BG-040`). No entry for `ALDARIS` — his own Faction Sheet text is entirely `WIN-BG-110`/`WIN-BG-120`'s already-enforced threshold/End-game-Victory exceptions, not a Step 7 objective of his own. |
| 16 | `factionSheets` | `Map<Faction, FactionSheetDef>` | Each faction's base-game Faction Sheet — order token counts, hand limit, starting roster, module-space cap. |
| 17 | `broodWarFactionSheets` | `Map<Faction, FactionSheetDef>` | Each faction's Brood War Faction Sheet (`SET-BW-008`) — replaces the core sheet wholesale, not a per-field overlay; `startingUnits`/`startingWorkers`/`startingTransports` are structurally empty/zero here (they move onto the player's Stage I Leadership card, not built until BW3). |
| 18 | `broodWarUnitOverlays` | `Map<UnitDefId, UnitDef>` | The unit types Brood War re-stats wholesale under a Brood War ruleset: Protoss Archon (support 2→1, cost 0/1→0/2 gas) and, since BW8.2, Zerg Scourge (cost 0/1→0/2 gas, gains a flying attack and `Ability.Sacrifice`, `KEY-BW-280`). |
| 19 | `installations` | `Map<InstallationDefId, InstallationDef>` | The installation component library (`INST-BW-010`…`050`) — the Infested Command Center (2 per Zerg faction, BW1; as of BW9.15 its own `unlocksUnits` names Infested Terran) plus, as of BW4.4, The Overmind and Warp Gate (1 each, one-per-card by construction, empty `unlocksUnits`), plus, as of BW10.9, the Cerebrate (1, same shape). |
| 20 | `leadershipCards` | `Map<LeadershipCardId, LeadershipCardDef>` | (BW3) All 42 real cards (6 factions × 3 Stage I + 2 Stage II + 2 Stage III) — every card's printed data is transcribed regardless of whether its mechanic is authored yet; `LeadershipCardDef.effects` is the one field left empty until it is (`engine.query.LeadershipCardOfferingQuery.isOffered` is the read-time gate `Command.ChooseLeadershipCard` checks). That gate also decides whether a stage's roster opens at all: no Stage III card is authored yet, so the Stage III choice is skipped rather than opened (see `Event.LeadershipChoiceOpened`). |
| 21 | `guardTokenComponentLimit` | `int` | (BW6) The printed physical supply of 12 guard tokens, shared across every player — the same "genuinely separate ruleset-scoped scalar" role `ordersPerRound` already plays. |
| 22 | `broodWarEventDeckRemovalCounts` | `Map<Integer, Integer>` | (BW11) `SET-BW-065`'s player-count → cards removed from each of Stage I/II, used instead of `eventDeckRemovalCounts` under Brood War (2→19, 3→15, 4→11, 5→7, 6→3). |

### 9.2 Definition types

```java
public record UnitDef(
        UnitDefId id, Race race, String printedName, Cost cost, int componentCount,
        UnitType type,               // GROUND | FLYING
        boolean canTargetGround,     // what it can attack (not its own type)
        boolean canTargetFlying,
        boolean assist,               // KEY-BG-080, printed on the Faction Sheet
        int supportValue,
        PVector<Ability.Innate> abilities,  // printed unit-intrinsic traits, e.g. KEY-BG-040
                                             // Detector on Science Vessel, KEY-BW-250 Cloaking on
                                             // Lurker/Dark Templar, KEY-BW-280 Sacrifice on Infested
                                             // Terran — see "Combat abilities" below
        ComponentAvailability availability) // BW1: BOTH for every base-game unit, BROOD_WAR_ONLY
                                             // for the 8 Brood War additions
```

`abilities` (gap-fix; BW1 adds Cloaking, BW8.2 adds Sacrifice) is the unit's own printed,
unconditional `Ability.Innate` traits — empty for every base-game unit except Terran's Science
Vessel (`KEY-BG-040` Detector) and, under Brood War, Zerg Lurker/Protoss Dark Templar (`KEY-BW-250`
Cloaking, via the same `Ability.GrantsCloaking` record now also marked `Innate`) and Zerg Infested
Terran (`KEY-BW-280` Sacrifice, `Ability.Sacrifice`, also `Innate`). Zerg Scourge's own Sacrifice
trait instead lives on its `Catalog.broodWarUnitOverlays()` entry (§9.1's `broodWarUnitOverlays`
row) rather than here, since every other unit gaining an `Innate` trait does so on its one and only
`units()` entry. See "Combat abilities" below for `Ability.Innate` itself. `availability` is BW1's
own `ComponentAvailability` marker (§9.2 below).

`sealed interface CardDef` — `CardId id(); String printedName(); String cardText(); ComponentAvailability availability();`:
- `sealed interface CardDef.CombatCard` adds `UnitIconSet matchingUnits()`:
  - `record Standard(CardId id, String printedName, int majorAttack, int majorHealth, int minorAttack, int minorHealth, UnitIconSet matchingUnits, String cardText, PVector<Ability> abilities, ComponentAvailability availability)`
  - `record Reinforcement(CardId id, String printedName, UnitIconSet matchingUnits, boolean matchesSupportUnits, String cardText, PVector<Ability> abilities, ComponentAvailability availability)` — no base values (blank columns are structurally unrepresentable).
- `record CardDef.TechnologyCard(CardId id, String printedName, String techName, Cost cost, TechnologyOutcome outcome, String cardText, ComponentAvailability availability)`

`abilities` (M9.2) is the card's typed printed ability list — `BTL-BG-160` term (2)/(3) for a
Standard/Reinforcement card respectively — empty for any card whose printed text carries no
combat-relevant effect. See "Combat abilities (M9)" below. `availability` (BW1, `SET-BW-006`) is
`BOTH` for a card Brood War doesn't touch, `BASE_ONLY` for a core card Brood War's own revision
list removes — it stays a real, exported catalog entry regardless (`Catalog` never shrinks per
`Ruleset`) — `BROOD_WAR_ONLY` for a Brood War replacement/addition. As of BW1 only three
Brood-War-only `TechnologyCard`s exist (Finding F4's tech-required-unit unlock carriers, below);
the full 19 Combat + 35 Technology Brood War card library is authored at BW9.

`sealed interface TechnologyOutcome`:
- `record JoinsCombatDeckAsStandard(int majorAttack, int majorHealth, int minorAttack, int minorHealth, UnitIconSet matchingUnits, PVector<Ability> abilities)`
- `record JoinsCombatDeckAsReinforcement(UnitIconSet matchingUnits, boolean matchesSupportUnits, PVector<Ability> abilities)`
- `record PermanentPlayAreaEffect(PVector<Ability> abilities, PVector<TechRequiredUnitUnlock> unlock)` — a play-area technology's own abilities apply for as long as it's owned (every relevant battle/Mobilize order), not just one skirmish (M9.5). `unlock` (M10.1; pluralized from `Optional` at BW1, Finding F4 — two Brood War replacement cards unlock *two* units off one purchase) is present on Summon Archon / Guardian Aspect and Brood War's own Lurker Aspect / Guardian And Devourer Aspect / Summon Archon and Dark Archon: `record TechRequiredUnitUnlock(UnitDefId unit, Cost cost, UnitDefId destroys, int destroyCount)` — the tech-required unit made buildable, its extra `Cost`, and the `destroyCount` friendly units of type `destroys` a `BuildUnit` must additionally destroy (`BLG-BG-070`/`090`). `PVector` is natively `Serializable`, so (unlike the `Optional` shape this replaces) no serial-proxy indirection is needed.

**Combat abilities (M9).** `sealed interface engine.catalog.Ability extends Serializable` — the
typed vocabulary every `abilities` list above draws from, dispatched by `engine.effect.HookRegistry`
to the hook point (`engine.effect.HookPoint`) it fires at: `Gain` (attack/health bonus, gated by
`GainCondition`), `Cancel`, `Scourge`, `SpawnBroodling`, `GrantsCloaking`/`GrantsDetector` (and their
conditional variants `GrantsCloakingIfSupportingUnitPresent`/`GrantsDetectorIfUnitPresent`/
`GrantsDetectorIfOwnBaseInArea` — the last is Air Support's Cloaking Detector, `MOD-BG-040`, M10.3,
the only variant a `ModuleDef` rather than a `CardDef`/`TechnologyOutcome` carries),
`StripsOpposingCapability`/`StripsGroundCapabilityExcept`, `NullifiesOpposingSupport`,
`SetsBothAttackToZero`, `SetsOpposingAttackToZeroIfUnsupported` (BW9.7, `Optic Flare` — unlike
`SetsBothAttackToZero`'s symmetric, unconditional grant, this one-sided variant zeroes only the
*opposing* side's final attack, gated on that side lacking a supporting unit in the skirmish;
resolved at `ValuePipeline`'s same Stage 4 absolute-override step), `ReturnsToTechnologyDeck`, `GrantsBattleWideDetectorForCost`/
`GrantsBattleWideDetectorForCardReturn`, `DestroyForCombatCards`, `Splash`,
`NukeExtraCasualties`, `RecallsOneUnit`, `GrantsBattleWideBonus`/`ForcesOpponentCardsFirstFaceUp`/
`CancelsBattleBeforeCombatCardsDrawn` (M11.1 — the 4 battle-modifier Event cards' own printed
start-of-battle abilities, carried on `EventCardDef.abilities` rather than a `CardDef`/
`TechnologyOutcome`), `Sacrifice` (BW8.2, `KEY-BW-280` — a front-line unit self-destructs at end of
Destroy Units regardless of the opponent's final attack, unless unable to target the opposing
front-line unit; no secondary "opposing flying unit also destroyed" clause, unlike `Scourge`),
`GrantsCollateralDamage` (BW8.3, `KEY-BW-240` — a card-granted-only ability, never `Ability.Innate`:
if the card-playing side's own front-line unit isn't destroyed during Resolve Skirmishes, its owner
chooses one of `engine.command.CollateralDamageChoice`'s three variants once every skirmish of the
battle has resolved (timing gap-fix, `docs/reference/Ambiguous_rules_HQ_revised.pdf`); resolved by
`SkirmishResolutionDecider.decideChooseCollateralDamageTarget` via `Command.
ChooseCollateralDamageTarget`. BW9.4, F6 added a `PVector<GainCondition> conditions` field —
empty for every printed carrier before *Improved Flyer attack* (`Siege Mode`, `Increased Reaver
Capacity` keep their old fieldless-constructor call sites unchanged) — gated by the same
`ValuePipeline.conditionsHold` evaluator `Splash`'s own `conditions` already use, checked
when the trigger is recorded; front-line survival and candidate existence are re-checked when the
choice falls due), `MindControlsOpponentFrontLine` (BW8.4, `KEY-BW-260` — also
card-granted-only, never `Ability.Innate`: at end of Destroy Units, steals the opposing front-line
unit via `Event.UnitMindControlled`, unless it was already destroyed this same call, the ability
owner already controls `ComponentLimitQuery.MIND_CONTROL_TOKEN_LIMIT` mind-controlled units, or the
target is a hero — no player choice, so it resolves inline like `Sacrifice`/`Scourge` rather than
pausing), `GrantsRecharge` (BW8.5, `KEY-BW-270` — play-area-only, never `Ability.Innate`: while
owned, a discarded Combat card in the matching `cardType` slot *may* return to hand instead of the
discard pile, at most once per Action Phase. Unlike every other new BW8 keyword, the printed "may"
is a genuine player choice, not automatic — `engine.query.BattleQuery.activeRechargeGrant` finds
the active, not-yet-depleted grant, but `SkirmishPipeline`'s `RECHARGE` stage
*pauses* with `Event.RechargeChoiceAwaited` rather than applying it: recharging this card forecloses
recharging a possibly more valuable one discarded later the same phase, so the choice is resolved by
`Command.UseRecharge`/`DeclineRecharge`, mirroring `WithdrawCloakedUnit`/`DeclineCloakWithdrawal`'s
own accept/decline shape), `ForcesOpponentToDestroyMatchingUnit` (BW8.6, F13; `timing`/`scope`
fields added BW9.9, D4 — card-granted only, never `Ability.Innate`: at `timing:
engine.catalog.AbilityTiming` (`START_OF_BATTLE`/`ON_CARDS_REVEALED`/`END_OF_DESTROY_UNITS`), this
ability's own opponent must choose and destroy one of his own units matching `predicate`, drawn
from `scope: engine.catalog.CandidateScope` (`BATTLE` — `engine.query.BattleQuery
.unitsInContestedArea`, the whole battle — or `SKIRMISH` — just this skirmish's own front-line/
supporting pool). `engine.effect.HookRegistry.pointOf` reads `timing` via a nested `switch` rather
than returning a constant, the one `Ability` variant that needs to (`AbilityTiming`, not a direct
`HookPoint` field, since `catalog` depends on nothing). Mirrors Spawn Broodling/Collateral Damage's
own pause-and-`Command`-resolve shape either way — `END_OF_DESTROY_UNITS`/`START_OF_BATTLE` resolve
via `SkirmishResolutionDecider.decideChooseForcedDestroyTarget`/`BattleAbilityDecider
.decideChooseStartOfBattleForcedDestroyTarget` respectively (`Command.ChooseForcedDestroyTarget`/
`ChooseStartOfBattleForcedDestroyTarget`); `ON_CARDS_REVEALED` pauses after `Event
.CombatCardsFlipped` (cards shown) but *before* `Event.SkirmishCardsRevealed`'s own value
computation, via a new post-reveal/pre-value check in `decideResolveSkirmish`/
`fulfillCancelReplacement` — `BTL-BG-210`'s own default (no printed timing resolves during
sub-step (b), after the sub-step (a) reveal), which Feedback's own printed text falls under —
then resumes into the value computation once resolved. `predicate:
engine.catalog.UnitPredicate` (BW9.10, D2), a sealed interface of pure data, no behavior — `OfType
(type: UnitType)` (every unit of a printed type — Charon Boosters, BW10's Zeratul), `AssistUnit()`
(every unit with a printed `UnitDef.assist`, `RuleId.KEY_BG_080` — Feedback), `CostBelowUnitCount
(type: UnitType, countedUnit: UnitDefId)` (a unit of `type` whose printed cost, mineral + gas, is
strictly less than the ability owner's own live count of `countedUnit` in the battle — Leg
Enhancements). Resolved against a real unit by `engine.query.UnitPredicateQuery.matches`, the one
evaluator every forced-destroy candidate set reads — `CostBelowUnitCount` is the one variant that
needs full battle context, not just the candidate's own `UnitDef`, which is why the hierarchy
carries no `matches` method of its own the way `UnitIconSet` does. `requiredSide:
Optional<engine.state.BattleSide>`/`requiredOwnUnitPresent: UnitIconSet` (BW9.11) gate whether the
ability's own *owner* may use it at all — distinct from `predicate`, which gates only which of the
*opponent's* units are legal targets. Charon Boosters needs both (`requiredSide` =
`BattleSide.DEFENDER`, `requiredOwnUnitPresent` = a Goliath icon set); Leg Enhancements needs only
`requiredSide` (`BattleSide.ATTACKER`) — its own `CostBelowUnitCount` predicate already fizzles
with zero live Zealots, needing no separate presence gate. Both default to "always satisfied"
(`Optional.empty()`/`UnitIconSet.any()`) via a three-argument constructor overload for Feedback,
which prints neither restriction. Consulted only by `BattleAbilityDecider
.decideUseStartOfBattleAbility` (`AbilityTiming.START_OF_BATTLE`) — refused outright via
`Rejection.ForcedDestroyAbilityWrongBattleSide`/`ForcedDestroyAbilityRequiredUnitAbsent`,
consuming no `BTL-BG-030` slot, before any candidate is even computed), `IncreasesCombatCardHandLimit`
(BW8.6, F12 — play-area-only, never `Ability.Innate`: while owned, raises
`engine.query.EventCardTurnQuery.combatCardHandLimit` by `amount`, the same three future cards
`GrantsRecharge` names, Gamete Meiosis/Improved Reactors/Khaydarin Core — a Technology-card
analogue of the existing Strategy-card `EventCardEffect.IncreasesCombatCardHandLimit`, summed
alongside it), `GrantsAntiAircraftDefensesIfOwnBaseInArea` (BW9.8, `MOD-BG-050` — fieldless;
replaces the Air Support module's own previously-generic `Gain(1, 0, [OwnBaseInBattleArea,
OpposingFrontLineType(FLYING)])` so `SuppressesOpposingAntiAircraftDefenses` has a single,
unambiguous ability to name; resolved at `ValuePipeline.applyAdditiveBonuses` directly rather than
through the `GainCondition` machinery, the same "dedicated variant, condition baked into its own
identity" treatment `GrantsDetectorIfOwnBaseInArea` already gets), `SuppressesOpposingAntiAircraftDefenses`
(BW9.8, `GVF-BG-020`/`MOD-BG-050`, `Disruptive Web` — fieldless; suppresses every one of the
*opposing* side's own currently-active `GrantsAntiAircraftDefensesIfOwnBaseInArea` grants for that
skirmish, read at the same module-bonus site rather than as a `CombatValueRules.CapabilityOverrides`
entry, since it strips a specific granted ability rather than a unit's own printed capability),
`DrawsCombatCardsIfUnitPresent` (BW9.12, `BTL-BG-030`, Restoration — play-area-only, never
`Ability.Innate`: usable only with a unit matching `requiredUnitPresent: UnitIconSet` (a Medic)
anywhere in the contested area (`Rejection.RestorationRequiresUnitPresent` otherwise), draws
`cardsDrawn` Combat cards (`Event.CombatCardsDrawn`, reusing `BattleDecider.drawCombatCards`) with
no cost and no destruction — the printed "you may draw" optionality is ordinary
`Command.UseStartOfBattleAbility`/`PassStartOfBattleAbilities` choice, not a second field. Consulted
only by `BattleAbilityDecider.decideUseStartOfBattleAbility`, folding the draw locally before
`closeStartOfBattleTurn` so a defender's own bonus draw is never lost to Step 3's own draw reading a
stale pre-draw pile — the same shape `Command.UseConsume`'s own tail already established),
`IncreasesAttackerUnitLimitBonus` (BW9.13, `MOB-BG-090`, Pneumatic Carapace — play-area-only, never
`Ability.Innate`; `amount: int`): while owned, `MOB-BG-090`'s printed +2 attacker unit-limit
allowance reads as `amount` (3) instead — not summed, since the card's own text is "instead of 2".
The one play-area `Ability` variant in the catalog that is never consumed through a battle-time
`HookPoint`: classified at `HookPoint.MODIFIES_ATTACKER_UNIT_LIMIT` for `HookRegistry.pointOf`'s
exhaustiveness only, and read directly by `engine.query.ConstructionQuery
.attackerUnitLimitBonus(state, catalog, player)`, called from `MobilizeDecider
.decideDestination`'s own `MOB-BG-090` branch — the same "classified for exhaustiveness, queried
directly" treatment `IncreasesCombatCardHandLimit`'s `MODIFIES_COMBAT_CARD_HAND_LIMIT` already
gets), `BlocksOpposingMobilizeIntoOwnUnitAreas` (BW9.14, `KEY-BG-120`, Maelstrom — play-area-only,
never `Ability.Innate`; `requiredUnit: UnitDefId`): consumed outside any battle entirely, at
Mobilize-order-reveal time via Decision D12's reaction window rather than a `HookPoint` dispatch —
classified at the new `HookPoint.ORDER_REVEAL_REACTION` for `HookRegistry.pointOf`'s exhaustiveness
only, read directly by `ExecutionDecider.orderRevealReactionRoster` (roster enrollment) and
`MobilizeDecider.decideDestination` (the live per-move block against `Frame.ExecutionFrame
.maelstromBlockers`, since by the time a move is checked the card itself has already left play area
— see BW9.14's own status paragraph above for the full mechanism), `OffersEndOfBattleInstallationSwap`
(BW9.15, `INST-BW-050`, Infest Command Center — play-area-only, never `Ability.Innate`;
`requiredUnit: UnitDefId, targetBaseRace: Race, installation: InstallationDefId`): consumed at Step
9 close-out rather than through the ordinary value pipeline — classified at the new
`HookPoint.INSTALLATION_SWAP_OFFER` for `HookRegistry.pointOf`'s exhaustiveness only, read directly
by `BattleOutcomeDecider.concludeBattle`/`maybeOfferInstallationSwap` — see BW9.15's own status
paragraph above for the full mechanism), `ExtendsCombatCardMatching(UnitIconSet extra)` (BW10.3,
`HERO-BW-030`, Fenix — an extension to `BTL-BG-180`'s icon match, not a replacement: Fenix already
matches Dragoon cards by printed type, this grants High Templar cards on top) and
`UsesMajorCombatCardValues()` (BW10.3, `HERO-BW-030`, Sarah Kerrigan — always uses a standard
card's major values, standard cards only per D4; no fields): both data-only until BW10.4/BW10.6
wire them into `CombatValueRules`/`ValuePipeline`'s own `matchingUnits()`/`majorUsed` reads —
classified at the new `HookPoint.MODIFIES_COMBAT_CARD_MATCHING` for `HookRegistry.pointOf`'s
exhaustiveness only, the same "classified but queried directly" treatment as the two above, since
both abilities must be known *before* a side's active-ability list even exists. `OnDestructionDestroyEnemyOnPlanet()`
(BW10.5, `HERO-BW-030`, Gantrithor — no fields; "when this hero is destroyed, you may destroy 1
enemy unit, base, or installation on the same planet"): fires wherever a unit dies, in and out of
battle alike, so classified at the new `HookPoint.HERO_ON_DESTRUCTION` for `HookRegistry.pointOf`'s
exhaustiveness only and read directly by `engine.query.HeroRetaliationQuery` — see §3.13/§5.10.
`sealed interface GainCondition` (AND-combined, used by
both `Gain` and `Splash`): `OwnFrontLineIs`, `OpposingFrontLineType`, `OwnSupportingUnitPresent`,
`OwnBaseInBattleArea`, `OwnSupportingUnitIs`, `IsAttacker`, `OpposingFrontLineIs`,
`OpposingFrontLineRace`, `OpposingFrontLineIsNot` (the last three: EMP Shockwave's own "+3 attack
vs. an Archon unit or +1 attack vs. any other Protoss unit" — two `Gain`s, the second's
`OpposingFrontLineIsNot` excluding the unit the first already covers so the two don't both fire at
once), `HasSufficientStrength` (BW9.6, `BTL-BG-200` — fieldless; "own final attack ≥ opposing
final health", `Metabolic Boost`'s own corrected reading), and three for BW11's Heroic Strategy:
`OwnFrontLineIsAnyHero` (fieldless; the live front-line unit is any hero), `ExceedsOpposingHealthBy(int
margin)` (own revealed final health − opposing revealed final health ≥ `margin`; only the
end-of-Destroy-Units Collateral Damage check feeds it real values, so it never holds inside a
`Gain`/`Splash`), and `AnyOf(PVector<GainCondition> anyOf)` (the one OR node: holds if any
alternative holds). `enum SplashRestriction`:
`GROUND`/`FLYING`/`GROUND_OR_FLYING`. These are catalog-internal combat logic, not client-facing
commands, but they are part of the exported `Catalog` JSON (`CardDef`/`TechnologyOutcome`'s own
`abilities` fields) — see [§9.4](#94-json-export--catalogexporter).

`sealed interface Ability.Innate extends Ability` (gap-fix, Science Vessel's own printed Detector
trait) is a marker for the subset of `Ability` variants that can be attached directly to a
`UnitDef` (`UnitDef.abilities`, above) as a printed, owner-neutral, unconditional trait — the same
"component data next to a unit's combat stats" category `UnitDef.assist` is, but reusing the
`Ability`/`HookRegistry` machinery a card/module grant already flows through rather than a
dedicated boolean, since the trait already has (or fits) an existing `Ability` shape and
`HookPoint` consumer. `GrantsDetector` and, since BW1, `GrantsCloaking` (`KEY-BW-250`, Zerg Lurker/
Protoss Dark Templar) implement it. `engine.reduce.decider
.SkirmishResolutionDecider#activeAbilitiesFor` folds a present unit's own `abilities` into the same pooled,
`HookPoint`-classified list a card/module grant contributes to, so consumers like
`hasActiveDetector` need no unit-specific branch of their own. `Sacrifice` (BW8.2, `KEY-BW-280`)
implements it too — Zerg Infested Terran carries it directly; Zerg Scourge's own copy lives on its
`broodWarUnitOverlays()` entry instead, resolved by `engine.query.UnitDefQuery.of` at that same
pooling call site.

**Event-card effects (M11.2–M11.6).** `sealed interface engine.catalog.EventCardEffect extends
Serializable` — the typed vocabulary `EventCardDef.effects` draws from. The 8 Strategy designs'
own variants are each read directly at the exact existing rule/query call site they override — no
hook dispatch — per `docs/plans/m11-event-card-effects-plan.md`'s Decision 1:
`IncreasesCombatCardHandLimit(int amount)` (Aggressive Strategy, `REGR-BG-180`'s hand limit),
`GrantsBonusCombatCardDrawWhenStartingBattle(int amount)` / `GrantsBonusCombatCardDrawWhenBattledAgainst(int
amount)` (Aggressive/Defensive Strategy, Step 3's draw), `IncreasesEventCardsExecutedPerRegroupingPhase(int
amount)` (Versatile Strategy, `REGR-BG-140`'s "may execute one" cap), `OffersDrawTwoChooseOneFromDeck()`
(Adaptive Strategy, `Command.UseAdaptiveStrategy`), `OffersConquestPointForResourceCostAtRegroupingOpen(Cost
cost, int conquestPoints)` / `OffersEventCardDrawAtRegroupingOpen()` / `OffersCombatCardRecoveryAtRegroupingOpen(int
maxCards)` (Industrial/Progressive/Specialized Strategy, the new pre-Step-1 choice), and
`IgnoresResearchModuleCapForSpecialOrders()` (Unconventional Strategy, `SPO-BG-020`'s gate).
`engine.query.EventCardTurnQuery` exposes the read side: `activeStrategyCard`/`activeStrategyEffects`,
`combatCardHandLimit`, `eventCardExecutionLimit`, `bonusCombatCardDraw`.

The 5 M11.3 unit-gift designs' own variants are dispatched through `EventCardDecider
.decidePlayEventCard`'s own resolution step instead (§3.8.1), against `Command.PlayEventCard
.resolutions`: `GainUnits(PVector<UnitGiftOption> options)` (Scouting Party, Air Support,
Reinforcements, Flagship — the printed OR-list of `options`) and `GainUnitsOrTransports
(PVector<UnitGiftOption> unitOptions, int transportRouteCount)` (Invasion Preparation — the same
unit-branch shape as `GainUnits`, plus a transport branch sized `transportRouteCount`).
`UnitGiftOption(PVector<UnitGift> units)` (`engine.catalog`) bundles one printed OR-branch's own
unit type/count line(s) — `UnitGift(UnitDefId unit, int count)` — together, so a branch granting
more than one unit type (Reinforcements/Flagship's own two-unit branches) still lands atomically in
one chosen area.

The 7 M11.4 resource/transport/galaxy designs' own variants are dispatched the same way, against
`Command.PlayEventCard.resolutions` (§3.8.1): `DepleteAreas(int maxAreas, boolean optional)`
(Refinery Bombardement `(1, false)`, Refinery Sabotage `(2, true)`, Materials Shortage `(3, true)`),
`GrantsWorkersAndOptionallyUndepletesArea(int workers)` (Rich Vein), `RelocatesOrGrantsTransports(int
maxTransportsToRelocate, int grantedTransportCount)` (Emergency Rerouting), `DestroysTransportsOnChosenRoute()`
(Stellar Maelstrom), `SwapsZAxisRouteEndpoints()` (Navigation Error), and
`RelocatesUpToNUnitsToAnyPlanet(int maxUnits)` (Surprise Assault). Unlike the M9 `Ability` family,
none of these six reuse `engine.effect.HookRegistry` — each is a one-shot action resolved directly
in `EventCardDecider`, the same "command-shaped interactivity doesn't fit a value-pipeline modifier"
reasoning the unit-gift family already established.

The 4 M11.5 purchase designs' own variants are dispatched the same way, against `Command
.PlayEventCard.resolutions` (§3.8.1): `GrantsBuildingOrModule(boolean free)` (Base Construction
`false` — the standing `SPO-BG-060` one-resource discount; Brilliant Engineering `true` — entirely
free) and `GrantsTechnology(boolean free)` (Technological Advance `false`; Technological
Breakthrough `true`), exactly `GrantsBuildingOrModule`'s own free/discount shape, plus the printed
"add one purchased card directly to your hand" option carried on `EventCardResolution
.PurchaseTechnologyChoice.addOneToHand` rather than on the catalog data itself (both designs offer
it unconditionally). Both effects reuse every ordinary purchase's own legality check verbatim via
new package-private `BuildDecider.classifyBuildingPurchase`/`classifyModulePurchase`/
`ResearchDecider.classifyTechnologyPurchase` helpers (factored out of `decidePurchaseBuildingOrModule`/
`decidePurchaseTechnology` themselves) — a card-funded purchase is not exempt from race/level/module-space/
technology-deck-membership legality any more than an ordinary Build-/Research-order purchase is.

The 8 M11.6 designs split three ways. Three are markers only, never dispatched through
`resolveEffect` at all (executing them at Step 8 only ever places the card in your play area,
exactly the M11.1 `Ability`-family precedent — the actual effect is a separate command/trigger
entirely, §3.2/§3.3): `GrantsBonusOrderAtPlanningPhaseOpen()` (Preemptive Action, read by
`EventCardDecider.preemptiveActionRoster`), `GrantsBonusOrderAtPlanningPhaseClose()` (Unexpected
Action, `unexpectedActionRoster`), and `AllowsWorkersRecalledBeforeOrderExecution()` (Double Time,
`Command.UseDoubleTime`'s own legality check). BW11's `DefersOwnLeadershipChoiceUntilOthersReveal()`
(Subtle Planning, `Command.UseSubtlePlanning`) is a fourth marker of the same kind. The other five *are* dispatched through
`resolveEffect`/`Command.PlayEventCard.resolutions` (§3.8.1), three of them recursing into the new
shared `EventCardDecider.resolveCard` reentrant helper: `DiscardsOpponentsEventCard()` (Saboteur —
`EventCardResolution.ChooseOpponentsEventCardChoice`), `StealsAndExecutesOpponentsEventCard()`
(Informant — same resolution shape, then `resolveCard`s the target under the acting player),
`DrawsAndExecutesTopEventCard()` (Accelerated Progress — draws `state.eventDeck()`'s top card via
`Event.EventCardDrawnForImmediateExecution` and stops there, deliberately *not* recursing into
`resolveCard` the way the other two do — see the M11.6 section's own gap-fix note above for why;
`Command.ResolveDrawnEventCard` is what finally `resolveCard`s it), `GrantsConquestPointAndReshufflesIntoDeck(int
conquestPoints)` (Stalling Tactic — always 1, never a resolution of its own), and
`OffersConquestPointOrExecutesAnotherEventCard(int conquestPoints)` (The End Draws Near —
`EventCardResolution.GainConquestPointChoice`/`ExecuteAnotherEventCardChoice`, the latter
recursing into `resolveCard` for one of your own other currently-`Revealed` cards).
BW11 adds `GrantsResourceTokensThenOffersFreeRaceTechnology(PMap<ResourceType, Integer> tokens, int
tokensOfChosenType, PMap<Race, String> technologyByRace)` (Encrypted Data Chip, Xel'Naga Artifact —
`EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice`), dispatched the same way.
It also adds `ExecutesDefendOrder()` (Fortified Position — `EventCardResolution.DefendOrderChoice`,
opening `Frame.DefendFrame` above Step 8).

`sealed interface UnitIconSet` (`boolean matches(UnitDef unit, Unit instance)` — BW9.8: was
`matches(UnitDefId)`, since `OfType` can only answer against a unit's own printed `UnitType`, which
a `UnitDefId` doesn't carry; every caller resolves the unit's own `UnitDef` first, typically
`catalog.units().get(id)`. BW10.3, D4: `instance` was added alongside `unit` since a `UnitDef` names
only a unit's printed type, which can't distinguish a hero from an ordinary unit of the same type —
only `instance.heroFrom()` can. Every pre-BW10.3 variant ignores `instance`; callers with no live
unit in scope pass `null`, safe wherever no `UnitIconSet.Hero` value is constructed):
- `record Specific(Set<UnitDefId> units)` — matches iff in the set.
- `record Any()` — the printed "Any" wildcard; always matches.
- `record OfType(UnitType type)` (BW9.8, F5) — matches every unit of the printed type ("all
  opposing ground units", `Disruptive Web`), so a type-class match stays correct as new units are
  added, unlike a hand-enumerated `Specific` list.
- `record Hero(LeadershipCardId card)` (BW10.3, D4, `HERO-BW-020`) — matches only the one unit
  instance whose own `heroFrom` equals `card` ("your Sarah Kerrigan hero").

```java
public record PlanetDef(PlanetDefId id, String printedName,
        List<AreaDef> areas,                  // BW1 (Decision D9): index-aligned to areaIndex,
                                                // replaces the old areaCount/conquestPointValues/
                                                // unitLimitPerArea parallel lists
        Set<Side> connectorSides,             // printed sides bearing a connector
        ComponentAvailability availability)   // BW1: BOTH for base-game, BROOD_WAR_ONLY for one
                                                // of the 6 Brood War planets

// Derived instance methods (not exported components — the exported JSON carries only `areas`):
// int areaCount(); List<Integer> conquestPointValues(); List<Integer> unitLimitPerArea()

public record AreaDef(int unitLimit, AreaRestriction restriction, boolean strategic, int conquestPoints)
// restriction: ANY | GROUND_ONLY | FLYING_ONLY (UNIT-BW-015's printed icon; every base-game area is ANY)
// strategic: SPO-BW-037's flag (every base-game area is false)

public record EventCardDef(String printedName, EventCardKind kind, Stage stage,
        boolean keepInPlayArea, String cardText,
        PVector<Ability> abilities,     // M11.1: the 4 battle-modifier designs only; empty elsewhere
        boolean strategy,               // M11.2: true for exactly the 8 Strategy designs
        PVector<EventCardEffect> effects, // M11.2–: the other 33 designs' typed effect data; empty for the 4 M11.1 ones
        ComponentAvailability availability) // BW11: BOTH for every base-game design, BROOD_WAR_ONLY
                                              // for the 7 Brood War designs (SET-BW-009)

public record ModuleDef(ModuleDefId id, Cost cost, int componentCount, PVector<Ability> abilities,
        ComponentAvailability availability) // BW7.1: BOTH for every base-game module, BROOD_WAR_ONLY
                                              // for Defensive/Assist/Offensive
public record BuildingDef(BuildingDefId id, Race race, String printedName, int level, Cost cost,
        PVector<UnitDefId> unlocksUnits,      // BW1 (Finding F3, BLG-BW-095): pluralized — a Brood
                                                // War level can show more than one unit image
        BuildingType track, ComponentAvailability availability)
public record BaseDef(Race race, Cost cost, int componentCount)
public record TransportDef(Race race, Cost cost, int componentCount)
public record WorkerDef(Race race, Cost cost, int componentCount)
public record ResourceCardDef(ResourceType type, int capacity)
public record Cost(int mineral, int gas)

// -- BW1 additions --

public record FactionSheetDef(
        Map<OrderType, Integer> normalOrderTokenCounts,   // incl. STAR (0 except Mengsk's own BW sheet)
        Map<OrderType, Integer> specialOrderTokenCounts,  // no special STAR token exists; always 0
        int combatCardHandLimit,
        PVector<UnitDefId> startingUnits,   // empty on a Brood War sheet — see §9.1's own note
        int startingWorkers,                 // 0 on a Brood War sheet
        int startingTransports,              // 0 on a Brood War sheet
        int moduleSpaceLimit,
        int defendOrderTokenCount)  // (BW6) 0 on a base-game sheet, 1 on every Brood War sheet

public record InstallationDef(
        InstallationDefId id, Race race, String printedName, int componentCount,
        PVector<UnitDefId> unlocksUnits)  // (BW9.15) mirrors BuildingDef.unlocksUnits; empty except Infested Command Center

public enum ComponentAvailability { BASE_ONLY, BOTH, BROOD_WAR_ONLY }
public enum AreaRestriction { ANY, GROUND_ONLY, FLYING_ONLY }
```

Catalog id types: `UnitDefId(String key)`, `BuildingDefId(String key)`, `PlanetDefId(String name)`,
`ModuleDefId(Race race, ModuleType type)`, `InstallationDefId(String key)` (BW1).

**Special Victory objectives.** `sealed interface engine.catalog.SpecialVictoryObjective extends
Serializable` — one variant per distinct mechanism, hand-transcribed from each faction's Faction
Sheet (`WIN-BG-040`), evaluated by `engine.query.WinQuery#meetsSpecialVictoryObjective`:
- `record AreasControlledAtLeast(int count, AreaKind areaKind)` — Raynor (6, `RESOURCE`: an area
  with a catalog `ResourceCardDef`, mineral or gas either counting) and Kerrigan (3,
  `CONQUEST_POINT`: `PlanetDef.conquestPointValues` > 0 for that area).
- `record BasesOnDistinctPlanetsAtLeast(int count)` — Overmind (3).
- `record FullyControlsDistinctPlanetsAtLeast(int count)` — Mengsk (2): every area of that many
  distinct planets.
- `record ControlsMoreAreasThanEveryOpponent()` — Tassadar: no fields, compares against whoever
  else is still in the game.

`enum SpecialVictoryObjective.AreaKind`: `RESOURCE`, `CONQUEST_POINT`.

**Leadership cards (BW3).**

```java
public record LeadershipCardDef(
        Faction faction, Stage stage, String printedName,
        PVector<UnitDefId> startingUnits, int startingWorkers, int startingTransports,  // Stage I only; empty/0 otherwise
        String cardText,
        boolean specialVictoryTrait,   // WIN-BW-045
        boolean heroTrait,             // Stage II/III only — LEAD-BW-080
        boolean keepInPlayArea,        // LEAD-BW-050
        PVector<LeadershipCardEffect> effects)  // empty until the card's own mechanic is authored
```

`sealed interface engine.catalog.LeadershipCardEffect extends Serializable` — the typed vocabulary
`LeadershipCardDef.effects` draws from, mirroring `EventCardEffect`'s own role. `LeadershipDecider
.resolveEffect` is the exhaustive switch every variant below has a real case in (BW3's own 15 of 18
Stage I cards); `engine.query.LeadershipCardOfferingQuery.isResolvable` is the matching offering
gate `Command.ChooseLeadershipCard` checks before ever letting a card be chosen at all — a card
whose own variant isn't recognized there is simply never offered, so `resolveEffect`'s `default`
branch (throwing) is unreachable in practice, not a real runtime risk.

- `GrantsPermanentResources(PVector<ResourceCardDef> resources)` — Endless Hunger, Orbital
  Platform: extra per-player permanent Resource cards beyond `Catalog.permanentResources()`'s fixed
  two (read through `LeadershipChoiceQuery.grantedPermanentResources`, §5.10/§8's `ResourceCardId
  .PermanentResourceId` note).
- `GrantsSecondStartingBaseOnePerPlanet()` — Forward Planning: "you receive 2 bases... place 1 of
  them on each planet that you place" (§3.10, `Rejection.ForwardPlanningBaseIsMandatory`).
- `ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute()` — Glimpse The Future:
  its holder chooses every `Command.PlaceZAxisRoute` this game, and receives one starting transport
  per route connected to his own base planet instead of the ordinary single one.
- `SelectsOwnStartingPlanetsAndMayReassignFirstPlayer()` — Emperor Arcturus I (F15): resolved via
  `LeadershipCardResolution.SelectsStartingPlanetsAndReassignsFirstPlayer` (§8.2).
- `GrantsResourceTokensAtGameStartAndEachRegroupingPhase(int atGameStart, int
  maxPerRegroupingPhase)` — Storage Facilities: the mandatory one-time grant (resolved via
  `LeadershipCardResolution.GrantsResourceTokensChoice`) plus the recurring per-Regrouping-Phase one
  (`Command.ChooseRegroupingResourceTokens`).
- `UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion(int
  maxCardsPerRegroupingPhase)` — Riches Of Aiur: `Command.UndepleteResourceCards` plus the
  opponent-depletion-immunity read-site gate on `EventCardEffect.DepleteAreas`.
- `HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard(UnitDefId unitType, int
  initialCount)` — Covert Operations: mints `initialCount` units of `unitType` onto the card at
  choice time (`Event.UnitsMintedOnLeadershipCard`); `Command.MoveUnitsFromLeadershipCard` moves
  them during the holder's own Mobilize order; `Command.BuildUnitOntoLeadershipCard` may replenish
  them.
- `HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal()` — Conclave Fleet: holds no units at all
  until `Command.BuildUnitOntoLeadershipCard` places one; `Command.UseConclaveFleetReaction` moves
  units off it in reaction to *any* player's revealed Mobilize order (Decision D12).
- `PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay(InstallationDefId
  installation)` — (BW4.4) The Overmind: after the holder places his starting forces,
  `Event.InstallationDecisionPending` opens `Frame.SetupFrame.pendingInstallationDecision`, resolved
  by `Command.PlaceInstallation`; while `installation` is still on the board, its holder gains 1
  conquest point in each Gain Conquest Points step (`LeadershipChoiceQuery
  .overmindConquestPointGrantHolder`).
- `PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd(InstallationDefId
  installation)` — (BW4.4) Warp Gate: the same post-starting-forces placement as The Overmind's own,
  plus a standing end-of-Regrouping-Phase option (`Command.UseWarpGateRelocation`/
  `DeclineWarpGateRelocation`) to move any units currently sharing `installation`'s own area to any
  one friendly or empty area on any planet — an ordinary on-board relocation, not a D11 off-board
  holding.
- `GrantsStarOrderToken()` — (BW5.3) The Sons Of Korhal: a marker effect only, whose sole job is
  participating in `LeadershipCardOfferingQuery.isOffered`'s "is this card's mechanic authored yet"
  gate. The actual grant is `Player.leadershipCardsInPlayArea` membership itself, read by
  `LeadershipChoiceQuery.hasStarOrderTokenGranted` at `PlanningDecider`'s own `OrderType.STAR`
  placement gate (Finding G1, §3.2); the execution-time type/special-treatment choice is
  `Command.ExecuteOrder`'s own trailing fields (§3.3), never resolved through this effect at all.
- `GrantsHero(UnitDefId figure, PVector<Ability> abilities, PVector<Ability> suppressedTraits,
  Optional<String> freeResearchTechName, boolean respawnsAtEndOfRegrouping,
  boolean searchesCombatDeckForOneCard)` — (BW10.1, `LEAD-BW-080`) the shared shape all seven
  Hero-trait Stage II cards instantiate: `HERO-BW-010`'s "a hero is a normal unit of `figure`'s
  type with a hero token underneath it." `abilities` are the hero's own combat-time facts, pooled
  by `innateAbilitiesFor` once the hero is a front-line unit. `suppressedTraits` (BW10.6, Sarah
  Kerrigan) names the printed traits of `figure`'s own `UnitDef.abilities` this particular hero
  instance lacks ("does not have the Sacrifice ability") — filtered out at that same
  `innateAbilitiesFor` pooling site (`CombatValueRules.heroSuppressedTraits`).
  `freeResearchTechName` (BW10.6) names the Technology design a "you may then research ... for
  free" clause offers, opened by `Command.PlaceHero`'s own tail (§3.14) — empty for every hero
  without one. `respawnsAtEndOfRegrouping` (BW10.7, Torrasque) is `true` only for Torrasque's own
  card — read by `LeadershipChoiceQuery.pendingHeroRespawnRoster` the instant Step 9 opens (§3.10).
  `searchesCombatDeckForOneCard` (BW10.8, The Norad II) is `true` only for his own card — "search
  your deck for any one Combat card ... then reshuffle", opened by `Command.PlaceHero`'s own tail
  the same way `freeResearchTechName` is (§3.15). Placement itself (`HERO-BW-020`/`040`/`050`) is
  `Command.PlaceHero`'s job (§3.10), not this effect's.
- `PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay(InstallationDefId installation)` —
  (BW10.9) Cerebrate Doggath: unlike The Overmind/Warp Gate's Setup-time placement, this card
  resolves mid-game, so `Event.InstallationDecisionPending` opens the instant the card itself
  resolves — against `Frame.RegroupingFrame.pendingInstallationDecision` rather than
  `Frame.SetupFrame`'s field of the same shape — resolved the same way by `Command.PlaceInstallation`
  (§3.10). While `installation` is still on the board, its holder is prepended to the fresh round's
  Planning-Phase schedule ahead of the ordinary clockwise cycle
  (`LeadershipChoiceQuery.cerebrateFreeOrderGrantHolder`, read at `RegroupingDecider`'s own Step
  10) — one genuine extra order, not counted against `Catalog.ordersPerRound`'s four.
- `DrawsEventCards(int count)` — (BW10.10) Hasten The End: a one-time draw resolved at reveal —
  one `Event.EventCardDrawn` per card, top of the Event deck first, capped at the deck's remaining
  size; the cards are read and playable at the same Regrouping Phase's own Step 9. `count` is 4.
- `DestroysUpToOneEnemyTransportPerRoute()` — (BW11) The Swarm Flies: destroys the enemy
  transports named by its `DestroysTransports` resolution at reveal (§3.17).
- `ExecutesBuildOrderOnAnyPlanetThenRetrievesWorkers()` — (BW11) Teeming Spawn: a token-less Build
  order on its `ChoosesPlanet` planet, resolved after every other revealed card, then retrieves
  workers (§3.17).
- `CapsOpponentOrdersOnChosenPlanetNextPlanningPhase(int maxOpponentOrders)` — (BW11) Subtle
  Influence: arms a cap of `maxOpponentOrders` (1) opponent orders on its chosen planet for the next
  Planning Phase, if its holder still has the unit majority there at reveal.
- `MayExecuteRevealedOrdersAsSpecialNextActionPhase(OrderType asType)` — (BW11) Deathblow: for the
  next Action Phase, each revealed order of the holder may execute as a special `asType`
  (Mobilize) order instead (§3.17). Terran Civilization lists it first with `BUILD`.
- `GrantsTopLevelBuildings()` — (BW11) Terran Civilization's second effect: each of its holder's
  race's three building tracks raised to the highest printed level reachable under the ruleset, at
  reveal (`Event.BuildingsGrantedByLeadershipCard`).
- `OpponentsLoseConquestPoints(int amount)` — (BW11) To The Bitter End: each non-eliminated
  opponent loses `amount` (2) conquest points at reveal, never below zero.
- `PlacesFreeUnitsAndGrantsPlayAreaAbilities(PVector<UnitDefId> eligibleUnits, int count,
  PVector<Ability> playAreaAbilities)` — (BW11) Scorched Earth Policy: `count` (2) free units of any
  mix of `eligibleUnits` (Battlecruiser, Siege Tank) placed one per `Command.PlaceFreeLeadershipUnit`
  (§3.18); the card stays in the play area and `playAreaAbilities` (Collateral Damage while a
  Battlecruiser is on the front line) pool into its holder's battles like a play-area Technology
  card's.
- `ForcesOpponentsToRetreatFromChosenPlanet()` — (BW11) Psi-Disruptor: its holder chooses a planet
  with a unit of his; every opponent there retreats off it or loses the units that can't (§3.18).
- `DoublesOrderPlacementNextPlanningPhase()` — (BW11) The Will Of The Conclave: the next Planning
  schedule lists each of its holder's entries twice; the second of each pair is optional.
- `SkipsThisRegroupingPhaseVictoryChecks()` — (BW11) Destiny: Steps 7 and 8 of the Regrouping
  Phase it was revealed in are skipped.
- `PlacesTransportsAndGrantsTransportImmunityNextRound(int maxTransports)` — (BW11) Return To
  Aiur: up to `maxTransports` (8) free transports, then `GameState.transportImmunity` for 2
  Regrouping Phases.
- `SacrificesUnitToDestroyAllUnitsInAreaOnSamePlanet()` — (BW11) Ultimate Sacrifice.

- `GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules()` — (BW10.11) Make Do
  With Little: a marker effect only, like `GrantsStarOrderToken`. Membership in
  `Player.leadershipCardsInPlayArea` is the grant (`LeadershipChoiceQuery.hasMakeDoWithLittle`):
  `Command.BuildFreeWorker`/`BuildFreeTransport` (§3.4) once per Build order, and
  `ModuleQuery.effectiveModuleCount` doubling R&D and Supply wherever a module's ability is read.

- `PlacesConquestPointTokensAtResolution(int tokens)` — (BW10.12) Tactical Mastery: `tokens` (2)
  special conquest-point tokens owed the instant the card resolves, placed one at a time by
  `Command.PlaceConquestPointToken` (§3.16) into areas that don't already provide conquest points,
  before the same phase's Step 6. Each makes its area provide 1 extra conquest point
  (`RegroupingQuery.conquestPointValue`).


Every Stage I card and every Hero-trait Stage II card now carries a real `LeadershipCardEffect`
(BW5.3 closed the last Stage I gap, The Sons Of Korhal; BW10.1 closed all seven heroes; BW10.9
closed Cerebrate Doggath; BW10.10 closed Hasten The End; BW10.11 closed Make Do With Little;
BW10.12 closed Tactical Mastery; BW10.13 closed Khala Devotee; BW11 closed all twelve Stage III
cards, Zerg, Terran and Protoss).

### 9.3 Catalog enums

| Enum | Constants |
|---|---|
| `Faction` | `OVERMIND`, `KERRIGAN` (→ZERG); `RAYNOR`, `MENGSK` (→TERRAN); `TASSADAR`, `ALDARIS` (→PROTOSS) — via `race()` |
| `Race` | `ZERG`, `TERRAN`, `PROTOSS` |
| `Side` | `NORTH`, `EAST`, `SOUTH`, `WEST` |
| `Stage` | `I`, `II`, `III` |
| `ResourceType` | `MINERAL`, `GAS` — also used runtime-side by `Player.resourceTokens`/`Payment.tokens()` (§3.4/§8.3, BW2), not catalog data alone |
| `EventCardKind` | `NORMAL`, `END_DRAWS_NEAR` |
| `UnitType` | `GROUND`, `FLYING` |
| `ComponentAvailability` (BW1) | `BASE_ONLY`, `BOTH`, `BROOD_WAR_ONLY` |
| `AreaRestriction` (BW1) | `ANY`, `GROUND_ONLY`, `FLYING_ONLY` |

Six factions' starting data: OVERMIND (Z) 8 workers · KERRIGAN (Z) 7 · RAYNOR (T) 8 · MENGSK (T) 8 ·
TASSADAR (P) 8 · ALDARIS (P) 7 — every faction 1 transport; hand limit 6 (8 for Terran).

### 9.4 JSON export — `CatalogExporter`

`public static String toJson(Catalog)` renders the catalog as pretty JSON; `CATALOG_SCHEMA_VERSION`
is currently **79** (every bump from 42 onward is narrated inline in the "Scope / status" blockquote
above, alongside the milestone that caused it, rather than continued here). 79 was Inspiring
Leadership's own jump from 78: the new `EventCardEffect.ExecutesUnusedStageIILeadershipCard` variant on
its catalog entry. 78 was Fortified Position's
jump from 77: `EventCardEffect.ExecutesDefendOrder` on its catalog entry. 77 was Heroic Strategy's
own jump from 76: `EventCardEffect.GrantsBattleAbilities` and the `GainCondition` variants `AnyOf`/
`ExceedsOpposingHealthBy`/`OwnFrontLineIsAnyHero` on its catalog entry. 76 was Subtle Planning's
own jump from 75: the new `EventCardEffect.DefersOwnLeadershipChoiceUntilOthersReveal` variant on its
catalog entry. 75 was Desperate Measures'
jump from 74: `EventCardEffect.ExecutesRevealedSpecialOrderOutsidePool` on its catalog entry. 74 was Encrypted Data Chip/Xel'Naga Artifact's own jump from 73: the
new `EventCardEffect.GrantsResourceTokensThenOffersFreeRaceTechnology` variant on both cards' entries.
73 was the BW11 Event-card
seam's own jump from 72: `EventCardDef.availability`, the 22nd `Catalog` component
`broodWarEventDeckRemovalCounts`, and the seven Brood War Event cards' catalog entries. 72 was BW11's
Protoss Stage III jump from 71: the four Protoss `LeadershipCardEffect` variants. 71 was BW11's
Terran Stage III jump from 70: the four Terran `LeadershipCardEffect` variants on their catalog
entries. 70 was BW11's own jump from 69: the four Zerg Stage III `LeadershipCardEffect` variants on
their catalog entries. 69 was BW10.12's own
jump from 68: the new `LeadershipCardEffect.PlacesConquestPointTokensAtResolution` variant plus
Tactical Mastery's own catalog entry populating its `effects` field. 68 was BW10.11's own
jump from 67: the new marker `LeadershipCardEffect.GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules`
on Make Do With Little's own entry. 67 was BW10.13's own
jump from 66: the new `LeadershipCardEffect.MayRotateOrderStackAtPlanningPhaseEnd` variant on Khala
Devotee's own catalog entry. 66 was BW10.10's own
jump from 65: the new `LeadershipCardEffect.DrawsEventCards` variant plus Hasten The End's own
catalog entry populating its `effects` field. 65 was BW10.9's own
jump from 64: the new `LeadershipCardEffect.PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay`
variant plus real content — a fourth `installations()` entry, `CatalogFixtures.CEREBRATE_TOKEN`,
and Cerebrate Doggath's own catalog entry populating its new `effects` field. 64 was BW10.8's own
jump from 63: `LeadershipCardEffect.GrantsHero`'s new trailing `searchesCombatDeckForOneCard` field
plus real content — `true` on The Norad II's own entry. 63 was BW10.7's own
jump from 62: `LeadershipCardEffect.GrantsHero`'s new trailing `respawnsAtEndOfRegrouping` field
plus real content — `true` on Torrasque's own entry. 62 was BW10.6's own
jump from 61: `LeadershipCardEffect.GrantsHero`'s two new trailing fields (`suppressedTraits`,
`freeResearchTechName`) plus real content — Sarah Kerrigan's own entry populating all three of her
new/changed fields (`abilities` gaining `UsesMajorCombatCardValues`, `suppressedTraits` naming
`Sacrifice`, `freeResearchTechName` naming "Psionic Storm and Cloaking"). 61 was BW10.5's own
jump from 60: the new `Ability.OnDestructionDestroyEnemyOnPlanet` variant plus real content —
Gantrithor's own `GrantsHero.abilities` gaining it. 60 was BW10.4's own
jump from 59: no new shape, but real content — five heroes' `GrantsHero.abilities` filled in (Jim
Raynor, The Norad II, Fenix, Zeratul, Gantrithor), the same "new content, not just new shape"
bump BW9.2/9.3's own card-content additions already established. 59 was BW10.3's own
jump from 58: `UnitIconSet`'s new `Hero(LeadershipCardId)` variant, the two new `Ability` variants
(`ExtendsCombatCardMatching`, `UsesMajorCombatCardValues`), and both copies of *Psionic Storm and
Cloaking* gaining a real `matchingUnits`/`GrantsCloaking` grant. 58 was BW10.1's own
jump from 57: the seven Hero-trait Stage II cards each gaining a real
`LeadershipCardEffect.GrantsHero` entry. 41 was
BW6's own jump from 40: the new 21st `Catalog` component, `guardTokenComponentLimit:
int`, and `FactionSheetDef`'s new `defendOrderTokenCount: int` field — enforced by the same
golden-file test. 40 was BW5.3's own jump from 39: the new `LeadershipCardEffect.GrantsStarOrderToken`
marker variant on The Sons Of Korhal's own catalog entry — enforced by the same golden-file test.
39 was BW4.4's own jump from 38: two new `InstallationDefId` catalog entries, `OVERMIND_TOKEN`/
`WARP_GATE_TOKEN`. 38 was BW3.2's own jump from 37: the new 20th `Catalog` component, `leadershipCards:
Map<LeadershipCardId, LeadershipCardDef>`, and the `LeadershipCardDef`/`LeadershipCardEffect`
hierarchy §9.2 documents above — enforced by the same golden-file test). 37 was
BW1's own jump from 36: the whole §9.1/§9.2 reshape above — `ComponentAvailability`
on `UnitDef`/`PlanetDef`/`BuildingDef`/`CardDef`; `PlanetDef.areas: List<AreaDef>` replacing the old
`areaCount`/`conquestPointValues`/`unitLimitPerArea`; `BuildingDef.unlocksUnits` pluralized;
`Catalog`'s net -3 field count from consolidating seven old fields into `factionSheets`/
`broodWarFactionSheets` (`FactionSheetDef`) plus two new fields, `broodWarUnitOverlays`/
`installations` — enforced by the same golden-file test. 33→34→35 are two earlier gap-fixes not
narrated in this chain — most recently
the Assist gap-fix's `UnitDef.assist`/`supportValue` shape change, 34→35; 36's own jump is this
gap-fix's new `UnitDef.abilities` field, `Ability.Innate`, Science Vessel's own printed `KEY-BG-040`
Detector trait. Bumped whenever the shape changes — M9's new `Ability`/`GainCondition`/
`SplashRestriction` variants and the `abilities` fields they back account for the jump from 16;
M10.1's `TechRequiredUnitUnlock`, M10.3's `ModuleDef.abilities` and `Catalog.moduleSpaceLimit`
account for the rest; M11.1's new `EventCardDef.abilities` field — the 4 battle-modifier Event
cards' own typed `Ability` data, empty for every other design — accounts for the jump from 24; the
gap-fixes plan's new `Catalog.specialVictoryObjectives` field (22nd component) accounts for the
jump from 25; M11.2's new `EventCardDef.strategy`/`effects` fields (the new `EventCardEffect`
hierarchy) account for the jump from 26; M11.3's two new `EventCardEffect` variants (`GainUnits`/
`GainUnitsOrTransports`, and the `UnitGiftOption`/`UnitGift` data they carry) — real content on the
5 unit-gift designs' own `effects`, previously empty — account for the jump from 27; M11.4's six new
`EventCardEffect` variants (`DepleteAreas`/`GrantsWorkersAndOptionallyUndepletesArea`/
`RelocatesOrGrantsTransports`/`DestroysTransportsOnChosenRoute`/`SwapsZAxisRouteEndpoints`/
`RelocatesUpToNUnitsToAnyPlanet`) — real content on the 7 resource/transport/galaxy designs' own
`effects`, previously empty — account for the jump from 28; M11.5's two new `EventCardEffect`
variants (`GrantsBuildingOrModule`/`GrantsTechnology`) — real content on the 4 purchase designs' own
`effects`, previously empty — account for the jump from 29; M11.6's eight new `EventCardEffect`
variants (`GrantsBonusOrderAtPlanningPhaseOpen`/`GrantsBonusOrderAtPlanningPhaseClose`/
`AllowsWorkersRecalledBeforeOrderExecution`/`DiscardsOpponentsEventCard`/
`StealsAndExecutesOpponentsEventCard`/`DrawsAndExecutesTopEventCard`/
`GrantsConquestPointAndReshufflesIntoDeck`/`OffersConquestPointOrExecutesAnotherEventCard`) — real
content on the last 8 designs' own `effects`, closing out the full 37-design Event-card deck —
account for the jump from 30; the Terran Combat 17/18 gap-fix's new `Ability.
MovesWorkerToUnavailablePool` variant accounts for the jump from 31; three new `GainCondition`
variants (`OpposingFrontLineIs`/`OpposingFrontLineRace`/`OpposingFrontLineIsNot`) backing EMP
Shockwave's own real `Gain` content account for the jump from 32 — enforced by a
golden-file test). The same pass also fixed a latent exporter gap the
new catalog data exposed: a sealed-interface variant with exactly one primitive/`String` component
(`BasesOnDistinctPlanetsAtLeast`/`FullyControlsDistinctPlanetsAtLeast`, both a bare `int`) used to
lose its own `"kind"` tag to the id-unwrap rule, serializing as a bare scalar indistinguishable
from any other single-field sibling variant — the id-unwrap rule now applies only to a non-sealed
record (the genuine id-wrapper types it was designed for, `CardId`/`PlanetDefId`), never to a
sealed variant. The exporter
is fully reflection-driven (walks `getRecordComponents()`), so the catalog can grow without a
hand-written serializer. Serialization rules:

- **Record** → object, one key per component in declaration order.
- A record implementing a **sealed** interface additionally gets `"kind"` (its simple class name),
  emitted first — e.g. `"Standard"`, `"Reinforcement"`, `"TechnologyCard"`, `"Any"`,
  `"AreaResourceCardId"`.
- **Id-unwrap:** a single-scalar record → the bare scalar (`UnitDefId("zerg_zergling")` →
  `"zerg_zergling"`, `CardId(47)` → `47`). (A single-scalar *sealed* variant does not unwrap.)
- **Enum** → `name()`. **List/Set** → array. **Optional** → value or `null`.
- **Map** → array of entry objects; the key merges in as `"id"`, or `{"id":…,"value":…}` for scalar
  values. Entries are sorted deterministically by stringified id.

Top-level shape: `{"schemaVersion":39, <one key per Catalog component in declaration order>}`.
Example fragment:

```json
{
  "schemaVersion": 39,
  "cards": [
    { "kind": "Standard", "id": 1, "printedName": "Assault",
      "majorAttack": 1, "majorHealth": 1, "minorAttack": 1, "minorHealth": 1,
      "matchingUnits": { "kind": "Any" }, "cardText": "", "abilities": [], "availability": "BOTH" }
  ],
  "ordersPerRound": 4,
  "factionSheets": [
    { "id": "ALDARIS", "normalOrderTokenCounts": [ { "id": "BUILD", "value": 2 } ],
      "specialOrderTokenCounts": [ { "id": "BUILD", "value": 1 } ],
      "combatCardHandLimit": 6, "startingUnits": [ "protoss_zealot", "protoss_zealot", "protoss_dragoon" ],
      "startingWorkers": 7, "startingTransports": 1, "moduleSpaceLimit": 5 }
  ],
  "broodWarFactionSheets": [
    { "id": "ALDARIS", "normalOrderTokenCounts": [ { "id": "STAR", "value": 0 } ],
      "specialOrderTokenCounts": [ { "id": "STAR", "value": 0 } ],
      "combatCardHandLimit": 6, "startingUnits": [], "startingWorkers": 0, "startingTransports": 0,
      "moduleSpaceLimit": 6 }
  ]
}
```

(elided: the full `cards`/`units`/`planets`/... entries — see the checked-in golden file,
`src/test/java/engine/catalog/catalog.golden.json`, for a complete real example.)

> The server's `CatalogExporter` value tagging (`@kind`) differs slightly from the standalone
> exporter's (`"kind"`) — see the [server codec section](../../server/docs/api-reference.md#3-serialization--wire-format).
> The engine's own `CatalogExporter` uses `"kind"`; the server's outbound event/view codec uses
> `@kind`/`@type`.

---

## 10. Where to go next

- **Rendering from the wire:** the [server API reference](../../server/docs/api-reference.md) — HTTP
  endpoints, the SSE event feed, `Last-Event-ID` reconnect, JSON encoding of these types, and auth.
- **Rules by ID:** [`rules.md`](rules.md) — every `PLAN-BG-*` / `BTL-BG-*` etc. rule this contract
  cites.
- **Design rationale:** [`architecture.md`](architecture.md) (the decide/apply split, the flow
  machine, redaction) and the milestone plans under [`plans/`](plans/).

