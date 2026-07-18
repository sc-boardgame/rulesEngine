# M7 mobilize & movement plan — detailed record

This document is the M7 analogue of `docs/plans/m4-build-order-plan.md`, `docs/plans/m5-regrouping-plan.md`,
and `docs/plans/m6-setup-galaxy-plan.md`: full rule text, a codebase gap analysis, the design
decisions locked in with the user before any code was written, and the sub-milestone breakdown.
Read this before implementing any M7.x sub-milestone.

---

## Why M7 is scoped the way it is

`docs/implementation-plan.md`'s own framing is the whole rationale: movement is split out from combat
"so movement bugs don't tangle with combat bugs." `MOB-BG-*` is a small rule family (13 rules, `010`–
`120`, plus two `-BW-` insertions deferred to M12) compared to M4/M5/M6, but it is the **first**
milestone to move units around the board at all outside Setup's one-shot `PlaceStartingForces`, and
the first to make a Mobilize order — one of the three order types that has sat as a bare no-op since
M4.2 — do something real. It is also the milestone that first has to look combat in the eye without
actually building it: `MOB-BG-010`'s "if the movement ends with units in an area containing enemy
units, a battle ensues" is the seam between M7 and M8, and how that seam is handled (see "Decisions
locked in" below) shapes everything else in this plan.

Same reasoning as M4/M5/M6: split along rule-ID and dependency seams, scaffolding first, the
genuinely new numeric-limit enforcement next, the combat seam last.

---

## Confirmed scope boundary (base game only; Brood War ignored throughout)

`MOB-BW-125` (large multi-area planets — no special movement rule at all, explicitly "exactly as
with `CORE-BG-040`") and `MOB-BW-135` (Offensive-module transport override) are out of scope,
deferred to M12 like every other `-BW-` rule family. Nothing in M7 reads `Ruleset.broodWar`.

**Not in scope, and deliberately not fixed here even though it's adjacent:** `ConstructionQuery`'s
own docstring already flags that ordinary Build-order unit construction (`BLD-BG-110`) never
enforces `UNIT-BG-010`'s numeric area unit limit — only `Command.PlaceStartingForces` (Setup) does.
M7 gives Mobilize its own, separate, real enforcement of that same limit (`MOB-BG-090`'s formula is
the harder of the two), but does **not** retroactively wire the same check into `BuildDecider`. That
gap stays exactly as open as `ConstructionQuery`'s docstring already describes it — a candidate for
its own small reclaim later (mirroring M6.9's pattern), not smuggled into M7.

---

## Full base-game rule inventory (verbatim, BG only)

From `docs/rules.md`'s `MOB` section, plus the `CORE` definitions it leans on:

- **[CORE-BG-040]** Units may move freely between any two areas on the same planet; areas within a
  planet are not restricted by adjacency.
- **[CORE-BG-050]** Two planets are adjacent if and only if they are connected by a navigation route
  (normal or z-axis).
- **[CORE-BG-070]** A transport occupies a navigation route and acts as a bridge allowing units to
  move between the two planets it connects. Any two planets connected by a navigation route are
  adjacent regardless of transports.
- **[CORE-BG-080]** A transport is not a military unit and never participates in battles.
- **[MOB-BG-010]** A Mobilize order moves units to and/or among the areas of the active planet; if
  the movement ends with units in an area containing enemy units, a battle ensues.
- **[MOB-BG-020]** A Mobilize order is executed in two steps in this order: (1) Move Units,
  (2) Resolve Battle.
- **[MOB-BG-030]** During Move Units, a player may move friendly units from one or more areas of the
  active planet to one or more other areas of the active planet.
- **[MOB-BG-040]** During Move Units, a player may also transport friendly units from one or more
  areas of an adjacent planet onto areas of the active planet, provided he has a transport on the
  connecting navigation route.
- **[MOB-BG-050]** All units moved during a Mobilize order must end their movement on the active
  planet; a player may not transport units from the active planet to another planet.
- **[MOB-BG-060]** A player may move/transport units into any number of empty or friendly areas, but
  into only one enemy area — so a Mobilize order can start at most one battle.
- **[MOB-BG-070]** Transporting requires a friendly transport on the navigation route connecting the
  adjacent planet to the active planet; a single such transport allows any number of units to be
  transported across it.
- **[MOB-BG-080]** When transporting, units move directly from any area of the adjacent planet to any
  area of the active planet, and only ever onto the active planet.
- **[MOB-BG-090]** Unit limits apply during movement, with one exception: when starting a battle, the
  attacker may move units into the enemy area up to the area's unit limit plus two (defending units
  already present do not count toward the attacker's limit).
- **[MOB-BG-100]** Two planets connected by a z-axis navigation route are adjacent exactly as if
  connected by a normal route; there is no game-rule difference between z-axis and normal routes.
- **[MOB-BG-110]** A transport built on a z-axis navigation route must be placed on the major
  (larger) end of the route.
- **[MOB-BG-120]** A z-axis navigation route may be used by any player regardless of the color of the
  route's arrows; the arrow colors carry no ownership meaning.

`UNIT-BG-010`/`020` (per-area unit limits; bases don't count) are the other rule family M7 leans on
directly, already partially implemented (catalog data since M6.1, one real consumer —
`Command.PlaceStartingForces` — since M6.7).

---

## Codebase findings that drove the design

### Finding 1 — adjacency, including z-axis parity, is already fully generic

`engine.query.OrderPlacementQuery.adjacentPlanets` (M3) already walks `GameState.routes()` treating
`NavigationRoute.NormalRoute` and `NavigationRoute.ZAxisRoute` identically — it was written for
`PLAN-BG-040`'s order-placement adjacency, but `CORE-BG-050` is the same definition Mobilize needs,
and it already satisfies `MOB-BG-100` ("no game-rule difference") by construction, for free.
`engine.query.ConstructionQuery.routeConnectsToPlanet` (M4.5) gives the complementary per-route
lookup. **No new adjacency/geometry code is needed anywhere in M7.**

### Finding 2 — the construction-legality primitives from M4.5/M6.7 are directly reusable

`ConstructionQuery` already has almost every read Mobilize needs, written for Build-order legality
but equally valid here: `isEnemyArea`, `isFriendlyOrEmptyArea`, `unitCountInArea`,
`hasOwnTransportOnRoute`, `routeConnectsToPlanet`. Only the "attacker's own count, excluding the
defender's units already present" half of `MOB-BG-090` is genuinely new (`ConstructionQuery
.unitCountInArea` counts every unit regardless of controller, which is exactly what a peaceful
destination area needs — since a friendly-or-empty area by `CORE-BG-030`'s definition never holds a
mix of controllers — but is wrong for an attack: filtering by controller is the one new predicate).

### Finding 3 — `Command.ExecuteOrder`'s Mobilize branch is currently a bare no-op

Since M4.2, `ExecutionDecider.decideExecuteOrder`'s `else` branch (everything but Build) just returns
the order and advances the turn immediately — the Javadoc names this explicitly as the Mobilize/
Research placeholder "until content arrives (M4.5/M7/M10)." M7 gives Mobilize its own branch,
structurally identical to how Build's `Event.BuildingStarted` branch works: commit to a real order
type pushes a frame and keeps the order open, instead of returning it immediately.

### Finding 4 — `Event.UnitDestroyed`/`BaseDestroyed` are reusable verbatim for the battle stub

Both already exist (`UNIT-BG-070`'s voluntary-destruction events) and are already the general
"remove this token, tell every viewer" primitive — `Applier` just removes the entity from its map.
The battle-stub outcome (see Decisions below) needs no new destruction event type, only new call
sites.

### Finding 5 — `MOB-BG-110`/`120` are vacuously satisfied; no state exists for either to constrain

`Transport` (`engine.state.Transport`) is a bare `(id, route)` pair — it has never modeled *which
end* of a route it sits on, and nothing about how transports function (`ConstructionQuery
.hasOwnTransportOnRoute`, keyed on route identity alone) would change if it did. `MOB-BG-110`'s
major/minor distinction and `MOB-BG-120`'s "arrow color carries no meaning" are both already true of
the engine's model by omission — there is no field to name a violation of either rule, and the
game's own note under `MOB-BG-110` confirms this is cosmetic ("flipping a z-axis route's minor end
... is only a visual reminder and has no rules effect"). **No code change anywhere for either rule**
— noted here so it isn't mistaken for an oversight later.

### Finding 6 — `CORE-BG-090` (transport destroyed with no friendly base on either end) is already M5's job

Already implemented as part of the Regrouping automatic-destroy cascade (`RuleId.REGR_BG_030`,
`RegroupingDecider`/`RegroupingDeciderTest`). Not re-touched by M7; a Mobilize order's own moves
never trigger it directly (that's a Regrouping-phase check).

### Finding 7 — tension between `docs/architecture.md`'s original `BattleFrame` timing and M7's own exit criterion

`docs/architecture.md` §5 sketches `BattleFrame`/`SkirmishFrame` as arriving with M8 ("`RegroupingFrame`,
`BattleFrame`, `SkirmishFrame` arrive with the milestones that need them (M5/M8)"). But
`docs/implementation-plan.md`'s M7 section explicitly names its own exit criterion as "entering an enemy
area pushes a battle frame." Resolved per the Decisions below: `Frame.BattleFrame` is introduced now,
genuinely real but deliberately minimal (four fields), and M8 is expected to substantially reshape it
(step cursor, `awaiting` side, skirmish sub-state) rather than reuse it unchanged — the same
"introduced skeleton-only, filled in later" arc `ExecutionFrame`/`RegroupingFrame` already went
through between M4.2→M4.7 and M5.2→M5.7, just compressed: here the skeleton is also given one,
single, throwaway use (the stub outcome) rather than staying inert until its real milestone.

---

## Decisions locked in

Confirmed with the user before any code was written; do not re-litigate without asking again.

1. **Move Units is driven by incremental, one-unit-at-a-time commands**, not one bundled command —
   mirroring `Frame.BuildFrame`'s `BuildUnit`/`BuildWorkers`/`PassBuildStep` shape, not `Command
   .PlaceStartingForces`'s bundled shape. Rejected the bundled alternative specifically because
   `legalCommands`' enumeration of every possible whole-order move-set is combinatorial over however
   many units already sit on the board (unbounded in practice), unlike `PlaceStartingForces`'s small,
   fixed starting roster.
2. **`Frame.MobilizeFrame` is pushed the instant `Command.ExecuteOrder` commits to a Mobilize order**
   (`Event.MobilizationStarted`, mirroring `Event.BuildingStarted` exactly), and stays open across
   however many `Command.MoveUnit`/`Command.TransportUnit` commands the player issues, closed by
   `Command.PassMobilizeStep`.
3. **Every numeric/cardinality legality check (`MOB-BG-060`'s one-enemy-area cap, `MOB-BG-090`'s
   unit-limit-plus-two, the ordinary `UNIT-BG-010` limit) is checked immediately, on every individual
   `MoveUnit`/`TransportUnit` command**, against the live board state at that instant — not deferred
   to `PassMobilizeStep`. A player who wants to net-swap units between two full areas must sequence
   the "move out" command before the "move in" command; the engine does not look ahead across a
   whole pending order to find a legal permutation. This mirrors Build's own "checked as you go"
   character and keeps every single command's `decide` call a lookup against current state, nothing
   more.
4. **`MOB-BG-060`'s "which single enemy area has been entered this order" is derived, not stored.**
   Outside of an in-progress Mobilize order, an area is never simultaneously home to two different
   controllers' units/bases (`CORE-BG-030`; a battle always resolves before play continues). So "has
   this player already attacked an area on this planet this order" is exactly "does any area on this
   planet currently hold both this player's units and some other player's units/base" — a live scan
   over `GameState.units()`/`bases()`, with no new field on `Frame.MobilizeFrame` at all. This mirrors
   the project's standing "derive, don't store" principle (`Planet`'s position/orientation being the
   canonical precedent).
5. **`MOB-BG-090`'s attacker unit-limit check filters to the mover's own units.** One shared query,
   "how many of `player`'s own units already sit in this area" (new — `ConstructionQuery
   .unitCountInArea` filtered by controller, or a new sibling method), covers both cases: a
   friendly/empty destination area's total count is always already homogeneous (all one controller,
   `CORE-BG-030`), so filtering changes nothing there, and it correctly excludes the defender's units
   in the attack case, exactly as the rule requires.
6. **The M8 seam: `Frame.BattleFrame` is pushed, then immediately auto-resolved with a placeholder
   outcome, all within the same `Command.PassMobilizeStep` `decide` call** — not left genuinely open
   waiting for a command that doesn't exist yet. Concretely: `Event.BattleStarted` (pushes
   `Frame.BattleFrame(attacker, defender, planet, areaIndex)`), immediately followed in the same
   event list by `Event.UnitDestroyed`/`Event.BaseDestroyed` for every one of the defender's units/
   base in that area (reusing Finding 4's existing events verbatim — the attacker automatically wins
   with the defender wiped out) and `Event.BattleStubResolved` (pops the frame), then the ordinary
   `Event.OrderReturned`/turn-advance tail. This is explicitly a throwaway placeholder — wrong game
   balance (a token attacking force always flattens any defense), chosen over the two alternatives
   (reverting the attacker, or leaving a mixed-controller area) specifically because it requires no
   new per-unit move-history tracking and reuses existing removal events outright. **M8 is expected
   to delete this stub resolution wholesale**, along with likely reshaping `Frame.BattleFrame`
   itself (Finding 7).
7. **Sub-milestone split: three, by rule cluster** — scaffolding + peaceful within-planet movement
   first, transporting (including z-axis, which needs no extra code per Finding 1/5) second, enemy-
   area entry + the battle stub last. Each is independently, fully testable end to end.

---

## The three sub-milestones

### M7.1 — Scaffolding + move-within-planet (`MOB-BG-010`/`020`/`030`, `CORE-BG-040`)

**Goal:** `Command.ExecuteOrder` stops treating Mobilize as a no-op; a player can move his own units
freely between areas of the order's active planet, with the ordinary (non-attack) `UNIT-BG-010` unit
limit enforced for the first time outside Setup. No transporting, no enemy areas yet — those are
still refused/unreachable this sub-milestone (a peaceful-only slice, the same "one thing at a time"
shape M4.4→M4.5 used for Build).

- **New state:** `Frame.MobilizeFrame(OrderId order, PlanetId planet)` — mirrors `Frame.BuildFrame`'s
  `order`/`planet` fields; no step enum (Move Units is Mobilize's only interactive step).
- **New event:** `Event.MobilizationStarted(OrderId order, PlanetId planet)` — pushes
  `Frame.MobilizeFrame`; emitted by `ExecutionDecider.decideExecuteOrder`'s new Mobilize branch
  (`RuleId.MOB_BG_010`/`020`), replacing that order type's fall-through into the generic no-op tail.
- **New event:** `Event.UnitMoved(UnitId unit, PlanetId planet, int areaIndex)` — the post-move
  location; `Applier` overwrites the named `Unit`'s `planet`/`areaIndex`. Deliberately one event
  shape for both intra-planet moves and (M7.2's) transports: `Applier`'s fold is identical either
  way, and nothing downstream needs to distinguish "how" a unit arrived (`CLAUDE.md`'s event-
  granularity convention — split only on evidence of a second, differently-shaped consumer, and none
  exists here).
- **New command:** `Command.MoveUnit(PlayerId player, OrderId order, UnitId unit, int destAreaIndex)`
  — legal only while `Frame.MobilizeFrame` for exactly `order` is open for `player`
  (`Rejection.NoMobilizeInProgress`, mirroring `NoBuildInProgress`); `unit` must be owned by `player`
  (reuse `Rejection.UnitNotOwnedByPlayer`) and currently on `Frame.MobilizeFrame.planet`
  (`CORE-BG-040`: no adjacency constraint within a planet — new `Rejection.UnitNotOnActivePlanet` or
  similar); `destAreaIndex` must be a valid, friendly-or-empty area of that planet this sub-milestone
  (`Rejection.AreaOccupiedByEnemy`, reused) and within the plain `UNIT-BG-010` limit after the move
  (reuse `Rejection.AreaUnitLimitExceeded`, whose shape already fits).
- **New command:** `Command.PassMobilizeStep(PlayerId player, OrderId order)` — closes the Move Units
  step; this sub-milestone, since no enemy-area entry is reachable yet, this always falls straight
  into `ExecutionDecider.returnOrderAndAdvance`'s existing tail (`Event.OrderReturned` +
  `Event.ExecutionTurnAdvanced`/`RegroupingPhaseBegan`) — no battle branch is wired in until M7.3.
- Zero units moved (immediate `PassMobilizeStep`) is a legal no-op, matching `MOB-BG-010`'s "moves
  units to and/or among the areas" not being mandatory (same shape as Build's `BLD-BG-070`
  do-nothing case).

**Exit:** a Mobilize order can move any number of a player's own units between areas of its own
active planet, respecting `UNIT-BG-010`'s per-area limit, and returns/advances the Execution Phase
turn correctly; every command layer of testing (unit, `legalCommands` property, golden replay,
apply-fold, serialization round-trip) passes for this peaceful-only slice.

#### M7.1 — As implemented

Landed exactly as planned above, with one new query method and one significant ripple effect
discovered while implementing:

- **`ConstructionQuery.unitCountInAreaExcluding`** (new, not in the original plan text): `Command
  .MoveUnit`'s `UNIT-BG-010` limit check needs the destination area's count *excluding the unit
  being moved itself* — otherwise moving a unit to the exact area it already occupies (a legal,
  if pointless, `CORE-BG-040` no-op) double-counts its own prior presence and gets spuriously
  refused once that area sits at its printed limit. Covered directly by
  `MobilizeDeciderTest.moveUnitToTheSameAreaItAlreadyOccupiesIsLegalEvenAtTheLimit`.
- **`ExecutionApplier.applyOrderReturned`** now pops a matching `Frame.MobilizeFrame` the same way
  it already popped `Frame.BuildFrame` — the two checks are mutually exclusive (an order has
  exactly one type) and chain safely regardless of order.
- **Rejection-cite choice for M7.1's peaceful-only "no enemy area" refusal:** the plan text didn't
  pin a `RuleId` for `Command.MoveUnit` refusing an enemy-area destination before `MOB-BG-060`
  exists to name it properly; implemented citing `RuleId.MOB_BG_030` (the peaceful-move rule this
  sub-milestone actually implements) rather than inventing a placeholder. M7.3 is expected to keep
  this exact citation for the *second*, different enemy area in an order (`MOB-BG-060`'s own
  cap) while adding a fresh branch, cited `MOB_BG_060`, for the first legal one.
- **Ripple: `OrderType.MOBILIZE` was used throughout the test suite as a generic "any order type
  whose execution is a no-op" stand-in** (obstruction fixtures, the Regrouping cascade tests, one
  `EngineTest` full-round golden replay) — since M7.1 makes executing a Mobilize order genuinely
  commit to `Frame.MobilizeFrame` instead, every one of those was either switched to
  `OrderType.RESEARCH` (still a true no-op until M10) where the test's own point was unrelated to
  Mobilize's content (`GameStateFixtures`' three obstruction fixtures plus
  `twoPlayerExecutionPhaseWithOnlyOneOrderLeft`, and the tests built directly on them:
  `DeciderObstructionTest`, `DeciderRegroupingTransitionTest`, `RegroupingDeciderTest`,
  `RegroupingDeciderStepsFiveThroughSevenTest`, `RegroupingDeciderStepEightTest`,
  one `EngineTest` obstruction test), or given the extra `Command.PassMobilizeStep` call its new
  real semantics require (`EngineTest.aFullRoundClosesOutAndOpensTheNextRoundsPlanningPhase`,
  which keeps a genuine mix of Mobilize/Research orders through the round loop rather than
  papering over the change). `RuleCoverageReportTest`'s frozen `IMPLEMENTED_RULES` set and its
  narrative Javadoc were updated the same way every prior milestone's coverage test was.
- **New tests:** `MobilizeDeciderTest`/`MobilizeApplierTest` (mirroring `StartingForcesDeciderTest`'s
  "hand-placed geometry via `GameStateBuilder`" house style) cover every `Command.MoveUnit`/
  `PassMobilizeStep` legality branch, the `Frame.MobilizeFrame` push/pop fold, `Event.UnitMoved`'s
  fold, and a same-area-at-the-limit no-op case; `EngineTest` gained a `legalCommands`-parity test
  for an open `MobilizeFrame` (mirroring the existing `BuildFrame` one) plus the round-loop fix
  above; `EventRedactorTest`/`GameStateSerializationTest` cover the two new events' full-public
  redaction and `Frame.MobilizeFrame`'s serialization round-trip respectively.

### M7.2 — Transporting, including z-axis parity (`MOB-BG-040`/`050`/`070`/`080`/`100`/`110`/`120`, `CORE-BG-050`/`070`/`080`)

**Goal:** add the second way units can join Move Units — transporting in from an adjacent planet
across a friendly transport — reusing Finding 1's already-generic adjacency so z-axis parity falls
out for free.

- **New command:** `Command.TransportUnit(PlayerId player, OrderId order, UnitId unit, RouteId route,
  int destAreaIndex)` — same `Frame.MobilizeFrame` precondition as `MoveUnit`; `unit` owned by
  `player` and currently on some planet *other than* `Frame.MobilizeFrame.planet`; `route` must
  connect both that planet and the active planet (`ConstructionQuery.routeConnectsToPlanet`, twice —
  reuse `Rejection.RouteNotConnected`); `player` must have a friendly transport on `route`
  (`ConstructionQuery.hasOwnTransportOnRoute` — new `Rejection.NoFriendlyTransportOnRoute`);
  `destAreaIndex` legality identical to `MoveUnit`'s (friendly-or-empty + `UNIT-BG-010` this
  sub-milestone). Emits the same `Event.UnitMoved` `MoveUnit` does (Finding/Decision above).
- `MOB-BG-050` ("must end on the active planet; never transport away from it") holds **by
  construction** — neither `MoveUnit` nor `TransportUnit` can express a destination other than
  `Frame.MobilizeFrame.planet`, the same "no command shape exists for the illegal case" reasoning
  `EXEC-BG-040` already relies on for Pass not being offered during Execution.
  `MOB-BG-080` ("directly area to area, only onto the active planet") holds the same way — the
  source area on the adjacent planet is read off `Unit.areaIndex()` but never itself constrained.
- `MOB-BG-100`/`110`/`120` need **no new code** — Findings 1 and 5 above. Tests for this
  sub-milestone should still exercise a z-axis-connected transport explicitly, to prove the existing
  `adjacentPlanets`/`routeConnectsToPlanet` machinery really does treat it identically to a normal
  route, not just assert it by reading the code.
- `CORE-BG-070`/`080` (a transport bridges, and is never itself a combatant) hold by construction
  already — `Transport` has never been a member of `GameState.units()`, so it can never appear as a
  battle participant or a move target.

**Exit:** a Mobilize order can bring in units from an adjacent planet (normal or z-axis route) via a
friendly transport, subject to the same area legality as intra-planet moves; attempting to transport
without an owned transport on the connecting route, or across a non-connecting route, is refused.

#### M7.2 — As implemented

Landed exactly as planned, with one refactor and one rejection-shape addition beyond the plan text:

- **`MobilizeDecider.decideMoveUnit`'s destination check was factored out into a shared
  `decideDestination` private method**, taking the citing `RuleId` as a parameter (`MOB_BG_030` for
  `MoveUnit`, `MOB_BG_040` for `TransportUnit`) — not in the original plan text, but the plan's own
  framing ("`destAreaIndex` legality identical to `MoveUnit`'s") made the duplication obvious the
  moment `decideTransportUnit` was written; extracting it keeps the friendly-or-empty/`UNIT-BG-010`
  check defined in exactly one place, the same "one rule, one branch" shape every other Decider in
  this codebase follows.
- **New `Rejection.UnitAlreadyOnActivePlanet`** (not named in the plan text, which only said "unit
  ... currently on some planet *other than* `Frame.MobilizeFrame.planet`" without picking a
  rejection shape): the natural mirror of M7.1's own `Rejection.UnitNotOnActivePlanet`, cited with
  `RuleId.MOB_BG_040` — and, per its own Javadoc, the concrete proof that `MOB-BG-050` ("units may
  never leave the active planet") holds by construction: there is no route/transport check a unit
  already on the active planet could ever reach, since this refusal fires first.
- **`MOB-BG-050`/`100`/`110`/`120` (and `CORE-BG-070`/`080`) are cited directly in
  `Command.TransportUnit`'s own Javadoc** using the typed `RuleId.<CONST>` token (not just prose
  rule-number text), so the rule-coverage scanner — which greps for exactly that token — counts
  them as implemented from a real call site rather than needing an artificial citation elsewhere;
  `MobilizeDeciderTest`'s own Javadoc mirrors this for the "tested" half of the dashboard.
- **New tests:** `MobilizeDeciderTest` gained `Command.TransportUnit` coverage mirroring
  `Command.MoveUnit`'s own shape — a legal normal-route transport, a z-axis-route transport proving
  `MOB-BG-100`/`110`/`120` parity explicitly (not just asserted from reading the code, per the
  plan's own instruction), and one refusal test per branch (`NoMobilizeInProgress`, `NotYourTurn`,
  `UnitNotOwnedByPlayer`, `UnitAlreadyOnActivePlanet`, `RouteNotConnected`, `NoFriendlyTransportOnRoute`,
  `AreaIndexOutOfRange`, `AreaOccupiedByEnemy`, `AreaUnitLimitExceeded`). `EngineTest` gained a
  `legalCommands` parity test proving `LegalCommandGenerator`'s new route×unit×area cross-product
  offers exactly what `decide` accepts, mirroring the existing `MoveUnit`/`PassMobilizeStep` one.
  No new `Applier`/serialization tests were needed — `decideTransportUnit` emits the same
  `Event.UnitMoved` `decideMoveUnit` already does, and `MobilizeApplier.applyUnitMoved`'s fold
  (M7.1) is already origin-agnostic. `RuleCoverageReportTest`'s frozen `IMPLEMENTED_RULES` set and
  its narrative Javadoc were updated the same way every prior milestone's coverage test was.

### M7.3 — Enemy-area entry, the attacker unit-limit bonus, and the battle-frame stub (`MOB-BG-060`/`090`)

**Goal:** the seam with M8. A Mobilize order may now target one — and only one — enemy area, with
the attacker's own unit-limit-plus-two allowance, and finishing Move Units into that state pushes
`Frame.BattleFrame` and immediately resolves it via the placeholder outcome (Decision 6).

- `Command.MoveUnit`/`TransportUnit` gain the enemy-area branch: destination may now be an enemy area
  (`ConstructionQuery.isEnemyArea`), subject to two checks — (a) `MOB-BG-060`: no *other* area on this
  planet may already show this player's units coexisting with a different enemy's units/base (the
  Decision-4 derived scan; new `Rejection.SecondEnemyAreaThisOrder` or similar) and (b) `MOB-BG-090`:
  this player's own unit count already in that specific area, plus this move, must stay within the
  area's limit **plus two** (Decision 5's controller-filtered count; reuse
  `Rejection.AreaUnitLimitExceeded`, called with the adjusted limit).
- **New state:** `Frame.BattleFrame(PlayerId attacker, PlayerId defender, PlanetId planet, int
  areaIndex)` — deliberately minimal (Finding 7); `defender` is derivable at push time as whichever
  single other player controls that area (`CORE-BG-030`).
- **New events:** `Event.BattleStarted(OrderId order, PlanetId planet, int areaIndex, PlayerId
  attacker, PlayerId defender)` (pushes `Frame.BattleFrame`) and `Event.BattleStubResolved(PlanetId
  planet, int areaIndex, PlayerId attacker, PlayerId defender)` (pops it) — both emitted by
  `Command.PassMobilizeStep`'s `decide`, bracketing the reused `Event.UnitDestroyed`/`BaseDestroyed`
  events for every one of the defender's units/base in that area (Decision 6), ahead of the ordinary
  `OrderReturned`/turn-advance tail.
- `Command.PassMobilizeStep`'s decide logic: scan for a coexistence area (Decision 4's query) once,
  at close-out time; if none, fall through to M7.1's plain tail unchanged; if found, emit the
  bracketed battle-stub sequence above before the tail.

**Exit:** attacking a single enemy area is legal up to the area's limit-plus-two for the attacker's
own units; attempting to also enter a second, different enemy area in the same order is refused;
closing out an order that entered an enemy area emits `BattleStarted` immediately followed by the
placeholder destruction events and `BattleStubResolved`, then returns the order and advances the
turn — this is the literal shape of `docs/implementation-plan.md`'s own M7 exit criterion ("entering an
enemy area pushes a battle frame").

#### M7.3 — As implemented

Landed exactly as planned, with the query/rejection names the plan text left open and one
correction discovered mid-implementation:

- **`ConstructionQuery.unitCountInAreaExcluding` (M7.1) was replaced outright, not kept
  alongside a new sibling.** Decision 5 already predicted this ("one shared query... covers both
  cases"): the M7.1 method never filtered by controller, which was harmless for a friendly-or-empty
  destination (always homogeneous, `CORE-BG-030`) but wrong for `MOB-BG-090`'s attacker-limit check,
  which must exclude the defender's own units already present. Renamed to
  `ConstructionQuery.ownUnitCountInAreaExcluding` with a new `PlayerId player` parameter and a
  controller filter added to its scan, with the one call site (`MobilizeDecider.decideDestination`)
  updated to match — no second, unfiltered method was kept, since nothing else in the codebase
  called the old one.
- **Two new `ConstructionQuery` reads, both used only by `MobilizeDecider`:**
  `enemyEngagementArea(state, player, planet)` — Decision 4's derived "which area (if any) does
  `player` already coexist with an enemy in" scan, returning `Optional<Integer>` — and
  `otherControllerInArea(state, player, planet, areaIndex)` — the single other controller of an
  area, `Optional<PlayerId>`, used both by `decideDestination`'s `MOB-BG-060` check and by
  `decidePassMobilizeStep`'s defender lookup at battle-stub time.
- **`Rejection.SecondEnemyAreaThisOrder(PlanetId planet, int areaIndex, RuleId rule)`** — the name
  the plan text left as "or similar" — cited with `RuleId.MOB_BG_060`.
- **`decideDestination`'s shape changed from "refuse enemy areas outright" to "branch on them":**
  `Rejection.AreaOccupiedByEnemy` is no longer reachable from `MobilizeDecider` at all (it stays
  live for `BuildDecider`'s own, still-peaceful-only, construction legality) — an enemy destination
  now either succeeds (first enemy area this order, within the limit-plus-two) or is refused for a
  more specific reason (`SecondEnemyAreaThisOrder`, or `AreaUnitLimitExceeded` cited with the new
  `RuleId.MOB_BG_090` instead of `UNIT_BG_010`).
- **`decidePassMobilizeStep`'s battle-stub construction lives in a new private
  `MobilizeDecider.battleStubEvents` helper**, not inlined into `decidePassMobilizeStep` itself —
  kept the close-out method's own shape (frame lookup, then delegate, then the shared
  `returnOrderAndAdvance` tail) identical to M7.1/M7.2's, mirroring `decideDestination`'s own
  earlier extraction (M7.2's "As implemented" note).
- **`MobilizeApplier` gained `applyBattleStarted`/`applyBattleStubResolved`**, mirroring
  `applyMobilizationStarted`'s push and `ExecutionApplier`'s pop pattern respectively — `apply`
  guarantees (from `decide`) that `Frame.BattleFrame` is still exactly the stack's top when
  `BattleStubResolved` folds, so the pop is unconditional (`stack.minus(0)`), unlike
  `ExecutionApplier`'s order-matching frame pops, which must check first since a Build/Mobilize
  order's own frame isn't guaranteed still open by the time `OrderReturned` folds.
  `Event.UnitDestroyed`/`BaseDestroyed` needed no new `Applier` call sites at all — M4.6's existing
  `applyUnitDestroyed`/`applyBaseDestroyed` (package-private in `Applier` itself, not
  `MobilizeApplier`) already do exactly "remove this token," regardless of which decider emitted
  the event, confirming Finding 4's prediction.
- **`RedactedEvent.BattleStarted`/`BattleStubResolved` are fully public**, the same treatment
  every other physically-visible board event gets — a battle starting and its outcome are open
  information at the table, and the destruction events it brackets already reuse M4.6's own
  fully-public redaction verbatim, so no new redaction logic was needed for those.
- **A discovered test-fixture interaction, not a code gap:** driving the battle stub through
  `Decider.decide` (not `MobilizeDecider.decidePassMobilizeStep` directly) automatically folds in
  M5.7's elimination cascade and, if the returning order happens to be the Execution Phase's last,
  M5.3's automatic Regrouping-Phase cascade too — both correct, since `Decider.decide`'s one seam
  resolves elimination/obstruction/Regrouping after *every* command's own events, not just
  Mobilize's. `MobilizeDeciderTest`'s battle-stub tests deliberately give the defender a second,
  untouched unit/order elsewhere on the map so the assertions stay scoped to the battle-stub
  sequence itself rather than also asserting M5.7/M5.3's independently-tested cascades.
- **New tests:** `MobilizeDeciderTest` gained `Command.MoveUnit`/`TransportUnit` enemy-area
  coverage (a legal single-enemy-area entry for each command, `MOB-BG-060`'s second-different-area
  refusal, the same-area-re-entry legal case, and `MOB-BG-090`'s limit-plus-two refusal on a
  small-printed-limit planet) plus `Command.PassMobilizeStep`'s battle-stub sequence (unit-only,
  and unit-plus-base). `MobilizeApplierTest` gained `Event.BattleStarted`/`BattleStubResolved` fold
  tests independent of `decide`. `EventRedactorTest`/`RedactedEvent` gained the two events' full-
  public redaction coverage. `GameStateFixtures`/`GameStateSerializationTest` gained
  `Frame.BattleFrame`'s own round-trip fixture. `EngineTest` gained a `legalCommands` parity test
  for the new enemy-area destinations plus one golden-replay test driving `Command.MoveUnit` then
  `Command.PassMobilizeStep` through the `Engine` facade end to end, asserting the defender's unit
  is gone and the attacker's own survivor relocated. `RuleCoverageReportTest`'s frozen
  `IMPLEMENTED_RULES` set and its narrative Javadoc were updated the same way every prior
  milestone's coverage test was.

M7 is now fully closed out — Mobilize's Move Units step and the M8 battle seam are both real,
tested content, with the placeholder battle outcome explicitly named as M8's own first job to
replace (Finding 7, Decision 6).

---

## Suggested execution order

M7.1 → M7.2 → M7.3, each its own solo-mode milestone, for the same reasons M4/M5/M6's sub-milestones
were sequenced this way — later sub-milestones' commands (`TransportUnit`, the enemy-area branch of
`MoveUnit`) build directly on the frame/turn-advance machinery M7.1 introduces.

---

## Verification (applies to every sub-milestone when implemented)

Same layered-test bar as every prior milestone (`CLAUDE.md`'s "Conventions" section):

- **Unit tests per rule ID** against `Decider.decide` — including the "by construction" rules
  (`MOB-BG-050`/`080`/`100`/`110`/`120`) getting at least one test proving the relevant illegal shape
  genuinely has no command to express it / behaves identically for z-axis vs. normal routes, not just
  a citation in a Javadoc.
- **Property tests via `legalCommands`** — every offered `MoveUnit`/`TransportUnit`/
  `PassMobilizeStep` accepted, every accepted one offered, once `Frame.MobilizeFrame` is open.
- **Golden replay tests** — a full order log through a Mobilize order that moves several units
  peacefully (M7.1/M7.2) and one that ends in an attack and the battle-stub cascade (M7.3), folding
  deterministically to a known final state.
- **Apply-fold tests** for every new event (`MobilizationStarted`, `UnitMoved`, `BattleStarted`,
  `BattleStubResolved`), independent of whether `decide` would legally produce it.
- **Serialization round-trip** for `Frame.MobilizeFrame` and `Frame.BattleFrame`.
- **`./gradlew verify` clean** before every sub-milestone's commit, per the standing gate.

---

## Standalone fixes

### Terran Liftoff (`MOB-BG-130`)

A gap discovered while cataloging each race's printed special abilities (Protoss Shields, Terran
Liftoff/Versatility, Zerg Creep/Healing) against `docs/rules.md`/the shipped engine: `docs/rules.md`
had never captured any of the four as their own rule IDs, since its own "Out of scope" note
excluded Faction-Sheet-printed text wholesale. Versatility and Creep turned out to already be
implemented, having been folded as parenthetical text into `REGR-BG-180`/`UNIT-BG-080` respectively
(both are also stated directly in the base rulebook's own phase text, not merely on the Faction
Sheet). Liftoff and Shields/Healing were not — and Liftoff, specifically, is a gap in **M7**, which
had already shipped: `Command.MoveUnit`/`TransportUnit` only ever relocate units, and no command
existed to relocate a `Base` at all (correctly so for every other race, since base game rules never
move a base once built — Liftoff is Terran's printed exception).

Resolved as a standalone fix, before M8 starts (M8 doesn't touch Mobilize, so there was no
sequencing conflict): `docs/rules.md`'s "Out of scope" note now carves out the four racial
abilities explicitly, since they materially change legality/outcomes unlike the rest of the
excluded component data; the exception added `MOB-BG-130` (Liftoff), plus `BTL-BG-330`/`340`
(Shields, Healing — documented now so M8 doesn't miss them, but left unimplemented since they need
M8's real battle engine, not yet built).

`MOB-BG-130` itself: a new `Command.LiftBase(player, order, base, destAreaIndex)`, decided by a new
`MobilizeDecider.decideLiftBase` reusing `currentMobilizeFrame` verbatim. Gates checked in order:
`player.faction().race() == Race.TERRAN` (`Rejection.RaceLacksAbility`, the engine's first
race-gated command); `base` owned by `player` (`Rejection.BaseNotOwnedByPlayer`, reused verbatim
from `Command.DestroyBase`); `base` currently on the open `Frame.MobilizeFrame`'s planet
(`Rejection.BaseNotOnActivePlanet`, mirroring `Rejection.UnitNotOnActivePlanet`); `destAreaIndex` in
range (`Rejection.AreaIndexOutOfRange`, reused); and — the one genuinely new predicate — the
destination must be **friendly**, not merely friendly-or-empty (`ConstructionQuery.isFriendlyArea`,
`CORE-BG-030`'s own full definition: contains the player's own unit or base, and no enemy presence).
This is deliberately narrower than `Command.MoveUnit`'s destination check, matching the printed
ability text ("any friendly area") rather than `MOB-BG-060`'s "empty or friendly" wording used
elsewhere. A single `Rejection.AreaNotFriendly` covers both the empty-area and enemy-area failure
shapes, rather than splitting them — the two reasons aren't independently meaningful for gameplay
and the printed rule draws no distinction between them.

Applied via a new `Event.BaseMoved`/`MobilizeApplier.applyBaseMoved`, mirroring `Event.UnitMoved`
exactly (public, unredacted, like every other physically-visible board event). Wired into
`LegalCommandGenerator.legalLiftBases`, the same base/area enumerable cross-product
`legalMoveUnits` already uses. `RuleId.java` was regenerated (346 → 349 constants: `MOB-BG-130`,
`BTL-BG-330`, `BTL-BG-340`); `RuleIdRegistryTest`/`RulesReferenceTest`/`RuleCoverageReportTest`'s
frozen counts and `IMPLEMENTED_RULES` set were updated the same way every prior milestone's were.
Tested at all four layers: `MobilizeDeciderTest` (legal lift, the same-area no-op, and every
rejection branch including the race gate and both empty/enemy destination shapes),
`MobilizeApplierTest` (the fold), `EngineTest` (a `legalCommands` property test proving the
base/area cross-product reaches `decide`), no golden-replay addition needed (mirrors `UnitMoved`'s
own shape exactly, already exercised by M7's own replay tests).
