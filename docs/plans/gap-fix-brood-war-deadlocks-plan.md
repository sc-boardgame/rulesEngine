# Gap-fix plan: four Brood War positions where nobody has a legal command

Not a numbered milestone from `docs/implementation-plan.md` or `docs/brood-war-plan.md` — this doc
records four **hard deadlocks** in the shipped Brood War code. Three were reported (`rulesEngine#27`,
found by driving the `ai` repo's reflex bots over 40 seeds, and reported live as `ui-browser#68`);
the fourth only became reachable once the third was fixed, when the same seeds walked one step
further and stopped again. In each, `Engine.legalCommands(state, player)` returned an empty list for
*every* seat: nobody could act and the game could not progress. The same 40 seeds under the base
game deadlock zero times; all four positions are Brood War-only.

All four are fixed here. The third was a genuine rules question rather than an internal
inconsistency; its resolution was the repo owner's call and is recorded as such below.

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

## 3. Starting forces that cannot fit on the base planet (`GAL-BW-145`, `GAL-BG-160`, `UNIT-BW-015`)

**The position.** `Frame.SetupFrame[step=PLACE_STARTING_FORCES]` with every `Optional` empty and no
`PlaceStartingForces` legal for the seat whose turn it is. 9 of 40 seeds.

**Why.** `GAL-BW-145` places a player's whole Stage I roster on the planet holding his base — the
one planet, with no alternative anywhere — and `GAL-BG-080` can force that base onto a planet that
cannot hold it. Every printed Stage I roster is all-ground; Erebus Station is one 3-capacity
flying-only area and one 4-capacity ground-only area, so 7 of the 18 cards field more ground units
than it has room for (Forward Planning's six also overflow Hydrax and Paladino Belt, which have five
ground-capable spaces each). `Command.PlaceStartingForces` names an area for **every** roster unit,
so the whole roster had to fit at once: every one of the 160 candidate placements was refused.

Unlike the two above this is not an internal inconsistency — the engine was enforcing three printed
rules correctly and they genuinely conflict on this board. The rulebook offers no relief to reach
for, unlike `HERO-BW-040`, which says in so many words that a hero with nowhere legal to go is
simply not gained.

**As implemented.** The owner's call: what cannot be placed is not placed. A unit whose assigned
area cannot take it — `GAL-BG-160`'s unit limit or `UNIT-BW-015`'s icon — goes on the new
`Event.StartingForcesPlaced.unplaced` and never enters play, rather than refusing the command.

Two properties keep that from being a licence to throw units away:

- **It only applies when the board genuinely cannot hold them.** `SetupDecider.maxPlaceableUnits`
  computes the greatest number of the roster any assignment could place (exact, because there are
  only two unit classes: fill each class's own dedicated capacity, then let the overflow compete for
  the shared `ANY` pool). An assignment placing fewer than that is still refused, with the rejection
  the first avoidably-stranded unit earned. So both rules stay real prohibitions wherever they can
  be satisfied, and **the base game — every area unrestricted, every roster fitting — is untouched**.
- **Which units are dropped is the player's choice**, expressed by the areas he assigns them to. The
  engine never re-packs the roster on his behalf, exactly as `decideRetreat` leaves `BTL-BG-310`'s
  equivalent choice to whoever names the destination.

`unplaced` is a field on the existing event rather than an event of its own: it is one fact with the
placement, produced by the same rule, with no second producer — `CLAUDE.md`'s event-granularity rule
points to a field. It is carried explicitly rather than left for the client to re-derive against the
card, per `docs/architecture.md §3.1`'s event-expressiveness bar.

## 4. An installation token with nowhere legal to go (`INST-BW-010`, `UNIT-BW-017`)

**The position.** Uncovered by fixing #3 — the same seeds then walked one step further and stopped
again, at `Frame.SetupFrame[step=PLACE_STARTING_FORCES]` carrying a
`pendingInstallationDecision` for The Overmind's own token, with no legal `PlaceInstallation` for
anyone. 3 of the 9.

**Why.** The Overmind's Stage I card places an installation once its holder's starting units land.
`decidePlaceInstallation` requires a friendly area that is not flying-only (`UNIT-BW-017`) and does
not already hold a base or installation (`INST-BW-010`). A Zerg player based on Erebus Station has
exactly two areas: the flying-only one, and the ground one his own base is already in. No other
planet is friendly to him at that moment. So the decision was opened with no answer available.

**As implemented.** `LeadershipChoiceQuery.hasLegalInstallationArea` mirrors
`decidePlaceInstallation`'s own four conditions, and `Event.InstallationDecisionPending` is emitted
only when it holds — evaluated against the state the placement command itself produces, so it sees
the base and the freshly-placed units. A holder with nowhere to put the token simply does not place
it. This is the engine's own established reading of that class of position: `pendingHeroRespawnRoster`
already pre-checks `hasLegalHeroRespawnArea` for exactly the same reason, and `HERO-BW-040` prints
the shape.

## Verification

`Games.playUntil` over seeds 1–40 (`ai` at `f8b0281`), two-player Brood War, reflex bots:

| | stalled |
|---|---|
| before | 39/40 |
| after deadlock 1 | 10/40 |
| after deadlock 2 | 9/40 |
| after deadlock 3 | 3/40 |
| after deadlock 4 | **0/40** |

`./gradlew verify` passes with rule coverage unchanged.
