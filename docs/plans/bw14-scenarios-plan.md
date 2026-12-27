# BW14 — Scenarios

Scope: the four scenarios printed in the Brood War rulebook (pp. 13–16), `SCEN-BW-010`…`090` for all
of them and `SCEN-BW-100`…`590` for The Quest for Uraj & Khalis, Eye of the Storm, Desperate
Alliance and Trump Card. The client contract is `docs/api-reference.md` §3.21.

## As implemented

- Every scenario is its own `Variant`; a game has at most one, and nothing else with it
  (`Ruleset.violation`). There is no separate framework plus content: `ScenarioDef` holds what two or
  more scenarios share (factions, teams, map, forces, Event deck, round limit), `Scenarios` the data,
  and rules only one scenario has are questions on `ScenarioQuery`.
- The printed maps are pairs of planet sides that touch, read off the drawings. `ScenarioRulesTest`
  holds them to the galaxy's geometry.
- Setup reuses the ordinary steps. The map is laid out by itself; what is left to the players is the
  areas for their pieces, one `Frame.PendingStartingForce` at a time, in play order.
- Teams go by faction, not by seat, and `PlayersSeated` puts the players in play order once every
  faction is chosen.
- The victory of a scenario is checked after every command, but never inside a battle.
- Trump Card's Overmind, whom nobody plays, is a player without a seat: in `GameState.players`, so
  that his pieces, workers and cards need no second model, but not in `Flow.turnOrder`, so that nothing
  that goes around the table reaches him. `ScenarioQuery.withUnplayedOvermind` adds him where he takes
  part, and `actingAs` says when Raynor's seat decides for him. His turn is an `ExecutionFrame` with real
  orders on top of the `PlanningFrame`, so it needs no commands of its own.
- `Flow.round` was never increased before; `PlanningPhaseBegan` now carries the round.

## Readings of the rules

- "May choose not to" destroy a teammate's base or take his cards (`SCEN-BW-120`): never happens, as
  nobody has a reason to want it.
- A hero placed at the start does not trigger what his Leadership card does on being placed.
- Desperate Alliance: "executes one" Event card is taken literally, so `DeclineEventCards` is refused.
  The bridge also closes retreats across it. Bunker repair works once per special Research order.
- Trump Card: a goal is reached the moment the board shows it, also in the middle of a Mobilize
  order. A Confederate base that flies off Dylar IV counts as destroyed. If two players reach their
  goals at one stroke, play order decides. Losing the hero elsewhere leaves the Psi Emitter there for
  good. The Overmind's figures are still limited by what is in the box.

`ScenarioPlayoutTest` plays whole random games of every scenario and player count.
