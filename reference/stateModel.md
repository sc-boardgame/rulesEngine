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
