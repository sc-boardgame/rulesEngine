# BW7 — The new modules

Working plan for `docs/brood-war-plan.md`'s BW7 (§6, line 827). Split into one sub-milestone per
module — Defensive, Assist, Offensive — plus a close-out, mirroring how BW3/BW5 split a
multi-mechanism milestone into numbered sub-milestone commits. Each lands with `./gradlew verify`
green.

## Scope recap (see `docs/brood-war-plan.md` §6 for the canonical text)

**Goal:** `MOD-BW-110`'s three new module types, each with a real effect.

- `MOD-BW-120` **Defensive**: Step-5 post-match-up unit switch (`BTL-BW-065`), with the front-line
  targeting restriction and the assist-unit exclusion.
- `MOD-BW-130` **Assist**: assist units exempted from area unit limits, both statically and when
  attacking (`UNIT-BG-010`, `MOB-BG-090`). Brood War adds two more assist units (Terran Medic,
  Protoss Dark Archon) to the base game's five.
- `MOD-BW-140` **Offensive** + `MOB-BW-135`: transport-destroying evasion of Limited Orbital
  Defense, overriding `MOD-BG-060` for that player and destroying *each* transport used.

**Rules:** `MOD-BW-110`…`140`, `BTL-BW-065`, `MOB-BW-135`. All seven `RuleId` constants already
exist in the generated registry (`RuleId.java` lines 183, 213, 320–323) — no
`RuleId`/`docs/rules.md` regeneration needed going in.

**Exit:** each module measurably changes the rule it governs, with base-game behavior unchanged
when the module isn't built.

## Research findings that shape the sub-milestone split

**`ModuleDef` has no catalog data for the three new types yet, and no availability gate at all.**
`CatalogFixtures.modules()` (`src/main/java/engine/catalog/CatalogFixtures.java:626`) mints
entries only for `SUPPLY`/`RESEARCH_AND_DEVELOPMENT`/`AIR_SUPPORT`; `catalog.modules().get(id)`
returns `null` for every `(race, DEFENSIVE|ASSIST|OFFENSIVE)` combination today, under either
ruleset. `BuildDecider.classifyModulePurchase` already refuses a `null` lookup
(`Rejection.WrongRaceUpgrade`), which is *why* the three new types are already unreachable — not
because anything gates on `Ruleset.broodWar()`. Once BW7 adds real entries, that accidental gate
disappears, and `ModuleDef` needs a real one: unlike `BuildingDef`/`UnitDef`/`PlanetDef`/`CardDef`,
it does **not** implement `HasAvailability` yet, even though Decision D2a (`docs/brood-war-plan.md`
line 137) already names `ModuleDef` in the availability list — BW1 just never needed it, since it
added no module content. `classifyModulePurchase` also never calls
`CatalogAvailabilityQuery.isReachable`, unlike `classifyBuildingPurchase`'s equivalent check.
Closing this is now real work, not a formality: without it, a base-game ruleset game could build a
Defensive/Assist/Offensive module the instant its `ModuleDef` exists.

**Gas costs are fully specified; physical component counts are owner-confirmed at 1.** `MOD-BW-120`/
`130`/`140` print each race's cost directly (Defensive: Zerg 2, Terran 2, Protoss 1; Assist:
Zerg 2, Terran 1, Protoss 2; Offensive: Zerg 1, Terran 2, Protoss 2 — all gas, so
`new Cost(0, n)`), and `docs/brood-war-plan.md`'s own data manifest (§5, row 5) confirms this row
was struck as needing no data file. `ModuleDef.componentCount` — the physical-token count
`ComponentLimitQuery.moduleComponentLimit` reads for `UNIT-BG-050` — has no printed source in
`docs/rules.md`/`docs/data/`, but the owner has confirmed it directly: **each faction may build
only one of each new module type**, so all 9 new entries (Defensive/Assist/Offensive × 3 races)
carry `componentCount = 1`. This is a real rule, not just a token-supply fact: it means "own the
module" and "own exactly one" are the same condition, so nothing in any of the three modules' own
behavior needs to reason about a count greater than one, or about a per-module-copy scaling — see
BW7.1's swap cardinality below, which this directly settles.

**`Skirmish`/`Frame.BattleFrame` already have the seam Defensive needs (F9, confirmed).** Step 5
(`BattleStep.ASSIGN_SUPPORT`) already runs a real attacker-then-defender turn structure —
`Frame.BattleFrame.awaiting` names whose turn it is, `Command.ConfirmSupport` is how each side
closes out his own turn (`BattleDecider.decideConfirmSupport`,
`src/main/java/engine/reduce/decider/BattleDecider.java:826`), and the defender's own confirmation
is what closes Step 5 into Step 6. Since `BTL-BW-065` is defender-only and timed "after match-ups
have been made" (i.e. any time from Step 4's close onward), the natural gate is: `Command
.UseDefensiveModule` is legal whenever `frame.step() == ASSIGN_SUPPORT && frame.awaiting() ==
Optional.of(BattleSide.DEFENDER)` — the defender's own turn, before he confirms — with no new
`BattleStep` and no new pause mechanism. This also means it composes for free with the existing
`AssignSupport`/`UnassignSupport` commands, which are legal on exactly the same turn.

**`CombatValueRules.canTarget(UnitDef, UnitType)` is the front-line targeting restriction,
verbatim.** `BTL-BW-065`'s "only if the opponent's front-line unit has the ability to attack it" is
`GVF-BG-020`'s own capability check — already a public static method
(`src/main/java/engine/rules/CombatValueRules.java:146`), used today by `BTL-BG-200`'s targeting
and `BTL-BG-060`'s support-value gate. No new capability logic needed, only a new call site.

**The Assist module's exemption fans out across a real, already-mapped set of call sites.** Every
place that currently reads `planetDef.unitLimitPerArea().get(areaIndex)` directly and compares it
to a live unit count is a candidate the static clause ("one assist unit doesn't count toward the
area's unit limit") could touch:

| Site | What it checks |
|---|---|
| `MobilizeDecider.decideDestination` (`MobilizeDecider.java:183`, shared by `MoveUnit`/`TransportUnit`/`DefendDecider`) | ordinary movement destination, **and** (via the `limit += 2` branch at line 191) `MOB-BG-090`'s attacker allowance — the rule's *second*, narrower clause |
| `BuildDecider` (`BuildDecider.java:250`, `BLD-BG-110`) | building a unit into an area the player already occupies |
| `EventCardDecider` (`EventCardDecider.java:957`, `:1162`) | unit-gift Event cards placing units into an area |
| `LeadershipDecider.areaUnitLimitRejection` (`LeadershipDecider.java:635`) | off-board-card units returning to the board (Covert Operations, Warp Gate relocation, etc.) |
| `BattleDecider` (`BattleDecider.java:382`, `:2360`, `:2490`, `:2577`) | Recall destination, mid-battle checks, retreat destination, cloak withdrawal destination |
| `SetupDecider` (`SetupDecider.java:751`, `GAL-BG-160`) | starting-forces placement — moot, since no module exists this early |

Not all of these are equally load-bearing (a module can't be built before Setup ends, so
`SetupDecider`'s site is unreachable by construction), but the two clauses' natural scope is:

- **The static clause** governs *any* site counting "how many of the player's own units currently
  sit in this area" against the area's own limit — i.e. every row above except the `MOB-BG-090`
  sub-branch.
- **The attacking clause** governs specifically `MOB-BG-090`'s `limit += 2` branch, and is scoped
  to "a single assist unit," once per order — narrower than the static clause, which has no
  once-per-order cap (it holds for as long as an assist unit occupies the area).

Recommended shape: a discount on the *count*, not a bump on the *limit* — the limit is unchanged;
what changes is whether one already-present assist unit is tallied against it. A new
`ConstructionQuery` (or sibling) helper wrapping the existing `unitCountInArea`/
`ownUnitCountInAreaExcluding` pair, consulted at each of the static-clause sites, keeps the "one
query, many call sites" shape this project already uses for `AreaRestrictionQuery`/
`CatalogAvailabilityQuery`. The attacking clause's own once-per-order bookkeeping likely needs a
new `Frame.MobilizeFrame` field, mirroring `movedThisOrder`'s existing per-order roster.

**Offensive module composes with existing primitives almost directly, and its scope is narrower
than it first looks (owner-clarified).** `MOD-BG-060`/`MOD-BW-140` only ever govern *transporting
across a navigation route* — `MOD-BG-070`'s own carve-out already confirms Limited Orbital Defense
never touches same-planet movement (`Command.MoveUnit`) at all, and `ConstructionQuery
.blockedByLimitedOrbitalDefense` is consulted only from `MobilizeDecider.decideTransportUnit`'s
cross-planet path (`ConstructionQuery.java:359`; see that method's own Javadoc). So the Offensive
module has nothing to do and nothing to destroy for an attack mounted from a unit already on the
active planet — the "at most one enemy area" attack `MOB-BG-060` already allows there needs no
override, since nothing was blocking it. The module's entire relevance is the cross-planet case:
transporting into an area containing an enemy base, where `blockedByLimitedOrbitalDefense` would
otherwise refuse the move. There, invoking the module always overrides the block for that
destination and destroys the transport(s) actually used to get there — it isn't conditioned on
first proving a block would have applied; "moving units across a route into an enemy base's area"
*is* the trigger, matching the printed text's own framing ("ignoring the opponent's Air Support
module... into an area containing an enemy base"). `Command.DestroyTransport`/`Event
.TransportDestroyed` (`Command.java:552`, `Event.java:525`) already model voluntary transport
destruction — `UNIT-BG-070` — so no new entity or destruction plumbing is needed, only a new
*mandatory, order-scoped* trigger for it. `MOD-BW-140`'s "must then destroy **each** transport he
used" reads as a batch consequence of the whole maneuver, not of each individual `TransportUnit`
command — consistent with BW6's `DEF-BW-070`/`MOD-BG-070` precedent of tracking a per-order set on
`Frame.MobilizeFrame` (`movedThisOrder`) and resolving it at the frame's own natural close, here
`Command.PassMobilizeStep` (`MobilizeDecider.decidePassMobilizeStep`,
`src/main/java/engine/reduce/decider/MobilizeDecider.java:377`) rather than mid-order. This matches
[[feedback_defer_to_natural_event]]'s standing preference: enrich the order's existing close-out
event rather than retrofit an immediate one.

## Sub-milestones (commit boundaries)

1. **BW7.1 — Defensive module.** Ships the schema work every module needs (`ModuleDef.availability`
   via `HasAvailability`, `classifyModulePurchase`'s `CatalogAvailabilityQuery.isReachable` check,
   all 9 new catalog entries at `componentCount = 1`) alongside its own behavior, since it's the
   first module and bears the one-time cost. `Command.UseDefensiveModule` (or equivalent), gated on
   `ASSIGN_SUPPORT`/`awaiting == DEFENDER` per the F9 finding above; the assist-unit exclusion
   (`!BattleQuery.hasAssist`) and the front-line targeting restriction (`CombatValueRules
   .canTarget`); a new `Event` expressive enough for a client to redraw both skirmishes' rosters
   without recomputing the swap itself. The swap is a flat, once-per-battle capability with no
   scaling question at all — `componentCount = 1` means "owns the module" and "owns exactly one"
   are the same fact, settled by the owner above.
2. **BW7.2 — Assist module.** The two-clause unit-limit exemption from the fan-out table above: the
   static clause's shared query plus its call-site audit (mirroring F8's installation audit — every
   site individually confirmed, not assumed), and the attacking clause's once-per-order tracking on
   `Frame.MobilizeFrame`. Also: verify/add the two new Brood War assist units (Terran Medic, Protoss
   Dark Archon) actually carry `UnitDef.assist = true` in `bw_units.csv`'s transcription — this
   module is meaningless if they don't.
3. **BW7.3 — Offensive module.** `Command.TransportUnit` gains a trailing flag (e.g.
   `useOffensiveModule`, mirroring `useSpecialDiscount`'s own trailing-boolean precedent) that skips
   `blockedByLimitedOrbitalDefense` when the mover owns an Offensive module and the destination
   contains an enemy base; `Frame.MobilizeFrame` accumulates the transports used this way;
   `Command.PassMobilizeStep` emits the mandatory `Event.TransportDestroyed` batch for each
   accumulated transport before closing the order. No legality branch is needed for "used when not
   actually blocked" — same-planet movement never reaches this flag at all (no transport involved,
   per the research finding above), so every reachable use of the flag is the cross-planet,
   into-an-enemy-base-area case the module exists for.
4. **BW7.4 — Verify, review, close-out.** Clean `./gradlew verify`; a standing-conventions
   self-review (rule-ID citations, purity, the BG/BW no-op proof — a base-game ruleset game must be
   unable to reach any of the three modules at all); `docs/api-reference.md` updated for the new
   `Command`/`Event`/`Rejection` shapes and the `ModuleDef`/`CatalogExporter` schema bump; the
   `CLAUDE.md` status bullet.

## Design decisions settled by the repo owner

- **Component count:** every faction may build only one of each new module type — all 9 new
  `ModuleDef` entries (Defensive/Assist/Offensive × 3 races) carry `componentCount = 1`. This
  doubles as the answer to whether any of the three modules' effects stack: they can't, since a
  player can never own more than one copy of any of them.
- **Offensive module's scope:** same-planet movement never involves a transport at all (`MOD-BG-070`
  already carves it out of Limited Orbital Defense entirely), so the module is only ever relevant
  when transporting across a navigation route into an area containing an enemy base — the one case
  `blockedByLimitedOrbitalDefense` actually fires. Using the module there always overrides the block
  for that move, at the cost of destroying the transport(s) used; there is no "invoked but nothing
  was blocking" case to adjudicate.

## Exit criterion (from `docs/brood-war-plan.md`, unchanged)

Each module measurably changes the rule it governs, with an explicit test proving base-game
behavior is unchanged when the module isn't built — the same BG/BW no-op proof every prior Brood
War milestone has required (D1).
