# BW12/BW13 — Optional rules and game modes

Scope: `VAR-BG-010`…`140` (base game's M12) and `VAR-BW-150`…`210`. Scenario mode is BW14. The
client contract is `docs/api-reference.md` §3.20.

## As implemented

- `Ruleset.violation(playerCount)` is the one place that knows which options go together. The server
  asks it before a game exists; `GameState.newGame` throws for a ruleset that fails it.
- `VariantQuery` holds one question per rule ("are conquest points gained at all"), so deciders
  never test for a flag themselves. `VariantDecider` holds what Galactic Conquest and Survival add.
- Teams are derived from the seats, not stored: with `n` players, seat `i` is in team `i % (n / 2)`,
  which is exactly `VAR-BG-070`'s seating.
- A random faction deal happens before anybody can act, so `Decider.opened` folds Setup's opening
  steps for `viewFor`/`legalCommands` on a brand-new game.
- Survival's resource tokens are owed during the Regrouping Phase (`TakeOwedResourceTokens`), since
  a conquest point can be earned where no choice can be asked for. Step 10 waits for them.

## Fixed on the way

- `WIN-BG-110`/`120` looked for a seat called "aldaris", which no real game has. Aldaris is now found
  by faction, so opponents need 20 points and he wins the End-game Victory.
- The roster of players who may take Storage Facilities' tokens never reached the Regrouping frame.
- A card drawn by Accelerated Progress that can't be executed left its holder without a legal move.
  He may now pass it up (`DeclineEventCards`).
- Everybody left losing his last piece at once left a game nobody could finish; they share the win.

`VariantPlayoutTest` plays whole random games with every option and the main combinations.
