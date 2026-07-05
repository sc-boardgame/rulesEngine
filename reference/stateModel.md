Reformatted, consistent-format pass over `statePlanning.md`. Same content, one notation
throughout (Java record / sealed interface pseudocode), no stray comments. `statePlanning.md` is
left untouched.

## Id & ownership conventions

- Every id is fixed at creation and never regenerated; it resolves through a static catalog to
  its immutable facts (owner, type, printed values). Ids are opaque keys, never parsed.
- `PlayerId` = the leader's name (e.g. `kerrigan`). A player is identified by the leader they
  are playing.
- For `Unit`, `Order`, `Base`, `Transport`: owner is permanently bound to the id via catalog,
  except `Unit.controller`, which is explicit mutable state (Mind Control, `KEY-BW-260`).
- For Combat/Technology cards: ownership is not id-bound. These cards live entirely in per-player
  zones on `Player`, so ownership is expressed by which player's collection currently holds the
  id — a card never crosses into a zone that isn't owned by exactly one player.
- Event cards are the exception: they pass through zones that belong to *no* player (the shared
  deck, the shared discard pile, the common play area — see `## Event Card`), so they get their
  own top-level entity map instead of living on `Player`.

## GameState

```java
record GameState(
    Flow flow,
    Rng rng,
    Ruleset ruleset,

    Map<PlayerId, Player> players,
    Map<PlanetId, Planet> planets,
    Map<RouteId, NavigationRoute> routes,
    Map<UnitId, Unit> units,
    Map<OrderId, Order> orders,
    Map<BaseId, Base> bases,
    Map<TransportId, Transport> transports,
    Map<AreaResourceCardId, ResourceCard> resourceCards,
    Map<EventCardId, EventCard> eventCards,
    List<EventCardId> eventDeck
) {}
```

No `activePlayer` field: it's always exactly whatever the top of `stack` names as current, so storing it separately would be a second copy of a fact the frame already owns, kept in sync only by convention. "Whose command is legal next" is derived by reading `stack`'s head, not stored.

No `phase` field either, for the same reason: the root frame of `stack` is always exactly one of `PlanningFrame`/`ExecutionFrame`/`RegroupingFrame` (everything else nests under one of those — see Deferred, below), which already maps 1:1 onto `RND-BG-020`'s three phases. "What phase is it" is read off `stack`'s root, not stored separately.

## Flow

The control state machine: the seating order and the nested resolution stack, grouped into its
own record because these fields change together and are read together by every phase/turn
transition — keeping them off `GameState` directly means a frame push/pop never has to restate
the unrelated entity maps just to build the next state. `rng` stays a sibling of `flow` on
`GameState` rather than living inside it: randomness steps for reasons entirely orthogonal to the
frame stack's shape (e.g. a shuffle deep inside a nested `BuildFrame` doesn't change `stack` at
all), so it isn't part of "control flow" in the sense this record captures.

`firstPlayer` rotates each round (`REGR-BG-190`, passing to the player on the left) — genuinely
stateful once player elimination (`WIN-BG-090`) can skip seats, so it can't be recomputed from
`round` by formula. `round` itself isn't read by any base-game rule; it's carried for `SCEN-BW-050`
(Brood War scenarios that last a fixed number of rounds).

```java
record Flow(
    int round,
    PlayerId firstPlayer,
    List<PlayerId> turnOrder,
    List<Frame> stack
) {}
```

`stack` is the flow machine's continuation — its head is the frame currently being resolved.
Pushing a frame means "to finish resolving what's on top, this sub-thing must resolve first";
popping means that sub-thing is done, for good, and control returns to whatever is beneath it.

```java
sealed interface Frame {
    record PlanningFrame(List<PlayerId> pending) implements Frame {}
}
```

No `InputRequest`/"awaiting" type either, and no field on `GameState` to hold one: every
consumer that needs to know what's legal next already has full read access to `stack` and the
entity maps directly (`decide`, `legalCommands`), so a stored "awaiting X" marker would just be a
second copy of a fact those predicates already determine on demand. Clients never consult `stack`
at all — they only ever see emitted events and whatever `legalCommands` returns for them — so
there's no legitimate consumer on that side either that a translation type would serve.

`PlanningFrame.pending` is the flat, repeating cycle of whose turn is next (four orders per
player, clockwise) — an independent schedule, because nothing else in state records "who still
owes a placement" the way it does for, say, Execution's remaining orders (those are already
implied by which `Order`s exist, so that phase's frame won't need a `pending` list of its own).
There is no separate `TurnFrame`: a frame names its own current player directly
(`pending.get(0)` here), rather than restating the same fact as a second frame layered on top.

### Deferred (later milestones)

- `ExecutionFrame` — a cursor only (`current: PlayerId`); "who still has orders" is a query over
  `orders`, not a stored roster (`EXEC-BG-*`).
- `BuildFrame` — a monotonic sub-step cursor (`step` enum, 3 fixed steps, no reordering) for one
  player's one Build order, nested under `ExecutionFrame` (`BLD-BG-020`/`030`).
- `RegroupingFrame` — a monotonic step cursor over the fixed step order (`REGR-BG-010`).
- `BattleFrame` / `SkirmishFrame` — step cursor plus `awaiting: Side` (attacker/defender
  alternation), per `BTL-BG-010`.
- A reusable simultaneous commit/reveal frame (Leadership picks, face-down combat cards,
  Event-card play) — collects sealed submissions from an outstanding *set* of players (order of
  submission doesn't matter) and only resolves, in a fixed order, once every required player has
  committed.

## Rng

```java
record Rng(long seed, long state) {}
```

The seeded PRNG carried in state, so every random outcome (shuffles, Event/Combat draws, deck
reshuffles) replays exactly from the same seed and command log. `seed` is the original game seed,
kept for the record; `state` is the current internal generator state. Only rule evaluation ever
steps it — the resulting snapshot rides forward on whichever event reports the random outcome it
produced, so applying that event is just installing the snapshot, never calling the generator
itself.

## Ruleset

```java
record Ruleset(boolean broodWar, Set<Variant> variants) {}

enum Variant {
    GALACTIC_CONQUEST,           // VAR-BG-010..040
    TEAM_PLAY,                   // VAR-BG-050..140
    RANDOMIZED_FACTIONS,         // VAR-BW-160 (Brood War optional)
    DISPOSABLE_SPECIAL_ORDERS,   // VAR-BW-170 (Brood War optional)
    MORE_STARTING_PLANET_TOKENS, // VAR-BW-180 (Brood War optional)
    LARGER_GALAXY,               // VAR-BW-185 (Brood War optional)
    NO_LEADERSHIP_CARDS,         // VAR-BW-190 (Brood War optional)
    SURVIVAL,                    // VAR-BW-200 (Brood War game mode)
    SCENARIO                     // SCEN-BW-* (Brood War game mode)
}
```

Resolved open gap. `reference/rules.md` interleaves base-game text that is struck through but
still governs base-only play with the Brood War rule that supersedes it — e.g. `SPO-BG-020`/
`SPO-BG-030` (special-order placement gated by R&D modules, no special orders in round 1) versus
`SPO-BW-025`/`SPO-BW-035` (any number of special orders, gated instead by the Special Order Pool).
Which text governs is not derivable from anything else in state — it is a choice made once, at
game creation, exactly like a real table deciding "are we playing with the expansion" before the
first card is dealt. `decide` must read it on every command that touches a superseded rule, and
re-folding the command log must resolve it the same way every time, so it has to be a stored,
replayed fact rather than an argument passed in from outside — the same reasoning that puts `rng`
in state rather than treating it as an ambient service.

`ruleset` sits as a top-level sibling of `flow` and `rng`, not nested inside `Flow`: unlike
`round`/`firstPlayer`/`turnOrder`/`stack`, it never changes once the game starts, so it shares no
lifecycle with the fields `Flow` groups together — unlike `rng`, which is also a fixed-since-creation
choice in the sense that a game commits to a seed once but steps its `state` field on nearly every
random rule; `ruleset`'s fields never step at all, they are read-only for the life of the game (a
sibling of `rng` for the same "orthogonal to control flow" reason `rng` itself isn't nested in
`Flow`).

`broodWar` is a plain `boolean` rather than folded into `variants` because it isn't optional in the
same sense — it's the base ruleset switch every `-BG-`/`-BW-` supersede pair in `rules.md` keys off,
whereas `variants` are all genuinely optional add-ons layered on top of whichever base is chosen.
`variants` is a `Set` because multiple can combine (`VAR-BG-040`: Galactic Conquest plus Team Play).
Two constraints from `rules.md` are deliberately **not** encoded in the type — `VAR-BW-210`
(`SURVIVAL`/`SCENARIO` can't combine with each other or with the `VAR-BW-160`..`190` optional
rules, and `broodWar` must be `true` for any `VAR-BW-*` flag to be set at all) — these are exactly
the kind of cross-field legality `decide`/setup validation exists to check, the same way an
`Order`'s legality is a query over state rather than a type-level guarantee; a `Ruleset` value that
violates them is illegal input, not an unrepresentable one, consistent with how the rest of this
model prefers plain data plus a validating predicate over an over-constrained type.

## Player

```java
record Player(
    PlayerId id,
    int conquestPoints,
    WorkerPool workerPool,
    Map<BuildingType, Integer> buildingLevels,
    Map<ModuleType, Integer> moduleCounts,
    List<CardId> combatCardDrawPile,
    Set<CardId> hand,
    Set<CardId> discardPile,
    Set<CardId> technologyDeck,
    Set<CardId> playAreaTechnologies
) {}

record WorkerPool(
    int available,
    int unavailable,
    Map<ResourceCardId, Integer> working
) {}
```

## Card

```java
record CardId(int index) {}
```

Resolved open gap. `CardId` was already used throughout `Player` (`combatCardDrawPile`, `hand`,
`discardPile`, `technologyDeck`, `playAreaTechnologies`) but never given its own section. It is a
direct, opaque catalog key — every Combat and Technology card is individually unique (no two
cards share identical printed values, even when several carry the same printed name), so `CardId`
resolves through the static card catalog to a `CardDef` (catalog data, not modeled here: cost,
combat values, printed name, ability text). This is the same id/catalog split as `Unit`/`Order`/
`Base`/`Transport`, and it needs no `GameState` map of its own for the same reason noted in
"Id & ownership conventions" above: ownership isn't id-bound for these cards, it's expressed by
which player's zone currently holds the id, so the id only ever appears as an element of the
`List`/`Set<CardId>` fields already on `Player` — there is nothing left for a top-level
`Map<CardId, Card>` to hold. (Contrast `EventCard`, which does need one, because two of its
locations belong to no player.)

`CardDef` carries a `techName` field — the printed name shared by every card of a named technology
(e.g. every "Battlecruiser" Technology card). It is a **non-implying bundling tag**: `RCH-BG-050`'s
"buy one technology, gain all Technology cards of that same name" is the only rule allowed to key
off it. Nothing else may infer shared behavior from two cards having the same `techName` — same
name never implies same cost, combat values, or effect text, so no code should group cards by it
for any other purpose.

```java
// Catalog data (part of CardDef, not GameState) — sketched here because RCH-BG-060's purchase
// handler branches on it directly.
sealed interface TechnologyOutcome {
    record JoinsCombatDeck() implements TechnologyOutcome {}
    record PermanentPlayAreaEffect() implements TechnologyOutcome {}
}
```

A purchased Technology card's `CardDef` carries one `TechnologyOutcome`, mirroring how
`EventCardLocation` (below) is a sealed interface rather than a boolean, because "how do I file
this card" is exactly a two-way sum type, not a flag: `RCH-BG-060` defaults every purchased
Technology card to `JoinsCombatDeck` (moved into `Player.combatCardDrawPile`, shuffled in per
`RCH-BG-070`, and thereafter indistinguishable from a plain Combat card) **unless the technology
instructs otherwise**, in which case it is `PermanentPlayAreaEffect` and moves into
`Player.playAreaTechnologies` instead, face-up, never entering the Combat deck at all. This is
catalog data, not state, because it's a fixed printed fact about the card ("this technology is
permanent") true regardless of which game it's played in — only *which* `CardId`s a player has
purchased (and therefore which zone holds them right now) is per-game state, already captured by
`Player`'s existing fields.

## Unit

```java
record Unit(
    UnitId id,
    PlayerId controller,
    PlanetId planet,
    int areaIndex
) {}
```

## Order

```java
record Order(
    OrderId id,
    PlanetId planet,
    int stackIndex
) {}
```

## Base

```java
record Base(
    BaseId id,
    PlanetId planet,
    int areaIndex
) {}
```

## Transport

```java
record Transport(
    TransportId id,
    RouteId route
) {}
```

## Planet

```java
record Planet(
    PlanetId id,
    PlayerId inPlayerHand,
    List<Depletion> depletion
) {}

enum Depletion { NONE, PARTIALLY_DEPLETED, FULLY_DEPLETED }
```

## Galaxy

```java
enum Side { NORTH, EAST, SOUTH, WEST }

record RouteEndpoint(PlanetId planet, Side side) {}

sealed interface NavigationRoute {
    record NormalRoute(RouteId id, RouteEndpoint a, RouteEndpoint b) implements NavigationRoute {}
    record ZAxisRoute(RouteId id, RouteEndpoint majorEnd, RouteEndpoint minorEnd) implements NavigationRoute {}
}
```

## Resource Card

```java
sealed interface ResourceCardId {
    record AreaResourceCardId(PlanetId planet, int areaIndex) implements ResourceCardId {}
    record PermanentResourceId(PlayerId owner, int index) implements ResourceCardId {}
}

record ResourceCard(
    AreaResourceCardId id,
    Optional<PlayerId> owner
) {}
```

`PermanentResourceId` carries `owner` directly - no catalog lookup needed for it. Only its
`resourceType` (mineral/gas) is resolved via catalog, and it has no `GameState` entry at all; it
only ever appears as a key in `WorkerPool.working`.

## Event Card

```java
record EventCard(EventCardId id, EventCardLocation location) {}

sealed interface EventCardLocation {
    record DrawnUnread(PlayerId player) implements EventCardLocation {}
    record InPlayArea(PlayerId player) implements EventCardLocation {}
    record InCommonPlayArea() implements EventCardLocation {}
    record Discarded() implements EventCardLocation {}
}
```

`GameState.eventDeck` is the shared, ordered draw pile (drawn from the top; order matters for
`WIN-BG-060`'s "top card is Stage III" check). Every Event card *not* currently in the deck has an
entry in `eventCards` instead, naming exactly where it is:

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

Unlike Combat/Technology cards, Event cards need this top-level treatment because two of their
locations (`InCommonPlayArea`, `Discarded`) belong to no player — they don't fit "a card lives in
exactly one player's zone," so they can't be modeled as `Set<EventCardId>` fields on `Player` the
way Combat/Technology cards are.

## Deferred (Brood War / M12)

- `Leadership` cards may grant a player an additional `PermanentResourceId` - derived from
  `LeadershipHand` state (once modeled) plus a card -> resource catalog; no state-shape change
  needed here when it lands.
- Mind Control may need `Unit` to track an `originalOwner` alongside `controller`
  (`KEY-BW-260`: a mind-controlled unit still draws from its original owner's combat deck).
- Installations, Leadership hands, Guard tokens - not modeled yet.
