# CLAUDE.md

Guidance for AI agents working in this repository. Read this first, then the four design
docs it points to.

## What this is

A standalone, deterministic **rules engine** for a digital implementation of *StarCraft: The
Board Game* (Fantasy Flight, 2007) plus its *Brood War* expansion. Scope right now is the
**engine only** — a self-contained, pure core with no networking and no UI. It is designed to
later be wrapped by a multiplayer server, so every decision is made
as if this were the authoritative core of such a server, but none of that infrastructure
exists yet.

## Read these before writing code

The design is already worked out in depth. Do not re-derive it — read the source of truth:

- **`docs/rules.md`** — every hard rule, restated concisely and **ID-tagged**
  (`PLAN-BG-040`, `BTL-BG-010`, …). ~200 atomic, individually-enforceable rules. This is the
  **completeness checklist** the whole project is measured against. Base game is captured now;
  Brood War (`-BW-`) rules interleave into the same file with explicit supersede/replace
  semantics (a struck-through `-BG-` ID points to its `-BW-` replacement; both texts are kept).
- **`docs/architecture.md`** — *what* the engine is: the state model, the `Engine` facade, the flow
  machine, the view projector, the effect/hook system. Rule IDs are cited throughout and should
  be cited from code and tests the same way.
- **`docs/implementation-plan.md`** — *what to build first, in what order, and why*: the base
  game's milestones M0–M12, walking-skeleton-first. **This is the roadmap — consult it to know
  what milestone we're in and what's in/out of scope for the current work.**
- **`docs/brood-war-plan.md`** — the same thing for the *Brood War* expansion: milestones
  BW1–BW14, covering every `-BW-` rule ID (including `VAR-BW-*`/`SCEN-BW-*`) and all 92 printed
  Brood War card designs. A standalone companion to the base-game plan, not a section of it.
  Consult it whenever the work is expansion-scoped. **It was re-derived against the real component
  data in `docs/data/bw_*` after that data landed** — the milestone numbers, D4 and F4 all changed
  in that pass, so treat any BW milestone number quoted elsewhere in this file or in
  `docs/plans/` as predating the revision unless it agrees with the plan.

When a design question comes up, the answer is very likely already in one of these four. Cite
the relevant section (e.g. "`docs/architecture.md §5`") rather than inventing a new approach.

A fifth doc, **`docs/api-reference.md`**, is the field-by-field client/UI contract *derived*
from these four plus the actual `Command`/`Event`/`Rejection`/`PlayerView`/`Catalog` shapes —
it isn't source-of-truth design, so it's not required reading before writing code, but it must
be kept current whenever code changes the contract it documents. See the "`docs/api-reference.md`
is kept current..." convention below.

## Current status

**Keep this section skimmable — one bullet per milestone (or milestone group like `M4.1–M4.7`),
3–6 lines each.** This list is read by every future agent as standing context, so it must stay
cheap to read. The full rule-by-rule history, every correction/gap, and the design rationale for
a milestone belongs in that milestone's own `docs/plans/m<n>-*.md` file, not here — write it there
directly rather than drafting it here and condensing later (see `docs/workflow.md`'s "Closing out
a milestone"). A bullet names the type/command names worth knowing without opening the code and
points at the plan doc for everything else; fold any standalone fix between milestones into the
nearest bullet in one clause — its full account goes in the plan doc's own "Standalone fixes"
section, not here.

**M0–M11 done — the base game is genuinely feature-complete.**

- **M0** — project scaffolding, package skeleton, `RuleId` registry + coverage tooling.
- **M1** — full `GameState` data model (flat, ID-keyed records), the `engine.catalog` stub +
  `CatalogExporter`, and the `GameStateBuilder` test fixture. See `docs/architecture.md §4`/`§10`.
- **M2** — `Engine` facade, the `Decider.decide`/`Applier.apply` split, and the flow stack proven
  end-to-end on a trivial `Pass` order. See `docs/architecture.md §3.1`/`§5`.
- **M3** — Planning Phase (`PLAN-BG-*`) and the view projector's first real redaction; baked
  `type`/`special` into `OrderId` and replaced `Order.stackIndex` with `orderStacks` list order.
  Predates the `docs/plans/` convention — see git history for detail.
- **M4.1–M4.7** — the full Execution Phase: order reveal/execute, the voluntary Event-card
  option, `Frame.BuildFrame` and real construction/purchase content (`BuildWorkers`/
  `BuildTransport`/`BuildUnit`/`BuildBase`/`PurchaseBuildingOrModule`), voluntary destruction, and
  obstruction as a command-less, engine-driven cascade (`Decider.resolveObstruction`). Full
  history: `docs/plans/m4-build-order-plan.md`.
- **M5.1–M5.7** — the full Regrouping Phase and the win-condition family: the automatic
  destroy/lose/gain/retrieve cascade, conquest points and Normal/Special Victory, Play Event
  Cards and End-game Victory, hand-limit discard and the next round's Planning Phase, and
  continuous Elimination/Elimination Victory — the sub-milestone where a full base-game,
  no-combat round first ran end to end. Full history: `docs/plans/m5-regrouping-plan.md`.
- **M6.1–M6.10** — Setup and the galaxy, start to finish: catalog & state schema
  (`Player.faction`, real galaxy data), `Frame.SetupFrame`/`GameState.newGame`, first-player/
  faction/Event-deck setup, the two-round planet+base placement (`Command.PlaceZAxisRoute`/
  `PlaceStartingForces`), the Technology/Combat deck split and starting hand draw (closing
  `SetupFrame` into the game's first `Frame.PlanningFrame`), ongoing Build-order unlock legality,
  and the real 12-planet galaxy + all six factions' real card/unit data. Full history:
  `docs/plans/m6-setup-galaxy-plan.md`.
- **M7.1–M7.3** — Mobilize's Move Units step: `Command.MoveUnit`/`TransportUnit`/
  `PassMobilizeStep` relocate units within a planet or across a friendly transport, including
  into an enemy area (`MOB-BG-*`), pushing a deliberately minimal `Frame.BattleFrame` placeholder
  battle for M8 to replace wholesale. Also added Terran Liftoff (`Command.LiftBase`). Full
  history: `docs/plans/m7-mobilize-plan.md`.
- **M8.1–M8.7** — Combat core, start to finish: catalog combat stats and all 54 Combat-card
  designs (M8.1); the real nine-step `Frame.BattleFrame` cursor (M8.2); skirmish formation and
  support assignment (M8.3); face-down card placement (M8.4); skirmish resolution, values, and
  targeting via `engine.rules.CombatValueRules` (M8.5); outcomes, retreats, and battle close via
  `state.BattleOutcome` (M8.6); and integration golden replays (M8.7), deleting the M7.3
  placeholder wholesale. Full history: `docs/plans/m8-combat-core-plan.md`.
- **M9.1–M9.8** — the effect/hook system (`engine.effect.HookPoint`/`HookRegistry`/
  `ValuePipeline`, `engine.catalog.Ability`) and the Combat/Technology card keyword families it
  powers: Gain and vs. (M9.2), Cancel/Scourge/Spawn Broodling (M9.3), Cloaking/Detector and
  capability/support modifiers (M9.4), start-of-battle abilities and Recall (M9.5), Assist (M9.6),
  and Splash damage (M9.7) — closed out by an authoring audit (M9.8) proving every printed-text
  card has a typed `Ability`. Full history: `docs/plans/m9-combat-cards-keywords-plan.md`.
- **M10.1–M10.5** — Research, Modules, and Buildings, the last base-game order content: building
  level progression and tech-required units (M10.1), the full Research order flow (M10.2), the
  module space cap and Air Support (M10.3), Special orders' four capability bundles (M10.4,
  `Command.PlaceOrder`'s trailing `special` flag), and a closing integration/audit pass (M10.5) —
  plus a standalone fix gating building/module purchases by the player's own race
  (`Rejection.WrongRaceUpgrade`). **M10 is complete; the base game is feature-complete except
  Event-card effects.** Full history: `docs/plans/m10-research-modules-buildings-plan.md`.
- **M11.1–M11.6** — Event-card effects, start to finish: the 4 battle-modifier designs
  (Advanced Reconnaissance, Flawless Defense/Attack Plan, Retreat — new `Ability` variants on
  `EventCardDef.abilities`, `Command.UseEventCardStartOfBattleAbility`/`UseRetreatEventCard`, M11.1),
  the 8-design Strategy family plus its mutual-exclusion rule (`REGR-BG-145`, M11.2), the
  5-design unit-gift family (Scouting Party, Air Support, Invasion Preparation, Reinforcements,
  Flagship, M11.3), the 8-design resource/transport/galaxy family (Emergency Rerouting,
  Navigation Error, Refinery Bombardement/Sabotage, Rich Vein, Stellar Maelstrom, Materials
  Shortage, Surprise Assault, M11.4), and the 4-design purchase family (Base Construction, Brilliant
  Engineering, Technological Advance, Technological Breakthrough, M11.5) — standing up the new
  `engine.catalog.EventCardEffect` sealed hierarchy (`EventCardDef.strategy`/`effects`) a milestone
  early since the Strategy family needed it immediately, read directly at each overridden rule's own
  call site (`EventCardTurnQuery`'s new accessors) rather than through the hook system. Adds
  `Command.PlayEventCard`'s multi-card `cards` field (Versatile Strategy) and new `resolutions` field
  (M11.3: the destination/option a unit- or transport-gift card needs, via the new
  `engine.command.EventCardResolution` hierarchy and `Event.UnitsGrantedByEventCard`/
  `TransportsGrantedByEventCard`; M11.4 adds six more `EventCardEffect`/`EventCardResolution` pairs
  and five more trailing events — depletion, worker-gift-to-`available`, transport
  relocation/destruction, and a runtime z-axis-route endpoint swap, `Event
  .NavigationRouteEndpointsSwapped`, that needs no transport-side update at all since a `Transport`
  names only its `RouteId`; M11.5 adds two more `EventCardEffect`/`EventCardResolution` pairs —
  `GrantsBuildingOrModule`/`GrantsTechnology`, each a single `free` boolean since the discount is
  always the standing `SPO-BG-060` one-resource amount — and four more trailing events, reusing new
  package-private `BuildDecider.classifyBuildingPurchase`/`classifyModulePurchase`/`ResearchDecider
  .classifyTechnologyPurchase` helpers rather than the order-/frame-coupled
  `Command.PurchaseBuildingOrModule`/`PurchaseTechnology` deciders themselves, which turned out not
  reusable at all for a purchase with no open Build/Research order behind it), `Frame.RegroupingFrame
  .pendingStrategyChoices` (a new pre-Step-1 pause for Industrial/Progressive/Specialized
  Strategy's own choice), and `Frame.BattleFrame.pendingAdaptiveDraw` (Adaptive Strategy's genuine
  two-command "draw 2, choose 1"). A post-M11.2 revision extracted `EventCardDecider` out of
  `RegroupingDecider` for every Event-card command's own effect-resolution logic (M11.3–M11.6's new
  commands landed there from the start). **M11.6** closes out the milestone with the last 8 designs
  — Preemptive Action/Unexpected Action (two new `Frame.PlanningFrame` rosters,
  `pendingPreemptiveActionChoices`/`pendingUnexpectedActionChoices`, gating ordinary `PlaceOrder`/
  `ExecutionPhaseBegan` respectively), Double Time (a new pre-order-execution trigger needing no
  new `Frame` field at all), Saboteur/Informant (the first cross-player-legal commands), Accelerated
  Progress/Stalling Tactic/The End Draws Near's own "execute another card" branch (a shared
  reentrant `EventCardDecider.resolveCard` helper backing every recursive design, replacing
  `decidePlayEventCard`'s own inline per-card loop) — five new commands
  (`UsePreemptiveAction`/`DeclinePreemptiveAction`/`UseUnexpectedAction`/`DeclineUnexpectedAction`/
  `UseDoubleTime`), eight new `EventCardEffect` variants, three new `EventCardResolution` variants,
  and nine new events. **M11 is complete — the base game is genuinely feature-complete; no
  milestone before Brood War (`docs/brood-war-plan.md`, BW1) touches base-game scope again.** Full history:
  `docs/plans/m11-event-card-effects-plan.md`.
- **Gap-fixes pass (pre-M11.7)** — closed two rules that had drifted through several milestones'
  own deferrals, found in a post-M10 audit: `BLD-BG-110`'s area-unit-limit clause on ordinary
  Build-order unit construction (`BuildDecider.decideBuildUnit`, net of a same-command
  tech-required-unit destroy-cost), and Special Victory (`WIN-BG-040`/`050`/`060`/`130`) via new
  catalog data (`engine.catalog.SpecialVictoryObjective`, `Catalog.specialVictoryObjectives`,
  hand-transcribed from `docs/data/special_victory_conditions.json`) and a real
  `RegroupingDecider` Step 7, adding `VictoryKind.SPECIAL`. Full history:
  `docs/plans/gap-fixes-special-victory-build-limit-plan.md`.
- **Gap-fix (post-M11.6, pre-Brood-War)** — `Command.RevealOrder` corrected from `(player, order)` to
  `(player, planet)`: naming a specific `OrderId` demanded the caller know an engine-assigned
  index it has no principled way to track, found via manual testing. `ExecutionDecider
  .decideRevealOrder` now resolves the top-of-stack id from `planet` itself;
  `Rejection.OrderNotRevealable` is now `(planet, rule)`. One rejection path (naming a buried
  order) collapsed by construction — there's no longer a way to name one at all.
- **Gap-fix (post-M11.6, pre-Brood-War)** — closed the M9 finding on Terran Combat 17/18's own
  "if able, move one worker from your Worker Pool to your Unavailable Pool" clause, left
  unauthored at M9 because no rule ID named an "Unavailable Pool" then. Added `RuleId.KEY_BG_290`,
  `Ability.MovesWorkerToUnavailablePool` (classified at `HookPoint.END_OF_DESTROY_UNITS`, resolved
  in `BattleDecider` alongside Scourge/Nuke — fires once per skirmish, independent of destruction),
  and a new trailing `Event.WorkerMovedToUnavailablePool`, applied via a `BattleApplier` method
  mirroring `applyWorkerDestroyed`'s own `WorkerPool` rewrite.
- **Gap-fix (post-M11.6, pre-Brood-War)** — moving into an area holding only an enemy base (no enemy
  unit) no longer wrongly starts a battle or consumes `MOB-BG-060`'s one-enemy-area cap, found via
  manual testing: `MOB-BG-010`/`CBT-BG-010` tie the battle trigger to enemy *units*, never a base
  alone (`REGR-BG-020` destroys an unguarded base later, in Regrouping). Added
  `ConstructionQuery.hasEnemyUnitInArea`, a narrower units-only sibling of the existing
  unit-or-base `isEnemyArea` (still correct and unchanged for its other consumers — `BuildDecider`,
  Liftoff's `isFriendlyArea`, `RegroupingDecider`/`RegroupingQuery`); `enemyEngagementArea` and
  `MobilizeDecider.decideDestination`'s `MOB-BG-060`/`090` branch now call it instead, so a
  base-only area behaves like any friendly-or-empty area for movement.
- **Gap-fix (post-M11.6, pre-Brood-War)** — a Combat card played from the deck (`BTL-BG-080`, "face-down,
  unseen") no longer leaks its identity back to its own drawer before `BTL-BG-150`'s reveal, found
  via manual testing: the view layer had been reusing hand-played-card redaction (owner sees his
  own choice) for a blind draw the owner never actually saw. Fixed in both the steady-state stream
  (`EventRedactor`'s `Event.CombatCardPlacedFromDeck` case, now gated on `faceUp` alone) and the
  bootstrap/reconnect channel (`PlayerView`'s new `hideOwnDeckDrawnStandard`). Adaptive Strategy's
  own draw-two-look-and-choose (`AdaptiveStrategyCardsDrawn`/`Chosen`) is unaffected — its printed
  text is an explicit, card-specific exception to the blind-draw default, not the same rule.
  `Command.UnplaceCombatCard` already correctly refused to unplace a deck-drawn card; that part
  needed no fix.
- **Gap-fix (post-M11.6, pre-Brood-War)** — Terran's EMP Shockwave tech card ("gain +3 attack vs. an
  Archon unit or +1 attack vs. any other Protoss unit") was only half-authored since M9.2: its
  Cancel(Reinforcement) clause carried an `Ability`, but the attack bonus didn't, because
  `GainCondition` had no way to gate on a specific opposing unit or an opposing race — only
  `OpposingFrontLineType`'s ground/flying match existed. Found alongside an audit confirming
  Summon Archon/Guardian Aspect's own Build-order unlocks (`BLG-BG-070`/`080`/`090`) were already
  correctly implemented via `TechRequiredUnitUnlock`, just outside the `Ability` vocabulary by
  design. Closed with three new `GainCondition` variants — `OpposingFrontLineIs`/
  `OpposingFrontLineRace`/`OpposingFrontLineIsNot` (the last an exclusion gate, so the +1-vs-Protoss
  `Gain` doesn't also fire when the opponent is specifically the Archon the +3 `Gain` already
  covers) — threaded through `ValuePipeline.compute`/`conditionsHold`, which now take the opposing
  front line's own `UnitDefId` alongside its coarser ground/flying `UnitType`.
- **Gap-fix (post-M11.6, pre-Brood-War)** — `Command.PlacePlanet.Attachment`'s `existingSide` field was
  the one connector-side reference in the whole galaxy-placement model given in the galaxy's
  compass frame instead of the named planet's own printed/local frame (every other connector-side
  reference — `RouteEndpoint.side`, `Attachment.newPlanetPrintedSide`, both
  `PlaceZAxisRoute` endpoints — is always printed/local), found via manual testing: it forced a
  caller to already know an already-placed planet's derived rotation and pre-translate their
  intended local side into compass terms themselves. Renamed to `existingPlanetPrintedSide`, now
  symmetric with `newPlanetPrintedSide`; `SetupDecider.decidePlacePlanet` now validates it directly
  against the existing planet's raw `PlanetDef.connectorSides`/`GalaxyPlacementQuery.usedSides` (no
  rotation needed for those checks) and derives the compass direction itself, once, via
  `GalaxyPlacementQuery.compassSide(existingPlanetPrintedSide, existingPlacement.orientation())`,
  only where compass math is actually needed (target position, the new planet's own orientation).
  The stored anchor `RouteEndpoint` is now `existingPlanetPrintedSide` verbatim, dropping a
  `printedSideFor` round-trip that's no longer needed. `GalaxyPlacementQuery`'s own rotation
  arithmetic was already correct and unchanged — this was a command-shape defect, not a rotation-
  math bug.
- **Gap-fix (post-M11.6, pre-Brood-War)** — a Mobilize order's atomic `Command.MoveUnit`/`TransportUnit`
  commands let a player bypass Air Support's Limited Orbital Defense (`MOD-BG-060`) by
  transporting a unit into an undefended area of the active planet and then, within the same
  order, walking that same unit into the protected base area — `decideMoveUnit` had no Air Support
  awareness at all, and a transported unit becomes indistinguishable from any other unit on the
  planet the instant it arrives. Closed with a broader, simpler rule rather than tracking
  transport-provenance specifically: each unit may now be relocated (`Command.MoveUnit`,
  `TransportUnit`, or `UseRecall`) at most once per Mobilize order (`Frame.MobilizeFrame
  .movedThisOrder`, folded by `MobilizeApplier.applyUnitMoved` whenever a `Frame.MobilizeFrame` is
  open at the top of the stack; the other three producers of `Event.UnitMoved` — Battle
  retreat/cloak withdrawal, Event Card relocation — run under a different frame entirely, so the
  fold is a no-op for them). This costs no real expressiveness, since neither intra-planet movement
  nor transporting has any adjacency constraint, so a second hop for the same unit could never
  reach a final position a single command couldn't already reach directly — and requires no change
  to `Event.UnitMoved`'s shape at all. New `Rejection.UnitAlreadyMovedThisOrder`; `docs/rules.md`
  gained a `MOD-BG-070` note recording the adopted interpretation ("already on the active planet"
  means present before this order's Move Units step began).
- **Gap-fix (post-M11.6, pre-Brood-War)** — Zerg's Parasite tech card was only half-authored since M9.5:
  its "Your Queen units gain Detector" clause carried an `Ability`, but its second clause ("when
  you are the defender, your opponent must play his Combat cards faceup in skirmishes containing
  your Queen unit(s)") didn't, left unauthored because `HookPoint.CARD_PLAY_CONSTRAINTS` had no
  consumer at all at the time. M11.1 later gave that hook a real (but whole-battle, whole-side)
  consumer, `Ability.ForcesOpponentCardsFirstFaceUp` (Advanced Reconnaissance) — Parasite's own
  clause needed a second, narrower consumer instead of reusing that one, since it's scoped to just
  the one skirmish holding the defender's Queen. Closed with a new `Ability
  .ForcesOpponentCardsFaceUpIfUnitPresent(UnitIconSet)`, classified at the same `CARD_PLAY_CONSTRAINTS`
  hook, but read directly off the ability owner's own `Player.playAreaTechnologies` at each
  Combat-card placement site (`BattleDecider.mustPlayFaceUp`, widened to take the skirmish and
  check both sources) rather than a stored `Frame.BattleFrame` flag, since which skirmish(es)
  qualify can change from one placement to the next. No new `RuleId`/`docs/rules.md` entry, the
  same treatment `ForcesOpponentCardsFirstFaceUp` itself got — this is card-specific printed text,
  not a new generic rule.
- **Gap-fix (post-M11.6, pre-Brood-War)** — the Parasite fix above computed `faceUp` correctly but never
  made it a real, wire-visible fact: `EventRedactor` only ever used it as an `||` gate deciding
  whether to populate `Optional<CardId>`, never copying it onto `RedactedEvent`, and `Skirmish
  .CardPlacement` never persisted it at all (`BattleApplier` silently dropped `event.faceUp()`).
  So a client couldn't tell, from the wire alone, "my own card is still secret" from "my own card
  is now known to my opponent" — the owner always sees his own placed card regardless of `faceUp`
  — which is exactly the fact a UI needs to decide whether to render a card face-down in the
  owner's own tray or face-up on the shared table; a client wanting this today would have had to
  re-derive `BattleDecider.mustPlayFaceUp`'s whole condition itself, the "client recomputes game
  logic" pattern `docs/architecture.md §3.1`'s event-expressiveness bar rules out. Closed by making
  `Skirmish.CardPlacement.faceUp` a genuine persisted field (a new 4th component, with the old 3-arg
  shape kept as a convenience overload defaulting `false`, mirroring `Ability.Gain`'s own
  unconditional-constructor precedent) — installed by `BattleApplier` from each placement event, or
  carried over unchanged by a slot-clearing fold (`Unplace`/`Cancel`) that owns no `faceUp` fact of
  its own — and by adding the same `boolean faceUp` to `RedactedEvent.StandardCardPlaced`/
  `ReinforcementCardPlaced`/`AdaptiveStrategyCardChosen` (not `CombatCardPlacedFromDeck`, whose
  `Optional<CardId>` presence already fully encodes it for every viewer, including the owner, since
  `BTL-BG-080`'s deck-play is a blind draw nobody sees regardless). `PlayerView.blanked`/
  `hideOwnDeckDrawnStandard` now carry `faceUp` through untouched too, so a reconnecting client's
  bootstrap snapshot exposes the same fact the live event stream always could — surfacing, along the
  way, a separate pre-existing inconsistency this fix does not touch: `PlayerView`'s own bootstrap
  path never re-derives a face-up reveal of the card *identity* for a non-owner the way the live
  `EventRedactor` stream's own `faceUp` gate does, so a reconnecting opponent can still lose a card
  identity he'd already legitimately seen revealed before disconnecting.
- **Gap-fix (post-M11.6, pre-Brood-War)** — closed the inconsistency the previous bullet flagged:
  `PlayerView.blanked`/`hideOwnDeckDrawnStandard` (`src/main/java/engine/view/PlayerView.java`) now
  branch on `faceUp` the same way `EventRedactor` already did, instead of carrying the flag through
  as inert metadata. `blanked` returns the placement untouched (identity included) once `faceUp` is
  set, mirroring `EventRedactor`'s `Event.StandardCardPlaced` case; `hideOwnDeckDrawnStandard` no
  longer hides a `standardFromDeck` card from its own drawer once `faceUp` overrides `BTL-BG-080`'s
  blind draw, mirroring `EventRedactor`'s `Event.CombatCardPlacedFromDeck` case (no owner exception
  at all). `docs/api-reference.md §6`'s "one known, pre-existing exception" caveat is gone — the
  bootstrap/reconnect channel and the live event stream now agree on card-identity visibility for
  every `faceUp` combination. Full history: `docs/plans/gap-fix-reconnect-faceup-card-reveal-plan.md`.
- **Gap-fix (post-M11.6, pre-Brood-War)** — a special Build order's one-resource discount (`SPO-BG-060`)
  was implemented in `BuildDecider` but never *offered*: `LegalCommandGenerator`'s five construction
  enumerators hardcoded `useSpecialDiscount = false` and priced only via `canonicalPayment` (full
  cost), so a player whose only affordable purchases were the discounted ones was shown no
  construction at all and had to pass (reported as sc-boardgame/ui-browser#9). The discount-aware
  `canonicalDiscountedPayment` already existed but was wired only into M11.5's event-card-funded
  purchases. Closed by enumerating the flag the same way `legalPlaceOrders` already enumerates
  `PlaceOrder.special`: a new `LegalCommandGenerator.pricings` offers each construction candidate at
  its full price and — only while the open `Frame.BuildFrame` belongs to a special order with
  `specialDiscountUsed == false` — at one strictly cheaper price claiming the discount (mineral
  preferred, then gas, never both, via the extracted `strictlyDiscountedPayment` that
  `canonicalDiscountedPayment` now delegates to). Never the full price *with* the flag set, which
  would burn the order's one discount for nothing. A one-mineral item discounts to an empty payment
  map — a real payment, and exactly the reported game's case. No `Decider`/`Applier`/state change:
  the rule logic was already correct, only its enumeration was missing.
- **Gap-fix (post-M11.6, pre-Brood-War)** — the same issue's second half (sc-boardgame/ui-browser#9:
  "resource depletion … doesn't give the option to build things"): force mining
  (`RES-BG-070`…`100`, `CORE-BG-130`/`140`) was complete in `decide`/`apply` but never *offered* —
  `LegalCommandGenerator.canonicalPayment` filled every card only to its printed capacity, so no
  payment carrying a force mine ever appeared in `legalCommands` and a player whose reachable cards
  were all fully worked was shown nothing to build. (A client *can* still author one by hand: both
  consoles' payment editor has no upper clamp, and `decide` accepts it — so this was
  undiscoverable, not unreachable.) Closed by treating force mining as part of the collapsed
  payment-*assignment* choice rather than a new degree of freedom: `canonicalPayment` now falls
  back to one `forceMinedPayment` assignment when, and only when, no non-force-mining assignment
  covers that price (force mining is never an advantage at an already-payable price). That
  assignment fills ordinary capacity everywhere first, then takes one force mine per card, then a
  second — so no card is removed from the game while any card can still be force mined without
  being destroyed — and reads each card's headroom straight off `ResourcePaymentQuery.classify`, so
  a permanent resource (`RES-BG-060`) and an already fully-depleted area (`CORE-BG-130`) exclude
  themselves with no special case. The offered-candidate count doesn't grow at all (still at most
  one payment per price, at most two prices per item), and the `SPO-BG-060` full and discounted
  prices fall back independently, so an item can be offered force-mined at full price *and*
  un-force-mined at its discounted price — the choice worth showing. No `Decider`/`Applier`/state
  change.
- **Gap-fix (post-M11.6, pre-Brood-War)** — `UNIT-BG-050`'s physical component-count limit ("a player can
  only field as many of a component as exist") went from a printed-but-uncited catalog field
  (`WorkerDef`/`TransportDef`/`BaseDef`/`ModuleDef`/`UnitDef.componentCount`) to a real,
  centrally-implemented check at every command/effect path that mints a worker, base, transport,
  module, or unit — found via an audit confirming zero call sites read `componentCount()` anywhere
  outside its own record declaration. New `engine.query.ComponentLimitQuery` computes every
  `*InPlay` count live off `GameState` (no tracked/decremented pool field anywhere, so a destroyed
  component's slot reopens for free the moment its destruction event folds) against the printed
  catalog limit. Step 0 gave `UnitId` a real, permanent `(owner, type, index)` shape (dropping
  `Unit.controller` entirely — no base-game mechanic ever changes who controls a unit token; a
  future Mind Control field belongs on `Unit` when Brood War actually needs it) and made unit-index
  assignment per-owner-and-type, matching `BaseId`/`TransportId`'s existing convention, since
  per-owner unit counting needed it. Step 1 wired `BuildDecider.decideBuildWorkers`/
  `decideBuildBase`/`decideBuildTransport`/`classifyModulePurchase` and `EventCardDecider`'s Rich
  Vein worker gift and `grantTransports`. Step 2 closed the last gap, units: `BuildDecider
  .decideBuildUnit` (a second, independent cap alongside `BLD-BG-110`'s area limit — read net of
  nothing, since a tech-required unit's destroy-cost type is always different from its built type)
  and `EventCardDecider.grantUnits` (per distinct `UnitDefId` in a unit-gift option). Five new
  `Rejection` variants (`Worker`/`Base`/`Transport`/`Module`/`UnitComponentLimitExceeded`) all cite
  `RuleId.UNIT_BG_050`, which the coverage dashboard now shows `yes | yes` for the first time. Full
  history: `docs/plans/gap-fix-component-count-limits-plan.md`.
- **Gap-fix (post-M11.6, pre-Brood-War)** — Assist (`KEY-BG-080`/`090`/`100`, `BTL-BG-290`'s exception)
  was modeled backwards since M9.6: a play-area-technology-granted `Ability.GrantsAssist`, when
  Assist is actually a printed, owner-neutral property of a unit type shown on the Faction Sheet
  next to its combat stats — no shipped base-game card ever carried the ability, so in real play no
  unit had ever had Assist. Traced to M9.6's own search: `docs/data/units.csv` had no `assist`
  column at the time, and that absence was misread as "nothing prints Assist" rather than "this
  transcription source is incomplete." Closed by adding the column (`docs/data/units.csv`) and a
  new printed `UnitDef.assist` (`TRUE` for the five base-game units that can target neither ground
  nor flying: Zerg Queen/Defiler, Terran Science Vessel, Protoss High Templar/Arbiter);
  `UnitDef.supportValue` collapses from `Optional<Integer>` to a plain `int` in the same pass, since
  `assist`, not an absent support value, is now the five's real discriminator (dropping `UnitDef`'s
  `SerialProxy` entirely — a plain record serializes natively once nothing on it is `Optional`).
  `Ability.GrantsAssist` and its `HookRegistry`/`HookPoint` plumbing are deleted outright (no
  `permits` clause, so the compiler enforced every consumer update); `BattleQuery.hasAssist`
  narrows from `(GameState, Catalog, PlayerId, UnitId)` to a plain `(Catalog, UnitId)` catalog read,
  and `BattleDecider`'s own `BTL-BG-290` classification drops its now-unused `state`/`defender`
  parameters. The six existing Assist tests were rewritten against real printed assist units instead
  of a synthetic play-area-technology grant, plus two new tests real data now makes reachable
  (a defender fielding nothing but a Queen; the `BTL-BG-290` exception against a second, non-Queen
  assist unit) and a fixture-honesty fix to a Parasite test whose old two-skirmish state was no
  longer legally reachable once Assist stopped being a whole-side grant. No `Command`/`Event`/
  `Rejection`/wire shape changed; `CATALOG_SCHEMA_VERSION` bumped 34 → 35. Full history:
  `docs/plans/gap-fix-assist-printed-unit-property-plan.md`.
- **Gap-fix (post-M11.6, pre-Brood-War)** — `RCH-BG-010`'s friendly-base requirement was enforced at the
  wrong time: `PlanningDecider.placementLegality` refused placing a Research order on any planet
  without a base, when placement legality (`PLAN-BG-040`) never depends on order type — no other
  order type gets one, and Build's own analogous rule (`BLD-BG-040`) is correctly checked only at
  execution. Found via manual testing. Closed by deleting the placement-time check and adding it
  instead to `ExecutionDecider.decideExecuteOrder`'s `RESEARCH` branch: if the player has no
  friendly base on the order's own planet once revealed (lost, or never present — only a friendly
  unit sufficed at placement), `ExecuteOrder` is refused with the same `Rejection.NoFriendlyBase`
  type, reused verbatim at its new call site, leaving `Command.TakeEventCardOption` (`EXEC-BG-050`)
  as the only legal way to resolve that revealed order. No `Command`/`Event`/wire shape changed;
  `LegalCommandGenerator` needed no edit, since both `legalExecuteOrders` and
  `legalTakeEventCardOptions` already brute-force every candidate through `Decider.decide`.
- **Gap-fix (post-M11.6, pre-Brood-War)** — `BLD-BG-040`'s friendly-base requirement was bypassable via
  `BLG-BG-080`'s own base-less exception, reported live (GitHub issue #14: a player built an
  ordinary unit on a base-less planet). `BuildOrderQuery.isReachable` (M10.1) widens
  `BuildStep.UNITS` reachability to `base || (friendly unit && any owned TechRequiredUnitUnlock)`,
  deliberately, so a base-less planet can still open `UNITS` to build an already-unlocked
  tech-required unit — but `BuildDecider.decideBuildUnit`'s ordinary-unit branch, `decideBuildWorkers`,
  and `decideBuildTransport` never re-checked for a real base once the frame sat at `UNITS` for
  that reason instead of an actual base, so *any* construction was accepted, not just the unlocked
  tech-required one. Closed by adding an explicit `OrderPlacementQuery.hasFriendlyBase` check —
  refused with the same reused `Rejection.NoFriendlyBase` type `RCH-BG-010`'s own gap-fix above
  established — to all three: unconditionally in `decideBuildWorkers`/`decideBuildTransport` (which
  have no base-less exception at all), and only in `decideBuildUnit`'s `unlock`-absent branch (the
  `unlock`-present tech-required-unit path is untouched, so `BLG-BG-080` still works as designed).
  `LegalCommandGenerator` needed no edit, same reason as the bullet above. The many `DeciderTest`/
  `EngineTest` fixtures that previously left a `Frame.BuildFrame` sitting at `UNITS`/`UPGRADES` with
  no `Base` entity at all (relying on the frame's step alone, never a real reachability-satisfying
  board) needed a `.base(...)` added to stay representative of a legally-reachable board; three new
  regression tests reproduce issue #14 directly for all three commands. No `Command`/`Event`/wire
  shape changed.
- **Gap-fix (post-M11.6, pre-Brood-War)** — unit-gift Event cards (Scouting Party, Air Support, Invasion
  Preparation, Reinforcements, Flagship) let a player mint a unit of a race other than his own,
  reported live (GitHub issue #17: a Protoss player executed Air Support and gained a Terran
  Wraith). Each design's printed "OR" branches are one per race (e.g. Air Support: "1 free Wraith
  OR 1 free Mutalisk OR 1 free Scout") disambiguating the same effect for whichever race executes
  the card, not a strategic choice among races — no base-game mechanic ever lets a player possess
  a unit outside his own race (`ConstructionQuery.unitTypeUnlocked` gates ordinary construction the
  same way), but `EventCardDecider.grantUnits` never checked it. Closed by rejecting a chosen
  `UnitGiftOption` whose units aren't all the acting player's own race with the existing
  `Rejection.WrongRaceUpgrade` (reused verbatim, citing `RuleId.REGR_BG_140` since no per-card rule
  ID exists to cite instead — the same "no dedicated rule ID" treatment `IllegalEventCardResolution`
  already gets at the same call site), checked first, ahead of the existing area-legality checks.
  `docs/rules.md` gained a `REGR-BG-140` note recording the adopted interpretation.
  `LegalCommandGenerator.legalPlayEventCards` needed no edit — it already validates every candidate
  resolution through a real `Decider.decide` call before offering it. No `Command`/`Event`/wire
  shape changed.
- **Gap-fix (post-M11.6, pre-Brood-War)** — a Technology card whose `TechnologyOutcome` is
  `JoinsCombatDeckAsStandard`/`JoinsCombatDeckAsReinforcement` (`RCH-BG-060`/`070`, e.g. Singularity
  Charge) was permanently unplayable once purchased, reported live (GitHub issue #15: a Protoss
  player held a drawn Singularity Charge card and couldn't play it as a reinforcement card in
  battle). `TechnologyOutcome`'s own doc says "a card that joins the Combat deck *is* a Combat card
  once there," but `catalog.cards().get(id)` keeps returning the printed `CardDef.TechnologyCard`
  forever — a card's catalog entry never changes kind — while every Step 6/7 call site
  (`decidePlaceStandardCard`/`decidePlaceReinforcementCard`, the deck-draw reinforcement-skip
  cascade, `sideResult`/`activeAbilitiesFor`/`splashCandidatesFor`'s value/ability lookups,
  `eligibleCancelSource`, `BattleQuery.abilitiesOf`, `LegalCommandGenerator`'s two Step 6
  enumerators) matched `catalog.cards().get(id) instanceof CardDef.CombatCard.Standard/.Reinforcement`
  directly — true only for a printed Combat card, never a Technology card, so a purchased-into-deck
  tech card was rejected at placement and would have thrown `ClassCastException` had it ever reached
  a cast site. Closed with a new `engine.query.CombatCardQuery` (`asStandard`/`asReinforcement`/
  `abilitiesOf`) that resolves a `CardId` to its effective Combat-card face — native if the catalog
  entry already is one, else synthesized from a `TechnologyCard`'s own `JoinsCombatDeckAsStandard`/
  `JoinsCombatDeckAsReinforcement` outcome — and rewiring every call site above to it instead of a
  direct `catalog.cards().get(id)` type match. No `Command`/`Event`/`Rejection`/wire shape changed.
- **Gap-fix (post-M11.6, pre-Brood-War)** — `RCH-BG-080`'s reshuffle-on-exhaustion only ever accounted
  for the draw pile running out, never the discard pile being empty too, flagged by the user as
  genuinely reachable (not just theoretical): hand-limit discard is deferred to Regrouping Step 9
  (`REGR-BG-180`), so a single round's own draws across several battles/Research orders can put
  every Combat card a player owns into his hand or an active skirmish at once, leaving both piles
  empty mid-draw. `BattleDecider.drawCombatCards`'s reshuffle-then-`remove(0)` would throw
  `IndexOutOfBoundsException` in that state; worse, `decidePlaceCombatCardFromDeck`/
  `decideUseAdaptiveStrategy`'s own reinforcement-skip cascades — which never shrink the pool on a
  non-standard draw, since a discarded reinforcement stays reachable via the next reshuffle — would
  loop forever reshuffling the same cards if the pool held no standard card at all, a genuine hang
  rather than a crash. Closed with two different resolutions matching each call site's shape: the
  four fixed-count entitlement draws funneling through `drawCombatCards` (Battle's own `BTL-BG-040`
  Step 3, `RCH-BG-040`, Consume, `BTL-BG-340`'s healing draw) are automatic/mandatory game-flow
  consequences, so the draw is simply capped short of the requested count (possibly zero) instead
  of refused — `Event.CombatCardsDrawn` already carries the real post-draw hand/piles, so no new
  event field was needed; the two "find a standard card" searches back genuine player commands
  (`Command.PlaceCombatCardFromDeck`'s `BTL-BG-080` deck-play, `Command.UseAdaptiveStrategy`), so
  each is refused up front via a new shared `Rejection.NoStandardCombatCardRemaining` (citing
  `RuleId.RCH_BG_080`, no dedicated ID) whenever a new `anyStandardCardReachable` membership check
  finds no standard card anywhere in the combined draw/discard pool — checked once for the single
  deck-play draw, and once per iteration for Adaptive Strategy's own two sequential draws, since
  finding the first candidate removes a real standard card from the pool the second draw searches
  next. `docs/rules.md` gained an `RCH-BG-080` note recording the adopted interpretation.
- **Gap-fix (post-M11.6, pre-Brood-War)** — `SPO-BG-110`'s special-Research "place one of its Technology
  cards directly into his hand" let the engine pick which physical copy, always the lowest-index
  one, rather than the player, reported live (GitHub issue #16: a Yamato Gun purchase gave no way to
  choose which of its two copies went to hand). The two-plus physical copies of a purchased design
  are not fungible — e.g. Yamato Gun's own two copies carry major attack 9 vs. 10 — so `Decision 9`'s
  "no player choice among fungible copies" precedent, correctly applied elsewhere (drawing Combat
  cards, `RCH-BG-050`'s single-payment multi-copy purchase), didn't actually hold for `SPO-BG-110`'s
  one-of-many selection. Closed by adding `Command.ChooseSpecialResearchCapability.card` (`Optional
  <CardId>`, empty for `DRAW_EVENT_CARD`, naming a member of `Frame.ResearchFrame
  .purchasedCombatDeckCards` for `TECH_CARD_TO_HAND`) and a new `Rejection.InvalidTechCardChoice` for
  a card that doesn't fit its `choice`; `LegalCommandGenerator` now offers one `TECH_CARD_TO_HAND`
  candidate per purchased copy instead of trying the enum value alone. `docs/rules.md` gained an
  `SPO-BG-110` note recording the adopted interpretation.
- **Gap-fix (post-M11.6, pre-Brood-War)** — Informant/The End Draws Near could be shown no legal
  command at all for their own recursive branch, reported live as an Accelerated Progress symptom
  (GitHub issue #23: a player couldn't play a drawn Accelerated Progress). `EventCardDecider
  .resolveCard`'s recursive designs (Accelerated Progress's own drawn card, Informant's stolen card,
  The End Draws Near's "execute another") thread the *whole* `Command.PlayEventCard.resolutions` map
  through every nested call, keyed by whichever card is being resolved at that instant — so a legal
  command needs an entry for that nested card too, not just the top-level one.
  `LegalCommandGenerator.legalPlayEventCards` never enumerated one, so every attempt to play such a
  card was tried with an empty `resolutions` map — legal only when the recursively-reached card
  happened to need no resolution of its own, refused by `decide` otherwise. Closed with a new
  recursive `LegalCommandGenerator.recursiveEventCardResolutions` **for the two designs where the
  recursive target is already visible to the querying player** — Informant's target sits face-up in
  an opponent's `InPlayArea` (`EventCardLocation`'s own Javadoc: "fully public"); The End Draws
  Near's target is one of the player's own other held cards. It mirrors `resolveCard`'s own event
  order exactly — folding `Event.EventCardExecuted` via `Applier.apply` as it descends, rather than
  probing against one static, unmutated `state` — which is what makes the recursion provably
  terminate: each recursive target is drawn from a pool (whichever cards are currently
  `Revealed`/`InPlayArea`) that the very same fold shrinks the same way the real engine's own state
  evolution would, so a card already used earlier in the chain can never be reoffered as a later
  target (without this, a mutual "The End Draws Near" pair, each offering to execute the other,
  would recurse forever against a state that never stopped presenting the same candidate).
  **Accelerated Progress's own recursive target — `state.eventDeck()`'s top card — is deliberately
  excluded from this fix**, caught in review before it shipped: an early version also recursed into
  it, but the Event deck's order is genuinely hidden info (`PlayerView` blanks it), and
  `docs/architecture.md`'s own "`legalCommands` returns... for the player currently asking" line
  means anything a candidate `Command` names is handed straight to that player — so naming the real
  drawn card's id there would have leaked it before he'd drawn anything, a strictly worse defect than
  the one being fixed. Accelerated Progress itself is still not offered whenever its drawn card would
  need a resolution (the original, narrower symptom the report actually hit) — a real fix needs a
  genuine two-command "reveal via event, then resolve" flow (following `Frame.BattleFrame
  .pendingAdaptiveDraw`'s own precedent), left open rather than attempted under this gap-fix's scope.
  No `Command`/`Event`/`Rejection` shape changed — `resolutions`' contract was already documented this
  way (`docs/api-reference.md`'s `PlayEventCard` row); only its (partial) enumeration was missing.
- **Gap-fix (post-M11.6, pre-Brood-War)** — closed the above bullet's own left-open half: Accelerated
  Progress is now genuinely playable whenever its drawn card needs a resolution, via the real
  two-command flow that bullet called for rather than a same-command workaround. `EventCardDecider
  .resolveDrawsAndExecutesTopEventCard` no longer recurses into `resolveCard` at all — it draws
  `state.eventDeck()`'s top card and stops, emitting a new `Event.EventCardDrawnForImmediateExecution
  (PlayerId player, EventCardId card)` (`card` present only for `player`, the same asymmetric
  redaction `EventCardsRevealedToOwner` already gets) into a new `EventCardLocation
  .DrawnForImmediateExecution(PlayerId player)` — deliberately distinct from `Revealed` since the
  drawn card is never optional (no `Command.DeclineEventCards` target) and never independently
  playable via an ordinary `Command.PlayEventCard`. A new `Command.ResolveDrawnEventCard(PlayerId
  player, EventCardId card, Map<EventCardId,EventCardResolution> resolutions)` is the only legal way
  to finish it — by the time `legalCommands` offers it, the reveal has already happened, so
  `LegalCommandGenerator.legalResolveDrawnEventCard` can safely reuse the very same
  `recursiveEventCardResolutions` the previous bullet built, exactly as safe here as it already was
  for Informant/The End Draws Near. If the resolved card turns out to be itself another Accelerated
  Progress (or an unresolved "The End Draws Near"), this pauses again the same way, so a chain plays
  out over as many `ResolveDrawnEventCard` commands deep as it recurses — proven by rewriting the
  existing M11.6 nesting-proof test across the now-multiple commands it actually takes. A new derived
  `EventCardTurnQuery.pendingRecursiveResolution(state, player)` names the pending card (no new
  `Frame.RegroupingFrame` field — "derive, don't store," the same shape `currentPlayer`/
  `activeStrategyCard` already use), and `currentPlayer` itself now also treats a pending resolution
  as keeping its owner on the clock even while he holds no ordinary `Revealed` card. An ordinary
  `Command.PlayEventCard`/`DeclineEventCards` is refused (new `Rejection
  .RecursiveEventCardResolutionMustBeResolvedFirst`) for the whole time a resolution is pending — Step
  8 stays paused on that one player, mirroring the existing "The End Draws Near must be played first"
  precedent; a `ResolveDrawnEventCard` naming the wrong card (or submitted with nothing pending) gets
  the new `Rejection.NoRecursiveEventCardResolutionPending`. A `decidePlayEventCard`/
  `decideResolveDrawnEventCard`-shared `finishEventCardTurn` helper closes out a Step 8 turn (force-
  discard leftover held cards, the End-Game Victory check) only once nothing is left pending, replacing
  `decidePlayEventCard`'s own inline tail logic — proved equivalent to the original (the pre-command
  `held` snapshot it used to filter against turns out to be redundant with a fresh
  `heldRevealedCards` read, and the win-check's own `anyEndDrawsNearExecuted` gate is redundant with
  the `commonPlayAreaCount` threshold it was gating, since that count only ever changes via an
  executed "The End Draws Near" card). Also closed, incidentally, while already touching the draw
  site: the pre-existing, previously-unreachable `state.eventDeck().get(0)` crash risk on an exhausted
  Event deck, via a new defensive `Rejection.EventDeckExhausted` (no base-game mechanic reshuffles the
  Event deck, so this stays presently unreachable in practice — a bounds check, not a new reshuffle
  design). `docs/api-reference.md` updated throughout: the `PlayEventCard`/`ResolveDrawnEventCard`
  command rows, the three new `Rejection` rows, the new `Event`/`RedactedEvent`/`EventCardLocation`
  rows, and the M11.6 narrative section's own now-inaccurate "Accelerated Progress reuses the ordinary
  `Event.EventCardDrawn` shape" line, corrected in place rather than left to rot.
- **Gap-fix (post-M11.6, pre-Brood-War)** — Terran's Science Vessel is a Detector unit by printed
  Faction Sheet trait (`KEY-BG-040`) with no card involved, but the engine only ever modelled
  Detector as something a card/module *grants* (`Ability.GrantsDetector` and its conditional
  siblings) — `docs/rules.md` didn't even record a rule for Science Vessel's own trait. Rather than
  a one-off fix, this introduced a reusable catalog mechanism: a new `Ability.Innate` marker
  sub-interface (narrowing which `Ability` variants may be attached directly to a unit type) and a
  new `UnitDef.abilities: PVector<Ability.Innate>` field (empty for every unit except Science
  Vessel, `[Ability.GrantsDetector()]`), folded by `BattleDecider.activeAbilitiesFor` into the same
  pooled, `HookPoint`-classified ability list a card/module grant already contributes to — so
  `hasActiveDetector`/`isCloakedAndUndetected` needed zero changes. This directly revises
  `docs/brood-war-plan.md`'s Decision D4, which had already anticipated this category of gap (BW's
  own Cloaking/Sacrifice/Collateral Damage unit traits) but picked plain `boolean` fields instead,
  citing the Assist gap-fix as precedent; shown the conflict, the user chose the `Ability.Innate`
  route instead, since Detector (and prospectively Cloaking) already has a real `Ability`/
  `HookPoint` shape and consumer that a plain boolean would bypass — unlike Assist, which really was
  dead-code-behind-an-ability with zero real producers. D4 now splits the vehicle per trait:
  Cloaking (`KEY-BW-250`) is expected to extend `Ability.Innate`'s `permits` list when the keyword
  milestone lands it; Sacrifice/Collateral Damage's own vehicle was left an open call for that
  milestone, since neither fires at a timing any existing `Ability`/`HookPoint` shape covers today.
  `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 35 → 36. Full history:
  `docs/plans/gap-fix-detector-innate-unit-ability-plan.md`. **Partly superseded by the post-data
  Brood War plan revision:** the real `bw_units.csv` shows *no* unit prints Collateral Damage, so it
  is card-granted only and never touches `UnitDef`; Cloaking (Lurker, Dark Templar) and Sacrifice
  (Infested Terran, Scourge) are the only printed traits, and only Sacrifice's vehicle is still open.
  That milestone is now **BW8**, not BW7 — the plan renumbered.

**BW1 — Component data & catalog schema.** The first Brood War milestone (`docs/brood-war-plan.md`,
not this file's own base-game M-numbering): the Brood War component library and catalog schema, with
zero base-game behavior change. New catalog types — `ComponentAvailability` (BASE_ONLY/BOTH/
BROOD_WAR_ONLY, added to `UnitDef`/`PlanetDef`/`BuildingDef`/every `CardDef` variant via
canonical-plus-convenience-overload, so every existing base-game call site needed no change),
`AreaDef`/`AreaRestriction` (`PlanetDef.areas` replaces the old parallel `areaCount`/
`conquestPointValues`/`unitLimitPerArea` lists; those three survive as derived, non-exported instance
methods rather than being deleted, to avoid rewriting ~40 existing read call sites), `FactionSheetDef`
(consolidates seven old per-faction/per-race `Catalog` fields into `Catalog.factionSheets`/
`broodWarFactionSheets`, two parallel maps rather than a `(Faction, RuleSource)`-keyed one since
`engine.catalog` may not depend on `engine.rules`; `engine.query.FactionSheetQuery` is the new single
read point), and `InstallationDef`/`InstallationDefId` (one real entry, the Infested Command Center —
Cerebrate/Overmind/Warp Gate wait for their own Leadership card, BW3/BW4). `BuildingDef.unlocksUnits`
pluralized (Finding F3, Brood War building levels can show more than one unit image);
`TechnologyOutcome.PermanentPlayAreaEffect.unlock` pluralized from `Optional` to `PVector` (Finding
F4, two Brood War cards each unlock two units) — `PVector`'s native `Serializable`-ness let the old
`SerialProxy` be deleted outright. Real component data: 8 new units (Lurker/Infested Terran/Devourer,
Medic/Valkyrie, Dark Templar/Corsair/Dark Archon — Lurker/Dark Templar's printed Cloaking trait,
`KEY-BW-250`, reuses `Ability.GrantsCloaking` now also marked `Ability.Innate`, so `BattleDecider`
needs no new plumbing once Brood War battles exist), one Brood War stat overlay (Protoss Archon only —
Scourge's own delta, Sacrifice, is deferred to BW8, D4's own call), 6 new planets with real `AreaDef`
data (confirming Decision D9's own 3-strategic/3-not prediction exactly), 8 new/replacement building
levels, and 3 Brood War tech-required-unit-unlock cards (Lurker Aspect, Guardian And Devourer Aspect,
Summon Archon and Dark Archon — real catalog data but deliberately not wired into any faction's
playable card pool yet, unlike the rest of the 92-card Brood War library, which stays BW9/BW11's job
entirely). `OrderType` gains `STAR`, `ModuleType` gains `DEFENSIVE`/`ASSIST`/`OFFENSIVE` (schema only,
no behavior until BW5/BW7). A pre-existing base-game naming bug was fixed in passing: the catalog's
own `PROTOSS_ROBOTICS_BAY_1` was really "Robotics Facility" (per `docs/rules.md`'s base-game table),
renamed to `PROTOSS_ROBOTICS_FACILITY_1` to free up the name for Brood War's own, genuinely different,
two-level Robotics Bay. `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 36 → 37. Coverage gained
exactly the 8 rule IDs the plan's own "Rules:" line names (`SET-BW-005/006/007/009`, `BLG-BW-095/097`,
`MOB-BW-125`, `UNIT-BW-015` data half) — several plan bullets read more broadly than that line (full
Sacrifice modeling, `LeadershipCardDef`, `SET-BW-008`, `SPO-BW-037`'s behavior) and were deliberately
deferred to the milestone that actually needs them, each recorded with its own reasoning.
**Standalone fix, same session:** the initial "zero base-game behavior change" claim was checked by
running the full suite but not by auditing every *wholesale* catalog-map enumeration; asked to
double-check, three real leaks turned up and were closed — `SetupDecider.drawPlanets`'s planet pool,
`ConstructionQuery.unitTypeUnlocked`'s building scan (several Brood War replacement levels share
their base-game predecessor's own `(track, level)` while unlocking one extra unit — Barracks
III→Medic, Gateway III→Dark Templar, Starport II→Valkyrie, the new Robotics Bay I→Corsair), and
`BuildDecider.classifyBuildingPurchase` (no availability check at all before). New `ComponentAvailability
.reachableUnder(boolean)` is the shared fix; new `Rejection.ComponentNotAvailableUnderRuleset` is the
milestone's first new `Rejection` variant (wire manifest regenerated). **Second standalone fix, same
session:** those three call sites each hand-rolled the same `.filter(reachableUnder(...))` predicate
inline — asked whether this could be centralized so decider code never branches on `Ruleset.broodWar()`
itself, a design change pre-filtering `Catalog` per ruleset at game creation was considered and
explicitly rejected (it would reverse `docs/architecture.md §10`/`§11`'s "one ruleset-independent
instance" design and break the existing `Decider`-level test pattern of one shared full-catalog
fixture with `Ruleset` toggled per test). Closed instead with a new `HasAvailability` marker interface
(`PlanetDef`/`BuildingDef`/`UnitDef`/`CardDef`) and `engine.query.CatalogAvailabilityQuery`
(`reachable`/`isReachable`, plus `GameState`-resolving overloads mirroring `FactionSheetQuery`'s own
shape) — now the one place every D2a availability check reads through; see `docs/brood-war-plan.md`
§3 Decision D2 for the standing rule this establishes for future call sites. Full history:
`docs/plans/bw1-component-data-catalog-schema-plan.md`.

**BW2 — Resource tokens & the payment refactor.** The expansion's one wire-contract break, done
early per D8's own "data revision" (Storage Facilities, a Stage I Leadership card, needs tokens to
exist before Brood War Setup can resolve). New `engine.command.Payment(Map<ResourceCardId,Integer>
workers, Map<ResourceType,Integer> tokens)` record replaces the bare worker-only map on **ten**
payment-carrying shapes, not the plan's originally-named seven — `Command.UseIndustrialStrategy`
(M11.2) and `EventCardResolution.PurchaseBuildingOrModuleChoice`/`PurchaseTechnologyChoice` (M11.5)
carry the identical shape and were migrated in the same pass rather than left inconsistent. `Player`
gains a trailing `PMap<ResourceType,Integer> resourceTokens` (empty for every base-game player);
`BuildDecider.classifyPayment` validates `payment.tokens()` against it (new `Rejection
.InsufficientResourceTokens`) and folds a token spend into the same mineral/gas total a discount
already reduces, so the two combine freely; `ResourcePaymentApplier` decrements the tokens fold;
twelve `Event`/`RedactedEvent` shapes gained a new `tokensSpent` field alongside their existing
`payments`; `LegalCommandGenerator` offers a token-assisted `Payment` alongside the worker-only one
for every construction/purchase command (not yet for the two card-funded-grant `EventCardResolution`
choices — deliberately deferred, unreachable until BW3/BW9/BW11 actually grant a token). No
`Ruleset.broodWar()` branch anywhere in this path: a base-game player's `resourceTokens` is
structurally always empty, so the "more than held" check alone keeps tokens unreachable there.
`RES-BW-105` is the milestone's own new rule-ID citation. Full history:
`docs/plans/bw2-resource-tokens-payment-refactor-plan.md`.

**BW3 — Leadership framework, the Brood War Setup path & 15 Stage I cards.** The largest Brood War
milestone so far, split into 11 tracked sub-milestones (BW3.1–BW3.11, each its own commit) plus this
close-out. **BW3.1** landed Decision D11's `UnitLocation` sealed type (`Unit(id, location)` replacing
`Unit(id, planet, areaIndex)`, `InArea`/`HeldOnLeadershipCard`) with a full reader audit — no producer
yet. **BW3.2** landed the Leadership catalog framework — `LeadershipCardId`/`LeadershipCardDef`/
`LeadershipCardEffect` (a new sealed hierarchy mirroring `EventCardDef`/`EventCardEffect`), all 42
real cards transcribed, `Catalog.leadershipCards` (20th component, `CATALOG_SCHEMA_VERSION` 37→38).
**BW3.3** built Decision D3's simultaneous secret choice (`PendingLeadershipChoice`, stored-and-
redacted rather than commit/reveal; `Command.ChooseLeadershipCard`; `Player.chosenLeadershipCards`/
`leadershipCardsInPlayArea`). **BW3.4** wired it into Setup (`SetupStep
.CHOOSE_STAGE_I_LEADERSHIP_CARDS`, `SET-BW-075`, between `ASSEMBLE_EVENT_DECK` and `DRAW_PLANETS`)
plus real (not just data-marked) `SET-BW-006`/`007`/`009`/`065` deck/token assembly and `GAL-BW-145`'s
starting-roster-from-Leadership-card sourcing. **BW3.5** wired it into Regrouping as a new Step 5
(`RegroupingStep.CHOOSE_LEADERSHIP_CARDS`, `REGR-BW-107`, skipped once already chosen for the reached
stage) and closed `WIN-BW-045` (Special Victory gated on holding the chosen SV-trait card). **BW3.6**
built Decision D12's order-reveal reaction window (`Frame.ExecutionFrame.pendingOrderRevealReactions`,
`Command.DeclineOrderRevealReaction`), ahead of its only BW3 consumer (Conclave Fleet, BW3.11).
**BW3.7**/**BW3.8** closed the six Special-Victory-trait cards (no new mechanism — an emergent
property of BW3.2–BW3.5) and the two permanent-resource cards (Endless Hunger, Orbital Platform —
`LeadershipChoiceQuery.grantedPermanentResources`, no new state, a widened `ResourcePaymentQuery`/
`WinQuery`). **BW3.9** closed the three Setup-flow cards: Forward Planning (`GrantsSecondStartingBaseOnePerPlanet`
— repeated `Event.BaseDecisionPending`, `Rejection.ForwardPlanningBaseIsMandatory`), Glimpse Of The
Future (`ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute` — cross-player
`Command.PlaceZAxisRoute`, `Event.StartingForcesPlaced` widened to `Map<TransportId,RouteId>
transports`), and Emperor Arcturus I (F15 — a new `engine.state.LeadershipCardResolution` sealed
hierarchy, resolved eagerly within the same `ChooseLeadershipCard` command that closes the roster;
hand-picked planets reuse `Event.PlanetsDrawn`; a first-player reassignment emits `Event
.FirstPlayerReassigned`; `SetupDecider.drawPlanets` skips an already-dealt player and excludes his
planets from its own pool). **BW3.10** closed Storage Facilities and Riches Of Aiur, the two designs
needing a genuinely new recurring-per-Regrouping-Phase-choice mechanism: two more `Frame
.RegroupingFrame` gating rosters (`pendingResourceTokenChoices`/`pendingUndepleteChoices`, mirroring
`pendingStrategyChoices`'s own cascade-blocking shape — an un-gated command could otherwise never get
a window to fire, since Steps 1–7/Step 10 can resolve a whole Regrouping Phase automatically with zero
real commands in between), `Command.ChooseRegroupingResourceTokens`/`UndepleteResourceCards`, and
Riches Of Aiur's own opponent-depletion-immunity read-site gate in `EventCardEffect.DepleteAreas`'s
resolution. **BW3.11** closed the milestone with the two off-board (D11) cards — Covert Operations
(mandatory initial "place 3 Ghosts on this card" via `Event.UnitsMintedOnLeadershipCard`; `Command
.MoveUnitsFromLeadershipCard` during the holder's own Mobilize order) and Conclave Fleet (D12's real
first consumer via `Command.UseConclaveFleetReaction`, starting with nothing on the card at all) —
plus a shared build-redirect, `Command.BuildUnitOntoLeadershipCard` (`BuildUnit` with `areaIndex`
replaced by `card`, reusing `BuildDecider`'s own preconditions — now package-private — minus the
tech-required-unit destroy-cost path, deliberately cut). **BW3 is complete: all 15 in-scope Stage I
cards are implemented** (The Overmind, Warp Gate, The Sons Of Korhal wait on BW4/BW5; all Stage
II/III cards on BW10/BW11). `docs/api-reference.md` updated throughout for the full contract surface
this milestone added. Full history: `docs/plans/bw3-leadership-framework-setup-plan.md`.

**BW4 — The Brood War board: unit-limit areas & installations.** `UNIT-BW-015`/`017` (ground/flying
area restriction) enforced at every unit-minting/-moving entry point via a new
`engine.query.AreaRestrictionQuery`; a new `Installation` state entity
(`InstallationId(owner, type, index)`, mirroring `UnitId` rather than `Base`'s own `BaseId` since a
player can hold more than one installation type at once) lives on a new `GameState.installations`
map, with `INST-BW-010`'s one-base-or-one-installation-per-area cap
(`ConstructionQuery.hasBaseOrInstallationInArea`) and F8's audit widening every "controls an area"/
"enemy present" query (`isEnemyArea`/`otherControllerInArea`/`hasFriendlyPresenceInArea`/
`isEmptyArea`) to recognize an installation alongside a base, while deliberately keeping Resource-
card gain/loss and `WIN-BG-090` elimination base-only (`INST-BW-020`: an installation "doesn't
function as a base"). `REGR-BW-025` destroys an installation at Regrouping Step 1 exactly like a
base. Closed out with the milestone's own two Stage I Leadership cards: The Overmind (a new
`Frame.SetupFrame.pendingInstallationDecision`/`Command.PlaceInstallation` mechanism places the
token after starting units; while it's on the board, its holder gains 1 conquest point the instant
each Regrouping Phase opens — riding alongside `Event.RegroupingPhaseBegan` itself, not Step 5's own
tally, so this round's own Step 1 destruction can never retroactively cancel it) and Warp Gate (same
placement mechanism, plus a new `Frame.RegroupingFrame.pendingWarpGateRelocationChoices` roster and
`Command.UseWarpGateRelocation`/`DeclineWarpGateRelocation` for its own end-of-Regrouping "move units
sharing this area" option — an ordinary on-board relocation, not a D11 off-board card holding).
**Every one of the 18 Stage I Leadership cards is now authored except The Sons Of Korhal (BW5).**
`docs/api-reference.md` updated throughout — it hadn't been touched since before BW3, so this pass
also closed two small pre-existing drifts found along the way (`RegroupingPhaseBegan`'s own row was
missing Storage Facilities' `pendingResourceTokenChoices` field; the JSON export example still
quoted schema version 37). Full history: `docs/plans/bw4-board-installations-plan.md`.

**BW5 — Special orders reworked: the pool, strategic areas & the Star order.** Replaces the base
game's R&D-module placement gate with the Special Order Pool. `Player.specialOrderPool` (a
per-type count, gold tokens returned from execution rather than to unused supply) plus
`SpecialOrderQuery` (`controlsStrategicAreaOn`/`poolCapacity`/`poolSize`/`executesAsSpecial` — D6's
query, unifying a genuinely gold order, a strategic-area-promoted ordinary order, and D13's Star
order behind one capability check every `SPO-BG-050`…`110` call site now reads) landed in BW5.1.
BW5.2 added `EXEC-BW-055`'s execution-time gate in `ExecutionDecider.decideExecuteOrder`
(`Rejection.SpecialOrderPoolExhausted`), `Event.OrderReturned`'s new `toSpecialOrderPool` field,
and `REGR-BW-105`'s Regrouping Step 4 pool-return sibling (`Event.SpecialOrdersRetrievedFromPool`).
BW5.3 gave `OrderType.STAR` (Mengsk-only) its first real behavior — an execution-time choice of
effective type (`Command.ExecuteOrder.starEffectiveType`) and an independent choice of whether to
treat it as special (`starTreatAsSpecial`, `Event.StarOrderTreatedAsSpecial`,
`Frame.ExecutionFrame.starTreatedAsSpecial`) — dispatching through the existing Build/Mobilize/
Research branches rather than a fourth code path, and closed a real pre-existing gap found along
the way (Finding G1: a Mengsk player could place a Star order without ever having chosen The Sons
Of Korhal, the Stage I Leadership card that actually grants it; new
`Rejection.NoStarOrderTokenGranted`). The Sons Of Korhal's own `LeadershipCardEffect
.GrantsStarOrderToken()` closes the milestone's Stage I completeness gate — **all 18 Stage I
Leadership cards are now authored for all six factions.** BW5.4 widened `legalCommands`'
`ExecuteOrder` enumeration for a revealed Star order to the full `starEffectiveType` ×
`starTreatAsSpecial` cross product. BW5.5 closed the milestone with a clean `./gradlew verify` and
a standing-conventions self-review (rule-ID citations, purity, BG/BW no-op proofs, `docs/api-reference.md`
currency) — no defects found. Full history: `docs/plans/bw5-special-order-pool-plan.md`.

**BW6 — The Defend order & guard tokens.** `Command.UseDefendOrder` (Decision D7) resolves the
one-per-Planning-Phase Defend token immediately into a friendly area, pushing a new sibling frame
— `Frame.DefendFrame`, above the open `Frame.PlanningFrame` rather than an `ExecutionFrame` (F6's
own resolution: a distinct frame, not a widened `Frame.MobilizeFrame`, since a Defend order never
has an `OrderId`) — without touching `pending` itself; `PLAN-BW-055`'s own adopted interpretation
keeps the acting player at `pending.get(0)` for the whole sequence, consuming his turn only once
`Command.PassDefendMoveUnits` places the guard token and runs the shared turn-advance-or-phase-end
tail (`PlanningDecider.planningTurnTail`, extracted from `Command.PlaceOrder`'s own last-placement
case). `Command.MoveUnitForDefend`/`TransportUnitForDefend` reuse `MobilizeDecider
.decideDestination` (widened to take `(planet, movedThisOrder)` instead of a concrete frame) with
the destination fixed to the frame's own `areaIndex` — `DEF-BW-030`'s own narrower-than-Mobilize
restriction. New `GuardTokenId`/`GuardToken` entities (mirroring `Base`/`BaseId`,
`GameState.guardTokens`), gated by a genuinely shared 12-token box supply
(`Catalog.guardTokenComponentLimit`, `ComponentLimitQuery.guardTokensInPlay`) rather than a
per-owner count. `Command.UseGuardToken` (`BTL-BW-035`/`DEF-BW-060`) is a new Step-2
start-of-battle option installing the same `Ability.GrantsBattleWideBonus(0, 2)` shape Flawless
Defense Plan already grants onto `Frame.BattleFrame.battleWideBonus` — `DEF-BW-060`'s "no
combining" clause holds for free from `BTL-BG-030`'s existing one-Step-2-action-per-side cap (F9).
`DEF-BW-070`'s loss-of-control discard rides Regrouping Step 1's existing unguarded-base/
installation trigger (`RegroupingQuery.hasEnemyUnitInArea`), recorded as an adopted-interpretation
note in `docs/rules.md`. **All 9 rule IDs in scope (`DEF-BW-010`…`070`, `PLAN-BW-055`,
`BTL-BW-035`) are implemented and tested.** Full history:
`docs/plans/bw6-defend-order-guard-tokens-plan.md`.

**BW7 — The new modules.** `MOD-BW-110`'s three new module types, each with a real, tested effect
and each unreachable under a base-game ruleset (`ModuleDef` now implements `HasAvailability`,
closing an accidental gate BW1 left open). **BW7.1** Defensive: `Command.UseDefensiveModule`
(`MOD-BW-120`/`BTL-BW-065`) lets the battle's own defender, once per battle after match-ups are
made, swap two of his own non-Assist units between skirmishes — entering a front-line is refused
unless the opposing front-line unit can target the entering type (`CombatValueRules.canTarget`,
reused verbatim). **BW7.2** Assist: `MOD-BW-130`'s two independent, stackable clauses — a resident
Assist unit never counts toward its area's unit limit (`ConstructionQuery.assistModuleDiscount`,
reaching every area-unit-limit call site: Build, Mobilize, Recall, Event/Leadership-card unit
placement, retreat/cloak-withdrawal destinations) and a single *arriving* Assist unit is exempted
from `MOB-BG-090`'s attacker allowance once per Mobilize order
(`Frame.MobilizeFrame.assistModuleUsedThisOrder`) — no new `Command`/`Rejection`, only which raw
count each check compares against the unchanged printed limit. **BW7.3** Offensive:
`Command.TransportUnit`'s trailing `useOffensiveModule` flag (`MOD-BW-140`/`MOB-BW-135`)
unconditionally overrides `MOD-BG-060`'s Limited Orbital Defense block when transporting into an
area containing an enemy base, and mandates destroying each transport used
(`Frame.MobilizeFrame.offensiveModuleTransportsUsedThisOrder`, resolved as an
`Event.TransportDestroyed` batch at `Command.PassMobilizeStep`). **BW7.4** closed the milestone
with a clean `./gradlew verify` and a standing-conventions self-review — no defects found; **all
three module types are implemented and tested; BW7 is complete.** Full history:
`docs/plans/bw7-new-modules-plan.md`.

**Rule coverage drifts every milestone — don't trust a number in prose.** Run `./gradlew
ruleCoverage` (or read `build/reports/rule-coverage/coverage.md`) for the current count instead of
this doc's last snapshot.

## Tech stack (decided)

- **Java 21+** — the design leans hard on `record` types (dumb immutable entities),
  `sealed interface` + pattern-matching `switch` (exhaustive handling of every `Command` /
  `Event` / `Frame`), so these are non-negotiable. See `docs/architecture.md §2`.
- **Gradle with the Kotlin DSL** (`build.gradle.kts`).
- **JUnit 5** for tests.
- **PCollections** for the normalized state maps — *persistent* (structure-sharing immutable)
  collections, so consecutive game states share structure instead of deep-copying on every
  micro-step of combat. This is a deliberate choice over Vavr: the engine models
  optionality/errors with its own sealed types (the typed `Rejection` hierarchy), so Vavr's
  functional wrappers would be redundant; PCollections does just the one job the design needs.

## Non-negotiable properties

Every change must preserve these (from `docs/architecture.md §1`):

- **Deterministic** — `reduce` is a pure function; no I/O, never mutates its input. All
  randomness flows through a **seeded `Rng` carried in state**, never `Math.random()` or
  ambient randomness.
- **Serializable** — state is normalized, ID-keyed records; **all cross-entity relationships
  are IDs**, never object references. No entity holds a pointer to another entity.
- **Replayable** — the command log re-folds through the reducer to regenerate state.
- **Per-player visibility** — hidden info is stripped on the way out by the view projector, not
  handled in the reducer. The reducer always operates on full state.
- **All domain logic lives in `decide`; `apply` is a mechanical fold.** `decide` is the only
  place a rule is evaluated, and it must emit events expressive enough that a client *could*
  update its UI from the event alone, without recomputing any game logic itself — this is a
  bar for event *expressiveness*, not a mandate that a future client's rendering must be
  event-sourced rather than treating the redacted view (`docs/architecture.md §6`) as its
  source of truth and events as animation cues; that consumption choice is deferred to the UI
  milestone. `apply`/`Applier` may
  only install what an event already carries — no query call that evaluates a rule (classifies
  an outcome, computes "who's next", judges whether a threshold was crossed) may live inside
  `apply`. If `apply` needs a fact like that, `decide` computes it first and puts it on the
  event. See `docs/architecture.md §3.1`.

**This list is absolute.** None of these five may be relaxed, worked around, or quietly
narrowed "just for this milestone" — not by inventing an exception, not because a shortcut is
more convenient, not even if existing code already violates one (flag the violation instead of
matching it). The only way any of these is ever set aside is if the user explicitly asks to
relax this specific property, in this specific instance, after being told what breaks. Silence,
an ambiguous request, or "the user probably wants this to ship faster" is never consent. If you
are about to write code that would violate one of these, stop and ask first.

## Conventions (uphold on every milestone)

These are the standing rules from `docs/implementation-plan.md §2`:

- **Rule-ID traceability.** Every reducer branch, rule predicate, and effect handler cites the
  rule ID(s) it implements; every test is tagged with the ID(s) it exercises. The mechanism is
  a **generated/checked `RuleId` enum** (one constant per ID in `docs/rules.md`), and IDs
  are **cited by passing those typed constants around in code** — into typed `Rejection`s
  (e.g. `new NoFriendlyPresence(RuleId.PLAN_BG_040)`, as in `docs/architecture.md §3`), into handler
  registrations, and referenced by value in tests. A **coverage report** cross-checks the enum
  against `rules.md` and reports which IDs have an implementation reference and a test — this is
  the project's progress dashboard. Prefer the typed constant over a bare string or comment so
  a typo won't compile.
- **Purity discipline.** No I/O in `reduce`; no mutation of inputs; randomness only through the
  in-state `Rng`.
- **Layered tests:** (1) unit tests per rule ID against `Decider.decide` — the completeness
  backbone; (2) property tests via `legalCommands` — every offered command is accepted and every
  accepted command was offered, plus "state stays serializable-and-reloadable after every
  command"; (3) golden replay tests — a recorded command log folds to a known final state; (4)
  apply-fold tests against `Applier.apply` — given a state and an event, the exact expected next
  state, independent of whether `decide` would ever legally produce that event
  (`docs/architecture.md §3.1`).
- **Serialization is proven continuously.** Every new state shape gets a round-trip
  (serialize → deserialize → equals) test in the same milestone that introduces it.
- **BG/BW as config from day one.** Even while only the base game is implemented, handlers gate
  on `Ruleset` (see `docs/architecture.md §7`) rather than hard-coding base-game assumptions, so the
  Brood War plan (`docs/brood-war-plan.md`) is a data/flag merge, not a rewrite.
- **`legalCommands` is a testing instrument, not an afterthought.** Implement it alongside each
  phase; it powers the property tests above and makes bots/UI free later.
- **Event granularity: split only on evidence, not speculation.** Before bundling several facts
  into one `Event` record (or leaving them bundled), check whether `docs/rules.md` already
  names a second rule ID or a concrete future milestone that needs part of the fact
  independently — with a different value, or no value, for the rest. Split along that seam when
  such evidence exists (e.g. `Event.EventCardDrawn`'s `next` field duplicates
  `Event.OrderExecuted`'s, and the future Research order's `RCH-BG-030` draw needs the bare card
  fact without either `next` or `EXEC-BG-050`'s order-forfeiture field — real, named evidence to
  extract a shared turn-advance event and slim the draw event down). Do not atomize a record
  whose sub-facts are always produced together by the same one rule with no known second
  producer (e.g. `OrderPlaced`'s stack-append and schedule-advance) — that's designing for a
  hypothetical, not the real second use, the same over-engineering CLAUDE.md's top-level
  guidance already warns against.
- **`docs/api-reference.md` is kept current in the same commit as the contract change.** It is
  the field-by-field contract client/UI developers build against (`Engine` facade, every
  `Command`/`Rejection`, every `Event` and its redacted wire form, `PlayerView`, `GameState`,
  `Catalog`), and unlike `docs/rules.md`/`docs/architecture.md` it has no build-time check
  keeping it honest — nothing fails if it drifts. Treat any change to one of those shapes as
  incomplete until the reference reflects it: a new/changed `Command`, `Event`, `Rejection`,
  `PlayerView`/`RedactedEvent` field, `GameState` shape, or `Catalog`/`CatalogExporter` schema
  version gets its corresponding table/section updated right there, not deferred. The doc's own
  "Scope / status" line, in the intro blockquote before §1, names the latest milestone
  implemented — bump it whenever a milestone that changes the contract closes. See "Closing out
  a milestone" below, where updating this doc is a standing step, not an afterthought.

## Package layout

Java sources live under `src/main/java/engine/`, split into `state/`, `catalog/`, `command/`,
`event/`, `reduce/{decider,applier}/`, `rules/`, `query/`, `effect/`, `view/`, `rng/`, plus the
`Engine` facade. Full per-package contents and the dependency direction between them (`reduce`
depends on `rules`/`query`/`effect`/`catalog`; `catalog` depends on nothing; nothing depends on
`view` except the facade) are documented once, in `docs/architecture.md §9` — read that rather
than this file for the definitive layout.

## Build & test commands

Gradle (Kotlin DSL) with the committed wrapper, using the standard Maven/Gradle source layout:
Java main sources live under `src/main/java/`; tests live under `src/test/java/`.

```
./gradlew verify        # THE gate: compile + all tests + rule-coverage dashboard (run this)
./gradlew build         # compile + run the JUnit 5 suite
./gradlew test          # run the JUnit 5 suite only
./gradlew ruleCoverage  # print the rule-ID coverage dashboard; writes
                        #   build/reports/rule-coverage/coverage.md
```

**Local verification, not cloud CI.** `verify` is the single local gate and also runs
automatically from the `.githooks/pre-push` hook. The hook is activated per-clone with
`git config core.hooksPath .githooks` (already set on this machine); bypass in an emergency
with `git push --no-verify`.

**Rule-ID traceability is enforced by the build.** `RuleId` (in `engine.rules`) is a generated
enum with one constant per ID in `docs/rules.md`; `RuleIdRegistryTest` fails the build if
the enum and the reference file ever drift. Cite rules from code and tests with the typed
constants (e.g. `RuleId.CORE_BG_010`) — the coverage report counts those `RuleId.<CONST>`
citations to report what is implemented and tested. If you add or renumber a rule in
`docs/rules.md`, regenerate `RuleId.java` via `engine.rules.RuleIdSourceGenerator`
(its `main` in `src/test/java/`).

## Working style

- **Commit directly to `main`** — no feature branches for this project.
- **Never add a `Co-Authored-By: Claude ...` trailer (or any AI-attribution trailer) to commit
  messages in this repo.** This overrides Claude Code's default commit template. Commit
  messages should read as this project's own — this is a durable, standing instruction, not a
  one-time cleanup.
- Follow the milestone order in `docs/implementation-plan.md`. Don't skip ahead to the interesting
  rules (combat) before the risky spine (flow machine + hidden-info/RNG) is proven — that
  sequencing is the whole point of the plan (`§1`, `§4`).
- Each milestone ends feature-complete and tested for its scope, with rule-ID coverage as the
  objective progress metric.
- **Run every milestone with the workflow in `docs/workflow.md`.** When the user says something
  like "go implement M1", that is the whole brief — plan and execute it that way without asking
  for more. Default to solo mode; switch to orchestration mode only when the user asks for it by
  name.

## Running a milestone

**Full step-by-step protocol: `docs/workflow.md`.** Two modes: **solo mode is the default** —
when the user says "go implement M\<n\>", that's the whole brief, execute it solo without asking
follow-up questions unless something is genuinely blocking. **Orchestration mode** (spreading
implementation across subagent roles) is opt-in — switch to it only when the user asks for it by
name (e.g. "...with orchestration", "...with subagents"). Both modes hit the same bar before
commit — planned against the design docs, implemented, tested with the full layered suite,
reviewed against the standing conventions — they differ only in *who* does the work.
`docs/workflow.md` also holds the "closing out a milestone" checklist (plan-doc "As implemented"
note, `CLAUDE.md` status bullet, `docs/api-reference.md` update, final report to the user).
