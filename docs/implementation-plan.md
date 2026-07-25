# StarCraft: The Board Game — Rules Engine Implementation Plan

This document is the **build order** for the rules engine described in
[`docs/architecture.md`](docs/architecture.md). `docs/architecture.md` says *what* the engine is; this file says
*what to build first, in what sequence, and why*. It is a living plan — milestones will be
reordered or split as reality pushes back, but the reasoning behind the sequencing is meant to
stay stable.

Rule IDs (`PLAN-BG-040`, `BTL-BG-010`, …) refer to [`docs/rules.md`](docs/rules.md),
the completeness checklist.

---

## 1. Guiding principle: build the risky spine first, not the interesting rules

The instinct is to start with combat — it is the heart of the game and the most fun to model.
That is the wrong place to start. The evaluation below drives the whole plan.

**What is actually risky here is not the rules; it is the three architectural bets** that the
naïve `(state, command) → newState` shape does not support (see `docs/architecture.md` §1):

1. The **flow/interaction machine** — long, multi-actor, resumable resolutions (the `Frame`
   stack + the commit/reveal primitive; "what's legal next" is read off the stack on demand via
   `legalCommands`, never accumulated into a stored request type).
2. **Hidden information + deterministic randomness** — per-player redaction (applied to both
   the event stream and the bootstrap/reconnect snapshot) and the seeded RNG carried in state.
3. The **effect/hook system** — data-driven card/keyword/module behavior instead of a monolith.

Bets 1 and 2 underpin *everything*; if they are wrong, every rule written on top of them is
rework. Bet 3 only matters once cards exist. So the plan is:

- **Prove bets 1 and 2 as early and as cheaply as possible** — on the simplest real gameplay
  that exercises them, which is a **no-combat round** (Planning → Build → Regrouping). This is
  the walking skeleton.
- **Defer bet 3.** Do *not* build the hook system speculatively. Introduce it exactly when the
  first cards/keywords arrive (combat), so its shape is driven by real handlers, not guesses.
- **Defer combat, Setup interactivity, Brood War, variants, and the persistence upgrade** until
  the spine is proven — each is additive behind the `Engine` facade.

Two more decisions fall out of this principle and are worth stating up front because they save
weeks:

- **Start from hand-built `GameState` fixtures, not from interactive Setup.** Galaxy setup
  (`GAL-*`: planet placement, forced routes, z-axis) is itself a fiddly interactive subsystem.
  Building it first would gate all other work behind it. Instead, write a **test state builder**
  that constructs a legal mid-game state directly, and implement real interactive Setup later
  (M6), once the round loop it feeds already works.
- **`legalCommands` is not an afterthought — it is a testing instrument.** Implementing it
  alongside each phase gives property-based tests ("every command `legalCommands` offers is
  accepted by `reduce`; every accepted command was offered") and makes bots/UI free later. It is
  cheap per-phase and expensive to retrofit.

---

## 2. Cross-cutting concerns (established once, upheld every milestone)

These are not milestones; they are standing rules for *how* every milestone is built.

- **Rule-ID traceability.** Decide the mechanism in M0 and use it from the first handler:
  every rule predicate, reducer branch, and effect handler cites the rule ID(s) it implements,
  and every test is tagged with the ID(s) it exercises. Recommended: a `RuleId` enum/registry
  generated (or checked) against `docs/rules.md`, plus a small **coverage report** that
  lists which IDs have an implementation reference and a test — turning "are we done?" into a
  mechanical cross-check against the ~200 IDs. This is the project's progress dashboard.
- **Purity discipline.** `reduce` performs no I/O and never mutates its input; all randomness
  flows through the in-state seeded `Rng`. Enforced by review and by the replay tests below.
- **Test strategy, layered:**
  - *Unit tests per rule* — one or more tests per rule ID, the completeness backbone.
  - *Property tests via `legalCommands`* — the accept/offer round-trip invariant above; also
    "state stays serializable-and-reloadable after every command."
  - *Golden replay tests* — a recorded command log folds to a known final state; re-folding the
    same log through a later (bug-fixed) reducer is the regression net and validates the
    command-log persistence model.
  - *Apply-fold tests* — given a state and an event (or event sequence), `Applier.apply` produces
    exactly the expected next state, independent of whether `Decider.decide` would ever legally
    produce those events (`docs/architecture.md` §3.1). This keeps the mechanical `Frame`-stack and
    `Rng`-copy bookkeeping covered by its own small, direct test set rather than only exercised
    incidentally through `decide`.
- **Serialization is proven continuously, not at the end.** Every milestone's new state shape
  gets a round-trip (serialize → deserialize → equals) test, because "serializable snapshot" is
  a non-negotiable property, and drift is cheap to catch early and expensive to catch late.
- **BG/BW as config from day one.** Even while only base game is implemented, handlers gate on
  `Ruleset` (see `docs/architecture.md` §8) rather than hard-coding base-game assumptions, so the
  Brood War milestone (M12) is a data/flag merge, not a rewrite.

---

## 3. Milestones

Each milestone lists its **goal**, the **rules** it implements, and the **exit criterion** that
says it is done. Milestones M0–M5 are the walking skeleton and the first vertical slice; they are
the critical path and should not be parallelized away. M6+ are largely additive.

### M0 — Scaffolding & conventions
**Goal:** a compiling, testable Java project with the package skeleton and the traceability
mechanism in place.
- Build tooling (Gradle or Maven), **Java 21+** (records, sealed interfaces, pattern-matching
  `switch` are core to the design — see `docs/architecture.md` §2), JUnit 5, a persistent-collections
  library (Vavr or PCollections).
- Package skeleton per `docs/architecture.md` §10 (`state`, `catalog`, `command`, `event`, `reduce`,
  `rules`, `query`, `effect`, `view`, `rng`, `Engine`, `persistence`).
- The `RuleId` registry + coverage-report tooling (cross-cut §2).
- CI running tests + the coverage report.

**Exit:** an empty `Engine` implementation and one trivial passing test build in CI; the coverage
report runs and lists all rule IDs as "unimplemented."

### M1 — Domain types + catalog stub + state builder
**Goal:** the whole `GameState` data model as dumb, serializable, ID-keyed records — with **no
logic** — plus a minimal catalog and a fixture builder that constructs legal states.
- The **flat** `GameState` and its entity records (`docs/architecture.md` §4): `GameState`, `Flow`,
  `Rng`, `Ruleset`, `Player`, `WorkerPool`, `Unit`, `Order`, `Base`, `Transport`, `Planet`,
  `NavigationRoute`, `ResourceCard`, `EventCard`, `CardId`, and their id types. No `Entities`
  wrapper, no `Visibility` type — redaction is a view-layer concern from day one (§6), and
  `GameState` is flat at the top level with `Flow`/`Rng`/`Ruleset` as its only nested/sibling
  records. `CORE-BG-*` definitions live here as data shapes.
- A minimal **`catalog` package** (`docs/architecture.md` §10): stub `CardDef`, `UnitDef`, `PlanetDef`
  — just enough printed-fact data (owner-neutral stats, `techName`, `TechnologyOutcome`) for the
  fixture builder below to hand out pre-existing, catalog-bound ids rather than invent new ones.
  This is the id convention from day one (`docs/architecture.md` §4 principle 2): no monotonic counter
  ever mints an id at runtime, in M1 or later. The stub defs are aggregated in one `Catalog` root
  record (§11), not looked up statically/globally.
- **`CatalogExporter`** (`docs/architecture.md` §11): the generic, reflection-based `Catalog` → JSON
  exporter, wired to a `catalogExport` Gradle task and into `verify`, plus its golden-file
  drift-check test. Built now, generically, against the M1 stub so it costs nothing extra when
  M6/M9/M10/M12 add real catalog content later — this is the milestone where `catalog` is first
  introduced, so it's also where its client-facing export boundary is proven.
- A **`GameStateBuilder`** for tests: place planets/units/bases/orders directly using ids drawn
  from the M1 catalog stub, seed the RNG deterministically. This replaces interactive Setup until
  M6.
- Serialization round-trip test for the whole state.

**Exit:** a realistic two-player mid-game state can be built in a test (referencing only
pre-existing catalog ids, never minting one) and round-trips through serialization; `catalogExport`
runs clean and its drift-check test passes against the M1 catalog stub.

### M2 — The facade, the decide/apply split, and the flow stack
**Goal:** prove the interaction machine on one trivial order type, end to end. This is the single
most important architectural validation in the project.
- The `Engine` facade (`reduce` / `viewFor` / `legalCommands`) and `ReduceResult`
  (`docs/architecture.md` §3).
- Sealed `Command`, `Event`, and `Rejection` hierarchies (skeletal), and the `Flow` / sealed
  `Frame` types (`docs/architecture.md` §5) — no `InputRequest` type: `decide` and `legalCommands`
  read `stack` directly, so "what's legal next" is never a value `reduce` has to return.
- `reduce` decomposed into `Decider.decide` (rule evaluation → events, or a typed rejection —
  never state) and `Applier.apply` (the deterministic event fold → state, no rule evaluation),
  composed by the facade (`docs/architecture.md` §3.1). `Decider` is an **exhaustive pattern-match**
  over frames/commands; `Applier` owns every push/pop/rewrite of the `Frame` stack, keyed on
  event type — `decide` only ever reads the stack. A first-pass `viewFor` (even if it redacts
  nothing yet).
- Drive it with the **simplest possible order** (e.g. a no-op / pass) that pushes a frame,
  accepts a command that `legalCommands` currently offers, emits an event, and pops.

**Exit:** a command flows through `reduce` (`decide` then `apply`), mutates state functionally,
emits a typed event, and the flow stack advances/pops correctly; the seeded `Rng` survives
threading through `GameState` end to end (round-trips; the first real consumption — and the
first `Event` to carry a `rngAfter` snapshot — arrives with the first shuffle, M6); a replay test
folds a 2-command log to a known state.

### M3 — Planning Phase
**Goal:** first real gameplay; first real exercise of hidden info + turn cycling + event
redaction + `legalCommands`.
- `PLAN-BG-*`: four face-down orders per player in clockwise cycles (`PLAN-BG-020`),
  order-placement legality (`PLAN-BG-040`, via the `query` package), stacking (`PLAN-BG-050`,
  `PLAN-BG-080`), face-down secrecy (`PLAN-BG-030`, `PLAN-BG-060`).
- **Event redaction earns its keep here** — the steady-state channel this milestone proves: the
  `OrderPlaced` event delivered to a non-owner strips the order's type, showing only the public
  back (faction + placement order, per `PLAN-BG-060`). `viewFor` is built through the same
  redaction and only needs a smoke test here — bootstrap/reconnect isn't this milestone's concern.
- `legalCommands` returns legal order placements for the active player.

**Exit:** two players place all eight orders in correct turn order; each non-owner's copy of
every `OrderPlaced` event hides that order's type while still showing the stack shape and
placement order; a freshly-bootstrapped `viewFor` for either player agrees with what their event
history already told them; illegal placements are rejected with the rule ID that governs them.

**Post-hoc correction:** M3 originally shipped without enforcing that each player owns only a
fixed number of order tokens per type (two normal Build/Mobilize/Research each) — a player could
place more orders of one type than physical tokens exist. Fixed pre-M4 by adding `PLAN-BG-015`
(the token-count cap; the counts themselves are catalog data, `Catalog.normalOrderTokenCounts`/
`specialOrderTokenCounts`) and threading `Catalog` into `Decider`/`Engine`, closing a gap in the
original exit criterion. `OrderId` also now carries `special` alongside `type`, so the state
model can represent a special order token — inert until M10 wires `Command.PlaceOrder` to
actually request one.

### M4 — Execution of a Build order
**Goal:** the flow stack's first *multi-sub-step* resolution, plus resources — without combat.
Split into seven sub-milestones (full rule text, codebase gap analysis, and design rationale in
`docs/plans/m4-build-order-plan.md` at repo root — read that file before implementing any of these).

- **M4.1 — Catalog cost data & the resource-payment core.** `CORE-BG-100`…`150`, `RES-BG-010`…
  `100`. Adds real per-faction costs to `UnitDef` (currently has none) and to new catalog records
  for workers/transports/bases/buildings/modules, plus a new `ResourceCardDef` (mineral/gas type,
  capacity). Pure catalog + query work, no new `Frame`/`Command`/`Event`.
  **Known gap (post-M4.1, `docs/plans/m4-build-order-plan.md`'s Gap 3):** the payment fold primitive
  (`ResourcePaymentApplier`) classifies each card's outcome itself instead of `decide` doing so —
  a §3.1 violation not yet reachable by any event, but M4.5 must not call it as shipped; fix at
  M4.5 per Gap 3's corrected shape (`decide` classifies and refuses illegal assignments outright,
  emits the per-card outcome map on the event, `apply` only installs it).
- **M4.2 — ExecutionFrame skeleton & bare order execution.** `EXEC-BG-010/020/030/040/080`. Adds
  `Frame.ExecutionFrame`, `Command.ExecuteOrder`, `Event.OrderExecuted`; also fixes the missing
  Planning→Execution stack transition via a dedicated `Event.ExecutionPhaseBegan` emitted by
  `decide` — not `Applier` inferring the transition from an empty pending schedule, which would
  leave the phase change untold to clients (docs/architecture.md §3.1). (`Event.OrderExecuted` was
  later split into `OrderRevealed`/`OrderReturned`/`ExecutionTurnAdvanced`, a post-M4.3
  event-granularity correction ahead of M4.4 — see CLAUDE.md.)
- **M4.3 — Event-card option, later refined to drop obstruction.** `EXEC-BG-050/060`
  (`EXEC-BG-070` deferred to M4.7). `decide`, not `Applier`, computes "who's next" (a `next` field,
  per docs/architecture.md §3.1). Went through two post-hoc corrections, both recorded in
  `docs/plans/m4-build-order-plan.md`: (1) the event-granularity split — one atomic `OrderExecuted`/
  `EventCardDrawn` became `OrderRevealed`/`OrderReturned`/`ExecutionTurnAdvanced` plus a slimmed
  `EventCardDrawn(player, card)`, since a Build order's future `BuildFrame` (M4.4) needs reveal and
  return-and-advance to be separable events; (2) the `Command.RevealOrder` split — reveal became
  its own mandatory first-act command, `ExecuteOrder`/`TakeEventCardOption` now only resolve an
  already-revealed order. Obstruction (`EXEC-BG-070`) was dropped in the same pass, not just
  disabled: as of the `RevealOrder` split, an obstructed player has no legal command whatsoever
  (`RevealOrder` needs a top-of-stack order to name), so it can no longer be modeled as a
  pseudo-command at all — it needs a real command-less, engine-driven transition. Moved to its own
  M4.7 rather than bolted onto this command-shape fix.
- **M4.4 — BuildFrame skeleton: the 3 fixed sub-steps.** `BLD-BG-010/020/030/040/050/060/070`.
  Adds `Frame.BuildFrame`, `BuildStep`, `Command.PassBuildStep` (explicit sub-step advance),
  prerequisite gating. Content-free (stub action only). `Command.ExecuteOrder` — not
  `RevealOrder` — pushes the frame: a Build order's frame only opens once the player actually
  commits to executing, so `EXEC-BG-050`'s Event-card option stays available for it right up to
  that point, exactly like every other order type.
- **M4.5 — Build sub-step content: construction, purchase, limits.** `BLD-BG-080`…`160`, stubbed
  `UNIT-BG-030` (Zerg's real `UNIT-BG-080` alternative deferred to M6, same as `UNIT-BG-040`).
  Five atomic construction commands (`BuildWorkers`/`BuildTransport`/`BuildUnit`/`BuildBase`/
  `PurchaseBuildingOrModule`) joining M4.1's payment primitive with M4.4's frame — `decide`
  classifies the proposed payment and refuses outright on any illegal or cost-mismatched card
  (M4.1's Gap 3 correction), emitting the per-card outcome map only once the whole assignment is
  legal. A new `engine.query.ConstructionQuery` supplies area/route/base legality and the stubbed
  build-limit formula. `UNIT-BG-010`/`020` (real per-area unit limits) turned out to need catalog
  data that doesn't exist yet (planets are still M1's illustrative stub) — deferred to M6's real
  Galaxy/Setup, discovered and confirmed with the user rather than invented. Per-faction costs
  also needed a `Faction` per player that `Player` doesn't have (deferred to M6) — resolved with a
  new `Catalog.leaders(): Map<PlayerId, Faction>` keyed by leader name instead of adding the field
  to `Player`. `legalCommands` cannot enumerate every valid worker-to-Resource-card payment (an
  unbounded space); it offers one canonical, non-force-mining payment per construction candidate
  instead, a documented simplification. Full rationale for all three in `docs/plans/m4-build-order-plan.md`.
- **M4.6 — Voluntary destruction.** `UNIT-BG-070` (implemented); `UNIT-BG-050/060` (documented as
  deferred — no per-faction physical-component-count data exists yet). Three commands
  (`DestroyUnit`/`DestroyBase`/`DestroyTransport`), decided with the user over one polymorphic
  command — mirrors M4.5's separate `BuildUnit`/`BuildBase`/`BuildTransport`, since destruction
  shares no frame state across the three entity kinds the way `PurchaseBuildingOrModule`'s two
  purchase kinds do. Legal any time the acting player is `Frame.ExecutionFrame.current` —
  `Decider` scans past an open `Frame.BuildFrame` rather than requiring it on top, so destruction
  stays legal mid-Build-order and isn't tied to any order at all. The battle exclusion is
  vacuously satisfied today: no `Frame.BattleFrame` exists until M8.
- **M4.7 — Obstruction & forced draw.** `EXEC-BG-070`. Restores obstruction as a command-less,
  engine-driven transition rather than a pseudo-command: a single private helper in `Decider`
  (`resolveObstruction`, or `react` per docs/architecture.md §3.1's own name for this seam), called from
  **one seam** — the top of the public `decide` dispatcher, not from inside each phase-ending
  branch — folds a command's own decided events against a local, scratch copy of state, checks
  whether the newly-current player is obstructed (`ExecutionTurnQuery.isObstructed`, restored from
  the dead code M4.3's correction deleted), and if so synthesizes that player's forced
  `Event.EventCardDrawn` + `Event.ExecutionTurnAdvanced`, folding and repeating until landing on a
  genuinely reachable player — cascading through any number of consecutively-obstructed players
  within one `reduce` call. Termination is provable (some planet's top order always has a
  non-obstructed owner, bounding the cascade at `turnOrder.size()` steps), not just assumed.
  Composes with `EXEC-BG-080` (already implemented since M4.2, `ExecutionTurnQuery.nextTurn`'s
  silent skip of a player with zero orders left): `isObstructed` must itself require the player
  have at least one remaining order, not just "none on top of a stack," or it reads as vacuously
  obstructed for someone who's simply finished — a real bug the milestone review caught, guarded
  by a dedicated mixed-cascade test (an obstructed player and a finished player interleaved in one
  `reduce` call). Full design rationale in `docs/plans/m4-build-order-plan.md`.

Suggested order: M4.1 → M4.2 → M4.3 → M4.4 → M4.5 → M4.6 → M4.7, each run as its own solo-mode
milestone. M4.7 is last regardless of dependency order — it's the one sub-milestone that changes
`decide`'s internal shape (the `react`/cascade seam) rather than adding a `Command`/`Event`/`Frame`
within the existing one.

**Exit:** a player reveals and resolves a Build order across its sub-steps, pays with workers,
respects build/unit limits, can instead take the Event-card option, and is automatically drawn
past when obstructed — all validated against `legalCommands`, not a stored request type.

### M5 — Regrouping Phase → **first vertical slice complete**
**Goal:** close the round loop with the ordered-step machine and end-of-round bookkeeping. Split
into seven sub-milestones (full rule text, codebase gap analysis, and design rationale in
`docs/plans/m5-regrouping-plan.md` at repo root — read that file before implementing any of these).

- **M5.1 — Catalog data & the `Flow.firstPlayer` fix.** No new rule IDs directly, but unblocks
  everything downstream: per-area conquest-point values on `PlanetDef`, a minimal real
  `EventCardDef` (`kind`/`stage`/`keepInPlayArea`), per-faction `combatCardHandLimit`. Also fixes a
  latent bug found while planning this milestone: `Flow.firstPlayer` has been a fully inert field
  since M2 — every "who starts this cycle" computation (`Decider.decidePlaceOrder`/
  `expectedPlacer`, `Applier.applyOrderPlaced`'s `fullPlacementSchedule`) hardcodes
  `turnOrder().get(0)` instead of resolving from `firstPlayer`'s index, harmless only because no
  fixture has ever made the two differ. `REGR-BG-190`'s rotation (M5.6) would otherwise do
  nothing.
- **M5.2 — `RegroupingFrame`/`GameOverFrame` skeletons & the Execution→Regrouping transition.**
  `REGR-BG-010`, the phase-transition half of `RND-BG-020`. A new `Frame.RegroupingFrame` (a
  content-free step cursor, mirroring `BuildFrame`'s shape) and a new terminal
  `Frame.GameOverFrame(VictoryKind, Set<PlayerId> winners)` — introduced now even though nothing
  pushes it until M5.4, with `Decider`'s dispatch refusing every command once it's the stack top
  (`Rejection.GameOver`), the same seam `resolveObstruction` (M4.7) already occupies.
- **M5.3 — Steps 1–4: the automatic destroy/lose/gain/retrieve cascade.** `REGR-BG-020`…`100`. All
  four steps fold automatically inside one `decide` call once Regrouping opens — no player command
  needed at all, since each step is a pure function of the state Regrouping was entered with. This
  is the first real use of `docs/architecture.md` §3.1's predicted-but-unbuilt `react()` cascade loop,
  earlier than that section guessed (M6/M8) — the same local-fold-and-recheck shape
  `resolveObstruction` established, applied to a step sequence instead of a repeated check. Reuses
  M4.6's `UnitDestroyed`/`BaseDestroyed`/`TransportDestroyed` events for the rule-driven (not
  voluntary) destruction, generalizing their Javadoc rather than minting parallel event types.
- **M5.4 — Steps 5–7: conquest points, Normal Victory, Special Victory (stub) → `GameOverFrame`.**
  `REGR-BG-110`/`120`/`130`, `WIN-BG-010`/`020`/`030`/`050`/`060`/`110`/`120`/`130`. Full
  `WIN-BG-030` tiebreaker chain implemented for real. Special Victory (`WIN-BG-040`) runs as a
  documented no-op — no catalog data models a faction's objective yet, same deferral category
  M4.5 gave `UNIT-BG-040`/`080`. Aldaris's threshold/End-game exceptions are cheaper than they
  look: Aldaris is already a fixture-registered base-game leader (`CatalogFixtures.leaders()`),
  so "is Aldaris in play" is just a `PlayerId` lookup, no new catalog data.
- **M5.5 — Step 8: Play Event Cards.** `REGR-BG-140`/`150`/`160`/`170`, `WIN-BG-070`. Deliberately
  does **not** build `docs/architecture.md` §5's general reusable commit/reveal frame, despite being
  one of that section's own three named examples — the "simultaneous secret read" is really N
  independent, order-irrelevant private reveals that auto-cascade like M5.3's steps, and what
  follows is a strictly sequential public turn cycle (a `PlayerId` queue cursor, the same shape
  `PlanningFrame`/`ExecutionFrame` already use), not a multi-player synchronized commit at all.
  Building the general primitive for a call site that doesn't need synchronization would be the
  exact speculative abstraction CLAUDE.md warns against — deferred to whenever a genuine second
  consumer (face-down combat cards, M8; Leadership selection, M12) needs it.
- **M5.6 — Steps 9–10: hand-limit discard, first-player pass, next round's Planning Phase.**
  `REGR-BG-180`/`190`. A bespoke `PSet<PlayerId>` discard roster (order genuinely doesn't matter
  here, unlike M5.5's turn order), not the general primitive either. Closes this milestone's own
  version of the Planning-phase-transition gap: `decide` emits `Event.PlanningPhaseBegan
  (firstPlayer, pending)` alongside `FirstPlayerPassed`, mirroring `ExecutionPhaseBegan`'s existing
  precedent, instead of `Applier` inferring the next round's fresh `PlanningFrame` from an empty
  stack. Also retires the standing violation this gap was hiding: `Applier.applyOrderPlaced`
  today re-derives the fresh schedule itself (`ORDERS_PER_PLAYER`/`fullPlacementSchedule`,
  `RuleId.PLAN_BG_010`) instead of installing a `decide`-computed fact — fixed by promoting
  "orders per player per round" to a new `Catalog.ordersPerRound` fact (independent of
  `normalOrderTokenCounts`, which sums to 6 per `PLAN-BG-015`) that `decide` reads to build
  `pending` (`RoundQuery.seatingOrder` × `catalog.ordersPerRound()`); `Applier` just installs it,
  losing its `ORDERS_PER_PLAYER` constant and its only `RoundQuery` dependency entirely. **This is the
  sub-milestone where the milestone's exit criterion (below) is actually met** — M5.7 is
  additional hardening on top of an already-complete round loop.
- **M5.7 — Elimination (`WIN-BG-090`/`100`) & Elimination Victory (`WIN-BG-080`), continuous.**
  Sequenced last, deliberately, mirroring M4.7's own late sequencing — the one sub-milestone that
  changes `decide`'s dispatch shape (a private `resolveElimination` cascade, checked after every
  command across every phase) rather than adding content inside `RegroupingFrame`. Needed because
  M4.6's voluntary `DestroyUnit`/`DestroyBase`/`DestroyTransport` can already zero a player out
  today, mid-Execution-Phase, un-flagged by anything currently in the engine.

Suggested order: M5.1 → M5.2 → M5.3 → M5.4 → M5.5 → M5.6 → M5.7, each run as its own solo-mode
milestone, for the same reasons M4's sub-milestones were sequenced this way — see
`docs/plans/m5-regrouping-plan.md`.

**Exit — this is the architecture's proof-of-life:** a full **base-game, no-combat round runs
end to end** (Planning → Build → Regrouping → next round's first player rotated), driven entirely
by commands, with correct redacted views and a re-foldable command log. If this holds, the three
hardest structural pieces (interaction stack, redacted views, deterministic RNG) are validated
and combat can be taken on with confidence.

### M6 — Setup & Galaxy (real game initialization)
**Goal:** replace the M1 fixture builder with real interactive setup so genuine games can begin.
Split into ten sub-milestones (full rule text, codebase gap analysis, and design rationale in
`docs/plans/m6-setup-galaxy-plan.md` at repo root — read that file before implementing any of these).
Base game only throughout — every `SET-BW-*`/`GAL-BW-*` rule (Leadership-card choice, Leadership-
driven starting units) stays deferred to M12, same treatment every other `-BW-` family has had
since M1.

- **M6.1 — Catalog & state schema: `Player.faction`, real data shapes, interim content.** Adds
  the one field every later sub-milestone needs — `Player.faction: Faction` — finally retiring
  `Catalog.leaders()`'s stand-in role (a gap CLAUDE.md's M4.5 entry named directly: "per-faction
  costs need a `Faction` per player, but `Player` has none, deferred to M6"). Also lands every new
  catalog shape M6 needs (`PlanetDef.connectorSlotCount`/`unitLimitPerArea`,
  `Catalog.factionCardPool`/`startingUnits`/`startingWorkers`/`eventDeckRemovalCounts`,
  `EventCardDef.printedName`) with interim placeholder content — real content is M6.10's job, not
  this one.
- **M6.2 — `SetupFrame` skeleton & the bootstrap factory.** Content-free step-cursor `Frame
  .SetupFrame`, mirroring `BuildFrame`/`RegroupingFrame`'s own skeleton-first pattern, plus the
  one genuinely new architectural piece M6 needs: a pure factory (outside `decide`/`apply`, since
  it evaluates no rule) that produces the minimal pre-game `GameState` a real client can hand to
  `Engine.reduce` — nothing before M6 could create a game from nothing at all.
- **M6.3 — Pre-galaxy `SET-BG` steps.** `SET-BG-010`/`020`/`050`/`060`/`070`, `BLG-BG-060`. First
  player determination and Event-deck assembly are zero-agency auto-cascades (no command, the
  same shape M5.3 gave Regrouping's automatic steps); faction choice is a real turn cycle
  (`Command.ChooseFaction`) that also installs each faction's starting Level-1 building. This is
  the earliest point `decide` needs real RNG shuffles (`SET-BG-050`'s per-stage shuffle, first use
  of the seeded `Rng` for anything beyond round-tripping).
- **M6.4 — Planet draw.** `GAL-BG-010`/`020`. Another zero-agency RNG auto-cascade: shuffle the
  full planet pool, deal two per player in seating order.
- **M6.5 — Two-round planet + base placement, forced routes, resource claiming.** `GAL-BG-030`–
  `080`, `GAL-BG-130` — the milestone's centerpiece. `GAL-BG-060`'s forced multi-connection
  turns out not to need any new stored geometry: planet positions are fully derivable by walking
  `GameState.routes()`'s existing `NormalRoute` edges (a BFS from the round-1 center planet,
  `Planet.Side`'s already-fixed 4-direction abstraction supplying the direction vectors) — a new
  `engine.query.GalaxyPlacementQuery` does this on demand, nothing new on `Planet` itself
  (`docs/architecture.md` §4 principle 4, the same "don't store what's derivable" reasoning that
  already killed `Planet.connectorSides`). A placing player names one anchor attachment; `decide`
  computes every resulting route (the anchor plus any forced extras) itself.
- **M6.6 — Z-axis route placement.** `GAL-BG-090`–`120`. No position derivation needed at all —
  only open-slot legality over already-placed state.
- **M6.7 — Starting units, transport, worker pool.** `GAL-BG-140`/`150`/`160`. The first real
  consumer anywhere in the engine of `UNIT-BG-010`/`020`'s per-area unit limits (M6.1's
  `PlanetDef.unitLimitPerArea`).
- **M6.8 — Post-galaxy `SET-BG` steps → first `PlanningFrame`.** `SET-BG-090`/`100`. Technology/
  Combat deck split and the starting hand draw (incl. Terran's 8-card hand), then `SetupFrame` is
  popped and replaced by the game's first-ever `Frame.PlanningFrame` — closing the exact gap this
  milestone's own exit criterion names: the first `PlanningFrame` is pushed by an explicit event
  from Setup completing, not inferred from an empty stack, reusing M5.6's `Catalog.ordersPerRound`
  fact for the schedule. **This is the sub-milestone where M6's exit criterion is actually met.**
- **M6.9 — Reclaim `UNIT-BG-040`/`080`.** Faction-gated unit types and Zerg's building-type-count
  build limit, replacing M4.5's stubs now that `Player.faction` (M6.1) is real. Sequenced late,
  mirroring M4.7/M5.7's own "cross-cutting reclaimed work goes last" pattern, though this one only
  touches existing `ConstructionQuery`/`BuildDecider` code, not `decide`'s dispatch shape.
- **M6.10 — Real catalog content ingestion.** Swaps every M6.1 interim placeholder (planets,
  per-faction Combat/Technology decks, starting units/workers, Event deck) for real, full
  physical-game data — pure content substitution against an already-proven schema, gated on the
  user supplying source material rather than the agent researching or recalling it. Can slot in
  whenever that material arrives, including after M7+ has already started.

Suggested order: M6.1 → M6.2 → … → M6.9, each its own solo-mode milestone; M6.10 has no code
dependency (only an external one, the source material) and can run whenever that arrives.

**Exit:** a game can be created from scratch via commands (no fixture) and lands in a state the
M3–M5 loop accepts.

### M7 — Mobilize & movement (no battle yet)
**Goal:** movement, navigation, and transporting — the prerequisite for combat, kept separate so
movement bugs don't tangle with combat bugs.
- `MOB-BG-*`: move within a planet (`MOB-BG-030`), transport across routes (`MOB-BG-040`/`070`/
  `080`), the "end on active planet / at most one enemy area" constraints (`MOB-BG-050`/`060`),
  unit-limit-plus-two on attack entry (`MOB-BG-090`), z-axis parity (`MOB-BG-100`…`120`).
- `CORE-BG-050`/`070` adjacency + transport bridging in the `query` package.
- Movement that ends in an enemy area **pauses**: push a `BattleFrame` and stop (the battle is
  M8). Until M8, resolve such a case as a stub outcome so the flow is observable.

**Exit:** units move and transport legally across a placed galaxy; entering an enemy area pushes
a battle frame and requests the first battle decision.

### M8 — Combat core: the 9-step battle driver
**Goal:** the whole battle *structure* — every fact readable from a card's printed value columns,
and none of its ability text. This is the largest single milestone. Full plan:
`docs/plans/m8-combat-core-plan.md`.
- Catalog first: unit combat stats (`GVF-BG-010`/`020` type & target capabilities, `CBT-BG-080`
  support values) from user-supplied `docs/data/units.csv`, plus combat-card values and the
  standard/reinforcement type split. Adds the missing `PROTOSS_ARCHON`.
- `BTL-BG-010` 9-step sequence as `BattleFrame` progression (all nine steps present; steps 2 and 8
  auto-skip until M9); `CBT-BG-*` skirmish formation (`CBT-BG-040`…`130`); `GVF-BG-*` targeting.
- Incremental, revisable skirmish arrangement (`PairSkirmish`/`UnpairSkirmish`/`ConfirmArrangement`)
  — the pairing space is factorial, so `legalCommands` must never enumerate a bundled arrangement.
- Face-down card placement (`BTL-BG-070`/`080`/`120`), **sequential attacker-then-defender, not
  simultaneous** — see the §5 correction below. Hiddenness is view-projector redaction only.
- Skirmish resolution: major/minor selection (`BTL-BG-160` terms 1 & 4, `170`/`190`), reinforcement
  eligibility (`BTL-BG-090`…`110`), targeting (`GVF-BG-030`…`060`), retreats & outcomes
  (`BTL-BG-250`…`320`).
- Deletes M7.3's `Event.BattleStubResolved` placeholder wholesale.
- **No effect/hook system here** — see M9 and the bet-3 note in §4.

**Exit:** a full round — Planning, Execution including a real resolved battle, Regrouping — folds
from a recorded command log to a known final state, on top of M6's from-scratch bootstrap.

### M9 — Combat cards & keywords + the effect/hook system is born
**Goal:** every printed ability on every Combat and Technology card, as typed data dispatched
through named hook points. Bet 3 is retired here, shaped by ~60 real ability instances. Full plan:
`docs/plans/m9-combat-cards-keywords-plan.md`.
- `engine.effect`: the hook registry, plus a sealed `Ability` hierarchy in `catalog` — typed data,
  hand-authored per card, **no code escape hatch** (a Java handler could never be exported by
  `CatalogExporter`, §11). Hook points are derived from the real card data, not guessed.
- `BTL-BG-160` becomes an **ordered modifier pipeline**, not a sum: capability → support → additive
  → override. `Stasis Field` sets both finals to 0 and `Ensnare` zeroes opposing support, so a flat
  sum cannot express the real cards.
- `KEY-BG-*` keywords: Gain (`110`), vs. (`070`), Cancel (`050`/`060`), Cloaking/Detector
  (`020`…`040`), specialty support (`230`), Assist (`080`…`100`), Splash damage (`140`…`220`).
- Battle rules M8 deferred: start-of-battle abilities (`BTL-BG-030`), timing (`210`), simultaneous
  ordering (`220`), splash resolution (`240`), `BTL-BG-290`'s all-Assist exception.
- Authors Technology-card abilities too (a Technology card in a Combat deck *is* a Combat card,
  `RCH-BG-060`); M10 only makes them purchasable.
- Sequenced hook system → skirmish-local keywords → Assist → Splash, so the two structurally
  invasive families land last against a proven API.

**Exit:** every card with printed text has typed abilities (asserted mechanically); representative
cards for each `KEY-BG-*` keyword resolve correctly as registered handlers; the 9-step driver
contains no keyword-specific `if`s.

### M10 — Research, technologies, modules, special orders
**Goal:** the remaining base-game order types and the systems they unlock. Full plan:
`docs/plans/m10-research-modules-buildings-plan.md`.
- `RCH-BG-*` (Event draw, Combat-card draw, technology purchase, deck reshuffle `RCH-BG-080`).
- `MOD-BG-*` modules (Supply, R&D, the three Air Support abilities) as hook handlers.
- `SPO-BG-*` special orders (special Build/Mobilize/Research), gated on R&D modules.
- `BLG-BG-*` buildings + the building→unit reference table.

**Exit:** all base-game order types and module/tech/building effects are implemented and
rule-ID-covered; **the base game is feature-complete** *except* Event-card effects (M10.5).

### M10.5 — Event-card effects
**Goal:** the 39 Event-card designs' actual content. Added after the original plan was written —
hence the fractional number, which keeps every downstream milestone's numbering stable.

This milestone closes a genuine hole rather than extending the plan: `REGR-BG-140`'s *flow* has
worked since M5.5, but every card's effect has been an inert no-op, and `RegroupingDecider`'s own
comment deferred them to "the hook system, M8+" — a milestone that was never actually written. All
39 designs in `docs/data/event_cards.ods` carry real mechanical text (`Flawless Defense Plan`: +2
health per skirmish; `Retreat`: cancels a battle before cards are drawn; `Stellar Maelstrom`:
destroys transports on a route; `Stalling Tactic`: grants a conquest point).

- Event-card abilities as typed data on M9's `Ability` hierarchy, reusing M9's hook registry.
- Effects span every phase — Planning (`Preemptive Action`, `Unexpected Action`), battle (`Flawless
  Defense/Attack Plan`, `Retreat`, `Advanced Reconnaissance`), Regrouping (the `Strategy` family),
  resources, transports, and conquest points. This is the milestone that proves the hook registry
  is genuinely not battle-scoped.
- The `Strategy` subtype and its mutual-exclusion rule ("discard this card if you execute another
  Strategy Event card") is a real, currently unmodeled card-level constraint.

**Placed after M10, not after M9, by dependency:** `Base Construction` needs M10's building/module
purchase, `Technological Advance`/`Technological Breakthrough` need `RCH-BG-050`/`060`, and
`Unconventional Strategy` needs `SPO-BG-*` and `MOD-BG-030`. Placing it here means no card stubs.

**Exit:** every Event card with printed text has typed abilities and resolves correctly; **the base
game is genuinely feature-complete.**

### M11 — Persistence upgrade (command log → durable source of truth)
**Goal:** graduate persistence from the M2 in-memory snapshot/log to the full hybrid
(`docs/architecture.md` §7). Slottable earlier if a real client appears, but nothing depends on it.
- Append-only command log (commands + resolved RNG) as the durable, re-foldable source of truth;
  fold-on-load rebuilds the in-memory snapshot-stack cache; O(1) undo/inspection/reconnection.

**Exit:** a game persists as a command log, reloads by folding through the reducer to an
identical state, and survives a reducer bug-fix by re-folding to a corrected state.

### M12 — Brood War layer
**Goal:** merge all `-BW-` rules as data + ruleset flags, not a fork (`docs/architecture.md` §8) —
validating that the day-one BG/BW gating actually pays off.
- New subsystems: `DEF-BW-*` (Defend order + guard tokens, incl. the Planning-phase immediate
  resolution `PLAN-BW-055`), `INST-BW-*` installations, `LEAD-BW-*` Leadership cards (+ the new
  setup/regrouping choose-leadership steps and `REGR-BW-015`'s 11-step order), `HERO-BW-*`
  heroes, the new `MOD-BW-*` modules, `KEY-BW-*` keywords (Collateral Damage, Mind Control,
  Recharge, Sacrifice), `SPO-BW-*` Special Order Pool, `RES-BW-105` resource tokens.
- Superseded base rules select via the `Ruleset` flag; base-only play is unaffected.
- Installations, Leadership hands, and guard tokens are new state shapes not modeled before M12
  (`docs/architecture.md` §4 "Deferred"). A Leadership/Event-card effect granting a player an extra
  permanent resource (`CORE-BG-150`/`RES-BG-060` style) needs **no new field** on `ResourceCard`:
  it's a `PermanentResourceId(owner, index)` (already carries its owner directly, `docs/architecture.md`
  §4), and which Leadership card granted it is derived by reading the player's `LeadershipHand`
  (modeled this milestone) against a card→resource catalog lookup — provenance is recomputed from
  state, not stored redundantly on the resource itself.
- Mind Control (`KEY-BW-260`) needs `Unit` to track an `originalOwner` alongside `controller`,
  since a mind-controlled unit still draws from its original owner's Combat deck.

**Exit:** a full Brood War game runs; toggling `Ruleset.broodWar` cleanly selects BG vs BW
behavior on every superseded rule.

### M13 — Variants & game modes
**Goal:** the optional/variant flags on top of a complete rule set.
- `VAR-*` (Team Play, Galactic Conquest, and the BW optional rules) and `SCEN-BW-*`
  (Survival, Scenario framework) as `Variant` flags toggling the relevant victory/elimination/
  setup rules.

**Exit:** each variant flag measurably changes the governed rules and is rule-ID-covered.

---

## 4. Sequencing rationale at a glance

- **M0–M5 is the critical path and de-risks the whole design** before a line of combat is
  written. Do not skip ahead to combat; a wrong flow-stack or view-projector decision found at
  M8 is far more expensive than one found at M5.
- **M6 (real Setup) deliberately comes *after* the round loop it feeds,** because a fixture
  builder unblocks M2–M5 immediately and Setup is a self-contained interactive subsystem with no
  downstream dependents.
- **The effect/hook system (bet 3) is born at M9, not M8 and not earlier** — its API is shaped by
  real combat handlers instead of speculation. This originally said M8; the M8/M9 re-split moved
  every card ability into M9, and with it every real handler. M8's only remaining hook candidate
  was the attack/health computation — one call site, one implementation — so building the registry
  there would have shaped the API against a single artificial consumer, which is exactly what this
  bullet's own reasoning forbids. M8 implements that computation as an ordinary `engine.rules`
  predicate; M9.1 refactors it through the pipeline with M8's tests unchanged.
- **The commit/reveal primitive is *not* needed for combat, and moves to Brood War.**
  `docs/architecture.md` §5 named three consumers; verification against `docs/rules.md` found two
  of them wrong. `BTL-BG-070` is sequential — the attacker plays all his cards first, and the
  rule's own note makes the defender's resulting informational advantage the point. `REGR-BG-140`
  is simultaneous only in its *reading* step, which carries no decision; its execution is
  sequential clockwise, and M5.5 already implemented it that way. `LEAD-BW-020` is the sole genuine
  consumer, so the primitive is built with the Brood War layer, when its only real need appears.
- **Persistence upgrade (M11) and Brood War (M12) are intentionally late** because the facade and
  the day-one ruleset gating make them additive, not structural.
- **Every milestone ends feature-complete and tested for its scope,** with rule-ID coverage as
  the objective progress metric.

## 5. Immediate next step

Start **M0**: stand up the Java 21 project (Gradle, JUnit 5, persistent collections), lay down
the `docs/architecture.md` §10 package skeleton, and implement the `RuleId` registry + coverage report
against `docs/rules.md`. The first green build is an empty `Engine` plus the coverage report
listing every rule ID as unimplemented — the scoreboard the rest of the plan fills in.
