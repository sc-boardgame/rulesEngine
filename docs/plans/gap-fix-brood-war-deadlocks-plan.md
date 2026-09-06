# Gap-fix plan: three Brood War positions where nobody has a legal command

Not a numbered milestone from `docs/implementation-plan.md` or `docs/brood-war-plan.md` — this doc
records three **hard deadlocks** reported against the shipped Brood War code (`rulesEngine#27`,
found by driving the `ai` repo's reflex bots over 40 seeds, and reported live as `ui-browser#68`).
In each, `Engine.legalCommands(state, player)` returned an empty list for *every* seat: nobody
could act and the game could not progress. The same 40 seeds under the base game deadlock zero
times; all three positions are Brood War-only.

Two of the three are fixed here. The third is a genuine rules question and is left open — see
"Still open" at the bottom.

## 1. A Leadership-card roster nobody can answer (`REGR-BW-107`, `LEAD-BW-030`)

**The position.** `Frame.RegroupingFrame[step=CHOOSE_LEADERSHIP_CARDS]` carrying
`PendingLeadershipChoice[stage=III, awaiting=[every seat]]`, with no `ChooseLeadershipCard` legal
for anyone. 16 of 40 seeds.

**Why.** `Catalog.leadershipCards` carries all 42 printed cards, but
`LeadershipCardOfferingQuery.isOffered` only offers a card whose own effect variant
`LeadershipDecider#resolveEffect` can already resolve — the deliberate "authored so far" gate that
lets the catalog run ahead of the milestones. **No Stage III card is authored yet** (BW11): every
one carries no effect and neither the Special Victory nor the Hero trait, so `isOffered` rejects
all twelve, for every faction. `LEAD-BW-030`'s step nonetheless opened a roster over every
non-eliminated seat, and a `PendingLeadershipChoice` is drained only by `ChooseLeadershipCard`
commands that could never be offered. Nothing else is legal during that step.

**As implemented.** `LeadershipChoiceQuery.awaitingChoiceFor(state, catalog, stage)` is now the one
definition of who a roster awaits: a seat that is not eliminated, does not already hold a card for
`stage`, and whose faction has at least one `stage` card `isOffered` accepts. Both step
implementations gate on it —

- `RegroupingDecider` via `needsChoiceThisRegroupingPhase`, which now requires that set to be
  non-empty, so a stage no seat can answer **skips the step** and falls through to
  `GAIN_CONQUEST_POINTS` exactly as `LEAD-BW-030`'s "already chosen" skip does;
- `SetupDecider.resolveLeadershipChoiceStep` carries the same guard for `SET-BW-075`. Unreachable
  today (every faction has offerable Stage I cards), so it changes no real game; it is there so the
  two step implementations state the same rule rather than one of them relying on the other's data.

`LeadershipDecider.openChoice` builds `Event.LeadershipChoiceOpened.awaiting` from the same query,
so a partially-answerable stage opens a roster for exactly the seats that can answer it. Excluding
a seat that has already chosen for the stage is what keeps that case idempotent: without it, a
roster opened for a subset would re-open the next round and ask the seats that already answered for
a second card of the same stage.

**The behaviour this does not change.** Nothing about which cards are offered, and nothing about
the base game (`needsChoiceThisRegroupingPhase` still returns false before it looks at anything
else). When BW11 authors the Stage III effects, `isOffered` starts accepting them and the step
opens on its own — no further edit here.

## 2. A retreat with no destination that admits the whole stack (`BTL-BG-300`/`310`, `UNIT-BW-015`)

**The position.** `Frame.BattleFrame[step=RESOLVE_RETREATS]` with a `Retreat` owed and every
candidate destination refused. 1 of 40 seeds (seed 3: a Zerg Queen and a Zergling retreating
together from `hydrax` area 2).

**Why.** `BTL-BG-300` sends *all* the retreating units to a **single** area. On a Brood War board,
areas carry `UNIT-BW-015` ground-only/flying-only icons, so a mixed ground/flying stack frequently
has no area — on the active planet or across any route the player has a transport on — that admits
all of it. `decideRetreat` refused any destination whose icon excluded any one unit, so every
candidate was refused, the `RetreatPending` stayed on the frame, and nothing else is legal at that
step.

**As implemented.** `BTL-BG-310` — *"any unit that cannot retreat is destroyed — e.g. if there is
no eligible retreat area, or if the number of retreating units would exceed the destination area's
unit limit"* — is now applied the same way to both of its clauses. The unit-limit clause was
already a destroy (the `capacity` count); the area-restriction clause is one now too. A retreat
names a friendly-or-empty area; which of the player's units survive the move is `BTL-BG-310`'s
question, not a legality question.

This makes `decideRetreat` agree with `hasAnyRetreatDestination`, the gate that decides whether a
retreat is owed at all rather than an outright destruction: that gate never applied the restriction
either, so it used to answer "a destination exists" for a position in which the decider then
refused every command naming one.

**The behaviour this changes.** `Rejection.AreaRestrictsUnitType` is no longer reachable from
`Command.Retreat` (it is unchanged at every other entry point). A player may now name a destination
that destroys some or all of the retreating stack — his choice of which half survives, and, like
the over-capacity destroy that has always been legal, a choice the engine does not make for him.

## Still open: starting forces that cannot fit on the base planet (`GAL-BW-145`, `GAL-BG-160`)

**The position.** `Frame.SetupFrame[step=PLACE_STARTING_FORCES]` with every `Optional` empty and no
`PlaceStartingForces` legal for the seat whose turn it is. 9 of 40 seeds.

**Why.** `GAL-BW-145` places a player's whole Stage I roster on the planet holding his base;
`GAL-BG-160` forbids exceeding an area's unit limit, and `UNIT-BW-015` forbids a unit occupying an
area whose icon does not match its type. `Command.PlaceStartingForces` names an area for **every**
roster unit, so the whole roster must fit at once. On a Brood War board it often cannot: Erebus
Station is one 3-capacity flying-only area and one 4-capacity ground-only area, and The Overmind's
roster is five ground units. Every one of the 160 candidate placements is refused.

**Why this is not fixed here.** Unlike the two above, this is not an internal inconsistency — the
engine is enforcing three printed rules correctly and they genuinely conflict on this board. The
rulebook offers no relief: `GAL-BG-080` requires exactly one base and makes it mandatory on the
second planet, so a player can be forced onto a planet that cannot hold his roster. Both candidate
answers change the game:

- **Refuse the base placement that strands the roster.** Keeps every unit placed, but invents a
  constraint the rulebook does not state, and does not close the case where *neither* of a player's
  two planets can hold his roster.
- **Place as many units as legally fit, per `HERO-BW-040`'s precedent for a hero with nowhere to
  go.** Complete, but silently drops units, and needs `Command.PlaceStartingForces` to say *which*
  units are left out — a wire-contract change that reaches `server`, `ui-console` and `ui-browser`.

Left for the owner to decide.
