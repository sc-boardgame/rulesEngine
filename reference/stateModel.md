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
- For cards: ownership is not id-bound. Cards live in per-player zones on `Player`, so ownership
  is expressed by which player's collection currently holds the id.

## GameState

```java
record GameState(
    List<PlayerId> turnOrder,
    PlayerId activePlayer,

    Map<PlayerId, Player> players,
    Map<PlanetId, Planet> planets,
    Map<RouteId, NavigationRoute> routes,
    Map<UnitId, Unit> units,
    Map<OrderId, Order> orders,
    Map<BaseId, Base> bases,
    Map<TransportId, Transport> transports,
    Map<AreaResourceCardId, ResourceCard> resourceCards,
    List<EventCardId> eventDeck
) {}
```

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
    Set<CardId> playAreaTechnologies,
    Set<EventCardId> drawnEventCards,
    Set<EventCardId> playAreaEventCards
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

## Deferred (Brood War / M12)

- `Leadership` cards may grant a player an additional `PermanentResourceId` - derived from
  `LeadershipHand` state (once modeled) plus a card -> resource catalog; no state-shape change
  needed here when it lands.
- Mind Control may need `Unit` to track an `originalOwner` alongside `controller`
  (`KEY-BW-260`: a mind-controlled unit still draws from its original owner's combat deck).
- Installations, Leadership hands, Guard tokens - not modeled yet.
