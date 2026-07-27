# M4 build-order plan — detailed record

This file is the full detail behind `docs/implementation-plan.md`'s condensed M4 section. It exists so
the research and design decisions behind the M4.1–M4.6 split aren't lost to a condensed roadmap
entry. Read `docs/implementation-plan.md`'s M4 entry first for the short version; come here for the
rule text, the codebase findings that drove each decision, and the rationale.

## Why M4 was split

`docs/implementation-plan.md`'s original M4 bundled four rule-ID families (`EXEC-BG-*`, `BLD-BG-*`,
`RES-BG-*`, `UNIT-BG-*`) into one milestone with a single exit criterion. Building is the engine's
first genuinely multi-step mechanic (the flow stack's first multi-sub-step resolution) and touches
four previously-untouched subsystems at once: the Execution-phase turn cycle, a nested
`BuildFrame`, real resource payment, and a catalog that had no cost data at all. Doing it as one
undifferentiated milestone risked the kind of gap M3 shipped with (`PLAN-BG-015` surfaced only
after the fact). This plan confirms M4's actual rule-ID scope against `docs/rules.md`,
confirms what's already deferred elsewhere (M10/M12), inventories what in the codebase M4 depends
on or is blocked by, and splits the milestone into six independently-verifiable sub-milestones.

## Confirmed scope boundary (base game only; Brood War ignored throughout)

M4 owns the **normal** Build order end-to-end: reveal/must-execute/obstruction/Event-card option
(`EXEC-BG-*`), the 3 fixed Build sub-steps including base/unit/worker/transport construction and
building/module purchase (`BLD-BG-*`), worker/resource payment including force-mining and
depletion (`RES-BG-*` plus the Resource-card definitions `CORE-BG-100`–`150`), and unit/build
limits plus voluntary destruction (`UNIT-BG-*`).

**Explicitly out of scope, confirmed elsewhere in `docs/implementation-plan.md`:**
- The **special** Build order and the full building→unit reference table (`BLG-BG-*`'s real
  per-faction building identity/names) are **M10** scope (`docs/implementation-plan.md`'s M10 entry:
  "`SPO-BG-*` special orders... gated on R&D modules" and "`BLG-BG-*` buildings + the
  building→unit reference table").
- All Brood War build additions (installations `INST-BW-*`, BW modules `MOD-BW-*`, Special Order
  Pool `SPO-BW-*`, resource tokens `RES-BW-105`) are **M12** scope, confirmed "not modeled before
  M12" by `docs/implementation-plan.md`.
- Technology acquisition (`RCH-BG-*`, the Research order) and its two tech-gated units
  (`BLG-BG-070`/`080`/`090`: Zerg Guardian, Protoss Archon) are **M10** scope — already excluded
  by rule-ID range, since `BLD-BG-040`…`160` never included the `BLG` prefix.
- Real Setup-phase base/resource-card/planet placement is **M6** scope, but this is **not** a
  hard dependency for M4: `GameState` already has real `ResourceCard`/`WorkerPool`/`Base`/`Unit`
  records from M1, and M3 already populates them via `GameStateBuilder` test fixtures directly
  (no Setup logic needed to test against them). M4 follows the same pattern.

## Full base-game rule inventory (verbatim, BG only)

### Build order basics (`BLD` prefix)

- **BLD-BG-010** A Build order may: build workers, transports, and units; build one base;
  purchase one building; and purchase one module — subject to the sequence and prerequisites
  below.
- **BLD-BG-020** The Build order is resolved in this fixed sequence: (1) if the active player has
  a base on the active planet, build any number of workers/transports and build units up to his
  unit build limit; (2) if he has at least one friendly base or unit on the active planet,
  upgrade his bases by purchasing one building and/or one module; (3) if he has at least one
  friendly unit but no base on the active planet, build one new base.
- **BLD-BG-030** The three Build sub-steps must be done in the order above; a player may do any or
  all of them but cannot reorder them.
- **BLD-BG-040** Building workers, transports, or units requires a friendly base on the active
  planet.
- **BLD-BG-050** Purchasing base upgrades (buildings and modules) requires either a friendly unit
  or a friendly base on the active planet.
- **BLD-BG-060** Building a base requires at least one friendly unit on the active planet.
- **BLD-BG-070** If the active player has no base on the active planet, skip sub-step 1. If he has
  neither a base nor a friendly unit on the active planet, the Build order has no effect.
- **BLD-BG-080** Building workers: pay their resource cost and place the new workers in the
  unavailable-workers area of the Faction Sheet; any number may be built.
- **BLD-BG-090** Building transports: pay the resource cost and place the transport directly on a
  navigation route (normal or z-axis) connected to the active planet.
- **BLD-BG-100** A player may have at most one transport on any given navigation route; an enemy
  transport on the route doesn't prevent building his own there.
- **BLD-BG-110** Building units: build up to the unit build limit; pay each unit's cost and place
  it on any friendly or empty area of the active planet, obeying that area's unit limit.
- **BLD-BG-120** Building a base: at most one base per Build order; select an area of the active
  planet containing at least one friendly unit, pay the base's cost, place the base token there.
- **BLD-BG-130** A player may have only one base per planet; another only after the prior one is
  destroyed.
- **BLD-BG-140** A player may not build a base in an area that contains an enemy base.
- **BLD-BG-150** Upgrading bases: at most one building and/or one module per Build order (two
  upgrades total: one trapezoid building token plus one square module token).
- **BLD-BG-160** A base upgrade applies to **all** of the player's bases, present and future; the
  token is placed on the Faction Sheet, not on a specific base.

No `BLD-BG-*` rule is struck through/superseded by Brood War — the whole `BLD` section is
unmodified base-game text with no `BLD-BW-*` entries at all.

### Execution / resolution (order stacking, reveal, sequencing)

Planning Phase (already implemented in M3, listed for context — order placement/stacking, token
inventory caps): `PLAN-BG-010/015/020/030/040/050/060/080`.

- **EXEC-BG-010** During the Execution Phase, players take turns executing orders, starting with
  the first player and proceeding clockwise.
- **EXEC-BG-020** A player may only execute an order currently on **top** of an order stack.
- **EXEC-BG-030** On his turn, a player selects one of his executable (top-of-stack) orders,
  reveals it, executes it, and returns the token to his play area (revealing the next order
  below, if any).
- **EXEC-BG-040** A player **must** execute an order on his turn if able; passing is not allowed.
- **EXEC-BG-050** Instead of executing a revealed order's ability, the active player may draw one
  Event card from the Event deck (the Event-card option). The order token is returned to his play
  area without its ability being used.
- **EXEC-BG-060** A drawn Event card is placed face-down in front of the player without being
  looked at; it may not be read until the Play Event Cards step of Regrouping (`REGR-BG-140`).
- **EXEC-BG-070** A player is **obstructed** if none of his orders are on top of a stack. An
  obstructed player draws one Event card instead of executing, and play continues.
- **EXEC-BG-080** Once a player has executed all four of his orders, he is never obstructed; if
  it's his turn with no orders left, his turn is simply skipped.

Round structure context (not M4 rules themselves): `RND-BG-020` (three phases: Planning,
Execution, Regrouping), `RND-BG-040` (turn-taking during Execution).

### Unit production limits (`UNIT` prefix, plus tie-in `RES-BG-010`)

- **RES-BG-010** Constructing workers, transports, units, bases, buildings, modules, or
  technologies requires paying a resource cost (in minerals and/or gas).
- **UNIT-BG-010** Each area has a unit limit; the number of units in an area may never exceed it,
  except when the active player is starting a battle (`MOB-BG-090`, out of scope for M4).
- **UNIT-BG-020** Unit limits restrict only units; bases don't count.
- **UNIT-BG-030** Each player has a **unit build limit** — units he may build in a single Build
  order. Terran and Protoss start at two.
- **UNIT-BG-040** A player may only build unit types allowed by the buildings he has constructed;
  each building shows the unit types it enables. — **Stubbed to always-allow in M4** (see
  Decisions below); the real per-building unlock table is `BLG-BG-*`, M10 scope.
- **UNIT-BG-050** A player is limited by the number of physical tokens/figures provided in the
  game. — **Not enforced in M4** (see Decisions below); no per-faction component-count catalog
  data exists.
- **UNIT-BG-060** Exception: if depletion tokens run out, substitute common markers. — **Not
  enforced in M4**, same reason as `UNIT-BG-050`.
- **UNIT-BG-070** During the active player's turn, except during a battle, he may voluntarily
  destroy his own units, bases, and transports.
- **UNIT-BG-080** Zerg factions have no Supply modules; their unit build limit equals twice the
  number of distinct building **types** on their Faction Sheet. — **Stubbed/deferred in M4** (see
  Decisions below); no faction identity exists yet.

### Building/module purchase (`BLG` and `MOD` prefixes)

- **BLG-BG-010** Each faction can build buildings of three different types.
- **BLG-BG-020** Each building has a level (first/second/third); some types go to level three,
  others only to level two.
- **BLG-BG-030** The first-level version of a type must be built before higher levels. — **Not
  enforced in M4**: real building identity/levels are M10 scope; M4 only has the placeholder
  `BuildingType{FIRST,SECOND,THIRD}` enum already in `Player.buildingLevels`.
- **BLG-BG-040** Building levels may not be skipped. — same M10 deferral as `BLG-BG-030`.
- **BLG-BG-050/060** Physical/component details of building tokens — not modeled, no effect on
  logic.
- **MOD-BG-010** Three module types: Supply, R&D, Air Support. A player may build only as many
  modules as his Faction Sheet has spaces for. — the per-faction space cap is **not enforced in
  M4** (no Faction Sheet data yet); the purchase mechanic itself (pay cost, increment count) is in
  scope.
- **MOD-BG-020** Supply module: each one increases unit build limit by one. **In scope for M4.**
- **MOD-BG-030** R&D module: enables special orders. — **effect out of scope for M4** (special
  orders are M10); the module's purchase mechanic itself is in scope, its effect is not wired to
  anything yet.

No `BLG-BG-*`/`MOD-BG-*` rule above is struck through by Brood War.

### Resource payment (`RES` prefix, plus `CORE` resource-card definitions)

- **CORE-BG-100** Each gas or mineral area has one corresponding Resource card; harvesting is done
  by placing a worker on that area's Resource card.
- **CORE-BG-110** A Resource card's printed number is its **capacity**: the max workers assignable.
- **CORE-BG-120** Each Resource card has a normal side and a partially-depleted side.
- **CORE-BG-130** When an area becomes fully depleted, its Resource card is removed from the game.
- **CORE-BG-140** A depletion token marks an area's depletion status: partially-depleted (yellow)
  after the first force mine, depleted (red) after the second.
- **CORE-BG-150** Each faction has two permanent resources on its Faction Sheet, treated as
  Resource cards except: not tied to any area, cannot be force mined.
- **RES-BG-020** A player pays a resource cost by removing workers from his Worker Pool and
  placing them on Resource cards (or permanent resources); one worker pays one resource.
- **RES-BG-030** A player may assign workers to **any** of his Resource cards, not only the active
  planet's.
- **RES-BG-040** A worker assigned to a Resource card remains there until Regrouping.
- **RES-BG-050** Limited by worker count and each card's capacity.
- **RES-BG-060** Permanent resources: never lost to opponents, never force mined.
- **RES-BG-070** Force mining: one extra resource via one worker beyond capacity.
- **RES-BG-080** Force mining flips the card to partially-depleted and places a depletion token.
- **RES-BG-090** A second force mine on a partially-depleted card removes it entirely; assigned
  workers move to unavailable; the depletion token flips to depleted.
- **RES-BG-100** A player may fully deplete a card in one Build/Research action via two force
  mines.

Entirely unmodified by Brood War (`RES-BW-105` is a pure addition, out of scope).

### Prerequisites / tech gating (out of scope, listed for completeness)

- **BLG-BG-070/080/090** Tech-required units (Zerg Guardian, Protoss Archon) — depend on
  `RCH-BG-*` (Research order, M10 scope). Excluded from M4 by rule-ID range already.

## Codebase findings that drove the split

### `docs/architecture.md` design intent already on record (not yet built)

- **§5** (lines ~633–644): `ExecutionFrame` should be a cursor-only record (`current: PlayerId`)
  — "who still has orders" is a query over `orders`, not a stored roster. `BuildFrame` should be
  "a monotonic sub-step cursor (`step` enum, 3 fixed steps, no reordering) for one player's one
  Build order, nested under `ExecutionFrame`."
- **§3.1** (lines 182–189): `apply` owns every `Flow`/`Frame`-stack transition, keyed on event
  type; `decide` only ever reads the stack to know which facts currently hold (e.g. "pending is
  now empty, therefore Execution begins" is a judgment call `decide` makes by reading state, but
  the resulting stack shape is computed only in `apply`).
- **§3.1** (lines 191–203): "a cascade-resolution step is deliberately not built yet" — this is
  about a *different* future need (a later fact only decidable once an earlier fact in the same
  command has settled, e.g. deck-empty-triggers-reshuffle-then-draw, `RCH-BG-080`). It is **not**
  the same thing as the Planning→Execution transition (see Gap 1 below) — that's the ordinary
  case §3.1 already describes as already-designed-for, not the deferred cascade mechanism.

### Gap 1 — the Planning→Execution stack transition doesn't exist

`Applier.applyOrderPlaced` (`src/main/java/engine/reduce/Applier.java`, the `pending.isEmpty()`
branch) currently does:

```java
if (pending.isEmpty()) {
    newStack = stack.isEmpty() ? stack : stack.minus(0);
}
```

Once Planning's `pending` schedule empties (all 8 placements done), this leaves `Flow.stack()`
**empty**. But `GameState`'s own doc comment (and `docs/architecture.md §4`, lines 282–287) states the
root frame is *always* exactly one of `PlanningFrame`/`ExecutionFrame`/`RegroupingFrame` — an
empty stack has no such root. Nothing today pushes the first `ExecutionFrame`.

**Resolution:** per §3.1's own description of how ordinary (non-cascading) transitions work, this
is simply a case `Applier`'s existing fold was never finished for — the same event
(`Event.OrderPlaced`, the *last* of the 8) needs to push a fresh `Frame.ExecutionFrame` instead of
leaving the stack empty. No new mechanism, no cascade loop. **Assigned to M4.2.**

**Correction (post-M4.2 fix):** the resolution above was wrong. M4.2 shipped it exactly as
written — `Applier.applyOrderPlaced` itself detects `pending.isEmpty()` and pushes the
`ExecutionFrame` inline — and that violates §3.1's own standard one paragraph up: *"an event is
both the fact that changes state and the fact a client is told... never an implementation
artifact like 'stack frame pushed'"*. `OrderPlaced`'s domain meaning is "a player placed an
order"; it is not, itself, "the Execution phase began". A client watching only the event stream
would have had no way to learn the phase changed. The actual fix (a follow-up after M4.2)
required a new event after all: `decide` now checks whether the placement is the round's last
(the current `PlanningFrame.pending` has exactly one slot left) and, if so, emits
`Event.ExecutionPhaseBegan(firstPlayer)` alongside `Event.OrderPlaced`; `Applier` gained a plain
`applyExecutionPhaseBegan` fold that does nothing but the mechanical stack rewrite. Still not a
cascade — `decide` computes this purely from pre-command state, nothing depends on folding a
prior event in the same list — just a second genuine domain fact riding the same command.

**Related, still-open gap (not fixed by the above, tracked here so it isn't lost):**
`Applier.applyOrderPlaced`'s `stack.isEmpty()` branch has the *same* anti-pattern for the
opposite end of Planning: when the flow stack starts genuinely empty, the very first
`Event.OrderPlaced` fold silently constructs and pushes the first-ever `PlanningFrame`, with no
event announcing "the Planning Phase began" either. Confirmed with the user this recurs not just
once at game start (M6 Setup) but **after every Regrouping Phase, once per round** (M5/M6
territory) — so whatever event ends up covering it needs to be designed once Regrouping/Setup
exist for real, not guessed at now. Left unfixed deliberately; revisit at M5/M6.

### Gap 2 — no cost data exists anywhere in the catalog

`catalog/UnitDef.java` today:

```java
public record UnitDef(UnitDefId id, String printedName) implements Serializable {}
```

No cost field. Its Javadoc says combat stats arrive at M7/8 but doesn't mention build cost at all
— a real gap, since `RES-BG-010` requires a resource cost for every constructible thing.
`catalog/Catalog.java` has no `BaseDef`, and no building/module/transport/worker cost data
anywhere. `catalog/PlanetDef.java`'s own Javadoc explicitly defers "resource types" (mineral vs.
gas) to M6 ("connector layout, resource types, and starting-position data arrive with M6"), so the
new Resource-card catalog data M4 needs (mineral-vs-gas type, capacity, per `CORE-BG-100`/`110`)
cannot simply be bolted onto `PlanetDef` without contradicting that stub's stated scope.

**Resolution:** add a `cost` field to `UnitDef`, plus equivalent cost data for
workers/transports/bases/buildings/modules, and a **new, separate** `ResourceCardDef` catalog type
(mineral-or-gas type + capacity) that doesn't touch `PlanetDef`. **Assigned to M4.1**, as the
explicit central catalog change of that sub-milestone (not incidental to it).

### Gap 3 — `ResourcePaymentApplier` classifies inside `apply`, violating §3.1

M4.1 shipped `ResourcePaymentQuery.classify` (the `NORMAL`/`SINGLE_FORCE_MINE`/
`DOUBLE_FORCE_MINE_FULL_DEPLETE`/`ILLEGAL` classifier, `RES-BG-050`–`100`, `CORE-BG-130`/`140`) as
a pure query, correctly. But `ResourcePaymentApplier.applyResourcePayment`
(`src/main/java/engine/reduce/ResourcePaymentApplier.java`) — the "pay N resources" fold primitive —
calls `classify` **itself**, per card, inside the fold:

```java
PaymentOutcome outcome = ResourcePaymentQuery.classify(state, catalog, playerId, card, additionalWorkers);
switch (outcome) { ... }
```

This is rule evaluation running inside `apply`'s side of the split, the same anti-pattern Gap 1's
correction already fixed once for the Planning→Execution transition (§3.1: *"an event is both the
fact that changes state and the fact a client is told"*). No `Event` is wired to this primitive
yet — M4.1 deliberately added none, since it cited no new `Frame`/`Command`/`Event` — so nothing
is *currently* under-described to a client. But the primitive's shape (`Catalog` + raw
`assignment` in, re-classifying internally) is exactly what M4.5 was going to call directly from a
construction command's event fold, which would repeat the mistake for real: the event would carry
only the raw assignment, and a client would have to re-run `classify` itself (duplicating rule
logic, and impossible for a redacted client without full state) to know whether a card force-mined
or fully depleted.

**Resolution, assigned to M4.5** (not touched now — M4.1's committed code doesn't yet fold any
event through this primitive, so there's nothing to fix until M4.5 wires it up):

1. `decide`, for whichever construction/purchase command is being decided, calls
   `ResourcePaymentQuery.classify` (or `isLegalAssignment`, which is built from it) per card in the
   proposed assignment **before** deciding anything else.
2. **If any card classifies `ILLEGAL`, `decide` returns `DecideOutcome.Refused(...)` with a typed
   `Rejection`** citing the relevant rule ID — exactly the existing refusal shape every other
   command uses (`Rejection.NoFriendlyPresence`, `Rejection.OrderTypeExhausted`, etc.). No event is
   emitted in this case, same as any other refusal path in the engine.
3. Only once every card classifies legally does `decide` emit an event that carries the per-card
   outcomes explicitly — e.g. `Event.ResourcesPaid(PlayerId, PMap<ResourceCardId, PaymentOutcome>)`
   or folded into whichever construction event is appropriate — so the event itself says which
   cards paid normally, which force-mined, and which fully depleted.
4. `ResourcePaymentApplier.applyResourcePayment` stops calling `classify` (and drops its `Catalog`
   parameter, no longer needed): it takes the already-decided outcome map from the event and purely
   pattern-matches to move workers / flip `Depletion` / remove cards. The `ILLEGAL` branch becomes
   structurally unreachable and should be dropped rather than kept as a defensive throw.
5. Test impact: `ResourcePaymentQuery.classify`/`isLegalAssignment` unit tests stay as-is (still
   legitimate pure-query tests). New `Decider.decide` tests are needed for the refusal path
   (illegal assignment → `Refused`, no state change) and the accepted path (event carries the
   correct per-card outcome map); the existing apply-fold tests need updating to fold a given
   outcome map rather than a raw assignment, without calling `classify`.

**Correction (fixed in M4.1 after all, not deferred to M4.5):** points 4 and 5 above didn't
actually need to wait on a real `Command`/`Event` to land — only points 1–3 (the refusal path)
do, since those need a real construction command to refuse. The primitive's own shape was fixable
immediately: `ResourcePaymentApplier.applyResourcePayment` now takes a
`Map<ResourceCardId, ResourcePaymentQuery.CardPayment>` — `CardPayment(additionalWorkers,
LegalPaymentOutcome outcome)` — instead of a raw `Map<ResourceCardId, Integer>` plus `Catalog`, and
never calls `classify` itself. `LegalPaymentOutcome` is a new, narrower enum
(`NORMAL`/`SINGLE_FORCE_MINE`/`DOUBLE_FORCE_MINE_FULL_DEPLETE`, no `ILLEGAL` member at all) so the
fold's `switch` is exhaustive over exactly the three foldable outcomes with no default/defensive
throw — `ILLEGAL` isn't merely unreachable at runtime, it's unrepresentable in the parameter type,
the same "bake the invariant into the type" move the codebase already used for `OrderId`. Both new
types live in `engine.query.ResourcePaymentQuery`, not `engine.reduce`, since `query` must stay
depended-on rather than depending (M4.5's future `decide` builds a `CardPayment` per card from its
own `classify` call and hands the map to this primitive, exactly as originally planned). The four
apply-fold tests in `ResourcePaymentApplierTest` now hardcode each scenario's `CardPayment` instead
of relying on the primitive to classify — a truer apply-fold test per `CLAUDE.md`'s own convention
("independent of whether `decide` would ever legally produce that event"). M4.5 still owns points
1–3: the real refusal path and the event that carries the per-card outcome map don't exist until a
real construction command does.

**Related gap, resolved at M4.3:** `Applier.applyOrderExecuted` had the identical anti-pattern
already, shipped in M4.2 and left deliberately deferred through M4.1/M4.2 — it called
`ExecutionTurnQuery.nextTurn` (`EXEC-BG-010`/`080`'s turn-cycling rule) directly inside the fold to
compute `Frame.ExecutionFrame`'s next `current`, and `Event.OrderExecuted` carried no "who's next"
field for a client to read instead. M4.3 fixed this rather than compounding it into the new
`Event.EventCardDrawn` (which needs the identical "who's next" fact for its own turn-cycling,
`EXEC-BG-070`): `ExecutionTurnQuery.nextTurn` gained a `removing: Optional<OrderId>` parameter so
it can be evaluated against the *pre-fold* state (treating the order this command is about to
remove as already gone) — a pure read, no mutation needed. Both `Event.OrderExecuted` and
`Event.EventCardDrawn` now carry a `next: PlayerId` field that `decide` computes this way and
`Applier` only ever installs verbatim (`Applier.withExecutionFrameCurrent`), never recomputing it.
`RedactedEvent.OrderExecuted`/`RedactedEvent.EventCardDrawn` expose `next` too, since whose turn is
next is always public (`EXEC-BG-010`), the same precedent `ExecutionPhaseBegan` already set.

### Other current-code facts relevant to M4

- `state/Frame.java`: sealed interface with **only** `PlanningFrame` today. Javadoc already says
  `ExecutionFrame`/`BuildFrame`/etc. "arrive with the milestones that need them."
- `command/Command.java` / `event/Event.java`: each a sealed interface with exactly one variant
  (`PlaceOrder` / `OrderPlaced`). Every new case any M4 sub-milestone adds is a compile-time-forced
  touch point on `Decider`'s and `Applier`'s exhaustive switches — sequence sub-milestones so each
  lands as a coherent, separately-mergeable extension.
- `Decider.expectedPlacer` does a hard cast `(Frame.PlanningFrame) stack.get(0)`, assuming the
  stack head is always `PlanningFrame` — care needed once `ExecutionFrame` exists alongside it.
- `state/GameState.java` already has `orders`, `orderStacks` (bottom-to-top, top = list end),
  `bases`, `units`, `transports`, `resourceCards: Map<AreaResourceCardId,ResourceCard>`,
  `eventCards`, `eventDeck: List<EventCardId>` — all real M1 state records, populatable directly
  via `GameStateBuilder` fixtures (the same pattern M3 used for orders/bases/units). M4 does not
  need to wait on M6.
- `state/EventCardLocation.java` **already models** `DrawnUnread(PlayerId player)`, citing
  `EXEC-BG-060` in its own Javadoc — M4.3 reuses this shape, it does not need to invent it.
- `state/Player.java` already has `PMap<BuildingType,Integer> buildingLevels` and
  `PMap<ModuleType,Integer> moduleCounts` — placeholder generic types (`BuildingType` is just
  `{FIRST,SECOND,THIRD}`), explicitly flagged in that file's Javadoc as "placeholder until M10
  models real per-faction building data." M4.5's building/module purchase mechanic operates only
  against these placeholders.
- `state/ResourceCard.java` today is `{id, owner}` only — capacity and mineral/gas type are
  catalog facts (`CORE-BG-100`), matching the Gap 2 resolution above (new `ResourceCardDef`, not a
  `ResourceCard` state change).
- `state/Player.java` has no `faction` field — deferred to M6 per its own doc comment. `UNIT-BG-030`
  and `UNIT-BG-080` both branch on faction; M4 stubs to one formula (see Decisions).

## Decisions locked in

1. **Real per-faction costs, not placeholders.** Unit/worker/transport/base/building/module costs
   in the catalog will be the actual StarCraft board game numbers, transcribed the same way
   `Catalog.normalOrderTokenCounts` was populated from real per-faction Faction Sheet data. This
   needs a source (rulebook/Faction Sheet reference) — flag to the user at the start of M4.1 if
   none is already on hand; do not invent numbers.
2. **New minimal `ResourceCardDef`**, not an extension of `PlanetDef`. Scoped only to what
   `RES-BG-*`/`CORE-BG-100`-`150` need (mineral-or-gas type, capacity). `PlanetDef` stays
   untouched — connector layout and per-planet resource-card *placement* remain M6 scope; M6 later
   wires real placement using this same `Def` type.
3. **`UNIT-BG-040` stubbed to always-allow.** Any built unit type can be built regardless of
   buildings; `RuleId.UNIT_BG_040` is cited in code and the coverage report as explicitly deferred
   to M10 — the same treatment M3 gave `PLAN-BG-070`/special orders (documented gap, not silent
   omission).
4. **Event-card draw is a deterministic pop, not an RNG draw.** The Event deck isn't shuffled
   until M6 (`SET-BG-*`, first real shuffle per `docs/implementation-plan.md`'s M6 entry), so "draw"
   removes the top of the current (fixture-ordered) `eventDeck` list — no `Rng` consumption in M4.
   This **revises** the original M4 text's "first RNG draw" framing; the real first
   `Rng`-consuming event becomes M6's shuffle instead.
5. **Construction commands are atomic.** One command carries both what to build/purchase and the
   full worker-to-resource-card payment breakdown in a single shot. No partially-paid intermediate
   state can exist; `legalCommands` only ever offers fully-specified, fully-legal actions —
   consistent with M3's "no stored request type" philosophy.
6. **Faction identity is stubbed to the Terran/Protoss formula.** `UNIT-BG-030`'s build-limit-of-2
   (+1 per Supply module) applies to every player regardless of faction; `UNIT-BG-080`'s Zerg
   alternative is cited as explicitly deferred until M6 supplies real faction identity — same
   treatment as `UNIT-BG-040`.
7. **`BuildFrame` sub-steps advance via an explicit `Command.PassBuildStep`.** Not auto-advance —
   a player must actively signal "done with this sub-step" even if more legal actions remain in it
   (e.g. stopping after building 1 of 2 allowed units).
8. **Voluntary destruction (`UNIT-BG-070`) stays in M4**, as its own sub-milestone (M4.6),
   decoupled from `BuildFrame` — it's legal any time the player is the Execution phase's current
   actor, not exclusively mid-Build-order.

## The six sub-milestones

### M4.1 — Catalog cost data & the resource-payment core
**Rule IDs:** `CORE-BG-100/110/120/130/140/150`, `RES-BG-010/020/030/040/050/060/070/080/090/100`

Pure catalog + query/rule-layer work — no new `Frame`/`Command`/`Event`. Adds the `cost` field to
`UnitDef` (Gap 2) plus cost data for workers/transports/bases/buildings/modules (real per-faction
numbers, per Decision 1 — needs a source). Adds the new `ResourceCardDef` (mineral-or-gas type,
capacity, per Decision 2). Builds a payment query (mirroring `OrderPlacementQuery`'s house style)
computing: a player's available Resource cards regardless of active planet (`RES-BG-030`),
remaining capacity factoring in `WorkerPool.working`, and whether a proposed worker assignment is
normal payment, one force-mine, or a full-deplete-in-one-action (`RES-BG-070`–`100`). Wires the
`Applier`-side effects (worker movement between `WorkerPool.available`/`working`/`unavailable`,
`ResourceCard` flip/removal, `Planet.depletion` transition) as one tested "pay N resources"
primitive that M4.5 calls rather than reimplementing per construction command.

**Correction (Gap 3, found post-M4.1, fixed in M4.1 after all):** as first shipped, this primitive
(`ResourcePaymentApplier.applyResourcePayment`) called `ResourcePaymentQuery.classify` itself,
per card, inside the fold — rule evaluation running on the `apply` side of the §3.1 split. A
follow-up fixed the primitive's own shape immediately rather than waiting for M4.5: it now takes a
`Map<ResourceCardId, ResourcePaymentQuery.CardPayment>` (each card's already-decided
`additionalWorkers` + a new `LegalPaymentOutcome` with no `ILLEGAL` member at all, so the fold's
switch is exhaustive with no defensive default) instead of a raw assignment plus `Catalog`, and
never calls `classify`. See Gap 3 below for the full before/after and what still waits on M4.5
(the real refusal path and the event that carries the outcome map — no construction command exists
yet to decide or refuse).

**Exit criterion:** given a hand-built `GameState` with known Resource cards/capacities/worker
counts, the payment query correctly accepts/rejects proposed assignments and correctly classifies
single and double force-mining; apply-fold tests show the exact expected `WorkerPool`/
`ResourceCard`/`Planet.depletion` deltas for normal payment, single force-mine, and full-deplete —
all independent of any Build sub-step existing yet.

**Dependencies:** M1 (`WorkerPool`, `ResourceCard`, `Planet.depletion`). None of M4's other
sub-milestones — the earliest, most independent slice.

**Corrected post-M11.6** (sc-boardgame/ui-browser#9): force mining shipped complete on the
`decide`/`apply` side here and stayed correct — but it was never *offered*.
`LegalCommandGenerator.canonicalPayment` filled each card only to its printed capacity, documented
as "never force-mining", so no payment carrying a force mine ever appeared in `legalCommands`.
Since both console clients gate on `legal-commands` presence and submit offered candidates
verbatim, a player whose reachable cards were all fully worked was offered nothing to build — the
rule was implemented and unreachable at the same time. Closed by making `canonicalPayment` fall
back to a single `forceMinedPayment` assignment when, and only when, no non-force-mining assignment
covers the price: ordinary capacity everywhere first, then one force mine per card, then a second
(so no card is destroyed while any can still be force mined harmlessly), with per-card headroom
read straight off `ResourcePaymentQuery.classify` so a permanent resource (`RES-BG-060`) and an
already fully-depleted area (`CORE-BG-130`) exclude themselves. The offered-candidate count is
unchanged — still one payment per price — and the `SPO-BG-060` discounted price falls back
independently of the full one. No rule logic changed, only its enumeration.

### M4.2 — ExecutionFrame skeleton & bare order execution
**Rule IDs:** `EXEC-BG-010/020/030/040/080`

Introduces `Frame.ExecutionFrame(current: PlayerId)` — cursor-only, per `docs/architecture.md §5`'s
already-stated intent. **Fixes Gap 1**: the flow stack no longer goes empty once all 8
placements are done. Shipped first as an `Applier`-only fix (the last `Event.OrderPlaced` fold
pushing `ExecutionFrame` inline) that turned out to violate §3.1 — see Gap 1's correction note
above — and was corrected in a follow-up to a dedicated `Event.ExecutionPhaseBegan`, emitted by
`decide` alongside the round's last `OrderPlaced`. Adds
`Command.ExecuteOrder(player, order)` and `Event.OrderExecuted(order)` — pops the order off its
planet's `orderStacks` entry and out of `orders` (the token "returns to the play area" per
`EXEC-BG-030`; leaving the hidden stack *is* the reveal, no separate reveal event needed), plus
`RedactedEvent.OrderExecuted` (publicly visible once executed). Adds a turn-order query for whose
turn it is (`EXEC-BG-010`) and whether they have a top-of-stack order (`EXEC-BG-020`). Whatever
`OrderType` is revealed, execution is a no-op beyond token return at this stage (Build-specific
effects arrive in M4.4/M4.5) — the same "prove-the-machine-before-the-content" move M2 made with
`Pass`.

**Exit criterion:** two players each execute all 4 placed orders in correct clockwise turn order;
a buried order is rejected until the ones above it are gone; no legal "skip" command exists while
an executable order is present (`EXEC-BG-040`); once a player's 4 orders are gone, they're skipped
with no obstruction logic involved (`EXEC-BG-080`); a golden replay of all 8 `ExecuteOrder`s closes
`orders`/`orderStacks` back to empty, one level up the stack from M3's replay.

**Dependencies:** M3 (`orders`, `orderStacks`, `turnOrder`). Independent of M4.1.

**Superseded, post-M4.3 (see M4.3's "Further refined" note below):** `Event.OrderExecuted` no
longer exists. `EXEC-BG-030`'s reveal/execute/return-and-advance were bundled into one atomic
event here, which turned out to conflict with M4.4's own plan for `BuildFrame` below — split into
`Event.OrderRevealed`/`OrderReturned`/`ExecutionTurnAdvanced` instead.

### M4.3 — Event-card option & obstruction
**Rule IDs:** `EXEC-BG-050/060/070`

Adds `Command.TakeEventCardOption(player)` — the voluntary "draw instead of executing" choice for
the current top-of-stack order. Adds `Event.EventCardDrawn(player, card)` — a **deterministic
pop** per Decision 4 (no `Rng`), moving the card from `eventDeck` into the existing
`EventCardLocation.DrawnUnread(player)` (already modeled, reuse it, don't reinvent it).
Obstruction (`EXEC-BG-070`) reuses the identical event, decided automatically: when the current
player has no top-of-stack order at all, the only legal command becomes an involuntary draw. Adds
`RedactedEvent.EventCardDrawn` — opaque to every viewer including the drawer, the second
structurally distinct kind of hidden information after `RedactedOrder`.

**Exit criterion:** a player facing a top-of-stack order can take the Event-card option instead of
executing, drawing the deck's top card into a face-down per-player location every viewer's
`RedactedEvent`/`viewFor` shows only as an opaque token; an obstructed player is automatically
offered only the draw, never a pass.

**Dependencies:** M4.2 (`ExecutionFrame`, the turn cursor, "current top-of-stack order").

**As implemented, refined from the sketch above:** `Command.TakeEventCardOption(player,
order: Optional<OrderId>)` carries the order explicitly rather than being order-less — the
voluntary form (`EXEC-BG-050`) still needs to name which top-of-stack order returns unexecuted
(the token genuinely leaves `orders`/`orderStacks`, exactly like `ExecuteOrder`, since otherwise
that order would block the round from ever closing); `order` is empty exactly for the obstructed,
involuntary form (`EXEC-BG-070`), where nothing returns. `decide` refuses a present-but-buried
order the same way `ExecuteOrder` does (`Rejection.OrderNotExecutable`, `EXEC-BG-020`) and refuses
an absent order when the player isn't actually obstructed (new `Rejection.NotObstructed`,
`EXEC-BG-070`) — obstruction itself is a new pure query, `ExecutionTurnQuery.isObstructed`.
`Event.EventCardDrawn(player, card, returnedOrder, next)` carries the same `returnedOrder` shape;
see the Gap-1-sibling fix above for `next`. `EngineImpl.legalCommands` tries every one of the
player's orders as the voluntary form plus the no-order form unconditionally, same "let `decide`
filter" house style as `legalPlaceOrders`/`legalExecuteOrders` — an obstructed player is thus
naturally offered only the no-order draw, and a player with a reachable order is offered *both*
`ExecuteOrder` and the voluntary draw for it (`EXEC-BG-040`'s "passing is not allowed" still holds:
neither is a no-op, both consume the order). `PlayerView` also redacts `DrawnUnread` Event cards
now (M4.3, not deferred further): a new `drawnEventCardCounts: PMap<PlayerId, Integer>` field
replaces raw card identity with a per-holder count, uniformly for every viewer including the
holder — the same "hidden from its own owner too" treatment `RedactedOrder` established. Deck
composition/order itself stays exposed verbatim in `PlayerView`, a deliberate scope line: no
`EXEC-BG-*` rule cites deck-order secrecy, only the drawn card itself (`EXEC-BG-060`).

**Further refined (event-split correction, post-M4.3):** `EXEC-BG-030` actually describes three
distinct facts — reveal, execute, return-and-advance — that `Event.OrderExecuted`/
`Event.EventCardDrawn` bundled into one atomic event per command. Harmless while "execute" was a
no-op, but this M4.4 section's own plan (below) has `BuildFrame` "pushed by `Event.OrderExecuted`"
— the same event that also removed the order and advanced `ExecutionFrame.current` in one step.
Left uncorrected, the instant a Build order is revealed, `ExecutionFrame.current` would already
point at the next player while the revealing player's `BuildFrame` sat open with unresolved
sub-steps, letting two players' turns interleave — caught and fixed before any `BuildFrame` code
exists. `Event.OrderExecuted` is retired; `Event.OrderRevealed(order, planet)` now fires when an
order is named (leaving `orders`/`orderStacks` and `ExecutionFrame.current` untouched — the future
seam a type-specific frame push extends), `Event.OrderReturned(order, planet)` does the actual
token removal, and `Event.ExecutionTurnAdvanced(next)` does the turn-cursor install, shared by
every way a turn concludes. `Event.EventCardDrawn` slims to `(player, card)`, reused identically
for the obstructed and voluntary forms. Today (no order type has real content), `decide` still
emits `[OrderRevealed, OrderReturned, ExecutionTurnAdvanced]` for `ExecuteOrder` in one command,
and `[EventCardDrawn, ExecutionTurnAdvanced]` (obstructed) or `[OrderRevealed, EventCardDrawn,
OrderReturned, ExecutionTurnAdvanced]` (voluntary) for `TakeEventCardOption` — a behavior-preserving
shape change. Side effect, confirmed with the user: a voluntarily-discarded order's type is now
public too (`OrderRevealed` fires before either outcome), matching `EXEC-BG-050`'s "instead of
executing a *revealed* order's ability" wording, rather than staying opaque forever as originally
shipped. No `RuleId` added or removed. See M4.4's shape below for the direct consequence to
`BuildFrame`'s own planned trigger and field list.

**Further refined (`RevealOrder` split + obstruction deferral, post-event-split correction):** the
event-split correction above only split the *events* — the *commands* still bundled reveal with
resolution atomically: `decideExecuteOrder` emitted `[OrderRevealed, OrderReturned,
ExecutionTurnAdvanced]` in one shot, and `decideTakeEventCardOption`'s voluntary branch emitted
`[OrderRevealed, EventCardDrawn, OrderReturned, ExecutionTurnAdvanced]` in one shot. Left as-is,
the same interleaving bug the event split just fixed would resurface one layer up: M4.4's
`BuildFrame`, pushed on `OrderRevealed`'s fold, is meant to stay open across several later commands
(`PassBuildStep`, real construction commands) — but the very command that pushes it would also
immediately fire the return-and-advance meant to close it. `docs/rules.md` itself already
treats reveal as a distinct prior step (`EXEC-BG-050`: "instead of executing a *revealed* order's
ability..."), and `EXEC-BW-055` (Brood War, special orders) also hinges on "a revealed order,"
confirming reveal is a real, separately-observable fact, not an artifact of this fix.

The correction: `Command.RevealOrder(player, order)` is now the mandatory first command each turn
— legal only when nothing is already revealed for `player`, and only for their own top-of-stack
order (`Rejection.OrderNotRevealable`, `EXEC-BG-020`); it emits only `[OrderRevealed]`.
`Command.ExecuteOrder`/`Command.TakeEventCardOption` no longer perform the reveal at all — both
are legal only when their named `order` is exactly the one already revealed for the acting player
(`Rejection.OrderNotRevealed`, `EXEC-BG-030`), and now emit `[OrderReturned,
ExecutionTurnAdvanced]` / `[EventCardDrawn, OrderReturned, ExecutionTurnAdvanced]` respectively.
`Frame.ExecutionFrame` grew a `revealed: Optional<OrderId>` field as the gate; `Applier`'s
`applyOrderRevealed` is no longer inert — it installs `revealed`, and `applyExecutionTurnAdvanced`
clears it back to empty. `java.util.Optional` isn't `Serializable`, so `ExecutionFrame` picked up
the same serialization-proxy pattern `Planet`/`ResourceCard` already use, rather than weakening
the field's type.

Obstruction (`EXEC-BG-070`) is dropped in the same pass, not just disabled: `Rejection.
NotObstructed`, `ExecutionTurnQuery.isObstructed`/`hasRemainingOrders`, `TakeEventCardOption`'s
`Optional<OrderId>` no-order form, `EngineImpl.legalTakeEventCardOptions`'s unconditional
no-order probe, `GameStateFixtures.twoPlayerObstructedExecutionPhase()`, and every test exercising
any of that are all removed. Obstruction is a forced, command-less transition ("draws one Event
card... and play continues") that the removed design faked as a pseudo-command; modeling it
properly needs `reduce`/`decide`/`apply` to permit some form of engine-driven, command-less
looping (possibly cascading across several obstructed players in a row) — a real architecture
change, deferred to its own sub-milestone below rather than bolted onto this command-shape fix.
The rule-coverage dashboard regresses from 36 to 35 as a result (`EXEC-BG-070` stays defined in
`docs/rules.md`, just unimplemented until M4.7 lands) — a deliberate, documented regression,
not a gap.

### M4.4 — BuildFrame skeleton: the 3 fixed sub-steps
**Rule IDs:** `BLD-BG-010/020/030/040/050/060/070`

Adds `Frame.BuildFrame(step: BuildStep, order: OrderId, planet)` nested under
`ExecutionFrame`, per `docs/architecture.md §5`'s stated intent: a monotonic sub-step cursor, 3 fixed
steps, never reordered. **No separate `player` field:** `BuildFrame`'s entire lifetime (pushed by
`OrderRevealed`, popped by `OrderReturned`) is bounded within one player's turn — the enclosing
`ExecutionFrame.current` never changes while a `BuildFrame` is open, since `current` only advances
via `Event.ExecutionTurnAdvanced`, which fires exactly alongside the same `OrderReturned` that pops
the frame. Storing `player` again on `BuildFrame` would duplicate `ExecutionFrame.current` with
nothing enforcing the two stay in sync — the same "cursor, not stored roster" property
`ExecutionFrame` itself was already designed around (docs/architecture.md §5). Anything folding/
deciding against `BuildFrame` reads "which player" off the enclosing `ExecutionFrame.current` on
the stack instead. `order` (not just `planet`) is required per the post-M4.3 event-split
correction above: `BuildFrame` is pushed by `Event.OrderRevealed`'s apply-fold, conditioned on the
revealed order's type being `BUILD` (replacing M4.2's no-op stub for Build orders only —
Mobilize/Research stay no-ops until M7/M10), and needs `order` so a later `Event.OrderReturned`
fold has a mechanical id to match against when popping the frame, rather than a query call inside
`apply` inferring which order it was (docs/architecture.md §3.1). Adds the `BuildStep` enum and
`Command.PassBuildStep` (Decision 7 — explicit advance). Prerequisite gating as pure queries:
friendly base required for sub-step 1 (`BLD-BG-040`, skipped entirely if absent per `BLD-BG-070`),
friendly unit-or-base for sub-step 2 (`BLD-BG-050`), friendly unit-but-no-base for sub-step 3
(`BLD-BG-060`). Still deliberately content-free: proven against a trivial
always-legal-when-gated-open stub action, deferring real construction to M4.5.

**Caveat for this milestone's implementer:** a Build order revealed and then immediately discarded
via the voluntary Event-card option (`[OrderRevealed, EventCardDrawn, OrderReturned,
ExecutionTurnAdvanced]`, all in one command) will push then immediately pop a `BuildFrame` within
that single command's fold — never externally observable, since `Applier.apply` folds a whole
command's event list before `reduce` returns anything. But the pop-by-`order`-match logic in the
future `applyOrderReturned` must not assume the frame's sub-steps were ever visited; it should
simply remove any `BuildFrame` matching `event.order()`, regardless of `step`.

**Exit criterion:** revealing a Build order pushes a `BuildFrame`; its 3 sub-steps are only ever
visited in fixed order, never revisited; a player with neither base nor unit on the active planet
has the order resolve to nothing (frame pushes and immediately pops); a player with a unit but no
base skips straight to sub-step 3; `PassBuildStep` is the only way to advance.

**Dependencies:** M4.2 (`ExecutionFrame`), the post-M4.3 event-split correction
(`Event.OrderRevealed`/`OrderReturned`). Independent of M4.1/M4.3.

**As implemented, corrected from the sketch above:** the sketch's "`BuildFrame` is pushed by
`Event.OrderRevealed`'s apply-fold" was wrong — caught before any code was written, since it would
have collapsed `EXEC-BG-050`'s voluntary Event-card option into a false choice for Build orders.
`Command.RevealOrder` only ever emits `Event.OrderRevealed`, exactly as the post-M4.3 correction
already had it — the type becomes public, and nothing else. The real trigger is
`Command.ExecuteOrder`: `decideExecuteOrder` now branches on `id.type() == BUILD`, computing
`BuildOrderQuery.firstReachableStep` (empty exactly when `BLD-BG-070`'s "neither base nor unit at
all" applies); if a step is reachable, it emits only `Event.BuildingStarted(order, planet, step)`
— the token stays revealed and in progress, no return, no turn advance — instead of the ordinary
no-op `[OrderReturned, ExecutionTurnAdvanced]` pair every other case still falls through to. This
preserves `EXEC-BG-050` correctly: `Command.TakeEventCardOption` remains a real, reachable
alternative to `ExecuteOrder` for a revealed Build order, right up until the moment `ExecuteOrder`
is actually issued and commits to it — matching "instead of executing a *revealed* order's
ability" literally, rather than folding the commitment into the reveal itself.
`Command.PassBuildStep` advances the open frame (`Event.BuildStepAdvanced`, via
`BuildOrderQuery.nextReachableStep`) or, once no further step is reachable, closes the order out
with the same `[OrderReturned, ExecutionTurnAdvanced]` shape non-Build orders use, which is also
what pops the frame (`Applier.applyOrderReturned` now pops any `Frame.BuildFrame` matching
`event.order()` as part of the same fold). One direct consequence: the "revealed then immediately
discarded via the Event-card option" caveat above no longer applies at all — since a `BuildFrame`
is never pushed until `ExecuteOrder` commits, and `TakeEventCardOption` is a separate, later
command, there is no same-command push-then-pop to worry about; `RevealOrder` immediately followed
by `TakeEventCardOption` in two separate commands simply never creates a frame in the first place.
`Rejection.NoBuildInProgress(order, rule)` is the one new rejection type, covering both
`PassBuildStep` naming an order with no open frame at all and naming a different order than the one
that is open — `Decider` never needs to distinguish the two. `RevealOrder`/`ExecuteOrder`/
`TakeEventCardOption` are all naturally refused (`Rejection.WrongPhase`) the instant a `BuildFrame`
sits on top of the stack, since their existing `stack.get(0) instanceof Frame.ExecutionFrame` guard
already fails once anything else is pushed above it — no new gating code needed for that.

### M4.5 — Build sub-step content: construction, purchase, limits
**Rule IDs:** `BLD-BG-080/090/100/110/120/130/140/150/160`, `UNIT-BG-010/020/030/040 (stubbed,
deferred)/080 (stubbed, deferred)`

The join point: real, atomic construction commands, one per constructible thing (mirroring
`PlaceOrder`'s specificity) — `Command.BuildWorkers`, `Command.BuildTransport`,
`Command.BuildUnit`, `Command.BuildBase`, `Command.PurchaseBuildingOrModule` — each carrying what
+ where + its full payment breakdown per Decision 5 (atomic commands). `decide` classifies the
proposed payment per card via `ResourcePaymentQuery.classify` **before** deciding anything else,
refusing the whole command (no events) if any card classifies `ILLEGAL` (Gap 3's corrected
shape) — only once every card is legal does it emit an event carrying the per-card outcome map
alongside the construction fact. Corresponding events fold
both entity creation (new `Unit`/`Base`/`Transport` records, `Player.buildingLevels`/
`moduleCounts` increment) and M4.1's resource-payment primitive — now driven by the
already-decided outcome map, not re-classifying inside the fold — in one step. Area unit-limit
enforcement (`UNIT-BG-010`/`020`, bases exempt) as a reusable query. Unit build limit
(`UNIT-BG-030`, stubbed to the Terran/Protoss formula per Decision 6, Supply modules add +1 each)
— `UNIT-BG-080`'s Zerg alternative cited as deferred. `UNIT-BG-040` stubbed to always-allow per
Decision 3, cited as deferred. Building/module purchase (`BLD-BG-150`/`160`) operates only against
the existing placeholder `BuildingType`/`ModuleType` enums — no level-order enforcement
(`BLG-BG-030`/`040` stays M10), no per-faction module-space cap (needs Faction Sheet data M4
doesn't have).

**Exit criterion:** a player with a base builds workers/transports/units up to the build limit,
respecting area unit limits, requiring a friendly base; builds at most one base per order in a
legal area, respecting one-base-per-planet and no-enemy-base-present; purchases at most one
building and one module per order, applying effects to all their bases (at minimum, Supply's
build-limit bump); all payment routes through M4.1's tested primitive, exercising force-mining
together with real construction for the first time.

**Dependencies:** M4.4 (`BuildFrame`, gating, `PassBuildStep`) **and** M4.1 (cost data, payment
primitive) — the two independent skeleton/infrastructure sub-milestones converge here.

**Corrections made during implementation (M4.5), each surfaced by walking the design through with
the user before writing code, per this session's explicit "ask before hallucinating" instruction:**

1. **Per-faction costs need a `Faction` per player; `Player` has none.** `Catalog.workers()`/
   `transports()`/`bases()` are all `Map<Faction, ...>` (Zerg's base costs less than Terran/
   Protoss's, e.g.) — `decide` cannot resolve the right entry without knowing the acting player's
   faction, but `engine.state.Player` deliberately has no `faction` field (deferred to M6, per
   that record's own Javadoc). Resolved without touching `Player`: a new
   `Catalog.leaders(): Map<PlayerId, Faction>`, keyed directly by `PlayerId` (reusing the existing
   id rather than minting a duplicate-shape key, the same reasoning `resourceCards` already
   follows), naming the six base-game leaders (`overmind`/`kerrigan` → Zerg, `raynor`/`mengsk` →
   Terran, `tassadar`/`aldaris` → Protoss). `decide` calls `catalog.leaders().get(player)`
   wherever a per-faction catalog entry needs resolving; `Player`'s own shape is untouched.
2. **`UNIT-BG-010`/`020` (real per-area unit limits) turned out to need catalog data that was
   never planned for M4.** The original text above says "area unit-limit enforcement... as a
   reusable query," implying real numeric enforcement — but no per-area unit-limit field exists
   anywhere in the catalog (`PlanetDef` only carries `areaCount`; connector layout and other
   per-area printed data are explicitly M6 scope per that record's own Javadoc), and inventing a
   number would violate CLAUDE.md's "do not invent numbers" rule (the same category as Decision
   1's cost-source requirement). Confirmed with the user: deferred to M6's real Galaxy/Setup,
   documented exactly like `UNIT-BG-040`/`080` rather than silently omitted. `engine.query.
   ConstructionQuery` still enforces the fully-derivable, non-numeric half of area legality (no
   *enemy* unit/base in the target area, `CORE-BG-030`) — only the specific printed capacity
   number is missing.
3. **`legalCommands` cannot enumerate every valid payment for the five new commands.** Every
   existing command's parameter space is small enough to brute-force (every `(OrderType,
   PlanetId)` pair, every one of a player's own orders); a construction command's `payment:
   Map<ResourceCardId, Integer>` is an unbounded worker-to-Resource-card assignment with no such
   small space. Resolved by offering one deterministic, non-force-mining canonical payment per
   construction candidate (`EngineImpl.canonicalPayment`: permanent resources first, then owned
   area cards, planet/area order) rather than searching the full space — documented as a
   simplification, not silently narrowed. A real client is not limited to this canonical
   payment: it composes its own choice via the same `ResourcePaymentQuery` reads and submits it
   directly to `Engine.reduce`, which `Decider.decide` validates independently of anything
   `legalCommands` ever offered — the same way a human player assigns workers at the table and
   the rules are checked after the fact. The standing "every accepted command was offered"
   property test (`EngineTest`) is scoped to exclude these five commands' `payment` field for
   exactly this reason.

Also worth noting: `BuildingDef` gained a `track: BuildingType` field (which of `Player.
buildingLevels`' three slots a building family occupies, e.g. every "Spawning Pool" `BuildingDefId`
shares one track) — a mechanical necessity to fold `Event.BuildingPurchased` at all, not a rule
decision. Assigned arbitrarily-but-consistently per family, the same "placeholder pending real
Faction Sheet data" treatment `BuildingType` itself already carries. `Frame.BuildFrame` also grew
four per-order tallies (`unitsBuilt`/`baseBuilt`/`buildingPurchased`/`modulePurchased`) — facts
with no other home, since none of `Unit`/`Base`/`Player.buildingLevels`/`moduleCounts` record
*which order* built them, needed to enforce `UNIT-BG-030`'s cumulative build limit and
`BLD-BG-120`/`150`'s at-most-one-per-order caps across however many construction commands one
Build order issues.

### M4.6 — Voluntary destruction
**Rule IDs:** `UNIT-BG-070` (implemented); `UNIT-BG-050/060` (documented as deferred, not
implemented)

Adds a destroy command over units/bases/transports (one polymorphic command or three, whichever
keeps `Decider`'s exhaustive switch cleanest), legal any time the acting player is
`ExecutionFrame.current` — independent of whether a `BuildFrame` happens to also be open, and with
no rejection tied to "mid-Build-order." No physical-component-count enforcement
(`UNIT-BG-050`/`060`) — there's no per-faction component-count catalog data yet (same category of
gap as `UNIT-BG-040`); document the deferral in code/coverage rather than building anything for
it.

**Exit criterion:** a player destroys any of their own units/bases/transports at any point during
their Execution-phase turn, whether or not a `BuildFrame` is open; coverage report shows
`UNIT-BG-070` implemented-and-tested, `UNIT-BG-050`/`060` explicitly marked deferred.

**Dependencies:** M4.2 (`ExecutionFrame.current`) only — independent of `BuildFrame`, which is why
it's last rather than folded into M4.5.

**Decision made during implementation (M4.6), asked of the user rather than guessed, per this
session's explicit "ask if anything is unclear" instruction:** three separate commands
(`Command.DestroyUnit`/`DestroyBase`/`DestroyTransport`, each with its own event) over one
polymorphic `DestroyOwnedEntity(player, Target)` with a sealed `Target`. Mirrors M4.5's own choice
to keep `BuildUnit`/`BuildTransport`/`BuildBase` as three separate commands rather than one — the
codebase only collapses two shapes into one (`PurchaseBuildingOrModule`'s `Upgrade`) when they
share a gating step and are tracked by the same pair of frame flags; destruction of the three
entity kinds shares no such frame state, so there was no analogous reason to introduce the
indirection. `Decider`'s shared `destroyPrecondition`/`currentExecutionFrame` helpers keep the
three `decide*` branches thin despite being separate cases, so the "one polymorphic command keeps
the switch cleaner" concern the plan text raised above didn't end up mattering in practice.

### M4.7 — Obstruction & forced draw
**Rule IDs:** `EXEC-BG-070`, composing with the already-implemented `EXEC-BG-080`

Restores obstruction, dropped from M4.3 in the `RevealOrder` split correction above because it
can't be modeled as a command at all: `EXEC-BG-070` says an obstructed player (no order of theirs
is top-of-stack) "draws one Event card... and play continues" with no player choice involved. As
of the `RevealOrder` split, an obstructed player has no legal command whatsoever — `RevealOrder`
requires a top-of-stack order, and nothing is revealed yet for them to `ExecuteOrder`/
`TakeEventCardOption` on. Every fixture/test since the split has deliberately avoided this state
for exactly this reason.

**Design, decided.** `docs/architecture.md §3.1` already names the exact mechanism needed, just scoped
narrowly around a different future need (deck-empty-reshuffle, `RCH-BG-080`): "`decide` grows a
private loop: compute one fact, fold it through `apply` against a local, never-externally-visible
copy of state, then check whether another fact is now implied, repeating until nothing more is
automatically implied." This is that seam's first real trigger — except the chain here runs
*across separate players' turns* (A's order returns → B is obstructed and forced-draws → C is
obstructed too → ... → eventually someone, possibly A again, has a real top-of-stack order), not
within one player's own command. Same shape, though: `decide` — never the facade, never
`Applier` — is the one that resolves it, using a local fold purely as internal bookkeeping that
`reduce` never sees.

**Where it lives.** One private helper in `Decider` — call it `resolveObstruction(GameState state,
List<Event> decided) -> List<Event>` (or `react`, matching docs/architecture.md's own name for the
seam; a naming call to make when this milestone starts) — called from exactly **one seam**: the
top of the public `decide` dispatcher, wrapping whichever branch's `DecideOutcome` came back. Not
called from inside `decidePlaceOrder`/`decideExecuteOrder`/`decideTakeEventCardOption`
individually. This is the direct answer to "the same thing has to happen regardless of which
command started it": every branch that can hand control to a new current player already ends its
own event list with either `Event.ExecutionPhaseBegan` (Planning → Execution) or
`Event.ExecutionTurnAdvanced` (every other turn conclusion) — so the dispatcher folds
`decided.events()` against a **local, scratch** copy of state (`Decider` and `Applier` share a
package, so calling `Applier.apply` here is an ordinary intra-package call, not a layering
violation), reads whichever player is now current, and checks
`ExecutionTurnQuery.isObstructed`. If true, it appends `Event.EventCardDrawn(current, topOfDeck)` +
`Event.ExecutionTurnAdvanced(next)`, folds those locally too, and repeats — cascading through any
number of consecutively-obstructed players — until landing on a player who genuinely has a
top-of-stack order (or the flow stack isn't in Execution yet at all: still Planning, no
`ExecutionFrame` exists, the check is a no-op). **Centralizing at the dispatcher, instead of
teaching each phase-ending branch to call the helper itself, is what keeps this from becoming
three (soon four, once M4.4's `PassBuildStep` closes a Build order) separate copies of the same
cascade logic** — one seam, hit by construction, not by every future branch's author remembering
to call it.

**Composing with `EXEC-BG-080` (already implemented, since M4.2).** `ExecutionTurnQuery.nextTurn`
already skips any player with zero orders left at all when computing "who's next" — silently, no
event — and that's how a finished player is bypassed on the *normal* (non-cascade) turn advance
today. But the cascade must not lean on "current always arrives via `nextTurn`" as its only
safeguard, because `nextTurn` has one fallback that breaks that assumption: "if nobody has any
orders left, returns `current` unchanged" (its own Javadoc, for the Execution-phase-end case that's
M5 scope). If every remaining order in the game is buried and nobody has one on top — or, in the
limit, if the last player standing has just finished their own last order — `nextTurn` hands back a
`current` who may themselves have zero orders. `isObstructed` must therefore be defined as **"has
at least one order remaining in `state.orders()`, and none of them is top-of-stack"** — not just
the latter half — so a finished player (`EXEC-BG-080`) reads as `false`, never vacuously `true`.
Get this wrong (define `isObstructed` as only "none of his orders are on top of a stack," which is
vacuously true for a player with zero orders) and the cascade fires a spurious `EventCardDrawn` for
someone who should simply be left alone — the exact failure mode flagged when this milestone's plan
was reviewed. With the guard in place, `isObstructed` composes correctly wherever it's
called from, not only when its caller happens to have gone through `nextTurn`'s filter first — and
the "everyone in Execution has finished all their orders" edge case degrades to the same true no-op
the non-cascade path already gives it, rather than one spurious extra draw.

**Why the local fold is load-bearing, not just tidy.** A returning order can un-obstruct someone
else: if A's returned order was on top of a shared planet stack with B's order buried underneath,
popping A's off makes B's newly top-of-stack — so `isObstructed(_, B)` must be evaluated *after*
folding A's `OrderReturned`/`ExecutionTurnAdvanced` locally, never against the pre-command state.
The same holds one level deeper: after synthesizing B's forced `EventCardDrawn`/
`ExecutionTurnAdvanced`, those must be folded locally too before checking whether C is obstructed.

**Termination is provable, not just empirically likely.** Every planet stack with any orders left
has a well-defined top order, owned by someone — that owner is, by definition, not obstructed
(`isObstructed` requires *every* order of theirs to be buried, and requires they have orders at
all). So as long as any order remains anywhere, at least one player is reachable; the cascade can
run at most `turnOrder.size()` synthesized steps before landing on that player (worst case, back to
whoever's order just returned control). If no order remains anywhere, `isObstructed` is false for
everyone (the zero-orders guard above) and the cascade halts immediately as a no-op, leaving the
M5-scoped phase-end transition untouched. Worth a dedicated property test asserting the loop always
terminates within `turnOrder.size()` steps, alongside two golden replay tests: 2+
consecutively-obstructed players resolved within one `reduce` call, and a **mixed** cascade —
one obstructed player and one player who has already executed all four orders, interleaved in
turn order — proving the finished player is bypassed with no synthesized event while the obstructed
one still gets a forced draw.

**Restores what M4.3's correction deleted as dead code.** `ExecutionTurnQuery.isObstructed`/
`hasRemainingOrders` (removed when obstruction was dropped from the `RevealOrder` split) come back,
now genuinely load-bearing. No new `Command` — obstruction was never modelable as one — and no
change to `Event.EventCardDrawn`'s already-slimmed `(player, card)` shape; it's simply invoked by
the cascade helper instead of by a `Command.TakeEventCardOption` no-order variant that no longer
exists.

**Exit criterion:** an obstructed player's turn resolves automatically (Event card drawn, turn
advances) with no command from any client; a chain of multiple consecutively-obstructed players
all resolves within one `reduce` call, including the case where the very first player of Execution
(`Event.ExecutionPhaseBegan`) is obstructed from turn one; a non-obstructed transition produces no
synthesized events at all (no regression on M4.2/M4.3's existing golden replays); a cascade mixing
an obstructed player with a player who has already executed all four orders correctly draws for the
former and silently bypasses the latter with no synthesized event (`EXEC-BG-080`, already
implemented since M4.2 — this milestone proves it composes with the new cascade rather than
reimplementing it); coverage report shows `EXEC-BG-070` implemented-and-tested again, and
`EXEC-BG-080` still covered with a test exercising it under the cascade specifically.

**Dependencies:** M4.2 (`ExecutionFrame`), the `RevealOrder` split above. Independent of
`BuildFrame`/M4.4–M4.6, but placed last since it's the riskiest, most architecture-touching piece.

**As implemented — no corrections needed, the design above shipped as planned.** `resolveObstruction`
(the plan's own suggested name, not `react`) wraps `decide`'s dispatcher at the one seam described;
`isObstructed`/`hasRemainingOrders` came back to `ExecutionTurnQuery` exactly as before, with the
zero-orders guard folded into `isObstructed` itself from the start (the plan's own worked example of
the bug to avoid). Test fixtures: a two-player single-obstruction case (`GameStateFixtures
.twoPlayerExecutionPhaseWithSingleObstruction`), a new three-player fixture pair for the
multi-player cascade and mixed-with-a-finished-player cases (`threePlayerExecutionPhase
WithConsecutiveObstruction`/`MixedWithFinishedPlayer`, introducing `GameStateFixtures.TASSADAR`),
and a round-end fixture stacking all eight of a round's orders onto one planet so the very first
player of Execution is obstructed the instant `Event.ExecutionPhaseBegan` fires
(`twoPlayerRoundStartWithFirstPlayerObstructedAtRoundEnd`). `DeciderObstructionTest` covers all four
cascade shapes plus the "no synthesized events on a non-obstructed transition" regression check;
`ExecutionTurnQueryTest` covers `isObstructed` as a pure predicate directly; `EngineTest` adds one
full-facade test folding the three-player chain all the way through `Applier` (both forced draws
filed as `EventCardLocation.DrawnUnread`, the turn cursor landing back on the sole non-obstructed
player) so the cascade is proven through the real facade, not just `Decider.decide` in isolation.

## Suggested execution order

M4.1 → M4.2 → M4.3 → M4.4 → M4.5 → M4.6 → M4.7, each run as its own solo-mode milestone
(plan/implement/test/verify/review/commit per `CLAUDE.md`'s "Running a milestone" workflow), rather
than one seven-part commit. M4.1 and M4.2 have no dependency on each other and could swap order,
but M4.1 is the more self-contained infrastructure piece and unblocks M4.5 earliest. M4.7 is last
regardless of dependency order, since it's the one sub-milestone that changes the facade's own
`reduce` contract rather than adding a `Command`/`Event`/`Frame` within the existing shape.

## Verification (applies to every sub-milestone when implemented)

Per `CLAUDE.md`'s standing conventions: `Decider.decide` unit tests per rule ID, `legalCommands`
property tests, golden replay tests, `Applier.apply` fold tests, and a serialization round-trip
test for every new state shape (`ExecutionFrame`, `BuildFrame`, `ResourceCardDef`, new
`Command`/`Event` variants). `./gradlew verify` must stay green after each sub-milestone, and the
rule-coverage dashboard (`./gradlew ruleCoverage`) must show the new rule IDs implemented and
tested, plus the explicitly deferred ones (`UNIT-BG-040`, `UNIT-BG-080`, `UNIT-BG-050`/`060`)
marked as such rather than silently absent.
