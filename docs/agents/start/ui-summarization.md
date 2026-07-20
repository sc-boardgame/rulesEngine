# Project summary for UI client work

You're building a UI client for a digital implementation of *StarCraft: The Board Game*
(Fantasy Flight, 2007) plus its *Brood War* expansion. This doc summarizes the rules-engine
project you'll be integrating against — read it before diving into `docs/architecture.md` or
`docs/rules.md` directly, since it filters those down to what a client author specifically
needs to know.

## The most important fact: there is no server yet

**This repository is the rules engine only.** There is no networking layer, no persistence
backend, no HTTP/WebSocket API, and no UI — none of that infrastructure has been built. The
engine is designed *as if* it will later be wrapped by a multiplayer server (every architectural
decision assumes that future), but the wrapping itself doesn't exist. Concretely:

- There is no endpoint to call, no wire protocol, no serialization format decided for
  client↔server traffic.
- Nothing here tells you how a UI process would actually talk to a running engine instance —
  in-process embedding, a future HTTP/WebSocket server, RPC — that's undecided on purpose
  (`docs/architecture.md §11`, "Explicitly out of scope") because it has no good answer until a
  client project exists to force the decision.
- Treat everything below as **architectural/conceptual grounding** — the shapes and contracts a
  future integration will be built around — not as an integration guide with real endpoints to
  hit today.

If your task is to start scaffolding a UI, the productive move right now is understanding the
engine's contracts well enough to design around them, and flagging to the user where the actual
transport/integration layer needs to be designed — not assuming one already exists.

## What the engine is

A standalone, deterministic rules engine: a pure, self-contained core with no I/O. It's modeled
as a state machine — `GameState` is a big immutable data record, `Command`s are inputs, and the
engine produces `Event`s (what happened) plus a new `GameState`. Given the same starting state
and the same sequence of commands, it always produces the same result — this determinism is
non-negotiable and everything else is built to preserve it.

## The one entry point: `Engine`

Everything a client (or a future server wrapping the client) touches goes through one facade:

```java
public interface Engine {
    ReduceResult reduce(GameState state, Command command);
    PlayerView viewFor(GameState state, PlayerId player);
    List<Command> legalCommands(GameState state, PlayerId player);
}
```

- **`reduce(state, command)`** — apply one command, get back `{state, events}` (or a typed
  rejection). This is the only way state advances.
- **`legalCommands(state, player)`** — every command a given player may issue right now. This is
  the mechanism a UI uses to know what buttons/actions to offer — not by re-deriving game logic
  on the client side. Treat it as your primary source of "what can this player do right now."
- **`viewFor(state, player)`** — a redacted snapshot of the entire game state for one player,
  with hidden information (opponents' hands, face-down orders, unread Event cards, etc.)
  stripped. Important: this is scoped to **bootstrap and reconnection only** — the moment a
  client has no prior event history to build its view from. It is *not* meant to be re-polled
  after every command.

## How a client is expected to stay in sync

Once bootstrapped via `viewFor`, a client is expected to update its local view purely by
consuming the **events** that `reduce` emits — not by diffing two state snapshots, and not by
re-fetching a fresh `viewFor` after every action. This matters because:

- Events are the reified *facts* of what happened ("unit moved A→B", "combat card revealed",
  "base destroyed") — a diff between two states can't distinguish "moved" from "destroyed then
  recreated," so events are the only reliable channel for animating/reflecting change.
- Both events and `legalCommands` are redacted per-viewer through the same projector as
  `viewFor`, so there's exactly one place "who can see what" is decided — a client never needs
  its own hiding logic.
- There is currently no defined transport for *how* those events reach a client process (see
  above) — but the shape a client will eventually consume is: an initial `PlayerView`, then a
  stream of per-player-redacted `Event`s.

## One command does not mean one atomic UI turn

Some commands resolve instantly; others open a multi-step interactive sequence with several
follow-up commands from one or both players before anything is "done." The clearest example is
combat: a single `Mobilize` order that ends in an enemy area can kick off a nine-step battle
sequence (`BTL-BG-010`) with decisions interleaved between attacker and defender — arranging
skirmishes, assigning supporting units, placing combat cards face-down, revealing, resolving
splash damage, resolving retreats. Likewise a Build order has three fixed sub-steps.

Practically: a UI can't assume "send command → done, next turn." It needs to be built around
"send command → get events → call `legalCommands` again for whoever needs to act next," possibly
several times in a row, possibly alternating between players, before a given order is fully
resolved. The engine tracks exactly where it is mid-resolution internally (a stack of nested
"frames"), but a client never reads that structure directly — it only ever sees emitted events
plus whatever `legalCommands` currently offers the player it's asking about.

## Rejections are typed and explain themselves

If a command isn't legal, the engine returns a typed `Rejection`, not a bare boolean — e.g.
`NoFriendlyPresence(ruleId)`, `UnitLimitExceeded(area, ruleId)`. Every rule in the game has a
stable ID (like `PLAN-BG-040`, `BTL-BG-010`) defined in `docs/rules.md`, and rejections carry the
ID of the rule that refused the command. A UI can use this to show a specific, correct reason a
move was illegal rather than a generic "invalid move" — useful for good error messaging without
the client needing its own copy of the rulebook.

## Hidden information & redaction

The authoritative `GameState` contains everything, including things a given player must never
see: opponents' hands, face-down order identities, unread Event cards, deck order. The engine
never exposes raw `GameState` to a client. Whatever a client sees — via `viewFor` or via events —
has already been redacted for that specific player. Notably: face-down order tokens reveal their
owning faction and stack position (public per the rules) but never their type, not even to the
order's own owner, until it's executed — this mirrors the physical board game where you can't
peek at your own face-down token either.

## Static/reference data: the catalog

Printed, game-invariant facts (a unit's stats, a card's cost and ability text, a planet's layout)
live in a separate, non-serialized **catalog**, not in `GameState` — `GameState` only holds ids
that resolve into the catalog. This split matters for a UI because:

- Game state only ever references catalog entries by opaque id (e.g. a `CardId`); a client needs
  the catalog itself to render "what is card 47" (name, cost, text, art reference).
- The catalog is meant to be exported once as JSON (`CatalogExporter` → `catalog.json`,
  schema-versioned) and consumed independently of any particular match — it's the same for every
  game regardless of ruleset (base game vs. Brood War only changes which *rule text* governs, not
  which components exist). A UI would fetch/bundle this once, not per-game.
- As of the current milestone, the catalog only carries card/unit/planet cost and definition data
  needed so far — it grows incrementally as later milestones need more fields. Don't assume it's
  complete; check what's actually exported before building against a field.

## Expect gaps in what's currently implemented

The engine is being built incrementally against a milestone roadmap (`docs/implementation-plan.md`),
so at any given point large parts of the rulebook may not yet be reachable through `Engine` —
whole order types, phases, or the Brood War expansion may still be unimplemented. Don't assume a
fully-playable backend exists to integrate against. If you're scaffolding UI now, build against
the stable *contracts* (`Engine`'s three methods, the event/rejection/view shapes, the catalog
export shape) rather than against full gameplay coverage, and check
`docs/implementation-plan.md` for what's actually built before assuming a given order type or
phase is reachable.

## Where to go for more detail

- `README.md` — the short pitch and the `Engine` interface itself.
- `docs/architecture.md` — the full design: state model (§4), the flow/frame stack that models
  multi-step resolutions (§5), hidden information & the view projector (§6), persistence (§7),
  the catalog export contract (§11, most relevant to a client author).
- `docs/rules.md` — every individual game rule, ID-tagged; useful when you need to know exactly
  what a given rule ID (seen in a `Rejection`) means.
- `docs/implementation-plan.md` — the milestone roadmap; tells you what's actually built right
  now versus still planned.
