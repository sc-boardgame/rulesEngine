# BW11 (part) — Zerg Stage III Leadership cards

> **Scope:** the four Zerg Stage III Leadership cards of `docs/brood-war-plan.md`'s BW11 — The
> Overmind's *The Swarm Flies* and *Teeming Spawn*, Kerrigan's *Subtle Influence* and *Deathblow*.
> Terran and Protoss Stage III cards are parallel work in separate branches; BW11's Brood War Event
> cards are out of scope here.
>
> **Exit:** each of the four cards has `Decider` tests for its reveal-time resolution and, where it
> arms a later effect, for that effect inside its phase and for its expiry.

---

## 1. Rules

`LEAD-BW-050` (a Leadership card's one-time effect resolves when revealed). Also touched without
changing their meaning: `BLD-BG-*` (Teeming Spawn's Build order runs the ordinary sub-steps),
`EXEC-BW-055`/`SPO-BW-037` (Deathblow's override bypasses the Special Order Pool), `PLAN-BG-040`
(Subtle Influence's cap is one more placement check).

## 2. Shared plumbing (for the Terran/Protoss Stage III work to reuse)

- **`Player.armedLeadershipCards : PMap<LeadershipCardId, ArmedLeadershipEffect>`.** `Flow.round`
  never advances, so "during the next Planning/Action Phase" can't be keyed by round. A revealed
  card instead *arms* an entry carrying an `ArmedLeadershipEffect.Window`
  (`NEXT_PLANNING_PHASE`/`NEXT_ACTION_PHASE`) and an optional planet set
  (`Event.LeadershipCardArmed`). `Decider.decide` post-processes every batch: one containing
  `ExecutionPhaseBegan` expires every `NEXT_PLANNING_PHASE` entry, one containing
  `RegroupingPhaseBegan` expires every `NEXT_ACTION_PHASE` entry, via one
  `Event.ArmedLeadershipCardsExpired` naming the cards. The rule ("which entries die now") is
  evaluated in `decide`; `apply` only removes what the event lists. New windows are one enum
  constant plus one trigger in `Decider.appendArmedLeadershipExpiry`.
- **Commit-time targets.** Following Emperor Arcturus I, a card's targets ride on
  `ChooseLeadershipCard.resolution` (`LeadershipCardResolution.DestroysTransports`/`ChoosesPlanet`),
  validated at commit and re-checked at reveal; a target that stopped qualifying resolves to
  nothing rather than refusing the (possibly another player's) revealing command.
- **`MayExecuteRevealedOrdersAsSpecialNextActionPhase(OrderType asType)`** is generic over the
  type, so any "execute your orders as special X orders" card can reuse it.
- **`LeadershipChoiceQuery.leadershipBuildOrder`** — a synthetic `OrderId` (index −1) for a Build
  order no token backs, plus `Event.LeadershipBuildOrderFinished` to pop its frame.

## 3. The cards

| Card | Effect variant | Resolution |
|---|---|---|
| The Swarm Flies | `DestroysUpToOneEnemyTransportPerRoute` | At reveal, `TransportDestroyed` for each named enemy transport still on the board (at most one per route, none of the holder's own). |
| Teeming Spawn | `ExecutesBuildOrderOnAnyPlanetThenRetrievesWorkers` | Deferred until every other revealed card has resolved, then `BuildingStarted` for the synthetic order at the first reachable sub-step (or `WorkersRetrieved` at once if none). The Build frame sits above the `RegroupingFrame`; its last `PassBuildStep` emits `LeadershipBuildOrderFinished` + `WorkersRetrieved`. |
| Subtle Influence | `CapsOpponentOrdersOnChosenPlanetNextPlanningPhase(1)` | If the holder still has more units on the planet than each other player, arms the planet for the next Planning Phase; `PlaceOrder` then refuses an opponent already at the cap there (`OpponentOrderCapReached`). |
| Deathblow | `MayExecuteRevealedOrdersAsSpecialNextActionPhase(MOBILIZE)` | Arms for the next Action Phase; `ExecuteOrder(…, Optional.of(MOBILIZE), true)` on any revealed order of the holder executes it as a special Mobilize (`OrderExecutedAsSpecialByLeadershipCard` sets the frame's `starTreatedAsSpecial`); the token returns to unused supply, never to the pool. |

## 4. Known simplifications and open seams

- Targets are picked at commit time, before other cards reveal. A card revealed earlier in the
  same batch can change the board (e.g. move a transport); the re-check at reveal keeps this
  sound but can't let the player re-aim.
- *Return To Aiur* (Protoss Stage III) grants transport immunity. Whichever of the two branches
  merges second must add that check at The Swarm Flies' destruction site
  (`LeadershipDecider.resolveSwarmFlies`).

## As implemented

Shipped as described above. Tests: `LeadershipDeciderZergStageThreeTest` (decider),
`ZergStageThreeLegalCommandsTest` (legal commands), `LeadershipStageThreeApplierTest` (apply folds),
`GameStateSerializationTest` (round trip). `CATALOG_SCHEMA_VERSION` 69→70.
