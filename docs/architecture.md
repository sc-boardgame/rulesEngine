# StarCraft: The Board Game — Rules Engine Architecture

This document describes the architecture of the standalone rules engine for a digital
implementation of *StarCraft: The Board Game* (base game) plus its *Brood War* expansion.

Scope for now is **the rules engine only**. It is a self-contained, deterministic core with
no networking, no persistence backend, and no UI. It will later be wrapped by a server, so
every decision here is made with "this is the authoritative core of a multiplayer server" in
mind — but none of that infrastructure is built yet.

The complete, ID-tagged rules it must enforce live in [`docs/rules.md`](docs/rules.md).
Rule IDs (e.g. `MOB-BG-090`, `BTL-BG-010`) are referenced throughout this document and should
be referenced from the code and tests as well (see [§9](#9-rule-id-traceability)).

---

## 1. Design goals & the shape of the problem

The engine models the board game as a **deterministic state machine with normalized state and
pure transition logic**:

- State is dumb, serializable data.
- Rules are pure functions over state.
- Every input is a command that produces a state transition plus a stream of events.
- All relationships are ID-based; there is no object graph with behavior.

That spine is correct and is kept. But three realities of *this* game shape everything and must
be first-class in the design, not bolted on:

1. **Resolutions are long, interactive, and multi-actor.** A single Mobilize order can start a
   battle — a nine-step sequence (`BTL-BG-010`) with decisions interleaved from *both* attacker
   and defender (arrange skirmishes, assign supporting units, place combat cards face-down,
   reveal, resolve splash, resolve retreats). One command is **not** one atomic transition.
2. **Hidden information and randomness are everywhere.** Orders are placed face-down
   (`PLAN-BG-030`), combat cards are played face-down (`CBT-BG-120`), Event cards are drawn
   unseen (`EXEC-BG-060`), decks are shuffled (`SET-BG-100`). The engine holds private per-player
   state and must be able to produce a **redacted view** for each player, yet remain replayable.
3. **Cards and keywords rewrite the rules.** Cloaking, Detector, Splash, Assist, Mind Control,
   Sacrifice, Collateral Damage, reinforcement icon-matching, "vs.", timing cards, modules, guard
   tokens (`KEY-*`, `MOD-*`, `DEF-*`, `SPO-*`). Hard structural rules stay as pure functions, but
   variable card behavior needs a composable **effect system**, not one monster method.

Everything below serves those three realities on top of the normalized-state spine.

### Non-negotiable properties

| Property | Why | How it's achieved |
|----------|-----|-------------------|
| **Deterministic** | Replay, debugging, testing, server authority | Pure reducer; randomness flows through a seeded RNG held in state |
| **Serializable** | Save/load, network sync, snapshots | Normalized, ID-referenced records; no object references between entities |
| **Replayable** | Reconnection, spectating, "how did we get here" | Command log is re-foldable through the reducer (see [§7](#7-persistence--the-command-log)) |
| **Per-player visibility** | Hidden info in a multiplayer server | View projector redacts state per player (see [§6](#6-hidden-information--the-view-projector)) |
| **Extensible for cards** | ~200 rules, doubling with Brood War | Effect/hook system + ruleset config flags |
| **Traceable to rules** | ~200 tagged rules, a live completeness checklist | Handlers/rules/tests reference rule IDs |

---

## 2. Language & platform

**Java.** The design leans on three language features:

- **`record` types for every entity.** Entities are immutable dumb data — exactly the
  "entities contain data only" principle. Records give value semantics, free
  `equals`/`hashCode`, and clean serialization boundaries. No entity has behavior beyond trivial
  derived accessors.
- **`sealed interface` + pattern-matching `switch` for `Command`, `Event`, and flow-stack
  `Frame` types.** The compiler enforces **exhaustive** handling of every order type, every
  battle step, every event kind. For a rules engine this is the single biggest correctness
  lever the language offers: adding a new order type won't compile until every switch handles
  it.
- **Persistent collections (Vavr or PCollections)** for the normalized maps, so consecutive
  states share structure instead of deep-copying on every micro-step of combat.

Records + sealed types together give an ADT-style model: state is product types (records),
commands/events/frames are sum types (sealed), and reducers are exhaustive matches over them.

---

## 3. The core contract

The entire engine is reachable through one facade with three operations:

```java
public interface Engine {
    // Apply one command. Pure: no I/O, no mutation of the input.
    ReduceResult reduce(GameState state, Command command);

    // Redacted snapshot of the state for one player (hidden info removed). Scoped to
    // bootstrap/reconnect — see §6, not the steady-state client channel.
    PlayerView viewFor(GameState state, PlayerId player);

    // What this player may legally do right now (drives UI, bots, validation, tests).
    List<Command> legalCommands(GameState state, PlayerId player);
}

public record ReduceResult(
    GameState state,    // the next state
    List<Event> events  // typed deltas describing what happened
) {}
```

Two things distinguish this from the naïve `(state, command) → newState`:

- **`events`** — typed deltas describing *what happened* ("unit moved A→B", "combat card
  revealed", "base destroyed"). Clients animate events; they cannot reconstruct intent by
  diffing two normalized states (a move is indistinguishable from destroy-then-create in a
  diff). `reduce` **always** emits events, regardless of how state is persisted.
- **`legalCommands`** — first-class legal-move generation. Needed for validation anyway; also
  drives the UI, enables bots, and makes property-based testing tractable.

`ReduceResult` deliberately carries no `requests`/`InputRequest` list. The engine may still be
mid-resolution after a command — a battle mid-skirmish, a Build order mid-substep — but "what's
legal next" is never accumulated into `reduce`'s return value. It's always derivable on demand by
reading `state.flow().stack()` directly: `decide` and `legalCommands` both already have full read
access to it, so a stored "awaiting X" marker would just be a second copy of a fact those
predicates already compute (`reference/stateModel.md`, "Flow"). Clients never consult `stack` at
all — the only channel to a client is the events `reduce` emits plus whatever `legalCommands`
returns for the player currently asking, so there was never a legitimate consumer on that side
either that a translation type would serve. Whose turn it is and what phase it is are likewise
read off `stack`'s head/root, never stored as separate `activePlayer`/`phase` fields — see §4.

Validation lives at the boundary: a `Command` is accepted only if it appears in
`legalCommands(state, player)` — the exact predicates `decide` itself evaluates, so the two can
never drift apart. Rejections are **typed**, never bare booleans:

```java
public sealed interface Rejection {
    record IllegalPhase(...)        implements Rejection {}
    record NoFriendlyPresence(RuleId rule) implements Rejection {}  // e.g. PLAN-BG-040
    record UnitLimitExceeded(AreaId area, RuleId rule) implements Rejection {} // UNIT-BG-010
    // ...
}
```

A client needs to know *why* a move was refused, and the rule ID that governs it.

### 3.1 Internally: `decide` and `apply`

`Engine.reduce` is a public one-operation facade, but internally it is the composition of two
pure functions with sharply different jobs:

```java
// Rule evaluation. Reads state, never produces it. Every rule predicate, every RuleId-carrying
// Rejection, all randomness (via the in-state Rng) lives here. `catalog` is the one fixed,
// non-serialized dependency `decide` resolves catalog-bound facts against (e.g. PLAN-BG-015's
// per-type order-token supply) — the same instance `Engine` was constructed with (§11).
DecideOutcome decide(GameState state, Catalog catalog, Command command);
sealed interface DecideOutcome {
    record Decided(List<Event> events)  implements DecideOutcome {}
    record Refused(Rejection rejection) implements DecideOutcome {}
}

// Deterministic fold. No rule evaluation, no I/O, no randomness of its own — it only ever
// installs what an event already carries.
GameState apply(GameState state, Event event);
```

`reduce` is then just: `decide` the command; if refused, return the rejection; otherwise fold the
returned events through `apply` in order to get the next state. There is nothing further to
report — no `requests` field to populate — because §3 already established that "what's legal
next" is never part of `reduce`'s output; it's a separate, on-demand `legalCommands` call.

The split exists because **an event is both the fact that changes state and the fact a client
is told** (see [§6](#6-hidden-information--the-view-projector)). Keeping `decide` from ever
touching state directly forces every event to be a genuine, self-sufficient domain fact — "turn
passed", "phase advanced", "battle concluded" — never an implementation artifact like "stack
frame pushed". `apply` in turn is small and mechanical almost by construction: there are far
fewer distinct event shapes than there are rule IDs, so it stays a thin, exhaustively-tested fold
rather than growing alongside the ~200-rule completeness checklist the way `decide`'s handlers
do.

**This is non-negotiable** (`CLAUDE.md`'s "Non-negotiable properties" lists it alongside
determinism/serializability/replayability/redaction): no query call that evaluates a rule —
classifies an outcome, computes whose turn is next, judges whether a threshold was crossed —
may run inside `apply`/`Applier`, ever, including from a helper primitive `Applier` delegates to
(e.g. a per-command `*Applier` class like `ResourcePaymentApplier`). If `apply` needs such a
fact, `decide` computes it and puts it on the event; `apply` only ever installs what the event
already carries. This does not get relaxed for convenience or "just this once" — only the user,
asked explicitly and in the specific instance, can set it aside.

**Randomness crosses the boundary on the event, not through a side channel.** `decide` is the
only place that ever calls the seeded `Prng` (`engine.rng`); when a decision needs one (a
shuffle, a draw), the resulting `Rng` snapshot rides along on the event that reports the
outcome. Every `Event` exposes `default Optional<Rng> rngAfter() { return Optional.empty(); }`,
overridden only by events that actually consumed randomness. `apply`'s handling of it is a
single generic line — copy the snapshot into `state.rng()` if present — never a second call into
`Prng`. This is deliberately safer than the alternative (`apply` re-deriving how many draws an
event type "should" imply): there is no convention the two sides have to keep in lockstep, only
a value one side sets and the other copies.

**`apply` owns every `Flow`/`Frame`-stack transition, keyed on event type.** `decide` reads the
stack to know *which* facts currently hold — e.g. "`PlanningFrame`'s pending list is now empty,
therefore the round has moved from Planning to Execution" is a judgment call `decide` makes by
reading state — but it never computes the resulting stack shape itself. `apply` is the single
place the push/pop/rewrite table for `PlanningFrame`/`ExecutionFrame`/`RegroupingFrame`/
`BuildFrame`/`BattleFrame`/… lives, driven purely by the event it was handed and the prior `Flow`.
This keeps the mechanical bookkeeping ("who goes next", "does a new frame get pushed") in exactly
one place, regardless of how many rules end up deciding *whether* a transition happens.

**The cascade-resolution step is built: `Decider.runAutoTransitions`/`fireAutoTransition`.**
Some facts are only decidable once an *earlier* fact in the same command is already settled — e.g.
a deck-empty draw triggers a reshuffle (`RCH-BG-080`), and only the reshuffle's outcome determines
what the subsequent draw yields; a battle's Step 9 outcome is only decidable once every skirmish
has resolved, however many separate commands that took. `decide` grows exactly the private loop
this section originally predicted: compute one fact, fold it through `apply` against a local,
never-externally-visible copy of state, then check whether another fact is now implied, repeating
until nothing more is automatically implied. `fireAutoTransition` is the `react(state)` router this
section anticipated — a pure dispatch on the flow stack's top frame type, delegating to whichever
per-phase sibling owns that frame's own zero-agency auto-cascade (`SetupDecider.resolveAutoSteps`,
`Decider`'s own obstruction/order-close-tail and Regrouping-cascade handling, `BattleDecider
.autoTransition`), plus elimination checked first every iteration against a fixed pre-command
reference state. This is what replaced a standalone-fix-era fixed 4-stage pipeline
(`resolveElimination → resolveObstruction → resolveRegroupingCascade → resolveTrailingSetupCascade`)
that had grown alongside four leaf-owned call sites in `BattleDecider` independently reaching the
same battle-conclusion logic — exactly the bug this generalized loop is designed to make
structurally impossible: a leaf can no longer forget to trigger a cascade, because leaves don't
trigger cascades. `decide`'s public shape (`GameState, Command → events | rejection`) never
changed — this is an internal-only refinement of `decide`'s body, same as always planned.

---

## 4. State model

State is one big immutable record: **flat at the top level** (no `Entities` wrapper — see
below), composed of normalized ID-keyed entity collections plus three cross-cutting siblings
(`Flow`, `Rng`, `Ruleset`). **All cross-entity relationships are IDs**, looked up in these
collections — never object references. This is what makes the state a serializable snapshot and
keeps replay simple.

Four design principles govern every decision below (worked out in full, with worked examples,
in `reference/stateModel.md` — this section restates the outcome in docs/architecture.md's own
style):

1. **Catalog vs. state.** A fact belongs in `GameState` only if it's true for *this specific
   game* — RNG-derived, player-chosen, or otherwise contingent. A fact true regardless of which
   game you're looking at (a unit's printed stats, a card's printed values, a planet's fixed
   connector layout) belongs in a separate, non-serialized static **catalog**, referenced by id
   (§10 adds a `catalog` package for this; §11 covers how that same catalog data reaches a
   client).
2. **Ids are pre-existing and catalog-bound, never minted.** Every id is fixed before the game
   starts — drawn from a finite physical supply, exactly like the real components — and resolves
   through the catalog to its immutable facts (owner, type, printed values). No monotonic
   counter mints a new id at runtime.
3. **An entity earns its own id-keyed map in `GameState` only when** it lives in a
   spatial/neutral container that legitimately mixes multiple owners (an area, an order stack), or
   it's individually targeted/destroyed apart from same-type peers. Otherwise it's modeled as a
   count (`WorkerPool`) or a catalog-bound id living inside a per-player collection, with no
   separate state footprint (Combat/Technology cards — see "Card" below). **Principle 2 is the
   binding constraint on this test:** an entity that would need a runtime-minted id cannot earn a
   map no matter how well it scores here. A *skirmish* is the worked example — it is exactly the
   neutral multi-owner container this test describes, mixing both players' units and both players'
   face-down cards, yet it has no printed physical component and exists only within one battle, so
   it lives as a plain record inside `Frame.BattleFrame` (§5) and is addressed by index.

   > This test previously listed a third qualifier — "or it needs a stable reference across a
   > hidden→revealed boundary (commit/reveal)". Dropped: the commit/reveal primitive turned out to
   > have one genuine consumer in the whole rule set, and it is a *frame*, not an entity map (see
   > §5's correction). Face-down combat cards, the case this clause appeared to serve, keep their
   > existing `CardId` throughout and need no new map.
4. **No redundant state.** If a fact is fully derivable from other stored state, it isn't
   stored separately — it's derived. This is why there is no `activePlayer` field, no `phase`
   field, no `Planet.connectorSides`, and no `InputRequest`/`Flow.open()` — see below and §5.

### Id & ownership conventions

- Every id is fixed at creation and never regenerated; it resolves through the catalog to its
  immutable facts. Ids are opaque keys, never parsed.
- `PlayerId` is the leader's name (e.g. `kerrigan`) — a player is identified by the leader they
  are playing.
- For `Unit`, `Order`, `Base`, `Transport`: owner is permanently bound to the id via catalog,
  except `Unit.controller`, which is explicit mutable state (Mind Control, `KEY-BW-260`).
- For Combat/Technology cards: ownership is not id-bound. These live entirely in per-player
  zones on `Player` (below), so ownership is simply whichever player's collection currently
  holds the id — a card never crosses into a zone owned by anyone else.
- Event cards are the exception: they pass through zones that belong to *no* player (the shared
  deck, the shared discard pile, the common play area), so they get their own top-level entity
  map instead of living on `Player` — see "Event Card" below.

### `GameState`

```java
public record GameState(
    Flow    flow,     // the control state machine — see §5
    Rng     rng,       // seeded PRNG, advanced in-state
    Ruleset ruleset,    // BG/BW toggle + active variants — see below, and §8

    Map<PlayerId, Player>                 players,
    Map<PlanetId, Planet>                 planets,
    Map<RouteId, NavigationRoute>         routes,
    Map<UnitId, Unit>                     units,
    Map<OrderId, Order>                   orders,
    Map<PlanetId, List<OrderId>>          orderStacks,
    Map<BaseId, Base>                     bases,
    Map<TransportId, Transport>           transports,
    Map<AreaResourceCardId, ResourceCard> resourceCards,
    Map<EventCardId, EventCard>           eventCards,
    List<EventCardId>                     eventDeck
) {}
```

No `Entities` wrapper: earlier drafts of this design nested the entity maps inside a separate
`Entities` record. That indirection bought nothing — every consumer that reads one entity map
reads several, so grouping them didn't reduce coupling, it just added a level of unpacking to
every call site. `Flow`/`Rng`/`Ruleset` *do* stay as separate nested/sibling types (below and
§5), because each is read and changed as a unit for reasons the entity maps don't share.

No `activePlayer` field: it's always exactly whatever the top of `flow.stack()` names as current,
so storing it separately would be a second copy of a fact the frame already owns. No `phase`
field either, for the same reason: the root frame of `stack` is always exactly one of
`PlanningFrame`/`ExecutionFrame`/`RegroupingFrame` (everything else nests under one of those —
§5), which already maps 1:1 onto `RND-BG-020`'s three phases. Both are read off `stack`, never
stored — see §5.

Control is derived the same way everywhere it can be: whether a player controls an area
(`CORE-BG-030`) is a query over unit/base presence, never a stored field, so it can never drift
out of sync.

### `Ruleset`

```java
public record Ruleset(boolean broodWar, Set<Variant> variants) {}

public enum Variant {
    GALACTIC_CONQUEST, TEAM_PLAY,                        // VAR-BG-*
    RANDOMIZED_FACTIONS, DISPOSABLE_SPECIAL_ORDERS,       // VAR-BW-* optional
    MORE_STARTING_PLANET_TOKENS, LARGER_GALAXY, NO_LEADERSHIP_CARDS,
    SURVIVAL, SCENARIO                                     // VAR-BW-*/SCEN-BW-* game modes
}
```

`docs/rules.md` interleaves base-game text that's struck through but still governs
base-only play with the Brood War rule that supersedes it — e.g. `SPO-BG-020`/`SPO-BG-030`
(special orders gated by R&D modules, none in round 1) versus `SPO-BW-025`/`SPO-BW-035` (any
number of special orders, gated instead by the Special Order Pool). Which text governs a given
game is not derivable from anything else in state — it's a choice made once, at creation, exactly
like a real table deciding "are we playing with the expansion" before the first card is dealt —
so it has to be a stored, replayed fact, the same reasoning that puts `rng` in state rather than
treating it as an ambient service. `ruleset` sits as a top-level sibling of `flow`/`rng`, not
nested inside `Flow`, because unlike `flow`'s fields it never changes once the game starts, so it
shares no lifecycle with the fields `Flow` groups together. Handlers gate on `Ruleset` rather
than branching into a separate code path — elaborated in §8. `VAR-BW-210`'s mutual-exclusivity
constraints (`SURVIVAL`/`SCENARIO` can't combine with each other or with the optional-rule flags,
and no `VAR-BW-*` flag is legal unless `broodWar` is `true`) are deliberately **not** encoded in
the type — they're exactly the kind of cross-field legality `decide`/setup validation checks, the
same way an `Order`'s legality is a query over state rather than a type-level guarantee.

### `Player`

```java
public record Player(
    PlayerId id,
    int conquestPoints,
    WorkerPool workerPool,
    Map<BuildingType, Integer> buildingLevels,
    Map<ModuleType, Integer>   moduleCounts,
    List<CardId> combatCardDrawPile,
    Set<CardId>  hand,
    Set<CardId>  discardPile,
    Set<CardId>  technologyDeck,
    Set<CardId>  playAreaTechnologies
) {}

public record WorkerPool(
    int available,
    int unavailable,
    Map<ResourceCardId, Integer> working
) {}

public enum BuildingType { FIRST, SECOND, THIRD }
```

`buildingLevels`/`moduleCounts` are counts, not id-keyed maps, per principle 3 above: a
base-game Building or Module is never individually targeted apart from its type, so there's
nothing an id would buy beyond bookkeeping the count already gives for free.

`BuildingType` is named by ordinal track position (`BLG-BG-010`'s "three different building
types", `BLG-BG-020`'s own "first, second, or third" level naming) rather than by real name —
the per-faction building names ("Command Center" and friends) are Faction Sheet data not yet
transcribed anywhere this engine reads from. This is a placeholder until M10 (`BLG-BG-*`) models
real per-faction building data.

### Card

```java
public record CardId(int index) {}
```

Every Combat and Technology card is individually unique — no two cards share identical printed
values, even when several carry the same printed name — so `CardId` is a direct, opaque catalog
key into a `CardDef` (catalog data: cost, combat values, printed name, ability text; not modeled
here — see §10's `catalog` package). It needs no `GameState` map of its own, per the ownership
convention above: these cards live entirely inside `Player`'s `List`/`Set<CardId>` fields, so
there's nothing left for a top-level `Map<CardId, Card>` to hold (contrast `EventCard` below,
which does need one).

`CardDef` carries a `techName` field — the printed name shared by every card of a named
technology (e.g. every "Battlecruiser" Technology card) — used *only* as a non-implying bundling
tag for `RCH-BG-050`'s "buy one technology, gain all cards of that same name": same name never
implies same cost or effect, so no other code may group cards by it for any other purpose.

```java
// Catalog data (part of CardDef) — sketched here because RCH-BG-060's purchase handler branches
// on it directly.
public sealed interface TechnologyOutcome {
    record JoinsCombatDeck()         implements TechnologyOutcome {}
    record PermanentPlayAreaEffect() implements TechnologyOutcome {}
}
```

`RCH-BG-060` defaults every purchased Technology card to `JoinsCombatDeck` (moved into
`combatCardDrawPile`, shuffled in per `RCH-BG-070`, thereafter indistinguishable from a plain
Combat card) **unless the technology instructs otherwise**, in which case it's
`PermanentPlayAreaEffect` and moves into `playAreaTechnologies` instead — face-up, never entering
the Combat deck. This is catalog data, not state: it's a fixed printed fact about the card, true
regardless of which game it's played in. Only *which* `CardId`s a player has purchased (and which
zone currently holds them) is per-game state, already captured by `Player`'s fields above.

### `Unit`, `Order`, `Base`, `Transport`

```java
public record Unit(UnitId id, PlayerId controller, PlanetId planet, int areaIndex) {}

public record OrderId(PlayerId owner, OrderType type, boolean special, int index) {}
public record Order(OrderId id, PlanetId planet) {}

public record Base(BaseId id, PlanetId planet, int areaIndex) {}

public record Transport(TransportId id, RouteId route) {}
```

Each is a thin id + location record; owner/type resolve via the id (Id & ownership conventions,
above) except `Unit.controller`, which is genuinely mutable per-game state (Mind Control).
Notice what's *not* here: no `Order.type` field on `Order` itself — it's baked into `OrderId`
instead (`OrderId(owner, type, special, index)`), the exact same shape as `UnitId(type, index)`
plus one more dimension: a player's Build/Mobilize/Research order tokens are distinct physical
pieces, just like distinct unit types, so `type` is part of the token's identity, not a separate
mutable-looking field alongside it (M3, resolving the redaction open point below). `special` is
part of that same identity for the same reason — a special Build token is a physically distinct
piece from a normal Build token (`SPO-BG-*`/`SPO-BW-*`, out of scope until M10/M12) — and baking
it into the id rather than a separate lookup means the view projector hides it for free: neither
`RedactedOrder` nor `EventRedactor` ever destructures `OrderId` beyond `.owner()`, so a viewer who
never sees `type` never sees `special` either, with no additional redaction code. There's also no
printed connector layout on `Planet` (that's catalog data, `PlanetDef#connectorSides` — see
below); nor does `Planet` carry a chosen orientation — like position, it's fully derivable from
`GameState.routes()` (see below).

*How many* tokens of each `(type, special)` pile a player owns, though, is a printed fact
identical across every faction — two normal tokens each of Build/Mobilize/Research, plus one
special token of each — so per principle 1 it lives in the catalog, not `GameState`:
`Catalog.normalOrderTokenCounts`/`specialOrderTokenCounts` (`Map<OrderType, Integer>`, §10/§11)
back `PLAN-BG-015`'s placement-time cap, which `Decider` checks against the same
`state.orders()` count (`Decider.placedCount`, keyed on `(type, special)` too).
`Command.PlaceOrder` has no way to request a special order yet, so `special` is always `false` in
any state the engine can currently produce — inert until M10 wires that command surface up,
exactly like `BuildingType`/`ModuleType` already sit inert on `Player`.

Notice what's *not* on `Order` either: no `stackIndex`. This is a different kind of design move
than `type`/`special` above, worth not conflating: `type`/`special` are *identity* — a Build token
is a physically distinct piece from a Research token, not a mutable flag on a shared one, so
they're baked into `OrderId`. Stack position was never identity, only a placement-time fact, and
every rule governing it (`PLAN-BG-050`/`080`, `EXEC-BG-020/030/070/080`, `BTL-BG-020`) says a new
order always goes on top — never inserted elsewhere, never reordered, in either the base game or
Brood War. So position doesn't need to be computed and stamped onto anything; it's implicit in
list order in `GameState.orderStacks: Map<PlanetId, List<OrderId>>` (bottom-to-top per planet),
and placing an order is a pure append to that list. `Applier` appends to `orderStacks` and records
the `Order` itself in `orders` in the same step; `Decider` never computes a height.

`Order` itself stays a live entity (not folded away into a bare `OrderId` living only in
`orderStacks`) for a forward-compatibility reason: Brood War's Special Order Pool
(`SPO-BW-035`/`REGR-BW-105`, M10/M12 scope) means an executed special order moves to a second
named location — a holding pool on the Faction Sheet — before eventually returning to the unused
pile. That's the same shape problem `EventCard`/`EventCardLocation` (below) already solves with an
explicit `location` field on a kept entity. `Order.planet` is expected to generalize into
`Order.location: OrderLocation` (an `InStack(PlanetId)`/`SpecialOrderPool()` sealed interface,
mirroring `EventCardLocation`) once that milestone actually needs it — not built now, since a
sealed interface with one variant today would be speculative, but flagged here so M10/M12 doesn't
have to resurrect `Order` from scratch to make room for it.



### `Planet` & the galaxy

```java
public record Planet(
    PlanetId id,
    Optional<PlayerId> inPlayerHand,
    List<Depletion> depletion
) {}

public enum Depletion { NONE, PARTIALLY_DEPLETED, FULLY_DEPLETED }

// engine.catalog, not engine.state — printed/component vocabulary, the same reason Faction lives
// there (Player.faction references it the same one-directional way).
public enum Side { NORTH, EAST, SOUTH, WEST }

// side is the *printed* connector side of `planet` this route uses (a PlanetDef#connectorSides
// member, in that planet's own reference frame) — not a compass/galaxy-frame direction. Because
// it's planet-local, a route directly and unambiguously pins the rotation between the two planets
// it connects; see GalaxyPlacementQuery#derivePlacements below.
public record RouteEndpoint(PlanetId planet, Side side) {}

public sealed interface NavigationRoute {
    record NormalRoute(RouteId id, RouteEndpoint a, RouteEndpoint b) implements NavigationRoute {}
    record ZAxisRoute(RouteId id, RouteEndpoint majorEnd, RouteEndpoint minorEnd) implements NavigationRoute {}
}
```

Areas belong to planets by index, not by their own id-keyed entity map (`Unit.areaIndex`,
`Base.areaIndex`): a planet's areas are freely reachable from one another (`CORE-BG-040`), so
there is no intra-planet adjacency graph to hang an `Area` entity off. Two planets are adjacent
iff a navigation route connects them (`CORE-BG-050`) — routes (normal and z-axis) are their own
entities, since a route is exactly the kind of neutral, multi-owner-spanning fact principle 3
calls out.

A planet's printed connector layout (which sides physically have a route connector at all) is
catalog data, `engine.catalog.PlanetDef#connectorSides` — a fixed pattern, not a bare count
(corrected post-M6.5: see "Standalone fix ... planet connector sides" in `CLAUDE.md`). `Planet`
itself stays free of that printed layout, per principle 4 exactly as before. `GAL-BG-050`'s "any
position/orientation" lets the placing player choose how the printed layout is rotated onto the
galaxy's fixed compass frame (`Side`'s declared order, used as a bookkeeping cycle by
`engine.query.GalaxyPlacementQuery`) — but that choice is *not* stored either, once
`RouteEndpoint#side` is understood as each planet's own printed (not compass) connector side: a
route directly and unambiguously pins the relative rotation between the two planets it connects,
so a placed planet's orientation is recoverable from `routes()` the same BFS walk that already
recovers position (`GalaxyPlacementQuery.Placement`/`#derivePlacements`, corrected a second time
post-M6.5 — see `CLAUDE.md`'s "Standalone fix ... derive planet orientation from routes" entry).
Nothing about a placed planet's rotation needs storing on `Planet` at all.

`inPlayerHand` is `Optional` because it's genuinely nullable: a drawn-but-not-yet-placed planet
is held by exactly one player during the two-round placement dance (`GAL-BG-010`…`070`), but
every planet reachable outside of Setup holds no one. Since `java.util.Optional` isn't itself
`Serializable`, the implementation backs both this field and `ResourceCard.owner` below with a
private serialization-proxy record (`writeReplace`/`readResolve`) that swaps `Optional<PlayerId>`
for a nullable `PlayerId` on the wire — the standard serialization-proxy pattern — so the public
accessor type stays `Optional<PlayerId>` as sketched here.

### `Resource Card`

```java
public sealed interface ResourceCardId {
    record AreaResourceCardId(PlanetId planet, int areaIndex) implements ResourceCardId {}
    record PermanentResourceId(PlayerId owner, int index)     implements ResourceCardId {}
}

public record ResourceCard(AreaResourceCardId id, Optional<PlayerId> owner) {}
```

`PermanentResourceId` carries `owner` directly, so it needs no catalog lookup for ownership and
no `GameState` entry at all — it only ever appears as a key in `WorkerPool.working`. Only its
`resourceType` (mineral/gas) resolves via catalog.

`owner` is `Optional` because an area's Resource card genuinely starts unclaimed; see the
serialization-proxy note under `Planet` above — the same pattern applies here.

### `Event Card`

```java
public record EventCard(EventCardId id, EventCardLocation location) {}

public sealed interface EventCardLocation {
    record DrawnUnread(PlayerId player) implements EventCardLocation {}
    record InPlayArea(PlayerId player)  implements EventCardLocation {}
    record InCommonPlayArea()           implements EventCardLocation {}
    record Discarded()                  implements EventCardLocation {}
}
```

`GameState.eventDeck` is the shared, ordered draw pile (drawn from the top; order matters for
`WIN-BG-060`'s "top card is Stage III" check). Every Event card *not* currently in the deck has
an entry in `eventCards` instead, naming exactly where it is:

- `DrawnUnread` — drawn (`EXEC-BG-060`/`RCH-BG-030`) and held face-down in front of `player`.
  Secret from **everyone, including `player` himself**, until Regrouping's Play Event Cards step
  — stricter than an `Order`'s hidden face, which its own owner can always see.
- `InPlayArea` — resolved and kept per the card's own text instead of being discarded
  (`REGR-BG-150`).
- `InCommonPlayArea` — a resolved "The End Draws Near" card, ownerless by rule (`REGR-BG-170`);
  `WIN-BG-070`'s End-game Victory counts entries here directly.
- `Discarded` — read but not executed, or executed with no keep-in-play-area instruction
  (`REGR-BG-140`); also ownerless, since the discard pile is shared, not per-player.
  `VAR-BG-030` reshuffles this location's Stage III cards into a fresh `eventDeck` when the deck
  runs out.

Event cards need this top-level treatment, unlike Combat/Technology cards, because two of their
locations (`InCommonPlayArea`, `Discarded`) belong to no player — they don't fit "a card lives in
exactly one player's zone," so they can't be modeled as `Set<EventCardId>` fields on `Player` the
way Combat/Technology cards are.

### Deferred (Brood War / M12)

- Installations, Leadership hands, Guard tokens — not modeled yet.
- Mind Control may need `Unit` to track an `originalOwner` alongside `controller` (`KEY-BW-260`:
  a mind-controlled unit still draws from its original owner's Combat deck).
- A Leadership/Event-card effect granting a player an extra permanent resource is a
  `PermanentResourceId` derived from `LeadershipHand` state (once modeled) plus a card→resource
  catalog lookup — no state-shape change needed here when it lands.

---

## 5. The flow machine & interaction model

This is the subsystem the naïve `(state, command) → newState` shape lacks, and the one that
makes battles expressible.

The game has strictly ordered, nested sequences: the round is Planning → Execution →
Regrouping (`RND-BG-020`); Regrouping is an ordered sequence of steps (`REGR-BW-015`); a Build
order is 3 fixed sub-steps (`BLD-BG-020`); a battle is 9 ordered steps (`BTL-BG-010`), each with
its own interleaved decisions. Control state must be **explicit and part of `GameState`**, so
that "what may happen next" is a lookup, not scattered guard logic. It lives in its own nested
record, `Flow`, grouped separately from the entity maps because its fields change together and
are read together by every phase/turn transition — a frame push/pop never has to restate the
unrelated entity maps just to build the next state.

```java
public record Flow(
    int round,
    PlayerId firstPlayer,
    List<PlayerId> turnOrder,
    List<Frame> stack
) {}
```

`rng` stays a sibling of `flow` on `GameState` (§4), not nested inside it: randomness steps for
reasons entirely orthogonal to the frame stack's shape (a shuffle deep inside a nested
`BuildFrame` doesn't change `stack` at all), so it isn't part of "control flow" in the sense this
record captures. `firstPlayer` rotates each round (`REGR-BG-190`, passing to the player on the
left) — genuinely stateful once player elimination (`WIN-BG-090`) can skip seats, so it can't be
recomputed from `round` by formula. `round` itself isn't read by any base-game rule; it's carried
for `SCEN-BW-050` (Brood War scenarios that last a fixed number of rounds).

`stack` is the flow machine's continuation — its head is the frame currently being resolved.
Pushing a frame means "to finish resolving what's on top, this sub-thing must resolve first";
popping means that sub-thing is done, for good, and control returns to whatever is beneath it.

```java
public sealed interface Frame {
    record PlanningFrame(List<PlayerId> pending) implements Frame {}  // PLAN-BG-020 cycles
    // ExecutionFrame, RegroupingFrame, BuildFrame, MobilizeFrame, BattleFrame — deferred, below
}
```

`PlanningFrame.pending` is the flat, repeating cycle of whose turn is next (four orders per
player, clockwise) — an independent schedule, because nothing else in state records "who still
owes a placement" the way it does for, say, Execution's remaining orders (those are already
implied by which `Order`s exist, so that phase's frame won't need a `pending` list of its own). A
frame names its own current player directly — `pending.get(0)` here — rather than restating the
same fact as a second `TurnFrame` layered on top; there is no such type. Likewise there is no
separate `InputRequest` type sitting alongside `Frame` on `GameState`: every consumer that needs
to know what's legal next already has full read access to `stack` and the entity maps directly
(`decide`, `legalCommands`), so a second, parallel structure would just duplicate a fact those
predicates already determine on demand — and clients never consult `stack` at all, they only ever
see emitted events and whatever `legalCommands` returns for them, so there's no legitimate
consumer on that side either that a translation type would serve (§3). This does *not* rule out a
frame storing its own "awaiting" field when the fact is genuinely not derivable any other way —
`BattleFrame.awaiting` (below) is exactly that: once a step genuinely needs one side's input,
nothing else in state records whose turn within the step it is, so the frame carries it directly
rather than restating it via a second type.

How a battle flows through this model, concretely, once `BattleFrame` exists (M8):

1. Player issues `ExecuteOrder(mobilizeOrderId)`. The reducer moves units (`MOB-BG-020` step 1).
   Movement ends in an enemy area (`MOB-BG-010`), so instead of finishing, it **pushes a
   `BattleFrame`** onto the stack.
2. Subsequent commands (`PairSkirmish`/`UnpairSkirmish`/`ConfirmArrangement`, `AssignSupport`,
   `PlaceStandardCard`/`PlaceReinforcementCard`/`ConfirmCardPlacement`, `ResolveSkirmish`,
   `Retreat`, …) each pass `legalCommands`' current check,
   advance the `BattleFrame`'s `step`, and emit events. Whose input is needed alternates per the
   rules (attacker arranges front line `BTL-BG-050`, then support assigned attacker-first
   `BTL-BG-060`, etc.) — read off the frame's own `awaiting` field, not a separate request type.
   Skirmish arrangement is **incremental and revisable** (pair, unpair, then confirm) rather than
   one bundled `ArrangeSkirmishes` command, as an earlier draft of this section assumed: the
   pairing space is factorial — `MOB-BG-090` lets an attacker field seven units, so a 7-vs-5 battle
   has 2,520 arrangements — and `legalCommands` must never enumerate that. Incremental pairing keeps
   each step's option count at O(N×M), and nothing commits until the attacker confirms.
3. When the battle resolves (retreats done, `BTL-BG-320`), the `BattleFrame` pops and control
   returns to the `ExecutionFrame`.

The stack **is** the continuation: pausing mid-battle to wait for the defender is just "the
state has a `BattleFrame` on top whose `awaiting` is the defender." Nothing is held in call-stack
memory; everything is in serializable state, so a game can be saved and resumed mid-skirmish.

Every push/pop/rewrite of this stack happens inside `apply` ([§3.1](#31-internally-decide-and-apply)),
keyed purely on the event it is folding and the prior `Flow` — never inside `decide`. `decide`
only *reads* the stack to know which facts currently hold (e.g. whose turn it is, or whether a
battle step's prerequisites are met); the mechanical question of what the stack looks like
*after* a fact is asserted has exactly one home.

### Deferred (later milestones)

- `ExecutionFrame` — a cursor only (`current: PlayerId`); "who still has orders" is a query over
  `orders`, not a stored roster (`EXEC-BG-*`).
- `BuildFrame` — a monotonic sub-step cursor (`step` enum, 3 fixed steps, no reordering) for one
  player's one Build order, nested under `ExecutionFrame` (`BLD-BG-020`/`030`).
- `RegroupingFrame` — a monotonic step cursor over the fixed step order (`REGR-BG-010`/
  `REGR-BW-015`).
- `BattleFrame` — `BTL-BG-010`'s nine-step cursor plus `awaiting: BattleSide` (attacker/defender
  alternation) and the battle's own skirmish content. `BattleSide` is a distinct type from the
  existing `catalog.Side` (`NORTH`/`EAST`/`SOUTH`/`WEST`, a planet's connector sides), which the
  name here originally collided with. No separate `SkirmishFrame`: skirmishes are plain records
  held in the `BattleFrame` and addressed by index, because a skirmish is created and destroyed
  within one battle and has no printed component, so it could not earn ids without violating
  principle 2 above (§4). `pending: Optional<PendingBattleDecision>` is the one field the battle's
  own paused-on-a-player-decision state lives in — a sealed type with two variants,
  `SkirmishResolution` (Step 7's four concurrent sub-facets: a Cancel replacement, a `GVF-BG-040`
  target choice, a cloak-withdrawal decision, an end-of-Destroy-Units forced casualty — all keyed
  by the one skirmish genuinely mid-resolution, since `Command.ResolveSkirmish` never opens a
  second one while the first is still open) and `Retreat` (Step 9, `BTL-BG-260`/`290`). The four
  Step-7 facets are fields of one record rather than sealed alternatives of their own because they
  are not mutually exclusive: a single skirmish's own destruction can open a cloak-withdrawal pause
  for one side while the other still owes a target choice, both at once. Replaced five separate
  `Optional<...>` fields directly on `BattleFrame` (one added per M8.5–M9.4 sub-milestone) with
  this one consolidated field; see `docs/plans/m9-combat-cards-keywords-plan.md`'s own "Standalone
  fixes" entry for the consolidation's history and rationale.
- A reusable simultaneous commit/reveal frame (below) — collects sealed submissions from an
  outstanding *set* of players and only resolves once every required player has committed. Deferred
  to M12, not M8; see the correction under that heading.

### Simultaneous secret choices — the commit/reveal primitive

**One moment in the whole rule set** requires players to commit secretly and reveal together:
Leadership selection (`LEAD-BW-020`) — "each player chooses one and all are revealed and resolved
together". That is a Brood War rule, so the primitive is built with the Brood War layer (M12), when
its only real consumer appears.

The frame, when built: collect sealed `Commitment`s from each required player, and only once all
are in does the reducer reveal and resolve them, respecting resolution order (attacker before
defender `BTL-BG-220`, else clockwise from first player).

> **Correction (M8 planning).** This section previously named three consumers — `LEAD-BW-020`,
> face-down combat-card placement (`BTL-BG-070`), and the Event-card play step (`REGR-BG-140`).
> Verification against `docs/rules.md` found **two of the three wrong**, and building the primitive
> for combat would have been actively harmful:
>
> - **`BTL-BG-070` is sequential, not simultaneous.** "The attacker **first** plays one or two
>   Combat cards face-down to each skirmish, **then** the defender does the same." The rule's own
>   trailing note makes the asymmetry the point: *"Because the attacker plays his Combat cards
>   first, the defender can see whether the attacker used a reinforcement card (two cards) in a
>   skirmish before committing his own."* Modeling it as simultaneous would delete a real
>   informational advantage the rules deliberately grant the defender. It is modeled instead as an
>   ordinary step cursor with an `awaiting: BattleSide` field, with hiddenness handled purely by
>   view-projector redaction (§6) — no stored `revealed` flag, which §6 forbids anyway.
> - **`REGR-BG-140` is simultaneous only in its *reading* step, which carries no decision.**
>   "Players simultaneously and secretly read the Event cards they drew this round. **Then,
>   clockwise from the first player**, each player may execute one." The decision is sequential, and
>   M5.5 already implemented it that way, correctly.
>
> Consequently the primitive has exactly one genuine consumer, four milestones out, and is not
> built speculatively before then.

---

## 6. Hidden information & the view projector

The authoritative `GameState` contains everything — all hands, deck orders, face-down order
identities. The engine never ships that wholesale to a client during play. The primary channel to
a connected client is the pair already established in §3: the **events** `reduce` emits, and
whatever **`legalCommands`** currently offers that player — both computed per-request, and both
need the same redaction applied before they leave the engine (a client must not see an opponent's
face-down order type in an event feed any more than in a snapshot).

```java
PlayerView viewFor(GameState state, PlayerId player);
```

`viewFor` produces a **redacted** projection of the *entire* state: your own hand in full;
opponents' hands as counts; face-down orders in a stack as backs only (faction + placement order
are public per `PLAN-BG-060`, the face is not); unread Event cards as opaque tokens
(`EXEC-BG-060`). It is scoped explicitly to **bootstrap and reconnection** — the moment a client
needs a full picture because it has no prior event history to have built one from — and not the
steady-state channel: once bootstrapped, a client stays current by consuming redacted event
deltas, not by re-polling `viewFor` after every command. Both are built through the same
redaction mechanism, so there is exactly one place "who can see what" is decided, not two that
could drift apart.

> **Open question for the future UI/client milestone:** the above describes the engine's output
> contract, not a mandate on how a client must consume it. A client is free to treat `viewFor`'s
> redacted snapshot as its authoritative state on every update (refetching or diffing against it)
> and use the event stream purely to drive animation/transition cues, rather than folding events
> into local state itself — trading the steady-state efficiency described above for immunity to
> client-side state drift and trivial reconnect/resync. Either consumption pattern is compatible
> with what the engine emits today; which one the client adopts is a decision for when the UI
> layer is actually designed, not one this document makes.

`Order`'s own redaction mechanism (M3): a redacted `Order` **omits the id entirely** rather than
exposing-then-hiding a `type` field — since `type` lives on `OrderId` (§4), hiding the id hides
the type for free. The redacted shape a viewer receives (`RedactedOrder(owner)`, `engine.view`)
carries only what `PLAN-BG-060` makes public: which faction the token belongs to. Its position in
the stack is public too, per the same rule, but is not a field on either the raw or redacted
shape — it's implicit in list order (bottom-to-top), both in `GameState.orderStacks` and
`PlayerView.orderStacks`. This applies **uniformly to every viewer, including the order's
own owner**: `PLAN-BG-060` says a token's face "may not be looked at by **any** player" until
executed, with no owner exception, so the engine never re-confirms a player's own already-placed
order type to them either — a client already knows what it submitted locally (it authored the
command), so nothing is lost by the server not echoing it back, and reconnect/`viewFor` honors
the same memory element the physical game has.

Two consequences for the rest of the design:

- **Visibility is a projection concern, not a reducer concern.** The reducer operates on full
  state; secrecy is applied on the way out, for both events and `viewFor`. This keeps rules
  logic simple and centralizes the "who can see what" policy in one place. There is no generic
  `Visibility`/`revealed` boolean field anywhere in `GameState` (§4) — hidden→revealed
  transitions are either structural (an executed order simply leaves the hidden order-stack
  structure; the view projector computes redaction by comparing viewer to owner at projection
  time, not by reading a stored flag) or an explicit location change (`EventCardLocation`, §4).
- **Randomness must be modeled explicitly** so replay is deterministic despite shuffles. The
  `Rng` is a seeded PRNG carried *in state* (§4); every shuffle/draw consumes from it and
  advances it (`SET-BG-100`, `RCH-BG-080`). Re-running the same seed and the same command log
  reproduces the game exactly, including which cards were drawn.

> Note: storing full-state snapshots would bake shuffle outcomes into the snapshot and *seem* to
> remove the need for a seeded RNG. We keep the seeded RNG anyway, because the command log (not
> snapshots) is the durable source of truth (see [§7](#7-persistence--the-command-log)), and the
> log must be re-foldable to correct states after a rule fix — which requires reproducible
> randomness.

---

## 7. Persistence — the command log

`reduce` is pure and always emits events; **how** history is stored sits behind the facade and is
a reversible decision. The chosen model is a **hybrid**:

- **Durable source of truth: the command log.** An append-only sequence of the player commands
  plus resolved RNG outcomes. It is tiny (bytes per command) and, crucially, **re-foldable**:
  replaying the log through the reducer regenerates state. During heavy rules development — with
  ~200 subtle rules being fixed continuously — a stored *snapshot* of a buggy state is
  permanently wrong and cannot be recomputed, whereas the command log can be re-folded through
  the *fixed* reducer to yield correct state. Recomputability is the deciding factor.
- **In-memory cache: a stack of recent states.** Exactly the "sequential stack of game states"
  idea — kept for O(1) undo, inspection, and reconnection, and rebuilt by folding the log on
  load. Demoted from source-of-truth to cache, which removes its two weaknesses (can't recompute
  after a fix; memory blow-up at combat micro-steps) while keeping its ergonomics.

Because everything is behind `Engine`, the first implementation can be **snapshot-stack only**
(simplest) and grow a command log later without touching a single reducer or rule. The one thing
that must be true from day one is that `reduce` emits events and threads RNG through state — both
already required for other reasons.

```
        commands ──▶ reduce ──▶ {state, events}
                        │
            ┌───────────┴────────────┐
            ▼                        ▼
   append to command log     push onto in-memory
   (durable, re-foldable)     state stack (cache)
            │
            ▼
   fold on load ──▶ rebuild state stack
```

`ReduceResult` carries no `requests` field (§3), so the diagram above is the whole of what
persistence ever needs to see: `{state, events}`.

### O(1) undo — checkpoint on push, revert as a forward event

M11's "O(1) undo" (the in-memory cache above) has a concrete design, settled this session:

- **A checkpoint is taken when a revertible frame is pushed**, not on every command. Most
  mid-resolution states (partway through a battle's nine steps, partway through a Build order's
  three sub-steps) are *not* independently revertible — a player can't take back only the combat
  card they placed without also unwinding the reveal it triggered. What's revertible is coarser:
  "undo my last order placement," "undo my last Build sub-step before I committed to the next
  one." The frame types that represent those undoable units are exactly the ones that snapshot a
  checkpoint on push; frames that represent one atomic, already-committed step (a `BattleFrame`
  mid-reveal) do not.
- **Reverting is an explicit, forward-only event, never a log rewrite.** Undo does not delete
  entries from the append-only command log — this document's durability guarantee ("the log is
  the truth") would break if it could be edited after the fact. Instead, reverting emits a new
  event (e.g. `OrderPlacementUndone`) whose `apply` handler installs the pre-checkpoint snapshot
  as the next state. The log grows by one entry; it never shrinks or mutates. Replaying the full
  log from scratch reproduces the undo exactly as it happened — the same replayability guarantee
  every other event enjoys.
- This slots into the existing hybrid cleanly: the in-memory state-stack cache already holds
  exactly the sequence of states a checkpoint needs to reference; "take a checkpoint" is just
  "remember which cache entry to jump back to," and "revert" is "install that cache entry as
  current state, then log the event that says so."

---

## 8. The effect / hook system

Hard structural rules (adjacency, unit limits, control, the battle *sequence*) stay as pure
functions. But the *variable* behavior of cards, keywords, and modules must not live inside a
single `resolveCombat` method — Brood War roughly doubles the card pool, and a monolith becomes
unmaintainable.

Instead, the pipelines expose **named hook points**, and cards/keywords/modules are **data that
registers handlers** against them:

```
onStartOfBattle        (BTL-BG-030, BTL-BW-035 guard token, SPO-BG-070/080 special mobilize)
computeAttack / Health (BTL-BG-160..190, MOD-BG-050 anti-air, support values CBT-BG-080)
resolveTargeting       (GVF-BG-030..060 ground/flying targeting, KEY-BG-040 detector)
onDestroyUnit          (KEY-BG-020 cloaking withdraw, KEY-BW-280 sacrifice)
onSkirmishResolved     (KEY-BW-240 collateral damage, KEY-BW-260 mind control)
onSplashAccumulate/Resolve (KEY-BG-140..220)
modifyBuildLimit       (MOD-BG-020 supply, UNIT-BG-080 zerg, SPO-BG-050 special build)
onOrderPlaced / onReveal (SPO-BW-025/035 special-order pool gating)
```

`resolveCombat` becomes a thin driver that walks the 9-step sequence (`BTL-BG-010`) and fires
hooks at each step; the hooks contributed by whatever cards/keywords/modules are in play do the
variable work. Hook ordering encodes the rulebook's resolution-order rules directly (attacker
before defender `BTL-BG-220`; cancel before other abilities `KEY-BG-060`; clockwise from first
player otherwise). Keywords like Cloaking, Detector, Splash, Assist, Sacrifice, Mind Control,
Collateral Damage are each a small self-contained handler set rather than scattered `if`s.

This is also where **the two rulesets** are reconciled cleanly.

### Ruleset & variants as configuration, not a fork

`docs/rules.md` interleaves base game (`-BG-`) and Brood War (`-BW-`) with explicit
supersede/replace semantics (a `-BW-` rule marked as replacing a struck-through `-BG-` rule).
The engine mirrors that: `Ruleset` is a config chosen at game creation and carried in `GameState`
(§4) —

```java
public record Ruleset(boolean broodWar, Set<Variant> variants) {}
public enum Variant {
    GALACTIC_CONQUEST, TEAM_PLAY,
    RANDOMIZED_FACTIONS, DISPOSABLE_SPECIAL_ORDERS, MORE_STARTING_PLANET_TOKENS,
    LARGER_GALAXY, NO_LEADERSHIP_CARDS, SURVIVAL, SCENARIO
}
```

Handlers and effects **gate on the ruleset** rather than being branched into a separate code
path. Base-game-only play selects the `-BG-` handler; enabling Brood War selects the `-BW-`
handler where one supersedes it — e.g. `SPO-BG-020`/`SPO-BG-030` (special orders gated by R&D
modules, none in round 1) versus `SPO-BW-025`/`SPO-BW-035` (any number of special orders, gated
instead by the Special Order Pool), or `SET-BG-060` → `SET-BW-065`, `GAL-BG-140` → `GAL-BW-145`,
`REGR-BG-010` → `REGR-BW-015`. Team Play, Galactic Conquest, Survival, and Scenario modes
(`VAR-*`, `SCEN-*`) are variant flags that toggle the relevant victory/elimination/setup rules;
`VAR-BW-210`'s mutual-exclusivity rules are enforced by setup validation, not the `Ruleset` type
itself (§4). This is designed in **now**, while only the base game is implemented, so Brood War
merges as data + flags rather than a rewrite.

---

## 9. Rule-ID traceability

`docs/rules.md` is meticulously ID-tagged, and every rule is one atomic, enforceable
statement. The engine treats that as a **live completeness checklist**:

- Each rule predicate, reducer branch, and effect handler references the rule ID(s) it
  implements (a constant, annotation, or comment — to be decided when coding starts, but
  consistently).
- Each test references the rule ID(s) it exercises, giving a rule → test map. Coverage of the
  ID set is coverage of the rules.
- Typed `Rejection`s carry the rule ID that refused a command, so clients (and logs) can point
  at the governing rule.

This turns "did we implement the rules?" into a mechanical cross-check against the ~200 IDs
rather than a judgement call.

---

## 10. Module / package layout (initial)

```
src/main/java/
  engine/
    state/         records: GameState, Flow, Rng, Ruleset, Player, Unit, Order, Base, Transport,
                   Planet, NavigationRoute, ResourceCard, EventCard, CardId, and their entity ids
                   — §4
    catalog/       static, non-serialized per-faction/unit/card/planet/technology definitions
                   (CardDef, UnitDef, PlanetDef, ...), aggregated in one `Catalog` root record,
                   referenced by id from state — §4 principle 1; CatalogExporter lives here too
                   — §11
    command/       sealed Command hierarchy + typed Rejection
    event/         sealed Event hierarchy (the deltas)
    reduce/
      decider/     Decider (decide: rule evaluation -> events|rejection) + one per-phase sibling
                   per Frame-producing phase (PlanningDecider, ExecutionDecider, BuildDecider) (§3.1, §5)
      applier/     Applier (apply: the deterministic event fold -> state) + one per-phase sibling
                   mirroring decider/ (PlanningApplier, ExecutionApplier, BuildApplier), plus
                   ResourcePaymentApplier (a shared fold primitive, not tied to one phase)
    rules/         pure predicates & value calculators (return typed results, cite rule IDs)
    query/         pure reads: adjacency, control, legal targets, order-placement legality
    effect/        hook points + card/keyword/module handler registry
    view/          the per-player view projector (redaction) — §6
    rng/           seeded PRNG
    Engine.java    the facade (reduce / viewFor / legalCommands)
  persistence/     command log + in-memory state-stack cache (behind the facade) — §7
```

Dependency direction: `reduce` depends on `rules`, `query`, `effect`, and `catalog`; `rules` and
`query` depend only on `state` and `catalog`; `effect` handlers depend on `state` + `catalog` +
`query` + `rules`. Nothing depends on `persistence` or `view` except the facade. `catalog`
depends on nothing (not even `state`) but is depended on by everything that needs a printed fact
— including `state`/`command`/`event` themselves, one-directionally, wherever an entity needs a
bare catalog-defined *vocabulary* value rather than a lookup: `Player.faction: Faction` and
`RouteEndpoint.side: Side` are both this shape (`Faction`/`Side` are enums with no behavior of
their own, the same category of "printed fact" a unit's `UnitDefId` would resolve through the
catalog to find — these two just need no resolution at all). This is
narrower than "entities never depend on anything" reads in isolation: no entity holds a catalog
*record* or looks anything up through `Catalog`, only these bare enum values. Within `reduce`,
the dependency runs one way only: `reduce.decider` depends on `reduce.applier` (`Decider`'s
obstruction cascade folds locally through `Applier.apply` to check who becomes current next — see
§3.1); `reduce.applier` never depends on `reduce.decider`.

---

## 11. Catalog export — the client-facing data contract

The catalog (§4 principle 1, §10) is authored as Java records because the engine needs it
strongly typed — exhaustive `switch` over `TechnologyOutcome`, compile-time-checked field access
from `rules`/`effect` handlers. A client, though, only ever sees opaque catalog ids through
`viewFor` and redacted events (§6) — `CardId(47)` — and has no JVM to resolve that id back into
"printed name, cost, ability text." Nothing about that resolution belongs in the reducer or the
view projector; it's a one-time, ruleset-independent data dump, so it gets its own boundary
rather than being bolted onto either.

**`Catalog` is an explicit aggregate root, not static/global lookups.** Mirroring how `Rng` and
`Ruleset` are explicit siblings in `GameState` rather than ambient services (§4, §6):

```java
public record Catalog(
    Map<CardId, CardDef>            cards,
    Map<UnitDefId, UnitDef>         units,
    Map<PlanetDefId, PlanetDef>     planets,
    Map<OrderType, Integer>         normalOrderTokenCounts,
    Map<OrderType, Integer>         specialOrderTokenCounts
    // grows as later milestones add faction/technology/module definitions
) {}
```

`Engine` is constructed with a `Catalog` instance (`EngineImpl(Catalog catalog)`); `CatalogExporter`
(below) exports that exact same instance, and `Decider.decide` receives it as a parameter, so
there is deliberately no second, parallel copy of catalog data that could drift out of sync with
what `Decider`/`rules`/`view` actually resolve ids against.

One consequence worth stating explicitly: **the export is ruleset-independent.** Brood War adds
new printed cards/units/planets; it never removes base-game ones. `Ruleset` (§4/§8) only ever
selects which *rule text* governs a game — it has no bearing on which catalog entries exist. So
`Catalog` always holds the full physical component library (base game + Brood War), and a client
fetches it once, independent of which `Ruleset` any particular match is playing under.

### Mechanism — generic, reflection-based, not per-type

`CatalogExporter` (`src/main/java/engine/catalog/CatalogExporter.java`, main sources — the same
treatment as `RuleCoverageReport` in `engine.rules`, §9) walks a `Catalog` via
`Class#getRecordComponents()` and produces JSON:

- a **record** becomes a JSON object, one key per component, in declaration order;
- a **sealed interface** (e.g. `TechnologyOutcome`) resolves to its concrete record and is
  tagged as a union: `{"kind": "JoinsCombatDeck", ...}`;
- an **enum** becomes its `name()` as a string;
- a **`List`/`Set`** becomes a JSON array; a **`Map`** becomes an array of `{"id": ..., ...}`
  entries (never a JSON object keyed by id — composite ids can't always flatten to one string,
  and it sidesteps numeric-string-key surprises in non-Java consumers);
- **id unwrap rule**: any single-component record wrapping a primitive/`String` (`CardId(int)`,
  `UnitDefId(...)`, ...) serializes as the bare scalar — as a map entry's `"id"`, and as any
  cross-reference field pointing at another catalog entry — never as a nested
  `{"index": 47}` object.

This is deliberately generic rather than one hand-written serializer per `*Def` type: the
catalog's shape grows across M1/M6/M9/M10/M12 as new definitions and fields are added, and a
hand-written serializer silently goes stale the moment a field is added and the export is
forgotten. Reflection over record components makes that failure mode impossible — every
component is included by construction, with no separate maintenance burden per catalog type.

### Schema shape

```json
{
  "schemaVersion": 1,
  "cards":   [ { "id": 47, "kind": "CombatCard", "printedName": "...", "cost": 3, ... } ],
  "units":   [ { "id": "zerg_zergling", ... } ],
  "planets": [ { "id": "...", ... } ]
}
```

One top-level array per catalog collection (named after the `Catalog` record's own component
names), each entry an object carrying its unwrapped `"id"` plus its printed fields.

### Versioning and drift protection

`CATALOG_SCHEMA_VERSION` is a manually bumped constant. A golden-file test checks the exporter's
output shape against a checked-in sample and fails the build the moment the *shape* changes —
forcing a conscious "does this need a version bump" decision at review time, the same role
`RuleIdRegistryTest` plays for `RuleId`/`docs/rules.md` parity (§9).

### Build wiring

A `catalogExport` Gradle `JavaExec` task (same pattern as `ruleCoverage`, §9) writes
`build/generated/catalog/catalog.json` from the engine's own `Catalog` instance, and is wired
into `verify` alongside it.

### Explicitly out of scope

How the generated file physically reaches a client build — copied into a client repo, published
as a versioned artifact, served from a future API endpoint — is undecided on purpose. That
question has no good answer until a client project exists to consume it; deciding it now would
be a guess, the same reasoning that leaves `Order`'s own redaction shape an open point in §6.
This section only commits to *generating* a correct, stable, versioned export.

---

> The staged, milestone-by-milestone plan for **building** this architecture — where to start,
> what order to implement subsystems in, and why — lives in a separate document:
> [`docs/implementation-plan.md`](docs/implementation-plan.md).
