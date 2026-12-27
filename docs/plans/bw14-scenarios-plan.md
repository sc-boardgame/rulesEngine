# BW14 — Scenarios

Scope: the four scenarios printed in the Brood War rulebook (pp. 13–16), `SCEN-BW-010`…`090` for all
of them and `SCEN-BW-100`…`470` for The Quest for Uraj & Khalis, Eye of the Storm and Desperate
Alliance. Trump Card (`SCEN-BW-500`…`590`) is still to come. The client contract is
`docs/api-reference.md` §3.21.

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
- `Flow.round` was never increased before; `PlanningPhaseBegan` now carries the round.

## Readings of the rules

- "May choose not to" destroy a teammate's base or take his cards (`SCEN-BW-120`): never happens, as
  nobody has a reason to want it.
- A hero placed at the start does not trigger what his Leadership card does on being placed.
- Desperate Alliance: "executes one" Event card is taken literally, so `DeclineEventCards` is refused.
  The bridge also closes retreats across it. Bunker repair works once per special Research order.

`ScenarioPlayoutTest` plays whole random games of every scenario and player count.
