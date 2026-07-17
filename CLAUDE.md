# CLAUDE.md

Guidance for AI agents working in this repository. Read this first, then the three design
docs it points to.

## What this is

A standalone, deterministic **rules engine** for a digital implementation of *StarCraft: The
Board Game* (Fantasy Flight, 2007) plus its *Brood War* expansion. Scope right now is the
**engine only** — a self-contained, pure core with no networking, no persistence backend, and
no UI. It is designed to later be wrapped by a multiplayer server, so every decision is made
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
  machine, the view projector, the effect/hook system, persistence. Rule IDs are cited
  throughout and should be cited from code and tests the same way.
- **`docs/implementation-plan.md`** — *what to build first, in what order, and why*: milestones
  M0–M13, walking-skeleton-first. **This is the roadmap — consult it to know what milestone
  we're in and what's in/out of scope for the current work.**

When a design question comes up, the answer is very likely already in one of these three. Cite
the relevant section (e.g. "`docs/architecture.md §5`") rather than inventing a new approach.

## Current status

**M0–M5 done. M6.1–M6.5 done; M6.6 next.**

- **M0** — project scaffolding, package skeleton, `RuleId` registry + coverage tooling.
- **M1** — full `GameState` data model (flat, ID-keyed records), the `engine.catalog` stub +
  `CatalogExporter`, and the `GameStateBuilder` test fixture. See `docs/architecture.md §4`/`§11`.
- **M2** — `Engine` facade, the `Decider.decide`/`Applier.apply` split, and the flow stack proven
  end-to-end on a trivial `Pass` order. See `docs/architecture.md §3.1`/`§5`.
- **M3** — Planning Phase (`PLAN-BG-*`) and the view projector's first real redaction. Also added
  `PLAN-BG-015` (order-token cap), baked `type`/`special` into `OrderId`, and replaced
  `Order.stackIndex` with `orderStacks` list order — all reflected directly in `docs/architecture.md
  §4`/`§6`, not just here.
- **M4.1** — catalog cost data + the resource-payment core (`CORE-BG-100`–`150`, `RES-BG-*`).
- **M4.2** — `ExecutionFrame` and the bare `ExecuteOrder` turn cycle (`EXEC-BG-010/020/030/040/080`).
- **M4.3** — the Event-card option, later split into `RevealOrder`/`ExecuteOrder`/
  `TakeEventCardOption` and `OrderRevealed`/`OrderReturned`/`ExecutionTurnAdvanced` events.
  Obstruction (`EXEC-BG-070`) was dropped and deferred to a new **M4.7**, since it needs a
  command-less engine-driven transition that doesn't fit the current facade shape.
- **M4.4** — `Frame.BuildFrame`, the `BuildStep` enum, and `Command.PassBuildStep`
  (`BLD-BG-010`–`070`), content-free. `Command.ExecuteOrder` — not `RevealOrder` — is what pushes
  the frame, so `EXEC-BG-050`'s Event-card option stays a real alternative right up to the moment
  a Build order is actually committed to.
- **M4.5** — real construction/purchase content (`BLD-BG-080`–`160`, stubbed `UNIT-BG-030` and,
  as a side effect of its formula, `MOD-BG-020`): five atomic commands (`BuildWorkers`,
  `BuildTransport`, `BuildUnit`, `BuildBase`, `PurchaseBuildingOrModule`) joining M4.1's payment
  primitive with M4.4's frame, plus a new `engine.query.ConstructionQuery` for area/route/base
  legality. Two corrections made mid-milestone, discovered by walking the design through with the
  user rather than guessing: (1) per-faction costs need a `Faction` per player, but `Player` has
  none (deferred to M6) — resolved via a new `Catalog.leaders(): Map<PlayerId, Faction>` keyed by
  leader name, not by adding a field to `Player`; (2) `legalCommands` can't enumerate every valid
  worker-to-Resource-card payment (an unbounded space, unlike every other command's parameters) —
  it offers one canonical, non-force-mining payment per construction candidate instead
  (`LegalCommandGenerator.canonicalPayment`), documented as a scoped simplification, with the "every accepted
  command was offered" property test narrowed accordingly. Real per-area unit limits
  (`UNIT-BG-010`/`020`) and faction-gated unit types (`UNIT-BG-040`/`080`) stay deliberately
  unimplemented — no catalog data for the former, no faction identity for a legality check on the
  latter — same "documented gap" treatment M3 gave special orders.
- **M4.6** — voluntary destruction (`UNIT-BG-070`): three commands, `DestroyUnit`/`DestroyBase`/
  `DestroyTransport` (a design choice made explicitly with the user, over one polymorphic command,
  mirroring M4.5's separate `BuildUnit`/`BuildBase`/`BuildTransport` rather than
  `PurchaseBuildingOrModule`'s single-command-plus-sealed-variant shape, since destruction shares
  no frame state across the three entity kinds the way the two purchase kinds do). Legal any time
  the acting player is `Frame.ExecutionFrame.current`, found by scanning past an open
  `Frame.BuildFrame` rather than requiring the `ExecutionFrame` on top — independent of whether a
  Build order happens to be mid-flight, and not tied to any order at all. `UNIT-BG-050`/`060`
  (physical component-count limits) and the battle exclusion stay deliberately unimplemented — no
  component-count catalog data for the former, no `Frame.BattleFrame` at all until M8 for the
  latter (so "except during a battle" is vacuously true today) — same "documented gap" treatment
  M4.5 gave `UNIT-BG-010`/`020`/`040`/`080`.
- **M4.7** — obstruction restored for good (`EXEC-BG-070`, composing with the already-implemented
  `EXEC-BG-080`): a command-less, engine-driven cascade, not a pseudo-command. One private helper,
  `Decider.resolveObstruction`, is called from exactly one seam — the top of the public `decide`
  dispatcher, wrapping whatever `DecideOutcome` the real command produced — folding the command's
  own decided events against a local, never-externally-visible scratch copy of state (`Applier.apply`,
  an ordinary intra-package call since `Decider`/`Applier` share a package), then checking whether
  the newly-current player is obstructed (`ExecutionTurnQuery.isObstructed`, restored from the dead
  code M4.3's `RevealOrder` split deleted). If so, it synthesizes that player's forced
  `Event.EventCardDrawn` + `Event.ExecutionTurnAdvanced`, folds those locally too, and repeats —
  cascading through any number of consecutively-obstructed players within one `reduce` call, until
  landing on a player who genuinely has a top-of-stack order. `isObstructed` requires the player
  have at least one order *remaining*, not just "none on top of a stack" — without that guard a
  player who has simply finished all four orders (`EXEC-BG-080`) would read as vacuously
  obstructed, a bug this milestone's own design review caught before any code shipped. Termination
  is provable, not just observed: every order remaining anywhere has a non-obstructed top-of-stack
  owner, bounding the cascade at `turnOrder.size()` synthesized steps; tested directly with a
  three-player fixture chaining two consecutively-obstructed players, plus a mixed fixture proving
  a finished player is bypassed silently (no synthesized event) while a genuinely obstructed one
  still draws in the same cascade.
- **M5.1** — catalog data and the `Flow.firstPlayer` fix (`docs/plans/m5-regrouping-plan.md`'s
  M5.1): per-area conquest-point values on `PlanetDef` (`REGR-BG-110`/`WIN-BG-020`), a real
  `EventCardDef` (`kind`/`stage`/`keepInPlayArea`), and per-faction `Catalog.combatCardHandLimit`
  (`REGR-BG-180`) — infrastructure the rest of M5 depends on, no rule IDs cited as implemented yet.
  Also fixes `Flow.firstPlayer`, inert since M2 (every "who starts this cycle" call hardcoded
  `turnOrder.get(0)`): new `RoundQuery.seatingOrder` rotates `turnOrder` to start at `firstPlayer`,
  used by `Decider.decidePlaceOrder`/`expectedPlacer` and `Applier.applyOrderPlaced`.
- **M5.2** — `Frame.RegroupingFrame`/`Frame.GameOverFrame` skeletons and the Execution→Regrouping
  transition (`REGR-BG-010`, the phase-transition half of `RND-BG-020`). The Execution Phase's last
  order returning now emits `Event.RegroupingPhaseBegan` (mirroring `ExecutionPhaseBegan`) across
  all three closing branches (`ExecuteOrder`'s no-op return, `PassBuildStep`'s last sub-step,
  `TakeEventCardOption`'s forfeiture); `Applier` folds it into a content-free `RegroupingFrame` at
  the first of ten fixed steps, with `Event.RegroupingStepAdvanced` to advance through the rest once
  M5.3+ fill them in. `Frame.GameOverFrame(VictoryKind, PSet<PlayerId>)` and its `WIN-BG-010`
  refuse-everything dispatch guard (`Rejection.GameOver`) land now too, at the same seam
  `resolveObstruction` occupies, even though nothing pushes the frame for real until M5.4/M5.5/M5.7.
- **M5.3** — Steps 1–4's automatic destroy/lose/gain/retrieve cascade (`REGR-BG-020`–`100`), the
  first real use of the predicted-but-unbuilt cascade-loop seam (`docs/architecture.md §3.1`)
  applied to a fixed step *sequence* rather than `resolveObstruction`'s own repeated single check.
  New `engine.query.RegroupingQuery` (per-area friendly/enemy/empty/sole-base-holder predicates,
  mirroring `ConstructionQuery`'s house style) and new sibling `RegroupingDecider`/
  `RegroupingApplier` classes (promoted out of `Decider`/`ExecutionApplier`, where M5.2 had
  temporarily parked the phase-began/step-advance folds for lack of a sibling yet) — `Decider`'s
  public `decide` seam folds `RegroupingDecider.resolveSteps1Through4` in immediately once a
  command's own events leave the flow stack on a freshly-opened `RegroupingFrame` at its first
  step, so the whole cascade completes inside the same `reduce` call that ended the Execution
  Phase. Reuses M4.6's `UnitDestroyed`/`BaseDestroyed`/`TransportDestroyed` for Step 1's
  rule-driven (not voluntary) destruction; three new events — `ResourceCardLost`/
  `ResourceCardGained`/`WorkersRetrieved` — cover Steps 2–4, all fully public per the view
  projector (a Resource card changing hands or workers returning to a pool are physically visible
  on the board). `REGR-BG-090`'s partially-depleted-side fact needn't be carried on
  `ResourceCardGained` at all — it's already `Planet.depletion`, read directly wherever a card's
  yield matters, never duplicated onto the card itself (an `ApplierTest` fold test proves the
  event's fold never touches `Planet.depletion`). `Event.WorkersRetrieved` is only ever emitted for
  a player who actually has something to retrieve (an `unavailable` count or a non-empty
  `working` map), matching the codebase's standing precedent against emitting no-op events
  (`resolveObstruction`, M4.6's destroy events) — never emitted just to restate that nothing
  changed. Step 3's gain iterates catalog-defined Resource cards only (`Catalog.resourceCards()`
  keys), not every area `0..areaCount-1` of a planet — `CORE-BG-100` means not every area has a
  Resource card at all, illustrated by M1's stub catalog only defining one area per planet.
- **M5.4** — Steps 5–7: conquest-point gain, the Normal Victory check with its full tiebreaker
  chain, and Special Victory's documented no-op (`REGR-BG-110`–`130`, `WIN-BG-010`/`020`/`030`/
  `040`/`060`/`110`) — the first real push of `Frame.GameOverFrame`. `RegroupingDecider`'s M5.3
  cascade method is renamed `resolveSteps1Through4` → `resolveSteps1Through7`, continuing the same
  local-fold-and-recheck seam through the three new steps rather than adding a second cascade
  entry point. New `engine.query.WinQuery` (mirrors `RegroupingQuery`'s house style): Aldaris's
  presence (`WIN-BG-110`, a bare `PlayerId` lookup per M5's Finding 5), the per-player Normal
  Victory threshold (15, or 20 for everyone but Aldaris while Aldaris is in play), and
  `WIN-BG-030`'s four-deep tiebreaker chain (most conquest points → most total resources → most
  areas controlled → most bases in play → most workers in the Worker Pool → share the victory).
  Two new events: `Event.ConquestPointsGained(player, amount)` (skipped for a zero contribution,
  the same no-op-skip precedent `WorkersRetrieved` set) and `Event.GameEnded(kind, winners)`,
  which `Applier` folds into `Frame.GameOverFrame` as the flow stack's sole remaining frame.
  `WIN-BG-020`'s winner is whoever has the most conquest points overall once the game ends — not
  gated by whether that specific player crossed their own threshold, since `WIN-BG-110`'s raised
  Aldaris threshold only governs *whether* the game ends, not *who* wins it (a design point one of
  `RegroupingDeciderStepsFiveThroughSevenTest`'s fixtures exercises directly: Aldaris crosses her
  own 15-point threshold while a non-Aldaris player, still under his own 20-point threshold, holds
  more total points and wins). "Total resources" (`WIN-BG-030`'s first tiebreaker) is defined as
  `ResourceCardDef.capacity()` summed over every Resource card a player owns plus his two
  permanent resources — confirmed with the user as the only quantity that's actually meaningful at
  the point Step 6 checks it, since Step 4 has already retrieved every working worker back to the
  pool by then. `WIN-BG-060`'s Stage III gate (`WinQuery.isTopEventCardStageIII`) is implemented
  for real and unit-tested directly but not called from Step 7 — `WIN-BG-040`'s Special Victory has
  no catalog-modeled per-faction objective yet (same documented-gap category M4.5 gave
  `UNIT-BG-010`/`020`/`040`/`080`), so the step can never fire. `WIN-BG-120`/`130` (Aldaris's
  End-game Victory override; Aldaris not affecting other factions' Special Victory/Elimination)
  stay deliberately uncited — real work for M5.5/M5.7, whichever milestone actually reads them,
  not a speculative citation now.

**For the full rule-by-rule history, every gap/correction, and the design rationale behind each
M4 sub-milestone, read `docs/plans/m4-build-order-plan.md` — it is the source of truth for that detail, not
this file.** `docs/implementation-plan.md`'s M4 section carries the condensed, current-state version of
the same sub-milestone list (M4.1–M4.7).

**Standalone fix (between M5.4 and M5.5) — Faction/Race terminology.** `engine.catalog.Faction`
had been a 3-value enum (`ZERG`/`TERRAN`/`PROTOSS`) since M1, actually modeling **race**;
`docs/rules.md` reserves "faction" for the six individual playable leaders (two share each race —
`CORE-BG-020`), a distinction the catalog never had a type for. `Catalog.leaders(): Map<PlayerId,
Faction>` collapsed all six leaders straight to their race, so Kerrigan and Overmind were, as
implemented, indistinguishable. Fixed by renaming the old enum to `Race` (every def record/field
that was actually race-scoped — `WorkerDef`/`TransportDef`/`BaseDef`/`UnitDef`/`BuildingDef`/
`ModuleDefId`, plus `Catalog.workers`/`transports`/`bases`/`combatCardHandLimit` — follows), and
introducing a real 6-value `Faction` enum (`OVERMIND`/`KERRIGAN`/`RAYNOR`/`MENGSK`/`TASSADAR`/
`ALDARIS`, base game only; Brood War's roster is deferred to M12), each exposing its `Race` via
`race()`. `Catalog.leaders()` is now `Map<PlayerId, Faction>` for real; `BuildDecider`/
`LegalCommandGenerator`'s per-race cost lookups go through `faction.race()`. `engine.state.Player`
still gets no `faction` field — that stays M6 scope exactly as already documented, this fix only
corrected today's types. `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 7→8 (the exported
`"faction"` key on unit/building/worker/transport/base/module defs is now `"race"`, and `leaders`
now exports each player's real six-value faction instead of its race) with the golden file
regenerated to match.

- **M5.5** — Step 8: Play Event Cards (`REGR-BG-140`–`170`, `WIN-BG-070`/`120`). The private
  "simultaneously and secretly read" reveal (`REGR-BG-140`'s first half) folds automatically into
  `RegroupingDecider.resolveSteps1Through7`'s existing cascade the instant it lands on
  `RegroupingStep.PLAY_EVENT_CARDS`: one `Event.EventCardsRevealedToOwner` per player (seating
  order) who currently holds a `DrawnUnread` card, folded by `Applier` into a new
  `EventCardLocation.Revealed(player)` — a third structurally distinct kind of hidden information,
  after face-down orders (M3) and the opaque `DrawnUnread` draw itself (M4.3), and the first whose
  redaction genuinely depends on who's asking (`EventRedactor`/`PlayerView` both branch on
  `viewer` for it, for the first time). The turn-order half of `REGR-BG-140` — "clockwise from the
  first player, each player may execute one" — is a new `engine.query.EventCardTurnQuery` derived
  entirely from `state.eventCards()` (whoever, in seating order, still holds a `Revealed` card),
  not a stored roster on `Frame.RegroupingFrame`: mirrors `Frame.ExecutionFrame.current`'s own
  "derive, don't materialize" shape rather than `Frame.PlanningFrame.pending`'s stored-schedule
  one, a deliberate deviation from `docs/plans/m5-regrouping-plan.md`'s own sketch of a stored
  `eventCardTurnOrder` field — the derived shape needs no new `Frame.RegroupingFrame` field at all
  and sidesteps the awkward "when exactly does the cursor pop" question a stored field would raise
  for `RuleId.REGR_BG_160`'s multi-card mandatory case (below). Two new commands,
  `Command.PlayEventCard`/`Command.DeclineEventCards`, both resolve a player's *entire* Step 8 turn
  atomically in one command — including every mandatory "The End is Near" card he holds
  (`RuleId.REGR_BG_160`: "if he holds more than one, he resolves all of them one at a time" is
  read as flavor text about the resulting event sequence, not a mandate for one command per card,
  since a player has no real choice about any of them and their effects are content-free no-ops
  until the hook system, M8+) — followed by force-discarding whatever he still holds
  (`Event.EventCardsDiscardedUnexecuted`). Three new events cover this:
  `Event.EventCardsRevealedToOwner` (above), `Event.EventCardExecuted(player, card,
  resultLocation)` (carrying the already-classified `EventCardLocation` — `InCommonPlayArea` for
  a resolved "The End Draws Near" card per `RuleId.REGR_BG_170`, overriding its own
  `keepInPlayArea`; otherwise `InPlayArea(player)`/`Discarded` per `EventCardDef.keepInPlayArea`,
  `RuleId.REGR_BG_150` — reusing the existing `EventCardLocation` sealed type rather than a bare
  `kept: boolean`, since a boolean can't express three outcomes), and
  `Event.EventCardsDiscardedUnexecuted(player, cards)`. `RuleId.WIN_BG_070`'s End-game Victory
  check runs inline in `RegroupingDecider.decidePlayEventCard` right after an optional (non-
  mandatory) "The End Draws Near" card resolves — the only case that can ever move a card into the
  common play area — via a new `WinQuery.resolveEndGameVictoryWinners` (`RuleId.WIN_BG_120`:
  Aldaris alone, regardless of conquest points, whenever Aldaris is in play; otherwise
  `WIN-BG-030`'s ordinary tiebreaker chain). `RuleId.RND_BG_050` (Regrouping-Phase-active phase
  gating) is cited for the first time, the same role `RND-BG-030`/`040` already play for
  Planning/Execution.

- **M5.6** — Steps 9–10: hand-limit discard, first-player pass, next round's Planning Phase
  (`REGR-BG-180`/`190`) — **the sub-milestone where `docs/implementation-plan.md`'s M5 exit
  criterion is actually met**: a full base-game, no-combat round now runs end to end (Planning →
  Execution → Regrouping → next round's first player rotated and a fresh Planning Phase open),
  driven entirely by commands. `Frame.RegroupingFrame` grows a `PSet<PlayerId> owesDiscard`
  roster (order genuinely doesn't matter here, unlike Step 8's turn order) — a bespoke shape, not
  `docs/architecture.md` §5's general commit/reveal primitive, per the same reasoning M5.5 gave
  Step 8's own turn cycle. Step 9 opens by folding one `Event.HandLimitExceeded` per player
  (seating order) whose Combat-card hand exceeds his faction's `Catalog.combatCardHandLimit`
  (keyed by `Faction.race()`), skipped for an empty hand (never over any limit) — the same
  no-op-skip precedent every other Regrouping step already establishes; a new
  `Command.DiscardCombatCards(player, Set<CardId>)` lets a still-owing player discard down to it
  (possibly across several commands for an especially large hand), emitting
  `Event.CombatCardsDiscarded` and, once his hand is back at or under his limit,
  `Event.HandLimitSatisfied` to drop him off the roster — `decide`, not `Applier`, judges the
  threshold crossing. `RegroupingDecider.resolveStepConclusions` is the new cascade continuation,
  folded in from `Decider`'s existing cascade seam after *every* command (mirroring
  `resolveObstruction`'s "cheap no-op unless genuinely at this juncture" shape): once Step 8
  genuinely has nothing left pending — nobody drew any Event card this round at all, or the last
  player's turn there just concluded — it opens Step 9's assessment; once Step 9's roster empties
  out the same way, it folds Step 10 (`Event.FirstPlayerPassed(next)`, `next` being whoever
  follows `Flow.firstPlayer` in `Flow.turnOrder`) and, in the same beat, the new round's
  `Event.PlanningPhaseBegan(firstPlayer, pending)` — mirroring `Event.ExecutionPhaseBegan`'s own
  self-sufficient phase-transition shape. This also closes the standing violation the M5 plan
  flagged from the start: `Applier.applyOrderPlaced`'s old empty-stack branch used to re-derive
  `PLAN-BG-010`'s placement schedule itself (a hardcoded `ORDERS_PER_PLAYER` constant), evaluating
  a rule inside `apply` rather than installing a fact `decide` already computed. Fixed by
  promoting "orders per player per round" to a new `Catalog.ordersPerRound` fact (4, genuinely
  separate from `normalOrderTokenCounts`'s 6-token sum) and a new `RoundQuery.fullPlacementSchedule`
  helper; `decide` (via `resolveStep10`, and — until M6's real Setup lands — test fixtures
  standing in for it, per `GameStateBuilder`'s own "M1 stand-in for real Setup" role) is now the
  only place that ever builds this schedule, so `Applier.applyOrderPlaced` always finds a
  `Frame.PlanningFrame` already on top and just advances its `pending` — never inferring one from
  an empty stack. `PlanningDecider.decidePlaceOrder` was simplified the same way (an empty stack
  is now just another wrong-frame-shape refusal, no separate "first placement" case).

- **M5.7** — Elimination (`WIN-BG-090`/`100`) & Elimination Victory (`WIN-BG-080`), continuous —
  **closes out M5**. Sequenced last, deliberately, mirroring M4.7's own late sequencing: the one
  sub-milestone that changes `decide`'s dispatch shape rather than adding content inside
  `RegroupingFrame`. A new `Decider.resolveElimination` seam folds first in the public `decide`
  dispatcher — before `resolveObstruction`/`resolveRegroupingCascade`, since both need fresh
  `Player.eliminated` flags to behave correctly — scanning every not-yet-eliminated player (via a
  new `WinQuery.isEliminated`, `RuleId.WIN_BG_090`) against a `before`/`after` state pair rather
  than `after` alone: only a genuine transition from "had a base or unit" to "has neither" flags
  `Event.PlayerEliminated`, never a fixture that never had one to begin with (a real, load-bearing
  fix, not defensive padding — every DeciderTest-style minimal fixture predating this milestone
  would otherwise read as already-eliminated the instant any command's decide call touched it).
  Checked after *every* command, across every phase — not just Regrouping Step 1 — since M4.6's
  voluntary `DestroyUnit`/`DestroyBase`/`DestroyTransport` can already zero a player out
  mid-Execution-Phase on their own; `RegroupingDecider.resolveSteps1Through7` also folds the same
  package-private `Decider.resolveEliminationAgainst` right after Step 1's own destruction, so
  Step 6's Normal Victory check already sees accurate flags. Immediately after flagging, `WinQuery
  .eliminationVictoryWinner` (`RuleId.WIN_BG_080`) checks whether exactly one non-eliminated player
  remains out of a roster of at least two (the size guard matters: a single-player fixture has one
  non-eliminated player trivially, without anyone ever having been eliminated) — if so,
  `Event.GameEnded(ELIMINATION, {survivor})` fires without waiting for Regrouping at all.

  No new `Rejection` exists for `RuleId.WIN_BG_100`'s consequences — a design choice made explicitly
  with the user, who observed it should never legally be an eliminated player's turn in the first
  place, so a dedicated refusal would be redundant with the structural guarantee rather than a
  necessary backstop. That guarantee is `resolveObstruction`'s own turn-skip loop, extended with a
  second, higher-priority trigger alongside classic obstruction: an eliminated `current` with any
  order left is force-advanced past within the same `decide` call that eliminated him, discarding
  one reachable order per iteration (`Event.OrderReturned`, "discarded without effect when it
  reaches the top") with no `Event.EventCardDrawn` penalty — obstruction's punishment doesn't apply
  to a player who may not be affected by the game at all. The "still has an order" guard mirrors
  `ExecutionTurnQuery.isObstructed`'s own zero-orders guard for the same reason (M4.7's vacuous-
  obstruction bug, recurring in a new form): without it, discarding an eliminated player's last two
  same-planet orders one at a time — with no other player left holding any order at all — spins
  forever, since `ExecutionTurnQuery.nextTurn` wraps back to the same exhausted `current` and the
  old unconditional-eliminated check would re-trigger on him forever. Caught by a real `test`
  run mid-milestone (an `OutOfMemoryError`, not a logic-level test failure) before this shipped,
  not found by inspection — the fix doubles as the milestone's regression test (`DeciderElimination
  Test#eliminationsForcedDiscardCanEndTheExecutionPhaseAndTheNextRoundsScheduleExcludesHim`).
  Discarding an eliminated player's reachable order can itself be the Execution Phase's very last
  order returning, unlike classic obstruction (which never removes an order at all) — checked via a
  newly package-private `ExecutionDecider.isLastOrderOfExecutionPhase`, ending the phase
  (`Event.RegroupingPhaseBegan`) exactly as a genuine player-driven return would, instead of
  advancing the turn.

  Three further seams needed their own `Player.eliminated` filter to make "never legally his turn"
  actually true everywhere, not just in Execution: Regrouping's Step 8 opening reveal
  (`revealDrawnEventCardsToOwners`) force-discards an eliminated player's drawn cards via the
  existing `Event.EventCardsDiscardedUnexecuted` shape instead of ever revealing them, so he can
  never surface as `EventCardTurnQuery.currentPlayer`; Step 9's `assessHandLimits` never adds him to
  the `owesDiscard` roster regardless of hand size; and Step 10's `resolveStep10` filters him out of
  the next round's placement schedule before stamping `Event.PlanningPhaseBegan.pending` — the
  filter lives here, in `decide`, not inside `RoundQuery.seatingOrder` itself, which stays a
  rule-evaluation-free index rotation safe for `Applier` to call too. `WinQuery
  .resolveNormalVictoryWinners`'s candidate list is filtered the same way (`RuleId.WIN_BG_100`: "may
  not qualify for any victory condition"), closing a real gap the milestone surfaced: an eliminated
  player's stale pre-elimination conquest-point total could otherwise still win, or still trigger
  Step 6's threshold check at all — `RegroupingDecider.checkNormalVictory` skips him for the same
  reason.

  The one new `GameState` shape this milestone needed: `Player.eliminated: boolean`, threaded
  through every existing `Applier` copy-constructor helper and every direct `new Player(...)` call
  site across main and test sources (mechanical, ~30 call sites) — plus a new `Applier.withEliminated`
  helper and `Event.PlayerEliminated`/`RedactedEvent.PlayerEliminated` (fully public — a player
  having no bases or units left is always visible on the board). Layered tests per the standing
  convention: `DeciderEliminationTest` (new file, mirroring `DeciderObstructionTest`'s M4.7 house
  style) covers all three rule IDs end to end, including the exit criterion's own three-player
  sole-survivor fixture; `WinQueryTest` gained direct unit tests for `isEliminated`/
  `eliminationVictoryWinner`/the Normal Victory exclusion; `ApplierTest` gained a fold test for
  `Event.PlayerEliminated`; `GameStateSerializationTest` gained a round-trip fixture; `EngineTest`
  gained a `legalCommands`-returns-nothing property test for an eliminated player, proving the
  no-dedicated-`Rejection` design holds through the real facade, not just `Decider.decide` directly.

**This closes out M5 — the full base-game Regrouping Phase, the win-condition family, and
continuous elimination are all in place. M6 (Setup & Galaxy) is next.**

- **M6.1** — catalog & state schema (`docs/plans/m6-setup-galaxy-plan.md`'s M6.1), completing the
  partial commit that landed the real 12-planet galaxy data. `Player.faction: Faction` (Finding 2)
  retires `Catalog.leaders()`'s M4.5–M6 stand-in role for good: threaded through every `Applier`
  copy-helper and every `new Player(...)` call site across main and test sources (~30 call sites,
  the same mechanical shape M5.7 gave `Player.eliminated`), with every former `catalog.leaders()`
  reader (`BuildDecider`, `LegalCommandGenerator`, `RegroupingDecider`) switched to
  `player.faction()`/`state.players().get(id).faction()`. Per Decision 3 (locked in before any
  code was written), `GameStateBuilder` itself stays untouched — test fixtures thread the correct
  `Faction` straight into each `new Player(...)` call instead, via a new `GameStateFixtures
  .factionOf(PlayerId)` helper (every fixture `PlayerId` across the suite is one of the six
  lowercase leader names, so a leader's name already determines its faction, the same fact
  `Catalog.leaders()` used to hardcode). `Catalog` gains four new Setup-facing fields:
  `factionCardPool`/`startingUnits`/`startingWorkers` (interim placeholder content, pending
  M6.10's real per-faction Faction Sheet data) and `eventDeckRemovalCounts` (populated with the
  real `SET-BG-060` numbers now, since that table is already fully specified rules text, not
  external component data — the same "real rules text vs. real component data" distinction
  Finding 5 draws for `EventCardDef.printedName`, added this milestone too).
  `engine.query.GridCoordinate(int x, int y)` lands as a bare, unserialized value type (Finding
  3) — no logic yet; `GalaxyPlacementQuery.derivePositions` is M6.5's job. `CatalogExporter
  .CATALOG_SCHEMA_VERSION` bumped 10→11 for `Catalog`'s new fields and `EventCardDef.printedName`;
  golden file regenerated. No `Frame`/`Command`/`Event` changes — schema and content only, per
  M6.1's own scope.

- **M6.2** — `SetupFrame` skeleton & the bootstrap factory (`docs/plans/m6-setup-galaxy-plan.md`'s
  M6.2), content-free — mirrors `RegroupingFrame`'s own M5.2 shape the instant its skeleton
  milestone landed: a new `SetupStep` enum (ten fixed steps in rulebook order; `SET-BG-030`/`040`/
  `GAL-BG-130` get no cursor value of their own, folded into whichever adjacent step needs the
  fact), `Frame.SetupFrame(SetupStep step)`, and `Event.SetupStepAdvanced` with its `Applier` fold
  (a new `SetupApplier` sibling, mirroring `PlanningApplier`/`ExecutionApplier`/`BuildApplier`/
  `RegroupingApplier`) — ready for M6.3+ to produce the event for real, nothing decides it yet.
  `GameState.newGame(PVector<PlayerId> players, Ruleset ruleset, long seed)` is the new bootstrap
  factory (Finding 1/Decision 4): a pure static factory living directly on `GameState` (mirroring
  `Rng.seeded`'s own precedent), not inside `Decider`/`Applier` since it evaluates no rule, and
  deliberately *not* threading a `Catalog` parameter — M6.2 needs none, and adding an unused one
  would also have made `GameState` depend on `engine.catalog`, breaking `docs/architecture.md §10`'s
  "entities never depend on anything." Resolves the M6.2 plan's own open question — "no faction yet:
  `Optional`? or a sentinel?" — a third way: `Player.faction` stays the plain, always-present field
  M6.1 shipped, and a seat with no chosen faction simply has no `Player` entry in `GameState.players()`
  at all yet, the same "never minted until real" discipline `GAL-BG-020`'s undrawn planets already
  follow; `Command.ChooseFaction` (M6.3) will *create* each player's `Player` entity for the first
  time, not update a partial one. Every other collection starts empty (no planet/unit/base/route/
  Resource card/Event card has been minted), `round=1`, `firstPlayer=players.get(0)` (a placeholder
  `SET-BG-010` corrects for real in M6.3), `turnOrder=players`, stack opens on
  `SetupFrame(DETERMINE_FIRST_PLAYER)`. No command exists yet for any Setup step, so
  `Engine.legalCommands`/`viewFor` are already sane against a freshly bootstrapped game with zero
  new wiring — every existing phase-specific `decide` branch checks its own frame shape first and
  refuses otherwise, verified directly rather than assumed. No `RuleId` citations this milestone —
  schema/skeleton only, the same bar M5.2 set for `RegroupingFrame`.

- **M6.3** — pre-galaxy `SET-BG` steps: first-player determination, faction choice, the starting
  building, and Event-deck assembly (`SET-BG-010`/`020`/`050`/`060`/`070`, `BLG-BG-060`) —
  everything before `SET-BG-080`'s galaxy handoff. New `Command.ChooseFaction(player, faction)`
  is Setup's one interactive command: legal only for whoever `engine.query.SetupQuery
  .currentFactionChooser` names next (derived from `state.players()` — a seat with no `Player`
  entry hasn't chosen yet, the same "never minted until real" discipline `GAL-BG-020`'s undrawn
  planets follow), refused with a new `Rejection.FactionAlreadyClaimed` if another seat already
  claimed it. It *creates* that seat's `Player` entity for the first time (`Event.FactionChosen`),
  bundling `BLG-BG-060`'s starting level-1 building (`Player.buildingLevels.put(FIRST, 1)`) onto
  the same event. `DETERMINE_FIRST_PLAYER` and `ASSEMBLE_EVENT_DECK` are zero-player-agency
  auto-cascades (new `Event.FirstPlayerDetermined`/`Event.EventDeckAssembled`, both carrying the
  advanced `Rng` via the interface's `rngAfter()` override — the record component is named `rng`,
  not `rngAfter`, since a component can't share a name with, and a different return type from, the
  interface method it overrides), folded by a new `SetupDecider`.

  The one genuinely new architectural shape this milestone needed: `SetupDecider.resolveAutoSteps`
  is folded into `Decider.decide`'s dispatch seam **both before and after** the command-specific
  branch runs, not only after it the way `resolveObstruction`/`resolveRegroupingCascade` always
  have. This is forced, not stylistic — `Frame.SetupFrame` at `DETERMINE_FIRST_PLAYER` is the very
  first frame any game's flow stack ever holds, pushed by `GameState.newGame`'s bootstrap factory
  directly, with no prior command to have produced it, so nothing would ever resolve `SET-BG-010`
  at all if the cascade only ran after a command's own events — `Engine`'s three-method contract
  (`reduce`/`viewFor`/`legalCommands`) has no command-less "tick" to hang a fourth trigger off of,
  and `legalCommands` calls `Decider.decide` directly per candidate with no seam of its own to
  pre-resolve anything. The pre-dispatch call closes that gap: it advances a fresh bootstrap past
  `DETERMINE_FIRST_PLAYER` so the very first command ever sent (necessarily `ChooseFaction`, the
  only interactive command Setup offers) is decided against a state where `Flow.firstPlayer`
  already holds the real, randomly-determined answer. The trailing post-dispatch call is the
  already-familiar shape: it's what lets the last chooser's own `decide` call cascade straight
  through `SET-BG-050`/`060`/`070`'s Event-deck assembly to `SetupStep.DRAW_PLANETS` in the same
  beat, rather than waiting on a further no-op command to notice the step changed.

  Event-deck assembly (`SetupDecider.assembleEventDeck`) shuffles each of the three `Stage` groups
  independently via a Fisher–Yates helper built on `engine.rng.Prng`, then truncates the Stage I/II
  groups by `Catalog.eventDeckRemovalCounts.get(playerCount)` — one shuffle-then-slice per group
  covers both `SET-BG-050`'s shuffle and `SET-BG-060`'s random removal at once (an implementation
  detail, not a rule) — before stacking Stage I on top, II middle, III bottom into
  `GameState.eventDeck`. Removed cards get no `GameState.eventCards()` footprint at all, the same
  treatment every card still in the deck already gets from `EventCard`'s own "not currently in the
  deck" contract. `CatalogFixtures.eventCards()` grows from 3 illustrative cards (one per kind) to
  60 — Stage I/II padded to 25 each, Stage III to 10 — closing a real gap M6.1 left open: the
  original 1-card-per-stage catalog could never exercise `SET-BG-060`'s removal math (up to 20
  cards per stage) at all. `CatalogExporter`'s golden file regenerated to match (content only —
  `CATALOG_SCHEMA_VERSION` stays 11, no shape change).

  A second gap this milestone closed, flagged since M3 but left open until real randomness existed
  to make it load-bearing: `PlayerView` used to expose `state.rng()` and `state.eventDeck()`
  verbatim ("out of scope until the milestone that actually needs to hide them (M6's shuffles...)"
  — M6.3 is that milestone). `docs/architecture.md §6` is unambiguous that the engine never ships
  full state wholesale to a client; exposing either would let any viewer replay the public,
  deterministic `Prng` stepping algorithm forward and predict every future shuffle/draw for the
  rest of the game, strictly worse than the single-card opacity `EXEC-BG-060` already demands.
  Fixed by blanking `state.rng()` to a fixed placeholder (`Rng.seeded(0)`) and `state.eventDeck()`
  to empty inside `PlayerView.of`, with a new `eventDeckSize` field carrying the one fact about the
  deck that *is* public (how many cards remain) — the same "opaque count, not identity" shape
  `drawnEventCardCounts` already gives a face-down Event card. `Event.EventDeckAssembled`'s own
  redaction (`RedactedEvent.EventDeckAssembled(deckSize)`) drops `deckOrder`/`rng` the same way.

  Layered tests per the standing convention: `SetupDeciderTest` (decide-level, including two
  end-to-end runs driven entirely by `Command.ChooseFaction` from `GameState.newGame` — 2 and 5
  players, Decision 5's spot-check — through the Event-deck-assembly cascade), `SetupQueryTest`,
  `ApplierTest` fold-test additions for the three new events, `EventRedactorTest`/`PlayerViewTest`
  additions for the new/fixed redaction, and `EngineTest` additions proving the `legalCommands`
  offer/accept round-trip property holds for `ChooseFaction` against a freshly bootstrapped game
  (also correcting that same test's now-stale M6.2 assertion that a fresh bootstrap offers nothing
  at all). `RuleCoverageReportTest`'s frozen expected set grows by the six rule IDs this milestone
  implements and tests.

- **M6.4** — the galaxy's first step, the planet-token draw (`GAL-BG-010`/`020`,
  `docs/plans/m6-setup-galaxy-plan.md`'s M6.4): a third zero-player-agency auto-cascade folded into
  `SetupDecider.resolveAutoSteps` right alongside `DETERMINE_FIRST_PLAYER`/`ASSEMBLE_EVENT_DECK` —
  the instant `Frame.SetupFrame` reaches `SetupStep.DRAW_PLANETS`, `decide` shuffles the full
  12-planet catalog pool (`Catalog.planets()`, real base-game data since M6.1) and deals two
  consecutive planets to each player in seating order from `Flow.firstPlayer`
  (`RoundQuery.seatingOrder`, reused directly). One `Event.PlanetsDrawn(hands, areaCounts, rng)`
  covers the whole step — bundled, the same "one rule's worth of consequences" reasoning
  `Event.EventDeckAssembled` already got. `RuleId.GAL_BG_020`'s "return undrawn/unused planets to
  the box" needs no event or fold of its own: a planet never dealt into a hand simply never gets a
  `Planet` entity at all, the same "never minted until real" discipline every prior milestone's
  undrawn/unbuilt entities already follow. The one new wrinkle this milestone's own event shape
  needed: `Applier` has no `Catalog` of its own (`apply(GameState, Event)`'s fixed, Catalog-less
  signature, confirmed as a real architectural bar — no existing `Applier` sibling has ever taken
  one), yet folding `Event.PlanetsDrawn` must size each new `Planet.depletion` vector to
  `PlanetDef.areaCount()` (`Depletion.NONE` per area) so a later Resource-card claim's
  `PVector.with(areaIndex, ...)` (M6.5's `GAL-BG-130`, and the existing Regrouping Step 3 gain
  fold) never indexes past a too-short vector. `decide` closes that gap the same way `Event
  .WorkersBuilt`'s per-card `payments` map already does for a different fact: `areaCounts` rides
  on the event itself, the one `Catalog` lookup `Applier` needs and cannot perform. `Applier
  .withPlanets` joins the `withXxx` helper family for the first time since M1 wired `GameState
  .planets` into the record shape. The `SetupDecider`-local `Shuffled`/`shuffle` Fisher–Yates
  helper (M6.3) is generalized from `List<EventCardId>` to `<T>` for this milestone's second real
  call site, rather than duplicated. The view projector redacts this to
  `RedactedEvent.PlanetsDrawn(hands)` for every viewer — `hands` itself is fully public
  (`GAL-BG-010`'s "reveals them"), while `areaCounts` (catalog data, not a game fact) and `rng`
  never reach a client, the same treatment `EventDeckAssembled` already gives its own shuffle
  draw. Because `SetupDecider.resolveAutoSteps` now also handles `DRAW_PLANETS`, the cascade a
  Setup game's last `Command.ChooseFaction` triggers runs one step further than it did at M6.3 —
  straight through Event-deck assembly *and* the planet draw to `SetupStep.PLACE_PLANETS_ROUND_1`
  in the same `decide` call — updating two of M6.3's own end-to-end `SetupDeciderTest` fixtures to
  match (not a regression: `resolveAutoSteps`'s contract was always "fold every auto-step
  currently open," M6.3's own assertions just couldn't observe past its own milestone boundary
  yet). Layered tests per the standing convention: `SetupDeciderTest` (decide-level: two-distinct-
  planets-per-player, undrawn planets absent from state, depletion sized correctly, determinism,
  RNG consumption, plus both 2- and 5-player end-to-end `ChooseFaction`-driven runs extended
  through the new cascade step), `ApplierTest`/`EventRedactorTest` fold/redaction additions.
  `RuleCoverageReportTest`'s frozen expected set grows by `GAL-BG-010`/`020`.

- **M6.5** — the galaxy graph's centerpiece: two-round planet placement, forced navigation
  routes, and the base/Resource-card claim (`GAL-BG-030`–`080`/`130`,
  `docs/plans/m6-setup-galaxy-plan.md`'s M6.5). New `engine.query.GalaxyPlacementQuery`
  (Finding 3, mirroring `ConstructionQuery`'s house style): `derivePositions` BFS-walks
  `GameState.routes()`'s `NormalRoute` edges from an arbitrary already-placed anchor (only
  *relative* adjacency ever matters, so the anchor choice — lowest `PlanetId` by name — is
  immaterial) using a fixed galaxy-wide direction vector per `Side` (`NORTH = +y`, `EAST = +x`,
  `SOUTH = -y`, `WEST = -x`); `usedSides`/`openConnectorSlots` cover `GAL-BG-100`/`120`'s shared
  normal-and-z-axis connector budget too, ahead of M6.6's own need for them; `forcedConnections`
  finds every already-placed planet grid-adjacent to a candidate target position (other than the
  intentional anchor) with an open reciprocal side — `GAL-BG-060`'s own "if... allows... more than
  one... all such *possible* routes" wording means a grid-adjacent neighbor whose reciprocal side
  is already spoken for (by an ordinary route, or — provably reachable today via z-axis routes
  built directly through `GameStateBuilder`, ahead of M6.6's own commands — a z-axis one) is
  silently excluded, not a legality failure of the new placement.

  `Command.PlacePlanet(player, planet, Optional<Attachment>)` — `Attachment(existingPlanet,
  existingSide)` intentionally carries only one side, not two: under the fixed-direction-vector
  convention the new planet's own reciprocal side is always the geometric opposite of
  `existingSide`, so a second, independently-supplied side would duplicate a fact with no second
  source of truth (the same "no redundant state" reasoning docs/architecture.md §4 principle 4
  already applies to `GameState` extended here to a command's own shape) — a deliberate
  simplification of Finding 3's own three-field sketch, made during implementation once the
  geometry was worked through concretely. `Optional.empty()` is legal only for the game's very
  first placement (`GAL-BG-030`'s center planet, pinned at the BFS origin); every later placement
  must supply one (`GAL-BG-050`). `decide` computes the target position, refuses a side already
  occupied on `existingPlanet` or a target position another placed planet already occupies, folds
  one `Event.NavigationRouteCreated` for the anchor plus one per `GAL-BG-060` forced extra
  connection (`RouteId` minted the same max-live-plus-one way `BuildDecider` already mints
  `UnitId`/`BaseId`/`TransportId`, docs/architecture.md §4 principle 2 as already extended for
  build-time ids), and refuses outright if the new planet's own printed `connectorSlotCount`
  can't cover every route (anchor plus forced) the position would create.

  The optional-then-mandatory base decision (`GAL-BG-030`/`040`/`080`) is where this sub-milestone
  needed a genuinely new `GameState` shape, not just new commands: `Frame.SetupFrame` grows
  `pendingBaseDecision: Optional<Frame.PendingBaseDecision(player, planet)>` — mirroring
  `Frame.ExecutionFrame.revealed`'s "same player must resolve his own sub-turn before anyone else
  acts" shape exactly, and for the same underlying reason. A derived roster (no stored field at
  all, mirroring `RegroupingFrame.owesDiscard`'s own pattern) was considered and rejected: once a
  player *declines* a base, nothing else in state changes at all, so "has he already resolved
  this round's decision" is not recoverable from `state.bases()` alone the way "has he already
  placed a base" is — a genuine new fact needing real storage, not a redundant derivable one.
  `Command.PlacePlanet` folds `Event.BaseDecisionPending(player, planet)` immediately after
  `PlanetPlaced` unless `player` already owns a base from an earlier placement (each player ends
  Setup with exactly one, `GAL-BG-080`) — blocking every other player's own `PlacePlanet` until
  `Command.PlaceBase`/`Command.DeclineBasePlacement` resolves it, via a new
  `engine.query.SetupQuery.currentPlanetPlacer` (derived: round 1 walks `RoundQuery.seatingOrder`
  for whoever still holds both planets, round 2 walks a new `RoundQuery.reverseSeatingOrder` —
  `GAL-BG-070`'s "last to place now places first, then counter-clockwise", the first genuinely
  non-clockwise turn cycle in the codebase — for whoever still holds exactly one; empty while a
  decision is pending, blocking everyone). `Event.BasePlaced` bundles `GAL-BG-130`'s automatic
  Resource-card claim onto the same event `decide` already computes (`catalog.resourceCards()`
  entries printed on the planet — `Applier` has no `Catalog` of its own, the same "decide computes,
  apply only installs" shape `Event.PlanetsDrawn.areaCounts` already established at M6.4) rather
  than a separate step, per the plan's own Finding-driven simplification. `Command
  .DeclineBasePlacement` is refused outright in round 2 (`Rejection.WrongSetupStep`, reusing the
  existing shape rather than a new one — `GAL-BG-080` makes the decision mandatory there) — no
  bespoke `Rejection` needed either way, since `Rejection.NoBaseDecisionPending` alone (mirroring
  `NoDiscardOwed`/`NoEventCardTurnPending`'s own precedent) covers every other mismatch (wrong
  player, wrong planet, nothing pending).

  Round completion is folded automatically, not via a further command: `SetupDecider
  .resolveAutoSteps` gains two more switch cases, `PLACE_PLANETS_ROUND_1`/`PLACE_PLANETS_ROUND_2`
  — a cheap `maybeAdvancePastRound` check (no `Frame.SetupFrame.pendingBaseDecision` pending, and
  every seated player's `SetupQuery.planetsStillInHand` at the round's own expected count) that
  emits `Event.SetupStepAdvanced` the instant it holds, or `null` (awaiting a command) otherwise —
  the same "genuinely interactive step, only its own completion auto-folds" shape mirrors nothing
  exactly prior to this milestone, since every earlier Setup step was either fully automatic or
  fully command-driven with no partial auto-completion of its own. Because this hooks into the
  existing `resolveAutoSteps` seam (already invoked both before and after dispatch,
  `SetupDecider`'s own M6.3 shape), round 1 rolling straight into round 2, and round 2 into
  `PLACE_Z_AXIS_ROUTES`, both happen within the same `decide` call that resolves whichever
  command concludes the round — no extra no-op command needed, the same immediacy M6.3/M6.4's own
  cascades already give faction choice and the planet draw.

  Layered tests per the standing convention: a new `engine.query.GalaxyPlacementQueryTest` (direct
  BFS/forced-connection coverage beyond whatever `PlacePlanet` exercises incidentally, per the
  plan's own call for one — multi-neighbor forced routes, a z-axis-occupied reciprocal side
  correctly excluded), `RoundQueryTest`/`SetupQueryTest` additions for `reverseSeatingOrder`/
  `currentPlanetPlacer`/`planetsStillInHand`, a new `engine.reduce.decider
  .GalaxyPlacementDeciderTest` (decide-level, `GameStateBuilder`-fixtured — deep galaxy-graph
  shapes need precise hand-placed geometry impractical to reach by replaying a full command log
  each time, unlike `SetupDeciderTest`'s own M6.3/M6.4 fully-bootstrapped convention) covering
  every new `Rejection`, forced-route detection, insufficient-connector-slot refusal, and
  `resolveAutoSteps`'s round-completion folding directly, `ApplierTest`/`EventRedactorTest`
  fold/redaction additions for all five new events (all fully public — physical acts at the
  table), a `GameStateSerializationTest` round-trip for `Frame.SetupFrame.pendingBaseDecision`,
  and — the milestone's own end-to-end proof — a new `EngineTest` 2-player run driven entirely by
  repeatedly taking `Engine.legalCommands`' own first-offered candidate through both rounds to
  `SetupStep.PLACE_Z_AXIS_ROUTES`, landing with each player owning exactly one base, no planet
  left in anyone's hand, and every route a real `NavigationRoute.NormalRoute`.
  `RuleCoverageReportTest`'s frozen expected set grows by `GAL-BG-030`/`040`/`050`/`060`/`070`/
  `080`/`130`.

**Standalone fix (between M6.5 and M6.6) — planet connector sides.** `docs/data/planets.csv` (the
user's own source material) records each planet's navigation-route connectors as four independent
per-side booleans (`north`/`east`/`south`/`west`), but M6.1's ingestion collapsed them into a
single summed `PlanetDef.connectorSlotCount: int` — a documented simplification at the time
(`docs/architecture.md §4`, `docs/plans/m6-setup-galaxy-plan.md`'s Decision 6: "real planets
always have this shape... just a subset of the four possible connectors"), reasoned as harmless
since only a budget seemed to matter. It wasn't harmless: `GAL-BG-050`'s own rule text — "a planet
may be placed in any position/**orientation**" — means a planet's open connectors are a fixed
physical pattern that only *rotates* rigidly, not a fungible count, and treating it as one hid a
real legality bug alongside the data-fidelity gap. `GalaxyPlacementQuery.forcedConnections` tried
all four compass sides around a new planet's target unconditionally, forcing a route to every
grid-adjacent occupied neighbor without ever checking whether the new planet's printed layout
actually had a connector facing that neighbor; `SetupDecider.decidePlacePlanet` checked the
existing planet's named side only for *occupancy*, never for whether it was printed there at all.
Revisited explicitly with the user (a locked-in decision, correctly not silently overridden).

`PlanetDef.connectorSlotCount: int` → `connectorSides: Set<Side>` — the real printed layout,
transcribed faithfully from the CSV's four columns (`CatalogFixtures.planets()`, using `EnumSet`
rather than `Set.of` so `CatalogExporter`'s JSON export stays deterministic across JVM runs —
`Set.of`'s iteration order is intentionally randomized per run). `Side` itself moves from
`engine.state` to `engine.catalog` in the same change: `PlanetDef` needed it and `engine.catalog`
depends on nothing (docs/architecture.md §10), so keeping `Side` in `engine.state` would have
made `catalog`↔`state` a genuine two-way package cycle once `Player.faction: Faction` (M6.1) had
already established the opposite one-way edge; `state`/`command`/`event` now reference
`engine.catalog.Side` the same one-directional way `Player` already references `Faction` — a bare
enum value, never a catalog lookup (docs/architecture.md §10 corrected to state this precedent
explicitly rather than leaving "entities never depend on anything" a dead letter). New rotation
math lives in `GalaxyPlacementQuery`: `compassSide`/`orientationFor` (exact inverses, a fixed
bookkeeping convention over `Side`'s declared order, not a claim about real-world spin) and
`effectiveConnectorSides` (a `PlanetDef`'s printed layout rotated into compass terms); `openSides`
replaces `openConnectorSlots`'s bare `int` with the actual `Set<Side>`, the natural shape for
M6.6's still-unbuilt z-axis placement to consume later. `Command.PlacePlanet.Attachment` gains
`newPlanetPrintedSide: Side` — which of the new planet's own printed connectors the player names
as the anchor, `GAL-BG-050`'s orientation choice made explicit — and `forcedConnections` gains a
parameter for the new planet's effective (rotated) sides, filtering its candidate loop to only
those instead of trying all four unconditionally (the bug fix).

`Rejection.InsufficientConnectorSlots` (a `needed > connectorSlotCount` aggregate check) is
retired outright, not just renamed — once every side is validated individually there's no
leftover "insufficient count" failure mode left to report. `Rejection.ConnectorSideNotPrinted
(PlanetId, Side, RuleId)` replaces it, covering both directions: the existing planet's named side
isn't printed there at all (checked before, and distinct from, `ConnectorSideOccupied`'s "printed
but already used"), or the new planet's chosen `newPlanetPrintedSide` isn't one of its own printed
connectors. `LegalCommandGenerator.legalPlacePlanets` grows an inner loop over `Side.values()` for
`newPlanetPrintedSide` alongside the existing `(existingPlanet, existingSide)` pair, the same
brute-force-and-let-`decide`-filter style already used there. `CatalogExporter
.CATALOG_SCHEMA_VERSION` bumped 11→12 (the exported `"connectorSlotCount"` key is now
`"connectorSides"`, an array) with the golden file regenerated — no exporter code changed, since
its reflection walk already handled `Set`/enum fields generically.

This first pass also gave `engine.state.Planet` a new stored `orientation: Optional<Side>` field
— empty while a planet sits in a hand, set the instant it's placed — reasoned at the time as the
one placement fact `GAL-BG-050`'s orientation choice produces that genuinely cannot be derived
from `routes()` the way position can (an open-but-unused printed connector leaves no route behind
to read the rotation back from); `Event.PlanetPlaced` correspondingly gained an `orientation: Side`
component, computed by `decide` and installed verbatim by `Applier`. **This was wrong** — caught
in review and corrected for good in the very next standalone fix, below; do not resurrect either
field.

Layered tests per the standing convention: `GalaxyPlacementQueryTest` gained direct coverage for
`compassSide`/`orientationFor` (round-trip inverses) and `effectiveConnectorSides` (rotating an
asymmetric planet's layout through all four orientations), plus a test proving a forced connection
never fires on a compass side the new planet has no printed connector on even when an open
neighbor sits right there — the bug this fix closes, isolated at the query level.
`GalaxyPlacementDeciderTest`'s fixtures were rebuilt against the real per-planet printed layouts
(e.g. Abaddon's `{EAST, WEST}` only) instead of arbitrary sides, its old
insufficient-connector-slots test replaced by two `ConnectorSideNotPrinted` fixtures (existing
planet's side unprinted; new planet's side unprinted), and a new rotation-matters fixture proves
the same target position and intentional anchor produce two different forced-connection outcomes
depending solely on which of the new planet's printed sides is chosen as the anchor. The existing
M6.5 `EngineTest` 2-player full-galaxy-placement run (driven entirely by `legalCommands`' own
offered candidates through both rounds) needed no changes at all and still passes — strong evidence
the corrected model holds together end to end. No `RuleId` citations changed (`GAL_BG_050`/`060`
were already cited); this was a correctness fix to already-implemented rules, not new rule
coverage.

**Standalone fix (immediately after the above) — derive planet orientation from routes instead of
storing it.** The previous fix's own stored `Planet.orientation` violated
`docs/architecture.md §4` principle 4 ("no redundant state — if a fact is fully derivable, it
isn't stored separately"), which the codebase otherwise upholds rigorously (that's exactly why
`Planet` has never stored *position* either — `GalaxyPlacementQuery.derivePositions` walked
`GameState.routes()` to recover it on demand). Caught by the user in review: orientation is **just
as derivable as position**, via the exact same BFS walk, once `RouteEndpoint.side` is reinterpreted
to mean each planet's own **printed** connector side (a `PlanetDef.connectorSides` member, in that
tile's own reference frame) instead of a **compass** side in an arbitrary global frame. Under that
reinterpretation, a route directly and unambiguously pins the relative rotation between the two
planets it connects — nothing is lost, and no per-planet fact needs to be stored that isn't already
implied by the routes that exist. "Compass" reasoning isn't eliminated — `GAL-BG-060`'s
"grid-adjacent" is an inherently spatial (2D) fact requiring *some* fixed 2D frame
(`GalaxyPlacementQuery`'s `direction`/`translate`, unchanged) — only *persisted* rotation is.

`engine.state.Planet` reverts to its pre-first-fix 3-field shape (`id`, `inPlayerHand`,
`depletion` — no `orientation`). `RouteEndpoint#side`'s Javadoc is rewritten to state its new
meaning explicitly: a printed, planet-local side, not a compass direction. `Event.PlanetPlaced`
reverts to its 2-arg shape (`player`, `planet`) — nothing to compute or install; `RedactedEvent
.PlanetPlaced` follows suit. `GalaxyPlacementQuery.derivePositions(GameState): Map<PlanetId,
GridCoordinate>` is replaced by `derivePlacements(GameState): Map<PlanetId, Placement>`, where
`Placement(GridCoordinate position, Side orientation)` — the two facts are simultaneously
determined by the same route graph, so one BFS walk derives both together rather than walking
twice. The anchor (lowest `PlanetId` by name among placed planets) gets `Side.NORTH` as an
arbitrary, harmless gauge orientation, the same spirit as pinning its position at the origin — only
*relative* position/rotation between placed planets is ever consulted. A new inverse helper,
`GalaxyPlacementQuery.printedSideFor(Side compassSide, Side orientation)`, converts a compass-frame
fact back into a specific planet's printed frame at the one seam that needs it —
`forcedConnections` and `SetupDecider.decidePlacePlanet` both derive routes' compass-frame facts
internally but must install `RouteEndpoint`s in the (now-printed) frame the type actually stores;
it delegates to `orientationFor` under the hood (`printedSideFor(compass, o)` is mathematically
identical to `orientationFor(o, compass)`, proven algebraically, not just by the tests that also
cover it) rather than duplicating the rotation formula. `openSides` simplifies further as a result
— no orientation lookup needed at all, since `usedSides` was already printed-frame-agnostic in its
mechanics (it just collects whatever `RouteEndpoint#side` values exist) and the printed layout
itself (`PlanetDef#connectorSides`) needs no rotation to subtract used sides from. `Command
.PlacePlanet.Attachment`, `Rejection.ConnectorSideOccupied`/`ConnectorSideNotPrinted`/
`TargetPositionOccupied` all keep their exact shape from the first fix — only the *storage*
mechanism for orientation changed, not the command/rejection surface.

Layered tests per the standing convention: `GalaxyPlacementQueryTest`'s `derivePositions...` tests
became `derivePlacements...` tests (asserting `Placement` values, extracting `.position()` where
only position matters), plus a new direct `printedSideFor` round-trip test mirroring the existing
`compassSideAndOrientationForAreExactInverses` one. `GalaxyPlacementDeciderTest`'s fixtures needed
re-verifying, not blind carrying-forward: under the reverted model, only the BFS anchor gets
identity orientation, and every other planet in a fixture derives its own orientation from the
specific route chain connecting it back — for most fixtures this coincides with the first fix's
per-planet `Side.NORTH` default, but
`theNewPlanetsChosenPrintedAnchorSideDeterminesWhichForcedConnectionsOccur`'s second placement
derives a genuinely non-identity orientation (`Side.EAST`) for the newly-placed planet, so both
`Event.NavigationRouteCreated` route endpoints installed on it needed re-deriving by hand from the
BFS walk (not adjusted to force a pass) — one printed side changed from the first fix's
now-incorrect compass-frame value. `ApplierTest`'s `planetPlacedClearsInPlayerHandAndInstalls
Orientation` reverted to `planetPlacedClearsInPlayerHand` (2-arg event, no orientation assertion);
`EventRedactorTest`'s `planetPlacedIsFullyPublic` reverted to the 2-arg shapes too.
`GameStateBuilder`'s two-overload `planet(id, areaCount)`/`planet(id, areaCount, Side)` split
reverted to the single 2-arg overload. The existing M6.5 `EngineTest` full-galaxy-placement run
again needed no changes and still passes. No `RuleId` citations changed — same correctness-fix,
not-new-coverage treatment the first pass already established.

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
  on `Ruleset` (see `docs/architecture.md §8`) rather than hard-coding base-game assumptions, so the
  Brood War milestone (M12) is a data/flag merge, not a rewrite.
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

## Package layout

Java sources live under `src/main/java/` (per `docs/architecture.md §10`):

```
src/main/java/
  engine/
    state/         records: GameState, Flow, Rng, Ruleset, Player, Unit, Order, Base, Transport,
                   Planet, NavigationRoute, ResourceCard, EventCard, CardId, entity ids
    catalog/       static, non-serialized per-faction/unit/card/planet/technology definitions
                   (CardDef, UnitDef, PlanetDef, ...) aggregated in one Catalog root record,
                   referenced by id from state; CatalogExporter (Catalog -> JSON for clients)
                   lives here too — docs/architecture.md §11
    command/       sealed Command hierarchy + typed Rejection
    event/         sealed Event hierarchy (the deltas)
    reduce/
      decider/     Decider (decide: rule evaluation -> events|rejection) + one per-phase sibling
                   per Frame-producing phase (PlanningDecider, ExecutionDecider, BuildDecider)
      applier/     Applier (apply: the deterministic event fold -> state) + one per-phase sibling
                   mirroring decider/ (PlanningApplier, ExecutionApplier, BuildApplier), plus
                   ResourcePaymentApplier (a shared fold primitive, not tied to one phase)
    rules/         pure predicates & value calculators (return typed results, cite rule IDs)
    query/         pure reads: adjacency, control, legal targets, order-placement legality
    effect/        hook points + card/keyword/module handler registry
    view/          the per-player view projector (redaction)
    rng/           seeded PRNG
    Engine.java    the facade (reduce / viewFor / legalCommands)
  persistence/     command log + in-memory state-stack cache (behind the facade)
```

Dependency direction: `reduce` depends on `rules`, `query`, `effect`, `catalog`; `rules` and
`query` depend only on `state` and `catalog`; `effect` handlers depend on `state` + `catalog` +
`query` + `rules`. Nothing depends on `persistence` or `view` except the facade. Entities never
depend on anything; `catalog` depends on nothing.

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
- Follow the milestone order in `docs/implementation-plan.md`. Don't skip ahead to the interesting
  rules (combat) before the risky spine (flow machine + hidden-info/RNG) is proven — that
  sequencing is the whole point of the plan (`§1`, `§4`).
- Each milestone ends feature-complete and tested for its scope, with rule-ID coverage as the
  objective progress metric.
- **Run every milestone with the workflow below.** When the user says something like "go
  implement M1", that is the whole brief — plan and execute it that way without asking for more.
  Default to solo mode; switch to orchestration mode only when the user asks for it by name.

## Running a milestone

Two modes are available for turning a milestone brief into committed, tested code. **Solo mode
is the default.** When the user says **"go implement M\<n\>"**, that is the whole brief — plan
and execute it in solo mode **without asking follow-up questions unless something is genuinely
blocking** (a real ambiguity or an irreversible/outward-facing action — not a choice you can make
from the design docs). Switch to orchestration mode only when the user explicitly asks for it
(e.g. "go implement M\<n\> with orchestration", "...with subagents").

Whichever mode is used, the bar is the same: the milestone must be planned against the design
docs, implemented, tested with the full layered test suite, and reviewed against the standing
conventions before it's committed. The modes differ only in *who* does the work, not in how
thoroughly it's checked.

### Solo mode (default)

You implement the milestone yourself, in the currently selected agent/model, with no subagents
spawned. You are doing all six of the orchestration-mode roles below in your own context instead
of delegating them — nothing about planning, testing, or review gets skipped or abbreviated
because no subagents are involved.

**Track these six steps with the task tools (`TaskCreate`/`TaskUpdate`), every time — one task
per step below, created before you start step 1 and marked in-progress/completed as you move
through them.** This is not optional bookkeeping: it's how progress through a milestone stays
legible mid-run and after a context compaction. Do this even though you're not delegating to
subagents.

1. **Plan.** Read the milestone's section in `docs/implementation-plan.md`, the rule IDs it covers in
   `docs/rules.md`, and the relevant `docs/architecture.md` sections. Restate the goal, the rules
   in scope, and the exit criterion before writing code. Don't re-derive the design — cite it.
2. **Implement.** Write the code, citing rule IDs (`RuleId.<CONST>`) per the traceability
   convention, keeping purity discipline and the package dependency direction (`docs/architecture.md
   §10`) intact as you go.
3. **Test.** Write the full layered test suite per rule ID (`Decider.decide` unit tests,
   `legalCommands` property tests, golden replay tests, `Applier.apply` fold tests) plus a
   serialization round-trip test for any new state shape, per the standing conventions above.
4. **Verify.** Run a clean `./gradlew verify` yourself. Don't trust "it compiles" — read back the
   load-bearing code and exercise both the success and failure paths of anything that gates (a
   test that should fail must actually fail).
5. **Review.** Re-read your own diff as if reviewing someone else's PR: rule-ID coverage, purity,
   BG/BW gating, dependency direction, the standing conventions above. Fix anything you find
   rather than letting it ride.
6. **Commit & report.** Commit directly to `main` in logically-scoped commits and end with a
   detailed report, per "Closing out a milestone" below.

### Orchestration mode (opt-in, ask for it by name)

Reach for this when a milestone is large enough, or has enough independent/parallelizable
subtasks, that spreading the implementation across subagents is worth the coordination overhead
— or whenever the user asks for it explicitly.

**Six roles, one loop.** You (the strong/Opus model) are always the **Orchestrator** and never
disappear into implementation work yourself. Every other role is a delegation — most are
subagents, some are just a distinct pass you make in your own orchestrator context. Tokens are
finite: do not pour bulk implementation into your own context.

1. **Orchestrator (you — strong model, never delegated away)**
   Owns the task graph, its dependencies, and the state of the run end to end: which tasks are
   planned, in progress, blocked, integrated, or verified. Drives every other role, resolves
   blocking ambiguities (asking the user only when a role surfaces one that's genuinely
   irreversible or underspecified in the design docs), and is the only role that commits to
   `main`. Track the task graph with the task tools (one task per node in the graph; mark
   in-progress/completed as roles report back) so the run is legible.

2. **Planner** (you, or a `Plan`-type subagent for a large/ambiguous milestone)
   Converts the milestone brief into an implementation plan and a **task graph**: read the
   milestone's section in `docs/implementation-plan.md` plus the rule IDs it covers in
   `docs/rules.md` and the relevant `docs/architecture.md` sections; restate the goal, the rules
   in scope, and the exit criterion; then decompose into scoped subtasks with explicit
   dependencies and file ownership (which subtasks can run in parallel because they touch
   disjoint files, which must be sequenced because they share one). Don't re-derive the design —
   cite it. De-risk any infra-shaped or cross-cutting unknown yourself before the graph is handed
   off (a new shared type, a build/toolchain change, a tricky parse) — a wrong guess there would
   mislead every downstream worker.

3. **Context Builder** (you, or an `Explore`/`general-purpose` subagent per task)
   For each task node, prepares the minimal, self-contained brief its Coding Worker needs: the
   layout facts (sources under `src/main/java/`, tests under `src/test/java/`), the exact files to
   create or touch, the rule IDs in scope and how to cite them (`RuleId.<CONST>`), the existing
   types/signatures it must interoperate with, the tests expected, and a crisp definition of
   done. Coding Workers start cold with none of this conversation's context, so under-specifying
   here is the most common cause of a bad implementation — spell it out rather than assuming the
   worker will infer it.

4. **Coding Workers (multiple, run in parallel where the graph allows)**
   Each implements exactly one independent task from the graph, from its Context Builder brief.
   Use subagents on cheaper models suited to the task (`sonnet` for real Java implementation,
   `haiku` for mechanical/boilerplate) — reserve the strong model for orchestration/planning/
   review. Launch independent tasks as parallel `Agent` calls in a single message; sequence
   tasks that share a file rather than parallelizing them. Each worker runs `./gradlew verify`
   itself before reporting back, but that self-report is not the gate (see Verifier below).

5. **Integrator (you)**
   Once a batch of Coding Workers reports back, merge their changes into one coherent tree:
   check for edits that collided or drifted from their brief, confirm the package dependency
   direction (`reduce → rules/query/effect`, etc., per `docs/architecture.md §10`) still holds, and
   reconcile any two workers' output that touches a shared boundary (e.g. both extending the
   same sealed interface). This is where you catch integration bugs no single worker could see.

6. **Verifier/Reviewer (you, running a clean build, plus your own review pass)**
   Do not trust a worker's "it's green" at face value. Run a **clean/uncached** `./gradlew
   verify` yourself, read the load-bearing code, and exercise both the success **and** failure
   paths of anything that gates (a test that should fail must actually fail). Check the standing
   conventions below were upheld. Either **approve** (proceed to commit) or **generate follow-up
   tasks** — new nodes fed back into the task graph (step 1) and routed to a fresh Coding Worker
   — rather than patching everything yourself. Subagents catching mistakes in your own brief is
   a win, not a failure; fix the brief and re-run the affected task.

**Closing out a milestone:**

- **Commit directly to `main` in logically-scoped commits** (one concern per commit), each
  message citing the relevant `docs/architecture.md`/rule references, with the standard
  `Co-Authored-By` trailer. Keep the working tree clean.
- **End with a detailed report** of what changed, how it was verified, any corrections made
  during the Integrator/Verifier passes, and what the next milestone is.
- **Uphold the standing conventions** (rule-ID traceability, purity discipline, layered tests,
  continuous serialization round-trips, BG/BW gating, `legalCommands` per phase) and keep the
  rule-coverage dashboard (`./gradlew ruleCoverage`) as the objective progress metric.
