# StarCraft: The Board Game — Rules Engine Architecture

This document describes the architecture of the standalone rules engine for a digital
implementation of *StarCraft: The Board Game* (base game) plus its *Brood War* expansion.

Scope for now is **the rules engine only**. It is a self-contained, deterministic core with
no networking, no persistence backend, and no UI. It will later be wrapped by a server, so
every decision here is made with "this is the authoritative core of a multiplayer server" in
mind — but none of that infrastructure is built yet.

The complete, ID-tagged rules it must enforce live in [`reference/rules.md`](reference/rules.md).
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

    // Redacted view of the state for one player (hidden info removed).
    PlayerView viewFor(GameState state, PlayerId player);

    // What this player may legally do right now (drives UI, bots, validation, tests).
    List<Command> legalCommands(GameState state, PlayerId player);
}

public record ReduceResult(
    GameState state,             // the next state
    List<Event> events,          // typed deltas describing what happened
    List<InputRequest> requests  // who must act next, and what is legal
) {}
```

Three things distinguish this from the naïve `(state, command) → newState`:

- **`events`** — typed deltas describing *what happened* ("unit moved A→B", "combat card
  revealed", "base destroyed"). Clients animate events; they cannot reconstruct intent by
  diffing two normalized states (a move is indistinguishable from destroy-then-create in a
  diff). `reduce` **always** emits events, regardless of how state is persisted.
- **`requests`** — the interaction backbone (see [§5](#5-the-flow-machine--interaction-model)).
  After a command, the engine may still be mid-resolution and need more input. A request names
  the player who must act and constrains what is legal.
- **`legalCommands`** — first-class legal-move generation. Needed for validation anyway;
  also drives the UI, enables bots, and makes property-based testing tractable.

Validation lives at the boundary: a `Command` is accepted only if it satisfies an open
`InputRequest` and passes the relevant rule predicates. Rejections are **typed**, never bare
booleans:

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
// Rejection, all randomness (via the in-state Rng) lives here.
DecideOutcome decide(GameState state, Command command);
sealed interface DecideOutcome {
    record Decided(List<Event> events)  implements DecideOutcome {}
    record Refused(Rejection rejection) implements DecideOutcome {}
}

// Deterministic fold. No rule evaluation, no I/O, no randomness of its own — it only ever
// installs what an event already carries.
GameState apply(GameState state, Event event);
```

`reduce` is then just: `decide` the command; if refused, return the rejection; otherwise fold
the returned events through `apply` once to get the next state, and report `state.flow().open()`
as `requests`.

The split exists because **an event is both the fact that changes state and the fact a client
is told** (see [§6](#6-hidden-information--the-view-projector)). Keeping `decide` from ever
touching state directly forces every event to be a genuine, self-sufficient domain fact — "turn
passed", "phase advanced", "battle concluded" — never an implementation artifact like "stack
frame pushed". `apply` in turn is small and mechanical almost by construction: there are far
fewer distinct event shapes than there are rule IDs, so it stays a thin, exhaustively-tested fold
rather than growing alongside the ~200-rule completeness checklist the way `decide`'s handlers
do.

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
stack to know *which* facts currently hold — e.g. "the `PhaseFrame`'s pending list is now empty,
so also assert `PhaseAdvanced`" is a judgment call `decide` makes by reading state — but it never
computes the resulting stack shape itself. `apply` is the single place the push/pop/rewrite
table for `PhaseFrame`/`TurnFrame`/`BattleFrame`/… lives, driven purely by the event it was
handed and the prior `Flow`. This keeps the mechanical bookkeeping ("who goes next", "does a new
frame get pushed") in exactly one place, regardless of how many rules end up deciding *whether*
a transition happens.

**A cascade-resolution step is deliberately not built yet.** Some future facts will only be
decidable once an *earlier* fact in the same command is already settled — e.g. a deck-empty
draw triggers a reshuffle (`RCH-BG-080`), and only the reshuffle's outcome determines what the
subsequent draw yields. When that need arrives, `decide` grows a private loop: compute one fact,
fold it through `apply` against a local, never-externally-visible copy of state, then check
whether another fact is now implied, repeating until nothing more is automatically implied (a
`react(state)` helper, called only by `decide`, is the natural seam for this — and the natural
place the effect/hook system's dispatch, [§8](#8-the-effect--hook-system), eventually plugs in).
`decide`'s public shape (`GameState, Command → events | rejection`) does not change when this is
added — it's an internal-only refinement of `decide`'s body — so nothing here is designed
speculatively ahead of the milestone that actually needs it (M6's setup shuffles at the
earliest, more likely M8's combat hooks). Until then, `decide` stays a single, direct pure
computation, exactly as simple as the naïve version would have been.

---

## 4. State model

State is one big immutable record composed of normalized entity collections plus control state
plus the RNG plus the ruleset config. **All cross-entity relationships are IDs**, looked up in
the collections — never object references. This is what makes the state a serializable snapshot
and keeps replay simple.

```java
public record GameState(
    Entities   entities,     // normalized, flat, ID-keyed collections
    Flow       flow,         // the control state machine (phase/step/turn/interaction stack)
    Rng        rng,          // seeded PRNG, advanced in-state — see §6
    Ruleset    ruleset,      // BG/BW toggle + active variants/options — see §8
    Visibility visibility    // per-entity ownership/secrecy metadata (or derived by projector)
) {}

public record Entities(
    Map<PlayerId, Player>          players,
    Map<PlanetId, Planet>         planets,
    Map<AreaId, Area>             areas,
    Map<UnitId, Unit>             units,
    Map<BaseId, Base>             bases,
    Map<TransportId, Transport>   transports,
    Map<InstallationId, Installation> installations,
    Map<OrderId, Order>           orders,
    Map<AreaId, OrderStack>       orderStacks,     // PLAN-BG-050, EXEC-BG-020
    Map<ResourceCardId, ResourceCard> resourceCards,
    Map<PlayerId, WorkerPool>     workerPools,
    Map<PlayerId, CombatDeck>     combatDecks,     // draw pile + hand + discard (private)
    EventDeck                     eventDeck,       // SET-BG-070: assembled, never reshuffled
    Map<PlayerId, List<EventCardId>> drawnEventCards, // face-down, unread (EXEC-BG-060)
    Map<PlayerId, LeadershipHand> leadership,      // Brood War
    Map<AreaId, GuardToken>       guardTokens,     // Brood War, DEF-BW-*
    ConquestTrack                 conquest
    // ...
) {}
```

Notes:

- **Areas belong to planets by ID; adjacency is a relation, not a pointer.** Two planets are
  adjacent iff a navigation route connects them (`CORE-BG-050`); routes (normal and z-axis) are
  their own entities. Areas within a planet are freely reachable (`CORE-BG-040`) — no
  intra-planet adjacency graph is needed.
- **Control is derived, not stored.** Whether a player controls an area (`CORE-BG-030`) is a
  query over unit/base presence, never a stored field, so it can never drift out of sync.
- **Private collections** (hands, deck order, face-down orders, unread Event cards) live in the
  same state but are stripped by the view projector (see [§6](#6-hidden-information--the-view-projector)).
- Entities are `record`s with no behavior. A `Unit` knows its type and owner and area *by
  value/ID*; it does not know how to move or fight.

---

## 5. The flow machine & interaction model

This is the subsystem the naïve `(state, command) → newState` shape lacks, and the one that
makes battles expressible.

The game has strictly ordered, nested sequences: the round is Planning → Execution →
Regrouping (`RND-BG-020`); Regrouping is 11 ordered steps (`REGR-BW-015`); a Build order is 3
fixed sub-steps (`BLD-BG-020`); a battle is 9 ordered steps (`BTL-BG-010`), each with its own
interleaved decisions. Control state must be **explicit and part of `GameState`**, so that "what
may happen next" is a lookup, not scattered guard logic.

```java
public record Flow(
    Phase          phase,        // PLANNING | EXECUTION | REGROUPING
    PlayerId       firstPlayer,  // rotates each round (REGR ...190 / passing token)
    List<PlayerId> turnOrder,    // clockwise from first player
    PlayerId       activePlayer,
    Deque<Frame>   stack,        // nested resolution frames (the continuation)
    List<InputRequest> open      // outstanding requests the next command must satisfy
) {}

public sealed interface Frame {
    record PlanningFrame(...)   implements Frame {}   // PLAN-BG-020 cycles
    record ExecutionFrame(...)  implements Frame {}   // EXEC-BG-010 turn taking
    record RegroupingFrame(RegroupStep step) implements Frame {}  // REGR-BW-015
    record BuildFrame(BuildSubStep step, PlanetId planet) implements Frame {} // BLD-BG-020
    record BattleFrame(BattleStep step, AreaId contested,
                       List<Skirmish> skirmishes, Side awaiting, ...) implements Frame {} // BTL-BG-010
    record SkirmishFrame(...)   implements Frame {}
    // ...
}
```

How a battle flows through this model, concretely:

1. Player issues `ExecuteOrder(mobilizeOrderId)`. The reducer moves units (`MOB-BG-020` step 1).
   Movement ends in an enemy area (`MOB-BG-010`), so instead of finishing, it **pushes a
   `BattleFrame`** onto the stack and returns an `InputRequest` for the next required decision
   (e.g. start-of-battle abilities, `BTL-BG-030`).
2. Subsequent commands (`UseStartOfBattleAbility`, `ArrangeSkirmishes`, `AssignSupport`,
   `PlaceCombatCards`, …) each satisfy the current open request, advance the `BattleFrame`'s
   `step`, and emit events. Whose input is needed (`awaiting`) alternates per the rules
   (attacker arranges front line `BTL-BG-050`, then support assigned attacker-first
   `BTL-BG-060`, etc.).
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

### Simultaneous secret choices — the commit/reveal primitive

Several moments require players to commit secretly, then reveal together: Leadership selection
(`LEAD-BW-020`), placing combat cards face-down (`BTL-BG-070`), the Event-card play step
(`REGR-BG-140`). This is a reusable frame: collect sealed `Commitment`s from each required
player, and only once all are in does the reducer reveal and resolve them (respecting resolution
order — attacker before defender `BTL-BG-220`, else clockwise from first player). Built once,
used everywhere.

---

## 6. Hidden information & the view projector

The authoritative `GameState` contains everything — all hands, deck orders, face-down order
identities. The engine never ships that to a client. Instead:

```java
PlayerView viewFor(GameState state, PlayerId player);
```

...produces a **redacted** projection: your own hand in full; opponents' hands as counts;
face-down orders in a stack as backs only (faction + placement order are public per
`PLAN-BG-060`, the face is not); unread Event cards as opaque tokens (`EXEC-BG-060`). Events are
redacted the same way before being delivered as per-player deltas.

Two consequences for the rest of the design:

- **Visibility is a projection concern, not a reducer concern.** The reducer operates on full
  state; secrecy is applied on the way out. This keeps rules logic simple and centralizes the
  "who can see what" policy in one place.
- **Randomness must be modeled explicitly** so replay is deterministic despite shuffles. The
  `Rng` is a seeded PRNG carried *in state*; every shuffle/draw consumes from it and advances it
  (`SET-BG-100`, `RCH-BG-080`, the deck reshuffle `RCH-BG-080`). Re-running the same seed and
  the same command log reproduces the game exactly, including which cards were drawn.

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
        commands ──▶ reduce ──▶ {state, events, requests}
                        │
            ┌───────────┴────────────┐
            ▼                        ▼
   append to command log     push onto in-memory
   (durable, re-foldable)     state stack (cache)
            │
            ▼
   fold on load ──▶ rebuild state stack
```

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

`reference/rules.md` interleaves base game (`-BG-`) and Brood War (`-BW-`) with explicit
supersede/replace semantics (a `-BW-` rule marked as replacing a struck-through `-BG-` rule).
The engine mirrors that: `Ruleset` is a config chosen at game creation —

```java
public record Ruleset(boolean broodWar, Set<Variant> variants) {}
// Variant: TEAM_PLAY, GALACTIC_CONQUEST, SURVIVAL, SCENARIO,
//          RANDOMIZED_FACTIONS, NO_LEADERSHIP_CARDS, LARGER_GALAXY, ...
```

Handlers and effects **gate on the ruleset** rather than being branched into a separate code
path. Base-game-only play selects the `-BG-` handler; enabling Brood War selects the `-BW-`
handler where one supersedes it (e.g. `SET-BG-060` → `SET-BW-065`, `GAL-BG-140` → `GAL-BW-145`,
`REGR-BG-010` → `REGR-BW-015`). Team Play, Galactic Conquest, Survival, and Scenario modes
(`VAR-*`, `SCEN-*`) are variant flags that toggle the relevant victory/elimination/setup rules.
This is designed in **now**, while only the base game is implemented, so Brood War merges as data
+ flags rather than a rewrite.

---

## 9. Rule-ID traceability

`reference/rules.md` is meticulously ID-tagged, and every rule is one atomic, enforceable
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
gameServer/
  engine/
    state/         records: GameState, Entities, Flow, Rng, Ruleset, Visibility, entity records
    command/       sealed Command hierarchy + typed Rejection
    event/         sealed Event hierarchy (the deltas)
    reduce/        Decider (decide: rule evaluation -> events|rejection) + Applier (apply: the
                   deterministic event fold -> state) + per-phase/step/frame handlers (§3.1, §5)
    rules/         pure predicates & value calculators (return typed results, cite rule IDs)
    query/         pure reads: adjacency, control, legal targets, order-placement legality
    effect/        hook points + card/keyword/module handler registry
    view/          the per-player view projector (redaction)
    rng/           seeded PRNG
    Engine.java    the facade (reduce / viewFor / legalCommands)
  persistence/     command log + in-memory state-stack cache (behind the facade)
```

Dependency direction: `reduce` depends on `rules`, `query`, and `effect`; `rules` and `query`
depend only on `state`; `effect` handlers depend on `state` + `query` + `rules`. Nothing depends
on `persistence` or `view` except the facade. Entities never depend on anything (pure data).

---

> The staged, milestone-by-milestone plan for **building** this architecture — where to start,
> what order to implement subsystems in, and why — lives in a separate document:
> [`implementation-plan.md`](implementation-plan.md).
