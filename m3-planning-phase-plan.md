# M3 — The Planning Phase

## Context

M2 proved the interaction machine end to end on a trivial `Pass` order. M3 is the first
**real gameplay**: two players place four face-down orders each in clockwise cycles
(`PLAN-BG-*`). It is the first exercise of hidden information, turn *cycling* (not just
one-turn-per-player), the `query` package, `legalCommands` for a real move, and the view
projector earning its keep. Per its own javadoc, the M2 skeleton (`Pass` / `TurnPassed` /
`AwaitTurnAction`) is **superseded here**, not extended.

All load-bearing design decisions were settled in discussion:

1. **Flat `PhaseFrame`, no new frame type.** Seed `pending` with the 8-turn sequence
   `[p1,p2,p1,p2,p1,p2,p1,p2]`; the existing `pending.minus(player)` (removes first
   occurrence) cycles it correctly. No `PlanningFrame`.
2. **`OrderPlaced` *is* the turn action** — one event per placement, no separate turn-cycling
   event. `TurnPassed` is removed.
3. **Deterministic IDs via a monotonic counter carried in state** — a new `long nextOrderSeq`
   on `GameState`; `decide` reads it to mint the `OrderId`, `apply` bumps it. (First instance
   of a convention that recurs for every future created entity.)
4. **Event redaction is in scope now** (not just state redaction) — clients consume redacted
   events, not state — via **(B) distinct redacted view types** in `engine.view` (not
   Optional-nulled canonical records). The canonical `Order` / `OrderPlaced` stay full and
   non-null; the `view` package maps them to redacted shapes. Chosen over Optionals because
   `architecture.md §6` promises redactions that are *structurally* different (e.g. "opponents'
   hands as counts"), which nulling a field can't express — establish the pattern now while the
   only secret is order faces.
5. **Base order types only** (`BUILD`/`MOBILIZE`/`RESEARCH`). Special-order R&D gating
   (`PLAN-BG-070`) is out of scope; `SPECIAL_*` placements are rejected pending M4.

Rules in scope: `PLAN-BG-010` (four each), `-020` (clockwise cycles), `-030`/`-060` (face-down
secrecy), `-040` (placement legality), `-050`/`-080` (stacking). All `RuleId` constants already
exist (generated from `rules.md`) — no regeneration.

Exit criterion (`implementation-plan.md §3`): two players place all eight orders in correct turn
order; `viewFor(playerA)` hides player B's faces but shows the stack shape; illegal placements
are rejected with `PLAN-BG-040`.

One consequence of decisions #1/#2: after the 8th order, `PhaseAdvanced(PLANNING→EXECUTION)`
fires and the machine **parks at the Execution boundary** — no `TurnFrame`, nothing to service
it. That is M3's honest stopping point; Execution's turn structure is M4.

## New / changed vocabulary

```
Command      PlaceOrder(PlayerId player, PlanetId planet, OrderType type)     // replaces Pass
Event        OrderPlaced(OrderId id, PlayerId owner, PlanetId planet,          // replaces TurnPassed
                         OrderType type, int stackPosition)
             PhaseAdvanced(...)                                                // reused as-is
InputRequest AwaitOrderPlacement(PlayerId player)                             // replaces AwaitTurnAction
Rejection    NoFriendlyPresence(RuleId rule)   // PLAN-BG-040, matches architecture.md §3 example
```

`owner` + `planet` + `stackPosition` are the public "back" of the token; `type` is the private
face.

## Work items

### 1. State: the ID counter (`engine.state`)
- Add `long nextOrderSeq` to **`GameState.java`** (with null/`>=0` guards). Threads through the
  builder and every `new GameState(...)` call site (`Applier` has three).
- **`GameStateBuilder`**: default `nextOrderSeq` (e.g. `1`), a setter, and re-seed
  `twoPlayerPlanningStart()` — give it real entities (planets/areas/units/bases/routes so
  `PLAN-BG-040` is exercisable) and the flat 8-turn `PhaseFrame` + `TurnFrame(p1)` +
  `AwaitOrderPlacement(p1)`. Reuse the `twoPlayerMidGame()` topology (Char/Aiur + route) as the
  basis.
- Serialization round-trip for the new `GameState` shape (`StateShapeSerializationTest` /
  `GameStateSerializationTest`).

### 2. Vocabulary types (`engine.command`, `engine.event`, `engine.state`)
- **`Command.java`**: `permits Command.PlaceOrder`; remove `Pass`.
- **`Event.java`**: `permits Event.OrderPlaced, Event.PhaseAdvanced`; remove `TurnPassed`.
- **`InputRequest.java`**: `permits AwaitOrderPlacement`; remove `AwaitTurnAction`.
- **`Rejection.java`**: add `NoFriendlyPresence(RuleId)`; decide whether `SPECIAL_*` rejects via
  a new typed reason or the existing `UnexpectedCommand`.
- Serialization round-trips for each new shape.

### 3. Query: placement legality (`engine.query`) — first real content
- New `OrderPlacement` (or `Presence`) helper, pure reads on `state`, citing `PLAN-BG-040`:
  - `hasPresence(state, player, planet)` — any owned `Unit` **or** `Base` whose area's
    `planet()` equals the target (units/bases are area-keyed; `Area` carries its `planet`).
  - `isAdjacent(state, a, b)` — a `Route` connects them.
  - `canPlaceOrder(state, player, planet)` = presence on the planet **or** on any adjacent
    planet.

### 4. Reducer (`engine.reduce`)
- **`Decider`**: replace the `Pass` branch. `decideTurn` for `PlaceOrder`:
  `player == turn.player()` (else `NotActivePlayer`, `RND-BG-030`); base type (else reject,
  scope note above); `query.canPlaceOrder` (else `NoFriendlyPresence`, `PLAN-BG-040`). Emit
  `OrderPlaced(mint id from nextOrderSeq, owner, planet, type, stackPosition = current stack
  size)`; if this empties `pending`, also emit `PhaseAdvanced(PLANNING, nextPhase)` — mirrors
  the M2 two-event pattern.
- **`Applier`**: replace `applyTurnPassed` with `applyOrderPlaced` — (a) entities: add the
  `Order`, append its id on top of the planet's `OrderStack` (create if absent, `PLAN-BG-050`),
  bump `nextOrderSeq`; (b) flow: pop `TurnFrame`, `pending.minus(player)`, push next
  `PhaseFrame`+`TurnFrame`+`AwaitOrderPlacement`, or leave the stack for the paired
  `PhaseAdvanced`. Make `applyPhaseAdvanced` **phase-aware**: entering a non-Planning phase
  (M3's only case, PLANNING→EXECUTION) **parks** — push the new `PhaseFrame`, no `TurnFrame`, no
  open request (documented M3 stopping point; Execution turn structure is M4).
- **`LegalCommands`**: for the active player, offer `PlaceOrder(player, planet, type)` for every
  planet where `canPlaceOrder` holds × the 3 base types.

### 5. View projector — (B) redacted types (`engine.view`)
- **`OrderView(OrderId id, PlayerId owner, PlanetId planet, int stackPosition,
  Optional<OrderType> face)`** — `face` present iff `viewer == owner` (`PLAN-BG-030/060`).
- **`PlayerView`**: stop wrapping a raw `GameState`. Expose the public entities directly (all
  public in M3: planets/areas/units/bases/routes/players/orderStacks/flow/…) plus a redacted
  `PMap<OrderId, OrderView>` in place of the raw `orders` map. Do **not** surface the
  not-yet-relevant hidden collections (hands/decks/drawnEventCards) — they get count-projections
  when M4/M6 make them real.
- **Event redaction**: sealed `EventView` (`OrderPlacedView` with `Optional<OrderType> face`;
  `PhaseAdvancedView` fully public). `ViewProjector.redact(Event, viewer)` — `OrderPlaced` face
  present iff `viewer == owner`; needs only the event (it carries `owner`), no state context.
- **`Engine` facade**: keep `viewFor`; add event redaction (e.g.
  `EventView redact(Event, PlayerId)` / a list variant). `reduce` still returns **full**
  canonical events (log/applier truth); redaction is a separate on-the-way-out step.

### 6. Tests (`gameServerTest`) — the four layers
- **Unit / `decide` per rule ID**: legal placement on a presence planet and an adjacent planet
  (`PLAN-BG-040`); rejection off-presence with `PLAN-BG-040`; wrong-player (`RND-BG-030`);
  stacking puts the new order on top (`PLAN-BG-050/080`); 8th placement emits `PhaseAdvanced`.
- **`legalCommands` property test** (rewrite the M2 one): every offered `PlaceOrder` is
  accepted, every accepted was offered; "serializable-and-reloadable after every command" across
  a full 8-placement game.
- **Golden replay** (rewrite): fold 8 `PlaceOrder` commands to a known final state — exact event
  stream, both stacks correct, parked at the Execution boundary.
- **`apply`-fold tests** (rewrite `ApplierTest`): given a state + `OrderPlaced`, the exact next
  state (order added, stack appended, counter bumped, flow advanced), independent of `decide`.
- **View tests**: `viewFor(A)` shows A's own faces, hides B's, exposes stack shape (owner +
  position) for both; `redact(OrderPlaced, A)` reveals A's face, redacts B's.
- **Serialization**: round-trip every new shape (items 1, 2 above).
- Remove/replace the M2 `Pass`/`TurnPassed` tests they supersede.

## Suggested order

- Item 1 (`GameState` shape + builder) first — everything else compiles against it.
- Items 2 (vocabulary) and 3 (query) touch disjoint packages — do them in either order.
- Item 4 (reducer) needs 2+3; item 5 (view) needs 2 — do these after those land; both touch the
  `Engine` facade, so reconcile that once both are done.
- Item 6 (tests) last, once everything above compiles.
- Commit directly to `main` in logically-scoped commits citing the `PLAN-BG-*` IDs and
  `architecture.md §3.1/§5/§6`.

## Verification

- `./gradlew verify` green (run clean, don't rely on a stale/partial cache).
- `./gradlew ruleCoverage` now lights up `PLAN-BG-010/020/030/040/050/060/080` (implemented +
  tested) on top of M2's `RND-BG-020/030` — the objective progress metric.
- Manually exercise a failure path: an off-presence `PlaceOrder` must actually return
  `Rejected(NoFriendlyPresence(PLAN_BG_040))`, and a redacted `viewFor`/`redact` must actually
  hide the opponent's face (a test that should fail if redaction is a passthrough does fail).
