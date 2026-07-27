# M10 research, modules, buildings & special orders plan — detailed record

The remaining base-game order types and the systems they unlock: the Research order
(`RCH-BG-*`), real building-level progression and tech-required units (`BLG-BG-*`), module
effects (`MOD-BG-*`), and special orders (`SPO-BG-*`). Once this lands, **the base game is
feature-complete except Event-card effects** (`docs/implementation-plan.md`'s own M10 exit
criterion) — M11 closes that last hole.

Unlike M8/M9, this milestone adds no new spine concept as large as the battle driver or the
hook system — both already exist and this milestone's job is largely to *feed* them (Technology
cards already carry `Ability` data from M9; modules and buildings are new producers into the same
pipes). The genuinely new piece is the Research order itself: a fourth order-execution flow
alongside Build/Mobilize/Battle, following the same `Frame`/`Decider`/`Applier` shape M7 and M8
established.

---

## Confirmed scope boundary

**In scope:**

- `RCH-BG-010`…`080`: the full Research order — Event-card draw (mandatory), Combat-card draw
  (optional, up to 3), technology purchase (optional, one), the purchase-triggered reshuffle.
- `BLG-BG-030`/`040`/`050`: building level-progression enforcement (first-level-before-higher, no
  skipped levels) — the one piece M4.1's `BuildingDef` javadoc explicitly deferred here. `BLG-BG-010`/
  `020`/`060` already hold by construction (real per-faction building data has been in
  `CatalogFixtures` since M6.10) and just need their `RuleId` citations added where the new
  progression check lives.
- `BLG-BG-070`/`080`/`090`: tech-required units (Zerg Guardian, Protoss Archon) — buildable via
  `Command.BuildUnit` on any planet once the enabling technology is owned, with the printed
  additional cost of destroying specific existing friendly units.
- `MOD-BG-010`: the module-space cap, now with real per-race data (below).
- `MOD-BG-020`: Supply module's build-limit bonus — already implemented (`ConstructionQuery.
  unitBuildLimit`, M6.9). No new work; cited here only because M10 is where its rule ID's home
  milestone catches up to the code.
- `MOD-BG-030`: R&D module count as the base-game special-order placement gate (`SPO-BG-020`).
- `MOD-BG-040`/`050`/`060`/`070`: the three Air Support abilities (Cloaking Detector,
  Anti-aircraft Defenses, Limited Orbital Defense).
- `SPO-BG-010`…`110`: special-order placement (base-game gating), the Special-Order-Pool-shaped
  base-game rule (`SPO-BG-030`: no special orders executable round 1), and all four special-order
  capability bundles (Build's limit-plus-one and one-resource discount; Mobilize's extra draw and
  +1 attack; Research's either/or extra capability).

**Out of scope:**

- **All `-BW-` rules** (`SPO-BW-025`/`035`/`037`, `MOD-BW-110`…`140`, `DEF-BW-*`, `BLG-BW-095`/
  `097`) — M12, per the standing BG/BW convention. `Ruleset.broodWar()` gates are put in place
  now (mirroring `docs/architecture.md §7`'s own `SPO-BG-020`/`SPO-BW-025` example) but no BW
  branch is authored; the gate always resolves to the base-game path this milestone, since
  `Ruleset.broodWar()` cannot yet be `true` for a real game (Setup has no BW path until M12).
- **Event-card effects** (`docs/rules.md`'s 39 designs) — `M11`, already scoped and justified in
  `docs/plans/m9-combat-cards-keywords-plan.md`'s "Event-card gap" section. Nothing here should
  guess at that milestone's shape.
- **`VAR-BG-*`/`VAR-BW-*` variant flags** (Galactic Conquest, Team Play, etc.) — M13.
- **The general physical-component-limit gap.** `UnitDef`/`BaseDef`/`TransportDef`/`ModuleDef` all
  carry a `componentCount` field that has never been enforced anywhere in the engine (confirmed
  during this plan's own research pass). `MOD-BG-010`'s module-space cap is a *different* rule
  (a Faction-Sheet slot count, not a physical-piece count) and gets real enforcement this
  milestone (M10.3) — but `componentCount` itself staying unenforced for units/bases/transports is
  a pre-existing, cross-cutting gap this milestone does not adopt. If it needs closing, that's a
  standalone fix or its own small milestone, not folded in here on the coattails of `MOD-BG-010`.

---

## Full base-game rule inventory (verbatim, BG only)

### RCH — The Research order

- **`RCH-BG-010`** A Research order requires the active player to have a base on the active planet.
- **`RCH-BG-020`** Fixed sequence: (1) draw an Event card (required), (2) draw three Combat cards
  (optional), (3) purchase one technology (optional), (4) shuffle the Combat deck (only if a
  technology was purchased).
- **`RCH-BG-030`** Step 1: draw one Event card face-down, unread until Regrouping's Play Event
  Cards step.
- **`RCH-BG-040`** Step 2: may draw three Combat cards into hand.
- **`RCH-BG-050`** Step 3: may purchase one technology by paying its cost; gains **all** Technology
  cards of that name from the Technology deck, paying the cost once.
- **`RCH-BG-060`** A purchased technology's cards are added to the Combat deck (become Combat
  cards) unless the technology instructs otherwise (play area instead).
- **`RCH-BG-070`** Step 4: if a technology's cards were added to the Combat deck, shuffle the whole
  Combat deck (including discards). No purchase, or a play-area-only outcome: no shuffle.
- **`RCH-BG-080`** Combat-deck exhaustion mid-draw: reshuffle discards immediately, keep drawing.
  (Already implemented as a shared helper since M8.2 — Step 2 reuses it verbatim.)

### BLG — Constructing buildings & building reference

- **`BLG-BG-010`** Three building types per faction; a built building sits on its Faction Sheet
  space. *(Already real: `BuildingDef.track`/`CatalogFixtures`, M6.10.)*
- **`BLG-BG-020`** Levels one/two/three; some types cap at two. *(Already real: `BuildingDef.level`.)*
- **`BLG-BG-030`** The first building of a given type must be its first-level version.
- **`BLG-BG-040`** Levels may not be skipped.
- **`BLG-BG-050`** A higher-level token sits on top of the lower one in the same Faction Sheet
  space. *(Already the data shape: `Player.buildingLevels` is a level-per-track count, not a set of
  built `BuildingDefId`s — this rule already holds by construction once `030`/`040` gate purchase.)*
- **`BLG-BG-060`** Each faction starts with one pre-printed first-level building. *(Already real,
  M6.9's three added level-one `BuildingDefId` entries.)*
- **`BLG-BG-070`** Tech-required units (Zerg Guardian, Protoss Archon) may not be built until the
  required technology is acquired.
- **`BLG-BG-080`** Once acquired, buildable on **any** planet, even without a base there.
- **`BLG-BG-090`** Building a tech-required unit also requires destroying specific existing
  friendly unit(s) on the active planet — "existing" meaning present before this Build order
  started; the new unit occupies a destroyed unit's area.

### MOD — Module effects

- **`MOD-BG-010`** A player may build only as many modules (combined, all types) as his Faction
  Sheet has module spaces — varies by race.
- **`MOD-BG-020`** Supply module: +1 unit build limit each. *(Already implemented, M6.9.)*
- **`MOD-BG-030`** R&D module: enables special orders — placement count equals R&D modules built
  (max 4 total orders). *(Placement side is `SPO-BG-020`'s job; this rule is the module half of
  that gate.)*
- **`MOD-BG-040`** Air Support — Cloaking Detector: all of the player's units in the same area as
  one of his bases gain detector.
- **`MOD-BG-050`** Air Support — Anti-aircraft Defenses: +1 attack in each skirmish where the
  opposing front-line unit is flying, if the player has a base in the battle's area.
- **`MOD-BG-060`** Air Support — Limited Orbital Defense: opponents may not transport units across
  a navigation route directly into an area containing one of the player's bases.
- **`MOD-BG-070`** Limited Orbital Defense does not stop opponents transporting into *other* areas
  of the active planet, nor moving enemy units already on the planet into the base's area.

### SPO — Special orders

- **`SPO-BG-010`** R&D modules allow special orders — more powerful standard-order versions.
- **`SPO-BG-020`** *(struck through under Brood War, superseded by `SPO-BW-025`; still the base-game
  rule)* Placement count equals R&D modules built, max 4 orders total.
- **`SPO-BG-030`** *(struck through under Brood War, superseded by `SPO-BW-025`; still the
  base-game rule)* No faction starts with R&D modules, so no special order can be placed round 1.
- **`SPO-BG-040`** A special order provides its standard counterpart's full capability plus more.
- **`SPO-BG-050`** Special Build: unit build limit +1 while executing.
- **`SPO-BG-060`** Special Build: a one-resource discount (one gas or one mineral) off a single
  purchased object's cost.
- **`SPO-BG-070`** Special Mobilize: draw two additional Combat cards at battle Step 3 (five
  instead of three).
- **`SPO-BG-080`** Special Mobilize: +1 final attack in every skirmish of that battle.
- **`SPO-BG-090`** Special Research: after the standard capabilities, before placing any acquired
  Technology cards, choose **one** of the two capabilities below.
- **`SPO-BG-100`** Option A: draw one additional Event card.
- **`SPO-BG-110`** Option B: if a technology was purchased, one of its cards goes directly to hand
  instead of being shuffled in (remaining new cards shuffle in normally).

---

## Codebase findings that drove the design

### Finding 1 — Technology purchase's hard data already exists; only the flow is missing

`CardDef.TechnologyCard` (`techName`, `Cost`, `TechnologyOutcome`, `cardText`) and
`TechnologyOutcome`'s `JoinsCombatDeckAsStandard`/`AsReinforcement`/`PermanentPlayAreaEffect` split
have carried real per-faction data, including M9.2–M9.7's authored `Ability` lists, since M6.10/M9.
`RCH-BG-050`/`060`/`070` do not need any new catalog shape — they need a decider/applier that reads
`Player.technologyDeck`, groups by `techName`, moves the matching `CardId`s per `TechnologyOutcome`,
and shuffles per `RCH-BG-070`.

### Finding 2 — Real per-faction building data already exists; only progression enforcement is missing

`CatalogFixtures.buildings()` has carried real names, per-level costs, and per-race tracks (Zerg
Spawning Pool/Queen's Nest/Spire, Terran Barracks/Factory/Starport, Protoss Gateway/Robotics
Bay/Stargate) since M6.10 — `docs/architecture.md §4`'s "placeholder until M10" note about
`BuildingType`'s *track naming* was about the enum's ordinal names (`FIRST`/`SECOND`/`THIRD`), not
the building data itself, which is already real. `BuildDecider.decidePurchaseBuildingOrModule`
currently lets a player purchase any `BuildingDefId` regardless of what level (if any) they
already hold on that track — `BLG-BG-030`/`040` need one new check: the def's `level` must be
exactly one more than `player.buildingLevels().getOrDefault(def.track(), 0)`.

### Finding 3 — Tech-required units need a new structured field, not prose parsing

`Summon Archon`/`Guardian Aspect` (`TechnologyOutcome.PermanentPlayAreaEffect`) carry their whole
unlock rule only as `cardText` today ("...pay 1 gas and destroy two friendly High Templar units");
`CatalogFixtures` explicitly flags authoring this as M9's own out-of-scope call, deferred to "M10's
own Build-order-unlock design." `docs/architecture.md` never parses `cardText` (M9's Finding 1: it's
the human authoring reference, not machine-read). So `PermanentPlayAreaEffect` needs a new optional
field mirroring `BuildingDef.unlocksUnit`'s own shape — a small `TechRequiredUnitUnlock(UnitDefId
unit, Cost cost, UnitDefId destroys, int destroyCount)` record — so `ConstructionQuery.
unitTypeUnlocked`/`BuildDecider.decideBuildUnit` can check technology-based unlocks the exact same
way they already check building-based ones, and `BLG-BG-090`'s destroy-cost becomes a real,
typed additional cost rather than free-text.

### Finding 4 — Air Support's value/keyword abilities slot into M9's pipeline verbatim; Limited Orbital Defense does not

`MOD-BG-050` (Anti-aircraft Defenses) is exactly `Ability.Gain(1, 0, [GainCondition.
OwnBaseInBattleArea(), GainCondition.OpposingFrontLineType(FLYING)])` — both conditions already
exist (M9.2/M9.5, authored for Bunker/Shield Battery/Sunken Colony). `MOD-BG-040` (Cloaking
Detector) needs one new `Ability` variant (a base-in-area-gated detector grant — the existing
`GrantsDetectorIfUnitPresent` gates on a *unit* being present in the skirmish, not on the player
holding a base in the battle's area, so it's the wrong shape to reuse as-is). Both attach the same
way M9.5 already attaches permanent play-area technology abilities: `BattleQuery.
playAreaAbilitiesFor` merges `Player.playAreaTechnologies`' abilities into `ValuePipeline.compute`'s
`playAreaAbilities` argument ungated by `BTL-BG-180` — a built Air Support module is the same
"permanent, non-card-attached ability" shape, so the natural extension is: give `ModuleDef` its own
`abilities: PVector<Ability>` field, and fold a player's built-module abilities into that same
merge (`playAreaAbilitiesFor` becomes "permanent abilities", or a sibling helper feeds the same
call site) — no `ValuePipeline`/`compute` signature change needed.

`MOD-BG-060` (Limited Orbital Defense) is not a value or keyword effect at all — it fires during
Mobilize's Move Units step, before any battle exists, blocking `Command.TransportUnit` outright.
It is a **direct `ConstructionQuery` check**, not a hook-dispatched `Ability`, the same treatment
`MOB-BG-130` Liftoff already gets for a similarly fixed, non-card-driven racial/structural rule —
introducing a new `HookPoint` for a single non-card consumer would be the premature abstraction
CLAUDE.md's own top-level guidance warns against. (M12's Offensive module, `MOB-BW-135`, overrides
this per-player later; that's a `Ruleset`-gated branch inside the same query function when M12
lands, not a reason to build a hook point now for a consumer that doesn't exist yet.)

### Finding 5 — `OrderType.RESEARCH`/special-order placement are real, named gaps, not silent ones

`ExecutionDecider.decideExecuteOrder` already documents Research as always falling through to a
bare `Event.OrderReturned` ("Every other case — Research, or a Build order with neither..."), and
`PlanningDecider.decidePlaceOrder` hardcodes `special = false` with an explicit comment naming
M10/M12 as the reason. Both are exactly the seams this milestone fills — no surprise refactor of
either decider's existing shape is needed, only new branches.

### Finding 6 — the module-space cap needed real data, now supplied

`ModuleDef.componentCount` (R&D 3, Air Support 1, Supply 4 Terran/3 Protoss) was never meant as
`MOD-BG-010`'s Faction-Sheet space cap and is unenforced anywhere. The real cap, confirmed by the
user: **a single combined cap across all module types, per race — Protoss 5, Terran 5, Zerg 3.**
This is new catalog data (a `Map<Race, Integer> moduleSpaceLimit` field on `Catalog`), checked as
`player.moduleCounts().values().stream().mapToInt(Integer::intValue).sum() < limit` before any
module purchase — independent of `componentCount`, which keeps its unrelated (and, per the "out of
scope" note above, still-unenforced) physical-piece-count meaning.

---

## Decisions locked in

**1. Sub-milestone order: Buildings → Research → Modules → Special orders.** Buildings extends
`BuildDecider` in place with no new order type (lowest risk, no new `Frame`) and is a hard
prerequisite for the tech-required-unit unlock shape Modules and (indirectly) Research's purchase
flow both touch. Research is the milestone's real spine — the fourth order-execution flow,
mirroring M7 (Mobilize)/M8 (Battle)'s own `Frame`/`Decider`/`Applier` shape — and is independent of
Modules, so it can be built and golden-replay-tested before Modules touches the battle/Mobilize
pipelines at all. Modules depends on both: `MOD-BG-030`'s R&D count feeds Special orders' gate, and
Air Support's abilities reuse the `Ability` vocabulary Research's technology purchases also feed
(both TeqhnologyOutcome and ModuleDef abilities merge into the same `playAreaAbilities`-shaped
call). Special orders is last by hard dependency: it composes over all three standard orders
(`SPO-BG-040`'s "provides the standard capability plus more") and the R&D module count.

**2. Module-space cap: real per-race data, supplied by the user.** Protoss 5, Terran 5, Zerg 3,
combined across all module types — see Finding 6. New `Catalog.moduleSpaceLimit: Map<Race,
Integer>` field; `MOD-BG-010` enforced for real, not flagged as a placeholder gap.

**3. Air Support split: `MOD-BG-040`/`050` via the `Ability`/hook vocabulary; `MOD-BG-060` via a
direct query.** See Finding 4. `ModuleDef` gains an `abilities: PVector<Ability>` field mirroring
`TechnologyOutcome`'s; `MOD-BG-060` becomes a new `ConstructionQuery.blockedByLimitedOrbitalDefense`
(or similarly named) check consulted from `MobilizeDecider.decideTransportUnit`'s existing
destination-legality path, the same call site `ConstructionQuery.hasOwnTransportOnRoute` already
sits in.

**4. `SPO-BG-060`'s discount: explicit, via an opt-in flag on each purchase command.** Every
purchase command that can appear in a Build order (`BuildWorkers`, `BuildTransport`, `BuildUnit`,
`BuildBase`, `PurchaseBuildingOrModule`) gains a `boolean useSpecialDiscount` parameter (default
`false` isn't available on a `record` — every existing call site is updated explicitly, the same
mechanical ripple M7.1's `OrderType.MOBILIZE` rename caused). `Frame.BuildFrame` gains a
`specialDiscountUsed` boolean cursor (mirroring `buildingPurchased`/`modulePurchased`'s own
once-per-order shape); `classifyPayment`'s caller rejects `useSpecialDiscount = true` on a
non-special order, on a second use within one order, or when the discount would make the payment
cost negative in either resource (a 0-mineral, 0-gas object has nothing to discount).

**5. Tech-required units: a new structured field on `PermanentPlayAreaEffect`.** See Finding 3 — a
`TechRequiredUnitUnlock` record carrying the unlocked unit, its cost, and the destroy-requirement,
mirroring `BuildingDef.unlocksUnit`'s shape closely enough that `ConstructionQuery.
unitTypeUnlocked`/`unitBuildLimit`'s existing call sites extend rather than fork.

**6. `Ruleset.broodWar()` gates `SPO-BG-020`/`030` vs. the (unauthored) `SPO-BW-025`/`035` branch,
per the standing convention** (`docs/architecture.md §7`'s own worked example is this exact rule
pair). No BW branch is written; the gate exists so M12 is a data/branch addition, not a rewrite of
this milestone's placement check.

**7. Research order's mandatory Event draw fires automatically on commit, no player command.**
Mirrors Build/Mobilize's own `Event.BuildingStarted`/`MobilizationStarted` auto-commit shape:
`ExecutionDecider.decideExecuteOrder`'s new Research branch emits `Event.ResearchStarted` *and*
the `RCH-BG-030` draw in the same `Decided` list, since the draw is unconditional and mandatory —
there is no legal Research order that skips it, so no command needs to exist for a step nothing
can ever decline.

**8. New `Frame.ResearchFrame` mirrors `BuildFrame`'s step-cursor shape**, not `MobilizeFrame`'s
single-step shape, since `RCH-BG-020` names two further optional-but-ordered sub-steps (Combat-card
draw, then technology purchase) the same way Build's `BuildStep` orders `UNITS`/`TRANSPORT`/`BASE`/
`UPGRADES`. A new `ResearchStep` enum (`COMBAT_CARDS`, `TECHNOLOGY`) plays `BuildStep`'s role;
`Command.PassResearchStep` plays `PassBuildStep`'s role, advancing past whichever step the player
declines. `RCH-BG-070`'s reshuffle is folded into the technology-purchase event itself (derived by
`decide`, never re-evaluated by `Applier`), not a separate step — nothing can observe "step 4" as a
distinct interactive moment.

**9. Special Research's either/or choice (`SPO-BG-090`) is its own micro-step, gated behind
`ResearchFrame.special`.** Only special orders reach it; a standard Research order's `TECHNOLOGY`
step closes the order directly. Option B (`SPO-BG-110`) is only ever offered by `legalCommands`
when a purchase happened this order — no separate rejection path is needed for "chose B without a
purchase" since the command simply isn't legal to issue then, the same pattern every other
conditionally-offered command in this codebase already follows.

---

## Sub-milestones

### M10.1 — Buildings: level progression & tech-required units

**Goal:** `BLG-BG-030`/`040`/`070`/`080`/`090` — buildings finally enforce their own printed
progression, and the two tech-required units become buildable.

- `BuildDecider.decidePurchaseBuildingOrModule`'s `Building` branch gains the progression check
  (Decision/Finding 2): reject with a new `Rejection.BuildingLevelSkipped` (or similar) citing
  `RuleId.BLG_BG_040` when `def.level()` isn't exactly one above the player's current level on
  `def.track()` (covers `BLG-BG-030`'s "first must be first-level" as the `level == 1` case where
  the track has no entry yet).
- New `TechnologyOutcome.PermanentPlayAreaEffect.unlock: Optional<TechRequiredUnitUnlock>` (Decision
  5); `Summon Archon`/`Guardian Aspect` in `CatalogFixtures` get theirs authored from their existing
  `cardText` (1 gas / destroy 2 High Templar; 1 gas / destroy 1 Mutalisk respectively).
- `ConstructionQuery.unitTypeUnlocked` gains a technology-sourced branch alongside its existing
  building-sourced one; `Command.BuildUnit`'s area-legality check is relaxed for a tech-unlocked
  unit per `BLG-BG-080` ("any planet, even without a base") — a new `ConstructionQuery` predicate
  distinguishes "legal area for a normal unit" from "legal area for a tech-required unit."
- `Command.BuildUnit`'s payment/cost path gains the `BLG-BG-090` destroy-cost: the command must
  also name which existing friendly unit(s) to destroy (a new field, or a paired `Command.
  DestroyUnit` issued first within the same order — pick whichever keeps `BuildUnit`'s existing
  single-command-per-unit granularity, Decision TBD during implementation against `BLD-BG-110`'s
  existing shape); `Applier` folds the destruction and construction from the same event.
- Rule-ID citations added for `BLG-BG-010`/`020`/`050`/`060` at the code paths that already
  satisfy them by construction (Finding 2) — no behavior change, just the citations M8.7-style
  audits expect.

**Exit:** a player cannot purchase a second-level building without the first; Guardian/Archon are
buildable exactly once their technology is owned, on any planet, at the printed destroy-cost;
existing Build-order tests (which never purchased out-of-order before) are unaffected.

**As implemented.** Landed exactly as scoped, plus one genuine design fork the plan had flagged
as "Decision TBD during implementation": `Command.BuildUnit` gained a `Set<UnitId> destroys` field
(empty for an ordinary unit) rather than a paired `Command.DestroyUnit`, so the whole construction
— payment, destruction, and the new unit — commits atomically in one `decide` call, matching
`BuildWorkers`/`BuildTransport`'s own no-partially-paid-intermediate-state shape (M4.5's Decision
5). `decideBuildUnit` reuses `Event.UnitDestroyed` verbatim for the destroy side (the same
already-tested, context-free event `BLD-BG-090`'s own M8.6 note reused for a battle wipeout) —
`Applier` needed no new code at all, just the existing `applyUnitDestroyed`/`applyUnitBuilt` folds
in sequence.

- **`TechnologyOutcome.PermanentPlayAreaEffect` gained a second field, `unlock: Optional<
  TechRequiredUnitUnlock>`,** alongside its existing `abilities` — a new top-level `catalog.
  TechRequiredUnitUnlock(UnitDefId unit, Cost cost, UnitDefId destroys, int destroyCount)` record,
  serialized via the same `Optional`-needs-a-proxy pattern `UnitDef`/`ResourceCard` already use.
  Summon Archon/Guardian Aspect's `abilities` list stays deliberately empty (M9.8's
  `AbilityAuthoringAuditTest.DELIBERATELY_DEFERRED` still holds, unchanged) — `unlock` is a
  distinct, non-`Ability` mechanism entirely, since it gates `Command.BuildUnit` legality
  (`engine.query.ConstructionQuery`), not anything `engine.effect` dispatches.
- **A genuine, plan-worthy finding: `BLG-BG-080`'s "even one where the player has no base" needed
  more than an area-legality relaxation** — `engine.query.BuildOrderQuery.isReachable` gated
  `BuildStep.UNITS` on a friendly base outright (`BLD-BG-040`) since M4.4, so a tech-required
  unit's own Build order would never even reach the `UNITS` sub-step on a base-less planet without
  a matching fix there too. `isReachable`/`firstReachableStep`/`nextReachableStep` all gained a
  `Catalog` parameter; `UNITS` is now reachable given a friendly base **or** a friendly unit plus
  any owned `TechRequiredUnitUnlock` at all (a new `ConstructionQuery.hasAnyTechRequiredUnitUnlock`
  — deliberately coarser than a specific unit/count match, which stays `decideBuildUnit`'s own job
  once a candidate command is actually offered). `ExecutionDecider.decideExecuteOrder`/
  `BuildDecider.decidePassBuildStep` both thread the now-required `Catalog` through from `Decider.
  dispatch` — a small, internal-only signature ripple, no command/event shape changed.
- **`ConstructionQuery.unitTypeUnlocked` gained a second, independent branch** — `technologyUnlockFor`
  scans `Player.playAreaTechnologies` for a matching `TechRequiredUnitUnlock`, mirroring
  `MobilizeDecider`'s own "scan playAreaTechnologies for a matching `Ability`" shape (M9.5's Recall)
  even though this unlock isn't an `Ability` at all.
- **`LegalCommandGenerator.legalBuildUnit`** gained a sibling, `legalTechRequiredBuildUnit`: for
  each owned unlock, one canonical destroy-set per area (the lowest-index `destroyCount` matching
  friendly units present there) is tried — the same "one representative combination" treatment this
  class already gives `BLD-BG-080`'s "any number of workers" build commands, rather than enumerating
  every destroy-set combination.
- **A real pre-existing test-fixture bug surfaced, not introduced:** `DeciderTest`'s
  `executingABuildOrderWithOnlyAUnitOpensTheFrameAtUpgradesNotUnits` built a `GameState` with no
  `Player` record at all for Kerrigan — harmless while `BuildOrderQuery.isReachable` never touched
  `state.players()`, a real `NullPointerException` the instant this milestone's own reachability
  check does. Fixed by registering a minimal Kerrigan `Player` in that one fixture, matching every
  other test that exercises player-specific Build-order logic — not by defensively null-guarding
  the new query methods, since `state.players()` always has every seated player registered from
  `GameState.newGame` onward in a real game (`ConstructionQuery.unitTypeUnlocked` already carried
  this identical assumption, unnoticed, since M6.9).
- Rule-ID citations for `BLG-BG-010`/`020` (three building types per race, levels one-to-three —
  already true by construction since M6.10) landed in `BuildingDef`'s own class Javadoc;
  `BLG-BG-050`/`060` already had both an implementation and a test citation from earlier
  milestones and needed nothing further.
- `./gradlew verify` is clean (817 tests, up from 807); rule coverage is 216 implemented/tested (up
  from 209) — every M10.1-scoped rule ID (`BLG-BG-010`/`020`/`030`/`040`/`070`/`080`/`090`) now has
  both an implementation and a test citation.

### M10.2 — Research: the order, start to finish

**Goal:** `RCH-BG-010`…`080` — the fourth order-execution flow.

- `RCH-BG-010`'s placement precondition: reuse `OrderPlacementQuery`'s existing shape (a Research
  order needs a friendly base on the target planet — likely a new predicate alongside
  `mayPlaceOrder`'s existing checks, or a Research-specific gate inside `decidePlaceOrder`).
- New `Frame.ResearchFrame(OrderId order, PlanetId planet, ResearchStep step, boolean special,
  Optional<SpecialResearchChoice> specialChoice)` (Decisions 8/9); new `ResearchStep` enum.
- `ExecutionDecider.decideExecuteOrder`'s Research branch (Decision 7): commits unconditionally
  (mirroring Mobilize, since `RCH-BG-010`'s only precondition already gated placement, not
  execution), emitting `Event.ResearchStarted` plus the mandatory `RCH-BG-030` Event-card draw in
  one `Decided` list.
- New `ResearchDecider`/`ResearchApplier` pair, mirroring `MobilizeDecider`/`MobilizeApplier`'s
  house style: `Command.DrawResearchCombatCards`/`Command.PassResearchStep` (Step 2, reusing
  `BattleDecider.drawCombatCards`'s shared helper and `RCH-BG-080`'s reshuffle-on-exhaustion
  verbatim) and `Command.PurchaseTechnology`/`Command.PassResearchStep` (Step 3 — same command name
  as Step 2's pass, since both are "decline the current step").
- `Command.PurchaseTechnology(PlayerId player, OrderId order, String techName, Map<ResourceCardId,
  Integer> payment)`: groups `player.technologyDeck()` by `techName`, prices via any one matching
  card's `Cost` (`RCH-BG-050`'s "paying the cost only once"), and on success emits one event caying
  every moved `CardId` plus its `TechnologyOutcome` destination (Combat deck vs. play area) so
  `Applier` only installs, never re-derives, per `docs/architecture.md §3.1`.
- `RCH-BG-070`'s reshuffle folds into that same event as a boolean/derived field — `decide` computes
  "a Combat-deck-bound card was gained this purchase," `Applier` shuffles accordingly.
- Special Research's `SPO-BG-090`/`100`/`110` micro-step (Decision 9): `Command.
  ChooseSpecialResearchCapability(EITHER_DRAW_EVENT_CARD | TECH_CARD_TO_HAND)`, offered only when
  `ResearchFrame.special` and gating Step 3's close-out; folds `SPO-BG-100`'s extra draw or
  `SPO-BG-110`'s hand-routing into the same closing event.
- Order-close tail: once `ResearchFrame` has nothing left reachable, emit a bare `Event.
  OrderReturned` and let `Decider.closeOrderTail`'s existing cascade take over — same shape every
  other terminal leaf already uses.

**Exit:** a full Research order — mandatory Event draw, optional Combat-card draw, optional
technology purchase with correct Combat-deck-vs-play-area routing and reshuffle — resolves via
`Engine`, end to end, in a golden replay; `legalCommands` covers every reachable
step/pass/purchase combination.

**As implemented.** Landed close to the plan, with one deliberate scope cut and one structural
simplification the plan's own "Decision TBD" framing didn't lock in yet:

- **Special Research (`SPO-BG-090`/`100`/`110`) was cut from this sub-milestone**, despite the plan
  bullet above naming it. The milestone's own Goal line ("`RCH-BG-010`…`080`") and Exit criterion
  (which never mentions a special-order capability) are the authoritative scope; the bullet was
  forward-looking implementation guidance written before M10.4 (Special orders) had its own
  placement-gate design. Building `Command.ChooseSpecialResearchCapability` now would mean shipping
  a command with no way to ever reach it — `OrderId.special` stays hardcoded `false` in
  `PlanningDecider.decidePlaceOrder` until M10.4 wires real special-order placement — a genuinely
  unreachable, untestable-via-the-facade code path, the exact over-engineering CLAUDE.md's
  top-level guidance warns against. `Frame.ResearchFrame` is `(OrderId order, PlanetId planet,
  ResearchStep step)` with no `special`/`specialChoice` fields; M10.4 adds them (and the choice
  command) when special placement itself lands.
- **`Frame.ResearchFrame` needed no per-order tally field at all** — a real simplification versus
  `Frame.BuildFrame`'s own `unitsBuilt`/`baseBuilt`/`buildingPurchased`/`modulePurchased` shape.
  Unlike Build's `UNITS` step (any number of actions), Research's two remaining sub-steps are each
  a single, all-or-nothing move ("may draw three Combat cards"/"may purchase one technology"), so
  resolving either one — by acting or by `Command.PassResearchStep` declining — advances `step` (or,
  at `TECHNOLOGY`, closes the order) in the same `decide` call. `Command.PurchaseTechnology`'s own
  "at most one purchase per order" (`RCH-BG-050`) falls out of this for free: the order closes the
  instant a purchase succeeds, so a second `PurchaseTechnology` call has no frame left to find.
- **`Command.PurchaseTechnology`'s Decision-TBD event shape resolved to a full-snapshot record**,
  not the "boolean/derived field" the plan sketched: `Event.TechnologyPurchased` carries the full
  post-purchase `technologyDeck`/`combatCardDrawPile`/`discardPile`/`playAreaTechnologies` (a
  pass-through of the unchanged piles on the branch that doesn't touch them), matching `Event.
  CombatCardsDrawn`'s own established "full snapshot, `Applier` never re-derives" shape rather than
  inventing a partial-delta encoding. The actual `RCH-BG-070` shuffle happens in `decide`
  (`ResearchDecider.buildPurchaseEvent`, reusing `BattleDecider.shuffle` — widened from `private` to
  package-private for exactly this reuse, alongside `drawCombatCards`/`DrawResult`/`Shuffled`) —
  `Applier.applyTechnologyPurchased` only ever installs the already-classified `TechnologyDestination`
  branch, never re-deriving which pile changed, per `docs/architecture.md §3.1`.
- **`RCH-BG-010`'s placement precondition is genuinely stricter than every other order type's**: a
  Research order needs a friendly *base* (`OrderPlacementQuery.hasFriendlyBase`), not merely
  presence-or-adjacency (`PLAN-BG-040`, `OrderPlacementQuery.mayPlaceOrder`) — checked once, at
  placement (`PlanningDecider.decidePlaceOrder`, new `Rejection.NoFriendlyBase`), so `ExecuteOrder`'s
  own Research branch commits unconditionally, exactly mirroring Mobilize's own always-commits shape
  (Decision 7). This differs from Build's own `BLD-BG-040`, an identically-worded "requires a
  friendly base" rule enforced at *execution* reachability instead (`BuildOrderQuery.
  firstReachableStep`) — Research has no rules-text carve-out analogous to `BLD-BG-070`'s "if no
  base, skip sub-step 1," so there is no legal partial-Research-order shape to fall back to,
  making a placement-time gate the only rules-faithful design.
- **`RCH-BG-060`'s "must be announced to the other players" makes `Event.TechnologyPurchased` the
  one M10.2 exception to the project's "hand-shaped fields redact to the owner only" convention**:
  `EventRedactor`/`RedactedEvent.TechnologyPurchased` keep `techName`/`cardsGained`/`destination`/
  `payments` fully public for every viewer — unlike `CombatCardsDrawn`'s own `hand` — while
  `technologyDeck`/`combatCardDrawPile` still redact to opaque sizes (the remaining, unpurchased
  deck and the reshuffled draw pile stay genuinely hidden).
- A large, purely mechanical test ripple followed, the same shape M7.1's own note predicted:
  `OrderType.RESEARCH` had stood in throughout the suite as a generic no-op-execution order type
  (obstruction tests, Regrouping-cascade tests, several `EngineTest` golden replays) since M7.1 gave
  `OrderType.MOBILIZE` real content and left Research as the last inert stand-in. With all three
  order types now real, those fixtures switched to either a `Command.TakeEventCardOption`
  (order-type-agnostic voluntary forfeiture, still closes any order in one command) or an
  `OrderType.BUILD` order with no reachable steps (`BLD-BG-070`'s own fallthrough, for a player
  fixture with no base/unit at all) — whichever kept the fixture's own original intent (obstruction
  mechanics, phase-transition mechanics) intact without threading real Research content through
  tests that were never about Research in the first place.
- `./gradlew verify` is clean (840 tests, up from 817); rule coverage is 223 implemented/tested (up
  from 216) — every M10.2-scoped rule ID (`RCH-BG-010`…`080`) now has both an implementation and a
  test citation.

### M10.3 — Modules: space cap & Air Support

**Goal:** `MOD-BG-010`/`040`/`050`/`060`/`070` (`020`/`030` already real, see Findings 1/6).

- New `Catalog.moduleSpaceLimit: Map<Race, Integer>` (Protoss 5, Terran 5, Zerg 3, Decision 2);
  `BuildDecider.decidePurchaseBuildingOrModule`'s `Module` branch gains the combined-count check,
  a new `Rejection.ModuleSpaceExhausted` citing `RuleId.MOD_BG_010`.
- New `ModuleDef.abilities: PVector<Ability>` field (Decision 3); Air Support's `CatalogFixtures`
  entries gain `Ability.Gain(1, 0, [OwnBaseInBattleArea, OpposingFrontLineType(FLYING)])`
  (`MOD-BG-050`) and a new `Ability` variant for `MOD-BG-040`'s base-in-area-gated detector grant.
- `BattleQuery.playAreaAbilitiesFor` (or a new sibling merged at the same call site) folds in a
  player's built-Air-Support-module abilities alongside `playAreaTechnologies`' — one merge point,
  no `ValuePipeline.compute` signature change (Finding 4).
- New `ConstructionQuery` predicate for `MOD-BG-060`/`070` (Decision 3): the destination area
  contains one of the defending player's bases, that player has built Air Support, **and** the
  route being used is a normal transport route (not, per `MOB-BW-135`, an Offensive-module
  override — out of scope, but the predicate's shape should make that later branch a clean
  addition, not a rewrite). `MobilizeDecider.decideTransportUnit` rejects with a new
  `Rejection.BlockedByLimitedOrbitalDefense` citing `RuleId.MOD_BG_060`. `MOD-BG-070`'s two
  carve-outs (other areas of the planet; ordinary same-planet `MoveUnit`) hold by construction,
  since the new predicate only ever gates `TransportUnit`'s cross-planet path into that one area.

**Exit:** module purchases respect the combined per-race space cap; Air Support's two value/keyword
abilities resolve correctly in a battle fixture; Limited Orbital Defense blocks the specific
`TransportUnit` case `MOD-BG-060` names and nothing else, proven by a `MOD-BG-070` counter-example
test (transporting into a different area of the same planet still succeeds).

**As implemented.** Landed exactly per plan, with the "or a sibling" alternatives each resolving to
the simpler of the two options the plan bullets left open:

- `Catalog.moduleSpaceLimit: Map<Race, Integer>` (Protoss 5, Terran 5, Zerg 3) is `Catalog`'s new
  21st component; `BuildDecider.decidePurchaseBuildingOrModule`'s `Module` branch sums `player.
  moduleCounts().values()` and refuses a purchase that would push the total past the player's
  race's own limit with a new `Rejection.ModuleSpaceExhausted(int limit, RuleId.MOD_BG_010)`.
- `ModuleDef` gained an `abilities: PVector<Ability>` field (mirroring `TechnologyOutcome.
  PermanentPlayAreaEffect`'s own); every base-game module keeps it empty except Air Support, which
  carries two: `Ability.Gain(1, 0, [OwnBaseInBattleArea, OpposingFrontLineType(FLYING)])`
  (`MOD-BG-050`, reusing `CatalogFixtures`' own `ownBaseInArea()`/`vsOpposingType()` `GainCondition`
  helpers verbatim) and a new `Ability.GrantsDetectorIfOwnBaseInArea()` (`MOD-BG-040`) — a
  no-field `GRANT_KEYWORD` variant distinct from `GrantsDetectorIfUnitPresent` (Parasite's own
  unit-presence gate is the wrong shape for a base-in-area one).
- **`BattleQuery.playAreaAbilitiesFor` itself was extended, not given a new sibling** (Finding 4's
  first alternative): it now also folds in, for every `ModuleType` with a nonzero count in `Player.
  moduleCounts()`, that `(race, type)` pair's own `ModuleDef.abilities` — one merge point feeding
  `ValuePipeline.compute`'s existing `playAreaAbilities` argument with no signature change anywhere,
  exactly as predicted. `BattleDecider.hasActiveDetector` gained one more `instanceof` branch (after
  `GrantsDetector`/`GrantsDetectorIfUnitPresent`) consulting `ConstructionQuery.
  hasFriendlyBaseInArea` directly, the same query `sideResult`'s own `ownBaseInBattleArea` already
  computes for `Gain`'s `OwnBaseInBattleArea` condition.
- `ConstructionQuery.blockedByLimitedOrbitalDefense(GameState, PlayerId mover, PlanetId, int
  areaIndex)` scans `state.bases()` for one owned by a player other than `mover` in that exact area
  whose owner has `moduleCounts().get(AIR_SUPPORT) > 0` — no separate "is this a normal transport
  route" check was needed (Decision 3's own caveat about the future Offensive-module override): the
  predicate is consulted from exactly one call site, `MobilizeDecider.decideTransportUnit`'s
  cross-planet path, so `MOD-BG-070`'s two carve-outs (other areas; ordinary same-planet `MoveUnit`)
  hold by construction with no code of their own, as planned. `Rejection.
  BlockedByLimitedOrbitalDefense(PlanetId planet, int areaIndex, RuleId.MOD_BG_060)` is the new
  refusal.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 23→24 for `ModuleDef.abilities` and `Catalog.
  moduleSpaceLimit`; `docs/data/wire-manifest.json` (the two new `Rejection` variants) and `src/test/
  java/engine/catalog/catalog.golden.json` were regenerated and committed alongside.
- `./gradlew verify` is clean (849 tests, up from 840); rule coverage is 228 implemented/tested (up
  from 223) — `MOD-BG-010`/`040`/`050`/`060`/`070` each now have both an implementation and a test
  citation (`MOD-BG-020` already did, since M6.9; `MOD-BG-030`'s R&D placement-count gate stays
  deliberately unimplemented, M10.4's own scope).

### M10.4 — Special orders

**Goal:** `SPO-BG-010`…`110` — special-order placement and all four capability bundles.

- `PlanningDecider.decidePlaceOrder` gains real `special` support (Decision 6): a new
  `Command.PlaceOrder` variant or an added boolean parameter (whichever keeps `PLAN-BG-*`'s existing
  four-orders-total cap and per-`(type, special)` pool counting intact — `OrderId.special` has
  carried this boolean since M3, unused until now), gated by `!state.ruleset().broodWar()` on
  `SPO-BG-020`'s "placement count ≤ R&D modules built" check (`MOD-BG-030`) and `SPO-BG-030`'s
  "none placeable round 1" falling out of that same check for free (zero R&D modules ⇒ zero
  placeable).
- `Command.ExecuteOrder`'s reveal-time choice (`SPO-BG-040`'s "provides the standard capability plus
  more" framing, mirrored on `EXEC-BG-050`'s existing voluntary-Event-card-option shape): revealing
  a special order still offers the ordinary Event-card option instead of executing, same as a
  normal order.
- Special Build (`SPO-BG-050`/`060`): `ConstructionQuery.unitBuildLimit` reads `OrderId.special`
  (threaded from the open `Frame.BuildFrame.order`) for the +1 bonus; `SPO-BG-060`'s discount per
  Decision 4 above.
- Special Mobilize (`SPO-BG-070`/`080`): `BattleDecider.drawCombatCardsForBattle`'s attacker draw
  count and `CombatValueRules`/`ValuePipeline`'s additive stage both read whether the battle's
  triggering order was special (a new `Frame.BattleFrame` field carrying the attacker's order's
  `special` flag, set once at battle init and read thereafter — mirrors `battleWideDetector`'s own
  "decided once, read many times" shape).
- Special Research (`SPO-BG-090`…`110`): built directly into M10.2's `ResearchFrame`/`ResearchDecider`
  (Decision 9) — no separate work here beyond wiring `special` through from `PlaceOrder`.
- `SPO-BG-010`'s framing sentence needs no code of its own — it's the section's topic sentence, not
  an independently checkable behavior; cited alongside `MOD-BG-030` wherever the R&D-count gate
  lives.

**Exit:** a special order of each of the four types can be placed (gated by R&D module count),
revealed, and executed with its extra capability observably applied — a build that hits its normal
limit successfully builds one more under a special Build order; a special Mobilize order's battle
draws five cards and adds +1 attack; a special Research order's either/or choice is enforced and
each branch's effect is visible in the resulting event/state. `legalCommands` proves round-one
special-order placement is always empty (`SPO-BG-030`) and non-empty once an R&D module is built.

**As implemented.** Landed close to plan, with two real simplifications the plan's own "Decision
TBD"/field-sketch framing didn't lock in yet, plus one standalone visibility fix the milestone's
own new "special becomes true" case exposed:

- **`Command.PlaceOrder` gained a plain trailing `boolean special` parameter**, not a new command
  variant — the mechanical ripple this caused (every one of the ~30 existing call sites across
  main and test code) was purely additive. `PlanningDecider.decidePlaceOrder` implements
  `SPO-BG-020`'s gate exactly as planned: under `!state.ruleset().broodWar()`, a special
  placement's own `totalSpecialPlacedCount` (every special token `place.player()` already has
  placed this round, any type combined — a fresh helper, distinct from `placedCount`'s existing
  per-`(type, special)` pool count) must be strictly less than his built R&D module count;
  `SPO-BG-030`'s "none placeable round 1" falls out of that comparison for free. `RuleId.
  MOD_BG_030`/`SPO_BG_010` — true by construction the instant this gate exists, with no
  independent behavior of their own — got their first real citations here, cited alongside
  `SPO_BG_020` per the plan's own note.
- **`Command.ExecuteOrder`/`TakeEventCardOption` needed no code change at all** for `SPO-BG-040`'s
  "still offers the ordinary Event-card option" framing — neither command has ever inspected
  `OrderId.special`, so the plan bullet's own claim was already true by construction; `RuleId.
  SPO_BG_040` got its own citation directly on `Command.ExecuteOrder`'s Javadoc instead ("a special
  order commits and executes through this exact same command").
- **Special Mobilize needed no new `Frame.BattleFrame` field at all** — a real simplification
  versus the plan's own "a new field carrying the attacker's order's special flag" sketch.
  `Frame.BattleFrame.order()` is already typed `OrderId`, and `OrderId.special()` is part of its
  identity, so both `BattleDecider.drawCombatCardsForBattle` (a new trailing `boolean
  attackerOrderSpecial` parameter, `SPO-BG-070`'s five-card draw) and `sideResult` (`SPO-BG-080`'s
  flat +1 final attack, applied directly to the attacker's own `SideResult.finalAttack` outside
  `ValuePipeline` entirely, since it's an order-level fact rather than a card/technology `Ability`)
  just read `frame.order().special()` directly, for as long as the battle stays open. `Construction
  Query.unitBuildLimit` (`SPO-BG-050`) took the same shape: a new `boolean special` parameter read
  from `frame.order().special()` at its one call site, not a stored field.
- **Special Research's either/or choice needed a genuine new stored field**, per the plan's own
  Decision 9: `Frame.ResearchFrame` gained `PSet<CardId> purchasedCombatDeckCards` (M10.1-style
  "a fact with no other home" reasoning) and a third `ResearchStep` value, `SPECIAL_CAPABILITY`,
  reached only once `TECHNOLOGY` resolves (by purchase or `PassResearchStep` decline) on a special
  order. **A genuine design fork the plan's own bullet didn't fully resolve**: rather than defer
  `RCH-BG-070`'s reshuffle until after the capability choice (the plan's own "before placing any
  Technology cards into the Combat deck" framing, taken literally, would require holding purchased
  cards in limbo, outside every player-owned collection, until the choice resolves), the purchase
  routes and reshuffles exactly as an ordinary order's does, and `TECH_CARD_TO_HAND` instead pulls
  one already-shuffled-in card back out of `combatCardDrawPile` into hand — behaviorally
  equivalent (the same final composition of deck/hand either way) and far simpler, since no new
  transient-card-storage concept or hidden-info redaction path is needed. New `Command.
  ChooseSpecialResearchCapability(PlayerId, OrderId, SpecialResearchCapability choice)` (a new
  two-value enum, no card parameter at all — every candidate `purchasedCombatDeckCards` could name
  is a fungible copy of the identical purchased design, so there is no real player choice among
  them, confirming the plan's own framing) and one new event, `Event.TechnologyCardMovedToHand`,
  redacted the same way `CombatCardsDrawn` already treats an ordinary hand draw (full identity for
  the owner, opaque elsewhere) even though the specific card was already publicly named by the
  preceding `TechnologyPurchased` — a card in hand is redacted the same way regardless of how it
  got there. New `Rejection.NoTechnologyPurchasedThisOrder` covers `TECH_CARD_TO_HAND` with nothing
  pending.
- **A standalone visibility fix, not deferred**: `RedactedEvent.OrderRevealed` had exposed `owner`/
  `type`/`planet` but never `OrderId.special` — harmless while `special` was always `false`, a real
  gap the instant a special order can exist and be revealed (a gold token is visibly different from
  a normal one the moment it flips face-up, the same "public once revealed" treatment `type`
  already gets). `RedactedEvent.OrderRevealed` gained a fourth `boolean special` field.
- Special Build's discount (`SPO-BG-060`) landed exactly per Decision 4: `useSpecialDiscount`
  appended to all five construction/purchase commands (`BuildWorkers`/`BuildTransport`/`BuildUnit`/
  `BuildBase`/`PurchaseBuildingOrModule`), a new `Frame.BuildFrame.specialDiscountUsed` cursor, and
  a discount-aware `BuildDecider.classifyPayment` overload (the ordinary one delegates to it with
  `false`) whose own `paysCost` accepts a payment exactly matching the printed cost or exactly one
  resource short — `cost.mineral() == 0`/`cost.gas() == 0` naturally makes that side's own
  discounted-payment comparison unsatisfiable by any real (non-negative) payment, so "the discount
  can't go negative" needed no extra guard code at all, just the arithmetic. All six construction/
  purchase events (`WorkersBuilt`/`TransportBuilt`/`UnitBuilt`/`BaseBuilt`/`BuildingPurchased`/
  `ModulePurchased`) gained a trailing `boolean discountUsed` field so `Applier` only ever installs
  the already-validated fact. **Corrected post-M11.6** (sc-boardgame/ui-browser#9): this milestone
  wired the discount into `decide`/`apply` but never into `LegalCommandGenerator`, whose five
  construction enumerators kept hardcoding `useSpecialDiscount = false` — so the rule was
  enforceable but never offered, and a player with nothing affordable at full price saw no
  construction at all. See CLAUDE.md's own gap-fix bullet; no rule logic changed, only its
  enumeration.
- `./gradlew verify` is clean (874 tests, up from 849); rule coverage is 240 implemented/tested (up
  from 228) — every M10.4-scoped rule ID (`SPO-BG-010`…`110`, plus `MOD-BG-030`) now has both an
  implementation and a test citation.

### M10.5 — Close-out

**Goal:** integration and audit only, no new rules — mirrors M8.7/M9.8's own closing shape.

- A full-round `EngineTest` golden replay exercising a Research order (both draws, a technology
  purchase routed to the Combat deck, a second purchase routed to the play area) and a special
  order of each type, back to back with M10.1–M10.4's own targeted tests.
- `legalCommands` coverage for every new command this milestone added
  (`PurchaseTechnology`/`PassResearchStep`/`DrawResearchCombatCards`/
  `ChooseSpecialResearchCapability`, special `PlaceOrder`), the same bar M8.7/M9.8 held their own
  milestones to.
- A mechanical audit (mirroring M9.8's `AbilityAuthoringAuditTest`) that every `BuildingDef`/
  `ModuleDef`/`TechnologyOutcome.PermanentPlayAreaEffect` this milestone's rule families touch has
  its progression/space/unlock/ability data actually exercised by at least one test, not just typed
  in and never read.
- Rule-ID coverage check (`./gradlew ruleCoverage`) — every `RCH-BG-*`/`BLG-BG-*`/`MOD-BG-*`/
  `SPO-BG-*` id cited by both an implementation and a test.
- Doc corrections: `docs/architecture.md §4`'s "`BuildingType` is a placeholder until M10" note
  gets updated once progression enforcement lands (the *data* was already real since M6.10, per
  Finding 2 — only the note's framing was stale); confirm no other doc references this plan's own
  scope boundary contradicts.

**Exit:** `./gradlew verify` clean; every M10-scoped rule ID implemented and tested; **the base
game is feature-complete except Event-card effects**, per `docs/implementation-plan.md`'s own M10
exit criterion — clearing the way for M11.

**As implemented.** Landed exactly as scoped — integration/audit only, no `decide`/`apply` changes
and no new rule IDs, confirming rule coverage held at 240 implemented/tested throughout:

- **The golden replay** (`EngineTest.aFullRoundExercisesEveryM10ScopedOrderShapeBackToBack`) uses
  the M8.7/M9.8 two-planet shape (each player's own four orders on his own planet, so `RuleId.
  PLAN_BG_080`'s LIFO per-stack execution never has the two players' stacks interact) rather than
  one shared planet, which the rules themselves rule out: `EXEC-BG-020` only ever makes the single
  top-of-stack order of a shared stack executable, so packing both players' orders onto one planet
  would have starved whichever player didn't place last, not merely complicated the bookkeeping.
  Kerrigan (two built R&D modules) carries the ordinary Research order (both draws, a Combat-deck
  purchase), the special Research order (a play-area purchase, then `SPO-BG-100`'s
  `DRAW_EVENT_CARD` choice), and the special Build order (`SPO-BG-060`'s discount); Raynor (one
  built R&D module, plus a placeholder Marine so his trivial Build orders' UPGRADES/BASE steps stay
  reachable, the same trick the M8.7 replay used) carries the special Mobilize order, moving a
  second Marine into Kerrigan's Zergling's area to trigger a real battle. `SPO-BG-070`'s five-card
  attacker draw and `SPO-BG-080`'s +1 final attack are both asserted directly off `Event.
  SkirmishCardsRevealed`'s own numeric fields — the same style `BattleDeciderTest`'s own Air
  Support tests already use — rather than a destruction-flip narrative, since the M8.6-vintage
  event already carries the exact number that needs proving. A real, easy-to-miss precondition
  surfaced while wiring this up: `RES-BG-020` pays a resource cost by moving *workers* out of the
  Worker Pool, so a `Player` making three separate payments in one round (as Kerrigan does here)
  needs enough `WorkerPool.available` at the start to cover their running total — the trivial-order
  fixtures elsewhere in the suite never trip this because they never pay anything.
- **`legalCommands` coverage for the M10.2/M10.4 commands** the exhaustive `EngineTest.
  legalCommandsOffersExactlyWhatDecideWouldAccept` property test's own candidate enumeration never
  reached (it names `PlaceOrder`/`RevealOrder`/`ExecuteOrder`/`TakeEventCardOption`/
  `PassBuildStep`/`DestroyUnit`/`DestroyBase`/`PlayEventCard`/`DeclineEventCards` explicitly, never
  Research's own) landed as a new `ResearchEngineTest.
  legalCommandsCoversEverySpecialResearchStepIncludingTheCapabilityChoice`, walking a special
  Research order through all three `ResearchStep`s and checking, at each, that every offered
  command is accepted and a curated set of plausible-but-wrong commands (a draw already resolved,
  a purchase at the wrong step, `PassResearchStep`/`TECH_CARD_TO_HAND` at `SPECIAL_CAPABILITY`) is
  refused — the same offer/accept round-trip property, scoped to the commands that actually needed
  it. Special `PlaceOrder` itself needed no new coverage: `legalCommandsOffersExactlyWhatDecideWouldAccept`
  already enumerates `special` in `{false, true}` for every `PlaceOrder` candidate, and M10.4's own
  `legalCommandsNeverOffersASpecialOrderPlacementWithNoRAndDModulesBuilt`/
  `legalCommandsOffersASpecialOrderPlacementOnceAnRAndDModuleIsBuilt` already cover the gate itself.
- **The mechanical audit** (`engine.catalog.BuildingModuleAuthoringAuditTest`) took a different
  shape than `AbilityAuthoringAuditTest`'s own "has printed text implies has typed data" check,
  since building/module data doesn't carry a `cardText` flag to gate on — instead it asserts
  structural invariants that only hold if the transcribed data is genuinely real: every
  (race, track) building family forms a contiguous 1..N level ladder with no gaps (`BLG-BG-020`'s
  "some building types are available in all three levels; others only in first and second" —
  Protoss Robotics Bay is N=1, most others N=2 or N=3, confirmed against `docs/rules.md`'s own
  building reference table); every building's `unlocksUnit` belongs to its own race;
  `Catalog.moduleSpaceLimit` covers exactly the three races at their printed values; Zerg carries
  no Supply `ModuleDef` at all; only Air Support carries `Ability` data, and it matches the printed
  Anti-aircraft Defenses/Cloaking Detector pair exactly; and exactly two named technologies
  (Summon Archon, Guardian Aspect) carry a `TechRequiredUnitUnlock`, one physical copy per faction
  of their own race — the last assertion caught a real authoring mistake in this very test on its
  first run (expected one copy of each; the catalog correctly has two, one per Protoss/Zerg
  faction), fixed by counting per name rather than asserting a flat list.
- **Rule-ID coverage** was already clean going in (`RCH-BG-*`/`BLG-BG-*`/`MOD-BG-*`/`SPO-BG-*` all
  240/240 implemented-and-tested per M10.4's own closing count) and stayed clean — this
  sub-milestone's own tests are integration-level and cite no rule ID a decider-level test hadn't
  already covered, exactly as scoped ("no new rules").
- **Doc corrections**: `docs/architecture.md §4`'s stale "`BuildingType` is a placeholder until
  M10" note now explains the permanent split instead (the enum stays a track-position placeholder
  by design; the real per-faction names live in `BuildingDef.printedName` since M6.10, and
  `BLG-BG-030`/`040` progression enforcement landed at M10.1). Three more stale M10-as-future
  references turned up nearby and got the same treatment: `OrderId.special`'s own doc comment no
  longer calls `SPO-BG-*` "out of scope until M10/M12" (only `SPO-BW-*` still is); the paragraph
  describing `Command.PlaceOrder`'s `special` field no longer calls it permanently inert; and the
  Special Order Pool forward-compatibility note now says M12 alone, not M10/M12. `docs/
  api-reference.md`'s own "Scope / status" line was bumped from milestone M10.4 to M10 (this
  sub-milestone added no contract change, so no table/field updates were needed beyond that).
- `./gradlew verify` is clean (886 tests, up from 878); rule coverage holds at 240
  implemented/tested — **M10 is complete, and the base game is feature-complete except Event-card
  effects**, clearing the way for M11.

---

## Deferred (confirmed out of scope, not overlooked)

- `SPO-BW-025`/`035`/`037`, `DEF-BW-*`, `MOD-BW-110`…`140`, `BLG-BW-095`/`097` — M12.
- The 39 Event-card designs' actual effects — M11.
- `UnitDef`/`BaseDef`/`TransportDef`'s own unenforced `componentCount` — a pre-existing gap this
  milestone does not adopt (see "Confirmed scope boundary" above).
- `VAR-BG-*`/`VAR-BW-*` variant flags — M13.
