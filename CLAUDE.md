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

- **`reference/rules.md`** — every hard rule, restated concisely and **ID-tagged**
  (`PLAN-BG-040`, `BTL-BG-010`, …). ~200 atomic, individually-enforceable rules. This is the
  **completeness checklist** the whole project is measured against. Base game is captured now;
  Brood War (`-BW-`) rules interleave into the same file with explicit supersede/replace
  semantics (a struck-through `-BG-` ID points to its `-BW-` replacement; both texts are kept).
- **`architecture.md`** — *what* the engine is: the state model, the `Engine` facade, the flow
  machine, the view projector, the effect/hook system, persistence. Rule IDs are cited
  throughout and should be cited from code and tests the same way.
- **`implementation-plan.md`** — *what to build first, in what order, and why*: milestones
  M0–M13, walking-skeleton-first. **This is the roadmap — consult it to know what milestone
  we're in and what's in/out of scope for the current work.**

When a design question comes up, the answer is very likely already in one of these three. Cite
the relevant section (e.g. "`architecture.md §5`") rather than inventing a new approach.

## Current status

**M0–M3 done; M4.1/M4.2/M4.3 done (of M4's now-seven sub-milestones); M4.4–M4.7 next.** After the architecture reset (M0–M3's old implementation
deleted and redesigned into the flattened `GameState` now in `architecture.md §4`/`§5`), M0 stood
up the package skeleton, M1 filled in the whole `GameState` data model as dumb, serializable,
ID-keyed records — `Flow`/`Frame`, `Ruleset`/`Variant`, `Player`/`WorkerPool`, `Unit`/`Order`/
`Base`/`Transport`, `Planet` & the galaxy, `ResourceCard`, `EventCard`, and every entity id type —
plus the minimal `engine.catalog` stub (`CardDef`/`UnitDef`/`PlanetDef`, the `Catalog` root),
`CatalogExporter` (the generic reflection-based `Catalog` -> JSON export, §11), and a
`GameStateBuilder` test fixture that assembles a realistic two-player mid-game state from
pre-existing catalog ids.

M2 proved the interaction machine end to end on the trivial `Pass` order: skeletal sealed
`Command`/`Event`/`Rejection` hierarchies (`engine.command`, `engine.event`), the
`Decider.decide`/`Applier.apply` split (`architecture.md §3.1`) — `Decider` only ever reads
`Flow.stack()`, `Applier` owns every push/rewrite/pop of the `PlanningFrame` — and the `Engine`
facade (`EngineImpl`) composing them into `reduce`, `viewFor` (first-pass, non-redacting), and
`legalCommands` (derived by trying each candidate command through `decide` itself, so offer and
accept can never drift apart). A 2-command replay (`Pass(Kerrigan)`, `Pass(Raynor)`) folds back to
the round-start flow state, proving the stack's push-then-pop round trip.

M3 retired that scaffold `Pass` and spent the same machinery on the real Planning Phase
(`PLAN-BG-*`): `Command.PlaceOrder(player, type, planet)`, `Event.OrderPlaced`, and
`OrderPlacementQuery` (`engine.query`) for friendly-presence-or-adjacency legality
(`CORE-BG-030`/`CORE-BG-050`). One state-model gap surfaced and was resolved with the user before
implementation: `OrderType` is baked into `OrderId` (`OrderId(owner, type, index)`), mirroring
`UnitId`, rather than a separate `Order.type` field — `architecture.md §4`/`§6` were updated to
match. `PlanningFrame.pending` is the flattened `turnOrder × 4` schedule (`PLAN-BG-010`/`020`),
consumed one placement at a time; `Decider` derives each `OrderId`'s index and the placed order's
`stackIndex` (`PLAN-BG-050`/`080`) as pure functions of existing state, never a minted counter.
M3 is also the first real exercise of redaction (`architecture.md §6`): `engine.view` gained
`RedactedOrder`/`RedactedEvent`/`EventRedactor` and a rewritten `PlayerView`, hiding a face-down
order's type **uniformly for every viewer, including its own owner** — a deliberate, confirmed
reading of `PLAN-BG-060`'s "may not be looked at by any player." An 8-command replay (two players,
four clockwise cycles each) closes the Planning Phase's flow stack back to empty, proving the
round's turn-taking end to end.

A post-M3 fix closed a gap the milestone shipped with: nothing capped how many orders of one
type a player could place, so a player could place more Build orders than the two physical
tokens a Faction Sheet provides. `reference/rules.md` had no rule ID for this at all — per-faction
token counts are physical component data, explicitly out of scope for that file — so the fix
added a new rule, `PLAN-BG-015` (the general cap; the specific counts live as catalog data,
`Catalog.normalOrderTokenCounts`/`specialOrderTokenCounts`, `engine.catalog`), and finally wired
`Catalog` into `Engine`/`Decider` (`EngineImpl(Catalog)`, `Decider.decide(state, catalog,
command)`) as architecture.md §11 had already specified but M1–M3 never actually did.

A follow-up then baked special/normal into `OrderId` itself (`OrderId(owner, type, special,
index)`), the same reasoning that already bakes `type` in: a special Build token is a physically
distinct piece from a normal one, not a mutable flag on a shared one. This is model-only —
`Command.PlaceOrder` has no way to request a special order yet, so `Decider` always mints
`special = false`; real special-order placement and the R&D-module prerequisite (`SPO-BG-020`/
`SPO-BW-025`) stay M10/M12 scope, unaffected by this shape change. Redaction needed zero changes:
`RedactedOrder`/`EventRedactor` already drop the whole `OrderId` beyond `.owner()`, so `special`
is hidden for free, exactly like `type` already is.

A second follow-up asked why `Event.OrderPlaced` needed to carry a `stackIndex` at all, since
placement is always a top-of-stack append (`PLAN-BG-050`/`PLAN-BG-080`), never an insertion or
reorder — confirmed against every rule that touches stacking or top-of-stack execution
(`EXEC-BG-020/030/070/080`, `BTL-BG-020`) and against Brood War, which never reorders or inserts
mid-stack either. The answer: it shouldn't be a computed/stamped value at all. `GameState` gained
`orderStacks: Map<PlanetId, List<OrderId>>` (bottom-to-top per planet), so placing an order is a
pure append with no height computation; `Order`, `Event.OrderPlaced`, `RedactedOrder`, and
`RedactedEvent.OrderPlaced` all drop `stackIndex`, with position now implicit in list order. This
exactly mirrors the shape `PlayerView` had already independently arrived at for its own redacted
projection, so the view projector's old grouping/sorting logic collapses to a direct per-planet
map. `Order` itself was deliberately *not* deleted despite shrinking to `{id, planet}` — Brood
War's Special Order Pool (`SPO-BW-035`/`REGR-BW-105`, M10/M12) will need a second named location
for executed special orders, the same shape `EventCard`/`EventCardLocation` already solves, so
`Order` stays alive as the natural place for `planet` to generalize into `location` at that
milestone, rather than resurrecting the entity from scratch. Placing an order still stacks
exactly the same regardless (`SPO-BW-025` places special orders into the same per-planet stack as
normal ones); only what happens to a token *after* it executes is new BW scope, untouched by this
change.

`./gradlew verify` was green (52 tests) with the rule-coverage dashboard at **10/346** rule IDs
implemented and tested (`PLAN-BG-010/015/020/030/040/050/060/080`, `CORE-BG-030/050`) at the close
of M3 — the first real movement off zero, per the milestone workflow below.

**M4.2 — ExecutionFrame skeleton & bare order execution** (`EXEC-BG-010/020/030/040/080`; full
detail and rationale in `m4-build-order-plan.md`, run out of sequence relative to M4.1 since the
two sub-milestones are independent and M4.1 needs a real per-faction cost source not yet on hand)
is done. `Frame` gained `ExecutionFrame(current: PlayerId)` — a cursor-only record per
`architecture.md §5`'s already-stated intent, with "who still has orders" answered by a new pure
query (`engine.query.ExecutionTurnQuery`) over `GameState.orders`, never a stored roster. This also
closed Gap 1 the M4 planning doc flagged — `Flow.stack()` no longer goes empty once all 8
placements are done, instead of violating `GameState`'s own "root frame is always present"
invariant — though the first cut of that fix had its own bug, corrected below.
`Command.ExecuteOrder(player, order)` and `Event.OrderExecuted(order, planet)` round out the Execution Phase's turn cycle
(`EXEC-BG-010` turn order, `EXEC-BG-020` top-of-stack-only, `EXEC-BG-030` reveal-and-return);
`Decider` also gained a `Rejection.WrongPhase` check on both `PlaceOrder` and `ExecuteOrder` now
that two frame shapes coexist on the stack (`Decider.expectedPlacer`'s old hard cast to
`PlanningFrame` would otherwise throw once an `ExecutionFrame` is on top — flagged as a risk in the
M4 planning doc and fixed here). `EXEC-BG-080` ("never obstructed once all four orders are
executed") falls out of `ExecutionTurnQuery.nextTurn`'s cycle skipping any player with zero orders
left at all; `EXEC-BG-070`'s real obstruction (orders remaining but none reachable) stays M4.3
scope, deliberately unhandled here — this milestone's own fixture
(`GameStateFixtures.twoPlayerExecutionPhase`) keeps every order on its owner's own planet stack
precisely so no test scenario needs it yet. `EXEC-BG-040` ("passing is not allowed") holds by
construction: `Command` has no Pass/skip variant during Execution at all. Executing an order is
the second structurally distinct kind of event redaction, and the opposite of M3's: `EXEC-BG-030`
means executing *reveals* the order, so `RedactedEvent.OrderExecuted` exposes owner, type, and
planet in full to every viewer, unlike the face-down `RedactedEvent.OrderPlaced`.

`./gradlew verify` was green (68 tests) and the rule-coverage dashboard reported **17/346** rule
IDs implemented and tested (adding `EXEC-BG-010/020/030/040/080` and the two phase-gating rules
`Decider` needed, `RND-BG-030/040`, to M3's ten) at the initial close of M4.2.

A follow-up fix then corrected that Gap 1 fix itself: it had put the Planning→Execution judgment
call inside `Applier.applyOrderPlaced` — folding the round's last `Event.OrderPlaced` made
`Applier` itself notice `pending.isEmpty()` and push the `ExecutionFrame`, with no event actually
telling a client the phase had changed. This violates `architecture.md §3.1`'s own standard: *"an
event is both the fact that changes state and the fact a client is told... never an
implementation artifact like 'stack frame pushed'"* — `OrderPlaced`'s domain meaning is "a player
placed an order", not "Execution began". The fix: `decide` now checks whether a placement is the
round's last (the current `PlanningFrame.pending` has exactly one slot left) and, if so, emits a
new `Event.ExecutionPhaseBegan(firstPlayer)` alongside `Event.OrderPlaced` — the judgment call
`decide` is supposed to make by reading state, per §3.1 — and `Applier.applyOrderPlaced` now only
ever advances the `PlanningFrame`'s pending schedule, never pushing `ExecutionFrame` itself; a new
`applyExecutionPhaseBegan` does that one purely mechanical rewrite instead.
`RedactedEvent.ExecutionPhaseBegan`/`EventRedactor` expose it fully to every viewer, same as
`OrderExecuted` — whose turn it is to execute first is always public. Not a cascade: `decide`
computes this purely from pre-command state, independent of folding any prior event in the same
list, so `EngineImpl.reduce`'s existing "fold a `List<Event>` in order" loop already supports it
with no facade change. A second, structurally identical instance of the same anti-pattern — the
very first `Event.OrderPlaced` fold, from a genuinely empty flow stack, silently pushes the
first-ever `PlanningFrame` with no announcing event — was deliberately left unfixed: it recurs not
just once at game start (M6 Setup) but after every Regrouping Phase (M5/M6, once per round), so
it needs a real Setup/Regrouping design before inventing that event, not a guess now. Tracked in
`m4-build-order-plan.md`'s Gap 1 section for M5/M6 to pick up.

`./gradlew verify` is green (71 tests) and the rule-coverage dashboard still reports **17/346**
rule IDs implemented and tested — this fix reuses `RuleId.EXEC_BG_010` rather than adding a new
ID.

**M4.1 — Catalog cost data & the resource-payment core** (`CORE-BG-100`–`150`, `RES-BG-010`–`100`;
full detail in `m4-build-order-plan.md`) is now done, closing out in two commits. The first shipped
just the catalog-data half: real per-faction unit/worker/transport/base/building/module costs
(`Cost`, `Faction`, `WorkerDef`, `TransportDef`, `BaseDef`, `BuildingDef`/`BuildingDefId`,
`ModuleDef`/`ModuleDefId`, `UnitDef` grown to carry `faction`/`cost`/`componentCount`) — deliberately
incomplete, per its own commit message, since it cited zero `RES-BG-*`/`CORE-BG-1xx` rule IDs. This
second pass adds the rest: a new `ResourceCardDef` (`ResourceType` + printed `capacity`,
`CORE-BG-100`/`110`/`120`) and two new `Catalog` fields — `resourceCards`, keyed directly by
`engine.state.ResourceCardId.AreaResourceCardId` rather than a fresh catalog-only `*DefId` (that id
already names fixed, printed-per-copy-of-the-game identity, the same category `PlanetDef` uses, so
a duplicate-shape key would buy nothing), and `permanentResources`, a generic (not per-`Faction`)
`PVector` of two entries (`CORE-BG-150`) — since `Player` has no `faction` field yet (M6), the same
deferral category as `UNIT-BG-030`'s stub formula. `engine.query.ResourcePaymentQuery` mirrors
`OrderPlacementQuery`'s house style: `availableResourceCards` (`RES-BG-030`), `capacityOf`
(`RES-BG-110`), and `classify` — the force-mine classifier, keyed off however many workers a
player already has `working` on a card (`RES-BG-040`, since an earlier command this round may have
parked some there) plus the proposed additional workers, against the card's `Depletion`. A second
force mine — whether in the same command as the first (`RES-BG-100`) or a later one (`RES-BG-090`)
— folds identically. A new `engine.reduce.ResourcePaymentApplier` holds the event-free "pay N
resources" fold primitive — deliberately *not* a method on `Applier` itself, since `Applier`'s own
contract is one public method per `Event` case and this folds no event of its own (M4.1 adds no new
`Frame`/`Command`/`Event`, per `m4-build-order-plan.md`'s scope boundary); M4.5 will call it from
inside its own future construction-command event folds. `GameStateBuilder` gained `depleteArea` to
let tests start a fixture with an area already `PARTIALLY_DEPLETED`.

`./gradlew verify` is green (88 tests) and the rule-coverage dashboard now reports **33/346** rule
IDs implemented and tested, adding all of `CORE-BG-100`–`150` and `RES-BG-010`–`100` to M3/M4.2's
seventeen.

A follow-up fix then corrected a §3.1 violation the milestone shipped with (`m4-build-order-plan.md`'s
Gap 3): as first written, `ResourcePaymentApplier.applyResourcePayment` called
`ResourcePaymentQuery.classify` itself, per card, inside the fold — rule evaluation running on
`apply`'s side of the split, the same anti-pattern Gap 1's correction had already fixed once for
Planning→Execution. The fix didn't need to wait for M4.5's real construction command after all:
the primitive now takes a `Map<ResourceCardId, ResourcePaymentQuery.CardPayment>` — each card's
already-decided `additionalWorkers` count plus a new `LegalPaymentOutcome` (`NORMAL`/
`SINGLE_FORCE_MINE`/`DOUBLE_FORCE_MINE_FULL_DEPLETE`, deliberately no `ILLEGAL` member) — instead
of a raw worker-count map plus `Catalog`, and never calls `classify`. Baking "already legal" into
the parameter type itself (the same move `OrderId` already made for type/special) means the fold's
switch is exhaustive over exactly the three foldable outcomes with no default/defensive throw,
rather than a structurally-unreachable `ILLEGAL` case kept "just in case." Both new types live in
`engine.query.ResourcePaymentQuery`, not `engine.reduce`, preserving the package dependency
direction — M4.5's future `decide` will build a `CardPayment` per card from its own `classify` call
and hand the map to this primitive. `ResourcePaymentApplierTest`'s four apply-fold tests now
hardcode each scenario's `CardPayment` rather than relying on the primitive to classify internally,
which is a truer apply-fold test per this file's own layered-testing convention. `./gradlew verify`
stays green (88 tests, same count — no new events or rule IDs, this was a fold-primitive reshape
only); rule coverage is unchanged at 33/346. M4.5 still owns the real refusal path (`decide`
refusing a command outright when a card classifies `ILLEGAL`) and the event that will carry the
per-card outcome map — neither exists until a real construction command does.

**M4.3 — Event-card option & obstruction** (`EXEC-BG-050/060/070`; full detail in
`m4-build-order-plan.md`) is done. `Command.TakeEventCardOption(player, order: Optional<OrderId>)`
is the voluntary alternative to `ExecuteOrder`: `order` names the specific top-of-stack order being
forfeited instead of executed (`EXEC-BG-050`) — its token still returns to the play area exactly
like execution does (removed from `orders`, popped off its planet's stack), since otherwise that
order would block the round from ever closing, but its type is never revealed to any viewer, unlike
a real execution. `order` is empty exactly for `EXEC-BG-070`'s obstructed, involuntary form —
`engine.query.ExecutionTurnQuery` gained `isObstructed` (a player has orders left but none
top-of-stack); `decide` refuses a present-but-buried order the same way `ExecuteOrder` does
(`Rejection.OrderNotExecutable`) and refuses an absent order when the player isn't actually
obstructed (`Rejection.NotObstructed`, new). `Event.EventCardDrawn(player, card, returnedOrder,
next)` is a **deterministic pop** off `GameState.eventDeck` (Decision 4: the deck isn't shuffled
until M6's Setup, so this revises M4's original "first RNG draw" framing), filing `card` into
`EventCardLocation.DrawnUnread(player)` (already modeled since M1, reused rather than reinvented).
`EngineImpl.legalCommands` tries every one of a player's orders as the voluntary form plus the
no-order form unconditionally — the same "offer everything, let `decide` filter" house style as
`legalPlaceOrders`/`legalExecuteOrders` — so an obstructed player is naturally offered only the
no-order draw, and a player with a reachable order is offered *both* `ExecuteOrder` and the
voluntary draw for it (`EXEC-BG-040`'s "passing is not allowed" still holds: neither is a no-op).

This milestone also closed a gap M4.2 shipped with and left deliberately deferred
(m4-build-order-plan.md's Gap-1 sibling): `Applier.applyOrderExecuted` called
`ExecutionTurnQuery.nextTurn` — a `EXEC-BG-010`/`080` rule evaluation — directly inside the fold,
the same §3.1 anti-pattern Gap 1 and Gap 3 had already been fixed for elsewhere. Rather than
compounding the same violation into the new `EventCardDrawn` fold, `ExecutionTurnQuery.nextTurn`
gained a `removing: Optional<OrderId>` parameter so `decide` can compute "who's next" against the
*pre-fold* state (treating the order this command is about to remove as already gone — a pure
read, no mutation needed) and stamp the result on the event as a new `next: PlayerId` field, on
both `Event.OrderExecuted` and `Event.EventCardDrawn`. `Applier` now only ever installs `next`
verbatim (`withExecutionFrameCurrent`), never recomputing it — proven by apply-fold tests that
deliberately supply a `next` value `decide` would never actually produce, confirming `Applier`
performs no independent computation. `RedactedEvent.OrderExecuted`/`RedactedEvent.EventCardDrawn`
now expose `next` too, since whose turn is next is always public (`EXEC-BG-010`), the same
precedent `ExecutionPhaseBegan` already set. `RedactedEvent.EventCardDrawn` otherwise stays
opaque — the drawn card's identity and whether an order was forfeited to draw it are hidden from
every viewer, including the drawer, the second structurally distinct kind of hidden information
after the face-down `OrderPlaced`.

`PlayerView` also redacts `DrawnUnread` Event cards now, closing the gap its own M3 javadoc had
flagged ("out of scope until the milestone that actually needs to hide them"): a new
`drawnEventCardCounts: PMap<PlayerId, Integer>` field replaces raw card identity with a per-holder
count, uniformly for every viewer including the holder — the same "hidden from its own owner too"
treatment `RedactedOrder` established for face-down orders. `GameState.eventDeck`'s remaining
composition/order stays exposed verbatim in `PlayerView`, a deliberate scope line: no `EXEC-BG-*`
rule cites deck-order secrecy, only the drawn card itself (`EXEC-BG-060`).

`./gradlew verify` is green (103 tests) and the rule-coverage dashboard now reports **36/346** rule
IDs implemented and tested, adding `EXEC-BG-050/060/070` to M3/M4.1/M4.2's thirty-three.

A follow-up then corrected a conflation M4.2/M4.3 shipped with, caught before any `BuildFrame`
code exists: `EXEC-BG-030` describes three distinct facts — a top-of-stack order is **revealed**
(its type becomes known), **executed** (the type-specific ability resolves), and **returns to the
play area** (removed from `orders`/`orderStacks`, handing the turn to the next player) — that
`Event.OrderExecuted`/`Event.EventCardDrawn` collapsed into one atomic event per command. Harmless
while "execute" was a no-op stub, but M4.4's own planning doc already says `Frame.BuildFrame` is
"pushed by `Event.OrderExecuted`" — the same event that, as shipped, also removed the order and
advanced `Frame.ExecutionFrame.current` in the same fold. Left as-is, the instant a Build order is
revealed, `ExecutionFrame.current` would already point at the next player while the revealing
player's `BuildFrame` sat open with unresolved sub-steps, letting two players' turns interleave —
exactly what `EXEC-BG-010`/`030` don't permit. The fix: `Event.OrderExecuted` is retired in favor
of three events — `Event.OrderRevealed(order, planet)`, `Event.OrderReturned(order, planet)`, and
`Event.ExecutionTurnAdvanced(next)` — and `Event.EventCardDrawn` slims to `(player, card)`. Today,
with no order type carrying real execution content yet, `decideExecuteOrder` still emits all three
in one command (`[OrderRevealed, OrderReturned, ExecutionTurnAdvanced]`); `decideTakeEventCardOption`
emits `[EventCardDrawn, ExecutionTurnAdvanced]` for the obstructed form and `[OrderRevealed,
EventCardDrawn, OrderReturned, ExecutionTurnAdvanced]` for the voluntary form — a
behavior-preserving shape change, not new game logic. `EventCardDrawn` is one shared event type
reused identically for both the obstructed (`EXEC-BG-070`) and voluntary (`EXEC-BG-050`) draws,
directly fulfilling this file's own "Event granularity" convention below (the `next` field
duplication between the old `OrderExecuted`/`EventCardDrawn` was exactly the evidence that
convention already named). A resolved side question: a voluntarily-discarded order's type is now
public too — `OrderRevealed` fires uniformly whether an order goes on to be genuinely executed or
discarded for a card, matching `EXEC-BG-050`'s literal wording ("Instead of executing a *revealed*
order's ability..."), rather than staying opaque forever as the original `EventCardDrawn` had it.
`Applier` gains `applyOrderRevealed` (inert today — the explicit seam for a future conditional
`BuildFrame` push once that exists), `applyOrderReturned`/`applyExecutionTurnAdvanced` (both reuse
the pre-existing `removeOrderToken`/`withExecutionFrameCurrent` helpers verbatim), and a shrunk
`applyEventCardDrawn`. No `RuleId` was added, removed, or renumbered — every existing
`EXEC-BG-*`/`RND-BG-*` citation is reused, just from different call sites.

`./gradlew verify` is green (105 tests) and the rule-coverage dashboard is unchanged at **36/346**
rule IDs implemented and tested — this was a pure event-shape correction, not new rule coverage.

A further follow-up then corrected the *commands*, not just the events: the event-split fix above
still let `decideExecuteOrder`/`decideTakeEventCardOption` emit reveal bundled atomically with
return-and-advance in one command, which would have silently broken M4.4's own plan — the instant
a Build order is revealed and its `BuildFrame` pushed, that same command would already return the
order and advance the turn, closing the frame before it could ever hold open across
`PassBuildStep`/construction commands. `reference/rules.md` itself already treats reveal as a
distinct prior step (`EXEC-BG-050`: "instead of executing a *revealed* order's ability..."). The
fix: `Command.RevealOrder(player, order)` is now the mandatory first command each Execution-Phase
turn, legal only when nothing is already revealed for the player and only for their own
top-of-stack order; it emits just `Event.OrderRevealed`. `Command.ExecuteOrder`/
`Command.TakeEventCardOption` no longer reveal at all — both are legal only when their named
`order` is exactly the one already revealed, refused with a new `Rejection.OrderNotRevealed`
otherwise, and now emit only the return-and-advance (plus the draw, for the Event-card option).
`Frame.ExecutionFrame` grew a `revealed: Optional<OrderId>` field as the gate `Applier` installs
on `OrderRevealed` and clears on `ExecutionTurnAdvanced`; since `java.util.Optional` isn't
`Serializable`, `ExecutionFrame` picked up the same serialization-proxy pattern `Planet`/
`ResourceCard` already use rather than weakening the field's type.

Obstruction (`EXEC-BG-070`) was dropped in the same pass, not just disabled: `Rejection.
NotObstructed`, `ExecutionTurnQuery.isObstructed`/`hasRemainingOrders`, `TakeEventCardOption`'s
`Optional<OrderId>` no-order form, `EngineImpl.legalTakeEventCardOptions`'s unconditional no-order
probe, the obstructed test fixture, and every test exercising any of it are all removed rather
than patched. The reason: once `RevealOrder` is required first, an obstructed player (no order of
theirs top-of-stack) has no legal command at all — modeling "the engine acts on its own, no
command involved" properly needs `reduce`/`decide`/`apply` to permit some form of engine-driven,
command-less looping (potentially cascading across several obstructed players in a row), a real
facade/architecture change that doesn't belong bolted onto a command-shape fix. This is tracked as
a new sub-milestone, `M4.7 — Obstruction & forced draw` (`m4-build-order-plan.md`), appended after
the already-planned M4.4–M4.6, rather than guessed at here.

`./gradlew verify` is green (108 tests) and the rule-coverage dashboard now reports **35/346** rule
IDs implemented and tested — a deliberate regression from 36 (`EXEC-BG-070` stays defined in
`reference/rules.md`, just unimplemented again until M4.7 lands), not new coverage.

## Tech stack (decided)

- **Java 21+** — the design leans hard on `record` types (dumb immutable entities),
  `sealed interface` + pattern-matching `switch` (exhaustive handling of every `Command` /
  `Event` / `Frame`), so these are non-negotiable. See `architecture.md §2`.
- **Gradle with the Kotlin DSL** (`build.gradle.kts`).
- **JUnit 5** for tests.
- **PCollections** for the normalized state maps — *persistent* (structure-sharing immutable)
  collections, so consecutive game states share structure instead of deep-copying on every
  micro-step of combat. This is a deliberate choice over Vavr: the engine models
  optionality/errors with its own sealed types (the typed `Rejection` hierarchy), so Vavr's
  functional wrappers would be redundant; PCollections does just the one job the design needs.

## Non-negotiable properties

Every change must preserve these (from `architecture.md §1`):

- **Deterministic** — `reduce` is a pure function; no I/O, never mutates its input. All
  randomness flows through a **seeded `Rng` carried in state**, never `Math.random()` or
  ambient randomness.
- **Serializable** — state is normalized, ID-keyed records; **all cross-entity relationships
  are IDs**, never object references. No entity holds a pointer to another entity.
- **Replayable** — the command log re-folds through the reducer to regenerate state.
- **Per-player visibility** — hidden info is stripped on the way out by the view projector, not
  handled in the reducer. The reducer always operates on full state.
- **All domain logic lives in `decide`; `apply` is a mechanical fold.** `decide` is the only
  place a rule is evaluated, and it must emit events expressive enough that a client can update
  its UI from the event alone, without recomputing any game logic itself. `apply`/`Applier` may
  only install what an event already carries — no query call that evaluates a rule (classifies
  an outcome, computes "who's next", judges whether a threshold was crossed) may live inside
  `apply`. If `apply` needs a fact like that, `decide` computes it first and puts it on the
  event. See `architecture.md §3.1`.

**This list is absolute.** None of these five may be relaxed, worked around, or quietly
narrowed "just for this milestone" — not by inventing an exception, not because a shortcut is
more convenient, not even if existing code already violates one (flag the violation instead of
matching it). The only way any of these is ever set aside is if the user explicitly asks to
relax this specific property, in this specific instance, after being told what breaks. Silence,
an ambiguous request, or "the user probably wants this to ship faster" is never consent. If you
are about to write code that would violate one of these, stop and ask first.

## Conventions (uphold on every milestone)

These are the standing rules from `implementation-plan.md §2`:

- **Rule-ID traceability.** Every reducer branch, rule predicate, and effect handler cites the
  rule ID(s) it implements; every test is tagged with the ID(s) it exercises. The mechanism is
  a **generated/checked `RuleId` enum** (one constant per ID in `reference/rules.md`), and IDs
  are **cited by passing those typed constants around in code** — into typed `Rejection`s
  (e.g. `new NoFriendlyPresence(RuleId.PLAN_BG_040)`, as in `architecture.md §3`), into handler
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
  (`architecture.md §3.1`).
- **Serialization is proven continuously.** Every new state shape gets a round-trip
  (serialize → deserialize → equals) test in the same milestone that introduces it.
- **BG/BW as config from day one.** Even while only the base game is implemented, handlers gate
  on `Ruleset` (see `architecture.md §8`) rather than hard-coding base-game assumptions, so the
  Brood War milestone (M12) is a data/flag merge, not a rewrite.
- **`legalCommands` is a testing instrument, not an afterthought.** Implement it alongside each
  phase; it powers the property tests above and makes bots/UI free later.
- **Event granularity: split only on evidence, not speculation.** Before bundling several facts
  into one `Event` record (or leaving them bundled), check whether `reference/rules.md` already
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

Java sources live under `gameServer/` (per `architecture.md §10`):

```
gameServer/
  engine/
    state/         records: GameState, Flow, Rng, Ruleset, Player, Unit, Order, Base, Transport,
                   Planet, NavigationRoute, ResourceCard, EventCard, CardId, entity ids
    catalog/       static, non-serialized per-faction/unit/card/planet/technology definitions
                   (CardDef, UnitDef, PlanetDef, ...) aggregated in one Catalog root record,
                   referenced by id from state; CatalogExporter (Catalog -> JSON for clients)
                   lives here too — architecture.md §11
    command/       sealed Command hierarchy + typed Rejection
    event/         sealed Event hierarchy (the deltas)
    reduce/        Decider (decide: rule evaluation -> events|rejection) + Applier (apply: the
                   deterministic event fold -> state) + per-phase/step/frame handlers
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

Gradle (Kotlin DSL) with the committed wrapper. Java main sources live under `gameServer/`
(that directory is the source root); tests live under `gameServerTest/`.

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
enum with one constant per ID in `reference/rules.md`; `RuleIdRegistryTest` fails the build if
the enum and the reference file ever drift. Cite rules from code and tests with the typed
constants (e.g. `RuleId.CORE_BG_010`) — the coverage report counts those `RuleId.<CONST>`
citations to report what is implemented and tested. If you add or renumber a rule in
`reference/rules.md`, regenerate `RuleId.java` via `engine.rules.RuleIdSourceGenerator`
(its `main` in `gameServerTest/`).

## Working style

- **Commit directly to `main`** — no feature branches for this project.
- Follow the milestone order in `implementation-plan.md`. Don't skip ahead to the interesting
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

1. **Plan.** Read the milestone's section in `implementation-plan.md`, the rule IDs it covers in
   `reference/rules.md`, and the relevant `architecture.md` sections. Restate the goal, the rules
   in scope, and the exit criterion before writing code. Don't re-derive the design — cite it.
2. **Implement.** Write the code, citing rule IDs (`RuleId.<CONST>`) per the traceability
   convention, keeping purity discipline and the package dependency direction (`architecture.md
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
   milestone's section in `implementation-plan.md` plus the rule IDs it covers in
   `reference/rules.md` and the relevant `architecture.md` sections; restate the goal, the rules
   in scope, and the exit criterion; then decompose into scoped subtasks with explicit
   dependencies and file ownership (which subtasks can run in parallel because they touch
   disjoint files, which must be sequenced because they share one). Don't re-derive the design —
   cite it. De-risk any infra-shaped or cross-cutting unknown yourself before the graph is handed
   off (a new shared type, a build/toolchain change, a tricky parse) — a wrong guess there would
   mislead every downstream worker.

3. **Context Builder** (you, or an `Explore`/`general-purpose` subagent per task)
   For each task node, prepares the minimal, self-contained brief its Coding Worker needs: the
   layout facts (sources under `gameServer/`, tests under `gameServerTest/`), the exact files to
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
   direction (`reduce → rules/query/effect`, etc., per `architecture.md §10`) still holds, and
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
  message citing the relevant `architecture.md`/rule references, with the standard
  `Co-Authored-By` trailer. Keep the working tree clean.
- **End with a detailed report** of what changed, how it was verified, any corrections made
  during the Integrator/Verifier passes, and what the next milestone is.
- **Uphold the standing conventions** (rule-ID traceability, purity discipline, layered tests,
  continuous serialization round-trips, BG/BW gating, `legalCommands` per phase) and keep the
  rule-coverage dashboard (`./gradlew ruleCoverage`) as the objective progress metric.
